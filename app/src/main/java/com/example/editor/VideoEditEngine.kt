package com.example.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.RecordingsRepository
import com.example.model.EditConfig
import com.example.model.ExportProgressState
import com.example.model.ExportResolution
import com.example.model.VideoRecording
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(UnstableApi::class)
class VideoEditEngine(
    private val context: Context,
    private val recordingsRepository: RecordingsRepository,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTransformer: Transformer? = null
    private var progressRunnable: Runnable? = null

    private val _exportState = MutableStateFlow<ExportProgressState>(ExportProgressState.Idle)
    val exportState: StateFlow<ExportProgressState> = _exportState.asStateFlow()

    suspend fun extractFilmstripThumbnails(
        filePath: String,
        durationMs: Long,
        count: Int = 8,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        if (durationMs <= 0L || count <= 0) return@withContext emptyList()
        val retriever = MediaMetadataRetriever()
        val bitmaps = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(filePath)
            val stepUs = (durationMs * 1000L) / count.coerceAtLeast(1)
            for (i in 0 until count) {
                val timeUs = (i * stepUs + stepUs / 2L).coerceAtLeast(0L)
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    val scaled = Bitmap.createScaledBitmap(frame, 120, 160, true)
                    if (scaled !== frame) frame.recycle()
                    bitmaps.add(scaled)
                }
            }
        } catch (_: Exception) {
            // Best-effort thumbnail strip
        } finally {
            runCatching { retriever.release() }
        }
        bitmaps
    }

    fun startExport(
        sourceRecording: VideoRecording,
        config: EditConfig,
    ) {
        cancelExport()

        val sourceFile = File(sourceRecording.filePath)
        if (!sourceFile.exists()) {
            _exportState.value = ExportProgressState.Error("Arquivo original não encontrado.")
            return
        }

        val outputFile = recordingsRepository.createNewRecordingFile(isEditExport = true)
        _exportState.value = ExportProgressState.Exporting(0)

        mainHandler.post {
            try {
                val mediaItemBuilder = MediaItem.Builder()
                    .setUri(Uri.fromFile(sourceFile))

                val safeStart = config.trimStartMs.coerceAtLeast(0L)
                val safeEnd = config.trimEndMs.coerceAtLeast(safeStart + 500L)
                val hasTrim = safeStart > 0L || (sourceRecording.durationMs > 0L && safeEnd < sourceRecording.durationMs - 100L)
                if (hasTrim) {
                    mediaItemBuilder.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(safeStart)
                            .setEndPositionMs(safeEnd)
                            .build(),
                    )
                }

                val videoEffects = mutableListOf<Effect>()
                if (config.rotationDegrees != 0) {
                    videoEffects.add(
                        ScaleAndRotateTransformation.Builder()
                            .setRotationDegrees(config.rotationDegrees.toFloat())
                            .build(),
                    )
                }
                if (config.exportResolution != ExportResolution.ORIGINAL) {
                    videoEffects.add(
                        Presentation.createForHeight(config.exportResolution.targetHeightPx),
                    )
                }

                val editedItem = EditedMediaItem.Builder(mediaItemBuilder.build())
                    .setRemoveAudio(config.muteAudio)
                    .setEffects(Effects(emptyList(), videoEffects))
                    .build()

                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) {
                        stopProgressPolling()
                        activeTransformer = null
                        val exported = recordingsRepository.extractMetadata(outputFile)
                        _exportState.value = ExportProgressState.Success(exported)
                        CoroutineScope(Dispatchers.IO).launch {
                            recordingsRepository.refreshRecordings()
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        result: ExportResult,
                        exception: ExportException,
                    ) {
                        stopProgressPolling()
                        activeTransformer = null
                        runCatching { outputFile.delete() }
                        _exportState.value = ExportProgressState.Error(
                            exception.localizedMessage ?: "Erro ao exportar o vídeo.",
                        )
                    }
                }

                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(
                        if (config.useHevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264,
                    )
                    .addListener(listener)
                    .build()

                activeTransformer = transformer
                transformer.start(editedItem, outputFile.absolutePath)
                startProgressPolling(transformer)
            } catch (e: Exception) {
                stopProgressPolling()
                runCatching { outputFile.delete() }
                _exportState.value = ExportProgressState.Error(
                    e.localizedMessage ?: "Falha ao iniciar exportação.",
                )
            }
        }
    }

    fun cancelExport() {
        stopProgressPolling()
        mainHandler.post {
            runCatching { activeTransformer?.cancel() }
            activeTransformer = null
        }
        if (_exportState.value is ExportProgressState.Exporting) {
            _exportState.value = ExportProgressState.Idle
        }
    }

    fun resetState() {
        _exportState.value = ExportProgressState.Idle
    }

    private fun startProgressPolling(transformer: Transformer) {
        stopProgressPolling()
        val holder = ProgressHolder()
        val runnable = object : Runnable {
            override fun run() {
                if (activeTransformer !== transformer) return
                val state = transformer.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    _exportState.value = ExportProgressState.Exporting(holder.progress.coerceIn(0, 99))
                }
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    mainHandler.postDelayed(this, 150L)
                }
            }
        }
        progressRunnable = runnable
        mainHandler.postDelayed(runnable, 150L)
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }
}
