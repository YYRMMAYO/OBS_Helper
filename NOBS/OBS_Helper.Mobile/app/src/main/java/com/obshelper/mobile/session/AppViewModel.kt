package com.obshelper.mobile.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.obshelper.mobile.data.SecureStore
import com.obshelper.mobile.data.SettingsStore
import com.obshelper.mobile.model.Capabilities
import com.obshelper.mobile.net.LinkState
import com.obshelper.mobile.paired.RecentDevice
import com.obshelper.mobile.stream.StreamState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

/** 界面与仓库之间的唯一入口。 */
class AppViewModel(private val repository: AppRepository) : ViewModel() {

    val state: StateFlow<UiState> = repository.state
    val stream: StateFlow<StreamState> = repository.stream

    val appVersion: String get() = repository.appVersion

    fun pairWithText(raw: String) = repository.pairFromText(raw)

    fun beginManualProbe(host: String, port: Int) = repository.beginManualProbe(host, port)

    fun claimShortCode(host: String, port: Int, code: String) = repository.claimShortCode(host, port, code)

    fun confirmFingerprint() = repository.confirmFingerprint()

    fun cancelPairing() = repository.cancelPairing()

    fun reconnect() {
        repository.disconnect()
        repository.connect()
    }

    fun refresh() {
        repository.refreshHealth()
        repository.refreshCapabilities()
        repository.loadDevices()
        repository.refreshCameraSessions()
    }

    fun clearError() = repository.clearError()

    fun logout(revoke: Boolean = false) = repository.logout(revoke)

    fun revokeSelf() = repository.revokeSelf()

    fun sendCommand(command: String, params: Map<String, JsonElement> = emptyMap()) =
        repository.sendCommand(command, params)

    fun setScene(scene: String) = repository.setScene(scene)

    fun setAudioMuted(input: String, muted: Boolean) = repository.setAudioMuted(input, muted)

    fun setAudioVolume(input: String, volumeDb: Double) = repository.setAudioVolume(input, volumeDb)

    fun toggleRecord() = repository.toggleRecord()

    fun startStreamOutput() = repository.startStreamOutput()

    fun stopStreamOutput() = repository.stopStreamOutput()

    fun toggleVirtualCam() = repository.toggleVirtualCam()

    fun toggleStudio() = repository.toggleStudio()

    fun saveReplay() = repository.saveReplay()

    fun teleprompterPlay() = repository.teleprompterPlay()

    fun teleprompterPause() = repository.teleprompterPause()

    fun teleprompterRestart() = repository.teleprompterRestart()

    fun teleprompterOffset(offset: Double) = repository.teleprompterOffset(offset)

    fun teleprompterSpeed(speed: Int) = repository.teleprompterSpeed(speed)

    fun teleprompterFont(size: Int) = repository.teleprompterFont(size)

    fun teleprompterMirror(mirror: Boolean) = repository.teleprompterMirror(mirror)

    fun startCamera() = repository.startCamera()

    fun stopCamera() = repository.stopCamera()

    fun updateLayout(layout: String) = repository.updateLayout(layout)

    fun updateQuality(qualityId: String, withAudio: Boolean) = repository.updateQuality(qualityId, withAudio)

    fun loadDevices() = repository.loadDevices()

    fun renameDevice(deviceId: String, name: String) = repository.renameDevice(deviceId, name)

    fun deleteDevice(deviceId: String) = repository.deleteDevice(deviceId)

    fun setDeviceName(name: String) = repository.setDeviceName(name)

    suspend fun fetchPreviewFrame(fps: Int): ByteArray = repository.fetchPreviewFrame(fps)

    fun runtime(): com.obshelper.mobile.stream.StreamRuntime = repository.runtime()

    fun settings(): SettingsStore = repository.settingsStore()

    fun secure(): SecureStore = repository.secureStore()

    fun recentDevices(): List<RecentDevice> = repository.recentDevices()

    fun forgetRecent(host: String, port: Int) = repository.forgetRecent(host, port)

    fun supportsPreview(): Boolean = repository.state.value.supports(Capabilities.PreviewJpeg)

    fun log(text: String) = repository.logClient(text)

    fun noteViewModel() {
        viewModelScope.launch { Unit }
    }

    fun isOnline(): Boolean = repository.state.value.link is LinkState.Online
}
