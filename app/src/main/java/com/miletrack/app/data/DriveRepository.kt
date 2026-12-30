package com.miletrack.app.data

import com.miletrack.app.data.geocode.AddressGeocoder
import com.miletrack.app.data.local.DriveDao
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.local.DrivePointDao
import com.miletrack.app.data.local.DrivePointEntity
import com.miletrack.app.data.local.OdometerDao
import com.miletrack.app.data.local.OdometerReadingEntity
import com.miletrack.app.domain.backup.MileTrackBackupFile
import com.miletrack.app.domain.detection.TripJoinPolicy
import com.miletrack.app.domain.detection.PlaceCircle
import com.miletrack.app.domain.detection.RoadTripPolicy
import com.miletrack.app.domain.detection.TripLeg
import com.miletrack.app.domain.geocode.GeoDistance
import com.miletrack.app.domain.model.MileageRateResolver
import com.miletrack.app.data.local.PlaceDao
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleDao
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.domain.detection.CompletedDrive
import com.miletrack.app.domain.entitlements.EntitlementManager
import com.miletrack.app.domain.entitlements.PremiumFeature
import com.miletrack.app.domain.export.CsvDriveRow
import com.miletrack.app.domain.export.CsvExporter
import com.miletrack.app.domain.reporting.DashboardAggregator
import com.miletrack.app.domain.reporting.DashboardData
import com.miletrack.app.domain.reporting.PeriodRangeCalculator
import com.miletrack.app.domain.reporting.ReportingPeriod
import com.miletrack.app.domain.miles.MilesSuggester
import com.miletrack.app.domain.miles.MilesSuggestion
import com.miletrack.app.domain.miles.PastTrip
import com.miletrack.app.domain.miles.TripEdits
import com.miletrack.app.domain.miles.TripPoint
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.domain.rules.ClassificationRule
import com.miletrack.app.domain.places.CategorySuggestion
import com.miletrack.app.domain.places.PlaceCategory
import com.miletrack.app.domain.rules.NamedPlace
import com.miletrack.app.domain.rules.RuleMatchInput
import com.miletrack.app.domain.rules.RuleSuggestion
import com.miletrack.app.domain.rules.RulesEngine
import com.miletrack.app.domain.rules.WorkHoursConfig
import com.miletrack.app.domain.split.RoutePoint
import com.miletrack.app.domain.split.TripSplit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

