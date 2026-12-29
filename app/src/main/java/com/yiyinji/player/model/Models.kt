package com.yiyinji.player.model

import androidx.compose.runtime.Immutable

/** 音频来源类型：本地 SAF 授权目录、系统媒体库（MediaStore）或标准 WebDAV 远程存储。 */
enum class MediaSourceType {
    LOCAL_SAF,
    LOCAL_MEDIASTORE,
    WEBDAV,
}

/** 用户通过系统 SAF（OpenDocumentTree）授权的本地根目录配置。 */
@Immutable
data class LocalFolderConfig(
    val treeUri: String,
    val displayName: String,
    val addedAt: Long = 0L,
)

/** 标准 RFC 4918 WebDAV 远程存储配置（仅存本机，支持 Alist / OpenList / NAS / 网盘挂盘等）。 */
@Immutable
data class WebDavConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String = "",
    val password: String = "",
    val rootPath: String = "/",
    val enabled: Boolean = true,
)

/** 媒体合集 / 专辑（对应一个本地文件夹、系统音频目录或 WebDAV 远程目录）。 */
@Immutable
data class MediaAlbum(
    val albumId: String,
    val sourceType: MediaSourceType,
    val sourceId: String,
    val title: String,
    val subtitle: String = "",
    val pathOrUri: String,
    val coverUri: String = "",
    val coverAuthConfigId: String = "",
    val trackCount: Int = 0,
    val hasSubtitle: Boolean = false,
    val addedAt: Long = 0L,
    val isFavorite: Boolean = false,
)

/** 可播放、可识别、可翻译的通用音轨模型。 */
@Immutable
data class MediaTrack(
    val canonicalKey: String,
    val sourceType: MediaSourceType,
    val sourceId: String,
    val albumId: String,
    val albumTitle: String,
    val title: String,
    val folderPath: String = "",
    val mediaUri: String,
    val sizeBytes: Long = 0L,
    val durationSec: Double = 0.0,
    val ext: String = "mp3",
    val sidecarSubUri: String = "",
    val sidecarSubExt: String = "",
    val cachedDone: Boolean = false,
)

/** 专辑详情页目录树节点：文件夹或音轨叶子。 */
@Immutable
data class MediaTreeNode(
    val name: String,
    val isFolder: Boolean,
    val path: String = "",
    val children: List<MediaTreeNode> = emptyList(),
    val track: MediaTrack? = null,
    val audioCount: Int = 0,
)

/** 最终字幕行：jaAsr 原始识别、ja 校订后原文、zh 中文译文。 */
@Immutable
data class SubtitleLine(
    val id: Int,
    val start: Double,
    val end: Double,
    val jaAsr: String,
    val ja: String,
    val zh: String,
    val nonSpeech: Boolean = false,
)

/** 一整条音轨的字幕缓存记录。 */
data class SubtitleRecord(
    val canonicalKey: String,
    val albumId: String = "",
    val albumTitle: String = "",
    val trackTitle: String = "",
    val durationSec: Double = 0.0,
    val lines: List<SubtitleLine> = emptyList(),
    val updatedAt: Long = 0L,
    val polished: Boolean = true,
)

enum class TaskStatus { QUEUED, RUNNING, DONE, ERROR, CANCELLED }

/** 队列任务状态（翻译中心 UI 与处理引擎共用）。 */
data class TaskInfo(
    val id: String,
    val track: MediaTrack,
    val albumTitle: String = "",
    val status: TaskStatus = TaskStatus.QUEUED,
    val phaseLabel: String = "等待中",
    val progress: Float = 0f,
    val detail: String = "",
    val errorMessage: String? = null,
    val updatedAt: Long = 0L,
)

@Immutable
data class AppSettings(
    val proxyUrl: String = "",
    val aiBaseUrl: String = "https://api.deepseek.com",
    val aiApiKey: String = "",
    val aiModel: String = "deepseek-chat",
    val polishEnabled: Boolean = true,
    val mediaCacheLimitMb: Int = 1024,
    val subtitleOffsetSec: Float = 0f,
    val fontScale: Float = 1f,
    val swapChannels: Boolean = false,
    val playbackSpeed: Float = 1f,
    val pauseOnUnplug: Boolean = true,
    val themeMode: String = "system",
    val themeSeedColor: String = "#3F6B96",
    val dynamicColor: Boolean = false,
    val gridColumns: Int = 2,
    /** 播放页布局："lyrics_first" 歌词优先；"cover_switch" 封面与歌词切换。 */
    val playerLyricLayout: String = "cover_switch",
    /** 听歌模式："sequential" 顺序播放；"repeat_list" 列表循环；"repeat_one" 单曲循环；"shuffle" 随机播放。 */
    val playMode: String = "sequential",
    /** 默认字幕显示语言："zh" / "bilingual" / "ja"。 */
    val defaultDisplayMode: String = "bilingual",
    /** AI 并发翻译数：1..8。 */
    val aiConcurrency: Int = 4,
    /** 自定义翻译提示词/术语补充。 */
    val customTranslatePrompt: String = "",
    /** 翻译完成发送系统通知。 */
    val notifyOnTranslateDone: Boolean = true,
    /** 翻译完成后自动播放。 */
    val autoPlayOnTranslateDone: Boolean = true,
    /** 播放时自动加载同目录外挂字幕（.lrc / .srt / .vtt）。 */
    val autoLoadSidecarSubtitle: Boolean = true,
    /** 是否启用系统音频库（MediaStore）扫描。 */
    val enableMediaStoreScan: Boolean = false,
    /** 是否已看过首次启动欢迎引导。 */
    val hasSeenOnboarding: Boolean = false,
)

@Immutable
data class PlayerUiState(
    val track: MediaTrack? = null,
    val albumTitle: String = "",
    val coverUrl: String = "",
    val coverAuthConfigId: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val lines: List<SubtitleLine> = emptyList(),
    val displayMode: String = "bilingual",
    val timerMinutesLeft: Int = 0,
    val sleepEndOfTrack: Boolean = false,
    val errorMessage: String? = null,
)

enum class ModelState { NOT_DOWNLOADED, DOWNLOADING, DOWNLOADED, LOADING, LOADED, ERROR }

data class ModelUiState(
    val state: ModelState = ModelState.NOT_DOWNLOADED,
    val detail: String = "识别模型未下载",
    val sizeMb: Long = 0L,
    val progress: Float = 0f,
)
