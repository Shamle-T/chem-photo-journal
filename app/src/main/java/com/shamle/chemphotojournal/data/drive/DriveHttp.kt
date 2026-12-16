package com.shamle.chemphotojournal.data.drive

import com.shamle.chemphotojournal.core.drive.DriveApi
import com.shamle.chemphotojournal.core.drive.DriveFolder
import com.shamle.chemphotojournal.core.drive.DriveHttpException
import com.shamle.chemphotojournal.core.drive.DriveQueries
import com.shamle.chemphotojournal.core.upload.ResumableProtocol
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
internal data class FileJson(
    val id: String,
    val name: String = "",
    val parents: List<String> = emptyList(),
    val trashed: Boolean = false,
    val appProperties: Map<String, String> = emptyMap(),
    val webViewLink: String? = null,
)

@Serializable internal data class FileListJson(val files: List<FileJson> = emptyList())
@Serializable internal data class UserJson(val emailAddress: String? = null, val displayName: String? = null)
@Serializable internal data class AboutJson(val user: UserJson? = null)

/** Outcome of one PUT to a resumable session. */
sealed interface ChunkResult {
    /** 308: Drive has bytes up to (exclusive) [nextOffset]. */
    data class Incomplete(val nextOffset: Long) : ChunkResult
    data class Done(val fileId: String, val webViewLink: String?) : ChunkResult
}

/**
 * Minimal Drive v3 REST client over HttpURLConnection: no Google API client library, no network
 * use outside explicit uploads. All calls are blocking and must run on an IO thread.
 */
