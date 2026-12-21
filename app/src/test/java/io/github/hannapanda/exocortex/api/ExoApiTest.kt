package io.github.hannapanda.exocortex.api

import io.github.hannapanda.exocortex.TestClock
import io.github.hannapanda.exocortex.TestStore
import io.github.hannapanda.exocortex.auth.AuthManager
import io.github.hannapanda.exocortex.auth.AuthState
import io.github.hannapanda.exocortex.auth.SessionStore
import io.github.hannapanda.exocortex.auth.StoredSession
import io.github.hannapanda.exocortex.auth.TokenClient
import io.github.hannapanda.exocortex.fixture
import io.github.hannapanda.exocortex.jsonResponse
import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.net.SessionEndReason
import io.github.hannapanda.exocortex.testHttp
import io.github.hannapanda.exocortex.tokenJson
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExoApiTest {

    private val server = MockWebServer()
    private val clock = TestClock()
    private val t = TestStore()
    private lateinit var auth: AuthManager
    private lateinit var api: ExoApi

    @Before fun start() {
        server.start()
        setUp(testHttp())
    }

    @After fun stop() = server.close()

    private fun setUp(http: OkHttpClient) {
        auth = AuthManager(t.store, TokenClient(http), clock)
        api = ExoApi(http, auth, retryDelayMillis = 1)
        t.store.writeSession(StoredSession(server.url("/").toString(), "exoa_1", "exor_1", clock.now + 900_000))
        runBlocking { auth.load() }
    }

    private fun <T> failure(type: Class<T>, block: suspend () -> Unit): T where T : Throwable =
        assertThrows(type) { runBlocking { block() } }

    @Test fun `lists workspaces with the bearer token`() = runTest {
        server.enqueue(jsonResponse(fixture("workspaces.list.response.json")))

        val workspaces = api.workspaces()

        assertEquals(listOf(Workspace("ws_fixture_0001", "Fixture Workspace", "OWNER")), workspaces)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/workspaces", request.url.encodedPath)
        assertEquals("Bearer exoa_1", request.headers["Authorization"])
    }

    @Test fun `creates a conversation and sends a message`() = runTest {
        server.enqueue(jsonResponse(fixture("conversation.create.response.json")))
        server.enqueue(jsonResponse(fixture("message.post.response.json")))

        val conversation = api.createConversation("ws_fixture_0001")
        val sent = api.sendMessage(conversation.id, "Was steht heute an?")

        assertEquals("cnv_fixture_0001", conversation.id)
        assertEquals(RunStatus.PENDING, sent.run!!.runStatus)
        assertNull(sent.command)
        val create = server.takeRequest()
        assertEquals("/api/ai/conversations", create.url.encodedPath)
        assertEquals(
            """{"workspaceId":"ws_fixture_0001","documentId":null,"pageContextEnabled":false}""",
            create.body!!.utf8(),
        )
        val send = server.takeRequest()
        assertEquals("/api/ai/conversations/cnv_fixture_0001/messages", send.url.encodedPath)
        assertEquals("""{"content":"Was steht heute an?"}""", send.body!!.utf8())
    }

    @Test fun `reads each run state`() = runTest {
        for ((file, status) in listOf(
            "run.running.json" to RunStatus.RUNNING,
            "run.completed.json" to RunStatus.COMPLETED,
            "run.failed.json" to RunStatus.FAILED,
            "run.cancelled.json" to RunStatus.CANCELLED,
        )) {
            server.enqueue(jsonResponse(fixture(file)))
            assertEquals(status, api.run("run_fixture_0001").runStatus)
        }
    }

    @Test fun `an unknown run status does not crash`() = runTest {
        server.enqueue(jsonResponse(fixture("run.running.json").replace("\"running\"", "\"thinking_hard\"")))
        val run = api.run("run_fixture_0001")
        assertEquals(RunStatus.UNKNOWN, run.runStatus)
        assertTrue(!run.runStatus.terminal)
    }

    @Test fun `a hostile answer stays plain text`() = runTest {
        server.enqueue(jsonResponse(fixture("hostile.run.completed.json")))
        val run = api.run("run_fixture_0001")
        assertTrue(run.resultText!!.contains("<script"))
    }

    @Test fun `refuses an id that is not one path segment`() = runTest {
        failure(ExoFailure.UnexpectedResponse::class.java) { api.run("../admin") }
        assertEquals(0, server.requestCount)
    }

    @Test fun `an expired token is refreshed once and the request repeated`() = runTest {
        server.enqueue(jsonResponse(fixture("error.token-expired.json"), 401))
        server.enqueue(jsonResponse(tokenJson("exoa_2", "exor_2")))
        server.enqueue(jsonResponse(fixture("message.post.response.json")))

        api.sendMessage("cnv_fixture_0001", "Hallo")

        assertEquals("Bearer exoa_1", server.takeRequest().headers["Authorization"])
        assertEquals("/api/app-auth/token", server.takeRequest().url.encodedPath)
        val retried = server.takeRequest()
        assertEquals("Bearer exoa_2", retried.headers["Authorization"])
        assertEquals("""{"content":"Hallo"}""", retried.body!!.utf8())
    }

    @Test fun `a revoked token ends the session`() = runTest {
        server.enqueue(jsonResponse("""{"code":"api_token_invalid","message":"revoked","correlationId":"c1"}""", 401))

        val e = failure(ExoFailure.SignInRequired::class.java) { api.workspaces() }

        assertEquals(SessionEndReason.REVOKED, e.reason)
        assertSame(SessionStore.Read.Missing, t.store.readSession())
        assertTrue(auth.state.value is AuthState.SignedOut)
    }

    @Test fun `a second 401 after refresh ends the session`() = runTest {
        server.enqueue(jsonResponse(fixture("error.token-expired.json"), 401))
        server.enqueue(jsonResponse(tokenJson("exoa_2", "exor_2")))
        server.enqueue(jsonResponse(fixture("error.unauthenticated.json"), 401))

        failure(ExoFailure.SignInRequired::class.java) { api.workspaces() }
        assertSame(SessionStore.Read.Missing, t.store.readSession())
    }

    @Test fun `maps the error envelope with its correlation id`() = runTest {
        server.enqueue(jsonResponse(fixture("error.conversation-locked.json"), 409))
        val e = failure(ExoFailure.Api::class.java) { api.sendMessage("cnv_fixture_0001", "x") }
        assertEquals(409, e.status)
        assertEquals("ai_conversation_locked", e.code)
        assertTrue(e.correlationId!!.isNotEmpty())
    }

    @Test fun `maps rate limiting with Retry-After`() = runTest {
        server.enqueue(jsonResponse(fixture("error.rate-limited.json"), 429, "Retry-After" to "30"))
        val e = failure(ExoFailure.RateLimited::class.java) { api.sendMessage("cnv_fixture_0001", "x") }
        assertEquals(30L, e.retryAfterSeconds)
    }

    @Test fun `an html answer is unexpected`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "text/html").body("<html/>").build())
        failure(ExoFailure.UnexpectedResponse::class.java) { api.workspaces() }
    }

    @Test fun `an error without envelope is unexpected`() = runTest {
        server.enqueue(MockResponse.Builder().code(502).addHeader("Content-Type", "text/html").body("Bad Gateway").build())
        val e = failure(ExoFailure.UnexpectedResponse::class.java) { api.workspaces() }
        assertEquals(502, e.status)
    }

    @Test fun `a broken json answer is unexpected`() = runTest {
        server.enqueue(jsonResponse("""{"workspaces": [{"id": 1"""))
        failure(ExoFailure.UnexpectedResponse::class.java) { api.workspaces() }
    }

    @Test fun `refuses a huge answer`() = runTest {
        val huge = """{"workspaces":[],"pad":"${"x".repeat(3 * 1024 * 1024)}"}"""
        server.enqueue(jsonResponse(huge))
        failure(ExoFailure.ResponseTooLarge::class.java) { api.workspaces() }
    }

    @Test fun `GET retries a dropped connection`() = runTest {
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build())
        server.enqueue(jsonResponse(fixture("workspaces.list.response.json")))
        assertEquals(1, api.workspaces().size)
        assertEquals(2, server.requestCount)
    }

    @Test fun `GET gives up after three retries`() = runTest {
        repeat(4) { server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build()) }
        failure(ExoFailure.Network::class.java) { api.workspaces() }
        assertEquals(4, server.requestCount)
    }

    @Test fun `a message is never resent after a dropped connection`() = runTest {
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build())
        server.enqueue(jsonResponse(fixture("message.post.response.json")))
        failure(ExoFailure.Network::class.java) { api.sendMessage("cnv_fixture_0001", "x") }
        assertEquals(1, server.requestCount)
    }

    @Test fun `an unknown host is a network failure`() = runTest {
        val http = testHttp()
        val store = TestStore()
        val auth = AuthManager(store.store, TokenClient(http), clock)
        store.store.writeSession(StoredSession("https://does-not-exist.invalid/", "a", "r", clock.now + 900_000))
        val e = failure(ExoFailure.Network::class.java) { ExoApi(http, auth, 1).workspaces() }
        assertEquals(ExoFailure.Network.Kind.UNKNOWN_HOST, e.kind)
    }

    @Test fun `an untrusted certificate is a TLS failure`() = runTest {
        MockWebServer().use { tlsServer ->
            // A self-signed certificate the client does not trust. useHttps must come before start.
            val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
            tlsServer.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
            tlsServer.start()
            tlsServer.enqueue(jsonResponse(fixture("workspaces.list.response.json")))
            t.store.writeSession(StoredSession(tlsServer.url("/").toString(), "exoa_1", "exor_1", clock.now + 900_000))

            failure(ExoFailure.Tls::class.java) { api.workspaces() }
            assertEquals("https", tlsServer.url("/").scheme)
        }
    }

    @Test fun `optional request fields are left out`() = runTest {
        server.enqueue(jsonResponse(fixture("message.post.response.json")))
        api.sendMessage("cnv_fixture_0001", "x")
        assertEquals(false, server.takeRequest().body!!.utf8().contains("attachmentIds"))
    }
}
