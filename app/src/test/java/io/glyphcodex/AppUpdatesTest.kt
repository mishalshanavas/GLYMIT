package io.glyphcodex

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatesTest {
    @Test
    fun comparesStableVersionsNumerically() {
        assertTrue(isNewerRelease("0.10.0", "0.9.9"))
        assertTrue(isNewerRelease("1.0.0", "0.99.99"))
        assertTrue(isNewerRelease("0.8.1", "0.8.0"))
        assertFalse(isNewerRelease("0.8.0", "0.8.0"))
        assertFalse(isNewerRelease("0.7.99", "0.8.0"))
    }
}
