package com.shamle.chemphotojournal.core.drive

import com.shamle.chemphotojournal.core.naming.FileNames

data class DriveFolder(
    val id: String,
    val name: String,
    val parents: List<String> = emptyList(),
    val trashed: Boolean = false,
    val appProperties: Map<String, String> = emptyMap(),
)

/** Thrown by [DriveApi] implementations for HTTP failures; 404 is reported as null instead. */
class DriveHttpException(val code: Int, message: String) : Exception(message)

/**
 * The few Drive v3 calls folder resolution needs. Blocking; callers run it on an IO thread.
 * The Android implementation uses HttpURLConnection; tests use an in-memory fake.
 */
interface DriveApi {
    /** Folder metadata, or null when the id does not exist or is not visible to this app (404). */
    fun getFolder(id: String): DriveFolder?

    /** Non-trashed folders matching a Drive `q` expression built by [DriveQueries]. */
    fun findFolders(query: String): List<DriveFolder>

    fun createFolder(name: String, parentId: String?, appProperties: Map<String, String>): DriveFolder
}

object DriveQueries {
    const val FOLDER_MIME = "application/vnd.google-apps.folder"
    const val ROOT_FOLDER_NAME = "Chemistry Photo Journal"
    const val ROLE_KEY = "cpjRole"
    const val ROLE_ROOT = "root"
    const val PROJECT_KEY = "cpjProjectId"

    /** Escapes a value for a single-quoted Drive query string literal. */
    fun quote(value: String): String = "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"

    fun byAppProperty(key: String, value: String, parentId: String? = null): String = buildString {
        append("appProperties has { key=${quote(key)} and value=${quote(value)} }")
        append(" and mimeType=${quote(FOLDER_MIME)} and trashed=false")
        if (parentId != null) append(" and ${quote(parentId)} in parents")
    }

    fun byName(name: String, parentId: String): String =
        "name=${quote(name)} and mimeType=${quote(FOLDER_MIME)} and trashed=false and ${quote(parentId)} in parents"
}

/**
 * Finds or creates the single root folder "Chemistry Photo Journal" and one sub-folder per project.
 * Stored ids are reused while they still exist, are not trashed and (for project folders) still sit
 * in the root; otherwise the folder is looked up by its app properties and created only if missing.
 * No per-compound or per-session folders are ever created.
 */
class DriveFolderResolver(private val api: DriveApi) {

    data class Resolved(val rootId: String, val projectFolderId: String) {
        fun changedFrom(storedRootId: String?, storedProjectFolderId: String?) =
            rootId != storedRootId || projectFolderId != storedProjectFolderId
    }

    fun resolveRoot(storedRootId: String?): String {
        storedRootId?.let { id -> api.getFolder(id)?.takeIf { !it.trashed }?.let { return it.id } }
        api.findFolders(DriveQueries.byAppProperty(DriveQueries.ROLE_KEY, DriveQueries.ROLE_ROOT)).firstOrNull()?.let { return it.id }
        // Fallback: a folder of that name this app created before app properties were set.
        api.findFolders(DriveQueries.byName(DriveQueries.ROOT_FOLDER_NAME, "root")).firstOrNull()?.let { return it.id }
        return api.createFolder(DriveQueries.ROOT_FOLDER_NAME, null, mapOf(DriveQueries.ROLE_KEY to DriveQueries.ROLE_ROOT)).id
    }

    fun resolveProject(rootId: String, projectId: Long, projectName: String, storedFolderId: String?): String {
        storedFolderId?.let { id ->
            api.getFolder(id)?.takeIf { !it.trashed && rootId in it.parents }?.let { return it.id }
        }
        val key = projectId.toString()
        api.findFolders(DriveQueries.byAppProperty(DriveQueries.PROJECT_KEY, key, rootId)).firstOrNull()?.let { return it.id }
        return api.createFolder(folderName(projectName), rootId, mapOf(DriveQueries.PROJECT_KEY to key)).id
    }

    fun resolve(storedRootId: String?, projectId: Long, projectName: String, storedProjectFolderId: String?): Resolved {
        val root = resolveRoot(storedRootId)
        return Resolved(root, resolveProject(root, projectId, projectName, storedProjectFolderId))
    }

    companion object {
        fun folderName(projectName: String): String = FileNames.sanitize(projectName, fallback = "Project")
    }
}
