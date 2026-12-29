package com.techflyers.prism.plugin.api

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Verifies companion plugin and calling-host identities using SHA-256 signing certificate
 * allowlists rather than `protectionLevel="signature"` alone (which cannot span Google Play
 * App Signing, GitHub release keys, and F-Droid per-app signing keys).
 */
class PluginTrustVerifier(
    private val inspector: PackageInspector
) {
    interface PackageInspector {
        fun packagesForUid(uid: Int): Array<String>?
        fun signingCertSha256s(packageName: String): Set<String>?
        fun hasSigningCertificate(packageName: String, sha256Bytes: ByteArray): Boolean
    }

    data class TrustPolicy(
        val allowedCertSha256s: Set<String>,
        val allowUserConsentForUnknownCert: Boolean,
        val requireStrictAllowlist: Boolean
    ) {
        val normalizedAllowlist: Set<String> = allowedCertSha256s
            .mapNotNull(::normalizeSha256Hex)
            .toSet()

        companion object {
            fun strict(allowedCertSha256s: Set<String>) = TrustPolicy(
                allowedCertSha256s = allowedCertSha256s,
                allowUserConsentForUnknownCert = false,
                requireStrictAllowlist = true
            )

            fun allowlistOrUserConsent(allowedCertSha256s: Set<String>) = TrustPolicy(
                allowedCertSha256s = allowedCertSha256s,
                allowUserConsentForUnknownCert = true,
                requireStrictAllowlist = false
            )
        }
    }

    sealed interface TrustResult {
        data class Trusted(
            val packageName: String,
            val certSha256: String,
            val viaUserConsent: Boolean
        ) : TrustResult

        data class NeedsUserConsent(
            val packageName: String,
            val certSha256: String
        ) : TrustResult

        data class Untrusted(
            val packageName: String?,
            val reason: String,
            val observedCertSha256: String? = null
        ) : TrustResult
    }

    fun verifyPackage(
        packageName: String,
        expectedPackageNames: Set<String>,
        policy: TrustPolicy,
        userApprovedCerts: Map<String, Set<String>> = emptyMap()
    ): TrustResult {
        if (packageName.isBlank() || packageName !in expectedPackageNames) {
            return TrustResult.Untrusted(packageName, "Unexpected package name")
        }

        val allowlist = policy.normalizedAllowlist
        if (allowlist.isEmpty() && policy.requireStrictAllowlist && !policy.allowUserConsentForUnknownCert) {
            return TrustResult.Untrusted(packageName, "No trusted signing certificates configured")
        }

        val observedCerts = inspector.signingCertSha256s(packageName)
            ?.mapNotNull(::normalizeSha256Hex)
            ?.toSet()
            .orEmpty()
        if (observedCerts.isEmpty()) {
            return TrustResult.Untrusted(packageName, "Unable to read signing certificate")
        }

        // Check pinned allowlist using platform hasSigningCertificate (handles key rotation on API 28+).
        for (allowedHex in allowlist) {
            val bytes = sha256HexToBytes(allowedHex)
            if (inspector.hasSigningCertificate(packageName, bytes)) {
                return TrustResult.Trusted(
                    packageName = packageName,
                    certSha256 = allowedHex,
                    viaUserConsent = false
                )
            }
        }

        // Fail closed when multiple active signers exist and none matched the allowlist.
        if (observedCerts.size > 1) {
            return TrustResult.Untrusted(
                packageName = packageName,
                reason = "Package has multiple unrecognized signing certificates",
                observedCertSha256 = observedCerts.first()
            )
        }

        val primaryCert = observedCerts.first()
        if (policy.allowUserConsentForUnknownCert) {
            val approvedForPkg = userApprovedCerts[packageName]
                ?.mapNotNull(::normalizeSha256Hex)
                ?.toSet()
                .orEmpty()
            return if (primaryCert in approvedForPkg) {
                TrustResult.Trusted(
                    packageName = packageName,
                    certSha256 = primaryCert,
                    viaUserConsent = true
                )
            } else {
                TrustResult.NeedsUserConsent(packageName = packageName, certSha256 = primaryCert)
            }
        }

        return TrustResult.Untrusted(
            packageName = packageName,
            reason = "Signing certificate is not in the trusted allowlist",
            observedCertSha256 = primaryCert
        )
    }

    /**
     * Verifies a Binder caller's UID inside a plugin service.
     * Requires at least one package for [callingUid] to be in [expectedHostPackages] and every
     * package sharing that UID to pass certificate verification.
     */
    fun verifyCallingUid(
        callingUid: Int,
        expectedHostPackages: Set<String>,
        policy: TrustPolicy,
        userApprovedCerts: Map<String, Set<String>> = emptyMap()
    ): TrustResult {
        if (callingUid < 0) {
            return TrustResult.Untrusted(null, "Invalid calling UID: $callingUid")
        }
        val uidPackages = inspector.packagesForUid(callingUid)?.filter { it.isNotBlank() }?.toSet().orEmpty()
        if (uidPackages.isEmpty()) {
            return TrustResult.Untrusted(null, "No package associated with calling UID $callingUid")
        }
        val matchingExpected = uidPackages.filter { it in expectedHostPackages }
        if (matchingExpected.isEmpty()) {
            return TrustResult.Untrusted(
                packageName = uidPackages.first(),
                reason = "Calling UID $callingUid does not belong to an expected host package"
            )
        }

        var accepted: TrustResult.Trusted? = null
        for (pkg in uidPackages) {
            val check = verifyPackage(
                packageName = pkg,
                expectedPackageNames = uidPackages,
                policy = policy,
                userApprovedCerts = userApprovedCerts
            )
            when (check) {
                is TrustResult.Trusted -> if (pkg in expectedHostPackages) accepted = check
                is TrustResult.NeedsUserConsent -> return check
                is TrustResult.Untrusted -> return check
            }
        }
        return accepted ?: TrustResult.Untrusted(
            packageName = matchingExpected.first(),
            reason = "Calling host verification failed"
        )
    }

    companion object {
        private val HEX_64 = Regex("^[0-9a-f]{64}$")

        fun normalizeSha256Hex(raw: String): String? {
            val cleaned = raw.trim().replace(":", "").replace(" ", "").lowercase()
            return cleaned.takeIf { HEX_64.matches(it) }
        }

        fun formatSha256Fingerprint(raw: String): String {
            val norm = normalizeSha256Hex(raw) ?: return raw
            return norm.uppercase().chunked(2).joinToString(":")
        }

        fun sha256HexToBytes(normalizedHex: String): ByteArray {
            val clean = normalizeSha256Hex(normalizedHex)
                ?: throw IllegalArgumentException("Invalid SHA-256 hex: $normalizedHex")
            return ByteArray(32) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun android(context: Context): PluginTrustVerifier =
            PluginTrustVerifier(AndroidPackageInspector(context.applicationContext))
    }

    class AndroidPackageInspector(private val context: Context) : PackageInspector {
        private val pm: PackageManager = context.packageManager

        override fun packagesForUid(uid: Int): Array<String>? =
            runCatching { pm.getPackagesForUid(uid) }.getOrNull()

        override fun signingCertSha256s(packageName: String): Set<String>? {
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                    val signingInfo = info.signingInfo ?: return null
                    val signers = if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners
                    } else {
                        signingInfo.signingCertificateHistory
                    }
                    signers?.map { sha256Hex(it.toByteArray()) }?.toSet()
                } else {
                    @Suppress("DEPRECATION")
                    val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                    @Suppress("DEPRECATION")
                    info.signatures?.map { sha256Hex(it.toByteArray()) }?.toSet()
                }
            }.getOrNull()
        }

        override fun hasSigningCertificate(packageName: String, sha256Bytes: ByteArray): Boolean {
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pm.hasSigningCertificate(packageName, sha256Bytes, PackageManager.CERT_INPUT_SHA256)
                } else {
                    val expectedHex = sha256Bytes.joinToString("") { "%02x".format(it) }
                    signingCertSha256s(packageName)?.contains(expectedHex) == true
                }
            }.getOrDefault(false)
        }
    }
}
