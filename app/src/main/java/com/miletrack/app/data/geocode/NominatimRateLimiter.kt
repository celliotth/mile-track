package com.miletrack.app.data.geocode

/** Nominatim usage policy: at most one request per second. */
class NominatimRateLimiter(
    private val minIntervalMs: Long = 1_100L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile
    private var lastRequestMs: Long = 0L

    fun awaitSlot() {
        val now = clock()
        val wait = lastRequestMs + minIntervalMs - now
        if (wait > 0) {
            Thread.sleep(wait)
        }
        lastRequestMs = clock()
    }

    fun canRequestNow(): Boolean = clock() - lastRequestMs >= minIntervalMs
}