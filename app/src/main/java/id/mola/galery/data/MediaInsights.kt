package id.mola.galery.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.util.Base64
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import android.location.Geocoder
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.util.Locale
import android.os.Build
import android.util.Log
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import id.mola.galery.model.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PersonGroup(
    val id: Int,
    val uris: Set<String>,
    val coverUri: String?
)

data class MediaInsights(
    val peopleUris: Set<String> = emptySet(),
    val petUris: Set<String> = emptySet(),
    val locations: Map<String, Pair<Double, Double>> = emptyMap(),
    val scanning: Boolean = false,
    val progress: Float = 0f,
    val personGroups: List<PersonGroup> = emptyList(),
    val analysis: Map<String, PhotoAnalysis> = emptyMap(),
    val photoEmbeddings: Map<String, FloatArray> = emptyMap(),
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val ocrTexts: Map<String, String> = emptyMap(),
    val placeNames: Map<String, String> = emptyMap(),
    val damagedUris: Set<String> = emptySet()
)

object MediaInsightsState {
    private val _state = MutableStateFlow<MediaInsights?>(null)
    val state: StateFlow<MediaInsights?> = _state.asStateFlow()
    fun publish(value: MediaInsights) { _state.value = value }
}

private const val INSIGHTS_PREFS = "mola_insights"
private val PET_KEYWORDS = listOf(
    "cat", "dog", "pet", "pets", "kitten", "puppy",
    "kucing", "anjing", "hewan", "peliharaan"
)

private fun scanKey(item: MediaItem): String =
    item.uriString + "|" + item.timestampSeconds + "|" + item.sizeBytes

private fun modifiedScanKey(item: MediaItem): String =
    item.uriString + "|" + item.modifiedSeconds + "|" + item.sizeBytes

private fun legacyScanKey(item: MediaItem): String =
    item.uriString + "|" + item.timestampSeconds + "|" + item.widthPx + "x" + item.heightPx

fun loadCachedInsights(context: Context, includeSearchIndex: Boolean = true): MediaInsights {
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val locations = prefs.getStringSet("locations", emptySet()).orEmpty().mapNotNull { entry ->
        val parts = entry.split("|")
        if (parts.size != 3) return@mapNotNull null
        val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
        val lng = parts[2].toDoubleOrNull() ?: return@mapNotNull null
        parts[0] to (lat to lng)
    }.toMap()
    val analysis = loadPhotoAnalysis(context)
    val photoEmbeddings = loadPhotoEmbeddings(context)
    val searchIndex = if (includeSearchIndex) loadSearchIndex(context) else emptyMap<String, String>() to emptyMap()
    return MediaInsights(
        peopleUris = prefs.getStringSet("people", emptySet()).orEmpty().toSet(),
        petUris = prefs.getStringSet("pets", emptySet()).orEmpty().toSet(),
        locations = locations,
        personGroups = clusterPeople(loadFaceEmbeddings(context)),
        analysis = analysis,
        photoEmbeddings = photoEmbeddings,
        duplicateGroups = loadDuplicateGroups(context),
        ocrTexts = searchIndex.first,
        placeNames = searchIndex.second,
        damagedUris = prefs.getStringSet("damaged", emptySet()).orEmpty().toSet()
    )
}

fun loadCachedLocation(context: Context, uri: String): Pair<Double, Double>? {
    val entries = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("locations", emptySet()).orEmpty()
    for (entry in entries) {
        val parts = entry.split("|")
        if (parts.size == 3 && parts[0] == uri) {
            val lat = parts[1].toDoubleOrNull() ?: return null
            val lng = parts[2].toDoubleOrNull() ?: return null
            return lat to lng
        }
    }
    return null
}

fun loadDamagedUris(context: Context): Set<String> =
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("damaged", emptySet()).orEmpty().toSet()

private fun ocrTextsFile(context: Context): File = File(context.filesDir, "ocr_texts.txt")
private fun placeNamesFile(context: Context): File = File(context.filesDir, "place_names.txt")

fun loadSearchIndex(context: Context): Pair<Map<String, String>, Map<String, String>> {
    val ocrTexts = mutableMapOf<String, String>()
    runCatching {
        val file = ocrTextsFile(context)
        if (file.exists()) {
            file.forEachLine { line ->
                val parts = line.split("|", limit = 2)
                if (parts.size != 2) return@forEachLine
                val text = runCatching {
                    String(Base64.decode(parts[1], Base64.NO_WRAP), Charsets.UTF_8)
                }.getOrNull()
                if (!text.isNullOrBlank()) ocrTexts[parts[0]] = text
            }
        }
    }
    val placeNames = mutableMapOf<String, String>()
    runCatching {
        val file = placeNamesFile(context)
        if (file.exists()) {
            file.forEachLine { line ->
                val parts = line.split("|", limit = 2)
                if (parts.size == 2 && parts[1].isNotBlank()) placeNames[parts[0]] = parts[1]
            }
        }
    }
    return ocrTexts to placeNames
}

private fun saveSearchIndex(
    context: Context,
    ocrTexts: Map<String, String>,
    placeNames: Map<String, String>
) {
    runCatching {
        ocrTextsFile(context).bufferedWriter().use { writer ->
            for ((uri, text) in ocrTexts) {
                val encoded = Base64.encodeToString(
                    text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP
                )
                writer.write(uri + "|" + encoded)
                writer.newLine()
            }
        }
    }
    runCatching {
        placeNamesFile(context).bufferedWriter().use { writer ->
            for ((uri, name) in placeNames) {
                writer.write(uri + "|" + name.replace("|", " ").replace("\n", " "))
                writer.newLine()
            }
        }
    }
}

fun reverseGeocodePlace(context: Context, lat: Double, lng: Double): String? {
    if (!Geocoder.isPresent()) return ""
    val address = runCatching {
        @Suppress("DEPRECATION")
        Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)?.firstOrNull()
    }.getOrElse { return null } ?: return ""
    return listOfNotNull(
        address.subLocality,
        address.locality,
        address.subAdminArea,
        address.adminArea,
        address.countryName
    ).map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(", ")
}


private fun embeddingsFile(context: Context): File = File(context.filesDir, "face_embeddings.txt")

fun loadFaceEmbeddings(context: Context): Map<String, List<FloatArray>> {
    val file = embeddingsFile(context)
    if (!file.exists()) return emptyMap()
    val result = mutableMapOf<String, MutableList<FloatArray>>()
    runCatching {
        file.forEachLine { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size != 2) return@forEachLine
            val bytes = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull()
                ?: return@forEachLine
            if (bytes.size != 128 * 4) return@forEachLine
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val embedding = FloatArray(128) { buffer.getFloat(it * 4) }
            result.getOrPut(parts[0]) { mutableListOf() } += embedding
        }
    }
    return result
}

private fun saveFaceEmbeddings(context: Context, embeddings: Map<String, List<FloatArray>>) {
    val file = embeddingsFile(context)
    runCatching {
        file.bufferedWriter().use { writer ->
            for ((uri, list) in embeddings) {
                for (embedding in list) {
                    val buffer = ByteBuffer.allocate(128 * 4).order(ByteOrder.LITTLE_ENDIAN)
                    for (value in embedding) buffer.putFloat(value)
                    writer.write(uri + "|" + Base64.encodeToString(buffer.array(), Base64.NO_WRAP))
                    writer.newLine()
                }
            }
        }
    }
}

