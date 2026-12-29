# 译音姬（Yiyinji Player）项目简报

## 1. 项目速览
- **项目**：译音姬纯净版（Android 本地音频 + 标准 WebDAV + 离线日语 ASR + AI 双语字幕播放器）
- **当前版本**：`v1.0.0`（`versionCode = 1`）| 主分支：`main`
- **包名与技术栈**：`com.yiyinji.player` | Kotlin + Jetpack Compose (Material 3) + Media3 + Coil + OkHttp + Sherpa-ONNX | `minSdk=26`、`targetSdk=34`、`compileSdk=36` | `arm64-v8a`

## 2. 模块地图
根目录：`app/src/main/java/com/yiyinji/player/`
- `MainActivity.kt` / `AppViewModel.kt`：4 Tab 叠层导航与全局状态管理
- `model/`：`Models.kt`、`SettingsStore.kt`
- `source/local/`：`LocalLibraryRepository.kt`（SAF 文件夹扫描 + MediaStore 系统音频库扫描 + 封面/外挂字幕自动关联）
- `source/webdav/`：`WebDavClient.kt`、`WebDavAuthRegistry.kt`（标准 RFC 4918 WebDAV 客户端与认证注册表）
- `asr/`：Sherpa-ONNX 离线语音识别、切窗、Silero VAD 门控、解码与模型管理
- `translate/`：`DeepSeekTranslator.kt`（OpenAI 兼容并发精翻）、`SubtitleExporter.kt`
- `process/`：`ProcessEngine.kt`（本地直解 + WebDAV 缓存双源流水线）、`ProcessForegroundService.kt`
- `playback/`：`PlaybackManager.kt`、`PlaybackService.kt`（Media3 连播队列 + WebDAV 认证流式播放）
- `data/`：`SubtitleRepository.kt`、`LruAudioCache.kt`、`LocalFavoriteStore.kt`、`LrcParser.kt`、`VttSrtParser.kt`
- `stats/`：`ListenStatsStore.kt`、`ListenStatsMath.kt`
- `ui/`：`LibraryScreens.kt`、`FavoritesScreen.kt`、`TranslationHubScreen.kt`、`PlayerScreen.kt`、`SettingsHubScreens.kt`、`HeatmapStatsScreen.kt`、`Theme.kt`、`M3Motion.kt`

## 3. 构建命令
```powershell
$env:JAVA_HOME = "<JDK_17_PATH>"
$env:ANDROID_HOME = "<ANDROID_SDK_PATH>"
gradle :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --console=plain
```

## 4. 最近变更日志
- **2026-12-29** | `main` (v1.0.0) | 初始化纯净版新仓，完成本地 SAF/MediaStore + 标准 WebDAV 媒体库、脱敏版离线 ASR/AI 翻译流水线、M3 界面与独立红队安全合规整改 | 编译、全量单测与红队复检通过
