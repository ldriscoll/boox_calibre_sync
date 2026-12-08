package com.booxsync

import android.app.Application
import com.booxsync.data.SettingsRepository
import com.booxsync.sync.SyncScheduler
import com.booxsync.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BooxSyncApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        SyncWorker.ensureNotificationChannel(this)
        appScope.launch {
            runCatching {
                val settings = SettingsRepository(applicationContext).getSettings()
                SyncScheduler.reconcileSchedule(applicationContext, settings)
            }
        }
    }
}
