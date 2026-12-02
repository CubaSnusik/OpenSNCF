package com.opensncf.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterVersionTest {
    @Test
    fun compareVersions() {
        assertTrue(Updater.isNewer("2.2", "2.1"))
        assertTrue(Updater.isNewer("2.10", "2.9"))     // числа, а не строки
        assertTrue(Updater.isNewer("2.1.1", "2.1"))
        assertTrue(Updater.isNewer("3.0", "2.99"))
        assertFalse(Updater.isNewer("2.1", "2.1"))
        assertFalse(Updater.isNewer("2.1.0", "2.1"))
        assertFalse(Updater.isNewer("2.0", "2.1"))      // откат версии не предлагаем
        assertFalse(Updater.isNewer("1.9.9", "2.0"))
    }
}
