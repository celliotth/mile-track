package com.miletrack.app.domain.support

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportEmailTest {
    private val d = SupportDiagnostics(
        appVersion = "1.9.40",
        buildNumber = 40,
        device = "Samsung SM-S928U",
        androidVersion = "15",
        sdkInt = 35,
        locale = "en_US",
        timeZone = "America/Chicago",
        settingsLines = listOf("Background tracking: On"),
        checks = listOf("Location all the time" to true, "Notifications" to false),
    )

    @Test
    fun bodyHasDeviceInfoAndChecks() {
        val body = SupportEmail.body(SupportTopic.PROBLEM, d)
        assertTrue(body.contains("LocalMiles 1.9.40 (build 40)"))
        assertTrue(body.contains("Samsung SM-S928U"))
        assertTrue(body.contains("Android: 15 (API 35)"))
        assertTrue(body.contains("NEEDS FIX · Notifications"))
        assertTrue(body.contains("OK  · Location all the time"))
    }

    @Test
    fun mailtoEncodesSpacesAsPercent20() {
        val uri = SupportEmail.mailtoUri("help@example.com", "A b", "line 1\nline 2")
        assertTrue(uri.startsWith("mailto:help@example.com?subject=A%20b&body=line%201%0Aline%202"))
        assertFalse(uri.contains("+"))
    }
}
