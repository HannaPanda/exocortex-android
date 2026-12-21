package io.github.hannapanda.exocortex.auth

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The [SecretBox] for real devices (threat model T3): a non-exportable AES key
 * in Android Keystore that works only while the device is unlocked.
 */
object KeystoreSecretBox {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "exo_session_v1"

    fun create(context: Context): SecretBox {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return AesGcmSecretBox(
            key = ::loadOrCreateKey,
            deleteKey = { keyStore().deleteEntry(ALIAS) },
            isLockFailure = { e -> e is UserNotAuthenticatedException || keyguard.isDeviceLocked },
        )
    }

    @Synchronized
    private fun loadOrCreateKey(): SecretKey {
        (keyStore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUnlockedDeviceRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
}
