package com.booxsync

import android.app.Application
import com.booxsync.sync.SyncWorker

class BooxSyncApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncWorker.ensureNotificationChannel(this)
    }
}
