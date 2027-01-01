package com.miletrack.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** Google Play wants the privacy policy reachable inside the app as well as in the listing. */
const val PRIVACY_POLICY_URL = "https://crcdigital.me/localmiles/privacy/"

/** Opens [url] in the browser, or shows the address when the phone has no browser. */
fun openWebPage(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}
