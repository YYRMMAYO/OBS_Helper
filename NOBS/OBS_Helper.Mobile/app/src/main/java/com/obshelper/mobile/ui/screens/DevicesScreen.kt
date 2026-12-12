package com.obshelper.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.obshelper.mobile.R
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.EmptyHint
import com.obshelper.mobile.ui.components.SectionCard
import com.obshelper.mobile.ui.components.StatusPill
import com.obshelper.mobile.ui.components.Tone

@Composable
fun DevicesScreen(vm: AppViewModel, state: UiState) {
    var renaming by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var confirmingRevoke by remember { mutableStateOf(false) }
    var deviceName by remember { mutableStateOf(vm.settings().deviceName) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.devices_title), style = MaterialTheme.typography.headlineSmall)

        SectionCard(title = stringResource(R.string.devices_self)) {
            OutlinedTextField(
                value = deviceName,
                onValueChange = { deviceName = it },
                label = { Text(stringResource(R.string.devices_name_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(stringResource(R.string.action_save), { vm.setDeviceName(deviceName) }, primary = false)
                ActionButton(stringResource(R.string.devices_refresh), { vm.loadDevices() }, primary = false)
            }
        }

        SectionCard(title = stringResource(R.string.devices_list)) {
            if (state.devices.isEmpty()) {
                EmptyHint(stringResource(R.string.devices_empty), stringResource(R.string.devices_empty_hint))
            } else {
                state.devices.forEach { device ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(device.name.ifBlank { device.deviceId.take(8) }, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "role=${device.role}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (device.current) {
                                StatusPill(stringResource(R.string.devices_current), Tone.Good)
                            } else if (state.admin) {
                                ActionButton(
                                    stringResource(R.string.action_delete),
                                    { vm.deleteDevice(device.deviceId) },
                                    primary = false,
                                )
                            }
                            if (state.admin) {
                                ActionButton(
                                    stringResource(R.string.action_rename),
                                    {
                                        renaming = device.deviceId
                                        newName = device.name
                                    },
                                    primary = false,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!state.admin) {
            Text(
                stringResource(R.string.devices_admin_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = stringResource(R.string.devices_danger)) {
            Text(stringResource(R.string.devices_revoke_hint), style = MaterialTheme.typography.bodySmall)
            ActionButton(
                stringResource(R.string.devices_revoke_self),
                { confirmingRevoke = true },
                primary = false,
            )
        }
    }

    if (renaming != null) {
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.action_rename)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.devices_name_label)) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameDevice(renaming!!, newName)
                    renaming = null
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (confirmingRevoke) {
        AlertDialog(
            onDismissRequest = { confirmingRevoke = false },
            title = { Text(stringResource(R.string.devices_revoke_self)) },
            text = { Text(stringResource(R.string.devices_revoke_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingRevoke = false
                    vm.revokeSelf()
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRevoke = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
