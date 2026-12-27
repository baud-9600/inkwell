package com.kongeskog.inkwell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCompareTest {

    @Test
    fun stripsCommonPrefixesAndBuildMetadata() {
        assertEquals(0, VersionCompare.compare("v1.35.62", "1.35.62"))
        assertEquals(0, VersionCompare.compare("V2.0.1", "2.0.1"))
        assertEquals(0, VersionCompare.compare("release-1.4.0", "1.4.0"))
        assertEquals(0, VersionCompare.compare("1.2.3+456", "1.2.3"))
        assertEquals(0, VersionCompare.compare("1.2", "1.2.0"))
    }

    @Test
    fun comparesMultiPartNumericVersions() {
        assertTrue(VersionCompare.isNewer("1.10.0", "1.9.9"))
        assertTrue(VersionCompare.isNewer("v1.36.0", "1.35.62"))
        assertTrue(VersionCompare.isNewer("1.2.3.1", "1.2.3"))
        assertFalse(VersionCompare.isNewer("1.2.3", "1.2.3"))
        assertFalse(VersionCompare.isNewer("1.2.2", "1.2.3"))
    }

    @Test
    fun comparesCalendarVersions() {
        assertTrue(VersionCompare.isNewer("2026.12.01", "2026.11.30"))
        assertFalse(VersionCompare.isNewer("2026.11.30", "2026.12.01"))
    }

    @Test
    fun handlesPrereleasePrecedence() {
        assertTrue(VersionCompare.isNewer("0.3.4", "0.3.4-beta"))
        assertTrue(VersionCompare.isNewer("1.0.0-beta.2", "1.0.0-beta.1"))
        assertTrue(VersionCompare.isNewer("1.0.0-rc.1", "1.0.0-beta.9"))
        assertTrue(VersionCompare.isNewer("1.0.0-beta.1", "1.0.0-alpha.5"))
        assertFalse(VersionCompare.isNewer("1.0.0-rc.1", "1.0.0"))
    }

    @Test
    fun blankVersionsNeverClaimNewer() {
        assertFalse(VersionCompare.isNewer("", "1.0.0"))
        assertFalse(VersionCompare.isNewer("1.0.0", ""))
    }
}
