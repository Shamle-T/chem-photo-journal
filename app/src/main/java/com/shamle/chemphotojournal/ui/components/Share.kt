package com.shamle.chemphotojournal.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Shares one or many photos through the system chooser, granting the target app read access. */
object ShareHelper {
    fun sharePhotos(context: Context, uris: List<String>) {
        if (uris.isEmpty()) return
        val parsed = ArrayList(uris.map { Uri.parse(it) })
        val send = if (parsed.size == 1) {
            Intent(Intent.ACTION_SEND).apply { putExtra(Intent.EXTRA_STREAM, parsed[0]) }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply { putParcelableArrayListExtra(Intent.EXTRA_STREAM, parsed) }
        }
        send.type = "image/jpeg"
        // ClipData is what makes FLAG_GRANT_READ_URI_PERMISSION apply to every attached Uri.
        val clip = ClipData.newUri(context.contentResolver, "Photos", parsed[0])
        parsed.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        send.clipData = clip
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, if (parsed.size == 1) "Share photo" else "Share ${parsed.size} photos")
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
