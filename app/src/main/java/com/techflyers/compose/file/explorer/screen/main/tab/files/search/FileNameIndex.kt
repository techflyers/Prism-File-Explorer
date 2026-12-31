package com.techflyers.compose.file.explorer.screen.main.tab.files.search

import android.content.ComponentCallbacks2
import android.content.ContentValues
import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Environment
import android.system.Os
import android.system.OsConstants
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.common.PerfTrace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SQLite FTS4 index of file names under primary storage, so plain name searches can show hits
 * before the live walk finishes. Rows may be stale; callers must re-check every hit on disk.
 *
 * Tables: dirs(id, path, mtime) and names(name, isFolder, size, mtime) whose docid is
 * (dir id shl 24) + entry number, so one docid range drops or replaces a whole folder.
 */
class FileNameIndex private constructor(val showHidden: Boolean) :
    SQLiteOpenHelper(globalClass, dbName(showHidden), null, 1) {

    init {
        setWriteAheadLoggingEnabled(true) // searches read while a refresh writes
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE dirs(id INTEGER PRIMARY KEY, path TEXT UNIQUE NOT NULL, mtime INTEGER NOT NULL)")
        db.execSQL(
            "CREATE VIRTUAL TABLE names USING fts4(name, isFolder, size, mtime, " +
                "notindexed=isFolder, notindexed=size, notindexed=mtime)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    /** Files under [root] whose name passes the FTS prefix match and [nameMatches], at most [limit]. */
    fun search(
        query: String,
        root: String,
        limit: Int,
        includeSubdirs: Boolean = true,
        nameMatches: (String) -> Boolean
    ): List<File> = PerfTrace.trace("prism.search.fts") {
        val match = toFtsMatch(query) ?: return@trace emptyList()
        val hits = ArrayList<File>()
        readableDatabase.rawQuery(
            "SELECT d.path, n.name FROM names n CROSS JOIN dirs d ON d.id = (n.docid >> $DIR_SHIFT) WHERE n.names MATCH ?",
            arrayOf(match)
        ).use { c ->
            while (hits.size < limit && c.moveToNext()) {
                val dir = c.getString(0)
                val name = c.getString(1)
                val inScope = if (includeSubdirs) isInsideTree(dir, root) else dir == root
                if (inScope && nameMatches(name)) hits.add(File(dir, name))
            }
        }
        hits
    }

    /** Re-lists only folders that are new or whose mtime changed, and drops folders that are gone. */
    private fun refresh() = PerfTrace.trace("prism.search.fts.refresh") {
        val root = Environment.getExternalStorageDirectory().absolutePath
        val db = writableDatabase
        val known = HashMap<String, LongArray>() // path -> [id, mtime]; mtime 0 means "not listed yet"
        db.rawQuery("SELECT path, id, mtime FROM dirs", null).use { c ->
            while (c.moveToNext()) known[c.getString(0)] = longArrayOf(c.getLong(1), c.getLong(2))
        }
        val queue = ArrayDeque(known.keys)
        if (root !in known) {
            db.insertDir(known, root)
            queue.add(root)
        }

        db.beginTransaction()
        try {
            var changed = 0
            while (queue.isNotEmpty()) {
                val path = queue.removeLast()
                val row = known[path] ?: continue
                val dir = File(path)
                val mtime = if (dir.isDirectory) dir.lastModified() else 0L
                if (mtime == 0L) { // folder is gone: drop it and its entries; its subfolders are in the queue too
                    db.execSQL("DELETE FROM names WHERE docid BETWEEN ? AND ?", docRange(row[0]))
                    db.delete("dirs", "id = ?", arrayOf(row[0].toString()))
                    known.remove(path)
                    continue
                }
                if (row[1] == mtime) continue
                // Unreadable now (e.g. no permission yet): leave mtime unset so it is retried next time.
                val children = dir.listFiles() ?: continue
                if (row[1] != 0L) db.execSQL("DELETE FROM names WHERE docid BETWEEN ? AND ?", docRange(row[0]))
                val values = ContentValues()
                for ((i, child) in children.withIndex()) {
                    if (i > MAX_ENTRY) break
                    if (!showHidden && child.name.startsWith(".")) continue
                    val st = try { Os.lstat(child.path) } catch (_: Exception) { continue }
                    val isDir = OsConstants.S_ISDIR(st.st_mode) // lstat: symlinked folders are not followed
                    values.clear()
                    values.put("docid", (row[0] shl DIR_SHIFT) + i)
                    values.put("name", child.name)
                    values.put("isFolder", if (isDir) 1 else 0)
                    values.put("size", st.st_size)
                    values.put("mtime", st.st_mtime * 1000)
                    db.insert("names", null, values)
                    if (isDir && child.path !in known && !skipIndexDir(root, child.path)) {
                        db.insertDir(known, child.path)
                        queue.add(child.path)
                    }
                }
                db.execSQL("UPDATE dirs SET mtime = ? WHERE id = ?", arrayOf(mtime, row[0]))
                row[1] = mtime
                // Commit in batches so an interrupted first build keeps what it already did.
                if (++changed % 200 == 0) {
                    db.setTransactionSuccessful()
                    db.endTransaction()
                    db.beginTransaction()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun SQLiteDatabase.insertDir(known: HashMap<String, LongArray>, path: String) {
        val values = ContentValues().apply {
            put("path", path)
            put("mtime", 0L)
        }
        known[path] = longArrayOf(insertOrThrow("dirs", null, values), 0L)
    }

    private fun docRange(id: Long): Array<Any> = arrayOf(id shl DIR_SHIFT, (id shl DIR_SHIFT) + MAX_ENTRY)

    companion object {
        private const val DIR_SHIFT = 24
        private const val MAX_ENTRY = (1L shl DIR_SHIFT) - 1
        private const val MIN_REFRESH_GAP_MS = 60_000L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val refreshing = AtomicBoolean(false)
        @Volatile private var lastRefreshAt = 0L
        private var instance: FileNameIndex? = null

        private fun dbName(showHidden: Boolean) = if (showHidden) "file_names_hidden.db" else "file_names.db"

        /** The index built for this show-hidden setting; the one for the other setting is deleted. */
        @Synchronized
        fun get(showHidden: Boolean): FileNameIndex {
            instance?.let { if (it.showHidden == showHidden) return it }
            if (instance == null) registerBackgroundRefresh()
            instance?.close()
            globalClass.deleteDatabase(dbName(!showHidden))
            return FileNameIndex(showHidden).also { instance = it }
        }

        /** Starts a background refresh unless one is running or one finished within the last minute. */
        fun refreshInBackground() {
            if (System.currentTimeMillis() - lastRefreshAt < MIN_REFRESH_GAP_MS) return
            if (!refreshing.compareAndSet(false, true)) return
            scope.launch {
                try {
                    get(globalClass.preferencesManager.showHiddenFiles).refresh()
                } catch (e: Exception) {
                    logger.logError(e)
                } finally {
                    lastRefreshAt = System.currentTimeMillis()
                    refreshing.set(false)
                }
            }
        }

        private fun registerBackgroundRefresh() {
            globalClass.registerComponentCallbacks(object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) refreshInBackground()
                }

                override fun onConfigurationChanged(newConfig: Configuration) {}

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() {}
            })
        }
    }
}

/**
 * Turns a user query into an FTS4 MATCH expression: every word becomes a quoted prefix term,
 * all ANDed. Words are split like the FTS "simple" tokenizer (ASCII letters/digits and all
 * non-ASCII chars), so no quote or operator can reach the expression. Null if no word is left.
 */
internal fun toFtsMatch(query: String): String? {
    val words = query.split(Regex("[^A-Za-z0-9\\u0080-\\uFFFF]+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    return words.joinToString(" ") { "\"$it\"*" }
}

/** Folders the index never enters: app-private data and OBB folders (case-insensitive like FUSE). */
internal fun skipIndexDir(root: String, path: String): Boolean =
    path.equals("$root/Android/data", ignoreCase = true) || path.equals("$root/Android/obb", ignoreCase = true)
