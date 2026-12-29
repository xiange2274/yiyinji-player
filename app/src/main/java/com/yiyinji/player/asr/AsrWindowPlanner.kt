package com.yiyinji.player.asr

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * 纯 Kotlin（零 Android 依赖，可 JVM 单测）的 ASR 切窗与字幕时间戳规划器。
 *
 * 核心思路：
 * 1) EnergySnap：不依赖 Silero 阈值去「删人声」（BGM/耳语下气声极易被 VAD 误删），
 *    而是每 targetSec 附近找 50ms RMS 能量低谷下刀，窗口连续覆盖全部音频、不在单词中间硬切；
 *    近零静音窗（峰值 < peakSkipThreshold）直接跳过不送 ASR，避免纯静音幻觉。
 * 2) Whisper 句内时间：用有声包络收紧首尾 [voicedStart, voicedEnd]，按句非空白字数初分权重，
 *    再把内部相邻句边界吸附到附近 ±snapRadiusSec 内的能量低谷，避免机械比例摊平导致的字幕早晚漂移。
 * 3) CTC（如 Parakeet）逐 token 时间戳：按真实 token 时间戳与停顿断句，字幕直接对齐开口时间。
 */
object AsrWindowPlanner {
    const val SR = 16000

    data class PcmWindow(
        val startSample: Long,
        val endSample: Long,
        val pcm: FloatArray,
    ) {
        val startSec: Double get() = startSample.toDouble() / SR
        val endSec: Double get() = endSample.toDouble() / SR
        val durationSec: Double get() = (endSample - startSample).toDouble() / SR
    }

