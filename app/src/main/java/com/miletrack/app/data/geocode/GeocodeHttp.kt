package com.miletrack.app.data.geocode

import com.miletrack.app.BuildConfig
import java.net.HttpURLConnection
import java.net.URI

internal object GeocodeHttp {
    const val USER_AGENT: String =
        "LocalMiles/${BuildConfig.VERSION_NAME} (me.crcdigital.localmiles; on-device mileage tracker)"

    fun getText(url: String): String? = runCatching {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept", "application/json")
        conn.connectTimeout = 8_000
        conn.readTimeout = 8_000
        val code = conn.responseCode
        val body = if (code in 200..299) {
            conn.inputStream.bufferedReader().readText()
        } else {
            conn.errorStream?.bufferedReader()?.readText().orEmpty()
        }
        conn.disconnect()
        if (code in 200..299) body else null
    }.getOrNull()
}