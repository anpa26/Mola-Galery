package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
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
    val animalScore: Float = 0f,
    val personScore: Float = 0f,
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
    private val threads: Int = 4,
    forcePlainCpu: Boolean = false
) {
    private var session: OrtSession = createOrtSession(
        context, IndexingModel, path, threads = threads,
        forcePlainCpu = forcePlainCpu, exactThreads = true
    )
    private var plainCpu = forcePlainCpu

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
                context, IndexingModel, path, threads = threads,
                forcePlainCpu = true, exactThreads = true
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

class IndexingEngine(
    private val context: Context,
    private val threads: Int = maxAiThreads(4)
) {
    init {
        if (!IndexingModel.isDownloaded(context)) {
            throw IllegalStateException("Indexing model not downloaded")
        }
    }

    private val peopleAnimal = SafeSession(
        context, IndexingModel.file(context, "people_animal.onnx").absolutePath,
        threads = threads
    )
    private val screenshot = SafeSession(
        context, IndexingModel.file(context, "screenshot.onnx").absolutePath,
        threads = threads
    )
    private val anime = SafeSession(
        context, IndexingModel.file(context, "anime_tagger.onnx").absolutePath,
        threads = threads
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
                createTfliteModel(context, IndexingModel, buffer, threads, exactThreads = true)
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
        val letterboxed = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(letterboxed)
            canvas.drawColor(android.graphics.Color.rgb(114, 114, 114))
            val scale = min(640f / source.width, 480f / source.height)
            val width = max(1, (source.width * scale).toInt())
            val height = max(1, (source.height * scale).toInt())
            val left = (640 - width) / 2
            val top = (480 - height) / 2
            canvas.drawBitmap(
                source, null, Rect(left, top, left + width, top + height),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
            val pixels = bitmapPixels(
                letterboxed, 640, 480,
                floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f)
            )
            val output = peopleAnimal.run {
                mapOf("images" to floatTensor(pixels, longArrayOf(1, 3, 480, 640)))
            }.use { result -> tensorFloats(result[0] as OnnxTensor) }
            val anchors = output.size / 84
            var maxBoxWidth = 0f
            for (anchor in 0 until anchors) {
                val widthValue = output[2 * anchors + anchor]
                if (widthValue > maxBoxWidth) maxBoxWidth = widthValue
            }
            val boxScaleX = if (maxBoxWidth <= 2f) 640f else 1f
            val boxScaleY = if (maxBoxWidth <= 2f) 480f else 1f
            val scores = FloatArray(80)
            val classes = listOf(0) + (14..23).toList() + (46..55).toList()
            for (anchor in 0 until anchors) {
                val centerX = output[anchor] * boxScaleX
                val centerY = output[anchors + anchor] * boxScaleY
                val boxWidth = output[2 * anchors + anchor] * boxScaleX
                val boxHeight = output[3 * anchors + anchor] * boxScaleY
                if (boxWidth < 10f || boxHeight < 10f || boxWidth > 660f ||
                    boxHeight > 500f || centerX < -20f || centerX > 660f ||
                    centerY < -20f || centerY > 500f
                ) {
                    continue
                }
                val aspect = boxWidth / boxHeight
                if (aspect < 0.12f || aspect > 8f) continue
                if (boxWidth * boxHeight > 640f * 480f * 0.98f) continue
                for (classId in classes) {
                    val value = output[(4 + classId) * anchors + anchor]
                    if (value > scores[classId]) scores[classId] = value
                }
            }
            return scores
        } finally {
            letterboxed.recycle()
        }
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

    fun isFiction(source: Bitmap): Boolean =
        screenshotScore(source).first >= 0.60f || animeScore(source) >= 0.75f

    fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        return runCatching {
            val detected = detectScores(source)
            fun catDogScore(values: FloatArray): Float = max(values[15], values[16])
            fun animalScoreOf(values: FloatArray): Float {
                var best = 0f
                for (classId in 14..23) best = max(best, values[classId])
                return best
            }
            fun isAnimal(values: FloatArray): Boolean {
                var other = values[14] / 0.40f
                for (classId in 17..23) other = max(other, values[classId] / 0.42f)
                return catDogScore(values) >= 0.32f || other >= 1f
            }
            if (!isAnimal(detected) && animalScoreOf(detected) >= 0.15f) {
                val side = min(source.width, source.height)
                val offsets = if (source.height > source.width) {
                    listOf(0 to 0, 0 to source.height - side)
                } else if (source.width > source.height) {
                    listOf(0 to 0, source.width - side to 0)
                } else {
                    emptyList()
                }
                for ((left, top) in offsets) {
                    val crop = Bitmap.createBitmap(source, left, top, side, side)
                    try {
                        val cropScores = detectScores(crop)
                        for (classId in detected.indices) {
                            detected[classId] = max(detected[classId], cropScores[classId])
                        }
                    } finally {
                        crop.recycle()
                    }
                    if (isAnimal(detected)) break
                }
            }
            val person = detected[0] >= 0.45f
            val (screenScore, screenLabel) = screenshotScore(source)
            val isScreenshot = screenScore >= 0.60f
            val isAnime = animeScore(source) >= 0.75f
            val animalScore = animalScoreOf(detected)
            val animal = isAnimal(detected)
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
                keywords = keywords.joinToString(" "),
                animalScore = animalScore,
                personScore = detected[0]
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
        val aligned = alignedFace(source, faceBox) ?: return null
        try {
            val session = face ?: SafeSession(
                context, IndexingModel.file(context, "face.onnx").absolutePath,
                threads = threads, forcePlainCpu = true
            ).also { face = it }
            val pixels = bitmapPixels(
                aligned, 112, 112,
                floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f)
            )
            val embedding = session.run {
                mapOf("input" to floatTensor(pixels, longArrayOf(1, 3, 112, 112)))
            }.use { result -> tensorFloats(result[0] as OnnxTensor) }
            if (embedding.size < 128) return null
            return normalize(embedding)
        } catch (error: Exception) {
            return null
        } finally {
            aligned.recycle()
        }
    }

    private fun alignedFace(source: Bitmap, faceBox: DetectedFace): Bitmap? {
        val landmarks = faceBox.landmarks
        if (landmarks != null && landmarks.size >= 10) {
            val template = floatArrayOf(
                38.2946f, 51.6963f, 73.5318f, 51.5014f, 56.0252f,
                71.7366f, 41.5493f, 92.3655f, 70.7299f, 92.2041f
            )
            var meanX = 0f
            var meanY = 0f
            var meanU = 0f
            var meanV = 0f
            for (i in 0 until 5) {
                meanX += landmarks[i * 2] / 5f
                meanY += landmarks[i * 2 + 1] / 5f
                meanU += template[i * 2] / 5f
                meanV += template[i * 2 + 1] / 5f
            }
            var a = 0f
            var b = 0f
            var denom = 0f
            for (i in 0 until 5) {
                val x = landmarks[i * 2] - meanX
                val y = landmarks[i * 2 + 1] - meanY
                val u = template[i * 2] - meanU
                val v = template[i * 2 + 1] - meanV
                a += x * u + y * v
                b += x * v - y * u
                denom += x * x + y * y
            }
            if (denom > 1f) {
                a /= denom
                b /= denom
                val scale = sqrt(a * a + b * b)
                if (scale in 0.05f..20f) {
                    val matrix = Matrix()
                    matrix.setValues(
                        floatArrayOf(
                            a, -b, meanU - a * meanX + b * meanY,
                            b, a, meanV - b * meanX - a * meanY,
                            0f, 0f, 1f
                        )
                    )
                    val output = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
                    Canvas(output).drawBitmap(
                        source, matrix,
                        Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                    )
                    return output
                }
            }
        }
        val box = faceBox.box
        val side = (max(box.width(), box.height()) * 1.7f).toInt()
        if (side < 24) return null
        val centerX = box.centerX()
        val centerY = box.centerY() - box.height() * 0.05f
        val left = (centerX - side / 2f).toInt().coerceIn(0, max(0, source.width - side))
        val top = (centerY - side / 2f).toInt().coerceIn(0, max(0, source.height - side))
        val width = min(side, source.width - left)
        val height = min(side, source.height - top)
        if (width < 24 || height < 24) return null
        val crop = Bitmap.createBitmap(source, left, top, width, height)
        val output = Bitmap.createScaledBitmap(crop, 112, 112, true)
        if (output !== crop) crop.recycle()
        return output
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
