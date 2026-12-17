package id.mola.galery.data

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf

class IndexingWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val items = loadMedia(applicationContext) ?: return Result.retry()
        val hidden = applicationContext
            .getSharedPreferences("mola", Context.MODE_PRIVATE)
            .getStringSet("hidden", emptySet()).orEmpty()
        val visible = items.filter {
            !it.name.startsWith(".hide-mola.") && !it.name.startsWith(".trash-mola.") &&
                it.uriString !in hidden
        }
        Log.d("MolaInsights", "worker start items=" + visible.size)
        scanMediaInsights(applicationContext, visible) { updated ->
            setProgressAsync(
                workDataOf(
                    "scanning" to updated.scanning,
                    "progress" to (updated.progress * 100).toInt()
                )
            )
        }
        Log.d("MolaInsights", "worker done")
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            Log.d("MolaInsights", "worker schedule requested")
            val request = OneTimeWorkRequestBuilder<IndexingWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "mola-indexing",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
