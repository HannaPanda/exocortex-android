package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.net.ExoFailure
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import java.net.URI
import java.net.URLDecoder

/** The fixed public client of the Android app (backend `APP_OAUTH_CLIENTS`). */
const val CLIENT_ID = "exocortex-android"
const val SCOPE = "app"

/** Sign-in data the app keeps while the user is in the browser. */
@Serializable
data class PendingSignIn(
    val server: String,
    val state: String,
    val codeVerifier: String,
    val redirectUri: String,
    val createdAtMillis: Long,
) {
    companion object {
        /** The code lives 2 minutes on the server; the browser step may take longer. */
        const val MAX_AGE_MILLIS: Long = 15 * 60 * 1000
    }
}

object SignInRequest {

    /** The redirect the backend registered for this application ID, for example `….debug:/oauth2redirect`. */
    fun redirectUri(applicationId: String): String = "$applicationId:/oauth2redirect"

    /** `https://<server>/app-verbinden?…` (backend docs/app-sign-in.md, "The flow", step 2). */
    fun authorizationUrl(server: HttpUrl, pending: PendingSignIn, deviceName: String): HttpUrl =
        server.newBuilder()
            .encodedPath("/app-verbinden")
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("redirect_uri", pending.redirectUri)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("code_challenge", Pkce.challenge(pending.codeVerifier))
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("state", pending.state)
            .addQueryParameter("scope", SCOPE)
            .addQueryParameter("device_name", cleanDeviceName(deviceName))
            .build()

    /** At most 80 characters, no control characters, never empty. */
    fun cleanDeviceName(name: String): String =
        name.filterNot { it.isISOControl() }.trim().take(80).ifEmpty { "Android" }

    /**
     * Checks the redirect against the pending sign-in and returns the code.
     *
     * Throws [ExoFailure.SignInAborted] for a denied consent, a foreign or stale
     * redirect, or a redirect without code.
     */
    fun codeFromRedirect(redirect: String, pending: PendingSignIn?, nowMillis: Long): String {
        if (pending == null) throw ExoFailure.SignInAborted(ExoFailure.SignInAborted.Reason.NO_PENDING_SIGN_IN)

        val uri = runCatching { URI(redirect) }.getOrNull()
        val expected = URI(pending.redirectUri)
        if (uri == null || uri.scheme != expected.scheme || uri.rawPath != expected.rawPath) {
            throw ExoFailure.SignInAborted(ExoFailure.SignInAborted.Reason.MALFORMED)
        }

        val params = queryParameters(uri.rawQuery)
        // Check state first: a redirect without our state is not an answer to our request.
        if (params["state"] != pending.state) {
            throw ExoFailure.SignInAborted(ExoFailure.SignInAborted.Reason.STATE_MISMATCH)
        }
        if (nowMillis - pending.createdAtMillis > PendingSignIn.MAX_AGE_MILLIS) {
            throw ExoFailure.SignInAborted(ExoFailure.SignInAborted.Reason.EXPIRED)
        }
        params["error"]?.let { error ->
            throw if (error == "access_denied") {
                ExoFailure.SignInAborted(ExoFailure.SignInAborted.Reason.DENIED)
            } else {
                ExoFailure.OAuth(error)
            }
        }
        return params["code"]?.takeIf { it.isNotBlank() }
            ?: throw ExoFailure.SignInAborted(ExoFailure.SignInAborted.Reason.MALFORMED)
    }

    private fun queryParameters(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrEmpty()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (part in rawQuery.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val key = decode(if (eq < 0) part else part.substring(0, eq))
            val value = if (eq < 0) "" else decode(part.substring(eq + 1))
            // A repeated parameter is ambiguous: keep the first, as most servers do.
            result.putIfAbsent(key, value)
        }
        return result
    }

    // The Charset overload needs API 33; minSdk is 31.
    private fun decode(s: String): String = URLDecoder.decode(s, "UTF-8")
}
