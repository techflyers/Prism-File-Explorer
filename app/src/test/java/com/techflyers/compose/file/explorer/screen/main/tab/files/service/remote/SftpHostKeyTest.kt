package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator

class SftpHostKeyTest {

    private fun newKey() = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().public

    @Test
    fun trustsFirstKeyThenRejectsChangedKey() {
        val file = File.createTempFile("known_hosts", null).apply { delete() }
        val original = newKey()

        assertTrue(SftpRemoteClient.tofuHostKeyVerifier(file).verify("nas.local", 22, original))
        // New verifier per connect, as in SftpRemoteClient.connect(): must read the saved key back.
        assertTrue(SftpRemoteClient.tofuHostKeyVerifier(file).verify("nas.local", 22, original))
        assertFalse(SftpRemoteClient.tofuHostKeyVerifier(file).verify("nas.local", 22, newKey()))
        // Keys are per host: a different server is still trusted on first use.
        assertTrue(SftpRemoteClient.tofuHostKeyVerifier(file).verify("other.local", 2222, newKey()))

        file.delete()
    }
}
