package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.core.defaults.DefaultCatalog
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.FieldDefinitionEntity
import com.shamle.chemphotojournal.data.db.FieldOptionEntity
import com.shamle.chemphotojournal.data.db.ProjectEntity
import com.shamle.chemphotojournal.data.db.TargetType
import com.shamle.chemphotojournal.data.prefs.UserPrefs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProjectRepository @Inject constructor(
    private val db: AppDatabase,
    private val prefs: UserPrefs,
    private val history: History,
) {
    val currentProjectId: Flow<Long?> = prefs.currentProjectId

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentProject: Flow<ProjectEntity?> = prefs.currentProjectId.flatMapLatest { id ->
        if (id == null) flowOf(null) else db.projects().observe(id)
    }

    fun observeAll() = db.projects().observeAll()

    /** Creates a project, seeds the editable starter parameters and makes it current. */
    suspend fun createProject(name: String, description: String?): Long {
        val id = createProjectWithDefaults(db, history, name, description)
        prefs.setCurrentProject(id)
        return id
    }

    suspend fun switchTo(projectId: Long) = prefs.setCurrentProject(projectId)

    suspend fun update(project: ProjectEntity) {
        val before = db.projects().get(project.id) ?: return
        val after = project.copy(updatedAt = System.currentTimeMillis())
        db.withTransaction {
            db.projects().update(after)
            history.audit(project.id, TargetType.PROJECT, project.id, AuditAction.UPDATE,
                history.json.encodeToString(ProjectEntity.serializer(), before),
                history.json.encodeToString(ProjectEntity.serializer(), after))
        }
    }
}

/** Inserts a project and its starter parameters in one transaction. */
suspend fun createProjectWithDefaults(db: AppDatabase, history: History, name: String, description: String?): Long {
    val now = System.currentTimeMillis()
    return db.withTransaction {
        val pid = db.projects().insert(
            ProjectEntity(name = name.trim(), description = description?.trim()?.ifBlank { null },
                namingTemplate = DefaultCatalog.TEMPLATE, createdAt = now, updatedAt = now)
        )
        DefaultCatalog.fields.forEachIndexed { i, seed ->
            val fid = db.fields().insertField(
                FieldDefinitionEntity(
                    projectId = pid, key = seed.key, displayName = seed.displayName, category = seed.category,
                    dataType = seed.dataType, unit = seed.unit, sortOrder = i, createdAt = now, updatedAt = now,
                )
            )
            seed.options.forEachIndexed { j, o ->
                db.fields().insertOption(FieldOptionEntity(fieldId = fid, label = o.label, code = o.code, sortOrder = j))
            }
        }
        history.audit(pid, TargetType.PROJECT, pid, AuditAction.CREATE, null, name)
        history.journal(pid, JournalEvent.PROJECT_CREATED, "Project \"${name.trim()}\" created", TargetType.PROJECT, pid)
        pid
    }
}
