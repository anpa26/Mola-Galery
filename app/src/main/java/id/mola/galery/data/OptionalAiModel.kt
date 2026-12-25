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
    SMART("pintar", "Smart"),
    ULTRA("ultra", "Ultra");

    companion object {
        fun fromKey(key: String?): ModelTier =
            entries.firstOrNull { it.key == key } ?: BALANCED
    }
}

data class ArchiveEntry(
    val entry: String,
    val path: String,
    val size: Long
)

data class ModelFile(
    val path: String,
    val size: Long,
    val url: String? = null,
    val downloadSize: Long = size,
    val archiveEntry: String? = null,
    val archiveEntries: List<ArchiveEntry> = emptyList()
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
    const val EXPORTED_BASE_URL =
        "https://github.com/Mola-Open-Source/Mola-Galery/releases/download/models-v2/"
}

private const val MOLA_LIGHTER_INDEX_KEY = "mola_lighter_index"
private const val MOLA_LIGHTER_STABILIZER_KEY = "mola_lighter_stabilizer"
private const val MOLA_LIGHTER_ENHANCE_KEY = "mola_lighter_enhance"
private const val MOLA_LIGHTER_ERASER_KEY = "mola_lighter_eraser"

fun isMolaLighterIndexEnabled(context: Context): Boolean =
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getBoolean(MOLA_LIGHTER_INDEX_KEY, false)

fun isMolaLighterStabilizerEnabled(context: Context): Boolean =
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getBoolean(MOLA_LIGHTER_STABILIZER_KEY, false)

fun isMolaLighterEnhanceEnabled(context: Context): Boolean =
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getBoolean(MOLA_LIGHTER_ENHANCE_KEY, false)

fun isMolaLighterEraserEnabled(context: Context): Boolean =
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getBoolean(MOLA_LIGHTER_ERASER_KEY, false)

fun setMolaLighterIndexEnabled(context: Context, enabled: Boolean) {
    val appContext = context.applicationContext
    appContext.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .edit().putBoolean(MOLA_LIGHTER_INDEX_KEY, enabled).apply()
    if (enabled) IndexingModel.cancelDownload(appContext)
    IndexingWorker.schedule(appContext)
}

fun setMolaLighterStabilizerEnabled(context: Context, enabled: Boolean) {
    val appContext = context.applicationContext
    appContext.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .edit().putBoolean(MOLA_LIGHTER_STABILIZER_KEY, enabled).apply()
    if (enabled) StabilizerModel.cancelDownload(appContext)
}

fun setMolaLighterEnhanceEnabled(context: Context, enabled: Boolean) {
    val appContext = context.applicationContext
    appContext.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .edit().putBoolean(MOLA_LIGHTER_ENHANCE_KEY, enabled).apply()
    if (enabled) FeatureModel.cancelDownload(appContext)
}

fun setMolaLighterEraserEnabled(context: Context, enabled: Boolean) {
    val appContext = context.applicationContext
    appContext.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .edit().putBoolean(MOLA_LIGHTER_ERASER_KEY, enabled).apply()
    if (enabled) AiEraserModel.cancelDownload(appContext)
}

fun isOptionalModelDownloadDisabled(context: Context, packKey: String): Boolean =
    when (packKey) {
        IndexingModel.packKey -> isMolaLighterIndexEnabled(context)
        StabilizerModel.packKey -> isMolaLighterStabilizerEnabled(context)
        FeatureModel.packKey -> isMolaLighterEnhanceEnabled(context)
        AiEraserModel.packKey -> isMolaLighterEraserEnabled(context)
        else -> false
    }

