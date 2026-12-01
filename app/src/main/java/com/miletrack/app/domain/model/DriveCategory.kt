package com.miletrack.app.domain.model

/** Stored by [name] in the database and backups, so only ever append new values. */
enum class DriveCategory(val label: String) {
    UNCLASSIFIED("Unclassified"),
    PERSONAL("Personal"),
    BUSINESS("Business"),

    /** Driving while volunteering for a charitable organization (IRS charitable mileage). */
    VOLUNTEER("Volunteer"),
}
