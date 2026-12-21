package io.github.hannapanda.exocortex.auth

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM with a random 12-byte IV per blob. Layout: `version | iv | ciphertext+tag`.
 *
 * [key] supplies the key, creating it if needed; [deleteKey] removes it. On
 * Android these talk to the Keystore, in tests to a plain in-memory key.
 * [isLockFailure] tells a refusal because the device is locked apart from a broken key.
 */
class AesGcmSecretBox(
    private val key: () -> SecretKey,
    private val deleteKey: () -> Unit,
    private val isLockFailure: (Throwable) -> Boolean = { false },
) : SecretBox {

    override fun seal(plain: ByteArray): ByteArray = guard {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        require(iv.size == IV_BYTES) { "unexpected IV size" }
        val encrypted = cipher.doFinal(plain)
        ByteBuffer.allocate(1 + iv.size + encrypted.size).put(VERSION).put(iv).put(encrypted).array()
    }

    override fun open(sealed: ByteArray): ByteArray = guard {
        if (sealed.size < 1 + IV_BYTES + TAG_BYTES || sealed[0] != VERSION) {
            throw GeneralSecurityException("unknown blob format")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BYTES * 8, sealed, 1, IV_BYTES))
        cipher.doFinal(sealed, 1 + IV_BYTES, sealed.size - 1 - IV_BYTES)
    }

    override fun destroy() = deleteKey()

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: GeneralSecurityException) {
        if (isLockFailure(e)) throw DeviceLockedException(e) else throw e
    } catch (e: ProviderException) {
        // The Keystore reports some refusals as unchecked exceptions.
        if (isLockFailure(e)) throw DeviceLockedException(e) else throw GeneralSecurityException(e)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
    }
}
