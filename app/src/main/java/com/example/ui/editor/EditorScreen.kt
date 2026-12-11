package com.example.ui.editor

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.model.ExportProgressState
import com.example.model.ExportResolution
import com.example.model.VideoRecording
import com.example.ui.theme.ElectricCrimson
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSuccess
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceHigh
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanContainer
import com.example.ui.theme.TrimAmber
import com.example.ui.theme.TrimAmberContainer
import com.example.util.FormatUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onBack: () -> Unit,
    onGoToLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val thumbnails by viewModel.thumbnails.collectAsStateWithLifecycle()
    val editConfig by viewModel.editConfig.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()

    var pendingSafExport by remember { mutableStateOf<VideoRecording?>(null) }

    val safExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
    ) { uri ->
        val target = pendingSafExport
        pendingSafExport = null
        if (uri != null && target != null) {
            viewModel.copyToUri(target, uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messageEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.safFallbackExport.collect { rec ->
            pendingSafExport = rec
            safExportLauncher.launch("${rec.title}.mp4")
        }
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(recording?.filePath) {
        val path = recording?.filePath ?: return@LaunchedEffect
        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        exoPlayer.prepare()
    }

    LaunchedEffect(editConfig.muteAudio) {
        exoPlayer.volume = if (editConfig.muteAudio) 0f else 1f
    }

    LaunchedEffect(exoPlayer, editConfig.trimStartMs, editConfig.trimEndMs) {
        while (isActive) {
            val pos = exoPlayer.currentPosition
            currentPositionMs = pos
            if (exoPlayer.isPlaying && editConfig.trimEndMs > editConfig.trimStartMs) {
                if (pos >= editConfig.trimEndMs || pos < editConfig.trimStartMs - 150L) {
                    exoPlayer.seekTo(editConfig.trimStartMs)
                }
            }
            delay(80L)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = StudioObsidian,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioObsidian,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("editor_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Voltar",
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Editor Rápido",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        recording?.let { rec ->
                            Text(
                                text = "${rec.width}×${rec.height} • ${FormatUtils.formatDuration(rec.durationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioTextSecondary,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val rec = recording
        if (rec == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = TelemetryCyan)
            }
            return@Scaffold
        }

        val totalDuration = rec.durationMs.coerceAtLeast(500L)
        val trimmedDuration = (editConfig.trimEndMs - editConfig.trimStartMs).coerceAtLeast(0L)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Video Preview Frame
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = Color.Black,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    player = exoPlayer
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    rotationZ = editConfig.rotationDegrees.toFloat()
                                },
                        )

                        // Overlay Play/Pause Tap Target
                        Surface(
                            shape = CircleShape,
                            color = StudioObsidian.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .testTag("editor_play_pause_button")
                                .clickable {
                                    if (exoPlayer.isPlaying) {
                                        exoPlayer.pause()
                                    } else {
                                        if (exoPlayer.currentPosition < editConfig.trimStartMs ||
                                            exoPlayer.currentPosition >= editConfig.trimEndMs
                                        ) {
                                            exoPlayer.seekTo(editConfig.trimStartMs)
                                        }
                                        exoPlayer.play()
                                    }
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pausar prévia" else "Reproduzir prévia",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                        }

                        // Current timecode pill
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = StudioObsidian.copy(alpha = 0.78f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = FormatUtils.formatDuration(currentPositionMs, includeTenths = true),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Trim Timeline Card
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = StudioSurface),
                    border = BorderStroke(1.dp, StudioBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCut,
                                    contentDescription = null,
                                    tint = TrimAmber,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Cortar Início e Fim",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = TrimAmberContainer,
                            ) {
                                Text(
                                    text = "Final: ${FormatUtils.formatDuration(trimmedDuration, includeTenths = true)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TrimAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }

                        FilmstripTrimTimeline(
                            thumbnails = thumbnails,
                            totalDurationMs = totalDuration,
                            trimStartMs = editConfig.trimStartMs,
                            trimEndMs = editConfig.trimEndMs,
                            currentPositionMs = currentPositionMs,
                            onTrimStartChanged = { newStart ->
                                viewModel.updateTrimRange(newStart, editConfig.trimEndMs)
                                exoPlayer.seekTo(newStart)
                            },
                            onTrimEndChanged = { newEnd ->
                                viewModel.updateTrimRange(editConfig.trimStartMs, newEnd)
                                exoPlayer.seekTo((newEnd - 400L).coerceAtLeast(editConfig.trimStartMs))
                            },
                            onSeek = { targetMs ->
                                exoPlayer.seekTo(targetMs)
                            },
                        )

                        // Fine Nudge Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(horizontalAlignment = Alignment.Start) {
                                Text(
                                    text = "Início: ${FormatUtils.formatDuration(editConfig.trimStartMs, includeTenths = true)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TrimAmber,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    NudgeChip("-0.5s") {
                                        val s = (editConfig.trimStartMs - 500L).coerceAtLeast(0L)
                                        viewModel.updateTrimRange(s, editConfig.trimEndMs)
                                        exoPlayer.seekTo(s)
                                    }
                                    NudgeChip("+0.5s") {
                                        val s = editConfig.trimStartMs + 500L
                                        viewModel.updateTrimRange(s, editConfig.trimEndMs)
                                        exoPlayer.seekTo(s)
                                    }
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Fim: ${FormatUtils.formatDuration(editConfig.trimEndMs, includeTenths = true)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TrimAmber,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    NudgeChip("-0.5s") {
                                        val e = editConfig.trimEndMs - 500L
                                        viewModel.updateTrimRange(editConfig.trimStartMs, e)
                                        exoPlayer.seekTo((e - 500L).coerceAtLeast(editConfig.trimStartMs))
                                    }
                                    NudgeChip("+0.5s") {
                                        val e = (editConfig.trimEndMs + 500L).coerceAtMost(totalDuration)
                                        viewModel.updateTrimRange(editConfig.trimStartMs, e)
                                        exoPlayer.seekTo((e - 500L).coerceAtLeast(editConfig.trimStartMs))
                                    }
                                }
                            }
                        }
                    }
                }

                // Resolution & Export Options Card
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = StudioSurface),
                    border = BorderStroke(1.dp, StudioBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "Resolução e Ajustes de Exportação",
                            style = MaterialTheme.typography.titleMedium,
                        )

                        ResolutionOptionsRow(
                            selected = editConfig.exportResolution,
                            onSelect = { viewModel.setExportResolution(it) },
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.setMuteAudio(!editConfig.muteAudio) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (editConfig.muteAudio) ElectricCrimson else StudioBorder,
                                ),
                            ) {
                                Icon(
                                    imageVector = if (editConfig.muteAudio) {
                                        Icons.AutoMirrored.Rounded.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Rounded.VolumeUp
                                    },
                                    contentDescription = null,
                                    tint = if (editConfig.muteAudio) ElectricCrimson else TelemetryCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (editConfig.muteAudio) "Sem Áudio" else "Com Áudio",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            OutlinedButton(
                                onClick = { viewModel.rotate90() },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (editConfig.rotationDegrees != 0) TelemetryCyan else StudioBorder,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RotateRight,
                                    contentDescription = null,
                                    tint = TelemetryCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Girar (${editConfig.rotationDegrees}°)")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CodecChip(
                                title = "H.264 (Compatível)",
                                selected = !editConfig.useHevc,
                                onClick = { viewModel.setUseHevc(false) },
                                modifier = Modifier.weight(1f),
                            )
                            CodecChip(
                                title = "H.265 (Compacto)",
                                selected = editConfig.useHevc,
                                onClick = { viewModel.setUseHevc(true) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Export CTA
                Button(
                    onClick = {
                        exoPlayer.pause()
                        viewModel.startExport()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("export_video_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCrimson,
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(imageVector = Icons.Rounded.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Exportar Vídeo (${editConfig.exportResolution.label})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // Export Progress & Completion Dialogs
    when (val state = exportState) {
        is ExportProgressState.Exporting -> {
            AlertDialog(
                onDismissRequest = {},
                containerColor = StudioSurfaceElevated,
                title = { Text("Exportando Vídeo…") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Aplicando corte e resolução (${editConfig.exportResolution.label})…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioTextSecondary,
                        )
                        LinearProgressIndicator(
                            progress = { state.progressPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = TelemetryCyan,
                            trackColor = StudioSurfaceHigh,
                        )
                        Text(
                            text = "${state.progressPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = TelemetryCyan,
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { viewModel.cancelExport() }) {
                        Text("Cancelar", color = ElectricCrimson)
                    }
                },
            )
        }

        is ExportProgressState.Success -> {
            val exported = state.exportedRecording
            AlertDialog(
                onDismissRequest = { viewModel.resetExportState() },
                containerColor = StudioSurfaceElevated,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = StudioSuccess,
                        modifier = Modifier.size(36.dp),
                    )
                },
                title = { Text("Vídeo Exportado!") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${exported.title}.mp4",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "${exported.width}×${exported.height} • ${FormatUtils.formatDuration(exported.durationMs)} • ${FormatUtils.formatFileSize(exported.sizeBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = TelemetryCyan,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        FilledTonalButton(
                            onClick = { viewModel.saveExportedToGallery(exported) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Salvar na Galeria")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingSafExport = exported
                                safExportLauncher.launch("${exported.title}.mp4")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.SaveAlt, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Salvar Arquivo Como…")
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = viewModel.createShareIntent(exported)
                                context.startActivity(Intent.createChooser(intent, "Compartilhar vídeo"))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Compartilhar")
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.resetExportState()
                            onGoToLibrary()
                        },
                    ) {
                        Text("Ver na Biblioteca")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.resetExportState() }) {
                        Text("Continuar Editando")
                    }
                },
            )
        }

        is ExportProgressState.Error -> {
            AlertDialog(
                onDismissRequest = { viewModel.resetExportState() },
                containerColor = StudioSurfaceElevated,
                title = { Text("Falha na Exportação") },
                text = { Text(state.message) },
                confirmButton = {
                    Button(onClick = { viewModel.resetExportState() }) {
                        Text("OK")
                    }
                },
            )
        }

        ExportProgressState.Idle -> Unit
    }
}

@Composable
private fun FilmstripTrimTimeline(
    thumbnails: List<Bitmap>,
    totalDurationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    currentPositionMs: Long,
    onTrimStartChanged: (Long) -> Unit,
    onTrimEndChanged: (Long) -> Unit,
    onSeek: (Long) -> Unit,
) {
    val density = LocalDensity.current
    val handleWidthDp = 20.dp
    val handleWidthPx = with(density) { handleWidthDp.toPx() }

    val latestStart by rememberUpdatedState(trimStartMs)
    val latestEnd by rememberUpdatedState(trimEndMs)
    val latestTotal by rememberUpdatedState(totalDurationMs)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp),
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(100f)
        val trackWidthPx = (totalWidthPx - handleWidthPx * 2f).coerceAtLeast(40f)

        val startFraction = (trimStartMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        val endFraction = (trimEndMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        val playFraction = (currentPositionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)

        val leftHandleX = (startFraction * trackWidthPx)
        val rightHandleX = (endFraction * trackWidthPx) + handleWidthPx

        // Filmstrip frames
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = handleWidthDp)
                .clip(RoundedCornerShape(10.dp))
                .background(StudioSurfaceElevated)
                .pointerInput(totalDurationMs) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val rel = ((change.position.x) / trackWidthPx).coerceIn(0f, 1f)
                        val targetMs = (rel * latestTotal).roundToLong()
                        onSeek(targetMs.coerceIn(latestStart, latestEnd))
                    }
                },
        ) {
            if (thumbnails.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Linha do tempo",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary,
                    )
                }
            } else {
                thumbnails.forEach { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        // Left dimmed region
        if (leftHandleX > 0f) {
            Box(
                modifier = Modifier
                    .padding(start = handleWidthDp)
                    .width(with(density) { leftHandleX.toDp() })
                    .fillMaxHeight()
                    .background(Color.Black.copy(alpha = 0.65f)),
            )
        }

        // Right dimmed region
        val rightScrimWidthPx = (trackWidthPx - (endFraction * trackWidthPx)).coerceAtLeast(0f)
        if (rightScrimWidthPx > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = handleWidthDp)
                    .width(with(density) { rightScrimWidthPx.toDp() })
                    .fillMaxHeight()
                    .background(Color.Black.copy(alpha = 0.65f)),
            )
        }

        // Playhead indicator
        val playheadOffsetPx = handleWidthPx + (playFraction * trackWidthPx)
        Box(
            modifier = Modifier
                .offset { IntOffset(playheadOffsetPx.roundToInt(), 0) }
                .width(2.dp)
                .fillMaxHeight()
                .background(Color.White),
        )

        // Start Handle
        Surface(
            color = TrimAmber,
            shape = RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp),
            modifier = Modifier
                .offset { IntOffset(leftHandleX.roundToInt(), 0) }
                .width(handleWidthDp)
                .fillMaxHeight()
                .testTag("trim_start_handle")
                .pointerInput(trackWidthPx) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val deltaMs = ((dragAmount / trackWidthPx) * latestTotal).roundToLong()
                        val minSpan = 500L.coerceAtMost(latestTotal)
                        val nextStart = (latestStart + deltaMs)
                            .coerceIn(0L, (latestEnd - minSpan).coerceAtLeast(0L))
                        onTrimStartChanged(nextStart)
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(24.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(StudioObsidian),
                )
            }
        }

        // End Handle
        Surface(
            color = TrimAmber,
            shape = RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp),
            modifier = Modifier
                .offset { IntOffset(rightHandleX.roundToInt(), 0) }
                .width(handleWidthDp)
                .fillMaxHeight()
                .testTag("trim_end_handle")
                .pointerInput(trackWidthPx) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val deltaMs = ((dragAmount / trackWidthPx) * latestTotal).roundToLong()
                        val minSpan = 500L.coerceAtMost(latestTotal)
                        val nextEnd = (latestEnd + deltaMs)
                            .coerceIn((latestStart + minSpan).coerceAtMost(latestTotal), latestTotal)
                        onTrimEndChanged(nextEnd)
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(24.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(StudioObsidian),
                )
            }
        }
    }
}

@Composable
private fun NudgeChip(
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResolutionOptionsRow(
    selected: ExportResolution,
    onSelect: (ExportResolution) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Resolução",
            style = MaterialTheme.typography.bodyMedium,
            color = StudioTextSecondary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExportResolution.entries.forEach { res ->
                val isSelected = res == selected
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) TelemetryCyanContainer else StudioSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) TelemetryCyan else StudioBorder,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(res) },
                ) {
                    Text(
                        text = res.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) TelemetryCyan else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CodecChip(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) TelemetryCyanContainer else StudioSurfaceElevated,
        border = BorderStroke(1.dp, if (selected) TelemetryCyan else StudioBorder),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) TelemetryCyan else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}
