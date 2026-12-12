package com.obshelper.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.obshelper.mobile.R
import com.obshelper.mobile.net.Spki
import com.obshelper.mobile.paired.PairLink
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.PairStatus
import com.obshelper.mobile.ui.ErrorText
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.KeyValue
import com.obshelper.mobile.ui.components.SectionCard
import com.obshelper.mobile.ui.components.Tone

@Composable
fun PairingScreen(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pair = state.pair
    val context = LocalContext.current
    var link by rememberSaveable { mutableStateOf("") }
    var manual by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var recent by remember { mutableStateOf(vm.recentDevices()) }

    val scanner = androidx.activity.compose.rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) {
            link = contents
            vm.pairWithText(contents)
        }
    }
    val scanOptions = remember {
        ScanOptions()
            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt(context.getString(R.string.pair_scan_prompt))
            .setBeepEnabled(false)
            .setOrientationLocked(false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.pair_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.pair_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (pair.phase == PairStatus.Phase.Fingerprint) {
            FingerprintCard(
                pair = pair,
                code = code,
                onCodeChange = { code = it.take(6).filter { ch -> ch.isDigit() } },
                onConfirm = {
                    if (pair.needsCode) vm.claimShortCode(pair.host, pair.port, code) else vm.confirmFingerprint()
                },
                onCancel = { vm.cancelPairing() },
                needsCode = pair.needsCode,
            )
        } else {
            SectionCard(title = stringResource(R.string.pair_scan)) {
                Text(stringResource(R.string.pair_scan_hint), style = MaterialTheme.typography.bodySmall)
                ActionButton(
                    text = stringResource(R.string.pair_scan),
                    onClick = { scanner.launch(scanOptions) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionCard(title = stringResource(R.string.pair_link_title)) {
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    label = { Text(stringResource(R.string.pair_link_label)) },
                    placeholder = { Text("obshelper://pair?h=…") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                ActionButton(
                    text = stringResource(R.string.pair_connect),
                    onClick = { vm.pairWithText(link) },
                    enabled = link.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionCard(title = stringResource(R.string.pair_manual_title)) {
                Text(stringResource(R.string.pair_manual_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = manual,
                    onValueChange = { manual = it },
                    label = { Text(stringResource(R.string.pair_manual_label)) },
                    placeholder = { Text("192.168.1.9:17654") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                ActionButton(
                    text = stringResource(R.string.pair_probe),
                    onClick = {
                        val parsed = PairLink.parseManualHost(manual)
                        if (parsed == null) {
                            vm.log(context.getString(R.string.pair_manual_invalid))
                        } else {
                            vm.beginManualProbe(parsed.first, parsed.second)
                        }
                    },
                    enabled = manual.isNotBlank(),
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionCard(title = stringResource(R.string.pair_recent_title)) {
                if (recent.isEmpty()) {
                    Text(
                        stringResource(R.string.pair_recent_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    recent.forEach { device ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("${device.host}:${device.port}", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    Spki.display(device.pin),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ActionButton(
                                    text = stringResource(R.string.pair_use),
                                    onClick = {
                                        manual = "${device.host}:${device.port}"
                                        vm.beginManualProbe(device.host, device.port)
                                    },
                                    primary = false,
                                )
                                ActionButton(
                                    text = stringResource(R.string.pair_forget),
                                    onClick = {
                                        vm.forgetRecent(device.host, device.port)
                                        recent = vm.recentDevices()
                                    },
                                    primary = false,
                                )
                            }
                        }
                    }
                }
            }
        }

        when (pair.phase) {
            PairStatus.Phase.Checking -> ProgressRow(stringResource(R.string.pair_checking))
            PairStatus.Phase.Pairing -> ProgressRow(stringResource(R.string.pair_pairing))
            PairStatus.Phase.Failed -> {
                Text(
                    ErrorText.textOf(pair.errorCode),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                ActionButton(stringResource(R.string.action_retry), { vm.cancelPairing() }, primary = false)
            }
            PairStatus.Phase.Done -> Text(stringResource(R.string.pair_done), color = MaterialTheme.colorScheme.primary)
            else -> Unit
        }

        Text(
            stringResource(R.string.pair_footer, vm.appVersion),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProgressRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator()
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FingerprintCard(
    pair: PairStatus,
    code: String,
    onCodeChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    needsCode: Boolean,
) {
    SectionCard(title = stringResource(R.string.pair_fingerprint_title)) {
        Text(stringResource(R.string.pair_fingerprint_hint), style = MaterialTheme.typography.bodySmall)
        Text(
            Spki.display(pair.pin),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary,
        )
        KeyValue(stringResource(R.string.diag_host), "${pair.host}:${pair.port}")
        if (pair.serverVersion.isNotBlank()) {
            KeyValue(stringResource(R.string.diag_server), pair.serverVersion)
        }
        Text(
            stringResource(R.string.pair_fingerprint_compare),
            style = MaterialTheme.typography.bodySmall,
            color = Tone.Warn.let { com.obshelper.mobile.ui.components.toneColor(it) },
        )
        if (needsCode) {
            OutlinedTextField(
                value = code,
                onValueChange = onCodeChange,
                label = { Text(stringResource(R.string.pair_code_label)) },
                supportingText = { Text(stringResource(R.string.pair_code_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionButton(
                text = if (needsCode) stringResource(R.string.pair_code_confirm) else stringResource(R.string.pair_fingerprint_confirm),
                onClick = onConfirm,
                enabled = !needsCode || code.length == 6,
            )
            ActionButton(stringResource(R.string.action_cancel), onCancel, primary = false)
        }
    }
}
