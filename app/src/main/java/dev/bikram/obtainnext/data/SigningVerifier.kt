package dev.bikram.obtainnext.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** Outcome of the pre-install signature check. */
enum class SignatureOutcome {
    /** No signature could be read or no enrollment is possible: fail open. */
    SKIP,
    /** APK signature matched the enrolled certificate lineage. */
    TRUSTED,
    /** Signature matched the installed app; its fingerprints were newly enrolled. */
    LEARNED,
    /** Enrolled hashes exist but the APK is signed by a different key. */
    MISMATCH,
    /** No enrolled hashes, but the APK conflicts with the installed app's signature. */
    CONFLICT,
}

data class SignatureDecision(
    val outcome: SignatureOutcome,
    /** Non-null when the caller should persist the learned certificate hashes. */
    val learnedHashes: String? = null,
)

/**
 * Certificate SHA-256 extraction and comparison. The pure-JVM helpers are Android-free so
 * fingerprint normalization, rotation lineage and fail-open behavior can be unit tested.
 */
object SigningVerifier {

    /**
     * Canonical uppercase colon-separated SHA-256 fingerprint, or null when [raw] is not
     * a 32-byte hex digest. Accepts plain hex, colon/space separated hex and `SHA256:` prefixes.
     */
    fun normalizeCertHash(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val value = raw.trim().uppercase(Locale.US)
            .replace(Regex("^(SHA-?256)\\s*[:=]?\\s*"), "")
        val compact = value.replace(Regex("[^0-9A-F]"), "")
        if (compact.length != 64) return null
        return compact.chunked(2).joinToString(":")
    }

    /** Parse a user-provided list of certificate fingerprints (comma/whitespace/semicolon separated). */
    fun parseTrustedHashes(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(Regex("[,\\s;]+"))
            .mapNotNull(::normalizeCertHash)
            .toSet()
    }

    /** Compute the SHA-256 fingerprint of a DER-encoded X.509 certificate. */
    fun fingerprintOf(certificateBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certificateBytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    /** Fingerprints of all DER-encoded certificates, deduplicated in sorted order. */
    fun fingerprintOfAll(certificates: Collection<ByteArray>): Set<String> =
        certificates.map(::fingerprintOf).toSet()

    /** Serialize fingerprints for persistence in [TrackedApp.allowedSigningCertHashes]. */
    fun serializeHashes(hashes: Collection<String>): String? =
        hashes.mapNotNull(::normalizeCertHash).sorted().distinct().joinToString(", ").takeIf { it.isNotEmpty() }

    /**
     * Evaluates an APK's certificate fingerprints against the enrolled trusted hashes and
     * the installed app's certificate lineage (current + past signing certificates).
     * Unreadable APK signatures ([apkHashes] null or empty) fail open with [SignatureOutcome.SKIP].
     */
    fun evaluate(
        allowedHashes: String?,
        installedHashes: Collection<String>?,
        apkHashes: Collection<String>?,
    ): SignatureDecision {
        val trusted = parseTrustedHashes(allowedHashes)
        val installed = installedHashes?.mapNotNull(::normalizeCertHash)?.toSet().orEmpty()
        val apk = apkHashes?.mapNotNull(::normalizeCertHash)?.toSet().orEmpty()
        if (apk.isEmpty()) return SignatureDecision(SignatureOutcome.SKIP)

        // Known certificates of the installed app include its rotation history.
        val acceptable = trusted + installed
        if (trusted.isNotEmpty()) {
            return if (apk.any { it in acceptable }) {
                SignatureDecision(SignatureOutcome.TRUSTED)
            } else {
                SignatureDecision(SignatureOutcome.MISMATCH)
            }
        }
        if (installed.isNotEmpty()) {
            return if (apk.any { it in installed }) {
                // Learn the union of installed lineage and APK signers so a rotation stays trusted.
                SignatureDecision(SignatureOutcome.LEARNED, serializeHashes(installed + apk))
            } else {
                SignatureDecision(SignatureOutcome.CONFLICT)
            }
        }
        return SignatureDecision(SignatureOutcome.SKIP)
    }

    /** Certificate fingerprints of an installed package, including past signing certificates. */
    fun installedCertificateHashes(context: Context, packageName: String): Set<String>? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info: PackageInfo? = context.packageManager.getPackageInfo(packageName, flags)
        certificateBytesOf(info).takeIf { it.isNotEmpty() }?.let(::fingerprintOfAll)
    }.getOrNull()

    /** Certificate fingerprints of an APK on disk, or null when the archive is unreadable. */
    fun apkCertificateHashes(context: Context, apk: File): Set<String>? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info: PackageInfo? = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
        certificateBytesOf(info).takeIf { it.isNotEmpty() }?.let(::fingerprintOfAll)
    }.getOrNull()

    private fun certificateBytesOf(info: PackageInfo?): List<ByteArray> {
        info ?: return emptyList()
        val signing = if (Build.VERSION.SDK_INT >= 28) info.signingInfo else null
        return if (signing != null) {
            signing.apkContentsSigners.orEmpty().map { it.toByteArray() } +
                signing.signingCertificateHistory.orEmpty().map { it.toByteArray() }
        } else {
            @Suppress("DEPRECATION")
            info.signatures.orEmpty().map { it.toByteArray() }
        }
    }
}
