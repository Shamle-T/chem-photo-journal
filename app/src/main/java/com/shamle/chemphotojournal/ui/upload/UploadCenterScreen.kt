package com.shamle.chemphotojournal.ui.upload

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.upload.UploadMessages
import com.shamle.chemphotojournal.core.upload.UploadStatus
import com.shamle.chemphotojournal.data.db.UploadWithPhoto
import com.shamle.chemphotojournal.data.drive.DriveAccount
import com.shamle.chemphotojournal.data.drive.UploadEngine
import com.shamle.chemphotojournal.data.repo.UploadRepository
import com.shamle.chemphotojournal.data.repo.toState
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import com.shamle.chemphotojournal.ui.components.SectionHeader
import com.shamle.chemphotojournal.upload.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UploadCenterState(
    val loading: Boolean = true,
    val active: List<UploadWithPhoto> = emptyList(),
    val failed: List<UploadWithPhoto> = emptyList(),
    val history: List<UploadWithPhoto> = emptyList(),
) {
    val projectNames: List<String> get() = (active + failed + history).mapNotNull { it.projectName }.distinct()
    val isEmpty: Boolean get() = active.isEmpty() && failed.isEmpty() && history.isEmpty()
}

private val UploadWithPhoto.status get() = UploadStatus.parse(record.status)

