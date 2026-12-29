package com.yiyinji.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LrcParser] 的纯 JVM 单元测试（不碰任何 Android 类）。
 *
 * 覆盖：标准时间标签（无毫秒 / 1 位 / 2 位 / 3 位 / 冒号毫秒）、一行多时间标签、中日双语同时间点、
 * 双语相差 ≤0.25s 配对与 >0.25s 不配对、纯日文、纯中文、元数据/空行跳过、offset 正负偏移、
 * 乱序排序与 end 衔接、最后一条音频时长与 6s 兜底、音效/动作声标记、BOM/CRLF、非法行容错等。
 */
class LrcParserTest {

    private fun parse(content: String, durationSec: Double = 0.0) = LrcParser.parseLrc(content, durationSec)

    private fun assertClose(expected: Double, actual: Double, delta: Double = 1e-6, message: String = "") {
        assertEquals(message, expected, actual, delta)
    }

    // 1) 标准三位毫秒
    @Test
    fun standardThreeDigitMillis() {
        val lines = parse("[00:01.234]こんにちは\n[00:05.678]さようなら")
        assertEquals(2, lines.size)
        assertClose(1.234, lines[0].start)
        assertClose(5.678, lines[1].start)
        assertEquals("こんにちは", lines[0].jaAsr)
        assertEquals("こんにちは", lines[0].ja)
        // end 衔接：第一条结束于下一条起点；最后一条 6s 兜底
        assertClose(5.678, lines[0].end)
        assertClose(11.678, lines[1].end)
        assertEquals(listOf(0, 1), lines.map { it.id })
    }

    // 2) 1 位 / 2 位 / 无毫秒 / 冒号分隔毫秒
    @Test
    fun oneTwoZeroDigitAndColonMillis() {
        val lines = parse(
            "[00:01.5]あ\n[00:02.50]い\n[00:03]う\n[00:04:25]え\n[01:02.003]お"
        )
        assertEquals(5, lines.size)
        assertClose(1.5, lines[0].start)
        assertClose(2.5, lines[1].start)
        assertClose(3.0, lines[2].start)
        assertClose(4.25, lines[3].start)
        assertClose(62.003, lines[4].start)
        assertClose(2.5, lines[0].end)
        assertClose(62.003 + 6.0, lines[4].end)
    }

    // 3) 一行多个时间标签 → 展开成多个时间点，并参与排序
    @Test
    fun multipleTimeTagsOnOneLineExpandToMultipleEntries() {
        val lines = parse("[00:10.00][00:01.00]あいう\n[00:05.50]えお")
        assertEquals(3, lines.size)
        assertClose(1.0, lines[0].start)
        assertClose(5.5, lines[1].start)
        assertClose(10.0, lines[2].start)
        // 同一句歌词在多个时间点重复出现
        assertEquals("あいう", lines[0].ja)
        assertEquals("あいう", lines[2].ja)
        assertEquals("えお", lines[1].ja)
        // end 按排序后的不同起点衔接
        assertClose(5.5, lines[0].end)
        assertClose(10.0, lines[1].end)
        assertClose(16.0, lines[2].end)
    }

    // 4) 同时间点 日文 + 中文 → 合并为一条（ja + zh）
    @Test
    fun bilingualSameTimestampPairsIntoOneLine() {
        val lines = parse("[00:01.00]こんにちは\n[00:01.00]你好\n[00:03.00]さようなら\n[00:03.00]再见")
        assertEquals(2, lines.size)
        assertClose(1.0, lines[0].start)
        assertEquals("こんにちは", lines[0].jaAsr)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("你好", lines[0].zh)
        assertFalse(lines[0].nonSpeech)
        assertClose(3.0, lines[1].start)
        assertEquals("さようなら", lines[1].ja)
        assertEquals("再见", lines[1].zh)
        assertClose(3.0, lines[0].end)
        assertClose(9.0, lines[1].end)
        assertEquals(listOf(0, 1), lines.map { it.id })
    }

    // 5) 日文与中文起点相差 ≤0.25s 仍配对，起点以日文行为准
    @Test
    fun bilingualWithinQuarterSecondPairsAtJapaneseStart() {
        val lines = parse(
            "[00:01.00]こんにちは\n[00:01.20]你好\n[00:02.00]さようなら\n[00:02.25]再见"
        )
        assertEquals(2, lines.size)
        assertClose(1.0, lines[0].start)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("你好", lines[0].zh)
        assertClose(2.0, lines[1].start)
        assertEquals("さようなら", lines[1].ja)
        assertEquals("再见", lines[1].zh)
        assertClose(2.0, lines[0].end)
        assertClose(8.0, lines[1].end)
    }

