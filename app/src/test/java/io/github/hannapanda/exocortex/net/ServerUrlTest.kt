package io.github.hannapanda.exocortex.net

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerUrlTest {

    private fun valid(input: String): String =
        (ServerUrl.parse(input) as ServerUrl.Result.Valid).origin.toString()

    private fun invalid(input: String): ServerUrl.Reason =
        (ServerUrl.parse(input) as ServerUrl.Result.Invalid).reason

    @Test fun `adds https to a bare host`() = assertEquals("https://exo.example.org/", valid("exo.example.org"))

    @Test fun `trims whitespace`() = assertEquals("https://exo.example.org/", valid("  exo.example.org \n"))

    @Test fun `keeps a non-default port`() = assertEquals("https://exo.example.org:8443/", valid("https://exo.example.org:8443"))

    @Test fun `drops path query and fragment`() =
        assertEquals("https://exo.example.org/", valid("https://exo.example.org/arbeitsbereich?x=1#top"))

    @Test fun `accepts upper case scheme`() = assertEquals("https://exo.example.org/", valid("HTTPS://Exo.Example.org"))

    @Test fun `refuses http`() = assertEquals(ServerUrl.Reason.NOT_HTTPS, invalid("http://exo.example.org"))

    @Test fun `refuses other schemes`() = assertEquals(ServerUrl.Reason.NOT_HTTPS, invalid("javascript://exo.example.org"))

    @Test fun `refuses empty input`() = assertEquals(ServerUrl.Reason.EMPTY, invalid("   "))

    @Test fun `refuses user info`() = assertEquals(ServerUrl.Reason.USER_INFO, invalid("https://me:secret@exo.example.org"))

    @Test fun `refuses a single word`() = assertEquals(ServerUrl.Reason.MALFORMED, invalid("exocortex"))

    @Test fun `refuses garbage`() = assertEquals(ServerUrl.Reason.MALFORMED, invalid("https://"))
}
