package com.obshelper.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.obshelper.mobile.R
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.stream.Layouts
import com.obshelper.mobile.stream.Qualities
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.KeyValue
import com.obshelper.mobile.ui.components.SectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState) {
    val settings = remember { vm.settings() }
    var name by remember { mutableStateOf(settings.deviceName) }
    var quality by remember { mutableStateOf(settings.qualityId) }
    var layout by remember { mutableStateOf(settings.layout) }
    var withAudio by remember { mutableStateOf(settings.withAudio) }
    var autoDowngrade by remember { mutableStateOf(settings.autoDowngrade) }
    var keepScreenOn by remember { mutableStateOf(settings.keepScreenOn) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineSmall)

        SectionCard(title = stringResource(R.string.settings_identity)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.devices_name_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            ActionButton(stringResource(R.string.action_save), {
                settings.deviceName = name.trim()
                vm.setDeviceName(name.trim())
            }, primary = false)
        }

        SectionCard(title = stringResource(R.string.settings_quality)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Qualities.all.forEach { item ->
                    ActionButton(
                        text = item.label,
                        onClick = {
                            quality = item.id
                            settings.qualityId = item.id
                            if (vm.isOnline()) vm.updateQuality(item.id, withAudio)
                        },
                        primary = quality == item.id,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_audio), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = withAudio,
                    onCheckedChange = {
                        withAudio = it
                        settings.withAudio = it
                    },
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }

        SectionCard(title = stringResource(R.string.settings_layout)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Layouts.all.forEach { item ->
                    ActionButton(
                        text = layoutName(item),
                        onClick = {
                            layout = item
                            settings.layout = item
                            vm.updateLayout(item)
                        },
                        primary = layout == item,
                        enabled = state.operable,
                    )
                }
            }
        }

        SectionCard(title = stringResource(R.string.settings_behaviour)) {
            ToggleRow(stringResource(R.string.settings_auto_downgrade), autoDowngrade) {
                autoDowngrade = it
                settings.autoDowngrade = it
            }
            ToggleRow(stringResource(R.string.settings_keep_screen_on), keepScreenOn) {
                keepScreenOn = it
                settings.keepScreenOn = it
            }
        }

        SectionCard(title = stringResource(R.string.settings_pairing)) {
            KeyValue(stringResource(R.string.diag_host), "${state.host}:${state.port}")
            KeyValue(stringResource(R.string.diag_pin), com.obshelper.mobile.net.Spki.display(state.pin))
            ActionButton(stringResource(R.string.settings_unpair), { vm.logout(false) }, primary = false)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun layoutName(layout: String): String = when (layout) {
    Layouts.PipBottomRight -> stringResource(R.string.layout_pip)
    Layouts.SideLeftThird -> stringResource(R.string.layout_side)
    Layouts.PortraitCrop -> stringResource(R.string.layout_portrait)
    else -> stringResource(R.string.layout_full)
}
