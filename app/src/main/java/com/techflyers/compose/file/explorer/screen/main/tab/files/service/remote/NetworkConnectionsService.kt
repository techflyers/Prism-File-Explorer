package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.techflyers.compose.file.explorer.common.appJson
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object NetworkConnectionsService {
    private const val KEY_CONNECTIONS = "network_connections"
    private const val PREFS_NAME = "network_connections_prefs"
    private const val KEY_ALIAS = "prism_conn_pw"
    private const val ENC_PREFIX = "enc:v1:"
    private const val IV_LEN = 12

    fun getConnections(context: Context): List<NetworkConnectionModel> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val str = prefs.getString(KEY_CONNECTIONS, null) ?: return emptyList()
        val stored: List<NetworkConnectionModel> = try {
            appJson.decodeFromString<List<NetworkConnectionModel>>(str)
        } catch (e: Exception) {
            // Keep the unreadable text: the next save would otherwise overwrite it.
            if (!prefs.contains("${KEY_CONNECTIONS}_unreadable")) prefs.edit().putString("${KEY_CONNECTIONS}_unreadable", str).apply()
            emptyList()
        }
        val conns = stored.map { it.copy(password = decryptPassword(it.password)) }
        // Migrate legacy plaintext passwords right away.
        if (stored.any { it.password.isNotEmpty() && !it.password.startsWith(ENC_PREFIX) }) {
            writeConnections(context, conns)
        }
        return conns
    }

    private fun writeConnections(context: Context, conns: List<NetworkConnectionModel>) {
        val str = appJson.encodeToString(conns.map { it.copy(password = encryptPassword(it.password)) })
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CONNECTIONS, str).apply()
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encryptPassword(plain: String): String {
        if (plain.isEmpty()) return plain
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            ENC_PREFIX + Base64.encodeToString(cipher.iv + ct, Base64.NO_WRAP)
        } catch (e: Exception) {
            // falls back to plaintext (the pre-encryption behavior) if the Keystore is broken, so saving never crashes.
            plain
        }
    }

    private fun decryptPassword(stored: String): String {
        if (!stored.startsWith(ENC_PREFIX)) return stored // legacy plaintext
        return try {
            val data = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, data, 0, IV_LEN))
            String(cipher.doFinal(data, IV_LEN, data.size - IV_LEN), Charsets.UTF_8)
        } catch (e: Exception) {
            "" // key lost (e.g. restored from backup on another device): user must re-enter the password
        }
    }

    fun getConnectionById(context: Context, id: String): NetworkConnectionModel? {
        return getConnections(context).firstOrNull { it.id == id }
    }

    fun saveConnection(context: Context, conn: NetworkConnectionModel) {
        val current = getConnections(context).toMutableList()
        val index = current.indexOfFirst { it.id == conn.id }
        if (index >= 0) {
            current[index] = conn
            RemoteConnectionPool.release(conn.id)
        } else {
            current.add(conn)
        }
        writeConnections(context, current)
        notifyRootsChanged(context)
    }

    fun deleteConnection(context: Context, id: String) {
        val current = getConnections(context).toMutableList()
        current.removeAll { it.id == id }
        writeConnections(context, current)
        RemoteConnectionPool.release(id)
        notifyRootsChanged(context)
    }

    fun notifyRootsChanged(context: Context) {
        try {
            val rootsUri = android.provider.DocumentsContract.buildRootsUri("com.techflyers.compose.file.explorer.documents")
            context.contentResolver.notifyChange(rootsUri, null)
        } catch (_: Exception) {
        }
    }
}
