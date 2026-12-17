package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import id.mola.galery.model.MediaItem
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class PhotoAnalysis(
    val aesthetic: Float = 0f,
    val sharpness: Float = 0f,
    val exposure: Float = 0f,
    val topCalm: Float = 0f,
    val faceCenterY: Float = -1f,
    val perceptualHash: Long = 0L,
    val exactHash: String = "",
    val screenScore: Float = -1f,
    val textScore: Float = -1f
)

data class DuplicateGroup(
    val uris: List<String>,
    val keepUri: String
)

data class TripGroup(
    val uris: List<String>,
    val coverUri: String?,
    val startSeconds: Long,
    val endSeconds: Long
)

private fun tfliteInterpreter(context: Context, asset: String): TfliteModel {
    val model = FeatureModel.file(context, asset).readBytes()
    val buffer = ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder())
    buffer.put(model)
    buffer.rewind()
    return createTfliteModel(context, FeatureModel, buffer, threads = 2)
}

private fun squareBitmap(source: Bitmap, size: Int): Bitmap {
    val side = min(source.width, source.height)
    val left = (source.width - side) / 2
    val top = (source.height - side) / 2
    val cropped = if (side == source.width && side == source.height) source
        else Bitmap.createBitmap(source, left, top, side, side)
    val scaled = Bitmap.createScaledBitmap(cropped, size, size, true)
    if (cropped != source && cropped != scaled) cropped.recycle()
    return scaled
}

class PhotoEmbedder(context: Context) {
    private val clip: MobileClip? =
        if (FeatureModel.hasFile(context, "mobileclip_vision.onnx")) {
            runCatching { MobileClip(context) }.getOrNull()
        } else {
            null
        }
    private val interpreter: TfliteModel? = if (clip == null) {
        runCatching { tfliteInterpreter(context, "mobilenet_v3_embedder.tflite") }.getOrNull()
    } else {
        null
    }

    val hasClip: Boolean get() = clip != null

    val clipScores: (FloatArray) -> Map<String, Float>?
        get() = { embedding -> clip?.scores(embedding) }

    fun clipScoresForBitmap(source: Bitmap): Map<String, Float>? {
        val active = clip ?: return null
        val embedding = runCatching { active.embed(source) }.getOrNull() ?: return null
        return active.scores(embedding)
    }

    fun embed(source: Bitmap): FloatArray? {
        clip?.let { return it.embed(source) }
        val active = interpreter?.interpreter ?: return null
        val scaled = squareBitmap(source, 224)
        try {
            val pixels = IntArray(224 * 224)
            scaled.getPixels(pixels, 0, 224, 0, 0, 224, 224)
            val input = ByteBuffer.allocateDirect(224 * 224 * 3 * 4)
                .order(ByteOrder.nativeOrder())
            for (pixel in pixels) {
                input.putFloat(((pixel shr 16) and 0xFF) / 255f)
                input.putFloat(((pixel shr 8) and 0xFF) / 255f)
                input.putFloat((pixel and 0xFF) / 255f)
            }
            input.rewind()
            val output = Array(1) { FloatArray(1024) }
            active.run(input, output)
            val embedding = output[0]
            var norm = 0f
            for (value in embedding) norm += value * value
            norm = sqrt(norm)
            if (norm <= 0f || norm.isNaN()) return null
            for (i in embedding.indices) embedding[i] /= norm
            return embedding
        } finally {
            if (scaled != source) scaled.recycle()
        }
    }

    fun close() {
        interpreter?.close()
        clip?.close()
    }
}

class NimaAesthetic(context: Context) {
    private val model = tfliteInterpreter(context, "nima_aesthetic.tflite")
    private val interpreter: Interpreter get() = model.interpreter

    fun score(source: Bitmap): Float {
        val scaled = squareBitmap(source, 224)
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
            interpreter.run(input, output)
            var score = 0f
            var total = 0f
            for (i in 0 until 10) {
                score += (i + 1) * output[0][i]
                total += output[0][i]
            }
            return if (total > 0f) (score / total).coerceIn(1f, 10f) else 0f
        } finally {
            if (scaled != source) scaled.recycle()
        }
    }

    fun close() {
        model.close()
    }
}

