package com.shamle.chemphotojournal.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "user_prefs")

enum class CameraMode { SYSTEM_CAMERA, IN_APP_CAMERAX }

@Singleton
class UserPrefs @Inject constructor(@ApplicationContext private val context: Context) {
    private val currentProjectKey = longPreferencesKey("current_project_id")
    private val cameraModeKey = stringPreferencesKey("camera_mode")

    /** Emits null until a project exists; -1 is never stored. */
    val currentProjectId: Flow<Long?> = context.dataStore.data.map { it[currentProjectKey] }

    val cameraMode: Flow<CameraMode> = context.dataStore.data.map { p ->
        p[cameraModeKey]?.let { runCatching { CameraMode.valueOf(it) }.getOrNull() } ?: CameraMode.SYSTEM_CAMERA
    }

    suspend fun setCurrentProject(id: Long) = context.dataStore.edit { it[currentProjectKey] = id }
    suspend fun setCameraMode(mode: CameraMode) = context.dataStore.edit { it[cameraModeKey] = mode.name }
}
