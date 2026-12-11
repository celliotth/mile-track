package com.miletrack.app.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.miletrack.app.domain.model.DriveCategory

object DriveListFilterState {
    /** Observable so a notification tap can switch the already-open trip list to a filter. */
    var pendingCategory: DriveCategory? by mutableStateOf(null)

    /** Set when another screen (e.g. the "I need help" alert) asks to open Settings. */
    var pendingOpenSettings: Boolean by mutableStateOf(false)
}