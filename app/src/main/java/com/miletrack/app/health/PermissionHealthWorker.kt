package com.miletrack.app.health

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.tracking.PermissionHealthAlert
import java.util.concurrent.TimeUnit

class PermissionHealthWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MileTrackApplication
        val (regressed, titles) = app.permissionHealthMonitor.refreshAndDetectRegression()
        if (titles.isNotEmpty()) {
            PermissionHealthAlert.showPermissionRegression(applicationContext, regressed, titles)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "permission_health_daily"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PermissionHealthWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}