package com.example.ui.editor

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.RecordingsRepository
import com.example.editor.VideoEditEngine
import com.example.model.EditConfig
import com.example.model.ExportProgressState
import com.example.model.ExportResolution
import com.example.model.VideoRecording
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class EditorViewModel(
    private val recordingId: String,
    private val recordingsRepository: RecordingsRepository,
    private val videoEditEngine: VideoEditEngine,
) : ViewModel() {

    private val _recording = MutableStateFlow<VideoRecording?>(null)
    val recording: StateFlow<VideoRecording?> = _recording.asStateFlow()

    private val _thumbnails = MutableStateFlow<List<Bitmap>>(emptyList())
    val thumbnails: StateFlow<List<Bitmap>> = _thumbnails.asStateFlow()

    private val _editConfig = MutableStateFlow(EditConfig())
    val editConfig: StateFlow<EditConfig> = _editConfig.asStateFlow()

    val exportState: StateFlow<ExportProgressState> = videoEditEngine.exportState

    private val _messageEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messageEvents: SharedFlow<String> = _messageEvents.asSharedFlow()

    private val _safFallbackExport = MutableSharedFlow<VideoRecording>(extraBufferCapacity = 2)
    val safFallbackExport: SharedFlow<VideoRecording> = _safFallbackExport.asSharedFlow()

    init {
        videoEditEngine.resetState()
        viewModelScope.launch {
            val loaded = recordingsRepository.getRecordingById(recordingId)
            _recording.value = loaded
            if (loaded != null) {
                val safeDuration = loaded.durationMs.coerceAtLeast(500L)
                _editConfig.update {
                    it.copy(
                        trimStartMs = 0L,
                        trimEndMs = safeDuration,
                    )
                }
                _thumbnails.value = videoEditEngine.extractFilmstripThumbnails(
                    filePath = loaded.filePath,
                    durationMs = loaded.durationMs,
                    count = 8,
                )
            }
        }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val total = _recording.value?.durationMs?.coerceAtLeast(500L) ?: return
        val minSpan = 500L.coerceAtMost(total)
        val clampedStart = startMs.coerceIn(0L, (total - minSpan).coerceAtLeast(0L))
        val clampedEnd = endMs.coerceIn(clampedStart + minSpan, total)
        _editConfig.update {
            it.copy(trimStartMs = clampedStart, trimEndMs = clampedEnd)
        }
    }

    fun setExportResolution(resolution: ExportResolution) {
        _editConfig.update { it.copy(exportResolution = resolution) }
    }

    fun setMuteAudio(mute: Boolean) {
        _editConfig.update { it.copy(muteAudio = mute) }
    }

    fun rotate90() {
        _editConfig.update { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
    }

    fun setUseHevc(useHevc: Boolean) {
        _editConfig.update { it.copy(useHevc = useHevc) }
    }

    fun startExport() {
        val rec = _recording.value ?: return
        videoEditEngine.startExport(rec, _editConfig.value)
    }

    fun cancelExport() {
        videoEditEngine.cancelExport()
    }

    fun resetExportState() {
        videoEditEngine.resetState()
        viewModelScope.launch {
            recordingsRepository.refreshRecordings()
        }
    }

    fun saveExportedToGallery(exported: VideoRecording) {
        viewModelScope.launch {
            recordingsRepository.saveToPublicGallery(exported)
                .onSuccess { _messageEvents.tryEmit("Vídeo editado salvo na Galeria!") }
                .onFailure { err ->
                    if (err.message == "USE_SAF_FALLBACK") {
                        _safFallbackExport.tryEmit(exported)
                    } else {
                        _messageEvents.tryEmit(err.message ?: "Erro ao salvar na Galeria.")
                    }
                }
        }
    }

    fun copyToUri(exported: VideoRecording, uri: Uri) {
        viewModelScope.launch {
            recordingsRepository.copyToUri(exported, uri)
                .onSuccess { _messageEvents.tryEmit("Arquivo salvo com sucesso!") }
                .onFailure { _messageEvents.tryEmit(it.message ?: "Erro ao salvar arquivo.") }
        }
    }

    fun createShareIntent(exported: VideoRecording): Intent =
        recordingsRepository.createShareIntent(exported)

    override fun onCleared() {
        videoEditEngine.cancelExport()
        super.onCleared()
    }

    class Factory(
        private val recordingId: String,
        private val recordingsRepository: RecordingsRepository,
        private val videoEditEngine: VideoEditEngine,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            EditorViewModel(recordingId, recordingsRepository, videoEditEngine) as T
    }
}
