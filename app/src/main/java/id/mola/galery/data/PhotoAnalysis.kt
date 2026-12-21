package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import id.mola.galery.model.MediaItem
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

class PhotoEmbedder(context: Context, threads: Int = maxAiThreads(4)) {
    private val engine = IndexingEngine(context, threads)
    private var cachedBitmapId = 0
    private var cachedVerdict: IndexingVerdict? = null
    private var cachedEmbedding: FloatArray? = null

    val hasClip: Boolean get() = true

    val clipScores: (FloatArray) -> Map<String, Float>?
        get() = { cachedVerdict?.scores() }

    private fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        val id = System.identityHashCode(source)
        val verdict = cachedVerdict
        val embedding = cachedEmbedding
        if (id == cachedBitmapId && verdict != null && embedding != null) {
            return verdict to embedding
        }
        val result = runCatching { engine.analyze(source) }.getOrNull() ?: return null
        cachedBitmapId = id
        cachedVerdict = result.first
        cachedEmbedding = result.second
        return result
    }

    fun verdict(source: Bitmap): IndexingVerdict? = analyze(source)?.first

    fun animeScore(source: Bitmap): Float? =
        runCatching { engine.animeScore(source, subjectCrop = true) }.getOrNull()

    fun isFiction(source: Bitmap): Boolean =
        runCatching { engine.isFiction(source) }.getOrDefault(false)

    fun aesthetic(source: Bitmap): Float =
        runCatching { engine.aestheticScore(source) }.getOrDefault(0f)

    fun ocrText(source: Bitmap): String {
        val verdict = analyze(source)?.first ?: return ""
        return listOf(verdict.text, verdict.keywords)
            .filter { it.isNotBlank() }.joinToString(" ")
    }

    fun faceEmbedding(source: Bitmap, face: DetectedFace): FloatArray? =
        runCatching { engine.faceEmbedding(source, face) }.getOrNull()

    fun extractText(source: Bitmap): String =
        runCatching { engine.extractText(source) }.getOrDefault("")

    fun clipScoresForBitmap(source: Bitmap): Map<String, Float>? =
        analyze(source)?.first?.scores()

    fun embed(source: Bitmap): FloatArray? = analyze(source)?.second

    fun close() {
        engine.close()
    }
}

