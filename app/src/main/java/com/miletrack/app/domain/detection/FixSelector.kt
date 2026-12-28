package com.miletrack.app.domain.detection

/**
 * Chooses between satellite GPS and the phone's combined (Wi-Fi, cell, GPS) location.
 *
 * Wi-Fi that rides along in the car (Starlink, a built-in hotspot, a bus) can make the combined
 * location look parked, jump, or lag behind. So while satellite fixes arrive, only they count. The
 * combined location is the backup for when they stop: indoors, tunnels, phones without GPS.
 */
class FixSelector(private val satelliteHoldMillis: Long = 15_000L) {
    private var lastSatelliteMillis: Long? = null
    private var lastUsedMillis: Long? = null

    /** False when the fix should be ignored: out of order, or a rougher source than the current one. */
    fun use(sample: GpsSample): Boolean {
        val lastUsed = lastUsedMillis
        if (lastUsed != null && sample.timestampMillis <= lastUsed) return false
        if (sample.satellite) {
            lastSatelliteMillis = sample.timestampMillis
        } else {
            val satellite = lastSatelliteMillis
            if (satellite != null && sample.timestampMillis - satellite < satelliteHoldMillis) return false
        }
        lastUsedMillis = sample.timestampMillis
        return true
    }

    /** The phone's clock was changed, so earlier fixes can no longer be compared by time. */
    fun reset() {
        lastSatelliteMillis = null
        lastUsedMillis = null
    }
}
