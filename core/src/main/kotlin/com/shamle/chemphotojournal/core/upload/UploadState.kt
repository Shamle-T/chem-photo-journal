package com.shamle.chemphotojournal.core.upload

import com.shamle.chemphotojournal.core.naming.FileNames

enum class UploadStatus {
    QUEUED, UPLOADING, COMPLETED, FAILED, CANCELLED;

    val isActive: Boolean get() = this == QUEUED || this == UPLOADING
    val isFinished: Boolean get() = !isActive

    companion object {
        fun parse(raw: String): UploadStatus = runCatching { valueOf(raw) }.getOrDefault(FAILED)
    }
}

/** The part of an upload record the state machine owns. */
data class UploadState(
    val status: UploadStatus = UploadStatus.QUEUED,
    val bytesUploaded: Long = 0,
    val totalBytes: Long = 0,
    val error: String? = null,
    val attempts: Int = 0,
    val driveFileId: String? = null,
    val webViewLink: String? = null,
    /** Resumable session URI; kept across failures so a retry continues where it stopped. */
    val sessionUri: String? = null,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
) {
    /** 0..100. A known-empty file counts as 100 once completed. */
    val percent: Int
        get() = when {
            status == UploadStatus.COMPLETED -> 100
            totalBytes <= 0 -> 0
            else -> ((bytesUploaded.coerceIn(0, totalBytes) * 100) / totalBytes).toInt()
        }

    val fraction: Float get() = percent / 100f
    val canCancel: Boolean get() = status.isActive
    val canRetry: Boolean get() = status == UploadStatus.FAILED || status == UploadStatus.CANCELLED
}

sealed interface UploadEvent {
    data class Start(val totalBytes: Long, val at: Long) : UploadEvent
    data class SessionCreated(val sessionUri: String) : UploadEvent
    data class Progress(val bytesUploaded: Long) : UploadEvent
    data class Complete(val driveFileId: String, val webViewLink: String?, val at: Long) : UploadEvent
    data class Fail(val error: String) : UploadEvent
    /** The Drive session expired or the file changed; the next attempt starts from byte 0. */
    data object ResetSession : UploadEvent
    data object Cancel : UploadEvent
    data object Retry : UploadEvent
    /** The process died mid-transfer; the record goes back into the queue keeping its session. */
    data object Requeue : UploadEvent
}

/**
 * Pure upload state machine. Invalid transitions return the state unchanged, so a late progress
 * callback can never resurrect a cancelled upload or un-complete a finished one.
 */
object UploadReducer {
    const val MAX_AUTOMATIC_ATTEMPTS = 3

    fun reduce(s: UploadState, e: UploadEvent): UploadState = when (e) {
        is UploadEvent.Start ->
            if (s.status != UploadStatus.QUEUED) s
            else s.copy(
                status = UploadStatus.UPLOADING,
                totalBytes = e.totalBytes.coerceAtLeast(0),
                // A changed file size invalidates a half-finished session.
                bytesUploaded = if (e.totalBytes == s.totalBytes) s.bytesUploaded.coerceIn(0, e.totalBytes.coerceAtLeast(0)) else 0,
                sessionUri = if (e.totalBytes == s.totalBytes) s.sessionUri else null,
                error = null,
                attempts = s.attempts + 1,
                startedAt = s.startedAt ?: e.at,
            )

        is UploadEvent.SessionCreated ->
            if (s.status != UploadStatus.UPLOADING) s else s.copy(sessionUri = e.sessionUri)

        is UploadEvent.Progress ->
            if (s.status != UploadStatus.UPLOADING) s
            else s.copy(bytesUploaded = if (s.totalBytes > 0) e.bytesUploaded.coerceIn(0, s.totalBytes) else e.bytesUploaded.coerceAtLeast(0))

        is UploadEvent.Complete ->
            if (s.status != UploadStatus.UPLOADING) s
            else s.copy(
                status = UploadStatus.COMPLETED, bytesUploaded = s.totalBytes, driveFileId = e.driveFileId,
                webViewLink = e.webViewLink, error = null, sessionUri = null, completedAt = e.at,
            )

        is UploadEvent.Fail ->
            if (!s.status.isActive) s else s.copy(status = UploadStatus.FAILED, error = e.error)

        UploadEvent.ResetSession ->
            if (s.status.isFinished && s.status != UploadStatus.FAILED) s else s.copy(sessionUri = null, bytesUploaded = 0)

        UploadEvent.Cancel ->
            if (!s.status.isActive) s else s.copy(status = UploadStatus.CANCELLED, error = null)

        UploadEvent.Retry ->
            if (!s.canRetry) s else s.copy(status = UploadStatus.QUEUED, error = null, attempts = 0)

        UploadEvent.Requeue ->
            if (s.status != UploadStatus.UPLOADING) s else s.copy(status = UploadStatus.QUEUED)
    }

