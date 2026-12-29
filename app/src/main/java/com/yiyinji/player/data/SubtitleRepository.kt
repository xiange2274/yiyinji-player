package com.yiyinji.player.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.SubtitleLine
import com.yiyinji.player.model.SubtitleRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 字幕缓存仓库 + 字幕文件导出到公共下载目录 Download/YiyinjiSubs。
 */
class SubtitleRepository(private val filesDir: File) {

    private val subtitlesDir: File = File(filesDir, SUBTITLES_DIR_NAME).apply { mkdirs() }
    private val ioLock = Any()
    private val hasLinesCacheLock = Any()
    private val hasLinesCache = HashMap<String, Pair<Long, Boolean>>()

    fun load(canonicalKey: String): SubtitleRecord? {
        if (canonicalKey.isBlank()) return null
        return synchronized(ioLock) {
            runCatching {
                val file = fileFor(canonicalKey)
                if (!file.isFile) return@runCatching null
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                val record = parseRecord(obj)
                if (record.canonicalKey.isBlank()) record.copy(canonicalKey = canonicalKey) else record
            }.getOrNull()
        }
    }

    fun save(record: SubtitleRecord) {
        synchronized(ioLock) {
            var tmp: File? = null
            synchronized(hasLinesCacheLock) { hasLinesCache.remove(record.canonicalKey) }
            runCatching {
                if (!subtitlesDir.exists()) subtitlesDir.mkdirs()
                val target = fileFor(record.canonicalKey)
                val tmpFile = File(subtitlesDir, target.name + TMP_SUFFIX)
                tmp = tmpFile
                tmpFile.writeText(toJson(record).toString(), Charsets.UTF_8)
                if (target.exists()) target.delete()
                if (!tmpFile.renameTo(target)) {
                    if (target.exists()) target.delete()
                    if (!tmpFile.renameTo(target)) {
                        runCatching { tmpFile.delete() }
                    }
                }
            }.onFailure {
                runCatching { tmp?.delete() }
            }
        }
    }

    fun hasSubtitle(canonicalKey: String): Boolean {
        if (canonicalKey.isBlank()) return false
        return runCatching {
            val file = fileFor(canonicalKey)
            if (!file.isFile || file.length() < 32L) return false
            val lastMod = file.lastModified()
            synchronized(hasLinesCacheLock) {
                hasLinesCache[canonicalKey]?.let { (cachedMod, cachedVal) ->
                    if (cachedMod == lastMod) return cachedVal
                }
            }
            val tailBytes: ByteArray = java.io.RandomAccessFile(file, "r").use { raf ->
                val len = minOf(256L, raf.length()).toInt()
                raf.seek(raf.length() - len)
                val buf = ByteArray(len)
                raf.readFully(buf)
                buf
            }
            val tail = String(tailBytes, Charsets.UTF_8)
            val nonEmpty = tail.contains("\"start\":")
            synchronized(hasLinesCacheLock) {
                if (hasLinesCache.size > 512) hasLinesCache.clear()
                hasLinesCache[canonicalKey] = lastMod to nonEmpty
            }
            nonEmpty
        }.getOrDefault(false)
    }

    fun cachedCanonicalKeys(): Set<String> {
        return runCatching {
            val out = LinkedHashSet<String>()
            val files = subtitlesDir.listFiles() ?: return emptySet()
            for (file in files) {
                if (!file.isFile || !file.name.endsWith(JSON_EXT, ignoreCase = true)) continue
                runCatching {
                    val key = quickCanonicalKey(file)
                        ?: JSONObject(file.readText(Charsets.UTF_8)).textOr("canonicalKey")
                    val trimmed = key.trim()
                    if (trimmed.isNotEmpty()) out.add(trimmed)
                }
            }
            out
        }.getOrDefault(emptySet())
    }