private fun analysisFile(context: Context): File = File(context.filesDir, "photo_analysis.txt")
private fun photoEmbeddingsFile(context: Context): File = File(context.filesDir, "photo_embeddings.txt")
private fun duplicatesFile(context: Context): File = File(context.filesDir, "duplicate_groups.txt")

fun loadPhotoAnalysis(context: Context): Map<String, PhotoAnalysis> {
    val file = analysisFile(context)
    if (!file.exists()) return emptyMap()
    val result = mutableMapOf<String, PhotoAnalysis>()
    runCatching {
        file.forEachLine { line ->
            val parts = line.split("|")
            if (parts.size != 8) return@forEachLine
            result[parts[0]] = PhotoAnalysis(
                aesthetic = parts[1].toFloatOrNull() ?: 0f,
                sharpness = parts[2].toFloatOrNull() ?: 0f,
                exposure = parts[3].toFloatOrNull() ?: 0f,
                topCalm = parts[4].toFloatOrNull() ?: 0f,
                faceCenterY = parts[5].toFloatOrNull() ?: -1f,
                perceptualHash = parts[6].toLongOrNull() ?: 0L,
                exactHash = parts[7]
            )
        }
    }
    return result
}

private fun savePhotoAnalysis(context: Context, analysis: Map<String, PhotoAnalysis>) {
    runCatching {
        analysisFile(context).bufferedWriter().use { writer ->
            for ((uri, value) in analysis) {
                writer.write(
                    uri + "|" + value.aesthetic + "|" + value.sharpness + "|" + value.exposure +
                        "|" + value.topCalm + "|" + value.faceCenterY + "|" +
                        value.perceptualHash + "|" + value.exactHash
                )
                writer.newLine()
            }
        }
    }
}

fun loadPhotoEmbeddings(context: Context): Map<String, FloatArray> {
    val file = photoEmbeddingsFile(context)
    if (!file.exists()) return emptyMap()
    val result = mutableMapOf<String, FloatArray>()
    runCatching {
        file.forEachLine { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size != 2) return@forEachLine
            val bytes = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull()
                ?: return@forEachLine
            if (bytes.size != 128) return@forEachLine
            val embedding = FloatArray(128) { bytes[it] / 127f }
            var norm = 0f
            for (value in embedding) norm += value * value
            norm = sqrt(norm)
            if (norm > 0f) for (i in embedding.indices) embedding[i] /= norm
            result[parts[0]] = embedding
        }
    }
    return result
}

private fun savePhotoEmbeddings(context: Context, embeddings: Map<String, FloatArray>) {
    runCatching {
        photoEmbeddingsFile(context).bufferedWriter().use { writer ->
            for ((uri, embedding) in embeddings) {
                val bytes = ByteArray(128) { index ->
                    (embedding.getOrElse(index) { 0f } * 127f).toInt().coerceIn(-127, 127).toByte()
                }
                writer.write(uri + "|" + Base64.encodeToString(bytes, Base64.NO_WRAP))
                writer.newLine()
            }
        }
    }
}

fun loadDuplicateGroups(context: Context): List<DuplicateGroup> {
    val file = duplicatesFile(context)
    if (!file.exists()) return emptyList()
    val result = mutableListOf<DuplicateGroup>()
    runCatching {
        file.forEachLine { line ->
            val uris = line.split(",").filter { it.isNotBlank() }
            if (uris.size > 1) result += DuplicateGroup(uris, uris.first())
        }
    }
    return result
}

private fun saveDuplicateGroups(context: Context, groups: List<DuplicateGroup>) {
    runCatching {
        duplicatesFile(context).bufferedWriter().use { writer ->
            for (group in groups) {
                writer.write(group.uris.joinToString(","))
                writer.newLine()
            }
        }
    }
}

fun clusterPeople(embeddings: Map<String, List<FloatArray>>): List<PersonGroup> {
    data class Cluster(
        var centroid: FloatArray,
        val uris: MutableSet<String>,
        val members: MutableList<Pair<String, FloatArray>>
    )
    fun dot(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        for (i in 0 until min(a.size, b.size)) sum += a[i] * b[i]
        return sum
    }
    fun normalized(values: FloatArray): FloatArray {
        var norm = 0f
        for (value in values) norm += value * value
        norm = sqrt(norm)
        if (norm <= 0f) return values
        return FloatArray(values.size) { values[it] / norm }
    }
    fun recompute(cluster: Cluster) {
        val sum = FloatArray(128)
        for ((_, embedding) in cluster.members) {
            for (i in 0 until 128) sum[i] += embedding[i]
        }
        cluster.centroid = normalized(sum)
    }
    val unique = mutableListOf<Pair<String, FloatArray>>()
    for ((uri, list) in embeddings.entries.sortedBy { it.key }) {
        for (embedding in list) {
            if (embedding.size != 128) continue
            val normalizedEmbedding = normalized(embedding.copyOf())
            val duplicate = unique.any { (otherUri, other) ->
                otherUri == uri && dot(normalizedEmbedding, other) > 0.98f
            }
            if (!duplicate) unique += uri to normalizedEmbedding
        }
    }
    val clusters = mutableListOf<Cluster>()
    for ((uri, embedding) in unique) {
        var best: Cluster? = null
        var bestScore = 0.34f
        for (cluster in clusters) {
            val score = dot(embedding, cluster.centroid)
            if (score > bestScore) {
                bestScore = score
                best = cluster
            }
        }
        if (best == null) {
            clusters += Cluster(
                embedding.copyOf(), mutableSetOf(uri), mutableListOf(uri to embedding)
            )
        } else {
            best.uris += uri
            val nearDuplicate = best.members.any { dot(embedding, it.second) > 0.98f }
            if (!nearDuplicate) {
                best.members += uri to embedding
                recompute(best)
            }
        }
    }
    var merged = true
    while (merged && clusters.size > 1) {
        merged = false
        var bestPair: Pair<Int, Int>? = null
        var bestScore = 0.30f
        for (i in clusters.indices) {
            for (j in i + 1 until clusters.size) {
                val score = dot(clusters[i].centroid, clusters[j].centroid)
                if (score > bestScore) {
                    bestScore = score
                    bestPair = i to j
                }
            }
        }
        val pair = bestPair
        if (pair != null) {
            val target = clusters[pair.first]
            val source = clusters[pair.second]
            target.uris += source.uris
            for (member in source.members) {
                if (target.members.none { dot(member.second, it.second) > 0.98f }) {
                    target.members += member
                }
            }
            recompute(target)
            clusters.removeAt(pair.second)
            merged = true
        }
    }
    if (clusters.size > 1) {
        for (cluster in clusters) cluster.uris.clear()
        for ((uri, embedding) in unique) {
            var best: Cluster? = null
            var bestScore = 0.30f
            for (cluster in clusters) {
                val score = dot(embedding, cluster.centroid)
                if (score > bestScore) {
                    bestScore = score
                    best = cluster
                }
            }
            best?.uris?.add(uri)
        }
        clusters.removeAll { it.uris.isEmpty() }
    }
    return clusters
        .sortedByDescending { it.uris.size }
        .mapIndexed { index, cluster ->
            PersonGroup(index, cluster.uris.toSet(), cluster.uris.firstOrNull())
        }
}

