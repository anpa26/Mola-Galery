package id.mola.galery.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class OptionalModelState(
    val downloaded: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val error: String? = null
)

object ModelCdn {
    const val FEATURE_BASE_URL =
        "https://github.com/anpa26/Mola-Galery/releases/download/models-v1/"
    const val AI_ERASER_BASE_URL =
        "https://huggingface.co/latentdivergence/realvis51-inpaint-int8-onnx/resolve/" +
            "e88bf97b8ab87725d635a825768511539c5163c6/"
}

abstract class OptionalModelPack(
    val packKey: String,
    private val dirName: String,
    private val baseUrl: String,
    val files: List<Pair<String, Long>>,
    val displayName: String,
    val notificationId: Int
) {
    val totalBytes: Long = files.sumOf { it.second }
    val uniqueWorkName: String get() = "mola-model-download-$packKey"

    @Volatile
    private var downloadActive = false
    private val mutableState = MutableStateFlow(OptionalModelState())
    val state: StateFlow<OptionalModelState> = mutableState

    fun modelDir(context: Context): File = File(context.filesDir, "models/$dirName")

    fun file(context: Context, path: String): File = File(modelDir(context), path)

    fun isDownloaded(context: Context): Boolean =
        files.all { (path, size) -> file(context, path).let { it.isFile && it.length() == size } }

    fun presentBytes(context: Context): Long = files.sumOf { (path, size) ->
        val target = file(context, path)
        val part = File(target.parentFile, target.name + ".part")
        when {
            target.isFile && target.length() == size -> size
            part.isFile -> minOf(part.length(), size)
            else -> 0L
        }
    }

    fun currentPercent(context: Context): Int {
        val present = if (isDownloaded(context)) totalBytes else presentBytes(context)
        return (present.toFloat() / totalBytes.toFloat() * 100).toInt().coerceIn(0, 100)
    }

    fun refresh(context: Context) {
        if (downloadActive) return
        val done = isDownloaded(context)
        val present = if (done) totalBytes else presentBytes(context)
        mutableState.value = OptionalModelState(
            downloaded = done,
            progress = if (done) 1f else present.toFloat() / totalBytes.toFloat(),
            downloadedBytes = present
        )
    }

    fun startDownload(context: Context) {
        val appContext = context.applicationContext
        if (isDownloaded(appContext)) {
            refresh(appContext)
            return
        }
        val present = presentBytes(appContext)
        mutableState.value = OptionalModelState(
            downloaded = false,
            downloading = true,
            progress = present.toFloat() / totalBytes.toFloat(),
            downloadedBytes = present
        )
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.KEY_PACK to packKey))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            uniqueWorkName,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelDownload(context: Context) {
        val appContext = context.applicationContext
        WorkManager.getInstance(appContext).cancelUniqueWork(uniqueWorkName)
        if (!downloadActive) refresh(appContext)
    }

    suspend fun performDownload(context: Context, onProgress: (Int) -> Unit) {
        downloadActive = true
        val present = presentBytes(context)
        mutableState.value = OptionalModelState(
            downloaded = false,
            downloading = true,
            progress = present.toFloat() / totalBytes.toFloat(),
            downloadedBytes = present
        )
        onProgress(currentPercent(context))
        try {
            downloadAll(context, onProgress)
            mutableState.value = OptionalModelState(
                downloaded = true,
                progress = 1f,
                downloadedBytes = totalBytes
            )
        } finally {
            downloadActive = false
        }
    }

    fun markDownloadFailed(context: Context, error: Throwable) {
        val present = presentBytes(context)
        mutableState.value = OptionalModelState(
            downloaded = false,
            progress = present.toFloat() / totalBytes.toFloat(),
            downloadedBytes = present,
            error = error.message ?: "Download failed"
        )
    }

    private suspend fun downloadAll(context: Context, onProgress: (Int) -> Unit) {
        var completedBytes = 0L
        for ((path, size) in files) {
            currentCoroutineContext().ensureActive()
            val target = file(context, path)
            if (target.isFile && target.length() == size) {
                completedBytes += size
                publish(completedBytes, onProgress)
                continue
            }
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, target.name + ".part")
            if (part.isFile && part.length() > size) part.delete()
            var existing = if (part.isFile) part.length() else 0L
            val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30000
                readTimeout = 60000
                instanceFollowRedirects = true
                if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
            }
            try {
                val code = connection.responseCode
                if (existing > 0L && code == HttpURLConnection.HTTP_OK) {
                    part.delete()
                    existing = 0L
                } else if (code != HttpURLConnection.HTTP_OK &&
                    code != HttpURLConnection.HTTP_PARTIAL
                ) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }
                connection.inputStream.use { input ->
                    FileOutputStream(part, existing > 0L).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var written = existing
                        publish(completedBytes + written, onProgress)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            publish(completedBytes + written, onProgress)
                        }
                        output.flush()
                    }
                }
            } finally {
                connection.disconnect()
            }
            if (!part.isFile || part.length() != size) {
                throw IllegalStateException("Download incomplete, tap Download to resume")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            completedBytes += size
            publish(completedBytes, onProgress)
        }
        if (!isDownloaded(context)) {
            throw IllegalStateException("Model files are incomplete, tap Download to resume")
        }
    }

    private fun publish(bytes: Long, onProgress: (Int) -> Unit) {
        val clamped = bytes.coerceIn(0L, totalBytes)
        val progress = clamped.toFloat() / totalBytes.toFloat()
        mutableState.value = OptionalModelState(
            downloaded = false,
            downloading = true,
            progress = progress,
            downloadedBytes = clamped
        )
        onProgress((progress * 100).toInt().coerceIn(0, 100))
    }
}


