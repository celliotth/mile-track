package com.miletrack.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ParseCsvTest {
    @Test
    fun splitsPlainRows() {
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), parseCsv("a,b\r\n1,2\r\n"))
    }

    @Test
    fun keepsCommasQuotesAndLineBreaksInsideQuotes() {
        val rows = parseCsv("Note,Miles\n\"Stop at \"\"Joe's\"\", then home\",3.2\n\"two\nlines\",1\n")
        assertEquals(listOf("Stop at \"Joe's\", then home", "3.2"), rows[1])
        assertEquals(listOf("two\nlines", "1"), rows[2])
    }

    @Test
    fun skipsBlankLinesAndKeepsEmptyCells() {
        assertEquals(listOf(listOf("a", "", "c")), parseCsv("\n\na,,c"))
    }
}
