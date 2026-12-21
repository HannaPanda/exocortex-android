package io.github.hannapanda.exocortex.net

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** JSON settings for every backend body: strict on types, lenient on unknown fields. */
val ApiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * JSON settings for request bodies. A property with a default value is left
 * out when it has that value (optional fields); a property without default is
 * always sent, `null` included.
 */
val RequestJson: Json = Json {
    encodeDefaults = false
    explicitNulls = true
}

/** Largest JSON body the app reads. The answer text itself is capped at 1 MB (T2). */
const val MAX_JSON_BYTES: Long = 2L * 1024 * 1024

object HttpClients {
    /**
     * The one client for the backend. No logging interceptor: headers carry
     * bearer tokens and bodies carry conversation content.
     */
    fun create(userAgent: String): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        // OkHttp would silently resend after some connection failures, POST included.
        // A resent message can start a second run (contract section 7), so ExoApi decides.
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
        }
        .build()
}

/** Runs the call on OkHttp's dispatcher. Cancelling the coroutine cancels the call. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = continuation.resume(response)
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
    })
}

/** Executes the call and maps transport exceptions to [ExoFailure]. */
suspend fun OkHttpClient.send(request: okhttp3.Request): Response =
    try {
        newCall(request).await()
    } catch (e: IOException) {
        throw e.toFailure()
    }

fun IOException.toFailure(): ExoFailure = when {
    related().any { it is SSLException || it is CertificateException } -> ExoFailure.Tls(this)
    this is UnknownHostException -> ExoFailure.Network(ExoFailure.Network.Kind.UNKNOWN_HOST, this)
    this is InterruptedIOException -> ExoFailure.Network(ExoFailure.Network.Kind.TIMEOUT, this)
    else -> ExoFailure.Network(ExoFailure.Network.Kind.OTHER, this)
}

/**
 * This exception, its causes and its suppressed exceptions. OkHttp tries every
 * address of a host and throws the last failure, with the earlier ones (for
 * example a TLS failure on IPv4 before a refused IPv6 connect) as suppressed.
 */
private fun Throwable.related(depth: Int = 0): Sequence<Throwable> = sequence {
    if (depth > 8) return@sequence
    yield(this@related)
    cause?.let { yieldAll(it.related(depth + 1)) }
    suppressed.forEach { yieldAll(it.related(depth + 1)) }
}

/** Reads at most [limit] bytes of the body as UTF-8, or fails. Closes the response. */
fun Response.bodyText(limit: Long = MAX_JSON_BYTES): String = use { response ->
    val source = response.body.source()
    try {
        if (source.request(limit + 1)) throw ExoFailure.ResponseTooLarge(limit)
        source.buffer.readUtf8()
    } catch (e: IOException) {
        throw e.toFailure()
    }
}

/** True if the response declares a JSON body. */
fun Response.isJson(): Boolean {
    val type = body.contentType() ?: return false
    return type.subtype == "json" || type.subtype.endsWith("+json")
}

/**
 * Maps a non-2xx response with the API's error envelope to an [ExoFailure].
 * Closes the response.
 */
fun Response.toApiFailure(): ExoFailure {
    val status = code
    val headerCorrelation = header("x-correlation-id")
    val retryAfter = header("Retry-After")?.trim()?.toLongOrNull()
    val envelope = if (isJson()) {
        runCatching { ApiJson.parseToJsonElement(bodyText()) as? JsonObject }.getOrNull()
    } else {
        close()
        null
    }
    val code = envelope?.get("code")?.jsonPrimitive?.contentOrNull
    val correlationId = envelope?.get("correlationId")?.jsonPrimitive?.contentOrNull ?: headerCorrelation
    return when {
        status == 429 -> ExoFailure.RateLimited(retryAfter, correlationId)
        envelope == null -> ExoFailure.UnexpectedResponse(status, "status $status without error envelope")
        else -> ExoFailure.Api(status, code, correlationId)
    }
}
