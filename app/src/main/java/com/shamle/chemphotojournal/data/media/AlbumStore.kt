package com.shamle.chemphotojournal.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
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

    /** Where the in-app camera (CameraX) inserts its full-resolution JPEGs. */
    val collectionUri: Uri get() = collection

    /** MediaStore values for a new image in the album (used by CameraX, which manages IS_PENDING itself). */
    fun newImageValues(displayName: String): ContentValues = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
    }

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
}
