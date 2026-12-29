package com.yiyinji.player.asr

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 基于 sherpa-onnx 的常驻内存离线识别引擎（支持 Whisper / NeMo CTC / Transducer 三类模型）。
 * - 模型全局单例常驻内存；所有原生模型的创建、释放与 decode 都在同一把 [lock] 下完成，杜绝 use-after-free；
 * - 非挂起 [releaseModel] 若恰逢窗口 decode 执行中，则置延迟释放标志，在当次 decode 结束时立刻释放，绝不阻塞主线程；
 * - 若用户中途切换模型档案，[transcribeChunk] 会在锁内自动比对 [loadedKey] 并重新载入目标模型，保证进行中的任务稳定完成；
 * - Whisper：配合 [AsrWindowPlanner] 的有声包络 + 句间能量低谷吸附生成真实时间戳，保留幻觉过滤与非人声标注；
 * - NeMo CTC（Parakeet 日语版等）：利用模型原生逐 token 时间戳直接断句，零比例硬摊误差、无自回归循环。
 */
object SherpaAsrEngine : SpeechRecognizer {
    private val lock = Mutex()
    @Volatile private var recognizer: OfflineRecognizer? = null
    @Volatile private var loadedKey: String = ""
    @Volatile private var loadedKind: AsrEngineKind = AsrEngineKind.WHISPER
    @Volatile private var pendingRelease: Boolean = false

    override val isModelLoaded: Boolean
        get() = recognizer != null

    private fun effectiveFeatureDim(kind: AsrEngineKind, featureDim: Int): Int =
        if (kind == AsrEngineKind.WHISPER) featureDim else 80

    private fun computeKey(modelDir: File, kind: AsrEngineKind, numThreads: Int, featureDim: Int, tailPaddings: Int): String {
        val effFeature = effectiveFeatureDim(kind, featureDim)
        val sig = when (kind) {
            AsrEngineKind.WHISPER -> sigFiles(ModelFiles.findEncoder(modelDir), ModelFiles.findDecoder(modelDir), ModelFiles.findTokens(modelDir))
            AsrEngineKind.NEMO_CTC -> sigFiles(ModelFiles.findCtcModel(modelDir), ModelFiles.findTokens(modelDir))
            AsrEngineKind.TRANSDUCER -> sigFiles(ModelFiles.findEncoder(modelDir), ModelFiles.findDecoder(modelDir), ModelFiles.findJoiner(modelDir), ModelFiles.findTokens(modelDir))
        }
        return "$kind|feat=$effFeature|tail=$tailPaddings|thr=$numThreads|$sig"
    }

    private fun sigFiles(vararg files: File?): String =
        files.joinToString("|") { f -> if (f != null) "${f.absolutePath}:${f.length()}:${f.lastModified()}" else "null" }

    override suspend fun warmup(modelDir: File, numThreads: Int, onStatus: (String) -> Unit): Boolean =
        warmupWithProfile(modelDir, numThreads, AsrEngineKind.WHISPER, featureDim = 128, tailPaddings = 300, onStatus)

    suspend fun warmupWithProfile(
        modelDir: File,
        numThreads: Int,
        kind: AsrEngineKind,
        featureDim: Int,
        tailPaddings: Int,
        onStatus: (String) -> Unit,
    ): Boolean = withContext(Dispatchers.Default) {
        lock.withLock {
            warmupLocked(modelDir, numThreads, kind, featureDim, tailPaddings, onStatus)
        }
    }

