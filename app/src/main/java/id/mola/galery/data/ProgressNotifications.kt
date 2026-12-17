package id.mola.galery.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import id.mola.galery.MainActivity
import java.util.concurrent.ConcurrentHashMap

object MolaNotifications {
    const val INDEXING_ID = 4101
    const val FEATURE_DOWNLOAD_ID = 4102
    const val ERASER_DOWNLOAD_ID = 4103
    const val COMPLETION_OFFSET = 100
    private const val CHANNEL_ID = "mola_progress"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Indexing and downloads",
            NotificationManager.IMPORTANCE_LOW
        )
        channel.description = "Progress while Mola indexes your media or downloads models"
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    fun buildProgress(
        context: Context,
        id: Int,
        title: String,
        text: String,
        percent: Int
    ): Notification {
        ensureChannel(context)
        val openIntent = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            context,
            id + 1000,
            Intent(context, MolaProgressService::class.java).apply {
                action = MolaProgressService.ACTION_CANCEL
                putExtra(MolaProgressService.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                if (id == INDEXING_ID) {
                    android.R.drawable.stat_notify_sync
                } else {
                    android.R.drawable.stat_sys_download
                }
            )
            .setContentTitle(title)
            .setContentText(text)
            .setSubText("$percent%")
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    fun showCompletion(context: Context, id: Int, title: String, text: String) {
        ensureChannel(context)
        val openIntent = PendingIntent.getActivity(
            context,
            id + COMPLETION_OFFSET,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openIntent)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(id + COMPLETION_OFFSET, notification)
        }
    }

    fun cancel(context: Context, id: Int) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(id)
        }
    }
}

class MolaProgressService : Service() {
    private val active = LinkedHashMap<Int, Notification>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE -> {
                val id = intent.getIntExtra(EXTRA_ID, 0)
                if (id != 0) {
                    val notification = MolaNotifications.buildProgress(
                        this,
                        id,
                        intent.getStringExtra(EXTRA_TITLE).orEmpty(),
                        intent.getStringExtra(EXTRA_TEXT).orEmpty(),
                        intent.getIntExtra(EXTRA_PERCENT, 0)
                    )
                    active[id] = notification
                    promote()
                    for ((otherId, other) in active) {
                        if (otherId != foregroundId) {
                            runCatching {
                                getSystemService(NotificationManager::class.java)
                                    ?.notify(otherId, other)
                            }
                        }
                    }
                }
            }
            ACTION_STOP -> {
                val id = intent.getIntExtra(EXTRA_ID, 0)
                active.remove(id)
                MolaNotifications.cancel(this, id)
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    foregroundId = 0
                    stopSelf()
                } else {
                    promote()
                }
            }
            ACTION_CANCEL -> {
                val id = intent.getIntExtra(EXTRA_ID, 0)
                cancelCallbacks.remove(id)?.invoke()
            }
            else -> {
                if (active.isEmpty()) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private var foregroundId = 0

    private fun promote() {
        val first = active.entries.firstOrNull() ?: return
        foregroundId = first.key
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    first.key,
                    first.value,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(first.key, first.value)
            }
        }
    }

    companion object {
        const val ACTION_UPDATE = "id.mola.galery.progress.UPDATE"
        const val ACTION_STOP = "id.mola.galery.progress.STOP"
        const val ACTION_CANCEL = "id.mola.galery.progress.CANCEL"
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_PERCENT = "percent"

        private val cancelCallbacks = ConcurrentHashMap<Int, () -> Unit>()

        fun registerCancel(id: Int, callback: () -> Unit) {
            cancelCallbacks[id] = callback
        }

        fun unregisterCancel(id: Int) {
            cancelCallbacks.remove(id)
        }

        fun update(
            context: Context,
            id: Int,
            title: String,
            text: String,
            percent: Int
        ) {
            val intent = Intent(context, MolaProgressService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_PERCENT, percent.coerceIn(0, 100))
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure {
                    runCatching {
                        context.getSystemService(NotificationManager::class.java)?.notify(
                            id,
                            MolaNotifications.buildProgress(context, id, title, text, percent)
                        )
                    }
                }
        }

        fun stop(context: Context, id: Int) {
            unregisterCancel(id)
            val intent = Intent(context, MolaProgressService::class.java).apply {
                action = ACTION_STOP
                putExtra(EXTRA_ID, id)
            }
            val sent = runCatching { context.startService(intent) }.isSuccess
            if (!sent) MolaNotifications.cancel(context, id)
        }
    }
}

class MolaProgressNotifier(
    private val context: Context,
    private val id: Int,
    private val title: String,
    private val delayMs: Long = 0L,
    private val onCancel: (() -> Unit)? = null
) {
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var finished = false
    private var lastPercent = -1
    private var pendingPercent = 0
    private var pendingText = ""
    private val startedAtMs = System.currentTimeMillis()
    private val startRunnable = Runnable {
        if (!finished) {
            started = true
            push(pendingPercent, pendingText)
        }
    }

    fun update(percent: Int, text: String) {
        if (finished) return
        pendingPercent = percent.coerceIn(0, 100)
        pendingText = text
        if (started) {
            if (pendingPercent != lastPercent) push(pendingPercent, pendingText)
        } else if (delayMs <= 0L) {
            started = true
            push(pendingPercent, pendingText)
        } else if (lastPercent == -1) {
            lastPercent = -2
            handler.postDelayed(startRunnable, delayMs)
        }
    }

    private fun push(percent: Int, text: String) {
        lastPercent = percent
        onCancel?.let { MolaProgressService.registerCancel(id, it) }
        MolaProgressService.update(context, id, title, text, percent)
    }

    fun finish(completionTitle: String? = null, completionText: String? = null) {
        if (finished) return
        finished = true
        handler.removeCallbacks(startRunnable)
        if (started) {
            MolaProgressService.stop(context, id)
            if (completionTitle != null && completionText != null) {
                MolaNotifications.showCompletion(context, id, completionTitle, completionText)
            }
        } else {
            MolaProgressService.unregisterCancel(id)
        }
    }

    fun elapsedMs(): Long = System.currentTimeMillis() - startedAtMs

    val isStarted: Boolean get() = started
}
