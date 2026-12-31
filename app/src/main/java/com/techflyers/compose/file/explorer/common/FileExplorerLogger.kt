package com.techflyers.compose.file.explorer.common

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.techflyers.compose.file.explorer.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileOutputStream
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
        private const val CRASH_DIR_NAME = "crash"
        private const val LAST_CRASH_FILE_PREFIX = "crash_"
        private const val BREADCRUMB_FILE_NAME = "startup_breadcrumbs.log"
        internal const val MAX_CRASH_FILES = 5
        internal const val MAX_BREADCRUMB_BYTES = 32 * 1024L
        private const val LOG_TAG = "PrismExplorer"

        internal fun appendBreadcrumbToDir(
            dir: File,
            line: String,
            maxBytes: Long = MAX_BREADCRUMB_BYTES
        ) {
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, BREADCRUMB_FILE_NAME)
            if (file.exists() && file.length() > maxBytes) {
                val kept = file.readLines().takeLast(80)
                file.writeText(kept.joinToString("\n", postfix = "\n"))
            }
            FileOutputStream(file, true).use { fos ->
                fos.write(line.toByteArray(Charsets.UTF_8))
                fos.flush()
            }
        }

        internal fun writeCrashReportToDir(
            dir: File,
            report: String,
            timestampMs: Long = System.currentTimeMillis(),
            maxFiles: Int = MAX_CRASH_FILES
        ): File {
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "${LAST_CRASH_FILE_PREFIX}${timestampMs}.log")
            FileOutputStream(file).use { fos ->
                fos.write(report.toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            val oldFiles = dir.listFiles { f -> f.isFile && f.name.startsWith(LAST_CRASH_FILE_PREFIX) }
                ?.sortedByDescending { it.name }
                .orEmpty()
            oldFiles.drop(maxFiles).forEach { runCatching { it.delete() } }
            return file
        }

        internal fun readBreadcrumbsFromDir(dir: File): String {
            val file = File(dir, BREADCRUMB_FILE_NAME)
            return if (file.exists()) file.readLines().takeLast(120).joinToString("\n") else ""
        }

        internal fun readSavedCrashLogsFromDir(dir: File): List<LogHolder> {
            val files = dir.listFiles { f -> f.isFile && f.name.startsWith(LAST_CRASH_FILE_PREFIX) }
                ?.sortedByDescending { it.name }
                .orEmpty()
            return files.mapNotNull { file ->
                runCatching {
                    val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                        .format(Date(file.lastModified()))
                    LogHolder(
                        message = file.readText().trim(),
                        timestamp = ts,
                        id = "crash_${file.name}"
                    )
                }.getOrNull()
            }
        }

        internal fun clearCrashLogsInDir(dir: File) {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.startsWith(LAST_CRASH_FILE_PREFIX) || f.name == BREADCRUMB_FILE_NAME)) {
                    f.delete()
                }
            }
        }
    }

    private val breadcrumbRing = ArrayDeque<String>(80)
    private val fileLock = Any()
    private val breadcrumbExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "prism-breadcrumb-io").apply { isDaemon = true }
    }
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    private val fileDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private fun crashDir(): File = File(context.filesDir, CRASH_DIR_NAME).apply {
        if (!exists()) mkdirs()
    }

    private fun formatTimestamp(): String = synchronized(dateFormat) {
        dateFormat.format(Date())
    }

    private fun formatFileTimestamp(): String = synchronized(fileDateFormat) {
        fileDateFormat.format(Date())
    }

    /**
     * Asynchronously appends a lightweight diagnostic breadcrumb to disk in strict FIFO order
     * so startup/UI callers never block on main-thread disk I/O.
     */
    fun recordBreadcrumb(tag: String, message: String) {
        val line = "[${formatFileTimestamp()}] [$tag] $message\n"
        Log.i(LOG_TAG, "[$tag] $message")
        synchronized(breadcrumbRing) {
            if (breadcrumbRing.size >= 80) breadcrumbRing.removeFirst()
            breadcrumbRing.addLast(line.trimEnd('\n'))
        }
        breadcrumbExecutor.execute {
            synchronized(fileLock) {
                runCatching { appendBreadcrumbToDir(crashDir(), line) }
            }
        }
    }

    /**
     * Synchronously writes a fatal crash report (device metadata, stack trace, and recent
     * startup breadcrumbs) to `filesDir/crash/` with `fd.sync()` before the process terminates.
     */
    fun recordFatalCrash(thread: Thread, exception: Throwable) {
        val report = buildString {
            appendLine("=== FATAL CRASH ===")
            appendLine("Time: ${formatFileTimestamp()}")
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) flavor=${BuildConfig.DISTRIBUTION_FLAVOR}")
            appendLine("Package: ${context.packageName}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}, preview=${Build.VERSION.PREVIEW_SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            appendLine()
            appendLine(exception.stackTraceToString())
            val breadcrumbs = synchronized(breadcrumbRing) {
                if (breadcrumbRing.isNotEmpty()) breadcrumbRing.joinToString("\n") else ""
            }.ifBlank { readBreadcrumbsInternal() }
            if (breadcrumbs.isNotBlank()) {
                appendLine()
                appendLine("=== Recent Startup Breadcrumbs ===")
                appendLine(breadcrumbs)
            }
        }
        Log.e(LOG_TAG, report)
        synchronized(fileLock) {
            runCatching { writeCrashReportToDir(crashDir(), report) }
        }
    }

    private fun readBreadcrumbsInternal(): String =
        runCatching { readBreadcrumbsFromDir(crashDir()) }.getOrDefault("")

    fun getSavedCrashLogs(): List<LogHolder> = synchronized(fileLock) {
        val dir = runCatching { crashDir() }.getOrNull() ?: return emptyList()
        readSavedCrashLogsFromDir(dir)
    }

    fun getSavedBreadcrumbsLog(): LogHolder? = synchronized(fileLock) {
        val content = readBreadcrumbsInternal().trim()
        if (content.isEmpty()) return null
        val file = File(crashDir(), BREADCRUMB_FILE_NAME)
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            .format(Date(file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()))
        LogHolder(
            message = "=== Startup Breadcrumbs ===\n$content",
            timestamp = ts,
            id = "startup_breadcrumbs"
        )
    }

    fun clearSavedCrashLogs() = synchronized(fileLock) {
        runCatching { clearCrashLogsInDir(crashDir()) }
    }

    // ERROR LOGGING FUNCTIONS
    /**
     * Log a string error message
     */
    fun logError(message: String) {
        val errorLog = LogHolder(
            message = message,
            timestamp = formatTimestamp()
        )
        Log.e(LOG_TAG, message)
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
            timestamp = formatTimestamp()
        )
        Log.e(LOG_TAG, errorLog.message)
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
            timestamp = formatTimestamp()
        )
        Log.w(LOG_TAG, message)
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
            timestamp = formatTimestamp()
        )
        Log.w(LOG_TAG, warningLog.message)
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
            timestamp = formatTimestamp()
        )
        Log.i(LOG_TAG, message)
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
        clearSavedCrashLogs()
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
        val crashes = getSavedCrashLogs()
        val breadcrumbs = getSavedBreadcrumbsLog()
        val errors = runCatching { getErrors().first() }.getOrDefault(emptyList())
        val warnings = runCatching { getWarnings().first() }.getOrDefault(emptyList())
        val infos = runCatching { getInfos().first() }.getOrDefault(emptyList())
        if (crashes.isEmpty() && breadcrumbs == null && errors.isEmpty() && warnings.isEmpty() && infos.isEmpty()) return null
        return buildString {
            if (crashes.isNotEmpty()) {
                appendLine("=== Saved Crash Reports (${crashes.size}) ===")
                crashes.forEach { appendLine("[${it.timestamp}] ${it.message}") }
                appendLine()
            }
            if (breadcrumbs != null) {
                appendLine(breadcrumbs.message)
                appendLine()
            }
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