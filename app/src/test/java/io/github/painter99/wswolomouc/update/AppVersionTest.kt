package io.github.painter99.wswolomouc.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure tests for the update-check helpers (Pavel 29. 11. 2026, from v0.1.1).
 * The network path is intentionally NOT unit-tested — the check is
 * best-effort by design and must never break the weather sync.
 */
class AppVersionTest {

    @Test
    fun newerPatch_returnsTrue() {
        assertTrue(AppVersion.isNewer("0.1.1", "0.1.2"))
    }

    @Test
    fun newerMinor_returnsTrue() {
        assertTrue(AppVersion.isNewer("0.1.1", "0.2.0"))
    }

    @Test
    fun leadingVTag_isAccepted() {
        assertTrue(AppVersion.isNewer("0.1.1", "v0.2.0"))
        assertTrue(AppVersion.isNewer("0.1.1", "V0.1.2"))
    }

    @Test
    fun sameVersion_returnsFalse() {
        assertFalse(AppVersion.isNewer("0.1.1", "0.1.1"))
        assertFalse(AppVersion.isNewer("0.1.1", "v0.1.1"))
    }

    @Test
    fun older_returnsFalse() {
        assertFalse(AppVersion.isNewer("0.1.1", "0.1.0"))
        assertFalse(AppVersion.isNewer("0.2.0", "0.1.9"))
    }

    @Test
    fun numericNotLexicographic() {
        assertTrue(AppVersion.isNewer("0.1.9", "0.1.10"))
    }

    @Test
    fun shorterCandidate_paddedWithZeros() {
        assertFalse(AppVersion.isNewer("0.2.0", "0.2"))
        assertTrue(AppVersion.isNewer("0.1.9", "0.2"))
    }

    @Test
    fun nullOrBlankCandidate_returnsFalse() {
        assertFalse(AppVersion.isNewer("0.1.1", null))
        assertFalse(AppVersion.isNewer("0.1.1", ""))
        assertFalse(AppVersion.isNewer("0.1.1", "   "))
    }

    @Test
    fun garbageSegment_countsAsZero() {
        // "x" parses as 0, so "0.1.x" == "0.1.0" — never newer.
        assertFalse(AppVersion.isNewer("0.1.0", "0.1.x"))
        assertFalse(AppVersion.isNewer("0.1.1", "0.1.x"))
    }

    /** R1 finding #5: a partially numeric segment is 0, never its digit prefix. */
    @Test
    fun partiallyNumericSegment_countsAsZero() {
        assertFalse(AppVersion.isNewer("0.1.0", "0.1.2garbage"))
        assertFalse(AppVersion.isNewer("0.1.3", "0.1.2garbage"))
    }
}

class ReleaseJsonTest {

    @Test
    fun extractsTagName_fromGithubPayload() {
        val raw = """
            {
              "url": "https://api.github.com/repos/painter99/wsw-olomouc/releases/1",
              "tag_name": "v0.1.2",
              "name": "WSW Olomouc 0.1.2"
            }
        """.trimIndent()
        assertEquals("v0.1.2", ReleaseJson.tagName(raw))
    }

    @Test
    fun missingTagName_returnsNull() {
        assertNull(ReleaseJson.tagName("{\"name\": \"no tag here\"}"))
        assertNull(ReleaseJson.tagName(""))
    }
}
