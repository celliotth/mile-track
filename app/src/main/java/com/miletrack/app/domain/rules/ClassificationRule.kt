package com.miletrack.app.domain.rules

import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor

data class ClassificationRule(
    val id: Long,
    val placeId: Long,
    val placeName: String,
    val anchor: RuleAnchor,
    val category: DriveCategory,
    val radiusMeters: Double,
    val enabled: Boolean,
    val suggested: Boolean,
)

data class NamedPlace(
    val id: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double = 150.0,
)

data class RuleMatchInput(
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
)

data class RuleSuggestion(
    val place: NamedPlace,
    val anchor: RuleAnchor,
    val category: DriveCategory,
    val matchingDriveCount: Int,
)