fun resetPeoplePetsData(context: Context) {
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE).edit()
        .remove("people").remove("pets").remove("face_scanned")
        .remove("completed_signature").remove("completed_until").commit()
    runCatching { embeddingsFile(context).delete() }
    val cached = loadCachedInsights(context)
    MediaInsightsState.publish(cached)
}

private fun saveInsights(
    context: Context,
    people: Set<String>,
    pets: Set<String>,
    locations: Map<String, Pair<Double, Double>>,
    faceScanned: Set<String>,
    locationScanned: Set<String>,
    ocrScanned: Set<String> = emptySet(),
    placeScanned: Set<String> = emptySet(),
    damaged: Set<String> = emptySet(),
    damagedScanned: Set<String> = emptySet(),
    analysisFailed: Map<String, Pair<Int, Long>> = emptyMap(),
    placeFailed: Map<String, Pair<Int, Long>> = emptyMap()
) {
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE).edit()
        .putStringSet("people", people)
        .putStringSet("pets", pets)
        .putStringSet("locations", locations.map { (uri, point) ->
            uri + "|" + point.first + "|" + point.second
        }.toSet())
        .putStringSet("face_scanned", faceScanned)
        .putStringSet("location_scanned", locationScanned)
        .putStringSet("ocr_scanned", ocrScanned)
        .putStringSet("place_scanned", placeScanned)
        .putStringSet("damaged", damaged)
        .putStringSet("damaged_scanned", damagedScanned)
        .putStringSet("analysis_failed", encodeFailedMarkers(analysisFailed))
        .putStringSet("place_failed", encodeFailedMarkers(placeFailed))
        .commit()
}

private fun encodeFailedMarkers(failed: Map<String, Pair<Int, Long>>): Set<String> =
    failed.map { (key, value) -> value.first.toString() + "\t" + value.second + "\t" + key }.toSet()

private fun decodeFailedMarkers(stored: Set<String>): MutableMap<String, Pair<Int, Long>> {
    val result = mutableMapOf<String, Pair<Int, Long>>()
    for (entry in stored) {
        val parts = entry.split("\t", limit = 3)
        if (parts.size != 3) continue
        val count = parts[0].toIntOrNull() ?: continue
        val retryAt = parts[1].toLongOrNull() ?: continue
        result[parts[2]] = count to retryAt
    }
    return result
}

private fun looksLikePet(item: MediaItem): Boolean {
    val name = displayMolaName(item.name)
    return PET_KEYWORDS.any { keyword ->
        name.contains(keyword, ignoreCase = true) || item.album.contains(keyword, ignoreCase = true)
    }
}

private fun decodeSmallBitmap(context: Context, item: MediaItem): Bitmap? {
    var sourceWidth = item.widthPx
    var sourceHeight = item.heightPx
    if (sourceWidth <= 0 || sourceHeight <= 0) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
        }
        sourceWidth = bounds.outWidth
        sourceHeight = bounds.outHeight
    }
    if (sourceWidth <= 0 || sourceHeight <= 0) return null
    var sample = 1
    while (max(sourceWidth, sourceHeight) / (sample * 2) >= 1280) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    var decoded = runCatching {
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
    }.getOrNull() ?: return null
    val rotation = runCatching {
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)
    if (rotation != 0) {
        val rotated = Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height,
            Matrix().apply { postRotate(rotation.toFloat()) }, true
        )
        if (rotated != decoded) {
            decoded.recycle()
            decoded = rotated
        }
    }
    val longSide = max(decoded.width, decoded.height)
    if (longSide < 40) {
        decoded.recycle()
        return null
    }
    if (longSide <= 1280) return decoded
    val scale = 1280f / longSide
    val targetWidth = max(1, (decoded.width * scale).toInt())
    val targetHeight = max(1, (decoded.height * scale).toInt())
    val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
    if (decoded != scaled && !decoded.isRecycled) decoded.recycle()
    return scaled
}

private val PET_LABELS = setOf("cat", "dog", "kitten", "puppy")

private data class VisionResult(
    val hasFace: Boolean,
    val isPet: Boolean,
    val embeddings: List<FloatArray>,
    val analysis: PhotoAnalysis? = null,
    val photoEmbedding: FloatArray? = null,
    val ocrText: String? = null,
    val decodeFailed: Boolean = false
)