    fun listAllSummaries(): List<SubtitleRecord> {
        return runCatching {
            val files = subtitlesDir.listFiles() ?: return emptyList()
            val out = ArrayList<SubtitleRecord>()
            for (file in files) {
                if (!file.isFile || !file.name.endsWith(JSON_EXT, ignoreCase = true)) continue
                runCatching {
                    val obj = JSONObject(file.readText(Charsets.UTF_8))
                    val record = parseRecord(obj)
                    if (record.canonicalKey.isNotBlank() && record.lines.isNotEmpty()) {
                        out.add(record)
                    }
                }
            }
            out.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    fun markCachedFlags(tracks: List<MediaTrack>): List<MediaTrack> {
        return tracks.map { track ->
            val done = runCatching { hasSubtitle(track.canonicalKey) }.getOrDefault(false)
            track.copy(cachedDone = done)
        }
    }

    fun delete(canonicalKey: String): Boolean {
        if (canonicalKey.isBlank()) return false
        return synchronized(ioLock) {
            synchronized(hasLinesCacheLock) { hasLinesCache.remove(canonicalKey) }
            runCatching {
                val target = fileFor(canonicalKey)
                val tmp = File(subtitlesDir, target.name + TMP_SUFFIX)
                runCatching { if (tmp.exists()) tmp.delete() }
                target.exists() && target.delete()
            }.getOrDefault(false)
        }
    }

    fun exportSubtitleToDownloads(context: Context, content: String, fileName: String): Pair<Boolean, String> {
        return try {
            val safeName = safeExportFileName(fileName)
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                exportViaMediaStore(context, bytes, safeName)
            } else {
                exportLegacy(bytes, safeName)
            }
        } catch (t: Throwable) {
            Pair(false, "导出失败：${describeThrowable(t)}")
        }
    }

    private fun fileFor(canonicalKey: String): File = File(subtitlesDir, fileNameFor(canonicalKey))

    private fun fileNameFor(canonicalKey: String): String {
        val hash = kotlin.math.abs(canonicalKey.hashCode().toLong())
        var base = canonicalKey.replace(INVALID_FILE_CHARS, "_")
        if (base.isEmpty() || base.all { it == '.' }) base = "sub_$hash"
        if (base.length + JSON_EXT.length <= MAX_FILE_NAME_LEN) return base + JSON_EXT
        val suffix = "_$hash$JSON_EXT"
        val headLen = (MAX_FILE_NAME_LEN - suffix.length).coerceAtLeast(0)
        return base.take(headLen) + suffix
    }

    private fun toJson(record: SubtitleRecord): JSONObject {
        val obj = JSONObject()
        obj.put("canonicalKey", record.canonicalKey)
        obj.put("albumId", record.albumId)
        obj.put("albumTitle", record.albumTitle)
        obj.put("trackTitle", record.trackTitle)
        obj.put("durationSec", finiteOrZero(record.durationSec))
        obj.put("updatedAt", record.updatedAt)
        obj.put("polished", record.polished)
        val arr = JSONArray()
        for (line in record.lines) {
            val o = JSONObject()
            o.put("id", line.id)
            o.put("start", finiteOrZero(line.start))
            o.put("end", finiteOrZero(line.end))
            o.put("jaAsr", line.jaAsr)
            o.put("ja", line.ja)
            o.put("zh", line.zh)
            o.put("nonSpeech", line.nonSpeech)
            arr.put(o)
        }
        obj.put("lines", arr)
        return obj
    }

    private fun parseRecord(obj: JSONObject): SubtitleRecord {
        val lines = ArrayList<SubtitleLine>()
        val arr = obj.optJSONArray("lines")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val start = o.doubleOr("start", 0.0)
                lines.add(
                    SubtitleLine(
                        id = o.intOr("id", i),
                        start = start,
                        end = o.doubleOr("end", start),
                        jaAsr = o.textOr("jaAsr"),
                        ja = o.textOr("ja"),
                        zh = o.textOr("zh"),
                        nonSpeech = o.boolOr("nonSpeech", false),
                    ),
                )
            }
        }
        return SubtitleRecord(
            canonicalKey = obj.textOr("canonicalKey"),
            albumId = obj.textOr("albumId"),
            albumTitle = obj.textOr("albumTitle"),
            trackTitle = obj.textOr("trackTitle"),
            durationSec = obj.doubleOr("durationSec", 0.0),
            lines = lines,
            updatedAt = obj.longOr("updatedAt", 0L),
            polished = obj.boolOr("polished", true),
        )
    }

    private fun JSONObject.textOr(key: String, default: String = ""): String {
        if (!has(key) || isNull(key)) return default
        return runCatching { getString(key) }.getOrElse { default }
    }

    private fun JSONObject.longOr(key: String, default: Long): Long {
        if (!has(key) || isNull(key)) return default
        return runCatching { getLong(key) }.getOrElse { default }
    }

    private fun JSONObject.intOr(key: String, default: Int): Int {
        if (!has(key) || isNull(key)) return default
        return runCatching { getInt(key) }.getOrElse { default }
    }

    private fun JSONObject.doubleOr(key: String, default: Double): Double {
        if (!has(key) || isNull(key)) return default
        val value = runCatching { getDouble(key) }.getOrElse { default }
        return if (value.isFinite()) value else default
    }

    private fun JSONObject.boolOr(key: String, default: Boolean): Boolean {
        if (!has(key) || isNull(key)) return default
        return runCatching { getBoolean(key) }.getOrElse { default }
    }

    private fun finiteOrZero(v: Double): Double = if (v.isFinite()) v else 0.0

    private fun quickCanonicalKey(file: File): String? {
        val head = runCatching {
            file.reader(Charsets.UTF_8).use { reader ->
                val buf = CharArray(QUICK_HEADER_CHARS)
                val n = reader.read(buf)
                if (n <= 0) "" else String(buf, 0, n)
            }
        }.getOrNull() ?: return null
        val raw = KEY_QUICK_REGEX.find(head)?.groupValues?.getOrNull(1) ?: return null
        if (raw.contains('\\')) return null
        return raw
    }

    private fun exportViaMediaStore(context: Context, bytes: ByteArray, fileName: String): Pair<Boolean, String> {
        val resolver = context.contentResolver
        val collection: Uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + EXPORT_SUBDIR
        deleteExistingDownloads(resolver, collection, relativePath, fileName)

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_TEXT_PLAIN)
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
        }
        val uri: Uri = resolver.insert(collection, values)
            ?: return Pair(false, "导出失败：无法在公共下载目录创建文件")

        return try {
            val out = resolver.openOutputStream(uri, "wt")
                ?: throw IOException("无法打开导出文件的输出流")
            out.use { stream ->
                stream.write(bytes)
                stream.flush()
            }
            Pair(true, "已导出到 Download/$EXPORT_SUBDIR/$fileName")
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            Pair(false, "导出失败：${describeThrowable(t)}")
        }
    }

    private fun deleteExistingDownloads(
        resolver: ContentResolver,
        collection: Uri,
        relativePath: String,
        fileName: String,
    ) {
        runCatching {
            val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
            val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
            val args = arrayOf("$relativePath%")
            val ids = ArrayList<Long>()
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Downloads._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                if (idCol < 0 || nameCol < 0) return@use
                while (cursor.moveToNext()) {
                    if (cursor.isNull(idCol)) continue
                    val name = if (cursor.isNull(nameCol)) null else cursor.getString(nameCol)
                    if (name == fileName) ids.add(cursor.getLong(idCol))
                }
            }
            for (id in ids) {
                runCatching { resolver.delete(ContentUris.withAppendedId(collection, id), null, null) }
            }
        }
    }

    private fun exportLegacy(bytes: ByteArray, fileName: String): Pair<Boolean, String> {
        return try {
            @Suppress("DEPRECATION")
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(downloads, EXPORT_SUBDIR)
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
                return Pair(false, "导出失败：无法创建目录 Download/$EXPORT_SUBDIR")
            }
            File(dir, fileName).writeBytes(bytes)
            Pair(true, "已导出到 Download/$EXPORT_SUBDIR/$fileName")
        } catch (t: Throwable) {
            Pair(false, "导出失败：${describeThrowable(t)}")
        }
    }

    private fun safeExportFileName(fileName: String): String {
        var name = fileName.trim().replace(INVALID_EXPORT_CHARS, "_").trim().trim('.')
        if (name.isEmpty() || name == "." || name == "..") name = "subtitles.lrc"
        if (!name.contains('.')) name += ".lrc"
        if (name.length > MAX_EXPORT_FILE_NAME_LEN) {
            val dot = name.lastIndexOf('.')
            name = if (dot in 1 until name.length - 1) {
                val ext = name.substring(dot)
                name.take((MAX_EXPORT_FILE_NAME_LEN - ext.length).coerceAtLeast(1)) + ext
            } else {
                name.take(MAX_EXPORT_FILE_NAME_LEN)
            }
        }
        return name
    }

    private fun describeThrowable(t: Throwable): String =
        t.message?.trim()?.takeIf { it.isNotEmpty() } ?: t.javaClass.simpleName

    companion object {
        private const val SUBTITLES_DIR_NAME = "subtitles"
        private const val JSON_EXT = ".json"
        private const val TMP_SUFFIX = ".tmp"
        private const val MAX_FILE_NAME_LEN = 120
        private const val QUICK_HEADER_CHARS = 2048
        private const val EXPORT_SUBDIR = "YiyinjiSubs"
        private const val MIME_TEXT_PLAIN = "text/plain"
        private const val MAX_EXPORT_FILE_NAME_LEN = 100

        private val INVALID_FILE_CHARS = Regex("[^A-Za-z0-9_.-]")
        private val INVALID_EXPORT_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")
        private val KEY_QUICK_REGEX = Regex("\"canonicalKey\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    }
}
