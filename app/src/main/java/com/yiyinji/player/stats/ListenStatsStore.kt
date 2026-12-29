package com.yiyinji.player.stats

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * 收听时长的本地持久化仓库（filesDir/listen_stats.json）。
 */
class ListenStatsStore(context: Context) {

    private val appContext: Context = context.applicationContext ?: context
    private val file: File = File(appContext.filesDir, FILE_NAME)
    private val tmpFile: File = File(appContext.filesDir, "$FILE_NAME.tmp")
    private val lock = Any()

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "listen-stats-io").apply { isDaemon = true }
    }

    @Volatile
    private var map: MutableMap<String, Double> = HashMap()

    private val _dailyFlow = MutableStateFlow<Map<String, Double>>(emptyMap())
    val dailyFlow: StateFlow<Map<String, Double>> = _dailyFlow.asStateFlow()

    private var pendingFlush: ScheduledFuture<*>? = null
    private var dirty: Boolean = false
    private var lastEmitElapsedMs: Long = 0L
    private var lastEmittedDayKey: String? = null
    private var lastEmittedTodayMinute: Long = -1L
    private var lastEmittedSize: Int = -1

    init {
        val loaded = loadFromDisk()
        map = loaded
        val today = LocalDate.now()
        val nowElapsed = SystemClock.elapsedRealtime()
        synchronized(lock) {
            pruneExpiredLocked(today)
            publishLocked(ListenStatsMath.dateToKey(today), nowElapsed)
        }
    }

    fun recordSeconds(sec: Float) {
        if (!sec.isFinite() || sec <= 0f || sec > MAX_SINGLE_RECORD_SECONDS) return
        val today = LocalDate.now()
        val todayKey = ListenStatsMath.dateToKey(today)
        synchronized(lock) {
            val updated = (map[todayKey] ?: 0.0) + sec.toDouble()
            if (!updated.isFinite()) return
            map[todayKey] = updated
            dirty = true
            scheduleFlushLocked()

            val nowElapsed = SystemClock.elapsedRealtime()
            val currentMinute = (updated / 60.0).roundToInt().toLong()
            val dayChanged = lastEmittedDayKey != todayKey
            val newDateKeyAdded = map.size != lastEmittedSize
            val minuteChanged = currentMinute != lastEmittedTodayMinute
            val intervalElapsed = nowElapsed - lastEmitElapsedMs >= FLOW_REFRESH_INTERVAL_MS
            if (dayChanged || newDateKeyAdded || minuteChanged || intervalElapsed) {
                publishLocked(todayKey, nowElapsed)
            }
        }
    }

    fun snapshot(): Map<String, Double> = synchronized(lock) { HashMap(map).toMap() }

    fun flush() {
        synchronized(lock) {
            pendingFlush?.cancel(false)
            pendingFlush = null
            val today = LocalDate.now()
            val pruned = pruneExpiredLocked(today)
            val written = writeMapLocked()
            dirty = !written
            if (pruned) {
                publishLocked(ListenStatsMath.dateToKey(today), SystemClock.elapsedRealtime())
            }
        }
    }

    private fun scheduleFlushLocked() {
        pendingFlush?.cancel(false)
        pendingFlush = try {
            scheduler.schedule(
                {
                    synchronized(lock) {
                        if (dirty) flush()
                    }
                },
                FLUSH_DELAY_MS,
                TimeUnit.MILLISECONDS,
            )
        } catch (e: RejectedExecutionException) {
            Log.e(TAG, "Listen stats scheduler rejected task, flushing synchronously", e)
            runCatching { flush() }
            null
        }
    }

    private fun publishLocked(todayKey: String, nowElapsedMs: Long) {
        lastEmitElapsedMs = nowElapsedMs
        lastEmittedDayKey = todayKey
        lastEmittedTodayMinute = ((map[todayKey] ?: 0.0) / 60.0).roundToInt().toLong()
        lastEmittedSize = map.size
        _dailyFlow.value = HashMap(map).toMap()
    }

    private fun pruneExpiredLocked(today: LocalDate): Boolean {
        if (map.isEmpty()) return false
        val cutoff = today.minusDays(RETENTION_DAYS)
        var removed = false
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val date = try {
                ListenStatsMath.keyToDate(entry.key)
            } catch (_: DateTimeParseException) {
                null
            }
            val valueValid = entry.value.isFinite() && entry.value > 0.0
            if (date == null || date.isBefore(cutoff) || !valueValid) {
                iterator.remove()
                removed = true
            }
        }
        return removed
    }

    private fun loadFromDisk(): MutableMap<String, Double> {
        val result = HashMap<String, Double>()
        if (!file.exists() || !file.isFile) return result
        try {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return result
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val seconds = json.optDouble(key, Double.NaN)
                val validDate = try {
                    ListenStatsMath.keyToDate(key)
                    true
                } catch (_: DateTimeParseException) {
                    false
                }
                if (validDate && seconds.isFinite() && seconds > 0.0) {
                    result[key] = seconds
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read listen stats, starting with empty data", e)
            result.clear()
        }
        return result
    }

    private fun writeMapLocked(): Boolean {
        return try {
            val json = JSONObject()
            for (key in map.keys.sorted()) {
                val value = map[key] ?: continue
                if (value.isFinite() && value > 0.0) {
                    json.put(key, value)
                }
            }
            val text = json.toString()
            try {
                tmpFile.writeText(text, Charsets.UTF_8)
                if (tmpFile.renameTo(file)) {
                    true
                } else {
                    file.writeText(text, Charsets.UTF_8)
                    tmpFile.delete()
                    true
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write listen stats temp file, falling back to direct write", e)
                runCatching {
                    file.writeText(text, Charsets.UTF_8)
                    tmpFile.delete()
                    true
                }.getOrDefault(false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to serialize listen stats", e)
            false
        }
    }

    private companion object {
        private const val TAG = "ListenStats"
        private const val FILE_NAME = "listen_stats.json"
        private const val FLUSH_DELAY_MS = 4_000L
        private const val FLOW_REFRESH_INTERVAL_MS = 5_000L
        private const val MAX_SINGLE_RECORD_SECONDS = 30f
        private const val RETENTION_DAYS = 730L
    }
}
