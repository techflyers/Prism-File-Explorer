package com.techflyers.compose.file.explorer.screen.main.tab.files.provider

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.ContentHolder
import java.util.concurrent.ConcurrentHashMap

/**
 * Retains active and completed directory comparison sessions across sheet closes,
 * single-file drill-down navigation, and background task execution.
 */
object ComparisonSessionManager {
    private val sessions = ConcurrentHashMap<String, ContentPropertiesProvider>()
    private val folderStatsCache = ConcurrentHashMap<String, Triple<Long, Long, Long>>()

    fun keyFor(holders: List<ContentHolder>): String =
        holders.map { it.uniquePath }.sorted().joinToString("|")

    fun getOrCreate(holders: List<ContentHolder>): ContentPropertiesProvider {
        val key = keyFor(holders)
        val existing = sessions[key]
        if (existing != null && !existing.isDisposed) {
            return existing
        }
        val created = ContentPropertiesProvider(
            contentHolders = holders,
            autoStart = holders.size <= 1 || globalClass.preferencesManager.autoStartComparison
        )
        if (holders.size >= 2) {
            sessions[key] = created
        }
        return created
    }

    fun getExisting(holders: List<ContentHolder>): ContentPropertiesProvider? =
        sessions[keyFor(holders)]?.takeIf { !it.isDisposed }

    fun getByKey(key: String): ContentPropertiesProvider? =
        sessions[key]?.takeIf { !it.isDisposed }

    fun removeSession(holders: List<ContentHolder>) {
        sessions.remove(keyFor(holders))?.cleanup()
    }

    fun cacheFolderStats(path: String, fileCount: Long, folderCount: Long, totalSize: Long) {
        folderStatsCache[path] = Triple(fileCount, folderCount, totalSize)
    }

    fun getCachedFolderStats(path: String): Triple<Long, Long, Long>? = folderStatsCache[path]
}
