package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.form
import io.github.hannapanda.exocortex.jsonResponse
import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.testHttp
import io.github.hannapanda.exocortex.tokenJson
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class TokenClientTest {

    private val server = MockWebServer()
    private val client = TokenClient(testHttp())
    private val pending = PendingSignIn("ignored", "state", "verifier-0123456789-0123456789-0123456789", "app.id:/oauth2redirect", 0)

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    @Test fun `exchanges the code with every form field`() = runTest {
        server.enqueue(jsonResponse(tokenJson("exoa_a", "exor_r")))

        val token = client.exchangeCode(server.url("/"), "the-code", pending)

        assertEquals("exoa_a", token.accessToken)
        assertEquals("exor_r", token.refreshToken)
        assertEquals(900, token.expiresIn)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/app-auth/token", request.url.encodedPath)
        assertEquals(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to "the-code",
                "redirect_uri" to "app.id:/oauth2redirect",
                "client_id" to "exocortex-android",
                "code_verifier" to pending.codeVerifier,
            ),
            request.form(),
        )
    }

    @Test fun `refreshes with the refresh token`() = runTest {
        server.enqueue(jsonResponse(tokenJson("exoa_2", "exor_2")))
        client.refresh(server.url("/"), "exor_1")
        assertEquals(
            mapOf("grant_type" to "refresh_token", "refresh_token" to "exor_1", "client_id" to "exocortex-android"),
            server.takeRequest().form(),
        )
    }

    @Test fun `revokes with token and client id`() = runTest {
        server.enqueue(jsonResponse("{}"))
        client.revoke(server.url("/"), "exor_1")
        val request = server.takeRequest()
        assertEquals("/api/app-auth/revoke", request.url.encodedPath)
        assertEquals(mapOf("token" to "exor_1", "client_id" to "exocortex-android"), request.form())
    }

    @Test fun `maps invalid_grant to an oauth failure`() = runTest {
        server.enqueue(jsonResponse("""{"error":"invalid_grant","error_description":"spent"}""", 400))
        val e = assertThrows(ExoFailure.OAuth::class.java) { kotlinx.coroutines.runBlocking { client.refresh(server.url("/"), "exor_1") } }
        assertEquals("invalid_grant", e.error)
    }

    @Test fun `a html page is no eXocortex server`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "text/html").body("<html></html>").build())
        assertThrows(ExoFailure.UnexpectedResponse::class.java) {
            kotlinx.coroutines.runBlocking { client.exchangeCode(server.url("/"), "c", pending) }
        }
    }

    @Test fun `a missing endpoint is no eXocortex server`() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("not found").build())
        val e = assertThrows(ExoFailure.UnexpectedResponse::class.java) {
            kotlinx.coroutines.runBlocking { client.exchangeCode(server.url("/"), "c", pending) }
        }
        assertEquals(404, e.status)
    }

    @Test fun `refuses an incomplete token answer`() = runTest {
        server.enqueue(jsonResponse("""{"access_token":"exoa_a","token_type":"Bearer","expires_in":900}"""))
        assertThrows(ExoFailure.UnexpectedResponse::class.java) {
            kotlinx.coroutines.runBlocking { client.exchangeCode(server.url("/"), "c", pending) }
        }
    }

    @Test fun `refuses a token type other than Bearer`() = runTest {
        server.enqueue(jsonResponse(tokenJson("a", "r").replace("Bearer", "MAC")))
        assertThrows(ExoFailure.UnexpectedResponse::class.java) {
            kotlinx.coroutines.runBlocking { client.exchangeCode(server.url("/"), "c", pending) }
        }
    }

    @Test fun `maps rate limiting`() = runTest {
        server.enqueue(jsonResponse("""{"code":"rate_limited","message":"slow down"}""", 429, "Retry-After" to "12"))
        val e = assertThrows(ExoFailure.RateLimited::class.java) {
            kotlinx.coroutines.runBlocking { client.refresh(server.url("/"), "r") }
        }
        assertEquals(12L, e.retryAfterSeconds)
    }
}
