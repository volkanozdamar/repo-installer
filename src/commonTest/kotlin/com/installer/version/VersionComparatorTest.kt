package com.installer.version

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionComparatorTest {

    @Test
    fun comparesSemVerCorrectly() {
        assertTrue(VersionComparator.isNewer("v1.10.0", "v1.2.0"))
        assertTrue(VersionComparator.isNewer("2.0.0", "v1.9.9"))
        assertFalse(VersionComparator.isNewer("v1.2.0", "1.2.0"))
        assertFalse(VersionComparator.isNewer("v1.1.9", "v1.2.0"))
    }

    @Test
    fun handlesPrereleasesAndNonNumericTags() {
        assertTrue(VersionComparator.isNewer("v1.0.0", "v1.0.0-rc.1"))
        assertTrue(VersionComparator.isNewer("v1.0.0-rc.2", "v1.0.0-rc.1"))
        assertTrue(VersionComparator.isNewer("v1.0.0-rc.1", "v1.0.0-beta.5"))
        assertFalse(VersionComparator.isNewer("v1.0.0-beta.1", "v1.0.0"))

        assertTrue(VersionComparator.isNewer("nightly-b", "nightly-a"))
        assertFalse(VersionComparator.isNewer("nightly-a", "nightly-a"))
    }
}
