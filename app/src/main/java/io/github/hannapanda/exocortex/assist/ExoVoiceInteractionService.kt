package io.github.hannapanda.exocortex.assist

import android.content.Intent
import android.service.voice.VoiceInteractionService
import io.github.hannapanda.exocortex.SpikeLog

/**
 * Path A. The system binds this service while the app holds the assistant role.
 * The session itself is created by [ExoSessionService].
 */
class ExoVoiceInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        SpikeLog.event(this, "vis.ready")
    }

    override fun onShutdown() {
        SpikeLog.event(this, "vis.shutdown")
        super.onShutdown()
    }

    override fun onLaunchVoiceAssistFromKeyguard() {
        SpikeLog.event(this, "vis.launchFromKeyguard")
        startActivity(
            Intent(this, AssistActivity::class.java)
                .putExtra(AssistActivity.EXTRA_ENTRY, "keyguard")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
