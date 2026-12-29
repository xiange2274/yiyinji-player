package com.yiyinji.player.asr

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class AsrWindowPlannerTest {
    @Test
    fun streamer_cuts_at_quiet_valleys_and_preserves_audio() = runBlocking {
        // Build 130s audio: 4s loud tone, 2s near silence repeating (40s cycle approx)
        val sr = 16000
        val total = 130 * sr
        val full = FloatArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / sr
            val phase = t % 6.0
            full[i] = if (phase < 4.0) (0.3 * sin(2 * Math.PI * 220 * t)).toFloat() else 0.0002f
        }
        val out = ArrayList<AsrWindowPlanner.PcmWindow>()
        val streamer = AsrWindowPlanner.Streamer(targetSec = 20.0, searchRadiusSec = 4.5, onWindow = { out.add(it) })
        // Feed in odd irregular chunk sizes to test resampling continuity assumptions
        var pos = 0
        val sizes = intArrayOf(250000, 170000, 300000, 150000)
        var k = 0
        while (pos < full.size) {
            val len = minOf(sizes[k % sizes.size], full.size - pos)
            streamer.append(full.copyOfRange(pos, pos + len), pos.toDouble() / sr)
            pos += len
            k++
        }
        streamer.finish()

        assertTrue("Should produce multiple windows, got ${out.size}", out.size >= 4)
        // All windows cover [0, 130] contiguously with zero gaps and zero overlaps
        assertEquals(0L, out.first().startSample)
        assertEquals(total.toLong(), out.last().endSample)
        for (i in 1 until out.size) {
            assertEquals(out[i - 1].endSample, out[i].startSample)
        }
        // Cuts should be placed inside the quiet 2s gaps: quiet intervals are [4,6], [10,12], [16,18]...
        for (i in 0 until out.size - 1) {
            val cutSec = out[i].endSec
            val mod = cutSec % 6.0
            assertTrue("Cut at $cutSec should fall in quiet zone [4,6] mod 6", mod >= 3.8 && mod <= 6.2)
        }
    }

    @Test
    fun streamer_skips_near_zero_silence_windows() = runBlocking {
        val sr = 16000
        val zeros = FloatArray(60 * sr) { 0.0001f } // pure silence
        val out = ArrayList<AsrWindowPlanner.PcmWindow>()
        val streamer = AsrWindowPlanner.Streamer(targetSec = 20.0, onWindow = { out.add(it) })
        streamer.append(zeros, 0.0)
        streamer.finish()
        assertTrue(out.isEmpty())
    }

    @Test
    fun whisper_segments_align_to_silence_between_two_sentences() {
        // 16s window: sentence A spoken 1.0~5.0s, silence 5.0~6.0s, sentence B spoken 6.0~14.0s
        val sr = 16000
        val pcm = FloatArray(16 * sr)
        for (i in 0 until pcm.size) {
            val t = i.toDouble() / sr
            val active = (t in 1.0..5.0) || (t in 6.0..14.0)
            pcm[i] = if (active) (0.25 * sin(2 * Math.PI * 300 * t)).toFloat() else 0.0002f
        }
        val text = "おはようございます。今日もいい天気ですね、一緒に頑張りましょうね"
        val segs = AsrWindowPlanner.whisperWindowToSegments(10.0, 26.0, pcm, text, snapBoundaries = true)
        assertEquals(2, segs.size)
        // First segment should start near 11.0s (10 + 1.0), not 10.0s
        assertTrue("seg0 start=${segs[0].start}", segs[0].start in 10.4..11.3)
        // Second segment should start near 16.0s (10 + 6.0), close to silence end!
        assertTrue("seg1 start=${segs[1].start}", segs[1].start in 15.0..16.4)
        assertTrue(segs[0].end <= segs[1].start + 0.001)
    }

    @Test
    fun ctc_tokens_handle_space_prefix_multichar_and_gaps() {
        val tokens = arrayOf("<blk>", " ", "こ", "ん", "に", "ち", "は", "。", "元", "気", "です", "▁", "か", "？")
        val ts = floatArrayOf(0.0f, 0.0f, 0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 1.2f, 1.3f, 1.4f, 1.5f, 1.6f, 1.7f)
        // 14 tokens, 14 timestamps; offset 10.0s
        val segs = AsrWindowPlanner.ctcTokensToSegments(tokens, ts, 10.0, maxGapSec = 0.65, maxChars = 36)
        assertEquals("Expected 2 segments, got $segs", 2, segs.size)
        assertEquals("こんにちは。", segs[0].ja)
        assertEquals("元気ですか？", segs[1].ja)
        assertTrue("seg0 start=${segs[0].start}", segs[0].start in 10.05..10.2)
        assertTrue("seg1 start=${segs[1].start}", segs[1].start in 11.15..11.3)
    }

    @Test
    fun whisper_splits_on_ellipsis_keeping_trailing_punctuation() {
        val text = "えっと…あの、すみません……今日の予定を確認してもいいですか。  … 次の話題に移ります！"
        val parts = AsrWindowPlanner.splitByPunctuation(text, maxLen = 26)
        assertTrue("Expected at least 4 parts, got $parts", parts.size >= 4)
        assertEquals("えっと…", parts[0])
        assertTrue("Ellipsis must stay attached, got: $parts", parts[1].startsWith("あの"))
        // No standalone punctuation-only fragment
        assertTrue(parts.none { p -> p.none { ch -> ch.isLetterOrDigit() } })
    }

    @Test
    fun ctc_cues_never_overlap_and_use_real_token_starts() {
        val tokens = arrayOf("あ", "い", "。", "う", "え")
        val ts = floatArrayOf(0.10f, 0.30f, 0.45f, 0.62f, 0.80f) // gap 0.17 after 。 (<0.6)
        val segs = AsrWindowPlanner.ctcTokensToSegments(tokens, ts, 5.0, maxGapSec = 0.6, maxChars = 32)
        assertEquals(2, segs.size)
        assertEquals("あい。", segs[0].ja)
        assertEquals("うえ", segs[1].ja)
        assertEquals(5.10, segs[0].start, 0.01)
        assertEquals(5.62, segs[1].start, 0.01) // exact real start, not pushed late
        assertTrue("No overlap: ${segs[0].end} vs ${segs[1].start}", segs[0].end <= segs[1].start + 0.001)
    }

    @Test
    fun anime_whisper_windows_stay_below_whisper_limit_and_align() = runBlocking {
        val sr = 16000
        val total = 70 * sr
        val pcm = FloatArray(total) { i ->
            val t = i.toDouble() / sr
            val phase = t % 7.0
            if (phase < 5.5) (0.25 * sin(2 * Math.PI * 260 * t)).toFloat() else 0.0002f
        }
        val windows = ArrayList<AsrWindowPlanner.PcmWindow>()
        val streamer = AsrWindowPlanner.Streamer(
            targetSec = AsrProfiles.ANIME_WHISPER.windowTargetSec,
            searchRadiusSec = AsrProfiles.ANIME_WHISPER.windowSearchRadiusSec,
            onWindow = { windows.add(it) },
        )
        streamer.append(pcm, 0.0)
        streamer.finish()

        assertTrue("Expected >= 4 windows for 70s audio, got ${windows.size}", windows.size >= 4)
        assertEquals(0L, windows.first().startSample)
        assertEquals(total.toLong(), windows.last().endSample)
        for (i in windows.indices) {
            assertTrue("Window $i duration=${windows[i].durationSec} must be <= 25.0s", windows[i].durationSec <= 25.0)
            if (i > 0) assertEquals(windows[i - 1].endSample, windows[i].startSample)
        }

        val firstWin = windows.first()
        val segs = AsrWindowPlanner.whisperWindowToSegments(
            windowStartSec = firstWin.startSec,
            windowEndSec = firstWin.endSec,
            pcm = firstWin.pcm,
            rawText = "おはようございます。今日はいい天気ですね…一緒に頑張りましょう！",
            snapBoundaries = true,
        )
        assertEquals(3, segs.size)
        for (i in 1 until segs.size) {
            assertTrue("Monotonic timestamps required: ${segs[i - 1]} vs ${segs[i]}", segs[i - 1].end <= segs[i].start + 0.001)
        }
    }
}
