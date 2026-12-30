package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import com.techflyers.compose.file.explorer.screen.main.tab.files.service.WebShareTunnelKeys
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SftpPqcTest {

    @Test
    fun defaultSshjConfigAdvertisesHybridPostQuantumKex() {
        SftpRemoteClient.ensureBouncyCastle()
        val kexNames = DefaultConfig().keyExchangeFactories.map { it.name }
        assertTrue(
            "Expected hybrid PQC KEX (mlkem768x25519-sha256 or sntrup761x25519-sha512) in $kexNames",
            kexNames.any { it.contains("mlkem768", ignoreCase = true) || it.contains("sntrup761", ignoreCase = true) }
        )
    }

    @Test
    fun webShareTunnelGeneratesLoadableEd25519Key() {
        val (isEd25519, pem) = WebShareTunnelKeys.generateKeyPairPem()
        assertTrue("Expected Ed25519 key generation with BouncyCastle", isEd25519)
        val client = SSHClient()
        val loaded = client.loadKeys(pem, null, null)
        assertNotNull(loaded.public)
        assertNotNull(loaded.private)
    }
}
