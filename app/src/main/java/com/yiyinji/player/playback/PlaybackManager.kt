package com.yiyinji.player.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.PlayerUiState
import com.yiyinji.player.model.SubtitleLine
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 播放队列中的一条已解析好播放地址与字幕的音轨。 */
data class QueuedPlaybackItem(
    val track: MediaTrack,
    val uriString: String,
    val albumTitle: String,
    val coverUrl: String,
    val coverAuthConfigId: String = "",
    val lines: List<SubtitleLine>,
)

/**
 * 播放器门面：封装连接 PlaybackService 的 MediaController，
 * 暴露纯状态 PlayerUiState 流供 Compose 播放页与通知同步。
 */
class PlaybackManager(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _positionMsFlow = MutableStateFlow(0L)
    val positionMsFlow: StateFlow<Long> = _positionMsFlow.asStateFlow()

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun runOnMain(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private var controller: MediaController? = null
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var pendingCommands = ArrayList<() -> Unit>()
    private var positionJob: Job? = null
    private var sleepStopAtMs: Long = 0L
    private var sleepEndOfTrackFlag: Boolean = false
    private var currentSpeed: Float = 1f
    private var currentPlayMode: String = "sequential"

    private val queueItemsByMediaId = ConcurrentHashMap<String, QueuedPlaybackItem>()
    private var lastTickWallMs: Long = System.currentTimeMillis()
    private var pendingListenAccSec: Float = 0f

    var onNextTrackAction: (() -> Unit)? = null
    var onPrevTrackAction: (() -> Unit)? = null
    var onQueueEndedFallback: (() -> Unit)? = null
    var onTrackPlaybackError: ((MediaTrack, Int, String) -> Unit)? = null

    /** 切到队列中尚无字幕但存在同目录外挂字幕的音轨时触发后台加载。 */
    var onNeedSidecarSubtitle: ((MediaTrack, String, String) -> Unit)? = null

    /** 真实播放时长增量回调（秒），供听歌热力图统计。 */
    var onListeningDeltaSec: ((Float) -> Unit)? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = syncFromPlayer()

        override fun onPlaybackStateChanged(playbackState: Int) {
            val c = controller
            if (playbackState == Player.STATE_ENDED && c != null) {
                if (sleepEndOfTrackFlag) {
                    sleepEndOfTrackFlag = false
                    c.pause()
                    _state.update { it.copy(isPlaying = false, sleepEndOfTrack = false) }
                    return
                }
                if (c.hasNextMediaItem()) {
                    c.seekToNextMediaItem()
                    c.play()
                    return
                }
                if (c.mediaItemCount <= 1 && currentPlayMode != "repeat_one") {
                    val fallback = onQueueEndedFallback ?: onNextTrackAction
                    if (fallback != null) {
                        fallback.invoke()
                        return
                    }
                }
            }
            syncFromPlayer()
        }

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            val s = playbackParameters.speed
            if (s in 0.5f..2.0f) currentSpeed = s
            syncFromPlayer()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = syncFromPlayer()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val c = controller
            if (sleepEndOfTrackFlag &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
            ) {
                sleepEndOfTrackFlag = false
                c?.pause()
                _state.update { it.copy(isPlaying = false, sleepEndOfTrack = false) }
                return
            }
            val mid = mediaItem?.mediaId ?: return
            val qi = queueItemsByMediaId[mid]
            if (qi != null) {
                _state.update {
                    it.copy(
                        track = qi.track,
                        albumTitle = qi.albumTitle,
                        coverUrl = qi.coverUrl,
                        coverAuthConfigId = qi.coverAuthConfigId,
                        lines = qi.lines,
                        positionMs = c?.currentPosition?.coerceAtLeast(0L) ?: 0L,
                        durationMs = c?.duration?.let { d -> if (d > 0L) d else 0L } ?: 0L,
                        speed = currentSpeed,
                        errorMessage = null,
                        isPlaying = c?.let { pl -> pl.isPlaying || pl.playWhenReady } ?: false,
                    )
                }
                if (qi.lines.isEmpty() && qi.track.sidecarSubUri.isNotBlank()) {
                    onNeedSidecarSubtitle?.invoke(qi.track, qi.albumTitle, qi.coverUrl)
                }
            } else {
                syncFromPlayer()
            }
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && c != null && c.playWhenReady && !c.isPlaying) {
                c.play()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val detail = error.message?.take(80)?.takeIf { it.isNotBlank() } ?: "无法解码或网络错误"
            val networkHint = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "，请检查文件权限或 WebDAV 连接配置"
                else -> ""
            }
            _state.update {
                it.copy(
                    isPlaying = false,
                    errorMessage = "播放失败：${error.errorCodeName}（$detail）$networkHint",
                )
            }
            val errTrack = _state.value.track
                ?: controller?.currentMediaItem?.mediaId?.let { queueItemsByMediaId[it]?.track }
            val errIndex = controller?.currentMediaItemIndex?.coerceAtLeast(0) ?: 0
            if (errTrack != null) {
                onTrackPlaybackError?.invoke(errTrack, errIndex, error.errorCodeName)
            }
        }
    }

    init {
        connect()
    }

    private fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val fut = MediaController.Builder(context, token).buildAsync()
        controllerFuture = fut
        val executor = java.util.concurrent.Executor { r -> android.os.Handler(android.os.Looper.getMainLooper()).post(r) }
        fut.addListener({
            runCatching {
                val c = fut.get()
                controller = c
                c.addListener(playerListener)
                c.setPlaybackSpeed(currentSpeed)
                applyPlayModeToPlayer(c, currentPlayMode)
                _state.update { it.copy(speed = currentSpeed) }
                val cmds = ArrayList(pendingCommands)
                pendingCommands.clear()
                cmds.forEach { runCatching { it() } }
                syncFromPlayer()
            }
            startTicker()
        }, executor)
    }

    private fun startTicker() {
        positionJob?.cancel()
        lastTickWallMs = System.currentTimeMillis()
        positionJob = scope.launch {
            while (isActive) {
                delay(500)
                val now = System.currentTimeMillis()
                val wallDeltaMs = now - lastTickWallMs
                lastTickWallMs = now
                updatePositionAndTimer()
                val c = controller
                if (c != null && c.isPlaying && c.playbackState == Player.STATE_READY && wallDeltaMs in 1L..1500L) {
                    pendingListenAccSec += wallDeltaMs.toFloat() / 1000f
                    if (pendingListenAccSec >= 1.0f) {
                        val delta = pendingListenAccSec
                        pendingListenAccSec = 0f
                        onListeningDeltaSec?.invoke(delta)
                    }
                }
            }
        }
    }

    private fun syncFromPlayer() {
        val c = controller ?: return
        val mid = c.currentMediaItem?.mediaId
        val qi = if (mid != null) queueItemsByMediaId[mid] else null
        val isTransitionBuffering = c.playbackState == Player.STATE_BUFFERING && c.playWhenReady
        val pos = c.currentPosition.coerceAtLeast(0L)
        val dur = c.duration
        _positionMsFlow.value = pos
        _state.update { cur ->
            val withMeta = if (qi != null && qi.track.canonicalKey != cur.track?.canonicalKey) {
                cur.copy(
                    track = qi.track,
                    albumTitle = qi.albumTitle,
                    coverUrl = qi.coverUrl,
                    coverAuthConfigId = qi.coverAuthConfigId,
                    lines = qi.lines,
                    errorMessage = null,
                )
            } else {
                cur
            }
            withMeta.copy(
                isPlaying = if (isTransitionBuffering) true else c.isPlaying,
                positionMs = pos,
                durationMs = if (dur > 0) dur else withMeta.durationMs,
                speed = currentSpeed,
            )
        }
    }

    private fun updatePositionAndTimer() {
        val c = controller
        if (c != null) {
            val isTransitionBuffering = c.playbackState == Player.STATE_BUFFERING && c.playWhenReady
            val nextPlaying = c.isPlaying
            if (nextPlaying) {
                val pos = c.currentPosition.coerceAtLeast(0L)
                val dur = c.duration
                _positionMsFlow.value = pos
                _state.update { cur ->
                    cur.copy(
                        isPlaying = true,
                        positionMs = pos,
                        durationMs = if (dur > 0) dur else cur.durationMs,
                    )
                }
            } else if (!isTransitionBuffering) {
                _state.update { cur ->
                    if (cur.isPlaying) cur.copy(isPlaying = false) else cur
                }
            }

            if (sleepEndOfTrackFlag && nextPlaying && c.playbackState == Player.STATE_READY) {
                val dur = c.duration
                if (dur > 3000L && dur - c.currentPosition in 1L..900L) {
                    sleepEndOfTrackFlag = false
                    c.pause()
                    _state.update { it.copy(isPlaying = false, sleepEndOfTrack = false) }
                }
            }
        }
        if (sleepStopAtMs > 0L) {
            val leftMs = sleepStopAtMs - System.currentTimeMillis()
            if (leftMs <= 0L) {
                sleepStopAtMs = 0L
                sleepEndOfTrackFlag = false
                c?.pause()
                _state.update { it.copy(timerMinutesLeft = 0, sleepEndOfTrack = false, isPlaying = false) }
            } else {
                val mins = ((leftMs + 59_999L) / 60_000L).toInt()
                _state.update { cur ->
                    if (mins != cur.timerMinutesLeft) cur.copy(timerMinutesLeft = mins) else cur
                }
            }
        }
    }

    private fun runWithController(block: (MediaController) -> Unit) {
        runOnMain {
            val c = controller
            if (c != null) block(c) else pendingCommands.add({ controller?.let(block) })
        }
    }

    fun applyPlayMode(playMode: String) {
        currentPlayMode = playMode
        runWithController { c -> applyPlayModeToPlayer(c, playMode) }
    }

    private fun applyPlayModeToPlayer(c: Player, playMode: String) {
        when (playMode) {
            "repeat_list" -> {
                c.repeatMode = Player.REPEAT_MODE_ALL
                c.shuffleModeEnabled = false
            }
            "repeat_one" -> {
                c.repeatMode = Player.REPEAT_MODE_ONE
                c.shuffleModeEnabled = false
            }
            "shuffle" -> {
                c.repeatMode = Player.REPEAT_MODE_ALL
                c.shuffleModeEnabled = true
            }
            else -> {
                c.repeatMode = Player.REPEAT_MODE_OFF
                c.shuffleModeEnabled = false
            }
        }
    }

    fun playQueue(
        items: List<QueuedPlaybackItem>,
        startIndex: Int,
        playMode: String,
    ) {
        if (items.isEmpty()) return
        val safeStart = startIndex.coerceIn(0, items.size - 1)
        sleepEndOfTrackFlag = false
        currentPlayMode = playMode
        queueItemsByMediaId.clear()

        val mediaItems = ArrayList<MediaItem>(items.size)
        items.forEachIndexed { idx, qi ->
            val mediaId = "${qi.track.canonicalKey}#$idx"
            queueItemsByMediaId[mediaId] = qi
            val metadata = MediaMetadata.Builder()
                .setTitle(qi.track.title)
                .setArtist(qi.albumTitle)
                .setAlbumTitle(qi.albumTitle)
                .build()
            mediaItems.add(
                MediaItem.Builder()
                    .setMediaId(mediaId)
                    .setUri(qi.uriString)
                    .setMediaMetadata(metadata)
                    .build(),
            )
        }

        runWithController { c ->
            c.setPlaybackSpeed(currentSpeed)
            applyPlayModeToPlayer(c, playMode)
            c.setMediaItems(mediaItems, safeStart, 0L)
            c.prepare()
            c.playWhenReady = true
            c.play()
        }

        val first = items[safeStart]
        _positionMsFlow.value = 0L
        _state.update {
            it.copy(
                track = first.track,
                albumTitle = first.albumTitle,
                coverUrl = first.coverUrl,
                coverAuthConfigId = first.coverAuthConfigId,
                lines = first.lines,
                isPlaying = controller?.isPlaying ?: false,
                positionMs = 0L,
                durationMs = 0L,
                speed = currentSpeed,
                sleepEndOfTrack = false,
                errorMessage = null,
            )
        }
        if (first.lines.isEmpty() && first.track.sidecarSubUri.isNotBlank()) {
            onNeedSidecarSubtitle?.invoke(first.track, first.albumTitle, first.coverUrl)
        }
    }

    fun playUri(
        uriString: String,
        track: MediaTrack?,
        albumTitle: String,
        coverUrl: String,
        lines: List<SubtitleLine>,
        playMode: String? = null,
        coverAuthConfigId: String = "",
    ) {
        sleepEndOfTrackFlag = false
        if (playMode != null) currentPlayMode = playMode
        queueItemsByMediaId.clear()
        runWithController { c ->
            c.setPlaybackSpeed(currentSpeed)
            applyPlayModeToPlayer(c, currentPlayMode)
            val metadata = MediaMetadata.Builder()
                .setTitle(track?.title ?: "字幕音轨")
                .setArtist(albumTitle)
                .setAlbumTitle(albumTitle)
                .build()
            val item = MediaItem.Builder()
                .setUri(uriString)
                .setMediaMetadata(metadata)
                .build()
            c.setMediaItem(item)
            c.prepare()
            c.playWhenReady = true
            c.play()
        }
        _positionMsFlow.value = 0L
        _state.update {
            it.copy(
                track = track,
                albumTitle = albumTitle,
                coverUrl = coverUrl,
                coverAuthConfigId = coverAuthConfigId,
                lines = lines,
                isPlaying = controller?.isPlaying ?: false,
                positionMs = 0L,
                durationMs = 0L,
                speed = currentSpeed,
                sleepEndOfTrack = false,
                errorMessage = null,
            )
        }
    }

    fun updateLines(lines: List<SubtitleLine>) {
        _state.update { it.copy(lines = lines) }
        runOnMain {
            val mid = controller?.currentMediaItem?.mediaId
            if (mid != null) updateLinesForMediaId(mid, lines)
        }
    }

    fun updateLinesForTrack(canonicalKey: String, lines: List<SubtitleLine>) {
        for ((mid, qi) in queueItemsByMediaId.entries.toList()) {
            if (qi.track.canonicalKey == canonicalKey) {
                queueItemsByMediaId[mid] = qi.copy(lines = lines)
            }
        }
        _state.update { cur ->
            if (cur.track?.canonicalKey == canonicalKey) cur.copy(lines = lines) else cur
        }
    }

    fun updateLinesForMediaId(mediaId: String, lines: List<SubtitleLine>) {
        val old = queueItemsByMediaId[mediaId]
        if (old != null) queueItemsByMediaId[mediaId] = old.copy(lines = lines)
        runOnMain {
            if (controller?.currentMediaItem?.mediaId == mediaId || old == null) {
                _state.update { it.copy(lines = lines) }
            }
        }
    }

    fun togglePlayPause() {
        runOnMain {
            val c = controller ?: return@runOnMain
            if (c.isPlaying) {
                c.pause()
            } else {
                when (c.playbackState) {
                    Player.STATE_ENDED -> {
                        c.seekTo(c.currentMediaItemIndex.coerceAtLeast(0), 0L)
                        c.play()
                    }
                    Player.STATE_IDLE -> {
                        c.prepare()
                        c.play()
                    }
                    Player.STATE_BUFFERING -> {
                        if (c.playWhenReady) c.pause() else c.play()
                    }
                    else -> c.play()
                }
            }
            syncFromPlayer()
        }
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        _positionMsFlow.value = target
        _state.update { it.copy(positionMs = target) }
        runWithController { c -> c.seekTo(target) }
    }

    fun seekBy(deltaMs: Long) {
        runWithController { c ->
            val target = (c.currentPosition + deltaMs).coerceAtLeast(0L)
            _positionMsFlow.value = target
            _state.update { it.copy(positionMs = target) }
            c.seekTo(target)
            syncFromPlayer()
        }
    }

    fun playNext() {
        runOnMain {
            val c = controller
            if (c != null && c.mediaItemCount > 1) {
                if (c.hasNextMediaItem()) {
                    c.seekToNextMediaItem()
                } else {
                    c.seekToDefaultPosition(0)
                }
                if (c.playbackState == Player.STATE_IDLE) {
                    c.prepare()
                    c.play()
                }
            } else {
                onNextTrackAction?.invoke()
            }
        }
    }

    fun playPrevious() {
        runOnMain {
            val c = controller
            if (c != null && c.mediaItemCount > 1) {
                if (c.hasPreviousMediaItem()) {
                    c.seekToPreviousMediaItem()
                } else {
                    c.seekToDefaultPosition(c.mediaItemCount - 1)
                }
                if (c.playbackState == Player.STATE_IDLE) {
                    c.prepare()
                    c.play()
                }
            } else {
                onPrevTrackAction?.invoke()
            }
        }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        currentSpeed = clamped
        runWithController { it.setPlaybackSpeed(clamped) }
        _state.update { it.copy(speed = clamped) }
    }

    fun setSwapChannels(enabled: Boolean) {
        PlaybackService.swapChannelsFlag.set(enabled)
    }

    fun setDisplayMode(mode: String) {
        _state.update { it.copy(displayMode = mode) }
    }

    fun setSleepTimer(minutes: Int) {
        sleepEndOfTrackFlag = false
        sleepStopAtMs = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        _state.update { it.copy(timerMinutesLeft = minutes.coerceAtLeast(0), sleepEndOfTrack = false) }
    }

    fun setSleepTimerEndOfTrack() {
        sleepStopAtMs = 0L
        sleepEndOfTrackFlag = true
        _state.update { it.copy(timerMinutesLeft = 0, sleepEndOfTrack = true) }
    }

    fun release() {
        positionJob?.cancel()
        runOnMain {
            controller?.let {
                runCatching {
                    it.removeListener(playerListener)
                    it.release()
                }
            }
            controller = null
            controllerFuture?.let { runCatching { MediaController.releaseFuture(it) } }
            controllerFuture = null
        }
    }
}
