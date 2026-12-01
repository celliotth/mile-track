package com.miletrack.app.map

data class MapPinPreview(
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double? = null,
    /** Unsaved candidate on the Places map — distinct marker styling. */
    val isDraft: Boolean = false,
)