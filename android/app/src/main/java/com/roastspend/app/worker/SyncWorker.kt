package com.roastspend.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.roastspend.app.RoastSpendApp
import com.roastspend.app.data.remote.SyncOutcome
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RoastSpendApp ?: return Result.failure()
        return when (app.container.syncOrchestrator.syncPending()) {
            is SyncOutcome.Success, SyncOutcome.NotConfigured -> Result.success()
            is SyncOutcome.RetryableError -> Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "cloud_delta_sync"

        fun enqueue(context: Context) {
            val wm = runCatching { WorkManager.getInstance(context) }.getOrElse {
                WorkManager.initialize(context.applicationContext, Configuration.Builder().build())
                WorkManager.getInstance(context)
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            wm.enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
