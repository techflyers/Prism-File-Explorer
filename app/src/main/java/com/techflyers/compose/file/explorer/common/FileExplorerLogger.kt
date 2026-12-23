package com.techflyers.compose.file.explorer.common

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val Context.logsDataStore: DataStore<Preferences> by preferencesDataStore(name = "logs")

@Serializable
data class LogHolder(
    val message: String,
    val timestamp: String,
    val id: String = UUID.randomUUID().toString()
)

class FileExplorerLogger(
    private val context: Context,
    private val scope: CoroutineScope
) {

    companion object {
        private val ERRORS_KEY = stringPreferencesKey("error_logs")
        private val WARNINGS_KEY = stringPreferencesKey("warning_logs")
        private val INFOS_KEY = stringPreferencesKey("info_logs")
        private const val MAX_ERRORS = 5
        private const val MAX_WARNINGS = 10
        private const val MAX_INFOS = 30
    }

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    // ERROR LOGGING FUNCTIONS
    /**
     * Log a string error message
     */
    fun logError(message: String) {
        val errorLog = LogHolder(
            message = message,
            timestamp = dateFormat.format(Date())
        )
        scope.launch {
            saveError(errorLog)
        }
    }

    /**
     * Log an exception
     */
    fun logError(exception: Throwable) {
        val errorLog = LogHolder(
            message = exception.stackTraceToString(),
            timestamp = dateFormat.format(Date())
        )
        scope.launch {
            saveError(errorLog)
        }
    }

    /**
     * Save error to DataStore, maintaining only the 5 most recent
     */
    private suspend fun saveError(newError: LogHolder) {
        context.logsDataStore.edit { preferences ->
            val currentErrorsJson = preferences[ERRORS_KEY] ?: "[]"
            val currentErrors = try {
                appJson.decodeFromString<List<LogHolder>>(currentErrorsJson)
            } catch (_: Exception) {
                emptyList()
            }

            // Add new error at the beginning and keep only the most recent 5
            val updatedErrors = (listOf(newError) + currentErrors).reversed().takeLast(MAX_ERRORS)

            preferences[ERRORS_KEY] = appJson.encodeToString<List<LogHolder>>(updatedErrors)
        }
    }

    /**
     * Get all stored errors as a Flow
     */
    fun getErrors(): Flow<List<LogHolder>> {
        return context.logsDataStore.data.map { preferences ->
            val errorsJson = preferences[ERRORS_KEY] ?: "[]"
            try {
                appJson.decodeFromString<List<LogHolder>>(errorsJson)
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    /**
     * Clear all stored errors
     */
    suspend fun clearErrors() {
        context.logsDataStore.edit { preferences ->
            preferences.remove(ERRORS_KEY)
        }
    }

    /**
     * Get the most recent error
     */
    fun getLatestError(): Flow<LogHolder?> {
        return getErrors().map { errors ->
            errors.firstOrNull()
        }
    }

    // WARNING LOGGING FUNCTIONS
    /**
     * Log a string warning message
     */
    fun logWarning(message: String) {
        val warningLog = LogHolder(
            message = message,
            timestamp = dateFormat.format(Date())
        )
        scope.launch {
            saveWarning(warningLog)
        }
    }

    /**
     * Log an exception as warning
     */
    fun logWarning(exception: Throwable) {
        val warningLog = LogHolder(
            message = exception.printFullStackTrace(),
            timestamp = dateFormat.format(Date())
        )
        scope.launch {
            saveWarning(warningLog)
        }
    }

    /**
     * Save warning to DataStore, maintaining only the 10 most recent
     */
    private suspend fun saveWarning(newWarning: LogHolder) {
        context.logsDataStore.edit { preferences ->
            val currentWarningsJson = preferences[WARNINGS_KEY] ?: "[]"
            val currentWarnings = try {
                appJson.decodeFromString<List<LogHolder>>(currentWarningsJson)
            } catch (_: Exception) {
                emptyList()
            }

            // Add new warning at the beginning and keep only the most recent 10
            val updatedWarnings =
                (listOf(newWarning) + currentWarnings).reversed().takeLast(MAX_WARNINGS)

            preferences[WARNINGS_KEY] = appJson.encodeToString<List<LogHolder>>(updatedWarnings)
        }
    }

    /**
     * Get all stored warnings as a Flow
     */
    fun getWarnings(): Flow<List<LogHolder>> {
        return context.logsDataStore.data.map { preferences ->
            val warningsJson = preferences[WARNINGS_KEY] ?: "[]"
            try {
                appJson.decodeFromString<List<LogHolder>>(warningsJson)
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    /**
     * Clear all stored warnings
     */
    suspend fun clearWarnings() {
        context.logsDataStore.edit { preferences ->
            preferences.remove(WARNINGS_KEY)
        }
    }

    /**
     * Get the most recent warning
     */
    fun getLatestWarning(): Flow<LogHolder?> {
        return getWarnings().map { warnings ->
            warnings.firstOrNull()
        }
    }

    // INFO LOGGING FUNCTIONS
    /**
     * Log a string info message
     */
    fun logInfo(message: String) {
        val infoLog = LogHolder(
            message = message,
            timestamp = dateFormat.format(Date())
        )
        scope.launch {
            saveInfo(infoLog)
        }
    }

    /**
     * Save info to DataStore, maintaining only the 30 most recent
     */
    private suspend fun saveInfo(newInfo: LogHolder) {
        context.logsDataStore.edit { preferences ->
            val currentInfosJson = preferences[INFOS_KEY] ?: "[]"
            val currentInfos = try {
                appJson.decodeFromString<List<LogHolder>>(currentInfosJson)
            } catch (_: Exception) {
                emptyList()
            }

            // Add new info at the beginning and keep only the most recent 30
            val updatedInfos = (listOf(newInfo) + currentInfos).reversed().takeLast(MAX_INFOS)

            preferences[INFOS_KEY] = appJson.encodeToString<List<LogHolder>>(updatedInfos)
        }
    }

    /**
     * Get all stored infos as a Flow
     */
    fun getInfos(): Flow<List<LogHolder>> {
        return context.logsDataStore.data.map { preferences ->
            val infosJson = preferences[INFOS_KEY] ?: "[]"
            try {
                appJson.decodeFromString<List<LogHolder>>(infosJson)
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    /**
     * Clear all stored infos
     */
    suspend fun clearInfos() {
        context.logsDataStore.edit { preferences ->
            preferences.remove(INFOS_KEY)
        }
    }

    /**
     * Get the most recent info
     */
    fun getLatestInfo(): Flow<LogHolder?> {
        return getInfos().map { infos ->
            infos.firstOrNull()
        }
    }

    // UTILITY FUNCTIONS
    /**
     * Clear all logs (errors, warnings, and infos)
     */
    suspend fun clearAllLogs() {
        context.logsDataStore.edit { preferences ->
            preferences.remove(ERRORS_KEY)
            preferences.remove(WARNINGS_KEY)
            preferences.remove(INFOS_KEY)
        }
    }

    /**
     * Get total count of all logs
     */
    fun getTotalLogCount(): Flow<Int> {
        return context.logsDataStore.data.map { preferences ->
            val errorCount = try {
                val errorsJson = preferences[ERRORS_KEY] ?: "[]"
                appJson.decodeFromString<List<LogHolder>>(errorsJson).size
            } catch (_: Exception) {
                0
            }

            val warningCount = try {
                val warningsJson = preferences[WARNINGS_KEY] ?: "[]"
                appJson.decodeFromString<List<LogHolder>>(warningsJson).size
            } catch (_: Exception) {
                0
            }

            val infoCount = try {
                val infosJson = preferences[INFOS_KEY] ?: "[]"
                appJson.decodeFromString<List<LogHolder>>(infosJson).size
            } catch (_: Exception) {
                0
            }

            errorCount + warningCount + infoCount
        }
    }

    /**
     * Collects stored error, warning, and info logs formatted for bug reports,
     * returning `null` if no logs have been recorded.
     */
    suspend fun exportLogsForBugReport(): String? {
        val errors = runCatching { getErrors().first() }.getOrDefault(emptyList())
        val warnings = runCatching { getWarnings().first() }.getOrDefault(emptyList())
        val infos = runCatching { getInfos().first() }.getOrDefault(emptyList())
        if (errors.isEmpty() && warnings.isEmpty() && infos.isEmpty()) return null
        return buildString {
            if (errors.isNotEmpty()) {
                appendLine("=== Errors (${errors.size}) ===")
                errors.forEach { appendLine("[${it.timestamp}] ${it.message}") }
                appendLine()
            }
            if (warnings.isNotEmpty()) {
                appendLine("=== Warnings (${warnings.size}) ===")
                warnings.forEach { appendLine("[${it.timestamp}] ${it.message}") }
                appendLine()
            }
            if (infos.isNotEmpty()) {
                appendLine("=== Info (${infos.size}) ===")
                infos.forEach { appendLine("[${it.timestamp}] ${it.message}") }
            }
        }.trim()
    }
}