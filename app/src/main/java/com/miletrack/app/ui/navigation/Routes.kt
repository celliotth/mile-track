package com.miletrack.app.ui.navigation

object Routes {
    const val DRIVES = "drives"
    const val SUMMARY = "summary"
    const val PLACES = "places"
    const val RULES = "rules"
    const val SETTINGS = "settings"
    const val EDIT_DRIVE = "edit_drive/{driveId}"
    const val NEW_DRIVE = "new_drive"

    fun editDrive(id: Long) = "edit_drive/$id"
}