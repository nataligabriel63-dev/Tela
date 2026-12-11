package com.example.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.RecordingsRepository
import com.example.model.AudioSourceMode
import com.example.model.RecordingStatus
import com.example.recorder.FloatingOverlayController
import com.example.recorder.RecorderController
import com.example.recorder.ScreenRecorderEngine
import com.example.util.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

class ScreenRecorderService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var recordingsRepository: RecordingsRepository
    private lateinit var overlayController: FloatingOverlayController
    private lateinit var recorderEngine: ScreenRecorderEngine

    private var timerJob: Job? = null
    private var countdownJob: Job? = null
    private var currentOutputFile: File? = null
    private var foregroundStartedWithProjection = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        recordingsRepository = RecordingsRepository(applicationContext)

        overlayController = FloatingOverlayController(
            context = applicationContext,
            onStartOrResumeClick = {
                RecorderController.requestStartFromOverlay(applicationContext)
            },
            onPauseClick = {
                pauseCapture()
            },
            onStopClick = {
                stopCapture(openEditorAfter = true)
            },
            onToggleDrawingClick = {
                toggleDrawing()
            },
            onDismissOverlayClick = {
                hideOverlay()
            },
        )

        recorderEngine = ScreenRecorderEngine(
            context = applicationContext,
            onAudioLevels = { mic, internal ->
                RecorderController.updateState {
                    it.copy(micLevel = mic, internalLevel = internal)
                }
            },
            onUnexpectedStop = { reason ->
                serviceScope.launch {
                    if (reason != null) {
                        RecorderController.updateState { it.copy(errorMessage = reason) }
                    }
                    stopCapture(openEditorAfter = true)
                }
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW_OVERLAY -> showOverlay()
            ACTION_HIDE_OVERLAY -> hideOverlay()
            ACTION_START_RECORDING -> beginRecordingFlow()
            ACTION_PAUSE_RECORDING -> pauseCapture()
            ACTION_RESUME_RECORDING -> resumeCapture()
            ACTION_STOP_RECORDING -> stopCapture(openEditorAfter = true)
            ACTION_TOGGLE_DRAWING -> toggleDrawing()
            ACTION_UPDATE_GAINS -> {
                val internalGain = intent.getFloatExtra(EXTRA_INTERNAL_GAIN, 1.0f)
                val micGain = intent.getFloatExtra(EXTRA_MIC_GAIN, 1.0f)
                recorderEngine.updateGains(internalGain, micGain)
            }
        }
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        if (!overlayController.canDrawOverlays()) {
            RecorderController.updateState {
                it.copy(
                    isOverlayVisible = false,
                    errorMessage = "Ative a permissão 'Sobrepor a outros apps' para usar o menu flutuante.",
                )
            }
            return
        }
        if (RecorderController.state.value.status == RecordingStatus.IDLE) {
            startForegroundCompat(
                includeProjection = false,
                includeMicrophone = false,
                notification = buildNotification(RecorderController.state.value.status, 0L),
            )
        }
        RecorderController.updateState { it.copy(isOverlayVisible = true) }
        overlayController.showMenu(RecorderController.state.value)
    }

    private fun hideOverlay() {
        overlayController.hideAll()
        RecorderController.updateState {
            it.copy(isOverlayVisible = false, isDrawingMode = false)
        }
        if (RecorderController.state.value.status == RecordingStatus.IDLE) {
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun toggleDrawing() {
        val current = RecorderController.state.value
        if (!overlayController.canDrawOverlays()) {
            RecorderController.updateState {
                it.copy(errorMessage = "Permissão de sobreposição necessária para desenhar na tela.")
            }
            return
        }
        val next = !current.isDrawingMode
        RecorderController.updateState { it.copy(isDrawingMode = next, isOverlayVisible = true) }
        overlayController.showMenu(RecorderController.state.value)
        overlayController.setDrawingEnabled(next)
    }

    private fun beginRecordingFlow() {
        val status = RecorderController.state.value.status
        if (status == RecordingStatus.RECORDING ||
            status == RecordingStatus.PAUSED ||
            status == RecordingStatus.COUNTDOWN
        ) {
            return
        }

        val resultCode = RecorderController.pendingProjectionResultCode
        val projectionData = RecorderController.pendingProjectionData
        if (resultCode != Activity.RESULT_OK || projectionData == null) {
            RecorderController.updateState {
                it.copy(
                    status = RecordingStatus.IDLE,
                    errorMessage = "Permissão de captura de tela não recebida.",
                )
            }
            return
        }

        val rawSettings = RecorderController.latestSettings
        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val effectiveSettings = if (rawSettings.audioMode.requiresMicPermission && !hasMicPerm) {
            rawSettings.copy(audioMode = AudioSourceMode.MUTE)
        } else {
            rawSettings
        }
        RecorderController.latestSettings = effectiveSettings
        val needsMic = effectiveSettings.audioMode != AudioSourceMode.MUTE && hasMicPerm

        // Critical: Android 14+ requires startForeground with mediaProjection type BEFORE getMediaProjection()
        startForegroundCompat(
            includeProjection = true,
            includeMicrophone = needsMic,
            notification = buildNotification(RecordingStatus.COUNTDOWN, 0L),
        )

        val settings = effectiveSettings

        if (settings.floatingMenuEnabled && overlayController.canDrawOverlays()) {
            RecorderController.updateState { it.copy(isOverlayVisible = true) }
            overlayController.showMenu(RecorderController.state.value)
        }

        countdownJob?.cancel()
        countdownJob = serviceScope.launch {
            if (settings.countdownSeconds > 0) {
                for (sec in settings.countdownSeconds downTo 1) {
                    RecorderController.updateState {
                        it.copy(
                            status = RecordingStatus.COUNTDOWN,
                            countdownRemaining = sec,
                            activeAudioMode = settings.audioMode,
                        )
                    }
                    overlayController.updateState(RecorderController.state.value)
                    updateNotification()
                    delay(1000L)
                }
            }

            startActualEngine(resultCode, projectionData)
        }
    }

    private fun startActualEngine(resultCode: Int, projectionData: Intent) {
        val settings = RecorderController.latestSettings
        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            projectionManager.getMediaProjection(resultCode, projectionData)
        } catch (e: Exception) {
            RecorderController.updateState {
                it.copy(
                    status = RecordingStatus.IDLE,
                    errorMessage = "Erro ao iniciar captura de tela: ${e.localizedMessage}",
                )
            }
            stopForegroundCompat()
            return
        }

        if (projection == null) {
            RecorderController.updateState {
                it.copy(
                    status = RecordingStatus.IDLE,
                    errorMessage = "Não foi possível obter a sessão de captura.",
                )
            }
            stopForegroundCompat()
            return
        }

        val destFile = recordingsRepository.createNewRecordingFile(isEditExport = false)
        currentOutputFile = destFile

        try {
            recorderEngine.start(
                projection = projection,
                settings = settings,
                destinationFile = destFile,
            )
            RecorderController.updateState {
                it.copy(
                    status = RecordingStatus.RECORDING,
                    countdownRemaining = 0,
                    elapsedMs = 0L,
                    activeAudioMode = settings.audioMode,
                    errorMessage = null,
                )
            }
            overlayController.updateState(RecorderController.state.value)
            startTimerLoop()
            updateNotification()
        } catch (e: Exception) {
            runCatching { recorderEngine.stop() }
            runCatching { destFile.delete() }
            RecorderController.updateState {
                it.copy(
                    status = RecordingStatus.IDLE,
                    errorMessage = "Falha no codificador: ${e.localizedMessage}",
                )
            }
            overlayController.updateState(RecorderController.state.value)
            stopForegroundCompat()
        }
    }

    private fun pauseCapture() {
        if (RecorderController.state.value.status != RecordingStatus.RECORDING) return
        recorderEngine.pause()
        RecorderController.updateState { it.copy(status = RecordingStatus.PAUSED) }
        overlayController.updateState(RecorderController.state.value)
        updateNotification()
    }

    private fun resumeCapture() {
        if (RecorderController.state.value.status != RecordingStatus.PAUSED) return
        recorderEngine.resume()
        RecorderController.updateState { it.copy(status = RecordingStatus.RECORDING) }
        overlayController.updateState(RecorderController.state.value)
        updateNotification()
    }

    private fun stopCapture(openEditorAfter: Boolean) {
        countdownJob?.cancel()
        countdownJob = null
        timerJob?.cancel()
        timerJob = null

        val currentStatus = RecorderController.state.value.status
        if (currentStatus == RecordingStatus.IDLE) {
            return
        }

        RecorderController.updateState {
            it.copy(status = RecordingStatus.SAVING, isDrawingMode = false)
        }
        overlayController.setDrawingEnabled(false)
        overlayController.updateState(RecorderController.state.value)

        serviceScope.launch(Dispatchers.IO) {
            val savedFile = runCatching { recorderEngine.stop() }.getOrNull() ?: currentOutputFile
            RecorderController.pendingProjectionResultCode = null
            RecorderController.pendingProjectionData = null

            val validFile = savedFile?.takeIf { it.exists() && it.length() > 1024L }
            if (validFile != null) {
                recordingsRepository.refreshRecordings()
            }

            serviceScope.launch(Dispatchers.Main.immediate) {
                RecorderController.updateState {
                    it.copy(
                        status = RecordingStatus.IDLE,
                        elapsedMs = 0L,
                        micLevel = 0f,
                        internalLevel = 0f,
                        isDrawingMode = false,
                        lastCompletedRecordingId = validFile?.name,
                        lastCompletedFilePath = validFile?.absolutePath,
                    )
                }

                if (overlayController.isMenuAttached()) {
                    overlayController.updateState(RecorderController.state.value)
                    startForegroundCompat(
                        includeProjection = false,
                        includeMicrophone = false,
                        notification = buildNotification(RecordingStatus.IDLE, 0L),
                    )
                } else {
                    stopForegroundCompat()
                    stopSelf()
                }

                if (openEditorAfter && validFile != null) {
                    RecorderController.emitOpenEditor(validFile.name)
                    val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(EXTRA_OPEN_EDITOR_ID, validFile.name)
                    }
                    if (launchIntent != null) {
                        startActivity(launchIntent)
                    }
                }
            }
        }
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            var tick = 0
            while (isActive) {
                delay(250L)
                val cur = RecorderController.state.value
                if (cur.status == RecordingStatus.RECORDING) {
                    val nextMs = cur.elapsedMs + 250L
                    RecorderController.updateState { it.copy(elapsedMs = nextMs) }
                    overlayController.updateState(RecorderController.state.value)
                    tick++
                    if (tick % 4 == 0) {
                        updateNotification()
                    }
                } else if (cur.status == RecordingStatus.IDLE) {
                    break
                }
            }
        }
    }

    private fun startForegroundCompat(
        includeProjection: Boolean,
        includeMicrophone: Boolean,
        notification: Notification,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolvedType = if (includeProjection) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                if (includeMicrophone && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                type
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }

            if (!foregroundStartedWithProjection || includeProjection) {
                runCatching {
                    startForeground(NOTIFICATION_ID, notification, resolvedType)
                    foregroundStartedWithProjection = includeProjection
                }.onFailure {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                updateNotification()
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        foregroundStartedWithProjection = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun updateNotification() {
        val state = RecorderController.state.value
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(state.status, state.elapsedMs))
    }

    private fun buildNotification(status: RecordingStatus, elapsedMs: Long): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = when (status) {
            RecordingStatus.RECORDING -> getString(R.string.notification_title_recording)
            RecordingStatus.PAUSED -> getString(R.string.notification_title_paused)
            else -> getString(R.string.notification_title_ready)
        }

        val text = when (status) {
            RecordingStatus.RECORDING, RecordingStatus.PAUSED ->
                "Tempo: ${FormatUtils.formatDuration(elapsedMs)} • ${RecorderController.latestSettings.audioMode.title}"
            RecordingStatus.COUNTDOWN -> "Iniciando em instantes…"
            RecordingStatus.SAVING -> "Finalizando arquivo MP4…"
            RecordingStatus.IDLE -> "Toque para abrir o Game Recorder ou iniciar pelo menu flutuante"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_overlay_draw)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (status == RecordingStatus.RECORDING) {
            builder.addAction(
                R.drawable.ic_overlay_pause,
                getString(R.string.action_pause_recording),
                serviceActionPendingIntent(ACTION_PAUSE_RECORDING, 1),
            )
            builder.addAction(
                R.drawable.ic_overlay_stop,
                "Parar",
                serviceActionPendingIntent(ACTION_STOP_RECORDING, 2),
            )
        } else if (status == RecordingStatus.PAUSED) {
            builder.addAction(
                R.drawable.ic_overlay_play,
                getString(R.string.action_resume_recording),
                serviceActionPendingIntent(ACTION_RESUME_RECORDING, 3),
            )
            builder.addAction(
                R.drawable.ic_overlay_stop,
                "Parar",
                serviceActionPendingIntent(ACTION_STOP_RECORDING, 2),
            )
        } else {
            builder.addAction(
                R.drawable.ic_overlay_close,
                "Fechar Menu",
                serviceActionPendingIntent(ACTION_HIDE_OVERLAY, 4),
            )
        }

        return builder.build()
    }

    private fun serviceActionPendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, ScreenRecorderService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        timerJob?.cancel()
        countdownJob?.cancel()
        overlayController.hideAll()
        recorderEngine.destroy()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "telacast_recording_channel"
        const val NOTIFICATION_ID = 4001

        const val ACTION_SHOW_OVERLAY = "com.example.action.SHOW_OVERLAY"
        const val ACTION_HIDE_OVERLAY = "com.example.action.HIDE_OVERLAY"
        const val ACTION_START_RECORDING = "com.example.action.START_RECORDING"
        const val ACTION_PAUSE_RECORDING = "com.example.action.PAUSE_RECORDING"
        const val ACTION_RESUME_RECORDING = "com.example.action.RESUME_RECORDING"
        const val ACTION_STOP_RECORDING = "com.example.action.STOP_RECORDING"
        const val ACTION_TOGGLE_DRAWING = "com.example.action.TOGGLE_DRAWING"
        const val ACTION_UPDATE_GAINS = "com.example.action.UPDATE_GAINS"

        const val EXTRA_INTERNAL_GAIN = "extra_internal_gain"
        const val EXTRA_MIC_GAIN = "extra_mic_gain"
        const val EXTRA_OPEN_EDITOR_ID = "extra_open_editor_id"
    }
}
