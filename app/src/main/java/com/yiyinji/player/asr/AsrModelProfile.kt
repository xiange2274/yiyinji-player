package com.yiyinji.player.asr

import android.content.Context
import java.io.File

enum class AsrEngineKind { WHISPER, NEMO_CTC, TRANSDUCER }

/**
 * 本地识别模型档案：描述模型类型、特征维度、切窗参数、存放子目录与开源模型镜像地址。
 */
data class AsrModelProfile(
    val id: String,
    val shortName: String,
    val title: String,
    val summary: String,
    val kind: AsrEngineKind,
    val featureDim: Int,
    val tailPaddings: Int,
    val windowTargetSec: Double,
    val windowSearchRadiusSec: Double,
    val dirName: String,
    /** 一键下载目录根地址（公开开源模型仓库/镜像，支持断点续传与 SHA-256 校验） */
    val presetBaseUrls: List<String>,
    /** 该模型预计文件总大小（MB，用于 UI 展示） */
    val approxDownloadMb: Int,
)

object AsrProfiles {
    const val ID_PARAKEET = "parakeet"
    const val ID_ANIME = "anime"
    const val ID_TURBO = "turbo"

    private const val PREFS_NAME = "yiyinji_asr_prefs"
    private const val KEY_ACTIVE_PROFILE = "active_profile_id"
    private const val KEY_NUM_THREADS = "num_threads"
    private const val KEY_PRESET_URL_OVERRIDES = "preset_url_overrides"

    val PARAKEET = AsrModelProfile(
        id = ID_PARAKEET,
        shortName = "Parakeet 极速日语",
        title = "极速日语 · Parakeet CTC（日常首选）",
        summary = "速度最快（约 20 倍实时，30 分钟音频纯识别约 1.5 分钟）、自带逐字真实时间戳、发热低。绝大多数清晰日语播客、有声书与对话场景准确率高，日常强烈首选。",
        kind = AsrEngineKind.NEMO_CTC,
        featureDim = 80,
        tailPaddings = 0,
        windowTargetSec = 28.0,
        windowSearchRadiusSec = 4.5,
        dirName = "parakeet",
        presetBaseUrls = listOf(
            "https://modelscope.cn/models/admin2558/lingualive-parakeet-ja-06b-int8/resolve/master",
            "https://hf-mirror.com/csukuangfj/sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8/resolve/main",
            "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt_ctc-0.6b-ja-35000-int8/resolve/main",
        ),
        approxDownloadMb = 626,
    )

    val ANIME_WHISPER = AsrModelProfile(
        id = ID_ANIME,
        shortName = "Whisper 轻声专精",
        title = "轻声演技优化 · Anime Whisper",
        summary = "针对低音量耳语、轻气声与角色配音场景优化的开源微调模型（约 3 倍实时），带保守 VAD 静音跳过。若未配置镜像地址，可通过「自定义链接」或「从本地文件夹导入」安装。",
        kind = AsrEngineKind.WHISPER,
        featureDim = 128,
        tailPaddings = 300,
        windowTargetSec = 12.0,
        windowSearchRadiusSec = 4.0,
        dirName = "anime_whisper",
        presetBaseUrls = listOf(
            "https://hf-mirror.com/litagin/anime-whisper/resolve/main",
            "https://huggingface.co/litagin/anime-whisper/resolve/main",
        ),
        approxDownloadMb = 1000,
    )

    val TURBO = AsrModelProfile(
        id = ID_TURBO,
        shortName = "Whisper Turbo",
        title = "经典兼容 · Whisper Turbo",
        summary = "经典多语种开源大体积模型（约 1 GB），兼容性好；日常日语识别推荐优先使用更轻快的 Parakeet。",
        kind = AsrEngineKind.WHISPER,
        featureDim = 128,
        tailPaddings = 300,
        windowTargetSec = 16.0,
        windowSearchRadiusSec = 4.5,
        dirName = "whisper_turbo",
        presetBaseUrls = listOf(
            "https://hf-mirror.com/csukuangfj/sherpa-onnx-whisper-turbo/resolve/main",
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-turbo/resolve/main",
        ),
        approxDownloadMb = 990,
    )

