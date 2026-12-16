package com.shamle.chemphotojournal.ui.upload

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shamle.chemphotojournal.core.drive.DriveQueries
import com.shamle.chemphotojournal.data.drive.AuthOutcome
import com.shamle.chemphotojournal.data.drive.DriveAccount
import com.shamle.chemphotojournal.data.prefs.DriveSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Connect / disconnect flow shared by the screens that show the Drive account.
 * Create one per ViewModel with its viewModelScope and pair it with [DriveConsentLauncher].
 */
class DriveConnection(private val account: DriveAccount, private val scope: CoroutineScope) {
    val settings: StateFlow<DriveSettings> = account.settings.stateIn(scope, SharingStarted.Eagerly, DriveSettings())
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _configProblem = MutableStateFlow(false)
    val configProblem = _configProblem.asStateFlow()
    internal val pendingConsent = MutableStateFlow<PendingIntent?>(null)

    fun connect(then: () -> Unit = {}) = scope.launch {
        _busy.value = true
        _error.value = null
        handle(account.authorize(), then)
        _busy.value = false
    }

    private var afterConsent: () -> Unit = {}

    private fun handle(o: AuthOutcome, then: () -> Unit) {
        when (o) {
            is AuthOutcome.Granted -> { _configProblem.value = false; then() }
            is AuthOutcome.NeedsUser -> { afterConsent = then; pendingConsent.value = o.pendingIntent }
            is AuthOutcome.Failed -> { _error.value = o.message; _configProblem.value = o.configProblem }
        }
    }

    internal fun onConsentResult(resultCode: Int, data: Intent?) = scope.launch {
        if (resultCode != Activity.RESULT_OK && data == null) {
            _error.value = "Google sign-in was cancelled"
            return@launch
        }
        _busy.value = true
        val then = afterConsent
        afterConsent = {}
        handle(account.completeAuthorization(data), then)
        _busy.value = false
    }

    fun disconnect() = scope.launch {
        _busy.value = true
        account.disconnect()
        _error.value = null
        _busy.value = false
    }

    fun dismissError() { _error.value = null }
}

/** Launches Google's consent screen whenever [drive] asks for it. Place once per screen. */
@Composable
fun DriveConsentLauncher(drive: DriveConnection) {
    val pending by drive.pendingConsent.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        drive.onConsentResult(r.resultCode, r.data)
    }
    LaunchedEffect(pending) {
        val pi = pending ?: return@LaunchedEffect
        drive.pendingConsent.value = null
        launcher.launch(IntentSenderRequest.Builder(pi).build())
    }
}

@Composable
fun IconDisc(icon: ImageVector, container: Color, content: Color, size: Int = 44) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = content, modifier = Modifier.size((size * 0.52f).dp))
    }
}

/** Account state with an inline Connect button; shows authorization errors right where they matter. */
@Composable
fun DriveAccountCard(
    settings: DriveSettings,
    busy: Boolean,
    error: String?,
    configProblem: Boolean,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
    onDisconnect: (() -> Unit)? = null,
    onOpenSetup: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (settings.connected) IconDisc(Icons.Outlined.CloudDone, scheme.primaryContainer, scheme.onPrimaryContainer)
                else IconDisc(Icons.Outlined.CloudOff, scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Google Drive", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            settings.connected && settings.email != null -> settings.email
                            settings.connected -> "Connected"
                            else -> "Not connected"
                        },
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                when {
                    busy -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    !settings.connected -> Button(onClick = onConnect) { Text("Connect") }
                    onDisconnect != null -> OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
                }
            }
            if (!settings.connected && error == null) {
                Text(
                    "Uploads use the limited “drive.file” permission: the app only sees files and folders it created.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
            if (error != null) {
                Surface(shape = RoundedCornerShape(14.dp), color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ErrorOutline, null)
                        Spacer(Modifier.width(10.dp))
                        Text(error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        if (configProblem && onOpenSetup != null) TextButton(onClick = onOpenSetup) { Text("Setup") }
                    }
                }
            }
        }
    }
}

/** "Chemistry Photo Journal / <Project>" as a two-step folder path. */
@Composable
fun DestinationCard(projectNames: List<String>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconDisc(Icons.Outlined.Folder, scheme.secondaryContainer, scheme.onSecondaryContainer)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Destination", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(DriveQueries.ROOT_FOLDER_NAME, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1)
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = scheme.outline, modifier = Modifier.size(18.dp))
                }
                Text(
                    projectNames.joinToString(", ").ifBlank { "Project" },
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
