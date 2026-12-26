package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.InstallEvent
import dev.bikram.obtainnext.data.SignatureDecision
import dev.bikram.obtainnext.data.SignatureOutcome
import dev.bikram.obtainnext.data.SigningVerifier
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.signatureFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SigningVerifierTest {
    private val certA = "A".repeat(64)
    private val certB = "B".repeat(64)
    private val certC = "C".repeat(64)
    private fun colon(compact: String) = compact.chunked(2).joinToString(":")

    private fun app(allowed: String? = null) = TrackedApp(
        id = "reader", url = "https://example.org/reader", sourceType = SourceType.DIRECT_APK,
        name = "Reader", allowedSigningCertHashes = allowed,
    )

    @Test
    fun normalizesPlainColonAndPrefixedFingerprints() {
        assertEquals(colon(certA), SigningVerifier.normalizeCertHash(certA.lowercase()))
        assertEquals(colon(certA), SigningVerifier.normalizeCertHash(colon(certA)))
        assertEquals(colon(certA), SigningVerifier.normalizeCertHash("SHA256: ${colon(certA.lowercase())}"))
        assertEquals(colon(certA), SigningVerifier.normalizeCertHash("sha-256=${certA}"))
        assertNull(SigningVerifier.normalizeCertHash(""))
        assertNull(SigningVerifier.normalizeCertHash("AB:CD"))
        assertNull(SigningVerifier.normalizeCertHash("Z".repeat(64)))
    }

    @Test
    fun parsesTrustedHashListsAndSerializesSortedLineage() {
        assertEquals(
            setOf(colon(certA), colon(certB)),
            SigningVerifier.parseTrustedHashes("${colon(certA.lowercase())}, invalid\nSHA256:${certB}"),
        )
        assertTrue(SigningVerifier.parseTrustedHashes(null).isEmpty())
        assertEquals(
            "${colon(certA)}, ${colon(certB)}",
            SigningVerifier.serializeHashes(listOf(colon(certB), colon(certA), "bad", colon(certA))),
        )
        assertNull(SigningVerifier.serializeHashes(listOf("bad")))
    }

    @Test
    fun computesSha256OfDerCertificateBytes() {
        // SHA-256("abc")
        assertEquals(
            "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD",
            SigningVerifier.fingerprintOf("abc".toByteArray()),
        )
        assertEquals(
            setOf(SigningVerifier.fingerprintOf("abc".toByteArray())),
            SigningVerifier.fingerprintOfAll(listOf("abc".toByteArray(), "abc".toByteArray())),
        )
    }

    @Test
    fun learnsInstalledSignatureWhenNoTrustedHashesExist() {
        val decision = SigningVerifier.evaluate(null, listOf(certA), listOf(certA))
        assertEquals(SignatureOutcome.LEARNED, decision.outcome)
        assertEquals(colon(certA), decision.learnedHashes)
        assertEquals(
            SignatureOutcome.CONFLICT,
            SigningVerifier.evaluate(null, listOf(certA), listOf(certC)).outcome,
        )
    }

    @Test
    fun rejectsMismatchedSignatureWhenTrustedHashesAreEnrolled() {
        assertEquals(
            SignatureOutcome.MISMATCH,
            SigningVerifier.evaluate(colon(certA), null, listOf(certC)).outcome,
        )
        assertEquals(
            SignatureOutcome.MISMATCH,
            SigningVerifier.evaluate(colon(certA), listOf(certA), listOf(certC)).outcome,
        )
        assertEquals(
            SignatureOutcome.TRUSTED,
            SigningVerifier.evaluate(colon(certA), null, listOf(colon(certA.lowercase()))).outcome,
        )
    }

    @Test
    fun rotationLineageFromInstalledAppIsAccepted() {
        // current signer B with pastSigningCertificates A; pinned trusted hash A still trusts B.
        assertEquals(
            SignatureOutcome.TRUSTED,
            SigningVerifier.evaluate(colon(certA), listOf(certB, certA), listOf(certB)).outcome,
        )
        // APK itself carries both current and historical signers; installed app had A only.
        val learned = SigningVerifier.evaluate(null, listOf(certA), listOf(certB, certA))
        assertEquals(SignatureOutcome.LEARNED, learned.outcome)
        assertEquals("${colon(certA)}, ${colon(certB)}", learned.learnedHashes)
    }

    @Test
    fun unreadableApkSignatureFailsOpen() {
        assertEquals(
            SignatureOutcome.SKIP,
            SigningVerifier.evaluate(colon(certA), listOf(certA), null).outcome,
        )
        assertEquals(
            SignatureOutcome.SKIP,
            SigningVerifier.evaluate(colon(certA), listOf(certA), emptyList()).outcome,
        )
        assertEquals(
            SignatureOutcome.SKIP,
            SigningVerifier.evaluate(null, null, listOf(certA)).outcome,
        )
    }

    @Test
    fun coordinatorBlocksOnlyMismatchAndConflictOutcomes() {
        assertNull(app().signatureFailure(SignatureDecision(SignatureOutcome.SKIP)))
        assertNull(app().signatureFailure(SignatureDecision(SignatureOutcome.TRUSTED)))
        assertNull(app().signatureFailure(SignatureDecision(SignatureOutcome.LEARNED, colon(certA))))
        val mismatch = app(colon(certA)).signatureFailure(SignatureDecision(SignatureOutcome.MISMATCH))
        assertTrue(mismatch is InstallEvent.Failed && mismatch.appId == "reader")
        val conflict = app().signatureFailure(SignatureDecision(SignatureOutcome.CONFLICT))
        assertTrue(conflict is InstallEvent.Failed && conflict.appId == "reader")
    }
}
