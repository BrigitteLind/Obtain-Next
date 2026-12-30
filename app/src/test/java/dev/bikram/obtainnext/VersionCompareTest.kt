package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.VersionCompare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCompareTest {
    @Test
    fun numericOrdering() {
        assertTrue(VersionCompare.compare("1.10.0", "1.9.0") > 0)
        assertTrue(VersionCompare.compare("2.0", "2.0.0") == 0)
        assertTrue(VersionCompare.compare("v1.2.3", "1.2.3") == 0)
        assertTrue(VersionCompare.compare("1.0.1", "1.0") > 0)
        assertTrue(VersionCompare.compare("1.0", "1.0.1") < 0)
        assertEquals(0, VersionCompare.compare("2024.01", "2024.1"))
    }

    @Test
    fun prereleasesSortBeforeRelease() {
        assertTrue(VersionCompare.compare("1.0.0-beta.1", "1.0.0") < 0)
        assertTrue(VersionCompare.compare("1.0.0-rc1", "1.0.0-beta2") > 0)
        assertTrue(VersionCompare.compare("1.0.0-alpha", "1.0.0-beta") < 0)
        assertTrue(VersionCompare.compare("1.2.0", "1.2.0-rc1") > 0)
        assertFalse(VersionCompare.isNewer("1.0.0-beta", "1.0.0"))
        assertTrue(VersionCompare.isNewer("1.0.1", "1.0.0"))
    }

    @Test
    fun orderingMissingValuesIsNotEvidenceOfAnUpdate() {
        for (missing in listOf(null, "", " ", "null", " NuLL ", "UNDEFINED")) {
            assertEquals(0, VersionCompare.compare(null, missing))
            assertTrue(VersionCompare.compare("2.0", missing) > 0)
            assertFalse(VersionCompare.isNewer("2.0", missing))
            assertFalse(VersionCompare.isNewer(missing, "1.0"))
        }
    }

    @Test
    fun suffixesAndNulls() {
        assertTrue(VersionCompare.compare("1.0.0+build5", "1.0.0") >= 0)
        assertTrue(VersionCompare.compare("1.0.0", "1.0.0-foss") > 0)
        assertTrue(VersionCompare.compare(null, "1.0") < 0)
        assertTrue(VersionCompare.compare("1.0", null) > 0)
        assertEquals(0, VersionCompare.compare(null, null))
    }

    @Test
    fun semverBuildMetadataDoesNotTriggerFalseUpdate() {
        // Oolong v1.0.1: APK versionName is "1.0.1+a47b804" while GitHub tag is "v1.0.1".
        assertEquals(0, VersionCompare.compare("v1.0.1", "1.0.1+a47b804"))
        assertFalse(VersionCompare.isNewer("v1.0.1", "1.0.1+a47b804"))
        assertFalse(VersionCompare.isNewer("1.0.1+a47b804", "v1.0.1"))
        assertTrue(VersionCompare.equivalent("v1.0.1", "1.0.1+a47b804"))
        // Commit hashes starting with a digit or letters must behave identically.
        assertFalse(VersionCompare.isNewer("1.0.1", "1.0.1+1234abc"))
        assertFalse(VersionCompare.isNewer("v1.0.0", "1.0.0+build5"))
        assertEquals(0, VersionCompare.compare("1.0.0+build5", "1.0.0"))
        // A genuinely higher base version must still report an update.
        assertTrue(VersionCompare.isNewer("v1.0.2", "1.0.1+a47b804"))
        assertTrue(VersionCompare.isNewer("1.0.1", "1.0.0+sha256"))
        // Pre-release tags remain older than the release even with build metadata.
        assertTrue(VersionCompare.compare("1.0.1-beta+42", "1.0.1") < 0)
    }

    @Test
    fun parenthesizedNumericBuildCodeIsMetadataNotAVersionSegment() {
        // Stellar publishes tags like "v1.1(101000)" while the installed versionName is "1.1".
        assertEquals(0, VersionCompare.compare("v1.1(101000)", "1.1"))
        assertFalse(VersionCompare.isNewer("v1.1(101000)", "1.1"))
        assertEquals(0, VersionCompare.compare("v1.1(101000)", "1.1.0"))
        assertEquals(0, VersionCompare.compare("v1.1 (101000)", "1.1"))
        assertEquals(0, VersionCompare.compare("v1.1(101001)", "v1.1(101000)"))
        assertTrue(VersionCompare.compare("v1.1(101000)", "1.0.19(100190)") > 0)
        assertFalse(VersionCompare.isNewer("v1.0.19(100190)", "1.1"))
        assertTrue(VersionCompare.isNewer("v1.1(101000)", "1.0.19"))
        assertEquals(0, VersionCompare.compare("  v1.1(101000)  ", "1.1"))
        // Only pure numeric build codes are ignored; other parenthesized text keeps its meaning.
        assertTrue(VersionCompare.compare("1.0.0(beta)", "1.0.0") < 0)
        assertFalse(VersionCompare.isNewer("1.0.0(beta)", "1.0.0"))
        // Only a trailing suffix is stripped: middle, prefix, or standalone codes stay intact.
        assertTrue(VersionCompare.compare("1.1(2).3", "1.1.3") != 0)
        assertTrue(VersionCompare.compare("(101000)1.1", "1.1") != 0)
        assertTrue(VersionCompare.compare("(101000)", "(102000)") != 0)
    }

    @Test
    fun equivalentAndRationalizeHandleTagAndPackageVersionDifferences() {
        assertTrue(VersionCompare.equivalent("1.0", "1.0.0"))
        assertTrue(VersionCompare.equivalent("v1.0.0", "1.0"))
        assertTrue(VersionCompare.equivalent("1.0-release", "1.0"))
        assertTrue(VersionCompare.equivalent("v1.1(101000)", "1.1"))
        assertFalse(VersionCompare.equivalent("1.0.1", "1.0"))
        assertFalse(VersionCompare.equivalent("1.0-beta", "1.0"))
        assertTrue(VersionCompare.equivalent(null, null))
        assertFalse(VersionCompare.equivalent(null, "1.0"))
        assertFalse(VersionCompare.equivalent("1.0", " NuLL "))

        assertEquals("1.2.3", VersionCompare.rationalize("Version 1.2.3 (101000)"))
        assertEquals("1.2.3", VersionCompare.rationalize("v1.2.3.apk"))
        assertEquals("1.2.3", VersionCompare.rationalize("  release v1.2.3  "))
        assertNull(VersionCompare.rationalize("  "))
        assertNull(VersionCompare.rationalize("null"))
    }
}