    /**
     * 流式能量低谷切窗器：按顺序接收 16kHz 单声道 PCM（允许任意块大小，但时间需按 startSec 单调连续），
     * 一旦缓冲区已足够安全切出下一个完整窗口就通过 [onWindow] 回调（suspend，可同步执行 ASR 推理）。
     * 内存只保留当前未切出的部分（约 target + searchRadius 秒量级）。
     */
    class Streamer(
        private val targetSec: Double = 20.0,
        private val searchRadiusSec: Double = 4.5,
        private val minWindowSec: Double = 4.0,
        private val peakSkipThreshold: Float = 0.0008f,
        private val onWindow: suspend (PcmWindow) -> Unit,
    ) {
        private var buf = FloatArray(maxOf(SR * 16, (targetSec * SR).toInt()))
        private var bufStartSample = 0L // buf[0] 对应的全局采样下标
        private var totalEndSample = 0L // 已接收到的最大全局采样下标（exclusive）
        private var nextCutSample = 0L // 下一个窗口的起点全局采样下标

        private val frameSamples = (0.05 * SR).toInt() // 800 samples = 50ms

        suspend fun append(pcm: FloatArray, chunkStartSec: Double) {
            if (pcm.isEmpty()) return
            val incomingStart = round(chunkStartSec * SR).toLong()
            val incomingEnd = incomingStart + pcm.size
            if (incomingEnd <= nextCutSample) return // 已消费过的重叠旧数据，忽略

            // 计算需要覆盖的全局范围：不早于 nextCutSample
            val needStart = min(bufStartSample, max(nextCutSample, incomingStart))
            val needEnd = max(totalEndSample, incomingEnd)
            ensureCapacityFor(needStart, needEnd)

            // 写入数据
            val dstOffset = (incomingStart - bufStartSample).toInt()
            val srcOffset = if (dstOffset < 0) -dstOffset else 0
            val writeOffset = max(0, dstOffset)
            val copyCount = min(pcm.size - srcOffset, buf.size - writeOffset)
            if (copyCount > 0) {
                System.arraycopy(pcm, srcOffset, buf, writeOffset, copyCount)
            }
            if (incomingEnd > totalEndSample) totalEndSample = incomingEnd

            // 流式安全切窗条件：剩余未切音频 > target + searchRadius + 2s，保证切点后还能给后续留出余量
            val safeRemSamples = ((targetSec + 2.0 + searchRadiusSec) * SR).toLong()
            while (totalEndSample - nextCutSample > safeRemSamples) {
                val cut = findBestCutSample(nextCutSample, totalEndSample, forFinalFlush = false)
                emitWindow(nextCutSample, cut)
                nextCutSample = cut
            }
            compactBuffer()
        }

        suspend fun finish() {
            val durSamples = totalEndSample - nextCutSample
            if (durSamples <= 0L) return
            while (totalEndSample - nextCutSample > ((targetSec + 2.0) * SR).toLong()) {
                val cut = findBestCutSample(nextCutSample, totalEndSample, forFinalFlush = true)
                emitWindow(nextCutSample, cut)
                nextCutSample = cut
            }
            emitWindow(nextCutSample, totalEndSample)
            nextCutSample = totalEndSample
            compactBuffer()
        }

        private suspend fun emitWindow(startSample: Long, endSample: Long) {
            if (endSample - startSample < SR / 5) return // <0.2s 不单独送
            val from = ((startSample - bufStartSample).coerceIn(0L, buf.size.toLong())).toInt()
            val to = ((endSample - bufStartSample).coerceIn(0L, buf.size.toLong())).toInt()
            if (to <= from) return
            val slice = buf.copyOfRange(from, to)
            var peak = 0f
            for (v in slice) {
                val a = if (v < 0f) -v else v
                if (a > peak) peak = a
            }
            if (peak < peakSkipThreshold) return // 近零静音窗口跳过
            onWindow(PcmWindow(startSample, endSample, slice))
        }

        private fun findBestCutSample(winStart: Long, winEnd: Long, forFinalFlush: Boolean): Long {
            val targetCut = winStart + (targetSec * SR).toLong()
            val minCut = winStart + (minWindowSec * SR).toLong()
            val lo = max(minCut, targetCut - (searchRadiusSec * SR).toLong())
            val tailReserveSec = if (forFinalFlush) 1.0 else 2.0
            val hi = min(winEnd - (tailReserveSec * SR).toLong(), targetCut + (searchRadiusSec * SR).toLong())
            if (hi <= lo) return targetCut.coerceIn(winStart + SR, winEnd - SR / 2)
            // 预计算该搜索区间所有 50ms 帧的 RMS，取能量最低的一帧中点
            val rmsFrames = computeRmsFrames(winStart, winEnd, frameSamples)
            val fLo = ((lo - winStart) / frameSamples).toInt().coerceIn(0, rmsFrames.size - 1)
            val fHi = (((hi - winStart) / frameSamples).toInt()).coerceIn(fLo, rmsFrames.size - 1)
            var bestIdx = fLo
            var bestRms = Float.MAX_VALUE
            for (f in fLo..fHi) {
                if (rmsFrames[f] < bestRms) {
                    bestRms = rmsFrames[f]
                    bestIdx = f
                }
            }
            val cut = winStart + bestIdx.toLong() * frameSamples + frameSamples / 2
            return cut.coerceIn(winStart + SR / 2, winEnd - SR / 2)
        }

        private fun computeRmsFrames(startSample: Long, endSample: Long, step: Int): FloatArray {
            val from = (startSample - bufStartSample).coerceIn(0L, buf.size.toLong()).toInt()
            val to = (endSample - bufStartSample).coerceIn(0L, buf.size.toLong()).toInt()
            val n = max(1, (to - from + step - 1) / step)
            val out = FloatArray(n)
            var idx = 0
            var p = from
            while (p < to && idx < n) {
                val end = min(to, p + step)
                var sum = 0.0
                for (i in p until end) {
                    val v = buf[i].toDouble()
                    sum += v * v
                }
                val len = max(1, end - p)
                out[idx++] = sqrt(sum / len).toFloat()
                p = end
            }
            while (idx < n) { out[idx++] = 0f }
            return out
        }

        private fun ensureCapacityFor(needStart: Long, needEnd: Long) {
            if (needStart < bufStartSample) {
                // 理论上 nextCutSample 单调递增后不会回退写更老数据；防御性平移
                val shift = (bufStartSample - needStart).toInt()
                if (shift > 0) {
                    val keep = (totalEndSample - bufStartSample).toInt().coerceIn(0, buf.size - shift)
                    System.arraycopy(buf, 0, buf, shift, keep)
                }
                bufStartSample = needStart
            }
            val neededSize = (needEnd - bufStartSample).toInt()
            if (neededSize <= buf.size) return
            var newCap = max(buf.size * 2, neededSize + SR * 8)
            while (newCap < neededSize) newCap *= 2
            buf = buf.copyOf(newCap)
        }

        private fun compactBuffer() {
            // 始终保留 nextCutSample 之前 0.5s 供未来滑动计算（不保留已消费的整段）
            val keepFrom = nextCutSample - SR / 2
            if (keepFrom <= bufStartSample) return
            val drop = (keepFrom - bufStartSample).toInt().coerceIn(0, buf.size)
            if (drop > 0) {
                val rem = buf.size - drop
                if (rem > 0) System.arraycopy(buf, drop, buf, 0, rem)
                java.util.Arrays.fill(buf, max(0, rem), buf.size, 0f)
                bufStartSample += drop
            }
        }
    }

