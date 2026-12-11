package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.model.VideoRecording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecordingsRepository(private val context: Context) {

    private val _recordings = MutableStateFlow<List<VideoRecording>>(emptyList())
    val recordings: StateFlow<List<VideoRecording>> = _recordings.asStateFlow()

    fun getRecordingsDirectory(): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let {
            File(it, "GameRecorder")
        } ?: File(context.filesDir, "recordings")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun createNewRecordingFile(isEditExport: Boolean = false): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val prefix = if (isEditExport) "GameRecorder_Edit" else "GameRecorder"
        var candidate = File(getRecordingsDirectory(), "${prefix}_$stamp.mp4")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(getRecordingsDirectory(), "${prefix}_${stamp}_$suffix.mp4")
            suffix++
        }
        return candidate
    }

    suspend fun refreshRecordings(): List<VideoRecording> = withContext(Dispatchers.IO) {
        val dir = getRecordingsDirectory()
        val files = dir.listFiles { file ->
            file.isFile && file.extension.equals("mp4", ignoreCase = true) && file.length() > 0L
        }?.sortedByDescending { it.lastModified() }.orEmpty()

        val list = files.map { file -> extractMetadata(file) }
        _recordings.value = list
        list
    }

    suspend fun getRecordingById(id: String): VideoRecording? = withContext(Dispatchers.IO) {
        val current = _recordings.value.firstOrNull { it.id == id }
        if (current != null && File(current.filePath).exists()) {
            return@withContext current
        }
        refreshRecordings().firstOrNull { it.id == id }
    }

    fun extractMetadata(file: File): VideoRecording {
        var durationMs = 0L
        var width = 0
        var height = 0
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
        } catch (_: Exception) {
            // Fallback to file defaults if metadata retriever fails on a partial clip
        } finally {
            runCatching { retriever.release() }
        }

        val nameNoExt = file.nameWithoutExtension
        val isEdited = nameNoExt.contains("_Edit_", ignoreCase = true)
        return VideoRecording(
            id = file.name,
            title = nameNoExt,
            filePath = file.absolutePath,
            durationMs = durationMs,
            sizeBytes = file.length(),
            width = width,
            height = height,
            createdAtMs = file.lastModified(),
            isEditedExport = isEdited,
        )
    }

    suspend fun loadThumbnail(filePath: String, timeUs: Long = 500_000L): Bitmap? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(filePath)
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    suspend fun renameRecording(recording: VideoRecording, newTitle: String): Result<VideoRecording> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sanitized = newTitle.trim()
                    .replace(Regex("[^a-zA-Z0-9_\\- ]"), "_")
                    .ifBlank { "TelaCast_${System.currentTimeMillis()}" }
                val source = File(recording.filePath)
                val dest = File(source.parentFile, "$sanitized.mp4")
                if (dest.absolutePath != source.absolutePath) {
                    if (dest.exists()) {
                        error("Já existe um vídeo com esse nome.")
                    }
                    if (!source.renameTo(dest)) {
                        error("Não foi possível renomear o arquivo.")
                    }
                }
                refreshRecordings()
                extractMetadata(dest)
            }
        }

    suspend fun deleteRecording(recording: VideoRecording): Boolean = withContext(Dispatchers.IO) {
        val deleted = runCatching { File(recording.filePath).delete() }.getOrDefault(false)
        refreshRecordings()
        deleted
    }

    suspend fun saveToPublicGallery(recording: VideoRecording): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceFile = File(recording.filePath)
            if (!sourceFile.exists()) error("Arquivo não encontrado.")

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                error("USE_SAF_FALLBACK")
            }

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${recording.title}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/GameRecorder",
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Falha ao criar entrada na Galeria.")

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: error("Não foi possível gravar o vídeo na Galeria.")

                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                itemUri
            } catch (e: Exception) {
                resolver.delete(itemUri, null, null)
                throw e
            }
        }
    }

    suspend fun copyToUri(recording: VideoRecording, destinationUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sourceFile = File(recording.filePath)
                if (!sourceFile.exists()) error("Arquivo não encontrado.")
                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: error("Não foi possível gravar no destino selecionado.")
                Unit
            }
        }

    fun createShareIntent(recording: VideoRecording): Intent {
        val file = File(recording.filePath)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, recording.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
