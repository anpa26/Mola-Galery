package id.mola.galery.data

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class ThumbnailWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val items = loadMedia(applicationContext) ?: return Result.retry()
        val preferences = applicationContext.getSharedPreferences("mola", Context.MODE_PRIVATE)
        val hiddenUris = preferences.getStringSet("hidden", emptySet()).orEmpty()
        val visible = items.filter {
            !it.name.startsWith(".hide-mola.") && !it.name.startsWith(".trash-mola.") &&
                it.uriString !in hiddenUris
        }.take(1500)
        val columns = preferences.getInt("grid_columns", 3).coerceIn(3, 15)
        val widthPx = applicationContext.resources.displayMetrics.widthPixels
        val size = gridThumbSize(widthPx, columns)
        val missing = visible.filter { !ThumbnailDiskCache.exists(applicationContext, it, size) }
        Log.d("MolaThumbs", "pregen start total=" + visible.size + " missing=" + missing.size + " size=" + size)
        val gate = Semaphore(4)
        coroutineScope {
            missing.map { item ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        if (!isStopped) {
                            runCatching { ThumbnailDiskCache.generateForItem(applicationContext, item, size) }
                        }
                    }
                }
            }.awaitAll()
        }
        ThumbnailDiskCache.prune(applicationContext)
        Log.d("MolaThumbs", "pregen done")
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<ThumbnailWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresDeviceIdle(true)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "mola-thumbs",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
