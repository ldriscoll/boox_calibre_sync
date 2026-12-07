package com.booxsync.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.booxsync.data.SettingsRepository
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = SettingsRepository(applicationContext)
        val settings = repo.getSettings()
        if (!settings.isServerConfigured) {
            return Result.success()
        }

        val orchestrator = SyncOrchestrator(applicationContext, repo)
        val syncResult = orchestrator.runSync(dryRun = false)

        return syncResult.fold(
            onSuccess = { report ->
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
                // Retry transient LAN/server-asleep errors gracefully
                if (runAttemptCount < 2) Result.retry() else {
                    postNotification("Boox Calibre Sync Failed", error.message ?: "Unable to reach Calibre server")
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

    fun applySchedule(context: Context, enabled: Boolean, intervalHours: Long) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val safeHours = intervalHours.coerceAtLeast(1L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED) // Wi-Fi only
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<SyncWorker>(safeHours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
