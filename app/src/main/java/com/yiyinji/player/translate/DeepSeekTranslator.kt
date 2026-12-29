package com.yiyinji.player.translate

import com.yiyinji.player.asr.MergedUnit
import com.yiyinji.player.model.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 翻译上下文：作品/音轨元数据、剧情简介与角色信息，供两遍翻译与称呼锚点使用。
 */
data class TranslateContext(
    val workTitle: String = "",
    val trackTitle: String = "",
    val story: String = "",
    val trackStory: String = "",
    val characters: List<String> = emptyList(),
)

/**
 * DeepSeek 两遍精翻器：
 *
 * - Pass 1 分批精翻（≤16 句且非空白日文 ≤1400 字/批）：允许结合上下文校订 ASR 同音误听，
 *   输出 `ja_fixed` 与自然通顺的 `zh`；带称呼/口吻锚点卡与前文 20 句对照。
 * - Pass 2 整段通读润色（可选）：45 句一窗，附前 6 句已润色参考（参考 id 禁止输出），
 *   带严格安全阀，任何异常/拒答/漏项一律回退第一遍 `zh1`。
 * - 绝不丢句：最终未翻成的单元回退 `Pair("【未译】" + 原ja, 原ja)`；nonSpeech 单元直出不送 API。
 */
class DeepSeekTranslator(
    private val settingsProvider: () -> AppSettings,
    private val client: OkHttpClient = DEFAULT_CLIENT,
) {

    /** HTTP 非 2xx 异常（bodySnippet 已剔除 API Key）。 */
    class HttpStatusException(val code: Int, val bodySnippet: String) :
        IOException("HTTP $code: ${bodySnippet.take(200)}")

    private data class RawItem(
        val id: Int,
        val jaFixed: String?,
        val zh: String?,
    )

    companion object {
        // OkHttp 默认 Dispatcher.maxRequestsPerHost = 5，会把 concurrency=6..8 的同主机实际并发压到 5；
        // 这里放宽到 16（真正的并发上限仍由 translateUnits 的 Semaphore(1..8) 控制）。
        private val DEFAULT_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 64
                    maxRequestsPerHost = 16
                },
            )
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val UNTRANSLATED_PREFIX = "【未译】"
        private val DEFAULT_NON_SPEECH_LABEL = "（音效・停顿）"
        private val BACKOFF_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L)
        private const val CANCEL_POLL_INTERVAL_MS = 25L
        private const val PASS1_MISSING_NOTE =
            "注意：这批句子在前一次回复中被遗漏了，请务必逐条翻译并返回全部给定 id，一个都不许漏！\n\n"
        internal const val PASS2_WINDOW_SIZE = 24
        private const val PASS2_MAX_FULL_ATTEMPTS = 2
        private const val PASS2_RESCUE_GROUP_SIZE = 6

        /**
         * 拒答特征：仅收录完整拒答短语（在前 30 字内匹配，大小写不敏感）。
         * 刻意不收裸的「抱歉」「对不起」「抱歉，」——避免误伤「抱歉，老师…」这类正常台词！
         */
        private val REFUSAL_PATTERNS = listOf(
            "抱歉，我无法", "抱歉,我无法", "抱歉，我不能", "抱歉,我不能", "抱歉，我没法",
            "抱歉，无法翻译", "很抱歉，我无法", "很抱歉，我不能", "对不起，我无法", "对不起，我不能",
            "我不能翻译", "我无法翻译", "无法为您翻译", "不能为您翻译", "不便为您翻译", "不适合翻译",
            "作为ai", "作为人工智能", "作为语言模型", "作为一个ai", "作为一个语言模型",
            "违反内容安全政策", "违反内容政策", "违反使用条款",
            "i cannot translate", "i can't translate", "i cannot provide", "i can't provide",
            "i'm sorry, but i", "i am sorry, but i", "i'm unable to", "i am unable to",
            "as an ai", "as a language model", "i cannot assist", "i can't assist",
        )

        private const val ANCHOR_SYSTEM_PROMPT =
            "你是日语音频字幕的台本统筹。请根据给出的专辑名、音轨名、背景说明与前几句识别文本，" +
                "提炼一段不超过 180 字的【称呼与口吻统一锚点】。重点锁定：1）说话人之间的称呼（例如「先生」在当前语境应统一译为" +
                "老师/医生/前辈等哪一个）；2）主要说话人的自称与译法；" +
                "3）常用口癖、敬语等级与表达风格；4）人物关系与对话场景。" +
                "只输出锚点正文本身（可用简短分号分隔要点），不要解释、不要翻译台词、不要输出 JSON。"

        private const val PASS1_SYSTEM_PROMPT =
            "你是专业的日语音频（播客/有声书/广播剧/日常对话）字幕翻译者。请严格遵守以下规则：\n" +
                "1. 按需校订 ASR 同音误听：原始文本来自离线语音识别，可能存在同音错字（如「機嫌」识别成「期限」）、漏字或断句误差。" +
                "仅当原句日文存在明显误听需要修正时，才在条目中输出 \"ja_fixed\" 字段；若原句已基本准确，直接省略 \"ja_fixed\" 以加快响应，绝不臆造内容。\n" +
                "2. 中文自然流畅、贴合语境：zh 需符合中文自然口语习惯，贴合说话人身份、关系与语气，避免生硬的逐词直译腔。\n" +
                "3. 忠实原意、完整翻译：准确传达原文含义与情绪，不随意省略或额外添加解释说明。\n" +
                "4. 严格 JSON 输出：只输出合法 JSON 对象 {\"items\":[{\"id\":数字,\"zh\":\"中文翻译\"}]}（仅需校订日文时才附带 \"ja_fixed\":\"校订后日文\"），" +
                "items 必须且只能包含本批要求翻译的全部 id，不得漏条、不得多造 id，参考区的内容严禁出现在输出中。"

        private const val PASS2_SYSTEM_PROMPT =
            "你是专业的日译中字幕审校。请将第一遍译稿润色得更自然口语化、前后文连贯、统一人称称呼与口癖、理顺指代关系。\n" +
                "规则：\n" +
                "1. 严禁增删句数，严禁合并或拆分条目；必须为要求润色的每一个 id 返回且只返回一条。\n" +
                "2. 严格忠实原意，保持原有语气与风格，不随意增删语义。\n" +
                "3. 参考区 id 禁止输出：衔接参考区的任何 id 都不得出现在返回 JSON 中。\n" +
                "4. 严格只输出合法 JSON：{\"items\":[{\"id\":数字,\"zh\":\"润色后中文\"}]}，不要输出 ja 字段，不要输出任何额外解释。"
    }

    // 跨批次记住已验证可用的接口地址与 response_format 支持情况，避免每批都重踩 404/400。
    @Volatile
    private var cachedEndpointUrl: String? = null

    @Volatile
    private var responseFormatSupported: Boolean = true

    // 供短超时调用（buildAnchorCard 的 20s callTimeout）复用的派生 client：
    // newBuilder() 共享原 client 的 Dispatcher 与连接池，不会每个请求各开线程池；按超时值缓存避免重复 build。
    private val timeoutClients = ConcurrentHashMap<Long, OkHttpClient>()

    /**
     * 流式翻译结果：包含全部 unitId -> Pair(zh, jaFixed) 及本轮生成/复用的称呼锚点卡。
     */
    data class StreamingResult(
        val translations: Map<Int, Pair<String, String>>,
        val anchor: String,
    )

    /**
     * 边识别边翻译的流式会话：
     * - ASR 每合出一段新句子调用 [submitUnits]，攒满约 16 句或 1200 字即在后台并发发出 Pass 1；
     * - 每批返回即触发 [onBatchTranslated] 供渐进落盘和播放器热更新；
     * - ASR 结束后调用 [finishAndPolish] 冲刷尾批、等待在飞请求、补漏并按需执行 Pass 2 润色。
     */
    inner class StreamingSession internal constructor(
        private var context: TranslateContext,
        private val enablePolish: Boolean,
        initialAnchor: String,
        private val isCancelled: () -> Boolean,
        private val onBatchTranslated: suspend (Map<Int, Pair<String, String>>) -> Unit,
        private val onProgress: (done: Int, total: Int, stageLabel: String) -> Unit,
        concurrency: Int,
        parentJob: Job?,
    ) {
        private val maxConcurrency = concurrency.coerceIn(1, 8)
        private val sessionScope = CoroutineScope(SupervisorJob(parentJob) + Dispatchers.IO)
        private val pass1Semaphore = Semaphore(maxConcurrency)
        private val anchorMutex = Mutex()
        private val submitMutex = Mutex()
        private val progressLock = Any()

        @Volatile
        private var anchor: String = initialAnchor.trim()
        @Volatile
        private var anchorAttempted: Boolean = initialAnchor.isNotBlank()

        private val todoUnits = ArrayList<MergedUnit>()
        private val allUnitById = ConcurrentHashMap<Int, MergedUnit>()
        private val indexByUnitId = ConcurrentHashMap<Int, Int>()
        private val pass1Map = ConcurrentHashMap<Int, Pair<String, String>>()
        private val resultMap = ConcurrentHashMap<Int, Pair<String, String>>()

        private val pendingBatch = ArrayList<MergedUnit>()
        private var pendingChars = 0
        private var nextBatchStartIndex = 0
        private val inFlightJobs = ArrayList<Job>()

        private val pass1Completed = AtomicInteger(0)
        private val pass2Completed = AtomicInteger(0)
        private val lastProgressByStage = HashMap<String, Int>()

        private fun emitProgress(stage: String, done: Int, total: Int) {
            val safeTotal = total.coerceAtLeast(1)
            val clamped = done.coerceIn(0, safeTotal)
            synchronized(progressLock) {
                val previous = lastProgressByStage[stage] ?: -1
                val monotonic = maxOf(previous, clamped).coerceIn(0, safeTotal)
                lastProgressByStage[stage] = monotonic
                onProgress(monotonic, safeTotal, stage)
            }
        }

        private suspend fun ensureAnchorLockedOrCached(sampleUnits: List<MergedUnit>): String {
            if (anchorAttempted) return anchor
            return anchorMutex.withLock {
                if (anchorAttempted) return@withLock anchor
                if (sampleUnits.size < 4) return@withLock anchor
                anchorAttempted = true
                anchor = buildAnchorCard(sampleUnits, context, isCancelled)
                anchor
            }
        }

        private fun absorbPass1(items: List<RawItem>, allowedIds: Set<Int>): Int {
            var added = 0
            for (item in items) {
                if (item.id !in allowedIds) continue
                val orig = allUnitById[item.id] ?: continue
                val zh = item.zh?.trim().orEmpty()
                if (zh.isEmpty() || isRefusalText(zh)) continue

                val jaRaw = orig.ja
                val candidateJa = item.jaFixed?.trim().orEmpty()
                val minLen = maxOf(2.0, jaRaw.length * 0.4).toInt()
                val maxLen = (jaRaw.length * 2.5).toInt() + 15
                val jaAccepted = if (candidateJa.isNotEmpty() && candidateJa.length in minLen..maxLen) {
                    candidateJa
                } else {
                    jaRaw
                }
                if (pass1Map.putIfAbsent(item.id, zh to jaAccepted) == null) {
                    resultMap[item.id] = zh to jaAccepted
                    pass1Completed.incrementAndGet()
                    added++
                }
            }
            return added
        }

        private fun launchPass1BatchLocked(
            batchStartIndex: Int,
            batchItems: List<MergedUnit>,
            refSnapshot: List<MergedUnit>,
            extraNote: String = "",
        ) {
            val job = sessionScope.launch {
                pass1Semaphore.withPermit {
                    try {
                        throwIfCancelled(isCancelled)
                        val curAnchor = ensureAnchorLockedOrCached(refSnapshot + batchItems)
                        val userPrompt = buildPass1UserPromptWithRefs(
                            batch = batchItems,
                            refUnits = refSnapshot,
                            pass1Map = pass1Map,
                            context = context,
                            anchor = curAnchor,
                            extraNote = extraNote,
                        )
                        val content = try {
                            callChat(
                                systemPrompt = effectiveSystemPrompt(PASS1_SYSTEM_PROMPT),
                                userPrompt = userPrompt,
                                temperature = 0.3,
                                backoffDelays = BACKOFF_DELAYS_MS,
                                callTimeoutMs = null,
                                isCancelled = isCancelled,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        var added = 0
                        if (content != null) {
                            val items = parseItems(content)
                            if (items != null) {
                                added = absorbPass1(items, batchItems.map { it.unitId }.toSet())
                            }
                        }
                        if (!isCancelled()) {
                            emitProgress("第一遍精翻", pass1Completed.get(), todoUnits.size)
                            if (added > 0) {
                                onBatchTranslated(HashMap(resultMap))
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // 单批失败交给 finishAndPolish 补漏，不拖垮其他批
                    }
                }
            }
            inFlightJobs.add(job)
        }

        /** 追加新确认的单元；攒够一批立即异步发往 DeepSeek。 */
        suspend fun submitUnits(newUnits: List<MergedUnit>, updatedContext: TranslateContext? = null) {
            throwIfCancelled(isCancelled)
            if (newUnits.isEmpty()) return
            submitMutex.withLock {
                if (updatedContext != null) context = updatedContext
                for (u in newUnits) {
                    if (u.nonSpeech) {
                        val label = u.nonSpeechLabel.ifBlank { DEFAULT_NON_SPEECH_LABEL }
                        resultMap[u.unitId] = label to u.ja
                        continue
                    }
                    val idx = todoUnits.size
                    todoUnits.add(u)
                    allUnitById[u.unitId] = u
                    indexByUnitId[u.unitId] = idx

                    val chars = u.ja.count { !it.isWhitespace() }
                    if (pendingBatch.isNotEmpty() && (pendingBatch.size >= 16 || pendingChars + chars > 1400)) {
                        val toSend = ArrayList(pendingBatch)
                        val startIdx = nextBatchStartIndex
                        val refStart = maxOf(0, startIdx - 20)
                        val refs = todoUnits.subList(refStart, startIdx).toList()
                        nextBatchStartIndex += toSend.size
                        pendingBatch.clear()
                        pendingChars = 0
                        launchPass1BatchLocked(startIdx, toSend, refs)
                    }
                    pendingBatch.add(u)
                    pendingChars += chars
                }
                if (pendingBatch.size >= 16 || pendingChars >= 1200) {
                    val toSend = ArrayList(pendingBatch)
                    val startIdx = nextBatchStartIndex
                    val refStart = maxOf(0, startIdx - 20)
                    val refs = todoUnits.subList(refStart, startIdx).toList()
                    nextBatchStartIndex += toSend.size
                    pendingBatch.clear()
                    pendingChars = 0
                    launchPass1BatchLocked(startIdx, toSend, refs)
                }
            }
        }

        /** 冲刷尾部剩余批次、等待全部 Pass 1、补漏并按需执行 Pass 2 润色。 */
        suspend fun finishAndPolish(updatedContext: TranslateContext? = null): StreamingResult {
            try {
                throwIfCancelled(isCancelled)
                val jobsToWait: List<Job>
                submitMutex.withLock {
                    if (updatedContext != null) context = updatedContext
                    if (pendingBatch.isNotEmpty()) {
                        val toSend = ArrayList(pendingBatch)
                        val startIdx = nextBatchStartIndex
                        val refStart = maxOf(0, startIdx - 20)
                        val refs = todoUnits.subList(refStart, startIdx).toList()
                        nextBatchStartIndex += toSend.size
                        pendingBatch.clear()
                        pendingChars = 0
                        launchPass1BatchLocked(startIdx, toSend, refs)
                    }
                    jobsToWait = ArrayList(inFlightJobs)
                }

                if (todoUnits.isEmpty()) {
                    onProgress(0, 0, "翻译完成")
                    return StreamingResult(LinkedHashMap(resultMap), anchor)
                }

                jobsToWait.joinAll()
                throwIfCancelled(isCancelled)

                // 漏 id 补翻（最多 2 轮，每组 ≤4 句）
                val snapshotTodo = submitMutex.withLock { ArrayList(todoUnits) }
                for (round in 0 until 2) {
                    throwIfCancelled(isCancelled)
                    val missing = snapshotTodo.filter { pass1Map[it.unitId] == null }
                    if (missing.isEmpty()) break
                    val retryJobs = ArrayList<Job>()
                    for (group in missing.chunked(4)) {
                        val startIdx = indexByUnitId[group.first().unitId] ?: 0
                        val refStart = maxOf(0, startIdx - 20)
                        val refs = snapshotTodo.subList(refStart, startIdx.coerceIn(0, snapshotTodo.size)).toList()
                        val job = sessionScope.launch {
                            pass1Semaphore.withPermit {
                                throwIfCancelled(isCancelled)
                                val userPrompt = buildPass1UserPromptWithRefs(
                                    batch = group,
                                    refUnits = refs,
                                    pass1Map = pass1Map,
                                    context = context,
                                    anchor = anchor,
                                    extraNote = PASS1_MISSING_NOTE,
                                )
                                val content = try {
                                    callChat(
                                        systemPrompt = effectiveSystemPrompt(PASS1_SYSTEM_PROMPT),
                                        userPrompt = userPrompt,
                                        temperature = 0.3,
                                        backoffDelays = BACKOFF_DELAYS_MS,
                                        callTimeoutMs = null,
                                        isCancelled = isCancelled,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    null
                                }
                                if (content != null) {
                                    val items = parseItems(content)
                                    if (items != null) {
                                        val added = absorbPass1(items, group.map { it.unitId }.toSet())
                                        if (added > 0 && !isCancelled()) {
                                            emitProgress("第一遍精翻", pass1Completed.get(), snapshotTodo.size)
                                            onBatchTranslated(HashMap(resultMap))
                                        }
                                    }
                                }
                            }
                        }
                        retryJobs.add(job)
                    }
                    retryJobs.joinAll()
                }

                for (u in snapshotTodo) {
                    if (pass1Map[u.unitId] == null) {
                        val fallback = (UNTRANSLATED_PREFIX + u.ja) to u.ja
                        pass1Map[u.unitId] = fallback
                        resultMap[u.unitId] = fallback
                    } else {
                        resultMap[u.unitId] = pass1Map.getValue(u.unitId)
                    }
                }

                // Pass 2 整段润色
                val polishable = snapshotTodo.filter { u ->
                    val zh = pass1Map.getValue(u.unitId).first
                    zh.isNotBlank() && !zh.startsWith(UNTRANSLATED_PREFIX)
                }
                if (enablePolish && polishable.size >= 5) {
                    runPass2Polish(
                        polishable = polishable,
                        pass1Map = pass1Map,
                        context = context,
                        anchor = anchor,
                        maxConcurrency = maxConcurrency,
                        isCancelled = isCancelled,
                        onWindowDone = { addedUnits ->
                            val done = pass2Completed.addAndGet(addedUnits)
                            emitProgress("第二遍润色", done, snapshotTodo.size)
                        },
                        onStart = { emitProgress("第二遍润色", 0, snapshotTodo.size) },
                    ).forEach { (uid, zhFinal) ->
                        val jaFixed = pass1Map.getValue(uid).second
                        resultMap[uid] = zhFinal to jaFixed
                    }
                }

                throwIfCancelled(isCancelled)
                emitProgress("翻译完成", snapshotTodo.size, snapshotTodo.size)
                return StreamingResult(LinkedHashMap(resultMap), anchor)
            } finally {
                sessionScope.cancel()
            }
        }

        fun close() {
            sessionScope.cancel()
        }
    }

    /**
     * 创建一个边识别边翻译的流式会话（校验 API Key 后返回）。
     */
    suspend fun openStreamingSession(
        context: TranslateContext,
        enablePolish: Boolean,
        initialAnchor: String = "",
        isCancelled: () -> Boolean = { false },
        onBatchTranslated: suspend (Map<Int, Pair<String, String>>) -> Unit = {},
        onProgress: (done: Int, total: Int, stageLabel: String) -> Unit = { _, _, _ -> },
        concurrency: Int = settingsProvider().aiConcurrency.coerceIn(1, 8),
    ): StreamingSession {
        val initialKey = settingsProvider().aiApiKey.trim()
        if (initialKey.isEmpty()) {
            throw IllegalStateException("未填写 AI 翻译 API Key，请到「设置 → AI 翻译接口」填写后重试")
        }
        throwIfCancelled(isCancelled)
        val parentJob = currentCoroutineContext()[Job]
        return StreamingSession(
            context = context,
            enablePolish = enablePolish,
            initialAnchor = initialAnchor,
            isCancelled = isCancelled,
            onBatchTranslated = onBatchTranslated,
            onProgress = onProgress,
            concurrency = concurrency,
            parentJob = parentJob,
        )
    }

    /**
     * 执行两遍翻译，返回 `Map<unitId, Pair(zh中文, ja校订后日文)>`。
     *
     * @param concurrency 并发上限（clamp 到 1..8）。默认读取设置项 `aiConcurrency`。
     */
    suspend fun translateUnits(
        units: List<MergedUnit>,
        context: TranslateContext,
        enablePolish: Boolean,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int, stageLabel: String) -> Unit = { _, _, _ -> },
        concurrency: Int = settingsProvider().aiConcurrency.coerceIn(1, 8),
    ): Map<Int, Pair<String, String>> {
        val maxConcurrency = concurrency.coerceIn(1, 8)
        val pass1SystemPrompt = effectiveSystemPrompt(PASS1_SYSTEM_PROMPT)
        val pass2SystemPrompt = effectiveSystemPrompt(PASS2_SYSTEM_PROMPT)
        val result = LinkedHashMap<Int, Pair<String, String>>()
        val todoUnits = units.filter { !it.nonSpeech }.sortedBy { it.start }

        // nonSpeech 单元不送 API、不计入待翻 total。
        for (u in units) {
            if (u.nonSpeech) {
                val label = u.nonSpeechLabel.ifBlank { DEFAULT_NON_SPEECH_LABEL }
                result[u.unitId] = label to u.ja
            }
        }

        val totalTodo = todoUnits.size
        if (todoUnits.isEmpty()) {
            onProgress(0, 0, "翻译完成")
            return result
        }

        val initialKey = settingsProvider().aiApiKey.trim()
        if (initialKey.isEmpty()) {
            throw IllegalStateException("未填写 AI 翻译 API Key，请到「设置 → AI 翻译接口」填写后重试")
        }

        throwIfCancelled(isCancelled)

        // ---------- 线程安全进度：同阶段只增不减，done 永远 clamp 在 0..total ----------
        // 每个阶段用一个 AtomicInteger 记录“已完成句数”；并发完成顺序错乱也不会倒退。
        val progressLock = Any()
        val lastProgressByStage = HashMap<String, Int>()
        val pass1Completed = AtomicInteger(0)
        val pass2Completed = AtomicInteger(0)

        fun emitProgress(stage: String, done: Int) {
            val clamped = done.coerceIn(0, totalTodo)
            synchronized(progressLock) {
                val previous = lastProgressByStage[stage] ?: -1
                val monotonic = maxOf(previous, clamped).coerceIn(0, totalTodo)
                lastProgressByStage[stage] = monotonic
                onProgress(monotonic, totalTodo, stage)
            }
        }

        fun emitPass1Progress() = emitProgress("第一遍精翻", pass1Completed.get())
        fun emitPass2Progress() = emitProgress("第二遍润色", pass2Completed.get())

        // ---------- 口吻/称呼锚点卡（≥4 条待翻才生成，失败静默返回 ""） ----------
        val anchor = if (totalTodo >= 4) {
            buildAnchorCard(todoUnits, context, isCancelled)
        } else {
            ""
        }
        throwIfCancelled(isCancelled)

        // ---------- Pass 1：分批精翻（并发 + Semaphore 限流） ----------
        emitPass1Progress()

        // 记录每批在 todoUnits 中的起始下标，方便取「本批首句之前最近 20 个单元」。
        data class IndexedBatch(val startIndex: Int, val items: List<MergedUnit>)

        val batches = ArrayList<IndexedBatch>()
        run {
            var cur = ArrayList<MergedUnit>()
            var curChars = 0
            var offset = 0
            for (u in todoUnits) {
                val chars = u.ja.count { !it.isWhitespace() }
                if (cur.isNotEmpty() && (cur.size >= 16 || curChars + chars > 1400)) {
                    batches.add(IndexedBatch(offset, cur))
                    offset += cur.size
                    cur = ArrayList()
                    curChars = 0
                }
                cur.add(u)
                curChars += chars
            }
            if (cur.isNotEmpty()) batches.add(IndexedBatch(offset, cur))
        }

        // unitId -> Pair(zh1, ja校订后)；并发写入必须使用线程安全 Map。
        val pass1Map = ConcurrentHashMap<Int, Pair<String, String>>()
        val allUnitById = todoUnits.associateBy { it.unitId }
        val indexByUnitId = HashMap<Int, Int>(todoUnits.size * 2 + 1).also { map ->
            todoUnits.forEachIndexed { index, unit -> map[unit.unitId] = index }
        }
        // 主批次与漏 id 补翻共用同一把并发闸门。
        val pass1Semaphore = Semaphore(maxConcurrency)

        fun absorbPass1Items(items: List<RawItem>, allowedIds: Set<Int>) {
            for (item in items) {
                if (item.id !in allowedIds) continue
                val orig = allUnitById[item.id] ?: continue
                val zh = item.zh?.trim().orEmpty()
                if (zh.isEmpty() || isRefusalText(zh)) continue

                val jaRaw = orig.ja
                val candidateJa = item.jaFixed?.trim().orEmpty()
                val minLen = maxOf(2.0, jaRaw.length * 0.4).toInt()
                val maxLen = (jaRaw.length * 2.5).toInt() + 15
                val jaAccepted = if (candidateJa.isNotEmpty() && candidateJa.length in minLen..maxLen) {
                    candidateJa
                } else {
                    jaRaw
                }
                // 同一 id 只采纳一次（并发/补漏重试下保持幂等）；确实新增才累加已完成句数。
                if (pass1Map.putIfAbsent(item.id, zh to jaAccepted) == null) {
                    pass1Completed.incrementAndGet()
                }
            }
        }

        // 单批任务：非取消异常在内部吃掉（不拖垮其他批）；CancellationException 原样抛出。
        suspend fun runPass1Task(batch: IndexedBatch, extraNote: String) {
            try {
                throwIfCancelled(isCancelled)
                val userPrompt = buildPass1UserPrompt(
                    batch = batch.items,
                    batchStartIndex = batch.startIndex,
                    allTodo = todoUnits,
                    pass1Map = pass1Map,
                    context = context,
                    anchor = anchor,
                    extraNote = extraNote,
                )
                val content = try {
                    callChat(
                        systemPrompt = pass1SystemPrompt,
                        userPrompt = userPrompt,
                        temperature = 0.3,
                        backoffDelays = BACKOFF_DELAYS_MS,
                        callTimeoutMs = null,
                        isCancelled = isCancelled,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (content != null) {
                    val items = parseItems(content)
                    if (items != null) {
                        absorbPass1Items(items, batch.items.map { it.unitId }.toSet())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 单批失败不拖垮全局：缺失 id 交给后续补漏轮 / 兜底。
            }
            // 取消时不刷 UI 进度；正常返回或单批失败都按原子计数上报（只增不减）。
            if (!isCancelled()) emitPass1Progress()
        }

        // 主批次：async(Dispatchers.IO) + Semaphore(concurrency) 限流，awaitAll 汇总。
        // concurrency=1 走显式顺序路径：严格按 batch 顺序串行（与旧实现行为一致，前文参考总能取到已翻结果）。
        if (maxConcurrency == 1) {
            for (batch in batches) {
                throwIfCancelled(isCancelled)
                runPass1Task(batch, extraNote = "")
            }
        } else {
            coroutineScope {
                batches.map { batch ->
                    async(Dispatchers.IO) {
                        pass1Semaphore.withPermit {
                            runPass1Task(batch, extraNote = "")
                        }
                    }
                }.awaitAll()
            }
        }
        throwIfCancelled(isCancelled)

        // 批内漏掉的 id 收集起来，单独组 ≤4 条小批并发补翻，最多 2 轮。
        for (round in 0 until 2) {
            throwIfCancelled(isCancelled)
            val missing = todoUnits.filter { pass1Map[it.unitId] == null }
            if (missing.isEmpty()) break
            val retryBatches = missing.chunked(4).map { group ->
                IndexedBatch(
                    startIndex = indexByUnitId[group.first().unitId] ?: 0,
                    items = group,
                )
            }
            if (maxConcurrency == 1) {
                for (batch in retryBatches) {
                    throwIfCancelled(isCancelled)
                    runPass1Task(batch, extraNote = PASS1_MISSING_NOTE)
                }
            } else {
                coroutineScope {
                    retryBatches.map { batch ->
                        async(Dispatchers.IO) {
                            pass1Semaphore.withPermit {
                                runPass1Task(batch, extraNote = PASS1_MISSING_NOTE)
                            }
                        }
                    }.awaitAll()
                }
            }
        }

        // 最终仍未成功的单元填兜底 `【未译】`，绝不丢句。
        for (u in todoUnits) {
            if (pass1Map[u.unitId] == null) {
                pass1Map[u.unitId] = (UNTRANSLATED_PREFIX + u.ja) to u.ja
            }
            result[u.unitId] = pass1Map.getValue(u.unitId)
        }

        // ---------- Pass 2：整段通读润色（可选，且非【未译】对白 ≥5 条） ----------
        val polishable = todoUnits.filter { u ->
            val zh = pass1Map.getValue(u.unitId).first
            zh.isNotBlank() && !zh.startsWith(UNTRANSLATED_PREFIX)
        }

        if (enablePolish && polishable.size >= 5) {
            val polished = runPass2Polish(
                polishable = polishable,
                pass1Map = pass1Map,
                context = context,
                anchor = anchor,
                maxConcurrency = maxConcurrency,
                isCancelled = isCancelled,
                onStart = { emitPass2Progress() },
                onWindowDone = { count ->
                    pass2Completed.addAndGet(count)
                    emitPass2Progress()
                },
            )
            for (u in polishable) {
                val zhFinal = polished[u.unitId] ?: pass1Map.getValue(u.unitId).first
                val jaFixed = pass1Map.getValue(u.unitId).second
                result[u.unitId] = zhFinal to jaFixed
            }
        }

        // 收尾前最后确认一次取消标志：即便取消恰好在最后一个窗口返回后才被置位，也按取消语义抛出。
        throwIfCancelled(isCancelled)
        emitProgress("翻译完成", totalTodo)
        return result
    }

    /**
     * Pass 2 整段通读润色公共实现（供 translateUnits 与 StreamingSession 共享）：
     * - 按 [PASS2_WINDOW_SIZE]（24 句）切窗，并发上限 min(maxConcurrency, 6)；
     * - 每窗最多 2 次整窗尝试，仅部分成功才触发 ≤6 句小批救援，全拒答严格封顶 2W 次请求并回退 zh1。
     */
    private suspend fun runPass2Polish(
        polishable: List<MergedUnit>,
        pass1Map: Map<Int, Pair<String, String>>,
        context: TranslateContext,
        anchor: String,
        maxConcurrency: Int,
        isCancelled: () -> Boolean,
        onStart: () -> Unit,
        onWindowDone: (Int) -> Unit,
    ): Map<Int, String> {
        throwIfCancelled(isCancelled)
        val polishedZh = ConcurrentHashMap<Int, String>()
        val polishSemaphore = Semaphore(minOf(maxConcurrency, 6))

        data class PolishWindow(
            val mainUnits: List<MergedUnit>,
            val mainIds: Set<Int>,
            val refUnits: List<MergedUnit>,
            val adopted: ConcurrentHashMap<Int, String>,
        )

        val polishWindows = ArrayList<PolishWindow>()
        var windowStart = 0
        while (windowStart < polishable.size) {
            val windowEnd = minOf(windowStart + PASS2_WINDOW_SIZE, polishable.size)
            val mainUnits = polishable.subList(windowStart, windowEnd).toList()
            val refStart = maxOf(0, windowStart - 6)
            polishWindows.add(
                PolishWindow(
                    mainUnits = mainUnits,
                    mainIds = mainUnits.map { it.unitId }.toSet(),
                    refUnits = polishable.subList(refStart, windowStart).toList(),
                    adopted = ConcurrentHashMap(),
                )
            )
            windowStart = windowEnd
        }

        suspend fun requestPass2Items(
            mainBatch: List<MergedUnit>,
            refUnits: List<MergedUnit>,
        ): List<RawItem>? {
            throwIfCancelled(isCancelled)
            val userPrompt = buildPass2UserPrompt(
                mainBatch = mainBatch,
                refUnits = refUnits,
                polishedZh = polishedZh,
                pass1Map = pass1Map,
                context = context,
                anchor = anchor,
            )
            val content = try {
                callChat(
                    systemPrompt = effectiveSystemPrompt(PASS2_SYSTEM_PROMPT),
                    userPrompt = userPrompt,
                    temperature = 0.3,
                    backoffDelays = listOf(2_000L, 5_000L),
                    callTimeoutMs = null,
                    isCancelled = isCancelled,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (content == null) return null
            return try {
                parseItems(content)
            } catch (_: Exception) {
                null
            }
        }

        fun absorbPass2Items(
            items: List<RawItem>,
            allowedIds: Set<Int>,
            adopted: ConcurrentHashMap<Int, String>,
        ): Int {
            var newAccepted = 0
            for (item in items) {
                val id = item.id
                if (id !in allowedIds) continue
                if (adopted.containsKey(id)) continue
                val zh = item.zh?.trim().orEmpty()
                if (zh.length >= 2 && !isRefusalText(zh)) {
                    if (adopted.putIfAbsent(id, zh) == null) newAccepted++
                }
            }
            return newAccepted
        }

        onStart()

        suspend fun processPolishWindow(window: PolishWindow) {
            polishSemaphore.withPermit {
                for (attempt in 0 until PASS2_MAX_FULL_ATTEMPTS) {
                    throwIfCancelled(isCancelled)
                    val remaining = window.mainUnits.filter { !window.adopted.containsKey(it.unitId) }
                    if (remaining.isEmpty()) break
                    val items = requestPass2Items(remaining, window.refUnits)
                    if (items != null) {
                        absorbPass2Items(items, window.mainIds, window.adopted)
                    }
                }
            }

            val stillMissing = window.mainUnits.filter { !window.adopted.containsKey(it.unitId) }
            if (stillMissing.isNotEmpty() && window.adopted.isNotEmpty()) {
                coroutineScope {
                    stillMissing.chunked(PASS2_RESCUE_GROUP_SIZE).map { group ->
                        async(Dispatchers.IO) {
                            polishSemaphore.withPermit {
                                throwIfCancelled(isCancelled)
                                val allowedIds = group.map { it.unitId }.toSet()
                                val items = requestPass2Items(group, window.refUnits)
                                if (items != null) {
                                    absorbPass2Items(items, allowedIds, window.adopted)
                                }
                            }
                        }
                    }.awaitAll()
                }
            }

            for (u in window.mainUnits) {
                val zh1 = pass1Map.getValue(u.unitId).first
                polishedZh[u.unitId] = window.adopted[u.unitId] ?: zh1
            }
            onWindowDone(window.mainUnits.size)
        }

        if (maxConcurrency == 1) {
            for (window in polishWindows) {
                throwIfCancelled(isCancelled)
                processPolishWindow(window)
            }
        } else {
            coroutineScope {
                polishWindows.map { window ->
                    async(Dispatchers.IO) { processPolishWindow(window) }
                }.awaitAll()
            }
        }

        return polishedZh
    }

    /**
     * 旧 5 参签名重载：保证既有调用（尤其是 `translateUnits(...) { done, total, stage -> }` 的
     * 尾随 lambda 写法，Kotlin 要求 lambda 绑定在最后一个形参上）无需修改即可编译；
     * 并发数读取设置项 `aiConcurrency`（1..8）。
     */
    suspend fun translateUnits(
        units: List<MergedUnit>,
        context: TranslateContext,
        enablePolish: Boolean,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int, stageLabel: String) -> Unit = { _, _, _ -> },
    ): Map<Int, Pair<String, String>> =
        translateUnits(
            units,
            context,
            enablePolish,
            isCancelled,
            onProgress,
            concurrency = settingsProvider().aiConcurrency.coerceIn(1, 8),
        )

    private fun effectiveSystemPrompt(base: String): String {
        val customPrompt = settingsProvider().customTranslatePrompt.trim()
        return if (customPrompt.isNotEmpty()) {
            "$base\n\n【用户自定义翻译要求与术语表（务必遵守）】\n$customPrompt"
        } else {
            base
        }
    }

    // ==================== 锚点卡 ====================

    private suspend fun buildAnchorCard(
        todoUnits: List<MergedUnit>,
        context: TranslateContext,
        isCancelled: () -> Boolean,
    ): String {
        return try {
            throwIfCancelled(isCancelled)
            val storySlice = (context.story.ifBlank { context.trackStory }).take(600)
            val charsText = context.characters.joinToString("、")
            val sampleJa = todoUnits.take(15).joinToString("\n") { "- " + it.ja.take(80) }

            val userPrompt = buildString {
                appendLine("【作品名】${context.workTitle}")
                appendLine("【音轨名】${context.trackTitle}")
                appendLine("【角色/声优】$charsText")
                appendLine("【作品简介（前600字）】")
                appendLine(storySlice)
                appendLine("【前15句识别台词（含ASR误差）】")
                append(sampleJa)
            }

            val raw = callChat(
                systemPrompt = ANCHOR_SYSTEM_PROMPT,
                userPrompt = userPrompt,
                temperature = 0.2,
                backoffDelays = emptyList(), // 轻量调用只尝试一次，不重试拖延
                callTimeoutMs = 20_000L, // 超时 20s
                isCancelled = isCancelled,
            )
            // 去掉可能的围栏/标题前缀，压到 ≤180 字
            val cleaned = raw
                .replace("【称呼与口吻统一锚点】", "")
                .replace("【称呼与口吻锚点】", "")
                .replace("```", "")
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim()
            cleaned.take(180)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
    }

    // ==================== Prompt 组装 ====================

    private fun buildPass1UserPrompt(
        batch: List<MergedUnit>,
        batchStartIndex: Int,
        allTodo: List<MergedUnit>,
        pass1Map: Map<Int, Pair<String, String>>,
        context: TranslateContext,
        anchor: String,
        extraNote: String,
    ): String {
        val refEnd = batchStartIndex.coerceIn(0, allTodo.size)
        val refStart = maxOf(0, refEnd - 20)
        val refUnits = if (refEnd > refStart) allTodo.subList(refStart, refEnd) else emptyList()
        return buildPass1UserPromptWithRefs(
            batch = batch,
            refUnits = refUnits,
            pass1Map = pass1Map,
            context = context,
            anchor = anchor,
            extraNote = extraNote,
        )
    }

    private fun buildPass1UserPromptWithRefs(
        batch: List<MergedUnit>,
        refUnits: List<MergedUnit>,
        pass1Map: Map<Int, Pair<String, String>>,
        context: TranslateContext,
        anchor: String,
        extraNote: String,
    ): String {
        val sb = StringBuilder()
        if (extraNote.isNotEmpty()) sb.append(extraNote)

        sb.appendLine("【作品与音轨信息】")
        sb.appendLine("作品名：${context.workTitle}")
        sb.appendLine("音轨名：${context.trackTitle}")
        sb.appendLine("声优/角色：${context.characters.joinToString("、")}")
        val summary = context.story.ifBlank { context.trackStory }.take(500)
        if (summary.isNotBlank()) sb.appendLine("作品简介：$summary")
        sb.appendLine()

        if (anchor.isNotBlank()) {
            sb.appendLine("【称呼与口吻锚点】")
            sb.appendLine(anchor)
            sb.appendLine()
        }

        // 本批首句之前最近 20 个单元（不带 id，防止模型误把参考 id 当成输出 id）。
        // 并发下前一批可能尚未写回 pass1Map：此时仍用该参考句原始 ja 占位、前文ZH 置空字符串，
        // 保证每一批都能拿到完整的 20 句上下文（而不是像旧串行版那样把未完成句直接跳过）。
        val refItems = ArrayList<JSONObject>()
        for (u in refUnits) {
            val pair = pass1Map[u.unitId]
            refItems.add(
                JSONObject()
                    .put("前文JA", pair?.second ?: u.ja)
                    .put("前文ZH", pair?.first ?: "")
            )
        }
        sb.appendLine("【前文对照参考（仅供理解上下文，禁止翻译输出这部分）】")
        if (refItems.isEmpty()) {
            sb.appendLine("（本批是开头部分，暂无前文参考）")
        } else {
            sb.appendLine(JSONArray(refItems).toString())
        }
        sb.appendLine()

        val batchJson = JSONArray()
        for (u in batch) {
            batchJson.put(
                JSONObject()
                    .put("id", u.unitId)
                    .put("start", roundTime(u.start))
                    .put("end", roundTime(u.end))
                    .put("ja", u.ja)
            )
        }
        sb.appendLine("【本批待翻 JSON（共 ${batch.size} 句，请仅输出这些 id 的翻译）】")
        sb.append(batchJson.toString())
        return sb.toString()
    }

    private fun buildPass2UserPrompt(
        mainBatch: List<MergedUnit>,
        refUnits: List<MergedUnit>,
        polishedZh: Map<Int, String>,
        pass1Map: Map<Int, Pair<String, String>>,
        context: TranslateContext,
        anchor: String,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("【作品与角色信息】")
        sb.appendLine("作品名：${context.workTitle} / 音轨名：${context.trackTitle}")
        if (context.characters.isNotEmpty()) sb.appendLine("角色：${context.characters.joinToString("、")}")
        if (anchor.isNotBlank()) sb.appendLine("称呼与口吻锚点：$anchor")
        sb.appendLine()

        sb.appendLine("【衔接参考区（前 ${refUnits.size} 句已润色的上下文，仅供理解语气衔接，参考区 id 禁止输出！严禁返回以下任何 id）】")
        if (refUnits.isEmpty()) {
            sb.appendLine("（无参考区，本窗从作品开头开始）")
        } else {
            val refJson = JSONArray()
            for (u in refUnits) {
                val ja = pass1Map[u.unitId]?.second ?: u.ja
                val zh = polishedZh[u.unitId] ?: pass1Map[u.unitId]?.first.orEmpty()
                refJson.put(JSONObject().put("id", u.unitId).put("ja", ja).put("zh", zh))
            }
            sb.appendLine(refJson.toString())
            sb.appendLine("再次提醒：上述参考区 id [${refUnits.joinToString(",") { it.unitId.toString() }}] 禁止输出！")
        }
        sb.appendLine()

        val mainJson = JSONArray()
        for (u in mainBatch) {
            val pair = pass1Map.getValue(u.unitId)
            mainJson.put(
                JSONObject()
                    .put("id", u.unitId)
                    .put("ja", pair.second)
                    .put("zh", pair.first)
            )
        }
        sb.appendLine("【主区间待润色 JSON（只润色并返回以下 ${mainBatch.size} 个 id）】")
        sb.append(mainJson.toString())
        return sb.toString()
    }

    // ==================== HTTP 与重试 ====================

    private suspend fun throwIfCancelled(isCancelled: () -> Boolean) {
        currentCoroutineContext().ensureActive()
        if (isCancelled()) throw CancellationException("翻译已取消")
    }

    private suspend fun delayChecked(ms: Long, isCancelled: () -> Boolean) {
        throwIfCancelled(isCancelled)
        delay(ms)
        throwIfCancelled(isCancelled)
    }

    /**
     * 轻量连通性测试：发送极简对话校验接口地址、API Key 与模型可用性。
     * 自动复用 primary / fallback URL 兜底逻辑，错误信息已脱敏（绝不回显 API Key）。
     */
    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String,
    ): Result<String> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return Result.failure(IllegalArgumentException("请先填写 API Key"))
        }
        val cleanModel = model.trim().ifBlank { "deepseek-chat" }
        val primary = buildPrimaryUrl(baseUrl)
        val fallback = buildFallbackUrl(baseUrl)
        val body = JSONObject()
            .put("model", cleanModel)
            .put("temperature", 0)
            .put("max_tokens", 8)
            .put("stream", false)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", "Reply OK")),
            )
            .toString()

        val startMs = System.currentTimeMillis()
        var url = primary
        var triedFallback = false
        while (true) {
            try {
                val raw = executePost(url, cleanKey, body, callTimeoutMs = 15_000L)
                extractMessageContent(raw)
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                return Result.success("连接成功 · 模型 $cleanModel · 响应 ${elapsed}ms")
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                if ((e.code == 404 || e.code == 405) && !triedFallback && fallback != url) {
                    url = fallback
                    triedFallback = true
                    continue
                }
                val friendly = when (e.code) {
                    401 -> "鉴权失败（HTTP 401）：API Key 无效或已过期"
                    403 -> "拒绝访问（HTTP 403）：当前密钥无权访问模型 $cleanModel"
                    404 -> "接口不存在（HTTP 404）：请检查 Base URL 路径是否正确"
                    429 -> "请求受限（HTTP 429）：调用过于频繁或账户余额不足"
                    in 500..599 -> "服务端暂时异常（HTTP ${e.code}），请稍后重试"
                    else -> "HTTP ${e.code}：${e.bodySnippet.take(120)}"
                }
                return Result.failure(IOException(friendly))
            } catch (t: Throwable) {
                val msg = (t.message ?: t.javaClass.simpleName).replace(cleanKey, "***")
                return Result.failure(IOException("连接失败：$msg"))
            }
        }
    }

    /**
     * 发送一轮对话请求，内置：
     * - 400 且错误体提到 response_format / json_object -> 去掉 response_format 立即重试（并记住后续都不带）；
     * - 404 / 405 -> 改用 `base/v1/chat/completions` 兜底（成功后缓存该地址）；
     * - 网络错误 / 429 / 5xx -> 按 backoffDelays（默认 2s、5s、10s）指数退避，delay 前后均检查取消。
     *
     * 并发/取消补充：isCancelled 只是外部布尔标志（不一定会取消当前协程）。这里挂一个 25ms 轮询的
     * watchdog，标志一翻转就取消本次调用的协程作用域，令正在飞的 OkHttp Call 经 invokeOnCancellation
     * 立刻 cancel，而不是等满读超时/退避。取消语义仍为抛出 CancellationException。
     */
    private suspend fun callChat(
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        backoffDelays: List<Long>,
        callTimeoutMs: Long?,
        isCancelled: () -> Boolean,
    ): String = coroutineScope {
        val callScope = this
        val watchdog = launch {
            while (isActive) {
                if (isCancelled()) {
                    callScope.cancel(CancellationException("翻译已取消"))
                    return@launch
                }
                delay(CANCEL_POLL_INTERVAL_MS)
            }
        }
        try {
            callChatInternal(systemPrompt, userPrompt, temperature, backoffDelays, callTimeoutMs, isCancelled)
        } finally {
            watchdog.cancel()
        }
    }

    private suspend fun callChatInternal(
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        backoffDelays: List<Long>,
        callTimeoutMs: Long?,
        isCancelled: () -> Boolean,
    ): String {
        val settings = settingsProvider()
        val apiKey = settings.aiApiKey.trim()
        val model = settings.aiModel.trim().ifBlank { "deepseek-chat" }

        val primary = buildPrimaryUrl(settings.aiBaseUrl)
        val fallback = buildFallbackUrl(settings.aiBaseUrl)
        var url = cachedEndpointUrl ?: primary
        var triedFallback = (url != primary)
        var useResponseFormat = responseFormatSupported
        var backoffIndex = 0

        while (true) {
            throwIfCancelled(isCancelled)
            val body = buildRequestBody(model, systemPrompt, userPrompt, temperature, useResponseFormat)
            try {
                val content = executePost(url, apiKey, body, callTimeoutMs)
                if (url == fallback || url == primary) {
                    cachedEndpointUrl = url
                }
                return extractMessageContent(content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                throwIfCancelled(isCancelled)
                val errText = e.bodySnippet

                if (e.code == 400 && useResponseFormat &&
                    (errText.contains("response_format", ignoreCase = true) ||
                        errText.contains("json_object", ignoreCase = true))
                ) {
                    useResponseFormat = false
                    responseFormatSupported = false
                    continue // 立即去掉 response_format 重试，不占退避次数
                }

                if ((e.code == 404 || e.code == 405) && !triedFallback && fallback != url) {
                    url = fallback
                    triedFallback = true
                    continue // 切换备用 URL 重试
                }

                val retryable = e.code == 429 || e.code in 500..599
                if (retryable && backoffIndex < backoffDelays.size) {
                    val waitMs = backoffDelays[backoffIndex]
                    backoffIndex++
                    delayChecked(waitMs, isCancelled)
                    continue
                }
                throw e
            } catch (e: Exception) {
                throwIfCancelled(isCancelled)
                if (backoffIndex < backoffDelays.size) {
                    val waitMs = backoffDelays[backoffIndex]
                    backoffIndex++
                    delayChecked(waitMs, isCancelled)
                    continue
                }
                throw e
            }
        }
    }

    private fun buildPrimaryUrl(rawBase: String): String {
        val base = rawBase.trim().trimEnd('/').ifBlank { "https://api.deepseek.com" }
        return when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/chat/completions"
        }
    }

    private fun buildFallbackUrl(rawBase: String): String {
        val base = rawBase.trim().trimEnd('/').ifBlank { "https://api.deepseek.com" }
        val candidate = "$base/v1/chat/completions"
        // 防止用户填了 .../v1 导致拼出 /v1/v1/chat/completions
        return candidate.replace("/v1/v1/chat/completions", "/v1/chat/completions")
    }

    private fun buildRequestBody(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        withResponseFormat: Boolean,
    ): String {
        val root = JSONObject()
            .put("model", model)
            .put("temperature", temperature)
            .put("stream", false)
        if (withResponseFormat) {
            root.put("response_format", JSONObject().put("type", "json_object"))
        }
        root.put(
            "messages",
            JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemPrompt))
                .put(JSONObject().put("role", "user").put("content", userPrompt))
        )
        return root.toString()
    }

    /**
     * 用 suspendCancellableCoroutine 包装 OkHttp enqueue：协程取消时立即 call.cancel()，
     * 回调 resume 前判断 continuation.isCancelled。非 2xx 抛 HttpStatusException(code, bodySnippet)。
     */
    private suspend fun executePost(
        url: String,
        apiKey: String,
        jsonBody: String,
        callTimeoutMs: Long?,
    ): String = suspendCancellableCoroutine { continuation ->
        val effectiveClient = if (callTimeoutMs != null && callTimeoutMs > 0L) {
            // newBuilder() 共享原 client 的 Dispatcher/连接池；按超时值缓存，不重复建 client。
            timeoutClients.computeIfAbsent(callTimeoutMs) { timeoutMs ->
                client.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
            }
        } else {
            client
        }

        val call = try {
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            effectiveClient.newCall(req)
        } catch (t: Throwable) {
            if (!continuation.isCancelled) {
                continuation.resumeWith(Result.failure(t))
            }
            return@suspendCancellableCoroutine
        }

        continuation.invokeOnCancellation {
            runCatching { call.cancel() }
        }

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) {
                    runCatching { continuation.resumeWith(Result.failure(e)) }
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.close()
                    return
                }
                val outcome: Result<String> = try {
                    response.use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        val scrubbed = if (apiKey.isNotBlank()) raw.replace(apiKey, "***") else raw
                        if (resp.code in 200..299) {
                            Result.success(raw)
                        } else {
                            Result.failure(HttpStatusException(resp.code, scrubbed.take(500)))
                        }
                    }
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (!continuation.isCancelled) {
                    runCatching { continuation.resumeWith(outcome) }
                }
            }
        })
    }

    // ==================== 响应解析与拒答识别 ====================

    private fun extractMessageContent(body: String): String {
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices")
            ?: throw IOException("API 响应缺少 choices 字段")
        if (choices.length() == 0) throw IOException("API 响应 choices 为空")
        val message = choices.optJSONObject(0)?.optJSONObject("message")
            ?: throw IOException("API 响应缺少 message 对象")
        if (message.isNull("content")) throw IOException("API 响应 content 为 null")
        return message.optString("content", "")
    }

    private fun parseItems(content: String): List<RawItem>? {
        val trimmed = content.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val array: JSONArray = run {
            val s = trimmed.indexOf('{')
            val e = trimmed.lastIndexOf('}')
            if (s >= 0 && e > s) {
                try {
                    val obj = JSONObject(trimmed.substring(s, e + 1))
                    obj.optJSONArray("items")
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
        } ?: run {
            // 兜底：模型直接返回了 JSON 数组
            val s = trimmed.indexOf('[')
            val e = trimmed.lastIndexOf(']')
            if (s >= 0 && e > s) {
                try {
                    JSONArray(trimmed.substring(s, e + 1))
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
        } ?: return null

        val out = ArrayList<RawItem>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (!obj.has("id") || obj.isNull("id")) continue
            val id = obj.optInt("id", Int.MIN_VALUE)
            if (id == Int.MIN_VALUE) continue
            val zh = obj.optCleanText("zh")
            val jaFixed = obj.optCleanText("ja_fixed")
            out.add(RawItem(id = id, jaFixed = jaFixed, zh = zh))
        }
        return out
    }

    /** 读取字符串字段：处理 JSON null（isNull）以及字符串字面量 "null"。 */
    private fun JSONObject.optCleanText(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return if (value.equals("null", ignoreCase = true)) null else value
    }

    /** 拒答检测：仅看文本前 30 字内是否出现完整拒答模式，绝不误伤「抱歉，老师…」这类普通台词。 */
    private fun isRefusalText(text: String): Boolean {
        val head = text.trim().take(30).lowercase()
        if (head.isEmpty()) return false
        for (p in REFUSAL_PATTERNS) {
            if (head.contains(p)) return true
        }
        return false
    }

    private fun roundTime(sec: Double): Double =
        kotlin.math.round(sec * 100.0) / 100.0
}
