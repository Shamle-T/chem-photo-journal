package com.shamle.chemphotojournal.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.driveStore by preferencesDataStore(name = "drive_prefs")

data class DriveSettings(val connected: Boolean = false, val email: String? = null, val rootFolderId: String? = null)

/** Google Drive connection state. No tokens are stored: they are requested fresh before each batch. */
@Singleton
class DrivePrefs @Inject constructor(@ApplicationContext private val context: Context) {
    private val connectedKey = booleanPreferencesKey("drive_connected")
    private val emailKey = stringPreferencesKey("drive_email")
    private val rootKey = stringPreferencesKey("drive_root_folder_id")

    val settings: Flow<DriveSettings> = context.driveStore.data.map {
        DriveSettings(it[connectedKey] ?: false, it[emailKey], it[rootKey])
    }

    suspend fun current(): DriveSettings = settings.first()

    suspend fun setConnected(email: String?) = context.driveStore.edit {
        it[connectedKey] = true
        if (email != null) it[emailKey] = email
    }

    suspend fun setRootFolderId(id: String) = context.driveStore.edit { it[rootKey] = id }

    suspend fun clear() = context.driveStore.edit {
        it.remove(connectedKey); it.remove(emailKey); it.remove(rootKey)
    }
}
