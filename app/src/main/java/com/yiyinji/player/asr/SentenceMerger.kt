package com.yiyinji.player.asr

/**
 * 一条原始 ASR 分段（或一条非语音事件）。
 *
 * @property start 起始时间（秒）。
 * @property end 结束时间（秒）。
 * @property ja 识别出的日文文本；nonSpeech 时可为空。
 * @property nonSpeech 是否为音效、停顿等非语音事件。
 * @property nonSpeechLabel nonSpeech 且 ja 为空时填充的占位标签。
 */
data class RawSeg(
    val start: Double,
    val end: Double,
    val ja: String,
    val nonSpeech: Boolean = false,
    val nonSpeechLabel: String = "（音效・停顿）",
)

/**
 * 语义合句后的字幕单元。
 *
 * @property unitId 从 0 开始连续递增的单元编号。
 * @property start 组内第一段的 start。
 * @property end max(组内 start, 组内最后一段 end)。
 * @property ja 组内各段日文拼接后的文本。
 * @property sourceIndices 该组各段在原始 raw 列表中的下标（按时间顺序）。
 * @property nonSpeech 是否为独立的非语音单元。
 * @property nonSpeechLabel 非语音占位标签。
 */
data class MergedUnit(
    val unitId: Int,
    val start: Double,
    val end: Double,
    val ja: String,
    val sourceIndices: List<Int>,
    val nonSpeech: Boolean = false,
    val nonSpeechLabel: String = "（音效・停顿）",
)

/**
 * ASR 语义合句器：把短小的原始分段合并成适合翻译与显示的字幕单元。
 *
 * 规则速览：
 * - 先按 start 稳定升序排序，过滤纯空白对白，nonSpeech 段独立成组并打断对白。
 * - 对白在超过 maxChars、间隔过大、时间大幅倒退、强句末标点、长停顿后的省略号处断组。
 * - 组内文本去首尾空白后直连，ASCII 字母/数字相邻时补一个空格。
 */
object SentenceMerger {
    /** 省略号结尾后允许继续合并的最大间隔（秒）。 */
    private const val ELLIPSIS_MERGE_MAX_GAP_SECONDS = 0.8

    /** 时间倒退/重叠超过该秒数即视为乱序，强制断组。 */
    private const val BACKWARD_OVERLAP_SECONDS = -0.5

    /** 强句末标点。 */
    private const val TERMINAL_PUNCTUATION = "。！？!?"

    /** 句末标点后可能紧跟的闭合引号/括号。 */
    private const val CLOSING_MARKS = "」』）)\"'"

