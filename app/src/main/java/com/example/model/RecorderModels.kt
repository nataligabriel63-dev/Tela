package com.example.model

enum class AudioSourceMode(
    val title: String,
    val subtitle: String,
    val requiresMicPermission: Boolean,
    val requiresApi29: Boolean,
) {
    INTERNAL_AND_MIC(
        title = "Interno + Mic",
        subtitle = "Captura jogos/apps e sua voz juntos",
        requiresMicPermission = true,
        requiresApi29 = true,
    ),
    INTERNAL(
        title = "Áudio Interno",
        subtitle = "Somente áudio do sistema e apps",
        requiresMicPermission = true,
        requiresApi29 = true,
    ),
    MIC(
        title = "Microfone",
        subtitle = "Narração externa pelo microfone",
        requiresMicPermission = true,
        requiresApi29 = false,
    ),
    MUTE(
        title = "Sem Áudio",
        subtitle = "Apenas captura de vídeo da tela",
        requiresMicPermission = false,
        requiresApi29 = false,
    ),
}

enum class VideoResolution(
    val label: String,
    val shortEdgePx: Int,
) {
    NATIVE("Nativa", 0),
    FHD_1080("1080p", 1080),
    HD_720("720p", 720),
    SD_480("480p", 480),
}

enum class FrameRateOption(
    val label: String,
    val fps: Int,
) {
    FPS_24("24 fps", 24),
    FPS_30("30 fps", 30),
    FPS_60("60 fps", 60),
}

enum class BitrateOption(
    val label: String,
    val bps: Int,
) {
    LOW_3M("3 Mbps", 3_000_000),
    MEDIUM_6M("6 Mbps", 6_000_000),
    HIGH_10M("10 Mbps", 10_000_000),
    ULTRA_16M("16 Mbps", 16_000_000),
}

data class RecordingSettings(
    val audioMode: AudioSourceMode = AudioSourceMode.INTERNAL_AND_MIC,
    val resolution: VideoResolution = VideoResolution.FHD_1080,
    val frameRate: FrameRateOption = FrameRateOption.FPS_60,
    val bitrate: BitrateOption = BitrateOption.HIGH_10M,
    val internalGain: Float = 1.0f,
    val micGain: Float = 1.0f,
    val countdownSeconds: Int = 3,
    val floatingMenuEnabled: Boolean = true,
)

enum class RecordingStatus {
    IDLE,
    COUNTDOWN,
    RECORDING,
    PAUSED,
    SAVING,
}

data class RecorderState(
    val status: RecordingStatus = RecordingStatus.IDLE,
    val countdownRemaining: Int = 0,
    val elapsedMs: Long = 0L,
    val activeAudioMode: AudioSourceMode = AudioSourceMode.INTERNAL_AND_MIC,
    val isOverlayVisible: Boolean = false,
    val isDrawingMode: Boolean = false,
    val micLevel: Float = 0f,
    val internalLevel: Float = 0f,
    val lastCompletedRecordingId: String? = null,
    val lastCompletedFilePath: String? = null,
    val errorMessage: String? = null,
)

data class VideoRecording(
    val id: String,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val createdAtMs: Long,
    val isEditedExport: Boolean = false,
)

enum class ExportResolution(
    val label: String,
    val targetHeightPx: Int,
) {
    ORIGINAL("Original", 0),
    FHD_1080("1080p", 1080),
    HD_720("720p", 720),
    SD_480("480p", 480),
}

data class EditConfig(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val exportResolution: ExportResolution = ExportResolution.ORIGINAL,
    val muteAudio: Boolean = false,
    val rotationDegrees: Int = 0,
    val useHevc: Boolean = false,
)

sealed interface ExportProgressState {
    data object Idle : ExportProgressState
    data class Exporting(val progressPercent: Int) : ExportProgressState
    data class Success(val exportedRecording: VideoRecording) : ExportProgressState
    data class Error(val message: String) : ExportProgressState
}
