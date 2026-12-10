package com.example.ui.library

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.VideoRecording
import com.example.ui.theme.ElectricCrimson
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanContainer
import com.example.util.FormatUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenEditor: (String) -> Unit,
    onGoToStudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingSafRecording by remember { mutableStateOf<VideoRecording?>(null) }
    var renameTarget by remember { mutableStateOf<VideoRecording?>(null) }
    var deleteTarget by remember { mutableStateOf<VideoRecording?>(null) }

    val safCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
    ) { destUri ->
        val rec = pendingSafRecording
        pendingSafRecording = null
        if (destUri != null && rec != null) {
            viewModel.copyToUri(rec, destUri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.safExportRequest.collect { rec ->
            pendingSafRecording = rec
            safCreateLauncher.launch("${rec.title}.mp4")
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = StudioObsidian,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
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
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Gravações",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = "${recordings.size} arquivo(s) MP4",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioTextSecondary,
                        )
                    }
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Atualizar lista",
                            tint = TelemetryCyan,
                        )
                    }
                }

                if (recordings.isEmpty()) {
                    EmptyLibraryState(
                        onGoToStudio = onGoToStudio,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(recordings, key = { it.id }) { recording ->
                            RecordingItemCard(
                                recording = recording,
                                loadThumbnail = { viewModel.loadThumbnail(recording.filePath) },
                                onEdit = { onOpenEditor(recording.id) },
                                onSaveGallery = { viewModel.saveToGallery(recording) },
                                onSaveAs = {
                                    pendingSafRecording = recording
                                    safCreateLauncher.launch("${recording.title}.mp4")
                                },
                                onShare = {
                                    val shareIntent = viewModel.createShareIntent(recording)
                                    context.startActivity(
                                        android.content.Intent.createChooser(
                                            shareIntent,
                                            "Compartilhar vídeo",
                                        ),
                                    )
                                },
                                onRename = { renameTarget = recording },
                                onDelete = { deleteTarget = recording },
                            )
                        }
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = StudioSurfaceElevated,
            title = { Text("Renomear gravação") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Nome do arquivo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.rename(target, text)
                        renameTarget = null
                    },
                ) {
                    Text("Salvar")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancelar")
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = StudioSurfaceElevated,
            title = { Text("Excluir vídeo?") },
            text = {
                Text("Deseja excluir permanentemente '${target.title}.mp4'?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.delete(target)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCrimson),
                ) {
                    Text("Excluir", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancelar")
                }
            },
        )
    }
}

@Composable
private fun RecordingItemCard(
    recording: VideoRecording,
    loadThumbnail: suspend () -> Bitmap?,
    onEdit: () -> Unit,
    onSaveGallery: () -> Unit,
    onSaveAs: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val thumbnail by produceState<Bitmap?>(initialValue = null, key1 = recording.filePath) {
        value = loadThumbnail()
    }
    var menuExpanded by remember { mutableStateOf(false) }

    val dateLabel = remember(recording.createdAtMs) {
        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(recording.createdAtMs))
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() },
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .aspectRatio(9f / 14f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioSurfaceElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbnail != null) {
                        Image(
                            bitmap = thumbnail!!.asImageBitmap(),
                            contentDescription = "Miniatura de ${recording.title}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = StudioTextSecondary,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (recording.isEditedExport) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = TelemetryCyanContainer,
                        ) {
                            Text(
                                text = "EDITADO",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Text(
                        text = recording.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        text = "${FormatUtils.formatDuration(recording.durationMs)} • ${recording.width}×${recording.height}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioTextSecondary,
                    )

                    Text(
                        text = "${FormatUtils.formatFileSize(recording.sizeBytes)} • $dateLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary,
                    )
                }

                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Mais opções",
                            tint = StudioTextSecondary,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Salvar como…") },
                            leadingIcon = { Icon(Icons.Rounded.SaveAlt, null) },
                            onClick = {
                                menuExpanded = false
                                onSaveAs()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Renomear") },
                            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Excluir", color = ElectricCrimson) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = ElectricCrimson)
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_recording_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCut,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cortar / Editar")
                }

                FilledTonalButton(
                    onClick = onSaveGallery,
                    modifier = Modifier.testTag("save_gallery_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Salvar na Galeria",
                        modifier = Modifier.size(18.dp),
                    )
                }

                FilledTonalButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("share_recording_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Compartilhar",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryState(
    onGoToStudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_studio_empty_1796930682069),
            contentDescription = "Estúdio vazio",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(24.dp)),
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Nenhuma gravação ainda",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Capture sua tela com áudio interno e microfone, desenhe ao vivo e faça cortes rápidos antes de exportar.",
            style = MaterialTheme.typography.bodyMedium,
            color = StudioTextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onGoToStudio,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricCrimson),
        ) {
            Text("Ir para o Estúdio", color = Color.White)
        }
    }
}
