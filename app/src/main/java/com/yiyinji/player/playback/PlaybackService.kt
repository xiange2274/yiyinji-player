package com.yiyinji.player.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.yiyinji.player.MainActivity
import com.yiyinji.player.model.SettingsStore
import com.yiyinji.player.source.webdav.WebDavAuthRegistry
import okhttp3.OkHttpClient
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 左右声道交换 AudioProcessor（16-bit PCM 立体声逐帧交换 L/R 字节）。
 */
@OptIn(UnstableApi::class)
class ChannelSwapProcessor(private val enabledFlag: AtomicBoolean) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount == 2) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - pos
        if (size <= 0) return
        val out = replaceOutputBuffer(size)
        if (enabledFlag.get()) {
            var i = pos
            while (i + 3 < limit) {
                val l0 = inputBuffer.get(i)
                val l1 = inputBuffer.get(i + 1)
                out.put(inputBuffer.get(i + 2))
                out.put(inputBuffer.get(i + 3))
                out.put(l0)
                out.put(l1)
                i += 4
            }
            while (i < limit) {
                out.put(inputBuffer.get(i))
                i++
            }
            inputBuffer.position(limit)
        } else {
            out.put(inputBuffer)
        }
        out.flip()
    }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    companion object {
        val swapChannelsFlag = AtomicBoolean(false)

        @Volatile private var activePlayerRef: ExoPlayer? = null

        fun setPauseOnUnplugEnabled(enabled: Boolean) {
            val p = activePlayerRef ?: return
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching { p.setHandleAudioBecomingNoisy(enabled) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val settingsStore = SettingsStore(applicationContext)
        WebDavAuthRegistry.updateConfigs(settingsStore.loadWebDavConfigs())

        val streamingClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(WebDavAuthRegistry.createAuthInterceptor())
            .build()

        val okHttpDataSourceFactory = OkHttpDataSource.Factory(streamingClient)
        val defaultDataSourceFactory = DefaultDataSource.Factory(this, okHttpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(defaultDataSourceFactory)

        val swapProcessor = ChannelSwapProcessor(swapChannelsFlag)
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessorChain(DefaultAudioSink.DefaultAudioProcessorChain(swapProcessor))
                    .build()
            }
        }

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        val initialPauseOnUnplug = settingsStore.load().pauseOnUnplug
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(initialPauseOnUnplug)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        exoPlayer = player
        activePlayerRef = player

        val openIntent = packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent.apply {
                putExtra("from_media_session", true)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(pi)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer
        if (player != null && !player.playWhenReady) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (activePlayerRef === exoPlayer) activePlayerRef = null
        mediaSession?.let {
            it.player.release()
            it.release()
        }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }
}