    /**
     * 预计算的窗口能量包络（供 Whisper 句内时间戳分配与低谷吸附用）。
     */
    class EnergyEnvelope(private val pcm: FloatArray, private val windowStartSec: Double) {
        private val frameSec = 0.03 // 30ms RMS（与基准测试参考实现一致）
        private val winSamples = (0.03 * SR).toInt() // 480 samples @16kHz
        val durationSec: Double = pcm.size.toDouble() / SR

        /** 有声包络区间（绝对秒）：30ms RMS >= max(0.0022, peak*0.06)，前留 0.08s 后留 0.12s */
        fun voicedSpan(): Pair<Double, Double> {
            val endSec = windowStartSec + durationSec
            val nf = max(1, pcm.size / winSamples)
            val rms = DoubleArray(nf)
            for (k in 0 until nf) {
                val s0 = k * winSamples
                var sum = 0.0
                for (i in s0 until min(pcm.size, s0 + winSamples)) {
                    val v = pcm[i].toDouble()
                    sum += v * v
                }
                rms[k] = sqrt(sum / winSamples + 1e-12)
            }
            var peak = 0.0
            for (r in rms) if (r > peak) peak = r
            if (peak <= 0.0) return windowStartSec to endSec
            val thr = max(0.0022, peak * 0.06)
            var firstIdx = -1
            var lastIdx = -1
            for (i in rms.indices) {
                if (rms[i] >= thr) {
                    if (firstIdx < 0) firstIdx = i
                    lastIdx = i
                }
            }
            if (firstIdx < 0) return windowStartSec to endSec
            val vs = (windowStartSec + firstIdx * frameSec - 0.08).coerceAtLeast(windowStartSec)
            val ve = (windowStartSec + (lastIdx + 1) * frameSec + 0.12).coerceAtMost(endSec)
            return vs to max(vs + 0.05, ve)
        }

        /**
         * 在 [max(loBoundSec, centerSec-radiusSec), min(hiBoundSec, centerSec+radiusSec)] 范围内
         * 计算 30ms RMS 并取最低能量帧中点（与参考实现 snap_boundaries 一致：lo 起算 + (k+0.5)*0.03）。
         */
        fun findLocalValley(centerSec: Double, radiusSec: Double, loBoundSec: Double, hiBoundSec: Double): Double {
            val lo = max(loBoundSec, centerSec - radiusSec)
            val hi = min(hiBoundSec, centerSec + radiusSec)
            if (hi - lo < frameSec) {
                return (if (centerSec in lo..hi) centerSec else lo + (hi - lo) / 2.0).coerceIn(loBoundSec, hiBoundSec)
            }
            val aLo = ((lo - windowStartSec).coerceIn(0.0, durationSec) * SR).toInt().coerceIn(0, pcm.size)
            val aHi = ((hi - windowStartSec).coerceIn(0.0, durationSec) * SR).toInt().coerceIn(aLo, pcm.size)
            val nf = (aHi - aLo) / winSamples
            if (nf <= 0) return lo.coerceIn(loBoundSec, hiBoundSec)
            var bestK = 0
            var bestVal = Double.MAX_VALUE
            for (k in 0 until nf) {
                val s0 = aLo + k * winSamples
                var sum = 0.0
                for (i in s0 until s0 + winSamples) {
                    val v = pcm[i].toDouble()
                    sum += v * v
                }
                val r = sqrt(sum / winSamples + 1e-12)
                if (r < bestVal) { bestVal = r; bestK = k }
            }
            val cut = lo + (bestK + 0.5) * frameSec
            return cut.coerceIn(lo, hi).coerceIn(loBoundSec, hiBoundSec)
        }
    }

