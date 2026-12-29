package com.techflyers.prism.plugin.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginTrustVerifierTest {

    private val certA = "aa".repeat(32)
    private val certAFormatted = "AA:".repeat(31) + "AA"
    private val certB = "bb".repeat(32)
    private val certC = "cc".repeat(32)

    private class FakeInspector(
        private val uidMap: Map<Int, Array<String>> = emptyMap(),
        private val certsByPkg: Map<String, Set<String>> = emptyMap(),
        private val rotatedHistoryByPkg: Map<String, Set<String>> = emptyMap()
    ) : PluginTrustVerifier.PackageInspector {
        override fun packagesForUid(uid: Int): Array<String>? = uidMap[uid]

        override fun signingCertSha256s(packageName: String): Set<String>? = certsByPkg[packageName]

        override fun hasSigningCertificate(packageName: String, sha256Bytes: ByteArray): Boolean {
            val hex = sha256Bytes.joinToString("") { "%02x".format(it) }
            return certsByPkg[packageName]?.contains(hex) == true ||
                rotatedHistoryByPkg[packageName]?.contains(hex) == true
        }
    }

    @Test
    fun normalizeAndFormatSha256() {
        assertEquals(certA, PluginTrustVerifier.normalizeSha256Hex(certAFormatted))
        assertEquals(certAFormatted, PluginTrustVerifier.formatSha256Fingerprint(certA))
        assertNull(PluginTrustVerifier.normalizeSha256Hex("not-a-hash"))
        assertNull(PluginTrustVerifier.normalizeSha256Hex("aa".repeat(31)))
    }

    @Test
    fun strictPolicyFailsClosedWhenAllowlistEmpty() {
        val verifier = PluginTrustVerifier(
            FakeInspector(certsByPkg = mapOf("com.techflyers.prism.plugin.latex.play" to setOf(certA)))
        )
        val result = verifier.verifyPackage(
            packageName = "com.techflyers.prism.plugin.latex.play",
            expectedPackageNames = setOf("com.techflyers.prism.plugin.latex.play"),
            policy = PluginTrustVerifier.TrustPolicy.strict(emptySet())
        )
        assertTrue(result is PluginTrustVerifier.TrustResult.Untrusted)
    }

    @Test
    fun acceptsPinnedAndRotatedCertificates() {
        val pkg = "com.techflyers.prism.plugin.magick.play"
        val verifier = PluginTrustVerifier(
            FakeInspector(
                certsByPkg = mapOf(pkg to setOf(certB)),
                rotatedHistoryByPkg = mapOf(pkg to setOf(certA))
            )
        )
        val res = verifier.verifyPackage(
            packageName = pkg,
            expectedPackageNames = setOf(pkg),
            policy = PluginTrustVerifier.TrustPolicy.strict(setOf(certAFormatted))
        )
        assertTrue(res is PluginTrustVerifier.TrustResult.Trusted)
        res as PluginTrustVerifier.TrustResult.Trusted
        assertEquals(certA, res.certSha256)
        assertFalse(res.viaUserConsent)
    }

    @Test
    fun rejectsWrongPackageNameAndWrongCert() {
        val pkg = "com.techflyers.prism.plugin.magick.play"
        val verifier = PluginTrustVerifier(
            FakeInspector(certsByPkg = mapOf(pkg to setOf(certB), "evil.pkg" to setOf(certA)))
        )
        assertTrue(
            verifier.verifyPackage(
                packageName = "evil.pkg",
                expectedPackageNames = setOf(pkg),
                policy = PluginTrustVerifier.TrustPolicy.strict(setOf(certA))
            ) is PluginTrustVerifier.TrustResult.Untrusted
        )
        assertTrue(
            verifier.verifyPackage(
                packageName = pkg,
                expectedPackageNames = setOf(pkg),
                policy = PluginTrustVerifier.TrustPolicy.strict(setOf(certA))
            ) is PluginTrustVerifier.TrustResult.Untrusted
        )
    }

    @Test
    fun userConsentPolicyPromptsThenTrustsExactApprovedCert() {
        val pkg = "com.techflyers.prism.plugin.latex.fdroid"
        val verifier = PluginTrustVerifier(
            FakeInspector(certsByPkg = mapOf(pkg to setOf(certB)))
        )
        val policy = PluginTrustVerifier.TrustPolicy.allowlistOrUserConsent(setOf(certA))

        val prompt = verifier.verifyPackage(pkg, setOf(pkg), policy)
        assertEquals(PluginTrustVerifier.TrustResult.NeedsUserConsent(pkg, certB), prompt)

        val approved = verifier.verifyPackage(pkg, setOf(pkg), policy, mapOf(pkg to setOf(certB)))
        assertEquals(PluginTrustVerifier.TrustResult.Trusted(pkg, certB, viaUserConsent = true), approved)

        val differentCert = verifier.verifyPackage(pkg, setOf(pkg), policy, mapOf(pkg to setOf(certC)))
        assertEquals(PluginTrustVerifier.TrustResult.NeedsUserConsent(pkg, certB), differentCert)
    }

    @Test
    fun rejectsMultiSignerUnrecognizedPackageEvenInConsentMode() {
        val pkg = "com.techflyers.prism.plugin.latex.fdroid"
        val verifier = PluginTrustVerifier(
            FakeInspector(certsByPkg = mapOf(pkg to setOf(certB, certC)))
        )
        val policy = PluginTrustVerifier.TrustPolicy.allowlistOrUserConsent(setOf(certA))
        assertTrue(verifier.verifyPackage(pkg, setOf(pkg), policy) is PluginTrustVerifier.TrustResult.Untrusted)
    }

    @Test
    fun verifyCallingUidAcceptsTrustedHostAndRejectsSpoofOrSharedUntrustedPkg() {
        val hostPkg = "com.techflyers.compose.file.explorer.play"
        val inspector = FakeInspector(
            uidMap = mapOf(
                1001 to arrayOf(hostPkg),
                1002 to arrayOf("com.attacker.app"),
                1003 to arrayOf(hostPkg, "com.rogue.shared")
            ),
            certsByPkg = mapOf(
                hostPkg to setOf(certA),
                "com.attacker.app" to setOf(certA),
                "com.rogue.shared" to setOf(certB)
            )
        )
        val verifier = PluginTrustVerifier(inspector)
        val policy = PluginTrustVerifier.TrustPolicy.strict(setOf(certA))

        assertTrue(
            verifier.verifyCallingUid(1001, setOf(hostPkg), policy) is PluginTrustVerifier.TrustResult.Trusted
        )
        assertTrue(
            verifier.verifyCallingUid(1002, setOf(hostPkg), policy) is PluginTrustVerifier.TrustResult.Untrusted
        )
        assertTrue(
            verifier.verifyCallingUid(1003, setOf(hostPkg), policy) is PluginTrustVerifier.TrustResult.Untrusted
        )
        assertTrue(
            verifier.verifyCallingUid(9999, setOf(hostPkg), policy) is PluginTrustVerifier.TrustResult.Untrusted
        )
    }
}