fun reduceEmbedding(embedding: FloatArray): FloatArray {
    val reduced = FloatArray(128)
    val group = max(1, embedding.size / 128)
    for (i in embedding.indices) {
        reduced[min(127, i / group)] += embedding[i]
    }
    var norm = 0f
    for (value in reduced) norm += value * value
    norm = sqrt(norm)
    if (norm > 0f) for (i in reduced.indices) reduced[i] /= norm
    return reduced
}

fun embeddingCosine(a: FloatArray, b: FloatArray): Float {
    var dot = 0f
    val count = min(a.size, b.size)
    for (i in 0 until count) dot += a[i] * b[i]
    return dot
}

private fun grayPixels(bitmap: Bitmap, width: Int, height: Int): FloatArray {
    val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
    try {
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        return FloatArray(pixels.size) { index ->
            val pixel = pixels[index]
            0.299f * ((pixel shr 16) and 0xFF) +
                0.587f * ((pixel shr 8) and 0xFF) +
                0.114f * (pixel and 0xFF)
        }
    } finally {
        if (scaled != bitmap) scaled.recycle()
    }
}

private fun smoothScore(value: Float, low: Float, high: Float): Float =
    ((value - low) / max(0.0001f, high - low)).coerceIn(0f, 1f)

fun screenAndTextScores(bitmap: Bitmap): Pair<Float, Float> {
    val scale = min(112f / max(1, bitmap.width), 192f / max(1, bitmap.height))
    val width = max(24, (bitmap.width * scale).toInt())
    val height = max(24, (bitmap.height * scale).toInt())
    val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
    try {
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        fun red(pixel: Int): Int = (pixel shr 16) and 0xFF
        fun green(pixel: Int): Int = (pixel shr 8) and 0xFF
        fun blue(pixel: Int): Int = pixel and 0xFF
        fun luminance(pixel: Int): Float =
            0.299f * red(pixel) + 0.587f * green(pixel) + 0.114f * blue(pixel)
        fun colorDistance(a: Int, b: Int): Int =
            abs(red(a) - red(b)) + abs(green(a) - green(b)) + abs(blue(a) - blue(b))
        val colorCounts = IntArray(4096)
        var nearWhite = 0
        var nearBlack = 0
        for (pixel in pixels) {
            val key = ((red(pixel) shr 4) shl 8) or ((green(pixel) shr 4) shl 4) or
                (blue(pixel) shr 4)
            colorCounts[key]++
            val lum = luminance(pixel)
            if (lum > 238f) nearWhite++
            if (lum < 18f) nearBlack++
        }
        val uniqueColors = colorCounts.count { it > 0 }
        val dominantColor = (colorCounts.maxOrNull() ?: 0).toFloat() / pixels.size
        var flatPairs = 0
        var pairCount = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (x + 1 < width) {
                    pairCount++
                    if (colorDistance(pixels[index], pixels[index + 1]) < 28) flatPairs++
                }
                if (y + 1 < height) {
                    pairCount++
                    if (colorDistance(pixels[index], pixels[index + width]) < 28) flatPairs++
                }
            }
        }
        val flatRatio = flatPairs.toFloat() / max(1, pairCount)
        val rowUniform = BooleanArray(height)
        val columnUniform = BooleanArray(width)
        for (y in 0 until height) {
            val counts = IntArray(4096)
            for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                counts[((red(pixel) shr 4) shl 8) or ((green(pixel) shr 4) shl 4) or
                    (blue(pixel) shr 4)]++
            }
            rowUniform[y] = (counts.maxOrNull() ?: 0) >= width * 0.86f
        }
        for (x in 0 until width) {
            val counts = IntArray(4096)
            for (y in 0 until height) {
                val pixel = pixels[y * width + x]
                counts[((red(pixel) shr 4) shl 8) or ((green(pixel) shr 4) shl 4) or
                    (blue(pixel) shr 4)]++
            }
            columnUniform[x] = (counts.maxOrNull() ?: 0) >= height * 0.82f
        }
        val uniformRatio = (rowUniform.count { it }.toFloat() / height +
            columnUniform.count { it }.toFloat() / width) / 2f
        var topBand = 0
        while (topBand < height && rowUniform[topBand]) topBand++
        var bottomBand = 0
        while (bottomBand < height && rowUniform[height - 1 - bottomBand]) bottomBand++
        val bandRatio = (topBand + bottomBand).toFloat() / height
        var horizontalLines = 0
        for (y in 1 until height) {
            var strong = 0
            for (x in 0 until width) {
                if (abs(luminance(pixels[y * width + x]) -
                        luminance(pixels[(y - 1) * width + x])) > 52f
                ) strong++
            }
            if (strong >= width * 0.52f) horizontalLines++
        }
        var verticalLines = 0
        for (x in 1 until width) {
            var strong = 0
            for (y in 0 until height) {
                if (abs(luminance(pixels[y * width + x]) -
                        luminance(pixels[y * width + x - 1])) > 52f
                ) strong++
            }
            if (strong >= height * 0.48f) verticalLines++
        }
        val straightScore = min(1f, (horizontalLines + verticalLines) / 13f)
        var textRows = 0
        var denseRows = 0
        for (y in 0 until height) {
            var transitions = 0
            var previousDark: Boolean? = null
            var runLength = 0
            var shortRuns = 0
            var runs = 0
            for (x in 0 until width) {
                val dark = luminance(pixels[y * width + x]) < 118f
                if (previousDark == null) {
                    previousDark = dark
                    runLength = 1
                } else if (dark == previousDark) {
                    runLength++
                } else {
                    transitions++
                    runs++
                    if (runLength in 1..9) shortRuns++
                    previousDark = dark
                    runLength = 1
                }
            }
            if (transitions >= 10 && shortRuns >= max(4, runs / 2)) textRows++
            if (transitions >= 18) denseRows++
        }
        val textRowRatio = textRows.toFloat() / height
        val denseRowRatio = denseRows.toFloat() / height
        val whiteRatio = nearWhite.toFloat() / pixels.size
        val blackRatio = nearBlack.toFloat() / pixels.size
        val textScore = (
            smoothScore(textRowRatio, 0.10f, 0.48f) * 0.68f +
                smoothScore(denseRowRatio, 0.04f, 0.28f) * 0.32f
            ).coerceIn(0f, 1f)
        val flatScore = smoothScore(flatRatio, 0.52f, 0.88f)
        val paletteScore = 1f - smoothScore(uniqueColors.toFloat() / pixels.size, 0.035f, 0.22f)
        val uniformScore = smoothScore(uniformRatio, 0.10f, 0.52f)
        val bandScore = smoothScore(bandRatio, 0.035f, 0.24f)
        var screenScore = flatScore * 0.22f + straightScore * 0.20f +
            uniformScore * 0.17f + textScore * 0.22f + paletteScore * 0.09f +
            bandScore * 0.10f
        if (whiteRatio > 0.52f && textScore > 0.34f && flatRatio > 0.68f) {
            screenScore = max(screenScore, 0.78f)
        }
        if ((whiteRatio > 0.30f || blackRatio > 0.30f) && bandRatio > 0.14f &&
            textScore > 0.24f
        ) {
            screenScore = max(screenScore, 0.66f)
        }
        if (dominantColor > 0.42f && straightScore > 0.42f && textScore > 0.28f) {
            screenScore = max(screenScore, 0.74f)
        }
        return screenScore.coerceIn(0f, 1f) to textScore
    } finally {
        if (scaled != bitmap) scaled.recycle()
    }
}

