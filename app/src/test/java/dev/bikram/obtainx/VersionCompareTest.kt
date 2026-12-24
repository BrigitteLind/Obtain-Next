package dev.bikram.obtainx

import dev.bikram.obtainx.data.VersionCompare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
