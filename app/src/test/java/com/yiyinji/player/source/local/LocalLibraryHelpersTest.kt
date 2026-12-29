package com.yiyinji.player.source.local

import com.yiyinji.player.translate.SubtitleExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLibraryHelpersTest {

    @Test
    fun fileTypeDetectionAndCoverPriority() {
        assertTrue(LibraryHelpers.isAudioFile("01_track.MP3"))
        assertTrue(LibraryHelpers.isAudioFile("voice.flac"))
        assertFalse(LibraryHelpers.isAudioFile("readme.txt"))
        assertTrue(LibraryHelpers.isSubtitleFile("01_track.vtt"))
        assertTrue(LibraryHelpers.isImageFile("cover.webp"))

        val cover = LibraryHelpers.pickCoverName(listOf("b_extra.png", "a_other.jpg", "folder.jpg"))
        assertEquals("folder.jpg", cover)
    }

    @Test
    fun matchSidecarSubtitlePrefersLrcAndHandlesDoubleExtension() {
        val subs = listOf("01_intro.srt", "01_intro.vtt", "01_intro.lrc", "02_main.mp3.vtt")
        assertEquals("01_intro.lrc", LibraryHelpers.matchSidecarSubtitle("01_intro.mp3", subs))
        assertEquals("02_main.mp3.vtt", LibraryHelpers.matchSidecarSubtitle("02_main.mp3", subs))
        assertNull(LibraryHelpers.matchSidecarSubtitle("03_other.mp3", subs))
    }

    @Test
    fun safeExportFileNameSanitizesInvalidChars() {
        val name = SubtitleExporter.safeExportFileName("日语播客/第一季", "01:开场?.mp3", "lrc")
        assertEquals("日语播客_第一季_01_开场.lrc", name)
    }
}