class DriveRepository(
    private val driveDao: DriveDao,
    private val placeDao: PlaceDao,
    private val ruleDao: RuleDao,
    private val geocoder: AddressGeocoder,
    private val settingsRepository: UserSettingsRepository,
    private val drivePointDao: DrivePointDao,
    private val odometerDao: OdometerDao,
    private val rulesEngine: RulesEngine = RulesEngine(),
    private val entitlements: EntitlementManager = EntitlementManager(),
) {
    val drives: Flow<List<DriveEntity>> = driveDao.observeAll()
    val places: Flow<List<PlaceEntity>> = placeDao.observeAll()
    val rules: Flow<List<RuleEntity>> = ruleDao.observeAll()
    val odometerReadings: Flow<List<OdometerReadingEntity>> = odometerDao.observeAll()

    /** Business $/mile for each trip date, per the user's "use IRS rates" setting. */
    suspend fun rateResolver(): MileageRateResolver {
        val settings = settingsRepository.settings.first()
        return MileageRateResolver.from(settings.useIrsRates, settings.mileageRate)
    }

    /**
     * Saves a finished drive. [picked] is the category the user chose while driving: it beats rules,
     * work hours and marked places, and keeps the drive apart from a trip already sorted differently.
     */
    suspend fun saveCompletedDrive(completed: CompletedDrive, picked: DriveCategory? = null): SavedDrive {
        val startAddress = geocoder.resolve(completed.startLatitude, completed.startLongitude)
        val endAddress = geocoder.resolve(completed.endLatitude, completed.endLongitude)
        val settings = settingsRepository.settings.first()
        val places = placeDao.getAll().map { it.toNamed() }
        val rules = loadEnabledRules(places)
        val input = RuleMatchInput(
            completed.startLatitude,
            completed.startLongitude,
            completed.endLatitude,
            completed.endLongitude,
            completed.startTimeMillis,
            completed.endTimeMillis,
        )
        var category = DriveCategory.UNCLASSIFIED
        var ruleId: Long? = null
        if (entitlements.has(PremiumFeature.CLASSIFICATION_RULES)) {
            val (matched, id) = rulesEngine.matchRule(input, rules, places)
            if (matched != null) {
                category = matched
                ruleId = id
            }
        }
        val allPlaces = placeDao.getAll()
        // A place the user marked says more than the clock: leave those trips to be confirmed.
        val suggestion = suggestCategory(
            completed.startLatitude,
            completed.startLongitude,
            completed.endLatitude,
            completed.endLongitude,
            allPlaces,
        )
        val waitsForConfirming = ruleId == null && suggestion != null
        if (!waitsForConfirming && entitlements.has(PremiumFeature.WORK_HOURS_RULE) && settings.workHoursEnabled) {
            val workConfig = WorkHoursConfig(
                enabled = true,
                start = settings.workHoursStart,
                end = settings.workHoursEnd,
                zoneId = ZoneId.systemDefault(),
            )
            category = rulesEngine.applyWorkHours(category, completed.startTimeMillis, workConfig)
                ?: category
        }
        if (picked != null) {
            category = picked
            ruleId = null
        }
        val organization = organizationNear(allPlaces, completed.endLatitude, completed.endLongitude)
            ?: organizationNear(allPlaces, completed.startLatitude, completed.startLongitude)
            ?: ""

        // A short stop (gas, drive-thru) shouldn't split one trip into two.
        val previous = driveDao.getLatestEndingBefore(completed.startTimeMillis + 2 * 60_000L)
        // GPS dropped out mid-ride: join the pieces and count the straight line between them.
        val unseenMiles = if (previous != null && !previous.isManual) {
            TripJoinPolicy.unseenDrivingMiles(
                previousEndMillis = previous.endTimeMillis,
                previousEndLatitude = previous.endLatitude,
                previousEndLongitude = previous.endLongitude,
                nextStartMillis = completed.startTimeMillis,
                nextStartLatitude = completed.startLatitude,
                nextStartLongitude = completed.startLongitude,
                maxStopMillis = settings.joinStopsMinutes * 60_000L,
            )
        } else {
            0.0
        }
        val join = previous != null &&
            !previous.isManual &&
            !sortedDifferently(previous, picked) &&
            (
                unseenMiles > 0 || TripJoinPolicy.shouldJoin(
                    previousEndMillis = previous.endTimeMillis,
                    previousEndLatitude = previous.endLatitude,
                    previousEndLongitude = previous.endLongitude,
                    nextStartMillis = completed.startTimeMillis,
                    nextStartLatitude = completed.startLatitude,
                    nextStartLongitude = completed.startLongitude,
                    maxStopMillis = settings.joinStopsMinutes * 60_000L,
                ) ||
                    // A longer gas/snack stop on a road trip shouldn't split it either.
                    (
                        settings.joinRoadTrips &&
                            RoadTripPolicy.shouldAutoJoin(
                                previous = previous.toTripLeg(),
                                next = completed.toTripLeg(),
                                places = allPlaces.map { it.toPlaceCircle() },
                            )
                        )
                )
        // A quick hop around town between two road trip legs (gas, then food next door) joins too:
        // fold the hop into the leg before it, then join this leg onto that.
        val bridgeTo = if (!join && previous != null && !previous.isManual && settings.joinRoadTrips &&
            !sortedDifferently(previous, picked)
        ) {
            driveDao.getLatestEndingBefore(previous.startTimeMillis + 2 * 60_000L)
                ?.takeIf { it.id != previous.id && !it.isManual && !sortedDifferently(it, picked) }
                ?.takeIf { before ->
                    RoadTripPolicy.shouldAutoBridge(
                        before = before.toTripLeg(),
                        hop = previous.toTripLeg(),
                        next = completed.toTripLeg(),
                        places = allPlaces.map { it.toPlaceCircle() },
                    )
                }
        } else {
            null
        }
        if (bridgeTo != null && previous != null) {
            mergeDrives(bridgeTo.id, previous.id)
            val target = driveDao.getById(bridgeTo.id)
            if (target != null) return joinOnto(target, completed, endAddress, category, ruleId, organization, allPlaces, picked = picked)
        }
        if (join && previous != null) {
            return joinOnto(previous, completed, endAddress, category, ruleId, organization, allPlaces, unseenMiles, picked)
        }
        val entity = DriveEntity(
            startTimeMillis = completed.startTimeMillis,
            endTimeMillis = completed.endTimeMillis,
            startLatitude = completed.startLatitude,
            startLongitude = completed.startLongitude,
            endLatitude = completed.endLatitude,
            endLongitude = completed.endLongitude,
            startAddress = startAddress,
            endAddress = endAddress,
            distanceMiles = completed.distanceMiles,
            category = category,
            appliedRuleId = ruleId,
            organization = organization,
        )
        val id = driveDao.insert(entity)
        savePath(id, completed)
        maybeSuggestRules()
        return SavedDrive(
            id = id,
            distanceMiles = completed.distanceMiles,
            category = category,
            joinedPrevious = false,
            suggestion = suggestion.takeIf { category == DriveCategory.UNCLASSIFIED },
        )
    }


    /** The user just picked a category that isn't the one [trip] already has. */
    private fun sortedDifferently(trip: DriveEntity, picked: DriveCategory?): Boolean =
        picked != null && trip.category != DriveCategory.UNCLASSIFIED && trip.category != picked

    private suspend fun joinOnto(
        previous: DriveEntity,
        completed: CompletedDrive,
        endAddress: String,
        category: DriveCategory,
        ruleId: Long?,
        organization: String,
        places: List<PlaceEntity>,
        unseenMiles: Double = 0.0,
        picked: DriveCategory? = null,
    ): SavedDrive {
        val keepPreviousCategory = previous.category != DriveCategory.UNCLASSIFIED
        // Either leg can touch a marked place; without a rule, the whole trip then waits for the user.
        val suggestion = suggestCategory(
            previous.startLatitude,
            previous.startLongitude,
            completed.endLatitude,
            completed.endLongitude,
            places,
        )
        val legCategory = if (picked == null && ruleId == null && suggestion != null) DriveCategory.UNCLASSIFIED else category
        val joined = previous.copy(
            endTimeMillis = maxOf(previous.endTimeMillis, completed.endTimeMillis),
            endLatitude = completed.endLatitude,
            endLongitude = completed.endLongitude,
            endAddress = endAddress,
            distanceMiles = previous.distanceMiles + unseenMiles + completed.distanceMiles,
            recordedMiles = previous.recordedMiles?.let { it + unseenMiles + completed.distanceMiles },
            category = if (keepPreviousCategory) previous.category else legCategory,
            appliedRuleId = if (keepPreviousCategory) previous.appliedRuleId else ruleId,
            organization = previous.organization.ifBlank { organization },
        )
        driveDao.update(joined)
        savePath(previous.id, completed)
        return SavedDrive(
            id = joined.id,
            distanceMiles = joined.distanceMiles,
            category = joined.category,
            joinedPrevious = true,
            suggestion = suggestion.takeIf { joined.category == DriveCategory.UNCLASSIFIED },
        )
    }

    /** What the marked places say about a trip, or null without LocalMiles Pro. */
    private fun suggestCategory(
        startLatitude: Double,
        startLongitude: Double,
        endLatitude: Double,
        endLongitude: Double,
        places: List<PlaceEntity>,
    ): CategorySuggestion? =
        if (entitlements.has(PremiumFeature.PLACE_CATEGORIES)) {
            PlaceCategory.suggest(startLatitude, startLongitude, endLatitude, endLongitude, places)
        } else {
            null
        }

    private suspend fun savePath(driveId: Long, completed: CompletedDrive) {
        if (completed.path.size < 2) return
        drivePointDao.insertAll(
            completed.path.map {
                DrivePointEntity(
                    driveId = driveId,
                    timestampMillis = it.timestampMillis,
                    latitude = it.latitude,
                    longitude = it.longitude,
                )
            },
        )
    }

    private fun organizationNear(places: List<PlaceEntity>, lat: Double, lng: Double): String? =
        places.asSequence()
            .filter { it.organization.isNotBlank() }
            .map { it to GeoDistance.metersBetween(lat, lng, it.latitude, it.longitude) }
            .filter { (place, meters) -> meters <= place.radiusMeters }
            .minByOrNull { it.second }
            ?.first
            ?.organization

    suspend fun distinctOrganizations(): List<String> {
        val fromTrips = driveDao.distinctOrganizations()
        val fromPlaces = placeDao.getAll().map { it.organization }.filter { it.isNotBlank() }
        return (fromTrips + fromPlaces).distinct().sorted()
    }

    suspend fun unclassifiedCount(): Int = driveDao.countByCategory(DriveCategory.UNCLASSIFIED.name)

    suspend fun addOdometerReading(timestampMillis: Long, reading: Double, note: String) {
        odometerDao.insert(OdometerReadingEntity(timestampMillis = timestampMillis, reading = reading, note = note.trim()))
    }

    suspend fun deleteOdometerReading(id: Long) = odometerDao.deleteById(id)

    suspend fun allOdometerReadings(): List<OdometerReadingEntity> = odometerDao.getAll()

    suspend fun allRoutePoints(): List<DrivePointEntity> = drivePointDao.getAll()

    /**
     * Restores route points from a backup. [driveIdMap] maps the drive ids in the backup to the
     * ids the drives received when re-inserted; points for unknown drives are dropped.
     */
    suspend fun restoreRoutes(points: List<DrivePointEntity>, driveIdMap: Map<Long, Long>) {
        val byDrive = points.groupBy { it.driveId }
        for ((oldId, drivePoints) in byDrive) {
            val newId = driveIdMap[oldId] ?: continue
            drivePointDao.deleteForDrive(newId)
            drivePointDao.insertAll(drivePoints.map { it.copy(id = 0, driveId = newId) })
        }
    }

    suspend fun restoreOdometer(readings: List<OdometerReadingEntity>, replace: Boolean) {
        if (replace) odometerDao.deleteAll()
        val existing = odometerDao.getAll().map { it.timestampMillis to it.reading }.toSet()
        for (r in readings) {
            if ((r.timestampMillis to r.reading) in existing) continue
            odometerDao.insert(r.copy(id = 0))
        }
    }

    /**
     * One CSV for [year] combining this phone's trips with another phone's backup file, without
     * importing anything. Trips that appear in both (same start time and distance) are listed once.
     */
    suspend fun combinedYearCsv(otherBackup: MileTrackBackupFile, year: Int, use24HourTime: Boolean): String {
        val zone = ZoneId.systemDefault()
        val from = java.time.Year.of(year).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = java.time.Year.of(year + 1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val mine = driveDao.getBetween(from, to)
        val seen = mine.map { it.startTimeMillis to Math.round(it.distanceMiles * 100) }.toHashSet()
        val theirs = otherBackup.drives
            .filter { it.startTimeMillis in from until to }
            .filter { (it.startTimeMillis to Math.round(it.distanceMiles * 100)) !in seen }
        val mark = marksEditedTrips()
        val rows = mine.map { it.toCsvRow("This phone", mark) } + theirs.map { it.toCsvRow("Other phone", mark) }
        return CsvExporter(zone, rateResolver(), use24HourTime).export(rows).csv
    }

    /** The recorded GPS trail for a drive, oldest first. Empty for manual or pre-v19 drives. */
    suspend fun getRoute(driveId: Long): List<DrivePointEntity> = drivePointDao.getForDrive(driveId)

    suspend fun deleteAllRoutes() = drivePointDao.deleteAll()

    suspend fun deleteAllOdometer() = odometerDao.deleteAll()

    suspend fun updateCategory(driveId: Long, category: DriveCategory, organization: String? = null) {
        val drive = driveDao.getById(driveId) ?: return
        driveDao.update(
            drive.copy(
                category = category,
                appliedRuleId = null,
                organization = organization?.trim() ?: drive.organization,
            ),
        )
        maybeSuggestRules()
    }

    suspend fun upsertManual(drive: DriveEntity): Long {
        return if (drive.id == 0L) {
            driveDao.insert(drive.copy(isManual = true))
        } else {
            // Editing a tracked trip's details doesn't turn it into a hand-entered one.
            val before = driveDao.getById(drive.id)
            val saved = drive.copy(isManual = before?.isManual ?: true)
            driveDao.update(if (before != null) TripEdits.mark(before, saved) else saved)
            drive.id
        }
    }

    suspend fun mergeDrives(firstId: Long, secondId: Long) {
        val a = driveDao.getById(firstId) ?: return
        val b = driveDao.getById(secondId) ?: return
        val merged = a.copy(
            startTimeMillis = minOf(a.startTimeMillis, b.startTimeMillis),
            endTimeMillis = maxOf(a.endTimeMillis, b.endTimeMillis),
            startLatitude = if (a.startTimeMillis <= b.startTimeMillis) a.startLatitude else b.startLatitude,
            startLongitude = if (a.startTimeMillis <= b.startTimeMillis) a.startLongitude else b.startLongitude,
            endLatitude = if (a.endTimeMillis >= b.endTimeMillis) a.endLatitude else b.endLatitude,
            endLongitude = if (a.endTimeMillis >= b.endTimeMillis) a.endLongitude else b.endLongitude,
            startAddress = if (a.startTimeMillis <= b.startTimeMillis) a.startAddress else b.startAddress,
            endAddress = if (a.endTimeMillis >= b.endTimeMillis) a.endAddress else b.endAddress,
            distanceMiles = a.distanceMiles + b.distanceMiles,
            edited = a.edited || b.edited,
            recordedMiles = if (a.recordedMiles == null && b.recordedMiles == null) null else a.milesRecorded + b.milesRecorded,
            organization = a.organization.ifBlank { b.organization },
            // Joining two tracked trips keeps it a tracked trip, so later stops can still auto-join.
            isManual = a.isManual || b.isManual,
        )
        drivePointDao.reassign(fromDriveId = b.id, toDriveId = a.id)
        driveDao.delete(b)
        driveDao.update(merged)
    }

    /**
     * Splits a recorded trip at route point [index] into two trips: the first ends there and the
     * second starts there, each keeping its part of the route. Miles divide by route distance.
     * Returns the new (second) trip's id, or null if the trip can't be split.
     */
    suspend fun splitDrive(driveId: Long, index: Int): Long? {
        val drive = driveDao.getById(driveId) ?: return null
        val points = drivePointDao.getForDrive(driveId)
        val route = points.map { RoutePoint(it.latitude, it.longitude, it.timestampMillis) }
        if (!TripSplit.canSplit(route) || index !in TripSplit.splitRange(route)) return null
        val plan = TripSplit.preview(route, index, drive.distanceMiles)
        val recorded = drive.recordedMiles?.let { TripSplit.preview(route, index, it) }
        val at = points[index]
        val splitAddress = geocoder.resolve(at.latitude, at.longitude)
        val second = drive.copy(
            id = 0,
            startTimeMillis = at.timestampMillis,
            startLatitude = at.latitude,
            startLongitude = at.longitude,
            startAddress = splitAddress,
            distanceMiles = plan.secondMiles,
            recordedMiles = recorded?.secondMiles,
            isManual = true,
        )
        val secondId = driveDao.insert(second)
        // Points after the split move to the new trip; the split point itself belongs to both.
        drivePointDao.reassignAfter(driveId, secondId, at.timestampMillis)
        drivePointDao.insertAll(listOf(at.copy(id = 0, driveId = secondId)))
        driveDao.update(
            drive.copy(
                endTimeMillis = at.timestampMillis,
                endLatitude = at.latitude,
                endLongitude = at.longitude,
                endAddress = splitAddress,
                distanceMiles = plan.firstMiles,
                recordedMiles = recorded?.firstMiles,
                isManual = true,
            ),
        )
        return secondId
    }

    /** A deleted trip and its route, kept so Undo can put it back exactly. */
    data class DeletedDrive(val drive: DriveEntity, val points: List<DrivePointEntity>)

    suspend fun deleteDriveUndoable(id: Long): DeletedDrive? {
        val drive = driveDao.getById(id) ?: return null
        val points = drivePointDao.getForDrive(id)
        deleteDrive(id)
        return DeletedDrive(drive, points)
    }

    suspend fun undoDelete(deleted: DeletedDrive) {
        driveDao.insert(deleted.drive)
        if (deleted.points.isNotEmpty()) drivePointDao.insertAll(deleted.points)
    }

    /**
     * Joins several trips into the first one, in order, e.g. the legs of one road trip. Always
     * finishes once started, so leaving the screen halfway can't leave a trip half merged.
     */
    suspend fun mergeAll(ids: List<Long>) {
        if (ids.size < 2) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            val first = ids.first()
            for (id in ids.drop(1)) mergeDrives(first, id)
        }
    }

    /** Trips that look like one split road trip, newest group first, for one-tap merge offers. */
    suspend fun roadTripSuggestions(drives: List<DriveEntity>, dismissedPairs: Set<String>): List<List<DriveEntity>> {
        val byId = drives.associateBy { it.id }
        val places = placeDao.getAll().map { it.toPlaceCircle() }
        // Never offer to re-join trips the user typed in or split apart on purpose.
        val blocked = drives.sortedBy { it.startTimeMillis }.zipWithNext()
            .filter { (a, b) -> a.isManual || b.isManual }
            .map { (a, b) -> RoadTripPolicy.pairKey(a.id, b.id) }
        return RoadTripPolicy.suggestionGroups(drives.map { it.toTripLeg() }, places, dismissedPairs + blocked)
            .map { group -> group.mapNotNull { byId[it] } }
            .sortedByDescending { group -> group.first().startTimeMillis }
    }

    suspend fun deleteDrive(id: Long) {
        drivePointDao.deleteForDrive(id)
        driveDao.deleteById(id)
    }

    suspend fun getDrive(id: Long): DriveEntity? = driveDao.getById(id)

    suspend fun savePlace(place: PlaceEntity): Long = placeDao.insert(place)

    /** Saves changes to an existing place; its rules keep working, using the new radius. */
    suspend fun updatePlace(place: PlaceEntity) {
        placeDao.update(place)
        for (rule in ruleDao.getAll().filter { it.placeId == place.id }) {
            ruleDao.update(rule.copy(radiusMeters = place.radiusMeters))
        }
    }

    /** Deletes a place and the classification rules that point at it. */
    suspend fun deletePlace(place: PlaceEntity) {
        ruleDao.deleteForPlace(place.id)
        placeDao.delete(place)
    }

    suspend fun exportCsv(fromMillis: Long, toMillis: Long, use24HourTime: Boolean = true): String {
        val mark = marksEditedTrips()
        val rows = driveDao.getBetween(fromMillis, toMillis).map { it.toCsvRow(markEdited = mark) }
        return CsvExporter(ZoneId.systemDefault(), rateResolver(), use24HourTime).export(rows).csv
    }

    /** Whether reports put a * on trips changed by hand (Settings, Backup and reports). */
    suspend fun marksEditedTrips(): Boolean = settingsRepository.settings.first().markEditedTrips

    /**
     * Miles to suggest once a trip's start or end address was corrected, or null when there is
     * nothing sensible to suggest. [driveId] is null for a trip being typed in.
     */
    suspend fun suggestMiles(driveId: Long?, start: TripPoint, end: TripPoint): MilesSuggestion? {
        val drive = driveId?.let { driveDao.getById(it) }
        val route = driveId?.let { drivePointDao.getForDrive(it) }.orEmpty()
            .map { RoutePoint(it.latitude, it.longitude, it.timestampMillis) }
            .ifEmpty {
                // A tracked trip without its map line still has the two ends it recorded.
                if (drive == null || drive.isManual || drive.edited) {
                    emptyList()
                } else {
                    listOf(
                        RoutePoint(drive.startLatitude, drive.startLongitude, drive.startTimeMillis),
                        RoutePoint(drive.endLatitude, drive.endLongitude, drive.endTimeMillis),
                    )
                }
            }
        // Only miles the phone measured itself: not typed-in trips or ones changed by hand.
        val past = driveDao.getBetween(0, Long.MAX_VALUE)
            .filter { it.id != driveId && !it.isManual && !it.edited }
            .map {
                PastTrip(
                    TripPoint(it.startLatitude, it.startLongitude),
                    TripPoint(it.endLatitude, it.endLongitude),
                    it.distanceMiles,
                )
            }
        return withContext(Dispatchers.Default) {
            MilesSuggester.suggest(route, drive?.milesRecorded ?: 0.0, start, end, past)
        }
    }

    /** Saved places reduced to what's needed to name a trip's start or end. */
    suspend fun placeLabels(): List<com.miletrack.app.domain.places.PlaceLabelCandidate> =
        placeDao.getAll().map {
            com.miletrack.app.domain.places.PlaceLabelCandidate(it.name, it.latitude, it.longitude, it.radiusMeters)
        }

    /** Trips in a range, oldest first, for building a report. */
    suspend fun drivesBetween(fromMillis: Long, toMillis: Long): List<DriveEntity> =
        driveDao.getBetween(fromMillis, toMillis).sortedBy { it.startTimeMillis }

    suspend fun dashboardForPeriod(period: ReportingPeriod, locale: Locale = Locale.getDefault()): DashboardData {
        val drives = driveDao.getBetween(period.fromMillis, period.toMillis)
        val previous = PeriodRangeCalculator.previousPeriod(period, locale)
        val prevDrives = driveDao.getBetween(previous.fromMillis, previous.toMillis)
        return DashboardAggregator.aggregate(period, drives, prevDrives, rateResolver(), locale, placeLabels())
    }

    suspend fun monthSummary(month: YearMonth): MonthSummary {
        val zone = ZoneId.systemDefault()
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val drives = driveDao.getBetween(from, to)
        var personal = 0.0
        var business = 0.0
        var unclassified = 0.0
        var volunteer = 0.0
        var businessDeduction = 0.0
        val rates = rateResolver()
        for (d in drives) {
            when (d.category) {
                DriveCategory.PERSONAL -> personal += d.distanceMiles
                DriveCategory.BUSINESS -> {
                    business += d.distanceMiles
                    businessDeduction += d.distanceMiles * rates.businessRate(d.startTimeMillis)
                }
                DriveCategory.VOLUNTEER -> volunteer += d.distanceMiles
                DriveCategory.UNCLASSIFIED -> unclassified += d.distanceMiles
            }
        }
        return MonthSummary(
            month = month,
            driveCount = drives.size,
            personalMiles = personal,
            businessMiles = business,
            unclassifiedMiles = unclassified,
            deductionEstimate = businessDeduction,
            volunteerMiles = volunteer,
            volunteerDeductionEstimate = volunteer * MileageRates.CHARITABLE_PER_MILE,
        )
    }

    suspend fun pendingRuleSuggestions(): List<RuleSuggestion> {
        if (!entitlements.has(PremiumFeature.RULE_SUGGESTIONS)) return emptyList()
        val places = placeDao.getAll().map { it.toNamed() }
        if (places.isEmpty()) return emptyList()
        val drives = driveDao.getBetween(0, System.currentTimeMillis()).filter {
            it.category != DriveCategory.UNCLASSIFIED
        }
        val history = drives.map {
            RuleMatchInput(
                it.startLatitude,
                it.startLongitude,
                it.endLatitude,
                it.endLongitude,
                it.startTimeMillis,
                it.endTimeMillis,
            )
        }
        val classifications = drives.map { it.category }
        return rulesEngine.suggestRules(history, classifications, places)
    }

    suspend fun acceptSuggestion(suggestion: RuleSuggestion) {
        ruleDao.insert(
            RuleEntity(
                placeId = suggestion.place.id,
                anchor = suggestion.anchor,
                category = suggestion.category,
                radiusMeters = suggestion.place.radiusMeters,
                enabled = true,
                suggested = false,
            ),
        )
    }

    /**
     * Adds a rule the user made by hand: trips that start or end at [placeId] get [category].
     * With [applyToPastTrips], unclassified trips already recorded there are classified too.
     * Returns how many past trips it classified.
     */
    suspend fun addRule(
        placeId: Long,
        anchor: RuleAnchor,
        category: DriveCategory,
        applyToPastTrips: Boolean,
    ): Int {
        val place = placeDao.getAll().firstOrNull { it.id == placeId }?.toNamed() ?: return 0
        val all = ruleDao.getAll()
        val existing = all.firstOrNull { it.placeId == placeId && it.anchor == anchor }
        // A "to or from" rule covers the place's separate start/end rules, so it replaces them.
        if (anchor == RuleAnchor.EITHER) {
            all.filter { it.placeId == placeId && it.anchor != RuleAnchor.EITHER }.forEach { ruleDao.delete(it) }
        }
        val entity = RuleEntity(
            id = existing?.id ?: 0,
            placeId = placeId,
            anchor = anchor,
            category = category,
            radiusMeters = place.radiusMeters,
            enabled = true,
            suggested = false,
        )
        val ruleId = ruleDao.insert(entity)
        if (!applyToPastTrips) return 0
        val rule = ClassificationRule(
            id = ruleId,
            placeId = placeId,
            placeName = place.name,
            anchor = anchor,
            category = category,
            radiusMeters = place.radiusMeters,
            enabled = true,
            suggested = false,
        )
        val unclassified = driveDao.getBetween(0, Long.MAX_VALUE)
            .filter { it.category == DriveCategory.UNCLASSIFIED }
        val byId = unclassified.associateBy { it.id }
        val ids = rulesEngine.drivesMatchingRule(
            rule,
            place,
            unclassified.map {
                it.id to RuleMatchInput(
                    it.startLatitude,
                    it.startLongitude,
                    it.endLatitude,
                    it.endLongitude,
                    it.startTimeMillis,
                    it.endTimeMillis,
                )
            },
        )
        ids.forEach { id ->
            byId[id]?.let { driveDao.update(it.copy(category = category, appliedRuleId = ruleId)) }
        }
        return ids.size
    }

    /**
     * Turns a place's matching "start at" + "end at" rules (same category) into one
     * "to or from" rule. Trips those rules classified point at the new rule. Returns how many merged.
     */
    suspend fun mergeStartEndRules(): Int {
        val rules = ruleDao.getAll()
        val merges = com.miletrack.app.domain.rules.RuleMerge.plan(
            rules.map {
                com.miletrack.app.domain.rules.RuleMerge.Item(it.id, it.placeId, it.anchor, it.category, it.enabled, it.suggested)
            },
        )
        if (merges.isEmpty()) return 0
        val byId = rules.associateBy { it.id }
        val drives = driveDao.getBetween(0, Long.MAX_VALUE)
        for (m in merges) {
            val newId = ruleDao.insert(
                RuleEntity(
                    placeId = m.placeId,
                    anchor = RuleAnchor.EITHER,
                    category = m.category,
                    radiusMeters = m.replaces.maxOf { byId.getValue(it).radiusMeters },
                    enabled = m.enabled,
                    suggested = m.suggested,
                ),
            )
            drives.filter { it.appliedRuleId in m.replaces }
                .forEach { driveDao.update(it.copy(appliedRuleId = newId)) }
            m.replaces.forEach { id -> byId[id]?.let { ruleDao.delete(it) } }
        }
        return merges.size
    }

    suspend fun setRuleEnabled(rule: RuleEntity, enabled: Boolean) {
        ruleDao.update(rule.copy(enabled = enabled, suggested = false))
    }

    suspend fun deleteRule(rule: RuleEntity) {
        ruleDao.delete(rule)
    }

    private suspend fun maybeSuggestRules() {
        val suggestions = pendingRuleSuggestions()
        val existing = ruleDao.getAll()
        for (s in suggestions) {
            val duplicate = existing.any {
                // Any rule already about this place and category covers the suggestion.
                it.placeId == s.place.id && it.category == s.category
            }
            if (!duplicate) {
                ruleDao.insert(
                    RuleEntity(
                        placeId = s.place.id,
                        anchor = s.anchor,
                        category = s.category,
                        radiusMeters = s.place.radiusMeters,
                        enabled = false,
                        suggested = true,
                    ),
                )
            }
        }
    }

    private suspend fun loadEnabledRules(places: List<NamedPlace>): List<ClassificationRule> {
        val placeMap = places.associateBy { it.id }
        return ruleDao.getAll().mapNotNull { rule ->
            val place = placeMap[rule.placeId] ?: return@mapNotNull null
            ClassificationRule(
                id = rule.id,
                placeId = rule.placeId,
                placeName = place.name,
                anchor = rule.anchor,
                category = rule.category,
                radiusMeters = rule.radiusMeters,
                enabled = rule.enabled,
                suggested = rule.suggested,
            )
        }
    }
}