fun analyzeBitmap(
    bitmap: Bitmap,
    faces: List<DetectedFace>,
    embedder: PhotoEmbedder?,
    nima: NimaAesthetic?,
    precomputedScreenText: Pair<Float, Float>? = null,
    precomputedEmbedding: FloatArray? = null
): Pair<PhotoAnalysis, FloatArray?> {
    val aesthetic = nima?.let { runCatching { it.score(bitmap) }.getOrDefault(0f) } ?: 0f
    val embedding = precomputedEmbedding
        ?: embedder?.let { runCatching { it.embed(bitmap) }.getOrNull() }
    val gray = grayPixels(bitmap, 128, 128)
    var laplacianSum = 0.0
    var laplacianSquare = 0.0
    var laplacianCount = 0
    var brightnessSum = 0.0
    var clipped = 0
    for (y in 1 until 127) {
        for (x in 1 until 127) {
            val index = y * 128 + x
            val value = gray[index]
            val laplacian = 4f * value - gray[index - 1] - gray[index + 1] -
                gray[index - 128] - gray[index + 128]
            laplacianSum += laplacian
            laplacianSquare += laplacian.toDouble() * laplacian
            laplacianCount++
        }
    }
    for (value in gray) {
        brightnessSum += value
        if (value < 8f || value > 247f) clipped++
    }
    val mean = laplacianSum / max(1, laplacianCount)
    val variance = max(0.0, laplacianSquare / max(1, laplacianCount) - mean * mean)
    val sharpness = (sqrt(variance) / 60.0).toFloat().coerceIn(0f, 1f)
    val averageBrightness = (brightnessSum / gray.size).toFloat() / 255f
    val clippedRatio = clipped.toFloat() / gray.size
    val exposure = (1f - abs(averageBrightness - 0.46f) * 1.6f - clippedRatio * 0.8f)
        .coerceIn(0f, 1f)
    var topEdge = 0.0
    var topCount = 0
    for (y in 1 until 32) {
        for (x in 1 until 127) {
            val index = y * 128 + x
            topEdge += abs(gray[index] - gray[index - 1]) + abs(gray[index] - gray[index - 128])
            topCount++
        }
    }
    val topCalm = (1f - (topEdge / max(1, topCount) / 36.0).toFloat()).coerceIn(0f, 1f)
    val small = grayPixels(bitmap, 9, 8)
    var hash = 0L
    var bit = 0
    for (y in 0 until 8) {
        for (x in 0 until 8) {
            if (small[y * 9 + x] > small[y * 9 + x + 1]) {
                hash = hash or (1L shl bit)
            }
            bit++
        }
    }
    val largestFace = faces.maxByOrNull { it.box.width() * it.box.height() }
    val faceCenterY = if (largestFace != null && bitmap.height > 0) {
        ((largestFace.box.top + largestFace.box.bottom) / 2f / bitmap.height).coerceIn(0f, 1f)
    } else {
        -1f
    }
    val screenText = precomputedScreenText ?: screenAndTextScores(bitmap)
    return PhotoAnalysis(
        aesthetic = aesthetic,
        sharpness = sharpness,
        exposure = exposure,
        topCalm = topCalm,
        faceCenterY = faceCenterY,
        perceptualHash = hash,
        screenScore = screenText.first,
        textScore = screenText.second
    ) to embedding
}

