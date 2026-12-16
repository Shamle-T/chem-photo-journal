package com.shamle.chemphotojournal.upload

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.shamle.chemphotojournal.MainActivity
import com.shamle.chemphotojournal.core.upload.UploadMessages
import com.shamle.chemphotojournal.data.drive.BatchProgress
import com.shamle.chemphotojournal.data.drive.BatchSummary

/** Ongoing progress, completion and failure notifications for Drive uploads. */
object UploadNotifications {
    const val CHANNEL_PROGRESS = "drive_uploads"
    const val CHANNEL_RESULT = "drive_upload_results"
    const val ID_PROGRESS = 4101
    const val ID_RESULT = 4102

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Drive upload progress", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows while selected photos upload to Google Drive"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, "Drive upload results", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Finished and failed Google Drive uploads"
            }
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun progress(context: Context, p: BatchProgress?): Notification =
        NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(p?.let { UploadMessages.destination(it.projectName) } ?: "Google Drive upload")
            .setContentText(p?.text ?: "Preparing upload…")
            .setProgress(100, p?.percent ?: 0, p == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp(context))
            .build()

    /** Null when nothing was attempted (e.g. the queue was emptied by cancelling). */
    fun result(context: Context, s: BatchSummary): Notification? {
        val builder = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
        when {
            s.authProblem != null -> builder
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("Google Drive upload needs attention")
                .setContentText(s.authProblem)
                .setStyle(NotificationCompat.BigTextStyle().bigText(s.authProblem))
            s.failed > 0 -> builder
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(UploadMessages.failed(s.failed, s.failed + s.uploaded))
                .setContentText(if (s.uploaded > 0) "${s.uploaded} uploaded. Open the Upload Center to retry the rest." else "Open the Upload Center to see why and retry.")
            s.uploaded > 0 -> builder
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle("Upload complete")
                .setContentText(UploadMessages.completed(s.uploaded, s.destination))
                .setStyle(NotificationCompat.BigTextStyle().bigText(UploadMessages.completed(s.uploaded, s.destination)))
            else -> return null
        }
        return builder.build()
    }

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun post(context: Context, id: Int, n: Notification) {
        if (!canPost(context)) return
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call: uploads continue silently.
        }
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    fun showResult(context: Context, s: BatchSummary) {
        cancel(context, ID_PROGRESS)
        result(context, s)?.let { post(context, ID_RESULT, it) }
    }
}
