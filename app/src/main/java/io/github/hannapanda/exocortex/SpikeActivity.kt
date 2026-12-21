package io.github.hannapanda.exocortex

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.hannapanda.exocortex.assist.AssistMode
import io.github.hannapanda.exocortex.assist.ExoVoiceInteractionService
import io.github.hannapanda.exocortex.ui.ExoTheme

/** Spike #1 control screen: shows role status and the evidence log. Opened from the main screen. */
class SpikeActivity : ComponentActivity() {

    private val status = mutableStateOf(Status())

    private val requestRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        SpikeLog.event(this, "role.requestResult", "resultCode" to result.resultCode)
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ExoTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SpikeScreen(status.value)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val roleManager = getSystemService(RoleManager::class.java)
        status.value = Status(
            device = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            roleAvailable = roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT),
            roleHeld = roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT),
            visActive = VoiceInteractionService.isActiveService(
                this,
                ComponentName(this, ExoVoiceInteractionService::class.java),
            ),
            visEnabled = AssistMode.isVoiceInteractionEnabled(this),
            log = SpikeLog.read(this).reversed(),
        )
    }

    private fun onRequestRole() {
        val intent = getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
        SpikeLog.event(this, "role.request")
        runCatching { requestRole.launch(intent) }
            .onFailure { SpikeLog.event(this, "role.requestFailed", "error" to it.javaClass.simpleName) }
        refresh()
    }

    private fun openSettings(action: String) {
        runCatching { startActivity(Intent(action)) }
            .onFailure { SpikeLog.event(this, "settings.openFailed", "action" to action) }
    }

    private fun onToggleVoiceInteraction(enabled: Boolean) {
        AssistMode.setVoiceInteractionEnabled(this, enabled)
        SpikeLog.event(this, "mode.voiceInteraction", "enabled" to enabled)
        refresh()
    }

    private fun onClearLog() {
        SpikeLog.clear(this)
        refresh()
    }

    @Composable
    private fun SpikeScreen(s: Status) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("eXocortex Spike #1", style = MaterialTheme.typography.headlineSmall)
            Text(s.device, style = MaterialTheme.typography.bodySmall)
            Text(
                "Rolle verfügbar: ${s.roleAvailable}\n" +
                    "Rolle gehalten: ${s.roleHeld}\n" +
                    "VoiceInteractionService aktiv: ${s.visActive}",
                fontFamily = FontFamily.Monospace,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::onRequestRole) { Text("Rolle anfragen") }
                OutlinedButton(onClick = { openSettings(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) }) {
                    Text("Standard-Apps")
                }
            }
            OutlinedButton(onClick = { openSettings(Settings.ACTION_VOICE_INPUT_SETTINGS) }) {
                Text("Assistent-Einstellungen")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = s.visEnabled, onCheckedChange = ::onToggleVoiceInteraction)
                Text(
                    if (s.visEnabled) "  Pfad A: VoiceInteractionService" else "  Pfad B: nur ACTION_ASSIST",
                )
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ereignisse (neueste oben)", modifier = Modifier.weight(1f))
                OutlinedButton(onClick = ::onClearLog) { Text("Leeren") }
            }
            LazyColumn {
                items(s.log) { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }

    private data class Status(
        val device: String = "",
        val roleAvailable: Boolean = false,
        val roleHeld: Boolean = false,
        val visActive: Boolean = false,
        val visEnabled: Boolean = true,
        val log: List<String> = emptyList(),
    )
}
