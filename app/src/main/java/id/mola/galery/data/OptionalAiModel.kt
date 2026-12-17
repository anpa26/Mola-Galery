package id.mola.galery.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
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
    private val dirName: String,
    private val baseUrl: String,
    val files: List<Pair<String, Long>>,
    private val displayName: String,
    private val notificationId: Int
) {
    val totalBytes: Long = files.sumOf { it.second }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private var notifier: MolaProgressNotifier? = null
    private val mutableState = MutableStateFlow(OptionalModelState())
    val state: StateFlow<OptionalModelState> = mutableState

    fun modelDir(context: Context): File = File(context.filesDir, "models/$dirName")

    fun file(context: Context, path: String): File = File(modelDir(context), path)

    fun isDownloaded(context: Context): Boolean =
        files.all { (path, size) -> file(context, path).let { it.isFile && it.length() == size } }

    fun refresh(context: Context) {
        if (downloadJob?.isActive == true) return
        val done = isDownloaded(context)
        val present = files.sumOf { (path, size) ->
            val target = file(context, path)
            val part = File(target.parentFile, target.name + ".part")
            when {
                target.isFile && target.length() == size -> size
                part.isFile -> minOf(part.length(), size)
                else -> 0L
            }
        }
        mutableState.value = OptionalModelState(
            downloaded = done,
            progress = if (done) 1f else present.toFloat() / totalBytes.toFloat(),
            downloadedBytes = if (done) totalBytes else present
        )
    }

    fun startDownload(context: Context) {
        if (downloadJob?.isActive == true) return
        val appContext = context.applicationContext
        if (isDownloaded(appContext)) {
            refresh(appContext)
            return
        }
        val activeNotifier = MolaProgressNotifier(
            appContext,
            notificationId,
            "Downloading $displayName",
            onCancel = { cancelDownload(appContext) }
        )
        notifier = activeNotifier
        activeNotifier.update(
            (mutableState.value.progress * 100).toInt(),
            "Keep Mola open or leave it in the background, the download continues"
        )
        downloadJob = scope.launch {
            mutableState.value = mutableState.value.copy(downloading = true, error = null)
            try {
                downloadAll(appContext)
                mutableState.value = OptionalModelState(
                    downloaded = true,
                    progress = 1f,
                    downloadedBytes = totalBytes
                )
                activeNotifier.finish(
                    "$displayName downloaded",
                    "The model is ready to use on this device"
                )
            } catch (error: CancellationException) {
                activeNotifier.finish()
                refresh(appContext)
            } catch (error: Throwable) {
                val present = mutableState.value.downloadedBytes
                mutableState.value = OptionalModelState(
                    downloaded = false,
                    progress = present.toFloat() / totalBytes.toFloat(),
                    downloadedBytes = present,
                    error = error.message ?: "Download failed"
                )
                activeNotifier.finish(
                    "$displayName download paused",
                    "Tap Download in Mola to resume where it stopped"
                )
            } finally {
                if (notifier === activeNotifier) notifier = null
                downloadJob = null
            }
        }
    }

    fun cancelDownload(context: Context) {
        downloadJob?.cancel()
        downloadJob = null
        refresh(context.applicationContext)
    }

    private suspend fun downloadAll(context: Context) {
        var completedBytes = 0L
        for ((path, size) in files) {
            currentCoroutineContext().ensureActive()
            val target = file(context, path)
            if (target.isFile && target.length() == size) {
                completedBytes += size
                publish(completedBytes)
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
                        publish(completedBytes + written)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            publish(completedBytes + written)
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
            publish(completedBytes)
        }
        if (!isDownloaded(context)) {
            throw IllegalStateException("Model files are incomplete, tap Download to resume")
        }
    }

    private fun publish(bytes: Long) {
        val clamped = bytes.coerceIn(0L, totalBytes)
        val progress = clamped.toFloat() / totalBytes.toFloat()
        mutableState.value = OptionalModelState(
            downloaded = false,
            downloading = true,
            progress = progress,
            downloadedBytes = clamped
        )
        notifier?.update(
            (progress * 100).toInt(),
            "Keep Mola open or leave it in the background, the download continues"
        )
    }
}


object FeatureModel : OptionalModelPack(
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
        "yunet_face.onnx" to 232589L
    )
)

object AiEraserModel : OptionalModelPack(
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
