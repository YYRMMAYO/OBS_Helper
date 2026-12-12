package com.obshelper.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.obshelper.mobile.R
import com.obshelper.mobile.core.Formats
import com.obshelper.mobile.net.LinkState
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.ui.ErrorText
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.KeyValue
import com.obshelper.mobile.ui.components.SectionCard
import com.obshelper.mobile.ui.components.Tone

@Composable
fun DiagnosticsScreen(vm: AppViewModel, state: UiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.headlineSmall)

        SectionCard(title = stringResource(R.string.diag_connection)) {
            KeyValue(
                stringResource(R.string.diag_state),
                when (val link = state.link) {
                    is LinkState.Online -> stringResource(R.string.state_online)
                    is LinkState.Connecting -> stringResource(R.string.state_connecting)
                    is LinkState.Waiting -> stringResource(R.string.state_reconnecting)
                    is LinkState.Offline -> ErrorText.textOf(link.code)
                    else -> stringResource(R.string.state_idle)
                },
                if (state.online) Tone.Good else Tone.Warn,
            )
            KeyValue(stringResource(R.string.diag_host), "${state.host}:${state.port}")
            KeyValue(stringResource(R.string.diag_pin), com.obshelper.mobile.net.Spki.display(state.pin))
            KeyValue(stringResource(R.string.diag_server), state.serverVersion.ifBlank { "-" })
            KeyValue(stringResource(R.string.diag_role), state.role)
            KeyValue(stringResource(R.string.diag_rtt), Formats.latency(state.rttMs))
            KeyValue(
                stringResource(R.string.diag_last_error),
                if (state.lastError.isBlank()) "-" else ErrorText.textOf(state.lastError),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(stringResource(R.string.diag_refresh), { vm.refresh() }, primary = false)
                ActionButton(stringResource(R.string.diag_reconnect), { vm.reconnect() }, primary = false)
            }
        }

        SectionCard(title = stringResource(R.string.diag_pc)) {
            KeyValue(stringResource(R.string.diag_obs), yesNo(state.health?.obsConnected == true))
            KeyValue(stringResource(R.string.diag_sidecar), yesNo(state.health?.sidecarRunning == true))
            KeyValue(stringResource(R.string.diag_cameras), "${state.health?.cameraSessions ?: 0}")
            KeyValue(stringResource(R.string.diag_uptime), Formats.duration((state.health?.uptimeSeconds ?: 0).toLong()))
        }

        SectionCard(title = stringResource(R.string.diag_capabilities)) {
            if (state.capabilities.isEmpty()) {
                Text(stringResource(R.string.diag_no_caps), style = MaterialTheme.typography.bodySmall)
            } else {
                state.capabilities.sorted().forEach { capability ->
                    Text(capability, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
            Text(
                stringResource(R.string.diag_commands, state.commands.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = stringResource(R.string.diag_log)) {
            if (state.log.isEmpty()) {
                Text(stringResource(R.string.diag_log_empty), style = MaterialTheme.typography.bodySmall)
            } else {
                state.log.take(40).forEach { entry ->
                    Text(
                        "${entry.clock()}  ${entry.text}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun yesNo(value: Boolean): String =
    if (value) stringResource(R.string.state_yes) else stringResource(R.string.state_no)