    val ALL: List<AsrModelProfile> = listOf(PARAKEET, ANIME_WHISPER, TURBO)

    fun byId(id: String): AsrModelProfile = ALL.firstOrNull { it.id == id } ?: PARAKEET

    fun dirFor(context: Context, profile: AsrModelProfile): File =
        File(context.applicationContext.filesDir, "models/${profile.dirName}")

    fun activeProfile(context: Context): AsrModelProfile {
        val prefs = prefs(context)
        val saved = prefs.getString(KEY_ACTIVE_PROFILE, null)
        if (saved != null) return byId(saved)
        for (p in listOf(PARAKEET, ANIME_WHISPER, TURBO)) {
            if (ModelFiles.isReady(dirFor(context, p), p.kind)) return p
        }
        return PARAKEET
    }

    fun setActiveProfile(context: Context, id: String) {
        prefs(context).edit().putString(KEY_ACTIVE_PROFILE, byId(id).id).apply()
    }

    fun numThreads(context: Context): Int =
        prefs(context).getInt(KEY_NUM_THREADS, 4).coerceIn(1, 8)

    fun setNumThreads(context: Context, n: Int) {
        prefs(context).edit().putInt(KEY_NUM_THREADS, n.coerceIn(1, 8)).apply()
    }

    fun customPresetUrl(context: Context, profileId: String): String =
        prefs(context).getString("${KEY_PRESET_URL_OVERRIDES}_$profileId", "").orEmpty()

    fun expectedSha256(profileId: String, localFileName: String): String? = when (profileId) {
        ID_PARAKEET -> when (localFileName) {
            "model.int8.onnx" -> "3addd00ef5bd1742078389e540b77394e4a508bdf2f4c9ad1b4a76d93e76598e"
            "tokens.txt" -> "732f64c53909f2620c713f4106b487d92e6f54a6915b3cd3d1dbd32f9f4f392a"
            else -> null
        }
        ID_ANIME -> when (localFileName) {
            "encoder.int8.onnx" -> "99bdd68547399c4301d27e7343b2eb672d6bb53b542c3f056e238f0a550701c5"
            "decoder.int8.onnx" -> "55bed528075fff501464dd689af6b6b7182c127d52a669cc213f13701d348486"
            "tokens.txt" -> "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"
            else -> null
        }
        ID_TURBO -> when (localFileName) {
            "encoder.int8.onnx" -> "b02dcdf54f348741e93fe732b67d933c8dcb6735655f710640143081db38878b"
            "decoder.int8.onnx" -> "20accd02388482eb3a46bd615631adfdc85e1eb2c7db9ea3f02a40ffe6b81547"
            "tokens.txt" -> "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"
            else -> null
        }
        else -> null
    }

    fun requiredDownloadFiles(profile: AsrModelProfile): List<Pair<String, List<String>>> = when (profile.kind) {
        AsrEngineKind.NEMO_CTC -> listOf(
            "tokens.txt" to listOf("tokens.txt"),
            "model.int8.onnx" to listOf("model.int8.onnx", "model.onnx"),
        )
        AsrEngineKind.WHISPER -> listOf(
            "tokens.txt" to listOf("tokens.txt", "turbo-tokens.txt"),
            "encoder.int8.onnx" to listOf("encoder.int8.onnx", "turbo-encoder.int8.onnx", "encoder.onnx"),
            "decoder.int8.onnx" to listOf("decoder.int8.onnx", "turbo-decoder.int8.onnx", "decoder.onnx"),
        )
        AsrEngineKind.TRANSDUCER -> listOf(
            "tokens.txt" to listOf("tokens.txt"),
            "encoder.int8.onnx" to listOf("encoder.int8.onnx", "encoder.onnx"),
            "decoder.int8.onnx" to listOf("decoder.int8.onnx", "decoder.onnx"),
            "joiner.int8.onnx" to listOf("joiner.int8.onnx", "joiner.onnx"),
        )
    }

    fun setCustomPresetUrl(context: Context, profileId: String, url: String) {
        prefs(context).edit().putString("${KEY_PRESET_URL_OVERRIDES}_$profileId", url.trim()).apply()
    }

