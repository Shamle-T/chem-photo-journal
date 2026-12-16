package com.shamle.chemphotojournal.ui.capture

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.model.describe
import com.shamle.chemphotojournal.core.naming.FileNames
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.media.AlbumStore
import com.shamle.chemphotojournal.data.prefs.CameraMode
import com.shamle.chemphotojournal.data.prefs.UserPrefs
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.SessionDetails
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.MetaPill
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject

/**
 * Camera abstraction: two interchangeable paths feed the same "record with session snapshot" step.
 * - SYSTEM_CAMERA (default): the phone's own camera app writes into a MediaStore item we create
 *   (prepare → TakePicture → complete), so the maker's processing is used.
 * - IN_APP_CAMERAX: [InAppCamera] writes full-resolution JPEGs into the album itself, then calls
 *   [onCameraXSaved]. Both end in [PhotoRepository.addCaptured].
 */
@HiltViewModel
class ActiveSessionViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val sessions: SessionRepository,
    private val photos: PhotoRepository,
    private val album: AlbumStore,
    private val prefs: UserPrefs,
) : ViewModel() {
    val sessionId: Long = checkNotNull(savedState.get<Long>("sessionId"))
    val cameraMode = prefs.cameraMode.stateIn(viewModelScope, SharingStarted.Eagerly, CameraMode.SYSTEM_CAMERA)
    fun setCameraMode(mode: CameraMode) = viewModelScope.launch { prefs.setCameraMode(mode) }

    val albumCollection get() = album.collectionUri
    fun imageValues(name: String) = album.newImageValues(name)
    private var cameraXInFlight = 0

    /** File name for the next in-app capture; counts captures still being written so rapid shots get unique numbers. */
    suspend fun nextCameraXName(): String {
        val seq = photos.countForSession(sessionId) + cameraXInFlight + 1
        cameraXInFlight++
        return FileNames.photoFileName(details.value?.code, LocalDateTime.now(), seq)
    }

    fun onCameraXSaved(uri: Uri, name: String) = viewModelScope.launch {
        try {
            val info = album.inspect(uri)
            photos.addCaptured(
                sessionId, uri.toString(), name,
                capturedAt = info?.capturedAt ?: System.currentTimeMillis(),
                width = info?.width, height = info?.height,
            )
        } finally {
            cameraXInFlight = (cameraXInFlight - 1).coerceAtLeast(0)
        }
    }

    fun onCameraXFailed(message: String) {
        cameraXInFlight = (cameraXInFlight - 1).coerceAtLeast(0)
        messages.tryEmit(message)
    }

    val details = sessions.observe(sessionId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val photoList = photos.observeForSession(sessionId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<PhotoEntity>())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Survives process death while the camera app is in front. */
    private var pending: String?
        get() = savedState["pendingUri"]
        set(v) { savedState["pendingUri"] = v }
    private var pendingName: String?
        get() = savedState["pendingName"]
        set(v) { savedState["pendingName"] = v }

    var busy by mutableStateOf(false)
        private set

    suspend fun prepareCapture(): Uri? {
        val d = details.value
        val seq = photos.countForSession(sessionId) + 1
        val name = FileNames.photoFileName(d?.code, LocalDateTime.now(), seq)
        val uri = album.createCaptureTarget(name)
        if (uri == null) messages.tryEmit("Could not create a file in the Gallery album")
        pending = uri?.toString()
        pendingName = name
        return uri
    }

    fun onCaptureResult(success: Boolean) {
        val uriString = pending ?: return
        val name = pendingName ?: "photo.jpg"
        pending = null
        pendingName = null
        val uri = Uri.parse(uriString)
        viewModelScope.launch {
            busy = true
            try {
                val info = album.inspect(uri)
                if (!success || info == null) {
                    album.discard(uri)
                    if (success) messages.tryEmit("The camera app returned no image")
                } else {
                    photos.addCaptured(
                        sessionId, uriString, name,
                        capturedAt = info.capturedAt ?: System.currentTimeMillis(),
                        width = info.width, height = info.height,
                    )
                }
            } finally {
                busy = false
            }
        }
    }

    fun cancelPending() = pending?.let { u -> pending = null; viewModelScope.launch { album.discard(Uri.parse(u)) } }

    fun finish(then: () -> Unit) = viewModelScope.launch { sessions.finish(sessionId); then() }

    fun saveNote(note: String, applyToFuture: Boolean, appendToExisting: Boolean) = viewModelScope.launch {
        sessions.updateSharedNote(sessionId, note, applyToFuture, appendToExisting)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveSessionScreen(
    onBack: () -> Unit,
    onFinished: () -> Unit,
    onNextCompound: (Long) -> Unit,
    onOpenPhoto: (Long) -> Unit,
    onReview: (Long) -> Unit = {},
    vm: ActiveSessionViewModel = hiltViewModel(),
) {
    val details by vm.details.collectAsStateWithLifecycle()
    val photos by vm.photoList.collectAsStateWithLifecycle()
    val mode by vm.cameraMode.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var noteDialog by rememberSaveable { mutableStateOf(false) }
    var editSession by rememberSaveable { mutableStateOf(false) }
    var cameraOpen by rememberSaveable { mutableStateOf(false) }
    val permission = rememberCameraPermissionGate()

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> vm.onCaptureResult(ok) }
    val systemCapture: () -> Unit = {
        scope.launch {
            val uri = vm.prepareCapture() ?: return@launch
            try {
                camera.launch(uri)
            } catch (e: ActivityNotFoundException) {
                vm.cancelPending()
                snackbar.showSnackbar("No camera app found — switch to the in-app camera")
            } catch (e: SecurityException) {
                vm.cancelPending()
                snackbar.showSnackbar("Camera permission is needed to take photos")
            }
        }
    }
    val capture: () -> Unit = {
        permission.runWithPermission {
            if (mode == CameraMode.IN_APP_CAMERAX) cameraOpen = true else systemCapture()
        }
    }
    val open = details?.isOpen != false

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(details?.compound?.displayName?.ifBlank { null } ?: details?.compound?.code ?: "Capture session", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            details?.let {
                                Text(
                                    (if (it.isOpen) "Started " else "Finished · started ") + Formats.relativeDay(it.session.startedAt),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = {
                        IconButton(onClick = { editSession = true }) { Icon(Icons.Outlined.Tune, "Edit session") }
                        IconButton(onClick = { onReview(vm.sessionId) }, enabled = photos.isNotEmpty()) { Icon(Icons.Outlined.GridView, "Review & bulk edit") }
                        IconButton(onClick = { noteDialog = true }) { Icon(Icons.Outlined.EditNote, "Session note") }
                    },
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (open) CaptureBar(
                    count = photos.size, busy = vm.busy, mode = mode, onCapture = capture,
                    onToggleMode = {
                        vm.setCameraMode(if (mode == CameraMode.IN_APP_CAMERAX) CameraMode.SYSTEM_CAMERA else CameraMode.IN_APP_CAMERAX)
                    },
                    onFinish = { vm.finish(onFinished) },
                    onNext = { vm.finish { onNextCompound(vm.sessionId) } },
                )
            },
        ) { inner ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                modifier = Modifier.fillMaxSize().padding(inner),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    details?.let { SessionHeader(it, onEditNote = { noteDialog = true }, onEditSession = { editSession = true }) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${photos.size} photo${if (photos.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                        )
                        if (photos.isNotEmpty()) TextButton(onClick = { onReview(vm.sessionId) }) {
                            Icon(Icons.Outlined.GridView, null, Modifier.size(18.dp)); Text("  Review & edit")
                        }
                    }
                }
                if (photos.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.CameraAlt, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
                            Text(
                                if (mode == CameraMode.IN_APP_CAMERAX) "Tap the shutter to open the in-app camera.\nEach photo gets this session's metadata."
                                else "Tap the shutter to open your camera.\nEach photo gets this session's metadata.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
                items(photos, key = { it.id }) { p ->
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable { onOpenPhoto(p.id) },
                    ) {
                        PhotoThumb(p.mediaStoreUri, Modifier.fillMaxSize(), contentDescription = p.localDisplayName)
                        TimeChip(p.capturedAt, Modifier.align(Alignment.BottomStart))
                    }
                }
            }
        }

        if (cameraOpen) {
            InAppCamera(
                code = details?.code.orEmpty(),
                count = photos.size,
                lastUri = photos.firstOrNull()?.mediaStoreUri,
                collection = vm.albumCollection,
                nextFileName = vm::nextCameraXName,
                imageValues = vm::imageValues,
                onSaved = { uri, name -> vm.onCameraXSaved(uri, name) },
                onFailed = vm::onCameraXFailed,
                onClose = { cameraOpen = false },
            )
        }
    }

    if (noteDialog) details?.let { d ->
        NoteDialog(
            initial = d.session.sharedNote.orEmpty(), initialApply = d.session.applyNoteToPhotos, existingCount = photos.size,
            onDismiss = { noteDialog = false },
            onSave = { note, apply, append -> vm.saveNote(note, apply, append); noteDialog = false },
        )
    }
    if (editSession) {
        EditSessionSheet(
            onDismiss = { editSession = false },
            onSaved = { msg -> editSession = false; scope.launch { snackbar.showSnackbar(msg) } },
        )
    }
}

/** Capture time on a thumbnail (the real capture timestamp, not the import time). */
@Composable
fun TimeChip(capturedAt: Long, modifier: Modifier = Modifier) {
    Surface(
        modifier.padding(6.dp), shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f), contentColor = androidx.compose.ui.graphics.Color.White,
    ) { Text(Formats.time(capturedAt), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionHeader(d: SessionDetails, onEditNote: () -> Unit, onEditSession: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodeBadge(d.code, Modifier.weight(1f, fill = false), large = true)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onEditSession) { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp)); Text("  Edit") }
            }
            val pills = buildList {
                d.session.batchNumber?.let { add("Batch $it") }
                val byId = d.values.associateBy { it.fieldId }
                d.fields.filter { it.active && it.key != "components" }.forEach { f -> byId[f.id]?.describe(f)?.takeIf { it.isNotBlank() }?.let(::add) }
            }
            if (pills.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                pills.forEach { MetaPill(it) }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onEditNote).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.EditNote, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "  " + (d.session.sharedNote ?: "Add a session note"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (d.session.sharedNote == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CaptureBar(
    count: Int, busy: Boolean, mode: CameraMode,
    onCapture: () -> Unit, onToggleMode: () -> Unit, onFinish: () -> Unit, onNext: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(tonalElevation = 3.dp, shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            // Quick camera-mode switch (the default is set in Settings).
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.Center) {
                ModeChip("Phone camera", mode == CameraMode.SYSTEM_CAMERA) { if (mode != CameraMode.SYSTEM_CAMERA) onToggleMode() }
                Spacer(Modifier.size(8.dp))
                ModeChip("In-app camera", mode == CameraMode.IN_APP_CAMERAX) { if (mode != CameraMode.IN_APP_CAMERAX) onToggleMode() }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onFinish, modifier = Modifier.weight(1f).height(52.dp)) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(18.dp)); Text(" Finish", maxLines = 1)
                }
                Spacer(Modifier.size(12.dp))
                // The shutter: large, amber, impossible to miss with gloves on.
                Box(
                    Modifier.size(84.dp).clip(CircleShape).border(4.dp, scheme.tertiary.copy(alpha = 0.35f), CircleShape).padding(6.dp)
                        .clip(CircleShape).background(scheme.tertiary).clickable(enabled = !busy, onClick = onCapture),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) CircularProgressIndicator(color = scheme.onTertiary, modifier = Modifier.size(28.dp))
                    else Icon(Icons.Filled.CameraAlt, "Take photo ($count so far)", tint = scheme.onTertiary, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.size(12.dp))
                FilledTonalButton(onClick = onNext, modifier = Modifier.weight(1f).height(52.dp)) {
                    Icon(Icons.Outlined.SkipNext, null, Modifier.size(18.dp)); Text(" Next", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = if (selected) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
    )
}

@Composable
private fun NoteDialog(
    initial: String, initialApply: Boolean, existingCount: Int,
    onDismiss: () -> Unit, onSave: (String, Boolean, Boolean) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var apply by rememberSaveable { mutableStateOf(initialApply) }
    var append by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Session note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 3, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = apply, onCheckedChange = { apply = it }); Text("Copy onto new photos")
                }
                if (existingCount > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = append, onCheckedChange = { append = it })
                    Text("Also add to the $existingCount existing photo${if (existingCount == 1) "" else "s"}")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text, apply, append) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
