package com.miletrack.app.domain.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionHealthEvaluatorTest {
    @Test
    fun allOkWhenFullyGrantedAndTracking() {
        val snap = healthySnapshot()
        val report = PermissionHealthEvaluator.evaluate(snap)
        assertTrue(report.allOk)
        assertEquals(8, report.rows.size)
    }

    @Test
    fun serviceNotRequiredWhenTrackingDisabled() {
        val snap = healthySnapshot().copy(
            trackingEnabledInSettings = false,
            trackingServiceRunning = false,
        )
        val report = PermissionHealthEvaluator.evaluate(snap)
        assertTrue(report.rows.first { it.id == HealthCheckId.TRACKING_SERVICE }.ok)
    }

    @Test
    fun serviceFailsWhenTrackingEnabledButNotRunning() {
        val snap = healthySnapshot().copy(trackingServiceRunning = false)
        val report = PermissionHealthEvaluator.evaluate(snap)
        assertFalse(report.rows.first { it.id == HealthCheckId.TRACKING_SERVICE }.ok)
    }

    @Test
    fun notificationsSkippedWhenNotApplicable() {
        val snap = healthySnapshot().copy(
            notificationsApplicable = false,
            notificationsGranted = false,
        )
        assertTrue(PermissionHealthEvaluator.evaluate(snap).rows.first { it.id == HealthCheckId.NOTIFICATIONS }.ok)
    }

    @Test
    fun regressionDetectsNewFailures() {
        val before = healthySnapshot()
        val after = healthySnapshot().copy(notificationsGranted = false)
        val ids = PermissionHealthEvaluator.regressions(before, after)
        assertEquals(listOf(HealthCheckId.NOTIFICATIONS), ids)
    }

  private fun healthySnapshot() = PermissionHealthSnapshot(
        backgroundLocationGranted = true,
        preciseLocationGranted = true,
        activityRecognitionGranted = true,
        notificationsGranted = true,
        notificationsApplicable = true,
        batteryOptimizationIgnored = true,
        trackingEnabledInSettings = true,
        trackingServiceRunning = true,
        deviceLocationEnabled = true,
    )
}