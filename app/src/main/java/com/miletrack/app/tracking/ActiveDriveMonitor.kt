package com.miletrack.app.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveDriveSnapshot(
    val distanceMiles: Double,
    val startTimeMillis: Long,
    val lastUpdateMillis: Long,
) {
    fun elapsedMillis(now: Long = System.currentTimeMillis()): Long =
        (now - startTimeMillis).coerceAtLeast(0L)
}

object ActiveDriveMonitor {
    private val _active = MutableStateFlow<ActiveDriveSnapshot?>(null)
    val active: StateFlow<ActiveDriveSnapshot?> = _active.asStateFlow()

    fun setActive(snapshot: ActiveDriveSnapshot?) {
        _active.value = snapshot
    }

    fun updateDistance(distanceMiles: Double, startTimeMillis: Long) {
        _active.value = ActiveDriveSnapshot(
            distanceMiles = distanceMiles,
            startTimeMillis = startTimeMillis,
            lastUpdateMillis = System.currentTimeMillis(),
        )
    }

    fun clear() {
        _active.value = null
    }
}