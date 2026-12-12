package com.obshelper.mobile.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.obshelper.mobile.R
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.CheckItem
import com.obshelper.mobile.session.CheckStatus
import com.obshelper.mobile.session.ChecklistEvaluator
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.stream.StreamState
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.SectionCard
import com.obshelper.mobile.ui.components.StatusPill
import com.obshelper.mobile.ui.components.Tone

@Composable
fun ChecklistScreen(vm: AppViewModel, state: UiState, stream: StreamState) {
    val context = LocalContext.current
    val settings = remember { vm.settings() }
    val input = remember(state, stream) {
        ChecklistEvaluator.Input(
            paired = state.paired,
            online = state.online,
            obsConnected = state.health?.obsConnected == true,
            sidecarRunning = state.health?.sidecarRunning == true,
            cameraPermission = granted(context, Manifest.permission.CAMERA),
            microphonePermission = granted(context, Manifest.permission.RECORD_AUDIO),
            notificationPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                granted(context, Manifest.permission.POST_NOTIFICATIONS),
            wifi = onWifi(context),
            batteryPercent = batteryPercent(context),
            withAudio = settings.withAudio,
        )
    }
    val items = ChecklistEvaluator.evaluate(input)
    val canStart = ChecklistEvaluator.canStart(items)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.checklist_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.checklist_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SectionCard(title = stringResource(R.string.checklist_items)) {
            items.forEach { item -> CheckRow(item) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionButton(
                text = if (stream.running) stringResource(R.string.camera_stop) else stringResource(R.string.checklist_start),
                onClick = { if (stream.running) vm.stopCamera() else vm.startCamera() },
                enabled = canStart || stream.running,
            )
            ActionButton(stringResource(R.string.diag_refresh), { vm.refresh() }, primary = false)
        }
        if (!canStart) {
            Text(stringResource(R.string.checklist_blocked), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun CheckRow(item: CheckItem) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(labelOf(item.id)), style = MaterialTheme.typography.bodyMedium)
        StatusPill(
            text = when (item.status) {
                CheckStatus.Pass -> stringResource(R.string.check_pass)
                CheckStatus.Warn -> stringResource(R.string.check_warn)
                CheckStatus.Fail -> stringResource(R.string.check_fail)
            },
            tone = when (item.status) {
                CheckStatus.Pass -> Tone.Good
                CheckStatus.Warn -> Tone.Warn
                CheckStatus.Fail -> Tone.Bad
            },
        )
    }
}

private fun labelOf(id: String): Int = when (id) {
    ChecklistEvaluator.Pair -> R.string.check_pair
    ChecklistEvaluator.Network -> R.string.check_network
    ChecklistEvaluator.Obs -> R.string.check_obs
    ChecklistEvaluator.Media -> R.string.check_media
    ChecklistEvaluator.Camera -> R.string.check_camera
    ChecklistEvaluator.Microphone -> R.string.check_microphone
    ChecklistEvaluator.Notification -> R.string.check_notification
    ChecklistEvaluator.Battery -> R.string.check_battery
    else -> R.string.check_quality
}

private fun granted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun onWifi(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val caps = manager.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

private fun batteryPercent(context: Context): Int {
    // 取粘性广播：拿不到就按满电处理（检查项只是提示，不应因系统限制拦住开播）。
    val intent = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull() ?: return 100
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return 100
    return (level * 100 / scale)
}