@HiltViewModel
class UploadCenterViewModel @Inject constructor(
    account: DriveAccount,
    private val uploads: UploadRepository,
    private val engine: UploadEngine,
    private val scheduler: UploadScheduler,
) : ViewModel() {
    val drive = DriveConnection(account, viewModelScope)

    val state = uploads.observeAll().map { all ->
        UploadCenterState(
            loading = false,
            // Oldest first for the queue (processing order), newest first for history.
            active = all.filter { it.status.isActive }.sortedWith(compareBy({ it.status != UploadStatus.UPLOADING }, { it.record.queuedAt }, { it.record.id })),
            failed = all.filter { it.status == UploadStatus.FAILED },
            history = all.filter { it.status == UploadStatus.COMPLETED || it.status == UploadStatus.CANCELLED }
                .sortedByDescending { it.record.completedAt ?: it.record.queuedAt },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UploadCenterState())

    fun cancel(id: Long) = viewModelScope.launch { engine.cancel(id) }
    fun cancelAll() = viewModelScope.launch { engine.cancelAll() }
    fun retry(id: Long) = viewModelScope.launch { uploads.retry(id); scheduler.start() }
    fun retryAllFailed() = viewModelScope.launch { if (uploads.retryAllFailed() > 0) scheduler.start() }
    /** Restarts processing of queued uploads, e.g. after the phone restarted mid-batch. */
    fun resume() = viewModelScope.launch { scheduler.start() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadCenterScreen(onBack: () -> Unit, onOpenSetup: () -> Unit, vm: UploadCenterViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.drive.settings.collectAsStateWithLifecycle()
    val busy by vm.drive.busy.collectAsStateWithLifecycle()
    val error by vm.drive.error.collectAsStateWithLifecycle()
    val configProblem by vm.drive.configProblem.collectAsStateWithLifecycle()
    DriveConsentLauncher(vm.drive)
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    fun openInDrive(u: UploadWithPhoto) {
        val link = u.record.webViewLink ?: u.record.driveFileId?.let { "https://drive.google.com/file/d/$it/view" } ?: return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
    }

    fun cancelWithUndo(u: UploadWithPhoto) {
        vm.cancel(u.record.id)
        scope.launch {
            val r = snackbar.showSnackbar("Upload cancelled", actionLabel = "Undo", withDismissAction = true)
            if (r == SnackbarResult.ActionPerformed) vm.retry(u.record.id)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Upload Center") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                scrollBehavior = scroll,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DriveAccountCard(settings, busy, error, configProblem, onConnect = { vm.drive.connect { vm.resume() } }, onOpenSetup = onOpenSetup)
                    if (state.projectNames.isNotEmpty()) DestinationCard(state.projectNames)
                }
            }
            if (!state.loading && state.isEmpty) item {
                EmptyState(
                    Icons.Outlined.CloudUpload, "No uploads yet",
                    "Open a photo and tap the upload icon. Only the photos you choose are ever sent to Google Drive.",
                )
            }
            if (state.active.isNotEmpty()) {
                item {
                    SectionHeader("Active · ${state.active.size}", Modifier.padding(horizontal = 4.dp)) {
                        Row {
                            if (state.active.none { it.status == UploadStatus.UPLOADING }) TextButton(onClick = vm::resume) { Text("Resume") }
                            TextButton(onClick = vm::cancelAll) { Text("Cancel all") }
                        }
                    }
                }
                items(state.active, key = { it.record.id }) { u ->
                    UploadRow(u) { IconButton(onClick = { cancelWithUndo(u) }) { Icon(Icons.Outlined.Close, "Cancel upload") } }
                }
            }
            if (state.failed.isNotEmpty()) {
                item {
                    SectionHeader("Failed · ${state.failed.size}", Modifier.padding(horizontal = 4.dp)) {
                        TextButton(onClick = vm::retryAllFailed) { Text("Retry all") }
                    }
                }
                items(state.failed, key = { it.record.id }) { u ->
                    UploadRow(u) { IconButton(onClick = { vm.retry(u.record.id) }) { Icon(Icons.Outlined.Refresh, "Retry upload") } }
                }
            }
            if (state.history.isNotEmpty()) {
                item { SectionHeader("History", Modifier.padding(horizontal = 4.dp)) }
                items(state.history, key = { it.record.id }) { u ->
                    UploadRow(u) {
                        if (u.status == UploadStatus.COMPLETED) IconButton(onClick = { openInDrive(u) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open in Drive")
                        } else IconButton(onClick = { vm.retry(u.record.id) }) { Icon(Icons.Outlined.Refresh, "Upload again") }
                    }
                }
            }
        }
    }
}

@Composable
private fun UploadRow(u: UploadWithPhoto, action: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val s = u.record.toState()
    Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhotoThumb(u.photoUri, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)), u.localName)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(u.record.uploadFilename, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    StatusLine(u)
                }
                action()
            }
            when (s.status) {
                UploadStatus.UPLOADING -> {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { s.fraction }, strokeCap = StrokeCap.Round,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    )
                }
                UploadStatus.QUEUED -> {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { s.fraction }, strokeCap = StrokeCap.Round,
                        color = scheme.outlineVariant, trackColor = scheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    )
                }
                UploadStatus.FAILED -> s.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error)
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun StatusLine(u: UploadWithPhoto) {
    val scheme = MaterialTheme.colorScheme
    val s = u.record.toState()
    val (icon, tint, text) = when (s.status) {
        UploadStatus.UPLOADING -> Triple(Icons.Outlined.CloudUpload, scheme.primary,
            "${s.percent}% · ${UploadMessages.bytes(s.bytesUploaded)} of ${UploadMessages.bytes(s.totalBytes)}")
        UploadStatus.QUEUED -> Triple(Icons.Outlined.Schedule, scheme.onSurfaceVariant,
            if (s.bytesUploaded > 0) "Waiting · resumes at ${s.percent}%" else "Waiting · ${UploadMessages.bytes(s.totalBytes)}")
        UploadStatus.COMPLETED -> Triple(Icons.Outlined.CheckCircle, scheme.primary,
            "Uploaded ${s.completedAt?.let { Formats.relativeDay(it) } ?: ""} · ${u.projectName ?: ""}".trimEnd(' ', '·'))
        UploadStatus.FAILED -> Triple(Icons.Outlined.ErrorOutline, scheme.error, "Failed · ${s.percent}% sent")
        UploadStatus.CANCELLED -> Triple(Icons.Outlined.Block, scheme.onSurfaceVariant, "Cancelled")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
