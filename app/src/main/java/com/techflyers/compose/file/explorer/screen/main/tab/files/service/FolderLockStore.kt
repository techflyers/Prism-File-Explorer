package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import android.content.Context
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.common.toFormattedSize
import kotlinx.serialization.Serializable
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class FolderLockType { PIN, PATTERN }

@Serializable
data class FolderLockEntry(
    val path: String,
    val salt: String,
    val hash: String,
    val type: FolderLockType,
    val isEncrypted: Boolean = false,
    val autoEncryptedBySize: Boolean = false,
    val folderSizeBytes: Long = 0L,
    val encryptedFileCount: Int = 0,
    // Entries saved before this field read back as 1 (older builds stored 0 when re-saving them); 0 and 1 both mean the legacy format.
    val version: Int = 1
)

@Serializable
internal data class FolderLockDiskMeta(
    val salt: String,
    val hash: String,
    val type: FolderLockType,
    val isEncrypted: Boolean = false,
    val autoEncryptedBySize: Boolean = false,
    val folderSizeBytes: Long = 0L,
    val encryptedFileCount: Int = 0,
    val version: Int = FolderLockStore.CURRENT_VERSION
)

object FolderLockStore {
    private const val PREFS = "folder_lock_prefs"
    private const val KEY = "locks"
    const val AUTO_ENCRYPT_THRESHOLD_BYTES = 100L * 1024L * 1024L // 100 MB
    private const val ENCRYPT_HEADER_MAGIC = "PRISM_LOCK_ENC_V1!" // 18 bytes
    private const val ENCRYPT_BLOCK_SIZE = 65536 // 64 KB fast in-place AES-256-CTR block
    private const val CREATED_NOMEDIA_MARKER = ".prism_lock_nomedia"
    const val LOCK_META_FILE = ".prism_lock_meta"
    private const val ENCRYPT_HEADER_MAGIC_V2 = "PRISM_LOCK_ENC_V2"
    private const val IV_SIZE = 16
    private const val PBKDF2_ITERATIONS = 100_000
    private const val STREAM_BUFFER = 64 * 1024
    private const val TMP_SUFFIX = ".prismlock.tmp"
    private const val NEGATIVE_CACHE_TTL_MS = 3_000L
    const val CURRENT_VERSION = 2

    private val sessionUnlocked = ConcurrentHashMap.newKeySet<String>()
    private val sessionSecrets = ConcurrentHashMap<String, String>()
    private val negativeMetaCheckMs = ConcurrentHashMap<String, Long>()
    private val prefsLock = Any()

    fun isLocked(path: String): Boolean {
        val entry = matchingLock(path) ?: return false
        return !sessionUnlocked.contains(entry.path)
    }

    fun hasLock(path: String): Boolean = matchingLock(path) != null

    fun isFolderEncrypted(path: String): Boolean = matchingLock(path)?.isEncrypted == true

    fun matchingLock(path: String): FolderLockEntry? {
        val normalized = path.trimEnd('/')
        if (normalized.isEmpty()) return null
        val fromPrefs = load().firstOrNull { lock ->
            val lockNorm = lock.path.trimEnd('/')
            normalized == lockNorm || normalized.startsWith("$lockNorm/")
        }
        if (fromPrefs != null) {
            // Backfill disk metadata for pre-existing locks so a future reinstall still recognizes them.
            if (!File(fromPrefs.path, LOCK_META_FILE).isFile) {
                writeDiskMeta(File(fromPrefs.path), fromPrefs)
            }
            return fromPrefs
        }
        val discovered = discoverDiskLock(normalized) ?: return null
        adoptDiskEntry(discovered)
        return discovered
    }

