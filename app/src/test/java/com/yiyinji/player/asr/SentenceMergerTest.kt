package com.yiyinji.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SentenceMerger 的 JUnit4 单元测试，覆盖合句、断句、排序、过滤、nonSpeech 与压力场景。
 */
class SentenceMergerTest {

    // 1. 半句合并：去首尾空白后直接相连，start/end/sourceIndices/unitId 正确。
    @Test
    fun halfSentences_mergeIntoOneUnit() {
        val raw = listOf(
            RawSeg(0.0, 0.8, "  今日は   "),
            RawSeg(1.0, 1.6, "\tいい天気 "),
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(1, units.size)
        assertEquals(MergedUnit(0, 0.0, 1.6, "今日はいい天気", listOf(0, 1)), units[0])
    }

    // 2. 逗号、中点等弱标点不断句，标点原样保留且不重复。
    @Test
    fun weakPunctuation_doesNotSplit() {
        val raw = listOf(
            RawSeg(0.0, 0.5, "今日は、"),
            RawSeg(0.6, 1.0, "いい天気ですね"),
            RawSeg(1.1, 1.3, "・"),
            RawSeg(1.4, 1.8, "そうですか"),
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(1, units.size)
        assertEquals("今日は、いい天気ですね・そうですか", units[0].ja)
        assertEquals(listOf(0, 1, 2, 3), units[0].sourceIndices)
    }

    // 3. 强句末标点切分：包含紧跟的闭合引号/括号与尾部空白，也覆盖半角 ! ?。
    @Test
    fun terminalPunctuation_splitsIncludingClosingMarks() {
        val raw = listOf(
            RawSeg(0.0, 0.4, "「え？」"),
            RawSeg(0.5, 0.9, "本当に？ "),
            RawSeg(1.0, 1.4, "行く！」 "),
            RawSeg(1.5, 1.9, "ありがとう。"),
            RawSeg(2.0,2.2, "すごい!"),
            RawSeg(2.3, 2.5, "マジ?"),
            RawSeg(2.6, 2.9, "またね"),
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(
            listOf("「え？」", "本当に？", "行く！」", "ありがとう。", "すごい!", "マジ?", "またね"),
            units.map { it.ja },
        )
        assertEquals((0..6).toList(), units.map { it.unitId })
        assertEquals((0..6).map { listOf(it) }, units.map { it.sourceIndices })
        assertEquals(0.0, units[0].start, 0.0)
        assertEquals(2.9, units[6].end, 0.0)
    }

    // 4. 省略号（… 或 ...）后间隔 ≤ 0.8s 继续合并；0.8s 边界含在允许范围内。
    @Test
    fun ellipsisWithShortGap_merges() {
        val full = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(0.0, 1.0, "それで…"), RawSeg(1.8, 2.4, "続き")),
        )
        assertEquals(1, full.size)
        assertEquals("それで…続き", full[0].ja)
        assertEquals(0.0, full[0].start, 0.0)
        assertEquals(2.4, full[0].end, 0.0)

        val ascii = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(0.0, 0.5, "待って..."), RawSeg(1.0, 1.5, "本当")),
        )
        assertEquals(1, ascii.size)
        assertEquals("待って...本当", ascii[0].ja)

