package com.shamle.chemphotojournal.ui.upload

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.upload.UploadMessages
import com.shamle.chemphotojournal.core.upload.UploadNames
import com.shamle.chemphotojournal.data.drive.DriveAccount
import com.shamle.chemphotojournal.data.repo.UploadRepository
import com.shamle.chemphotojournal.data.repo.UploadRequest
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import com.shamle.chemphotojournal.ui.components.SectionHeader
import com.shamle.chemphotojournal.upload.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UploadDraft(
    val photoId: Long,
    val projectId: Long,
    val uri: String,
    val code: String,
    val localName: String,
    val sizeBytes: Long?,
    val mimeType: String,
    val name: String,
) {
    val finalName: String get() = UploadNames.forDrive(name, localName)
}

data class PreUploadState(
    val loading: Boolean = true,
    val drafts: List<UploadDraft> = emptyList(),
    val projectNames: List<String> = emptyList(),
    val starting: Boolean = false,
) {
    val totalBytes: Long get() = drafts.sumOf { it.sizeBytes ?: 0L }
    val missing: Int get() = drafts.count { it.sizeBytes == null }
    val uploadable: List<UploadDraft> get() = drafts.filter { it.sizeBytes != null }
}

@HiltViewModel
class UploadViewModel @Inject constructor(
    savedState: SavedStateHandle,
    account: DriveAccount,
    private val uploads: UploadRepository,
    private val scheduler: UploadScheduler,
) : ViewModel() {
    private val ids: List<Long> = savedState.get<String>("ids").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.distinct()
    val drive = DriveConnection(account, viewModelScope)

    private val _state = MutableStateFlow(PreUploadState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val candidates = uploads.candidates(ids)
            _state.value = PreUploadState(
                loading = false,
                drafts = candidates.map {
                    UploadDraft(
                        it.photo.id, it.photo.projectId, it.photo.mediaStoreUri, it.code, it.photo.localDisplayName,
                        it.sizeBytes, it.mimeType, it.photo.localDisplayName,
                    )
                },
                projectNames = candidates.map { it.projectName }.distinct(),
            )
        }
    }

    fun rename(photoId: Long, name: String) = _state.update { s ->
        s.copy(drafts = s.drafts.map { if (it.photoId == photoId) it.copy(name = name) else it })
    }

    fun remove(photoId: Long) = _state.update { s -> s.copy(drafts = s.drafts.filterNot { it.photoId == photoId }) }

    fun start(onQueued: () -> Unit) {
        val s = _state.value
        if (s.starting || s.uploadable.isEmpty()) return
        _state.update { it.copy(starting = true) }
        viewModelScope.launch {
            s.uploadable.groupBy { it.projectId }.forEach { (projectId, drafts) ->
                uploads.enqueue(projectId, null, drafts.map { UploadRequest(it.photoId, it.finalName, it.sizeBytes ?: 0L, it.mimeType) })
            }
            scheduler.start()
            onQueued()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(onBack: () -> Unit, onQueued: () -> Unit, onOpenSetup: () -> Unit, vm: UploadViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.drive.settings.collectAsStateWithLifecycle()
    val busy by vm.drive.busy.collectAsStateWithLifecycle()
    val error by vm.drive.error.collectAsStateWithLifecycle()
    val configProblem by vm.drive.configProblem.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DriveConsentLauncher(vm.drive)

    // Asked only at the moment an upload starts; uploads run whether or not it is granted.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.start(onQueued) }
    val startUpload = {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else vm.start(onQueued)
    }
    val count = state.uploadable.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.drafts.size == 1) "Upload photo" else "Upload ${state.drafts.size} photos") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        bottomBar = {
            if (!state.loading && state.drafts.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(
                            when {
                                !settings.connected -> "Connect Google Drive to upload"
                                else -> "${UploadMessages.bytes(state.totalBytes)} · uploads continue in the background"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Button(
                            onClick = { if (settings.connected) startUpload() else vm.drive.connect() },
                            enabled = !state.starting && !busy && count > 0,
                            colors = if (settings.connected) ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.tertiary,
                                contentColor = MaterialTheme.colorScheme.onTertiary,
                            ) else ButtonDefaults.buttonColors(),
                            contentPadding = PaddingValues(vertical = 16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.starting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onTertiary)
                            else Icon(Icons.Outlined.CloudUpload, null)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (!settings.connected) "Connect Google Drive" else if (count == 1) "Upload 1 photo" else "Upload $count photos",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
        },
    ) { inner ->
        when {
            state.loading -> Column(Modifier.fillMaxSize().padding(inner), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
            }
            state.drafts.isEmpty() -> EmptyState(
                Icons.Outlined.CloudUpload, "Nothing to upload",
                "Choose photos from a photo, search result or session to upload them to Google Drive.",
                Modifier.padding(inner),
            )
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(inner),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                        DriveAccountCard(settings, busy, error, configProblem, onConnect = { vm.drive.connect() }, onOpenSetup = onOpenSetup)
                        DestinationCard(state.projectNames)
                    }
                }
                item {
                    SectionHeader(
                        if (state.drafts.size == 1) "1 photo" else "${state.drafts.size} photos",
                        Modifier.padding(horizontal = 4.dp),
                    ) {
                        Text(
                            "Edit names for Drive only",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.drafts, key = { it.photoId }) { d ->
                    DraftRow(d, onRename = { vm.rename(d.photoId, it) }, onRemove = { vm.remove(d.photoId) }, canRemove = state.drafts.size > 1)
                }
                if (state.missing > 0) item {
                    Text(
                        "${state.missing} photo file(s) could not be read from the Gallery and will be skipped.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DraftRow(d: UploadDraft, onRename: (String) -> Unit, onRemove: () -> Unit, canRemove: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhotoThumb(d.uri, Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)), d.localName)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (d.code.isNotBlank()) CodeBadge(d.code)
                    Text(
                        d.sizeBytes?.let { UploadMessages.bytes(it) } ?: "File missing",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (d.sizeBytes == null) scheme.error else scheme.onSurfaceVariant,
                    )
                }
                if (d.sizeBytes == null) Icon(Icons.Outlined.ImageNotSupported, null, tint = scheme.error)
                if (canRemove) IconButton(onClick = onRemove) { Icon(Icons.Outlined.Close, "Remove from this upload") }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = d.name, onValueChange = onRename, singleLine = true,
                label = { Text("Name on Drive") },
                supportingText = {
                    val preview = d.finalName
                    Text(
                        if (preview != d.name.trim()) "Saved as $preview" else "The Gallery file keeps its name",
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
