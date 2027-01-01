package com.miletrack.app.domain.model

/** A category picked while a drive is still going. It only counts for the drive that began at [driveStartMillis]. */
data class LiveCategory(val driveStartMillis: Long, val category: DriveCategory) {
    companion object {
        /** What the user picked for the drive that began at [driveStartMillis], or null. */
        fun forDrive(picked: LiveCategory?, driveStartMillis: Long): DriveCategory? =
            picked?.takeIf { it.driveStartMillis == driveStartMillis }
                ?.category
                ?.takeIf { it != DriveCategory.UNCLASSIFIED }
    }
}
