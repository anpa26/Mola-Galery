package id.mola.galery.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class IndexingWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = MolaNotifications.buildProgress(
            applicationContext,
            MolaNotifications.INDEXING_ID,
            "Mola is recognizing your media",
            "",
            0
        )
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(
                MolaNotifications.INDEXING_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(MolaNotifications.INDEXING_ID, notification)
        }
    }

    override suspend fun doWork(): Result {
        if (!IndexingModel.isDownloaded(applicationContext)) {
            Log.d("MolaInsights", "worker skipped, indexing model not downloaded")
            return Result.success()
        }
        val items = loadMedia(applicationContext) ?: return Result.retry()
        val hidden = applicationContext
            .getSharedPreferences("mola", Context.MODE_PRIVATE)
            .getStringSet("hidden", emptySet()).orEmpty()
        val visible = items.filter {
            !it.name.startsWith(".hide-mola.") && !it.name.startsWith(".trash-mola.") &&
                it.uriString !in hidden
        }
        Log.d("MolaInsights", "worker start items=" + visible.size)
        val scope = CoroutineScope(currentCoroutineContext())
        var foregroundJob: Job? = null
        var foregroundStarted = false
        var scanStartedAtMs = 0L
        var latestPercent = 0
        MolaProgressService.registerCancel(MolaNotifications.INDEXING_ID) {
            WorkManager.getInstance(applicationContext).cancelUniqueWork("mola-indexing")
        }
        try {
            scanMediaInsights(
                applicationContext,
                visible,
                onScanActive = { scanning, progress ->
                    if (scanning) {
                        latestPercent = (progress * 100).toInt().coerceIn(0, 100)
                        if (scanStartedAtMs == 0L) {
                            scanStartedAtMs = System.currentTimeMillis()
                            foregroundJob = scope.launch {
                                delay(1500)
                                runCatching { setForeground(getForegroundInfo()) }
                                foregroundStarted = true
                                notifyProgress(latestPercent)
                            }
                        } else if (foregroundStarted) {
                            notifyProgress(latestPercent)
                        }
                    }
                }
            ) { updated ->
                setProgressAsync(
                    workDataOf(
                        "scanning" to updated.scanning,
                        "progress" to (updated.progress * 100).toInt()
                    )
                )
            }
        } finally {
            foregroundJob?.cancel()
            MolaProgressService.unregisterCancel(MolaNotifications.INDEXING_ID)
            if (foregroundStarted && scanStartedAtMs > 0L &&
                System.currentTimeMillis() - scanStartedAtMs >= 15000
            ) {
                MolaNotifications.showCompletion(
                    applicationContext,
                    MolaNotifications.INDEXING_ID,
                    "Indexing complete",
                    "People, pets, places, and search are up to date"
                )
            }
        }
        Log.d("MolaInsights", "worker done")
        return Result.success()
    }

    private fun notifyProgress(percent: Int) {
        MolaNotifications.notifyProgress(
            applicationContext,
            MolaNotifications.INDEXING_ID,
            "Mola is recognizing your media",
            "",
            percent
        )
    }

    companion object {
        fun schedule(context: Context, replace: Boolean = false) {
            if (!IndexingModel.isDownloaded(context)) {
                Log.d("MolaInsights", "worker schedule skipped, indexing model not downloaded")
                return
            }
            Log.d("MolaInsights", "worker schedule requested")
            val request = OneTimeWorkRequestBuilder<IndexingWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "mola-indexing",
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}

class FastFaceIndexWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = MolaNotifications.buildProgress(
            applicationContext,
            MolaNotifications.INDEXING_ID,
            "Mola is recognizing your media",
            "",
            0
        )
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(
                MolaNotifications.INDEXING_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(MolaNotifications.INDEXING_ID, notification)
        }
    }

    override suspend fun doWork(): Result {
        if (!IndexingModel.isDownloaded(applicationContext)) return Result.success()
        val items = loadMedia(applicationContext) ?: return Result.retry()
        val hidden = applicationContext
            .getSharedPreferences("mola", Context.MODE_PRIVATE)
            .getStringSet("hidden", emptySet()).orEmpty()
        val visible = items.filter {
            !it.name.startsWith(".hide-mola.") && !it.name.startsWith(".trash-mola.") &&
                it.uriString !in hidden
        }
        val scope = CoroutineScope(currentCoroutineContext())
        var foregroundJob: Job? = null
        var foregroundStarted = false
        var scanStartedAtMs = 0L
        var latestPercent = 0
        MolaProgressService.registerCancel(MolaNotifications.INDEXING_ID) {
            WorkManager.getInstance(applicationContext)
                .cancelUniqueWork("mola-fast-face-index")
        }
        try {
            fastFaceIndex(
                applicationContext,
                visible,
                onScanActive = { scanning, progress ->
                    if (scanning) {
                        latestPercent = (progress * 100).toInt().coerceIn(0, 100)
                        if (scanStartedAtMs == 0L) {
                            scanStartedAtMs = System.currentTimeMillis()
                            foregroundJob = scope.launch {
                                delay(1500)
                                runCatching { setForeground(getForegroundInfo()) }
                                foregroundStarted = true
                                notifyProgress(latestPercent)
                            }
                        } else if (foregroundStarted) {
                            notifyProgress(latestPercent)
                        }
                    }
                }
            ) { updated ->
                setProgressAsync(
                    workDataOf(
                        "scanning" to updated.scanning,
                        "progress" to (updated.progress * 100).toInt()
                    )
                )
            }
        } finally {
            foregroundJob?.cancel()
            MolaProgressService.unregisterCancel(MolaNotifications.INDEXING_ID)
            if (foregroundStarted && scanStartedAtMs > 0L &&
                System.currentTimeMillis() - scanStartedAtMs >= 15000
            ) {
                MolaNotifications.showCompletion(
                    applicationContext,
                    MolaNotifications.INDEXING_ID,
                    "Indexing complete",
                    "People, pets, places, and search are up to date"
                )
            }
        }
        return Result.success()
    }

    private fun notifyProgress(percent: Int) {
        MolaNotifications.notifyProgress(
            applicationContext,
            MolaNotifications.INDEXING_ID,
            "Mola is recognizing your media",
            "",
            percent
        )
    }

    companion object {
        fun schedule(context: Context) {
            if (!IndexingModel.isDownloaded(context)) return
            val request = OneTimeWorkRequestBuilder<FastFaceIndexWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "mola-fast-face-index",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }
    }
}
