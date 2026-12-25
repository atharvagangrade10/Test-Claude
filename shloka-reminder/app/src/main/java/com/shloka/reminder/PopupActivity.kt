package com.shloka.reminder

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The shloka as an alarm: over the lock screen, waking the display. */
class PopupActivity : ComponentActivity() {
    private var shloka by mutableStateOf<Shloka?>(null)
    private var ring = false
    private val letScreenSleep =
        Runnable { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (Build.VERSION.SDK_INT < 27) {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        load(intent)
        setContent {
            ShlokaTheme(dark = true) {
                shloka?.let {
                    key(it.id) {
                        PopupContent(
                            shloka = it,
                            onLater = {
                                Alarms.snooze(this, it.id, ring)
                                close()
                            },
                            onClose = ::close,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        load(intent)
    }

    private fun load(intent: Intent) {
        ring = intent.getBooleanExtra(Alarms.EXTRA_RING, false)
        val id = intent.getStringExtra(Alarms.EXTRA_SHLOKA)
        shloka = Store.get(this).data.value.shlokas.find { it.id == id }
        if (shloka == null) return close()
        // Long enough to notice and read, without lighting an unattended phone all night.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.removeCallbacks(letScreenSleep)
        window.decorView.postDelayed(letScreenSleep, 2 * 60_000L)
    }

    /** Any touch stops the ringing; the shloka stays up to be read. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) Alarms.acknowledge(this)
        return super.dispatchTouchEvent(event)
    }

    private fun close() {
        Alarms.acknowledge(this)
        finishAndRemoveTask()
    }

    companion object {
        fun intent(context: Context, shlokaId: String, ring: Boolean): Intent =
            Intent(context, PopupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(Alarms.EXTRA_SHLOKA, shlokaId)
                .putExtra(Alarms.EXTRA_RING, ring)
    }
}

@Composable
fun PopupContent(shloka: Shloka, onLater: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            Text(shloka.reference, style = MaterialTheme.typography.titleMedium, color = Color(0xFFAFC2CA))
            if (shloka.sanskrit.isNotEmpty()) {
                Text(shloka.sanskrit, style = SanskritStyle, color = Marigold, textAlign = TextAlign.Center)
            }
            if (shloka.transliteration.isNotEmpty()) {
                Text(
                    shloka.transliteration, style = TransliterationStyle,
                    color = Color(0xFFC9DAE0), textAlign = TextAlign.Center,
                )
            }
            if (shloka.translation.isNotEmpty()) {
                Text(shloka.translation, Modifier.fillMaxWidth(), style = TranslationStyle, color = Color.White)
            }
            if (shloka.note.isNotEmpty()) NoteBlock(shloka.note)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onLater, Modifier.weight(1f).heightIn(min = 56.dp)) {
                Text("Again in 10 min", color = Color(0xFFC9DAE0))
            }
            Button(
                onClose, Modifier.weight(1f).heightIn(min = 56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Marigold, contentColor = Night),
            ) { Text("Done", style = MaterialTheme.typography.titleMedium) }
        }
    }
}
