package com.obshelper.mobile.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obshelper.mobile.R
import com.obshelper.mobile.model.Capabilities
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.session.UiState
import com.obshelper.mobile.ui.ErrorText
import com.obshelper.mobile.ui.components.SectionCard
import com.obshelper.mobile.ui.components.KeyValue

/**
 * 监看：3~5fps JPEG（协议 §5.2）。3.9.0 不提供 WHEP，能力位缺失时给明确提示。
 */
@Composable
fun MonitorScreen(vm: AppViewModel, state: UiState) {
    val currentState by vm.state.collectAsStateWithLifecycle()
    var bitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var error by remember { mutableStateOf("") }
    val enabled = state.online && state.supports(Capabilities.PreviewJpeg)

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            try {
                val bytes = vm.fetchPreviewFrame(3)
                val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                if (decoded != null) {
                    bitmap = decoded
                    error = ""
                }
            } catch (failure: Exception) {
                error = (failure as? com.obshelper.mobile.net.ApiException)?.code ?: com.obshelper.mobile.model.ErrorCodes.LocalNetwork
                kotlinx.coroutines.delay(1_500)
            }
            kotlinx.coroutines.delay(320)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.monitor_title), style = MaterialTheme.typography.headlineSmall)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val frame = bitmap
            if (frame != null) {
                Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = stringResource(R.string.monitor_preview),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text(
                    if (!enabled) stringResource(R.string.monitor_unavailable) else stringResource(R.string.monitor_waiting),
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (error.isNotBlank()) {
            Text(ErrorText.textOf(error), color = MaterialTheme.colorScheme.error)
        }
        SectionCard(title = stringResource(R.string.monitor_about)) {
            Text(stringResource(R.string.monitor_hint), style = MaterialTheme.typography.bodySmall)
            KeyValue(stringResource(R.string.monitor_fps), "3 fps")
            KeyValue(
                stringResource(R.string.diag_last_error),
                if (currentState.lastError.isBlank()) "-" else ErrorText.textOf(currentState.lastError),
            )
        }
    }
}
