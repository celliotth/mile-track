package com.miletrack.app.data.backup

import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.places.PlaceListShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The saved places held by one backup. */
data class BackupPlaces(val takenAtMillis: Long, val inBackupFolder: Boolean, val places: List<PlaceEntity>)

/** Finds the backups LocalMiles can reach on its own that have places in them. */
class BackupPlacesFinder(private val safetyCopies: SafetyCopies?, private val saf: SafTreeStorage) {

    /**
     * Calls [onFound] with everything found so far after each file, newest first. Returns false if
     * the backup folder is set but couldn't be read.
     */
    suspend fun find(backupFolder: String?, onFound: (List<BackupPlaces>) -> Unit): Boolean {
        var found = emptyList<BackupPlaces>()
        suspend fun add(takenAtMillis: Long, inBackupFolder: Boolean, read: () -> String?) {
            val places = withContext(Dispatchers.IO) { attempt { read()?.let(PlaceListShare::decode) } }
            if (places.isNullOrEmpty()) return
            found = newestOfEach(found + BackupPlaces(takenAtMillis, inBackupFolder, places))
            onFound(found)
        }
        withContext(Dispatchers.IO) { safetyCopies?.list().orEmpty() }
            .filter { it.placeCount != 0 }
            .forEach { copy -> add(copy.takenAtMillis, false) { copy.file.readText() } }
        if (backupFolder == null) return true
        val files = withContext(Dispatchers.IO) { attempt { saf.listDailyBackups(backupFolder) } } ?: return false
        files.take(MAX_FOLDER_FILES).forEach { (name, uri) ->
            takenAt(name)?.let { add(it, true) { saf.readUriText(uri) } }
        }
        return true
    }

    private inline fun <T> attempt(block: () -> T): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    companion object {
        private const val MAX_FOLDER_FILES = 15
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss'Z'")

        /** Most backups hold the same places as the one before; only the newest of each set is worth listing. */
        fun newestOfEach(all: List<BackupPlaces>): List<BackupPlaces> =
            all.sortedByDescending { it.takenAtMillis }.distinctBy { it.places.toSet() }

        fun takenAt(fileName: String): Long? = runCatching {
            val stamp = fileName.substringAfter("-backup-").take("2026-01-01T00-00-00Z".length)
            LocalDateTime.parse(stamp, STAMP).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }
}
