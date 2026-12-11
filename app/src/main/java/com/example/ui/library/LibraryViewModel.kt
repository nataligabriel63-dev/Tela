package com.example.ui.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.RecordingsRepository
import com.example.model.VideoRecording
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val recordingsRepository: RecordingsRepository,
) : ViewModel() {

    val recordings: StateFlow<List<VideoRecording>> = recordingsRepository.recordings

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val _safExportRequest = MutableSharedFlow<VideoRecording>(extraBufferCapacity = 2)
    val safExportRequest: SharedFlow<VideoRecording> = _safExportRequest.asSharedFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            recordingsRepository.refreshRecordings()
            _isRefreshing.value = false
        }
    }

    fun rename(recording: VideoRecording, newTitle: String) {
        viewModelScope.launch {
            recordingsRepository.renameRecording(recording, newTitle)
                .onSuccess { _toastEvents.tryEmit("Vídeo renomeado.") }
                .onFailure { _toastEvents.tryEmit(it.message ?: "Erro ao renomear.") }
        }
    }

    fun delete(recording: VideoRecording) {
        viewModelScope.launch {
            if (recordingsRepository.deleteRecording(recording)) {
                _toastEvents.tryEmit("Gravação removida.")
            } else {
                _toastEvents.tryEmit("Não foi possível excluir o arquivo.")
            }
        }
    }

    fun saveToGallery(recording: VideoRecording) {
        viewModelScope.launch {
            recordingsRepository.saveToPublicGallery(recording)
                .onSuccess {
                    _toastEvents.tryEmit("Salvo em Filmes/GameRecorder na Galeria!")
                }
                .onFailure { err ->
                    if (err.message == "USE_SAF_FALLBACK") {
                        _safExportRequest.tryEmit(recording)
                    } else {
                        _toastEvents.tryEmit(err.message ?: "Erro ao salvar na Galeria.")
                    }
                }
        }
    }

    fun copyToUri(recording: VideoRecording, uri: Uri) {
        viewModelScope.launch {
            recordingsRepository.copyToUri(recording, uri)
                .onSuccess { _toastEvents.tryEmit("Vídeo exportado com sucesso!") }
                .onFailure { _toastEvents.tryEmit(it.message ?: "Erro ao exportar arquivo.") }
        }
    }

    fun createShareIntent(recording: VideoRecording): Intent =
        recordingsRepository.createShareIntent(recording)

    suspend fun loadThumbnail(filePath: String) = recordingsRepository.loadThumbnail(filePath)

    class Factory(
        private val recordingsRepository: RecordingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            LibraryViewModel(recordingsRepository) as T
    }
}
