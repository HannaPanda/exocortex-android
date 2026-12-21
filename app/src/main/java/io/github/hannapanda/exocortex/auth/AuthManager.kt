package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.net.ServerUrl
import io.github.hannapanda.exocortex.net.SessionEndReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.SecureRandom

sealed interface AuthState {
    /** Nothing read yet. */
    object Unknown : AuthState

    /** The device is locked; the tokens cannot be read until it is unlocked. */
    object Locked : AuthState

    /** [failure] says why, if the last sign-in or session ended with an error. */
    data class SignedOut(val failure: ExoFailure? = null) : AuthState

    /** The browser step is done and the app exchanges the code. */
    object CompletingSignIn : AuthState

    data class SignedIn(val server: HttpUrl) : AuthState
}

/** A valid access token and the server it belongs to. */
data class AccessGrant(val server: HttpUrl, val accessToken: String) {
    override fun toString(): String = "AccessGrant(server=$server)"
}

/**
 * Owns the app's sign-in (backend docs/app-sign-in.md).
 *
 * - One refresh at a time: concurrent callers wait for the same refresh.
 * - The new token pair is stored before the new access token is handed out.
 * - A revoked or expired session deletes every local token.
 */
class AuthManager(
    private val store: SessionStore,
    private val tokens: TokenClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    private val _state = MutableStateFlow<AuthState>(AuthState.Unknown)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val mutex = Mutex()

    /** Reads the stored session. Call on start and after the device is unlocked. */
    suspend fun load() = mutex.withLock {
        _state.value = when (val read = store.readSession()) {
            is SessionStore.Read.Found -> AuthState.SignedIn(read.value.server.toHttpUrl())
            SessionStore.Read.Missing -> AuthState.SignedOut()
            SessionStore.Read.Locked -> AuthState.Locked
            SessionStore.Read.Unreadable -> AuthState.SignedOut(ExoFailure.SignInRequired(SessionEndReason.UNREADABLE))
        }
    }

    /**
     * Starts a sign-in and returns the page to open in a Custom Tab.
     * Replaces an older pending sign-in.
     */
    suspend fun beginSignIn(server: HttpUrl, redirectUri: String, deviceName: String): HttpUrl = mutex.withLock {
        val origin = ServerUrl.origin(server)
        val pending = PendingSignIn(
            server = origin.toString(),
            state = Pkce.randomToken(random, 24),
            codeVerifier = Pkce.newVerifier(random),
            redirectUri = redirectUri,
            createdAtMillis = clock(),
        )
        writeOrLocked { store.writePending(pending) }
        SignInRequest.authorizationUrl(origin, pending, deviceName)
    }

    /**
     * Finishes the sign-in with the redirect the browser delivered.
     * The outcome is visible in [state]; this function does not throw.
     */
    suspend fun completeSignIn(redirect: String) = mutex.withLock {
        val previous = _state.value
        val pending = when (val read = store.readPending()) {
            is SessionStore.Read.Found -> read.value
            SessionStore.Read.Locked -> {
                _state.value = AuthState.Locked
                return@withLock
            }
            else -> null
        }

        val code = try {
            SignInRequest.codeFromRedirect(redirect, pending, clock())
        } catch (e: ExoFailure) {
            // A foreign redirect (wrong state, wrong shape) must not cancel the real sign-in.
            val foreign = e is ExoFailure.SignInAborted &&
                (e.reason == ExoFailure.SignInAborted.Reason.STATE_MISMATCH ||
                    e.reason == ExoFailure.SignInAborted.Reason.MALFORMED)
            if (!foreign) store.clearPending()
            _state.value = if (previous is AuthState.SignedIn) previous else AuthState.SignedOut(e)
            return@withLock
        }
        checkNotNull(pending)
        store.clearPending()

        _state.value = AuthState.CompletingSignIn
        _state.value = try {
            val server = pending.server.toHttpUrl()
            val answer = tokens.exchangeCode(server, code, pending)
            store.writeSession(answer.toSession(server))
            AuthState.SignedIn(server)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DeviceLockedException) {
            AuthState.Locked
        } catch (e: ExoFailure) {
            if (previous is AuthState.SignedIn) previous else AuthState.SignedOut(e)
        }
    }

    /** A valid access token, refreshed first if it expires within [REFRESH_MARGIN_MILLIS]. */
    suspend fun accessGrant(): AccessGrant = mutex.withLock {
        val session = currentSession()
        if (clock() < session.accessExpiresAtMillis - REFRESH_MARGIN_MILLIS) {
            AccessGrant(session.server.toHttpUrl(), session.accessToken)
        } else {
            refreshLocked(session)
        }
    }

    /**
     * The server refused [rejectedToken] as expired. Refreshes once, unless a
     * concurrent caller already did, and returns the newer grant.
     */
    suspend fun refreshAfterRejection(rejectedToken: String): AccessGrant = mutex.withLock {
        val session = currentSession()
        if (session.accessToken != rejectedToken) {
            AccessGrant(session.server.toHttpUrl(), session.accessToken)
        } else {
            refreshLocked(session)
        }
    }

    /** The server says the session is gone (`api_token_invalid`). Deletes local tokens. */
    suspend fun sessionEnded(reason: SessionEndReason) = mutex.withLock { endLocked(reason) }

    /**
     * Signs out: asks the server to revoke the device, then deletes local
     * tokens whatever the answer (API contract, token lifecycle).
     */
    suspend fun signOut() = mutex.withLock {
        val session = (store.readSession() as? SessionStore.Read.Found)?.value
        if (session != null) {
            try {
                tokens.revoke(session.server.toHttpUrl(), session.refreshToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExoFailure) {
                // Offline or server error: the local sign-out still happens. The device
                // stays listed in the web app until its refresh token runs out.
            }
        }
        store.clearAll()
        _state.value = AuthState.SignedOut()
    }

    private suspend fun refreshLocked(session: StoredSession): AccessGrant {
        val server = session.server.toHttpUrl()
        val answer = try {
            tokens.refresh(server, session.refreshToken)
        } catch (e: ExoFailure.OAuth) {
            // invalid_grant: spent, expired or revoked. Every other OAuth error is
            // just as final for this refresh token.
            throw endLocked(SessionEndReason.EXPIRED)
        }
        val renewed = answer.toSession(server)
        writeOrLocked { store.writeSession(renewed) }
        return AccessGrant(server, renewed.accessToken)
    }

    private fun currentSession(): StoredSession = when (val read = store.readSession()) {
        is SessionStore.Read.Found -> read.value
        SessionStore.Read.Locked -> {
            _state.value = AuthState.Locked
            throw ExoFailure.DeviceLocked
        }
        SessionStore.Read.Missing -> {
            _state.value = AuthState.SignedOut()
            throw ExoFailure.SignInRequired(SessionEndReason.EXPIRED)
        }
        SessionStore.Read.Unreadable -> throw endLocked(SessionEndReason.UNREADABLE)
    }

    private fun endLocked(reason: SessionEndReason): ExoFailure.SignInRequired {
        store.clearAll()
        val failure = ExoFailure.SignInRequired(reason)
        _state.value = AuthState.SignedOut(failure)
        return failure
    }

    private inline fun writeOrLocked(write: () -> Unit) {
        try {
            write()
        } catch (e: DeviceLockedException) {
            _state.value = AuthState.Locked
            throw ExoFailure.DeviceLocked
        }
    }

    private fun TokenResponse.toSession(server: HttpUrl) = StoredSession(
        server = server.toString(),
        accessToken = accessToken,
        refreshToken = refreshToken,
        accessExpiresAtMillis = clock() + expiresIn * 1000,
    )

    companion object {
        /** Refresh this long before the 15-minute access token runs out. */
        const val REFRESH_MARGIN_MILLIS: Long = 60_000
    }
}
