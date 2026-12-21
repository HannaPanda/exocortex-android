package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.net.ApiJson
import kotlinx.serialization.Serializable
import java.security.GeneralSecurityException
import java.util.Base64

/** The signed-in session. Only ever stored encrypted. */
@Serializable
data class StoredSession(
    val server: String,
    val accessToken: String,
    val refreshToken: String,
    val accessExpiresAtMillis: Long,
) {
    /** Never print tokens, also not by accident in a log or crash report. */
    override fun toString(): String = "StoredSession(server=$server, accessExpiresAtMillis=$accessExpiresAtMillis)"
}

/** Encrypts and decrypts small blobs. On Android backed by a Keystore key. */
interface SecretBox {
    /** @throws DeviceLockedException if the key needs an unlocked device. */
    fun seal(plain: ByteArray): ByteArray

    /**
     * @throws DeviceLockedException if the key needs an unlocked device.
     * @throws GeneralSecurityException if the blob or the key is broken.
     */
    fun open(sealed: ByteArray): ByteArray

    /** Deletes the key. Everything sealed with it becomes unreadable. */
    fun destroy()
}

class DeviceLockedException(cause: Throwable? = null) : Exception("device locked", cause)

/** Persistent string storage. On Android a private, no-backup SharedPreferences file. */
interface KeyValueStore {
    fun get(key: String): String?

    /** Writes synchronously: the caller relies on the value being on disk afterwards. */
    fun put(key: String, value: String)
    fun remove(vararg keys: String)
}

class InMemoryKeyValueStore : KeyValueStore {
    private val map = mutableMapOf<String, String>()
    @Synchronized override fun get(key: String) = map[key]
    @Synchronized override fun put(key: String, value: String) { map[key] = value }
    @Synchronized override fun remove(vararg keys: String) { keys.forEach(map::remove) }
}

/**
 * Keeps the session and the pending sign-in, each as one sealed JSON blob.
 *
 * One blob for the whole token pair means a refresh is stored atomically:
 * the new refresh token is on disk before the new access token is used.
 */
class SessionStore(private val values: KeyValueStore, private val box: SecretBox) {

    sealed interface Read<out T> {
        data class Found<T>(val value: T) : Read<T>
        object Missing : Read<Nothing>
        object Locked : Read<Nothing>

        /** The blob exists but cannot be decrypted or parsed. It was deleted. */
        object Unreadable : Read<Nothing>
    }

    fun readSession(): Read<StoredSession> = read(KEY_SESSION) { ApiJson.decodeFromString<StoredSession>(it) }

    /** @throws DeviceLockedException */
    fun writeSession(session: StoredSession) = write(KEY_SESSION, ApiJson.encodeToString(StoredSession.serializer(), session))

    fun readPending(): Read<PendingSignIn> = read(KEY_PENDING) { ApiJson.decodeFromString<PendingSignIn>(it) }

    /** @throws DeviceLockedException */
    fun writePending(pending: PendingSignIn) = write(KEY_PENDING, ApiJson.encodeToString(PendingSignIn.serializer(), pending))

    fun clearPending() = values.remove(KEY_PENDING)

    /** Deletes tokens, the pending sign-in and the key. */
    fun clearAll() {
        values.remove(KEY_SESSION, KEY_PENDING)
        box.destroy()
    }

    private fun write(key: String, json: String) {
        val sealed = box.seal(json.toByteArray(Charsets.UTF_8))
        values.put(key, base64.encodeToString(sealed))
    }

    private fun <T> read(key: String, parse: (String) -> T): Read<T> {
        val stored = values.get(key) ?: return Read.Missing
        return try {
            val plain = box.open(Base64.getDecoder().decode(stored))
            Read.Found(parse(String(plain, Charsets.UTF_8)))
        } catch (e: DeviceLockedException) {
            Read.Locked
        } catch (e: GeneralSecurityException) {
            values.remove(key)
            Read.Unreadable
        } catch (e: IllegalArgumentException) {
            // Bad base64 or JSON (SerializationException is an IllegalArgumentException).
            values.remove(key)
            Read.Unreadable
        }
    }

    private companion object {
        const val KEY_SESSION = "session.v1"
        const val KEY_PENDING = "pending_sign_in.v1"
        val base64: Base64.Encoder = Base64.getEncoder()

    }
}