fun exactFileHash(context: Context, item: MediaItem): String {
    return runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(item.sizeBytes.toString().toByteArray())
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            val buffer = ByteArray(65536)
            val read = stream.read(buffer)
            if (read > 0) digest.update(buffer, 0, read)
        }
        digest.digest().joinToString("") { "%02x".format(it) }.take(24)
    }.getOrDefault("")
}

private fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

fun groupDuplicates(
    items: List<MediaItem>,
    analysis: Map<String, PhotoAnalysis>,
    embeddings: Map<String, FloatArray>
): List<DuplicateGroup> {
    val photos = items.filter { !it.video && it.uriString in analysis }
    if (photos.size < 2) return emptyList()
    val parent = IntArray(photos.size) { it }
    fun find(index: Int): Int {
        var root = index
        while (parent[root] != root) root = parent[root]
        var current = index
        while (parent[current] != root) {
            val next = parent[current]
            parent[current] = root
            current = next
        }
        return root
    }
    fun union(a: Int, b: Int) {
        val rootA = find(a)
        val rootB = find(b)
        if (rootA != rootB) parent[rootB] = rootA
    }
    val byExact = mutableMapOf<String, Int>()
    for ((index, item) in photos.withIndex()) {
        val hash = analysis[item.uriString]?.exactHash.orEmpty()
        if (hash.isNotEmpty() && item.sizeBytes > 0) {
            val previous = byExact.put(hash, index)
            if (previous != null) union(previous, index)
        }
    }
    for (i in photos.indices) {
        val first = photos[i]
        val firstAnalysis = analysis[first.uriString] ?: continue
        val firstEmbedding = embeddings[first.uriString]
        for (j in i + 1 until photos.size) {
            if (find(i) == find(j)) continue
            val second = photos[j]
            val secondAnalysis = analysis[second.uriString] ?: continue
            val distance = hammingDistance(
                firstAnalysis.perceptualHash, secondAnalysis.perceptualHash
            )
            if (distance <= 5) {
                union(i, j)
                continue
            }
            if (distance <= 14 && firstEmbedding != null) {
                val secondEmbedding = embeddings[second.uriString] ?: continue
                if (embeddingCosine(firstEmbedding, secondEmbedding) >= 0.985f) {
                    union(i, j)
                }
            }
        }
    }
    return photos.indices.groupBy { find(it) }.values
        .filter { it.size > 1 }
        .map { indices ->
            val groupItems = indices.map { photos[it] }
            val keep = groupItems.maxByOrNull { item ->
                val score = analysis[item.uriString]
                val megapixels = item.widthPx.toLong() * item.heightPx / 1000000f
                megapixels + (score?.aesthetic ?: 0f) * 2f +
                    (score?.sharpness ?: 0f) * 4f + item.sizeBytes / 5000000f
            } ?: groupItems.first()
            val ordered = listOf(keep) + groupItems.filter { it != keep }
                .sortedByDescending { it.timestampSeconds }
            DuplicateGroup(ordered.map { it.uriString }, keep.uriString)
        }
        .sortedByDescending { it.uris.size }
}

