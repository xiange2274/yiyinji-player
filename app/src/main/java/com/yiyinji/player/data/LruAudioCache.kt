package com.yiyinji.player.data

import android.content.Context
import java.io.File

/**
 * 受限 LRU 音频缓存池（专职管理 WebDAV 远程音频的离线解码/播放临时缓存）。
 * - 按最近访问时间淘汰最旧文件，超过用户设定上限自动清理；
 * - 永不删除字幕文件（字幕由 SubtitleRepository 永久保存）；
 * - 最近 3 分钟内活跃文件不淘汰。
 */
class LruAudioCache(private val context: Context) {
    private val cacheDir: File
        get() = File(context.cacheDir, "audio_cache").apply { runCatching { mkdirs() } }

    fun cacheDirectory(): File = cacheDir

    fun fileForKey(canonicalKey: String, ext: String = "mp3"): File =
        File(cacheDir, cleanFileNameForKey(canonicalKey, ext))

    fun findExisting(canonicalKey: String, ext: String = "mp3"): File? {
        for (e in candidateExts(ext)) {
            val f = fileForKey(canonicalKey, e)
            if (f.exists() && f.length() > 1024L) {
                touch(f)
                return f
            }
        }
        return null
    }

    fun touch(file: File) {
        runCatching { file.setLastModified(System.currentTimeMillis()) }
    }

    fun usageBytes(): Long {
        val files = cacheDir.listFiles() ?: return 0L
        var sum = 0L
        for (f in files) if (f.isFile) sum += runCatching { f.length() }.getOrDefault(0L)
        return sum
    }

    fun usageText(limitMb: Int): String {
        val mb = usageBytes() / (1024.0 * 1024.0)
        return String.format("%.0f MB / %d MB", mb, limitMb)
    }

    fun trimToLimit(limitMb: Int) {
        val maxBytes = limitMb.toLong().coerceAtLeast(64L) * 1024L * 1024L
        val now = System.currentTimeMillis()
        val files = (cacheDir.listFiles() ?: emptyArray())
            .filter { it.isFile && now - it.lastModified() > 3 * 60_000L }
            .sortedBy { it.lastModified() }
            .toMutableList()
        var currentTotal = usageBytes()
        for (f in files) {
            if (currentTotal <= maxBytes) break
            val sz = f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) {
                currentTotal -= sz
            }
        }
    }

    fun clearAll() {
        (cacheDir.listFiles() ?: emptyArray()).forEach { f ->
            if (!f.isFile || f.name.endsWith(".part", ignoreCase = true)) return@forEach
            runCatching { f.delete() }
        }
    }

    companion object {
        fun cleanKeyOnly(key: String): String =
            key.replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(80)

        fun cleanFileNameForKey(key: String, ext: String = "mp3"): String {
            val cleaned = cleanKeyOnly(key)
            val safeExt = when (ext.trim().lowercase().removePrefix(".")) {
                "wav" -> "wav"
                "flac" -> "flac"
                "m4a" -> "m4a"
                "aac" -> "aac"
                "ogg", "opus" -> "ogg"
                else -> "mp3"
            }
            return "$cleaned.$safeExt"
        }

        fun candidateExts(preferredExt: String = "mp3"): List<String> {
            val base = listOf("mp3", "wav", "flac", "m4a", "aac", "ogg")
            val p = when (preferredExt.trim().lowercase().removePrefix(".")) {
                "wav" -> "wav"
                "flac" -> "flac"
                "m4a" -> "m4a"
                "aac" -> "aac"
                "ogg", "opus" -> "ogg"
                else -> "mp3"
            }
            return listOf(p) + base.filter { it != p }
        }
    }
}
