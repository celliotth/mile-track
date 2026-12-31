package com.miletrack.app.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.miletrack.app.ui.LocalBottomBarInset
import com.miletrack.app.ui.screens.DriveEditScreen
import com.miletrack.app.ui.screens.DriveListScreen
import com.miletrack.app.ui.screens.SummaryDashboardScreen
import com.miletrack.app.ui.screens.PlacesScreen
import com.miletrack.app.ui.screens.RulesScreen
import com.miletrack.app.ui.screens.SettingsScreen

@Composable
fun MileTrackNavHost() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val topLevel = setOf(Routes.DRIVES, Routes.SUMMARY, Routes.PLACES, Routes.SETTINGS)

    // A notification asking to review unclassified trips: jump to the trip list.
    val pendingFilter = DriveListFilterState.pendingCategory
    androidx.compose.runtime.LaunchedEffect(pendingFilter) {
        if (pendingFilter != null && route != Routes.DRIVES) {
            navController.navigate(Routes.DRIVES) { launchSingleTop = true }
        }
    }

    val openSettings = DriveListFilterState.pendingOpenSettings
    androidx.compose.runtime.LaunchedEffect(openSettings) {
        if (openSettings) {
            DriveListFilterState.pendingOpenSettings = false
            navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
        bottomBar = {
            if (route in topLevel) {
                com.miletrack.app.ui.components.FloatingNavBar(
                    items = listOf(
                        Triple(Routes.DRIVES, "Trips", com.miletrack.app.ui.components.RoadIcon),
                        Triple(Routes.SUMMARY, "Summary", Icons.Default.BarChart),
                        Triple(Routes.PLACES, "Places", Icons.Default.Place),
                        Triple(Routes.SETTINGS, "Settings", Icons.Default.Settings),
                    ).map { (dest, label, icon) ->
                        com.miletrack.app.ui.components.FloatingNavItem(
                            label = label,
                            icon = icon,
                            selected = route == dest,
                            testTag = "nav_$dest",
                            onClick = {
                                if (route != dest) {
                                    navController.navigate(dest) {
                                        popUpTo(Routes.DRIVES) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                        )
                    },
                )
            }
        },
    ) { padding ->
        CompositionLocalProvider(LocalBottomBarInset provides padding.calculateBottomPadding()) {
            NavHost(
                navController = navController,
                startDestination = Routes.DRIVES,
                modifier = Modifier.padding(padding),
            ) {
            composable(Routes.DRIVES) {
                DriveListScreen(
                    onAddManual = { navController.navigate(Routes.NEW_DRIVE) },
                    onEditDrive = { navController.navigate(Routes.editDrive(it)) },
                    onOpenRules = { navController.navigate(Routes.RULES) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.SUMMARY) {
                SummaryDashboardScreen(
                    onOpenUnclassifiedDrives = { navController.navigate(Routes.DRIVES) },
                    onAddTrip = { navController.navigate(Routes.NEW_DRIVE) },
                    onOpenSettings = {
                        navController.navigate(Routes.SETTINGS) {
                            popUpTo(Routes.DRIVES) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable(Routes.PLACES) { PlacesScreen() }
            composable(Routes.RULES) { RulesScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.SETTINGS) { SettingsScreen() }
            composable(Routes.NEW_DRIVE) {
                DriveEditScreen(driveId = null, onDone = { navController.popBackStack() })
            }
            composable(
                Routes.EDIT_DRIVE,
                arguments = listOf(navArgument("driveId") { type = NavType.LongType }),
            ) {
                val id = it.arguments?.getLong("driveId") ?: 0L
                DriveEditScreen(driveId = id, onDone = { navController.popBackStack() })
            }
            }
        }
    }
}