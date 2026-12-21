package io.github.hannapanda.exocortex.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Turns what the user typed into the origin of an eXocortex deployment.
 *
 * Rules (API contract, section 2): HTTPS only, no user info, the deployment
 * lives at the root of its host. A path, query or fragment the user pasted
 * along (for example from the browser's address bar) is dropped.
 */
object ServerUrl {

    sealed interface Result {
        data class Valid(val origin: HttpUrl) : Result
        data class Invalid(val reason: Reason) : Result
    }

    enum class Reason { EMPTY, NOT_HTTPS, MALFORMED, USER_INFO }

    fun parse(input: String): Result {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Result.Invalid(Reason.EMPTY)

        val schemeEnd = trimmed.indexOf("://")
        val withScheme = when {
            schemeEnd < 0 -> "https://$trimmed"
            trimmed.substring(0, schemeEnd).equals("https", ignoreCase = true) -> trimmed
            else -> return Result.Invalid(Reason.NOT_HTTPS)
        }

        val url = withScheme.toHttpUrlOrNull() ?: return Result.Invalid(Reason.MALFORMED)
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return Result.Invalid(Reason.USER_INFO)
        if (!url.host.contains('.') && url.host != "localhost") return Result.Invalid(Reason.MALFORMED)

        return Result.Valid(origin(url))
    }

    /** Scheme, host and port of [url], with the root path only. */
    fun origin(url: HttpUrl): HttpUrl = HttpUrl.Builder()
        .scheme(url.scheme)
        .host(url.host)
        .port(url.port)
        .build()
}