fun featuredScore(item: MediaItem, favorite: Boolean, analysis: PhotoAnalysis?): Float {
    val megapixels = item.widthPx.toLong() * item.heightPx / 1000000f
    if (analysis == null || analysis.aesthetic <= 0f) {
        return (if (favorite) 5f else 0f) + min(megapixels, 24f) / 12f
    }
    return analysis.aesthetic +
        analysis.sharpness * 1.6f +
        analysis.exposure * 1.1f +
        (if (favorite) 1.4f else 0f) +
        min(megapixels, 24f) / 24f
}

fun rankFeatured(
    items: List<MediaItem>,
    favorites: Set<android.net.Uri>,
    insights: MediaInsights
): List<MediaItem> {
    val candidates = items.filter { !it.video }
        .sortedByDescending { featuredScore(it, it.uri in favorites, insights.analysis[it.uriString]) }
    val picked = mutableListOf<MediaItem>()
    val deferred = mutableListOf<MediaItem>()
    for (item in candidates) {
        val embedding = insights.photoEmbeddings[item.uriString]
        val tooSimilar = embedding != null && picked.any { chosen ->
            val chosenEmbedding = insights.photoEmbeddings[chosen.uriString]
            chosenEmbedding != null && embeddingCosine(embedding, chosenEmbedding) >= 0.93f
        }
        if (tooSimilar && picked.size < 60) deferred += item else picked += item
    }
    return picked + deferred
}

fun looksLikeScreenshotMetadata(item: MediaItem): Boolean {
    val name = displayMolaName(item.name).lowercase()
    val album = item.album.lowercase()
    val owner = item.ownerPackage.lowercase()
    return name.contains("screenshot") || name.contains("screen_shot") ||
        name.contains("screen-shot") || name.contains("screencap") ||
        name.contains("tangkapan layar") || album.contains("screenshot") ||
        album.contains("tangkapan layar") || owner.contains("systemui")
}

private fun looksLikeDocumentMetadata(item: MediaItem): Boolean {
    val text = (displayMolaName(item.name) + " " + item.album).lowercase()
    return listOf(
        "document", "dokumen", "receipt", "invoice", "struk", "meme",
        "chat screenshot", "scan_", "scanned"
    ).any { text.contains(it) }
}

