package com.obshelper.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.dp
import com.obshelper.mobile.R
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.KeyValue
import com.obshelper.mobile.ui.components.SectionCard

@Composable
fun MoreScreen(
    onDevices: () -> Unit,
    onDiagnostics: () -> Unit,
    onChecklist: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.more_title), style = MaterialTheme.typography.headlineSmall)
        SectionCard(title = stringResource(R.string.more_tools)) {
            ActionButton(stringResource(R.string.more_checklist), onChecklist, modifier = Modifier.fillMaxWidth())
            ActionButton(stringResource(R.string.more_devices), onDevices, primary = false, modifier = Modifier.fillMaxWidth())
            ActionButton(stringResource(R.string.more_diagnostics), onDiagnostics, primary = false, modifier = Modifier.fillMaxWidth())
            ActionButton(stringResource(R.string.more_settings), onSettings, primary = false, modifier = Modifier.fillMaxWidth())
        }
        SectionCard(title = stringResource(R.string.more_about)) {
            KeyValue(stringResource(R.string.about_version), com.obshelper.mobile.BuildConfig.VERSION_NAME)
            KeyValue(stringResource(R.string.about_protocol), "v1")
            Text(stringResource(R.string.about_oss), style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.about_oss_list),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
