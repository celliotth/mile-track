package com.miletrack.app.domain.backup

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.local.DrivePointEntity
import com.miletrack.app.data.local.OdometerReadingEntity
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.model.MileageRates
import org.json.JSONArray
import org.json.JSONObject

const val BACKUP_SCHEMA_VERSION = 1
const val BACKUP_FILE_PREFIX = "localmiles-backup-"

/** Backups written before the rename to LocalMiles. Still recognised for pruning. */
const val LEGACY_BACKUP_FILE_PREFIX = "miletrack-backup-"

enum class AutoBackupSchedule {
    OFF,
    DAILY,
    WEEKLY,
}

enum class RestoreMode {
    REPLACE,
    MERGE,
}

data class MileTrackBackupFile(
    val schemaVersion: Int = BACKUP_SCHEMA_VERSION,
    val exportedAtMillis: Long,
    val appVersion: String,
    val drives: List<DriveEntity>,
    val places: List<PlaceEntity>,
    val rules: List<RuleEntity>,
    val settings: UserSettings,
    /** GPS trails, keyed by the drive ids in [drives]. Optional so older backups still load. */
    val routePoints: List<DrivePointEntity> = emptyList(),
    val odometerReadings: List<OdometerReadingEntity> = emptyList(),
)

object BackupCodec {
    fun encode(backup: MileTrackBackupFile): String {
        val root = contentRoot(backup)
        root.put("exportedAtMillis", backup.exportedAtMillis)
        root.put("appVersion", backup.appVersion)
        return root.toString(2)
    }

    /** Payload for change detection — excludes volatile export metadata. */
    fun encodeContentOnly(backup: MileTrackBackupFile): String {
        return contentRoot(backup).toString(2)
    }

