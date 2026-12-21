package io.github.hannapanda.exocortex.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** PKCE with S256 (RFC 7636). The backend refuses `plain`. */
object Pkce {
    private val base64Url = Base64.getUrlEncoder().withoutPadding()

    /** 32 random bytes give a 43-character verifier, the minimum RFC 7636 allows. */
    fun newVerifier(random: SecureRandom): String = randomToken(random, 32)

    fun challenge(verifier: String): String =
        base64Url.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun randomToken(random: SecureRandom, bytes: Int): String =
        base64Url.encodeToString(ByteArray(bytes).also(random::nextBytes))
}
