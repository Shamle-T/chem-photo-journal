package com.shamle.chemphotojournal.ui.capture

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.NoPhotography
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/** Runs an action once the CAMERA permission is granted, explaining why when Android asks us to. */
@Stable
class CameraPermissionGate internal constructor(private val onRequest: (() -> Unit) -> Unit) {
    fun runWithPermission(action: () -> Unit) = onRequest(action)
}

private enum class PermissionDialog { RATIONALE, BLOCKED }

fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * Both capture paths need CAMERA: CameraX obviously, and once the app declares the permission the
 * system camera intent (ACTION_IMAGE_CAPTURE) is refused without it too.
 */
@Composable
fun rememberCameraPermissionGate(): CameraPermissionGate {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var dialog by rememberSaveable { mutableStateOf<PermissionDialog?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val action = pending
            pending = null
            action?.invoke()
        } else {
            val canAskAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            dialog = if (canAskAgain) PermissionDialog.RATIONALE else PermissionDialog.BLOCKED
        }
    }

    val gate = remember(launcher, context, activity) {
        CameraPermissionGate { action ->
            when {
                context.hasCameraPermission() -> action()
                activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA) -> {
                    pending = action
                    dialog = PermissionDialog.RATIONALE
                }
                else -> {
                    pending = action
                    launcher.launch(Manifest.permission.CAMERA)
                }
            }
        }
    }

    when (dialog) {
        PermissionDialog.RATIONALE -> AlertDialog(
            onDismissRequest = { dialog = null; pending = null },
            icon = { Icon(Icons.Outlined.CameraAlt, null) },
            title = { Text("Allow camera access") },
            text = {
                Text(
                    "Chemistry Photo Journal uses the camera only while you capture in a session. " +
                        "Photos go straight into the Gallery album \"Chemistry Photo Journal\" and never leave the phone unless you upload them."
                )
            },
            confirmButton = { TextButton(onClick = { dialog = null; launcher.launch(Manifest.permission.CAMERA) }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { dialog = null; pending = null }) { Text("Not now") } },
        )
        PermissionDialog.BLOCKED -> AlertDialog(
            onDismissRequest = { dialog = null; pending = null },
            icon = { Icon(Icons.Outlined.NoPhotography, null) },
            title = { Text("Camera access is off") },
            text = { Text("Camera permission was denied. To take photos, open App settings › Permissions and allow Camera, then come back.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    pending = null
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { dialog = null; pending = null }) { Text("Cancel") } },
        )
        null -> Unit
    }
    return gate
}