private suspend fun detectVision(
    context: Context,
    item: MediaItem,
    faceDetector: com.google.mlkit.vision.face.FaceDetector,
    labeler: com.google.mlkit.vision.label.ImageLabeler,
    yuNet: YuNetFaceDetector?,
    sFace: SFaceEmbedder?,
    petDetector: EfficientDetPets?,
    embedder: PhotoEmbedder? = null,
    nima: NimaAesthetic? = null,
    wantAnalysis: Boolean = false,
    textRecognizer: com.google.mlkit.vision.text.TextRecognizer? = null,
    wantOcr: Boolean = false
): VisionResult {
    val bitmap = decodeSmallBitmap(context, item)
        ?: return VisionResult(false, looksLikePet(item), emptyList(), decodeFailed = true)
    try {
        val faces = mutableListOf<DetectedFace>()
        if (yuNet != null) {
            faces += runCatching { yuNet.detect(bitmap) }.getOrDefault(emptyList())
        }
        val image = InputImage.fromBitmap(bitmap, 0)
        val mlFaces = runCatching { faceDetector.process(image).awaitTask() }
            .getOrDefault(emptyList())
        for (face in mlFaces) {
            val box = face.boundingBox ?: continue
            val rect = RectF(box)
            if (faces.none { existing ->
                    val overlap = RectF()
                    overlap.setIntersect(existing.box, rect) &&
                        overlap.width() * overlap.height() >
                        0.3f * min(existing.box.width() * existing.box.height(), rect.width() * rect.height())
                }
            ) {
                faces += DetectedFace(rect, 0.8f)
            }
        }
        if (faces.isEmpty()) {
            val halfW = bitmap.width / 2
            val halfH = bitmap.height / 2
            if (halfW >= 160 && halfH >= 160) {
                for (tileY in 0..1) {
                    for (tileX in 0..1) {
                        val left = tileX * halfW
                        val top = tileY * halfH
                        val tileWidth = min(bitmap.width - left, halfW + halfW / 2)
                        val tileHeight = min(bitmap.height - top, halfH + halfH / 2)
                        val tile = Bitmap.createBitmap(bitmap, left, top, tileWidth, tileHeight)
                        try {
                            val upscaled = Bitmap.createScaledBitmap(
                                tile, tileWidth * 2, tileHeight * 2, true
                            )
                            try {
                                val tileFaces = runCatching {
                                    faceDetector.process(InputImage.fromBitmap(upscaled, 0)).awaitTask()
                                }.getOrDefault(emptyList())
                                for (face in tileFaces) {
                                    val box = face.boundingBox ?: continue
                                    faces += DetectedFace(
                                        RectF(
                                            left + box.left / 2f, top + box.top / 2f,
                                            left + box.right / 2f, top + box.bottom / 2f
                                        ), 0.75f
                                    )
                                }
                                if (yuNet != null && faces.isEmpty()) {
                                    val yuFaces = runCatching { yuNet.detect(upscaled) }
                                        .getOrDefault(emptyList())
                                    for (face in yuFaces) {
                                        val landmarks = face.landmarks?.copyOf()
                                        if (landmarks != null) {
                                            for (k in 0 until 5) {
                                                landmarks[k * 2] = left + landmarks[k * 2] / 2f
                                                landmarks[k * 2 + 1] = top + landmarks[k * 2 + 1] / 2f
                                            }
                                        }
                                        faces += DetectedFace(
                                            RectF(
                                                left + face.box.left / 2f, top + face.box.top / 2f,
                                                left + face.box.right / 2f, top + face.box.bottom / 2f
                                            ), face.score, landmarks
                                        )
                                    }
                                }
                            } finally {
                                upscaled.recycle()
                            }
                        } finally {
                            tile.recycle()
                        }
                        if (faces.isNotEmpty()) break
                    }
                    if (faces.isNotEmpty()) break
                }
            }
        }
        val embeddings = mutableListOf<FloatArray>()
        if (sFace != null) {
            for (face in faces.filter { it.landmarks != null }.take(8)) {
                if (face.box.width() < 36f || face.box.height() < 36f) continue
                val embedding = runCatching { sFace.embed(bitmap, face) }.getOrNull()
                if (embedding != null) embeddings += embedding
            }
        }
        var isPet = looksLikePet(item)
        if (!isPet && petDetector != null) {
            val pets = runCatching { petDetector.detect(bitmap) }.getOrDefault(emptyList())
            for (pet in pets) {
                if (pet.score >= 0.55f) {
                    isPet = true
                    break
                }
                val left = max(0, pet.box.left.toInt())
                val top = max(0, pet.box.top.toInt())
                val right = min(bitmap.width, pet.box.right.toInt())
                val bottom = min(bitmap.height, pet.box.bottom.toInt())
                if (right - left < 32 || bottom - top < 32) continue
                val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                try {
                    val cropLabels = runCatching {
                        labeler.process(InputImage.fromBitmap(crop, 0)).awaitTask()
                    }.getOrDefault(emptyList())
                    if (cropLabels.any { label ->
                            label.confidence >= 0.5f && label.text.lowercase() in PET_LABELS
                        }
                    ) {
                        isPet = true
                        break
                    }
                } finally {
                    crop.recycle()
                }
            }
        }
        if (!isPet) {
            val labels = runCatching { labeler.process(image).awaitTask() }
                .getOrDefault(emptyList())
            isPet = labels.any { label ->
                label.confidence >= 0.6f && label.text.lowercase() in PET_LABELS
            }
        }
        var analysis: PhotoAnalysis? = null
        var photoEmbedding: FloatArray? = null
        if (wantAnalysis) {
            val analyzed = analyzeBitmap(bitmap, faces, embedder, nima)
            analysis = analyzed.first.copy(exactHash = exactFileHash(context, item))
            photoEmbedding = analyzed.second?.let { reduceEmbedding(it) }
        }
        val ocrText = if (wantOcr && textRecognizer != null) {
            runCatching { recognizeBitmapText(textRecognizer, bitmap) }.getOrDefault("")
        } else {
            null
        }
        return VisionResult(
            faces.isNotEmpty(), isPet, embeddings, analysis, photoEmbedding, ocrText
        )
    } finally {
        bitmap.recycle()
    }
}

private fun analyzeOnly(
    context: Context,
    item: MediaItem,
    embedder: PhotoEmbedder?,
    nima: NimaAesthetic?
): Pair<PhotoAnalysis?, FloatArray?> {
    val bitmap = decodeSmallBitmap(context, item) ?: return null to null
    try {
        val analyzed = analyzeBitmap(bitmap, emptyList(), embedder, nima)
        val merged = analyzed.first.copy(
            faceCenterY = -1f,
            exactHash = exactFileHash(context, item)
        )
        return merged to analyzed.second?.let { reduceEmbedding(it) }
    } finally {
        bitmap.recycle()
    }
}

private suspend fun ocrOnly(
    context: Context,
    item: MediaItem,
    recognizer: com.google.mlkit.vision.text.TextRecognizer
): String {
    val bitmap = decodeSmallBitmap(context, item) ?: return ""
    try {
        return runCatching { recognizeBitmapText(recognizer, bitmap) }.getOrDefault("")
    } finally {
        bitmap.recycle()
    }
}

private fun readAt(channel: FileChannel, position: Long, count: Int): ByteArray? {
    if (position < 0L || count <= 0) return null
    val buffer = ByteBuffer.allocate(count)
    var offset = position
    while (buffer.hasRemaining()) {
        val read = channel.read(buffer, offset)
        if (read < 0) break
        offset += read
    }
    if (buffer.position() == 0) return null
    return buffer.array().copyOf(buffer.position())
}

private fun u32Be(bytes: ByteArray, offset: Int): Long =
    ((bytes[offset].toLong() and 0xFF) shl 24) or
        ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
        ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
        (bytes[offset + 3].toLong() and 0xFF)

private fun u32Le(bytes: ByteArray, offset: Int): Long =
    (bytes[offset].toLong() and 0xFF) or
        ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
        ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
        ((bytes[offset + 3].toLong() and 0xFF) shl 24)

private fun ascii(bytes: ByteArray, offset: Int, count: Int): String =
    String(bytes, offset, count, Charsets.US_ASCII)

private fun jpegStructureOk(channel: FileChannel, length: Long, stream: FileInputStream): Boolean {
    if (length >= 131072L) {
        val tailSize = 65536
        val tail = readAt(channel, length - tailSize, tailSize) ?: return false
        for (i in 0 until tail.size - 1) {
            if (tail[i] == 0xFF.toByte() && tail[i + 1] == 0xD9.toByte()) return true
        }
    }
    channel.position(0L)
    val input = BufferedInputStream(stream, 65536)
    fun readU16(): Int {
        val high = input.read()
        val low = input.read()
        if (high < 0 || low < 0) return -1
        return (high shl 8) or low
    }
    fun skipFully(count: Long): Boolean {
        var remaining = count
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) return false
                remaining--
            }
        }
        return true
    }
    if (input.read() != 0xFF || input.read() != 0xD8) return false
    var pendingMarker = -1
    while (true) {
        val marker: Int
        if (pendingMarker >= 0) {
            marker = pendingMarker
            pendingMarker = -1
        } else {
            var byte = input.read()
            if (byte != 0xFF) return false
            do {
                byte = input.read()
                if (byte < 0) return false
            } while (byte == 0xFF)
            marker = byte
        }
        when {
            marker == 0xD9 -> return true
            marker == 0x01 || marker in 0xD0..0xD8 -> continue
            marker == 0x00 -> return false
            else -> {
                val segmentLength = readU16()
                if (segmentLength < 2) return false
                if (!skipFully((segmentLength - 2).toLong())) return false
                if (marker == 0xDA) {
                    var foundMarker = -1
                    while (foundMarker < 0) {
                        val byte = input.read()
                        if (byte < 0) return false
                        if (byte != 0xFF) continue
                        var next = input.read()
                        if (next < 0) return false
                        while (next == 0xFF) {
                            next = input.read()
                            if (next < 0) return false
                        }
                        if (next == 0x00 || next in 0xD0..0xD7) continue
                        foundMarker = next
                    }
                    if (foundMarker == 0xD9) return true
                    pendingMarker = foundMarker
                }
            }
        }
    }
}

