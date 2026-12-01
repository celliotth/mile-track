package com.miletrack.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.model.DriveCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DriveClassificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val driveId = intent.getLongExtra(EXTRA_DRIVE_ID, -1L)
        val categoryName = intent.getStringExtra(EXTRA_CATEGORY) ?: return
        if (driveId < 0) return
        val category = runCatching { DriveCategory.valueOf(categoryName) }.getOrNull() ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MileTrackApplication
                app.repository.updateCategory(driveId, category)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_DRIVE_ID = "drive_id"
        const val EXTRA_CATEGORY = "category"
    }
}