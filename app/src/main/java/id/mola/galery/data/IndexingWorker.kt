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
        if (!IndexingModel.isDownloaded(applicationContext) &&
            !isMolaLighterIndexEnabled(applicationContext)
        ) {
            Log.d("MolaInsights", "worker skipped, indexing model not downloaded")
            return Result.success()
        }
        val items = loadMedia(applicationContext) ?: return Result.retry()
        val prefs = applicationContext
            .getSharedPreferences("mola", Context.MODE_PRIVATE)
        val hidden = prefs.getStringSet("hidden", emptySet()).orEmpty()
            .map { canonicalHiddenUri(it).toString() }.toSet()
        val trash = prefs.getStringSet("mola_trash", emptySet()).orEmpty()
            .map { canonicalHiddenUri(it).toString() }.toSet()
        val visible = items.filter {
            !it.name.startsWith(".hide-mola.") && !it.name.startsWith(".trash-mola.") &&
                it.uriString !in hidden && it.uriString !in trash
        }
        val reindexAlbum = inputData.getString("reindex_album")
        val forceReindexKeys = if (reindexAlbum == null) {
            emptySet()
        } else {
            visible.filter { it.album == reindexAlbum }
                .map { scanKey(it) }
                .toSet()
        }
        Log.d(
            "MolaInsights",
            "worker start items=" + visible.size +
                " reindexAlbum=" + reindexAlbum +
                " force=" + forceReindexKeys.size
        )
        val scope = CoroutineScope(currentCoroutineContext())
        var foregroundJob: Job? = null
        var foregroundStarted = false
        var scanStartedAtMs = 0L
        var latestPercent = 0f
        var scanComplete = false
        MolaProgressService.registerCancel(MolaNotifications.INDEXING_ID) {
            WorkManager.getInstance(applicationContext).cancelUniqueWork("mola-indexing")
        }
        try {
            val result = scanMediaInsights(
                applicationContext,
                visible,
                onScanActive = { scanning, progress ->
                    if (scanning) {
                        latestPercent = (progress * 100f).coerceIn(0f, 100f)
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
                },
                forceReindexKeys = forceReindexKeys
            ) { updated ->
                setProgressAsync(
                    workDataOf(
                        "scanning" to updated.scanning,
                        "progress" to (updated.progress * 100f).coerceIn(0f, 100f)
                    )
                )
            }
            scanComplete = result.complete && scanStartedAtMs > 0L
            if (!result.complete) {
                Log.d("MolaInsights", "worker incomplete, will retry")
                return Result.retry()
            }
        } catch (error: kotlinx.coroutines.CancellationException) {
            Log.d("MolaInsights", "worker cancelled")
            throw error
        } catch (error: Throwable) {
            Log.d(
                "MolaInsights",
                "worker failed " + error.javaClass.simpleName + ": " + error.message
            )
            return Result.retry()
        } finally {
            foregroundJob?.cancel()
            MolaProgressService.unregisterCancel(MolaNotifications.INDEXING_ID)
            if (scanComplete && foregroundStarted &&
                System.currentTimeMillis() - scanStartedAtMs >= 15000
            ) {
                MolaNotifications.showCompletion(
                    applicationContext,
                    MolaNotifications.INDEXING_ID,
                    "Indexing complete",
                    "People, pets, places, and search are up to date"
                )
            } else if (foregroundStarted) {
                MolaNotifications.cancel(
                    applicationContext,
                    MolaNotifications.INDEXING_ID
                )
            }
        }
        Log.d("MolaInsights", "worker done")
        return Result.success()
    }

    private fun notifyProgress(percent: Float) {
        MolaNotifications.notifyProgress(
            applicationContext,
            MolaNotifications.INDEXING_ID,
            "Mola is recognizing your media",
            "",
            percent
        )
    }

    companion object {
        fun schedule(
            context: Context,
            replace: Boolean = false,
            reindexAlbum: String? = null
        ) {
            if (!IndexingModel.isDownloaded(context) &&
                !isMolaLighterIndexEnabled(context)
            ) {
                Log.d("MolaInsights", "worker schedule skipped, indexing model not downloaded")
                return
            }
            Log.d("MolaInsights", "worker schedule requested reindexAlbum=" + reindexAlbum)
            val requestBuilder = OneTimeWorkRequestBuilder<IndexingWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            if (reindexAlbum != null) {
                requestBuilder.setInputData(
                    workDataOf("reindex_album" to reindexAlbum)
                )
            }
            val request = requestBuilder.build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "mola-indexing",
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