abstract class OptionalModelPack(
    val packKey: String,
    private val dirName: String,
    private val baseUrl: String,
    val tiers: Map<ModelTier, List<ModelFile>>,
    val displayName: String,
    val notificationId: Int,
    val showCompute: Boolean = true,
    private val gateFilePaths: Set<String>? = null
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
        ensureIndexingSplitMigration(context)
        val target = file(context, path)
        if (!target.isFile) return false
        val expected = tiers.values.flatten().firstNotNullOfOrNull { modelFile ->
            when {
                modelFile.path == path -> modelFile.size
                else -> modelFile.archiveEntries.firstOrNull { it.path == path }?.size
            }
        }
        return expected == null || target.length() == expected
    }

    fun isTierDownloaded(context: Context, tier: ModelTier): Boolean {
        ensureIndexingSplitMigration(context)
        return filesFor(tier).all { modelFile ->
            file(context, modelFile.path).let { f -> f.isFile && f.length() == modelFile.size } &&
                modelFile.archiveEntries.all { entry ->
                    file(context, entry.path).let { f -> f.isFile && f.length() == entry.size }
                }
        }
    }

    private fun isGateDownloaded(context: Context, tier: ModelTier): Boolean {
        val gatePaths = gateFilePaths ?: return isTierDownloaded(context, tier)
        ensureIndexingSplitMigration(context)
        return filesFor(tier)
            .filter { it.path in gatePaths }
            .all { modelFile ->
                file(context, modelFile.path).let { f ->
                    f.isFile && f.length() == modelFile.size
                }
            }
    }

    fun downloadedTier(context: Context): ModelTier? =
        listOf(ModelTier.ULTRA, ModelTier.SMART, ModelTier.BALANCED, ModelTier.LIGHT)
            .filter { it in tiers }
            .firstOrNull { isGateDownloaded(context, it) }

    fun downloadedTiers(context: Context): List<ModelTier> =
        listOf(ModelTier.LIGHT, ModelTier.BALANCED, ModelTier.SMART, ModelTier.ULTRA)
            .filter { it in tiers && isTierDownloaded(context, it) }

    fun isDownloaded(context: Context): Boolean = downloadedTier(context) != null

    fun selectedTier(context: Context): ModelTier {
        val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        val stored = prefs.getString("model_tier_$packKey", null)
        if (stored != null) {
            val parsed = ModelTier.fromKey(stored)
            if (parsed in tiers) return parsed
        }
        return downloadedTier(context) ?: tiers.keys.first()
    }

    fun effectiveTier(context: Context): ModelTier? {
        val selected = selectedTier(context)
        return if (isTierDownloaded(context, selected)) selected else downloadedTier(context)
    }

    fun setSelectedTier(context: Context, tier: ModelTier) {
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .edit().putString("model_tier_$packKey", tier.key).apply()
        refresh(context, tier)
        if (packKey == IndexingModel.packKey && isDownloaded(context)) {
            IndexingWorker.schedule(context.applicationContext, replace = false)
        }
    }

    fun selectedCompute(context: Context): ComputeBackend {
        if (!showCompute) return ComputeBackend.HETEROGENEOUS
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
        val extracted = modelFile.archiveEntries.all { entry ->
            file(context, entry.path).let { f -> f.isFile && f.length() == entry.size }
        }
        when {
            target.isFile && target.length() == modelFile.size && extracted ->
                modelFile.downloadSize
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
        ensureIndexingSplitMigration(context)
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
        if (isOptionalModelDownloadDisabled(appContext, packKey)) {
            refresh(appContext, tier)
            return
        }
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

    fun deleteDownload(context: Context, tier: ModelTier) {
        val appContext = context.applicationContext
        ensureIndexingSplitMigration(appContext)
        if (packKey == IndexingModel.packKey) {
            WorkManager.getInstance(appContext).cancelUniqueWork("mola-indexing")
        }
        if (mutableState.value.downloading && mutableState.value.tier == tier) {
            downloadGeneration++
            WorkManager.getInstance(appContext).cancelUniqueWork(uniqueWorkName)
            MolaNotifications.cancel(appContext, notificationId)
        }
        deleteTierFiles(appContext, tier)
        refresh(appContext, tier)
    }

    private fun deleteTierFiles(context: Context, tier: ModelTier) {
        val otherPaths = tiers.filterKeys { it != tier }.values.flatten().flatMap { modelFile ->
            listOf(modelFile.path) + modelFile.archiveEntries.map { it.path }
        }.toSet()
        for (modelFile in filesFor(tier)) {
            val paths = listOf(modelFile.path) + modelFile.archiveEntries.map { it.path }
            for (path in paths) {
                if (path in otherPaths) continue
                val target = file(context, path)
                target.delete()
                File(target.parentFile, target.name + ".part").delete()
            }
        }
    }

    suspend fun performDownload(context: Context, tier: ModelTier, onProgress: (Int) -> Unit) {
        if (isOptionalModelDownloadDisabled(context, packKey)) {
            refresh(context, tier)
            return
        }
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
                deleteTierFiles(context, tier)
                refresh(context, tier)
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
            val extractedDone = modelFile.archiveEntries.all { entry ->
                file(context, entry.path).let { f -> f.isFile && f.length() == entry.size }
            }
            if (target.isFile && target.length() == modelFile.size && extractedDone) {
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
            if (modelFile.archiveEntries.isNotEmpty()) {
                extractZipEntries(context, part, modelFile.archiveEntries)
                part.delete()
                val extractedOk = modelFile.archiveEntries.all { entry ->
                    file(context, entry.path).let { f -> f.isFile && f.length() == entry.size }
                }
                if (!extractedOk) {
                    throw IllegalStateException("Download incomplete, tap Download to resume")
                }
                target.parentFile?.mkdirs()
                target.writeBytes(ByteArray(0))
            } else if (modelFile.archiveEntry != null) {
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

    private fun extractZipEntries(context: Context, archive: File, entries: List<ArchiveEntry>) {
        java.util.zip.ZipFile(archive).use { zip ->
            for (entry in entries) {
                val zipEntry = zip.getEntry(entry.entry)
                    ?: zip.entries().toList().firstOrNull { it.name.endsWith("/" + entry.entry) }
                    ?: throw IllegalStateException("Download incomplete, tap Download to resume")
                val target = file(context, entry.path)
                target.parentFile?.mkdirs()
                zip.getInputStream(zipEntry).use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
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

private val spanFile = ModelFile(
    "span.onnx", 872982L,
    ModelCdn.EXPORTED_BASE_URL + "span_fp16.onnx"
)

private val indexingSpecialistFiles = listOf(
    ModelFile(
        "people_animal.onnx", 4983528L,
        ModelCdn.EXPORTED_BASE_URL + "people_animal_yolo26n_fp16.onnx"
    ),
    ModelFile(
        "face.onnx", 5133128L,
        "https://huggingface.co/yakhyo/uniface-weights/resolve/main/" +
            "edgeface_xxs.onnx"
    ),
    ModelFile(
        "screenshot.onnx", 9208937L,
        ModelCdn.EXPORTED_BASE_URL + "screenshot_int8.onnx"
    ),
    ModelFile(
        "anime_tagger.onnx", 8424177L,
        ModelCdn.EXPORTED_BASE_URL + "anime_tagger_fp16.onnx"
    ),
    ModelFile(
        "nima_aesthetic.tflite", 6448632L,
        "https://huggingface.co/litert-community/NIMA-LiteRT/resolve/main/" +
            "nima_aesthetic_fp16.tflite"
    )
)


object IndexingModel : OptionalModelPack(
    packKey = "indexing",
    dirName = "indexing",
    baseUrl = "",
    displayName = "Mola Indexing Feature",
    notificationId = MolaNotifications.INDEXING_DOWNLOAD_ID,
    showCompute = false,
    gateFilePaths = indexingSpecialistFiles.map { it.path }.toSet(),
    tiers = mapOf(
        ModelTier.LIGHT to indexingSpecialistFiles
    )
)

private const val FLOW_FASTFLOWNET_SIZE = 2903885L
private const val FLOW_NEUFLOW_SIZE = 7818623L
private const val FLOW_GMFLOW_SIZE = 15579263L

private val compactFile = ModelFile(
    "compact.onnx", 2445360L,
    ModelCdn.EXPORTED_BASE_URL + "compact_fp16.onnx"
)

private val nerveFile = ModelFile(
    "nerve.onnx", 3617191L,
    ModelCdn.EXPORTED_BASE_URL + "nerve_fp16.onnx"
)

private val fastFlowNetFile = ModelFile(
    "fastflownet.onnx", FLOW_FASTFLOWNET_SIZE,
    ModelCdn.EXPORTED_BASE_URL + "fastflownet_fp16.onnx"
)

private val neuFlowFile = ModelFile(
    "neuflow.onnx", FLOW_NEUFLOW_SIZE,
    ModelCdn.EXPORTED_BASE_URL + "neuflow_fp16.onnx"
)

private val gmflowFile = ModelFile(
    "gmflow.onnx", FLOW_GMFLOW_SIZE,
    ModelCdn.EXPORTED_BASE_URL + "gmflow_fp16.onnx"
)


object FeatureModel : OptionalModelPack(
    packKey = "feature",
    dirName = "feature",
    baseUrl = "",
    displayName = "Mola Enhance Feature",
    notificationId = MolaNotifications.FEATURE_DOWNLOAD_ID,
    showCompute = false,
    tiers = mapOf(
        ModelTier.LIGHT to listOf(spanFile),
        ModelTier.BALANCED to listOf(compactFile),
        ModelTier.SMART to listOf(nerveFile)
    )
)

object StabilizerModel : OptionalModelPack(
    packKey = "stabilizer",
    dirName = "stabilizer",
    baseUrl = "",
    displayName = "Mola Stabilizer Feature",
    notificationId = MolaNotifications.STABILIZER_DOWNLOAD_ID,
    showCompute = false,
    tiers = mapOf(
        ModelTier.LIGHT to listOf(fastFlowNetFile),
        ModelTier.BALANCED to listOf(neuFlowFile),
        ModelTier.SMART to listOf(gmflowFile)
    )
)

@Volatile
private var indexingSplitMigrated = false

fun ensureIndexingSplitMigration(context: Context) {
    if (indexingSplitMigrated) return
    synchronized(OptionalModelPack::class.java) {
        if (indexingSplitMigrated) return
        indexingSplitMigrated = true
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences("mola", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (!prefs.getBoolean("nerve_replaces_omnisr_v1", false)) {
            val featureDir = File(appContext.filesDir, "models/feature")
            for (name in listOf("omnisr.onnx", "omnisr.onnx.part")) {
                val file = File(featureDir, name)
                if (file.exists()) runCatching { file.delete() }
            }
            runCatching {
                WorkManager.getInstance(appContext)
                    .cancelUniqueWork("mola-fast-face-index")
            }
            editor.putBoolean("nerve_replaces_omnisr_v1", true)
        }
        if (!prefs.getBoolean("yolo26_people_animal_v1", false)) {
            val indexingDir = File(appContext.filesDir, "models/indexing")
            val peopleAnimal = File(indexingDir, "people_animal.onnx")
            if (peopleAnimal.isFile && peopleAnimal.length() == 5362440L) {
                runCatching { peopleAnimal.delete() }
            }
            val part = File(indexingDir, "people_animal.onnx.part")
            if (part.exists()) runCatching { part.delete() }
            editor.putBoolean("yolo26_people_animal_v1", true)
        }
        if (!prefs.getBoolean("stabilizer_split_migrated", false)) {
            if (!prefs.contains("model_tier_stabilizer")) {
                prefs.getString("model_tier_feature", null)?.let {
                    editor.putString("model_tier_stabilizer", it)
                }
            }
            val legacyFeatureDir = File(appContext.filesDir, "models/feature")
            val stabilizerDir = File(appContext.filesDir, "models/stabilizer")
            val stabilizerFiles = StabilizerModel.tiers.values.flatten().distinctBy { it.path }
            for (modelFile in stabilizerFiles) {
                val source = File(legacyFeatureDir, modelFile.path)
                val target = File(stabilizerDir, modelFile.path)
                if (!source.isFile || source.length() != modelFile.size) continue
                if (target.isFile && target.length() == modelFile.size) {
                    source.delete()
                    continue
                }
                target.parentFile?.mkdirs()
                if (target.exists()) target.delete()
                if (!source.renameTo(target)) {
                    runCatching {
                        source.copyTo(target, overwrite = true)
                        if (target.length() == modelFile.size) source.delete()
                    }
                }
            }
            editor.putBoolean("stabilizer_split_migrated", true)
        }
        if (!prefs.getBoolean("indexing_tier_size_order_migrated", false)) {
            when (prefs.getString("model_tier_indexing", null)) {
                ModelTier.LIGHT.key ->
                    editor.putString("model_tier_indexing", ModelTier.ULTRA.key)
                ModelTier.BALANCED.key ->
                    editor.putString("model_tier_indexing", ModelTier.LIGHT.key)
                ModelTier.SMART.key ->
                    editor.putString("model_tier_indexing", ModelTier.BALANCED.key)
                ModelTier.ULTRA.key ->
                    editor.putString("model_tier_indexing", ModelTier.SMART.key)
            }
            editor.putBoolean("indexing_tier_size_order_migrated", true)
        }
        if (!prefs.getBoolean("indexing_v14_migrated", false)) {
            val indexingRoot = File(appContext.filesDir, "models/indexing")
            val keep = IndexingModel.tiers.values.flatten().map { it.path }.toSet()
            for (tierDir in listOf("light", "balanced", "smart", "ultra")) {
                File(indexingRoot, tierDir).listFiles()?.forEach { file ->
                    if (file.isFile && "$tierDir/${file.name}" !in keep) {
                        runCatching { file.delete() }
                    }
                }
            }
            editor.putBoolean("indexing_v14_migrated", true)
        }
        if (!prefs.getBoolean("indexing_specialist_cleaned", false)) {
            val indexingRoot = File(appContext.filesDir, "models/indexing")
            for (tierDir in listOf("light", "balanced", "smart", "ultra")) {
                File(indexingRoot, tierDir).deleteRecursively()
            }
            editor.putString("model_tier_indexing", ModelTier.LIGHT.key)
            editor.putBoolean("indexing_specialist_cleaned", true)
        }
        if (!prefs.getBoolean("indexing_v13_cleaned", false)) {
            val keep = IndexingModel.tiers.values.flatten().map { it.path }.toSet()
            val indexingRoot = File(appContext.filesDir, "models/indexing")
            for (tierDir in listOf("light", "balanced", "smart", "ultra")) {
                File(indexingRoot, tierDir).listFiles()?.forEach { file ->
                    if (file.isFile && "$tierDir/${file.name}" !in keep) {
                        runCatching { file.delete() }
                    }
                }
            }
            editor.putBoolean("indexing_v13_cleaned", true)
        }
        if (!prefs.getBoolean("zoom_model_removed_from_indexing", false)) {
            val featureSpan = File(appContext.filesDir, "models/feature/" + spanFile.path)
            val indexingSpan = File(appContext.filesDir, "models/indexing/" + spanFile.path)
            val featureOk = featureSpan.isFile && featureSpan.length() == spanFile.size
            val indexingOk = indexingSpan.isFile && indexingSpan.length() == spanFile.size
            if (indexingOk && !featureOk) {
                featureSpan.parentFile?.mkdirs()
                runCatching { indexingSpan.copyTo(featureSpan, overwrite = true) }
            }
            val indexingDir = File(appContext.filesDir, "models/indexing")
            for (name in listOf("span.onnx", "span.onnx.part", "pulse.onnx", "pulse.onnx.part")) {
                val file = File(indexingDir, name)
                if (file.exists()) runCatching { file.delete() }
            }
            editor.putBoolean("zoom_model_removed_from_indexing", true)
        }
        if (!prefs.getBoolean("span_restored_to_indexing_v2", false)) {
            val featureSpan = File(appContext.filesDir, "models/feature/" + spanFile.path)
            val indexingSpan = File(appContext.filesDir, "models/indexing/" + spanFile.path)
            val featureOk = featureSpan.isFile && featureSpan.length() == spanFile.size
            val indexingOk = indexingSpan.isFile && indexingSpan.length() == spanFile.size
            if (featureOk && !indexingOk) {
                indexingSpan.parentFile?.mkdirs()
                runCatching { featureSpan.copyTo(indexingSpan, overwrite = true) }
            } else if (indexingOk && !featureOk) {
                featureSpan.parentFile?.mkdirs()
                runCatching { indexingSpan.copyTo(featureSpan, overwrite = true) }
            }
            editor.putBoolean("span_restored_to_indexing_v2", true)
        }
        if (!prefs.getBoolean("denoise_replaces_span_zoom_v1", false)) {
            val featureSpan = File(appContext.filesDir, "models/feature/" + spanFile.path)
            val indexingSpan = File(appContext.filesDir, "models/indexing/" + spanFile.path)
            val featureOk = featureSpan.isFile && featureSpan.length() == spanFile.size
            val indexingOk = indexingSpan.isFile && indexingSpan.length() == spanFile.size
            if (indexingOk && !featureOk) {
                featureSpan.parentFile?.mkdirs()
                runCatching { indexingSpan.copyTo(featureSpan, overwrite = true) }
            }
            val indexingDir = File(appContext.filesDir, "models/indexing")
            for (name in listOf("span.onnx", "span.onnx.part", "pulse.onnx", "pulse.onnx.part")) {
                val file = File(indexingDir, name)
                if (file.exists()) runCatching { file.delete() }
            }
            editor.putBoolean("denoise_replaces_span_zoom_v1", true)
        }
        if (!prefs.getBoolean("zoom_denoise_removed_from_indexing_v1", false)) {
            val featureSpan = File(appContext.filesDir, "models/feature/" + spanFile.path)
            val indexingSpan = File(appContext.filesDir, "models/indexing/" + spanFile.path)
            val featureOk = featureSpan.isFile && featureSpan.length() == spanFile.size
            val indexingOk = indexingSpan.isFile && indexingSpan.length() == spanFile.size
            if (indexingOk && !featureOk) {
                featureSpan.parentFile?.mkdirs()
                runCatching { indexingSpan.copyTo(featureSpan, overwrite = true) }
            }
            val indexingDir = File(appContext.filesDir, "models/indexing")
            for (name in listOf(
                "span.onnx", "span.onnx.part", "pulse.onnx", "pulse.onnx.part",
                "dncnn-color-blind.onnx", "dncnn-color-blind.onnx.part",
                "dncnn-color-blind.onnx.data", "dncnn-color-blind.onnx.data.part"
            )) {
                val file = File(indexingDir, name)
                if (file.exists()) runCatching { file.delete() }
            }
            editor.putBoolean("zoom_denoise_removed_from_indexing_v1", true)
        }
        if (prefs.getBoolean("indexing_split_migrated", false)) {
            editor.apply()
            return
        }
        if (!prefs.contains("model_tier_indexing")) {
            prefs.getString("model_tier_feature", null)?.let {
                editor.putString("model_tier_indexing", it)
            }
        }
        if (!prefs.contains("model_compute_indexing")) {
            prefs.getString("model_compute_feature", null)?.let {
                editor.putString("model_compute_indexing", it)
            }
        }
        val legacyDir = File(appContext.filesDir, "models/feature")
        val indexingDir = File(appContext.filesDir, "models/indexing")
        val indexingFiles = IndexingModel.tiers.values.flatten()
            .distinctBy { it.path }
        for (modelFile in indexingFiles) {
            val source = File(legacyDir, modelFile.path)
            val target = File(indexingDir, modelFile.path)
            if (!source.isFile || source.length() != modelFile.size) continue
            if (target.isFile && target.length() == modelFile.size) {
                source.delete()
                continue
            }
            target.parentFile?.mkdirs()
            if (target.exists()) target.delete()
            if (!source.renameTo(target)) {
                runCatching {
                    source.copyTo(target, overwrite = true)
                    if (target.length() == modelFile.size) source.delete()
                }
            }
        }
        editor.putBoolean("indexing_split_migrated", true).apply()
    }
}

private val eraserLightFiles = listOf(
    ModelFile(
        "aot.onnx", 30498025L,
        ModelCdn.EXPORTED_BASE_URL + "aot_fp16.onnx"
    )
)

private val eraserBalancedFiles = listOf(
    ModelFile(
        "lama.onnx", 106292082L,
        ModelCdn.EXPORTED_BASE_URL + "lama_fp16.onnx"
    )
)

private val eraserSmartFiles = listOf(
    ModelFile(
        "madf.onnx", 170376000L,
        ModelCdn.EXPORTED_BASE_URL + "madf.onnx"
    )
)

private val eraserUltraFiles = listOf(
    ModelFile(
        "mat.onnx", 184681682L,
        ModelCdn.EXPORTED_BASE_URL + "mat_fp16.onnx"
    )
)

object AiEraserModel : OptionalModelPack(
    packKey = "ai-eraser",
    dirName = "ai-eraser",
    baseUrl = "",
    displayName = "Mola Eraser Feature",
    notificationId = MolaNotifications.ERASER_DOWNLOAD_ID,
    showCompute = false,
    tiers = mapOf(
        ModelTier.LIGHT to eraserLightFiles,
        ModelTier.BALANCED to eraserBalancedFiles,
        ModelTier.SMART to eraserSmartFiles,
        ModelTier.ULTRA to eraserUltraFiles
    )
)

class ModelDownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    private val pack: OptionalModelPack?
        get() = when (inputData.getString(KEY_PACK)) {
            IndexingModel.packKey -> IndexingModel
            FeatureModel.packKey -> FeatureModel
            StabilizerModel.packKey -> StabilizerModel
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
        if (isOptionalModelDownloadDisabled(applicationContext, modelPack.packKey)) {
            modelPack.refresh(applicationContext, modelTier)
            return Result.success()
        }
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
            if (modelPack.packKey == IndexingModel.packKey) {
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