        val quoted = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(0.0, 0.5, "「そう…」"), RawSeg(1.2, 1.8, "でも")),
        )
        assertEquals(1, quoted.size)
        assertEquals("「そう…」でも", quoted[0].ja)
    }

    // 5. 省略号后间隔 > 0.8s 断句；即使未超过 maxGapSeconds 也断，且支持闭引号收尾。
    @Test
    fun ellipsisWithLongGap_splits() {
        val full = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(0.0, 1.0, "えっと…"), RawSeg(2.0, 2.6, "そうだね")),
        )
        assertEquals(listOf("えっと…", "そうだね"), full.map { it.ja })
        assertEquals(listOf(listOf(0), listOf(1)), full.map { it.sourceIndices })

        val ascii = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(0.0, 0.5, "まあ..."), RawSeg(1.6, 2.0, "いいか")),
        )
        assertEquals(listOf("まあ...", "いいか"), ascii.map { it.ja })

        val quoted = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(0.0, 0.5, "「待って…」"), RawSeg(1.6, 2.0, "いいよ")),
        )
        assertEquals(listOf("「待って…」", "いいよ"), quoted.map { it.ja })
    }

    // 6. maxChars：合并后非空白字符数 > maxChars 才断；等于上限仍合并；单段超长不丢。
    @Test
    fun maxChars_splitsOnlyWhenExceeded() {
        val raw = listOf(
            RawSeg(0.0, 0.5, "あい"),
            RawSeg(0.6, 1.0, "うえ"),
            RawSeg(1.1, 1.5, "お"),
        )
        val units = SentenceMerger.mergeIntoSentences(raw, maxChars = 4)
        assertEquals(listOf("あいうえ", "お"), units.map { it.ja })
        assertEquals(listOf(listOf(0, 1), listOf(2)), units.map { it.sourceIndices })
        assertEquals(listOf(0, 1), units.map { it.unitId })
        assertEquals(0.0, units[0].start, 0.0)
        assertEquals(1.0, units[0].end, 0.0)
        assertEquals(1.1, units[1].start, 0.0)
        assertEquals(1.5, units[1].end, 0.0)

        val long = listOf(RawSeg(0.0, 1.0, "ながすぎる"))
        assertEquals(
            listOf("ながすぎる"),
            SentenceMerger.mergeIntoSentences(long, maxChars = 4).map { it.ja },
        )
    }

    // 7. maxGapSeconds：间隔超过阈值切分，恰好等于阈值合并；同时验证自定义阈值。
    @Test
    fun maxGap_splitsBeyondThreshold_andBoundaryMerges() {
        val raw = listOf(
            RawSeg(0.0, 1.0, "あ"),
            RawSeg(2.6, 3.0, "い"), // 间隔正好 1.6s -> 合并
            RawSeg(4.7, 5.0, "う"), // 间隔 1.7s -> 新组
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(listOf("あい", "う"), units.map { it.ja })
        assertEquals(listOf(listOf(0, 1), listOf(2)), units.map { it.sourceIndices })
        assertEquals(listOf(0, 1), units.map { it.unitId })
        assertEquals(0.0, units[0].start, 0.0)
        assertEquals(3.0, units[0].end, 0.0)
        assertEquals(4.7, units[1].start, 0.0)
        assertEquals(5.0, units[1].end, 0.0)

        val custom = listOf(
            RawSeg(0.0, 1.0, "あ"),
            RawSeg(1.4, 1.8, "い"), // 间隔约 0.4s <= 0.5 -> 合并
            RawSeg(2.4, 2.8, "う"), // 间隔约 0.6s > 0.5 -> 新组
        )
        val customUnits = SentenceMerger.mergeIntoSentences(custom, maxGapSeconds = 0.5)
        assertEquals(listOf("あい", "う"), customUnits.map { it.ja })
        assertEquals(listOf(listOf(0, 1), listOf(2)), customUnits.map { it.sourceIndices })
    }

    // 8. 时间重叠：next.start - prev.end < -0.5 断组；-0.5 与 -0.4 不触发断组。
    @Test
    fun overlapBeyondHalfSecond_splits_butWithinBoundaryMerges() {
        val raw = listOf(
            RawSeg(0.0, 2.0, "最初"),
            RawSeg(1.6, 2.4, "重なり"),     // 间隔 -0.4 -> 合并
            RawSeg(5.0, 6.5, "次"),         // 间隔 2.6s -> 超 maxGap 新组
            RawSeg(5.9, 6.2, "深い重なり"), // 间隔 -0.6 -> 强制新组
            RawSeg(10.0, 11.0, "境界"),
            RawSeg(10.5, 10.8, "ちょうど"), // 间隔 -0.5 -> 未超过，合并
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(
            listOf("最初重なり", "次", "深い重なり", "境界ちょうど"),
            units.map { it.ja },
        )
        assertEquals(
            listOf(listOf(0, 1), listOf(2), listOf(3), listOf(4, 5)),
            units.map { it.sourceIndices },
        )
        assertEquals(listOf(0, 1, 2, 3), units.map { it.unitId })
        assertEquals(0.0, units[0].start, 0.0)
        assertEquals(2.4, units[0].end, 0.0)
        assertEquals(5.0, units[1].start, 0.0)
        assertEquals(6.5, units[1].end, 0.0)
        assertEquals(5.9, units[2].start, 0.0)
        assertEquals(6.2, units[2].end, 0.0)
        assertEquals(10.0, units[3].start, 0.0)
        assertEquals(10.8, units[3].end, 0.0)
    }

    // 9. nonSpeech：永不与对白合并，独立成组，并打断前后对白（否则这里会合并成一句）。
    @Test
    fun nonSpeech_isStandalone_andBreaksSurroundingDialogue() {
        val raw = listOf(
            RawSeg(0.0, 0.5, "今日は"),
            RawSeg(0.6, 1.0, "いい天気"),
            RawSeg(1.1, 1.9, "  ", nonSpeech = true, nonSpeechLabel = "（溜息）"),
            RawSeg(2.0, 2.4, "でも"),
            RawSeg(2.5, 2.9, "寒い"),
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(3, units.size)
        assertEquals(listOf("今日はいい天気", "（溜息）", "でも寒い"), units.map { it.ja })
        assertEquals(listOf(false, true, false), units.map { it.nonSpeech })
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4)), units.map { it.sourceIndices })
        assertEquals(listOf(0, 1, 2), units.map { it.unitId })
        assertEquals(0.0, units[0].start, 0.0)
        assertEquals(1.0, units[0].end, 0.0)
        assertEquals(1.1, units[1].start, 0.0)
        assertEquals(1.9, units[1].end, 0.0)
        assertEquals(2.0, units[2].start, 0.0)
        assertEquals(2.9, units[2].end, 0.0)
        assertEquals("（溜息）", units[1].nonSpeechLabel)
    }

    // 10. nonSpeech：有文本保留文本；空/空白文本回退 nonSpeechLabel；自定义标签透传。
    @Test
    fun nonSpeech_keepsTextOrFallsBackToLabel() {
        val defaultLabel = "（音效・停顿）"

        val empty = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(1.0, 2.0, "", nonSpeech = true)),
        )
        assertEquals(1, empty.size)
        assertEquals(
            MergedUnit(0, 1.0, 2.0, defaultLabel, listOf(0), nonSpeech = true),
            empty[0],
        )

        val blankCustom = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(3.0, 4.0, "   ", nonSpeech = true, nonSpeechLabel = "（扉の音）")),
        )
        assertEquals("（扉の音）", blankCustom[0].ja)
        assertEquals("（扉の音）", blankCustom[0].nonSpeechLabel)
        assertTrue(blankCustom[0].nonSpeech)
        assertEquals(listOf(0), blankCustom[0].sourceIndices)

        val withText = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(5.0, 5.5, " はあ  ", nonSpeech = true, nonSpeechLabel = "（息）")),
        )
        assertEquals("はあ", withText[0].ja)
        assertEquals("（息）", withText[0].nonSpeechLabel)
        assertTrue(withText[0].nonSpeech)
        assertEquals(5.0, withText[0].start, 0.0)
        assertEquals(5.5, withText[0].end, 0.0)
    }

    // 11. 空/纯空白对白被过滤，但 sourceIndices 仍指向原始下标；空白 nonSpeech 不被过滤。
    @Test
    fun blankDialogue_isFiltered_andOriginalIndicesPreserved() {
        val raw = listOf(
            RawSeg(0.0, 0.5, "最初"),                 // 0 保留
            RawSeg(0.3, 0.6, "   "),                  // 1 过滤
            RawSeg(0.4, 0.8, ""),                     // 2 过滤
            RawSeg(0.6, 0.9, "\t\n　"),               // 3 过滤（制表符/换行/全角空格）
            RawSeg(0.8, 1.2, "続き"),                 // 4 保留
            RawSeg(1.3, 1.6, "  ", nonSpeech = true), // 5 保留（nonSpeech）
            RawSeg(1.7, 2.0, "終わり"),               // 6 保留
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(3, units.size)
        assertEquals(listOf("最初続き", "（音效・停顿）", "終わり"), units.map { it.ja })
        assertEquals(listOf(listOf(0, 4), listOf(5), listOf(6)), units.map { it.sourceIndices })
        assertEquals(listOf(false, true, false), units.map { it.nonSpeech })
        assertEquals(listOf(0, 1, 2), units.map { it.unitId })
    }

    // 12. 乱序输入：按 start 升序稳定排序，sourceIndices 对应原始下标且按时间顺序。
    @Test
    fun outOfOrderInput_sortedStably_andIndicesMapToOriginalRaw() {
        val raw = listOf(
            RawSeg(2.0, 2.5, "あと"),     // 原始下标 0
            RawSeg(0.0, 0.5, "さいしょ"), // 原始下标 1
            RawSeg(1.0, 1.5, "つぎ"),     // 原始下标 2
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(1, units.size)
        assertEquals("さいしょつぎあと", units[0].ja)
        assertEquals(listOf(1, 2, 0), units[0].sourceIndices)
        assertEquals(0.0, units[0].start, 0.0)
        assertEquals(2.5, units[0].end, 0.0)

        // 相同 start：稳定排序保持原始相对顺序。
        val ties = listOf(
            RawSeg(0.0, 0.5, "あ"),
            RawSeg(0.0, 0.5, "い"),
            RawSeg(0.0, 0.5, "う"),
        )
        val tieUnits = SentenceMerger.mergeIntoSentences(ties)
        assertEquals(1, tieUnits.size)
        assertEquals("あいう", tieUnits[0].ja)
        assertEquals(listOf(0, 1, 2), tieUnits[0].sourceIndices)
    }

    // 13. 乱序输入且被强标点切成多组：单元按时间输出，各自 sourceIndices 用原下标。
    @Test
    fun outOfOrderInput_multipleUnitsKeepOriginalIndices() {
        val raw = listOf(
            RawSeg(3.0, 3.5, "三。"), // idx 0
            RawSeg(1.0, 1.5, "一。"), // idx 1
            RawSeg(2.0, 2.5, "二。"), // idx 2
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(listOf("一。", "二。", "三。"), units.map { it.ja })
        assertEquals(listOf(listOf(1), listOf(2), listOf(0)), units.map { it.sourceIndices })
        assertEquals(listOf(0, 1, 2), units.map { it.unitId })
        assertEquals(listOf(1.0, 2.0, 3.0), units.map { it.start })
        assertEquals(listOf(1.5, 2.5, 3.5), units.map { it.end })
    }

    // 14. 仅当前后都是半角 ASCII 字母/数字时补一个空格；补出的空格不计入 maxChars。
    @Test
    fun asciiAlnumBoundary_insertsSingleSpace() {
        fun mergedText(vararg texts: String, maxChars: Int = 60): String {
            val raw = texts.mapIndexed { i, t -> RawSeg(i * 0.4, i * 0.4 + 0.3, t) }
            val units = SentenceMerger.mergeIntoSentences(raw, maxChars = maxChars)
            assertEquals(1, units.size)
            return units[0].ja
        }

        assertEquals("Hello world", mergedText("  Hello  ", "world "))
        assertEquals("abc 123 XYZ", mergedText("abc", "123", "XYZ"))
        assertEquals("12 ab", mergedText("12", "ab"))
        assertEquals("Aあbc", mergedText("A", "あ", "bc"))
        assertEquals("ＡＢ", mergedText("Ａ", "Ｂ"))
        assertEquals("A、B", mergedText("A", "、", "B"))

        // "ab" + "cd" 的非空白字符数为 4；插入的空格是空白，不计入 maxChars。
        assertEquals("ab cd", mergedText("ab", "cd", maxChars = 4))
        val split = SentenceMerger.mergeIntoSentences(
            listOf(RawSeg(0.0, 0.3, "ab"), RawSeg(0.4, 0.7, "cd")),
            maxChars = 3,
        )
        assertEquals(listOf("ab", "cd"), split.map { it.ja })
    }

    // 15. 「え？」独立成句，不会吸并后面的半句。
    @Test
    fun questionKa_becomesStandaloneUnit() {
        val raw = listOf(
            RawSeg(0.0, 0.3, "え？"),
            RawSeg(0.35, 0.9, "なに？"),
            RawSeg(1.0, 1.4, "こっちを見て"),
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(listOf("え？", "なに？", "こっちを見て"), units.map { it.ja })
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), units.map { it.sourceIndices })
        assertEquals(listOf(0, 1, 2), units.map { it.unitId })
        assertEquals(1.0, units[2].start, 0.0)
        assertEquals(1.4, units[2].end, 0.0)

        val only = SentenceMerger.mergeIntoSentences(listOf(RawSeg(2.0, 2.4, " え？ ")))
        assertEquals(1, only.size)
        assertEquals("え？", only[0].ja)
    }

    // 16. 时间：start 取组内首段 start；end = max(start, 组内最后一段 end)。
    @Test
    fun timing_usesFirstStart_andClampsEndToStart() {
        val raw = listOf(
            RawSeg(1.0, 2.0, "前半"),
            RawSeg(2.2, 1.8, "後半"), // 末段 end 早于 start
            RawSeg(4.0, 3.0, "単独"), // 自身 end 早于自身 start
        )
        val units = SentenceMerger.mergeIntoSentences(raw)
        assertEquals(2, units.size)
        assertEquals("前半後半", units[0].ja)
        assertEquals(1.0, units[0].start, 0.0)
        assertEquals(1.8, units[0].end, 0.0)
        assertEquals(listOf(0, 1), units[0].sourceIndices)
        assertEquals("単独", units[1].ja)
        assertEquals(4.0, units[1].start, 0.0)
        assertEquals(4.0, units[1].end, 0.0)
        assertEquals(listOf(2), units[1].sourceIndices)
    }

    // 17. 空输入、纯空白对白、单段输入。
    @Test
    fun emptyAndSingleSegment_cases() {
        assertTrue(SentenceMerger.mergeIntoSentences(emptyList()).isEmpty())
        assertTrue(
            SentenceMerger.mergeIntoSentences(listOf(RawSeg(0.0, 0.5, "   "))).isEmpty(),
        )

        val single = SentenceMerger.mergeIntoSentences(listOf(RawSeg(1.0, 1.5, "  こんにちは  ")))
        assertEquals(1, single.size)
        assertEquals(MergedUnit(0, 1.0, 1.5, "こんにちは", listOf(0)), single[0])
    }

    // 18. 压力：连续 50 段全部参与合并与断句，无丢字、无重复，编号与下标完整。
    @Test
    fun stress_fiftySegments_noTextLost() {
        val raw = (0 until 50).map { i ->
            val body = buildString {
                repeat(6) { append(('あ'.code + ((i * 3 + it) % 40)).toChar()) }
            }
            val text = if (i % 6 == 5) "$body。" else body
            RawSeg(start = i * 0.4, end = i * 0.4 + 0.3, ja = "  $text ")
        }
        val units = SentenceMerger.mergeIntoSentences(raw)

        // 无丢字：所有合并后的 ja 拼接 == 非空有效段按顺序 trim 后拼接（此处无 ASCII 邻接，不插空格）。
        val expectedText = raw.joinToString("") { it.ja.trim() }
        assertEquals(expectedText, units.joinToString("") { it.ja })

        // 50 段每段恰好使用一次，sourceIndices 按时间顺序；unitId 从 0 连续递增。
        assertEquals((0 until 50).toList(), units.flatMap { it.sourceIndices })
        assertEquals((0 until units.size).toList(), units.map { it.unitId })
        assertTrue("50 段应被合并成多个句子而不是逐段保留", units.size in 2 until 50)
        assertTrue(units.all { !it.nonSpeech })
        assertEquals(raw.first().ja.trim().first(), units.first().ja.first())
        assertEquals(raw.last().ja.trim().last(), units.last().ja.last())
        assertTrue(units.all { it.end >= it.start })
        for (i in 1 until units.size) {
            assertTrue(units[i].start >= units[i - 1].start)
        }
    }
}