object FeatureModel : OptionalModelPack(
    packKey = "feature",
    dirName = "feature",
    baseUrl = ModelCdn.FEATURE_BASE_URL,
    displayName = "Mola Galery Feature",
    notificationId = MolaNotifications.FEATURE_DOWNLOAD_ID,
    files = listOf(
        "efficientdet_lite0.tflite" to 4563519L,
        "mobilenet_v3_embedder.tflite" to 4117670L,
        "nima_aesthetic.tflite" to 6448632L,
        "raft_small.onnx" to 4296852L,
        "realesr_general_x4v3.tflite" to 3549456L,
        "sface_int8.onnx" to 9896933L,
        "depth_anything_v2_small_q8.onnx" to 27258801L,
        "birefnet_lite_512_fp16.onnx" to 100426205L,
        "yunet_face.onnx" to 232589L
    )
)

object AiEraserModel : OptionalModelPack(
    packKey = "ai-eraser",
    dirName = "ai-eraser",
    baseUrl = ModelCdn.AI_ERASER_BASE_URL,
    displayName = "AI Eraser",
    notificationId = MolaNotifications.ERASER_DOWNLOAD_ID,
    files = listOf(
        "text_encoder/model.onnx" to 419223L,
        "text_encoder/model_int8.onnx.data" to 123424512L,
        "tokenizer/merges.txt" to 573514L,
        "tokenizer/vocab.json" to 1109372L,
        "unet/model.onnx" to 1890121L,
        "unet/model_int8.onnx.data" to 860944640L,
        "vae_decoder/model.onnx" to 198078197L,
        "vae_encoder/model.onnx" to 136756675L
    )
)

class ModelDownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    private val pack: OptionalModelPack?
        get() = when (inputData.getString(KEY_PACK)) {
            FeatureModel.packKey -> FeatureModel
            AiEraserModel.packKey -> AiEraserModel
            else -> null
        }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val modelPack = pack ?: FeatureModel
        val notification = MolaNotifications.buildProgress(
            applicationContext,
            modelPack.notificationId,
            "Downloading ${modelPack.displayName}",
            "",
            modelPack.currentPercent(applicationContext)
        )
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(
                modelPack.notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(modelPack.notificationId, notification)
        }
    }

    override suspend fun doWork(): Result {
        val modelPack = pack ?: return Result.failure()
        MolaProgressService.registerCancel(modelPack.notificationId) {
            WorkManager.getInstance(applicationContext).cancelUniqueWork(modelPack.uniqueWorkName)
        }
        var lastPercent = -1
        try {
            runCatching { setForeground(getForegroundInfo()) }
            modelPack.performDownload(applicationContext) { percent ->
                if (percent != lastPercent) {
                    lastPercent = percent
                    MolaNotifications.notifyProgress(
                        applicationContext,
                        modelPack.notificationId,
                        "Downloading ${modelPack.displayName}",
                        "",
                        percent
                    )
                }
            }
            MolaNotifications.showCompletion(
                applicationContext,
                modelPack.notificationId,
                "${modelPack.displayName} downloaded",
                "The model is ready to use on this device"
            )
            return Result.success()
        } catch (error: CancellationException) {
            MolaNotifications.cancel(applicationContext, modelPack.notificationId)
            modelPack.refresh(applicationContext)
            throw error
        } catch (error: Throwable) {
            modelPack.markDownloadFailed(applicationContext, error)
            MolaNotifications.showCompletion(
                applicationContext,
                modelPack.notificationId,
                "${modelPack.displayName} download paused",
                "Tap Download in Mola to resume where it stopped"
            )
            return Result.failure()
        } finally {
            MolaProgressService.unregisterCancel(modelPack.notificationId)
        }
    }

    companion object {
        const val KEY_PACK = "pack"
    }
}
