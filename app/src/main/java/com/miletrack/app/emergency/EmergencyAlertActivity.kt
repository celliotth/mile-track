package com.miletrack.app.emergency

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.miletrack.app.data.settings.EmergencySettingsRepository
import com.miletrack.app.domain.emergency.EmergencyAction
import com.miletrack.app.domain.emergency.EmergencySettings
import com.miletrack.app.ui.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The "I need help" screen. A countdown runs inside one huge "False alarm" button; if nobody taps
 * it, MileTrack texts and/or calls the emergency contact, per the user's settings.
 */
class EmergencyAlertActivity : ComponentActivity() {

    private sealed interface Phase {
        data object Loading : Phase
        data object NoContacts : Phase
        data class Counting(val remaining: Int) : Phase
        data object Sending : Phase
        data class Done(val steps: List<DispatchStep>) : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Loading)
    private var settings = EmergencySettings()
    private var player: MediaPlayer? = null
    private var dispatched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                // Back can't cancel the countdown by accident; the False alarm button does that.
                override fun handleOnBackPressed() {
                    if (phase !is Phase.Counting && phase !is Phase.Sending) finish()
                }
            },
        )
        lifecycleScope.launch {
            settings = EmergencySettingsRepository(this@EmergencyAlertActivity).current()
            phase = if (settings.isConfigured) {
                startAlarm()
                Phase.Counting(settings.countdownSeconds)
            } else {
                Phase.NoContacts
            }
        }
        setContent {
            MaterialTheme {
                val current = phase
                if (current is Phase.Counting) {
                    LaunchedEffect(current.remaining) {
                        if (current.remaining <= 0) {
                            sendNow()
                        } else {
                            delay(1_000)
                            if (phase == current) phase = Phase.Counting(current.remaining - 1)
                        }
                    }
                }
                AlertScreen(current)
            }
        }
    }

    override fun onDestroy() {
        stopAlarm()
        super.onDestroy()
    }

    private fun showOverLockScreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    private fun falseAlarm() {
        stopAlarm()
        finish()
    }

    private fun sendNow() {
        if (dispatched) return
        dispatched = true
        stopAlarm()
        phase = Phase.Sending
        lifecycleScope.launch {
            val steps = EmergencyDispatcher.dispatch(applicationContext, settings)
            phase = Phase.Done(steps)
        }
    }

    private fun resendLocation() {
        phase = Phase.Sending
        lifecycleScope.launch {
            val textOnly = settings.copy(action = EmergencyAction.TEXT_ONLY)
            phase = Phase.Done(EmergencyDispatcher.dispatch(applicationContext, textOnly))
        }
    }

    private fun dial911() {
        runCatching {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", "911", null)))
        }
    }

    private fun openSettings() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }

    private fun startAlarm() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(this@EmergencyAlertActivity, uri)
                isLooping = true
                prepare()
                start()
            }
        }
        vibrator()?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0))
    }

    private fun stopAlarm() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        vibrator()?.cancel()
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private fun whatHappens(): String {
        val who = settings.primaryContact?.displayName ?: "your contact"
        val everyone = if (settings.contacts.size > 1) "your emergency contacts" else who
        return when (settings.action) {
            EmergencyAction.TEXT_AND_CALL -> "At zero, LocalMiles texts your location to $everyone, then calls $who."
            EmergencyAction.TEXT_ONLY -> "At zero, LocalMiles texts your location to $everyone."
            EmergencyAction.CALL_ONLY -> "At zero, LocalMiles calls $who."
        }
    }

    @Composable
    private fun AlertScreen(current: Phase) {
        val red = Color(0xFFB3261E)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(red)
                .safeDrawingPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (current) {
                Phase.Loading -> Unit
                is Phase.Counting -> {
                    Text(
                        "This is an alert from LocalMiles",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "You asked for help. Is this a false alarm?",
                        color = Color.White,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        whatHappens(),
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                    )
                    Button(
                        onClick = { falseAlarm() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .semantics {
                                contentDescription = "False alarm, I'm OK. Help is called in ${current.remaining} seconds."
                            },
                        shape = RoundedCornerShape(32.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = red,
                        ),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("FALSE ALARM", fontSize = 40.sp, fontWeight = FontWeight.Black)
                            Text("I'm OK", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "${current.remaining}",
                                fontSize = 120.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Text("Calling for help in ${current.remaining} s", fontSize = 18.sp)
                        }
                    }
                    PlainButton(text = "Send help now") { sendNow() }
                }
                Phase.Sending -> CenteredMessage("Getting your location and contacting help…")
                is Phase.Done -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Help contacted", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        current.steps.forEach { step ->
                            Text(
                                (if (step.ok) "✓ " else "! ") + step.message,
                                color = Color.White,
                                fontSize = 20.sp,
                            )
                        }
                        Text(
                            "If you're hurt or in danger, call 911.",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    WhiteButton("Call 911") { dial911() }
                    if (settings.action.texts) {
                        WhiteButton("Text my location again") { resendLocation() }
                    }
                    PlainButton(text = "Close") { finish() }
                }
                Phase.NoContacts -> {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                        Text(
                            "No emergency contact is set up",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            "Add one in Settings → I need help. If you need help now, call 911.",
                            color = Color.White,
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    WhiteButton("Call 911") { dial911() }
                    WhiteButton("Set up emergency contacts") { openSettings() }
                    PlainButton(text = "Close") { finish() }
                }
            }
        }
    }

    @Composable
    private fun CenteredMessage(text: String) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Text(text, color = Color.White, fontSize = 24.sp, textAlign = TextAlign.Center)
        }
    }

    @Composable
    private fun WhiteButton(text: String, onClick: () -> Unit) {
        Button(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .height(64.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFFB3261E)),
        ) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
    }

    @Composable
    private fun PlainButton(text: String, onClick: () -> Unit) {
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
        ) { Text(text, fontSize = 18.sp) }
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, EmergencyAlertActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