    private fun contentRoot(backup: MileTrackBackupFile): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", backup.schemaVersion)
        root.put("drives", JSONArray(backup.drives.map { driveToJson(it) }))
        root.put("places", JSONArray(backup.places.map { placeToJson(it) }))
        root.put("rules", JSONArray(backup.rules.map { ruleToJson(it) }))
        root.put("settings", settingsToJson(backup.settings))
        if (backup.routePoints.isNotEmpty()) {
            // Compact arrays [driveId, timestampMillis, lat, lng]: routes are the bulk of a backup.
            root.put(
                "routes",
                JSONArray(
                    backup.routePoints.map {
                        JSONArray().put(it.driveId).put(it.timestampMillis).put(it.latitude).put(it.longitude)
                    },
                ),
            )
        }
        if (backup.odometerReadings.isNotEmpty()) {
            root.put(
                "odometer",
                JSONArray(
                    backup.odometerReadings.map {
                        JSONObject()
                            .put("timestampMillis", it.timestampMillis)
                            .put("reading", it.reading)
                            .put("note", it.note)
                    },
                ),
            )
        }
        return root
    }

    fun decode(json: String): MileTrackBackupFile {
        val root = JSONObject(json)
        val version = root.getInt("schemaVersion")
        require(version == BACKUP_SCHEMA_VERSION) { "Unsupported backup schema $version" }
        val drives = root.getJSONArray("drives").let { arr ->
            List(arr.length()) { i -> jsonToDrive(arr.getJSONObject(i)) }
        }
        val places = root.getJSONArray("places").let { arr ->
            List(arr.length()) { i -> jsonToPlace(arr.getJSONObject(i)) }
        }
        val rules = root.getJSONArray("rules").let { arr ->
            List(arr.length()) { i -> jsonToRule(arr.getJSONObject(i)) }
        }
        return MileTrackBackupFile(
            schemaVersion = version,
            exportedAtMillis = root.getLong("exportedAtMillis"),
            appVersion = root.getString("appVersion"),
            drives = drives,
            places = places,
            rules = rules,
            settings = jsonToSettings(root.getJSONObject("settings")),
            routePoints = root.optJSONArray("routes")?.let { arr ->
                List(arr.length()) { i ->
                    val p = arr.getJSONArray(i)
                    DrivePointEntity(
                        driveId = p.getLong(0),
                        timestampMillis = p.getLong(1),
                        latitude = p.getDouble(2),
                        longitude = p.getDouble(3),
                    )
                }
            } ?: emptyList(),
            odometerReadings = root.optJSONArray("odometer")?.let { arr ->
                List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    OdometerReadingEntity(
                        timestampMillis = o.getLong("timestampMillis"),
                        reading = o.getDouble("reading"),
                        note = o.optString("note", ""),
                    )
                }
            } ?: emptyList(),
        )
    }

    private fun driveToJson(d: DriveEntity) = JSONObject().apply {
        put("id", d.id)
        put("startTimeMillis", d.startTimeMillis)
        put("endTimeMillis", d.endTimeMillis)
        put("startLatitude", d.startLatitude)
        put("startLongitude", d.startLongitude)
        put("endLatitude", d.endLatitude)
        put("endLongitude", d.endLongitude)
        put("startAddress", d.startAddress)
        put("endAddress", d.endAddress)
        put("distanceMiles", d.distanceMiles)
        put("category", d.category.name)
        put("purposeNotes", d.purposeNotes)
        put("isManual", d.isManual)
        put("appliedRuleId", d.appliedRuleId ?: JSONObject.NULL)
        put("organization", d.organization)
        put("edited", d.edited)
        d.recordedMiles?.let { put("recordedMiles", it) }
    }

    private fun jsonToDrive(o: JSONObject) = DriveEntity(
        id = o.getLong("id"),
        startTimeMillis = o.getLong("startTimeMillis"),
        endTimeMillis = o.getLong("endTimeMillis"),
        startLatitude = o.getDouble("startLatitude"),
        startLongitude = o.getDouble("startLongitude"),
        endLatitude = o.getDouble("endLatitude"),
        endLongitude = o.getDouble("endLongitude"),
        startAddress = o.getString("startAddress"),
        endAddress = o.getString("endAddress"),
        distanceMiles = o.getDouble("distanceMiles"),
        category = com.miletrack.app.domain.model.DriveCategory.valueOf(o.getString("category")),
        purposeNotes = o.optString("purposeNotes", ""),
        isManual = o.optBoolean("isManual", false),
        appliedRuleId = if (o.isNull("appliedRuleId")) null else o.getLong("appliedRuleId"),
        organization = o.optString("organization", ""),
        edited = o.optBoolean("edited", false),
        recordedMiles = if (o.isNull("recordedMiles")) null else o.getDouble("recordedMiles"),
    )

    private fun placeToJson(p: PlaceEntity) = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("formattedAddress", p.formattedAddress)
        put("latitude", p.latitude)
        put("longitude", p.longitude)
        put("radiusMeters", p.radiusMeters)
        put("organization", p.organization)
        put("category", p.category.name)
    }

    private fun jsonToPlace(o: JSONObject) = PlaceEntity(
        id = o.getLong("id"),
        name = o.getString("name"),
        formattedAddress = o.optString("formattedAddress", ""),
        latitude = o.getDouble("latitude"),
        longitude = o.getDouble("longitude"),
        radiusMeters = o.optDouble("radiusMeters", 200.0),
        organization = o.optString("organization", ""),
        category = com.miletrack.app.domain.model.DriveCategory.parse(o.optString("category")),
    )

    private fun ruleToJson(r: RuleEntity) = JSONObject().apply {
        put("id", r.id)
        put("placeId", r.placeId)
        put("anchor", r.anchor.name)
        put("category", r.category.name)
        put("radiusMeters", r.radiusMeters)
        put("enabled", r.enabled)
        put("suggested", r.suggested)
    }

    private fun jsonToRule(o: JSONObject) = RuleEntity(
        id = o.getLong("id"),
        placeId = o.getLong("placeId"),
        anchor = com.miletrack.app.domain.model.RuleAnchor.valueOf(o.getString("anchor")),
        category = com.miletrack.app.domain.model.DriveCategory.valueOf(o.getString("category")),
        radiusMeters = o.getDouble("radiusMeters"),
        enabled = o.optBoolean("enabled", true),
        suggested = o.optBoolean("suggested", false),
    )

    private fun settingsToJson(s: UserSettings) = JSONObject().apply {
        put("useMetric", s.useMetric)
        put("stopTimeoutMinutes", s.stopTimeoutMinutes)
        put("mileageRates", s.mileageRates.encode())
        put("workHoursEnabled", s.workHoursEnabled)
        put("workHoursStart", s.workHoursStart.toString())
        put("workHoursEnd", s.workHoursEnd.toString())
        put("trackingEnabled", s.trackingEnabled)
        put("themeMode", s.themeMode.name)
        put("accentColor", s.accentColor.name)
        put("joinStopsMinutes", s.joinStopsMinutes)
        put("joinRoadTrips", s.joinRoadTrips)
        put("weeklyReminderEnabled", s.weeklyReminderEnabled)
        put("markEditedTrips", s.markEditedTrips)
        put("amountsOnReports", s.amountsOnReports)
        // Car Bluetooth addresses are per-phone hardware, so they are deliberately not backed up.
    }

    private fun jsonToSettings(o: JSONObject) = UserSettings(
        useMetric = o.optBoolean("useMetric", false),
        stopTimeoutMinutes = com.miletrack.app.domain.model.StopTimeout.clean(
            o.optDouble("stopTimeoutMinutes", com.miletrack.app.domain.model.StopTimeout.DEFAULT_MINUTES),
        ),
        mileageRates = if (o.has("mileageRates")) {
            MileageRates.parse(o.getString("mileageRates"))
        } else {
            // Backups from versions with built-in rates.
            MileageRates.fromOlderVersion(o.optBoolean("useIrsRates", true), o.optDouble("mileageRate").takeUnless { it.isNaN() })
        },
        workHoursEnabled = o.optBoolean("workHoursEnabled", false),
        workHoursStart = java.time.LocalTime.parse(o.optString("workHoursStart", "09:00")),
        workHoursEnd = java.time.LocalTime.parse(o.optString("workHoursEnd", "17:00")),
        trackingEnabled = o.optBoolean("trackingEnabled", true),
        themeMode = com.miletrack.app.ui.theme.ThemeMode.valueOf(
            o.optString("themeMode", com.miletrack.app.ui.theme.ThemeMode.SYSTEM.name),
        ),
        accentColor = com.miletrack.app.ui.theme.AccentColor.parse(o.optString("accentColor", "ORANGE")),
        joinStopsMinutes = o.optInt("joinStopsMinutes", 10),
        joinRoadTrips = o.optBoolean("joinRoadTrips", true),
        weeklyReminderEnabled = o.optBoolean("weeklyReminderEnabled", true),
        markEditedTrips = o.optBoolean("markEditedTrips", true),
        amountsOnReports = o.optBoolean("amountsOnReports", true),
    )
}