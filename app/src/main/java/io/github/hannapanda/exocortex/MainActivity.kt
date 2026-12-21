package io.github.hannapanda.exocortex

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.hannapanda.exocortex.auth.AuthState
import io.github.hannapanda.exocortex.ui.ConnectionScreen
import io.github.hannapanda.exocortex.ui.ConnectionViewModel
import io.github.hannapanda.exocortex.ui.ExoTheme
import kotlinx.coroutines.launch

/** Start screen: connect to the server, sign in and out, check the connection. */
class MainActivity : ComponentActivity() {

    private val viewModel: ConnectionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val auth by viewModel.auth.collectAsStateWithLifecycle()
            val ui by viewModel.ui.collectAsStateWithLifecycle()
            ExoTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ConnectionScreen(
                        auth = auth,
                        ui = ui,
                        onServerInput = viewModel::onServerInput,
                        onSignIn = ::signIn,
                        onCheck = viewModel::checkConnection,
                        onSignOut = viewModel::signOut,
                        onSelectWorkspace = viewModel::onSelectWorkspace,
                        onQuestionInput = viewModel::onQuestionInput,
                        onAsk = viewModel::askQuestion,
                        onOpenSpike = { startActivity(Intent(this, SpikeActivity::class.java)) },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // After an unlock the Keystore releases the tokens again.
        if (viewModel.auth.value is AuthState.Locked) viewModel.reload()
    }

    private fun signIn() {
        lifecycleScope.launch {
            val url = viewModel.prepareSignIn() ?: return@launch
            try {
                CustomTabsIntent.Builder().build().launchUrl(this@MainActivity, url.toString().toUri())
            } catch (e: ActivityNotFoundException) {
                viewModel.onNoBrowser()
            }
        }
    }
}
