package io.github.hannapanda.exocortex.api

import io.github.hannapanda.exocortex.auth.AccessGrant
import io.github.hannapanda.exocortex.auth.AuthManager
import io.github.hannapanda.exocortex.net.ApiJson
import io.github.hannapanda.exocortex.net.RequestJson
import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.net.SessionEndReason
import io.github.hannapanda.exocortex.net.bodyText
import io.github.hannapanda.exocortex.net.isJson
import io.github.hannapanda.exocortex.net.send
import io.github.hannapanda.exocortex.net.toApiFailure
import kotlinx.coroutines.delay
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The REST endpoints of API contract version 1, section 4.
 *
 * Every call carries the bearer token. `401 api_token_expired` refreshes once
 * and repeats the request; the server refused the first attempt before doing
 * anything, so this is also safe for `POST …/messages`.
 */
class ExoApi(
    private val http: OkHttpClient,
    private val auth: AuthManager,
    private val retryDelayMillis: Long = 500,
) {

    suspend fun workspaces(): List<Workspace> =
        get("/api/workspaces", WorkspaceList.serializer()).workspaces

    suspend fun createConversation(workspaceId: String): Conversation =
        post(
            "/api/ai/conversations",
            json(
                CreateConversationRequest.serializer(),
                CreateConversationRequest(workspaceId, documentId = null, pageContextEnabled = false),
            ),
            ConversationEnvelope.serializer(),
        ).conversation

    /** Never retried on its own: a repeated send can start a second run. */
    suspend fun sendMessage(conversationId: String, content: String): SendMessageResponse =
        post(
            "/api/ai/conversations/${segment(conversationId)}/messages",
            json(SendMessageRequest.serializer(), SendMessageRequest(content)),
            SendMessageResponse.serializer(),
        )

    suspend fun run(runId: String): AiRun = get("/api/ai/runs/${segment(runId)}", AiRun.serializer())

    private suspend fun <T> get(path: String, deserializer: DeserializationStrategy<T>): T {
        // GET is idempotent: retry network failures with backoff, at most 3 times (contract section 7).
        var attempt = 0
        while (true) {
            try {
                return authorized(deserializer) { server -> Request.Builder().url(url(server, path)).get() }
            } catch (e: ExoFailure.Network) {
                if (++attempt > MAX_RETRIES) throw e
                delay(retryDelayMillis shl (attempt - 1))
            }
        }
    }

    private suspend fun <T> post(path: String, body: RequestBody, deserializer: DeserializationStrategy<T>): T =
        authorized(deserializer) { server -> Request.Builder().url(url(server, path)).post(body) }

    private suspend fun <T> authorized(
        deserializer: DeserializationStrategy<T>,
        build: (HttpUrl) -> Request.Builder,
    ): T {
        var grant = auth.accessGrant()
        var response = http.send(build(grant.server).bearer(grant).build())

        if (response.code == 401) {
            val failure = response.toApiFailure()
            grant = when ((failure as? ExoFailure.Api)?.code) {
                "api_token_expired", "unauthenticated" -> auth.refreshAfterRejection(grant.accessToken)
                else -> throw handleUnauthorized(failure)
            }
            response = http.send(build(grant.server).bearer(grant).build())
            if (response.code == 401) throw handleUnauthorized(response.toApiFailure())
        }

        if (!response.isSuccessful) throw response.toApiFailure()
        if (!response.isJson()) {
            response.close()
            throw ExoFailure.UnexpectedResponse(response.code, "answer is not JSON")
        }
        return try {
            ApiJson.decodeFromString(deserializer, response.bodyText())
        } catch (e: SerializationException) {
            throw ExoFailure.UnexpectedResponse(response.code, "answer does not parse")
        } catch (e: IllegalArgumentException) {
            throw ExoFailure.UnexpectedResponse(response.code, "answer does not parse")
        }
    }

    /** A 401 that a refresh cannot fix ends the session. */
    private suspend fun handleUnauthorized(failure: ExoFailure): ExoFailure {
        val code = (failure as? ExoFailure.Api)?.code
        val reason = if (code == "api_token_expired") SessionEndReason.EXPIRED else SessionEndReason.REVOKED
        auth.sessionEnded(reason)
        return ExoFailure.SignInRequired(reason)
    }

    private fun Request.Builder.bearer(grant: AccessGrant) = header("Authorization", "Bearer ${grant.accessToken}")

    private fun <T> json(serializer: kotlinx.serialization.SerializationStrategy<T>, value: T): RequestBody =
        RequestJson.encodeToString(serializer, value).toRequestBody(JSON)

    private fun url(server: HttpUrl, path: String): HttpUrl = server.newBuilder().encodedPath(path).build()

    /** IDs are opaque single path segments (contract section 2). Refuse anything else. */
    private fun segment(id: String): String {
        if (id.isEmpty() || id.length > 128 || !id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }) {
            throw ExoFailure.UnexpectedResponse(null, "malformed id")
        }
        return id
    }

    private companion object {
        const val MAX_RETRIES = 3
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
