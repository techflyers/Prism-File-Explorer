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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException

val Context.prefDataStore: DataStore<Preferences> by preferencesDataStore(name = "preferences")

@Serializable
data class PreferenceItem(
    val key: String,
    val value: String,
    val type: String
)

internal sealed interface ParsedPreferenceEntry {
    val key: String

    data class StringEntry(override val key: String, val value: String) : ParsedPreferenceEntry
    data class IntEntry(override val key: String, val value: Int) : ParsedPreferenceEntry
    data class BooleanEntry(override val key: String, val value: Boolean) : ParsedPreferenceEntry
    data class FloatEntry(override val key: String, val value: Float) : ParsedPreferenceEntry
    data class LongEntry(override val key: String, val value: Long) : ParsedPreferenceEntry
    data class StringSetEntry(override val key: String, val value: Set<String>) : ParsedPreferenceEntry
}

/**
 * Parses and validates every entry in a preferences backup JSON BEFORE mutating DataStore.
 * Malformed individual entries are skipped instead of wiping preferences or throwing mid-edit.
 */
internal fun parsePreferencesImportJson(jsonData: String): List<ParsedPreferenceEntry> =
    parsePreferencesImportItems(appJson.decodeFromString(jsonData))

internal fun parsePreferencesImportItems(importData: List<PreferenceItem>): List<ParsedPreferenceEntry> {
    val parsed = ArrayList<ParsedPreferenceEntry>(importData.size)
    for (item in importData) {
        if (item.key.isBlank()) continue
        when (item.type) {
            "string" -> parsed.add(ParsedPreferenceEntry.StringEntry(item.key, item.value))
            "int" -> item.value.toIntOrNull()?.let {
                parsed.add(ParsedPreferenceEntry.IntEntry(item.key, it))
            }
            "boolean" -> {
                val b = when (item.value.lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
                if (b != null) parsed.add(ParsedPreferenceEntry.BooleanEntry(item.key, b))
            }
            "float" -> item.value.toFloatOrNull()?.takeIf { it.isFinite() }?.let {
                parsed.add(ParsedPreferenceEntry.FloatEntry(item.key, it))
            }
            "long" -> item.value.toLongOrNull()?.let {
                parsed.add(ParsedPreferenceEntry.LongEntry(item.key, it))
            }
            "stringSet" -> {
                val list = runCatching {
                    appJson.decodeFromString<List<String>>(item.value)
                }.getOrNull()
                if (list != null) {
                    parsed.add(ParsedPreferenceEntry.StringSetEntry(item.key, list.toSet()))
                }
            }
        }
    }
    return parsed
}

suspend fun exportPreferences(): String {
    val preferences = globalClass.prefDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.first()

    val exportData = preferences.asMap().mapNotNull { (key, value) ->
        val (encodedValue, typeName) = when (value) {
            is String -> value to "string"
            is Int -> value.toString() to "int"
            is Boolean -> value.toString() to "boolean"
            is Float -> if (value.isFinite()) value.toString() to "float" else return@mapNotNull null
            is Long -> value.toString() to "long"
            is Set<*> -> runCatching {
                appJson.encodeToString(value.map { it.toString() }) to "stringSet"
            }.getOrNull() ?: return@mapNotNull null
            else -> return@mapNotNull null
        }
        PreferenceItem(
            key = key.name,
            value = encodedValue,
            type = typeName
        )
    }

    return appJson.encodeToString(exportData)
}

suspend fun importPreferences(jsonData: String) {
    // Parse and validate everything BEFORE touching DataStore so invalid JSON never wipes settings.
    val parsedEntries = withContext(Dispatchers.Default) {
        val rawList: List<PreferenceItem> = appJson.decodeFromString(jsonData)
        val parsed = parsePreferencesImportItems(rawList)
        if (rawList.isNotEmpty() && parsed.isEmpty()) {
            throw IllegalArgumentException("No valid preference entries found in backup file")
        }
        parsed
    }

    globalClass.prefDataStore.edit { preferences ->
        preferences.clear()
        parsedEntries.forEach { entry ->
            when (entry) {
                is ParsedPreferenceEntry.StringEntry ->
                    preferences[stringPreferencesKey(entry.key)] = entry.value
                is ParsedPreferenceEntry.IntEntry ->
                    preferences[intPreferencesKey(entry.key)] = entry.value
                is ParsedPreferenceEntry.BooleanEntry ->
                    preferences[booleanPreferencesKey(entry.key)] = entry.value
                is ParsedPreferenceEntry.FloatEntry ->
                    preferences[floatPreferencesKey(entry.key)] = entry.value
                is ParsedPreferenceEntry.LongEntry ->
                    preferences[longPreferencesKey(entry.key)] = entry.value
                is ParsedPreferenceEntry.StringSetEntry ->
                    preferences[stringSetPreferencesKey(entry.key)] = entry.value
            }
        }
    }

    val currentPrefs = withContext(Dispatchers.IO) {
        globalClass.prefDataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .first()
    }

    withContext(Dispatchers.Main.immediate) {
        globalClass.preferencesManager.reloadFromPreferences(currentPrefs)
        runCatching {
            LauncherAliasManager.applyLauncherAlias(
                globalClass,
                globalClass.preferencesManager.useCustomLauncherName,
                globalClass.preferencesManager.customLauncherAliasId
            )
        }
    }
}
