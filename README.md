# 译音姬（Yiyinji Player）

译音姬是一款纯净的 Android 音频播放器，面向本地音频库与标准 WebDAV 远程存储，集成离线日语语音识别（Sherpa-ONNX）与用户自配 AI 接口的双语字幕生成能力，采用原生 Jetpack Compose + Material 3 设计。

## 核心特性

- **纯本地与标准协议**：支持通过 Android 系统 SAF 添加任意本地文件夹、一键扫描系统媒体库（MediaStore），以及挂载标准 WebDAV 远程目录（兼容 Alist / OpenList / 群晖 / 坚果云等）。软件本身不内置任何内容源。
- **自动封面与外挂字幕**：自动识别同目录封面图与同名字幕文件（`.lrc` / `.srt` / `.vtt`），支持手动导入与导出。
- **离线日语语音识别**：集成 Sherpa-ONNX 多模型档案（Parakeet / Anime Whisper / Whisper Turbo），结合能量低谷流式切窗与 Silero VAD 门控，全程在手机本地运行，不上传原始音频。
- **自定义 AI 双语字幕**：由用户自行填写 DeepSeek 或任意 OpenAI 兼容 API Key，支持两遍并发精翻、渐进落盘边翻边听、自定义术语补充提示词，以及 LRC / WebVTT / SRT 导出。
- **专业播放体验**：基于 Media3 ExoPlayer 的原生多曲连播、倍速播放、左右声道实时互换、拔耳机自动暂停、定时停播与收听热力图统计。

## 构建说明

- **环境要求**：JDK 17、Android SDK（`compileSdk = 36`，`minSdk = 26`，仅打包 `arm64-v8a`）、Gradle 8.11+。
- **本地开发构建**：
  ```bash
  gradle :app:testDebugUnitTest :app:assembleDebug
  ```
- **Release 签名配置**：在根目录 `local.properties`（已被 `.gitignore` 忽略）中配置：
  ```properties
  RELEASE_STORE_FILE=keystore/yiyinji-release.jks
  RELEASE_STORE_PASSWORD=your_store_password
  RELEASE_KEY_ALIAS=yiyinji
  RELEASE_KEY_PASSWORD=your_key_password
  ```
  然后执行 `gradle :app:assembleRelease`。

## 开源组件致谢

本软件采用 [MIT License](LICENSE) 开源许可。完整第三方组件与协议声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)：

- [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx)（Apache-2.0）
- [Silero VAD](https://github.com/snakers4/silero-vad)（MIT）
- [AndroidX Media3 / WorkManager / Jetpack Compose & Material 3](https://developer.android.com/jetpack)（Apache-2.0）
- [Kotlin Coroutines](https://github.com/Kotlin/kotlinx.coroutines) / [OkHttp](https://square.github.io/okhttp/) / [Coil](https://coil-kt.github.io/coil/)（Apache-2.0）

## 免责声明

本软件仅为本地音频与标准 WebDAV 文件的播放及字幕辅助工具，不提供、不聚合、不索引任何在线内容资源，亦不内置任何大模型 API 密钥。用户通过本软件访问的本地文件、自建存储及第三方接口均由用户自行配置并承担相应责任。
