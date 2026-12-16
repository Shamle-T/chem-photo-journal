package com.shamle.chemphotojournal.ui.upload

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.drive.DriveQueries
import com.shamle.chemphotojournal.data.drive.DriveAccount
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.ui.components.SectionHeader
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** SHA-1 of the committed app/debug.keystore; Google matches Android OAuth clients by package + this. */
const val DEBUG_SIGNING_SHA1 = "7C:F4:93:65:30:5A:39:CB:B7:D2:6C:9D:9F:EB:DA:FB:36:49:A4:98"

@HiltViewModel
class DriveSettingsViewModel @Inject constructor(account: DriveAccount, projects: ProjectRepository) : ViewModel() {
    val drive = DriveConnection(account, viewModelScope)
    val project = projects.currentProject.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveSettingsScreen(onBack: () -> Unit, onOpenUploads: () -> Unit, vm: DriveSettingsViewModel = hiltViewModel()) {
    val settings by vm.drive.settings.collectAsStateWithLifecycle()
    val busy by vm.drive.busy.collectAsStateWithLifecycle()
    val error by vm.drive.error.collectAsStateWithLifecycle()
    val configProblem by vm.drive.configProblem.collectAsStateWithLifecycle()
    val project by vm.project.collectAsStateWithLifecycle()
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }
    var showSetup by rememberSaveable { mutableStateOf(false) }
    DriveConsentLauncher(vm.drive)
    val scheme = MaterialTheme.colorScheme

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Google Drive") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            DriveAccountCard(
                settings, busy, error, configProblem,
                onConnect = { vm.drive.connect() },
                onDisconnect = { confirmDisconnect = true },
                onOpenSetup = { showSetup = true },
                modifier = Modifier.padding(top = 4.dp),
            )

            SectionHeader("Folders on Drive", Modifier.padding(horizontal = 4.dp))
            Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerLow) {
                Column {
                    InfoRow(
                        Icons.Outlined.Folder, DriveQueries.ROOT_FOLDER_NAME,
                        if (settings.rootFolderId != null) "Root folder · created and linked" else "Created on the first upload",
                    )
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                    InfoRow(
                        Icons.Outlined.Folder, "${DriveQueries.ROOT_FOLDER_NAME} / ${project?.name ?: "Project"}",
                        if (project?.driveFolderId != null) "This project's folder · linked" else "One folder per project. No compound or session folders.",
                    )
                }
            }

            SectionHeader("Uploads", Modifier.padding(horizontal = 4.dp))
            Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerLow) {
                Column {
                    InfoRow(Icons.Outlined.CloudUpload, "Upload Center", "Progress, history, retry and “Open in Drive”", onOpenUploads)
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                    InfoRow(Icons.Outlined.Lock, "Only what you choose", "Nothing uploads automatically. Every other feature works offline.")
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                    InfoRow(Icons.Outlined.Info, "Setup guide", "Connecting needs a one-time Google Cloud OAuth client for this app", { showSetup = true })
                }
            }
            Spacer(Modifier.size(32.dp))
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect Google Drive?") },
            text = { Text("Uploaded photos stay in your Drive. Queued uploads will wait until you connect again.") },
            confirmButton = { TextButton(onClick = { vm.drive.disconnect(); confirmDisconnect = false }) { Text("Disconnect") } },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Keep") } },
        )
    }
    if (showSetup) SetupDialog(onDismiss = { showSetup = false })
}

@Composable
private fun SetupDialog(onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val packageName = LocalContext.current.packageName
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Google Cloud setup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("In Google Cloud Console: enable the Google Drive API, set up the OAuth consent screen (Testing, add your Gmail as a test user) and create an OAuth client of type Android with:")
                CopyLine("Package", packageName) { clipboard.setText(AnnotatedString(packageName)) }
                CopyLine("SHA-1", DEBUG_SIGNING_SHA1) { clipboard.setText(AnnotatedString(DEBUG_SIGNING_SHA1)) }
                Text("Full steps: docs/GOOGLE_DRIVE_SETUP.md in the project repository.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun CopyLine(label: String, value: String, onCopy: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = CodeTextStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize))
            }
            IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, "Copy $label") }
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, subtitle: String, onClick: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = if (onClick != null) { { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) } } else null,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}
