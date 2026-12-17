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
    val exactHash: String = ""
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

private fun tfliteInterpreter(context: Context, asset: String): Interpreter {
    val model = context.assets.open(asset).use { it.readBytes() }
    val buffer = ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder())
    buffer.put(model)
    buffer.rewind()
    return Interpreter(buffer, Interpreter.Options().setNumThreads(2))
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
    private val interpreter = tfliteInterpreter(context, "mobilenet_v3_embedder.tflite")

    fun embed(source: Bitmap): FloatArray? {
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
            interpreter.run(input, output)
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
        runCatching { interpreter.close() }
    }
}

class NimaAesthetic(context: Context) {
    private val interpreter = tfliteInterpreter(context, "nima_aesthetic.tflite")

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
        runCatching { interpreter.close() }
    }
}

fun reduceEmbedding(embedding: FloatArray): FloatArray {
    val reduced = FloatArray(128)
    for (i in embedding.indices) {
        reduced[i / 8] += embedding[i]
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

fun analyzeBitmap(
    bitmap: Bitmap,
    faces: List<DetectedFace>,
    embedder: PhotoEmbedder?,
    nima: NimaAesthetic?
): Pair<PhotoAnalysis, FloatArray?> {
    val aesthetic = nima?.let { runCatching { it.score(bitmap) }.getOrDefault(0f) } ?: 0f
    val embedding = embedder?.let { runCatching { it.embed(bitmap) }.getOrNull() }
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
    return PhotoAnalysis(
        aesthetic = aesthetic,
        sharpness = sharpness,
        exposure = exposure,
        topCalm = topCalm,
        faceCenterY = faceCenterY,
        perceptualHash = hash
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

fun rankWallpaper(items: List<MediaItem>, insights: MediaInsights): List<MediaItem> {
    return items.filter { !it.video && it.heightPx > it.widthPx && it.widthPx >= 480 }
        .sortedByDescending { item ->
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
            (analysis?.aesthetic ?: 4f) +
                (analysis?.sharpness ?: 0f) * 1.2f +
                (analysis?.exposure ?: 0f) +
                (analysis?.topCalm ?: 0.4f) * 1.6f +
                ratioScore * 1.8f +
                faceScore * 1.4f +
                min(megapixels, 20f) / 20f
        }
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