    /** 调用方必须已持有 [lock]。内部不挂起。 */
    private fun warmupLocked(
        modelDir: File,
        numThreads: Int,
        kind: AsrEngineKind,
        featureDim: Int,
        tailPaddings: Int,
        onStatus: (String) -> Unit,
    ): Boolean {
        val key = computeKey(modelDir, kind, numThreads, featureDim, tailPaddings)
        val effFeature = effectiveFeatureDim(kind, featureDim)
        pendingRelease = false
        if (recognizer != null && loadedKey == key) {
            onStatus("模型已在内存中")
            return true
        }
        onStatus("正在释放旧识别模型…")
        releaseNativeUnsafe()
        onStatus("正在把识别模型加载进内存…")

        val tok = ModelFiles.findTokens(modelDir)
            ?: throw IllegalStateException("模型目录缺少 tokens.txt：${modelDir.absolutePath}")
        val modelCfg = OfflineModelConfig()
        when (kind) {
            AsrEngineKind.WHISPER -> {
                val enc = ModelFiles.findEncoder(modelDir)
                    ?: throw IllegalStateException("模型目录中找不到 encoder ONNX：${modelDir.absolutePath}")
                val dec = ModelFiles.findDecoder(modelDir)
                    ?: throw IllegalStateException("模型目录中找不到 decoder ONNX：${modelDir.absolutePath}")
                val whisperCfg = OfflineWhisperModelConfig()
                whisperCfg.encoder = enc.absolutePath
                whisperCfg.decoder = dec.absolutePath
                whisperCfg.language = "ja"
                whisperCfg.task = "transcribe"
                whisperCfg.tailPaddings = tailPaddings
                // 实测开启 segment/token timestamps 会在读取 tokens 时触发 JNI UTF-8 异常，保持关闭
                whisperCfg.enableTokenTimestamps = false
                whisperCfg.enableSegmentTimestamps = false
                modelCfg.whisper = whisperCfg
                modelCfg.modelType = "whisper"
            }
            AsrEngineKind.NEMO_CTC -> {
                val m = ModelFiles.findCtcModel(modelDir)
                    ?: throw IllegalStateException("模型目录中找不到 CTC model.onnx / model.int8.onnx：${modelDir.absolutePath}")
                val nemoCfg = OfflineNemoEncDecCtcModelConfig()
                nemoCfg.model = m.absolutePath
                modelCfg.nemo = nemoCfg
                modelCfg.modelType = "nemo_ctc"
            }
            AsrEngineKind.TRANSDUCER -> {
                val enc = ModelFiles.findEncoder(modelDir)
                    ?: throw IllegalStateException("模型目录中找不到 transducer encoder ONNX")
                val dec = ModelFiles.findDecoder(modelDir)
                    ?: throw IllegalStateException("模型目录中找不到 transducer decoder ONNX")
                val join = ModelFiles.findJoiner(modelDir)
                    ?: throw IllegalStateException("模型目录中找不到 transducer joiner ONNX")
                val trCfg = OfflineTransducerModelConfig()
                trCfg.encoder = enc.absolutePath
                trCfg.decoder = dec.absolutePath
                trCfg.joiner = join.absolutePath
                modelCfg.transducer = trCfg
                modelCfg.modelType = "transducer"
            }
        }
        modelCfg.tokens = tok.absolutePath
        modelCfg.numThreads = numThreads.coerceIn(1, 8)
        modelCfg.debug = false
        modelCfg.provider = "cpu"

        val recCfg = OfflineRecognizerConfig()
        recCfg.featConfig = FeatureConfig(sampleRate = 16000, featureDim = effFeature)
        recCfg.modelConfig = modelCfg
        recCfg.decodingMethod = "greedy_search"

        try {
            val created = OfflineRecognizer(null, recCfg)
            recognizer = created
            loadedKey = key
            loadedKind = kind
            pendingRelease = false
            onStatus("模型已常驻内存")
            return true
        } catch (t: Throwable) {
            releaseNativeUnsafe()
            throw IllegalStateException("加载识别模型失败：${t.message ?: t.javaClass.simpleName}", t)
        }
    }

    /** 调用方必须已持有 [lock]。 */
    private fun releaseNativeUnsafe() {
        try { recognizer?.release() } catch (_: Throwable) {}
        recognizer = null
        loadedKey = ""
        pendingRelease = false
    }

    override fun releaseModel() {
        if (lock.tryLock()) {
            try {
                releaseNativeUnsafe()
            } finally {
                lock.unlock()
            }
        } else {
            // 当前正有窗口 decode 在跑：置延迟释放标志，decode 结束后第一时间释放，避免并发释放 native 指针
            pendingRelease = true
        }
    }

    /**
     * 默认接口实现：识别一整段 PCM（时间从 0 开始，过长时内部按能量低谷细分成小窗）。
     */
    override suspend fun transcribe(
        samples16k: FloatArray,
        modelDir: File,
        numThreads: Int,
        isCancelled: () -> Boolean,
        onProgress: (Float, String) -> Unit,
    ): List<AsrSegment> = transcribeChunk(
        samples16k = samples16k,
        chunkStartSec = 0.0,
        modelDir = modelDir,
        numThreads = numThreads,
        kind = loadedKind,
        isCancelled = isCancelled,
        onProgress = onProgress,
        tailPaddings = 300,
    )