private fun pngStructureOk(channel: FileChannel, length: Long): Boolean {
    var position = 8L
    var sawData = false
    while (position + 8L <= length) {
        val header = readAt(channel, position, 8) ?: return false
        if (header.size < 8) return false
        val chunkLength = u32Be(header, 0)
        val type = ascii(header, 4, 4)
        if (position == 8L && type != "IHDR") return false
        if (position + 12L + chunkLength > length) return false
        if (type == "IDAT") sawData = true
        if (type == "IEND") return sawData && chunkLength == 0L
        position += 12L + chunkLength
    }
    return false
}

private fun webpStructureOk(channel: FileChannel, length: Long, header: ByteArray): Boolean {
    val riffEnd = u32Le(header, 4) + 8L
    if (riffEnd > length || riffEnd < 20L) return false
    var position = 12L
    var sawImage = false
    while (position + 8L <= riffEnd) {
        val chunkHeader = readAt(channel, position, 8) ?: return false
        if (chunkHeader.size < 8) return false
        val chunkLength = u32Le(chunkHeader, 4)
        val type = ascii(chunkHeader, 0, 4)
        if (position + 8L + chunkLength > riffEnd) return false
        if (type == "VP8 " || type == "VP8L" || type == "VP8X" || type == "ANMF") {
            sawImage = true
        }
        position += 8L + chunkLength + (chunkLength % 2L)
    }
    return sawImage
}

private fun bmpStructureOk(channel: FileChannel, length: Long, header: ByteArray): Boolean {
    if (header.size < 18) return false
    val declaredSize = u32Le(header, 2)
    if (declaredSize > 0L && declaredSize > length) return false
    val dataOffset = u32Le(header, 10)
    if (dataOffset >= length) return false
    val dibSize = u32Le(header, 14)
    if (dibSize >= 40L && header.size >= 38) {
        val imageSize = u32Le(header, 34)
        if (imageSize > 0L && dataOffset + imageSize > length) return false
    }
    return true
}

private fun isobmffStructureOk(channel: FileChannel, length: Long): Boolean {
    var position = 0L
    var sawData = false
    while (position + 8L <= length) {
        val header = readAt(channel, position, 8) ?: return false
        if (header.size < 8) return false
        val size32 = u32Be(header, 0)
        val type = ascii(header, 4, 4)
        var headerSize = 8L
        var boxSize = size32
        if (size32 == 1L) {
            val large = readAt(channel, position + 8L, 8) ?: return false
            if (large.size < 8) return false
            boxSize = (u32Be(large, 0) shl 32) or u32Be(large, 4)
            headerSize = 16L
        } else if (size32 == 0L) {
            boxSize = length - position
        }
        if (boxSize < headerSize || position + boxSize > length) return false
        if (type == "mdat" || type == "meta" || type == "moov") sawData = true
        position += boxSize
    }
    return sawData && position >= length - 7L
}

private fun mediaStructure(context: Context, item: MediaItem): Pair<String, Boolean?> {
    val descriptor = runCatching {
        context.contentResolver.openFileDescriptor(item.uri, "r")
    }.getOrNull() ?: return "unknown" to null
    try {
        val stream = FileInputStream(descriptor.fileDescriptor)
        val channel = stream.channel
        val length = channel.size()
        if (length <= 0L) return "unknown" to false
        val header = readAt(channel, 0L, min(64L, length).toInt())
            ?: return "unknown" to null
        return when {
            header.size >= 2 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() ->
                "jpeg" to jpegStructureOk(channel, length, stream)
            header.size >= 8 && header[0] == 0x89.toByte() &&
                ascii(header, 1, 3) == "PNG" ->
                "png" to pngStructureOk(channel, length)
            header.size >= 12 && ascii(header, 0, 4) == "RIFF" &&
                ascii(header, 8, 4) == "WEBP" ->
                "webp" to webpStructureOk(channel, length, header)
            header.size >= 6 && ascii(header, 0, 4) == "GIF8" -> {
                val tail = readAt(channel, max(0L, length - 8L), min(8L, length).toInt())
                "gif" to (tail?.any { it == 0x3B.toByte() } == true)
            }
            header.size >= 2 && ascii(header, 0, 2) == "BM" ->
                "bmp" to bmpStructureOk(channel, length, header)
            header.size >= 8 && (ascii(header, 4, 4) == "ftyp" ||
                ascii(header, 4, 4) == "styp") ->
                "isobmff" to isobmffStructureOk(channel, length)
            else -> "unknown" to null
        }
    } catch (error: Exception) {
        return "unknown" to null
    } finally {
        runCatching { descriptor.close() }
    }
}

private fun photoDecodeOk(context: Context, item: MediaItem, format: String): Boolean {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
    }
    val width = if (bounds.outWidth > 0) bounds.outWidth else item.widthPx
    val height = if (bounds.outHeight > 0) bounds.outHeight else item.heightPx
    if (width <= 0 || height <= 0) return false
    val decoder = runCatching {
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(stream, false)
        }
    }.getOrNull()
    if (decoder == null) {
        val bitmap = decodeSmallBitmap(context, item) ?: return false
        bitmap.recycle()
        return true
    }
    try {
        val stripHeight = max(16, min(height, max(height / 8, 64)))
        var sample = 1
        while (max(width, stripHeight) / (sample * 2) >= 512) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val tops = listOf(0, (height - stripHeight) / 2, height - stripHeight).distinct()
        for (top in tops) {
            val bitmap = runCatching {
                decoder.decodeRegion(Rect(0, top, width, top + stripHeight), options)
            }.getOrNull()
            val stripOk = bitmap != null && bitmap.width > 0 && bitmap.height > 0
            bitmap?.recycle()
            if (!stripOk) {
                val fallback = decodeSmallBitmap(context, item) ?: return false
                fallback.recycle()
                return true
            }
        }
        return true
    } finally {
        runCatching { decoder.recycle() }
    }
}