    fun reduceAll(s: UploadState, events: List<UploadEvent>): UploadState = events.fold(s, ::reduce)
}

/** Pure helpers for the resumable-upload protocol. */
object ResumableProtocol {
    /** Drive requires every chunk except the last to be a multiple of 256 KiB. */
    const val CHUNK_GRANULARITY = 256 * 1024
    const val DEFAULT_CHUNK = 32 * CHUNK_GRANULARITY // 8 MiB

    /** Parses the `Range: bytes=0-1048575` header of a 308 reply into the next byte offset to send. */
    fun nextOffsetFromRange(range: String?): Long {
        if (range.isNullOrBlank()) return 0
        val end = range.substringAfter('-', "").trim().toLongOrNull() ?: return 0
        return end + 1
    }

    /** Size of the chunk starting at [offset]; a multiple of 256 KiB unless it is the final one. */
    fun chunkSize(offset: Long, total: Long, preferred: Int = DEFAULT_CHUNK): Long {
        require(preferred > 0 && preferred % CHUNK_GRANULARITY == 0) { "Chunk size must be a multiple of 256 KiB" }
        val remaining = (total - offset).coerceAtLeast(0)
        return minOf(remaining, preferred.toLong())
    }

    /** `bytes 0-8388607/20000000`; for an empty file `bytes *\/0`. */
    fun contentRange(offset: Long, length: Long, total: Long): String =
        if (length <= 0) "bytes */$total" else "bytes $offset-${offset + length - 1}/$total"

    /** Status-query header that asks Drive how much it has. */
    fun statusQuery(total: Long): String = "bytes */$total"

    /** Errors worth retrying automatically inside one attempt. */
    fun isTransient(httpCode: Int): Boolean = httpCode == 408 || httpCode == 429 || httpCode in 500..599

    /** The session URI is gone; the upload has to start over. */
    fun isSessionExpired(httpCode: Int): Boolean = httpCode == 404 || httpCode == 410

    /** Exponential backoff with a cap, in milliseconds. */
    fun backoffMillis(attempt: Int, baseMs: Long = 1_000, capMs: Long = 32_000): Long =
        (baseMs shl attempt.coerceIn(0, 10)).coerceAtMost(capMs)
}

object UploadNames {
    /**
     * The name a photo gets on Drive. Defaults to the local file name; an edited name is sanitized
     * and keeps the local file's extension if the user removed it. The local file is never renamed.
     */
    fun forDrive(input: String, localName: String): String {
        val localExt = localName.substringAfterLast('.', "").takeIf { localName.contains('.') && it.length in 1..5 }
        val fallbackBase = localName.substringBeforeLast('.').ifBlank { "photo" }
        val raw = input.trim().ifEmpty { localName }
        val clean = FileNames.sanitize(raw, fallback = fallbackBase)
        val hasExt = clean.contains('.') && clean.substringAfterLast('.').length in 1..5
        return if (!hasExt && localExt != null) FileNames.sanitize("$clean.$localExt", fallbackBase) else clean
    }
}

/** Wording for the ongoing and final upload notifications. */
object UploadMessages {
    fun destination(projectName: String) = "Chemistry Photo Journal / $projectName"

    fun progress(current: Int, total: Int, percent: Int): String =
        "Uploading ${current.coerceAtLeast(1)} of ${total.coerceAtLeast(1)} · ${percent.coerceIn(0, 100)}%"

    fun completed(count: Int, projectName: String): String =
        "$count ${if (count == 1) "photo" else "photos"} uploaded to ${destination(projectName)}"

    fun failed(failed: Int, total: Int): String =
        if (total <= 1) "Upload failed" else "$failed of $total uploads failed"

    fun bytes(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> String.format(java.util.Locale.US, "%.0f KB", n / 1024.0)
        n < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", n / (1024.0 * 1024))
        else -> String.format(java.util.Locale.US, "%.2f GB", n / (1024.0 * 1024 * 1024))
    }
}
