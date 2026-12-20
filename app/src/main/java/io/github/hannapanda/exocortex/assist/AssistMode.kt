package io.github.hannapanda.exocortex.assist

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Switches between path A (VoiceInteractionService) and path B (ACTION_ASSIST only)
 * by enabling or disabling the voice interaction components. Spike use only.
 */
object AssistMode {
    private val voiceComponents = listOf(
        ExoVoiceInteractionService::class.java,
        ExoSessionService::class.java,
        ExoRecognitionService::class.java,
    )

    fun isVoiceInteractionEnabled(context: Context): Boolean {
        val pm = context.packageManager
        val state = pm.getComponentEnabledSetting(ComponentName(context, ExoVoiceInteractionService::class.java))
        return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    fun setVoiceInteractionEnabled(context: Context, enabled: Boolean) {
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        voiceComponents.forEach { cls ->
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, cls),
                state,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