    /**
     * 将原始分段合并为语义字幕单元。
     *
     * 输入不会被修改；返回的每个单元都保持非空 `ja`（空对白会被过滤，nonSpeech 空文本回退为标签）。
     * nonSpeech 单元不会与任何其他段合并，其 `ja` 为空时回退为 `nonSpeechLabel`。
     *
     * @param raw 原始分段，允许乱序。
     * @param maxChars 单个对白单元允许的最大非空白字符数；合并后超过即断组。
     * @param maxGapSeconds 相邻对白段允许的最大正向间隔（秒）；超过即断组。
     */
    fun mergeIntoSentences(
        raw: List<RawSeg>,
        maxChars: Int = 60,
        maxGapSeconds: Double = 1.6,
    ): List<MergedUnit> {
        // 1) 保留原始下标，按 start 稳定升序排序；过滤空白普通对白（nonSpeech 即使空白也保留）。
        val ordered: List<IndexedValue<RawSeg>> = raw.withIndex()
            .filter { it.value.nonSpeech || it.value.ja.isNotBlank() }
            .sortedBy { it.value.start }

        val result = ArrayList<MergedUnit>()
        val group = ArrayList<IndexedValue<RawSeg>>()
        var groupChars = 0

        /** 把当前对白组收尾并追加到结果。 */
        fun flushGroup() {
            if (group.isEmpty()) return
            val text = buildString {
                for (i in group.indices) {
                    val current = group[i].value.ja.trim()
                    val prevTail = if (i > 0) group[i - 1].value.ja.trim().lastOrNull() else null
                    // 仅当相邻两段首尾都是半角 ASCII 字母/数字时补一个空格，避免英文/数字粘连。
                    if (isAsciiAlnum(prevTail) && isAsciiAlnum(current.firstOrNull())) append(' ')
                    append(current)
                }
            }
            val first = group.first().value
            val last = group.last().value
            result += MergedUnit(
                unitId = result.size,
                start = first.start,
                end = maxOf(first.start, last.end),
                ja = text,
                sourceIndices = group.map { it.index },
                nonSpeech = false,
            )
            group.clear()
            groupChars = 0
        }

        // 2) 顺序扫描；nonSpeech 单独成组并打断前后对白。
        for (indexed in ordered) {
            val seg = indexed.value
            if (seg.nonSpeech) {
                flushGroup()
                result += MergedUnit(
                    unitId = result.size,
                    start = seg.start,
                    end = maxOf(seg.start, seg.end),
                    ja = seg.ja.trim().ifEmpty { seg.nonSpeechLabel },
                    sourceIndices = listOf(indexed.index),
                    nonSpeech = true,
                    nonSpeechLabel = seg.nonSpeechLabel,
                )
                continue
            }

            val trimmed = seg.ja.trim()
            if (group.isEmpty()) {
                group.add(indexed)
                groupChars = countNonWhitespace(trimmed)
                continue
            }

            val prevTrimmed = group.last().value.ja.trim()
            val gap = seg.start - group.last().value.end
            // 非空白字符数：拼接时补入的空格属于空白，不计入 maxChars。
            val candidateChars = groupChars + countNonWhitespace(trimmed)
            val shouldClose =
                candidateChars > maxChars ||
                    gap > maxGapSeconds ||
                    gap < BACKWARD_OVERLAP_SECONDS ||
                    endsWithTerminal(prevTrimmed) ||
                    (endsWithEllipsis(prevTrimmed) && gap > ELLIPSIS_MERGE_MAX_GAP_SECONDS)

            if (shouldClose) {
                flushGroup()
                group.add(indexed)
                groupChars = countNonWhitespace(trimmed)
            } else {
                group.add(indexed)
                groupChars = candidateChars
            }
        }
        flushGroup()
        return result
    }

    /** 统计非空白字符数（按 Unicode 码点计数，避免代理对被算成两个）。 */
    private fun countNonWhitespace(text: String): Int = text.count { !it.isWhitespace() }

    /** 半角 ASCII 字母或数字。 */
    private fun isAsciiAlnum(c: Char?): Boolean =
        c != null && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9')

    /**
     * 返回去掉尾部空白与闭合引号/括号后，最后一个有效字符的下标；若没有则返回 -1。
     * 例如 `「行く！」 ` 与 `行く！」` 的有效尾字符都是 `！`。
     */
    private fun significantEndIndex(text: String): Int {
        var i = text.length - 1
        while (i >= 0 && (text[i].isWhitespace() || text[i] in CLOSING_MARKS)) i--
        return i
    }

    /** 去掉尾部空白及紧跟的闭合引号/括号后，最后一个字符是否属于强句末标点。 */
    private fun endsWithTerminal(text: String): Boolean {
        val i = significantEndIndex(text)
        return i >= 0 && text[i] in TERMINAL_PUNCTUATION
    }

    /** 判断去掉尾部空白及闭合引号/括号后，是否以 `…`（含连续 `……`）或 `...` 结尾。 */
    private fun endsWithEllipsis(text: String): Boolean {
        val end = significantEndIndex(text) + 1
        return text.regionMatches(end - 1, "…", 0, 1) || text.regionMatches(end - 3, "...", 0, 3)
    }
}
