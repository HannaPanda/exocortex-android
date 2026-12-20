package io.github.hannapanda.exocortex.assist

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import io.github.hannapanda.exocortex.SpikeLog
import io.github.hannapanda.exocortex.ui.AssistPanel
import io.github.hannapanda.exocortex.ui.ExoTheme

/**
 * Path B. The system starts this activity with ACTION_ASSIST if the app holds
 * the assistant role without an active VoiceInteractionService.
 */
class AssistActivity : ComponentActivity() {

    private val info = mutableStateOf("")
    private val entry = mutableStateOf("ACTION_ASSIST")

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handle(intent, if (savedInstanceState == null) "assist.activity.create" else "assist.activity.recreate")
        setContent {
            ExoTheme {
                AssistPanel(
                    entryPoint = entry.value,
                    info = info.value,
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent, "assist.activity.newIntent")
    }

    private fun handle(intent: Intent, event: String) {
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        entry.value = intent.getStringExtra(EXTRA_ENTRY) ?: intent.action ?: "unbekannt"
        info.value = "gesperrt=$locked"
        SpikeLog.event(
            this,
            event,
            "action" to intent.action,
            "entry" to entry.value,
            "locked" to locked,
            "extraKeys" to intent.extras?.keySet()?.sorted(),
            "referrer" to referrer?.host,
        )
    }

    companion object {
        const val EXTRA_ENTRY = "io.github.hannapanda.exocortex.ENTRY"
    }
}
