package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import android.content.Context
import com.techflyers.compose.file.explorer.common.appJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class VaultFileRecord(
    val id: String,
    val originalName: String,
    val originalPath: String,
    val scrambledPath: String,
    val size: Long,
    val lockedAt: String,
    val isInPlace: Boolean,
    val isFolder: Boolean
)

object VaultService {
    // Legacy format: first 8 KB XOR-scrambled, rest plaintext. Read-only, kept so old files still unlock.
    private const val MAGIC_TAG = "NFILE_VAULT_V1"
    // V2 layout: MAGIC_V2 | salt(16) | iv(16) | AES-256-CTR( metaLen(4) | metaJson | fileData )
    private const val MAGIC_V2 = "NFILE_VAULT_V2"
    private const val SCRAMBLE_SIZE = 8192 // 8 KB, legacy only
    private const val SALT_LEN = 16
    private const val IV_LEN = 16
    private const val PBKDF2_ITERATIONS = 100_000
    private const val MAX_META_LEN = 1 shl 20
    private const val BUFFER_SIZE = 64 * 1024

    fun isPasswordSet(context: Context): Boolean {
        val prefs = context.getSharedPreferences("vault_prefs", Context.MODE_PRIVATE)
        return prefs.contains("vault_password_hash")
    }

    fun setPassword(context: Context, pin: String) {
        val prefs = context.getSharedPreferences("vault_prefs", Context.MODE_PRIVATE)
        val salt = System.currentTimeMillis().toString()
        val saltedPassword = pin + salt
        val hash = sha256(saltedPassword)
        prefs.edit()
            .putString("vault_salt", salt)
            .putString("vault_password_hash", hash)
            .apply()
    }

    fun verifyPassword(context: Context, pin: String): Boolean {
        val prefs = context.getSharedPreferences("vault_prefs", Context.MODE_PRIVATE)
        val salt = prefs.getString("vault_salt", null) ?: return false
        val hash = prefs.getString("vault_password_hash", null) ?: return false
        val checkHash = sha256(pin + salt)
        return hash == checkHash
    }

    fun resetVault(context: Context) {
        val prefs = context.getSharedPreferences("vault_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        try {
            getVaultDir(context).deleteRecursively()
        } catch (_: Exception) {}
    }

    fun getVaultDir(context: Context): File {
        val vaultDir = File(context.filesDir, "vault")
        if (!vaultDir.exists()) {
            vaultDir.mkdirs()
        }
        return vaultDir
    }

    private fun getMetadataFile(context: Context): File {
        return File(getVaultDir(context), "metadata.json")
    }

    fun loadRecords(context: Context): List<VaultFileRecord> {
        val file = getMetadataFile(context)
        if (!file.exists()) return emptyList()
        return try {
            val json = file.readText(Charsets.UTF_8)
            appJson.decodeFromString<List<VaultFileRecord>>(json)
        } catch (e: Exception) {
            // Keep the unreadable list: the next save would otherwise overwrite it.
            val backup = File(file.path + ".unreadable")
            if (!backup.exists()) runCatching { file.copyTo(backup) }
            emptyList()
        }
    }

