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
import android.graphics.RectF
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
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
    val animeScore: Float = 0f,
    val screenScore: Float = 0f,
    val objects: List<DetectedObject> = emptyList(),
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

    fun aestheticScore(source: Bitmap): Float {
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
            fun scorePrepared(prepared: Bitmap): Float {
                val pixels = IntArray(224 * 224)
                prepared.getPixels(pixels, 0, 224, 0, 0, 224, 224)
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
                return score.coerceIn(1f, 10f)
            }
            fun scoreCrop(
                crop: Bitmap,
                flip: Boolean,
                knownScore: Float? = null
            ): Float {
                val scaled = Bitmap.createScaledBitmap(crop, 224, 224, true)
                try {
                    val score = knownScore ?: scorePrepared(scaled)
                    if (!flip) return score
                    val matrix = Matrix().apply { preScale(-1f, 1f) }
                    val flipped = Bitmap.createBitmap(
                        scaled, 0, 0, scaled.width, scaled.height, matrix, true
                    )
                    try {
                        return (score + scorePrepared(flipped)) / 2f
                    } finally {
                        if (flipped !== scaled) flipped.recycle()
                    }
                } finally {
                    if (scaled !== crop) scaled.recycle()
                }
            }
            val side = min(source.width, source.height)
            val aspect = source.width.toFloat() / max(1, source.height)
            val offsets = when {
                aspect > 1.35f -> listOf(
                    0 to (source.height - side) / 2,
                    (source.width - side) / 2 to (source.height - side) / 2,
                    source.width - side to (source.height - side) / 2
                )
                aspect < 0.74f -> listOf(
                    (source.width - side) / 2 to 0,
                    (source.width - side) / 2 to (source.height - side) / 2,
                    (source.width - side) / 2 to source.height - side
                )
                else -> listOf((source.width - side) / 2 to (source.height - side) / 2)
            }
            val centerOffset = offsets[offsets.size / 2]
            val centerCrop = Bitmap.createBitmap(
                source, centerOffset.first, centerOffset.second, side, side
            )
            val firstScore = try {
                scoreCrop(centerCrop, flip = false)
            } finally {
                if (centerCrop !== source) centerCrop.recycle()
            }
            val borderline = firstScore in 3.0f..4.6f ||
                (offsets.size > 1 && firstScore >= 5.5f)
            if (!borderline) return@runCatching firstScore.coerceIn(1f, 10f)
            var total = 0f
            for ((left, top) in offsets) {
                val crop = Bitmap.createBitmap(source, left, top, side, side)
                try {
                    total += if (left == centerOffset.first &&
                        top == centerOffset.second
                    ) {
                        scoreCrop(crop, flip = true, knownScore = firstScore)
                    } else {
                        scoreCrop(crop, flip = true)
                    }
                } finally {
                    if (crop !== source) crop.recycle()
                }
            }
            (total / offsets.size).coerceIn(1f, 10f)
        }.getOrElse {
            nimaFailed = true
            5f
        }
    }

    private fun objectIou(a: RectF, b: RectF): Float {
        val overlap = RectF()
        if (!overlap.setIntersect(a, b)) return 0f
        val intersection = overlap.width() * overlap.height()
        val union = a.width() * a.height() + b.width() * b.height() - intersection
        return if (union > 0f) intersection / union else 0f
    }

    private fun nonMaxSuppress(candidates: List<DetectedObject>): List<DetectedObject> {
        val kept = mutableListOf<DetectedObject>()
        for (candidate in candidates.sortedByDescending { it.score }) {
            if (kept.any {
                    it.classId == candidate.classId && objectIou(it.box, candidate.box) > 0.45f
                }
            ) {
                continue
            }
            kept += candidate
            if (kept.size >= 40) break
        }
        return kept
    }

    private fun mergeDetections(
        first: List<DetectedObject>,
        second: List<DetectedObject>
    ): List<DetectedObject> {
        val merged = mutableListOf<DetectedObject>()
        val usedSecond = BooleanArray(second.size)
        for (candidate in first) {
            var bestIndex = -1
            var bestIou = 0.50f
            for ((index, other) in second.withIndex()) {
                if (usedSecond[index] || other.classId != candidate.classId) continue
                val iou = objectIou(candidate.box, other.box)
                if (iou > bestIou) {
                    bestIou = iou
                    bestIndex = index
                }
            }
            if (bestIndex >= 0) {
                usedSecond[bestIndex] = true
                val other = second[bestIndex]
                val score = ((candidate.score + other.score) / 2f + 0.02f).coerceAtMost(1f)
                merged += DetectedObject(
                    RectF(
                        (candidate.box.left + other.box.left) / 2f,
                        (candidate.box.top + other.box.top) / 2f,
                        (candidate.box.right + other.box.right) / 2f,
                        (candidate.box.bottom + other.box.bottom) / 2f
                    ),
                    score,
                    candidate.classId
                )
            } else {
                merged += candidate.copy(score = candidate.score * 0.96f)
            }
        }
        for ((index, candidate) in second.withIndex()) {
            if (!usedSecond[index]) {
                merged += candidate.copy(score = candidate.score * 0.96f)
            }
        }
        return nonMaxSuppress(merged)
    }

    private fun detectOnce(source: Bitmap): List<DetectedObject> {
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
            if (anchors <= 0) return emptyList()
            var maxBoxWidth = 0f
            for (anchor in 0 until anchors) {
                val widthValue = output[2 * anchors + anchor]
                if (widthValue > maxBoxWidth) maxBoxWidth = widthValue
            }
            val boxScaleX = if (maxBoxWidth <= 2f) 640f else 1f
            val boxScaleY = if (maxBoxWidth <= 2f) 480f else 1f
            val classes = listOf(0) + (14..23).toList() + (46..55).toList()
            val candidates = mutableListOf<DetectedObject>()
            val sourceArea = source.width.toFloat() * source.height
            for (anchor in 0 until anchors) {
                val centerX = output[anchor] * boxScaleX
                val centerY = output[anchors + anchor] * boxScaleY
                val boxWidth = output[2 * anchors + anchor] * boxScaleX
                val boxHeight = output[3 * anchors + anchor] * boxScaleY
                if (!centerX.isFinite() || !centerY.isFinite() ||
                    !boxWidth.isFinite() || !boxHeight.isFinite() ||
                    boxWidth < 8f || boxHeight < 8f ||
                    boxWidth > 680f || boxHeight > 520f
                ) {
                    continue
                }
                val sourceLeft = ((centerX - boxWidth / 2f - left) / scale)
                    .coerceIn(0f, source.width.toFloat())
                val sourceTop = ((centerY - boxHeight / 2f - top) / scale)
                    .coerceIn(0f, source.height.toFloat())
                val sourceRight = ((centerX + boxWidth / 2f - left) / scale)
                    .coerceIn(0f, source.width.toFloat())
                val sourceBottom = ((centerY + boxHeight / 2f - top) / scale)
                    .coerceIn(0f, source.height.toFloat())
                val clippedWidth = sourceRight - sourceLeft
                val clippedHeight = sourceBottom - sourceTop
                if (clippedWidth < 8f || clippedHeight < 8f) continue
                val areaRatio = clippedWidth * clippedHeight / max(1f, sourceArea)
                if (areaRatio !in 0.0008f..0.92f) continue
                val aspect = clippedWidth / clippedHeight
                for (classId in classes) {
                    val score = output[(4 + classId) * anchors + anchor]
                    val threshold = if (classId in 46..55) 0.35f else 0.20f
                    if (!score.isFinite() || score < threshold) continue
                    val plausibleAspect = when (classId) {
                        0 -> aspect in 0.10f..3.2f
                        in 14..23 -> aspect in 0.18f..5.5f
                        else -> aspect in 0.12f..8f
                    }
                    if (!plausibleAspect) continue
                    candidates += DetectedObject(
                        RectF(sourceLeft, sourceTop, sourceRight, sourceBottom),
                        score.coerceIn(0f, 1f),
                        classId
                    )
                }
            }
            return nonMaxSuppress(candidates)
        } finally {
            letterboxed.recycle()
        }
    }

    private fun detectObjects(
        source: Bitmap,
        includeFlip: Boolean = true
    ): List<DetectedObject> {
        val original = detectOnce(source)
        if (!includeFlip) return original
        val scores = scoresFromObjects(original)
        var animalScore = 0f
        for (classId in 14..23) animalScore = max(animalScore, scores[classId])
        var foodScore = 0f
        for (classId in 46..55) foodScore = max(foodScore, scores[classId])
        val borderline = scores[0] in 0.20f..0.60f ||
            animalScore in 0.20f..0.65f ||
            foodScore in 0.35f..0.65f
        if (!borderline) return original
        val matrix = Matrix().apply { preScale(-1f, 1f) }
        val flipped = Bitmap.createBitmap(
            source, 0, 0, source.width, source.height, matrix, true
        )
        try {
            val mirrored = detectOnce(flipped).map { item ->
                DetectedObject(
                    RectF(
                        source.width - item.box.right,
                        item.box.top,
                        source.width - item.box.left,
                        item.box.bottom
                    ),
                    item.score,
                    item.classId
                )
            }
            return mergeDetections(original, mirrored)
        } finally {
            if (flipped !== source) flipped.recycle()
        }
    }

    private fun scoresFromObjects(objects: List<DetectedObject>): FloatArray {
        val scores = FloatArray(80)
        for (item in objects) {
            if (item.classId in scores.indices && item.score > scores[item.classId]) {
                scores[item.classId] = item.score
            }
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
        var bestIndex = -1
        for (i in probs.indices) {
            if (i == 17) continue
            if (bestIndex < 0 || probs[i] > probs[bestIndex]) bestIndex = i
        }
        val label = SCREEN_LABELS.getOrElse(bestIndex) { "other" }
        val otherScore = probs.getOrElse(17) { 0f }
        val score = (1f - otherScore).coerceIn(0f, 1f)
        return score to label
    }

    private fun letterboxedSquare(source: Bitmap, size: Int): Bitmap {
        if (source.width == source.height) {
            return Bitmap.createScaledBitmap(source, size, size, true)
        }
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(android.graphics.Color.rgb(114, 114, 114))
        val scale = min(size.toFloat() / source.width, size.toFloat() / source.height)
        val width = max(1, (source.width * scale).toInt())
        val height = max(1, (source.height * scale).toInt())
        val left = (size - width) / 2
        val top = (size - height) / 2
        canvas.drawBitmap(
            source, null, Rect(left, top, left + width, top + height),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        return output
    }

    private fun animeScoreOf(prepared: Bitmap): Float {
        val pixels = bitmapPixels(
            prepared, 384, 384,
            floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f)
        )
        return anime.run {
            mapOf("input" to floatTensor(pixels, longArrayOf(1, 3, 384, 384)))
        }.use { result ->
            tensorFloats(result[0] as OnnxTensor).firstOrNull() ?: 0f
        }
    }

    fun animeScore(source: Bitmap, subjectCrop: Boolean = false): Float {
        if (subjectCrop) {
            val prepared = letterboxedSquare(source, 384)
            try {
                return animeScoreOf(prepared)
            } finally {
                if (prepared !== source) prepared.recycle()
            }
        }
        fun flippedScore(prepared: Bitmap, knownScore: Float): Float {
            val matrix = Matrix().apply { preScale(-1f, 1f) }
            val flipped = Bitmap.createBitmap(
                prepared, 0, 0, prepared.width, prepared.height, matrix, true
            )
            try {
                return (knownScore + animeScoreOf(flipped)) / 2f
            } finally {
                if (flipped !== prepared) flipped.recycle()
            }
        }
        val prepared = letterboxedSquare(source, 384)
        try {
            val firstScore = animeScoreOf(prepared)
            val aspect = source.width.toFloat() / max(1, source.height)
            val borderline = firstScore in 0.20f..0.92f ||
                (aspect !in 0.74f..1.35f && firstScore >= 0.12f)
            if (!borderline) return firstScore
            val fullScore = flippedScore(prepared, firstScore)
            if (aspect in 0.74f..1.35f) return fullScore
            val side = min(source.width, source.height)
            val left = (source.width - side) / 2
            val top = (source.height - side) / 2
            val crop = Bitmap.createBitmap(source, left, top, side, side)
            try {
                val cropPrepared = letterboxedSquare(crop, 384)
                try {
                    return fullScore * 0.70f + animeScoreOf(cropPrepared) * 0.30f
                } finally {
                    if (cropPrepared !== crop) cropPrepared.recycle()
                }
            } finally {
                if (crop !== source) crop.recycle()
            }
        } finally {
            if (prepared !== source) prepared.recycle()
        }
    }

    fun isFiction(source: Bitmap): Boolean =
        screenshotScore(source).first >= 0.60f || animeScore(source) >= 0.75f

    fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        return runCatching {
            var objects = detectObjects(source)
            var detected = scoresFromObjects(objects)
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
            val animalAmbiguous = !isAnimal(detected) && animalScoreOf(detected) >= 0.15f
            val personAmbiguous = detected[0] in 0.28f..0.45f
            if (animalAmbiguous || personAmbiguous) {
                val side = min(source.width, source.height)
                val offsets = if (source.height > source.width) {
                    listOf(
                        0 to 0,
                        0 to (source.height - side) / 2,
                        0 to source.height - side
                    )
                } else if (source.width > source.height) {
                    listOf(
                        0 to 0,
                        (source.width - side) / 2 to 0,
                        source.width - side to 0
                    )
                } else {
                    emptyList()
                }
                for ((left, top) in offsets) {
                    val crop = Bitmap.createBitmap(source, left, top, side, side)
                    try {
                        val cropObjects = detectObjects(crop, includeFlip = false)
                            .filter { it.classId == 0 || it.classId in 14..23 }
                            .map { item ->
                                DetectedObject(
                                    RectF(
                                        item.box.left + left,
                                        item.box.top + top,
                                        item.box.right + left,
                                        item.box.bottom + top
                                    ),
                                    item.score,
                                    item.classId
                                )
                            }
                        objects = mergeDetections(objects, cropObjects)
                        detected = scoresFromObjects(objects)
                    } finally {
                        if (crop !== source) crop.recycle()
                    }
                    if ((!animalAmbiguous || isAnimal(detected)) &&
                        (!personAmbiguous || detected[0] >= 0.45f)
                    ) break
                }
            }
            val person = detected[0] >= 0.45f
            val (screenScore, screenLabel) = screenshotScore(source)
            val isScreenshot = screenScore >= 0.60f
            val animeScore = animeScore(source)
            val isAnime = animeScore >= 0.75f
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
                keywords = keywords.joinToString(" "),
                animalScore = animalScore,
                personScore = detected[0],
                animeScore = animeScore,
                screenScore = screenScore,
                objects = objects
            )
            verdict to embedImage(source)
        }.getOrNull()
    }

    fun embedImage(source: Bitmap): FloatArray {
        val prepared = Bitmap.createScaledBitmap(source, 32, 32, true)
        try {
            val pixels = IntArray(32 * 32)
            prepared.getPixels(pixels, 0, 32, 0, 0, 32, 32)
            val features = FloatArray(128)
            val luminanceHistogram = FloatArray(16)
            for (y in 0 until 32) {
                for (x in 0 until 32) {
                    val pixel = pixels[y * 32 + x]
                    val red = ((pixel shr 16) and 0xFF) / 255f
                    val green = ((pixel shr 8) and 0xFF) / 255f
                    val blue = (pixel and 0xFF) / 255f
                    val luminance = 0.299f * red + 0.587f * green + 0.114f * blue
                    val layoutIndex = (y / 4) * 8 + x / 4
                    features[layoutIndex] += (luminance - 0.5f) / 16f * 1.45f
                    val colorIndex = 64 + ((y / 8) * 4 + x / 8) * 3
                    features[colorIndex] += (red - 0.5f) / 64f * 0.80f
                    features[colorIndex + 1] += (green - 0.5f) / 64f * 0.80f
                    features[colorIndex + 2] += (blue - 0.5f) / 64f * 0.80f
                    val bin = (luminance * 15.999f).toInt().coerceIn(0, 15)
                    luminanceHistogram[bin] += 1f / pixels.size
                }
            }
            for (i in luminanceHistogram.indices) {
                features[112 + i] = sqrt(luminanceHistogram[i]) * 0.35f
            }
            return normalize(features)
        } finally {
            if (prepared !== source) prepared.recycle()
        }
    }

    fun faceEmbedding(source: Bitmap, faceBox: DetectedFace): FloatArray? {
        val aligned = alignedFace(source, faceBox) ?: return null
        try {
            val session = face ?: SafeSession(
                context, IndexingModel.file(context, "face.onnx").absolutePath,
                threads = threads, forcePlainCpu = true
            ).also { face = it }
            fun embedAligned(faceBitmap: Bitmap): FloatArray {
                val pixels = bitmapPixels(
                    faceBitmap, 112, 112,
                    floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f)
                )
                return session.run {
                    mapOf("input" to floatTensor(pixels, longArrayOf(1, 3, 112, 112)))
                }.use { result -> tensorFloats(result[0] as OnnxTensor) }
            }
            val embedding = embedAligned(aligned)
            if (embedding.size < 128) return null
            val landmarks = faceBox.landmarks
            val faceWidth = faceBox.box.width()
            val faceHeight = faceBox.box.height()
            val borderline = faceWidth < 80f || faceHeight < 80f ||
                faceWidth / max(1f, faceHeight) !in 0.75f..1.25f ||
                landmarks == null || landmarks.size < 10 ||
                abs(landmarks[1] - landmarks[3]) > faceHeight * 0.08f ||
                abs(landmarks[4] - (landmarks[0] + landmarks[2]) / 2f) >
                faceWidth * 0.12f
            if (!borderline) return normalize(embedding)
            val matrix = Matrix().apply { preScale(-1f, 1f) }
            val flipped = Bitmap.createBitmap(
                aligned, 0, 0, aligned.width, aligned.height, matrix, true
            )
            try {
                val flippedEmbedding = embedAligned(flipped)
                if (flippedEmbedding.size == embedding.size) {
                    for (i in embedding.indices) {
                        embedding[i] = (embedding[i] + flippedEmbedding[i]) / 2f
                    }
                }
            } finally {
                if (flipped !== aligned) flipped.recycle()
            }
            return normalize(embedding)
        } catch (error: Exception) {
            return null
        } finally {
            aligned.recycle()
        }
    }

    private fun alignedFace(source: Bitmap, faceBox: DetectedFace): Bitmap? {
        if (source.isRecycled) return null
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
        val output = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(android.graphics.Color.rgb(114, 114, 114))
        val scale = min(112f / width, 112f / height)
        val targetWidth = max(1, (width * scale).toInt())
        val targetHeight = max(1, (height * scale).toInt())
        val targetLeft = (112 - targetWidth) / 2
        val targetTop = (112 - targetHeight) / 2
        canvas.drawBitmap(
            crop, null,
            Rect(targetLeft, targetTop, targetLeft + targetWidth, targetTop + targetHeight),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        if (crop !== source) crop.recycle()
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
