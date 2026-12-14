package com.techflyers.compose.file.explorer.screen.preferences.misc

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.appJson
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import java.io.IOException

val Context.prefDataStore: DataStore<Preferences> by preferencesDataStore(name = "preferences")

@Serializable
data class PreferenceItem(
    val key: String,
    val value: String,
    val type: String
)

suspend fun exportPreferences(): String {
    val preferences = globalClass.prefDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.first()

    val exportData = preferences.asMap().map { (key, value) ->
        PreferenceItem(
            key = key.name,
            value = when (value) {
                is Set<*> -> appJson.encodeToString(value.map { it.toString() })
                else -> value.toString()
            },
            type = when (value) {
                is String -> "string"
                is Int -> "int"
                is Boolean -> "boolean"
                is Float -> "float"
                is Long -> "long"
                is Set<*> -> "stringSet"
                else -> "string"
            }
        )
    }

    return appJson.encodeToString(exportData)
}

suspend fun importPreferences(jsonData: String) {
    val importData: List<PreferenceItem> = appJson.decodeFromString(jsonData)

    globalClass.prefDataStore.edit { preferences ->
        preferences.clear()
        importData.forEach { item ->
            when (item.type) {
                "string" -> preferences[stringPreferencesKey(item.key)] = item.value
                "int" -> preferences[intPreferencesKey(item.key)] = item.value.toInt()
                "boolean" -> preferences[booleanPreferencesKey(item.key)] = item.value.toBoolean()
                "float" -> preferences[floatPreferencesKey(item.key)] = item.value.toFloat()
                "long" -> preferences[longPreferencesKey(item.key)] = item.value.toLong()
                "stringSet" -> {
                    val stringList: List<String> = appJson.decodeFromString(item.value)
                    preferences[stringSetPreferencesKey(item.key)] = stringList.toSet()
                }
            }
        }
    }

    globalClass.preferencesManager.reloadFromDataStore()
    LauncherAliasManager.applyLauncherAlias(
        globalClass,
        globalClass.preferencesManager.useCustomLauncherName,
        globalClass.preferencesManager.customLauncherAliasId
    )
}