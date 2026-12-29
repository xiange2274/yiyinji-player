package com.yiyinji.player.data

import com.yiyinji.player.model.SubtitleLine

/**
 * 纯 Kotlin 的 WebVTT / SRT 解析器（不 import 任何 android.*，可直接 JVM 单测）。
 *
 * 支持：
 *  - WebVTT：首行 `WEBVTT`（可带标题）、`NOTE` 块、`STYLE` / `REGION` 块（整块忽略）、可选 cue 标识行、
 *    `mm:ss.mmm --> mm:ss.mmm` 或 `hh:mm:ss.mmm --> hh:mm:ss.mmm`，`-->` 后的 cue settings（如 `align:start line:80%`）忽略。
 *  - SRT：序号行 + `hh:mm:ss,mmm --> hh:mm:ss,mmm`（也兼容点号毫秒与小时缺省）。
 *  - 行内标签（`<c>`、`</c>`、`<v 太郎>`、`<00:00:01.000>` 等）用 `<[^>]+>` 去除后 trim。
 *
 * 文本归类与多行合并（与 [LrcParser] 的启发式一致）：
 *  - 含假名（或 `々`）的行 → 日文行；无假名但含汉字的行 → 中文行；既无假名也无汉字的行 → 其他行。
 *  - 同时存在日文行与中文行：日文行（及其他行）合并为 `ja = jaAsr`，中文行合并为 `zh`。
 *  - 只有日文行（或其他行）：`ja = jaAsr = 原文`，`zh = ""`。
 *  - 只有中文行：`zh = 原文`，`ja = jaAsr = ""`。
 *  - 既无假名也无汉字（如纯符号音效标记）：按原文行处理（`ja = jaAsr = 原文`），并做非语音标记判定。
 *  - `nonSpeech` 复用 [LrcParser.isNonSpeech]（音效/動作音/停顿/呼吸音等）。
 *
 * 时间轴：
 *  - `start` = cue 开始时间，`end` = cue 自己的结束时间（不靠下一条推算）。
 *  - 所有 start/end 非负；`end < start` 的坏 cue 用音频时长（或 2 秒）兜底。
 *  - 相邻 cue 重叠时（且下一条 start 严格晚于当前 start），把当前条 end 截到下一条 start，保证区间单调不重叠；
 *    同一起点的多条 cue 不互相截断。
 *  - 结果按 start 升序（同起点保持原始出现顺序），`id` 从 0 连续重排。
 */
object VttSrtParser {

    /** 去掉 HTML / VTT 内联标签（无嵌套字符类，ICU 安全）。 */
    private val TAG_RE = Regex("<[^>]+>")

    private val WHITESPACE_RE = Regex("""\s+""")

    /** 坏 cue（end <= start）且没有可用音频时长时的兜底时长（秒）。 */
    private const val FALLBACK_CUE_SEC = 2.0

    /**
     * 解析 WebVTT 文本。
     *
     * @param content VTT 原文（可带 UTF-8 BOM、CRLF/CR 行尾）。
     * @param durationHintSec 音频总时长（秒），仅在 cue 结束时间缺失/非法时作为兜底。
     */
    fun parseVtt(content: String, durationHintSec: Double = 0.0): List<SubtitleLine> {
        return parseInternal(content, durationHintSec, vtt = true)
    }

    /**
     * 解析 SRT 文本。
     *
     * @param content SRT 原文（可带 UTF-8 BOM、CRLF/CR 行尾）。
     * @param durationHintSec 音频总时长（秒），仅在 cue 结束时间缺失/非法时作为兜底。
     */
    fun parseSrt(content: String, durationHintSec: Double = 0.0): List<SubtitleLine> {
        return parseInternal(content, durationHintSec, vtt = false)
    }

    /** 解析单个时间戳：`hh:mm:ss.mmm` / `mm:ss.mmm` / `ss.mmm`（`,` 与 `.` 均可）。非法返回 null。 */
    fun parseTimestamp(raw: String): Double? {
        val s = raw.trim().replace(',', '.')
        if (s.isEmpty()) return null
        // 只允许数字、冒号和点号（拒绝负号/正号/其它字符）
        if (s.any { !(it.isDigit() || it == ':' || it == '.') }) return null
        val parts = s.split(':')
        if (parts.size !in 1..3) return null
        val seconds = parseSecondsPart(parts.last()) ?: return null
        var total = seconds
        if (parts.size >= 2) {
            val minutes = parts[parts.size - 2].trim().toIntOrNull() ?: return null
            if (minutes < 0) return null
            total += minutes * 60.0
        }
        if (parts.size == 3) {
            val hours = parts[0].trim().toIntOrNull() ?: return null
            if (hours < 0) return null
            total += hours * 3600.0
        }
        return if (total.isFinite() && total >= 0.0) total else null
    }

