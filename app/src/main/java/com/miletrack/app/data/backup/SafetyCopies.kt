package com.miletrack.app.data.backup

import android.content.Context
import com.miletrack.app.domain.backup.BackupCodec
import com.miletrack.app.domain.backup.MileTrackBackupFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Automatic copies of all trips, places and rules kept inside the app on the phone. They need no
 * backup folder, so trips deleted by mistake can be brought back from Settings.
 */
class SafetyCopies(private val context: Context, private val backupManager: BackupManager) {

    data class Copy(val file: File, val takenAtMillis: Long, val tripCount: Int)

    private val dir: File get() = File(context.filesDir, "safety-copies").apply { mkdirs() }

    /** Takes a copy if the newest one is older than [minAgeMillis] or holds a different trip count. */
    suspend fun takeIfDue(minAgeMillis: Long = 6 * 3_600_000L): Unit = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = backupManager.exportSnapshot()
            val newest = list().firstOrNull()
            val due = newest == null ||
                System.currentTimeMillis() - newest.takenAtMillis > minAgeMillis ||
                newest.tripCount != snapshot.drives.size
            if (due && snapshot.drives.isNotEmpty()) write(snapshot)
        }
    }

    /** Always takes a copy now (used before anything that removes trips). */
    suspend fun takeNow(): Unit = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = backupManager.exportSnapshot()
            if (snapshot.drives.isNotEmpty()) write(snapshot)
        }
    }

    private fun write(snapshot: MileTrackBackupFile) {
        val name = "copy-${snapshot.exportedAtMillis}-${snapshot.drives.size}.json"
        File(dir, name).writeText(BackupCodec.encode(snapshot))
        prune()
    }

    /** Newest first. */
    fun list(): List<Copy> = dir.listFiles().orEmpty().mapNotNull { f ->
        val parts = f.nameWithoutExtension.split('-')
        if (parts.size != 3 || parts[0] != "copy") return@mapNotNull null
        val at = parts[1].toLongOrNull() ?: return@mapNotNull null
        val n = parts[2].toIntOrNull() ?: return@mapNotNull null
        Copy(f, at, n)
    }.sortedByDescending { it.takenAtMillis }

    /** Keeps the 12 newest, plus the one with the most trips so a bad day can't push it out. */
    private fun prune() {
        val all = list()
        val keep = (all.take(12) + listOfNotNull(all.maxByOrNull { it.tripCount })).map { it.file }.toSet()
        all.filter { it.file !in keep }.forEach { it.file.delete() }
    }

    /** Puts back trips (and their routes, places and rules) that are missing now. Returns trips added. */
    suspend fun restoreMissing(copy: Copy, onProgress: (Int, Int) -> Unit): Int = withContext(Dispatchers.IO) {
        backupManager.restoreMissingTrips(BackupCodec.decode(copy.file.readText()), onProgress)
    }
}