    fun candidateBaseUrls(context: Context, profile: AsrModelProfile): List<String> {
        val custom = customPresetUrl(context, profile.id)
        return if (custom.isNotBlank()) listOf(custom.trimEnd('/')) + profile.presetBaseUrls else profile.presetBaseUrls
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

object ModelFiles {
    fun findEncoder(dir: File): File? {
        for (name in listOf("encoder.int8.onnx", "encoder.onnx", "turbo-encoder.int8.onnx")) {
            val f = File(dir, name)
            if (f.isFile && f.length() > 1_000_000L) return f
        }
        return (dir.listFiles() ?: emptyArray()).firstOrNull {
            it.isFile && it.extension.equals("onnx", true) && it.name.contains("encoder", true) &&
                !it.name.endsWith(".part", true) && !it.name.endsWith(".copying", true)
        }
    }

    fun findDecoder(dir: File): File? {
        for (name in listOf("decoder.int8.onnx", "decoder.onnx", "turbo-decoder.int8.onnx")) {
            val f = File(dir, name)
            if (f.isFile && f.length() > 100_000L) return f
        }
        return (dir.listFiles() ?: emptyArray()).firstOrNull {
            it.isFile && it.extension.equals("onnx", true) && it.name.contains("decoder", true) &&
                !it.name.endsWith(".part", true) && !it.name.endsWith(".copying", true)
        }
    }

    fun findJoiner(dir: File): File? {
        for (name in listOf("joiner.int8.onnx", "joiner.onnx")) {
            val f = File(dir, name)
            if (f.isFile && f.length() > 50_000L) return f
        }
        return (dir.listFiles() ?: emptyArray()).firstOrNull {
            it.isFile && it.extension.equals("onnx", true) && it.name.contains("joiner", true) &&
                !it.name.endsWith(".part", true)
        }
    }

    fun findTokens(dir: File): File? {
        val f = File(dir, "tokens.txt")
        if (f.isFile && f.length() > 500L) return f
        val f2 = File(dir, "turbo-tokens.txt")
        if (f2.isFile && f2.length() > 500L) return f2
        return (dir.listFiles() ?: emptyArray()).firstOrNull {
            it.isFile && it.name.endsWith("tokens.txt", true) && it.length() > 500L
        }
    }

    fun findCtcModel(dir: File): File? {
        for (name in listOf("model.int8.onnx", "model.onnx")) {
            val f = File(dir, name)
            if (f.isFile && f.length() > 1_000_000L) return f
        }
        return (dir.listFiles() ?: emptyArray()).firstOrNull {
            it.isFile && it.extension.equals("onnx", true) &&
                !it.name.contains("encoder", true) &&
                !it.name.contains("decoder", true) &&
                !it.name.contains("joiner", true) &&
                !it.name.contains("vad", true) &&
                it.length() > 1_000_000L
        }
    }

    fun isReady(dir: File, kind: AsrEngineKind): Boolean {
        val tok = findTokens(dir) != null
        if (!tok) return false
        return when (kind) {
            AsrEngineKind.WHISPER -> findEncoder(dir) != null && findDecoder(dir) != null
            AsrEngineKind.NEMO_CTC -> findCtcModel(dir) != null
            AsrEngineKind.TRANSDUCER -> findEncoder(dir) != null && findDecoder(dir) != null && findJoiner(dir) != null
        }
    }

    fun dirTotalMb(dir: File): Long =
        (dir.listFiles() ?: emptyArray()).filter { it.isFile && !it.name.endsWith(".part") }.sumOf { it.length() } / (1024L * 1024L)

    fun deleteModelFiles(dir: File): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        var totalBytes = 0L
        fun sumBytes(f: File) {
            if (f.isFile) {
                totalBytes += f.length()
            } else if (f.isDirectory) {
                f.listFiles()?.forEach { sumBytes(it) }
            }
        }
        val children = dir.listFiles() ?: emptyArray()
        for (child in children) {
            sumBytes(child)
            runCatching { child.deleteRecursively() }
        }
        return totalBytes / (1024L * 1024L)
    }
}