    fun saveRecords(context: Context, records: List<VaultFileRecord>) {
        val file = getMetadataFile(context)
        try {
            val json = appJson.encodeToString(records)
            file.writeText(json, Charsets.UTF_8)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun sha256Bytes(input: String): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(input.toByteArray(Charsets.UTF_8))
    }

    private fun sha256(input: String): String {
        val digest = sha256Bytes(input)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun deriveKey(password: String, length: Int): ByteArray {
        val hash = sha256Bytes(password)
        val key = ByteArray(length)
        for (i in 0 until length) {
            val h = hash[i % hash.size].toInt() and 0xFF
            key[i] = (h xor (i and 0xFF)).toByte()
        }
        return key
    }

    private fun xorBytes(bytes: ByteArray, key: ByteArray): ByteArray {
        val result = ByteArray(bytes.size)
        for (i in bytes.indices) {
            result[i] = (bytes[i].toInt() xor key[i % key.size].toInt()).toByte()
        }
        return result
    }

    private fun aesCipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(mode, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
        }
    }

    /** Writes to a sibling temp file, fsyncs, then renames over [dest] so [dest] is never half-written. */
    internal fun writeAtomically(dest: File, block: (OutputStream) -> Unit) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                val out = BufferedOutputStream(fos, BUFFER_SIZE)
                block(out)
                out.flush()
                fos.fd.sync()
            }
            if (!tmp.renameTo(dest)) throw IOException("Could not move ${tmp.name} to ${dest.absolutePath}")
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }

    /** Streams [src] into an AES-CTR vault file at [dest] (V2 format). */
    internal fun encryptToVaultFile(src: File, dest: File, password: String, metadata: Map<String, Any?>) {
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val metaJson = JsonObject(metadata.mapValues { (_, v) ->
            when (v) {
                null -> JsonNull
                is Number -> JsonPrimitive(v)
                is Boolean -> JsonPrimitive(v)
                else -> JsonPrimitive(v.toString())
            }
        })
        val metaBytes = metaJson.toString().toByteArray(Charsets.UTF_8)
        val cipher = aesCipher(Cipher.ENCRYPT_MODE, password, salt, iv)
        writeAtomically(dest) { out ->
            out.write(MAGIC_V2.toByteArray(Charsets.UTF_8))
            out.write(salt)
            out.write(iv)
            // Not closed here: closing would close the underlying file stream before fsync.
            val enc = DataOutputStream(CipherOutputStream(NonClosingOutputStream(out), cipher))
            enc.writeInt(metaBytes.size)
            enc.write(metaBytes)
            src.inputStream().use { it.copyTo(enc, BUFFER_SIZE) }
            enc.close() // flushes the final cipher block
        }
    }

    /**
     * Opens a vault file in either format and returns its metadata plus a stream of the
     * plaintext payload. Caller must close the stream.
     */
    internal fun openVaultFile(src: File, password: String): Pair<Map<*, *>, InputStream> {
        val raw = DataInputStream(BufferedInputStream(FileInputStream(src), BUFFER_SIZE))
        try {
            val magicBytes = ByteArray(MAGIC_TAG.length)
            try { raw.readFully(magicBytes) } catch (e: EOFException) {
                throw Exception("Invalid vault file format (Too short)")
            }
            when (String(magicBytes, Charsets.UTF_8)) {
                MAGIC_V2 -> {
                    val salt = ByteArray(SALT_LEN).also { raw.readFully(it) }
                    val iv = ByteArray(IV_LEN).also { raw.readFully(it) }
                    val dec = DataInputStream(CipherInputStream(raw, aesCipher(Cipher.DECRYPT_MODE, password, salt, iv)))
                    val metaLen = dec.readInt()
                    if (metaLen !in 1..MAX_META_LEN) throw Exception("Wrong password or corrupted vault file")
                    val meta = ByteArray(metaLen).also { dec.readFully(it) }
                    return parseMeta(meta) to dec
                }
                MAGIC_TAG -> {
                    val metaLen = raw.readInt()
                    if (metaLen !in 1..MAX_META_LEN) throw Exception("Invalid vault file format (Corrupted header)")
                    val obfMeta = ByteArray(metaLen).also { raw.readFully(it) }
                    val metadata = parseMeta(xorBytes(obfMeta, deriveKey(password, metaLen)))
                    val originalSize = (metadata["size"] as Number).toLong()
                    val scrambleLen = minOf(SCRAMBLE_SIZE.toLong(), originalSize).toInt()
                    val sig = ByteArray(scrambleLen)
                    try { raw.readFully(sig) } catch (e: EOFException) {
                        throw Exception("Invalid vault file format (Corrupted payload)")
                    }
                    val plainSig = xorBytes(sig, deriveKey(password, scrambleLen))
                    return metadata to SequenceInputStream(ByteArrayInputStream(plainSig), raw)
                }
                else -> throw Exception("Invalid vault file format (Magic tag mismatch)")
            }
        } catch (e: Throwable) {
            raw.close()
            throw e
        }
    }

    private fun parseMeta(bytes: ByteArray): Map<*, *> = try {
        // Flat map with numbers as Double, the same shape the previous reader returned.
        appJson.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
            .mapValues { (_, v) ->
                val p = v as? JsonPrimitive
                when {
                    p == null || p is JsonNull -> null
                    p.isString -> p.content
                    else -> p.booleanOrNull ?: p.doubleOrNull
                }
            }
            .takeIf { it["size"] is Number }
            ?: throw IllegalStateException()
    } catch (e: Exception) {
        throw Exception("Wrong password or corrupted vault file")
    }

    private class NonClosingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }

    private fun buildMetadata(name: String, path: String, size: Long, timestamp: String, isFolder: Boolean) =
        mapOf(
            "name" to name,
            "path" to path,
            "size" to size,
            "timestamp" to timestamp,
            "isFolder" to isFolder
        )

    fun lockFile(
        context: Context,
        file: File,
        password: CharSequence,
        inPlace: Boolean,
        customName: String? = null,
        customPath: String? = null,
        isFolder: Boolean = false
    ): VaultFileRecord {
        if (!file.exists()) {
            throw FileNotFoundException("File does not exist: ${file.absolutePath}")
        }

        val originalPath = customPath ?: file.absolutePath
        val originalName = customName ?: file.name
        val size = file.length()
        val uniqueId = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}"

        val scrambledPath = if (inPlace) {
            val parent = if (isFolder) originalPath else file.parent ?: ""
            File(parent, ".vault_$uniqueId.nfv").absolutePath
        } else {
            File(getVaultDir(context), "vault_$uniqueId.nfv").absolutePath
        }

        encryptToVaultFile(
            file,
            File(scrambledPath),
            password.toString(),
            buildMetadata(originalName, originalPath, size, uniqueId, isFolder)
        )

        // Delete original file only after the encrypted copy is safely on disk
        file.delete()

        val record = VaultFileRecord(
            id = uniqueId,
            originalName = originalName,
            originalPath = originalPath,
            scrambledPath = scrambledPath,
            size = size,
            lockedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US).format(Date()),
            isInPlace = inPlace,
            isFolder = isFolder
        )

        val records = loadRecords(context).toMutableList()
        records.add(record)
        saveRecords(context, records)

        return record
    }

    fun unlockFile(
        context: Context,
        record: VaultFileRecord,
        password: CharSequence
    ): File {
        val scrambledFile = File(record.scrambledPath)
        if (!scrambledFile.exists()) {
            throw FileNotFoundException("Scrambled vault file not found: ${record.scrambledPath}")
        }

        val originalFile = File(record.originalPath)
        openVaultFile(scrambledFile, password.toString()).second.use { data ->
            if (record.isFolder) {
                unzip(data, originalFile.parentFile ?: File("/"))
            } else {
                writeAtomically(originalFile) { out -> data.copyTo(out, BUFFER_SIZE) }
            }
        }

        scrambledFile.delete()

        val records = loadRecords(context).toMutableList()
        records.removeAll { it.id == record.id }
        saveRecords(context, records)

        return originalFile
    }

    fun lockDirectory(
        context: Context,
        directory: File,
        password: CharSequence,
        inPlace: Boolean
    ): VaultFileRecord {
        if (!directory.exists()) {
            throw FileNotFoundException("Directory does not exist: ${directory.absolutePath}")
        }

        val originalPath = directory.absolutePath
        val originalName = directory.name

        // Zip recursively straight into a temporary file
        val tempZipFile = File(context.cacheDir, "temp_vault_zip_${System.currentTimeMillis()}.zip")

        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZipFile), BUFFER_SIZE)).use { zos ->
                zipDir(directory, directory, zos)
            }

            val record = lockFile(
                context = context,
                file = tempZipFile,
                password = password,
                inPlace = inPlace,
                customName = originalName,
                customPath = originalPath,
                isFolder = true
            )

            // Clean up original directory contents
            if (inPlace) {
                val children = directory.listFiles() ?: emptyArray()
                for (child in children) {
                    if (child.absolutePath != record.scrambledPath) {
                        child.deleteRecursively()
                    }
                }
            } else {
                directory.deleteRecursively()
            }

            return record
        } finally {
            if (tempZipFile.exists()) {
                tempZipFile.delete()
            }
        }
    }

    fun decryptTemporary(
        context: Context,
        record: VaultFileRecord,
        password: CharSequence
    ): File {
        val scrambledFile = File(record.scrambledPath)
        if (!scrambledFile.exists()) {
            throw FileNotFoundException("Scrambled vault file not found")
        }

        val extension = if (record.isFolder) ".zip" else ""
        val tempFilePath = File(context.cacheDir, "temp_vault_${record.id}_${record.originalName}$extension")

        // If this temp file already exists and has unsaved edits on disk, sync them first so we don't clobber edits
        if (tempFilePath.exists() && !record.isFolder) {
            syncTempFileIfNeeded(context, tempFilePath)
        }
        openVaultFile(scrambledFile, password.toString()).second.use { data ->
            writeAtomically(tempFilePath) { out -> data.copyTo(out, BUFFER_SIZE) }
        }
        tempFilePath.setWritable(true)
        lastActivePassword = password.toString()
        val session = ActiveVaultTempSession(
            recordId = record.id,
            password = password.toString(),
            lastSyncedMtime = tempFilePath.lastModified(),
            lastSyncedSize = tempFilePath.length()
        )
        activeTempSessions[tempFilePath.absolutePath] = session
        runCatching { activeTempSessions[tempFilePath.canonicalPath] = session }
        return tempFilePath
    }

    private data class ActiveVaultTempSession(
        val recordId: String,
        val password: String,
        var lastSyncedMtime: Long,
        var lastSyncedSize: Long
    )

    @Volatile
    var lastActivePassword: String = ""

    private val activeTempSessions = java.util.concurrent.ConcurrentHashMap<String, ActiveVaultTempSession>()

    fun isVaultTempFile(file: File): Boolean {
        return file.name.startsWith("temp_vault_") ||
                activeTempSessions.containsKey(file.absolutePath) ||
                runCatching { activeTempSessions.containsKey(file.canonicalPath) }.getOrDefault(false)
    }

    /**
     * Re-encrypts a modified temporary vault file back into its scrambled vault storage
     * without deleting the temporary file so open editors can continue saving seamlessly.
     */
    @Synchronized
    fun syncTempFileIfNeeded(context: Context, file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val session = activeTempSessions[file.absolutePath]
            ?: runCatching { activeTempSessions[file.canonicalPath] }.getOrNull()
            ?: run {
                if (!file.name.startsWith("temp_vault_")) return false
                val afterPrefix = file.name.removePrefix("temp_vault_")
                val recId = afterPrefix.substringBefore("_", "")
                val pwd = lastActivePassword
                if (recId.isEmpty() || pwd.isEmpty()) return false
                ActiveVaultTempSession(recId, pwd, -1L, -1L).also {
                    activeTempSessions[file.absolutePath] = it
                }
            }

        val currentMtime = file.lastModified()
        val currentSize = file.length()
        if (session.lastSyncedMtime == currentMtime && session.lastSyncedSize == currentSize) {
            return false
        }

        val records = loadRecords(context).toMutableList()
        val recordIndex = records.indexOfFirst { it.id == session.recordId }
        if (recordIndex == -1) return false
        val record = records[recordIndex]
        if (record.isFolder) return false

        return try {
            val size = file.length()
            encryptToVaultFile(
                file,
                File(record.scrambledPath),
                session.password,
                buildMetadata(record.originalName, record.originalPath, size, record.id, record.isFolder)
            )

            records[recordIndex] = record.copy(size = size)
            saveRecords(context, records)

            session.lastSyncedMtime = file.lastModified()
            session.lastSyncedSize = file.length()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun syncAllModifiedTempFiles(context: Context): Boolean {
        var anySynced = false
        for ((path, _) in activeTempSessions) {
            val f = File(path)
            if (f.exists() && syncTempFileIfNeeded(context, f)) {
                anySynced = true
            }
        }
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith("temp_vault_")) {
                if (syncTempFileIfNeeded(context, f)) {
                    anySynced = true
                }
            }
        }
        return anySynced
    }

    private fun zipDir(rootDir: File, currentDir: File, zos: ZipOutputStream) {
        val files = currentDir.listFiles() ?: return
        for (file in files) {
            if (file.isDirectory) {
                zipDir(rootDir, file, zos)
            } else {
                val parentPath = rootDir.parentFile?.absolutePath ?: ""
                val relativePath = file.absolutePath.substring(parentPath.length + 1)
                val entry = ZipEntry(relativePath)
                zos.putNextEntry(entry)
                file.inputStream().use { input ->
                    input.copyTo(zos)
                }
                zos.closeEntry()
            }
        }
    }

    internal fun unzip(input: InputStream, destDir: File) {
        val root = destDir.canonicalFile
        ZipInputStream(input).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val file = File(root, entry.name).canonicalFile
                // Zip slip: an entry like "../../x" must not write outside destDir.
                if (file != root && !file.path.startsWith(root.path + File.separator)) {
                    throw SecurityException("Blocked zip entry outside folder: ${entry.name}")
                }
                if (entry.isDirectory) {
                    file.mkdirs()
                } else {
                    file.parentFile?.mkdirs()
                    file.outputStream().use { out ->
                        zis.copyTo(out)
                    }
                }
                entry = zis.nextEntry
            }
        }
    }
}
