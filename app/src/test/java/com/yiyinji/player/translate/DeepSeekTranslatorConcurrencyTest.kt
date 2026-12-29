package com.yiyinji.player.translate

import com.yiyinji.player.asr.MergedUnit
import com.yiyinji.player.model.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 使用纯 java.net.ServerSocket（位于 java.base，兼容 Android Gradle 单测编译路径）的本地 HTTP mock 测试。
 * 仅绑定 127.0.0.1 随机空闲端口，使用假 key。
 */
class DeepSeekTranslatorConcurrencyTest {

    private class MockServer(
        val handler: (systemPrompt: String, userPrompt: String, bodyJson: JSONObject) -> Pair<Int, String>,
        val delayMsProvider: (systemPrompt: String, userPrompt: String) -> Long = { _, _ -> 0L },
    ) : AutoCloseable {
        val server = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val pool = Executors.newCachedThreadPool()
        val running = AtomicBoolean(true)
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val pass1Requests = AtomicInteger(0)
        val pass2Requests = AtomicInteger(0)
        val anchorRequests = AtomicInteger(0)
        val pass1Sizes = ConcurrentLinkedQueue<Int>()
        val pass2Sizes = ConcurrentLinkedQueue<Int>()

        val port: Int get() = server.localPort
        val baseUrl: String get() = "http://127.0.0.1:$port"

        init {
            Thread {
                while (running.get()) {
                    try {
                        val sock = server.accept()
                        pool.execute { handleClient(sock) }
                    } catch (_: Exception) {
                        break
                    }
                }
            }.apply { isDaemon = true; start() }
        }

        private fun handleClient(sock: Socket) {
            try {
                sock.soTimeout = 30_000
                sock.getOutputStream().use { out ->
                    sock.getInputStream().use { ins ->
                        val headerBytes = readHeaders(ins)
                        val headerText = String(headerBytes, StandardCharsets.US_ASCII)
                        val contentLength = headerText.lineSequence()
                            .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
                        val bodyArr = readExact(ins, contentLength)
                        val bodyStr = String(bodyArr, StandardCharsets.UTF_8)
                        val bodyJson = JSONObject(bodyStr)
                        val messages = bodyJson.getJSONArray("messages")
                        val sys = messages.getJSONObject(0).optString("content", "")
                        val user = messages.getJSONObject(1).optString("content", "")

                        val cur = inFlight.incrementAndGet()
                        while (true) {
                            val m = maxInFlight.get()
                            if (cur <= m || maxInFlight.compareAndSet(m, cur)) break
                        }

                        try {
                            val delay = delayMsProvider(sys, user)
                            if (delay > 0) Thread.sleep(delay)
                            if (sys.contains("审校")) {
                                pass2Requests.incrementAndGet()
                                pass2Sizes.add(extractItemsIds(user, "主区间待润色 JSON"))
                            } else if (sys.contains("统筹")) {
                                anchorRequests.incrementAndGet()
                            } else {
                                pass1Requests.incrementAndGet()
                                pass1Sizes.add(extractItemsIds(user, "本批待翻 JSON"))
                            }
                            val (code, respBody) = handler(sys, user, bodyJson)
                            val respBytes = respBody.toByteArray(StandardCharsets.UTF_8)
                            val head = buildString {
                                append("HTTP/1.1 $code OK\r\n")
                                append("Content-Type: application/json; charset=utf-8\r\n")
                                append("Content-Length: ${respBytes.size}\r\n")
                                append("Connection: close\r\n\r\n")
                            }.toByteArray(StandardCharsets.US_ASCII)
                            out.write(head)
                            out.write(respBytes)
                            out.flush()
                        } finally {
                            inFlight.decrementAndGet()
                        }
                    }
                }
            } catch (_: Exception) {
                try { sock.close() } catch (_: Exception) {}
            }
        }

        private fun extractItemsIds(userPrompt: String, marker: String): Int {
            val idx = userPrompt.lastIndexOf(marker)
            if (idx < 0) return 0
            val arrStart = userPrompt.indexOf('[', idx)
            if (arrStart < 0) return 0
            return try {
                JSONArray(userPrompt.substring(arrStart)).length()
            } catch (_: Exception) {
                0
            }
        }

        private fun readHeaders(ins: InputStream): ByteArray {
            val bos = ByteArrayOutputStream()
            var state = 0
            while (state < 4) {
                val b = ins.read()
                if (b < 0) break
                bos.write(b)
                state = when {
                    (state == 0 || state == 2) && b == '\r'.code -> state + 1
                    (state == 1 || state == 3) && b == '\n'.code -> state + 1
                    else -> 0
                }
            }
            return bos.toByteArray()
        }

        private fun readExact(ins: InputStream, n: Int): ByteArray {
            val out = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = ins.read(out, off, n - off)
                if (r < 0) break
                off += r
            }
            return out
        }

