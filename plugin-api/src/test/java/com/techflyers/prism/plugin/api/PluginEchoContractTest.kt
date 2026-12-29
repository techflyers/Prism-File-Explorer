package com.techflyers.prism.plugin.api

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Contract test simulating a mock echo plugin communicating strictly over bounded streams
 * (modeling the ParcelFileDescriptor data plane), mutual UID verification, and protocol negotiation.
 */
class PluginEchoContractTest {

    private class MockEchoPluginService(
        private val trustVerifier: PluginTrustVerifier,
        private val expectedHosts: Set<String>,
        private val policy: PluginTrustVerifier.TrustPolicy,
        private val protocolVersion: Int = 1,
        private val maxEchoBytes: Long = 1024L
    ) {
        fun metadata(): PluginProtocol.PluginMetadata = PluginProtocol.PluginMetadata(
            pluginId = "echo",
            protocolVersion = protocolVersion,
            engineVersion = "0.1.0-test",
            remotePid = 4242
        )

        fun echo(callingUid: Int, input: InputStream, output: OutputStream): Long {
            val trust = trustVerifier.verifyCallingUid(callingUid, expectedHosts, policy)
            if (trust !is PluginTrustVerifier.TrustResult.Trusted) {
                throw SecurityException("Caller UID $callingUid rejected: $trust")
            }
            return PluginFdTransfer.copyBounded(input, output, maxBytes = maxEchoBytes)
        }
    }

    @Test
    fun protocolNegotiationDetectsMismatches() {
        assertEquals(
            PluginProtocol.CompatibilityResult.Compatible,
            PluginProtocol.checkCompatibility(remoteProtocolVersion = 1, minSupported = 1, maxSupported = 2)
        )
        assertEquals(
            PluginProtocol.CompatibilityResult.PluginTooOld(remoteVersion = 1, minSupported = 2),
            PluginProtocol.checkCompatibility(remoteProtocolVersion = 1, minSupported = 2, maxSupported = 3)
        )
        assertEquals(
            PluginProtocol.CompatibilityResult.HostTooOld(remoteVersion = 4, maxSupported = 3),
            PluginProtocol.checkCompatibility(remoteProtocolVersion = 4, minSupported = 1, maxSupported = 3)
        )
    }

    @Test
    fun mockEchoPluginTransfersBytesForTrustedUidAndRejectsUntrustedUidAndOverflow() {
        val hostPkg = PluginCatalog.hostPackageFor(PluginDistribution.PLAY)
        val trustedCert = "11".repeat(32)
        val rogueCert = "22".repeat(32)

        val verifier = PluginTrustVerifier(
            object : PluginTrustVerifier.PackageInspector {
                override fun packagesForUid(uid: Int): Array<String>? = when (uid) {
                    2001 -> arrayOf(hostPkg)
                    2002 -> arrayOf("com.other.untrusted")
                    2003 -> arrayOf(hostPkg)
                    else -> null
                }

                override fun signingCertSha256s(packageName: String): Set<String>? = when {
                    packageName == hostPkg -> setOf(trustedCert)
                    else -> setOf(rogueCert)
                }

                override fun hasSigningCertificate(packageName: String, sha256Bytes: ByteArray): Boolean {
                    val hex = sha256Bytes.joinToString("") { "%02x".format(it) }
                    return packageName == hostPkg && hex == trustedCert
                }
            }
        )

        val echo = MockEchoPluginService(
            trustVerifier = verifier,
            expectedHosts = setOf(hostPkg),
            policy = PluginTrustVerifier.TrustPolicy.strict(setOf(trustedCert)),
            maxEchoBytes = 256L
        )

        assertEquals(
            PluginProtocol.CompatibilityResult.Compatible,
            PluginProtocol.checkCompatibility(echo.metadata().protocolVersion, 1, 1)
        )

        // Trusted caller round-trips payload over bounded FD streams.
        val payload = "PRISM_ECHO_FD_TEST".repeat(5).toByteArray()
        val out = ByteArrayOutputStream()
        val copied = echo.echo(2001, ByteArrayInputStream(payload), out)
        assertEquals(payload.size.toLong(), copied)
        assertArrayEquals(payload, out.toByteArray())

        // Untrusted UID is rejected immediately before reading any bytes.
        assertThrows(SecurityException::class.java) {
            echo.echo(2002, ByteArrayInputStream(payload), ByteArrayOutputStream())
        }

        // Oversized payload is aborted by bounded stream copy.
        val tooLarge = ByteArray(512) { 0x7A }
        assertThrows(IOException::class.java) {
            echo.echo(2001, ByteArrayInputStream(tooLarge), ByteArrayOutputStream())
        }

        assertTrue(PluginFdTransfer.readBytesBounded(ByteArrayInputStream(payload), 256L).contentEquals(payload))
    }
}