    /**
     * Whisper 单窗口文本 -> 带时间戳的 AsrSegment 列表。
     * 按句末标点切句（>maxLen 硬切），有声包络内按非空白字数权重初分，再把内部边界吸附到局部能量低谷。
     */
    fun whisperWindowToSegments(
        windowStartSec: Double,
        windowEndSec: Double,
        pcm: FloatArray,
        rawText: String,
        maxSentenceChars: Int = 28,
        snapBoundaries: Boolean = true,
        boundarySnapRadiusSec: Double = 1.2,
        textFilter: (String) -> Boolean = { true },
    ): List<AsrSegment> {
        val clean = rawText.replace('\n', ' ').replace(Regex("<\\|[^|]*\\|>"), "").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val sentences = splitByPunctuation(clean, maxSentenceChars).filter { it.isNotBlank() && textFilter(it) }
        if (sentences.isEmpty()) return emptyList()

        val env = EnergyEnvelope(pcm, windowStartSec)
        val (vs, ve) = env.voicedSpan()
        val dur = max(0.5, ve - vs)
        val weights = sentences.map { max(1, it.replace(Regex("\\s+"), "").length) }
        val wSum = weights.sum().toDouble()

        val n = sentences.size
        val bounds = DoubleArray(n + 1)
        bounds[0] = vs
        var acc = 0.0
        for (i in 0 until n) {
            acc += weights[i]
            bounds[i + 1] = vs + dur * (acc / wSum)
        }
        bounds[n] = ve

        if (snapBoundaries && n >= 2) {
            // 与基准 snap_boundaries 一致：min_len=0.5 保护前句与后续每句最小长度，±1.2s 找最低 30ms RMS 帧
            val outB = bounds.copyOf()
            val minLen = 0.5
            for (i in 1 until n) {
                val lo = max(outB[i - 1] + minLen, bounds[i] - boundarySnapRadiusSec)
                val hi = min(bounds[n] - minLen * (n - 1 - i), bounds[i] + boundarySnapRadiusSec)
                val cut = if (hi - lo < 0.03) {
                    bounds[i].coerceAtLeast(outB[i - 1] + minLen).coerceAtMost(bounds[n] - minLen * (n - 1 - i))
                } else {
                    val c = env.findLocalValley((lo + hi) / 2.0, (hi - lo) / 2.0, lo, hi)
                    c.coerceAtLeast(outB[i - 1] + minLen).coerceAtMost(bounds[n] - minLen * (n - 1 - i))
                }
                outB[i] = cut
            }
            for (i in 1..n) {
                if (outB[i] < outB[i - 1] + 0.001) outB[i] = outB[i - 1] + 0.001
            }
            System.arraycopy(outB, 0, bounds, 0, n + 1)
        }

        val out = ArrayList<AsrSegment>()
        for (i in 0 until n) {
            val s = round3(bounds[i])
            val e = round3(max(bounds[i] + 0.3, bounds[i + 1]).coerceAtMost(max(windowEndSec, bounds[i + 1])))
            val ja = sentences[i].trim()
            if (ja.isEmpty()) continue
            out.add(AsrSegment(s, e, ja, false))
        }
        return stabilizeSegments(dedupSegments(out))
    }

