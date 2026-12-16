package com.shamle.chemphotojournal.ui.review

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.model.describe
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.db.SessionSummary
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.SessionDetails
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.ui.capture.EditSessionSheet
import com.shamle.chemphotojournal.ui.capture.TimeChip
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.MetaPill
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import com.shamle.chemphotojournal.ui.home.SessionRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A snackbar message, optionally with an Undo action. */
data class UndoMessage(val text: String, val undo: (suspend () -> Unit)? = null)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SessionReviewViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val sessions: SessionRepository,
    private val photos: PhotoRepository,
    compounds: CompoundRepository,
) : ViewModel() {
    val sessionId: Long = checkNotNull(savedState.get<Long>("sessionId"))

    val details = sessions.observe(sessionId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val photoList = photos.observeForSession(sessionId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<PhotoEntity>())
    private val projectId = sessions.observe(sessionId).filterNotNull().map { it.session.projectId }.distinctUntilChanged()
    val compounds = projectId.flatMapLatest { compounds.observeActive(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val otherSessions = projectId.flatMapLatest { sessions.observeSummaries(it, 100) }
        .map { list -> list.filter { it.session.id != sessionId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<SessionSummary>())

    var selected by mutableStateOf(emptySet<Long>())
        private set
    val messages = MutableSharedFlow<UndoMessage>(extraBufferCapacity = 4)

    fun toggle(id: Long) { selected = if (id in selected) selected - id else selected + id }
    fun selectAll() { selected = photoList.value.map { it.id }.toSet() }
    fun clearSelection() { selected = emptySet() }
    fun prune(existing: Set<Long>) { if (!existing.containsAll(selected)) selected = selected intersect existing }

    /** Selected ids in capture order (oldest first), as other screens expect. */
    fun selectedOrdered(): List<Long> = photoList.value.filter { it.id in selected }.sortedBy { it.capturedAt }.map { it.id }

    fun applyBulk(patch: MetadataPatch) = viewModelScope.launch {
        val ids = selected
        val previous = photos.applyPatch(ids, patch)
        clearSelection()
        messages.emit(
            if (previous.isEmpty()) UndoMessage("Nothing to change — the selected photos already match")
            else UndoMessage("Updated ${previous.size} photo${plural(previous.size)}") { photos.restoreMetadata(previous) }
        )
    }

    fun moveTo(target: SessionSummary) = viewModelScope.launch {
        val previous = photos.moveToSession(selected, target.session.id)
        clearSelection()
        val label = target.code.ifBlank { target.compoundName ?: "another session" }
        messages.emit(UndoMessage("Moved ${previous.size} photo${plural(previous.size)} to $label") { photos.restoreSessions(previous) })
    }

    fun deleteSelected() = viewModelScope.launch {
        val ids = photos.softDeleteAll(selected)
        clearSelection()
        messages.emit(UndoMessage("${ids.size} photo${plural(ids.size)} moved to the recycle bin") { photos.restoreAll(ids) })
    }

    fun deleteSession() = viewModelScope.launch {
        sessions.softDelete(sessionId)
        clearSelection()
        messages.emit(UndoMessage("Session moved to the recycle bin") { sessions.restore(sessionId) })
    }

    fun restoreSession() = viewModelScope.launch { sessions.restore(sessionId) }

    fun runUndo(undo: suspend () -> Unit) = viewModelScope.launch { undo() }
}

private fun plural(n: Int) = if (n == 1) "" else "s"

private enum class ReviewSheet { EDIT, MOVE, SESSION }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SessionReviewScreen(
    onBack: () -> Unit,
    onOpenPhoto: (Long) -> Unit,
    onCompare: (List<Long>) -> Unit,
    onUpload: (List<Long>) -> Unit,
    onContinueCapture: (Long) -> Unit,
    vm: SessionReviewViewModel = hiltViewModel(),
) {
    val details by vm.details.collectAsStateWithLifecycle()
    val photos by vm.photoList.collectAsStateWithLifecycle()
    val compounds by vm.compounds.collectAsStateWithLifecycle()
    val otherSessions by vm.otherSessions.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var sheet by rememberSaveable { mutableStateOf<ReviewSheet?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val selecting = vm.selected.isNotEmpty()
    val deleted = details?.session?.deletedAt != null

    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            scope.launch {
                val r = snackbar.showSnackbar(m.text, actionLabel = if (m.undo != null) "Undo" else null, duration = SnackbarDuration.Long)
                if (r == SnackbarResult.ActionPerformed) m.undo?.let(vm::runUndo)
            }
        }
    }
    LaunchedEffect(photos) { vm.prune(photos.map { it.id }.toSet()) }

    fun share(ids: List<Long>) {
        val uris = ArrayList(photos.filter { it.id in ids }.map { Uri.parse(it.mediaStoreUri) })
        if (uris.isEmpty()) return
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.type = "image/jpeg"
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share ${uris.size} photo${plural(uris.size)}"))
    }

    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("${vm.selected.size} selected") },
                    navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Clear selection") } },
                    actions = {
                        TextButton(onClick = { if (vm.selected.size == photos.size) vm.clearSelection() else vm.selectAll() }) {
                            Icon(Icons.Outlined.SelectAll, null, Modifier.size(18.dp))
                            Text(if (vm.selected.size == photos.size) "  None" else "  All")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text("Review session", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            details?.let {
                                Text(
                                    "${photos.size} photo${plural(photos.size)} · ${Formats.relativeDay(it.session.startedAt)}",
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = {
                        if (photos.isNotEmpty()) IconButton(onClick = { vm.selectAll() }) { Icon(Icons.Outlined.Checklist, "Select photos") }
                        if (!deleted) IconButton(onClick = { sheet = ReviewSheet.SESSION }) { Icon(Icons.Outlined.Tune, "Edit session") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (details?.isOpen == true && !deleted) DropdownMenuItem(
                                    text = { Text("Continue capturing") }, leadingIcon = { Icon(Icons.Outlined.CameraAlt, null) },
                                    onClick = { menu = false; onContinueCapture(vm.sessionId) },
                                )
                                if (!deleted) DropdownMenuItem(
                                    text = { Text("Delete session") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                                    onClick = { menu = false; confirmDelete = true },
                                )
                            }
                        }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            AnimatedVisibility(visible = selecting, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                val n = vm.selected.size
                BulkBar(
                    count = n,
                    onEdit = { sheet = ReviewSheet.EDIT },
                    onMove = { sheet = ReviewSheet.MOVE },
                    onCompare = { onCompare(vm.selectedOrdered()) },
                    compareEnabled = n in 2..4,
                    onShare = { share(vm.selectedOrdered()) },
                    onUpload = { onUpload(vm.selectedOrdered()) },
                    onDelete = vm::deleteSelected,
                )
            }
        },
    ) { inner ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            details?.let { d ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ReviewHeader(d, photos, deleted, onRestore = vm::restoreSession)
                }
            }
            if (photos.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        Icons.Outlined.PhotoLibrary,
                        if (deleted) "This session is in the recycle bin" else "No photos in this session",
                        if (deleted) "Restore it to see its photos again." else "Photos you capture in this session appear here, newest first.",
                    ) {
                        if (details?.isOpen == true && !deleted) Button(onClick = { onContinueCapture(vm.sessionId) }) {
                            Icon(Icons.Outlined.CameraAlt, null, Modifier.size(18.dp)); Text("  Capture")
                        }
                    }
                }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        if (selecting) "Tap photos to add or remove them" else "Long-press to select · tap to open",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
            }
            items(photos, key = { it.id }) { p ->
                val isSelected = p.id in vm.selected
                val inset by animateDpAsState(if (isSelected) 8.dp else 0.dp, label = "inset")
                Box(
                    Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (selecting) vm.toggle(p.id) else onOpenPhoto(p.id) },
                            onLongClick = { vm.toggle(p.id) },
                            onLongClickLabel = "Select",
                        ),
                ) {
                    Box(Modifier.fillMaxSize().padding(inset).clip(RoundedCornerShape(if (isSelected) 10.dp else 14.dp))) {
                        PhotoThumb(p.mediaStoreUri, Modifier.fillMaxSize(), contentDescription = p.localDisplayName)
                        TimeChip(p.capturedAt, Modifier.align(Alignment.BottomStart))
                        if (p.favorite) Icon(
                            Icons.Filled.Star, "Best photo", tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(18.dp),
                        )
                    }
                    if (selecting) {
                        Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                            if (isSelected) Icon(
                                Icons.Filled.CheckCircle, "Selected", tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
                            ) else Icon(
                                Icons.Outlined.RadioButtonUnchecked, "Not selected", tint = Color.White,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    when (sheet) {
        ReviewSheet.EDIT -> details?.let { d ->
            BulkEditSheet(
                count = vm.selected.size, compounds = compounds, fields = d.fields,
                onDismiss = { sheet = null },
                onApply = { patch -> sheet = null; vm.applyBulk(patch) },
            )
        }
        ReviewSheet.MOVE -> MoveSheet(
            count = vm.selected.size, sessions = otherSessions,
            onDismiss = { sheet = null },
            onPick = { target -> sheet = null; vm.moveTo(target) },
        )
        ReviewSheet.SESSION -> EditSessionSheet(
            onDismiss = { sheet = null },
            onSaved = { msg -> sheet = null; scope.launch { snackbar.showSnackbar(msg) } },
        )
        null -> Unit
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("Delete this session?") },
            text = { Text("The session and its ${photos.size} photo${plural(photos.size)} move to the recycle bin. Gallery files are not touched, and you can restore everything.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteSession() }) { Text("Move to recycle bin") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewHeader(d: SessionDetails, photos: List<PhotoEntity>, deleted: Boolean, onRestore: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (deleted) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("This session is in the recycle bin", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onRestore) { Icon(Icons.Outlined.RestoreFromTrash, null, Modifier.size(18.dp)); Text("  Restore") }
                }
            }
        }
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    d.compound?.displayName?.ifBlank { null } ?: d.compound?.code ?: "No compound",
                    style = MaterialTheme.typography.titleMedium,
                )
                CodeBadge(d.code, large = true)
                val pills = buildList {
                    d.session.batchNumber?.let { add("Batch $it") }
                    val byId = d.values.associateBy { it.fieldId }
                    d.fields.filter { it.active && it.key != "components" }.forEach { f -> byId[f.id]?.describe(f)?.takeIf { it.isNotBlank() }?.let(::add) }
                }
                if (pills.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pills.forEach { MetaPill(it) }
                }
                val span = if (photos.isEmpty()) null else photos.minOf { it.capturedAt } to photos.maxOf { it.capturedAt }
                Text(
                    buildString {
                        append(if (d.isOpen) "Open · started " else "Finished · started ")
                        append(Formats.relativeDay(d.session.startedAt))
                        if (span != null) append(" · photos ${Formats.time(span.first)}–${Formats.time(span.second)}")
                    },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                d.session.sharedNote?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun BulkBar(
    count: Int,
    onEdit: () -> Unit, onMove: () -> Unit, onCompare: () -> Unit, compareEnabled: Boolean,
    onShare: () -> Unit, onUpload: () -> Unit, onDelete: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BulkAction(Icons.Outlined.Edit, "Edit", enabled = count > 0, onClick = onEdit, modifier = Modifier.weight(1f))
            BulkAction(Icons.Outlined.DriveFileMove, "Move", enabled = count > 0, onClick = onMove, modifier = Modifier.weight(1f))
            BulkAction(Icons.Outlined.Compare, "Compare", enabled = compareEnabled, onClick = onCompare, modifier = Modifier.weight(1f))
            BulkAction(Icons.Outlined.Share, "Share", enabled = count > 0, onClick = onShare, modifier = Modifier.weight(1f))
            BulkAction(Icons.Outlined.CloudUpload, "Upload", enabled = count > 0, onClick = onUpload, modifier = Modifier.weight(1f))
            BulkAction(Icons.Outlined.DeleteOutline, "Delete", enabled = count > 0, onClick = onDelete, modifier = Modifier.weight(1f), destructive = true)
        }
    }
}

@Composable
private fun BulkAction(
    icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, destructive: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        destructive -> scheme.error
        else -> scheme.onSurface
    }
    TextButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(64.dp),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = color, disabledContentColor = color),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveSheet(count: Int, sessions: List<SessionSummary>, onDismiss: () -> Unit, onPick: (SessionSummary) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text("Move $count photo${plural(count)}", style = MaterialTheme.typography.titleLarge)
            Text(
                "Pick the session they belong to. Each photo keeps its own compound, parameters and note — use Edit to change those.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
        }
        if (sessions.isEmpty()) {
            Text(
                "There are no other sessions in this project yet.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(32.dp),
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sessions, key = { it.session.id }) { s -> SessionRow(s, onClick = { onPick(s) }) }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}
