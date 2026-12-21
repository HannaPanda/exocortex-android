package io.github.hannapanda.exocortex

import io.github.hannapanda.exocortex.auth.AesGcmSecretBox
import io.github.hannapanda.exocortex.auth.DeviceLockedException
import io.github.hannapanda.exocortex.auth.InMemoryKeyValueStore
import io.github.hannapanda.exocortex.auth.SecretBox
import io.github.hannapanda.exocortex.auth.SessionStore
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Reads a contract fixture from `src/test/resources/contract/v1/`. */
fun fixture(name: String): String =
    checkNotNull(object {}.javaClass.getResource("/contract/v1/$name")) { "missing fixture $name" }.readText()

fun jsonResponse(body: String, code: Int = 200, vararg headers: Pair<String, String>): MockResponse =
    MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
        .body(body)
        .build()

fun tokenJson(access: String, refresh: String, expiresIn: Long = 900): String =
    """{"access_token":"$access","token_type":"Bearer","expires_in":$expiresIn,"refresh_token":"$refresh","scope":"app"}"""

/** The form fields of a recorded `application/x-www-form-urlencoded` request. */
fun RecordedRequest.form(): Map<String, String> =
    body!!.utf8().split('&').associate { part ->
        val (key, value) = part.split('=', limit = 2)
        java.net.URLDecoder.decode(key, Charsets.UTF_8) to java.net.URLDecoder.decode(value, Charsets.UTF_8)
    }

fun testHttp(): OkHttpClient = OkHttpClient.Builder()
    .retryOnConnectionFailure(false)
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(5, TimeUnit.SECONDS)
    .build()

/** A real AES-GCM box with an in-memory key, and a switch to simulate a locked device. */
class TestSecretBox : SecretBox {
    var locked = false
    var destroyed = 0
        private set
    private var key: SecretKey? = null
    private val inner = AesGcmSecretBox(
        key = { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } },
        deleteKey = { key = null },
    )

    override fun seal(plain: ByteArray): ByteArray {
        if (locked) throw DeviceLockedException()
        return inner.seal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        if (locked) throw DeviceLockedException()
        return inner.open(sealed)
    }

    override fun destroy() {
        destroyed++
        inner.destroy()
    }
}

class TestStore(
    val values: InMemoryKeyValueStore = InMemoryKeyValueStore(),
    val box: TestSecretBox = TestSecretBox(),
) {
    val store = SessionStore(values, box)
}

/** A clock the test moves by hand. */
class TestClock(var now: Long = 1_800_000_000_000L) : () -> Long {
    override fun invoke(): Long = now
}