private fun isDamagedVideo(context: Context, item: MediaItem): Boolean {
    val retriever = MediaMetadataRetriever()
    var durationMs = item.durationMs
    val frameResults = mutableListOf<Boolean>()
    try {
        retriever.setDataSource(context, item.uri)
        val metadataDuration = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: 0L
        if (metadataDuration > 0L) durationMs = metadataDuration
        val width = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
        )?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
        )?.toIntOrNull() ?: 0
        if (durationMs <= 0L || width <= 0 || height <= 0) return true
        val durationUs = durationMs * 1000L
        val frameTimes = when {
            durationUs < 1000000L -> listOf(0L)
            durationUs < 3000000L -> listOf(0L, durationUs * 95L / 100L)
            else -> listOf(0L, durationUs / 2L, durationUs * 95L / 100L)
        }
        for ((index, timeUs) in frameTimes.withIndex()) {
            val option = if (index == frameTimes.lastIndex && frameTimes.size > 1) {
                MediaMetadataRetriever.OPTION_CLOSEST
            } else {
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            }
            val frame = runCatching {
                retriever.getScaledFrameAtTime(timeUs, option, 160, 160)
            }.getOrNull()
            frameResults += frame != null && frame.width > 0 && frame.height > 0
            frame?.recycle()
        }
    } catch (error: Exception) {
        return true
    } finally {
        runCatching { retriever.release() }
    }
    if (frameResults.any { it } && frameResults.any { !it }) return true

    val extractor = MediaExtractor()
    var setupFailed = false
    var sampleFailed = false
    try {
        extractor.setDataSource(context, item.uri, null)
        var track = -1
        var trackDurationUs = 0L
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) {
                track = index
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    trackDurationUs = format.getLong(MediaFormat.KEY_DURATION)
                }
                break
            }
        }
        if (track < 0) {
            setupFailed = true
        } else {
            extractor.selectTrack(track)
            val durationUs = if (trackDurationUs > 0L) {
                trackDurationUs
            } else {
                durationMs * 1000L
            }
            val sampleTimes = when {
                durationUs < 1000000L -> listOf(0L)
                durationUs < 3000000L -> listOf(0L, durationUs * 95L / 100L)
                else -> listOf(0L, durationUs / 2L, durationUs * 95L / 100L)
            }
            val buffer = ByteBuffer.allocate(1024 * 1024)
            for (timeUs in sampleTimes) {
                extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                if (extractor.sampleTrackIndex != track) {
                    sampleFailed = true
                    break
                }
                val sampleSize = extractor.sampleSize
                if (sampleSize <= 0L) {
                    sampleFailed = true
                    break
                }
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                val expected = min(sampleSize, buffer.capacity().toLong())
                if (read.toLong() < expected) {
                    sampleFailed = true
                    break
                }
            }
        }
    } catch (error: Exception) {
        if (frameResults.isNotEmpty() && frameResults.all { it }) {
            setupFailed = true
        } else {
            sampleFailed = true
        }
    } finally {
        runCatching { extractor.release() }
    }
    val framesAllOk = frameResults.isNotEmpty() && frameResults.all { it }
    val framesAllFailed = frameResults.isNotEmpty() && frameResults.none { it }
    if (sampleFailed && !framesAllOk) return true
    if (setupFailed && framesAllFailed) return true
    return false
}

private fun isDamagedMedia(context: Context, item: MediaItem): Boolean {
    if (item.sizeBytes <= 0L) return true
    val structure = mediaStructure(context, item)
    if (item.video) {
        if (structure.first == "isobmff" && structure.second == false) return true
        return isDamagedVideo(context, item)
    }
    if (photoDecodeOk(context, item, structure.first)) return false
    return structure.second != null
}

fun readMediaLocation(context: Context, item: MediaItem): Pair<Double, Double>? {
    if (item.lat != 0.0 || item.lng != 0.0) return item.lat to item.lng
    val uri = if (Build.VERSION.SDK_INT >= 29 &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    ) {
        runCatching { MediaStore.setRequireOriginal(item.uri) }.getOrDefault(item.uri)
    } else {
        item.uri
    }
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            val latLong = FloatArray(2)
            if (exif.getLatLong(latLong) && (latLong[0] != 0f || latLong[1] != 0f)) {
                latLong[0].toDouble() to latLong[1].toDouble()
            } else {
                null
            }
        }
    }.getOrNull()
}

private val scanMutex = Mutex()

suspend fun scanMediaInsights(
    context: Context,
    items: List<MediaItem>,
    shouldPause: () -> Boolean = { false },
    onProgress: (MediaInsights) -> Unit
): MediaInsights = scanMutex.withLock {
    scanMediaInsightsLocked(context, items, shouldPause, onProgress)
}

