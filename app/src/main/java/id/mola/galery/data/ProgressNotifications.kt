package id.mola.galery.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import id.mola.galery.MainActivity
import id.mola.galery.R
import java.util.concurrent.ConcurrentHashMap

object MolaNotifications {
    const val INDEXING_ID = 4101
    const val FEATURE_DOWNLOAD_ID = 4102
    const val ERASER_DOWNLOAD_ID = 4103
    const val INDEXING_DOWNLOAD_ID = 4104
    const val STABILIZER_DOWNLOAD_ID = 4105
    const val COMPLETION_OFFSET = 100
    private const val CHANNEL_ID = "mola_progress"

    @Volatile
    private var channelEnsured = false

    fun ensureChannel(context: Context) {
        if (channelEnsured || Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Mola Recognizing Service",
            NotificationManager.IMPORTANCE_LOW
        )
        channel.description = "Mola is recognizing your media"
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
        channelEnsured = true
    }

    fun percentLabel(percent: Float): String {
        val clamped = percent.coerceIn(0f, 100f)
        return if (clamped < 10f) {
            String.format(java.util.Locale.US, "%.1f%%", clamped)
        } else {
            "${clamped.toInt()}%"
        }
    }

    fun buildProgress(
        context: Context,
        id: Int,
        title: String,
        text: String,
        percent: Int
    ): Notification = buildProgress(context, id, title, text, percent.toFloat())

    fun buildProgress(
        context: Context,
        id: Int,
        title: String,
        text: String,
        percent: Float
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
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mola)
            .setContentTitle(title)
        if (text.isNotBlank()) builder.setContentText(text)
        return builder
            .setSubText(percentLabel(percent))
            .setProgress(1000, (percent.coerceIn(0f, 100f) * 10).toInt(), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    fun notifyProgress(context: Context, id: Int, title: String, text: String, percent: Int) =
        notifyProgress(context, id, title, text, percent.toFloat())

    fun notifyProgress(context: Context, id: Int, title: String, text: String, percent: Float) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(
                id,
                buildProgress(context, id, title, text, percent)
            )
        }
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
            .setSmallIcon(R.drawable.ic_stat_mola)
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
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            val id = intent.getIntExtra(EXTRA_ID, 0)
            cancelCallbacks.remove(id)?.invoke()
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    companion object {
        const val ACTION_CANCEL = "id.mola.galery.progress.CANCEL"
        const val EXTRA_ID = "id"

        private val cancelCallbacks = ConcurrentHashMap<Int, () -> Unit>()

        fun registerCancel(id: Int, callback: () -> Unit) {
            cancelCallbacks[id] = callback
        }

        fun unregisterCancel(id: Int) {
            cancelCallbacks.remove(id)
        }
    }
}
