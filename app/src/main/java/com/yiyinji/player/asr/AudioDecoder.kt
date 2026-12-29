package com.yiyinji.player.asr

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.floor
import kotlin.math.max

/**
 * 基于 Android 原生 MediaExtractor + MediaCodec 的离线音频解码器。
 * 支持本地文件路径（绝对路径或 file://）以及公共目录扫描得到的 content:// Uri，
 * 解码为 Whisper 需要的 16000Hz 单声道 FloatArray PCM（范围 [-1, 1]）。
 *
 * 长音频走 [decodeTo16kMonoChunks]：边解码、边重采样、边按块回调，任何时刻只驻留约一个 30s 块 +
 * 很小的重采样源缓冲，不再把整条音轨的 PCM 全量放进 Java 堆（旧全量路径会为 100+ 分钟音轨同时分配
 * 两个约 394MB 的 FloatArray，直接触发 Android 256MB Java 堆上限 OOM）。
 * [decodeTo16kMono] 保留原签名与全量行为，仅供小文件/测试预览使用。
 */
object AudioDecoder {
    private const val TARGET_SR = 16000

    /** extractor 中第一条 audio 轨道及其容器声明的采样率/声道数。 */
    private data class SelectedAudioTrack(
        val index: Int,
        val mime: String,
        val sampleRate: Int,
        val channelCount: Int,
    )

