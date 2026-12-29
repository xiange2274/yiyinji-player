package com.yiyinji.player.process

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yiyinji.player.R

/**
 * 翻译任务前台保活服务：
 * - 任务进行期间挂载静默低打扰进度通知（foregroundServiceType = dataSync）；
 * - 持有带 20 分钟超时兜底的 PARTIAL_WAKE_LOCK；
 * - 全部任务完成后立即释放并自停。
 */
class ProcessForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createProgressChannel(this)
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
            setReferenceCounted(false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseWakeLock()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }

        val title = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "正在翻译字幕…"
        val detail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty()
        val progress = intent?.getIntExtra(EXTRA_PROGRESS, -1) ?: -1

        val notif = buildNotification(title, detail, progress)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }
        runCatching { wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS) }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun releaseWakeLock() {
        runCatching {
            val wl = wakeLock
            if (wl != null && wl.isHeld) wl.release()
        }
    }

    private fun buildNotification(title: String, detail: String, progress: Int): Notification {
        createProgressChannel(this)
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                NOTIF_ID,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail.ifBlank { "后台保持高速识别与翻译中" })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (pi != null) builder.setContentIntent(pi)
        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "yiyinji_subtitle_progress"
        private const val NOTIF_ID = 4102
        private const val WAKE_LOCK_TAG = "YiyinjiPlayer:ProcessWakeLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 20L * 60L * 1000L

        private const val ACTION_UPDATE = "com.yiyinji.player.process.ACTION_UPDATE"
        private const val ACTION_STOP = "com.yiyinji.player.process.ACTION_STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_DETAIL = "detail"
        private const val EXTRA_PROGRESS = "progress"

        @Volatile
        private var running: Boolean = false

        private fun createProgressChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "字幕翻译进行中",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "翻译期间保持后台正常算力与网络，完成后自动关闭"
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(ch)
            }
        }

        fun updateProgress(context: Context, title: String, detail: String, progressPercent: Int) {
            runCatching {
                val appCtx = context.applicationContext
                val intent = Intent(appCtx, ProcessForegroundService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_DETAIL, detail)
                    putExtra(EXTRA_PROGRESS, progressPercent.coerceIn(0, 100))
                }
                running = true
                ContextCompat.startForegroundService(appCtx, intent)
            }
        }

        fun stop(context: Context) {
            if (!running) return
            running = false
            runCatching {
                val appCtx = context.applicationContext
                val intent = Intent(appCtx, ProcessForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                appCtx.startService(intent)
            }
        }
    }
}
