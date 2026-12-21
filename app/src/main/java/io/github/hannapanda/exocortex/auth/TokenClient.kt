package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.net.ApiJson
import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.net.bodyText
import io.github.hannapanda.exocortex.net.isJson
import io.github.hannapanda.exocortex.net.send
import io.github.hannapanda.exocortex.net.toApiFailure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("token_type") val tokenType: String = "",
    @SerialName("expires_in") val expiresIn: Long = 0,
    @SerialName("refresh_token") val refreshToken: String = "",
    val scope: String? = null,
)

@Serializable
private data class OAuthErrorBody(val error: String? = null)

/** The app's OAuth endpoints: `POST /api/app-auth/token` and `/api/app-auth/revoke`. */
class TokenClient(private val http: OkHttpClient) {

    suspend fun exchangeCode(server: HttpUrl, code: String, pending: PendingSignIn): TokenResponse =
        tokenRequest(
            server,
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", pending.redirectUri)
                .add("client_id", CLIENT_ID)
                .add("code_verifier", pending.codeVerifier)
                .build(),
        )

    suspend fun refresh(server: HttpUrl, refreshToken: String): TokenResponse =
        tokenRequest(
            server,
            FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .add("client_id", CLIENT_ID)
                .build(),
        )

    /** RFC 7009: answers `200 {}` for a known client, whether or not the token was known. */
    suspend fun revoke(server: HttpUrl, token: String) {
        val request = Request.Builder()
            .url(endpoint(server, "revoke"))
            .post(FormBody.Builder().add("token", token).add("client_id", CLIENT_ID).build())
            .build()
        val response = http.send(request)
        if (!response.isSuccessful) throw oauthFailure(response)
        response.close()
    }

    private suspend fun tokenRequest(server: HttpUrl, body: FormBody): TokenResponse {
        val request = Request.Builder().url(endpoint(server, "token")).post(body).build()
        val response = http.send(request)
        if (!response.isSuccessful) throw oauthFailure(response)
        if (!response.isJson()) {
            response.close()
            throw ExoFailure.UnexpectedResponse(response.code, "token answer is not JSON")
        }
        val token = try {
            ApiJson.decodeFromString<TokenResponse>(response.bodyText())
        } catch (e: SerializationException) {
            throw ExoFailure.UnexpectedResponse(response.code, "token answer does not parse")
        }
        val valid = token.tokenType.equals("Bearer", ignoreCase = true) &&
            token.accessToken.isNotBlank() &&
            token.refreshToken.isNotBlank() &&
            token.expiresIn > 0
        if (!valid) throw ExoFailure.UnexpectedResponse(response.code, "token answer incomplete")
        return token
    }

    /** `400 {"error": …}` is OAuth's own shape; anything else goes through the API mapping. */
    private fun oauthFailure(response: okhttp3.Response): ExoFailure {
        if (response.code == 400 && response.isJson()) {
            val error = runCatching { ApiJson.decodeFromString<OAuthErrorBody>(response.bodyText()).error }.getOrNull()
            return if (error != null) ExoFailure.OAuth(error) else ExoFailure.UnexpectedResponse(400, "oauth error without code")
        }
        return when (val failure = response.toApiFailure()) {
            // A 404 on the token endpoint means this host is no eXocortex deployment (or a very old one).
            is ExoFailure.UnexpectedResponse, is ExoFailure.Api ->
                if (response.code == 404) ExoFailure.UnexpectedResponse(404, "no app sign-in endpoint") else failure
            else -> failure
        }
    }

    private fun endpoint(server: HttpUrl, name: String): HttpUrl =
        server.newBuilder().encodedPath("/api/app-auth/$name").build()
}
