package com.techflyers.compose.file.explorer.saf

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class SafRootEntry(
    val id: String,
    val displayName: String,
    val treeUri: String,
    val authority: String,
    val addedAt: Long
)

/**
 * Persists user-added Storage Access Framework (SAF) directory trees selected through
 * Android's system Files app (e.g. OTG drives not auto-detected, Termux home via
 * `com.termux.documents`, or third-party app document providers).
 */
object SafRootStore {
    private const val PREFS_NAME = "saf_custom_roots"
    private const val KEY_ROOTS = "roots_json"

    private val json = Json { ignoreUnknownKeys = true }

    fun getRoots(context: Context): List<SafRootEntry> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ROOTS, null) ?: return emptyList()
        return parseRootsJson(raw)
    }

    internal fun parseRootsJson(raw: String): List<SafRootEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<SafRootEntry>>(raw) }.getOrDefault(emptyList())
    }

    internal fun serializeRoots(roots: List<SafRootEntry>): String =
        json.encodeToString(roots)

    private fun saveRoots(context: Context, roots: List<SafRootEntry>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ROOTS, serializeRoots(roots))
            .apply()
    }

    fun hasActiveGrant(context: Context, treeUriString: String): Boolean {
        val target = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == target && perm.isReadPermission
            }
        }.getOrDefault(false)
    }

    fun hasWriteGrant(context: Context, treeUriString: String): Boolean {
        val target = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == target && perm.isWritePermission
            }
        }.getOrDefault(false)
    }

    fun addRoot(context: Context, treeUri: Uri): SafRootEntry? {
        val cr = context.contentResolver
        val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persisted = try {
            cr.takePersistableUriPermission(treeUri, rwFlags)
            true
        } catch (_: SecurityException) {
            try {
                cr.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: Exception) {
                false
            }
        } catch (_: Exception) {
            false
        }
        if (!persisted && !hasActiveGrant(context, treeUri.toString())) {
            return null
        }

        val existing = getRoots(context)
        existing.firstOrNull { it.treeUri == treeUri.toString() }?.let { return it }

        val authority = treeUri.authority.orEmpty()
        val label = resolveDisplayName(context, treeUri, authority)
        val entry = SafRootEntry(
            id = UUID.randomUUID().toString(),
            displayName = label,
            treeUri = treeUri.toString(),
            authority = authority,
            addedAt = System.currentTimeMillis()
        )
        saveRoots(context, existing + entry)
        return entry
    }

    fun removeRoot(context: Context, rootId: String): Boolean {
        val current = getRoots(context)
        val removed = current.firstOrNull { it.id == rootId } ?: return false
        val remaining = current.filterNot { it.id == rootId }
        saveRoots(context, remaining)
        if (remaining.none { it.treeUri == removed.treeUri }) {
            val uri = Uri.parse(removed.treeUri)
            runCatching {
                val perm = context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri }
                val flags = (if (perm?.isReadPermission == true) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                    (if (perm?.isWritePermission == true) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
                if (flags != 0) {
                    context.contentResolver.releasePersistableUriPermission(uri, flags)
                }
            }
        }
        return true
    }

    fun resolveDisplayName(context: Context, treeUri: Uri, authority: String): String {
        val docName = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()

        val providerLabel = runCatching {
            val info = context.packageManager.resolveContentProvider(authority, 0)
            info?.loadLabel(context.packageManager)?.toString()?.takeIf { it.isNotBlank() }
        }.getOrNull()

        return when {
            !docName.isNullOrBlank() && !providerLabel.isNullOrBlank() &&
                !docName.equals(providerLabel, ignoreCase = true) -> "$docName ($providerLabel)"
            !docName.isNullOrBlank() -> docName
            !providerLabel.isNullOrBlank() -> providerLabel
            authority == "com.termux.documents" -> "Termux"
            else -> authority.ifBlank { "SAF Storage" }
        }
    }

    /**
     * Builds an unrestricted `ACTION_OPEN_DOCUMENT_TREE` intent pinned to Android's system
     * DocumentsUI (never Prism's own picker) so users can choose OTG drives, Termux home,
     * or any third-party app DocumentsProvider.
     */
    fun buildAnyDocumentTreeIntent(context: Context): Intent {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        runCatching {
            val pm = context.packageManager
            val candidates = pm.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo }
                .filter { it.packageName != context.packageName }

            val preferred = candidates.firstOrNull {
                it.packageName == "com.android.documentsui" ||
                    it.packageName == "com.google.android.documentsui"
            } ?: candidates.firstOrNull {
                (it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            } ?: candidates.firstOrNull()

            if (preferred != null) {
                intent.setClassName(preferred.packageName, preferred.name)
            }
        }
        return intent
    }
}
