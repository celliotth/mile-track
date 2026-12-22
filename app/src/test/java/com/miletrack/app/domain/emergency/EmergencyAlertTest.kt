package com.miletrack.app.domain.emergency

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyAlertTest {

    @Test
    fun normalizePhone_keepsDigitsAndLeadingPlus() {
        assertEquals("5551234567", EmergencyAlert.normalizePhone("(555) 123-4567"))
        assertEquals("+15551234567", EmergencyAlert.normalizePhone(" +1 555-123-4567 "))
        assertNull(EmergencyAlert.normalizePhone("12"))
        assertNull(EmergencyAlert.normalizePhone("call me"))
        assertNull(EmergencyAlert.normalizePhone("1234567890123456"))
    }

    @Test
    fun contacts_roundTripThroughStorage() {
        val contacts = listOf(
            EmergencyContact("Jane Doe", "5551234567"),
            EmergencyContact("Tab\tName", "+15559876543"),
        )
        val decoded = EmergencyAlert.decodeContacts(EmergencyAlert.encodeContacts(contacts))
        assertEquals(2, decoded.size)
        assertEquals("Jane Doe", decoded[0].name)
        assertEquals("Tab Name", decoded[1].name)
        assertEquals("+15559876543", decoded[1].phone)
    }

    @Test
    fun decodeContacts_skipsBadLinesAndCapsTheList() {
        assertTrue(EmergencyAlert.decodeContacts(null).isEmpty())
        assertTrue(EmergencyAlert.decodeContacts("no tab here").isEmpty())
        val many = (1..8).joinToString("\n") { "Person $it\t55512340$it" }
        assertEquals(EmergencyAlert.MAX_CONTACTS, EmergencyAlert.decodeContacts(many).size)
    }

    @Test
    fun addContact_rejectsBadNumbersAndDuplicates() {
        val one = EmergencyAlert.addContact(emptyList(), "Jane", "555-123-4567")!!
        assertEquals(1, one.size)
        assertEquals(one, EmergencyAlert.addContact(one, "Jane again", "(555) 123 4567"))
        assertNull(EmergencyAlert.addContact(one, "Bad", "abc"))
    }

    @Test
    fun alertMessage_includesNameMapLinkAnd911Advice() {
        val msg = EmergencyAlert.alertMessage("Chase", 39.7392, -104.9903, "3:42 PM")
        assertTrue(msg.contains("Chase pressed \"I need help\""))
        assertTrue(msg.contains("https://maps.google.com/?q=39.739200,-104.990300"))
        assertTrue(msg.contains("3:42 PM"))
        assertTrue(msg.contains("call 911"))
    }

    @Test
    fun alertMessage_withoutLocationSaysSo() {
        val msg = EmergencyAlert.alertMessage("", null, null, "3:42 PM")
        assertFalse(msg.contains("maps.google.com"))
        assertTrue(msg.contains("couldn't get a location"))
        assertTrue(msg.contains("Someone who listed you"))
    }

    @Test
    fun testMessage_isClearlyATest() {
        val msg = EmergencyAlert.testMessage("Chase")
        assertTrue(msg.startsWith("This is a TEST from LocalMiles."))
        assertTrue(msg.contains("No action needed"))
    }

    @Test
    fun countdown_fallsBackToDefaultForUnknownValues() {
        assertEquals(30, EmergencyAlert.clampCountdown(30))
        assertEquals(EmergencyAlert.DEFAULT_COUNTDOWN_SECONDS, EmergencyAlert.clampCountdown(7))
    }

    @Test
    fun settings_primaryContactIsTheFirst() {
        val s = EmergencySettings(contacts = listOf(EmergencyContact("A", "111"), EmergencyContact("B", "222")))
        assertTrue(s.isConfigured)
        assertEquals("A", s.primaryContact?.name)
        assertFalse(EmergencySettings().isConfigured)
    }

    @Test
    fun actions_describeWhatTheyDo() {
        assertTrue(EmergencyAction.TEXT_AND_CALL.texts && EmergencyAction.TEXT_AND_CALL.calls)
        assertFalse(EmergencyAction.TEXT_ONLY.calls)
        assertFalse(EmergencyAction.CALL_ONLY.texts)
    }
}
