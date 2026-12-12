package com.obshelper.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obshelper.mobile.R
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.ui.components.ActionButton
import com.obshelper.mobile.ui.components.KeyValue
import com.obshelper.mobile.ui.components.SectionCard

/**
 * 提词器：内容与滚动位置以 PC 为准（快照 1Hz），手机只发命令。
 * 硬件键：音量下 = 下一页，音量上 = 上一页。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrompterScreen(vm: AppViewModel, state: UiState) {
    val current by vm.state.collectAsStateWithLifecycle()
    val prompter = current.snapshot?.teleprompter
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    var step by remember { mutableStateOf(8.0) }

    val offset = prompter?.offset ?: 0.0
    LaunchedEffect(offset) {
        val target = (offset * 24).toInt().coerceAtLeast(0)
        scroll.scrollTo(target)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.VolumeDown -> {
                        vm.teleprompterOffset(offset + step)
                        true
                    }
                    Key.VolumeUp -> {
                        vm.teleprompterOffset((offset - step).coerceAtLeast(0.0))
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.prompter_title), style = MaterialTheme.typography.headlineSmall)
        if (!state.online) {
            Text(
                stringResource(R.string.home_offline_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                .verticalScroll(scroll)
                .padding(16.dp),
        ) {
            Text(
                text = prompter?.script.orEmpty().ifBlank { stringResource(R.string.prompter_empty) },
                fontSize = (prompter?.fontSize ?: 42).sp,
                lineHeight = ((prompter?.fontSize ?: 42) * 1.4f).sp,
                fontFamily = if (prompter?.mirror == true) FontFamily.Monospace else FontFamily.Default,
                modifier = Modifier.graphicsLayer { if (prompter?.mirror == true) scaleX = -1f },
            )
        }

        KeyValue(stringResource(R.string.prompter_offset), "%.0f%%".format(offset))
        KeyValue(stringResource(R.string.prompter_speed), "${prompter?.speed ?: 0}")
        KeyValue(stringResource(R.string.prompter_font), "${prompter?.fontSize ?: 0}")

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                if (prompter?.playing == true) stringResource(R.string.prompter_pause) else stringResource(R.string.prompter_play),
                { if (prompter?.playing == true) vm.teleprompterPause() else vm.teleprompterPlay() },
                enabled = state.operable,
            )
            ActionButton(stringResource(R.string.prompter_restart), { vm.teleprompterRestart() }, enabled = state.operable, primary = false)
            ActionButton(stringResource(R.string.prompter_mirror), { vm.teleprompterMirror(!(prompter?.mirror ?: false)) }, enabled = state.operable, primary = false)
        }

        SectionCard(title = stringResource(R.string.prompter_tuning)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("-", { vm.teleprompterSpeed((prompter?.speed ?: 30) - 5) }, enabled = state.operable, primary = false)
                ActionButton("+", { vm.teleprompterSpeed((prompter?.speed ?: 30) + 5) }, enabled = state.operable, primary = false)
                ActionButton("A-", { vm.teleprompterFont((prompter?.fontSize ?: 42) - 2) }, enabled = state.operable, primary = false)
                ActionButton("A+", { vm.teleprompterFont((prompter?.fontSize ?: 42) + 2) }, enabled = state.operable, primary = false)
            }
            Text(
                stringResource(R.string.prompter_hardware_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
