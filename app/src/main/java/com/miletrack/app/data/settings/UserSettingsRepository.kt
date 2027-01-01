package com.miletrack.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.LiveCategory
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.model.StopTimeout
import com.miletrack.app.ui.theme.ThemeMode
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class UserSettings(
    val useMetric: Boolean = false,
    /** Always a value [com.miletrack.app.domain.model.StopTimeout] allows. */
    val stopTimeoutMinutes: Double = StopTimeout.DEFAULT_MINUTES,
    /** Dollars a mile per category, typed in by the user. Empty until they add one. */
    val mileageRates: MileageRates = MileageRates(),
    val workHoursEnabled: Boolean = false,
    val workHoursStart: LocalTime = LocalTime.of(9, 0),
    val workHoursEnd: LocalTime = LocalTime.of(17, 0),
    val trackingEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Which dark map to show in dark mode. */
    val darkMapLook: com.miletrack.app.map.DarkMapLook = com.miletrack.app.map.DarkMapLook.D,
    /** Passenger mode: trips detected while it is on are not saved. Not backed up. */
    val passenger: com.miletrack.app.domain.passenger.PassengerState = com.miletrack.app.domain.passenger.PassengerState.OFF,
    /** The app's main color, picked in Settings › Appearance. */
    val accentColor: com.miletrack.app.ui.theme.AccentColor = com.miletrack.app.ui.theme.AccentColor.ORANGE,
    /** Bluetooth MAC addresses of the user's car(s); connecting starts a trip, disconnecting ends it. */
    val carBluetoothAddresses: Set<String> = emptySet(),
    /** Join a new trip onto the previous one if the stop between them was shorter than this. 0 = off. */
    val joinStopsMinutes: Int = 10,
    /** Join road trip legs across longer gas/snack stops (up to 40 min) when the trip keeps going. */
    val joinRoadTrips: Boolean = true,
    /** Road trip merge suggestions the user said "Not now" to, as "previousId-nextId" pairs. */
    val dismissedMergeSuggestions: Set<String> = emptySet(),
    val weeklyReminderEnabled: Boolean = true,
    /** Put a * on reports next to trips whose address, times or miles were changed by hand. */
    val markEditedTrips: Boolean = true,
    /** Put the rates and dollar amounts on reports; off gives total miles only. */
    val amountsOnReports: Boolean = true,
    /** Colors the user picked per category (ARGB). Missing categories use the default color. */
    val categoryColors: Map<com.miletrack.app.domain.model.DriveCategory, Long> = emptyMap(),
)