    fun calculateFolderSize(path: String): Long {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) return 0L
        var total = 0L
        runCatching {
            dir.walkTopDown().maxDepth(12).onFail { _, _ -> }.forEach { f ->
                if (f.isFile && f.name != ".nomedia" && f.name != CREATED_NOMEDIA_MARKER && f.name != LOCK_META_FILE) {
                    total += f.length()
                }
            }
        }
        return total
    }

    fun shouldAutoEncrypt(folderSizeBytes: Long): Boolean {
        val prefs = com.techflyers.compose.file.explorer.App.globalClass.preferencesManager
        return prefs.autoEncryptLargeFolders && folderSizeBytes >= AUTO_ENCRYPT_THRESHOLD_BYTES
    }

    fun lock(
        path: String,
        secret: String,
        type: FolderLockType,
        encryptContents: Boolean? = null,
        precomputedSizeBytes: Long? = null
    ): FolderLockEntry {
        val normalized = path.trimEnd('/')
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()
        val prefs = com.techflyers.compose.file.explorer.App.globalClass.preferencesManager
        val folderSize = precomputedSizeBytes ?: calculateFolderSize(normalized)
        val autoEncrypted = prefs.autoEncryptLargeFolders && folderSize >= AUTO_ENCRYPT_THRESHOLD_BYTES
        val shouldEncrypt = encryptContents ?: (prefs.encryptLockedFolders || autoEncrypted)

        var encryptedCount = 0
        if (shouldEncrypt) {
            encryptedCount = encryptDirectoryContents(File(normalized), secret, salt, CURRENT_VERSION)
        }

        val entry = FolderLockEntry(
            path = normalized,
            salt = salt,
            hash = hashV2(secret, salt),
            type = type,
            isEncrypted = shouldEncrypt,
            autoEncryptedBySize = autoEncrypted && shouldEncrypt,
            folderSizeBytes = folderSize,
            encryptedFileCount = encryptedCount,
            version = CURRENT_VERSION
        )
        val next = load().filter { it.path.trimEnd('/') != normalized } + entry
        save(next)
        writeDiskMeta(File(normalized), entry)
        negativeMetaCheckMs.clear()
        sessionUnlocked.remove(normalized)
        sessionSecrets.remove(normalized)
        return entry
    }

    fun unlock(path: String, secret: String): Boolean {
        val entry = matchingLock(path) ?: return false
        if (!verify(entry, secret)) return false
        if (entry.isEncrypted) {
            decryptDirectoryContents(File(entry.path), secret, entry.salt, entry.version)
        }
        sessionUnlocked.add(entry.path)
        sessionSecrets[entry.path] = secret
        return true
    }

    fun relockSession(path: String): Boolean {
        val entry = matchingLock(path) ?: return false
        val secret = sessionSecrets[entry.path]
        if (entry.isEncrypted && secret != null) {
            // v1 entries keep the v1 format so their stored salt/hash still match.
            encryptDirectoryContents(File(entry.path), secret, entry.salt, entry.version)
        }
        writeDiskMeta(File(entry.path), entry)
        sessionUnlocked.remove(entry.path)
        return true
    }

    fun verifyAnyLock(secret: String): Boolean {
        val locks = load()
        if (locks.isEmpty()) return true
        return locks.any { verify(it, secret) }
    }

    fun remove(path: String, secret: String? = null) {
        val normalized = path.trimEnd('/')
        val existing = matchingLock(normalized)
        if (existing != null && existing.isEncrypted) {
            val effectiveSecret = secret ?: sessionSecrets[existing.path]
            if (effectiveSecret != null) {
                decryptDirectoryContents(File(existing.path), effectiveSecret, existing.salt, existing.version)
            }
        }
        deleteDiskMeta(File(existing?.path ?: normalized))
        save(load().filter { it.path.trimEnd('/') != normalized && it.path.trimEnd('/') != existing?.path?.trimEnd('/') })
        negativeMetaCheckMs.clear()
        sessionUnlocked.remove(normalized)
        existing?.let { sessionUnlocked.remove(it.path) }
        sessionSecrets.remove(normalized)
        existing?.let { sessionSecrets.remove(it.path) }
    }

    fun reset(secret: String? = null) {
        val locks = load()
        for (entry in locks) {
            if (entry.isEncrypted) {
                val effectiveSecret = secret?.takeIf { verify(entry, it) }
                    ?: sessionSecrets[entry.path]
                if (effectiveSecret != null) {
                    decryptDirectoryContents(File(entry.path), effectiveSecret, entry.salt, entry.version)
                }
            }
            deleteDiskMeta(File(entry.path))
        }
        save(emptyList())
        negativeMetaCheckMs.clear()
        sessionUnlocked.clear()
        sessionSecrets.clear()
    }

    fun hasAnyLocks(): Boolean = load().isNotEmpty()

    fun getStatusSummary(): String {
        val locks = load()
        if (locks.isEmpty()) return "No folders are currently locked"
        val encCount = locks.count { it.isEncrypted }
        val unlockedCount = locks.count { sessionUnlocked.contains(it.path) }
        return "${locks.size} locked folder(s) • $encCount AES-256 encrypted • $unlockedCount unlocked in session"
    }

    fun getFolderSecurityBadgeText(path: String): String? {
        val entry = matchingLock(path) ?: return null
        val isCurrentlyUnlocked = sessionUnlocked.contains(entry.path)
        return when {
            entry.isEncrypted && isCurrentlyUnlocked -> "🔓 Unlocked (AES-256 Encrypted)"
            entry.isEncrypted && !isCurrentlyUnlocked -> "🔒 Encrypted & Locked"
            !entry.isEncrypted && isCurrentlyUnlocked -> "🔓 Unlocked"
            else -> "🔒 Locked"
        }
    }

    fun getDetailedFolderSecurityStatus(path: String): String {
        val entry = matchingLock(path) ?: return "Unlocked (Standard folder access)"
        val isCurrentlyUnlocked = sessionUnlocked.contains(entry.path)
        val accessPart = if (isCurrentlyUnlocked) {
            "Unlocked for current session"
        } else {
            "Locked (${entry.type.name} required)"
        }
        val encPart = if (entry.isEncrypted) {
            val autoNote = if (entry.autoEncryptedBySize) " [Auto-encrypted ≥ 100 MB]" else ""
            "AES-256 Encrypted — Protected from external apps$autoNote"
        } else {
            "App-Lock Only (Not encrypted)"
        }
        val sizePart = if (entry.folderSizeBytes > 0L) " • ${entry.folderSizeBytes.toFormattedSize()}" else ""
        return "$accessPart • $encPart$sizePart"
    }

    private fun deriveAesKeyAndIv(secret: String, salt: String): Pair<SecretKeySpec, IvParameterSpec> {
        val keyBytes = MessageDigest.getInstance("SHA-256")
            .digest(("PRISM_AES_KEY:$secret:$salt").toByteArray(Charsets.UTF_8))
        val ivBytes = MessageDigest.getInstance("MD5")
            .digest(("PRISM_AES_IV:$salt:$secret").toByteArray(Charsets.UTF_8))
        return SecretKeySpec(keyBytes, "AES") to IvParameterSpec(ivBytes)
    }

    private fun encryptDirectoryContents(directory: File, secret: String, salt: String, version: Int): Int {
        if (!directory.exists() || !directory.isDirectory) return 0
        var count = 0
        val encryptOne: (File) -> Boolean = if (version >= 2) {
            val key = deriveKeyV2(secret, salt);
            { encryptFileV2(it, key) }
        } else {
            val (keySpec, ivSpec) = deriveAesKeyAndIv(secret, salt)
            val magicBytes = ENCRYPT_HEADER_MAGIC.toByteArray(Charsets.UTF_8);
            { encryptSingleFile(it, keySpec, ivSpec, magicBytes) }
        }

        runCatching {
            val nomedia = File(directory, ".nomedia")
            val marker = File(directory, CREATED_NOMEDIA_MARKER)
            if (!nomedia.exists()) {
                if (nomedia.createNewFile()) {
                    marker.createNewFile()
                }
            }
        }

        runCatching {
            lockableFiles(directory).forEach { file ->
                if (encryptOne(file)) count++
            }
        }
        return count
    }

    private fun decryptDirectoryContents(directory: File, secret: String, salt: String, version: Int): Int {
        if (!directory.exists() || !directory.isDirectory) return 0
        var count = 0
        val decryptOne: (File) -> Boolean = if (version >= 2) {
            val key = deriveKeyV2(secret, salt);
            { decryptFileV2(it, key) }
        } else {
            val (keySpec, ivSpec) = deriveAesKeyAndIv(secret, salt)
            val magicBytes = ENCRYPT_HEADER_MAGIC.toByteArray(Charsets.UTF_8);
            { decryptSingleFile(it, keySpec, ivSpec, magicBytes) }
        }

        runCatching {
            val nomedia = File(directory, ".nomedia")
            val marker = File(directory, CREATED_NOMEDIA_MARKER)
            if (marker.exists()) {
                nomedia.delete()
                marker.delete()
            }
        }

        runCatching {
            lockableFiles(directory).forEach { file ->
                if (decryptOne(file)) count++
            }
        }
        return count
    }

    // Listed up front so temp files created while processing are never walked.
    private fun lockableFiles(directory: File): List<File> =
        directory.walkTopDown().maxDepth(12).onFail { _, _ -> }.filter { file ->
            file.isFile &&
                file.canRead() &&
                file.canWrite() &&
                file.name != ".nomedia" &&
                file.name != CREATED_NOMEDIA_MARKER &&
                file.name != LOCK_META_FILE &&
                !file.name.endsWith(TMP_SUFFIX) &&
                file.length() > 0L
        }.toList()

    internal fun deriveKeyV2(secret: String, salt: String): SecretKeySpec =
        SecretKeySpec(pbkdf2(secret, "key:$salt"), "AES")

    private fun hashV2(secret: String, salt: String): String = pbkdf2(secret, "hash:$salt").toHex()

    private fun pbkdf2(secret: String, salt: String): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(secret.toCharArray(), salt.toByteArray(Charsets.UTF_8), PBKDF2_ITERATIONS, 256))
            .encoded

    private fun verify(entry: FolderLockEntry, secret: String): Boolean =
        if (entry.version >= 2) {
            MessageDigest.isEqual(entry.hash.toByteArray(), hashV2(secret, entry.salt).toByteArray())
        } else {
            entry.hash == hash(secret, entry.salt)
        }

    /** Whole-file AES-256-CTR with a random per-file IV. Layout: magic | IV | ciphertext. */
    internal fun encryptFileV2(file: File, key: SecretKeySpec): Boolean {
        return try {
            if (hasHeader(file, ENCRYPT_HEADER_MAGIC_V2) || hasHeader(file, ENCRYPT_HEADER_MAGIC)) return true
            val iv = ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
            replaceAtomically(file) { out ->
                out.write(ENCRYPT_HEADER_MAGIC_V2.toByteArray(Charsets.UTF_8))
                out.write(iv)
                CipherInputStream(file.inputStream(), cipher).use { it.copyTo(out, STREAM_BUFFER) }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun decryptFileV2(file: File, key: SecretKeySpec): Boolean {
        return try {
            if (!hasHeader(file, ENCRYPT_HEADER_MAGIC_V2)) return false
            replaceAtomically(file) { out ->
                DataInputStream(file.inputStream()).use { input ->
                    input.readFully(ByteArray(ENCRYPT_HEADER_MAGIC_V2.length))
                    val iv = ByteArray(IV_SIZE).also { input.readFully(it) }
                    val cipher = Cipher.getInstance("AES/CTR/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv))
                    CipherInputStream(input, cipher).copyTo(out, STREAM_BUFFER)
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun hasHeader(file: File, magic: String): Boolean {
        val bytes = magic.toByteArray(Charsets.UTF_8)
        if (file.length() < bytes.size) return false
        val buf = ByteArray(bytes.size)
        RandomAccessFile(file, "r").use { it.readFully(buf) }
        return buf.contentEquals(bytes)
    }

    /** Writes to a temp file in the same folder, fsyncs, then renames over the original, keeping its mtime. */
    private fun replaceAtomically(file: File, write: (OutputStream) -> Unit) {
        val mtime = file.lastModified()
        val tmp = File(file.parentFile, ".${file.name}$TMP_SUFFIX")
        try {
            FileOutputStream(tmp).use { fos ->
                val out = fos.buffered(STREAM_BUFFER)
                write(out)
                out.flush()
                fos.fd.sync()
            }
            if (!tmp.renameTo(file)) throw IOException("rename failed for ${file.path}")
            file.setLastModified(mtime)
        } finally {
            tmp.delete()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun encryptSingleFile(
        file: File,
        keySpec: SecretKeySpec,
        ivSpec: IvParameterSpec,
        magicBytes: ByteArray
    ): Boolean {
        return try {
            val originalMtime = file.lastModified()
            RandomAccessFile(file, "rw").use { raf ->
                val len = raf.length()
                if (len <= 0L) return false
                // Check if already encrypted
                if (len >= magicBytes.size) {
                    val checkBuf = ByteArray(magicBytes.size)
                    raf.seek(0)
                    raf.readFully(checkBuf)
                    if (checkBuf.contentEquals(magicBytes)) {
                        return true
                    }
                }
                val blockLen = minOf(len, ENCRYPT_BLOCK_SIZE.toLong()).toInt()
                val plainBlock = ByteArray(blockLen)
                raf.seek(0)
                raf.readFully(plainBlock)

                val cipher = Cipher.getInstance("AES/CTR/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
                val encryptedBlock = cipher.doFinal(plainBlock)

                // Store displaced tail (first magicBytes.size bytes of encryptedBlock are replaced by magicBytes at offset 0,
                // and those displaced encrypted bytes are appended at the end of the file so no external app can parse the header)
                val displacedLen = minOf(magicBytes.size, encryptedBlock.size)
                val displacedBytes = encryptedBlock.copyOfRange(0, displacedLen)
                System.arraycopy(magicBytes, 0, encryptedBlock, 0, displacedLen)

                // Append displaced bytes and sync before overwriting the head, so a crash never loses data.
                raf.seek(len)
                raf.write(displacedBytes)
                raf.fd.sync()
                raf.seek(0)
                raf.write(encryptedBlock)
            }
            file.setLastModified(originalMtime)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun decryptSingleFile(
        file: File,
        keySpec: SecretKeySpec,
        ivSpec: IvParameterSpec,
        magicBytes: ByteArray
    ): Boolean {
        return try {
            val originalMtime = file.lastModified()
            RandomAccessFile(file, "rw").use { raf ->
                val totalLen = raf.length()
                if (totalLen <= magicBytes.size) return false

                val checkLen = minOf(magicBytes.size.toLong(), totalLen / 2).toInt()
                val headerCheck = ByteArray(checkLen)
                raf.seek(0)
                raf.readFully(headerCheck)
                for (i in 0 until checkLen) {
                    if (headerCheck[i] != magicBytes[i]) return false
                }

                val origLen = totalLen - checkLen
                val blockLen = minOf(origLen, ENCRYPT_BLOCK_SIZE.toLong()).toInt()
                val encryptedBlock = ByteArray(blockLen)
                raf.seek(0)
                raf.readFully(encryptedBlock)

                val displacedBytes = ByteArray(checkLen)
                raf.seek(origLen)
                raf.readFully(displacedBytes)
                System.arraycopy(displacedBytes, 0, encryptedBlock, 0, checkLen)

                val cipher = Cipher.getInstance("AES/CTR/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
                val plainBlock = cipher.doFinal(encryptedBlock)

                raf.seek(0)
                raf.write(plainBlock)
                raf.setLength(origLen)
            }
            file.setLastModified(originalMtime)
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun writeDiskMeta(directory: File, entry: FolderLockEntry) {
        if (!directory.isDirectory) return
        val meta = FolderLockDiskMeta(
            salt = entry.salt,
            hash = entry.hash,
            type = entry.type,
            isEncrypted = entry.isEncrypted,
            autoEncryptedBySize = entry.autoEncryptedBySize,
            folderSizeBytes = entry.folderSizeBytes,
            encryptedFileCount = entry.encryptedFileCount,
            version = entry.version
        )
        runCatching {
            val target = File(directory, LOCK_META_FILE)
            val tmp = File(directory, ".$LOCK_META_FILE$TMP_SUFFIX")
            tmp.writeText(appJson.encodeToString(meta))
            if (!tmp.renameTo(target)) {
                target.writeText(appJson.encodeToString(meta))
                tmp.delete()
            }
        }
    }

    internal fun readDiskMeta(directory: File): FolderLockEntry? {
        val metaFile = File(directory, LOCK_META_FILE)
        if (!metaFile.isFile) return null
        return runCatching {
            val meta = appJson.decodeFromString<FolderLockDiskMeta>(metaFile.readText())
            FolderLockEntry(
                path = directory.absolutePath.trimEnd('/'),
                salt = meta.salt,
                hash = meta.hash,
                type = meta.type,
                isEncrypted = meta.isEncrypted,
                autoEncryptedBySize = meta.autoEncryptedBySize,
                folderSizeBytes = meta.folderSizeBytes,
                encryptedFileCount = meta.encryptedFileCount,
                version = meta.version
            )
        }.getOrNull()
    }

    internal fun discoverDiskLock(path: String): FolderLockEntry? {
        val normalized = path.trimEnd('/')
        if (normalized.isEmpty()) return null
        val now = System.currentTimeMillis()
        negativeMetaCheckMs[normalized]?.let { lastChecked ->
            if (now - lastChecked < NEGATIVE_CACHE_TTL_MS) return null
        }

        var cursor: File? = File(normalized)
        while (cursor != null) {
            val cursorPath = cursor.absolutePath.trimEnd('/')
            if (cursorPath.isEmpty()) break
            if (cursor.isDirectory) {
                val found = readDiskMeta(cursor)
                if (found != null) {
                    negativeMetaCheckMs.remove(normalized)
                    return found
                }
            }
            cursor = cursor.parentFile
        }
        negativeMetaCheckMs[normalized] = now
        return null
    }

    private fun deleteDiskMeta(directory: File) {
        runCatching { File(directory, LOCK_META_FILE).delete() }
    }

    private fun adoptDiskEntry(entry: FolderLockEntry) = synchronized(prefsLock) {
        val current = load()
        val norm = entry.path.trimEnd('/')
        if (current.any { it.path.trimEnd('/') == norm }) return@synchronized
        save(current + entry)
    }

    private fun load(): List<FolderLockEntry> = synchronized(prefsLock) {
        val json = globalPrefs().getString(KEY, "[]") ?: "[]"
        return try {
            appJson.decodeFromString<List<FolderLockEntry>>(json)
        } catch (_: Exception) {
            // Keep the unreadable text: the next save would otherwise erase the only record of how to unlock.
            if (!globalPrefs().contains("${KEY}_unreadable")) globalPrefs().edit().putString("${KEY}_unreadable", json).apply()
            emptyList()
        }
    }

    private fun save(entries: List<FolderLockEntry>) = synchronized(prefsLock) {
        globalPrefs().edit().putString(KEY, appJson.encodeToString(entries)).apply()
    }

    private fun globalPrefs() =
        com.techflyers.compose.file.explorer.App.globalClass
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun hash(secret: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest((secret + salt).toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
