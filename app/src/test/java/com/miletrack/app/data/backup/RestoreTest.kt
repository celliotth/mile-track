package com.miletrack.app.data.backup

import androidx.test.core.app.ApplicationProvider
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.local.DrivePointEntity
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.backup.BackupCodec
import com.miletrack.app.domain.backup.MileTrackBackupFile
import com.miletrack.app.domain.backup.RestoreMode
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.screenshots.ScreenshotApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = ScreenshotApp::class)
class RestoreTest {
    private val app get() = ApplicationProvider.getApplicationContext<ScreenshotApp>()
    private val drives get() = app.database.driveDao()

    @Before
    fun empty() = runBlocking { withContext(Dispatchers.IO) { app.database.clearAllTables() } }

    private fun drive(id: Long, miles: Double = id.toDouble(), ruleId: Long? = null) = DriveEntity(
        id = id, startTimeMillis = id * 1000, endTimeMillis = id * 1000 + 500,
        startLatitude = 1.0, startLongitude = 2.0, endLatitude = 3.0, endLongitude = 4.0,
        startAddress = "A", endAddress = "B", distanceMiles = miles,
        category = DriveCategory.BUSINESS, appliedRuleId = ruleId,
    )

    private fun backup(vararg trips: DriveEntity) = MileTrackBackupFile(
        exportedAtMillis = 1, appVersion = "test", drives = trips.toList(),
        // Ids with gaps, as on a phone where places were deleted.
        places = listOf(PlaceEntity(id = 40, name = "Office", latitude = 1.0, longitude = 2.0, category = DriveCategory.BUSINESS)),
        rules = listOf(RuleEntity(70, 40, RuleAnchor.END, DriveCategory.BUSINESS, 200.0)),
        settings = UserSettings(),
        routePoints = trips.flatMap { t -> List(3) { DrivePointEntity(driveId = t.id, timestampMillis = it.toLong(), latitude = 1.0, longitude = 2.0) } },
    )

