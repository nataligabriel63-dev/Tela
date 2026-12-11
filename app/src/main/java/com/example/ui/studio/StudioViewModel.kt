package com.example.ui.studio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.RecordingsRepository
import com.example.data.SettingsRepository
import com.example.model.AudioSourceMode
import com.example.model.BitrateOption
import com.example.model.FrameRateOption
import com.example.model.RecorderState
import com.example.model.RecordingSettings
import com.example.model.VideoRecording
import com.example.model.VideoResolution
import com.example.recorder.RecorderController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StudioViewModel(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val recordingsRepository: RecordingsRepository,
) : ViewModel() {

    val settings: StateFlow<RecordingSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = RecordingSettings(),
    )

    val recorderState: StateFlow<RecorderState> = RecorderController.state

    val latestRecording: StateFlow<VideoRecording?> = recordingsRepository.recordings
        .map { it.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    private val _hasOverlayPermission = MutableStateFlow(Settings.canDrawOverlays(appContext))
    val hasOverlayPermission: StateFlow<Boolean> = _hasOverlayPermission.asStateFlow()

    private val _hasMicPermission = MutableStateFlow(checkMicPermission())
    val hasMicPermission: StateFlow<Boolean> = _hasMicPermission.asStateFlow()

    init {
        viewModelScope.launch {
            recordingsRepository.refreshRecordings()
        }
        viewModelScope.launch {
            settings.collect { latest ->
                RecorderController.latestSettings = latest
            }
        }
    }

    fun refreshPermissionsAndRecordings() {
        _hasOverlayPermission.value = Settings.canDrawOverlays(appContext)
        _hasMicPermission.value = checkMicPermission()
        viewModelScope.launch {
            recordingsRepository.refreshRecordings()
        }
    }

    private fun checkMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    fun setAudioMode(mode: AudioSourceMode) {
        RecorderController.setAudioModePreview(mode)
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(audioMode = mode) }
        }
    }

    fun setResolution(resolution: VideoResolution) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(resolution = resolution) }
        }
    }

    fun setFrameRate(fps: FrameRateOption) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(frameRate = fps) }
        }
    }

    fun setBitrate(bitrate: BitrateOption) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(bitrate = bitrate) }
        }
    }

    fun setInternalGain(gain: Float) {
        RecorderController.updateGains(appContext, gain, settings.value.micGain)
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(internalGain = gain) }
        }
    }

    fun setMicGain(gain: Float) {
        RecorderController.updateGains(appContext, settings.value.internalGain, gain)
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(micGain = gain) }
        }
    }

    fun setCountdownSeconds(seconds: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(countdownSeconds = seconds) }
        }
    }

    fun setFloatingMenuEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(floatingMenuEnabled = enabled) }
        }
        if (enabled && Settings.canDrawOverlays(appContext)) {
            RecorderController.showFloatingOverlay(appContext)
        } else if (!enabled) {
            RecorderController.hideFloatingOverlay(appContext)
        }
    }

    fun toggleFloatingOverlayNow() {
        if (recorderState.value.isOverlayVisible) {
            RecorderController.hideFloatingOverlay(appContext)
        } else {
            RecorderController.showFloatingOverlay(appContext)
        }
    }

    fun startRecordingWithConsent(resultCode: Int, data: Intent) {
        RecorderController.startRecording(
            context = appContext,
            resultCode = resultCode,
            projectionData = data,
            settings = settings.value,
        )
    }

    fun pauseRecording() = RecorderController.pauseRecording(appContext)
    fun resumeRecording() = RecorderController.resumeRecording(appContext)
    fun stopRecording() = RecorderController.stopRecording(appContext)
    fun toggleDrawing() = RecorderController.toggleDrawingMode(appContext)
    fun clearError() = RecorderController.clearError()

    class Factory(
        private val appContext: Context,
        private val settingsRepository: SettingsRepository,
        private val recordingsRepository: RecordingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            StudioViewModel(appContext, settingsRepository, recordingsRepository) as T
    }
}
