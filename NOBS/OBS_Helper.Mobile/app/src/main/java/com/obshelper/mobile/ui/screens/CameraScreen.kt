package com.obshelper.mobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obshelper.mobile.R
import com.obshelper.mobile.core.Formats
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.stream.Layouts
import com.obshelper.mobile.stream.Qualities
import com.obshelper.mobile.stream.StreamState
import com.obshelper.mobile.ui.ErrorText
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.ErrorBanner
import com.obshelper.mobile.ui.components.KeyValue
import com.obshelper.mobile.ui.components.SectionCard
import com.obshelper.mobile.ui.components.StatusPill
import com.obshelper.mobile.ui.components.Tone

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraScreen(vm: AppViewModel, state: UiState, stream: StreamState) {
    val context = LocalContext.current
    val runtime = remember { vm.runtime() }
    val settings = remember { vm.settings() }
    var hasCamera by remember { mutableStateOf(hasPermission(context, Manifest.permission.CAMERA)) }
    var hasMic by remember { mutableStateOf(hasPermission(context, Manifest.permission.RECORD_AUDIO)) }
    var hasNotifications by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        )
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasCamera = result[Manifest.permission.CAMERA] ?: hasCamera
        hasMic = result[Manifest.permission.RECORD_AUDIO] ?: hasMic
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotifications = result[Manifest.permission.POST_NOTIFICATIONS] ?: hasNotifications
        }
    }

    LaunchedEffect(Unit) {
        val wanted = buildList {
            if (!hasCamera) add(Manifest.permission.CAMERA)
            if (!hasMic) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifications) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray())
    }

    val surfaceView = remember { SurfaceView(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.camera_title), style = MaterialTheme.typography.headlineSmall)
            // 状态胶囊用 Crossfade 过渡，避免每次状态跳变都硬切。
            Crossfade(targetState = stream.phase, animationSpec = tween(200), label = "phase") { phase ->
                StatusPill(
                    text = when (phase) {
                        StreamState.Phase.Live -> stringResource(R.string.camera_live)
                        StreamState.Phase.Connecting -> stringResource(R.string.camera_connecting)
                        StreamState.Phase.Preview -> stringResource(R.string.camera_previewing)
                        StreamState.Phase.Failed -> stringResource(R.string.camera_failed)
                        StreamState.Phase.Idle -> stringResource(R.string.camera_idle)
                    },
                    tone = when (phase) {
                        StreamState.Phase.Live -> Tone.Good
                        StreamState.Phase.Connecting -> Tone.Warn
                        StreamState.Phase.Preview -> Tone.Neutral
                        StreamState.Phase.Failed -> Tone.Bad
                        StreamState.Phase.Idle -> Tone.Neutral
                    },
                )
            }
        }

        // 只有「正在推流/正在连接」失败才显示错误；空闲或纯预览不报「推流中断」。
        ErrorBanner(
            message = if (stream.phase == StreamState.Phase.Failed ||
                (stream.errorCode.isNotBlank() && stream.phase == StreamState.Phase.Preview)
            ) {
                ErrorText.textOf(stream.errorCode)
            } else {
                ""
            },
            onDismiss = { runtime.clearError() },
        )
        ErrorBanner(
            message = if (state.lastError.isBlank()) "" else ErrorText.textOf(state.lastError),
            onDismiss = { vm.clearError() },
        )
        if (!state.online) {
            Text(
                stringResource(R.string.home_offline_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        // 「未知错误」必须带上底层原因，否则用户只能看到四个字，排障无从下手。
        if (stream.errorDetail.isNotBlank() &&
            (stream.errorCode == com.obshelper.mobile.model.ErrorCodes.LocalUnknown ||
                stream.errorCode == com.obshelper.mobile.model.ErrorCodes.LocalStream)
        ) {
            Text(
                stream.errorDetail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 电脑端 OBS 没连上时，画面只会推到媒体服务，不会进 OBS 场景 —— 必须说清楚，
        // 否则用户会以为「开始推流」没生效（OBS 里那块就是黑的）。
        if (state.online && state.health?.obsConnected == false) {
            Text(
                stringResource(R.string.camera_obs_offline_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            AndroidView(
                factory = { surfaceView },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 一进页面就开相机做本地预览（不需要先推流）；切画质/音频会重建管线。
        // 注意：SurfaceView 的 surface 是异步创建的，必须等 surfaceCreated 再挂，否则黑屏。
        LaunchedEffect(hasCamera) {
            if (hasCamera) {
                runtime.prepare(null, Qualities.parse(settings.qualityId), settings.withAudio, "srt")
            }
        }
        DisposableEffect(surfaceView) {
            val holder = surfaceView.holder
            val callback = object : android.view.SurfaceHolder.Callback {
                override fun surfaceCreated(h: android.view.SurfaceHolder) {
                    runtime.attachPreview(surfaceView)
                }

                override fun surfaceChanged(h: android.view.SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                override fun surfaceDestroyed(h: android.view.SurfaceHolder) {
                    runtime.detachPreview()
                }
            }
            holder.addCallback(callback)
            if (holder.surface?.isValid == true) runtime.attachPreview(surfaceView)
            onDispose {
                holder.removeCallback(callback)
                runtime.detachPreview()
            }
        }

        if (!hasCamera || !hasMic) {
            SectionCard(title = stringResource(R.string.camera_permission_title)) {
                Text(stringResource(R.string.camera_permission_hint), style = MaterialTheme.typography.bodySmall)
                ActionButton(
                    stringResource(R.string.camera_permission_grant),
                    {
                        permissions.launch(
                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        SectionCard(title = stringResource(R.string.camera_control)) {
            if (stream.running) {
                ActionButton(
                    stringResource(R.string.camera_stop),
                    { vm.stopCamera() },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                ActionButton(
                    stringResource(R.string.camera_start),
                    {
                        vm.log("UI: 点击开始推流")
                        vm.startCamera()
                    },
                    enabled = hasCamera && state.online && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(
                    stringResource(R.string.camera_switch),
                    { runtime.switchCamera() },
                    enabled = stream.previewing,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
                ActionButton(
                    if (stream.torch) stringResource(R.string.camera_torch_off) else stringResource(R.string.camera_torch_on),
                    { runtime.toggleTorch() },
                    enabled = stream.previewing,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
            }
            KeyValue(stringResource(R.string.camera_protocol), stream.protocol.uppercase())
            KeyValue(stringResource(R.string.camera_quality), stream.quality.label)
            KeyValue(stringResource(R.string.camera_bitrate), Formats.bitrate(stream.bitrateKbps))
            KeyValue(stringResource(R.string.camera_fps), "${stream.fps}")
            KeyValue(
                stringResource(R.string.camera_duration),
                Formats.duration(if (stream.startedAtMs > 0) (System.currentTimeMillis() - stream.startedAtMs) / 1000 else 0),
            )
            KeyValue(stringResource(R.string.camera_dropped), "${stream.droppedFrames}")
            KeyValue(
                stringResource(R.string.camera_congestion),
                if (stream.congestion) stringResource(R.string.state_yes) else stringResource(R.string.state_no),
                if (stream.congestion) Tone.Warn else Tone.Good,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.camera_audio), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = stream.withAudio && !stream.muted,
                    enabled = stream.previewing,
                    onCheckedChange = { checked ->
                        if (stream.running) {
                            runtime.setMuted(!checked)
                        } else {
                            settings.withAudio = checked
                            runtime.prepare(surfaceView, Qualities.parse(settings.qualityId), checked, "srt")
                        }
                    },
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }

        SectionCard(title = stringResource(R.string.camera_quality_title)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Qualities.all.forEach { quality ->
                    val selected = quality.id == stream.quality.id
                    ActionButton(
                        text = quality.label,
                        onClick = {
                            if (stream.running) {
                                vm.updateQuality(quality.id, stream.withAudio)
                            } else {
                                // 只在预览时切画质：本地重建管线即可，不需要开推流会话。
                                vm.settings().qualityId = quality.id
                                runtime.prepare(surfaceView, quality, settings.withAudio, "srt")
                            }
                        },
                        primary = selected,
                        enabled = !state.busy,
                    )
                }
            }
            Text(
                stringResource(R.string.camera_quality_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = stringResource(R.string.camera_layout)) {
            // 选中态必须走 Compose 状态：之前直接读 settings（普通 SharedPreferences 读），
            // 赋值后不会触发重组，看起来就是「点一次之后就切不动了」。
            var selectedLayout by remember { mutableStateOf(settings.layout) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Layouts.all.forEach { layout ->
                    ActionButton(
                        text = layoutLabel(layout),
                        onClick = {
                            selectedLayout = layout
                            settings.layout = layout
                            // 推流中才需要通知电脑改布局；只预览时下一次开流会带上。
                            if (stream.running) vm.updateLayout(layout)
                        },
                        primary = layout == selectedLayout,
                    )
                }
            }
            Text(
                if (stream.running) stringResource(R.string.camera_layout_hint_live)
                else stringResource(R.string.camera_layout_hint_idle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.cameraStatus != null) {
            SectionCard(title = stringResource(R.string.camera_pc_status)) {
                KeyValue(
                    stringResource(R.string.camera_pc_publishing),
                    if (state.cameraStatus.publishing) stringResource(R.string.state_yes) else stringResource(R.string.state_no),
                    if (state.cameraStatus.publishing) Tone.Good else Tone.Warn,
                )
                KeyValue(stringResource(R.string.camera_bitrate), "${state.cameraStatus.bitrateKbps}kbps")
                KeyValue(stringResource(R.string.camera_fps), "${state.cameraStatus.fps}")
                KeyValue(stringResource(R.string.camera_resolution), state.cameraStatus.resolution)
            }
        }
    }
}

@Composable
private fun layoutLabel(layout: String): String = when (layout) {
    Layouts.PipBottomRight -> stringResource(R.string.layout_pip)
    Layouts.SideLeftThird -> stringResource(R.string.layout_side)
    Layouts.PortraitCrop -> stringResource(R.string.layout_portrait)
    else -> stringResource(R.string.layout_full)
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var current = this
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return null
}

private fun hasPermission(context: android.content.Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