class UserSettingsRepository(private val context: Context) {
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            useMetric = prefs[Keys.USE_METRIC] ?: false,
            stopTimeoutMinutes = StopTimeout.clean(
                prefs[Keys.STOP_TIMEOUT] ?: prefs[Keys.OLD_STOP_TIMEOUT_MIN]?.toDouble() ?: StopTimeout.DEFAULT_MINUTES,
            ),
            mileageRates = prefs[Keys.MILEAGE_RATES]?.let(MileageRates::parse)
                ?: MileageRates.fromOlderVersion(prefs[Keys.OLD_BUILT_IN_RATES] ?: true, prefs[Keys.OLD_MILEAGE_RATE]),
            workHoursEnabled = prefs[Keys.WORK_HOURS_ENABLED] ?: false,
            workHoursStart = parseTime(prefs[Keys.WORK_HOURS_START], LocalTime.of(9, 0)),
            workHoursEnd = parseTime(prefs[Keys.WORK_HOURS_END], LocalTime.of(17, 0)),
            trackingEnabled = prefs[Keys.TRACKING_ENABLED] ?: true,
            themeMode = parseTheme(prefs[Keys.THEME_MODE]),
            darkMapLook = com.miletrack.app.map.DarkMapLook.entries.firstOrNull { it.name == prefs[Keys.DARK_MAP_LOOK] }
                ?: com.miletrack.app.map.DarkMapLook.D,
            passenger = com.miletrack.app.domain.passenger.PassengerState(
                fromMillis = prefs[Keys.PASSENGER_FROM] ?: 0L,
                untilMillis = prefs[Keys.PASSENGER_UNTIL] ?: 0L,
                oneRide = prefs[Keys.PASSENGER_ONE_RIDE] ?: false,
            ),
            accentColor = com.miletrack.app.ui.theme.AccentColor.parse(prefs[Keys.ACCENT_COLOR]),
            carBluetoothAddresses = prefs[Keys.CAR_BT_ADDRESSES] ?: emptySet(),
            joinStopsMinutes = prefs[Keys.JOIN_STOPS_MIN] ?: 10,
            joinRoadTrips = prefs[Keys.JOIN_ROAD_TRIPS] ?: true,
            dismissedMergeSuggestions = prefs[Keys.DISMISSED_MERGES] ?: emptySet(),
            weeklyReminderEnabled = prefs[Keys.WEEKLY_REMINDER] ?: true,
            markEditedTrips = prefs[Keys.MARK_EDITED_TRIPS] ?: true,
            amountsOnReports = prefs[Keys.AMOUNTS_ON_REPORTS] ?: true,
            categoryColors = parseColors(prefs[Keys.CATEGORY_COLORS]),
        )
    }

    /** Category picked for the drive in progress; null when none. Not a setting, so not in [UserSettings] or backups. */
    val liveCategory: Flow<LiveCategory?> = context.dataStore.data.map { prefs ->
        val start = prefs[Keys.LIVE_CATEGORY_START] ?: return@map null
        LiveCategory(start, DriveCategory.parse(prefs[Keys.LIVE_CATEGORY]))
    }

    /** Remembers [category] for the drive that began at [driveStartMillis]; null forgets it. */
    suspend fun setLiveCategory(driveStartMillis: Long, category: DriveCategory?) {
        context.dataStore.edit { prefs ->
            if (category == null) {
                prefs.remove(Keys.LIVE_CATEGORY_START)
                prefs.remove(Keys.LIVE_CATEGORY)
            } else {
                prefs[Keys.LIVE_CATEGORY_START] = driveStartMillis
                prefs[Keys.LIVE_CATEGORY] = category.name
            }
        }
    }

    suspend fun update(block: (UserSettings) -> UserSettings) {
        val current = settingsReplay()
        val next = block(current)
        context.dataStore.edit { prefs ->
            prefs[Keys.USE_METRIC] = next.useMetric
            prefs[Keys.STOP_TIMEOUT] = StopTimeout.clean(next.stopTimeoutMinutes)
            prefs[Keys.MILEAGE_RATES] = next.mileageRates.encode()
            prefs.remove(Keys.OLD_MILEAGE_RATE)
            prefs.remove(Keys.OLD_BUILT_IN_RATES)
            prefs[Keys.WORK_HOURS_ENABLED] = next.workHoursEnabled
            prefs[Keys.WORK_HOURS_START] = next.workHoursStart.format(timeFmt)
            prefs[Keys.WORK_HOURS_END] = next.workHoursEnd.format(timeFmt)
            prefs[Keys.TRACKING_ENABLED] = next.trackingEnabled
            prefs[Keys.THEME_MODE] = next.themeMode.name
            prefs[Keys.DARK_MAP_LOOK] = next.darkMapLook.name
            prefs[Keys.PASSENGER_FROM] = next.passenger.fromMillis
            prefs[Keys.PASSENGER_UNTIL] = next.passenger.untilMillis
            prefs[Keys.PASSENGER_ONE_RIDE] = next.passenger.oneRide
            prefs[Keys.ACCENT_COLOR] = next.accentColor.name
            prefs[Keys.CAR_BT_ADDRESSES] = next.carBluetoothAddresses
            prefs[Keys.JOIN_STOPS_MIN] = next.joinStopsMinutes
            prefs[Keys.JOIN_ROAD_TRIPS] = next.joinRoadTrips
            prefs[Keys.DISMISSED_MERGES] = next.dismissedMergeSuggestions
            prefs[Keys.WEEKLY_REMINDER] = next.weeklyReminderEnabled
            prefs[Keys.MARK_EDITED_TRIPS] = next.markEditedTrips
            prefs[Keys.AMOUNTS_ON_REPORTS] = next.amountsOnReports
            prefs[Keys.CATEGORY_COLORS] = next.categoryColors.entries
                .joinToString(";") { (c, argb) -> "${c.name}=${java.lang.Long.toHexString(argb)}" }
        }
    }

    private suspend fun settingsReplay(): UserSettings = settings.first()

    private fun parseTime(raw: String?, fallback: LocalTime): LocalTime =
        runCatching { LocalTime.parse(raw, timeFmt) }.getOrDefault(fallback)

    private fun parseTheme(raw: String?): ThemeMode =
        runCatching { ThemeMode.valueOf(raw ?: ThemeMode.SYSTEM.name) }.getOrDefault(ThemeMode.SYSTEM)

    private fun parseColors(raw: String?): Map<com.miletrack.app.domain.model.DriveCategory, Long> =
        raw.orEmpty().split(';').mapNotNull { part ->
            val (name, hex) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            val cat = runCatching { com.miletrack.app.domain.model.DriveCategory.valueOf(name) }.getOrNull()
            val argb = hex.toLongOrNull(16)
            if (cat != null && argb != null) cat to argb else null
        }.toMap()

    private object Keys {
        val USE_METRIC = booleanPreferencesKey("use_metric")
        val STOP_TIMEOUT = doublePreferencesKey("stop_timeout_minutes")
        /** Whole minutes, written by versions before the slider; only read when the new one is missing. */
        val OLD_STOP_TIMEOUT_MIN = intPreferencesKey("stop_timeout_min")
        val MILEAGE_RATES = stringPreferencesKey("mileage_rates")
        /** Written by versions with built-in rates; only read when [MILEAGE_RATES] is missing. */
        val OLD_MILEAGE_RATE = doublePreferencesKey("mileage_rate")
        val OLD_BUILT_IN_RATES = booleanPreferencesKey("use_irs_rates")
        val WORK_HOURS_ENABLED = booleanPreferencesKey("work_hours_enabled")
        val WORK_HOURS_START = stringPreferencesKey("work_hours_start")
        val WORK_HOURS_END = stringPreferencesKey("work_hours_end")
        val TRACKING_ENABLED = booleanPreferencesKey("tracking_enabled")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DARK_MAP_LOOK = stringPreferencesKey("dark_map_look")
        val PASSENGER_FROM = androidx.datastore.preferences.core.longPreferencesKey("passenger_from")
        val PASSENGER_UNTIL = androidx.datastore.preferences.core.longPreferencesKey("passenger_until")
        val PASSENGER_ONE_RIDE = androidx.datastore.preferences.core.booleanPreferencesKey("passenger_one_ride")
        val LIVE_CATEGORY_START = androidx.datastore.preferences.core.longPreferencesKey("live_category_start")
        val LIVE_CATEGORY = stringPreferencesKey("live_category")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val CAR_BT_ADDRESSES = stringSetPreferencesKey("car_bt_addresses")
        val JOIN_STOPS_MIN = intPreferencesKey("join_stops_min")
        val JOIN_ROAD_TRIPS = booleanPreferencesKey("join_road_trips")
        val DISMISSED_MERGES = stringSetPreferencesKey("dismissed_merge_suggestions")
        val WEEKLY_REMINDER = booleanPreferencesKey("weekly_reminder")
        val MARK_EDITED_TRIPS = booleanPreferencesKey("mark_edited_trips")
        val AMOUNTS_ON_REPORTS = booleanPreferencesKey("amounts_on_reports")
        val CATEGORY_COLORS = stringPreferencesKey("category_colors")
    }
}