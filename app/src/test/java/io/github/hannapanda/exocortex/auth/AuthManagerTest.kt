package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.TestClock
import io.github.hannapanda.exocortex.TestStore
import io.github.hannapanda.exocortex.form
import io.github.hannapanda.exocortex.jsonResponse
import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.net.SessionEndReason
import io.github.hannapanda.exocortex.testHttp
import io.github.hannapanda.exocortex.tokenJson
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class AuthManagerTest {

    private val server = MockWebServer()
    private val clock = TestClock()
    private val t = TestStore()
    private val auth = AuthManager(t.store, TokenClient(testHttp()), clock)
    private val redirectUri = "io.github.hannapanda.exocortex.debug:/oauth2redirect"

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun origin(): HttpUrl = server.url("/")

    /** Runs the browser part: begin, then deliver a redirect with the right state. */
    private suspend fun signIn(access: String = "exoa_1", refresh: String = "exor_1") {
        val page = auth.beginSignIn(origin(), redirectUri, "PandaPhone")
        server.enqueue(jsonResponse(tokenJson(access, refresh)))
        auth.completeSignIn("$redirectUri?code=c1&state=${page.queryParameter("state")}")
    }

    @Test fun `load reports signed out without session`() = runTest {
        auth.load()
        assertEquals(AuthState.SignedOut(), auth.state.value)
    }

    @Test fun `load reports locked while the device is locked`() = runTest {
        signIn()
        t.box.locked = true
        auth.load()
        assertSame(AuthState.Locked, auth.state.value)
    }

    @Test fun `full sign-in stores the session and sends the verifier`() = runTest {
        val page = auth.beginSignIn(origin(), redirectUri, "PandaPhone")
        val pending = (t.store.readPending() as SessionStore.Read.Found).value
        assertEquals(Pkce.challenge(pending.codeVerifier), page.queryParameter("code_challenge"))

        server.enqueue(jsonResponse(tokenJson("exoa_1", "exor_1")))
        auth.completeSignIn("$redirectUri?code=c1&state=${page.queryParameter("state")}")

        assertEquals(AuthState.SignedIn(origin()), auth.state.value)
        assertEquals(pending.codeVerifier, server.takeRequest().form()["code_verifier"])
        assertSame(SessionStore.Read.Missing, t.store.readPending())
        assertEquals("exoa_1", auth.accessGrant().accessToken)
    }

    @Test fun `a foreign redirect neither signs in nor cancels the real sign-in`() = runTest {
        val page = auth.beginSignIn(origin(), redirectUri, "PandaPhone")
        auth.completeSignIn("$redirectUri?code=evil&state=guess")
        assertTrue(auth.state.value is AuthState.SignedOut)
        assertEquals(0, server.requestCount)

        server.enqueue(jsonResponse(tokenJson("exoa_1", "exor_1")))
        auth.completeSignIn("$redirectUri?code=c1&state=${page.queryParameter("state")}")
        assertEquals(AuthState.SignedIn(origin()), auth.state.value)
    }

    @Test fun `denied consent ends signed out with the reason`() = runTest {
        val page = auth.beginSignIn(origin(), redirectUri, "PandaPhone")
        auth.completeSignIn("$redirectUri?error=access_denied&state=${page.queryParameter("state")}")
        val failure = (auth.state.value as AuthState.SignedOut).failure as ExoFailure.SignInAborted
        assertEquals(ExoFailure.SignInAborted.Reason.DENIED, failure.reason)
        assertSame(SessionStore.Read.Missing, t.store.readPending())
    }

    @Test fun `a refused code exchange ends signed out`() = runTest {
        val page = auth.beginSignIn(origin(), redirectUri, "PandaPhone")
        server.enqueue(jsonResponse("""{"error":"invalid_grant"}""", 400))
        auth.completeSignIn("$redirectUri?code=c1&state=${page.queryParameter("state")}")
        assertTrue((auth.state.value as AuthState.SignedOut).failure is ExoFailure.OAuth)
        assertSame(SessionStore.Read.Missing, t.store.readSession())
    }

    @Test fun `refreshes an access token shortly before it expires`() = runTest {
        signIn()
        server.takeRequest()
        clock.now += 900_000 - AuthManager.REFRESH_MARGIN_MILLIS
        server.enqueue(jsonResponse(tokenJson("exoa_2", "exor_2")))

        assertEquals("exoa_2", auth.accessGrant().accessToken)
        assertEquals("exor_1", server.takeRequest().form()["refresh_token"])
        // The rotated refresh token is stored.
        assertEquals("exor_2", (t.store.readSession() as SessionStore.Read.Found).value.refreshToken)
    }

    @Test fun `concurrent callers share one refresh`() = runBlocking {
        signIn()
        server.takeRequest()
        // Slow answer, so all five callers are waiting while the refresh runs.
        server.enqueue(
            MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
                .body(tokenJson("exoa_2", "exor_2")).bodyDelay(200, TimeUnit.MILLISECONDS).build(),
        )

        val grants = (1..5).map { async(kotlinx.coroutines.Dispatchers.IO) { auth.refreshAfterRejection("exoa_1") } }.awaitAll()

        assertTrue(grants.all { it.accessToken == "exoa_2" })
        assertEquals(2, server.requestCount)
    }

    @Test fun `invalid_grant on refresh ends the session and deletes the tokens`() = runTest {
        signIn()
        server.enqueue(jsonResponse("""{"error":"invalid_grant"}""", 400))

        val e = assertThrows(ExoFailure.SignInRequired::class.java) { runBlocking { auth.refreshAfterRejection("exoa_1") } }

        assertEquals(SessionEndReason.EXPIRED, e.reason)
        assertSame(SessionStore.Read.Missing, t.store.readSession())
        assertEquals(AuthState.SignedOut(e), auth.state.value)
    }

    @Test fun `a network failure on refresh keeps the session`() = runTest {
        signIn()
        server.close()
        assertThrows(ExoFailure.Network::class.java) { runBlocking { auth.refreshAfterRejection("exoa_1") } }
        assertTrue(t.store.readSession() is SessionStore.Read.Found)
    }

    @Test fun `sign-out revokes the refresh token and deletes everything`() = runTest {
        signIn()
        server.takeRequest()
        server.enqueue(jsonResponse("{}"))

        auth.signOut()

        val revoke = server.takeRequest()
        assertEquals("/api/app-auth/revoke", revoke.url.encodedPath)
        assertEquals("exor_1", revoke.form()["token"])
        assertSame(SessionStore.Read.Missing, t.store.readSession())
        assertEquals(AuthState.SignedOut(), auth.state.value)
    }

    @Test fun `sign-out deletes local tokens also when the server fails`() = runTest {
        signIn()
        server.enqueue(MockResponse.Builder().code(500).body("down").build())
        auth.signOut()
        assertSame(SessionStore.Read.Missing, t.store.readSession())
        assertEquals(1, t.box.destroyed)
    }

    @Test fun `a locked device refuses the grant`() = runTest {
        signIn()
        t.box.locked = true
        assertThrows(ExoFailure.DeviceLocked::class.java) { runBlocking { auth.accessGrant() } }
        assertSame(AuthState.Locked, auth.state.value)
    }
}