    // ---------- 内部实现 ----------

    private data class Draft(
        val start: Double,
        val end: Double,
        val jaAsr: String,
        val ja: String,
        val zh: String,
        val nonSpeech: Boolean,
        val order: Int,
    )

    private fun parseInternal(content: String, durationHintSec: Double, vtt: Boolean): List<SubtitleLine> {
        if (content.isBlank()) return emptyList()
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val blocks = splitBlocks(normalized)
        val drafts = ArrayList<Draft>()

        for (block in blocks) {
            val lines = block.map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue

            val firstLine = lines[0]
            val isVttHeaderBlock = vtt && firstLine.startsWith("WEBVTT")
            if (vtt && !isVttHeaderBlock && isVttMetaBlock(firstLine)) continue

            val timingIdx = lines.indexOfFirst { it.contains("-->") }
            if (timingIdx < 0) continue
            // VTT 最多允许一行 cue 标识；SRT 最多允许一行序号。
            // 唯一例外：WEBVTT 头后若没有空行直接跟 cue，则允许丢弃头部元数据行，从时间行开始解析。
            if (!isVttHeaderBlock && timingIdx > 1) continue

            val timing = lines[timingIdx]
            val arrow = timing.indexOf("-->")
            if (arrow < 0) continue
            val startRaw = timing.substring(0, arrow).trim()
            val rightPart = timing.substring(arrow + 3).trim()
            val endToken = rightPart.split(WHITESPACE_RE).firstOrNull().orEmpty()

            val startSec = parseTimestamp(startRaw) ?: continue
            val endRaw = parseTimestamp(endToken) ?: startSec

            val textLines = ArrayList<String>(lines.size)
            for (i in timingIdx + 1 until lines.size) {
                val cleaned = stripTags(lines[i])
                if (cleaned.isNotEmpty()) textLines.add(cleaned)
            }
            if (textLines.isEmpty()) continue

            drafts.add(buildDraft(startSec, endRaw, textLines, drafts.size))
        }

        return finalizeDrafts(drafts, durationHintSec)
    }

    /** 按空行切块（每行只保留 trimEnd 后的内容，块内逐行再 trim）。 */
    private fun splitBlocks(normalized: String): List<List<String>> {
        val blocks = ArrayList<List<String>>()
        var current = ArrayList<String>()
        for (rawLine in normalized.split('\n')) {
            val line = rawLine.trimEnd()
            if (line.trim().isEmpty()) {
                if (current.isNotEmpty()) {
                    blocks.add(current)
                    current = ArrayList()
                }
            } else {
                current.add(line)
            }
        }
        if (current.isNotEmpty()) blocks.add(current)
        return blocks
    }

    private fun isVttMetaBlock(firstLine: String): Boolean {
        val s = firstLine.trim()
        if (s.startsWith("NOTE")) {
            // NOTE / NOTE 注释 / NOTE: 注释；避免误伤 "NOTEBOOK" 这类 cue 标识
            val rest = s.substring(4)
            if (rest.isEmpty() || rest[0].isWhitespace() || rest[0] == ':') return true
        }
        if (s == "STYLE" || s.startsWith("STYLE ") || s.startsWith("STYLE\t")) return true
        if (s == "REGION" || s.startsWith("REGION ") || s.startsWith("REGION\t")) return true
        return false
    }

    /** 去掉行内标签并 trim；`<[^>]+>` 把 `<c>`、`</c>`、`<v 太郎>`、`<00:00:01.000>` 等一并清理。 */
    private fun stripTags(raw: String): String {
        return TAG_RE.replace(raw, "").trim()
    }

