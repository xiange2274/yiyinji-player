package com.yiyinji.player.data

import com.yiyinji.player.model.SubtitleLine
import kotlin.math.abs

/**
 * 纯 Kotlin 的 LRC 解析器（不 import 任何 android.*，可直接 JVM 单测）。
 *
 * 时间标签：
 *  - `[mm:ss]`、`[mm:ss.x]`、`[mm:ss.xx]`、`[mm:ss.xxx]`；毫秒分隔符同时接受 `.` 与 `:`（`[00:01:23]` = 1.23s）。
 *  - 1 位小数按 100ms、2 位按 10ms、3 位按 1ms 换算；一行多个时间标签会展开成多个时间点。
 *  - `[ti:]`/`[ar:]`/`[al:]`/`[by:]` 等元数据行、没有正文的时间标签行、纯文本行一律忽略。
 *  - `[offset:±毫秒]`：标准 LRC 里正数表示歌词提前；本项目按约定把偏移直接加到所有原始时间戳上，
 *    即 `t = rawSec + offsetMs / 1000.0`（正数使时间戳数值变大、负数变小）；偏移后小于 0 的夹到 0。
 *
 * 语言判定与配对（面向“日文原文 + 中文翻译”的 LRC，启发式）：
 *  - 含平假名/片假名（含半角片假名）→ 日文行；不含假名但含汉字 → 中文行；
 *    既无假名也无汉字 → 原文行，按日文行处理但不参与配对。
 *    注意 `・`（U+30FB）、`ー`（U+30FC）等片假名区块里的标点/长音符不算假名，
 *    否则 `（音效・停顿）` 这类中文标记行会被误判成日文行。
 *  - 同一时间点或相差 ≤ 0.25s 的日文行 + 中文行合并成一条：
 *    `jaAsr = ja = 日文行`，`zh = 中文行`，`nonSpeech = 日文行是否像音效/停顿标记`；
 *    配对后的 `start` 取日文行的起点（时间轴以原文为准），每个日文/中文行最多配对一次。
 *  - 没有中文可配对的日文行：`jaAsr = ja = 原文`，`zh = ""`（纯日文 LRC；上层可只跑翻译不跑 ASR）。
 *  - 没有日文可配对的中文行：`zh = 原文`，`jaAsr = 原文`，`ja = ""`（纯中文 LRC，可直接当译文播放）。
 *  - 音效/动作声行：`nonSpeech = true`；`zh` 为空时填 `（音效・停顿）`，`ja` 为空时也补该占位。
 *
 * 时间轴：
 *  - 结果按 `start` 升序；同起点按原始出现顺序；`id` 从 0 连续编号。
 *  - 后面还有更晚起点的条目：`end = 下一条不同起点的 start`（同起点的多条共用这个 end）。
 *  - 最后一批同起点条目：`audioDurationSec > start + 0.2` 时 `end = audioDurationSec`，否则 `end = start + 6.0`；
 *    当 `audioDurationSec > start + 0.5` 时再保证 `end <= audioDurationSec`（不把最后一条截得过短）。
 */
object LrcParser {

    /** 非语音条目缺少中文/日文时的占位文案。 */
    const val NON_SPEECH_PLACEHOLDER: String = "（音效・停顿）"

    /** 日文行与中文行允许配对的最大时间差（毫秒）。 */
    private const val PAIR_WINDOW_MS = 250L

    /** 音频时长未知或过短时，最后一批条目的兜底时长（秒）。 */
    private const val DEFAULT_LAST_DURATION_SEC = 6.0

    /** `audioDurationSec` 至少要超过 start 这么多，才可直接作为最后一条的 end（秒）。 */
    private const val MIN_VIDEO_END_MARGIN_SEC = 0.2

    /** `audioDurationSec` 超过 start 这么多时，才把 end 封顶到音频时长（秒）。 */
    private const val SAFE_VIDEO_END_MARGIN_SEC = 0.5

