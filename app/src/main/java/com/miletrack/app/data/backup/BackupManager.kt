package com.miletrack.app.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.miletrack.app.BuildConfig
import com.miletrack.app.data.DriveRepository
import com.miletrack.app.data.local.DriveDao
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.local.MileTrackDatabase
import com.miletrack.app.data.local.PlaceDao
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleDao
import com.miletrack.app.data.settings.BackupSettingsRepository
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.domain.backup.BACKUP_FILE_PREFIX
import com.miletrack.app.domain.backup.BackupCodec
import com.miletrack.app.domain.backup.BackupContentFingerprint
import com.miletrack.app.domain.backup.BackupFolderLayout
import com.miletrack.app.domain.backup.MileTrackBackupFile
import com.miletrack.app.domain.backup.MileTrackStoragePaths
import com.miletrack.app.domain.backup.RestoreMode
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What a restore put on the phone. */
data class RestoreCounts(val trips: Int, val places: Int = 0)

class BackupManager(
    private val context: Context,
    private val database: MileTrackDatabase,
    private val driveDao: DriveDao = database.driveDao(),
    private val placeDao: PlaceDao = database.placeDao(),
    private val ruleDao: RuleDao = database.ruleDao(),
    private val userSettings: UserSettingsRepository,
    private val backupSettings: BackupSettingsRepository,
    private val saf: SafTreeStorage = SafTreeStorage(context),
    private val repository: DriveRepository,
    private val reports: ReportExportService = ReportExportService(
        driveDao,
        userSettings,
        repository,
        saf,
        use24HourTime = {
            android.text.format.DateFormat.is24HourFormat(context)
        },
    ),
) {
    private val stampFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss'Z'")
        .withZone(ZoneId.of("UTC"))

    suspend fun exportSnapshot(): MileTrackBackupFile {
        return MileTrackBackupFile(
            exportedAtMillis = System.currentTimeMillis(),
            appVersion = BuildConfig.VERSION_NAME,
            drives = driveDao.getBetween(0, Long.MAX_VALUE),
            places = placeDao.getAll(),
            rules = ruleDao.getAll(),
            settings = userSettings.settings.first(),
            routePoints = repository.allRoutePoints(),
            odometerReadings = repository.allOdometerReadings(),
        )
    }

    suspend fun backupNow(skipIfUnchanged: Boolean = false): Result<String> {
        val folder = backupSettings.settings.first().backupFolderUri
            ?: return Result.failure(IllegalStateException("No backup folder chosen"))
        if (!saf.treeWritable(folder)) {
            return Result.failure(IllegalStateException("Cannot write to backup folder — re-select in Settings"))
        }
        return runCatching {
            val snapshot = exportSnapshot()
            val fingerprint = BackupContentFingerprint.compute(snapshot)
            val cfg = backupSettings.settings.first()
            if (skipIfUnchanged && cfg.lastBackupContentFingerprint == fingerprint) {
                backupSettings.recordBackupSkippedNoChanges()
                return@runCatching "skipped-unchanged"
            }
            val paths = saf.prepareMileTrackFolderTree(folder)
            val json = BackupCodec.encode(snapshot)
            val name = "$BACKUP_FILE_PREFIX${stampFmt.format(Instant.now())}.json"
            check(
                saf.writeTextFile(
                    folder,
                    paths.dailyBackups,
                    name,
                    json,
                    replaceIfExists = false,
                ),
            ) { "Write failed" }
            saf.pruneDailyBackups(folder, paths, 10)
            backupSettings.recordBackupResult(true, "Backed up $name", fingerprint)
            name
        }.onFailure {
            backupSettings.recordBackupResult(false, it.message ?: "Backup failed")
        }
    }

    /**
     * Adds back trips from [backup] that aren't on the phone now, with their routes. Places and
     * rules missing now come back too. Nothing already on the phone is changed.
     *
     * An id alone never proves two rows are the same: after a reinstall the ids start again at 1,
     * so a backup's "Home" can share its id with a different place saved since.
     */
    suspend fun restoreMissingTrips(
        backup: MileTrackBackupFile,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): RestoreCounts = database.withTransaction {
        val current = driveDao.getBetween(0, Long.MAX_VALUE)
        val byId = current.associateBy { it.id }
        val keys = current.map { it.startTimeMillis to Math.round(it.distanceMiles * 10) }.toSet()
        val placesNow = placeDao.getAll()
        val missingPlaces = backup.places.filter { place -> placesNow.none { isSamePlace(it, place) } }
        missingPlaces.forEach { placeDao.insert(it.copy(id = 0)) }
        val rulesNow = ruleDao.getAll()
        val placesAfter = placeDao.getAll()
        // Rules get new ids here too, so the trips that used them have to follow.
        val ruleIds = mutableMapOf<Long, Long>()
        for (rule in backup.rules) {
            val oldPlace = backup.places.firstOrNull { it.id == rule.placeId } ?: continue
            val place = placesAfter.firstOrNull { isSamePlace(it, oldPlace) } ?: continue
            ruleIds[rule.id] = rulesNow.firstOrNull { it.placeId == place.id && it.anchor == rule.anchor }?.id
                ?: ruleDao.insert(rule.copy(id = 0, placeId = place.id))
        }
        val missing = backup.drives.filter { drive ->
            val sameId = byId[drive.id]
            val sameTripMaybeEdited = sameId != null &&
                (sameId.startTimeMillis == drive.startTimeMillis || sameId.endTimeMillis == drive.endTimeMillis)
            !sameTripMaybeEdited && (drive.startTimeMillis to Math.round(drive.distanceMiles * 10)) !in keys
        }
        insertDrives(missing.map { it.copy(appliedRuleId = ruleIds[it.appliedRuleId]) }, backup, onProgress)
        RestoreCounts(missing.size, missingPlaces.size)
    }

    /** The same spot, or the same row renamed or moved since the backup. */
    private fun isSamePlace(now: PlaceEntity, saved: PlaceEntity): Boolean {
        val sameSpot = now.latitude == saved.latitude && now.longitude == saved.longitude
        return if (now.id == saved.id) sameSpot || now.name == saved.name else sameSpot && now.name == saved.name
    }

    /**
     * Restores a backup file. All or nothing: if anything goes wrong, or the app is closed part
     * way, the phone keeps what it had.
     */
    suspend fun restore(
        json: String,
        mode: RestoreMode,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): RestoreCounts {
        val backup = BackupCodec.decode(json)
        return database.withTransaction {
            when (mode) {
                // Merge only adds what this phone is missing. Trips, places and settings already here
                // keep any changes made since the backup (a category picked, a place renamed).
                RestoreMode.MERGE -> {
                    val added = restoreMissingTrips(backup, onProgress)
                    repository.restoreOdometer(backup.odometerReadings, replace = false)
                    added
                }
                RestoreMode.REPLACE -> {
                    replaceEverything(backup, onProgress)
                    RestoreCounts(backup.drives.size, backup.places.size)
                }
            }
        }
    }

    private suspend fun replaceEverything(backup: MileTrackBackupFile, onProgress: (Int, Int) -> Unit) {
        repository.deleteAllRoutes()
        driveDao.deleteAll()
        ruleDao.deleteAll()
        placeDao.deleteAll()
        // Everything gets a new id, so links between rows have to follow.
        val placeIds = backup.places.associate { it.id to placeDao.insert(it.copy(id = 0)) }
        val ruleIds = backup.rules.associate { rule ->
            rule.id to ruleDao.insert(rule.copy(id = 0, placeId = placeIds[rule.placeId] ?: rule.placeId))
        }
        insertDrives(
            backup.drives.map { it.copy(appliedRuleId = ruleIds[it.appliedRuleId]) },
            backup,
            onProgress,
        )
        repository.restoreOdometer(backup.odometerReadings, replace = true)
        // Car Bluetooth pairing is specific to this phone; keep it across restores.
        userSettings.update { current ->
            backup.settings.copy(
                carBluetoothAddresses = current.carBluetoothAddresses,
                // Backups from before users set their own rates have none; don't wipe the ones here.
                mileageRates = if (backup.settings.mileageRates.isEmpty) current.mileageRates else backup.settings.mileageRates,
                // Colors picked on this phone stay as they are.
                categoryColors = current.categoryColors,
                accentColor = current.accentColor,
                passenger = current.passenger,
            )
        }
    }

    /** Adds [drives] from [backup] under new ids, each with its route. */
    private suspend fun insertDrives(
        drives: List<DriveEntity>,
        backup: MileTrackBackupFile,
        onProgress: (Int, Int) -> Unit,
    ) {
        val routes = backup.routePoints.groupBy { it.driveId }
        onProgress(0, drives.size)
        drives.forEachIndexed { i, drive ->
            val newId = driveDao.insert(drive.copy(id = 0))
            routes[drive.id]?.let { repository.restoreRoutes(it, mapOf(drive.id to newId)) }
            onProgress(i + 1, drives.size)
        }
    }

    suspend fun saveReportCsvToFolder(fromMillis: Long, toMillis: Long, label: String): Result<String> {
        val folder = requireWritableFolder() ?: return Result.failure(IllegalStateException("No backup folder"))
        return reports.writeAdHocCsvToReports(folder, fromMillis, toMillis, label)
    }

    suspend fun saveMonthlySummaryCsv(month: YearMonth = YearMonth.now().minusMonths(1)): Result<String> {
        val folder = requireWritableFolder() ?: return Result.failure(IllegalStateException("No backup folder"))
        return reports.writeMonthlyToFolder(folder, month)
    }

    suspend fun saveYearlySummaryCsv(year: Year = Year.now().minusYears(1)): Result<String> {
        val folder = requireWritableFolder() ?: return Result.failure(IllegalStateException("No backup folder"))
        return reports.writeYearlyToFolder(folder, year)
    }

    suspend fun runAutoMonthlyReportsWithCatchUp(): Result<Int> {
        val cfg = backupSettings.settings.first()
        if (!cfg.autoMonthlyReport) return Result.success(0)
        val folder = requireWritableFolder()
            ?: return Result.failure(IllegalStateException("No backup folder"))
        val priorMonth = YearMonth.from(LocalDate.now().minusMonths(1))
        val start = cfg.lastAutoReportedYearMonth?.let { YearMonth.parse(it).plusMonths(1) } ?: priorMonth
        if (start.isAfter(priorMonth)) {
            return Result.success(0)
        }
        var count = 0
        var month = start
        while (!month.isAfter(priorMonth)) {
            reports.writeMonthlyToFolder(folder, month).getOrThrow()
            count++
            month = month.plusMonths(1)
        }
        backupSettings.update { it.copy(lastAutoReportedYearMonth = priorMonth.toString()) }
        return Result.success(count)
    }

    suspend fun runAutoYearlyReportIfNeeded(): Result<String?> {
        val cfg = backupSettings.settings.first()
        if (!cfg.autoYearlyReport) return Result.success(null)
        val folder = requireWritableFolder()
            ?: return Result.failure(IllegalStateException("No backup folder"))
        val priorYear = Year.now().minusYears(1)
        if (cfg.lastAutoYearlyReported != null && cfg.lastAutoYearlyReported >= priorYear.value) {
            return Result.success(null)
        }
        val name = reports.writeYearlyToFolder(folder, priorYear).getOrThrow()
        backupSettings.update { it.copy(lastAutoYearlyReported = priorYear.value) }
        return Result.success(name)
    }

    suspend fun runScheduledReports(): Result<Unit> = runCatching {
        runAutoMonthlyReportsWithCatchUp().getOrThrow()
        runAutoYearlyReportIfNeeded().getOrThrow()
    }

    suspend fun resolvedStoragePaths(treeUri: String): MileTrackStoragePaths {
        val rootNames = saf.listRootChildNames(treeUri)
        return BackupFolderLayout.resolve(rootNames)
    }

    private suspend fun requireWritableFolder(): String? {
        val folder = backupSettings.settings.first().backupFolderUri ?: return null
        if (!saf.treeWritable(folder)) return null
        return folder
    }
}