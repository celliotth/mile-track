package com.miletrack.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class MinutesFieldTest {
    @Test
    fun dropsLettersAndLineBreaksAndKeepsTwoDigits() {
        assertEquals("46", minutesDigits("4\ny685"))
        assertEquals("12", minutesDigits("123"))
    }

    @Test
    fun keepsShortNumbersAndAllowsClearing() {
        assertEquals("5", minutesDigits("5"))
        assertEquals("0", minutesDigits("0"))
        assertEquals("", minutesDigits(""))
        assertEquals("", minutesDigits("abc-."))
    }
}
