package com.shamle.chemphotojournal.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.shamle.chemphotojournal.data.media.AlbumStore
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val projects: ProjectRepository) : ViewModel() {
    suspend fun create(name: String, description: String) = projects.createProject(name, description)
}

@Composable
fun OnboardingScreen(onDone: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    Column(
        Modifier.fillMaxSize().background(scheme.background).verticalScroll(rememberScrollState()).imePadding(),
    ) {
        Box(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(scheme.primary, scheme.primary.copy(alpha = 0.85f))))
                .statusBarsPadding().padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(16.dp), color = scheme.onPrimary.copy(alpha = 0.15f)) {
                    Icon(Icons.Outlined.Science, null, tint = scheme.onPrimary, modifier = Modifier.padding(12.dp).size(32.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text("Chemistry Photo Journal", style = MaterialTheme.typography.headlineMedium, color = scheme.onPrimary)
                Text(
                    "Pick the compound and parameters once, then shoot. Every photo is tagged, timestamped and searchable.",
                    style = MaterialTheme.typography.bodyLarge, color = scheme.onPrimary.copy(alpha = 0.85f),
                )
            }
        }

        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Create your project", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("Project name") },
                placeholder = { Text("e.g. Rotating reactor study 2026") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = description, onValueChange = { description = it }, label = { Text("Notes (optional)") },
                minLines = 2, modifier = Modifier.fillMaxWidth(),
            )

            Feature(Icons.Outlined.PhotoLibrary, "One Gallery album", "Photos are saved to \"${AlbumStore.ALBUM_NAME}\" in your Gallery. Compounds and sessions are tags, not folders.")
            Feature(Icons.Outlined.Tune, "Your naming scheme", "Starter parameters (direction, RPM, position, time, mode) are pre-filled. Every label and code is editable in Settings.")
            Feature(Icons.Outlined.CloudUpload, "Google Drive later", "Uploads are only ever the photos you pick. Drive can be connected in a later version.")

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    busy = true
                    scope.launch { vm.create(name.ifBlank { "My chemistry project" }, description); onDone() }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(56.dp).navigationBarsPadding(),
            ) { Text("Create project") }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(10.dp).size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
