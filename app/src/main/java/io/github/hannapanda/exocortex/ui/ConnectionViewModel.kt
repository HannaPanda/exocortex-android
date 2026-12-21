package io.github.hannapanda.exocortex.ui

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.hannapanda.exocortex.R
import io.github.hannapanda.exocortex.api.RunStatus
import io.github.hannapanda.exocortex.api.Workspace
import io.github.hannapanda.exocortex.auth.AuthState
import io.github.hannapanda.exocortex.auth.SignInRequest
import io.github.hannapanda.exocortex.exoApp
import io.github.hannapanda.exocortex.net.ExoFailure
import io.github.hannapanda.exocortex.net.ServerUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl

data class Answer(val text: String?, val done: Boolean, val note: FailureText? = null)

data class ConnectionUiState(
    val serverInput: String = "",
    val busy: Boolean = false,
    val workspaces: List<Workspace>? = null,
    val selectedWorkspaceId: String? = null,
    val question: String = "",
    val answer: Answer? = null,
    val error: FailureText? = null,
)

/**
 * Slice 1 screen logic: server, sign-in, connection check, one test question.
 * The assistant panel gets its own session logic in slice 2 (#3).
 */
class ConnectionViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application.exoApp
    private val prefs = application.getSharedPreferences("exo_settings", Context.MODE_PRIVATE)

    val auth: StateFlow<AuthState> = app.auth.state

    private val _ui = MutableStateFlow(ConnectionUiState(serverInput = prefs.getString(KEY_SERVER, "") ?: ""))
    val ui: StateFlow<ConnectionUiState> = _ui.asStateFlow()

    private var questionJob: Job? = null

    fun onServerInput(value: String) = _ui.update { it.copy(serverInput = value, error = null) }

    fun onQuestionInput(value: String) = _ui.update { it.copy(question = value) }

    fun onSelectWorkspace(id: String) = _ui.update { it.copy(selectedWorkspaceId = id) }

    fun clearError() = _ui.update { it.copy(error = null) }

    /** Re-reads the stored session, for example after the device was unlocked. */
    fun reload() {
        viewModelScope.launch(Dispatchers.IO) { app.auth.load() }
    }

    /** Prepares the sign-in and returns the page for the Custom Tab, or null after an error. */
    suspend fun prepareSignIn(): HttpUrl? {
        val server = when (val parsed = ServerUrl.parse(_ui.value.serverInput)) {
            is ServerUrl.Result.Invalid -> {
                _ui.update { it.copy(error = parsed.reason.toText()) }
                return null
            }
            is ServerUrl.Result.Valid -> parsed.origin
        }
        prefs.edit { putString(KEY_SERVER, server.host) }
        _ui.update { it.copy(serverInput = server.host, error = null) }
        return try {
            withContext(Dispatchers.IO) {
                app.auth.beginSignIn(
                    server = server,
                    redirectUri = SignInRequest.redirectUri(getApplication<Application>().packageName),
                    deviceName = deviceName(),
                )
            }
        } catch (e: ExoFailure) {
            _ui.update { it.copy(error = e.toText()) }
            null
        }
    }

    fun onNoBrowser() = _ui.update {
        it.copy(error = ExoFailure.SignInAborted(ExoFailure.SignInAborted.Reason.NO_BROWSER).toText())
    }

    fun checkConnection() = launchBusy {
        val workspaces = app.api.workspaces()
        _ui.update { state ->
            state.copy(
                workspaces = workspaces,
                selectedWorkspaceId = state.selectedWorkspaceId?.takeIf { id -> workspaces.any { it.id == id } }
                    ?: workspaces.firstOrNull()?.id,
            )
        }
    }

    fun signOut() {
        questionJob?.cancel()
        launchBusy {
            app.auth.signOut()
            _ui.update { it.copy(workspaces = null, selectedWorkspaceId = null, answer = null, question = "") }
        }
    }

    /**
     * Sends the test question into a new conversation and polls the run until it
     * ends (contract section 6, version 1). Streaming comes with slice 2.
     */
    fun askQuestion() {
        val question = _ui.value.question.trim()
        if (question.isEmpty() || questionJob?.isActive == true) return
        questionJob = launchBusy {
            val workspaceId = _ui.value.selectedWorkspaceId ?: run {
                val workspaces = app.api.workspaces()
                _ui.update { it.copy(workspaces = workspaces, selectedWorkspaceId = workspaces.firstOrNull()?.id) }
                workspaces.firstOrNull()?.id
            }
            if (workspaceId == null) {
                _ui.update { it.copy(error = FailureText(R.string.workspaces_empty)) }
                return@launchBusy
            }
            _ui.update { it.copy(answer = Answer(text = null, done = false)) }

            val conversation = app.api.createConversation(workspaceId)
            val sent = app.api.sendMessage(conversation.id, question)
            var run = sent.run ?: run {
                _ui.update { it.copy(answer = Answer(null, done = true, note = FailureText(R.string.answer_command))) }
                return@launchBusy
            }
            _ui.update { it.copy(question = "") }

            val deadline = System.currentTimeMillis() + MAX_WAIT_MILLIS
            while (!run.runStatus.terminal && System.currentTimeMillis() < deadline) {
                _ui.update { it.copy(answer = Answer(run.resultText?.take(MAX_ANSWER_CHARS), done = false)) }
                delay(POLL_MILLIS)
                run = app.api.run(run.id)
            }

            val note = when (run.runStatus) {
                RunStatus.COMPLETED -> null
                RunStatus.CANCELLED -> FailureText(R.string.answer_stopped)
                RunStatus.FAILED, RunStatus.TIMED_OUT ->
                    run.errorCode?.let { ExoFailure.Api(500, it, null).toText() } ?: FailureText(R.string.error_run_failed)
                else -> FailureText(R.string.answer_timeout)
            }
            _ui.update { it.copy(answer = Answer(run.resultText?.take(MAX_ANSWER_CHARS), done = true, note = note)) }
        }
    }

    private fun launchBusy(block: suspend () -> Unit): Job = viewModelScope.launch {
        _ui.update { it.copy(busy = true, error = null) }
        try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExoFailure) {
            _ui.update { state ->
                state.copy(error = e.toText(), answer = state.answer?.takeIf { it.done || it.text != null }?.copy(done = true))
            }
        } finally {
            _ui.update { it.copy(busy = false) }
        }
    }

    /** The name the user gave the phone, as shown in the web app's device list. */
    private fun deviceName(): String {
        val resolver = getApplication<Application>().contentResolver
        return Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER} ${Build.MODEL}"
    }

    private companion object {
        const val KEY_SERVER = "server_host"
        const val POLL_MILLIS = 3_000L
        const val MAX_WAIT_MILLIS = 5 * 60_000L

        /** Threat model T2, rule 5: cut answers above 1 MB (characters as a cheap bound). */
        const val MAX_ANSWER_CHARS = 1_000_000
    }
}
