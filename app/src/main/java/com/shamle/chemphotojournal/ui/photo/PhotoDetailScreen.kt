package com.shamle.chemphotojournal.ui.photo

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import com.shamle.chemphotojournal.core.codegen.CodeResult
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.PhotoEdits
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.toMetadata
import com.shamle.chemphotojournal.ui.review.UndoMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.shamle.chemphotojournal.core.model.describe
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.MetaPill
import com.shamle.chemphotojournal.ui.components.SectionHeader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PhotoDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val photos: PhotoRepository,
    compounds: CompoundRepository,
) : ViewModel() {
    val photoId: Long = checkNotNull(savedState.get<Long>("photoId"))
    val details = photos.observeDetails(photoId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val compounds = photos.observeDetails(photoId).filterNotNull().map { it.photo.projectId }.distinctUntilChanged()
        .flatMapLatest { compounds.observeActive(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val messages = MutableSharedFlow<UndoMessage>(extraBufferCapacity = 4)

    fun toggleFavorite() = viewModelScope.launch { details.value?.let { photos.setFavorite(photoId, !it.photo.favorite) } }

    fun saveNote(note: String) = viewModelScope.launch {
        val previous = photos.applyPatch(listOf(photoId), MetadataPatch(note = MetadataPatch.NoteChange.Replace(note)))
        if (previous.isNotEmpty()) messages.emit(UndoMessage("Note saved") { photos.restoreMetadata(previous) })
    }

    fun save(form: PhotoForm) = viewModelScope.launch {
        val d = details.value ?: return@launch
        val patch = PhotoEdits.patch(d.photo.toMetadata(d.values), form.compoundId, form.batch, form.values, form.note, form.codeOverride)
        val previous = photos.applyPatch(listOf(photoId), patch)
        if (previous.isNotEmpty()) messages.emit(UndoMessage("Photo updated") { photos.restoreMetadata(previous) })
    }

    suspend fun preview(compoundId: Long?, batch: String, values: List<FieldValue>): CodeResult {
        val pid = details.value?.photo?.projectId ?: return CodeResult("", emptyList(), emptyList())
        return photos.previewCode(pid, compoundId, batch, values)
    }

    fun delete(then: () -> Unit) = viewModelScope.launch { photos.softDelete(photoId); then() }
    fun runUndo(undo: suspend () -> Unit) = viewModelScope.launch { undo() }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PhotoDetailScreen(
    onBack: () -> Unit,
    onHistory: (Long) -> Unit = {},
    onUpload: (Long) -> Unit = {},
    vm: PhotoDetailViewModel = hiltViewModel(),
) {
    val d by vm.details.collectAsStateWithLifecycle()
    val compounds by vm.compounds.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(d?.photo?.note) { note = d?.photo?.note.orEmpty() }
    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            scope.launch {
                val r = snackbar.showSnackbar(m.text, actionLabel = if (m.undo != null) "Undo" else null, duration = SnackbarDuration.Long)
                if (r == SnackbarResult.ActionPerformed) m.undo?.let(vm::runUndo)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(d?.compound?.displayName?.ifBlank { null } ?: d?.compound?.code ?: "Photo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    d?.let { details ->
                        IconButton(onClick = vm::toggleFavorite) {
                            Icon(if (details.photo.favorite) Icons.Filled.Star else Icons.Outlined.StarOutline, "Best photo",
                                tint = if (details.photo.favorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, "Edit photo details") }
                        IconButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/jpeg"
                                putExtra(Intent.EXTRA_STREAM, Uri.parse(details.photo.mediaStoreUri))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, "Share photo"))
                        }) { Icon(Icons.Outlined.Share, "Share") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Upload to Project Drive") }, leadingIcon = { Icon(Icons.Outlined.CloudUpload, null) },
                                    onClick = { menu = false; onUpload(details.photo.id) },
                                )
                                DropdownMenuItem(
                                    text = { Text("History") }, leadingIcon = { Icon(Icons.Outlined.History, null) },
                                    onClick = { menu = false; onHistory(details.photo.id) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to recycle bin") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = { menu = false; vm.delete(onBack) },
                                )
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        val details = d ?: return@Scaffold
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState())) {
            AsyncImage(
                model = Uri.parse(details.photo.mediaStoreUri), contentDescription = details.photo.localDisplayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 520.dp).padding(horizontal = 12.dp).clip(RoundedCornerShape(20.dp)),
            )
            Column(Modifier.padding(horizontal = 20.dp)) {
                SectionHeader("Record") {
                    TextButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Text("  Edit") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CodeBadge(details.code, large = true)
                    if (details.photo.codeOverride != null) {
                        Text("  manual", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.padding(top = 12.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoRow("Captured", Formats.dateTime(details.photo.capturedAt))
                        HorizontalDivider()
                        InfoRow("Compound", details.compound?.let { c -> listOf(c.displayName, c.code).filter { it.isNotBlank() }.distinct().joinToString(" · ") } ?: "—")
                        HorizontalDivider()
                        InfoRow("File", details.photo.localDisplayName)
                        details.photo.batchNumber?.let { HorizontalDivider(); InfoRow("Batch", it) }
                        if (details.photo.width != null && details.photo.height != null) {
                            HorizontalDivider(); InfoRow("Size", "${details.photo.width} × ${details.photo.height}")
                        }
                    }
                }
                val byId = details.values.associateBy { it.fieldId }
                val pills = details.fields.filter { it.active }.mapNotNull { f -> byId[f.id]?.describe(f)?.takeIf { it.isNotBlank() } }
                SectionHeader("Parameters & tags")
                if (pills.isEmpty()) {
                    Text("None set — tap Edit to add parameters.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { pills.forEach { MetaPill(it) } }
                }
                SectionHeader("Note")
                OutlinedTextField(value = note.orEmpty(), onValueChange = { note = it }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Only this photo changes") })
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                    Button(onClick = { vm.saveNote(note.orEmpty()) }, enabled = note.orEmpty() != details.photo.note.orEmpty()) { Text("Save note") }
                }
            }
        }
    }

    if (editing) d?.let { details ->
        PhotoEditSheet(
            details = details, compounds = compounds, preview = vm::preview,
            onDismiss = { editing = false },
            onSave = { form -> editing = false; vm.save(form) },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.35f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.65f))
    }
}
