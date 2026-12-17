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

enum class ModelTier(val key: String, val label: String) {
    LIGHT("ringan", "Light"),
    BALANCED("lumayan", "Balanced"),
    SMART("pintar", "Smart");

    companion object {
        fun fromKey(key: String?): ModelTier =
            entries.firstOrNull { it.key == key } ?: BALANCED
    }
}

data class ModelFile(
    val path: String,
    val size: Long,
    val url: String? = null,
    val downloadSize: Long = size,
    val archiveEntry: String? = null
)

data class OptionalModelState(
    val downloaded: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val error: String? = null,
    val tier: ModelTier = ModelTier.BALANCED,
    val downloadedTier: ModelTier? = null
)

object ModelCdn {
    const val AI_ERASER_BASE_URL =
        "https://huggingface.co/latentdivergence/realvis51-inpaint-int8-onnx/resolve/" +
            "e88bf97b8ab87725d635a825768511539c5163c6/"
    const val AI_ERASER_SMART_BASE_URL =
        "https://huggingface.co/RanaLLC/Realistic_Vision_V5.1-inpainting-onnx-fp16/resolve/main/"
}

abstract class OptionalModelPack(
    val packKey: String,
    private val dirName: String,
    private val baseUrl: String,
    val tiers: Map<ModelTier, List<ModelFile>>,
    val displayName: String,
    val notificationId: Int
) {
    val uniqueWorkName: String get() = "mola-model-download-$packKey"

    @Volatile
    private var downloadActive = false

    @Volatile
    private var downloadGeneration = 0
    private val mutableState = MutableStateFlow(OptionalModelState())
    val state: StateFlow<OptionalModelState> = mutableState

    fun filesFor(tier: ModelTier): List<ModelFile> = tiers[tier].orEmpty()

    fun totalBytes(tier: ModelTier): Long = filesFor(tier).sumOf { it.downloadSize }

    fun modelDir(context: Context): File = File(context.filesDir, "models/$dirName")

    fun file(context: Context, path: String): File = File(modelDir(context), path)

    fun hasFile(context: Context, path: String): Boolean {
        val target = file(context, path)
        if (!target.isFile) return false
        val expected = tiers.values.flatten().firstOrNull { it.path == path }?.size
        return expected == null || target.length() == expected
    }

    fun isTierDownloaded(context: Context, tier: ModelTier): Boolean =
        filesFor(tier).all { file(context, it.path).let { f -> f.isFile && f.length() == it.size } }

    fun downloadedTier(context: Context): ModelTier? =
        listOf(ModelTier.SMART, ModelTier.BALANCED, ModelTier.LIGHT)
            .firstOrNull { isTierDownloaded(context, it) }

    fun isDownloaded(context: Context): Boolean = downloadedTier(context) != null

    fun selectedTier(context: Context): ModelTier {
        val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        val stored = prefs.getString("model_tier_$packKey", null)
        if (stored != null) return ModelTier.fromKey(stored)
        return downloadedTier(context) ?: ModelTier.BALANCED
    }

    fun effectiveTier(context: Context): ModelTier? {
        val selected = selectedTier(context)
        return if (isTierDownloaded(context, selected)) selected else downloadedTier(context)
    }

    fun setSelectedTier(context: Context, tier: ModelTier) {
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .edit().putString("model_tier_$packKey", tier.key).apply()
        refresh(context, tier)
        if (packKey == FeatureModel.packKey && isTierDownloaded(context, tier)) {
            IndexingWorker.schedule(context.applicationContext, replace = true)
        }
    }

    fun selectedCompute(context: Context): ComputeBackend {
        val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        return ComputeBackend.fromKey(prefs.getString("model_compute_$packKey", null))
    }

    fun setSelectedCompute(context: Context, backend: ComputeBackend) {
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .edit().putString("model_compute_$packKey", backend.key).apply()
    }

    fun presentBytes(context: Context, tier: ModelTier): Long = filesFor(tier).sumOf { modelFile ->
        val target = file(context, modelFile.path)
        val part = File(target.parentFile, target.name + ".part")
        when {
            target.isFile && target.length() == modelFile.size -> modelFile.downloadSize
            part.isFile -> minOf(part.length(), modelFile.downloadSize)
            else -> 0L
        }
    }

    fun currentPercent(context: Context, tier: ModelTier): Int {
        val total = totalBytes(tier)
        if (total <= 0L) return 0
        val present = if (isTierDownloaded(context, tier)) total else presentBytes(context, tier)
        return (present.toFloat() / total.toFloat() * 100).toInt().coerceIn(0, 100)
    }

    fun refresh(context: Context, tier: ModelTier = selectedTier(context)) {
        if (downloadActive) return
        val done = isTierDownloaded(context, tier)
        val total = totalBytes(tier)
        val present = if (done) total else presentBytes(context, tier)
        mutableState.value = OptionalModelState(
            downloaded = done,
            progress = if (done) 1f else if (total > 0L) present.toFloat() / total.toFloat() else 0f,
            downloadedBytes = present,
            tier = tier,
            downloadedTier = downloadedTier(context)
        )
    }

    fun startDownload(context: Context, tier: ModelTier = selectedTier(context)) {
        val appContext = context.applicationContext
        setSelectedTier(appContext, tier)
        if (isTierDownloaded(appContext, tier)) {
            refresh(appContext, tier)
            return
        }
        val total = totalBytes(tier)
        val present = presentBytes(appContext, tier)
        mutableState.value = OptionalModelState(
            downloaded = false,
            downloading = true,
            progress = if (total > 0L) present.toFloat() / total.toFloat() else 0f,
            downloadedBytes = present,
            tier = tier,
            downloadedTier = downloadedTier(appContext)
        )
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(
                workDataOf(
                    ModelDownloadWorker.KEY_PACK to packKey,
                    ModelDownloadWorker.KEY_TIER to tier.key
                )
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            uniqueWorkName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelDownload(context: Context) {
        val appContext = context.applicationContext
        WorkManager.getInstance(appContext).cancelUniqueWork(uniqueWorkName)
        if (!downloadActive) refresh(appContext)
    }

    fun deleteDownload(context: Context) {
        val appContext = context.applicationContext
        downloadGeneration++
        WorkManager.getInstance(appContext).cancelUniqueWork(uniqueWorkName)
        MolaNotifications.cancel(appContext, notificationId)
        modelDir(appContext).deleteRecursively()
        mutableState.value = OptionalModelState(tier = selectedTier(appContext))
    }

    suspend fun performDownload(context: Context, tier: ModelTier, onProgress: (Int) -> Unit) {
        val generation = downloadGeneration
        downloadActive = true
        val total = totalBytes(tier)
        val present = presentBytes(context, tier)
        mutableState.value = OptionalModelState(
            downloaded = false,
            downloading = true,
            progress = if (total > 0L) present.toFloat() / total.toFloat() else 0f,
            downloadedBytes = present,
            tier = tier,
            downloadedTier = downloadedTier(context)
        )
        onProgress(currentPercent(context, tier))
        try {
            downloadAll(context, tier, generation, onProgress)
            mutableState.value = OptionalModelState(
                downloaded = true,
                progress = 1f,
                downloadedBytes = total,
                tier = tier,
                downloadedTier = downloadedTier(context)
            )
        } finally {
            downloadActive = false
            if (generation != downloadGeneration) {
                modelDir(context).deleteRecursively()
                mutableState.value = OptionalModelState(tier = selectedTier(context))
            }
        }
    }

    fun markDownloadFailed(context: Context, tier: ModelTier, error: Throwable) {
        val total = totalBytes(tier)
        val present = presentBytes(context, tier)
        mutableState.value = OptionalModelState(
            downloaded = false,
            progress = if (total > 0L) present.toFloat() / total.toFloat() else 0f,
            downloadedBytes = present,
            error = error.message ?: "Download failed",
            tier = tier,
            downloadedTier = downloadedTier(context)
        )
    }

    private suspend fun downloadAll(
        context: Context,
        tier: ModelTier,
        generation: Int,
        onProgress: (Int) -> Unit
    ) {
        var completedBytes = 0L
        for (modelFile in filesFor(tier)) {
            currentCoroutineContext().ensureActive()
            if (generation != downloadGeneration) throw CancellationException()
            val path = modelFile.path
            val size = modelFile.downloadSize
            val target = file(context, path)
            if (target.isFile && target.length() == modelFile.size) {
                completedBytes += size
                publish(context, tier, completedBytes, onProgress)
                continue
            }
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, target.name + ".part")
            if (part.isFile && part.length() > size) part.delete()
            var existing = if (part.isFile) part.length() else 0L
            val connection = (URL(modelFile.url ?: (baseUrl + path)).openConnection() as HttpURLConnection).apply {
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
                        publish(context, tier, completedBytes + written, onProgress)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (generation != downloadGeneration) throw CancellationException()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            publish(context, tier, completedBytes + written, onProgress)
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
            if (modelFile.archiveEntry != null) {
                extractTarGzEntry(part, modelFile.archiveEntry, target)
                part.delete()
                if (!target.isFile || target.length() != modelFile.size) {
                    throw IllegalStateException("Download incomplete, tap Download to resume")
                }
            } else {
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
            }
            completedBytes += size
            publish(context, tier, completedBytes, onProgress)
        }
        if (!isTierDownloaded(context, tier)) {
            throw IllegalStateException("Model files are incomplete, tap Download to resume")
        }
    }

    private fun extractTarGzEntry(archive: File, entryName: String, target: File) {
        java.util.zip.GZIPInputStream(archive.inputStream().buffered()).use { input ->
            val header = ByteArray(512)
            while (true) {
                var read = 0
                while (read < 512) {
                    val count = input.read(header, read, 512 - read)
                    if (count < 0) break
                    read += count
                }
                if (read < 512 || header.all { it == 0.toByte() }) break
                val name = String(header, 0, 100, Charsets.UTF_8).trimEnd('\u0000', ' ')
                val sizeText = String(header, 124, 12, Charsets.UTF_8).trimEnd('\u0000', ' ')
                val entrySize = sizeText.toLongOrNull(8) ?: 0L
                if (name == entryName || name.endsWith("/" + entryName)) {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output ->
                        var remaining = entrySize
                        val buffer = ByteArray(256 * 1024)
                        while (remaining > 0L) {
                            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            remaining -= count
                        }
                    }
                    return
                }
                var skip = ((entrySize + 511L) / 512L) * 512L
                while (skip > 0L) {
                    val skipped = input.skip(skip)
                    if (skipped <= 0L) break
                    skip -= skipped
                }
            }
        }
        throw IllegalStateException("Download incomplete, tap Download to resume")
    }

    private fun publish(context: Context, tier: ModelTier, bytes: Long, onProgress: (Int) -> Unit) {
        val total = totalBytes(tier)
        val clamped = bytes.coerceIn(0L, total)
        val progress = if (total > 0L) clamped.toFloat() / total.toFloat() else 0f
        mutableState.value = OptionalModelState(
            downloaded = false,
            downloading = true,
            progress = progress,
            downloadedBytes = clamped,
            tier = tier,
            downloadedTier = downloadedTier(context)
        )
        onProgress((progress * 100).toInt().coerceIn(0, 100))
    }
}

private val featureLightFiles = listOf(
    ModelFile(
        "yunet_face.onnx", 232589L,
        "https://media.githubusercontent.com/media/opencv/opencv_zoo/main/models/" +
            "face_detection_yunet/face_detection_yunet_2023mar.onnx"
    ),
    ModelFile(
        "efficientdet_lite0.tflite", 4563519L,
        "https://storage.googleapis.com/download.tensorflow.org/models/tflite/task_library/" +
            "object_detection/android/lite-model_efficientdet_lite0_detection_metadata_1.tflite"
    ),
    ModelFile(
        "mobilenet_v3_embedder.tflite", 4117670L,
        "https://storage.googleapis.com/mediapipe-models/image_embedder/" +
            "mobilenet_v3_small/float32/1/mobilenet_v3_small.tflite"
    ),
    ModelFile(
        "realesr_general_x4v3.tflite", 3549456L,
        "https://huggingface.co/litert-community/real-esrgan-x4v3-litert/resolve/main/" +
            "realesr_general_x4v3.tflite"
    )
)

private val featureBalancedFiles = featureLightFiles + listOf(
    ModelFile(
        "sface_int8.onnx", 9896933L,
        "https://media.githubusercontent.com/media/opencv/opencv_zoo/main/models/" +
            "face_recognition_sface/face_recognition_sface_2021dec_int8.onnx"
    ),
    ModelFile(
        "nima_aesthetic.tflite", 6448632L,
        "https://huggingface.co/litert-community/NIMA-LiteRT/resolve/main/" +
            "nima_aesthetic_fp16.tflite"
    )
)

private val featureSmartFiles = listOf(
    ModelFile(
        "yunet_face.onnx", 232589L,
        "https://media.githubusercontent.com/media/opencv/opencv_zoo/main/models/" +
            "face_detection_yunet/face_detection_yunet_2023mar.onnx"
    ),
    ModelFile(
        "sface_fp32.onnx", 38696353L,
        "https://media.githubusercontent.com/media/opencv/opencv_zoo/main/models/" +
            "face_recognition_sface/face_recognition_sface_2021dec.onnx"
    ),
    ModelFile(
        "efficientdet_lite4.tflite", 20849543L,
        "https://www.kaggle.com/api/v1/models/tensorflow/efficientdet/tfLite/" +
            "lite4-detection-metadata/2/download",
        downloadSize = 15941750L,
        archiveEntry = "2.tflite"
    ),
    ModelFile(
        "mobileclip_vision.onnx", 45555784L,
        "https://huggingface.co/felixhrdyn/mobileclip2-s0-onnx/resolve/main/vision_model.onnx"
    ),
    ModelFile(
        "nima_aesthetic.tflite", 6448632L,
        "https://huggingface.co/litert-community/NIMA-LiteRT/resolve/main/" +
            "nima_aesthetic_fp16.tflite"
    ),
    ModelFile(
        "raft_large.onnx", 64119337L,
        "https://huggingface.co/opencv/optical_flow_estimation_raft/resolve/main/" +
            "optical_flow_estimation_raft_2023aug.onnx"
    ),
    ModelFile(
        "realesrgan_x4plus_fp16.onnx", 33754434L,
        "https://huggingface.co/othytenk/realesrgan-x4plus/resolve/main/" +
            "realesrgan_x4plus_fp16.onnx"
    ),
    ModelFile(
        "ppocr_det.onnx", 4826518L,
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx"
    ),
    ModelFile(
        "ppocr_latin_rec.onnx", 8042023L,
        "https://huggingface.co/PaddlePaddle/latin_PP-OCRv5_mobile_rec_onnx/resolve/main/" +
            "inference.onnx"
    ),
    ModelFile(
        "ppocr_latin_dict.txt", 2616L,
        "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/ppocr/utils/dict/" +
            "ppocrv5_latin_dict.txt"
    )
)

object FeatureModel : OptionalModelPack(
    packKey = "feature",
    dirName = "feature",
    baseUrl = "",
    displayName = "Mola Galery Feature",
    notificationId = MolaNotifications.FEATURE_DOWNLOAD_ID,
    tiers = mapOf(
        ModelTier.LIGHT to featureLightFiles,
        ModelTier.BALANCED to featureBalancedFiles,
        ModelTier.SMART to featureSmartFiles
    )
)

private val eraserLightFiles = listOf(
    ModelFile(
        "migan_fp16.tflite", 16312640L,
        "https://huggingface.co/litert-community/MI-GAN-512-Places2-LiteRT/resolve/main/" +
            "migan_fp16.tflite"
    )
)

private val eraserBalancedFiles = listOf(
    ModelFile("text_encoder/model.onnx", 419223L),
    ModelFile("text_encoder/model_int8.onnx.data", 123424512L),
    ModelFile("tokenizer/merges.txt", 573514L),
    ModelFile("tokenizer/vocab.json", 1109372L),
    ModelFile("unet/model.onnx", 1890121L),
    ModelFile("unet/model_int8.onnx.data", 860944640L),
    ModelFile("vae_decoder/model.onnx", 198078197L),
    ModelFile("vae_encoder/model.onnx", 136756675L)
)

private val eraserSmartFiles = listOf(
    ModelFile(
        "pintar/text_encoder/model.onnx", 246368629L,
        ModelCdn.AI_ERASER_SMART_BASE_URL + "text_encoder/model.onnx"
    ),
    ModelFile(
        "pintar/tokenizer/merges.txt", 524619L,
        ModelCdn.AI_ERASER_SMART_BASE_URL + "tokenizer/merges.txt"
    ),
    ModelFile(
        "pintar/tokenizer/vocab.json", 1059962L,
        ModelCdn.AI_ERASER_SMART_BASE_URL + "tokenizer/vocab.json"
    ),
    ModelFile(
        "pintar/unet/model.onnx", 1720173976L,
        ModelCdn.AI_ERASER_SMART_BASE_URL + "unet/model.onnx"
    ),
    ModelFile(
        "pintar/vae_decoder/model.onnx", 99093889L,
        ModelCdn.AI_ERASER_SMART_BASE_URL + "vae_decoder/model.onnx"
    ),
    ModelFile(
        "pintar/vae_encoder/model.onnx", 68430178L,
        ModelCdn.AI_ERASER_SMART_BASE_URL + "vae_encoder/model.onnx"
    )
)

object AiEraserModel : OptionalModelPack(
    packKey = "ai-eraser",
    dirName = "ai-eraser",
    baseUrl = ModelCdn.AI_ERASER_BASE_URL,
    displayName = "AI Eraser",
    notificationId = MolaNotifications.ERASER_DOWNLOAD_ID,
    tiers = mapOf(
        ModelTier.LIGHT to eraserLightFiles,
        ModelTier.BALANCED to eraserBalancedFiles,
        ModelTier.SMART to eraserSmartFiles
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

    private val tier: ModelTier
        get() = ModelTier.fromKey(inputData.getString(KEY_TIER))

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val modelPack = pack ?: FeatureModel
        val notification = MolaNotifications.buildProgress(
            applicationContext,
            modelPack.notificationId,
            "Downloading ${modelPack.displayName} ${tier.label}",
            "",
            modelPack.currentPercent(applicationContext, tier)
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
        val modelTier = tier
        MolaProgressService.registerCancel(modelPack.notificationId) {
            WorkManager.getInstance(applicationContext).cancelUniqueWork(modelPack.uniqueWorkName)
        }
        var lastPercent = -1
        try {
            runCatching { setForeground(getForegroundInfo()) }
            modelPack.performDownload(applicationContext, modelTier) { percent ->
                if (percent != lastPercent) {
                    lastPercent = percent
                    MolaNotifications.notifyProgress(
                        applicationContext,
                        modelPack.notificationId,
                        "Downloading ${modelPack.displayName} ${modelTier.label}",
                        "",
                        percent
                    )
                }
            }
            if (modelPack.packKey == FeatureModel.packKey) {
                IndexingWorker.schedule(applicationContext, replace = true)
            }
            MolaNotifications.showCompletion(
                applicationContext,
                modelPack.notificationId,
                "${modelPack.displayName} ${modelTier.label} downloaded",
                "The model is ready to use on this device"
            )
            return Result.success()
        } catch (error: CancellationException) {
            MolaNotifications.cancel(applicationContext, modelPack.notificationId)
            modelPack.refresh(applicationContext, modelTier)
            throw error
        } catch (error: Throwable) {
            modelPack.markDownloadFailed(applicationContext, modelTier, error)
            MolaNotifications.showCompletion(
                applicationContext,
                modelPack.notificationId,
                "${modelPack.displayName} ${modelTier.label} download paused",
                "Tap Download in Mola to resume where it stopped"
            )
            return Result.failure()
        } finally {
            MolaProgressService.unregisterCancel(modelPack.notificationId)
        }
    }

    companion object {
        const val KEY_PACK = "pack"
        const val KEY_TIER = "tier"
    }
}
