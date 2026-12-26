package com.miletrack.app.domain.detection

/**
 * Notices when the phone's satellite GPS doesn't answer. On Dec 26 2026 a phone gave no satellite
 * status and no satellite fix for a whole drive although GPS was requested, allowed and switched on,
 * and nothing in the app said so.
 *
 * GPS that runs but can't see the sky (a garage, a tunnel) still reports its status, so only
 * complete silence counts. Times are any clock that keeps going while the phone sleeps.
 */
class SatelliteWatch {
    enum class Action { NONE, ASK_AGAIN, ASK_AGAIN_AND_WARN }

    private var requestedAt: Long? = null
    private var lastSignAt: Long? = null
    private var nextAskAt = 0L
    private var pause = FIRST_PAUSE_MILLIS
    private var warned = false

    /** GPS has just been asked for. Asking again while waiting doesn't restart the wait. */
    fun onRequested(now: Long) {
        if (requestedAt != null) return
        requestedAt = now
        lastSignAt = null
        pause = FIRST_PAUSE_MILLIS
        nextAskAt = now + pause
        warned = false
    }

    fun onReleased() {
        requestedAt = null
    }

    /** Any sign of life: a status report or a fix. True if this ends a silence the user was told about. */
    fun onSign(now: Long): Boolean {
        if (requestedAt == null) return false
        lastSignAt = now
        pause = FIRST_PAUSE_MILLIS
        nextAskAt = now + pause
        return warned.also { warned = false }
    }

    /** How long GPS has been silent although it was asked for; null when it isn't needed. */
    fun silentMillis(now: Long): Long? = requestedAt?.let { now - (lastSignAt ?: it) }

    /** Asks again after 1, 3, 7 and 15 minutes of silence, then every 15 minutes. */
    fun check(now: Long, driving: Boolean): Action {
        val silent = silentMillis(now) ?: return Action.NONE
        if (now < nextAskAt) return Action.NONE
        pause = (pause * 2).coerceAtMost(LONGEST_PAUSE_MILLIS)
        nextAskAt = now + pause
        if (driving && !warned && silent >= WARN_AFTER_MILLIS) {
            warned = true
            return Action.ASK_AGAIN_AND_WARN
        }
        return Action.ASK_AGAIN
    }

    companion object {
        const val FIRST_PAUSE_MILLIS = 60_000L
        const val LONGEST_PAUSE_MILLIS = 15 * 60_000L
        const val WARN_AFTER_MILLIS = 3 * 60_000L
    }
}
