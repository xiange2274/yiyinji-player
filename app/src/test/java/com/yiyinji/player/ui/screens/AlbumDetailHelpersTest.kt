package com.yiyinji.player.ui.screens

import com.yiyinji.player.model.MediaSourceType
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.TaskInfo
import com.yiyinji.player.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumDetailHelpersTest {

    private fun sampleTrack(
        key: String,
        cachedDone: Boolean = false,
        sidecarUri: String = "",
        sizeBytes: Long = 0L,
        durationSec: Double = 0.0,
    ) = MediaTrack(
        canonicalKey = key,
        sourceType = MediaSourceType.LOCAL_SAF,
        sourceId = "src",
        albumId = "alb_1",
        albumTitle = "Test Album",
        title = "Track $key",
        mediaUri = "content://track/$key",
        sizeBytes = sizeBytes,
        durationSec = durationSec,
        ext = "flac",
        sidecarSubUri = sidecarUri,
        sidecarSubExt = if (sidecarUri.isNotBlank()) "lrc" else "",
        cachedDone = cachedDone,
    )

    @Test
    fun summarize_countsSubtitlesSizesAndActiveTasksAccurately() {
        val t1 = sampleTrack("k1", cachedDone = true, sizeBytes = 10_000_000L, durationSec = 180.0)
        val t2 = sampleTrack("k2", sidecarUri = "content://sub/k2.lrc", sizeBytes = 20_000_000L, durationSec = 240.0)
        val t3 = sampleTrack("k3", sizeBytes = 30_000_000L, durationSec = 300.0)
        val t4 = sampleTrack("k4", sizeBytes = 40_000_000L, durationSec = 60.0)

        val tasks = mapOf(
            "k3" to TaskInfo(id = "task3", track = t3, status = TaskStatus.RUNNING, phaseLabel = "语音识别", progress = 0.55f),
            "k4" to TaskInfo(id = "task4", track = t4, status = TaskStatus.QUEUED, phaseLabel = "等待中", progress = 0f),
        )

        val summary = AlbumDetailHelpers.summarize(listOf(t1, t2, t3, t4), tasks)
        assertEquals(4, summary.totalTracks)
        assertEquals(1, summary.translatedCount)
        assertEquals(1, summary.sidecarCount)
        assertEquals(2, summary.subtitledCount)
        assertEquals(2, summary.pendingCount)
        assertEquals(3, summary.untranslatedCount)
        assertEquals(100_000_000L, summary.totalSizeBytes)
        assertEquals(780.0, summary.totalDurationSec, 0.01)
        assertEquals(2, summary.activeTaskCount)
        assertEquals("task3", summary.runningTask?.id)
    }

    @Test
    fun filterFlatTracks_separatesSubtitledAndPending() {
        val t1 = sampleTrack("k1", cachedDone = true)
        val t2 = sampleTrack("k2", sidecarUri = "content://sub/k2.lrc")
        val t3 = sampleTrack("k3")
        val all = listOf(t1, t2, t3)

        assertEquals(3, AlbumDetailHelpers.filterFlatTracks(all, AlbumTrackFilter.ALL).size)
        assertEquals(listOf("k1", "k2"), AlbumDetailHelpers.filterFlatTracks(all, AlbumTrackFilter.WITH_SUBTITLE).map { it.canonicalKey })
        assertEquals(listOf("k3"), AlbumDetailHelpers.filterFlatTracks(all, AlbumTrackFilter.PENDING).map { it.canonicalKey })
    }

    @Test
    fun formatFileSize_handlesRangesCleanly() {
        assertEquals("", AlbumDetailHelpers.formatFileSize(0L))
        assertEquals("512 KB", AlbumDetailHelpers.formatFileSize(512L * 1024L))
        assertEquals("12.5 MB", AlbumDetailHelpers.formatFileSize((12.5 * 1024 * 1024).toLong()))
        assertEquals("256 MB", AlbumDetailHelpers.formatFileSize(256L * 1024L * 1024L))
        assertEquals("1.50 GB", AlbumDetailHelpers.formatFileSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun formatDurations_handlesSecondsMinutesHours() {
        assertEquals("", AlbumDetailHelpers.formatTrackDuration(0.0))
        assertEquals("03:05", AlbumDetailHelpers.formatTrackDuration(185.0))
        assertEquals("1:02:03", AlbumDetailHelpers.formatTrackDuration(3723.0))

        assertEquals("", AlbumDetailHelpers.formatTotalDuration(0.0))
        assertEquals("45 秒", AlbumDetailHelpers.formatTotalDuration(45.0))
        assertEquals("12 分钟", AlbumDetailHelpers.formatTotalDuration(720.0))
        assertEquals("1 小时 15 分", AlbumDetailHelpers.formatTotalDuration(4500.0))
    }

    @Test
    fun deterministicAccentHue_isStableAndInRange() {
        val h1 = AlbumDetailHelpers.deterministicAccentHue("alb_demo_001")
        val h2 = AlbumDetailHelpers.deterministicAccentHue("alb_demo_001")
        assertEquals(h1, h2, 0.001f)
        assertTrue(h1 in 0f..359.99f)
    }
}
