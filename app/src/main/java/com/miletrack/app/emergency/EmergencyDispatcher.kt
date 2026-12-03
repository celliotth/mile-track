package com.miletrack.app.emergency

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.miletrack.app.BuildConfig
import com.miletrack.app.domain.emergency.EmergencyAlert
import com.miletrack.app.domain.emergency.EmergencyContact
import com.miletrack.app.domain.emergency.EmergencySettings
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** One line of the result screen, e.g. "Text sent to Jane" or "Couldn't text Bob". */
data class DispatchStep(val ok: Boolean, val message: String)

/** Sends the emergency texts and places the call once the countdown runs out. */
object EmergencyDispatcher {

    fun hasTelephony(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    /** The Google Play build can't send texts itself (no SEND_SMS); it opens the messaging app. */
    val sendsTextsDirectly: Boolean get() = BuildConfig.SIDELOAD

    fun canSendSms(context: Context): Boolean =
        sendsTextsDirectly && granted(context, Manifest.permission.SEND_SMS)

    fun canCall(context: Context): Boolean = granted(context, Manifest.permission.CALL_PHONE)

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Best current location: a fresh fix if one arrives within a few seconds, else the last known one. */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(context: Context): Location? {
        if (!granted(context, Manifest.permission.ACCESS_FINE_LOCATION) &&
            !granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            return null
        }
        val fused = LocationServices.getFusedLocationProviderClient(context)
        val fresh = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val cancel = CancellationTokenSource()
                cont.invokeOnCancellation { cancel.cancel() }
                fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        }
        if (fresh != null) return fresh
        return withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                fused.lastLocation
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    fun timeLabel(context: Context, millis: Long = System.currentTimeMillis()): String =
        DateFormat.getTimeFormat(context).format(millis)

    /** Texts every contact. Returns one step per contact. */
    fun sendTexts(context: Context, contacts: List<EmergencyContact>, message: String): List<DispatchStep> {
        if (!hasTelephony(context)) {
            return listOf(DispatchStep(false, "This device can't send texts."))
        }
        if (!canSendSms(context)) {
            // Without the SMS permission, open the messaging app with the text and every contact
            // filled in, so one tap on Send still gets it out (same idea as the dialer fallback).
            val to = contacts.joinToString(";") { it.phone }
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(to)))
                .putExtra("sms_body", message)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = runCatching { context.startActivity(intent) }.isSuccess
            return listOf(
                DispatchStep(
                    false,
                    if (opened && !sendsTextsDirectly) {
                        "Your messaging app opened with the text ready. Tap Send."
                    } else if (opened) {
                        "Texting isn't allowed for MileTrack, so your messaging app opened with the text ready. Tap Send."
                    } else if (!sendsTextsDirectly) {
                        "Couldn't open a messaging app to text your contacts."
                    } else {
                        "Texting isn't allowed for MileTrack. Turn it on in Settings → I need help."
                    },
                ),
            )
        }
        val sms = smsManager(context)
        return contacts.map { contact ->
            runCatching {
                val parts = sms.divideMessage(message)
                if (parts.size > 1) {
                    sms.sendMultipartTextMessage(contact.phone, null, parts, null, null)
                } else {
                    sms.sendTextMessage(contact.phone, null, message, null, null)
                }
            }.fold(
                onSuccess = { DispatchStep(true, "Text sent to ${contact.displayName}") },
                onFailure = { DispatchStep(false, "Couldn't text ${contact.displayName}") },
            )
        }
    }

    /**
     * Calls the contact. With the call permission the call starts on its own; without it the
     * dialer opens with the number filled in and the person has to tap call.
     */
    fun placeCall(context: Context, contact: EmergencyContact): DispatchStep {
        if (!hasTelephony(context)) return DispatchStep(false, "This device can't make phone calls.")
        val uri = Uri.fromParts("tel", contact.phone, null)
        val direct = canCall(context)
        val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.fold(
            onSuccess = {
                if (direct) {
                    DispatchStep(true, "Calling ${contact.displayName}")
                } else {
                    DispatchStep(false, "Calling isn't allowed for MileTrack, so the dialer opened. Tap call.")
                }
            },
            onFailure = { DispatchStep(false, "Couldn't call ${contact.displayName}") },
        )
    }

    /** Runs the whole alert: location, texts, then the call, per the user's settings. */
    suspend fun dispatch(context: Context, settings: EmergencySettings): List<DispatchStep> {
        val steps = mutableListOf<DispatchStep>()
        val contacts = settings.contacts
        if (contacts.isEmpty()) return listOf(DispatchStep(false, "No emergency contact is set up."))
        if (settings.action.texts) {
            val location = currentLocation(context)
            val message = EmergencyAlert.alertMessage(
                userName = settings.userName,
                latitude = location?.latitude,
                longitude = location?.longitude,
                timeLabel = timeLabel(context),
            )
            steps += sendTexts(context, contacts, message)
        }
        if (settings.action.calls) {
            steps += placeCall(context, contacts.first())
        }
        return steps
    }

    /** Sends the clearly-marked test text from Settings. */
    fun sendTest(context: Context, settings: EmergencySettings): List<DispatchStep> =
        sendTexts(context, settings.contacts, EmergencyAlert.testMessage(settings.userName))

    @Suppress("DEPRECATION")
    private fun smsManager(context: Context): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
        }
}
