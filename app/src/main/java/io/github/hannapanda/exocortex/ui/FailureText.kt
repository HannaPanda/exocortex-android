package io.github.hannapanda.exocortex.ui

import androidx.annotation.StringRes
import io.github.hannapanda.exocortex.R
import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.net.ServerUrl
import io.github.hannapanda.exocortex.net.SessionEndReason

/** What the user reads for a failure. Never the server's developer-facing `message`. */
data class FailureText(@StringRes val message: Int, val correlationId: String? = null)

fun ExoFailure.toText(): FailureText = when (this) {
    is ExoFailure.Network -> FailureText(
        when (kind) {
            ExoFailure.Network.Kind.UNKNOWN_HOST -> R.string.error_unknown_host
            ExoFailure.Network.Kind.TIMEOUT -> R.string.error_timeout
            ExoFailure.Network.Kind.OTHER -> R.string.error_network
        },
    )
    is ExoFailure.Tls -> FailureText(R.string.error_tls)
    is ExoFailure.UnexpectedResponse -> FailureText(R.string.error_unexpected)
    is ExoFailure.ResponseTooLarge -> FailureText(R.string.error_too_large)
    is ExoFailure.SignInRequired -> FailureText(
        when (reason) {
            SessionEndReason.EXPIRED -> R.string.error_session_expired
            SessionEndReason.REVOKED -> R.string.error_session_revoked
            SessionEndReason.UNREADABLE -> R.string.error_session_unreadable
        },
    )
    ExoFailure.DeviceLocked -> FailureText(R.string.error_locked)
    is ExoFailure.OAuth -> FailureText(R.string.error_oauth)
    is ExoFailure.SignInAborted -> FailureText(
        when (reason) {
            ExoFailure.SignInAborted.Reason.DENIED -> R.string.error_denied
            ExoFailure.SignInAborted.Reason.NO_BROWSER -> R.string.error_no_browser
            else -> R.string.error_sign_in_stale
        },
    )
    is ExoFailure.RateLimited -> FailureText(R.string.error_rate_limited, correlationId)
    is ExoFailure.Api -> FailureText(apiMessage(status, code), correlationId)
}

fun ServerUrl.Reason.toText(): FailureText = FailureText(
    when (this) {
        ServerUrl.Reason.EMPTY -> R.string.error_server_empty
        ServerUrl.Reason.NOT_HTTPS -> R.string.error_server_not_https
        ServerUrl.Reason.MALFORMED -> R.string.error_server_malformed
        ServerUrl.Reason.USER_INFO -> R.string.error_server_user_info
    },
)

/** API contract, section 7. An unknown code falls back to its status class. */
@StringRes
private fun apiMessage(status: Int, code: String?): Int = when (code) {
    "forbidden", "api_token_insufficient_scope" -> R.string.error_forbidden
    "user_disabled" -> R.string.error_user_disabled
    "not_found" -> R.string.error_not_found
    "ai_conversation_locked", "ai_conversation_compacting" -> R.string.error_conversation_busy
    "rate_limited" -> R.string.error_rate_limited
    "ai_provider_unavailable", "ai_tools_unavailable" -> R.string.error_assistant_unavailable
    else -> when (status) {
        403 -> R.string.error_forbidden
        404 -> R.string.error_not_found
        409 -> R.string.error_conversation_busy
        503 -> R.string.error_assistant_unavailable
        else -> R.string.error_generic
    }
}