fun rankWallpaper(items: List<MediaItem>, insights: MediaInsights): List<MediaItem> {
    val duplicateExtras = insights.duplicateGroups.flatMap { group ->
        group.uris.filter { it != group.keepUri }
    }.toSet()
    val candidates = items.filter { item ->
        if (item.video || item.heightPx <= item.widthPx || item.widthPx < 540) {
            return@filter false
        }
        if (item.uriString in insights.damagedUris || item.uriString in duplicateExtras) {
            return@filter false
        }
        if (looksLikeScreenshotMetadata(item) || looksLikeDocumentMetadata(item)) {
            return@filter false
        }
        val analysis = insights.analysis[item.uriString]
        if (analysis != null && analysis.screenScore >= 0.55f) return@filter false
        if (analysis != null && analysis.textScore >= 0.58f) return@filter false
        val ocr = insights.ocrTexts[item.uriString].orEmpty()
        val words = ocr.split(Regex("\\s+")).count { it.length >= 2 }
        if (words >= 10 || ocr.length >= 90) return@filter false
        if (words >= 6 && (analysis?.screenScore ?: 0f) >= 0.34f) return@filter false
        true
    }.sortedByDescending { item ->
        val analysis = insights.analysis[item.uriString]
        val ratio = item.widthPx.toFloat() / max(1, item.heightPx)
        val ratioScore = (1f - abs(ratio - 0.462f) * 2.2f).coerceIn(0f, 1f)
        val megapixels = item.widthPx.toLong() * item.heightPx / 1000000f
        val faceScore = when {
            analysis == null || analysis.faceCenterY < 0f -> 0.6f
            analysis.faceCenterY < 0.30f -> 0f
            analysis.faceCenterY in 0.38f..0.72f -> 1f
            else -> 0.5f
        }
        val screenPenalty = when {
            analysis == null || analysis.screenScore < 0f -> 0.8f
            analysis.screenScore >= 0.44f -> 4.5f
            analysis.screenScore >= 0.36f -> 2.2f
            else -> analysis.screenScore * 1.4f
        }
        val textPenalty = if (analysis == null || analysis.textScore < 0f) {
            0f
        } else {
            analysis.textScore * 2.4f
        }
        (analysis?.aesthetic ?: 4f) +
            (analysis?.sharpness ?: 0f) * 1.2f +
            (analysis?.exposure ?: 0f) +
            (analysis?.topCalm ?: 0.4f) * 1.6f +
            ratioScore * 1.8f +
            faceScore * 1.4f +
            min(megapixels, 20f) / 20f -
            screenPenalty - textPenalty
    }
    val picked = mutableListOf<MediaItem>()
    val deferred = mutableListOf<MediaItem>()
    for (item in candidates) {
        val embedding = insights.photoEmbeddings[item.uriString]
        val tooSimilar = embedding != null && picked.any { chosen ->
            val chosenEmbedding = insights.photoEmbeddings[chosen.uriString]
            chosenEmbedding != null && embeddingCosine(embedding, chosenEmbedding) >= 0.94f
        }
        if (tooSimilar && picked.size < 60) deferred += item else picked += item
    }
    return picked + deferred
}

private fun distanceKm(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
    val earth = 6371.0
    val dLat = Math.toRadians(b.first - a.first)
    val dLng = Math.toRadians(b.second - a.second)
    val lat1 = Math.toRadians(a.first)
    val lat2 = Math.toRadians(b.first)
    val h = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
        kotlin.math.cos(lat1) * kotlin.math.cos(lat2) *
        kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
    return 2 * earth * kotlin.math.asin(min(1.0, sqrt(h)))
}

fun groupTrips(items: List<MediaItem>, insights: MediaInsights): List<TripGroup> {
    val located = items.filter { !it.video }
        .mapNotNull { item ->
            val point = insights.locations[item.uriString]
                ?: if (item.lat != 0.0 || item.lng != 0.0) item.lat to item.lng else null
            point?.let { item to it }
        }
        .sortedBy { it.first.timestampSeconds }
    if (located.size < 3) return emptyList()
    val clusters = mutableListOf<MutableList<Pair<MediaItem, Pair<Double, Double>>>>()
    for (entry in located) {
        val current = clusters.lastOrNull()
        val previous = current?.lastOrNull()
        val sameTrip = current != null && previous != null &&
            entry.first.timestampSeconds - previous.first.timestampSeconds <= 3L * 24 * 3600 &&
            distanceKm(previous.second, entry.second) <= 80.0
        if (sameTrip) current += entry else clusters += mutableListOf(entry)
    }
    val meaningful = clusters.filter { it.size >= 3 }
    if (meaningful.isEmpty()) return emptyList()
    val largest = meaningful.maxByOrNull { it.size }
    val trips = meaningful.filter { cluster ->
        cluster !== largest || located.size == cluster.size ||
            cluster.size < located.size * 0.55f
    }
    return trips.map { cluster ->
        val clusterItems = cluster.map { it.first }
        val cover = clusterItems.maxByOrNull { item ->
            val analysis = insights.analysis[item.uriString]
            (analysis?.aesthetic ?: 0f) + (analysis?.sharpness ?: 0f) * 1.5f
        }
        val ordered = listOfNotNull(cover) + clusterItems.filter { it != cover }
            .sortedByDescending { it.timestampSeconds }
        TripGroup(
            uris = ordered.map { it.uriString },
            coverUri = cover?.uriString,
            startSeconds = clusterItems.minOf { it.timestampSeconds },
            endSeconds = clusterItems.maxOf { it.timestampSeconds }
        )
    }.sortedByDescending { it.endSeconds }
}