class NimaAesthetic(private val embedder: PhotoEmbedder) {
    fun score(source: Bitmap): Float = embedder.aesthetic(source)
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
    val aesthetic = nima?.let { runCatching { it.score(bitmap) }.getOrDefault(5f) } ?: 5f
    val embedding = precomputedEmbedding
        ?: embedder?.let { runCatching { it.embed(bitmap) }.getOrNull() }
    val longSide = 160
    val scale = longSide.toFloat() / max(1, max(bitmap.width, bitmap.height))
    val grayWidth = max(16, (bitmap.width * scale).toInt())
    val grayHeight = max(16, (bitmap.height * scale).toInt())
    val gray = grayPixels(bitmap, grayWidth, grayHeight)
    var laplacianSum = 0.0
    var laplacianSquare = 0.0
    var laplacianCount = 0
    var gradientSum = 0.0
    var brightnessSum = 0.0
    var clipped = 0
    for (y in 1 until grayHeight - 1) {
        for (x in 1 until grayWidth - 1) {
            val index = y * grayWidth + x
            val value = gray[index]
            val laplacian = 4f * value - gray[index - 1] - gray[index + 1] -
                gray[index - grayWidth] - gray[index + grayWidth]
            laplacianSum += laplacian
            laplacianSquare += laplacian.toDouble() * laplacian
            gradientSum += abs(gray[index + 1] - gray[index - 1]) +
                abs(gray[index + grayWidth] - gray[index - grayWidth])
            laplacianCount++
        }
    }
    for (value in gray) {
        brightnessSum += value
        if (value < 8f || value > 247f) clipped++
    }
    val mean = laplacianSum / max(1, laplacianCount)
    val variance = max(0.0, laplacianSquare / max(1, laplacianCount) - mean * mean)
    val laplacianSharpness = (sqrt(variance) / 60.0).toFloat()
    val gradientSharpness =
        (gradientSum / max(1, laplacianCount) / 72.0).toFloat()
    val sharpness = (laplacianSharpness * 0.72f + gradientSharpness * 0.28f)
        .coerceIn(0f, 1f)
    val averageBrightness = (brightnessSum / gray.size).toFloat() / 255f
    val clippedRatio = clipped.toFloat() / gray.size
    val exposure = (1f - abs(averageBrightness - 0.46f) * 1.6f - clippedRatio * 0.8f)
        .coerceIn(0f, 1f)
    var topEdge = 0.0
    var topCount = 0
    val topRows = max(2, grayHeight / 4)
    for (y in 1 until topRows) {
        for (x in 1 until grayWidth - 1) {
            val index = y * grayWidth + x
            topEdge += abs(gray[index] - gray[index - 1]) +
                abs(gray[index] - gray[index - grayWidth])
            topCount++
        }
    }
    val topCalm = (1f - (topEdge / max(1, topCount) / 36.0).toFloat()).coerceIn(0f, 1f)
    val small = grayPixels(bitmap, 36, 32)
    var hash = 0L
    var bit = 0
    for (y in 0 until 8) {
        val row = FloatArray(9)
        for (cellX in 0 until 9) {
            var total = 0f
            for (dy in 0 until 4) {
                for (dx in 0 until 4) {
                    total += small[(y * 4 + dy) * 36 + cellX * 4 + dx]
                }
            }
            row[cellX] = total / 16f
        }
        for (x in 0 until 8) {
            if (row[x] > row[x + 1]) hash = hash or (1L shl bit)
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
        digest.update("mola-sampled-v2:".toByteArray())
        digest.update(item.sizeBytes.toString().toByteArray())
        val descriptor = context.contentResolver.openFileDescriptor(item.uri, "r")
        if (descriptor != null) {
            descriptor.use { parcel ->
                java.io.FileInputStream(parcel.fileDescriptor).channel.use { channel ->
                    val size = channel.size()
                    digest.update(size.toString().toByteArray())
                    val chunk = 65536L
                    val positions = listOf(
                        0L,
                        max(0L, size / 2L - chunk / 2L),
                        max(0L, size - chunk)
                    ).distinct()
                    val buffer = java.nio.ByteBuffer.allocate(chunk.toInt())
                    for (position in positions) {
                        digest.update(position.toString().toByteArray())
                        buffer.clear()
                        var offset = position
                        while (buffer.hasRemaining()) {
                            val read = channel.read(buffer, offset)
                            if (read < 0) break
                            offset += read
                        }
                        buffer.flip()
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        digest.update(bytes)
                    }
                }
            }
        } else {
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                val buffer = ByteArray(65536)
                val read = stream.read(buffer)
                if (read > 0) digest.update(buffer, 0, read)
            }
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
            val secondEmbedding = embeddings[second.uriString]
            val cosine = if (firstEmbedding != null && secondEmbedding != null) {
                embeddingCosine(firstEmbedding, secondEmbedding)
            } else {
                -1f
            }
            val sameAspect = abs(
                first.widthPx.toFloat() / max(1, first.heightPx) -
                    second.widthPx.toFloat() / max(1, second.heightPx)
            ) < 0.03f
            if ((distance <= 2 && sameAspect && (cosine < 0f || cosine >= 0.94f)) ||
                (distance <= 8 && cosine >= 0.975f) ||
                (distance <= 16 && cosine >= 0.992f)
            ) {
                union(i, j)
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
        .map { it to featuredScore(it, it.uri in favorites, insights.analysis[it.uriString]) }
        .sortedByDescending { it.second }
        .map { it.first }
    val picked = mutableListOf<MediaItem>()
    val deferred = mutableListOf<MediaItem>()
    for (item in candidates) {
        val embedding = insights.photoEmbeddings[item.uriString]
        val tooSimilar = picked.size < 60 && embedding != null && picked.any { chosen ->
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

private val WHITESPACE_REGEX = Regex("\\s+")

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
        val words = ocr.split(WHITESPACE_REGEX).count { it.length >= 2 }
        if (words >= 10 || ocr.length >= 90) return@filter false
        if (words >= 6 && (analysis?.screenScore ?: 0f) >= 0.34f) return@filter false
        true
    }.map { item -> item to run {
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
    } }.sortedByDescending { it.second }.map { it.first }
    val picked = mutableListOf<MediaItem>()
    val deferred = mutableListOf<MediaItem>()
    for (item in candidates) {
        val embedding = insights.photoEmbeddings[item.uriString]
        val tooSimilar = picked.size < 60 && embedding != null && picked.any { chosen ->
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

fun isLowQualityMedia(item: MediaItem, analysis: PhotoAnalysis?): Boolean {
    val shortSide = min(item.widthPx, item.heightPx)
    val longSide = max(item.widthPx, item.heightPx)
    if (shortSide <= 0 || longSide <= 0) return false
    val pixels = shortSide.toLong() * longSide.toLong()
    if (item.video) {
        if (shortSide <= 240 && longSide <= 480) return true
        val bitrateKbps = if (item.durationMs >= 3000 && item.sizeBytes > 0) {
            item.sizeBytes * 8.0 / item.durationMs
        } else {
            null
        }
        val bitsPerPixelFrame = bitrateKbps?.let { it * 1000.0 / (pixels * 30.0) }
        if (shortSide <= 360 && longSide <= 640 &&
            (bitsPerPixelFrame == null || bitsPerPixelFrame < 0.05)
        ) return true
        if (bitsPerPixelFrame == null) return false
        val starvedLimit = when {
            shortSide <= 480 -> 0.012
            shortSide <= 720 -> 0.0085
            shortSide <= 1080 -> 0.0065
            else -> 0.0045
        }
        return bitsPerPixelFrame < starvedLimit
    }
    if (analysis != null && (analysis.screenScore >= 0.6f || analysis.textScore >= 0.55f)) {
        return false
    }
    if (longSide <= 640 && shortSide <= 480) return true
    if (analysis == null || analysis.aesthetic <= 0f) return false
    val weakAesthetic = analysis.aesthetic <= 3.6f
    val veryWeakAesthetic = analysis.aesthetic <= 3.25f
    val blurry = analysis.sharpness < 0.05f
    val veryBlurry = analysis.sharpness < 0.028f
    val poorExposure = analysis.exposure < 0.32f
    val extremeExposure = analysis.exposure < 0.12f
    if (analysis.faceCenterY >= 0f && analysis.sharpness >= 0.06f) return false
    if (veryWeakAesthetic && (blurry || poorExposure)) return true
    if (weakAesthetic && veryBlurry && analysis.exposure < 0.55f) return true
    if (weakAesthetic && extremeExposure && analysis.sharpness < 0.12f) return true
    if (veryBlurry && analysis.aesthetic <= 4.3f && poorExposure) return true
    return false
}
