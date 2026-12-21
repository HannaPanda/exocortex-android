package io.github.hannapanda.exocortex.net

/**
 * Every way a backend call can fail, in terms the UI can act on.
 *
 * None of these carries a token, a request body or a response body. The
 * correlation ID is safe to show: it lets a bug report name the server log entry.
 */
sealed class ExoFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** No connection, DNS failure, timeout or a dropped connection. */
    class Network(val kind: Kind, cause: Throwable? = null) : ExoFailure("network: $kind", cause) {
        enum class Kind { UNKNOWN_HOST, TIMEOUT, OTHER }
    }

    /** The TLS handshake failed: untrusted, expired or mismatched certificate. */
    class Tls(cause: Throwable? = null) : ExoFailure("tls", cause)

    /** The server answered, but not like an eXocortex deployment does. */
    class UnexpectedResponse(val status: Int?, detail: String) : ExoFailure("unexpected response: $detail")

    /** The response body was larger than the app accepts (threat model T2). */
    class ResponseTooLarge(val limitBytes: Long) : ExoFailure("response above $limitBytes bytes")

    /** The session is gone. The user has to sign in again. */
    class SignInRequired(val reason: SessionEndReason) : ExoFailure("sign-in required: $reason")

    /** The device is locked, so the Keystore will not release the tokens. */
    object DeviceLocked : ExoFailure("device locked") {
        private fun readResolve(): Any = DeviceLocked
    }

    /** The OAuth endpoints refused the request (RFC 6749 section 5.2). */
    class OAuth(val error: String) : ExoFailure("oauth: $error")

    /** The browser step did not produce a usable code. */
    class SignInAborted(val reason: Reason) : ExoFailure("sign-in aborted: $reason") {
        enum class Reason { DENIED, STATE_MISMATCH, NO_PENDING_SIGN_IN, EXPIRED, MALFORMED, NO_BROWSER }
    }

    /** The server sent its error envelope (API contract, section 7). */
    class Api(val status: Int, val code: String?, val correlationId: String?) :
        ExoFailure("api: $status ${code ?: "-"}")

    /** `429`: too many requests. [retryAfterSeconds] comes from `Retry-After`, if present. */
    class RateLimited(val retryAfterSeconds: Long?, val correlationId: String?) : ExoFailure("rate limited")
}

enum class SessionEndReason {
    /** The refresh token ran out or was refused (`invalid_grant`). */
    EXPIRED,

    /** The server says the token is revoked (`api_token_invalid`, `credential_revoked`). */
    REVOKED,

    /** The stored tokens could not be decrypted, for example after a key loss. */
    UNREADABLE,
}