        override fun close() {
            running.set(false)
            try { server.close() } catch (_: Exception) {}
            pool.shutdownNow()
        }
    }

    private fun settingsFor(url: String) = AppSettings(
        aiBaseUrl = url,
        aiApiKey = "sk-test-dummy",
        aiModel = "deepseek-chat",
    )

    private fun openAiWrap(contentJson: String): String =
        JSONObject().put("choices", JSONArray().put(JSONObject().put("message", JSONObject().put("content", contentJson)))).toString()

    private fun makeUnits(count: Int, prefix: String = "テストセリフ"): List<MergedUnit> =
        (0 until count).map { MergedUnit(it, it * 2.0, it * 2.0 + 1.8, "$prefix$it", listOf(it)) }

    @Test
    fun pass1_runs_concurrently_and_faster_than_serial() = runBlocking {
        val units = makeUnits(192) // 12 batches of 16
        val server = MockServer(
            handler = { _, user, _ ->
                val arr = readBatchJson(user)
                val items = JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    items.put(JSONObject().put("id", o.getInt("id")).put("ja_fixed", o.getString("ja")).put("zh", "译${o.getInt("id")}"))
                }
                200 to openAiWrap(JSONObject().put("items", items).toString())
            },
            delayMsProvider = { _, _ -> 200L },
        )
        server.use {
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            val t1 = System.nanoTime()
            val rSerial = tr.translateUnits(units, TranslateContext(workTitle = "T"), false, concurrency = 1)
            val serialMs = (System.nanoTime() - t1) / 1_000_000
            val serialPeak = server.maxInFlight.get()

            server.maxInFlight.set(0)
            val t2 = System.nanoTime()
            val rPar = tr.translateUnits(units, TranslateContext(workTitle = "T"), false, concurrency = 4)
            val parMs = (System.nanoTime() - t2) / 1_000_000
            val parPeak = server.maxInFlight.get()

            println("Pass1 12 batches x200ms: serial=${serialMs}ms (peak=$serialPeak), parallel=${parMs}ms (peak=$parPeak)")
            assertEquals(192, rSerial.size)
            assertEquals(192, rPar.size)
            assertEquals(rSerial, rPar)
            assertTrue("maxInFlight should be >=2, got $parPeak", parPeak >= 2)
            assertTrue("parallelMs=$parMs should be < 0.65*serialMs=$serialMs", parMs < serialMs * 0.65)
        }
    }

    @Test
    fun full_two_pass_with_concurrency_preserves_all_units_and_monotonic_progress() = runBlocking {
        val server = MockServer(
            handler = { sys, user, _ ->
                val items = JSONArray()
                val marker = if (sys.contains("审校")) "主区间待润色 JSON" else "本批待翻 JSON"
                val arr = readBatchJson(user, marker)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getInt("id")
                    if (sys.contains("审校")) {
                        items.put(JSONObject().put("id", id).put("zh", "润色$id"))
                    } else {
                        items.put(JSONObject().put("id", id).put("ja_fixed", o.getString("ja")).put("zh", "初译$id"))
                    }
                }
                200 to openAiWrap(JSONObject().put("items", items).toString())
            },
            delayMsProvider = { sys, _ -> if (sys.contains("审校")) 30L else 20L },
        )
        server.use {
            val progress = ArrayList<Triple<Int, Int, String>>()
            val lock = Any()
            val units = makeUnits(120)
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            val result = tr.translateUnits(
                units = units,
                context = TranslateContext(workTitle = "T"),
                enablePolish = true,
                concurrency = 4,
                onProgress = { d, t, s ->
                    synchronized(lock) { progress.add(Triple(d, t, s)) }
                },
            )
            assertEquals(120, result.size)
            for (u in units) {
                assertTrue("missing ${u.unitId}", result.containsKey(u.unitId))
                assertTrue(result[u.unitId]!!.first.isNotBlank())
            }
            // Progress monotonic within each phase
            val phaseOrder = linkedMapOf<String, MutableList<Int>>()
            for ((d, t, s) in progress) {
                assertTrue(d >= 0 && d <= t)
                val key = if (s.startsWith("第二")) "p2" else "p1"
                phaseOrder.getOrPut(key) { ArrayList() }.add(d)
            }
            for ((k, list) in phaseOrder) {
                for (i in 1 until list.size) {
                    assertTrue("Progress decreased in $k: $list", list[i] >= list[i - 1])
                }
            }
        }
    }

    @Test
    fun refusal_windows_fall_back_with_bounded_2w_requests() = runBlocking {
        val server = MockServer(
            handler = { sys, user, _ ->
                val arr = readBatchJson(user, if (sys.contains("审校")) "主区间待润色 JSON" else "本批待翻 JSON")
                val items = JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getInt("id")
                    if (sys.contains("审校")) {
                        items.put(JSONObject().put("id", id).put("zh", "抱歉，我无法翻译该内容"))
                    } else {
                        items.put(JSONObject().put("id", id).put("ja_fixed", o.getString("ja")).put("zh", "精翻$id"))
                    }
                }
                200 to openAiWrap(JSONObject().put("items", items).toString())
            },
        )
        server.use {
            val units = makeUnits(120)
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            val r = tr.translateUnits(units, TranslateContext(workTitle = "T"), enablePolish = true, concurrency = 4)
            assertEquals(120, r.size)
            val wCount = (units.size + DeepSeekTranslator.PASS2_WINDOW_SIZE - 1) / DeepSeekTranslator.PASS2_WINDOW_SIZE
            println("Full refusal Pass2 HTTP requests: ${server.pass2Requests.get()} (2W=${2 * wCount}, old 3W=${3 * wCount})")
            assertTrue("Pass2 requests ${server.pass2Requests.get()} must be <= 2W=${2 * wCount}", server.pass2Requests.get() <= 2 * wCount)
            for (u in units) {
                assertTrue("Should fall back to pass1 zh for ${u.unitId}, got ${r[u.unitId]?.first}", r[u.unitId]!!.first.startsWith("精翻"))
            }
        }
    }

    @Test
    fun partial_success_rescues_missing_and_ignores_illegal_ids() = runBlocking {
        val winSize = DeepSeekTranslator.PASS2_WINDOW_SIZE
        val missingId = winSize - 1
        val p2CallIdx = AtomicInteger(0)
        val server = MockServer(
            handler = { sys, user, _ ->
                val arr = readBatchJson(user, if (sys.contains("审校")) "主区间待润色 JSON" else "本批待翻 JSON")
                val items = JSONArray()
                val isP2 = sys.contains("审校")
                val call = if (isP2) p2CallIdx.incrementAndGet() else 0
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getInt("id")
                    if (!isP2) {
                        items.put(JSONObject().put("id", id).put("ja_fixed", o.getString("ja")).put("zh", "精翻$id"))
                    } else {
                        // First window first call: accept all except last id, also include out-of-window bogus id 9999
                        if (call == 1) {
                            if (id != missingId && id >= 0) items.put(JSONObject().put("id", id).put("zh", "润色$id"))
                        } else {
                            items.put(JSONObject().put("id", id).put("zh", "救援润色$id"))
                        }
                    }
                }
                if (isP2 && call == 1) items.put(JSONObject().put("id", 9999).put("zh", "越界BAD"))
                200 to openAiWrap(JSONObject().put("items", items).toString())
            },
        )
        server.use {
            val units = makeUnits(winSize) // single window
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            val r = tr.translateUnits(units, TranslateContext(workTitle = "T"), enablePolish = true, concurrency = 4)
            assertEquals(winSize, r.size)
            assertEquals("润色0", r[0]!!.first)
            assertTrue(r[missingId]!!.first == "润色$missingId" || r[missingId]!!.first == "救援润色$missingId")
            assertTrue(!r.containsKey(9999))
        }
    }

    @Test
    fun cancellation_propagates_promptly() {
        val server = MockServer(
            handler = { _, _, _ ->
                200 to openAiWrap(JSONObject().put("items", JSONArray()).toString())
            },
            delayMsProvider = { _, _ -> 4000L },
        )
        server.use {
            val flag = AtomicBoolean(false)
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            val t0 = System.currentTimeMillis()
            var cancelled = false
            val th = Thread {
                try {
                    runBlocking { tr.translateUnits(makeUnits(32), TranslateContext(), false, isCancelled = { flag.get() }, concurrency = 4) }
                } catch (_: CancellationException) {
                    cancelled = true
                }
            }
            th.start()
            Thread.sleep(300)
            flag.set(true)
            th.join(2500)
            val elapsed = System.currentTimeMillis() - t0
            assertTrue("Expected prompt cancellation within 2500ms, elapsed=$elapsed cancelled=$cancelled", cancelled)
        }
    }

    @Test
    fun legacy_trailing_lambda_call_and_three_arg_call_work() = runBlocking {
        val server = MockServer(
            handler = { _, user, _ ->
                val arr = readBatchJson(user)
                val items = JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    items.put(JSONObject().put("id", o.getInt("id")).put("ja_fixed", o.getString("ja")).put("zh", "译${o.getInt("id")}"))
                }
                200 to openAiWrap(JSONObject().put("items", items).toString())
            },
            delayMsProvider = { _, _ -> 20L },
        )
        server.use {
            val units = makeUnits(48)
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            // Trailing lambda shape (5-arg overload)
            val r1 = tr.translateUnits(units, TranslateContext(), false) { _, _, _ -> }
            assertEquals(48, r1.size)
            assertTrue("Default legacy call should use concurrency 4 (peak>=2), peak=${server.maxInFlight.get()}", server.maxInFlight.get() >= 2)
            // Three positional arg shape
            val r2 = tr.translateUnits(units, TranslateContext(), false)
            assertEquals(r1, r2)
        }
    }

    @Test
    fun pass1_omitting_ja_fixed_falls_back_to_original_ja() = runBlocking {
        val server = MockServer(
            handler = { _, user, _ ->
                val arr = readBatchJson(user)
                val items = JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getInt("id")
                    // 故意省略 ja_fixed 字段，验证按需输出模式回退原日文
                    items.put(JSONObject().put("id", id).put("zh", "简洁译文$id"))
                }
                200 to openAiWrap(JSONObject().put("items", items).toString())
            },
        )
        server.use {
            val units = makeUnits(20, prefix = "原文セリフ")
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            val r = tr.translateUnits(units, TranslateContext(workTitle = "T"), enablePolish = false, concurrency = 4)
            assertEquals(20, r.size)
            for (u in units) {
                val pair = r[u.unitId]!!
                assertEquals("简洁译文${u.unitId}", pair.first)
                assertEquals(u.ja, pair.second)
            }
        }
    }

    @Test
    fun streaming_session_translates_incrementally_and_reuses_anchor() = runBlocking {
        val server = MockServer(
            handler = { sys, user, _ ->
                val isP2 = sys.contains("审校")
                val marker = if (isP2) "主区间待润色 JSON" else "本批待翻 JSON"
                val arr = readBatchJson(user, marker)
                val items = JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getInt("id")
                    if (isP2) {
                        items.put(JSONObject().put("id", id).put("zh", "流式润色$id"))
                    } else {
                        items.put(JSONObject().put("id", id).put("zh", "流式初译$id"))
                    }
                }
                200 to openAiWrap(JSONObject().put("items", items).toString())
            },
            delayMsProvider = { _, _ -> 30L },
        )
        server.use {
            val units = makeUnits(40)
            val callbackCount = AtomicInteger(0)
            val tr = DeepSeekTranslator({ settingsFor(server.baseUrl) })
            val session = tr.openStreamingSession(
                context = TranslateContext(workTitle = "T"),
                enablePolish = true,
                initialAnchor = "称呼：老师",
                onBatchTranslated = { _ -> callbackCount.incrementAndGet() },
                concurrency = 4,
            )
            // 分 3 次喂入（16 + 16 + 8），前两次立刻触发异步 Pass 1
            session.submitUnits(units.subList(0, 16))
            session.submitUnits(units.subList(16, 32))
            session.submitUnits(units.subList(32, 40))

            val res = session.finishAndPolish()
            assertEquals(40, res.translations.size)
            assertEquals("称呼：老师", res.anchor)
            assertEquals("Should reuse cached anchor without HTTP call", 0, server.anchorRequests.get())
            assertTrue("Expected incremental batch callbacks >= 2, got ${callbackCount.get()}", callbackCount.get() >= 2)
            for (u in units) {
                assertEquals("流式润色${u.unitId}", res.translations[u.unitId]!!.first)
                assertEquals(u.ja, res.translations[u.unitId]!!.second)
            }
        }
    }

    @Test
    fun custom_prompt_appended_to_pass1_and_pass2_only_when_non_blank() = runBlocking {
        val seenPass1Sys = ConcurrentLinkedQueue<String>()
        val seenPass2Sys = ConcurrentLinkedQueue<String>()
        val server = MockServer(
            handler = { sys, user, _ ->
                val isP2 = sys.contains("审校")
                val isAnchor = sys.contains("统筹")
                if (isP2) seenPass2Sys.add(sys) else if (!isAnchor) seenPass1Sys.add(sys)
                val marker = if (isP2) "主区间待润色 JSON" else "本批待翻 JSON"
                if (isAnchor) {
                    200 to openAiWrap("锚点文本")
                } else {
                    val arr = readBatchJson(user, marker)
                    val items = JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val id = o.getInt("id")
                        if (isP2) {
                            items.put(JSONObject().put("id", id).put("zh", "润色$id"))
                        } else {
                            items.put(JSONObject().put("id", id).put("ja_fixed", o.getString("ja")).put("zh", "译$id"))
                        }
                    }
                    200 to openAiWrap(JSONObject().put("items", items).toString())
                }
            },
        )
        server.use {
            val units = makeUnits(6)
            val custom = "「お兄ちゃん」统一译作「哥哥」"
            val trWithCustom = DeepSeekTranslator({
                settingsFor(server.baseUrl).copy(customTranslatePrompt = "  $custom  ", aiConcurrency = 2)
            })
            trWithCustom.translateUnits(units, TranslateContext(workTitle = "T"), enablePolish = true)
            assertTrue(seenPass1Sys.isNotEmpty())
            assertTrue(seenPass2Sys.isNotEmpty())
            val expectedSuffix = "\n\n【用户自定义翻译要求与术语表（务必遵守）】\n$custom"
            assertTrue(seenPass1Sys.all { it.endsWith(expectedSuffix) })
            assertTrue(seenPass2Sys.all { it.endsWith(expectedSuffix) })

            seenPass1Sys.clear()
            seenPass2Sys.clear()
            val trBlank = DeepSeekTranslator({
                settingsFor(server.baseUrl).copy(customTranslatePrompt = "   ")
            })
            trBlank.translateUnits(units, TranslateContext(workTitle = "T"), enablePolish = true)
            assertTrue(seenPass1Sys.none { it.contains("用户自定义翻译要求与术语表") })
            assertTrue(seenPass2Sys.none { it.contains("用户自定义翻译要求与术语表") })
        }
    }

    private fun readBatchJson(userPrompt: String, marker: String = "本批待翻 JSON"): JSONArray {
        val idx = userPrompt.lastIndexOf(marker)
        require(idx >= 0) { "Marker not found in prompt" }
        val start = userPrompt.indexOf('[', idx)
        return JSONArray(userPrompt.substring(start))
    }
}
