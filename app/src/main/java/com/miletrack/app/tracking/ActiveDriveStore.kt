package com.miletrack.app.tracking

import android.content.Context
import com.miletrack.app.domain.detection.DetectionPhase
import com.miletrack.app.domain.detection.EngineSnapshot
import com.miletrack.app.domain.detection.GpsSample
import com.miletrack.app.domain.detection.RoutePoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps the in-progress drive on disk so it survives Android killing the tracking service
 * (low memory, aggressive battery savers). Written atomically: temp file, then rename.
 */
class ActiveDriveStore(context: Context) {
    private val file = File(context.filesDir, "active_drive.json")
    private val temp = File(context.filesDir, "active_drive.json.tmp")

    fun save(snapshot: EngineSnapshot) {
        runCatching {
            temp.writeText(encode(snapshot).toString())
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }

    fun load(): EngineSnapshot? = runCatching {
        if (!file.exists()) return null
        decode(JSONObject(file.readText()))
    }.getOrNull()

    fun clear() {
        file.delete()
        temp.delete()
    }

    private fun encode(s: EngineSnapshot) = JSONObject().apply {
        put("v", 1)
        put("phase", s.phase.name)
        put("driveStart", sampleToJson(s.driveStart))
        s.lastMoving?.let { put("lastMoving", sampleToJson(it)) }
        s.lastSample?.let { put("lastSample", sampleToJson(it)) }
        s.stopStartedAtMillis?.let { put("stopStartedAtMillis", it) }
        put("totalMeters", s.totalMeters)
        s.lastAccepted?.let { put("lastAccepted", sampleToJson(it)) }
        put(
            "path",
            JSONArray(s.path.map { JSONArray().put(it.timestampMillis).put(it.latitude).put(it.longitude) }),
        )
    }

    private fun decode(o: JSONObject): EngineSnapshot {
        val path = o.getJSONArray("path").let { arr ->
            List(arr.length()) { i ->
                val p = arr.getJSONArray(i)
                RoutePoint(p.getLong(0), p.getDouble(1), p.getDouble(2))
            }
        }
        return EngineSnapshot(
            phase = DetectionPhase.valueOf(o.getString("phase")),
            driveStart = jsonToSample(o.getJSONObject("driveStart")),
            lastMoving = o.optJSONObject("lastMoving")?.let(::jsonToSample),
            lastSample = o.optJSONObject("lastSample")?.let(::jsonToSample),
            stopStartedAtMillis = if (o.has("stopStartedAtMillis")) o.getLong("stopStartedAtMillis") else null,
            totalMeters = o.getDouble("totalMeters"),
            lastAccepted = o.optJSONObject("lastAccepted")?.let(::jsonToSample),
            path = path,
        )
    }

    private fun sampleToJson(s: GpsSample) = JSONObject().apply {
        put("t", s.timestampMillis)
        put("lat", s.latitude)
        put("lng", s.longitude)
        put("speed", s.speedMetersPerSecond.toDouble())
        put("acc", s.accuracyMeters.toDouble())
        put("hasSpeed", s.hasSpeed)
        put("sat", s.satellite)
    }

    private fun jsonToSample(o: JSONObject) = GpsSample(
        timestampMillis = o.getLong("t"),
        latitude = o.getDouble("lat"),
        longitude = o.getDouble("lng"),
        speedMetersPerSecond = o.getDouble("speed").toFloat(),
        accuracyMeters = o.getDouble("acc").toFloat(),
        hasSpeed = o.optBoolean("hasSpeed", true),
        satellite = o.optBoolean("sat", false),
    )
}