    /** `[mm:ss]` / `[mm:ss.x]` / `[mm:ss.xx]` / `[mm:ss.xxx]` / `[mm:ss:xx]`。 */
    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]""")

    /** `[offset:±毫秒]`，大小写不敏感。 */
    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*\]""", RegexOption.IGNORE_CASE)

    /** 去掉括号后匹配的非语音音效/停顿标记。 */
    private val NON_SPEECH_REGEX = Regex("""^(（|\()?(音效|停顿|動作音|动作声|呼吸音|BGM|SE)[^）)]*(）|\))?$""", RegexOption.IGNORE_CASE)

    /**
     * 解析 LRC 文本为最终字幕行列表。
     *
     * @param content LRC 文本；可带 UTF-8 BOM，行尾支持 `\r\n`、`\n`、`\r`。
     * @param audioDurationSec 音频总时长（秒）。`<= 0` 或非有限值表示未知：最后一批条目给 6 秒兜底时长。
     */
    fun parseLrc(content: String, audioDurationSec: Double = 0.0): List<SubtitleLine> {
        if (content.isEmpty()) return emptyList()
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val rawLines = normalized.split('\n')

        // 1) 先读 [offset:...]，它对所有时间戳生效。
        var offsetMs = 0L
        for (line in rawLines) {
            val m = OFFSET_REGEX.find(line) ?: continue
            val parsed = m.groupValues.getOrNull(1)?.trim()?.toLongOrNull()
            if (parsed != null) {
                offsetMs = parsed
                break
            }
        }

        // 2) 解析所有带时间标签且正文非空的行；一行多标签展开为多个时间点。
        val rawEntries = ArrayList<TimedText>()
        for (line in rawLines) {
            val tags = TIME_TAG_REGEX.findAll(line).toList()
            if (tags.isEmpty()) continue
            val text = line.replace(TIME_TAG_REGEX, "").trim()
            if (text.isEmpty()) continue
            for (tag in tags) {
                val rawMs = tagToMillis(tag.groupValues[1], tag.groupValues[2], tag.groupValues[3])
                val shifted = rawMs + offsetMs
                rawEntries.add(
                    TimedText(
                        timeMs = if (shifted < 0L) 0L else shifted,
                        text = text,
                        order = rawEntries.size,
                    )
                )
            }
        }
        if (rawEntries.isEmpty()) return emptyList()

        // 3) 同一毫秒 + 相同正文去重（重复时间标签 / [00:01.00][00:01.000] 等价写法），并按时间升序排。
        val seen = HashSet<Pair<Long, String>>()
        val ordered = rawEntries.filter { seen.add(it.timeMs to it.text) }
            .sortedWith(compareBy<TimedText>({ it.timeMs }, { it.order }))

        // 4) 分类：日文（含假名或日文叠字 々）/ 中文（无假名但有汉字）/ 其它（无假名无汉字，按原文行处理）。
        val kanaIdx = ArrayList<Int>()
        val zhIdx = ArrayList<Int>()
        val otherIdx = ArrayList<Int>()
        for (i in ordered.indices) {
            val text = ordered[i].text
            when {
                containsKana(text) || text.indexOf('\u3005') >= 0 -> kanaIdx.add(i)
                containsHan(text) -> zhIdx.add(i)
                else -> otherIdx.add(i)
            }
        }

        // 5) 贪心配对：同时间点优先，其次时间差最小；每个日文行 / 中文行最多配对一次。
        val pairForKana = HashMap<Int, Int>() // kanaIdx 下标 -> zhIdx 下标
        val pairForZh = HashMap<Int, Int>()   // zhIdx 下标 -> kanaIdx 下标
        if (kanaIdx.isNotEmpty() && zhIdx.isNotEmpty()) {
            val candidates = ArrayList<PairCandidate>()
            for (k in kanaIdx.indices) {
                val kEntry = ordered[kanaIdx[k]]
                for (z in zhIdx.indices) {
                    val zEntry = ordered[zhIdx[z]]
                    val dt = abs(kEntry.timeMs - zEntry.timeMs)
                    if (dt <= PAIR_WINDOW_MS) {
                        candidates.add(PairCandidate(k, z, dt, kEntry.order, zEntry.order))
                    }
                }
            }
            candidates.sortWith(compareBy<PairCandidate>({ it.deltaMs }, { it.kanaOrder }, { it.zhOrder }))
            for (c in candidates) {
                if (pairForKana.containsKey(c.kanaPos) || pairForZh.containsKey(c.zhPos)) continue
                pairForKana[c.kanaPos] = c.zhPos
                pairForZh[c.zhPos] = c.kanaPos
            }
        }

        // 6) 生成字幕草稿（尚未计算 end）。
        val drafts = ArrayList<Draft>()
        for (k in kanaIdx.indices) {
            val src = ordered[kanaIdx[k]]
            val zPos = pairForKana[k]
            if (zPos != null) {
                val zhEntry = ordered[zhIdx[zPos]]
                drafts.add(
                    Draft(
                        startMs = src.timeMs,
                        order = minOf(src.order, zhEntry.order),
                        jaAsr = src.text,
                        ja = src.text,
                        zh = zhEntry.text,
                        // 契约：nonSpeech 看日文行是否像非语音音效标记
                        nonSpeech = isNonSpeech(src.text),
                    )
                )
            } else {
                drafts.add(Draft(src.timeMs, src.order, src.text, src.text, "", isNonSpeech(src.text)))
            }
        }
        for (z in zhIdx.indices) {
            if (pairForZh.containsKey(z)) continue
            val src = ordered[zhIdx[z]]
            drafts.add(Draft(src.timeMs, src.order, src.text, "", src.text, isNonSpeech(src.text)))
        }
        for (idx in otherIdx) {
            val src = ordered[idx]
            drafts.add(Draft(src.timeMs, src.order, src.text, src.text, "", isNonSpeech(src.text)))
        }

        // 7) 占位补齐、排序、计算 end、连续 id。
        val sorted = drafts.sortedWith(compareBy<Draft>({ it.startMs }, { it.order }))
        val duration = if (audioDurationSec.isFinite() && audioDurationSec > 0.0) audioDurationSec else 0.0
        val result = ArrayList<SubtitleLine>(sorted.size)
        for (i in sorted.indices) {
            val d = sorted[i]
            val startSec = d.startMs / 1000.0
            var ja = d.ja
            var jaAsr = d.jaAsr
            var zh = d.zh
            if (d.nonSpeech) {
                if (zh.isEmpty()) zh = NON_SPEECH_PLACEHOLDER
                if (ja.isEmpty()) ja = NON_SPEECH_PLACEHOLDER
                if (jaAsr.isEmpty()) jaAsr = ja
            }
            result.add(
                SubtitleLine(
                    id = i,
                    start = startSec,
                    end = computeEndSec(sorted, i, startSec, duration),
                    jaAsr = jaAsr,
                    ja = ja,
                    zh = zh,
                    nonSpeech = d.nonSpeech,
                )
            )
        }
        return result
    }

    /**
     * 是否含日文假名：平假名（U+3040–U+309F）、片假名字母（U+30A1–U+30FA、U+30FF）、
     * 片假名叠字符（U+30FD–U+30FE）、片假名语音扩展（U+31F0–U+31FF）与半角片假名（U+FF66–U+FF9D）。
     * 刻意不把 `・`(U+30FB)、`ー`(U+30FC)、`゠`(U+30A0) 等片假名区块里的标点/长音符当成假名，
     * 否则 `（音效・停顿）` 这类中文标记行会被误判为日文行。
     */
    fun containsKana(s: String): Boolean {
        for (ch in s) {
            val code = ch.code
            if (code in 0x3040..0x309F) return true
            if (code in 0x30A1..0x30FA) return true
            if (code == 0x30FF || code == 0x30FD || code == 0x30FE) return true
            if (code in 0x31F0..0x31FF) return true
            if (code in 0xFF66..0xFF9D) return true
        }
        return false
    }

    /** 是否含汉字：CJK 统一汉字（含扩展 A 与兼容区）。 */
    fun containsHan(s: String): Boolean {
        for (ch in s) {
            val code = ch.code
            if (code in 0x4E00..0x9FFF) return true
            if (code in 0x3400..0x4DBF) return true
            if (code in 0xF900..0xFAFF) return true
        }
        return false
    }

    /**
     * 判断一段文本是否像非语音音效/停顿标记。
     * 规则：去掉圆括号后匹配 `(音效|停顿|動作音|动作声|呼吸音|BGM|SE)...`，或原文包含 `（音效・停顿）`。
     */
    fun isNonSpeech(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (t.contains(NON_SPEECH_PLACEHOLDER) || t.contains("(音效・停顿)")) return true
        val stripped = t.replace("（", "").replace("）", "").replace("(", "").replace(")", "").trim()
        if (stripped.isEmpty()) return false
        return NON_SPEECH_REGEX.matches(stripped)
    }

    /** 时间标签换算为毫秒：`[mm:ss]`，小数位 1 位 ×100ms、2 位 ×10ms、3 位 ×1ms。 */
    private fun tagToMillis(min: String, sec: String, frac: String): Long {
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val f = frac.trim()
        val ms = when (f.length) {
            1 -> (f.toLongOrNull() ?: 0L) * 100L
            2 -> (f.toLongOrNull() ?: 0L) * 10L
            3 -> f.toLongOrNull() ?: 0L
            else -> 0L
        }
        return m * 60_000L + s * 1_000L + ms
    }

    /**
     * 计算第 [index] 条（已按起点排好序）的结束时间。
     * 后面存在更晚的不同起点时：end = 该起点的秒数；否则走最后一批的音频时长 / 6 秒兜底规则。
     */
    private fun computeEndSec(sorted: List<Draft>, index: Int, startSec: Double, durationSec: Double): Double {
        val startMs = sorted[index].startMs
        var nextDistinctMs: Long? = null
        for (j in index + 1 until sorted.size) {
            if (sorted[j].startMs > startMs) {
                nextDistinctMs = sorted[j].startMs
                break
            }
        }
        if (nextDistinctMs != null) {
            return maxOf(startSec, nextDistinctMs / 1000.0)
        }
        var end = if (durationSec > startSec + MIN_VIDEO_END_MARGIN_SEC) {
            durationSec
        } else {
            startSec + DEFAULT_LAST_DURATION_SEC
        }
        if (durationSec > startSec + SAFE_VIDEO_END_MARGIN_SEC) {
            end = minOf(end, durationSec)
        }
        return maxOf(startSec, end)
    }

    /** 单个时间标签对应的正文条目（展开后、去重前）。 */
    private data class TimedText(
        val timeMs: Long,
        val text: String,
        val order: Int,
    )

    /** 一条可配对的“日文行 × 中文行”候选。 */
    private data class PairCandidate(
        val kanaPos: Int,
        val zhPos: Int,
        val deltaMs: Long,
        val kanaOrder: Int,
        val zhOrder: Int,
    )

    /** 尚未计算 end 的字幕草稿。 */
    private data class Draft(
        val startMs: Long,
        val order: Int,
        val jaAsr: String,
        val ja: String,
        val zh: String,
        val nonSpeech: Boolean,
    )
}
