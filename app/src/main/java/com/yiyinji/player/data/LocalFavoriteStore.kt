package com.yiyinji.player.data

import android.content.Context
import android.util.Log
import com.yiyinji.player.model.MediaAlbum
import com.yiyinji.player.model.MediaSourceType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File

/**
 * 本地收藏专辑的 JSON 编解码器（纯 Kotlin，可独立单测）。
 */
object FavoriteJsonCodec {

    fun encode(list: List<MediaAlbum>): String {
        val arr = JSONArray()
        for (album in list) {
            val obj = JSONObject()
            obj.put("albumId", album.albumId)
            obj.put("sourceType", album.sourceType.name)
            obj.put("sourceId", album.sourceId)
            obj.put("title", album.title)
            obj.put("subtitle", album.subtitle)
            obj.put("pathOrUri", album.pathOrUri)
            obj.put("coverUri", album.coverUri)
            obj.put("coverAuthConfigId", album.coverAuthConfigId)
            obj.put("trackCount", album.trackCount)
            obj.put("hasSubtitle", album.hasSubtitle)
            obj.put("addedAt", album.addedAt)
            obj.put("isFavorite", album.isFavorite)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decode(text: String): List<MediaAlbum> {
        val cleaned = text.trim().removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return emptyList()
        val arr: JSONArray = try {
            val tokener = JSONTokener(cleaned)
            val parsed = JSONArray(tokener)
            if (tokener.nextClean() != '\u0000') return emptyList()
            parsed
        } catch (_: Throwable) {
            return emptyList()
        }
        val unique = LinkedHashMap<String, MediaAlbum>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val albumId = obj.textOr("albumId").trim()
            val title = obj.textOr("title").trim()
            if (albumId.isEmpty() || title.isEmpty()) continue
            if (unique.containsKey(albumId)) continue
            val sourceType = runCatching {
                MediaSourceType.valueOf(obj.textOr("sourceType", MediaSourceType.LOCAL_SAF.name))
            }.getOrDefault(MediaSourceType.LOCAL_SAF)
            unique[albumId] = MediaAlbum(
                albumId = albumId,
                sourceType = sourceType,
                sourceId = obj.textOr("sourceId"),
                title = title,
                subtitle = obj.textOr("subtitle"),
                pathOrUri = obj.textOr("pathOrUri"),
                coverUri = obj.textOr("coverUri"),
                coverAuthConfigId = obj.textOr("coverAuthConfigId"),
                trackCount = obj.intOr("trackCount", 0),
                hasSubtitle = obj.boolOr("hasSubtitle", false),
                addedAt = obj.longOr("addedAt", 0L),
                isFavorite = true,
            )
        }
        return unique.values.toList()
    }

    private fun JSONObject.textOr(key: String, default: String = ""): String {
        if (!has(key) || isNull(key)) return default
        return when (val v = opt(key)) {
            null, JSONObject.NULL -> default
            is String -> v
            else -> v.toString()
        }
    }

    private fun JSONObject.longOr(key: String, default: Long): Long {
        if (!has(key) || isNull(key)) return default
        return when (val v = opt(key)) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull() ?: default
            else -> default
        }
    }

    private fun JSONObject.intOr(key: String, default: Int): Int {
        if (!has(key) || isNull(key)) return default
        return when (val v = opt(key)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: default
            else -> default
        }
    }

    private fun JSONObject.boolOr(key: String, default: Boolean): Boolean {
        if (!has(key) || isNull(key)) return default
        return when (val v = opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.trim().equals("true", ignoreCase = true) || v.trim() == "1"
            else -> default
        }
    }
}

/**
 * 本地收藏存储（支持本地目录专辑与 WebDAV 目录专辑）。
 */
class LocalFavoriteStore(context: Context) {
    private val appContext: Context = context.applicationContext ?: context
    private val favoritesFile = File(appContext.filesDir, FILE_NAME)

    private val _items = MutableStateFlow(loadFromDisk())
    val items: StateFlow<List<MediaAlbum>> = _items.asStateFlow()

    @Synchronized
    fun isFavorite(albumId: String): Boolean = _items.value.any { it.albumId == albumId }

    @Synchronized
    fun toggle(album: MediaAlbum): Boolean {
        if (album.albumId.isBlank()) return false
        val current = _items.value
        if (current.any { it.albumId == album.albumId }) {
            val next = current.filterNot { it.albumId == album.albumId }
            _items.value = next
            persist(next)
            return false
        }
        val next = listOf(album.copy(isFavorite = true)) + current.filterNot { it.albumId == album.albumId }
        _items.value = next
        persist(next)
        return true
    }

    @Synchronized
    fun remove(albumId: String) {
        val current = _items.value
        val next = current.filterNot { it.albumId == albumId }
        if (next.size == current.size) return
        _items.value = next
        persist(next)
    }

    @Synchronized
    fun refresh() {
        _items.value = loadFromDisk()
    }

    private fun loadFromDisk(): List<MediaAlbum> {
        return try {
            if (!favoritesFile.isFile) emptyList()
            else FavoriteJsonCodec.decode(favoritesFile.readText(Charsets.UTF_8))
        } catch (t: Throwable) {
            Log.w(TAG, "读取本地收藏失败: ${t.javaClass.simpleName}")
            emptyList()
        }
    }

    private fun persist(list: List<MediaAlbum>) {
        var tmp: File? = null
        try {
            val json = FavoriteJsonCodec.encode(list)
            favoritesFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val tmpFile = File(favoritesFile.parentFile, favoritesFile.name + TMP_SUFFIX)
            tmp = tmpFile
            tmpFile.writeText(json, Charsets.UTF_8)
            if (favoritesFile.exists()) favoritesFile.delete()
            if (!tmpFile.renameTo(favoritesFile)) {
                favoritesFile.writeText(json, Charsets.UTF_8)
                runCatching { tmpFile.delete() }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "保存本地收藏失败: ${t.javaClass.simpleName}")
            runCatching { tmp?.delete() }
        }
    }

    companion object {
        private const val TAG = "LocalFav"
        private const val FILE_NAME = "local_favorites.json"
        private const val TMP_SUFFIX = ".tmp"
    }
}
