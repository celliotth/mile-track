package com.miletrack.app.backup

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.backup.AutoBackupSchedule
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MileTrackApplication
        val cfg = app.backupSettingsRepository.settings.first()
        if (cfg.autoBackupSchedule == AutoBackupSchedule.OFF) return Result.success()
        if (cfg.requireCharging && !isCharging()) return Result.retry()
        if (cfg.requireUnmetered && !isUnmetered()) return Result.retry()
        return app.backupManager.backupNow().fold(
            onSuccess = { Result.success() },
            onFailure = { Result.retry() },
        )
    }

    private fun isCharging(): Boolean {
        val bm = applicationContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.isCharging
    }

    private fun isUnmetered(): Boolean {
        val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    companion object {
        private const val WORK = "auto_backup"

        fun reschedule(context: Context, schedule: AutoBackupSchedule, requireCharging: Boolean, requireUnmetered: Boolean) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK)
            if (schedule == AutoBackupSchedule.OFF) return
            val interval = when (schedule) {
                AutoBackupSchedule.DAILY -> 24L
                AutoBackupSchedule.WEEKLY -> 7 * 24L
                AutoBackupSchedule.OFF -> return
            }
            val constraints = Constraints.Builder().apply {
                if (requireCharging) setRequiresCharging(true)
                if (requireUnmetered) setRequiredNetworkType(androidx.work.NetworkType.UNMETERED)
                else setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
            }.build()
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(interval, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}