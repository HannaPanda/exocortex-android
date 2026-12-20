package io.github.hannapanda.exocortex.assist

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import io.github.hannapanda.exocortex.SpikeLog

class ExoSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        SpikeLog.event(this, "session.new", "argKeys" to args?.keySet()?.sorted())
        return ExoSession(this)
    }
}
