package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.drive.DriveApi
import com.shamle.chemphotojournal.core.drive.DriveFolder
import com.shamle.chemphotojournal.core.drive.DriveFolderResolver
import com.shamle.chemphotojournal.core.drive.DriveQueries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory Drive that understands exactly the queries [DriveQueries] builds. */
private class FakeDrive : DriveApi {
    val folders = linkedMapOf<String, DriveFolder>()
    var created = 0
    val queries = mutableListOf<String>()
    private var next = 1

    fun add(f: DriveFolder) { folders[f.id] = f }

    override fun getFolder(id: String) = folders[id]

    override fun findFolders(query: String): List<DriveFolder> {
        queries += query
        val prop = Regex("""appProperties has \{ key='([^']*)' and value='([^']*)' \}""").find(query)
        val name = Regex("""name='([^']*)'""").find(query)
        val parent = Regex("""'([^']*)' in parents""").find(query)?.groupValues?.get(1)
        return folders.values.filter { f ->
            !f.trashed &&
                (prop == null || f.appProperties[prop.groupValues[1]] == prop.groupValues[2]) &&
                (name == null || f.name == name.groupValues[1]) &&
                (parent == null || parent in f.parents || (parent == "root" && f.parents == listOf("root")))
        }
    }

    override fun createFolder(name: String, parentId: String?, appProperties: Map<String, String>): DriveFolder {
        created++
        val f = DriveFolder("f${next++}", name, listOf(parentId ?: "root"), false, appProperties)
        add(f)
        return f
    }
}

class DriveFolderResolverTest {
    @Test fun createsRootAndProjectFolderWhenMissing() {
        val drive = FakeDrive()
        val r = DriveFolderResolver(drive).resolve(null, 7, "Adhesive tests", null)
        assertEquals(2, drive.created)
        val root = drive.folders.getValue(r.rootId)
        assertEquals(DriveQueries.ROOT_FOLDER_NAME, root.name)
        assertEquals("root", root.appProperties[DriveQueries.ROLE_KEY])
        val project = drive.folders.getValue(r.projectFolderId)
        assertEquals("Adhesive_tests", project.name)
        assertEquals(listOf(r.rootId), project.parents)
        assertEquals("7", project.appProperties[DriveQueries.PROJECT_KEY])
    }

    @Test fun findsExistingRootByAppPropertyAndProjectByProperty() {
        val drive = FakeDrive()
        drive.add(DriveFolder("other", DriveQueries.ROOT_FOLDER_NAME, listOf("root")))
        drive.add(DriveFolder("R", "Renamed by user", listOf("root"), appProperties = mapOf("cpjRole" to "root")))
        drive.add(DriveFolder("P", "Old name", listOf("R"), appProperties = mapOf("cpjProjectId" to "3")))
        val r = DriveFolderResolver(drive).resolve(null, 3, "New name", null)
        assertEquals("R", r.rootId)
        assertEquals("P", r.projectFolderId)
        assertEquals(0, drive.created)
    }

    @Test fun fallsBackToRootFolderByName() {
        val drive = FakeDrive()
        drive.add(DriveFolder("N", DriveQueries.ROOT_FOLDER_NAME, listOf("root")))
        assertEquals("N", DriveFolderResolver(drive).resolveRoot(null))
        assertEquals(0, drive.created)
    }

    @Test fun reusesStoredIdsWithoutSearching() {
        val drive = FakeDrive()
        drive.add(DriveFolder("R", "x", listOf("root")))
        drive.add(DriveFolder("P", "y", listOf("R")))
        val r = DriveFolderResolver(drive).resolve("R", 1, "Proj", "P")
        assertEquals(DriveFolderResolver.Resolved("R", "P"), r)
        assertTrue(drive.queries.isEmpty())
        assertEquals(0, drive.created)
    }

    @Test fun recreatesWhenStoredRootWasTrashedOrDeleted() {
        val drive = FakeDrive()
        drive.add(DriveFolder("R", DriveQueries.ROOT_FOLDER_NAME, listOf("root"), trashed = true, appProperties = mapOf("cpjRole" to "root")))
        drive.add(DriveFolder("P", "Proj", listOf("R"), trashed = true, appProperties = mapOf("cpjProjectId" to "1")))
        val r = DriveFolderResolver(drive).resolve("R", 1, "Proj", "P")
        assertNotEquals("R", r.rootId)
        assertNotEquals("P", r.projectFolderId)
        assertEquals(2, drive.created)
        assertTrue(r.changedFrom("R", "P"))

        val r2 = DriveFolderResolver(drive).resolve("missing-404", 1, "Proj", "also-missing")
        assertEquals(r, r2)
        assertEquals(2, drive.created)
    }

    @Test fun storedProjectFolderOutsideRootIsNotReused() {
        val drive = FakeDrive()
        drive.add(DriveFolder("R", "root folder", listOf("root"), appProperties = mapOf("cpjRole" to "root")))
        drive.add(DriveFolder("Stray", "Proj", listOf("elsewhere")))
        val id = DriveFolderResolver(drive).resolveProject("R", 4, "Proj", "Stray")
        assertNotEquals("Stray", id)
        assertEquals(listOf("R"), drive.folders.getValue(id).parents)
    }

    @Test fun queriesEscapeQuotes() {
        assertEquals("'it\\'s'", DriveQueries.quote("it's"))
        assertTrue(DriveQueries.byAppProperty("cpjRole", "root").contains("trashed=false"))
        assertTrue(DriveQueries.byAppProperty("k", "v", "PARENT").endsWith("'PARENT' in parents"))
    }
}
