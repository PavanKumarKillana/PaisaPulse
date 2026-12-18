package com.roastspend.app.worker

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.roastspend.app.widget.SpendPulseWidget
import java.util.concurrent.TimeUnit

class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        SpendPulseWidget().updateAll(applicationContext)
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "widget_periodic_refresh"

        fun schedule(context: Context) {
            val wm = runCatching { WorkManager.getInstance(context) }.getOrElse {
                WorkManager.initialize(context.applicationContext, Configuration.Builder().build())
                WorkManager.getInstance(context)
            }
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES).build()
            wm.enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
