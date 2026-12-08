package com.booxsync.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.model.BackgroundSyncWorkStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = SettingsRepository(applicationContext)
        val settings = repo.getSettings()
        if (!settings.isServerConfigured || !settings.backgroundSyncEnabled) {
            return Result.success()
        }

        val orchestrator = SyncOrchestrator(applicationContext, repo)
        val syncResult = orchestrator.runSync(
            dryRun = false,
            source = SettingsRepository.SOURCE_BACKGROUND,
            skipIfLocalUnchanged = true
        )
        val now = System.currentTimeMillis()

        return syncResult.fold(
            onSuccess = { report ->
                if (report.skippedNoLocalChanges) {
                    repo.recordBackgroundRun(now, "Skipped (no local changes)")
                    return Result.success()
                }

                val summary = buildString {
                    append("Updated ${report.updatedCount}")
                    append(", unchanged ${report.unchangedCount}")
                    if (report.unmatchedCount > 0) append(", unmatched ${report.unmatchedCount}")
                    if (report.errorCount > 0) append(", errors ${report.errorCount}")
                }
                repo.recordBackgroundRun(now, summary)

                if (report.updatedCount > 0 || report.errorCount > 0) {
                    val message = buildString {
                        append("Updated ${report.updatedCount} book(s)")
                        if (report.errorCount > 0) append(" (${report.errorCount} error(s))")
                    }
                    postNotification("Boox Calibre Sync", message)
                }
                Result.success()
            },
            onFailure = { error ->
                if (error is SyncAlreadyRunningException) {
                    repo.recordBackgroundRun(now, "Skipped (sync already in progress)")
                    return Result.success()
                }
                val errMessage = error.message ?: "Unable to reach Calibre server"
                // Retry transient LAN/server-asleep errors gracefully
                if (runAttemptCount < 2) {
                    repo.recordBackgroundRun(now, "Retrying: $errMessage")
                    Result.retry()
                } else {
                    repo.recordBackgroundRun(now, "Failed: $errMessage")
                    postNotification("Boox Calibre Sync Failed", errMessage)
                    Result.failure()
                }
            }
        )
    }

    private fun postNotification(title: String, text: String) {
        ensureNotificationChannel(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "boox_calibre_sync_channel"
        private const val NOTIFICATION_ID = 7001

        fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Calibre Sync Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background sync summaries for Boox Calibre Sync"
            }
            manager.createNotificationChannel(channel)
        }
    }
}

object SyncScheduler {
    private const val UNIQUE_WORK_NAME = "boox_calibre_periodic_sync"

    fun applySchedule(
        context: Context,
        enabled: Boolean,
        intervalHours: Long,
        onlyWhenCharging: Boolean = false,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val safeHours = intervalHours.coerceAtLeast(1L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .setRequiresCharging(onlyWhenCharging)
            .build()

        val request = PeriodicWorkRequestBuilder<SyncWorker>(safeHours, TimeUnit.HOURS)
            .setInitialDelay(safeHours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            policy,
            request
        )
    }

    fun reconcileSchedule(context: Context, settings: SyncSettings) {
        applySchedule(
            context = context,
            enabled = settings.backgroundSyncEnabled && settings.isServerConfigured,
            intervalHours = settings.backgroundSyncIntervalHours,
            onlyWhenCharging = settings.backgroundSyncOnlyWhenCharging,
            policy = ExistingPeriodicWorkPolicy.KEEP
        )
    }

    fun observeWorkStatus(context: Context): Flow<BackgroundSyncWorkStatus> =
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
            .map { infos -> mapWorkInfos(infos) }

    suspend fun getWorkStatusSnapshot(context: Context): BackgroundSyncWorkStatus =
        withContext(Dispatchers.IO) {
            runCatching {
                val infos = WorkManager.getInstance(context)
                    .getWorkInfosForUniqueWork(UNIQUE_WORK_NAME)
                    .get()
                mapWorkInfos(infos)
            }.getOrDefault(BackgroundSyncWorkStatus())
        }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun mapWorkInfos(infos: List<WorkInfo>): BackgroundSyncWorkStatus {
        val active = infos.firstOrNull { !it.state.isFinished } ?: infos.firstOrNull()
            ?: return BackgroundSyncWorkStatus()

        val nextTime = active.nextScheduleTimeMillis.takeIf { it > 0L && it < Long.MAX_VALUE }
        val stateLabel = when (active.state) {
            WorkInfo.State.ENQUEUED -> "Scheduled"
            WorkInfo.State.RUNNING -> "Running now…"
            WorkInfo.State.SUCCEEDED -> "Completed"
            WorkInfo.State.FAILED -> "Failed"
            WorkInfo.State.BLOCKED -> "Blocked"
            WorkInfo.State.CANCELLED -> "Not scheduled"
        }
        return BackgroundSyncWorkStatus(
            stateLabel = stateLabel,
            isScheduled = active.state == WorkInfo.State.ENQUEUED || active.state == WorkInfo.State.RUNNING,
            isRunning = active.state == WorkInfo.State.RUNNING,
            nextScheduleTimeMillis = nextTime,
            runAttemptCount = active.runAttemptCount
        )
    }
}
