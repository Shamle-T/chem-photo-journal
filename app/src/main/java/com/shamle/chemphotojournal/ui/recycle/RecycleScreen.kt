package com.shamle.chemphotojournal.ui.recycle

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.data.db.CaptureSessionEntity
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.db.JournalEntryEntity
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.media.AlbumStore
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.data.repo.RecycleContents
import com.shamle.chemphotojournal.data.repo.RecycleRepository
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import dagger.hilt.android.lifecycle.HiltViewModel
import android.content.IntentSender
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecycleViewModel @Inject constructor(
    projects: ProjectRepository,
    private val recycle: RecycleRepository,
    private val album: AlbumStore,
) : ViewModel() {
    val contents: StateFlow<RecycleContents?> = projects.currentProjectId.filterNotNull()
        .flatMapLatest { recycle.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _consent = Channel<IntentSender>(Channel.BUFFERED)
    val consent = _consent.receiveAsFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private var pendingPhotoIds: List<Long> = emptyList()

    suspend fun fileExists(uri: String): Boolean = album.exists(Uri.parse(uri))

    fun restorePhoto(id: Long) = viewModelScope.launch { recycle.restorePhoto(id); say("Photo restored") }
    fun restoreCompound(id: Long) = viewModelScope.launch { recycle.restoreCompound(id); say("Compound restored") }
    fun restoreSession(id: Long) = viewModelScope.launch { recycle.restoreSession(id); say("Session restored") }
    fun restoreJournal(id: Long) = viewModelScope.launch { recycle.restoreJournal(id); say("Log entry restored") }

    fun purgeCompound(id: Long) = viewModelScope.launch { recycle.purgeCompound(id); say("Compound deleted permanently") }
    fun purgeSession(id: Long) = viewModelScope.launch { recycle.purgeSession(id); say("Session deleted permanently") }
    fun purgeJournal(id: Long) = viewModelScope.launch { recycle.purgeJournal(id); say("Log entry deleted permanently") }

    fun emptyBin() {
        val c = contents.value ?: return
        viewModelScope.launch { recycle.purgeNonPhotos(c) }
        purgePhotos(c.photos)
    }

    /** Removes the image files from the Gallery first; a database row is deleted only once its file is gone. */
    fun purgePhotos(photos: List<PhotoEntity>) = viewModelScope.launch {
        if (photos.isEmpty()) return@launch
        val ids = photos.map { it.id }
        when (val r = album.deleteFiles(photos.map { Uri.parse(it.mediaStoreUri) })) {
            AlbumStore.DeleteOutcome.Done -> {
                recycle.purgePhotos(ids)
                say(if (ids.size == 1) "Photo deleted permanently" else "${ids.size} photos deleted permanently")
            }
            is AlbumStore.DeleteOutcome.NeedsConsent -> {
                pendingPhotoIds = ids
                _consent.send(r.sender)
            }
            is AlbumStore.DeleteOutcome.Failed -> say(r.reason)
        }
    }

    /** Called when the system delete prompt closes: purge what is really gone, report the rest. */
    fun onConsentResult() = viewModelScope.launch {
        val ids = pendingPhotoIds
        pendingPhotoIds = emptyList()
        val rows = ids.mapNotNull { recycle.getPhoto(it) }
        val gone = rows.filter { !album.exists(Uri.parse(it.mediaStoreUri)) }
        val left = rows - gone.toSet()
        recycle.purgePhotos(gone.map { it.id })
        when {
            left.isEmpty() -> say(if (gone.size == 1) "Photo deleted permanently" else "${gone.size} photos deleted permanently")
            // Android 10 confirms one file per prompt: keep going while progress is made.
            gone.isNotEmpty() && Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> purgePhotos(left)
            else -> say("${left.size} photo file(s) were not deleted and stay in the recycle bin.")
        }
    }

    private fun say(m: String) { _messages.trySend(m) }
}

private class Confirm(val title: String, val message: String, val onConfirm: () -> Unit)

private val TITLES = listOf("Photos", "Compounds", "Sessions", "Journal")

private fun deletedAgo(ms: Long?): String {
    if (ms == null) return ""
    val mins = (System.currentTimeMillis() - ms) / 60_000
    return "Deleted " + when {
        mins < 1 -> "just now"
        mins < 60 -> "$mins min ago"
        mins < 24 * 60 -> "${mins / 60} h ago"
        else -> "${mins / (24 * 60)} d ago"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecycleScreen(onBack: () -> Unit, vm: RecycleViewModel = hiltViewModel()) {
    val contents by vm.contents.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.onConsentResult() }
    LaunchedEffect(Unit) { vm.consent.collect { launcher.launch(IntentSenderRequest.Builder(it).build()) } }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val c = contents ?: RecycleContents()
    val counts = listOf(c.photos.size, c.compounds.size, c.sessions.size, c.journal.size)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recycle bin") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (c.total > 0) IconButton(onClick = {
                        confirm = Confirm(
                            "Empty the recycle bin?",
                            "${c.total} item${if (c.total == 1) "" else "s"} will be deleted permanently, and photo files are removed from your Gallery. This cannot be undone.",
                        ) { vm.emptyBin() }
                    }) { Icon(Icons.Outlined.DeleteSweep, "Empty recycle bin") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                TITLES.forEachIndexed { i, t ->
                    Tab(
                        selected = tab == i, onClick = { tab = i },
                        text = { Text(if (counts[i] > 0) "$t (${counts[i]})" else t, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            val empty = counts[tab] == 0
            if (empty) {
                EmptyState(
                    Icons.Outlined.Delete, "Nothing here",
                    "Deleted ${TITLES[tab].lowercase()} wait here until you restore them or delete them permanently.",
                )
            } else LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { InfoBanner() }
                when (tab) {
                    0 -> items(c.photos, key = { it.id }) { p ->
                        PhotoBinRow(
                            p, vm,
                            onRestore = { vm.restorePhoto(p.id) },
                            onDelete = {
                                confirm = Confirm(
                                    "Delete this photo permanently?",
                                    "The image file is removed from your Gallery and its record is erased. This cannot be undone.",
                                ) { vm.purgePhotos(listOf(p)) }
                            },
                        )
                    }
                    1 -> items(c.compounds, key = { it.id }) { x ->
                        BinRow(
                            icon = Icons.Outlined.Science, title = x.displayName,
                            subtitle = listOf(x.code.takeIf { it.isNotBlank() && it != x.displayName }, deletedAgo(x.deletedAt)).filterNotNull().joinToString(" · "),
                            onRestore = { vm.restoreCompound(x.id) },
                            onDelete = {
                                confirm = Confirm(
                                    "Delete ${x.displayName} permanently?",
                                    "Its photos stay in the album and keep their stored code, but are no longer linked to this compound. This cannot be undone.",
                                ) { vm.purgeCompound(x.id) }
                            },
                        )
                    }
                    2 -> items(c.sessions, key = { it.id }) { s ->
                        BinRow(
                            icon = Icons.Outlined.PlayCircle, title = sessionTitle(s),
                            subtitle = "${Formats.relativeDay(s.startedAt)} · ${deletedAgo(s.deletedAt)}",
                            onRestore = { vm.restoreSession(s.id) },
                            onDelete = {
                                confirm = Confirm(
                                    "Delete this session permanently?",
                                    "The session record is erased. Its photos stay in the album with their metadata. This cannot be undone.",
                                ) { vm.purgeSession(s.id) }
                            },
                        )
                    }
                    else -> items(c.journal, key = { it.id }) { j ->
                        BinRow(
                            icon = Icons.Outlined.Edit, title = j.summary,
                            subtitle = "${Formats.relativeDay(j.occurredAt)} · ${deletedAgo(j.deletedAt)}",
                            onRestore = { vm.restoreJournal(j.id) },
                            onDelete = {
                                confirm = Confirm(
                                    "Delete this log entry permanently?",
                                    "The entry is erased from the daily log. This cannot be undone.",
                                ) { vm.purgeJournal(j.id) }
                            },
                        )
                    }
                }
            }
        }
    }

    confirm?.let { cf ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            icon = { Icon(Icons.Outlined.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(cf.title) },
            text = { Text(cf.message) },
            confirmButton = {
                TextButton(onClick = { cf.onConfirm(); confirm = null }) { Text("Delete permanently", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

private fun sessionTitle(s: CaptureSessionEntity): String =
    s.codeOverride?.takeIf { it.isNotBlank() } ?: s.generatedCode.ifBlank { "Session" }

@Composable
private fun InfoBanner() {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Deleted items stay here until you remove them for good. Deleting a photo permanently also removes the file from your Gallery.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun PhotoBinRow(p: PhotoEntity, vm: RecycleViewModel, onRestore: () -> Unit, onDelete: () -> Unit) {
    val exists by produceState(true, p.mediaStoreUri) { value = vm.fileExists(p.mediaStoreUri) }
    val code = p.codeOverride?.takeIf { it.isNotBlank() } ?: p.generatedCode.ifBlank { p.localDisplayName }
    BinCard(
        leading = { PhotoThumb(p.mediaStoreUri, Modifier.fillMaxSize()) },
        title = code,
        subtitle = buildString {
            append("Captured ${Formats.relativeDay(p.capturedAt)}")
            append(" · ${deletedAgo(p.deletedAt)}")
        },
        warning = if (exists) null else "File missing: it was deleted from the Gallery. Restoring keeps only the record.",
        onRestore = onRestore, onDelete = onDelete,
    )
}

@Composable
private fun BinRow(icon: ImageVector, title: String, subtitle: String, onRestore: () -> Unit, onDelete: () -> Unit) {
    BinCard(
        leading = {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        },
        title = title, subtitle = subtitle, warning = null, onRestore = onRestore, onDelete = onDelete,
    )
}

@Composable
private fun BinCard(
    leading: @Composable () -> Unit, title: String, subtitle: String, warning: String?,
    onRestore: () -> Unit, onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))) { leading() }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
            }
            if (warning != null) {
                Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDelete, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.DeleteForever, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(6.dp))
                    Text("Delete permanently", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onRestore, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Outlined.Restore, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restore")
                }
            }
        }
    }
}
