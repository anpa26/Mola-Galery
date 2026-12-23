package id.mola.galery.data

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class ViewerCacheWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val items = loadMedia(applicationContext) ?: return Result.retry()
        val hidden = applicationContext
            .getSharedPreferences("mola", Context.MODE_PRIVATE)
            .getStringSet("hidden", emptySet()).orEmpty()
        val candidates = items.filter {
            !it.name.startsWith(".hide-mola.") && !it.name.startsWith(".trash-mola.") &&
                it.uriString !in hidden && ViewerImageCache.isDiskEligibleItem(it)
        }
        val missing = candidates
            .filter { !ViewerImageCache.diskExists(applicationContext, it) }
            .take(MAX_ITEMS)
        Log.d(
            "MolaViewerCache",
            "pregen start total=" + candidates.size + " missing=" + missing.size +
                " diskMb=" + ViewerImageCache.diskBytes(applicationContext) / (1024 * 1024)
        )
        val gate = Semaphore(2)
        coroutineScope {
            missing.map { item ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        while (!isStopped && ViewerImageCache.isHighPriorityLoading()) {
                            delay(250)
                        }
                        if (!isStopped &&
                            ViewerImageCache.diskBytes(applicationContext) < DISK_BUDGET_BYTES
                        ) {
                            runCatching {
                                ViewerImageCache.pregenerateDisk(applicationContext, item)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        Log.d(
            "MolaViewerCache",
            "pregen done diskMb=" +
                ViewerImageCache.diskBytes(applicationContext) / (1024 * 1024)
        )
        return Result.success()
    }

    companion object {
        private const val MAX_ITEMS = 1500
        private const val DISK_BUDGET_BYTES = 300L * 1024 * 1024

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<ViewerCacheWorker>()
                .setInitialDelay(5, TimeUnit.SECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresDeviceIdle(true)
                        .setRequiresBatteryNotLow(true)
                        .setRequiresStorageNotLow(true)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "mola-viewer-cache",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
