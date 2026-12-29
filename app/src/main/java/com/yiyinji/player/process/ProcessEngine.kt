package com.yiyinji.player.process

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.yiyinji.player.R
import com.yiyinji.player.asr.AsrEngineKind
import com.yiyinji.player.asr.AsrProfiles
import com.yiyinji.player.asr.AsrWindowPlanner
import com.yiyinji.player.asr.AudioDecoder
import com.yiyinji.player.asr.MergedUnit
import com.yiyinji.player.asr.ModelManager
import com.yiyinji.player.asr.RawSeg
import com.yiyinji.player.asr.SentenceMerger
import com.yiyinji.player.asr.SherpaAsrEngine
import com.yiyinji.player.asr.SileroWindowGate
import com.yiyinji.player.data.LruAudioCache
import com.yiyinji.player.data.SubtitleRepository
import com.yiyinji.player.model.AppSettings
import com.yiyinji.player.model.MediaSourceType
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.SubtitleLine
import com.yiyinji.player.model.SubtitleRecord
import com.yiyinji.player.model.TaskInfo
import com.yiyinji.player.model.TaskStatus
import com.yiyinji.player.model.WebDavConfig
import com.yiyinji.player.source.webdav.WebDavClient
import com.yiyinji.player.translate.DeepSeekTranslator
import com.yiyinji.player.translate.TranslateContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * App 进程内常驻顺序流水线引擎（串行本地 ASR 推理 + 并发 AI 两遍精翻）：
 * - 本地文件（SAF / MediaStore）：直接流式解码，零拷贝、零下载；
 * - WebDAV 文件：优先命中 LRU 音频缓存，未命中则流式拉取缓存后解码；
 * - 边识别边并发翻译并渐进落盘热更新，支持后台前台服务保活与 runId 竞态防护。
 */
object ProcessEngine {
    private const val CHANNEL_ID = "yiyinji_subtitle_done"

    data class WorkRequest(
        val track: MediaTrack,
        val albumTitle: String,
        val coverUrl: String = "",
        val autoPlay: Boolean = true,
        val force: Boolean = false,
    )

