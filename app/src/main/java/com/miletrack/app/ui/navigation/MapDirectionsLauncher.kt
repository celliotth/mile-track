package com.miletrack.app.ui.navigation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.miletrack.app.domain.navigation.MapDirectionsUriBuilder

fun Context.launchMapDirections(
    latitude: Double,
    longitude: Double,
    label: String? = null,
    address: String? = null,
) {
    val navIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(MapDirectionsUriBuilder.navigationUri(latitude, longitude)),
    ).apply {
        setPackage(MapDirectionsUriBuilder.GOOGLE_MAPS_PACKAGE)
    }
    val canUseMaps = packageManager.resolveActivity(navIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
    if (canUseMaps) {
        startActivity(navIntent)
        return
    }
    val webUri = Uri.parse(
        MapDirectionsUriBuilder.webDirectionsUri(latitude, longitude, label, address),
    )
    startActivity(Intent(Intent.ACTION_VIEW, webUri))
}