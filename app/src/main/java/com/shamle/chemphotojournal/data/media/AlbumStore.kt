package com.shamle.chemphotojournal.data.media

import android.content.ContentValues
import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single Gallery album every app photo lives in: Pictures/Chemistry Photo Journal.
 * Projects, compounds and sessions are database metadata, never extra folders.
 */
@Singleton
class AlbumStore @Inject constructor(@ApplicationContext private val context: Context) {

    companion object {
        const val ALBUM_NAME = "Chemistry Photo Journal"
        val RELATIVE_PATH = "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME/"
    }

    private val collection: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /**
     * Creates an empty album entry for the camera app to write into (EXTRA_OUTPUT).
     * Not marked IS_PENDING: several OEM camera apps cannot write to pending items.
     * If capture is cancelled the entry is removed with [discard].
     */
    suspend fun createCaptureTarget(displayName: String): Uri? = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
        }
        runCatching { context.contentResolver.insert(collection, values) }.getOrNull()
    }

    suspend fun discard(uri: Uri) = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    data class ImageInfo(val width: Int?, val height: Int?, val capturedAt: Long?, val sizeBytes: Long)

    /** Reads size and EXIF capture time once the camera app has finished writing. */
    suspend fun inspect(uri: Uri): ImageInfo? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val size = runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull() ?: 0L
        if (size <= 0L) return@withContext null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } }
        val exifTime = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                raw?.let { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it)?.time }
            }
        }.getOrNull()
        ImageInfo(opts.outWidth.takeIf { it > 0 }, opts.outHeight.takeIf { it > 0 }, exifTime, size)
    }

    /** True while the image is still visible in MediaStore (false after it was deleted from Gallery). */
    suspend fun exists(uri: Uri): Boolean = withContext(Dispatchers.IO) { queryExists(uri) }

    /** Result of [deleteFiles]. */
    sealed interface DeleteOutcome {
        /** Every file is gone (or was already gone). */
        data object Done : DeleteOutcome
        /** The system must ask the user; launch [sender], then re-check with [exists] and call [deleteFiles] again if needed. */
        data class NeedsConsent(val sender: IntentSender) : DeleteOutcome
        data class Failed(val reason: String) : DeleteOutcome
    }

    /**
     * Deletes the image files. Files this install created are deleted directly. For files it does not
     * own (for example after a reinstall) Android 11+ gets one batched MediaStore.createDeleteRequest;
     * Android 10 gets the RecoverableSecurityException prompt for the first such file.
     */
    suspend fun deleteFiles(uris: List<Uri>): DeleteOutcome = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val remaining = mutableListOf<Uri>()
        var recoverable: IntentSender? = null
        for (uri in uris) {
            try {
                val rows = resolver.delete(uri, null, null)
                if (rows == 0 && queryExists(uri)) remaining += uri
            } catch (e: RecoverableSecurityException) {
                remaining += uri
                if (recoverable == null) recoverable = e.userAction.actionIntent.intentSender
            } catch (e: SecurityException) {
                remaining += uri
            }
        }
        when {
            remaining.isEmpty() -> DeleteOutcome.Done
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> try {
                DeleteOutcome.NeedsConsent(MediaStore.createDeleteRequest(resolver, remaining).intentSender)
            } catch (e: Exception) {
                DeleteOutcome.Failed("Android would not allow deleting these files.")
            }
            recoverable != null -> DeleteOutcome.NeedsConsent(recoverable)
            else -> DeleteOutcome.Failed("Android would not allow deleting these files.")
        }
    }

    private fun queryExists(uri: Uri): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false
    }.getOrDefault(false)
}
