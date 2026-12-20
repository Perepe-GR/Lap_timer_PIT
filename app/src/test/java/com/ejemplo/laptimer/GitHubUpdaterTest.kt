package com.ejemplo.laptimer

import com.ejemplo.laptimer.util.GitHubUpdater
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdaterTest {

    @Test
    fun testIsNewerVersion() {
        val updater = GitHubUpdater(null)

        // Remote is newer
        assertTrue(updater.isNewerVersion("2.6.0", "2.6.1"))
        assertTrue(updater.isNewerVersion("2.6.0", "v2.7.0"))
        assertTrue(updater.isNewerVersion("1.9.5", "2.0.0"))

        // Remote is older or equal
        assertFalse(updater.isNewerVersion("2.6.1", "2.6.0"))
        assertFalse(updater.isNewerVersion("2.6.0", "2.6.0"))
        assertFalse(updater.isNewerVersion("v2.6.1", "2.6.1"))
        assertFalse(updater.isNewerVersion("2.7.0", "2.6.5"))
    }
}
