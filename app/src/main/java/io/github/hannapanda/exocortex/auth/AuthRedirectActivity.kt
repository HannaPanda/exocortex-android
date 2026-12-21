package io.github.hannapanda.exocortex.auth

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import io.github.hannapanda.exocortex.MainActivity
import io.github.hannapanda.exocortex.exoApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Receives `<applicationId>:/oauth2redirect?code=…&state=…` from the browser.
 *
 * Another app can also send this intent. That is harmless: without the
 * matching state the redirect is ignored, and without the PKCE verifier a code
 * is worthless (threat model T6).
 */
class AuthRedirectActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val redirect = intent?.data?.toString()
        if (savedInstanceState == null && redirect != null) {
            val app = exoApp
            app.appScope.launch(Dispatchers.IO) { app.auth.completeSignIn(redirect) }
        }
        // Back to the main screen. CLEAR_TOP also closes the Custom Tab above it.
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}
