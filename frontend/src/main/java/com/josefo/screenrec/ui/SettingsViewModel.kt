package com.josefo.screenrec.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.josefo.screenrec.backend.ScreenRecorder
import com.josefo.screenrec.backend.model.RecordingConfig
import com.josefo.screenrec.backend.model.RecordingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AdbUiStatus {
    data object Unknown : AdbUiStatus
    data object Checking : AdbUiStatus
    data class Connected(val serial: String) : AdbUiStatus
    data class Error(val message: String) : AdbUiStatus
}

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val recorder = ScreenRecorder.getInstance(application)

    val config: StateFlow<RecordingConfig> = recorder.config
    val recordingState: StateFlow<RecordingState> = recorder.state
    val lastSavedPath: StateFlow<String?> = recorder.lastSavedPath

    private val _adbStatus = MutableStateFlow<AdbUiStatus>(AdbUiStatus.Unknown)
    val adbStatus: StateFlow<AdbUiStatus> = _adbStatus.asStateFlow()

    fun updateConfig(transform: (RecordingConfig) -> RecordingConfig) {
        recorder.updateConfig(transform)
    }

    fun startRecording() = recorder.start()

    fun stopRecording() = recorder.stop()

    fun checkAdb() {
        if (_adbStatus.value is AdbUiStatus.Checking) return
        _adbStatus.value = AdbUiStatus.Checking
        viewModelScope.launch {
            val result = recorder.adbClient.ensureConnected(timeoutMs = 25_000L)
            _adbStatus.value = result.fold(
                onSuccess = { AdbUiStatus.Connected(it) },
                onFailure = { AdbUiStatus.Error(it.message ?: "ADB no disponible") },
            )
        }
    }
}