    /**
     * 识别一段已经由 [AsrWindowPlanner] 在能量低谷切好的窗口 PCM。
     * @param chunkStartSec 该 PCM 在原音轨中的起点（秒）
     * @param tailPaddings Whisper 尾部补零参数（默认 -1 或按档案传入）
     * @return 时间已加上 [chunkStartSec] 偏移的绝对时间 AsrSegment 列表（已做清理）
     */
    suspend fun transcribeChunk(
        samples16k: FloatArray,
        chunkStartSec: Double,
        modelDir: File,
        numThreads: Int,
        kind: AsrEngineKind,
        isCancelled: () -> Boolean,
        onProgress: (Float, String) -> Unit = { _, _ -> },
        tailPaddings: Int = 300,
        featureDim: Int = if (kind == AsrEngineKind.WHISPER) 128 else 80,
    ): List<AsrSegment> = withContext(Dispatchers.Default) {
        val sr = 16000
        if (samples16k.size < sr / 5) {
            onProgress(1f, "音频过短")
            return@withContext emptyList()
        }

        // 若输入过长（Whisper >25s 或 CTC >60s），先用能量低谷切窗器细分成小窗逐窗识别，保证时间轴与精度
        val maxSingleSec = if (kind == AsrEngineKind.WHISPER) 25.0 else 60.0
        if (samples16k.size.toDouble() / sr > maxSingleSec) {
            val parts = ArrayList<AsrSegment>()
            val windows = ArrayList<AsrWindowPlanner.PcmWindow>()
            val streamer = AsrWindowPlanner.Streamer(
                targetSec = minOf(20.0, maxSingleSec * 0.8),
                searchRadiusSec = 4.0,
            ) { w -> windows.add(w) }
            streamer.append(samples16k, chunkStartSec)
            streamer.finish()
            for (w in windows) {
                if (isCancelled()) throw CancellationException("识别已取消")
                val sub = transcribeChunk(
                    samples16k = w.pcm,
                    chunkStartSec = w.startSec,
                    modelDir = modelDir,
                    numThreads = numThreads,
                    kind = kind,
                    isCancelled = isCancelled,
                    tailPaddings = tailPaddings,
                    featureDim = featureDim,
                )
                parts.addAll(sub)
            }
            onProgress(1f, "识别完成")
            return@withContext AsrWindowPlanner.stabilizeSegments(parts.sortedBy { it.start })
        }

        if (isCancelled()) throw CancellationException("识别已取消")

        // 在锁内完成「确保模型就绪 + createStream + decode + getResult + release(stream)」，返回纯 JVM 结果后再做后处理
        val result: OfflineRecognizerResult = lock.withLock {
            val key = computeKey(modelDir, kind, numThreads, featureDim, tailPaddings)
            if (recognizer == null || loadedKey != key) {
                val ok = warmupLocked(modelDir, numThreads, kind, featureDim, tailPaddings) { }
                if (!ok || recognizer == null) throw IllegalStateException("识别模型自动载入失败")
            }
            if (isCancelled()) throw CancellationException("识别已取消")
            val rec = recognizer ?: throw IllegalStateException("识别模型未载入内存")
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(samples16k, sr)
                rec.decode(stream)
                rec.getResult(stream)
            } finally {
                try { stream.release() } catch (_: Exception) {}
                if (pendingRelease) releaseNativeUnsafe()
            }
        }

