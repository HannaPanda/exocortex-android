package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.net.ExoFailure
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInRequestTest {

    private val now = 1_800_000_000_000L
    private val pending = PendingSignIn(
        server = "https://exo.example.org/",
        state = "state-123",
        codeVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
        redirectUri = "io.github.hannapanda.exocortex.debug:/oauth2redirect",
        createdAtMillis = now,
    )

    @Test fun `redirect uri follows the application id`() {
        assertEquals("io.github.hannapanda.exocortex:/oauth2redirect", SignInRequest.redirectUri("io.github.hannapanda.exocortex"))
    }

    @Test fun `authorization url carries every parameter the backend needs`() {
        val url = SignInRequest.authorizationUrl("https://exo.example.org/".toHttpUrl(), pending, "PandaPhone")
        assertEquals("https", url.scheme)
        assertEquals("exo.example.org", url.host)
        assertEquals("/app-verbinden", url.encodedPath)
        assertEquals("exocortex-android", url.queryParameter("client_id"))
        assertEquals(pending.redirectUri, url.queryParameter("redirect_uri"))
        assertEquals("code", url.queryParameter("response_type"))
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", url.queryParameter("code_challenge"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertEquals("state-123", url.queryParameter("state"))
        assertEquals("app", url.queryParameter("scope"))
        assertEquals("PandaPhone", url.queryParameter("device_name"))
        // The verifier itself never leaves the app.
        assertTrue(pending.codeVerifier !in url.toString())
    }

    @Test fun `device name is cut to 80 characters and cleaned`() {
        assertEquals(80, SignInRequest.cleanDeviceName("x".repeat(200)).length)
        assertEquals("Phone", SignInRequest.cleanDeviceName(" Ph\u0000one\n "))
        assertEquals("Android", SignInRequest.cleanDeviceName("  "))
    }

    @Test fun `returns the code of a matching redirect`() {
        val code = SignInRequest.codeFromRedirect("${pending.redirectUri}?code=abc%2B1&state=state-123", pending, now + 1000)
        assertEquals("abc+1", code)
    }

    @Test fun `refuses a redirect with another state`() =
        assertAborted(ExoFailure.SignInAborted.Reason.STATE_MISMATCH) {
            SignInRequest.codeFromRedirect("${pending.redirectUri}?code=abc&state=other", pending, now)
        }

    @Test fun `refuses a redirect without state`() =
        assertAborted(ExoFailure.SignInAborted.Reason.STATE_MISMATCH) {
            SignInRequest.codeFromRedirect("${pending.redirectUri}?code=abc", pending, now)
        }

    @Test fun `refuses a redirect to another path or scheme`() {
        assertAborted(ExoFailure.SignInAborted.Reason.MALFORMED) {
            SignInRequest.codeFromRedirect("io.github.hannapanda.exocortex.debug:/other?code=abc&state=state-123", pending, now)
        }
        assertAborted(ExoFailure.SignInAborted.Reason.MALFORMED) {
            SignInRequest.codeFromRedirect("io.github.hannapanda.exocortex:/oauth2redirect?code=abc&state=state-123", pending, now)
        }
    }

    @Test fun `reports denied consent`() =
        assertAborted(ExoFailure.SignInAborted.Reason.DENIED) {
            SignInRequest.codeFromRedirect("${pending.redirectUri}?error=access_denied&state=state-123", pending, now)
        }

    @Test fun `reports other oauth errors`() {
        val e = assertThrows(ExoFailure.OAuth::class.java) {
            SignInRequest.codeFromRedirect("${pending.redirectUri}?error=invalid_scope&state=state-123", pending, now)
        }
        assertEquals("invalid_scope", e.error)
    }

    @Test fun `refuses a stale sign-in`() =
        assertAborted(ExoFailure.SignInAborted.Reason.EXPIRED) {
            SignInRequest.codeFromRedirect(
                "${pending.redirectUri}?code=abc&state=state-123",
                pending,
                now + PendingSignIn.MAX_AGE_MILLIS + 1,
            )
        }

    @Test fun `refuses a redirect without pending sign-in`() =
        assertAborted(ExoFailure.SignInAborted.Reason.NO_PENDING_SIGN_IN) {
            SignInRequest.codeFromRedirect("${pending.redirectUri}?code=abc&state=state-123", null, now)
        }

    @Test fun `refuses a redirect without code`() =
        assertAborted(ExoFailure.SignInAborted.Reason.MALFORMED) {
            SignInRequest.codeFromRedirect("${pending.redirectUri}?state=state-123", pending, now)
        }

    private fun assertAborted(reason: ExoFailure.SignInAborted.Reason, block: () -> Unit) {
        val e = assertThrows(ExoFailure.SignInAborted::class.java) { block() }
        assertEquals(reason, e.reason)
    }
}
