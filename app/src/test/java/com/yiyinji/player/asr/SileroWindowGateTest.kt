package com.yiyinji.player.asr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SileroWindowGateTest {

    private fun makeTone(durationSec: Double, amplitude: Float): FloatArray {
        val n = (durationSec * 16000).toInt()
        return FloatArray(n) { i ->
            (amplitude * sin(2.0 * Math.PI * 300.0 * i / 16000.0)).toFloat()
        }
    }

    @Test
    fun skips_near_zero_silence_without_vad() {
        val silence = FloatArray(16000 * 5) { 0.0005f }
        val res = SileroWindowGate.evaluateWindowDecision(silence, maxVadProb = 0.9f, activeVadFrames = 10)
        assertFalse("Near-zero silence should be skipped", res.hasSpeech)
    }

    @Test
    fun skips_low_energy_ambient_when_vad_prob_is_very_low() {
        // 模拟轻 BGM/环境底噪（RMS ~ 0.01，但 Silero 认为无人声）
        val ambient = makeTone(5.0, amplitude = 0.014f) // RMS ~ 0.010
        val res = SileroWindowGate.evaluateWindowDecision(ambient, maxVadProb = 0.05f, activeVadFrames = 0)
        assertFalse("Ambient window with maxProb=0.05 should be skipped", res.hasSpeech)
    }

    @Test
    fun keeps_whisper_speech_even_at_low_energy() {
        // 模拟轻耳语（RMS ~ 0.008，VAD 最高概率 0.22 且有 2 帧）
        val whisper = makeTone(5.0, amplitude = 0.011f)
        val res = SileroWindowGate.evaluateWindowDecision(whisper, maxVadProb = 0.22f, activeVadFrames = 2)
        assertTrue("Whisper speech must be preserved", res.hasSpeech)
    }

    @Test
    fun protects_high_energy_audio_even_if_vad_prob_low() {
        // 模拟近距轻声/气声（能量较高但 VAD 概率低），绝不误杀
        val loudBreath = makeTone(5.0, amplitude = 0.085f) // RMS ~ 0.060 > 0.035
        val res = SileroWindowGate.evaluateWindowDecision(loudBreath, maxVadProb = 0.10f, activeVadFrames = 0)
        assertTrue("High-energy audio must be protected from VAD skip", res.hasSpeech)
    }

    @Test
    fun allows_window_safely_when_vad_unavailable() {
        val speech = makeTone(5.0, amplitude = 0.02f)
        val res = SileroWindowGate.evaluateWindowDecision(speech, maxVadProb = null, activeVadFrames = 0)
        assertTrue("Null VAD must fall back to allow", res.hasSpeech)
    }
}
