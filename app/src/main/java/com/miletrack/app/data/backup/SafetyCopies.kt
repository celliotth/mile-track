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

    /** [placeCount] is null for copies made before it was kept in the file name; see [withPlaceCount]. */
    data class Copy(val file: File, val takenAtMillis: Long, val tripCount: Int, val placeCount: Int? = null)

    private val dir: File get() = File(context.filesDir, "safety-copies").apply { mkdirs() }

    /** Takes a copy if the newest one is older than [minAgeMillis] or holds a different number of trips or places. */
    suspend fun takeIfDue(minAgeMillis: Long = 6 * 3_600_000L): Unit = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = backupManager.exportSnapshot()
            val newest = list().firstOrNull()?.let { withPlaceCount(it) }
            val due = newest == null ||
                System.currentTimeMillis() - newest.takenAtMillis > minAgeMillis ||
                newest.tripCount != snapshot.drives.size ||
                newest.placeCount != snapshot.places.size
            if (due && snapshot.hasData()) write(snapshot)
        }
    }

    /** Always takes a copy now (used before anything that removes trips). */
    suspend fun takeNow(): Unit = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = backupManager.exportSnapshot()
            if (snapshot.hasData()) write(snapshot)
        }
    }

    private fun MileTrackBackupFile.hasData() = drives.isNotEmpty() || places.isNotEmpty()

    private suspend fun write(snapshot: MileTrackBackupFile) {
        val name = "copy-${snapshot.exportedAtMillis}-${snapshot.drives.size}-${snapshot.places.size}.json"
        File(dir, name).writeText(BackupCodec.encode(snapshot))
        prune()
    }

    /** Newest first. */
    fun list(): List<Copy> = dir.listFiles().orEmpty().mapNotNull { f ->
        val parts = f.nameWithoutExtension.split('-')
        if (parts.size !in 3..4 || parts[0] != "copy") return@mapNotNull null
        val at = parts[1].toLongOrNull() ?: return@mapNotNull null
        val n = parts[2].toIntOrNull() ?: return@mapNotNull null
        Copy(f, at, n, parts.getOrNull(3)?.toIntOrNull())
    }.sortedByDescending { it.takenAtMillis }

    /** Reads the file to count places when its name doesn't say. Stays null if it can't be read. */
    suspend fun withPlaceCount(copy: Copy): Copy = withContext(Dispatchers.IO) {
        if (copy.placeCount != null) return@withContext copy
        copy.copy(placeCount = runCatching { BackupCodec.decode(copy.file.readText()).places.size }.getOrNull())
    }

    /** Keeps the 12 newest, plus the ones with the most trips and places so a bad day can't push them out. */
    private suspend fun prune() {
        val all = list().map { withPlaceCount(it) }
        val keep = (all.take(12) + listOfNotNull(all.maxByOrNull { it.tripCount }, all.maxByOrNull { it.placeCount ?: 0 })).map { it.file }.toSet()
        all.filter { it.file !in keep }.forEach { it.file.delete() }
    }

    /** Puts back trips (and their routes, places and rules) that are missing now. */
    suspend fun restoreMissing(copy: Copy, onProgress: (Int, Int) -> Unit): RestoreCounts = withContext(Dispatchers.IO) {
        backupManager.restoreMissingTrips(BackupCodec.decode(copy.file.readText()), onProgress)
    }
}
