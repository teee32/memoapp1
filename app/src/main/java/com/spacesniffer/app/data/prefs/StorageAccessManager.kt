package com.spacesniffer.app.data.prefs

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("storage_access")

enum class SafScope {
    ANDROID_DATA,
    ANDROID_OBB
}

data class StorageAccessState(
    val androidDataTreeUri: Uri? = null,
    val androidObbTreeUri: Uri? = null
) {
    val hasAndroidDataAccess: Boolean get() = androidDataTreeUri != null
    val hasAndroidObbAccess: Boolean get() = androidObbTreeUri != null
    val hasAnyAccess: Boolean get() = hasAndroidDataAccess || hasAndroidObbAccess
}

class StorageAccessManager(private val context: Context) {
    private val keyAndroidDataTreeUri = stringPreferencesKey("android_data_tree_uri")
    private val keyAndroidObbTreeUri = stringPreferencesKey("android_obb_tree_uri")

    val accessState: Flow<StorageAccessState> = context.dataStore.data.map { prefs ->
        StorageAccessState(
            androidDataTreeUri = prefs[keyAndroidDataTreeUri]?.let(Uri::parse),
            androidObbTreeUri = prefs[keyAndroidObbTreeUri]?.let(Uri::parse)
        )
    }

    suspend fun getAccessState(): StorageAccessState = accessState.first()

    suspend fun saveTreeUri(scope: SafScope, uri: Uri) {
        context.dataStore.edit { prefs ->
            when (scope) {
                SafScope.ANDROID_DATA -> prefs[keyAndroidDataTreeUri] = uri.toString()
                SafScope.ANDROID_OBB -> prefs[keyAndroidObbTreeUri] = uri.toString()
            }
        }
    }

    suspend fun saveAndroidDataTreeUri(uri: Uri) = saveTreeUri(SafScope.ANDROID_DATA, uri)

    suspend fun saveAndroidObbTreeUri(uri: Uri) = saveTreeUri(SafScope.ANDROID_OBB, uri)

    suspend fun clearTreeUri(scope: SafScope) {
        context.dataStore.edit { prefs ->
            when (scope) {
                SafScope.ANDROID_DATA -> prefs.remove(keyAndroidDataTreeUri)
                SafScope.ANDROID_OBB -> prefs.remove(keyAndroidObbTreeUri)
            }
        }
    }

    suspend fun clearAndroidDataTreeUri() = clearTreeUri(SafScope.ANDROID_DATA)

    suspend fun clearAndroidObbTreeUri() = clearTreeUri(SafScope.ANDROID_OBB)
}
