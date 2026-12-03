package com.miletrack.app.domain.rules

import com.miletrack.app.domain.detection.DistanceCalculator
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.LocalTime

data class WorkHoursConfig(
    val enabled: Boolean = false,
    val start: LocalTime = LocalTime.of(9, 0),
    val end: LocalTime = LocalTime.of(17, 0),
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val weekdaysOnly: Boolean = true,
)

class RulesEngine {
    fun matchRule(
        input: RuleMatchInput,
        rules: List<ClassificationRule>,
        places: List<NamedPlace>,
    ): Pair<DriveCategory?, Long?> {
        val placeById = places.associateBy { it.id }
        for (rule in rules.filter { it.enabled && !it.suggested }) {
            val place = placeById[rule.placeId] ?: continue
            val (lat, lon) = when (rule.anchor) {
                RuleAnchor.START -> input.startLatitude to input.startLongitude
                RuleAnchor.END -> input.endLatitude to input.endLongitude
            }
            val distance = DistanceCalculator.haversineMeters(lat, lon, place.latitude, place.longitude)
            if (distance <= rule.radiusMeters) {
                return rule.category to rule.id
            }
        }
        return null to null
    }

    /**
     * Which of [drives] (id to trip) a new rule would classify: trips that start or end (per the
     * rule's anchor) within the rule's radius of [place]. Used to apply a rule to past trips.
     */
    fun drivesMatchingRule(
        rule: ClassificationRule,
        place: NamedPlace,
        drives: List<Pair<Long, RuleMatchInput>>,
    ): List<Long> = drives.filter { (_, input) ->
        val (lat, lon) = when (rule.anchor) {
            RuleAnchor.START -> input.startLatitude to input.startLongitude
            RuleAnchor.END -> input.endLatitude to input.endLongitude
        }
        // 0,0 means the trip has no recorded location.
        (lat != 0.0 || lon != 0.0) &&
            DistanceCalculator.haversineMeters(lat, lon, place.latitude, place.longitude) <= rule.radiusMeters
    }.map { it.first }

    fun applyWorkHours(
        category: DriveCategory?,
        startTimeMillis: Long,
        config: WorkHoursConfig,
    ): DriveCategory? {
        if (!config.enabled) return category
        // A place rule that says "volunteer" (e.g. the troop meeting hall) beats work hours.
        if (category == DriveCategory.VOLUNTEER) return category
        val zdt = Instant.ofEpochMilli(startTimeMillis).atZone(config.zoneId)
        if (config.weekdaysOnly) {
            val day = zdt.dayOfWeek
            if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
                return category ?: DriveCategory.PERSONAL
            }
        }
        val time = zdt.toLocalTime()
        return if (!time.isBefore(config.start) && !time.isAfter(config.end)) {
            DriveCategory.BUSINESS
        } else {
            category ?: DriveCategory.PERSONAL
        }
    }

    fun suggestRules(
        history: List<RuleMatchInput>,
        classifications: List<DriveCategory>,
        places: List<NamedPlace>,
        minRepeats: Int = 3,
    ): List<RuleSuggestion> {
        require(history.size == classifications.size)
        val suggestions = mutableListOf<RuleSuggestion>()

        for (place in places) {
            for (anchor in RuleAnchor.entries) {
                for (category in listOf(DriveCategory.BUSINESS, DriveCategory.PERSONAL, DriveCategory.VOLUNTEER)) {
                    var count = 0
                    for (i in history.indices) {
                        if (classifications[i] != category) continue
                        val input = history[i]
                        val (lat, lon) = when (anchor) {
                            RuleAnchor.START -> input.startLatitude to input.startLongitude
                            RuleAnchor.END -> input.endLatitude to input.endLongitude
                        }
                        val d = DistanceCalculator.haversineMeters(lat, lon, place.latitude, place.longitude)
                        if (d <= place.radiusMeters) count++
                    }
                    if (count >= minRepeats) {
                        suggestions += RuleSuggestion(place, anchor, category, count)
                    }
                }
            }
        }
        return suggestions
    }
}