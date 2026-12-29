package com.yiyinji.player.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("yiyinji_player_prefs", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            proxyUrl = prefs.getString("proxyUrl", d.proxyUrl) ?: d.proxyUrl,
            aiBaseUrl = prefs.getString("aiBaseUrl", d.aiBaseUrl) ?: d.aiBaseUrl,
            aiApiKey = prefs.getString("aiApiKey", d.aiApiKey) ?: d.aiApiKey,
            aiModel = prefs.getString("aiModel", d.aiModel) ?: d.aiModel,
            polishEnabled = prefs.getBoolean("polishEnabled", d.polishEnabled),
            mediaCacheLimitMb = prefs.getInt("mediaCacheLimitMb", d.mediaCacheLimitMb),
            subtitleOffsetSec = prefs.getFloat("subtitleOffsetSec", d.subtitleOffsetSec),
            fontScale = prefs.getFloat("fontScale", d.fontScale),
            swapChannels = prefs.getBoolean("swapChannels", d.swapChannels),
            playbackSpeed = prefs.getFloat("playbackSpeed", d.playbackSpeed).coerceIn(0.5f, 2.0f),
            pauseOnUnplug = prefs.getBoolean("pauseOnUnplug", d.pauseOnUnplug),
            themeMode = prefs.getString("themeMode", d.themeMode) ?: d.themeMode,
            themeSeedColor = prefs.getString("themeSeedColor", d.themeSeedColor) ?: d.themeSeedColor,
            dynamicColor = prefs.getBoolean("dynamicColor", d.dynamicColor),
            gridColumns = prefs.getInt("gridColumns", d.gridColumns).coerceIn(1, 3),
            playerLyricLayout = prefs.getString("playerLyricLayout", d.playerLyricLayout) ?: d.playerLyricLayout,
            playMode = (prefs.getString("playMode", d.playMode) ?: d.playMode).let { v -> if (v in VALID_PLAY_MODES) v else d.playMode },
            defaultDisplayMode = (prefs.getString("defaultDisplayMode", d.defaultDisplayMode) ?: d.defaultDisplayMode).let { v ->
                if (v in VALID_DISPLAY_MODES) v else d.defaultDisplayMode
            },
            aiConcurrency = prefs.getInt("aiConcurrency", d.aiConcurrency).coerceIn(1, 8),
            customTranslatePrompt = prefs.getString("customTranslatePrompt", d.customTranslatePrompt) ?: d.customTranslatePrompt,
            notifyOnTranslateDone = prefs.getBoolean("notifyOnTranslateDone", d.notifyOnTranslateDone),
            autoPlayOnTranslateDone = prefs.getBoolean("autoPlayOnTranslateDone", d.autoPlayOnTranslateDone),
            autoLoadSidecarSubtitle = prefs.getBoolean("autoLoadSidecarSubtitle", d.autoLoadSidecarSubtitle),
            enableMediaStoreScan = prefs.getBoolean("enableMediaStoreScan", d.enableMediaStoreScan),
            hasSeenOnboarding = prefs.getBoolean("hasSeenOnboarding", d.hasSeenOnboarding),
        )
    }

    fun save(s: AppSettings) {
        prefs.edit()
            .putString("proxyUrl", s.proxyUrl)
            .putString("aiBaseUrl", s.aiBaseUrl)
            .putString("aiApiKey", s.aiApiKey)
            .putString("aiModel", s.aiModel)
            .putBoolean("polishEnabled", s.polishEnabled)
            .putInt("mediaCacheLimitMb", s.mediaCacheLimitMb)
            .putFloat("subtitleOffsetSec", s.subtitleOffsetSec)
            .putFloat("fontScale", s.fontScale)
            .putBoolean("swapChannels", s.swapChannels)
            .putFloat("playbackSpeed", s.playbackSpeed.coerceIn(0.5f, 2.0f))
            .putBoolean("pauseOnUnplug", s.pauseOnUnplug)
            .putString("themeMode", s.themeMode)
            .putString("themeSeedColor", s.themeSeedColor)
            .putBoolean("dynamicColor", s.dynamicColor)
            .putInt("gridColumns", s.gridColumns.coerceIn(1, 3))
            .putString("playerLyricLayout", s.playerLyricLayout)
            .putString("playMode", if (s.playMode in VALID_PLAY_MODES) s.playMode else "sequential")
            .putString("defaultDisplayMode", if (s.defaultDisplayMode in VALID_DISPLAY_MODES) s.defaultDisplayMode else "bilingual")
            .putInt("aiConcurrency", s.aiConcurrency.coerceIn(1, 8))
            .putString("customTranslatePrompt", s.customTranslatePrompt)
            .putBoolean("notifyOnTranslateDone", s.notifyOnTranslateDone)
            .putBoolean("autoPlayOnTranslateDone", s.autoPlayOnTranslateDone)
            .putBoolean("autoLoadSidecarSubtitle", s.autoLoadSidecarSubtitle)
            .putBoolean("enableMediaStoreScan", s.enableMediaStoreScan)
            .putBoolean("hasSeenOnboarding", s.hasSeenOnboarding)
            .apply()
    }

    fun loadLocalFolders(): List<LocalFolderConfig> {
        val raw = prefs.getString("local_folders_v1", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val uri = o.optString("treeUri", "").trim()
                    if (uri.isEmpty()) continue
                    add(
                        LocalFolderConfig(
                            treeUri = uri,
                            displayName = o.optString("displayName", "本地文件夹"),
                            addedAt = o.optLong("addedAt", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveLocalFolders(list: List<LocalFolderConfig>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("treeUri", item.treeUri)
                    put("displayName", item.displayName)
                    put("addedAt", item.addedAt)
                },
            )
        }
        prefs.edit().putString("local_folders_v1", arr.toString()).apply()
    }

    fun loadWebDavConfigs(): List<WebDavConfig> {
        val raw = prefs.getString("webdav_configs_v1", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    val baseUrl = o.optString("baseUrl", "").trim()
                    if (id.isEmpty() || baseUrl.isEmpty()) continue
                    add(
                        WebDavConfig(
                            id = id,
                            name = o.optString("name", baseUrl),
                            baseUrl = baseUrl,
                            username = o.optString("username", ""),
                            password = o.optString("password", ""),
                            rootPath = o.optString("rootPath", "/").ifBlank { "/" },
                            enabled = o.optBoolean("enabled", true),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveWebDavConfigs(list: List<WebDavConfig>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("baseUrl", item.baseUrl)
                    put("username", item.username)
                    put("password", item.password)
                    put("rootPath", item.rootPath)
                    put("enabled", item.enabled)
                },
            )
        }
        prefs.edit().putString("webdav_configs_v1", arr.toString()).apply()
    }

    fun saveStringList(key: String, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString("list_$key", arr.toString()).apply()
    }

    fun loadStringList(key: String): List<String> {
        val raw = prefs.getString("list_$key", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadStringSet(key: String): Set<String> = loadStringList(key).toSet()

    fun saveStringSet(key: String, set: Set<String>) = saveStringList(key, set.toList())

    companion object {
        val VALID_PLAY_MODES = setOf("sequential", "repeat_list", "repeat_one", "shuffle")
        val VALID_DISPLAY_MODES = setOf("zh", "bilingual", "ja")
    }
}
