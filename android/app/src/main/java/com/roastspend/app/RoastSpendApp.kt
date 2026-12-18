package com.roastspend.app

import android.app.Application
import com.roastspend.app.di.AppContainer
import com.roastspend.app.worker.SyncWorker
import com.roastspend.app.worker.WidgetRefreshWorker

class RoastSpendApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        WidgetRefreshWorker.schedule(this)
        if (container.cloudSyncGateway.isConfigured) {
            SyncWorker.enqueue(this)
        }
    }
}