    private fun parseSecondsPart(raw: String): Double? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val dot = s.indexOf('.')
        val wholeStr = (if (dot >= 0) s.substring(0, dot) else s).trim()
        val fracStr = if (dot >= 0) s.substring(dot + 1).trim() else ""
        if (wholeStr.isNotEmpty() && !wholeStr.all { it.isDigit() }) return null
        if (fracStr.isNotEmpty() && !fracStr.all { it.isDigit() }) return null
        if (wholeStr.isEmpty() && fracStr.isEmpty()) return null
        val whole = if (wholeStr.isEmpty()) 0L else wholeStr.toLongOrNull() ?: return null
        var frac = 0.0
        if (fracStr.isNotEmpty()) {
            frac = ("0." + fracStr.take(9)).toDoubleOrNull() ?: return null
        }
        val sec = whole.toDouble() + frac
        return if (sec.isFinite() && sec >= 0.0) sec else null
    }

    private fun containsJapaneseScript(text: String): Boolean {
        return LrcParser.containsKana(text) || text.indexOf('\u3005') >= 0
    }

    private fun buildDraft(startRaw: Double, endRaw: Double, textLines: List<String>, order: Int): Draft {
        val jpLines = ArrayList<String>()
        val zhLines = ArrayList<String>()
        for (line in textLines) {
            when {
                containsJapaneseScript(line) -> jpLines.add(line)
                LrcParser.containsHan(line) -> zhLines.add(line)
                else -> Unit
            }
        }

        val jaAsr: String
        val ja: String
        val zh: String
        when {
            jpLines.isNotEmpty() && zhLines.isNotEmpty() -> {
                // 日文行 + 中文行（两行或多行）合并为一条双语字幕
                // 日文侧保留原文行序（含 ♪ 等非中文符号行）
                ja = textLines.filter { containsJapaneseScript(it) || !LrcParser.containsHan(it) }.joinToString("\n")
                jaAsr = ja
                zh = zhLines.joinToString("\n")
            }
            jpLines.isNotEmpty() -> {
                // 纯日文（可能还带符号行）：保留原始行序
                ja = textLines.joinToString("\n")
                jaAsr = ja
                zh = ""
            }
            zhLines.isNotEmpty() -> {
                // 纯中文（可能还带符号行）：只填 zh；ja/jaAsr 留空
                ja = ""
                jaAsr = ""
                zh = textLines.joinToString("\n")
            }
            else -> {
                // 既无假名也无汉字：按原文行处理
                ja = textLines.joinToString("\n")
                jaAsr = ja
                zh = ""
            }
        }

        val nonSpeechSource = when {
            jpLines.isNotEmpty() -> ja
            zhLines.isNotEmpty() -> zh
            else -> ja
        }
        val nonSpeech = LrcParser.isNonSpeech(nonSpeechSource)

        val start = if (startRaw.isFinite() && startRaw > 0.0) startRaw else 0.0
        var end = if (endRaw.isFinite() && endRaw > 0.0) endRaw else 0.0
        if (end < start) end = start

        return Draft(
            start = start,
            end = end,
            jaAsr = jaAsr,
            ja = ja,
            zh = zh,
            nonSpeech = nonSpeech,
            order = order,
        )
    }

    private fun finalizeDrafts(drafts: List<Draft>, durationHintSec: Double): List<SubtitleLine> {
        if (drafts.isEmpty()) return emptyList()
        val sorted = drafts.sortedWith(compareBy<Draft>({ it.start }, { it.order }))
        val n = sorted.size
        val starts = DoubleArray(n)
        val ends = DoubleArray(n)
        for (i in 0 until n) {
            starts[i] = sorted[i].start
            ends[i] = sorted[i].end
        }
        // 1) 相邻重叠：下一条起点严格更晚时，把当前条 end 截到下一条起点，保证区间单调不重叠
        for (i in 0 until n - 1) {
            val nextStart = starts[i + 1]
            if (nextStart > starts[i] && ends[i] > nextStart) {
                ends[i] = nextStart
            }
        }
        // 2) 零时长/非法结束时间兜底（优先音频总时长，否则 +2s），仍不超过下一条起点
        val duration = if (durationHintSec.isFinite() && durationHintSec > 0.0) durationHintSec else 0.0
        for (i in 0 until n) {
            if (ends[i] <= starts[i]) {
                var fallbackEnd = starts[i] + FALLBACK_CUE_SEC
                if (duration > starts[i] + 0.5) fallbackEnd = duration
                if (i < n - 1 && starts[i + 1] > starts[i]) {
                    fallbackEnd = minOf(fallbackEnd, starts[i + 1])
                }
                if (fallbackEnd <= starts[i]) fallbackEnd = starts[i] + FALLBACK_CUE_SEC
                ends[i] = fallbackEnd
            }
        }
        val out = ArrayList<SubtitleLine>(n)
        for (i in 0 until n) {
            val d = sorted[i]
            out.add(
                SubtitleLine(
                    id = i,
                    start = starts[i],
                    end = ends[i],
                    jaAsr = d.jaAsr,
                    ja = d.ja,
                    zh = d.zh,
                    nonSpeech = d.nonSpeech,
                )
            )
        }
        return out
    }
}