        val chunkEndSec = chunkStartSec + samples16k.size.toDouble() / sr
        val segs: List<AsrSegment> = when (kind) {
            AsrEngineKind.WHISPER -> {
                AsrWindowPlanner.whisperWindowToSegments(
                    windowStartSec = chunkStartSec,
                    windowEndSec = chunkEndSec,
                    pcm = samples16k,
                    rawText = result.text.orEmpty(),
                    textFilter = { s -> !isHallucination(s) },
                ).map { it.copy(nonSpeech = isNonLexicalFillerOnly(it.ja)) }
            }
            AsrEngineKind.NEMO_CTC -> {
                val toks = result.tokens
                val ts = result.timestamps
                val fromTokens = if (toks.isNotEmpty() && ts.isNotEmpty() && toks.size == ts.size) {
                    AsrWindowPlanner.ctcTokensToSegments(
                        tokens = toks,
                        timestamps = ts,
                        offsetSec = chunkStartSec,
                        maxGapSec = 0.5,
                        maxChars = 36,
                        textFilter = { s -> !isHallucination(s) },
                    )
                } else {
                    emptyList()
                }
                val finalSegs = if (fromTokens.isNotEmpty() || result.text.isNullOrBlank()) {
                    fromTokens
                } else {
                    AsrWindowPlanner.whisperWindowToSegments(
                        windowStartSec = chunkStartSec,
                        windowEndSec = chunkEndSec,
                        pcm = samples16k,
                        rawText = result.text.orEmpty(),
                        textFilter = { s -> !isHallucination(s) },
                    )
                }
                finalSegs.map { it.copy(nonSpeech = isNonLexicalFillerOnly(it.ja)) }
            }
            AsrEngineKind.TRANSDUCER -> {
                val toks = result.tokens
                val ts = result.timestamps
                val segs = if (toks.isNotEmpty() && ts.isNotEmpty() && toks.size == ts.size) {
                    AsrWindowPlanner.ctcTokensToSegments(tokens = toks, timestamps = ts, offsetSec = chunkStartSec, textFilter = { s -> !isHallucination(s) })
                } else {
                    AsrWindowPlanner.whisperWindowToSegments(
                        windowStartSec = chunkStartSec,
                        windowEndSec = chunkEndSec,
                        pcm = samples16k,
                        rawText = result.text.orEmpty(),
                        textFilter = { s -> !isHallucination(s) },
                    )
                }
                segs.map { it.copy(nonSpeech = isNonLexicalFillerOnly(it.ja)) }
            }
        }
        // 极低能量 BGM / 底噪窗过滤：仅当窗口最大 30ms RMS < 0.010（高于 3 倍响 BGM 峰值 0.0090、低于实测轻人声峰值 0.0125）且有效字 ≤2 时丢弃，防纯 BGM 蹦「うん。」
        val filteredSegs = if (isLowEnergyBgmArtifact(samples16k, segs)) emptyList() else segs
        onProgress(1f, "窗口识别完成")
        filteredSegs
    }

    private fun isLowEnergyBgmArtifact(pcm: FloatArray, segs: List<AsrSegment>): Boolean {
        val contentChars = segs.sumOf { s ->
            s.ja.count { ch -> ch.isLetterOrDigit() || ch.code in 0x3040..0x30FF || ch.code in 0x4E00..0x9FFF }
        }
        if (contentChars > 2) return false
        val win = (0.03 * 16000).toInt()
        val nf = pcm.size / win
        if (nf <= 0) return false
        var maxRms = 0.0
        for (k in 0 until nf) {
            val s0 = k * win
            var sum = 0.0
            for (i in s0 until s0 + win) {
                val v = pcm[i].toDouble()
                sum += v * v
            }
            val r = kotlin.math.sqrt(sum / win)
            if (r > maxRms) maxRms = r
        }
        return maxRms < 0.010
    }

    private val HALLUCINATIONS = listOf(
        "ご視聴ありがとうございました", "ご視聴ありがとう", "チャンネル登録お願いします", "チャンネル登録して",
        "字幕制作", "Provided by", "Subtitles by",
    )

    private fun isHallucination(s: String): Boolean {
        val compact = s.replace(Regex("[\\s、。・！？!?…\\.\\-…]"), "")
        if (compact.isEmpty()) return true
        for (h in HALLUCINATIONS) {
            if (s.contains(h) && compact.length <= h.length + 4) return true
        }
        if (compact.length >= 16) {
            val distinctRatio = compact.toSet().size.toDouble() / compact.length
            if (distinctRatio < 0.12) return true
        }
        return false
    }

    private val PROTECT_WORDS = setOf("うん", "はい", "だめ", "あら", "先生", "いい", "え", "え?", "え？", "そう", "ほら", "もう")

    private fun isNonLexicalFillerOnly(s: String): Boolean {
        val compact = s.replace(Regex("[\\s。、…\\.!?！？〜ー]+"), "")
        if (compact in PROTECT_WORDS) return false
        if (compact.length <= 1) return true
        val moanChars = compact.count { it in "あぁんっはふくきひみ" }
        val ratio = moanChars.toDouble() / compact.length
        return compact.length <= 10 && ratio >= 0.75 && !containsHanKanji(compact)
    }

    private fun containsHanKanji(s: String): Boolean = s.any { it.code in 0x4E00..0x9FFF }
}