    @Test
    fun replaceCountsEveryTripAndKeepsLinks() = runBlocking {
        drives.insert(drive(999))
        val seen = mutableListOf<Pair<Int, Int>>()
        val json = BackupCodec.encode(backup(drive(5, ruleId = 70), drive(6), drive(9)))
        val added = app.backupManager.restore(json, RestoreMode.REPLACE) { done, total -> seen += done to total }

        assertEquals(RestoreCounts(3, 1), added)
        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3, 3 to 3), seen)
        val now = drives.getBetween(0, Long.MAX_VALUE)
        assertEquals(listOf(5.0, 6.0, 9.0), now.map { it.distanceMiles })
        now.forEach { assertEquals(3, app.database.drivePointDao().getForDrive(it.id).size) }
        val rule = app.database.ruleDao().getAll().single()
        val place = app.database.placeDao().getAll().single()
        assertEquals(place.id, rule.placeId)
        assertEquals(DriveCategory.BUSINESS, place.category)
        assertEquals(rule.id, now.first().appliedRuleId)
    }

    /** The backup's own settings, minus what this phone set that the backup never had. */
    @Test
    fun replaceKeepsRatesTheBackupDoesNotHave() = runBlocking {
        val here = MileageRates.of(DriveCategory.BUSINESS to 0.5)
        app.settingsRepository.update { it.copy(mileageRates = here) }
        app.backupManager.restore(BackupCodec.encode(backup(drive(5))), RestoreMode.REPLACE)
        assertEquals(here, app.settingsRepository.settings.first().mileageRates)
        val theirs = MileageRates.of(DriveCategory.VOLUNTEER to 0.2)
        val withRates = backup(drive(5)).copy(settings = UserSettings(mileageRates = theirs))
        app.backupManager.restore(BackupCodec.encode(withRates), RestoreMode.REPLACE)
        assertEquals(theirs, app.settingsRepository.settings.first().mileageRates)
    }

    /** "Total miles only" also covers the reports that are saved by themselves every month and year. */
    @Test
    fun milesOnlyLeavesAmountsOutOfSavedReports() = runBlocking {
        drives.insert(drive(5))
        app.settingsRepository.update { it.copy(mileageRates = MileageRates.of(DriveCategory.BUSINESS to 0.5), amountsOnReports = true) }
        assertTrue(app.repository.exportCsv(0, Long.MAX_VALUE).contains("Business amount"))
        app.settingsRepository.update { it.copy(amountsOnReports = false) }
        val csv = app.repository.exportCsv(0, Long.MAX_VALUE)
        assertTrue(csv.contains("Business miles,5.00"))
        assertTrue("amount" !in csv.lowercase())
    }

    @Test
    fun mergeCountsOnlyMissingTrips() = runBlocking {
        drives.insert(drive(5))
        val seen = mutableListOf<Pair<Int, Int>>()
        val json = BackupCodec.encode(backup(drive(5), drive(6)))
        val added = app.backupManager.restore(json, RestoreMode.MERGE) { done, total -> seen += done to total }
        assertEquals(RestoreCounts(1, 1), added)
        assertEquals(listOf(0 to 1, 1 to 1), seen)
        assertEquals(2, drives.getBetween(0, Long.MAX_VALUE).size)
    }

    /** After a reinstall ids start again at 1, so a new row can share an id with one in the backup. */
    @Test
    fun mergeAddsPlacesAndTripsWhoseIdsBelongToSomethingElseNow() = runBlocking {
        drives.insert(drive(5).copy(startTimeMillis = 900_000, endTimeMillis = 901_000))
        app.database.placeDao().insert(PlaceEntity(id = 40, name = "Gym", latitude = 8.0, longitude = 9.0))
        val added = app.backupManager.restore(BackupCodec.encode(backup(drive(5))), RestoreMode.MERGE)
        assertEquals(RestoreCounts(1, 1), added)
        val places = app.database.placeDao().getAll()
        assertEquals(setOf("Gym", "Office"), places.map { it.name }.toSet())
        assertEquals(DriveCategory.BUSINESS, places.single { it.name == "Office" }.category)
        assertEquals(places.single { it.name == "Office" }.id, app.database.ruleDao().getAll().single().placeId)
    }

    /** A rule in the backup can share its id with another rule here, so trips follow the rule itself. */
    @Test
    fun mergedTripsPointAtTheirOwnRule() = runBlocking {
        val gym = app.database.placeDao().insert(PlaceEntity(name = "Gym", latitude = 8.0, longitude = 9.0))
        app.database.ruleDao().insert(RuleEntity(70, gym, RuleAnchor.END, DriveCategory.PERSONAL, 200.0))
        val json = BackupCodec.encode(backup(drive(5, ruleId = 70), drive(6, ruleId = 71)))
        app.backupManager.restore(json, RestoreMode.MERGE)
        val office = app.database.ruleDao().getAll().single { it.placeId != gym }
        val now = drives.getBetween(0, Long.MAX_VALUE).associate { it.distanceMiles to it.appliedRuleId }
        assertEquals(mapOf(5.0 to office.id, 6.0 to null), now)
    }

    @Test
    fun mergeLeavesRenamedMovedAndEditedRowsAlone() = runBlocking {
        drives.insert(drive(5, miles = 12.5))
        app.database.placeDao().insert(PlaceEntity(id = 40, name = "Head office", latitude = 1.0, longitude = 2.0))
        val json = BackupCodec.encode(backup(drive(5)))
        assertEquals(RestoreCounts(0, 0), app.backupManager.restore(json, RestoreMode.MERGE))
        app.database.placeDao().insert(PlaceEntity(id = 40, name = "Office", latitude = 1.1, longitude = 2.1))
        assertEquals(RestoreCounts(0, 0), app.backupManager.restore(json, RestoreMode.MERGE))
        assertEquals(12.5, drives.getBetween(0, Long.MAX_VALUE).single().distanceMiles, 0.0)
    }

    @Test
    fun safetyCopyBringsBackLostPlacesAndOlderCopiesAreCounted() = runBlocking {
        File(app.filesDir, "safety-copies").deleteRecursively()
        val safety = SafetyCopies(app, app.backupManager)
        app.database.placeDao().insert(PlaceEntity(name = "Home", latitude = 1.0, longitude = 2.0))
        safety.takeNow()
        val copy = safety.list().single()
        assertEquals(1, copy.placeCount)

        // The name used before places were counted.
        val old = File(copy.file.parentFile, "copy-${copy.takenAtMillis}-0.json")
        assertTrue(copy.file.renameTo(old))
        assertNull(safety.list().single().placeCount)
        assertEquals(1, safety.withPlaceCount(safety.list().single()).placeCount)

        withContext(Dispatchers.IO) { app.database.clearAllTables() }
        assertEquals(RestoreCounts(0, 1), safety.restoreMissing(safety.list().single()) { _, _ -> })
        assertEquals("Home", app.database.placeDao().getAll().single().name)
    }

    /** Copies made before places were counted must not be thrown away as if they held none. */
    @Test
    fun theOldCopyWithTheMostPlacesIsKept() = runBlocking {
        val dir = File(app.filesDir, "safety-copies").apply { deleteRecursively(); mkdirs() }
        val old = File(dir, "copy-1000-0.json")
        old.writeText(BackupCodec.encode(backup()))
        val safety = SafetyCopies(app, app.backupManager)
        drives.insert(drive(5))
        repeat(14) { File(dir, "copy-${2000 + it}-1-0.json").writeText("{}") }
        safety.takeNow()
        assertTrue(old.exists())
        assertEquals(13, safety.list().size)
    }

    @Test
    fun aPlaceChangeMakesACopyDueEvenAfterAnUncountedOne() = runBlocking {
        val dir = File(app.filesDir, "safety-copies").apply { deleteRecursively(); mkdirs() }
        File(dir, "copy-${System.currentTimeMillis()}-0.json").writeText(BackupCodec.encode(backup()))
        val safety = SafetyCopies(app, app.backupManager)
        app.database.placeDao().insert(PlaceEntity(name = "Office", latitude = 1.0, longitude = 2.0))
        safety.takeIfDue()
        assertEquals(1, safety.list().size)
        app.database.placeDao().insert(PlaceEntity(name = "Home", latitude = 5.0, longitude = 6.0))
        safety.takeIfDue()
        assertEquals(listOf(2, null), safety.list().map { it.placeCount })
    }

    @Test
    fun replaceThatStopsPartWayLeavesThePhoneAsItWas() = runBlocking {
        drives.insert(drive(999))
        val json = BackupCodec.encode(backup(drive(5), drive(6)))
        val result = runCatching {
            app.backupManager.restore(json, RestoreMode.REPLACE) { done, _ -> if (done == 1) error("stopped") }
        }
        assertTrue(result.isFailure)
        assertEquals(listOf(999L), drives.getBetween(0, Long.MAX_VALUE).map { it.id })
    }

    @Test
    fun runnerShowsProgressUntilDoneAndCannotBeClosedEarly() = runBlocking {
        val runner = RestoreRunner(CoroutineScope(Dispatchers.Default))
        val gate = CompletableDeferred<Unit>()
        runner.start { onProgress ->
            onProgress(2, 4)
            gate.await()
            RestoreCounts(4, 2)
        }
        runner.state.first { it == RestoreState.Adding(2, 4) }
        runner.dismiss()
        runner.start { RestoreCounts(99) } // A second restore while one runs is ignored.
        assertEquals(RestoreState.Adding(2, 4), runner.state.value)
        gate.complete(Unit)
        assertEquals(RestoreState.Finished(4, 2), runner.state.first { it is RestoreState.Finished })
        runner.dismiss()
        assertNull(runner.state.value)
    }

    @Test
    fun runnerReportsAFileItCannotRead() = runBlocking {
        val runner = RestoreRunner(CoroutineScope(Dispatchers.Default))
        runner.start { onProgress -> app.backupManager.restore("not a backup", RestoreMode.REPLACE, onProgress) }
        assertEquals(RestoreState.Failed, runner.state.first { it is RestoreState.Failed })
    }
}