    private data class RunTicket(
        val taskId: String,
        val runId: String,
        val req: WorkRequest,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val asrMutex = Mutex()
    private val llmFinishMutex = Mutex()
    private val stateLock = Any()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val workRequests = ConcurrentHashMap<String, WorkRequest>()
    private val activeRunIds = ConcurrentHashMap<String, String>()
    private val cancelledRunIds = ConcurrentHashMap.newKeySet<String>()
    private val anchorCache = ConcurrentHashMap<String, String>()
    private val lastFgUpdateMs = AtomicLong(0L)

    private val _tasks = MutableStateFlow<List<TaskInfo>>(emptyList())
    val tasks: StateFlow<List<TaskInfo>> = _tasks.asStateFlow()

    private data class Deps(
        val context: Context,
        val webDavClient: WebDavClient,
        val webDavConfigsProvider: () -> List<WebDavConfig>,
        val settingsProvider: () -> AppSettings,
        val repoProvider: () -> SubtitleRepository,
        val modelManager: ModelManager,
        val lruCache: LruAudioCache,
    )

    @Volatile private var deps: Deps? = null

    /** 任务完成后回调：(track, albumTitle, coverUrl, autoPlay) */
    @Volatile
    var onTaskFinished: ((MediaTrack, String, String, Boolean) -> Unit)? = null

    /** 渐进翻译阶段性落盘回调，供播放器热更新实现边翻边听。 */
    @Volatile
    var onPartialSubtitleSaved: ((MediaTrack, List<SubtitleLine>) -> Unit)? = null

    fun configure(
        context: Context,
        webDavClient: WebDavClient,
        webDavConfigsProvider: () -> List<WebDavConfig>,
        settingsProvider: () -> AppSettings,
        repoProvider: () -> SubtitleRepository,
        modelManager: ModelManager,
        lruCache: LruAudioCache,
    ) {
        deps = Deps(
            context = context.applicationContext,
            webDavClient = webDavClient,
            webDavConfigsProvider = webDavConfigsProvider,
            settingsProvider = settingsProvider,
            repoProvider = repoProvider,
            modelManager = modelManager,
            lruCache = lruCache,
        )
        createNotificationChannel(context)
    }

    fun enqueue(req: WorkRequest): String {
        val ticket = synchronized(stateLock) {
            val current = _tasks.value
            val active = current.firstOrNull {
                it.track.canonicalKey == req.track.canonicalKey &&
                    (it.status == TaskStatus.QUEUED || it.status == TaskStatus.RUNNING)
            }
            if (active != null) return active.id

            val reusable = current.firstOrNull {
                it.track.canonicalKey == req.track.canonicalKey &&
                    (it.status == TaskStatus.DONE || it.status == TaskStatus.ERROR || it.status == TaskStatus.CANCELLED)
            }
            val id = reusable?.id ?: UUID.randomUUID().toString().take(12)
            val now = System.currentTimeMillis()
            val updatedInfo = if (reusable != null) {
                reusable.copy(
                    track = req.track,
                    albumTitle = req.albumTitle.ifBlank { reusable.albumTitle },
                    status = TaskStatus.QUEUED,
                    phaseLabel = "排队等待中",
                    progress = 0f,
                    detail = "",
                    errorMessage = null,
                    updatedAt = now,
                )
            } else {
                TaskInfo(
                    id = id,
                    track = req.track,
                    albumTitle = req.albumTitle,
                    status = TaskStatus.QUEUED,
                    phaseLabel = "排队等待中",
                    progress = 0f,
                    detail = "",
                    errorMessage = null,
                    updatedAt = now,
                )
            }
            _tasks.value = listOf(updatedInfo) + _tasks.value.filterNot { it.id == id }

            val previousRunId = activeRunIds[id]
            if (previousRunId != null) {
                cancelledRunIds.add(previousRunId)
                jobs[id]?.cancel()
            }

            val runId = UUID.randomUUID().toString()
            activeRunIds[id] = runId
            workRequests[id] = req
            RunTicket(id, runId, req)
        }
        launchRun(ticket)
        return ticket.taskId
    }

    fun retry(taskId: String): Boolean {
        val ticket = synchronized(stateLock) {
            val info = _tasks.value.firstOrNull { it.id == taskId } ?: return false
            if (info.status == TaskStatus.QUEUED || info.status == TaskStatus.RUNNING) return false

            val oldRunId = activeRunIds[taskId]
            if (oldRunId != null) cancelledRunIds.add(oldRunId)
            jobs[taskId]?.cancel()

            val oldReq = workRequests[taskId]
            val reqToRun = (oldReq ?: WorkRequest(
                track = info.track,
                albumTitle = info.albumTitle,
                autoPlay = true,
                force = false,
            )).copy(
                track = info.track,
                albumTitle = info.albumTitle.ifBlank { oldReq?.albumTitle.orEmpty() },
                force = false,
            )
            workRequests[taskId] = reqToRun

            val runId = UUID.randomUUID().toString()
            activeRunIds[taskId] = runId

            val updated = info.copy(
                track = reqToRun.track,
                albumTitle = reqToRun.albumTitle,
                status = TaskStatus.QUEUED,
                phaseLabel = "排队重试中",
                progress = 0f,
                detail = "",
                errorMessage = null,
                updatedAt = System.currentTimeMillis(),
            )
            _tasks.value = listOf(updated) + _tasks.value.filterNot { it.id == taskId }
            RunTicket(taskId, runId, reqToRun)
        }
        launchRun(ticket)
        return true
    }

    fun cancel(taskId: String) {
        synchronized(stateLock) {
            val info = _tasks.value.firstOrNull { it.id == taskId } ?: return
            val runId = activeRunIds[taskId]
            val job = jobs[taskId]
            if (runId != null) cancelledRunIds.add(runId)
            if (job != null && job.isActive) job.cancel()
            if (info.status == TaskStatus.QUEUED) {
                _tasks.value = _tasks.value.map {
                    if (it.id == taskId && it.status == TaskStatus.QUEUED) {
                        it.copy(
                            status = TaskStatus.CANCELLED,
                            phaseLabel = "已取消",
                            errorMessage = null,
                            updatedAt = System.currentTimeMillis(),
                        )
                    } else it
                }
            }
        }
        syncForegroundService(force = true)
    }

    fun syncSavedSubtitles(records: List<SubtitleRecord>, hiddenKeys: Set<String>) {
        if (records.isEmpty()) return
        synchronized(stateLock) {
            val current = _tasks.value
            val existingKeys = current.map { it.track.canonicalKey }.toHashSet()
            val added = ArrayList<TaskInfo>()
            for (record in records) {
                val key = record.canonicalKey
                if (key.isBlank() || key in hiddenKeys || !existingKeys.add(key)) continue
                added.add(
                    TaskInfo(
                        id = "saved_$key",
                        track = MediaTrack(
                            canonicalKey = key,
                            sourceType = if (key.startsWith("dav_")) MediaSourceType.WEBDAV else MediaSourceType.LOCAL_SAF,
                            sourceId = "",
                            albumId = record.albumId,
                            albumTitle = record.albumTitle,
                            title = record.trackTitle.ifBlank { key },
                            mediaUri = "",
                            durationSec = record.durationSec,
                            cachedDone = true,
                        ),
                        albumTitle = record.albumTitle,
                        status = TaskStatus.DONE,
                        phaseLabel = "翻译完成",
                        progress = 1f,
                        detail = "已保存 ${record.lines.size} 句字幕",
                        updatedAt = record.updatedAt,
                    ),
                )
            }
            if (added.isEmpty()) return
            val merged = current + added
            val active = merged.filter { it.status == TaskStatus.QUEUED || it.status == TaskStatus.RUNNING }
            val finished = merged
                .filter { it.status != TaskStatus.QUEUED && it.status != TaskStatus.RUNNING }
                .sortedByDescending { it.updatedAt }
            _tasks.value = active + finished
        }
    }

    fun recordExternalCompleted(
        track: MediaTrack,
        albumTitle: String,
        detail: String = "字幕已保存",
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        if (track.canonicalKey.isBlank()) return
        synchronized(stateLock) {
            val current = _tasks.value
            val active = current.firstOrNull {
                it.track.canonicalKey == track.canonicalKey &&
                    (it.status == TaskStatus.QUEUED || it.status == TaskStatus.RUNNING)
            }
            if (active != null) return

            val reusable = current.firstOrNull {
                it.track.canonicalKey == track.canonicalKey &&
                    it.status != TaskStatus.QUEUED && it.status != TaskStatus.RUNNING
            }
            val doneTrack = track.copy(cachedDone = true)
            val card = if (reusable != null) {
                reusable.copy(
                    track = doneTrack,
                    albumTitle = albumTitle.ifBlank { reusable.albumTitle },
                    status = TaskStatus.DONE,
                    phaseLabel = "翻译完成",
                    progress = 1f,
                    detail = detail,
                    errorMessage = null,
                    updatedAt = updatedAt,
                )
            } else {
                TaskInfo(
                    id = "saved_${track.canonicalKey}",
                    track = doneTrack,
                    albumTitle = albumTitle,
                    status = TaskStatus.DONE,
                    phaseLabel = "翻译完成",
                    progress = 1f,
                    detail = detail,
                    errorMessage = null,
                    updatedAt = updatedAt,
                )
            }
            _tasks.value = listOf(card) + current.filterNot { it.id == card.id }
        }
    }

    fun hideAllFinished(): Set<String> {
        return synchronized(stateLock) {
            val finished = _tasks.value.filter { it.status != TaskStatus.QUEUED && it.status != TaskStatus.RUNNING }
            if (finished.isEmpty()) return emptySet()
            val hiddenKeys = finished.mapNotNull { it.track.canonicalKey.takeIf(String::isNotBlank) }.toSet()
            val finishedIds = finished.map { it.id }
            _tasks.value = _tasks.value.filter { it.status == TaskStatus.QUEUED || it.status == TaskStatus.RUNNING }
            for (id in finishedIds) workRequests.remove(id)
            hiddenKeys
        }
    }

    private fun updateTaskIfCurrent(taskId: String, runId: String, transform: (TaskInfo) -> TaskInfo) {
        if (activeRunIds[taskId] != runId) return
        synchronized(stateLock) {
            if (activeRunIds[taskId] != runId) return
            _tasks.value = _tasks.value.map { if (it.id == taskId) transform(it) else it }
        }
        syncForegroundService(force = false)
    }

    private fun syncForegroundService(force: Boolean) {
        val ctx = deps?.context ?: return
        val current = _tasks.value
        val active = current.firstOrNull { it.status == TaskStatus.RUNNING }
            ?: current.firstOrNull { it.status == TaskStatus.QUEUED }
        if (active == null) {
            ProcessForegroundService.stop(ctx)
            return
        }
        val now = System.currentTimeMillis()
        val prev = lastFgUpdateMs.get()
        if (!force && now - prev < 800L) return
        if (force || lastFgUpdateMs.compareAndSet(prev, now)) {
            if (force) lastFgUpdateMs.set(now)
            val pct = (active.progress * 100f).toInt().coerceIn(0, 100)
            val title = "${active.phaseLabel} · ${active.track.title}"
            val detail = active.detail.ifBlank { active.albumTitle }
            ProcessForegroundService.updateProgress(ctx, title, detail, pct)
        }
    }

    private suspend fun requireCurrentRun(taskId: String, runId: String) {
        currentCoroutineContext().ensureActive()
        if (cancelledRunIds.contains(runId)) throw CancellationException("任务已取消")
        if (activeRunIds[taskId] != runId) throw CancellationException("任务已被新的运行取代")
    }

    private fun launchRun(ticket: RunTicket) {
        val job = scope.launch {
            val selfJob = currentCoroutineContext()[Job]
            try {
                currentCoroutineContext().ensureActive()
                runPipeline(ticket.taskId, ticket.runId, ticket.req)
            } catch (_: CancellationException) {
                updateTaskIfCurrent(ticket.taskId, ticket.runId) {
                    it.copy(
                        status = TaskStatus.CANCELLED,
                        phaseLabel = "已取消",
                        errorMessage = null,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            } catch (t: Throwable) {
                updateTaskIfCurrent(ticket.taskId, ticket.runId) {
                    it.copy(
                        status = TaskStatus.ERROR,
                        phaseLabel = "处理失败",
                        errorMessage = t.message ?: t.javaClass.simpleName,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            } finally {
                if (selfJob != null) jobs.remove(ticket.taskId, selfJob)
                cancelledRunIds.remove(ticket.runId)
                activeRunIds.remove(ticket.taskId, ticket.runId)
                syncForegroundService(force = true)
            }
        }
        jobs[ticket.taskId] = job
        job.invokeOnCompletion {
            jobs.remove(ticket.taskId, job)
            cancelledRunIds.remove(ticket.runId)
            activeRunIds.remove(ticket.taskId, ticket.runId)
            syncForegroundService(force = true)
        }
    }

    private suspend fun runPipeline(taskId: String, runId: String, req: WorkRequest) = coroutineScope {
        val d = deps ?: throw IllegalStateException("处理引擎未初始化")
        val track = req.track
        val isRunCancelled = { cancelledRunIds.contains(runId) }

        if (!req.force && d.repoProvider().hasSubtitle(track.canonicalKey)) {
            requireCurrentRun(taskId, runId)
            updateTaskIfCurrent(taskId, runId) {
                it.copy(
                    status = TaskStatus.DONE,
                    phaseLabel = "字幕已缓存",
                    progress = 1f,
                    detail = "直接复用已有精翻字幕",
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            if (activeRunIds[taskId] == runId && !cancelledRunIds.contains(runId)) {
                val shouldAutoPlay = req.autoPlay && d.settingsProvider().autoPlayOnTranslateDone
                onTaskFinished?.invoke(track, req.albumTitle, req.coverUrl, shouldAutoPlay)
            }
            return@coroutineScope
        }

        if (d.settingsProvider().aiApiKey.trim().isEmpty()) {
            throw IllegalStateException("未填写 AI 翻译 API Key，请到「设置 → AI 翻译接口」填写后重试")
        }

        val activeProfile = d.modelManager.activeProfile
        if (!d.modelManager.isModelReadyOnDisk()) {
            throw IllegalStateException("${activeProfile.shortName} 模型尚未下载，请到「设置 → 本地识别模型」下载或导入")
        }

        fun buildTranslateContext(): TranslateContext = TranslateContext(
            workTitle = req.albumTitle,
            trackTitle = track.title,
        )

        val unitsLock = Any()
        val committedUnits = ArrayList<MergedUnit>()
        val syncedTranslatedCount = AtomicInteger(0)
        val pcmSecForRecord = AtomicReference(maxOf(track.durationSec, 60.0))
        val pipelineStartMs = System.currentTimeMillis()
        var streamingSession: DeepSeekTranslator.StreamingSession? = null

        try {
            val translator = DeepSeekTranslator(settingsProvider = d.settingsProvider)
            val cachedAnchor = anchorCache[track.albumId].orEmpty()
            val asrFinished = AtomicBoolean(false)

            val session = translator.openStreamingSession(
                context = buildTranslateContext(),
                enablePolish = d.settingsProvider().polishEnabled,
                initialAnchor = cachedAnchor,
                isCancelled = isRunCancelled,
                onBatchTranslated = { partialMap ->
                    if (activeRunIds[taskId] != runId || isRunCancelled()) return@openStreamingSession
                    val snapshotUnits = synchronized(unitsLock) { ArrayList(committedUnits) }
                    if (snapshotUnits.isEmpty()) return@openStreamingSession
                    val translatedNow = snapshotUnits.count { u ->
                        !u.nonSpeech && partialMap[u.unitId]?.first?.isNotBlank() == true
                    }
                    syncedTranslatedCount.set(translatedNow)
                    val partialLines = buildSubtitleLines(snapshotUnits, partialMap)
                    val partialRecord = SubtitleRecord(
                        canonicalKey = track.canonicalKey,
                        albumId = track.albumId,
                        albumTitle = req.albumTitle,
                        trackTitle = track.title,
                        durationSec = pcmSecForRecord.get(),
                        lines = partialLines,
                        updatedAt = System.currentTimeMillis(),
                        polished = false,
                    )
                    runCatching {
                        withContext(Dispatchers.IO) { d.repoProvider().save(partialRecord) }
                        onPartialSubtitleSaved?.invoke(track, partialLines)
                    }
                },
                onProgress = { done, total, stageLabel ->
                    if (!asrFinished.get()) return@openStreamingSession
                    val frac = done.toFloat() / total.coerceAtLeast(1).toFloat()
                    val prog = if (stageLabel.startsWith("第二")) (0.82f + 0.15f * frac) else (0.66f + 0.16f * frac)
                    updateTaskIfCurrent(taskId, runId) { t ->
                        t.copy(
                            status = TaskStatus.RUNNING,
                            phaseLabel = stageLabel,
                            progress = prog.coerceIn(0.66f, 0.98f),
                            detail = "$done / $total",
                            updatedAt = System.currentTimeMillis(),
                        )
                    }
                },
                concurrency = d.settingsProvider().aiConcurrency.coerceIn(1, 8),
            )
            streamingSession = session

            val decodedDurationSec: Double = asrMutex.withLock {
                requireCurrentRun(taskId, runId)
                updateTaskIfCurrent(taskId, runId) {
                    it.copy(
                        status = TaskStatus.RUNNING,
                        phaseLabel = "准备音轨",
                        progress = 0.02f,
                        detail = "初始化本地识别流水线…",
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                syncForegroundService(force = true)

                val warmJob = async { d.modelManager.warmup() }
                try {
                    val audioSource: String = prepareAudioSource(d, taskId, runId, track, isRunCancelled)

                    updateTaskIfCurrent(taskId, runId) {
                        it.copy(
                            status = TaskStatus.RUNNING,
                            phaseLabel = "本地语音识别",
                            detail = "${activeProfile.shortName} 准备加载中…",
                            progress = 0.30f,
                            updatedAt = System.currentTimeMillis(),
                        )
                    }
                    val warmed = warmJob.await()
                    if (!warmed || !SherpaAsrEngine.isModelLoaded) {
                        throw IllegalStateException("${activeProfile.shortName} 载入内存失败，请检查模型文件是否完整")
                    }

                    val estimatedDurationSec = AudioDecoder.getDurationSec(d.context, audioSource).let {
                        if (it > 1.0) it else maxOf(track.durationSec, 60.0)
                    }
                    pcmSecForRecord.set(estimatedDurationSec)

                    val modelDirNow = d.modelManager.modelDir
                    val numThreads = AsrProfiles.numThreads(d.context)
                    val pendingRaw = ArrayList<RawSeg>()
                    var nextUnitId = 0
                    var totalRawCount = 0
                    var totalWindows = 0
                    var skippedWindows = 0
                    var lastProgressUpdateMs = 0L
                    val asrStartMs = System.currentTimeMillis()

                    suspend fun flushPendingRaw(forceAll: Boolean) {
                        if (pendingRaw.isEmpty()) return
                        val toMerge: List<RawSeg> = if (forceAll) {
                            ArrayList(pendingRaw).also { pendingRaw.clear() }
                        } else {
                            if (pendingRaw.size < 4) return
                            val cutCount = pendingRaw.size - 1
                            ArrayList(pendingRaw.subList(0, cutCount)).also {
                                pendingRaw.subList(0, cutCount).clear()
                            }
                        }
                        if (toMerge.isEmpty()) return
                        val merged = SentenceMerger.mergeIntoSentences(toMerge, maxChars = 60, maxGapSeconds = 1.6)
                        if (merged.isEmpty()) return
                        val remapped = merged.map { u -> u.copy(unitId = nextUnitId++) }
                        synchronized(unitsLock) { committedUnits.addAll(remapped) }
                        session.submitUnits(remapped, buildTranslateContext())
                    }

                    updateTaskIfCurrent(taskId, runId) {
                        it.copy(
                            status = TaskStatus.RUNNING,
                            phaseLabel = "本地语音识别",
                            detail = "${activeProfile.shortName} 识别中（${numThreads} 线程）…",
                            progress = 0.30f,
                            updatedAt = System.currentTimeMillis(),
                        )
                    }

                    val windowStreamer = AsrWindowPlanner.Streamer(
                        targetSec = activeProfile.windowTargetSec,
                        searchRadiusSec = activeProfile.windowSearchRadiusSec,
                    ) { w ->
                        if (isRunCancelled()) throw CancellationException("任务已取消")
                        totalWindows++
                        if (activeProfile.kind == AsrEngineKind.WHISPER) {
                            val gate = SileroWindowGate.checkWindow(d.context, w.pcm)
                            if (!gate.hasSpeech) {
                                skippedWindows++
                                return@Streamer
                            }
                        }
                        val segs = SherpaAsrEngine.transcribeChunk(
                            samples16k = w.pcm,
                            chunkStartSec = w.startSec,
                            modelDir = modelDirNow,
                            numThreads = numThreads,
                            kind = activeProfile.kind,
                            isCancelled = isRunCancelled,
                            onProgress = { _, _ -> },
                            tailPaddings = activeProfile.tailPaddings,
                            featureDim = activeProfile.featureDim,
                        )
                        for (seg in segs) {
                            pendingRaw.add(
                                RawSeg(
                                    start = seg.start,
                                    end = maxOf(seg.end, seg.start + 0.05),
                                    ja = seg.ja,
                                    nonSpeech = seg.nonSpeech,
                                ),
                            )
                            totalRawCount++
                        }
                        flushPendingRaw(forceAll = false)
                    }

                    val pcmChannel = Channel<Pair<FloatArray, Double>>(capacity = 2)
                    val decodedDurDeferred = async(Dispatchers.IO) {
                        try {
                            val dur = AudioDecoder.decodeTo16kMonoChunks(
                                context = d.context,
                                source = audioSource,
                                chunkDurationSec = 10.0,
                                isCancelled = isRunCancelled,
                                onChunk = { chunkPcm, chunkStartSec ->
                                    if (chunkPcm.isNotEmpty()) pcmChannel.send(chunkPcm to chunkStartSec)
                                },
                            )
                            pcmChannel.close()
                            dur
                        } catch (t: Throwable) {
                            pcmChannel.close(t)
                            throw t
                        }
                    }

                    try {
                        for ((chunkPcm, chunkStartSec) in pcmChannel) {
                            windowStreamer.append(chunkPcm, chunkStartSec)
                            val processedSec = chunkStartSec + chunkPcm.size / 16000.0
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastProgressUpdateMs >= 900L) {
                                lastProgressUpdateMs = nowMs
                                val frac = (processedSec / estimatedDurationSec).coerceIn(0.0, 1.0)
                                val curSecInt = processedSec.toInt()
                                val synced = syncedTranslatedCount.get()
                                val syncHint = if (synced > 0) " · 已同步译 $synced 句" else ""
                                updateTaskIfCurrent(taskId, runId) { t ->
                                    t.copy(
                                        status = TaskStatus.RUNNING,
                                        phaseLabel = "本地语音识别",
                                        progress = (0.30f + 0.34f * frac).toFloat().coerceIn(0.30f, 0.64f),
                                        detail = "${activeProfile.shortName} ${curSecInt / 60}分${curSecInt % 60}秒 / ${(estimatedDurationSec / 60).toInt()}分${(estimatedDurationSec.toInt() % 60)}秒$syncHint",
                                        updatedAt = nowMs,
                                    )
                                }
                            }
                        }
                        windowStreamer.finish()
                    } catch (t: Throwable) {
                        decodedDurDeferred.cancel()
                        throw t
                    }

                    val decodedDur = decodedDurDeferred.await()
                    flushPendingRaw(forceAll = true)

                    val asrMs = System.currentTimeMillis() - asrStartMs
                    val asrRtf = asrMs / 1000.0 / maxOf(1.0, decodedDur)
                    Log.i(
                        "YiyinjiPerf",
                        "ASR_DONE task=$taskId profile=${activeProfile.id} audioSec=${"%.1f".format(decodedDur)} " +
                            "asrMs=$asrMs rtf=${"%.4f".format(asrRtf)} windows=$totalWindows skippedWindows=$skippedWindows rawSegs=$totalRawCount",
                    )

                    if (totalRawCount == 0 || synchronized(unitsLock) { committedUnits.isEmpty() }) {
                        throw IllegalStateException("整条音轨未识别到有效人声片段（可能是纯环境音轨）")
                    }
                    if (decodedDur > 0.5) pcmSecForRecord.set(decodedDur)
                    decodedDur
                } finally {
                    if (!warmJob.isCompleted) warmJob.cancel()
                }
            }

            asrFinished.set(true)
            val finalUnits = synchronized(unitsLock) { ArrayList(committedUnits) }
            val nonSpeechTotal = finalUnits.count { !it.nonSpeech }.coerceAtLeast(1)

            val llmFinishStartMs = System.currentTimeMillis()
            val streamingResult = llmFinishMutex.withLock {
                requireCurrentRun(taskId, runId)
                updateTaskIfCurrent(taskId, runId) {
                    it.copy(
                        status = TaskStatus.RUNNING,
                        phaseLabel = "精翻收尾",
                        progress = 0.66f,
                        detail = "等待并行翻译收尾（共 $nonSpeechTotal 句对白）…",
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                session.finishAndPolish(updatedContext = buildTranslateContext())
            }

            if (streamingResult.anchor.isNotBlank() && track.albumId.isNotBlank()) {
                anchorCache[track.albumId] = streamingResult.anchor
            }
            val llmFinishMs = System.currentTimeMillis() - llmFinishStartMs
            val totalPipelineMs = System.currentTimeMillis() - pipelineStartMs
            Log.i(
                "YiyinjiPerf",
                "LLM_DONE task=$taskId units=${finalUnits.size} llmTailMs=$llmFinishMs totalPipelineMs=$totalPipelineMs audioSec=${"%.1f".format(decodedDurationSec)}",
            )

            val lines = buildSubtitleLines(finalUnits, streamingResult.translations)
            val record = SubtitleRecord(
                canonicalKey = track.canonicalKey,
                albumId = track.albumId,
                albumTitle = req.albumTitle,
                trackTitle = track.title,
                durationSec = pcmSecForRecord.get(),
                lines = lines,
                updatedAt = System.currentTimeMillis(),
                polished = d.settingsProvider().polishEnabled,
            )
            withContext(Dispatchers.IO) { d.repoProvider().save(record) }

            requireCurrentRun(taskId, runId)
            updateTaskIfCurrent(taskId, runId) {
                it.copy(
                    status = TaskStatus.DONE,
                    phaseLabel = "翻译完成",
                    progress = 1f,
                    detail = "已生成 ${lines.size} 句精翻字幕（共 $nonSpeechTotal 句对白）",
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            if (activeRunIds[taskId] == runId && !cancelledRunIds.contains(runId)) {
                val latestSettings = d.settingsProvider()
                if (latestSettings.notifyOnTranslateDone) {
                    notifyReady(d.context, req.albumTitle, track.title)
                }
                val shouldAutoPlay = req.autoPlay && latestSettings.autoPlayOnTranslateDone
                onTaskFinished?.invoke(track, req.albumTitle, req.coverUrl, shouldAutoPlay)
            }
        } finally {
            streamingSession?.close()
        }
    }

    private suspend fun prepareAudioSource(
        d: Deps,
        taskId: String,
        runId: String,
        track: MediaTrack,
        isRunCancelled: () -> Boolean,
    ): String {
        if (track.sourceType != MediaSourceType.WEBDAV) {
            if (track.mediaUri.isBlank()) throw IllegalStateException("本地音频路径不可用，请重新扫描目录")
            updateTaskIfCurrent(taskId, runId) {
                it.copy(
                    status = TaskStatus.RUNNING,
                    phaseLabel = "读取本地音频",
                    progress = 0.25f,
                    detail = "直接流式读取本地文件…",
                    updatedAt = System.currentTimeMillis(),
                )
            }
            return track.mediaUri
        }

        val cached = d.lruCache.findExisting(track.canonicalKey, track.ext)
        if (cached != null) {
            updateTaskIfCurrent(taskId, runId) {
                it.copy(
                    status = TaskStatus.RUNNING,
                    phaseLabel = "复用缓存音频",
                    progress = 0.25f,
                    detail = "已命中本地缓存",
                    updatedAt = System.currentTimeMillis(),
                )
            }
            return cached.absolutePath
        }

        val cfg = d.webDavConfigsProvider().firstOrNull { it.id == track.sourceId }
            ?: throw IllegalStateException("找不到对应的 WebDAV 源配置，请检查「设置 → WebDAV 远程源」")

        val target: File = d.lruCache.fileForKey(track.canonicalKey, track.ext)
        updateTaskIfCurrent(taskId, runId) {
            it.copy(
                status = TaskStatus.RUNNING,
                phaseLabel = "拉取远程音频",
                progress = 0.04f,
                detail = "从 WebDAV 缓存音轨中…",
                updatedAt = System.currentTimeMillis(),
            )
        }
        d.webDavClient.downloadToFile(
            config = cfg,
            fileUrl = track.mediaUri,
            destFile = target,
            onProgress = { p ->
                updateTaskIfCurrent(taskId, runId) { t ->
                    t.copy(
                        status = TaskStatus.RUNNING,
                        phaseLabel = "拉取远程音频",
                        progress = (0.04f + p * 0.24f).coerceIn(0.04f, 0.28f),
                        detail = "${(p * 100).toInt()}%",
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            },
            isCancelled = isRunCancelled,
        )
        d.lruCache.trimToLimit(d.settingsProvider().mediaCacheLimitMb)
        return target.absolutePath
    }

    private fun buildSubtitleLines(
        units: List<MergedUnit>,
        translated: Map<Int, Pair<String, String>>,
    ): List<SubtitleLine> = units.mapIndexed { idx, u ->
        val pair = translated[u.unitId]
        val jaFixed = pair?.second?.takeIf { it.isNotBlank() } ?: u.ja
        val zh = if (u.nonSpeech) u.nonSpeechLabel.ifBlank { "（音效・停顿）" } else pair?.first.orEmpty()
        SubtitleLine(
            id = idx,
            start = u.start,
            end = u.end,
            jaAsr = u.ja,
            ja = jaFixed,
            zh = zh,
            nonSpeech = u.nonSpeech,
        )
    }

    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val ch = NotificationChannel(CHANNEL_ID, "字幕处理完成提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "音轨识别翻译完成可收听时发送通知"
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun notifyReady(context: Context, albumTitle: String, trackTitle: String) {
        try {
            createNotificationChannel(context)
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_player_on_launch", true)
            } ?: return
            val pi = PendingIntent.getActivity(
                context,
                (System.currentTimeMillis() % 100000).toInt(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("字幕已就绪，可以听了")
                .setContentText("$albumTitle · $trackTitle")
                .setStyle(NotificationCompat.BigTextStyle().bigText("$trackTitle\n精翻字幕已保存，点击立即收听。"))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.notify((System.currentTimeMillis() % 1000000).toInt(), builder.build())
        } catch (_: Throwable) {
        }
    }
}