    /**
     * CTC 模型 result.tokens + result.timestamps -> 按真实发音时间断句的字幕段。
     * 规则：跳过空/blank 控制 token 与纯空格 token；去 SentencePiece `▁` 前缀（映射为空格但 CJK 清理时去掉）；
     * 相邻字 token 间隔 > maxGapSec、或前一字是句末标点、或当前句字数达 maxChars 时断句。
     */
    fun ctcTokensToSegments(
        tokens: Array<String>,
        timestamps: FloatArray,
        offsetSec: Double,
        maxGapSec: Double = 0.65,
        maxChars: Int = 36,
        tailPadSec: Double = 0.35,
        textFilter: (String) -> Boolean = { true },
    ): List<AsrSegment> {
        data class TimedCh(val ch: Char, val t: Double)
        val chars = ArrayList<TimedCh>()
        val n = min(tokens.size, timestamps.size)
        for (i in 0 until n) {
            val raw = tokens[i]
            if (raw.isEmpty() || raw == "<blk>" || raw == "<unk>" || (raw.startsWith("<|") && raw.endsWith("|>"))) continue
            var cleaned = raw.replace("▁", " ")
            if (cleaned.startsWith(" ")) cleaned = cleaned.substring(1)
            val t = (offsetSec + timestamps[i].toDouble()).coerceAtLeast(0.0)
            for (ch in cleaned) {
                if (ch == ' ') continue
                chars.add(TimedCh(ch, t))
            }
        }
        if (chars.isEmpty()) return emptyList()
        chars.sortBy { it.t } // Kotlin sortBy 稳定排序，同时间戳保持 token 原顺序

        val groups = ArrayList<MutableList<TimedCh>>()
        var cur = ArrayList<TimedCh>()
        var lastT = chars.first().t
        for (tc in chars) {
            if (cur.isNotEmpty()) {
                val gap = tc.t - lastT
                if (gap > maxGapSec || cur.size >= maxChars) {
                    groups.add(cur)
                    cur = ArrayList()
                }
            }
            cur.add(tc)
            lastT = max(lastT, tc.t)
            if (tc.ch in TERMINAL_PUNCT) {
                groups.add(cur)
                cur = ArrayList()
            }
        }
        if (cur.isNotEmpty()) groups.add(cur)

        // 用真实的 token 时间戳：start = 首字 token 时间，end = 末字 token 时间 + tailPadSec（不越过下一句首字时间）
        val rawOut = ArrayList<AsrSegment>()
        var prevEnd = -1e9
        for (idx in groups.indices) {
            val g = groups[idx]
            val textRaw = buildString { for (tc in g) append(tc.ch) }
            val ja = textRaw.trim()
            if (ja.isEmpty() || ja.all { it in "、。…!?！？｡" } || !textFilter(ja)) continue
            val nextFirstT = groups.getOrNull(idx + 1)?.firstOrNull()?.t
            val st = max(g.first().t, prevEnd)
            var en = max(st + 0.05, g.last().t + tailPadSec)
            if (nextFirstT != null && en > nextFirstT) {
                en = max(st + 0.05, nextFirstT)
            }
            rawOut.add(AsrSegment(round3(st), round3(en), ja, false))
            prevEnd = en
        }
        return rawOut
    }

    private val TERMINAL_PUNCT = setOf('。', '！', '？', '!', '?', '｡')

    // Whisper（尤其 Anime Whisper）句间常以省略号收束：……、…、...、・・・ 以及常规句末标点都作句边界，且保留在句尾
    private val WHISPER_SENT_BOUNDARY = Regex("[。！？!?｡]+|…+|\\.{3,}|・{3,}")
    private val SOFT_BREAK_CHARS = setOf('、', '，', ',', '・', ' ')

    private fun hasContentChar(s: String): Boolean = s.any { ch ->
        ch.isLetterOrDigit() || ch.code in 0x3040..0x30FF || ch.code in 0x4E00..0x9FFF
    }

