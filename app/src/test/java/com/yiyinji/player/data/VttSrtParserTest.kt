package com.yiyinji.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [VttSrtParser] 的纯 JVM 单元测试（不碰任何 Android 类）。
 *
 * 覆盖：标准 WebVTT 纯中文、`mm:ss.mmm`（如 00:05.500）与 `hh:mm:ss.mmm`、cue settings 后缀、
 * cue 标识行、NOTE/STYLE/REGION 块忽略、双行日中合并（含顺序颠倒）、HTML/VTT 标签清理、
 * SRT 逗号毫秒与序号、非语音标记 nonSpeech、相邻重叠截断、同起点不互相截断、空输入等。
 */
class VttSrtParserTest {

    private fun assertClose(expected: Double, actual: Double, delta: Double = 1e-9, message: String = "") {
        assertEquals(message, expected, actual, delta)
    }

    private fun ts(raw: String): Double {
        val v = VttSrtParser.parseTimestamp(raw)
        assertNotNull("应能解析时间戳: $raw", v)
        return v!!
    }

    // 1) 标准 WebVTT 纯中文：zh 填原文，ja/jaAsr 留空
    @Test
    fun vttPureChineseSingleLine() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT

            00:00:01.000 --> 00:00:03.500
            你好，世界
            """.trimIndent()
        )
        assertEquals(1, lines.size)
        val line = lines[0]
        assertEquals(0, line.id)
        assertClose(1.0, line.start)
        assertClose(3.5, line.end)
        assertEquals("你好，世界", line.zh)
        assertEquals("", line.ja)
        assertEquals("", line.jaAsr)
        assertFalse(line.nonSpeech)
    }

    // 2) 点号时间 00:05.500、小时缺省/完整两种写法、cue settings 后缀
    @Test
    fun vttShortTimestampDotMillisAndCueSettings() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT

            00:05.500 --> 00:07.250 align:start line:80%
            こんにちは

            00:00:08.000 --> 00:00:09.500 position:50% size:80% vertical:rl
            おはよう
            """.trimIndent()
        )
        assertEquals(2, lines.size)
        assertClose(5.5, lines[0].start)
        assertClose(7.25, lines[0].end)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("こんにちは", lines[0].jaAsr)
        assertEquals("", lines[0].zh)
        assertClose(8.0, lines[1].start)
        assertClose(9.5, lines[1].end)
        assertEquals("おはよう", lines[1].ja)
        assertEquals(listOf(0, 1), lines.map { it.id })
    }

    // 3) NOTE / STYLE / REGION 块整块忽略（即使 NOTE 里出现时间行），cue 标识行可选
    @Test
    fun vttNoteStyleRegionBlocksAndCueIdentifier() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT - parser test

            NOTE
            这是注释，不是字幕
            00:00:00.000 --> 00:00:01.000
            不应出现

            STYLE
            ::cue { color: red; }

            REGION
            id:r1

            cue-1
            00:00:02.000 --> 00:00:04.000 line:90%
            第一句

            00:00:05.000 --> 00:00:06.000
            第二句
            """.trimIndent()
        )
        assertEquals(2, lines.size)
        assertEquals("第一句", lines[0].zh)
        assertEquals("第二句", lines[1].zh)
        assertClose(2.0, lines[0].start)
        assertClose(4.0, lines[0].end)
        assertClose(5.0, lines[1].start)
        assertClose(6.0, lines[1].end)
    }

    // 4) 双行日中合并（日文在上或在下都能合并为同一条双语字幕）
    @Test
    fun vttTwoLineJapaneseChineseMerge() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT

            00:00:01.000 --> 00:00:03.000
            こんにちは
            你好

            00:00:04.000 --> 00:00:06.000
            再见
            またね
            """.trimIndent()
        )
        assertEquals(2, lines.size)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("こんにちは", lines[0].jaAsr)
        assertEquals("你好", lines[0].zh)
        assertFalse(lines[0].nonSpeech)
        // 第二块：中文行在前、日文行在后 → 仍归入 ja/zh 两个字段
        assertEquals("またね", lines[1].ja)
        assertEquals("またね", lines[1].jaAsr)
        assertEquals("再见", lines[1].zh)
    }

    // 5) 去掉 <c>、</c>、<v 太郎>、<00:00:03.500> 等内联标签
    @Test
    fun vttStripsInlineTags() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT

            00:00:01.000 --> 00:00:02.000
            <v 太郎>こんにちは</v>

            00:00:03.000 --> 00:00:04.500
            <c.yellow>你好</c> <00:00:03.500>世界
            """.trimIndent()
        )
        assertEquals(2, lines.size)
        assertEquals("こんにちは", lines[0].ja)
        assertEquals("", lines[0].zh)
        assertEquals("你好 世界", lines[1].zh)
        assertEquals("", lines[1].ja)
        assertEquals("", lines[1].jaAsr)
    }

    // 6) SRT：序号 + 逗号毫秒；序号不进字幕文本；标签清理；双行合并
    @Test
    fun srtCommaMillisAndSequenceNumbers() {
        val lines = VttSrtParser.parseSrt(
            """
            1
            00:00:01,234 --> 00:00:04,567
            <i>你好</i>

            2
            00:00:05,000 --> 00:00:06,500
            こんにちは
            你好
            """.trimIndent()
        )
        assertEquals(2, lines.size)
        assertEquals(0, lines[0].id)
        assertClose(1.234, lines[0].start)
        assertClose(4.567, lines[0].end)
        assertEquals("你好", lines[0].zh)
        assertEquals("", lines[0].ja)
        assertEquals(1, lines[1].id)
        assertClose(5.0, lines[1].start)
        assertClose(6.5, lines[1].end)
        assertEquals("こんにちは", lines[1].ja)
        assertEquals("你好", lines[1].zh)
        // 序号没有被当成字幕正文
        assertFalse(lines.any { it.zh == "1" || it.zh == "2" || it.ja == "1" || it.ja == "2" })
    }

    // 7) 无假名无汉字的音效行 / 非语音标记：按原文行处理并判定 nonSpeech
    @Test
    fun nonSpeechMarkers() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT

            00:00:01.000 --> 00:00:02.000
            （呼吸音・カサカサ）

            00:00:03.000 --> 00:00:04.000
            （呼吸音・動作声）

            00:00:05.000 --> 00:00:06.000
            ♪～
            """.trimIndent()
        )
        assertEquals(3, lines.size)
        // 含假名的非语音行 → 日文原文 + nonSpeech=true
        assertEquals("（呼吸音・カサカサ）", lines[0].ja)
        assertEquals("（呼吸音・カサカサ）", lines[0].jaAsr)
        assertEquals("", lines[0].zh)
        assertTrue(lines[0].nonSpeech)
        // 无假名但含汉字的标记行 → 归中文行，nonSpeech=true
        assertEquals("（呼吸音・動作声）", lines[1].zh)
        assertEquals("", lines[1].ja)
        assertEquals("", lines[1].jaAsr)
        assertTrue(lines[1].nonSpeech)
        // 纯符号：按原文行处理，不是非语音音效标记
        assertEquals("♪～", lines[2].ja)
        assertEquals("♪～", lines[2].jaAsr)
        assertEquals("", lines[2].zh)
        assertFalse(lines[2].nonSpeech)
    }

    // 8) 相邻重叠：当前条 end 截到下一条 start；最后一条保持自身 end
    @Test
    fun overlapIsClampedToNextStart() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT

            00:00:01.000 --> 00:00:05.000
            最初の文

            00:00:02.000 --> 00:00:04.000
            次の文

            00:00:06.000 --> 00:00:07.000
            最後の文
            """.trimIndent()
        )
        assertEquals(3, lines.size)
        assertClose(1.0, lines[0].start)
        assertClose(2.0, lines[0].end) // 原本 5.0，被下一条 2.0 截断
        assertClose(2.0, lines[1].start)
        assertClose(4.0, lines[1].end)
        assertClose(6.0, lines[2].start)
        assertClose(7.0, lines[2].end)
        // 区间单调不重叠：end[i] <= start[i+1]
        for (i in 0 until lines.size - 1) {
            assertTrue(lines[i].end <= lines[i + 1].start + 1e-9)
        }
    }

    // 9) 同一起点的多条 cue 不互相截断（双语拆成两条 cue 的常见情况）
    @Test
    fun sameStartCuesAreNotClamped() {
        val lines = VttSrtParser.parseVtt(
            """
            WEBVTT

            00:00:01.000 --> 00:00:03.000
            こんにちは
            你好

            00:00:01.000 --> 00:00:04.000
            さようなら
            再见
            """.trimIndent()
        )
        assertEquals(2, lines.size)
        assertClose(1.0, lines[0].start)
        assertClose(3.0, lines[0].end)
        assertClose(1.0, lines[1].start)
        assertClose(4.0, lines[1].end)
        assertEquals("你好", lines[0].zh)
        assertEquals("再见", lines[1].zh)
        assertEquals(listOf(0, 1), lines.map { it.id })
    }

    // 10) 空输入 / 只有头部 / 非字幕文本 → 空列表
    @Test
    fun emptyAndNonSubtitleInputsReturnEmptyList() {
        assertTrue(VttSrtParser.parseVtt("").isEmpty())
        assertTrue(VttSrtParser.parseVtt("   \n\n\t ").isEmpty())
        assertTrue(VttSrtParser.parseSrt("").isEmpty())
        assertTrue(VttSrtParser.parseSrt("  \r\n  ").isEmpty())
        assertTrue(VttSrtParser.parseVtt("WEBVTT\n\n").isEmpty())
        assertTrue(VttSrtParser.parseVtt("WEBVTT\n\nNOTE only a note\n").isEmpty())
        assertTrue(VttSrtParser.parseSrt("not a subtitle at all").isEmpty())
        // 没有正文的 cue 不出行
        assertTrue(VttSrtParser.parseVtt("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\n\n").isEmpty())
        // 没有时间行的块不出行
        assertTrue(VttSrtParser.parseSrt("1\njust some text\n").isEmpty())
    }

    // 11) BOM / CRLF 行尾 / WEBVTT 头后没有空行直接跟 cue 也能解析
    @Test
    fun bomCrlfAndHeaderWithoutBlankLine() {
        val withCrlf = "\uFEFFWEBVTT\r\n\r\n00:00:01.000 --> 00:00:02.000\r\n<b>你好</b>\r\n"
        // BOM + CRLF + 行内标签清理
        val lines = VttSrtParser.parseVtt(withCrlf)
        assertEquals(1, lines.size)
        assertEquals("你好", lines[0].zh)
        assertClose(1.0, lines[0].start)
        assertClose(2.0, lines[0].end)

        // 头后无空行：丢弃 WEBVTT / 头元数据，从时间行开始解析 cue
        val noBlank = "WEBVTT\nKind: captions\nLanguage: ja\n00:00:03.000 --> 00:00:04.000\nこんにちは"
        val parsed = VttSrtParser.parseVtt(noBlank)
        assertEquals(1, parsed.size)
        assertEquals("こんにちは", parsed[0].ja)
        assertClose(3.0, parsed[0].start)
    }

    // 12) 超长/混合文本：纯日文多行保留换行、纯中文多行保留换行、日中符号混合合并
    @Test
    fun multiLineSameLanguageAndSymbolHandling() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:03.000
            こんにちは
            げんきですか

            00:00:04.000 --> 00:00:06.000
            第一行
            第二行

            00:00:07.000 --> 00:00:09.000
            ♪
            こんばんは
            晚上好
            """.trimIndent()
        val lines = VttSrtParser.parseVtt(vtt)
        assertEquals(3, lines.size)
        // 纯日文两行：保留换行，zh 为空
        assertEquals("こんにちは\nげんきですか", lines[0].ja)
        assertEquals("こんにちは\nげんきですか", lines[0].jaAsr)
        assertEquals("", lines[0].zh)
        // 纯中文两行：zh 保留换行，ja/jaAsr 留空
        assertEquals("第一行\n第二行", lines[1].zh)
        assertEquals("", lines[1].ja)
        assertEquals("", lines[1].jaAsr)
        // 符号行 + 日文行 + 中文行：日文侧合并，中文侧合并
        assertEquals("♪\nこんばんは", lines[2].ja)
        assertEquals("晚上好", lines[2].zh)
    }

    // 13) 时间戳解析：点号/逗号毫秒、小时缺省、1~3 位小数、非法输入返回 null
    @Test
    fun timestampParsing() {
        assertClose(0.0, ts("00:00:00.000"))
        assertClose(5.5, ts("00:05.500"))
        assertClose(1.234, ts("00:00:01.234"))
        assertClose(1.234, ts("00:00:01,234"))
        assertClose(3723.5, ts("1:02:03.500"))
        assertClose(62.25, ts("01:02.25"))
        assertClose(1.5, ts("00:01.5"))

        assertEquals(null, VttSrtParser.parseTimestamp(""))
        assertEquals(null, VttSrtParser.parseTimestamp("abc"))
        assertEquals(null, VttSrtParser.parseTimestamp("-00:01.000"))
        assertNotNull(VttSrtParser.parseTimestamp("00:00:01.000"))
    }
}
