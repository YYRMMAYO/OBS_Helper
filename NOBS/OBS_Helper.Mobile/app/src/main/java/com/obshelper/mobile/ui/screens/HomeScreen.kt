package com.obshelper.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.obshelper.mobile.R
import com.obshelper.mobile.core.Formats
import com.obshelper.mobile.model.AudioState
import com.obshelper.mobile.model.LiveSnapshot
import com.obshelper.mobile.net.LinkState
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.ui.ErrorText
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.ErrorBanner
import com.obshelper.mobile.ui.components.KeyValue
import com.obshelper.mobile.ui.components.SectionCard
import com.obshelper.mobile.ui.components.StatusPill
import com.obshelper.mobile.ui.components.Tone
import com.obshelper.mobile.ui.components.toneColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(vm: AppViewModel, state: UiState) {
    val snapshot = state.snapshot
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TallyHeader(state, snapshot)
        ErrorBanner(
            message = if (state.lastError.isBlank()) "" else ErrorText.textOf(state.lastError),
            onRetry = { vm.reconnect() },
            onDismiss = { vm.clearError() },
        )

        if (!state.online) {
            Text(
                stringResource(R.string.home_offline_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        SectionCard(title = stringResource(R.string.home_program)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(
                    text = if (snapshot?.recording == true) stringResource(R.string.home_recording) else stringResource(R.string.home_idle),
                    tone = if (snapshot?.recording == true) Tone.Bad else Tone.Neutral,
                )
                Text(snapshot?.recordTime ?: "00:00:00", fontWeight = FontWeight.Medium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(
                    text = if (snapshot?.streaming == true) stringResource(R.string.home_streaming) else stringResource(R.string.home_offline),
                    tone = if (snapshot?.streaming == true) Tone.Good else Tone.Neutral,
                )
                Text(snapshot?.streamTime ?: "00:00:00", fontWeight = FontWeight.Medium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(
                    text = if (snapshot?.recording == true) stringResource(R.string.home_stop_record) else stringResource(R.string.home_start_record),
                    onClick = { vm.toggleRecord() },
                    enabled = state.operable,
                    modifier = Modifier.weight(1f),
                )
                ActionButton(
                    text = if (snapshot?.streaming == true) stringResource(R.string.home_stop_stream) else stringResource(R.string.home_start_stream),
                    onClick = { if (snapshot?.streaming == true) vm.stopStreamOutput() else vm.startStreamOutput() },
                    enabled = state.operable,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
            }
            if (!state.operable) {
                Text(
                    stringResource(R.string.home_role_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SectionCard(title = stringResource(R.string.home_scenes)) {
            val scenes = snapshot?.scenes.orEmpty()
            if (scenes.isEmpty()) {
                Text(stringResource(R.string.home_no_scenes), style = MaterialTheme.typography.bodySmall)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    scenes.forEach { scene ->
                        val selected = scene == snapshot?.currentScene
                        Text(
                            text = scene,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surface,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable(enabled = state.operable) { vm.setScene(scene) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        SectionCard(title = stringResource(R.string.home_audio)) {
            val audio = snapshot?.audio.orEmpty()
            if (audio.isEmpty()) {
                Text(stringResource(R.string.home_no_audio), style = MaterialTheme.typography.bodySmall)
            } else {
                audio.forEach { input -> AudioRow(input, state.operable, vm) }
            }
        }

        if (snapshot != null) {
            SectionCard(title = stringResource(R.string.home_timer)) {
                KeyValue(stringResource(R.string.home_timer_state), snapshot.timer.state)
                if (snapshot.timer.display.isNotBlank()) {
                    KeyValue(stringResource(R.string.home_timer_display), snapshot.timer.display)
                }
                KeyValue(stringResource(R.string.home_virtual_cam), if (snapshot.virtualCam) "ON" else "OFF")
                KeyValue(stringResource(R.string.home_studio), if (snapshot.studioMode) "ON" else "OFF")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(stringResource(R.string.home_toggle_vcam), { vm.toggleVirtualCam() }, enabled = state.operable, primary = false)
                    ActionButton(stringResource(R.string.home_toggle_studio), { vm.toggleStudio() }, enabled = state.operable, primary = false)
                }
            }
        }

        SectionCard(title = stringResource(R.string.home_pc)) {
            KeyValue(stringResource(R.string.diag_server), state.serverVersion.ifBlank { "-" })
            KeyValue(stringResource(R.string.diag_role), state.role)
            KeyValue(stringResource(R.string.diag_rtt), Formats.latency(state.rttMs))
            KeyValue(
                stringResource(R.string.diag_obs),
                if (state.health?.obsConnected == true) stringResource(R.string.state_online) else stringResource(R.string.state_offline),
                if (state.health?.obsConnected == true) Tone.Good else Tone.Warn,
            )
            KeyValue(
                stringResource(R.string.diag_system),
                "CPU ${"%.0f".format(snapshot?.system?.cpu ?: 0.0)}% · ${Formats.megabytes(snapshot?.system?.memoryMb ?: 0.0)}",
            )
        }
    }
}

@Composable
private fun TallyHeader(state: UiState, snapshot: LiveSnapshot?) {
    val tone = when {
        state.link !is LinkState.Online -> Tone.Bad
        snapshot?.tallyOn == true -> Tone.Bad
        else -> Tone.Good
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(
                when (val link = state.link) {
                    is LinkState.Online -> stringResource(R.string.state_online)
                    is LinkState.Connecting -> stringResource(R.string.state_connecting)
                    is LinkState.Waiting -> stringResource(R.string.state_reconnecting)
                    is LinkState.Offline -> ErrorText.textOf(link.code)
                    else -> stringResource(R.string.state_idle)
                },
                style = MaterialTheme.typography.bodySmall,
                color = toneColor(tone),
            )
        }
        StatusPill(
            text = when {
                snapshot?.tallyOn == true -> stringResource(R.string.tally_live)
                state.online -> stringResource(R.string.tally_standby)
                else -> stringResource(R.string.tally_off)
            },
            tone = tone,
        )
    }
}

@Composable
private fun AudioRow(input: AudioState, enabled: Boolean, vm: AppViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(input.name, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${"%.1f".format(input.volumeDb)} dB",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActionButton("-3", { vm.setAudioVolume(input.name, input.volumeDb - 3.0) }, enabled = enabled, primary = false)
            ActionButton("+3", { vm.setAudioVolume(input.name, input.volumeDb + 3.0) }, enabled = enabled, primary = false)
            ActionButton(
                if (input.muted) stringResource(R.string.home_unmute) else stringResource(R.string.home_mute),
                { vm.setAudioMuted(input.name, !input.muted) },
                enabled = enabled,
                primary = false,
            )
        }
    }
}
