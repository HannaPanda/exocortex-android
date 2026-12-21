package io.github.hannapanda.exocortex

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import io.github.hannapanda.exocortex.api.ExoApi
import io.github.hannapanda.exocortex.auth.AuthManager
import io.github.hannapanda.exocortex.auth.KeyValueStore
import io.github.hannapanda.exocortex.auth.KeystoreSecretBox
import io.github.hannapanda.exocortex.auth.SessionStore
import io.github.hannapanda.exocortex.auth.TokenClient
import io.github.hannapanda.exocortex.net.HttpClients
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds the app-wide objects. No DI framework: the graph is small. */
class ExoApp : Application() {

    /** Outlives every screen: the code exchange must finish even if the user leaves. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val auth: AuthManager by lazy {
        AuthManager(
            store = SessionStore(PrefsKeyValueStore(this), KeystoreSecretBox.create(this)),
            tokens = TokenClient(http),
        )
    }

    val api: ExoApi by lazy { ExoApi(http, auth) }

    private val http by lazy { HttpClients.create("eXocortex-Android/${versionName()}") }

    override fun onCreate() {
        super.onCreate()
        appScope.launch(Dispatchers.IO) { auth.load() }
    }

    private fun versionName(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "unknown"
}

val Context.exoApp: ExoApp get() = applicationContext as ExoApp

/** App-private prefs. Excluded from backup and device transfer (data_extraction_rules.xml). */
private class PrefsKeyValueStore(context: Context) : KeyValueStore {
    private val prefs = context.getSharedPreferences("exo_auth", Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) {
        prefs.edit(commit = true) { putString(key, value) }
    }
    override fun remove(vararg keys: String) {
        prefs.edit(commit = true) { keys.forEach(::remove) }
    }
}
