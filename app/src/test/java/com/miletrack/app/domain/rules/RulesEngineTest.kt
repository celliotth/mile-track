package com.miletrack.app.domain.rules

import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId

class RulesEngineTest {
    private val engine = RulesEngine()

  private val office = NamedPlace(1, "Office", 37.78, -122.40, 200.0)

    @Test
    fun matchesEndAtOfficeAsBusiness() {
        val rules = listOf(
            ClassificationRule(1, 1, "Office", RuleAnchor.END, DriveCategory.BUSINESS, 200.0, true, false),
        )
        val input = RuleMatchInput(37.70, -122.50, 37.7805, -122.4005, 0, 1)
        val (category, ruleId) = engine.matchRule(input, rules, listOf(office))
        assertEquals(DriveCategory.BUSINESS, category)
        assertEquals(1L, ruleId)
    }

    @Test
    fun workHoursOverride() {
        val mondayNineAm = java.time.ZonedDateTime.of(2025, 6, 2, 10, 0, 0, 0, ZoneId.of("America/Los_Angeles"))
        val result = engine.applyWorkHours(
            null,
            mondayNineAm.toInstant().toEpochMilli(),
            WorkHoursConfig(true, LocalTime.of(9, 0), LocalTime.of(17, 0), ZoneId.of("America/Los_Angeles")),
        )
        assertEquals(DriveCategory.BUSINESS, result)
    }

    @Test
    fun workHoursRespectConfiguredZoneNotUtc() {
        val la = ZoneId.of("America/Los_Angeles")
        val utcInstant = java.time.ZonedDateTime.of(2025, 6, 2, 8, 0, 0, 0, ZoneId.of("UTC")).toInstant()
        val businessInLa = engine.applyWorkHours(
            null,
            utcInstant.toEpochMilli(),
            WorkHoursConfig(true, LocalTime.of(9, 0), LocalTime.of(17, 0), la),
        )
        assertEquals(DriveCategory.PERSONAL, businessInLa)
        val afterStartInLa = engine.applyWorkHours(
            null,
            java.time.ZonedDateTime.of(2025, 6, 2, 10, 0, 0, 0, la).toInstant().toEpochMilli(),
            WorkHoursConfig(true, LocalTime.of(9, 0), LocalTime.of(17, 0), la),
        )
        assertEquals(DriveCategory.BUSINESS, afterStartInLa)
    }

    @Test
    fun workHoursOutsideWindowStaysPersonal() {
        val zone = ZoneId.of("America/New_York")
        val evening = java.time.ZonedDateTime.of(2025, 6, 3, 18, 30, 0, 0, zone)
        val result = engine.applyWorkHours(
            null,
            evening.toInstant().toEpochMilli(),
            WorkHoursConfig(true, LocalTime.of(9, 0), LocalTime.of(17, 0), zone),
        )
        assertEquals(DriveCategory.PERSONAL, result)
    }

    @Test
    fun suggestsRuleAfterRepeats() {
        val history = List(3) {
            RuleMatchInput(37.7, -122.5, 37.7802, -122.4002, 0, 1)
        }
        val classifications = List(3) { DriveCategory.BUSINESS }
        val suggestions = engine.suggestRules(history, classifications, listOf(office))
        assertEquals(1, suggestions.size)
        assertEquals(RuleAnchor.EITHER, suggestions.first().anchor)
    }

    @Test
    fun workHoursDoNotOverrideVolunteerPlaceRule() {
        val la = ZoneId.of("America/Los_Angeles")
        val mondayTenAm = java.time.ZonedDateTime.of(2025, 6, 2, 10, 0, 0, 0, la)
        val result = engine.applyWorkHours(
            DriveCategory.VOLUNTEER,
            mondayTenAm.toInstant().toEpochMilli(),
            WorkHoursConfig(true, LocalTime.of(9, 0), LocalTime.of(17, 0), la),
        )
        assertEquals(DriveCategory.VOLUNTEER, result)
    }

    @Test
    fun suggestsVolunteerRuleAfterRepeatedVolunteerTrips() {
        val trip = RuleMatchInput(37.70, -122.50, 37.7801, -122.4001, 0, 1)
        val suggestions = engine.suggestRules(
            history = List(3) { trip },
            classifications = List(3) { DriveCategory.VOLUNTEER },
            places = listOf(office),
        )
        assertEquals(true, suggestions.any { it.category == DriveCategory.VOLUNTEER && it.anchor == RuleAnchor.EITHER })
    }

    @Test
    fun newRuleFindsPastTripsEndingAtThePlace() {
        val rule = ClassificationRule(7, 1, "Office", RuleAnchor.END, DriveCategory.BUSINESS, 200.0, true, false)
        val drives = listOf(
            10L to RuleMatchInput(37.70, -122.50, 37.7805, -122.4005, 0, 1), // ends at office
            11L to RuleMatchInput(37.7805, -122.4005, 37.70, -122.50, 0, 1), // starts at office
            12L to RuleMatchInput(0.0, 0.0, 0.0, 0.0, 0, 1), // no location recorded
        )
        assertEquals(listOf(10L), engine.drivesMatchingRule(rule, office, drives))
    }

    @Test
    fun startRuleMatchesOnlyTripsStartingThere() {
        val rule = ClassificationRule(8, 1, "Office", RuleAnchor.START, DriveCategory.PERSONAL, 200.0, true, false)
        val drives = listOf(
            10L to RuleMatchInput(37.70, -122.50, 37.7805, -122.4005, 0, 1),
            11L to RuleMatchInput(37.7805, -122.4005, 37.70, -122.50, 0, 1),
        )
        assertEquals(listOf(11L), engine.drivesMatchingRule(rule, office, drives))
    }

    @Test
    fun eitherRuleMatchesStartOrEnd() {
        val rule = ClassificationRule(9, 1, "Office", RuleAnchor.EITHER, DriveCategory.VOLUNTEER, 200.0, true, false)
        val toOffice = RuleMatchInput(37.70, -122.50, office.latitude, office.longitude, 0, 1)
        val fromOffice = RuleMatchInput(office.latitude, office.longitude, 37.70, -122.50, 0, 1)
        val elsewhere = RuleMatchInput(37.70, -122.50, 37.60, -122.60, 0, 1)
        assertEquals(DriveCategory.VOLUNTEER, engine.matchRule(toOffice, listOf(rule), listOf(office)).first)
        assertEquals(DriveCategory.VOLUNTEER, engine.matchRule(fromOffice, listOf(rule), listOf(office)).first)
        assertEquals(null, engine.matchRule(elsewhere, listOf(rule), listOf(office)).first)
        assertEquals(
            listOf(1L, 2L),
            engine.drivesMatchingRule(rule, office, listOf(1L to toOffice, 2L to fromOffice, 3L to elsewhere)),
        )
    }

    @Test
    fun mergesStartAndEndPairsIntoOneRule() {
        val merged = RuleMerge.plan(
            listOf(
                RuleMerge.Item(1, placeId = 5, RuleAnchor.START, DriveCategory.VOLUNTEER, enabled = true, suggested = false),
                RuleMerge.Item(2, placeId = 5, RuleAnchor.END, DriveCategory.VOLUNTEER, enabled = false, suggested = false),
                RuleMerge.Item(3, placeId = 6, RuleAnchor.START, DriveCategory.VOLUNTEER, enabled = true, suggested = false),
                RuleMerge.Item(4, placeId = 6, RuleAnchor.END, DriveCategory.BUSINESS, enabled = true, suggested = false),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals(listOf(1L, 2L), merged.first().replaces)
        assertEquals(true, merged.first().enabled)
    }
}
