package com.miletrack.app.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.miletrack.app.MileTrackApplication
import java.util.concurrent.TimeUnit

class MonthlyReportWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MileTrackApplication
        // Automatic monthly/yearly reports are part of MileTrack Pro.
        if (!app.entitlements.has(com.miletrack.app.domain.entitlements.PremiumFeature.ADVANCED_REPORTS)) {
            return Result.success()
        }
        return app.backupManager.runScheduledReports().fold(
            onSuccess = { Result.success() },
            onFailure = { Result.retry() },
        )
    }

    companion object {
        private const val WORK = "monthly_reports"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MonthlyReportWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}