    fun splitByPunctuation(text: String, maxLen: Int): List<String> {
        val rough = ArrayList<String>()
        var last = 0
        for (m in WHISPER_SENT_BOUNDARY.findAll(text)) {
            val part = text.substring(last, m.range.last + 1).trim()
            if (part.isNotEmpty()) {
                if (!hasContentChar(part) && rough.isNotEmpty()) {
                    rough[rough.size - 1] = rough.last() + part
                } else {
                    rough.add(part)
                }
            }
            last = m.range.last + 1
        }
        if (last < text.length) {
            val tail = text.substring(last).trim()
            if (tail.isNotEmpty()) {
                if (!hasContentChar(tail) && rough.isNotEmpty()) rough[rough.size - 1] = rough.last() + tail
                else rough.add(tail)
            }
        }

        // 二级断句：超长片段优先在顿号/逗号处按 maxLen 贪心归并，仍超长再硬切，避免切出纯标点碎片
        val out = ArrayList<String>()
        for (piece in rough) {
            if (piece.length <= maxLen) {
                out.add(piece)
                continue
            }
            val atoms = ArrayList<String>()
            val sb = StringBuilder()
            for (ch in piece) {
                sb.append(ch)
                if (ch in SOFT_BREAK_CHARS) {
                    atoms.add(sb.toString())
                    sb.clear()
                }
            }
            if (sb.isNotEmpty()) atoms.add(sb.toString())

            val curGroup = StringBuilder()
            for (atom in atoms) {
                if (atom.length > maxLen) {
                    if (curGroup.isNotEmpty()) { out.add(curGroup.toString()); curGroup.clear() }
                    var i = 0
                    while (i < atom.length) {
                        val end = min(atom.length, i + maxLen)
                        out.add(atom.substring(i, end))
                        i = end
                    }
                } else if (curGroup.length + atom.length > maxLen && curGroup.isNotEmpty()) {
                    out.add(curGroup.toString())
                    curGroup.clear()
                    curGroup.append(atom)
                } else {
                    curGroup.append(atom)
                }
            }
            if (curGroup.isNotEmpty()) out.add(curGroup.toString())
        }

        // 再次过滤合并纯标点碎片，防止空句或孤立「…」送进 DeepSeek
        val cleaned = ArrayList<String>()
        for (s in out) {
            val v = s.trim()
            if (v.isEmpty()) continue
            if (!hasContentChar(v) && cleaned.isNotEmpty()) {
                cleaned[cleaned.size - 1] = cleaned.last() + v
            } else if (hasContentChar(v)) {
                cleaned.add(v)
            }
        }
        return cleaned
    }

    private fun dedupSegments(list: List<AsrSegment>): List<AsrSegment> {
        val out = ArrayList<AsrSegment>()
        var prevText = ""
        var prevEnd = -1.0
        for (s in list) {
            val norm = s.ja.replace(Regex("[\\s。、…\\.!?！？]"), "")
            if (norm.isNotEmpty() && norm == prevText && (s.start - prevEnd) < 4.0) continue
            out.add(s)
            prevText = norm
            prevEnd = s.end
        }
        return out
    }

    fun stabilizeSegments(list: List<AsrSegment>): List<AsrSegment> {
        val out = ArrayList<AsrSegment>()
        var prevEnd = 0.0
        for (i in list.indices) {
            val cur = list[i]
            val nextStart = list.getOrNull(i + 1)?.start
            val s = max(cur.start, prevEnd)
            var e = max(cur.end, s)
            val nChars = cur.ja.replace(Regex("\\s+"), "").length.coerceAtLeast(1)
            val targetMin = min(3.5, max(0.7, nChars * 0.16))
            if (e - s < targetMin) {
                val limit = if (nextStart != null && nextStart > s) nextStart else s + 8.0
                e = max(e, min(s + targetMin, limit))
                if (nextStart != null && nextStart > s) e = min(e, nextStart)
            }
            out.add(AsrSegment(round3(s), round3(max(s + 0.2, e)), cur.ja, cur.nonSpeech))
            prevEnd = e
        }
        return out
    }

    private fun round3(v: Double): Double = round(v * 1000.0) / 1000.0
}
