package com.yiyinji.player.ui.screens

import com.yiyinji.player.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsHelpersTest {
    @Test
    fun formatSafTreeUri_primaryVolumeWithNestedPath() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FDrama%2FJP"
        assertEquals("内部存储 / Music / Drama / JP", formatSafTreeUriForDisplay(uri))
    }

    @Test
    fun formatSafTreeUri_primaryRoot() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3A"
        assertEquals("内部存储", formatSafTreeUriForDisplay(uri))
    }

    @Test
    fun formatSafTreeUri_externalSdVolume() {
        val uri = "content://com.android.externalstorage.documents/tree/1234-5678%3AAudio%2FBook"
        assertEquals("存储(1234-5678) / Audio / Book", formatSafTreeUriForDisplay(uri))
    }

    @Test
    fun formatSafTreeUri_plainFallback() {
        assertEquals("/custom/path", formatSafTreeUriForDisplay("/custom/path"))
        assertEquals("", formatSafTreeUriForDisplay("   "))
    }

    @Test
    fun appSettings_onboardingDefaultFalse() {
        assertFalse(AppSettings().hasSeenOnboarding)
    }
}
