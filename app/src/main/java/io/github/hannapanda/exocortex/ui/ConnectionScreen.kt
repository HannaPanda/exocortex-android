package io.github.hannapanda.exocortex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.hannapanda.exocortex.R
import io.github.hannapanda.exocortex.auth.AuthState

@Composable
fun ConnectionScreen(
    auth: AuthState,
    ui: ConnectionUiState,
    onServerInput: (String) -> Unit,
    onSignIn: () -> Unit,
    onCheck: () -> Unit,
    onSignOut: () -> Unit,
    onSelectWorkspace: (String) -> Unit,
    onQuestionInput: (String) -> Unit,
    onAsk: () -> Unit,
    onOpenSpike: () -> Unit,
) {
    Column(
        modifier = Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)

        val busy = ui.busy || auth is AuthState.CompletingSignIn || auth is AuthState.Unknown
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

        when (auth) {
            AuthState.Unknown -> Unit
            AuthState.Locked -> Text(stringResource(R.string.locked))
            AuthState.CompletingSignIn -> Text(stringResource(R.string.signing_in))
            is AuthState.SignedOut -> SignedOutContent(
                ui = ui,
                failure = auth.failure?.toText(),
                enabled = !busy,
                onServerInput = onServerInput,
                onSignIn = onSignIn,
            )
            is AuthState.SignedIn -> SignedInContent(
                host = auth.server.host,
                ui = ui,
                enabled = !busy,
                onCheck = onCheck,
                onSignOut = onSignOut,
                onSelectWorkspace = onSelectWorkspace,
                onQuestionInput = onQuestionInput,
                onAsk = onAsk,
            )
        }

        ui.error?.let { ErrorText(it) }

        HorizontalDivider()
        TextButton(onClick = onOpenSpike) { Text(stringResource(R.string.open_spike)) }
    }
}

@Composable
private fun SignedOutContent(
    ui: ConnectionUiState,
    failure: FailureText?,
    enabled: Boolean,
    onServerInput: (String) -> Unit,
    onSignIn: () -> Unit,
) {
    // A session that ended shows why, unless a newer error replaced it.
    if (failure != null && ui.error == null) ErrorText(failure)
    OutlinedTextField(
        value = ui.serverInput,
        onValueChange = onServerInput,
        label = { Text(stringResource(R.string.server_label)) },
        placeholder = { Text(stringResource(R.string.server_placeholder)) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = onSignIn, enabled = enabled) { Text(stringResource(R.string.sign_in)) }
    Text(
        stringResource(R.string.sign_in_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SignedInContent(
    host: String,
    ui: ConnectionUiState,
    enabled: Boolean,
    onCheck: () -> Unit,
    onSignOut: () -> Unit,
    onSelectWorkspace: (String) -> Unit,
    onQuestionInput: (String) -> Unit,
    onAsk: () -> Unit,
) {
    Text(stringResource(R.string.signed_in_at, host), style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onCheck, enabled = enabled) { Text(stringResource(R.string.check_connection)) }
        OutlinedButton(onClick = onSignOut, enabled = !ui.busy) { Text(stringResource(R.string.sign_out)) }
    }

    ui.workspaces?.let { workspaces ->
        Text(stringResource(R.string.workspaces_title), style = MaterialTheme.typography.titleSmall)
        if (workspaces.isEmpty()) Text(stringResource(R.string.workspaces_empty))
        workspaces.forEach { workspace ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = workspace.id == ui.selectedWorkspaceId,
                        onClick = { onSelectWorkspace(workspace.id) },
                        role = Role.RadioButton,
                    ),
            ) {
                RadioButton(selected = workspace.id == ui.selectedWorkspaceId, onClick = null)
                Text(workspace.name, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    OutlinedTextField(
        value = ui.question,
        onValueChange = onQuestionInput,
        label = { Text(stringResource(R.string.question_label)) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = onAsk, enabled = enabled && ui.question.isNotBlank()) {
        Text(stringResource(R.string.question_send))
    }

    ui.answer?.let { answer ->
        // Plain text only: model output never becomes markup, links or intents (threat model T2).
        if (answer.text != null) Text(answer.text)
        if (!answer.done) Text(stringResource(R.string.answer_waiting), style = MaterialTheme.typography.bodySmall)
        answer.note?.let { ErrorText(it) }
    }
}

@Composable
private fun ErrorText(failure: FailureText) {
    Column {
        Text(stringResource(failure.message), color = MaterialTheme.colorScheme.error)
        failure.correlationId?.let {
            Text(
                stringResource(R.string.error_correlation, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
