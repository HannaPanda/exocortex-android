package io.github.hannapanda.exocortex.assist

import android.service.voice.VoiceInteractionSession
import org.junit.Assert.assertEquals
import org.junit.Test

class ShowFlagsTest {
    @Test
    fun zeroIsZero() {
        assertEquals("0", ShowFlags.describe(0))
    }

    @Test
    fun sideButtonGestureIsNamed() {
        assertEquals(
            "SOURCE_ASSIST_GESTURE",
            ShowFlags.describe(VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE),
        )
    }

    @Test
    fun combinedFlagsKeepDeclarationOrder() {
        val flags = VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE or
            VoiceInteractionSession.SHOW_WITH_ASSIST
        assertEquals("WITH_ASSIST|SOURCE_ASSIST_GESTURE", ShowFlags.describe(flags))
    }

    @Test
    fun unknownBitsAreShownInHex() {
        val unknown = 1 shl 30
        assertEquals(
            "WITH_ASSIST|0x40000000",
            ShowFlags.describe(VoiceInteractionSession.SHOW_WITH_ASSIST or unknown),
        )
    }
}
