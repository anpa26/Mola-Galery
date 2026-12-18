package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class IndexingVerdict(
    val realPerson: Boolean = false,
    val realAnimal: Boolean = false,
    val anime: Boolean = false,
    val screenshot: Boolean = false,
    val illustration: Boolean = false,
    val toy: Boolean = false,
    val statue: Boolean = false,
    val food: Boolean = false,
    val landscape: Boolean = false,
    val document: Boolean = false,
    val aesthetic: Float = 5f,
    val text: String = "",
    val keywords: String = "",
    val scoresOverride: Map<String, Float>? = null
) {
    fun scores(): Map<String, Float> {
        scoresOverride?.let { return it }
        fun value(flag: Boolean) = if (flag) 0.32f else 0.08f
        return mapOf(
            "real_person" to value(realPerson),
            "real_animal" to value(realAnimal),
            "anime" to value(anime),
            "screenshot" to value(screenshot),
            "illustration" to value(illustration),
            "toy" to value(toy),
            "statue" to value(statue),
            "food" to value(food),
            "landscape" to value(landscape),
            "document" to value(document)
        )
    }
}

private val environment: OrtEnvironment get() = OrtEnvironment.getEnvironment()

private class SafeSession(
    private val context: Context,
    private val path: String,
    private val threads: Int = 4
) {
    private var session: OrtSession = createOrtSession(
        context, IndexingModel, path, threads = threads
    )
    private var plainCpu = false

    fun run(build: () -> Map<String, OnnxTensor>): OrtSession.Result {
        val inputs = build()
        try {
            return session.run(inputs)
        } catch (error: OrtException) {
            inputs.values.forEach { runCatching { it.close() } }
            if (plainCpu) throw error
            plainCpu = true
            runCatching { session.close() }
            session = createOrtSession(
                context, IndexingModel, path, threads = threads, forcePlainCpu = true
            )
            val retry = build()
            try {
                return session.run(retry)
            } finally {
                retry.values.forEach { runCatching { it.close() } }
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    fun close() {
        runCatching { session.close() }
    }
}

private fun floatTensor(data: FloatArray, shape: LongArray): OnnxTensor {
    val buffer = ByteBuffer.allocateDirect(data.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    buffer.put(data)
    buffer.rewind()
    return OnnxTensor.createTensor(environment, buffer, shape)
}

private fun tensorFloats(tensor: OnnxTensor): FloatArray {
    val buffer = tensor.floatBuffer
    val out = FloatArray(buffer.remaining())
    buffer.get(out)
    return out
}

private fun normalize(values: FloatArray): FloatArray {
    var norm = 0f
    for (value in values) norm += value * value
    norm = sqrt(norm)
    if (norm > 0f) for (i in values.indices) values[i] /= norm
    return values
}

private fun bitmapPixels(
    source: Bitmap,
    width: Int,
    height: Int,
    mean: FloatArray,
    std: FloatArray
): FloatArray {
    val prepared = if (source.width == width && source.height == height) {
        source
    } else {
        Bitmap.createScaledBitmap(source, width, height, true)
    }
    try {
        val pixels = IntArray(width * height)
        prepared.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        val out = FloatArray(3 * plane)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            out[i] = (((pixel shr 16) and 0xFF) / 255f - mean[0]) / std[0]
            out[plane + i] = (((pixel shr 8) and 0xFF) / 255f - mean[1]) / std[1]
            out[2 * plane + i] = ((pixel and 0xFF) / 255f - mean[2]) / std[2]
        }
        return out
    } finally {
        if (prepared !== source) prepared.recycle()
    }
}

private val SCREEN_LABELS = listOf(
    "audio", "calendar", "camera", "comments", "contacts", "email",
    "excel", "feed", "finances", "food", "gallery", "game", "generic",
    "maps", "message chat", "message list", "notes", "other", "post",
    "profile", "reading", "shopping", "streaming", "weather"
)

class IndexingEngine(private val context: Context) {
    init {
        if (!IndexingModel.isDownloaded(context)) {
            throw IllegalStateException("Indexing model not downloaded")
        }
    }

    private val peopleAnimal = SafeSession(
        context, IndexingModel.file(context, "people_animal.onnx").absolutePath
    )
    private val screenshot = SafeSession(
        context, IndexingModel.file(context, "screenshot.onnx").absolutePath
    )
    private val anime = SafeSession(
        context, IndexingModel.file(context, "anime_tagger.onnx").absolutePath
    )
    private var face: SafeSession? = null
    private var nima: TfliteModel? = null
    private var nimaFailed = false

    private fun aestheticScore(source: Bitmap): Float {
        if (nimaFailed) return 5f
        return runCatching {
            val model = nima ?: run {
                val file = IndexingModel.file(context, "nima_aesthetic.tflite")
                val buffer = FileInputStream(file).use { stream ->
                    stream.channel.map(
                        FileChannel.MapMode.READ_ONLY, 0, file.length()
                    )
                }
                createTfliteModel(context, IndexingModel, buffer, 4)
                    .also { nima = it }
            }
            val scaled = Bitmap.createScaledBitmap(source, 224, 224, true)
            try {
                val pixels = IntArray(224 * 224)
                scaled.getPixels(pixels, 0, 224, 0, 0, 224, 224)
                val input = ByteBuffer.allocateDirect(224 * 224 * 3 * 4)
                    .order(ByteOrder.nativeOrder())
                for (pixel in pixels) {
                    input.putFloat(((pixel shr 16) and 0xFF) / 127.5f - 1f)
                    input.putFloat(((pixel shr 8) and 0xFF) / 127.5f - 1f)
                    input.putFloat((pixel and 0xFF) / 127.5f - 1f)
                }
                input.rewind()
                val output = Array(1) { FloatArray(10) }
                synchronized(model) { model.interpreter.run(input, output) }
                var score = 0f
                for (i in 0 until 10) score += (i + 1) * output[0][i]
                score.coerceIn(1f, 10f)
            } finally {
                if (scaled !== source) scaled.recycle()
            }
        }.getOrElse {
            nimaFailed = true
            5f
        }
    }

    private fun detectScores(source: Bitmap): FloatArray {
        val pixels = bitmapPixels(
            source, 640, 480,
            floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f)
        )
        val output = peopleAnimal.run {
            mapOf("images" to floatTensor(pixels, longArrayOf(1, 3, 480, 640)))
        }.use { result -> tensorFloats(result[0] as OnnxTensor) }
        val anchors = output.size / 84
        val scores = FloatArray(80)
        for (classId in 0 until 80) {
            val offset = (4 + classId) * anchors
            var best = 0f
            for (anchor in 0 until anchors) {
                val value = output[offset + anchor]
                if (value > best) best = value
            }
            scores[classId] = best
        }
        return scores
    }

    private fun screenshotScore(source: Bitmap): Pair<Float, String> {
        val scale = 512f / max(source.width, source.height)
        val width = max(32, (source.width * scale).toInt())
        val height = max(32, (source.height * scale).toInt())
        val pixels = bitmapPixels(
            source, width, height,
            floatArrayOf(0.485f, 0.456f, 0.406f),
            floatArrayOf(0.229f, 0.224f, 0.225f)
        )
        val logits = screenshot.run {
            mapOf(
                "image" to floatTensor(
                    pixels, longArrayOf(1, 3, height.toLong(), width.toLong())
                )
            )
        }.use { result -> tensorFloats(result[0] as OnnxTensor) }
        val peak = logits.maxOrNull() ?: 0f
        var total = 0f
        val probs = FloatArray(logits.size)
        for (i in logits.indices) {
            probs[i] = exp(logits[i] - peak)
            total += probs[i]
        }
        if (total > 0f) for (i in probs.indices) probs[i] /= total
        var bestIndex = 0
        for (i in probs.indices) if (probs[i] > probs[bestIndex]) bestIndex = i
        val label = SCREEN_LABELS.getOrElse(bestIndex) { "other" }
        val score = if (bestIndex == 17) 0f else probs[bestIndex]
        return score to label
    }

    private fun animeScore(source: Bitmap): Float {
        val pixels = bitmapPixels(
            source, 384, 384,
            floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f)
        )
        return anime.run {
            mapOf("input" to floatTensor(pixels, longArrayOf(1, 3, 384, 384)))
        }.use { result ->
            tensorFloats(result[0] as OnnxTensor).firstOrNull() ?: 0f
        }
    }

    fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        return runCatching {
            val detected = detectScores(source)
            val person = detected[0] >= 0.45f
            val (screenScore, screenLabel) = screenshotScore(source)
            val isScreenshot = screenScore >= 0.60f
            val isAnime = animeScore(source) >= 0.75f
            var animalScore = 0f
            for (classId in 15..24) animalScore = max(animalScore, detected[classId])
            val animal = animalScore >= 0.45f
            var foodScore = 0f
            for (classId in 46..55) foodScore = max(foodScore, detected[classId])
            val fiction = isScreenshot || isAnime
            val keywords = mutableListOf<String>()
            if (person) keywords += "person"
            if (isScreenshot) keywords += "screenshot $screenLabel"
            if (isAnime) keywords += "anime illustration"
            if (animal) keywords += "animal pet"
            if (foodScore >= 0.50f) keywords += "food"
            val verdict = IndexingVerdict(
                realPerson = person && !fiction,
                realAnimal = animal && !fiction,
                anime = isAnime,
                screenshot = isScreenshot,
                illustration = isAnime,
                food = foodScore >= 0.50f,
                document = isScreenshot &&
                    (screenLabel == "excel" || screenLabel == "reading" ||
                        screenLabel == "notes" || screenLabel == "email"),
                aesthetic = aestheticScore(source),
                keywords = keywords.joinToString(" ")
            )
            verdict to embedImage(source)
        }.getOrNull()
    }

    fun embedImage(source: Bitmap): FloatArray {
        val pixels = bitmapPixels(
            source, 16, 16,
            floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f)
        )
        return normalize(pixels)
    }

    fun faceEmbedding(source: Bitmap, faceBox: DetectedFace): FloatArray? {
        val box = faceBox.box
        val padX = box.width() * 0.35f
        val padY = box.height() * 0.35f
        val left = max(0, (box.left - padX).toInt())
        val top = max(0, (box.top - padY).toInt())
        val right = min(source.width, (box.right + padX).toInt())
        val bottom = min(source.height, (box.bottom + padY).toInt())
        if (right - left < 24 || bottom - top < 24) return null
        val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
        try {
            val session = face ?: SafeSession(
                context, IndexingModel.file(context, "face.onnx").absolutePath
            ).also { face = it }
            val pixels = bitmapPixels(
                crop, 112, 112,
                floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f)
            )
            val embedding = session.run {
                mapOf("input.1" to floatTensor(pixels, longArrayOf(1, 3, 112, 112)))
            }.use { result -> tensorFloats(result[0] as OnnxTensor) }
            return reduceEmbedding(normalize(embedding))
        } catch (error: Exception) {
            return null
        } finally {
            crop.recycle()
        }
    }

    fun extractText(source: Bitmap): String = ""

    fun close() {
        peopleAnimal.close()
        screenshot.close()
        anime.close()
        runCatching { face?.close() }
        face = null
        runCatching { nima?.close() }
        nima = null
    }
}
