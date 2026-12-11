package com.example.recorder

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.model.AudioSourceMode
import com.example.model.RecorderState
import com.example.model.RecordingSettings
import com.example.model.RecordingStatus
import com.example.service.ScreenRecorderService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-wide coordinator bridging Compose UI, Floating Overlay, and ScreenRecorderService.
 */
object RecorderController {

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()

    private val _openEditorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openEditorEvents: SharedFlow<String> = _openEditorEvents.asSharedFlow()

    private val _requestProjectionEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestProjectionEvents: SharedFlow<Unit> = _requestProjectionEvents.asSharedFlow()

    @Volatile
    var latestSettings: RecordingSettings = RecordingSettings()

    @Volatile
    var pendingProjectionResultCode: Int? = null

    @Volatile
    var pendingProjectionData: Intent? = null

    fun updateState(transform: (RecorderState) -> RecorderState) {
        _state.update(transform)
    }

    fun emitOpenEditor(recordingId: String) {
        _openEditorEvents.tryEmit(recordingId)
    }

    fun triggerProjectionPrompt() {
        _requestProjectionEvents.tryEmit(Unit)
    }

    fun requestStartFromOverlay(context: Context) {
        val currentStatus = _state.value.status
        if (currentStatus == RecordingStatus.PAUSED) {
            resumeRecording(context)
            return
        }
        if (currentStatus == RecordingStatus.IDLE) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_AUTO_REQUEST_PROJECTION, true)
            }
            if (launchIntent != null) {
                context.startActivity(launchIntent)
            } else {
                _requestProjectionEvents.tryEmit(Unit)
            }
        }
    }

    fun showFloatingOverlay(context: Context) {
        val intent = Intent(context, ScreenRecorderService::class.java).apply {
            action = ScreenRecorderService.ACTION_SHOW_OVERLAY
        }
        startServiceCompat(context, intent)
    }

    fun hideFloatingOverlay(context: Context) {
        val intent = Intent(context, ScreenRecorderService::class.java).apply {
            action = ScreenRecorderService.ACTION_HIDE_OVERLAY
        }
        context.startService(intent)
    }

    fun startRecording(
        context: Context,
        resultCode: Int,
        projectionData: Intent,
        settings: RecordingSettings,
    ) {
        latestSettings = settings
        pendingProjectionResultCode = resultCode
        pendingProjectionData = projectionData
        val intent = Intent(context, ScreenRecorderService::class.java).apply {
            action = ScreenRecorderService.ACTION_START_RECORDING
        }
        startServiceCompat(context, intent)
    }

    fun pauseRecording(context: Context) {
        val intent = Intent(context, ScreenRecorderService::class.java).apply {
            action = ScreenRecorderService.ACTION_PAUSE_RECORDING
        }
        context.startService(intent)
    }

    fun resumeRecording(context: Context) {
        val intent = Intent(context, ScreenRecorderService::class.java).apply {
            action = ScreenRecorderService.ACTION_RESUME_RECORDING
        }
        context.startService(intent)
    }

    fun stopRecording(context: Context) {
        val intent = Intent(context, ScreenRecorderService::class.java).apply {
            action = ScreenRecorderService.ACTION_STOP_RECORDING
        }
        context.startService(intent)
    }

    fun toggleDrawingMode(context: Context) {
        val intent = Intent(context, ScreenRecorderService::class.java).apply {
            action = ScreenRecorderService.ACTION_TOGGLE_DRAWING
        }
        context.startService(intent)
    }

    fun updateGains(context: Context, internalGain: Float, micGain: Float) {
        val status = _state.value.status
        if (status == RecordingStatus.RECORDING || status == RecordingStatus.PAUSED) {
            val intent = Intent(context, ScreenRecorderService::class.java).apply {
                action = ScreenRecorderService.ACTION_UPDATE_GAINS
                putExtra(ScreenRecorderService.EXTRA_INTERNAL_GAIN, internalGain)
                putExtra(ScreenRecorderService.EXTRA_MIC_GAIN, micGain)
            }
            context.startService(intent)
        }
    }

    fun setAudioModePreview(mode: AudioSourceMode) {
        if (_state.value.status == RecordingStatus.IDLE) {
            _state.update { it.copy(activeAudioMode = mode) }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun startServiceCompat(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    const val EXTRA_AUTO_REQUEST_PROJECTION = "extra_auto_request_projection"
}
