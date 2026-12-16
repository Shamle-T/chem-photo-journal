package com.shamle.chemphotojournal.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.data.media.AlbumStore
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.ui.components.SectionHeader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val projects: ProjectRepository) : ViewModel() {
    val project = projects.currentProject.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun rename(name: String) = viewModelScope.launch {
        project.value?.let { if (name.isNotBlank()) projects.update(it.copy(name = name.trim())) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onParameters: () -> Unit,
    onTemplate: () -> Unit,
    onRecycleBin: () -> Unit = {},
    onDailyLog: () -> Unit = {},
    vm: SettingsViewModel = hiltViewModel(),
) {
    val project by vm.project.collectAsStateWithLifecycle()
    var renaming by rememberSaveable { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection).padding(contentPadding),
        contentWindowInsets = WindowInsets(0),
        topBar = { LargeTopAppBar(title = { Text("Settings") }, scrollBehavior = scroll) },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SectionHeader("Project", Modifier.padding(horizontal = 4.dp))
            Group {
                SettingRow(Icons.Outlined.Folder, "Project name", project?.name ?: "") { renaming = true }
            }
            SectionHeader("Naming & metadata", Modifier.padding(horizontal = 4.dp))
            Group {
                SettingRow(Icons.Outlined.Tune, "Parameters & tags", "Direction, RPM, position, time, mode, states, components…", onParameters)
                HorizontalDivider(Modifier.padding(start = 56.dp))
                SettingRow(Icons.Outlined.DriveFileRenameOutline, "Naming template", project?.namingTemplate ?: "", onTemplate)
            }
            SectionHeader("Capture & storage", Modifier.padding(horizontal = 4.dp))
            Group {
                SettingRow(Icons.Outlined.CameraAlt, "Camera", "System camera (your phone's own camera app). In-app CameraX mode is planned for Milestone 2.", null)
                HorizontalDivider(Modifier.padding(start = 56.dp))
                SettingRow(Icons.Outlined.PhotoLibrary, "Gallery album", "Pictures/${AlbumStore.ALBUM_NAME} — one album for every project. Deleting a file in Gallery removes the image outside this app's control.", null)
            }
            SectionHeader("Records & recovery", Modifier.padding(horizontal = 4.dp))
            Group {
                SettingRow(Icons.Outlined.Book, "Daily log", "Automatic timeline plus your own, back-datable entries.", onDailyLog)
                HorizontalDivider(Modifier.padding(start = 56.dp))
                SettingRow(Icons.Outlined.Delete, "Recycle bin", "Restore deleted photos, compounds, sessions and log entries, or delete them permanently.", onRecycleBin)
            }
            SectionHeader("Sync & privacy", Modifier.padding(horizontal = 4.dp))
            Group {
                SettingRow(Icons.Outlined.CloudUpload, "Google Drive", "Not connected. Selective upload arrives in Milestone 5.", null)
                HorizontalDivider(Modifier.padding(start = 56.dp))
                SettingRow(Icons.Outlined.Lock, "Privacy", "All metadata stays on this phone. No analytics, no cloud processing.", null)
            }
            Spacer(Modifier.size(32.dp))
        }
    }

    if (renaming) {
        var name by rememberSaveable { mutableStateOf(project?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Project name") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { vm.rename(name); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun Group(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) { Column { content() } }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String, onClick: (() -> Unit)?) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, maxLines = 3) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = if (onClick != null) { { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) } } else null,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}
