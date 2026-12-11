package com.example.ui.studio

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AudioSourceMode
import com.example.model.BitrateOption
import com.example.model.FrameRateOption
import com.example.model.RecordingStatus
import com.example.model.VideoResolution
import com.example.recorder.RecorderController
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.ElectricCrimson
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceHigh
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanContainer
import com.example.ui.theme.TrimAmber
import com.example.util.FormatUtils
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    onOpenEditor: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recorderState by viewModel.recorderState.collectAsStateWithLifecycle()
    val latestRecording by viewModel.latestRecording.collectAsStateWithLifecycle()
    val hasOverlayPermission by viewModel.hasOverlayPermission.collectAsStateWithLifecycle()
    val hasMicPermission by viewModel.hasMicPermission.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsAndRecordings()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.startRecordingWithConsent(result.resultCode, result.data!!)
        }
    }

    fun launchScreenCapturePrompt() {
        val manager =
            context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.refreshPermissionsAndRecordings()
        launchScreenCapturePrompt()
    }

    fun initiateRecordingFlow() {
        val needed = mutableListOf<String>()
        if (settings.audioMode.requiresMicPermission && !hasMicPermission) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed.toTypedArray())
        } else {
            launchScreenCapturePrompt()
        }
    }

    LaunchedEffect(Unit) {
        RecorderController.requestProjectionEvents.collect {
            initiateRecordingFlow()
        }
    }

    val isRecordingOrPaused = recorderState.status == RecordingStatus.RECORDING ||
        recorderState.status == RecordingStatus.PAUSED ||
        recorderState.status == RecordingStatus.COUNTDOWN

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = StudioSurfaceElevated,
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.SportsEsports,
                                    contentDescription = "Logo Game Recorder",
                                    tint = ElectricCrimson,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Game Recorder",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = "Estúdio de Gravação & Corte",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioTextSecondary,
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (recorderState.isOverlayVisible) TelemetryCyanContainer else StudioSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (recorderState.isOverlayVisible) TelemetryCyan else StudioBorder,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .testTag("toggle_floating_menu_button")
                            .clickable {
                                if (!hasOverlayPermission) {
                                    openOverlaySettings(context)
                                } else {
                                    viewModel.toggleFloatingOverlayNow()
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = "Menu flutuante",
                                tint = if (recorderState.isOverlayVisible) TelemetryCyan else StudioTextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (recorderState.isOverlayVisible) "Flutuante ON" else "Flutuante",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (recorderState.isOverlayVisible) TelemetryCyan else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Error Alert Banner if present
            if (recorderState.errorMessage != null) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = CrimsonContainer,
                        border = BorderStroke(1.dp, ElectricCrimson),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = recorderState.errorMessage ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            FilledTonalButton(onClick = { viewModel.clearError() }) {
                                Text("OK")
                            }
                        }
                    }
                }
            }

            // Telemetry Hero Card
            item {
                TelemetryHeroCard(
                    status = recorderState.status,
                    elapsedMs = recorderState.elapsedMs,
                    countdownRemaining = recorderState.countdownRemaining,
                    resolutionLabel = settings.resolution.label,
                    fpsLabel = settings.frameRate.label,
                    audioLabel = settings.audioMode.title,
                    micLevel = recorderState.micLevel,
                    internalLevel = recorderState.internalLevel,
                    isDrawingMode = recorderState.isDrawingMode,
                    onStartClick = { initiateRecordingFlow() },
                    onPauseClick = { viewModel.pauseRecording() },
                    onResumeClick = { viewModel.resumeRecording() },
                    onStopClick = { viewModel.stopRecording() },
                    onToggleDrawClick = {
                        if (!hasOverlayPermission) {
                            openOverlaySettings(context)
                        } else {
                            viewModel.toggleDrawing()
                        }
                    },
                )
            }

            // Shortcut to latest recording editor
            if (latestRecording != null && !isRecordingOrPaused) {
                val rec = latestRecording!!
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = StudioSurfaceElevated,
                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .testTag("latest_recording_edit_card")
                            .clickable { onOpenEditor(rec.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(TelemetryCyanContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCut,
                                    contentDescription = "Editar última gravação",
                                    tint = TelemetryCyan,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Última captura pronta para corte",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TelemetryCyan,
                                )
                                Text(
                                    text = "${rec.title} • ${FormatUtils.formatDuration(rec.durationMs)} • ${rec.height}p",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StudioTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Editar",
                                style = MaterialTheme.typography.labelLarge,
                                color = TelemetryCyan,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }

            // Audio Source Section (Internal + External)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioSurface),
                    border = BorderStroke(1.dp, StudioBorder),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = TelemetryCyan,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Captação de Áudio",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                            Text(
                                text = settings.audioMode.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = TelemetryCyan,
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))

                        val modes = AudioSourceMode.entries
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            modes.chunked(2).forEach { rowModes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    rowModes.forEach { mode ->
                                        val isApiSupported =
                                            !mode.requiresApi29 || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                                        val selected = settings.audioMode == mode
                                        AudioModeTile(
                                            mode = mode,
                                            selected = selected,
                                            enabled = !isRecordingOrPaused && isApiSupported,
                                            onClick = { viewModel.setAudioMode(mode) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = settings.audioMode == AudioSourceMode.INTERNAL_AND_MIC ||
                                settings.audioMode == AudioSourceMode.INTERNAL ||
                                settings.audioMode == AudioSourceMode.MIC,
                        ) {
                            Column(
                                modifier = Modifier.padding(top = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (settings.audioMode == AudioSourceMode.INTERNAL ||
                                    settings.audioMode == AudioSourceMode.INTERNAL_AND_MIC
                                ) {
                                    GainSliderRow(
                                        label = "Volume Interno (Sistema/Jogos)",
                                        value = settings.internalGain,
                                        enabled = true,
                                        accentColor = TelemetryCyan,
                                        onValueChange = { viewModel.setInternalGain(it) },
                                    )
                                }
                                if (settings.audioMode == AudioSourceMode.MIC ||
                                    settings.audioMode == AudioSourceMode.INTERNAL_AND_MIC
                                ) {
                                    GainSliderRow(
                                        label = "Ganho do Microfone",
                                        value = settings.micGain,
                                        enabled = true,
                                        accentColor = ElectricCrimson,
                                        onValueChange = { viewModel.setMicGain(it) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Video Quality Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioSurface),
                    border = BorderStroke(1.dp, StudioBorder),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                                tint = TrimAmber,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Qualidade de Vídeo",
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }

                        ChipSelectorSection(
                            title = "Resolução",
                            options = VideoResolution.entries.map { it.label to (settings.resolution == it) },
                            enabled = !isRecordingOrPaused,
                            onSelect = { idx -> viewModel.setResolution(VideoResolution.entries[idx]) },
                        )

                        ChipSelectorSection(
                            title = "Taxa de Quadros (FPS)",
                            options = FrameRateOption.entries.map { it.label to (settings.frameRate == it) },
                            enabled = !isRecordingOrPaused,
                            onSelect = { idx -> viewModel.setFrameRate(FrameRateOption.entries[idx]) },
                        )

                        ChipSelectorSection(
                            title = "Bitrate",
                            options = BitrateOption.entries.map { it.label to (settings.bitrate == it) },
                            enabled = !isRecordingOrPaused,
                            onSelect = { idx -> viewModel.setBitrate(BitrateOption.entries[idx]) },
                        )

                        val countdownChoices = listOf(0, 3, 5)
                        ChipSelectorSection(
                            title = "Contagem Regressiva",
                            options = countdownChoices.map { sec ->
                                (if (sec == 0) "Sem espera" else "${sec}s") to (settings.countdownSeconds == sec)
                            },
                            enabled = !isRecordingOrPaused,
                            onSelect = { idx -> viewModel.setCountdownSeconds(countdownChoices[idx]) },
                        )
                    }
                }
            }

            // Floating Menu & Drawing Permission Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioSurface),
                    border = BorderStroke(1.dp, StudioBorder),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Menu Flutuante Transparente",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Botões flutuantes de Iniciar, Pausar, Parar e Desenhar sobre qualquer app.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StudioTextSecondary,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = settings.floatingMenuEnabled && hasOverlayPermission,
                                onCheckedChange = { checked ->
                                    if (checked && !hasOverlayPermission) {
                                        openOverlaySettings(context)
                                    } else {
                                        viewModel.setFloatingMenuEnabled(checked)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = StudioObsidian,
                                    checkedTrackColor = TelemetryCyan,
                                ),
                            )
                        }

                        if (!hasOverlayPermission) {
                            OutlinedButton(
                                onClick = { openOverlaySettings(context) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("grant_overlay_button"),
                                border = BorderStroke(1.dp, TelemetryCyan),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = TelemetryCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Permitir Sobreposição na Tela",
                                    color = TelemetryCyan,
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = TelemetryCyan,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Sobreposição liberada — toque em 'Flutuante' no topo para fixar na tela.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TelemetryCyan,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun TelemetryHeroCard(
    status: RecordingStatus,
    elapsedMs: Long,
    countdownRemaining: Int,
    resolutionLabel: String,
    fpsLabel: String,
    audioLabel: String,
    micLevel: Float,
    internalLevel: Float,
    isDrawingMode: Boolean,
    onStartClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onStopClick: () -> Unit,
    onToggleDrawClick: () -> Unit,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "rec_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )

    val accentColor by animateColorAsState(
        targetValue = when (status) {
            RecordingStatus.RECORDING -> ElectricCrimson
            RecordingStatus.PAUSED, RecordingStatus.COUNTDOWN -> TrimAmber
            RecordingStatus.SAVING -> TelemetryCyan
            RecordingStatus.IDLE -> TelemetryCyan
        },
        label = "hero_accent",
    )

    Card(
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.14f),
                            StudioSurface,
                        ),
                    ),
                )
                .padding(20.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (status == RecordingStatus.RECORDING) {
                                        ElectricCrimson.copy(alpha = pulseAlpha)
                                    } else {
                                        accentColor
                                    },
                                ),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (status) {
                                RecordingStatus.IDLE -> "PRONTO PARA GRAVAR"
                                RecordingStatus.COUNTDOWN -> "INICIANDO EM ${countdownRemaining}S"
                                RecordingStatus.RECORDING -> "GRAVANDO AO VIVO"
                                RecordingStatus.PAUSED -> "GRAVAÇÃO PAUSADA"
                                RecordingStatus.SAVING -> "PROCESSANDO MP4…"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = accentColor,
                        )
                    }

                    Text(
                        text = "$resolutionLabel • $fpsLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary,
                    )
                }

                // Main Timecode Display
                Column {
                    Text(
                        text = when (status) {
                            RecordingStatus.COUNTDOWN -> "00:0$countdownRemaining"
                            else -> FormatUtils.formatDuration(elapsedMs)
                        },
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Áudio: $audioLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioTextSecondary,
                    )
                }

                // Live Audio Telemetry Meters during recording
                AnimatedVisibility(
                    visible = status == RecordingStatus.RECORDING || status == RecordingStatus.PAUSED,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioVuMeterRow(
                            label = "INT",
                            level = internalLevel,
                            color = TelemetryCyan,
                        )
                        AudioVuMeterRow(
                            label = "MIC",
                            level = micLevel,
                            color = ElectricCrimson,
                        )
                    }
                }

                // Primary Action Controls
                if (status == RecordingStatus.IDLE) {
                    Button(
                        onClick = onStartClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("start_recording_button"),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCrimson,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FiberManualRecord,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Iniciar Gravação",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else if (status == RecordingStatus.RECORDING || status == RecordingStatus.PAUSED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (status == RecordingStatus.PAUSED) onResumeClick() else onPauseClick()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("pause_resume_button"),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(
                                imageVector = if (status == RecordingStatus.PAUSED) {
                                    Icons.Rounded.PlayArrow
                                } else {
                                    Icons.Rounded.Pause
                                },
                                contentDescription = null,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (status == RecordingStatus.PAUSED) "Retomar" else "Pausar")
                        }

                        Button(
                            onClick = onStopClick,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("stop_recording_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCrimson,
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(imageVector = Icons.Rounded.Stop, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Parar e Editar")
                        }
                    }

                    OutlinedButton(
                        onClick = onToggleDrawClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("draw_on_screen_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isDrawingMode) TelemetryCyan else StudioBorder,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Brush,
                            contentDescription = null,
                            tint = if (isDrawingMode) TelemetryCyan else StudioTextSecondary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isDrawingMode) "Desenho na Tela Ativo (Toque p/ Sair)" else "Desenhar na Tela",
                            color = if (isDrawingMode) TelemetryCyan else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = accentColor,
                        trackColor = StudioSurfaceHigh,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioVuMeterRow(
    label: String,
    level: Float,
    color: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary,
            modifier = Modifier.width(34.dp),
        )
        LinearProgressIndicator(
            progress = { level.coerceIn(0f, 1f) },
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = color,
            trackColor = StudioSurfaceHigh,
        )
    }
}

@Composable
private fun AudioModeTile(
    mode: AudioSourceMode,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon: ImageVector = when (mode) {
        AudioSourceMode.INTERNAL_AND_MIC -> Icons.Rounded.GraphicEq
        AudioSourceMode.INTERNAL -> Icons.Rounded.PhoneAndroid
        AudioSourceMode.MIC -> Icons.Rounded.Mic
        AudioSourceMode.MUTE -> Icons.Rounded.VolumeOff
    }

    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled) { onClick() },
        shape = MaterialTheme.shapes.medium,
        color = if (selected) TelemetryCyanContainer else StudioSurfaceElevated,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) TelemetryCyan else StudioBorder,
        ),
    ) {
        Column(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = mode.title,
                    tint = when {
                        !enabled -> StudioTextMuted
                        selected -> TelemetryCyan
                        else -> StudioTextSecondary
                    },
                    modifier = Modifier.size(20.dp),
                )
                if (mode.requiresApi29 && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    Text(
                        text = "Android 10+",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextMuted,
                    )
                }
            }
            Text(
                text = mode.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else StudioTextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = mode.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GainSliderRow(
    label: String,
    value: Float,
    enabled: Boolean,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary,
            )
            Text(
                text = "${(value * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0.2f..1.5f,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = StudioSurfaceHigh,
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipSelectorSection(
    title: String,
    options: List<Pair<String, Boolean>>,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = StudioTextSecondary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEachIndexed { index, (label, isSelected) ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) ElectricCrimson.copy(alpha = 0.18f) else StudioSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) ElectricCrimson else StudioBorder,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = enabled) { onSelect(index) },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) ElectricCrimson else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}
