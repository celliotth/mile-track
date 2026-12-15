package com.miletrack.app.domain.emergency

import java.util.Locale

/** What happens when the "I need help" countdown reaches zero. */
enum class EmergencyAction(val label: String, val texts: Boolean, val calls: Boolean) {
    TEXT_AND_CALL("Text, then call", texts = true, calls = true),
    TEXT_ONLY("Text only", texts = true, calls = false),
    CALL_ONLY("Call only", texts = false, calls = true),
}

data class EmergencyContact(val name: String, val phone: String) {
    val displayName: String get() = name.ifBlank { phone }
}

data class EmergencySettings(
    /** The user's own name, used in the text so the contact knows who needs help. */
    val userName: String = "",
    val contacts: List<EmergencyContact> = emptyList(),
    val action: EmergencyAction = EmergencyAction.TEXT_AND_CALL,
    val countdownSeconds: Int = EmergencyAlert.DEFAULT_COUNTDOWN_SECONDS,
) {
    val isConfigured: Boolean get() = contacts.isNotEmpty()

    /** The first contact is the one who gets the phone call; everyone gets the text. */
    val primaryContact: EmergencyContact? get() = contacts.firstOrNull()
}

/** Plain logic for the "I need help" alert, kept free of Android types so it can be unit tested. */
object EmergencyAlert {
    const val DEFAULT_COUNTDOWN_SECONDS = 10
    const val MAX_CONTACTS = 5
    val COUNTDOWN_OPTIONS = listOf(5, 10, 15, 30, 60)

    fun clampCountdown(seconds: Int): Int =
        if (seconds in COUNTDOWN_OPTIONS) seconds else DEFAULT_COUNTDOWN_SECONDS

    /**
     * Keeps the digits and one leading "+", so "(555) 123-4567" becomes "5551234567".
     * Returns null when what's left can't be a phone number.
     */
    fun normalizePhone(raw: String): String? {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length < 3 || digits.length > 15) return null
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }

    fun mapsLink(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", latitude, longitude)

    /** The text sent to every contact when the countdown runs out. */
    fun alertMessage(
        userName: String,
        latitude: Double?,
        longitude: Double?,
        timeLabel: String,
    ): String {
        val who = userName.trim().ifBlank { "Someone who listed you as their emergency contact" }
        val where = if (latitude != null && longitude != null) {
            "Their location at $timeLabel: ${mapsLink(latitude, longitude)}"
        } else {
            "Their phone couldn't get a location (as of $timeLabel)."
        }
        return "LocalMiles emergency alert: $who pressed \"I need help\" while driving " +
            "and didn't cancel it. $where Please call them now. If you can't reach them, call 911."
    }

    /** The text sent by the "Send test alert" button in Settings. */
    fun testMessage(userName: String): String {
        val who = userName.trim().ifBlank { "A LocalMiles user" }
        return "This is a TEST from LocalMiles. $who added you as an emergency contact. " +
            "If they ever press \"I need help\" while driving, you'll get a text like this with " +
            "their location. No action needed."
    }

    /** Contacts are stored one per line as "name<TAB>phone". */
    fun encodeContacts(contacts: List<EmergencyContact>): String =
        contacts.joinToString("\n") { c ->
            val name = c.name.replace('\t', ' ').replace('\n', ' ').trim()
            "$name\t${c.phone}"
        }

    fun decodeContacts(raw: String?): List<EmergencyContact> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 2) return@mapNotNull null
            val phone = normalizePhone(parts[1]) ?: return@mapNotNull null
            EmergencyContact(name = parts[0].trim(), phone = phone)
        }.take(MAX_CONTACTS)
    }

    /** Adds a contact, skipping a duplicate number and respecting [MAX_CONTACTS]. */
    fun addContact(existing: List<EmergencyContact>, name: String, rawPhone: String): List<EmergencyContact>? {
        val phone = normalizePhone(rawPhone) ?: return null
        if (existing.any { it.phone == phone }) return existing
        if (existing.size >= MAX_CONTACTS) return existing
        return existing + EmergencyContact(name.trim(), phone)
    }
}
