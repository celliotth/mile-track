package com.miletrack.app.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.backup.NightlyBackupSchedule
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MileTrackApplication
        val cfg = app.backupSettingsRepository.settings.first()
        if (!cfg.nightlyBackupEnabled || cfg.backupFolderUri == null) {
            return Result.success()
        }
        return app.backupManager.backupNow(skipIfUnchanged = true).fold(
            onSuccess = { Result.success() },
            onFailure = { Result.retry() },
        )
    }

    companion object {
        private const val WORK = "nightly_backup"

        suspend fun reschedule(context: Context) {
            val app = context.applicationContext as? MileTrackApplication ?: return
            reschedule(app)
        }

        suspend fun reschedule(app: MileTrackApplication) {
            val cfg = app.backupSettingsRepository.settings.first()
            WorkManager.getInstance(app).cancelUniqueWork(WORK)
            if (!cfg.nightlyBackupEnabled || cfg.backupFolderUri == null) return
            val delayMin = NightlyBackupSchedule.initialDelayMinutes(
                cfg.nightlyBackupTime,
                ZoneId.systemDefault(),
            )
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInitialDelay(delayMin, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                WORK,
                ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                request,
            )
        }
    }
}