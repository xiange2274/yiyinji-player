package com.yiyinji.player.asr

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 保守的窗口级 Silero VAD 门控：
 * - 复用 assets/silero_vad.onnx，仅对整窗做「是否包含任何可疑人声」判定，绝不裁切窗口音频；
 * - 使用极低概率门限（0.18）+ 能量上限双重保护，宁可放过也绝不误杀轻声、耳语片段；
 * - 仅跳过确认的纯静音 / 纯环境音 / 纯 BGM 窗口，大幅节省 Whisper 30s 编码器无效算力。
 */
object SileroWindowGate {
    private const val ASSET_MODEL = "silero_vad.onnx"
    private const val SAMPLE_RATE = 16000
    private const val VAD_WINDOW_SAMPLES = 512 // 32ms @ 16kHz
    internal const val VAD_PROB_THRESHOLD = 0.18f
    internal const val MIN_ACTIVE_FRAMES = 2
    internal const val SILENCE_RMS_THRESHOLD = 0.0012f
    internal const val HIGH_ENERGY_PROTECT_RMS = 0.035f

    data class GateResult(
        val hasSpeech: Boolean,
        val maxProb: Float,
        val activeFrames: Int,
        val maxRms: Float,
    )

    private val lock = Mutex()
    @Volatile private var vad: Vad? = null
    @Volatile private var initFailed: Boolean = false

    /**
     * 纯 Kotlin 窗口门控决策函数（无 Android/JNI 依赖，可直接 JVM 单测）。
     *
     * @param pcm16k 16kHz 单声道窗口 PCM
     * @param maxVadProb Silero VAD 在窗口所有 32ms 帧中的最高人声概率；null 表示 VAD 不可用
     * @param activeVadFrames 窗口中概率 >= [VAD_PROB_THRESHOLD] 的帧数
     */
    fun evaluateWindowDecision(
        pcm16k: FloatArray,
        maxVadProb: Float?,
        activeVadFrames: Int,
    ): GateResult {
        val maxRms = computeMaxFrameRms(pcm16k)
        if (maxRms < SILENCE_RMS_THRESHOLD) {
            return GateResult(
                hasSpeech = false,
                maxProb = maxVadProb ?: 0f,
                activeFrames = activeVadFrames,
                maxRms = maxRms,
            )
        }
        if (maxVadProb == null || maxVadProb.isNaN()) {
            return GateResult(
                hasSpeech = true,
                maxProb = -1f,
                activeFrames = activeVadFrames,
                maxRms = maxRms,
            )
        }
        val skip = maxVadProb < VAD_PROB_THRESHOLD &&
            activeVadFrames < MIN_ACTIVE_FRAMES &&
            maxRms < HIGH_ENERGY_PROTECT_RMS
        return GateResult(
            hasSpeech = !skip,
            maxProb = maxVadProb,
            activeFrames = activeVadFrames,
            maxRms = maxRms,
        )
    }

    /**
     * 计算窗口内 30ms 帧的最大 RMS。
     */
    internal fun computeMaxFrameRms(pcm16k: FloatArray): Float {
        if (pcm16k.isEmpty()) return 0f
        val frameSamples = (0.03 * SAMPLE_RATE).toInt() // 480 samples
        val nFrames = pcm16k.size / frameSamples
        if (nFrames <= 0) {
            var sum = 0.0
            for (v in pcm16k) sum += v.toDouble() * v.toDouble()
            return sqrt(sum / pcm16k.size).toFloat()
        }
        var maxRms = 0.0
        for (k in 0 until nFrames) {
            val s0 = k * frameSamples
            var sum = 0.0
            for (i in s0 until s0 + frameSamples) {
                val v = pcm16k[i].toDouble()
                sum += v * v
            }
            val rms = sqrt(sum / frameSamples)
            if (rms > maxRms) maxRms = rms
        }
        return maxRms.toFloat()
    }

    /**
     * 对一段切好的 16kHz 窗口 PCM 执行保守 VAD 检测；任何异常自动安全放行，绝不阻断识别。
     */
    suspend fun checkWindow(context: Context, pcm16k: FloatArray): GateResult = withContext(Dispatchers.Default) {
        val maxRms = computeMaxFrameRms(pcm16k)
        if (maxRms < SILENCE_RMS_THRESHOLD) {
            return@withContext GateResult(hasSpeech = false, maxProb = 0f, activeFrames = 0, maxRms = maxRms)
        }
        lock.withLock {
            val instance = ensureVadLocked(context)
                ?: return@withLock evaluateWindowDecision(pcm16k, maxVadProb = null, activeVadFrames = 0)
            try {
                instance.reset()
                var maxProb = 0f
                var activeFrames = 0
                val frame = FloatArray(VAD_WINDOW_SAMPLES)
                var pos = 0
                while (pos < pcm16k.size) {
                    val copyLen = min(VAD_WINDOW_SAMPLES, pcm16k.size - pos)
                    System.arraycopy(pcm16k, pos, frame, 0, copyLen)
                    if (copyLen < VAD_WINDOW_SAMPLES) {
                        java.util.Arrays.fill(frame, copyLen, VAD_WINDOW_SAMPLES, 0f)
                    }
                    val p = instance.compute(frame)
                    if (p.isNaN()) {
                        Log.w("YiyinjiPerf", "VAD compute returned NaN, fallback allow")
                        return@withLock evaluateWindowDecision(pcm16k, maxVadProb = null, activeVadFrames = 0)
                    }
                    if (p > maxProb) maxProb = p
                    if (p >= VAD_PROB_THRESHOLD) activeFrames++
                    pos += VAD_WINDOW_SAMPLES
                }
                evaluateWindowDecision(pcm16k, maxVadProb = maxProb, activeVadFrames = activeFrames)
            } catch (t: Throwable) {
                Log.w("YiyinjiPerf", "VAD compute failed, fallback allow: ${t.message}")
                evaluateWindowDecision(pcm16k, maxVadProb = null, activeVadFrames = 0)
            }
        }
    }

    private fun ensureVadLocked(context: Context): Vad? {
        vad?.let { return it }
        if (initFailed) return null
        return try {
            val sileroCfg = SileroVadModelConfig().apply {
                model = ASSET_MODEL
                threshold = VAD_PROB_THRESHOLD
                minSilenceDuration = 0.25f
                minSpeechDuration = 0.06f
                windowSize = VAD_WINDOW_SAMPLES
                maxSpeechDuration = 30.0f
            }
            val cfg = VadModelConfig().apply {
                sileroVadModelConfig = sileroCfg
                sampleRate = SAMPLE_RATE
                numThreads = 1
                provider = "cpu"
                debug = false
            }
            val created = Vad(context.applicationContext.assets, cfg)
            vad = created
            created
        } catch (t: Throwable) {
            initFailed = true
            Log.w("YiyinjiPerf", "Silero VAD init failed, disabled: ${t.message}")
            null
        }
    }

    fun release() {
        if (lock.tryLock()) {
            try {
                runCatching { vad?.release() }
                vad = null
            } finally {
                lock.unlock()
            }
        }
    }
}
