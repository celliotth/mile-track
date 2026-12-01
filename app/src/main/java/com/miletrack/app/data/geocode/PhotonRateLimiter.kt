package com.miletrack.app.data.geocode

/** Photon has no published hard limit; stay polite with sub-second spacing. */
class PhotonRateLimiter(
    private val minIntervalMs: Long = 350L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile
    private var lastRequestMs: Long = 0L

    fun awaitSlot() {
        val now = clock()
        val wait = lastRequestMs + minIntervalMs - now
        if (wait > 0) Thread.sleep(wait)
        lastRequestMs = clock()
    }
}