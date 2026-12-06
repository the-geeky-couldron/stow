package dev.stow.backup.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun versionComparison_detectsNewerReleasesAccurately() {
        assertEquals("1.1.0", UpdateChecker.normalizeVersion("v1.1.0"))
        assertEquals("2.0.1", UpdateChecker.normalizeVersion("V2.0.1-beta"))

        assertTrue(UpdateChecker.isNewerVersion("1.0.0", "1.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.1.0", "1.1.1"))
        assertTrue(UpdateChecker.isNewerVersion("1.9.9", "2.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.1.0", "v1.10.0"))

        assertFalse(UpdateChecker.isNewerVersion("1.1.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.2.0", "1.1.9"))
        assertFalse(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
    }
}