private suspend fun scanMediaInsightsLocked(
    context: Context,
    items: List<MediaItem>,
    shouldPause: () -> Boolean = { false },
    onProgress: (MediaInsights) -> Unit
): MediaInsights {
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val people = prefs.getStringSet("people", emptySet()).orEmpty().toMutableSet()
    val pets = prefs.getStringSet("pets", emptySet()).orEmpty().toMutableSet()
    val faceScanned = prefs.getStringSet("face_scanned", emptySet()).orEmpty().toMutableSet()
    val locationScanned = prefs.getStringSet("location_scanned", emptySet()).orEmpty().toMutableSet()
    val locations = prefs.getStringSet("locations", emptySet()).orEmpty().mapNotNull { entry ->
        val parts = entry.split("|")
        if (parts.size != 3) return@mapNotNull null
        val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
        val lng = parts[2].toDoubleOrNull() ?: return@mapNotNull null
        parts[0] to (lat to lng)
    }.toMap().toMutableMap()
    val photos = items.filter { !it.video }.take(1500)
    val videos = items.filter { it.video }.take(1500)
    val analysisFailed = decodeFailedMarkers(
        prefs.getStringSet("analysis_failed", emptySet()).orEmpty()
    )
    val placeFailed = decodeFailedMarkers(
        prefs.getStringSet("place_failed", emptySet()).orEmpty()
    )
    val photoKeys = photos.map { scanKey(it) }.toSet()
    analysisFailed.keys.retainAll(photoKeys)
    placeFailed.keys.retainAll(photoKeys)
    val featureModelReady = FeatureModel.isDownloaded(context)
    val locationGranted = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    var signatureHash = 1125899906842597L
    for (item in photos) signatureHash = signatureHash * 31 + scanKey(item).hashCode()
    for (item in videos) signatureHash = signatureHash * 31 + scanKey(item).hashCode()
    val librarySignature = signatureHash.toString() + "|" + photos.size + "|" + videos.size +
        "|" + featureModelReady + "|" + locationGranted
    val nowMs = System.currentTimeMillis()
    if (prefs.getString("completed_signature", null) == librarySignature &&
        nowMs < prefs.getLong("completed_until", 0L)
    ) {
        Log.d("MolaInsights", "scan skipped, library signature already indexed")
        val cachedResult = loadCachedInsights(context)
        if (MediaInsightsState.state.value?.scanning == true) {
            MediaInsightsState.publish(cachedResult)
            onProgress(cachedResult)
        }
        return cachedResult
    }
    fun storeCompletedGate() {
        val nextRetry = (analysisFailed.values + placeFailed.values)
            .minOfOrNull { it.second } ?: Long.MAX_VALUE
        prefs.edit()
            .putString("completed_signature", librarySignature)
            .putLong("completed_until", nextRetry)
            .apply()
    }
    val photoAnalysis = loadPhotoAnalysis(context).toMutableMap()
    val photoEmbeddings = loadPhotoEmbeddings(context).toMutableMap()
    var duplicateGroups = loadDuplicateGroups(context)
    val searchIndex = loadSearchIndex(context)
    val ocrTexts = searchIndex.first.toMutableMap()
    val placeNames = searchIndex.second.toMutableMap()
    val ocrScanned = prefs.getStringSet("ocr_scanned", emptySet()).orEmpty().toMutableSet()
    val placeScanned = prefs.getStringSet("place_scanned", emptySet()).orEmpty().toMutableSet()
    val damaged = prefs.getStringSet("damaged", emptySet()).orEmpty().toMutableSet()
    val damagedScanned = prefs.getStringSet("damaged_scanned", emptySet()).orEmpty().toMutableSet()

    var dirty = false
    val scannedWithPermission = prefs.getBoolean("location_scanned_with_permission", false)
    if (locationGranted && !scannedWithPermission) {
        if (locations.isEmpty() && locationScanned.isNotEmpty()) {
            locationScanned.clear()
            dirty = true
        }
        prefs.edit().putBoolean("location_scanned_with_permission", true).apply()
    } else if (!locationGranted && scannedWithPermission) {
        prefs.edit().putBoolean("location_scanned_with_permission", false).apply()
    }

    data class Pending(
        val item: MediaItem, val key: String, val face: Boolean,
        val location: Boolean, val analysis: Boolean,
        val ocr: Boolean, val place: Boolean, val damaged: Boolean
    )
    val pending = mutableListOf<Pending>()
    for (item in photos) {
        val key = scanKey(item)
        val faceCached = if (featureModelReady) {
            ("v4:" + key) in faceScanned || ("v3:" + key) in faceScanned
        } else {
            ("v3nomodel:" + key) in faceScanned || ("v3:" + key) in faceScanned
        }
        val locationCached = key in locationScanned || modifiedScanKey(item) in locationScanned ||
            legacyScanKey(item) in locationScanned
        if (faceCached && featureModelReady && ("v4:" + key) !in faceScanned &&
            ("v3nomodel:" + key) in faceScanned
        ) { faceScanned.remove("v3nomodel:" + key); dirty = true }
        if (locationCached && key !in locationScanned) { locationScanned.add(key); dirty = true }
        val petMismatch = looksLikePet(item) && item.uriString !in pets
        val analysisRetryAt = analysisFailed[key]?.second ?: 0L
        val analysisCached = (item.uriString in photoAnalysis &&
            !(featureModelReady && ("analysis-nomodel:" + key) in faceScanned)) ||
            analysisRetryAt > nowMs
        val ocrCached = key in ocrScanned
        val hasPoint = item.uriString in locations || item.lat != 0.0 || item.lng != 0.0
        val placeRetryAt = placeFailed[key]?.second ?: 0L
        val placeCached = !hasPoint || item.uriString in placeNames || key in placeScanned ||
            placeRetryAt > nowMs
        val damagedCached = ("v3:" + key) in damagedScanned
        if (!faceCached || !locationCached || petMismatch || !analysisCached ||
            !ocrCached || !placeCached || !damagedCached
        ) {
            pending += Pending(
                item, key, face = !faceCached, location = !locationCached,
                analysis = !analysisCached, ocr = !ocrCached, place = !placeCached,
                damaged = !damagedCached
            )
        }
    }
    for (item in videos) {
        val key = scanKey(item)
        if (("v3:" + key) !in damagedScanned) {
            pending += Pending(
                item, key, face = false, location = false,
                analysis = false, ocr = false, place = false, damaged = true
            )
        }
    }
    Log.d(
        "MolaInsights",
        "scan delta=" + pending.size +
            " face=" + pending.count { it.face } +
            " location=" + pending.count { it.location } +
            " analysis=" + pending.count { it.analysis } +
            " ocr=" + pending.count { it.ocr } +
            " place=" + pending.count { it.place } +
            " damaged=" + pending.count { it.damaged } +
            " cached=" + (photos.size - pending.size) + " total=" + photos.size
    )
    if (pending.isEmpty()) {
        if (dirty) saveInsights(
            context, people, pets, locations, faceScanned, locationScanned,
            ocrScanned, placeScanned, damaged, damagedScanned, analysisFailed, placeFailed
        )
        val cachedResult = MediaInsights(
            people.toSet(), pets.toSet(), locations.toMap(), scanning = false,
            personGroups = clusterPeople(loadFaceEmbeddings(context)),
            analysis = photoAnalysis.toMap(),
            photoEmbeddings = photoEmbeddings.toMap(),
            duplicateGroups = duplicateGroups,
            ocrTexts = ocrTexts.toMap(),
            placeNames = placeNames.toMap(),
            damagedUris = damaged.toSet()
        )
        if (MediaInsightsState.state.value?.scanning == true) {
            MediaInsightsState.publish(cachedResult)
            onProgress(cachedResult)
        }
        storeCompletedGate()
        return cachedResult
    }

    val embeddings = loadFaceEmbeddings(context)
        .mapValues { it.value.toMutableList() }.toMutableMap()
    var lastPercent = -1
    fun publish(scanning: Boolean, progress: Float = 0f) {
        val value = MediaInsights(
            peopleUris = people.toSet(),
            petUris = pets.toSet(),
            locations = locations.toMap(),
            scanning = scanning,
            progress = progress,
            personGroups = clusterPeople(embeddings),
            analysis = photoAnalysis.toMap(),
            photoEmbeddings = photoEmbeddings.toMap(),
            duplicateGroups = duplicateGroups,
            ocrTexts = ocrTexts.toMap(),
            placeNames = placeNames.toMap(),
            damagedUris = damaged.toSet()
        )
        Log.d("MolaInsights", "publish scanning=" + scanning + " progress=" + (progress * 100).toInt() + "%")
        MediaInsightsState.publish(value)
        onProgress(value)
    }

    publish(true, 0f)
    val needsVision = pending.any { it.face }
    val faceDetector = if (needsVision) FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(0.04f)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .build()
    ) else null
    val yuNet = if (needsVision) runCatching { YuNetFaceDetector(context) }.getOrNull() else null
    val sFace = if (needsVision) runCatching { SFaceEmbedder(context) }.getOrNull() else null
    val petDetector = if (needsVision) runCatching { EfficientDetPets(context) }.getOrNull() else null
    val needsAnalysis = pending.any { it.analysis }
    val photoEmbedder = if (needsAnalysis) runCatching { PhotoEmbedder(context) }.getOrNull() else null
    val nima = if (needsAnalysis) runCatching { NimaAesthetic(context) }.getOrNull() else null
    val labeler = if (needsVision) ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.5f).build()
    ) else null
    val needsOcr = pending.any { it.ocr }
    val textRecognizer = if (needsOcr) runCatching {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }.getOrNull() else null
    val geocodeCache = mutableMapOf<String, String>()
    for ((uri, name) in placeNames) {
        val point = locations[uri] ?: continue
        val coordKey = String.format(Locale.US, "%.3f,%.3f", point.first, point.second)
        geocodeCache.putIfAbsent(coordKey, name)
    }
    var geocodeFailures = 0
    var changedSincePublish = 0
    try {
    for ((index, work) in pending.withIndex()) {
        currentCoroutineContext().ensureActive()
        while (shouldPause()) {
            kotlinx.coroutines.delay(150)
            currentCoroutineContext().ensureActive()
        }
        val item = work.item
        val uri = item.uriString
        var visionOcr: String? = null
        var visionDecodeFailed: Boolean? = null
        if (work.face && faceDetector != null && labeler != null) {
            val vision = detectVision(
                context, item, faceDetector, labeler, yuNet, sFace, petDetector,
                photoEmbedder, nima, wantAnalysis = work.analysis,
                textRecognizer = textRecognizer, wantOcr = work.ocr
            )
            visionOcr = vision.ocrText
            visionDecodeFailed = vision.decodeFailed
            if (vision.decodeFailed) {
                if (vision.isPet) pets.add(uri)
            } else {
                if (vision.hasFace) people.add(uri) else people.remove(uri)
                if (vision.isPet) pets.add(uri) else pets.remove(uri)
                if (vision.embeddings.isNotEmpty()) {
                    embeddings[uri] = vision.embeddings.toMutableList()
                } else {
                    embeddings.remove(uri)
                }
            }
            faceScanned.add((if (featureModelReady) "v4:" else "v3nomodel:") + work.key)
            if (vision.analysis != null) {
                photoAnalysis[uri] = vision.analysis
                analysisFailed.remove(work.key)
                if (featureModelReady) {
                    faceScanned.remove("analysis-nomodel:" + work.key)
                } else {
                    faceScanned.add("analysis-nomodel:" + work.key)
                }
            } else if (work.analysis) {
                val count = (analysisFailed[work.key]?.first ?: 0) + 1
                analysisFailed[work.key] =
                    count to (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
            }
            if (vision.photoEmbedding != null) photoEmbeddings[uri] = vision.photoEmbedding
        } else if (!item.video && looksLikePet(item)) {
            pets.add(uri)
        }
        if (work.analysis && !work.face) {
            val analyzed = analyzeOnly(context, item, photoEmbedder, nima)
            if (analyzed.first != null) {
                val previousFaceY = photoAnalysis[uri]?.faceCenterY ?: -1f
                photoAnalysis[uri] = analyzed.first!!.copy(faceCenterY = previousFaceY)
                analysisFailed.remove(work.key)
                if (featureModelReady) {
                    faceScanned.remove("analysis-nomodel:" + work.key)
                } else {
                    faceScanned.add("analysis-nomodel:" + work.key)
                }
            } else {
                val count = (analysisFailed[work.key]?.first ?: 0) + 1
                analysisFailed[work.key] =
                    count to (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
            }
            if (analyzed.second != null) photoEmbeddings[uri] = analyzed.second!!
        }
        if (work.location) {
            val point = readMediaLocation(context, item)
            if (point != null) locations[uri] = point else locations.remove(uri)
            locationScanned.add(work.key)
        }
        if (work.ocr) {
            val rawText = visionOcr ?: if (textRecognizer != null) {
                ocrOnly(context, item, textRecognizer)
            } else {
                ""
            }
            val normalized = normalizeSearchText(rawText).take(3000)
            if (normalized.isNotBlank()) ocrTexts[uri] = normalized else ocrTexts.remove(uri)
            ocrScanned.add(work.key)
        }
        val placePoint = locations[uri] ?: if (item.lat != 0.0 || item.lng != 0.0) {
            item.lat to item.lng
        } else {
            null
        }
        val placeRetryAt = placeFailed[work.key]?.second ?: 0L
        if (placePoint != null && uri !in placeNames && work.key !in placeScanned &&
            placeRetryAt <= System.currentTimeMillis()
        ) {
            val coordKey = String.format(
                Locale.US, "%.3f,%.3f", placePoint.first, placePoint.second
            )
            val cachedName = geocodeCache[coordKey]
            if (cachedName != null) {
                placeFailed.remove(work.key)
                if (cachedName.isNotBlank()) placeNames[uri] = cachedName
                else placeScanned.add(work.key)
            } else if (geocodeFailures < 3) {
                val name = reverseGeocodePlace(context, placePoint.first, placePoint.second)
                if (name == null) {
                    geocodeFailures++
                    val count = (placeFailed[work.key]?.first ?: 0) + 1
                    val backoffDays = when (count) {
                        1 -> 1L
                        2 -> 3L
                        else -> 7L
                    }
                    placeFailed[work.key] = count to
                        (System.currentTimeMillis() + backoffDays * 24 * 60 * 60 * 1000)
                } else {
                    placeFailed.remove(work.key)
                    geocodeCache[coordKey] = name
                    if (name.isNotBlank()) placeNames[uri] = name
                    else placeScanned.add(work.key)
                }
            } else {
                val count = placeFailed[work.key]?.first ?: 0
                placeFailed[work.key] =
                    count to (System.currentTimeMillis() + 12L * 60 * 60 * 1000)
            }
        }
        if (work.damaged) {
            val isDamaged = if (item.sizeBytes <= 0L) {
                true
            } else {
                isDamagedMedia(context, item)
            }
            if (isDamaged) damaged.add(uri) else damaged.remove(uri)
            damagedScanned.add("v3:" + work.key)
        }
        dirty = true
        changedSincePublish++
        if (index % 10 == 9) kotlinx.coroutines.delay(2)
        val percent = (index + 1) * 100 / pending.size
        if (percent != lastPercent) {
            lastPercent = percent
            publish(true, percent / 100f)
        }
        if (changedSincePublish >= 50) {
            saveInsights(
                context, people, pets, locations, faceScanned, locationScanned,
                ocrScanned, placeScanned, damaged, damagedScanned, analysisFailed, placeFailed
            )
            saveFaceEmbeddings(context, embeddings)
            savePhotoAnalysis(context, photoAnalysis)
            savePhotoEmbeddings(context, photoEmbeddings)
            saveSearchIndex(context, ocrTexts, placeNames)
            changedSincePublish = 0
        }
    }
    } finally {
        faceDetector?.close()
        labeler?.close()
        yuNet?.close()
        sFace?.close()
        petDetector?.close()
        photoEmbedder?.close()
        nima?.close()
        textRecognizer?.close()
        if (dirty) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                saveInsights(
                    context, people, pets, locations, faceScanned, locationScanned,
                    ocrScanned, placeScanned, damaged, damagedScanned, analysisFailed, placeFailed
                )
                saveFaceEmbeddings(context, embeddings)
                savePhotoAnalysis(context, photoAnalysis)
                savePhotoEmbeddings(context, photoEmbeddings)
                saveSearchIndex(context, ocrTexts, placeNames)
            }
        }
    }
    if (needsAnalysis) {
        duplicateGroups = groupDuplicates(photos, photoAnalysis, photoEmbeddings)
        saveDuplicateGroups(context, duplicateGroups)
    }
    storeCompletedGate()
    val result = MediaInsights(
        people.toSet(), pets.toSet(), locations.toMap(),
        scanning = false, progress = 1f, personGroups = clusterPeople(embeddings),
        analysis = photoAnalysis.toMap(),
        photoEmbeddings = photoEmbeddings.toMap(),
        duplicateGroups = duplicateGroups,
        ocrTexts = ocrTexts.toMap(),
        placeNames = placeNames.toMap(),
            damagedUris = damaged.toSet()
    )
    MediaInsightsState.publish(result)
    onProgress(result)
    return result
}
