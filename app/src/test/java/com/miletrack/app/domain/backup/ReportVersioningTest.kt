package com.miletrack.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Year
import java.time.YearMonth

class ReportVersioningTest {
    @Test
    fun monthlySkipsWhenUnchanged() {
        val month = YearMonth.of(2026, 11)
        val base = ReportNaming.monthlyBaseFile(month)
        val plan = ReportVersioning.planMonthlyWrite(
            month = month,
            existingNames = listOf(base),
            newContent = "same",
            existingBaseContent = "same",
        )
        assertNull(plan)
    }

    @Test
    fun monthlyArchivesBaseToV2WhenContentChanges() {
        val month = YearMonth.of(2026, 11)
        val base = ReportNaming.monthlyBaseFile(month)
        val plan = ReportVersioning.planMonthlyWrite(
            month = month,
            existingNames = listOf(base),
            newContent = "new",
            existingBaseContent = "old",
        )
        assertEquals(base, plan?.writeFileName)
        assertEquals("LocalMiles-2026-11-v2.csv", plan?.renameBaseTo)
    }

    @Test
    fun yearlyIncrementsVersionWhenBaseExists() {
        val year = Year.of(2026)
        val base = ReportNaming.yearlyBaseFile(year)
        val plan = ReportVersioning.planYearlyWrite(
            year = year,
            existingNames = listOf(base, "LocalMiles-Year-2026-v2.csv"),
            newContent = "new",
            existingBaseContent = "old",
        )
        assertEquals(base, plan?.writeFileName)
        assertEquals("LocalMiles-Year-2026-v3.csv", plan?.renameBaseTo)
    }
}