    private fun selectAudioTrack(extractor: MediaExtractor): SelectedAudioTrack? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("audio/")) {
                val sr = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else {
                    TARGET_SR
                }
                val ch = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    max(1, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                } else {
                    1
                }
                return SelectedAudioTrack(index = i, mime = mime, sampleRate = sr, channelCount = ch)
            }
        }
        return null
    }

    fun getDurationSec(context: Context, source: String): Double {
        val extractor = MediaExtractor()
        return try {
            setSource(context, extractor, source)
            val selected = selectAudioTrack(extractor)
            val fmt = if (selected != null) extractor.getTrackFormat(selected.index) else extractor.getTrackFormat(0)
            if (!fmt.containsKey(MediaFormat.KEY_DURATION)) {
                0.0
            } else {
                val us = fmt.getLong(MediaFormat.KEY_DURATION)
                if (us > 0L) us / 1_000_000.0 else 0.0
            }
        } catch (_: Exception) {
            0.0
        } finally {
            extractor.release()
        }
    }

    /**
     * 解码音频为 16kHz 单声道 FloatArray（全量进内存）。
     * 仅用于小文件/预览；长音频流水线必须使用 [decodeTo16kMonoChunks]，否则长音轨会 OOM。
     * @param maxDurationSec 若 >0 则最多只解码前多少秒（用于测试/预览）；默认 0 表示解码完整音轨
     */
    fun decodeTo16kMono(
        context: Context,
        source: String,
        maxDurationSec: Double = 0.0,
        isCancelled: () -> Boolean = { false },
    ): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            setSource(context, extractor, source)
            val selected = selectAudioTrack(extractor)
                ?: throw IllegalArgumentException("未在文件中找到音频轨：$source")
            extractor.selectTrack(selected.index)
            var inputSr = selected.sampleRate
            var inputChannels = selected.channelCount
            val format = extractor.getTrackFormat(selected.index)

            val mc = MediaCodec.createDecoderByType(selected.mime)
            codec = mc
            mc.configure(format, null, null, 0)
            mc.start()

            val pcmChunks = ArrayList<ShortArray>()
            val floatChunks = ArrayList<FloatArray>()
            var outputEncoding = AudioFormat.ENCODING_PCM_16BIT

            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            val maxBytes = if (maxDurationSec > 0) (maxDurationSec * inputSr * inputChannels * 4L).toInt() else Int.MAX_VALUE
            var receivedBytes = 0L

            while (!outputEos) {
                if (isCancelled()) {
                    throw kotlinx.coroutines.CancellationException("音频解码已取消")
                }
                if (!inputEos) {
                    val inIdx = mc.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = mc.getInputBuffer(inIdx) ?: throw IllegalStateException("输入缓冲区为空")
                        inBuf.clear()
                        val n = extractor.readSampleData(inBuf, 0)
                        if (n < 0) {
                            mc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            val pts = extractor.sampleTime
                            mc.queueInputBuffer(inIdx, 0, n, maxOf(0L, pts), 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = mc.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = mc.outputFormat
                        if (newFmt.containsKey("pcm-encoding")) {
                            outputEncoding = newFmt.getInteger("pcm-encoding")
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            inputChannels = max(1, newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = mc.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val bytes = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            outBuf.get(bytes)
                            val toRead = minOf(bytes.size.toLong(), (maxBytes - receivedBytes).coerceAtLeast(0L)).toInt()
                            if (toRead > 0) {
                                receivedBytes += toRead
                                if (outputEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val fb = java.nio.ByteBuffer.wrap(bytes, 0, toRead).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                                    val arr = FloatArray(fb.remaining())
                                    fb.get(arr)
                                    floatChunks.add(arr)
                                } else {
                                    val sb = java.nio.ByteBuffer.wrap(bytes, 0, toRead).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val arr = ShortArray(sb.remaining())
                                    sb.get(arr)
                                    pcmChunks.add(arr)
                                }
                            }
                        }
                        val isEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        mc.releaseOutputBuffer(outIdx, false)
                        if (isEos) outputEos = true
                    }
                }
                if (maxBytes != Int.MAX_VALUE && receivedBytes >= maxBytes) break
            }

            // 统一转 Float mono，再重采样到 16kHz
            val totalSamples = pcmChunks.sumOf { it.size } + floatChunks.sumOf { it.size }
            val mono = FloatArray(totalSamples)
            var pos = 0
            for (arr in pcmChunks) {
                for (v in arr) mono[pos++] = v / 32768.0f
            }
            for (arr in floatChunks) {
                for (v in arr) mono[pos++] = v.coerceIn(-1f, 1f)
            }
            val monoMixed = downmixToMono(mono, inputChannels)
            return if (inputSr == TARGET_SR) monoMixed else resampleLinear(monoMixed, inputSr, TARGET_SR)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    /**
     * 流式解码整条音轨：按 [chunkDurationSec] 切成连续的 16kHz 单声道 FloatArray 块，逐块回调 [onChunk]，
     * 不在内存中保存整条音频的 PCM。
     *
     * 重采样按「全局 16k 输出样本下标」定位源采样位置（`srcPos = 全局输出下标 * 当前源采样率 / 16000`），
     * 跨块共享同一相位，因此块与块接缝处不会跳变或累计漂移；已消费的源帧会随块输出立即被丢弃。
     * 重采样源缓冲容量仅为 `max(8192, inputSr)` 个 float，远小于整条音轨的 PCM。
     *
     * @param chunkDurationSec 每块目标时长（秒）。默认 30s → 480,000 个样本 → FloatArray 1,920,000 字节。
     * @param isCancelled 轮询取消标志；为 true 或所在协程已取消时抛 CancellationException("音频解码已取消")。
     * @param onChunk 每块回调 (pcm16k, chunkStartSec)：pcm16k 为 16k 单声道 [-1, 1]，chunkStartSec 为块起点（秒）。
     *                回调返回后本方法不再持有该数组；调用方也不应长期保留引用（下一块/下一窗口会继续分配/拷贝）。
     * @return 整条音轨重采样到 16kHz 后的总时长（秒）= 累计输出样本数 / 16000.0。
     */
    suspend fun decodeTo16kMonoChunks(
        context: Context,
        source: String,
        chunkDurationSec: Double = 30.0,
        isCancelled: () -> Boolean = { false },
        onChunk: suspend (pcm16k: FloatArray, chunkStartSec: Double) -> Unit,
    ): Double = withContext(Dispatchers.IO) {
        val chunkOutSamples = (chunkDurationSec * TARGET_SR).toInt().coerceAtLeast(TARGET_SR / 10)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            setSource(context, extractor, source)
            val selected = selectAudioTrack(extractor)
                ?: throw IllegalArgumentException("未在文件中找到音频轨：$source")
            extractor.selectTrack(selected.index)
            val format = extractor.getTrackFormat(selected.index)
            val mc = MediaCodec.createDecoderByType(selected.mime)
            codec = mc
            mc.configure(format, null, null, 0)
            mc.start()

            var inputSr = selected.sampleRate.coerceAtLeast(1)
            var outputEncoding = AudioFormat.ENCODING_PCM_16BIT
            // 永远用「当前输出格式」的声道数做 downmix（不再复用容器轨道声明的 inputChannels，
            // 否则初始 mono 而实际输出 stereo 时会按 mono 读取导致样本错位）。
            var outputChannels = selected.channelCount.coerceAtLeast(1)

            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false

            // ---- 跨块连续重采样状态 ----
            // srcBuf 只保存「尚未被消费」的源采样率单声道帧；srcStart 为 srcBuf[0] 的全局源帧下标。
            // 不变式：srcStart + srcSize == srcTotal（srcTotal = 已接收源帧总数）。
            var srcBuf = FloatArray(maxOf(8_192, inputSr))
            var srcStart = 0L
            var srcSize = 0
            var srcTotal = 0L
            // produced：已生成的 16k 样本总数（含尚未交付的 outBuf）；emitted：已通过 onChunk 交付的样本总数。
            var produced = 0L
            var emitted = 0L
            var outBuf = FloatArray(chunkOutSamples)
            var outFill = 0

            fun ensureSrcCapacity(extra: Int) {
                if (srcSize + extra <= srcBuf.size) return
                var newCap = srcBuf.size
                while (newCap < srcSize + extra) newCap *= 2
                srcBuf = srcBuf.copyOf(newCap)
            }

            // 追加解码出的源采样率 mono 帧（16-bit PCM 路径）。
            fun appendFromShortBuffer(sb: ShortBuffer, channels: Int) {
                val frames = sb.remaining() / channels
                if (frames <= 0) return
                ensureSrcCapacity(frames)
                var write = srcSize
                if (channels == 1) {
                    for (i in 0 until frames) {
                        srcBuf[write++] = sb.get().toFloat() / 32768.0f
                    }
                } else {
                    for (f in 0 until frames) {
                        var sum = 0f
                        for (c in 0 until channels) sum += sb.get().toFloat() / 32768.0f
                        srcBuf[write++] = sum / channels
                    }
                }
                srcSize = write
                srcTotal += frames.toLong()
            }

            // 追加解码出的源采样率 mono 帧（32-bit float PCM 路径）。
            fun appendFromFloatBuffer(fb: FloatBuffer, channels: Int) {
                val frames = fb.remaining() / channels
                if (frames <= 0) return
                ensureSrcCapacity(frames)
                var write = srcSize
                if (channels == 1) {
                    for (i in 0 until frames) {
                        srcBuf[write++] = fb.get().coerceIn(-1f, 1f)
                    }
                } else {
                    for (f in 0 until frames) {
                        var sum = 0f
                        for (c in 0 until channels) sum += fb.get().coerceIn(-1f, 1f)
                        srcBuf[write++] = sum / channels
                    }
                }
                srcSize = write
                srcTotal += frames.toLong()
            }

            // 丢弃全局源帧下标 < keepFromGlobal 的已消费帧，把剩余帧移到缓冲头部。
            fun compactSource(keepFromGlobal: Long) {
                val drop = (keepFromGlobal - srcStart).coerceIn(0L, srcSize.toLong()).toInt()
                if (drop <= 0) return
                val remaining = srcSize - drop
                if (remaining > 0) {
                    System.arraycopy(srcBuf, drop, srcBuf, 0, remaining)
                }
                srcSize = remaining
                srcStart += drop
            }

            // 极罕见：解码中途输出格式改变采样率。把尚未消费的旧采样率源帧按时间轴重采样到新采样率，
            // 并把全局源帧下标重新锚定到新采样率下，保证后续输出位置仍与已产出的时间轴连续。
            fun retimeSourceBuffer(newSr: Int) {
                if (newSr <= 0 || newSr == inputSr) return
                val oldSr = inputSr
                val newRatio = newSr.toDouble() / TARGET_SR.toDouble()
                val newStart = floor(produced.toDouble() * newRatio).toLong()
                if (srcSize <= 0) {
                    srcBuf = FloatArray(0)
                    srcStart = newStart
                    srcTotal = newStart
                    inputSr = newSr
                    return
                }
                val oldEnd = srcStart + srcSize.toLong()
                val newEnd = floor(oldEnd.toDouble() / oldSr.toDouble() * newSr.toDouble()).toLong()
                val newCount = (newEnd - newStart).coerceAtLeast(0L).toInt()
                val oldPerNew = oldSr.toDouble() / newSr.toDouble()
                val rebuilt = FloatArray(newCount)
                for (k in 0 until newCount) {
                    val oldPos = (newStart + k).toDouble() * oldPerNew
                    val base = floor(oldPos).toLong()
                    val o0 = base.coerceIn(srcStart, oldEnd - 1L)
                    val o1 = (o0 + 1L).coerceAtMost(oldEnd - 1L)
                    val frac = (oldPos - base).toFloat().coerceIn(0f, 1f)
                    val a = srcBuf[(o0 - srcStart).toInt()]
                    val b = srcBuf[(o1 - srcStart).toInt()]
                    rebuilt[k] = a * (1f - frac) + b * frac
                }
                srcBuf = rebuilt
                srcStart = newStart
                srcSize = newCount
                srcTotal = newStart + newCount.toLong()
                inputSr = newSr
            }

            // 把当前可确定的 16k 输出样本全部生成；凑满一块立即 onChunk 并丢弃重采样源缓冲的已消费前缀。
            suspend fun drain(atEof: Boolean) {
                val ratio = inputSr.toDouble() / TARGET_SR.toDouble()
                val availEnd = srcStart + srcSize.toLong()
                // 最终输出样本数 = ceil(srcTotal * 16000 / inputSr)；EOF 时最后 1~2 个样本用末帧钳位补齐。
                val totalOut = if (atEof) {
                    if (srcTotal <= 0L) 0L else (srcTotal * TARGET_SR.toLong() + inputSr - 1L) / inputSr.toLong()
                } else {
                    Long.MAX_VALUE
                }
                while (produced < totalOut) {
                    val srcPos = produced.toDouble() * ratio
                    val idx0 = floor(srcPos).toLong()
                    val idx1Raw = idx0 + 1L
                    if (idx1Raw >= availEnd) {
                        if (!atEof) break
                        if (idx0 >= availEnd) break
                    }
                    val i0 = (idx0 - srcStart).toInt()
                    val i1 = (minOf(idx1Raw, availEnd - 1L) - srcStart).toInt()
                    val frac = (srcPos - idx0.toDouble()).toFloat()
                    outBuf[outFill++] = srcBuf[i0] * (1f - frac) + srcBuf[i1] * frac
                    produced++
                    if (outFill == chunkOutSamples) {
                        val full = outBuf
                        onChunk(full, emitted.toDouble() / TARGET_SR.toDouble())
                        emitted += outFill.toLong()
                        outFill = 0
                        outBuf = FloatArray(chunkOutSamples)
                        // 丢弃已消费源帧：只留下一个输出样本还要用到的 1~2 帧 + 之后新解码的数据。
                        compactSource(floor(produced.toDouble() * ratio).toLong())
                    }
                }
                if (atEof) {
                    if (outFill > 0) {
                        // 不足一块的尾巴：非空才发（极短尾巴由上层静音/过短判定自然忽略）。
                        val tail = outBuf.copyOf(outFill)
                        val tailStartSec = emitted.toDouble() / TARGET_SR.toDouble()
                        onChunk(tail, tailStartSec)
                        emitted += outFill.toLong()
                        outFill = 0
                        outBuf = FloatArray(0)
                    }
                    if (produced > 0L) compactSource(floor(produced.toDouble() * ratio).toLong())
                } else if (produced > 0L) {
                    compactSource(floor(produced.toDouble() * ratio).toLong())
                }
            }

            var idleRounds = 0
            while (!outputEos) {
                val ctx = currentCoroutineContext()
                if (!ctx.isActive || isCancelled()) {
                    throw kotlinx.coroutines.CancellationException("音频解码已取消")
                }
                var progressed = false

                if (!inputEos) {
                    val inIdx = mc.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        progressed = true
                        val inBuf = mc.getInputBuffer(inIdx) ?: throw IllegalStateException("输入缓冲区为空")
                        inBuf.clear()
                        val n = extractor.readSampleData(inBuf, 0)
                        if (n < 0) {
                            mc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            val pts = extractor.sampleTime
                            mc.queueInputBuffer(inIdx, 0, n, maxOf(0L, pts), 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = mc.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val newFmt = mc.outputFormat
                        if (newFmt.containsKey("pcm-encoding")) {
                            outputEncoding = newFmt.getInteger("pcm-encoding")
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outputChannels = max(1, newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            val newSr = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (newSr > 0 && newSr != inputSr) {
                                retimeSourceBuffer(newSr)
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        progressed = true
                        val outBuffer = mc.getOutputBuffer(outIdx)
                        if (outBuffer != null && info.size > 0) {
                            outBuffer.position(info.offset)
                            outBuffer.limit(info.offset + info.size)
                            outBuffer.order(ByteOrder.LITTLE_ENDIAN)
                            if (outputEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                appendFromFloatBuffer(outBuffer.asFloatBuffer(), outputChannels)
                            } else {
                                appendFromShortBuffer(outBuffer.asShortBuffer(), outputChannels)
                            }
                        }
                        val isEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        mc.releaseOutputBuffer(outIdx, false)
                        if (isEos) outputEos = true
                        drain(atEof = false)
                    }
                }

                if (progressed) {
                    idleRounds = 0
                } else {
                    idleRounds++
                    if (idleRounds > 2000) {
                        throw IllegalStateException("音频解码长时间无输出，文件可能损坏")
                    }
                }
            }

            drain(atEof = true)
            produced.toDouble() / TARGET_SR.toDouble()
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    private fun setSource(context: Context, extractor: MediaExtractor, source: String) {
        when {
            source.startsWith("content://") -> {
                val afd = context.contentResolver.openAssetFileDescriptor(Uri.parse(source), "r")
                    ?: throw IllegalArgumentException("无法打开内容 Uri：$source")
                afd.use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            }
            source.startsWith("file://") -> extractor.setDataSource(source)
            else -> extractor.setDataSource(File(source).absolutePath)
        }
    }

    private fun downmixToMono(pcm: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return pcm
        val frames = pcm.size / channels
        val out = FloatArray(frames)
        for (f in 0 until frames) {
            var sum = 0f
            val base = f * channels
            for (c in 0 until channels) sum += pcm[base + c]
            out[f] = sum / channels
        }
        return out
    }

    private fun resampleLinear(input: FloatArray, fromSr: Int, toSr: Int): FloatArray {
        if (input.isEmpty() || fromSr <= 0) return FloatArray(0)
        val outLen = ((input.size.toLong() * toSr) / fromSr).toInt()
        if (outLen <= 1) return FloatArray(0)
        val out = FloatArray(outLen)
        val ratio = fromSr.toDouble() / toSr.toDouble()
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, input.size - 1)
            val next = (idx + 1).coerceAtMost(input.size - 1)
            val frac = (pos - idx).toFloat()
            out[i] = input[idx] * (1f - frac) + input[next] * frac
        }
        return out
    }
}
