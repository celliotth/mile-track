package com.miletrack.app.data

import com.miletrack.app.data.geocode.AddressGeocoder
import com.miletrack.app.data.local.DriveDao
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.local.DrivePointDao
import com.miletrack.app.data.local.DrivePointEntity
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
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.domain.rules.ClassificationRule
import com.miletrack.app.domain.rules.NamedPlace
import com.miletrack.app.domain.rules.RuleMatchInput
import com.miletrack.app.domain.rules.RuleSuggestion
import com.miletrack.app.domain.rules.RulesEngine
import com.miletrack.app.domain.rules.WorkHoursConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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
    private val rulesEngine: RulesEngine = RulesEngine(),
    private val entitlements: EntitlementManager = EntitlementManager(),
) {
    val drives: Flow<List<DriveEntity>> = driveDao.observeAll()
    val places: Flow<List<PlaceEntity>> = placeDao.observeAll()
    val rules: Flow<List<RuleEntity>> = ruleDao.observeAll()

    suspend fun saveCompletedDrive(completed: CompletedDrive): Long {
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
        if (entitlements.has(PremiumFeature.WORK_HOURS_RULE) && settings.workHoursEnabled) {
            val workConfig = WorkHoursConfig(
                enabled = true,
                start = settings.workHoursStart,
                end = settings.workHoursEnd,
                zoneId = ZoneId.systemDefault(),
            )
            category = rulesEngine.applyWorkHours(category, completed.startTimeMillis, workConfig)
                ?: category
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
        )
        val id = driveDao.insert(entity)
        if (completed.path.size >= 2) {
            drivePointDao.insertAll(
                completed.path.map {
                    DrivePointEntity(
                        driveId = id,
                        timestampMillis = it.timestampMillis,
                        latitude = it.latitude,
                        longitude = it.longitude,
                    )
                },
            )
        }
        maybeSuggestRules()
        return id
    }

    /** The recorded GPS trail for a drive, oldest first. Empty for manual or pre-v19 drives. */
    suspend fun getRoute(driveId: Long): List<DrivePointEntity> = drivePointDao.getForDrive(driveId)

    suspend fun deleteAllRoutes() = drivePointDao.deleteAll()

    suspend fun updateCategory(driveId: Long, category: DriveCategory) {
        val drive = driveDao.getById(driveId) ?: return
        driveDao.update(drive.copy(category = category, appliedRuleId = null))
        maybeSuggestRules()
    }

    suspend fun upsertManual(drive: DriveEntity): Long {
        return if (drive.id == 0L) {
            driveDao.insert(drive.copy(isManual = true))
        } else {
            driveDao.update(drive.copy(isManual = true))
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
            isManual = true,
        )
        drivePointDao.reassign(fromDriveId = b.id, toDriveId = a.id)
        driveDao.delete(b)
        driveDao.update(merged)
    }

    suspend fun deleteDrive(id: Long) {
        drivePointDao.deleteForDrive(id)
        driveDao.deleteById(id)
    }

    suspend fun getDrive(id: Long): DriveEntity? = driveDao.getById(id)

    suspend fun savePlace(place: PlaceEntity): Long = placeDao.insert(place)

    suspend fun exportCsv(fromMillis: Long, toMillis: Long, use24HourTime: Boolean = true): String {
        val settings = settingsRepository.settings.first()
        val rows = driveDao.getBetween(fromMillis, toMillis).map {
            CsvDriveRow(
                it.startTimeMillis,
                it.endTimeMillis,
                it.startAddress,
                it.endAddress,
                it.distanceMiles,
                it.category,
                it.purposeNotes,
            )
        }
        return CsvExporter(ZoneId.systemDefault(), settings.mileageRate, use24HourTime).export(rows).csv
    }

    suspend fun dashboardForPeriod(period: ReportingPeriod, locale: Locale = Locale.getDefault()): DashboardData {
        val drives = driveDao.getBetween(period.fromMillis, period.toMillis)
        val previous = PeriodRangeCalculator.previousPeriod(period, locale)
        val prevDrives = driveDao.getBetween(previous.fromMillis, previous.toMillis)
        val rate = settingsRepository.settings.first().mileageRate
        return DashboardAggregator.aggregate(period, drives, prevDrives, rate, locale)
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
        for (d in drives) {
            when (d.category) {
                DriveCategory.PERSONAL -> personal += d.distanceMiles
                DriveCategory.BUSINESS -> business += d.distanceMiles
                DriveCategory.VOLUNTEER -> volunteer += d.distanceMiles
                DriveCategory.UNCLASSIFIED -> unclassified += d.distanceMiles
            }
        }
        val settings = settingsRepository.settings.first()
        return MonthSummary(
            month = month,
            driveCount = drives.size,
            personalMiles = personal,
            businessMiles = business,
            unclassifiedMiles = unclassified,
            deductionEstimate = business * settings.mileageRate,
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

    private suspend fun maybeSuggestRules() {
        val suggestions = pendingRuleSuggestions()
        val existing = ruleDao.getAll()
        for (s in suggestions) {
            val duplicate = existing.any {
                it.placeId == s.place.id && it.anchor == s.anchor && it.category == s.category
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

private fun PlaceEntity.toNamed() = NamedPlace(id, name, latitude, longitude, radiusMeters)