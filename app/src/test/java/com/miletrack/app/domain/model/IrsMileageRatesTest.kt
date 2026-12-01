package com.miletrack.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class IrsMileageRatesTest {
    @Test
    fun picksRateInEffectOnTripDateIncludingMidYearChanges() {
        assertEquals(0.725, IrsMileageRates.businessRateOn(LocalDate.of(2026, 6, 30)), 1e-9)
        assertEquals(0.76, IrsMileageRates.businessRateOn(LocalDate.of(2026, 7, 1)), 1e-9)
        assertEquals(0.70, IrsMileageRates.businessRateOn(LocalDate.of(2025, 12, 31)), 1e-9)
        assertEquals(0.585, IrsMileageRates.businessRateOn(LocalDate.of(2022, 6, 30)), 1e-9)
        assertEquals(0.625, IrsMileageRates.businessRateOn(LocalDate.of(2022, 8, 15)), 1e-9)
    }

    @Test
    fun resolverUsesLocalDateNotUtc() {
        val chicago = ZoneId.of("America/Chicago")
        // 9 PM June 30 in Chicago is already July 1 in UTC; the trip happened on June 30.
        val evening = ZonedDateTime.of(2026, 6, 30, 21, 0, 0, 0, chicago).toInstant().toEpochMilli()
        assertEquals(0.725, MileageRateResolver.irs(chicago).businessRate(evening), 1e-9)
        assertEquals(0.5, MileageRateResolver.from(false, 0.5, chicago).businessRate(evening), 1e-9)
    }
}
