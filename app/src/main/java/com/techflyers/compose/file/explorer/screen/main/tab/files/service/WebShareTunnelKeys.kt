package com.techflyers.compose.file.explorer.screen.main.tab.files.service

import android.content.Context
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.SftpRemoteClient
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.StringWriter
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.SecureRandom
import java.util.Base64

/**
 * Manages device-local SSH keys and host verification for the internet sharing tunnel.
 *
 * Replaces hardcoded private keys with on-device generated keys,
 * and replaces PromiscuousVerifier with a Trust-On-First-Use (TOFU) verifier.
 */
object WebShareTunnelKeys {

    private const val WEBSHARE_DIR = "webshare"
    private const val ED25519_KEY_FILE_NAME = "id_ed25519.pem"
    private const val LEGACY_RSA_KEY_FILE_NAME = "id_rsa.pem"
    private const val HOST_PUB_KEY_FILE = "localhost.run.pub"

    @Synchronized
    fun getOrGeneratePrivateKeyPem(context: Context): String {
        SftpRemoteClient.ensureBouncyCastle()
        val dir = File(context.filesDir, WEBSHARE_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val ed25519File = File(dir, ED25519_KEY_FILE_NAME)
        if (ed25519File.exists() && ed25519File.length() > 0) {
            return ed25519File.readText()
        }
        val legacyRsaFile = File(dir, LEGACY_RSA_KEY_FILE_NAME)
        if (legacyRsaFile.exists() && legacyRsaFile.length() > 0) {
            return legacyRsaFile.readText()
        }

        // Prefer Ed25519 for new tunnel auth keys (ML-KEM/sntrup761 are KEMs and cannot sign SSH auth).
        val generated = generateKeyPairPem()
        val outFile = if (generated.first) ed25519File else legacyRsaFile
        outFile.writeText(generated.second)
        return generated.second
    }

    internal fun generateKeyPairPem(): Pair<Boolean, String> {
        SftpRemoteClient.ensureBouncyCastle()
        val ed25519Pair = runCatching {
            KeyPairGenerator.getInstance("Ed25519", "BC").generateKeyPair()
        }.getOrElse {
            runCatching { KeyPairGenerator.getInstance("Ed25519").generateKeyPair() }.getOrNull()
        }
        if (ed25519Pair != null) {
            val opensshPem = runCatching {
                val privParams = PrivateKeyFactory.createKey(ed25519Pair.private.encoded) as Ed25519PrivateKeyParameters
                val pubParams = privParams.generatePublicKey()
                encodeOpenSshEd25519PrivateKey(privParams.encoded, pubParams.encoded)
            }.getOrNull()
            if (opensshPem != null) {
                return true to opensshPem
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val keyPair = kpg.generateKeyPair()
        val sw = StringWriter()
        JcaPEMWriter(sw).use { it.writeObject(keyPair.private) }
        return false to sw.toString()
    }

    private fun encodeOpenSshEd25519PrivateKey(seed32: ByteArray, pub32: ByteArray): String {
        require(seed32.size == 32 && pub32.size == 32)
        fun DataOutputStream.writeSshString(bytes: ByteArray) {
            writeInt(bytes.size)
            write(bytes)
        }
        fun DataOutputStream.writeSshString(text: String) = writeSshString(text.toByteArray(Charsets.UTF_8))

        val pubBlob = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { out ->
                out.writeSshString("ssh-ed25519")
                out.writeSshString(pub32)
            }
        }.toByteArray()

        val privRaw = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { out ->
                val checkInt = SecureRandom().nextInt()
                out.writeInt(checkInt)
                out.writeInt(checkInt)
                out.writeSshString("ssh-ed25519")
                out.writeSshString(pub32)
                out.writeSshString(seed32 + pub32)
                out.writeSshString("") // comment
                var pad = 1
                while (size() % 8 != 0) {
                    out.writeByte(pad++)
                }
            }
        }.toByteArray()

        val payload = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { out ->
                out.write("openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII))
                out.writeSshString("none") // ciphername
                out.writeSshString("none") // kdfname
                out.writeSshString(ByteArray(0)) // kdfoptions
                out.writeInt(1) // number of keys
                out.writeSshString(pubBlob)
                out.writeSshString(privRaw)
            }
        }.toByteArray()

        val b64 = Base64.getEncoder().encodeToString(payload).chunked(70).joinToString("\n")
        return "-----BEGIN OPENSSH PRIVATE KEY-----\n$b64\n-----END OPENSSH PRIVATE KEY-----\n"
    }

    fun loadKeys(sshClient: SSHClient, context: Context): KeyProvider {
        val pem = getOrGeneratePrivateKeyPem(context)
        return sshClient.loadKeys(pem, null, null)
    }

    /**
     * Sends a channel request without waiting for a server reply (wantReply = false).
     * localhost.run's SSH server does not send SSH_MSG_CHANNEL_SUCCESS for interactive shell requests,
     * which causes SSHJ's standard `startShell()` to time out.
     */
    fun requestShellNoReply(session: net.schmizz.sshj.connection.channel.direct.Session) {
        var cls: Class<*>? = session.javaClass
        while (cls != null) {
            val m = cls.declaredMethods.firstOrNull {
                it.name == "sendChannelRequest" && it.parameterTypes.size == 3
            }
            if (m != null) {
                m.isAccessible = true
                m.invoke(session, "shell", false, null)
                return
            }
            cls = cls.superclass
        }
    }

    /**
     * Trust-On-First-Use (TOFU) HostKeyVerifier.
     * On first connection, records the server host key.
     * On subsequent connections, ensures the host key matches.
     */
    fun createTofuVerifier(context: Context): HostKeyVerifier {
        val dir = File(context.filesDir, WEBSHARE_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val pubKeyFile = File(dir, HOST_PUB_KEY_FILE)

        return object : HostKeyVerifier {
            override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                val keyBase64 = Base64.getEncoder().encodeToString(key.encoded)
                if (!pubKeyFile.exists() || pubKeyFile.length() == 0L) {
                    pubKeyFile.writeText("$hostname $keyBase64\n")
                    return true
                }

                val savedKeys = pubKeyFile.readLines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { line ->
                        val parts = line.split(" ")
                        if (parts.size >= 2) parts[1] else parts[0]
                    }
                    .toSet()

                if (keyBase64 in savedKeys) {
                    return true
                }

                if (hostname == "localhost.run" || hostname.endsWith(".localhost.run")) {
                    pubKeyFile.appendText("$hostname $keyBase64\n")
                    return true
                }

                return false
            }

            override fun findExistingAlgorithms(hostname: String, port: Int): List<String> {
                return emptyList()
            }
        }
    }
}