@Singleton
class DriveHttp @Inject constructor() {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,webViewLink"
        const val FOLDER_FIELDS = "id,name,parents,trashed,appProperties"
        const val TIMEOUT_MS = 30_000
    }

    fun api(token: String): DriveApi = RestDriveApi(token)

    fun aboutEmail(token: String): String? {
        val c = open("$API/about?fields=${enc("user(emailAddress,displayName)")}", "GET", token)
        val body = readOrThrow(c)
        val user = json.decodeFromString(AboutJson.serializer(), body).user
        return user?.emailAddress ?: user?.displayName
    }

    fun revoke(token: String) {
        val c = URL("https://oauth2.googleapis.com/revoke").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write("token=${enc(token)}".toByteArray()) }
        c.responseCode
        c.disconnect()
    }

    /** Starts a resumable upload and returns the session URI from the Location header. */
    fun startResumable(token: String, name: String, parentId: String, mimeType: String, totalBytes: Long): String {
        val meta = buildJsonObject {
            put("name", name)
            put("mimeType", mimeType)
            putJsonArray("parents") { add(parentId) }
            putJsonObject("appProperties") { put("cpjSource", "chem-photo-journal") }
        }.toString().toByteArray()
        val c = open(UPLOAD, "POST", token)
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.setRequestProperty("X-Upload-Content-Type", mimeType)
        c.setRequestProperty("X-Upload-Content-Length", totalBytes.toString())
        c.setFixedLengthStreamingMode(meta.size)
        c.outputStream.use { it.write(meta) }
        val code = c.responseCode
        if (code !in 200..299) throw httpError(c, code)
        val location = c.getHeaderField("Location") ?: throw IOException("Drive returned no upload session")
        c.disconnect()
        return location
    }

    /** Asks Drive how much of the session it has (`Content-Range: bytes * /total`). */
    fun queryResumable(token: String, sessionUri: String, totalBytes: Long): ChunkResult {
        val c = open(sessionUri, "PUT", token)
        c.doOutput = true
        c.setRequestProperty("Content-Range", ResumableProtocol.statusQuery(totalBytes))
        c.setFixedLengthStreamingMode(0)
        c.outputStream.close()
        return chunkResult(c)
    }

    /**
     * Sends [length] bytes read from [source] as the chunk starting at [offset].
     * [onBytes] is called with the absolute offset as data is written, for smooth progress.
     */
    fun putChunk(
        token: String, sessionUri: String, source: InputStream, offset: Long, length: Long, totalBytes: Long,
        onBytes: (Long) -> Unit,
    ): ChunkResult {
        val c = open(sessionUri, "PUT", token)
        c.doOutput = true
        c.readTimeout = 120_000
        c.setRequestProperty("Content-Range", ResumableProtocol.contentRange(offset, length, totalBytes))
        c.setFixedLengthStreamingMode(length)
        val buffer = ByteArray(64 * 1024)
        var sent = 0L
        c.outputStream.use { out ->
            while (sent < length) {
                val n = source.read(buffer, 0, minOf(buffer.size.toLong(), length - sent).toInt())
                if (n < 0) throw IOException("The photo file ended early; it may have been edited or deleted")
                out.write(buffer, 0, n)
                sent += n
                onBytes(offset + sent)
            }
        }
        return chunkResult(c)
    }

    /** Best effort: tells Drive to discard a cancelled session. */
    fun cancelSession(token: String, sessionUri: String) {
        runCatching {
            val c = open(sessionUri, "DELETE", token)
            c.responseCode
            c.disconnect()
        }
    }

    private fun chunkResult(c: HttpURLConnection): ChunkResult {
        val code = c.responseCode
        return when {
            code == 308 -> {
                val next = ResumableProtocol.nextOffsetFromRange(c.getHeaderField("Range"))
                c.disconnect()
                ChunkResult.Incomplete(next)
            }
            code in 200..299 -> {
                val f = json.decodeFromString(FileJson.serializer(), readBody(c))
                ChunkResult.Done(f.id, f.webViewLink)
            }
            else -> throw httpError(c, code)
        }
    }

    private inner class RestDriveApi(private val token: String) : DriveApi {
        override fun getFolder(id: String): DriveFolder? {
            val c = open("$API/files/${enc(id)}?fields=${enc(FOLDER_FIELDS)}", "GET", token)
            val code = c.responseCode
            if (code == 404) { c.disconnect(); return null }
            if (code !in 200..299) throw httpError(c, code)
            return json.decodeFromString(FileJson.serializer(), readBody(c)).toFolder()
        }

        override fun findFolders(query: String): List<DriveFolder> {
            val url = "$API/files?q=${enc(query)}&spaces=drive&pageSize=10&fields=${enc("files($FOLDER_FIELDS)")}"
            val body = readOrThrow(open(url, "GET", token))
            return json.decodeFromString(FileListJson.serializer(), body).files.map { it.toFolder() }
        }

        override fun createFolder(name: String, parentId: String?, appProperties: Map<String, String>): DriveFolder {
            val meta = buildJsonObject {
                put("name", name)
                put("mimeType", DriveQueries.FOLDER_MIME)
                if (parentId != null) putJsonArray("parents") { add(parentId) }
                putJsonObject("appProperties") { appProperties.forEach { (k, v) -> put(k, v) } }
            }.toString().toByteArray()
            val c = open("$API/files?fields=${enc(FOLDER_FIELDS)}", "POST", token)
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            c.setFixedLengthStreamingMode(meta.size)
            c.outputStream.use { it.write(meta) }
            return json.decodeFromString(FileJson.serializer(), readOrThrow(c)).toFolder()
        }
    }

    private fun FileJson.toFolder() = DriveFolder(id, name, parents, trashed, appProperties)

    private fun open(url: String, method: String, token: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false // 308 means "resume incomplete" here, not a redirect
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            setRequestProperty("Authorization", "Bearer $token")
        }

    private fun readOrThrow(c: HttpURLConnection): String {
        val code = c.responseCode
        if (code !in 200..299) throw httpError(c, code)
        return readBody(c)
    }

    private fun readBody(c: HttpURLConnection): String = try {
        c.inputStream.bufferedReader().use { it.readText() }
    } finally {
        c.disconnect()
    }

    private fun httpError(c: HttpURLConnection, code: Int): DriveHttpException {
        val detail = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
        c.disconnect()
        val reason = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(detail.orEmpty())?.groupValues?.get(1)
        val text = when (code) {
            401 -> "Google Drive authorization expired"
            403 -> reason ?: "Google Drive refused the request (403)"
            404 -> "Drive folder or upload session not found"
            else -> reason ?: "Google Drive error $code"
        }
        return DriveHttpException(code, text)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
