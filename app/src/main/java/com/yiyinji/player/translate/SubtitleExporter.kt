package com.yiyinji.player.translate

import com.yiyinji.player.model.SubtitleLine
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 字幕导出工具：中文 LRC（三位毫秒）、双语 WebVTT、双语 SRT，以及跨平台安全文件名生成。
 * 纯 Kotlin 实现，不依赖 Android 框架。
 */
object SubtitleExporter {

    private const val DEFAULT_NON_SPEECH_LABEL = "（音效・停顿）"

    fun formatLrcTime(sec: Double): String {
        val totalMs = (sec.coerceAtLeast(0.0) * 1000.0).roundToInt()
        val minutes = totalMs / 60_000
        val seconds = (totalMs % 60_000) / 1_000
        val millis = totalMs % 1_000
        return String.format(Locale.US, "[%02d:%02d.%03d]", minutes, seconds, millis)
    }

    fun formatVttTime(sec: Double): String {
        val totalMs = (sec.coerceAtLeast(0.0) * 1000.0).roundToInt()
        val hours = totalMs / 3_600_000
        val minutes = (totalMs % 3_600_000) / 60_000
        val seconds = (totalMs % 60_000) / 1_000
        val millis = totalMs % 1_000
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis)
    }

    fun formatSrtTime(sec: Double): String = formatVttTime(sec).replace('.', ',')

    fun toChineseLrc(
        lines: List<SubtitleLine>,
        title: String = "",
        offsetSec: Double = 0.0,
    ): String {
        val sb = StringBuilder()
        if (title.isNotBlank()) {
            val safeTitle = title.replace('\r', ' ').replace('\n', ' ').trim()
            if (safeTitle.isNotEmpty()) sb.append("[ti:$safeTitle]").append('\n')
        }
        for (line in lines.sortedBy { it.start }) {
            val text = when {
                line.zh.isNotBlank() -> line.zh.trim()
                line.nonSpeech -> DEFAULT_NON_SPEECH_LABEL
                else -> continue
            }
            val oneLine = text.replace('\r', ' ').replace('\n', ' ').trim()
            if (oneLine.isEmpty()) continue
            sb.append(formatLrcTime(line.start + offsetSec)).append(oneLine).append('\n')
        }
        return sb.toString()
    }

    fun toBilingualVtt(
        lines: List<SubtitleLine>,
        offsetSec: Double = 0.0,
    ): String {
        val sb = StringBuilder()
        sb.append("WEBVTT\n\n")
        var index = 1
        for (line in lines.sortedBy { it.start }) {
            val startSec = (line.start + offsetSec).coerceAtLeast(0.0)
            val endSec = if (line.end <= line.start) startSec + 2.0 else (line.end + offsetSec).coerceAtLeast(startSec)
            val zhText = line.zh.trim().ifEmpty {
                line.ja.trim().ifEmpty { if (line.nonSpeech) DEFAULT_NON_SPEECH_LABEL else "" }
            }
            if (zhText.isEmpty()) continue

            sb.append(index).append('\n')
            sb.append(formatVttTime(startSec)).append(" --> ").append(formatVttTime(endSec)).append('\n')
            sb.append(zhText.replace("\r\n", "\n").replace('\r', '\n')).append('\n')
            if (!line.nonSpeech && line.ja.isNotBlank()) {
                sb.append(line.ja.trim().replace("\r\n", "\n").replace('\r', '\n')).append('\n')
            }
            sb.append('\n')
            index++
        }
        return sb.toString()
    }

    fun toBilingualSrt(
        lines: List<SubtitleLine>,
        offsetSec: Double = 0.0,
    ): String {
        val sb = StringBuilder()
        var index = 1
        for (line in lines.sortedBy { it.start }) {
            val startSec = (line.start + offsetSec).coerceAtLeast(0.0)
            val endSec = if (line.end <= line.start) startSec + 2.0 else (line.end + offsetSec).coerceAtLeast(startSec)
            val zhText = line.zh.trim().ifEmpty {
                line.ja.trim().ifEmpty { if (line.nonSpeech) DEFAULT_NON_SPEECH_LABEL else "" }
            }
            if (zhText.isEmpty()) continue

            sb.append(index).append('\n')
            sb.append(formatSrtTime(startSec)).append(" --> ").append(formatSrtTime(endSec)).append('\n')
            sb.append(zhText.replace("\r\n", "\n").replace('\r', '\n')).append('\n')
            if (!line.nonSpeech && line.ja.isNotBlank()) {
                sb.append(line.ja.trim().replace("\r\n", "\n").replace('\r', '\n')).append('\n')
            }
            sb.append('\n')
            index++
        }
        return sb.toString()
    }

    /**
     * 生成跨平台安全导出文件名：`专辑名_曲名.ext`（或 `曲名.ext`）。
     */
    fun safeExportFileName(
        albumTitle: String,
        trackTitle: String,
        ext: String = "lrc",
    ): String {
        fun cleanPart(raw: String, maxLen: Int): String {
            var s = raw.trim().replace("\r", " ").replace("\n", " ")
            val audioExtRegex = Regex("""(?i)\.(mp3|wav|flac|m4a|m4b|aac|ogg|opus|wma|mp4|webm|aiff?)$""")
            while (audioExtRegex.containsMatchIn(s)) {
                s = s.replace(audioExtRegex, "").trim()
            }
            return s.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
                .trim { it == ' ' || it == '.' || it.isWhitespace() || it == '_' }
                .take(maxLen)
                .trim { it == ' ' || it == '.' || it.isWhitespace() || it == '_' }
        }

        val cleanAlbum = cleanPart(albumTitle, 40)
        val cleanTrack = cleanPart(trackTitle, 60)
        val cleanExt = ext.trim().trimStart('.')
            .replace(Regex("""[^A-Za-z0-9]"""), "")
            .ifEmpty { "lrc" }

        val stem = when {
            cleanAlbum.isNotEmpty() && cleanTrack.isNotEmpty() && !cleanTrack.equals(cleanAlbum, ignoreCase = true) ->
                "${cleanAlbum}_${cleanTrack}"
            cleanTrack.isNotEmpty() -> cleanTrack
            cleanAlbum.isNotEmpty() -> cleanAlbum
            else -> "subtitles"
        }
        return "$stem.$cleanExt"
    }
}
