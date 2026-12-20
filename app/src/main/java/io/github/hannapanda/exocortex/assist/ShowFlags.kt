package io.github.hannapanda.exocortex.assist

import android.service.voice.VoiceInteractionSession

/** Turns VoiceInteractionSession.SHOW_* flags into readable names for the evidence log. */
object ShowFlags {
    private val names = listOf(
        VoiceInteractionSession.SHOW_WITH_ASSIST to "WITH_ASSIST",
        VoiceInteractionSession.SHOW_WITH_SCREENSHOT to "WITH_SCREENSHOT",
        VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE to "SOURCE_ASSIST_GESTURE",
        VoiceInteractionSession.SHOW_SOURCE_APPLICATION to "SOURCE_APPLICATION",
        VoiceInteractionSession.SHOW_SOURCE_ACTIVITY to "SOURCE_ACTIVITY",
        VoiceInteractionSession.SHOW_SOURCE_PUSH_TO_TALK to "SOURCE_PUSH_TO_TALK",
        VoiceInteractionSession.SHOW_SOURCE_NOTIFICATION to "SOURCE_NOTIFICATION",
        VoiceInteractionSession.SHOW_SOURCE_AUTOMOTIVE_SYSTEM_UI to "SOURCE_AUTOMOTIVE_SYSTEM_UI",
    )

    fun describe(flags: Int): String {
        val known = names.filter { (bit, _) -> flags and bit != 0 }
        val unknownBits = names.fold(flags) { rest, (bit, _) -> rest and bit.inv() }
        val parts = known.map { it.second } + if (unknownBits != 0) listOf("0x%x".format(unknownBits)) else emptyList()
        return if (parts.isEmpty()) "0" else parts.joinToString("|")
    }
}