data class MonthSummary(
    val month: YearMonth,
    val driveCount: Int,
    val personalMiles: Double,
    val businessMiles: Double,
    val unclassifiedMiles: Double,
    val deductionEstimate: Double,
    val volunteerMiles: Double = 0.0,
    val volunteerDeductionEstimate: Double = 0.0,
)

/** Result of saving an automatically detected trip. */
data class SavedDrive(
    val id: Long,
    val distanceMiles: Double,
    val category: DriveCategory,
    /** True when the trip was joined onto the previous one after a short stop. */
    val joinedPrevious: Boolean,
    /** What a marked place says an unclassified trip probably is. */
    val suggestion: CategorySuggestion? = null,
)

fun DriveEntity.toCsvRow(source: String = "", markEdited: Boolean = false) = CsvDriveRow(
    startTimeMillis = startTimeMillis,
    endTimeMillis = endTimeMillis,
    startAddress = startAddress,
    endAddress = endAddress,
    distanceMiles = distanceMiles,
    category = category,
    purposeNotes = purposeNotes,
    organization = organization,
    source = source,
    edited = markEdited && edited,
)

private fun PlaceEntity.toNamed() = NamedPlace(id, name, latitude, longitude, radiusMeters)

private fun DriveEntity.toTripLeg() = TripLeg(
    id = id,
    startMillis = startTimeMillis,
    endMillis = endTimeMillis,
    startLatitude = startLatitude,
    startLongitude = startLongitude,
    endLatitude = endLatitude,
    endLongitude = endLongitude,
    distanceMiles = distanceMiles,
)

private fun CompletedDrive.toTripLeg() = TripLeg(
    id = 0,
    startMillis = startTimeMillis,
    endMillis = endTimeMillis,
    startLatitude = startLatitude,
    startLongitude = startLongitude,
    endLatitude = endLatitude,
    endLongitude = endLongitude,
    distanceMiles = distanceMiles,
)

private fun PlaceEntity.toPlaceCircle() = PlaceCircle(latitude, longitude, radiusMeters)
