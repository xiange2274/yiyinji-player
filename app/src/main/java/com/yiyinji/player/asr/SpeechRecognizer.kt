package com.yiyinji.player.asr

import java.io.File

/** 对外统一的识别输出段（秒级时间戳） */
data class AsrSegment(
    val start: Double,
    val end: Double,
    val ja: String,
    val nonSpeech: Boolean = false,
)

/**
 * 语音识别引擎接口（与具体 ONNX / sherpa 实现解耦）。
 */
interface SpeechRecognizer {
    val isModelLoaded: Boolean

    /** 把模型载入内存常驻；已加载时立即返回 true。 */
    suspend fun warmup(modelDir: File, numThreads: Int = 3, onStatus: (String) -> Unit = {}): Boolean

    /** 释放常驻模型内存。 */
    fun releaseModel()

    /**
     * 识别 16kHz 单声道 PCM 样本，返回按时间排序的识别段。
     * onProgress(progress01, stageDetail) 回调进度。
     */
    suspend fun transcribe(
        samples16k: FloatArray,
        modelDir: File,
        numThreads: Int = 3,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): List<AsrSegment>
}