    // 6) 相差 0.30s 超出配对窗口 → 不合并，各自保留
    @Test
    fun bilingualBeyondWindowStaysSeparate() {
        val lines = parse("[00:01.00]こんにちは\n[00:01.30]你好")
        assertEquals(2, lines.size)
        assertClose(1.0, lines[0].start)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("", lines[0].zh)
        assertClose(1.3, lines[1].start)
        assertEquals("", lines[1].ja)
        assertEquals("你好", lines[1].zh)
        assertEquals("你好", lines[1].jaAsr)
        assertClose(1.3, lines[0].end)
        assertClose(7.3, lines[1].end)
    }

    // 7) 纯日文字幕：ja 有内容、zh 留空
    @Test
    fun pureJapaneseLrcLeavesChineseEmpty() {
        val lines = parse("[00:01.00]おはようございます\n[00:04.00]今日もいい天気ですね")
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.zh.isEmpty() })
        assertEquals("おはようございます", lines[0].jaAsr)
        assertEquals("おはようございます", lines[0].ja)
        assertEquals("今日もいい天気ですね", lines[1].jaAsr)
        assertEquals("今日もいい天気ですね", lines[1].ja)
        assertFalse(lines[0].nonSpeech)
        assertFalse(lines[1].nonSpeech)
        assertClose(4.0, lines[0].end)
        assertClose(10.0, lines[1].end)
    }

    // 8) 纯中文字幕：zh 正常，ja 留空，jaAsr 保留原文以备翻译/回溯
    @Test
    fun pureChineseLrcKeepsZhAndLeavesJapaneseEmpty() {
        val lines = parse("[00:01.00]你好，世界\n[00:04.00]今天天气很好")
        assertEquals(2, lines.size)
        assertEquals("你好，世界", lines[0].zh)
        assertEquals("", lines[0].ja)
        assertEquals("你好，世界", lines[0].jaAsr)
        assertEquals("今天天气很好", lines[1].zh)
        assertEquals("", lines[1].ja)
        assertEquals("今天天气很好", lines[1].jaAsr)
        assertTrue(lines.none { it.nonSpeech })
        assertClose(4.0, lines[0].end)
        assertClose(10.0, lines[1].end)
    }

    // 9) 元数据行、空行、纯文本行、空正文时间标签行一律跳过
    @Test
    fun metadataBlankAndEmptyTagLinesSkipped() {
        val content = """
            [ti:テスト曲]
            [ar:テスト歌手]
            [al:テストアルバム]
            [by:someone]

            [offset:0]
            这行没有时间标签，应被忽略
            [00:02.00]
            [00:03.00]   
            [00:06.00]こんにちは
        """.trimIndent()
        val lines = parse(content)
        assertEquals(1, lines.size)
        assertClose(6.0, lines[0].start)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("", lines[0].zh)
    }

    // 10a) offset 正数：t = raw + offset（毫秒）加到所有时间戳
    @Test
    fun positiveOffsetAddedToAllTimestamps() {
        val lines = parse("[offset:+500]\n[00:01.00]こんにちは\n[00:02.00]さようなら")
        assertEquals(2, lines.size)
        assertClose(1.5, lines[0].start)
        assertClose(2.5, lines[1].start)
        assertClose(2.5, lines[0].end)
        assertClose(8.5, lines[1].end)
    }

    // 10b) offset 负数：时间提前，小于 0 夹到 0
    @Test
    fun negativeOffsetSubtractsAndClampsAtZero() {
        val lines = parse("[offset:-1500]\n[00:01.00]こんにちは\n[00:03.00]さようなら")
        assertEquals(2, lines.size)
        assertClose(0.0, lines[0].start)
        assertClose(1.5, lines[1].start)
        assertClose(1.5, lines[0].end)
        assertClose(7.5, lines[1].end)
    }

    // 11) 乱序 LRC 行：按 start 升序排列、id 连续，中间各条 end 等于下一条 start
    @Test
    fun unsortedLinesAreSortedAndEndsChain() {
        val lines = parse(
            "[00:10.00]さようなら\n[00:02.00]こんにちは\n[00:05.00]おはよう",
            durationSec = 12.0
        )
        assertEquals(3, lines.size)
        assertClose(2.0, lines[0].start)
        assertClose(5.0, lines[1].start)
        assertClose(10.0, lines[2].start)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("おはよう", lines[1].ja)
        assertEquals("さようなら", lines[2].ja)
        assertEquals(listOf(0, 1, 2), lines.map { it.id })
        assertClose(5.0, lines[0].end)
        assertClose(10.0, lines[1].end)
        // 最后一条：audioDurationSec(12) > start(10)+0.2，直接取 12
        assertClose(12.0, lines[2].end)
    }

    // 12) 最后一条 end：音频时长可用则取音频时长，否则 start+6 兜底；音频太短时仍用 6s 兜底
    @Test
    fun lastLineEndUsesAudioDurationOrFallback() {
        val content = "[00:01.00]あ\n[00:05.00]い"

        // 时长未知（默认 0）→ 最后一条 start + 6
        val unknown = parse(content)
        assertClose(5.0, unknown[0].end)
        assertClose(11.0, unknown[1].end)

        // 音频时长 8s > 5+0.2 → 用 8
        val full = parse(content, durationSec = 8.0)
        assertClose(8.0, full[1].end)

        // 音频时长 5.3s > 5+0.2 → 用 5.3（仍超过 0.5 的安全余量）
        val shortOk = parse(content, durationSec = 5.3)
        assertClose(5.3, shortOk[1].end)

        // 音频时长 5.1s 只比 start 多 0.1s，不够 0.2 → 不采用，回退 start + 6
        val tooShort = parse(content, durationSec = 5.1)
        assertClose(11.0, tooShort[1].end)

        // 负数 / NaN 时长视作未知 → start + 6
        assertClose(11.0, parse(content, durationSec = -3.0)[1].end)
        assertClose(11.0, parse(content, durationSec = Double.NaN)[1].end)
    }

    // 13) 音效 / 动作声标记：nonSpeech=true，zh 空时补占位
    @Test
    fun nonSpeechMarkersAreDetected() {
        val content = """
            [00:01.00]（呼吸音・カサカサ）
            [00:03.00]こんにちは
            [00:05.00]（動作音・カチッ）
            [00:07.00]（音效・停顿）
            [00:09.00]（動作音）
        """.trimIndent()
        val lines = parse(content)
        assertEquals(5, lines.size)

        // 日文非语音标记：nonSpeech=true，zh 填占位，日文保留原文
        assertTrue(lines[0].nonSpeech)
        assertEquals("（呼吸音・カサカサ）", lines[0].ja)
        assertEquals("（呼吸音・カサカサ）", lines[0].jaAsr)
        assertEquals(LrcParser.NON_SPEECH_PLACEHOLDER, lines[0].zh)

        // 普通台词不受影响
        assertFalse(lines[1].nonSpeech)
        assertEquals("こんにちは", lines[1].ja)
        assertEquals("", lines[1].zh)

        // 圆括号形式
        assertTrue(lines[2].nonSpeech)
        assertEquals("（動作音・カチッ）", lines[2].ja)
        assertEquals(LrcParser.NON_SPEECH_PLACEHOLDER, lines[2].zh)

        // 纯中文的非语音标记行：zh 保留原文，ja 空则补占位，jaAsr 保留原文
        assertTrue(lines[3].nonSpeech)
        assertEquals("（音效・停顿）", lines[3].zh)
        assertEquals(LrcParser.NON_SPEECH_PLACEHOLDER, lines[3].ja)
        assertEquals("（音效・停顿）", lines[3].jaAsr)

        // 无假名的纯汉字标记「（動作音）」按中文行处理：nonSpeech=true，ja 补占位
        assertTrue(lines[4].nonSpeech)
        assertEquals("（動作音）", lines[4].zh)
        assertEquals(LrcParser.NON_SPEECH_PLACEHOLDER, lines[4].ja)

        // 全部是独立起点，end 正常衔接
        assertEquals(listOf(1.0, 3.0, 5.0, 7.0, 9.0), lines.map { it.start })
        assertClose(9.0, lines[3].end)
        assertClose(15.0, lines[4].end)
    }

    // 14) 非法行 / 空输入 / 无正文输入：不崩溃，合理跳过
    @Test
    fun invalidLinesDoNotCrash() {
        val content = """
            完全不是 LRC 的普通文本
            [00:xx]坏标签
            [abc:def]
            [12:345]秒位过长
            [00:01.1234]毫秒过长
            [ti:只有元数据]
            [][]]
            [00:01.00]   
            [00:01.00]
        """.trimIndent()
        val lines = parse(content)
        assertTrue("非法/无正文行不应生成字幕: $lines", lines.isEmpty())
        assertTrue(parse("").isEmpty())
        assertTrue(parse("   \n\n  \r\n  ").isEmpty())
        assertTrue(parse("[ti:仅元数据]\n[ar:某人]\n[offset:100]").isEmpty())

        // 正确行与坏行混排：坏行被忽略、正确行仍解析
        val mixed = parse("[bad]行\n[00:02.00]こんにちは\n[12:345]坏\nplain")
        assertEquals(1, mixed.size)
        assertClose(2.0, mixed[0].start)
        assertEquals("こんにちは", mixed[0].ja)
    }

    // 15) UTF-8 BOM 与 CRLF / 单独 CR 行尾
    @Test
    fun bomAndCrlfAreHandled() {
        val content = "\uFEFF[00:01.00]こんにちは\r\n[00:03.00]さようなら\r\n[00:05.00]おはよう\r"
        val lines = parse(content)
        assertEquals(3, lines.size)
        assertClose(1.0, lines[0].start)
        assertClose(3.0, lines[1].start)
        assertClose(5.0, lines[2].start)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("さようなら", lines[1].ja)
        assertEquals("おはよう", lines[2].ja)
        assertClose(3.0, lines[0].end)
        assertClose(5.0, lines[1].end)
        assertClose(11.0, lines[2].end)
    }

    // 16) 中文行里的「・」不是假名：纯中文带中点仍判为中文（防 `（音效・停顿）` 被误判为日文）
    @Test
    fun chineseMiddleDotAndLongMarkAreNotKana() {
        val lines = parse("[00:01.00]你好・世界\n[00:03.00]ー")
        assertEquals(2, lines.size)
        assertEquals("你好・世界", lines[0].zh)
        assertEquals("", lines[0].ja)
        assertFalse(lines[0].nonSpeech)
        // 单独的「ー」既无假名也无汉字 → 原文行，按日文原文保留
        assertEquals("ー", lines[1].ja)
        assertEquals("", lines[1].zh)
    }

    // 17) 同一时间点多条：共用下一个不同起点的 end，保持出现顺序
    @Test
    fun sameStartGroupSharesNextEnd() {
        val lines = parse("[00:01.00]あ\n[00:01.00]い\n[00:03.00]う")
        assertEquals(3, lines.size)
        assertEquals(listOf("あ", "い", "う"), lines.map { it.ja })
        assertEquals(listOf(1.0, 1.0, 3.0), lines.map { it.start })
        assertClose(3.0, lines[0].end)
        assertClose(3.0, lines[1].end)
        assertClose(9.0, lines[2].end)
        assertEquals(listOf(0, 1, 2), lines.map { it.id })
    }

    // 18) 假名 / 汉字判定辅助函数
    @Test
    fun containsKanaAndContainsHanHelpers() {
        assertTrue(LrcParser.containsKana("こんにちは"))
        assertTrue(LrcParser.containsKana("カタカナ"))
        assertTrue(LrcParser.containsKana("ﾊﾝｶｸ"))
        assertFalse(LrcParser.containsKana("你好・世界"))
        assertFalse(LrcParser.containsKana("（音效・動作音）"))
        assertTrue(LrcParser.containsKana("（呼吸音・カサカサ）"))
        assertFalse(LrcParser.containsKana("hello world 123"))

        assertTrue(LrcParser.containsHan("你好"))
        assertTrue(LrcParser.containsHan("今日はいい天気")) // 含汉字
        assertFalse(LrcParser.containsHan("こんにちは"))
        assertFalse(LrcParser.containsHan("hello 123"))
        assertTrue(LrcParser.isNonSpeech("(呼吸音)"))
        assertTrue(LrcParser.isNonSpeech("（呼吸音・動作音）"))
        assertFalse(LrcParser.isNonSpeech("こんにちは"))
    }

    // 19) 重复的同一时间点 + 同一正文去重；等价毫秒写法（[00:01.0] 与 [00:01.000]）也视为同一时间
    @Test
    fun duplicateSameTimestampAndTextAreDeduplicated() {
        val lines = parse("[00:01.00]こんにちは\n[00:01.000]こんにちは\n[00:01.0]こんにちは\n[00:02.00]さようなら")
        assertEquals(2, lines.size)
        assertClose(1.0, lines[0].start)
        assertEquals("こんにちは", lines[0].ja)
        assertClose(2.0, lines[1].start)
        assertEquals("さようなら", lines[1].ja)
    }
}
