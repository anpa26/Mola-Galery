package id.mola.galery.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.util.Base64
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import android.location.Geocoder
import android.media.ExifInterface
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
        .remove("people").remove("pets").remove("face_scanned").commit()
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
    damagedScanned: Set<String> = emptySet()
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
        .commit()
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

private fun isDamagedMedia(context: Context, item: MediaItem): Boolean {
    if (item.sizeBytes <= 0L) return true
    if (item.video) {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, item.uri)
            val duration = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
            )?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
            )?.toIntOrNull() ?: 0
            duration <= 0L || width <= 0 || height <= 0
        } catch (error: Exception) {
            true
        } finally {
            runCatching { retriever.release() }
        }
    }
    val bitmap = decodeSmallBitmap(context, item) ?: return true
    bitmap.recycle()
    return false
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
    val locationGranted = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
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
        val faceCached = ("v3:" + key) in faceScanned
        val locationCached = key in locationScanned || modifiedScanKey(item) in locationScanned ||
            legacyScanKey(item) in locationScanned
        if (faceCached && ("v3:" + key) !in faceScanned) { faceScanned.add("v3:" + key); dirty = true }
        if (locationCached && key !in locationScanned) { locationScanned.add(key); dirty = true }
        val petMismatch = looksLikePet(item) != (item.uriString in pets)
        val analysisCached = item.uriString in photoAnalysis
        val ocrCached = key in ocrScanned
        val hasPoint = item.uriString in locations || item.lat != 0.0 || item.lng != 0.0
        val placeCached = !hasPoint || item.uriString in placeNames || key in placeScanned
        val damagedCached = key in damagedScanned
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
        if (key !in damagedScanned) {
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
            ocrScanned, placeScanned, damaged, damagedScanned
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
            if (vision.hasFace) people.add(uri) else people.remove(uri)
            if (vision.isPet) pets.add(uri) else pets.remove(uri)
            if (vision.embeddings.isNotEmpty()) {
                embeddings[uri] = vision.embeddings.toMutableList()
            } else {
                embeddings.remove(uri)
            }
            faceScanned.add("v3:" + work.key)
            if (vision.analysis != null) photoAnalysis[uri] = vision.analysis
            if (vision.photoEmbedding != null) photoEmbeddings[uri] = vision.photoEmbedding
        } else if (!item.video && looksLikePet(item)) {
            pets.add(uri)
        } else if (!item.video) {
            pets.remove(uri)
        }
        if (work.analysis && !work.face) {
            val analyzed = analyzeOnly(context, item, photoEmbedder, nima)
            if (analyzed.first != null) {
                val previousFaceY = photoAnalysis[uri]?.faceCenterY ?: -1f
                photoAnalysis[uri] = analyzed.first!!.copy(faceCenterY = previousFaceY)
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
        if (placePoint != null && uri !in placeNames && work.key !in placeScanned) {
            val coordKey = String.format(
                Locale.US, "%.3f,%.3f", placePoint.first, placePoint.second
            )
            val cachedName = geocodeCache[coordKey]
            if (cachedName != null) {
                if (cachedName.isNotBlank()) placeNames[uri] = cachedName
                else placeScanned.add(work.key)
            } else if (geocodeFailures < 3) {
                val name = reverseGeocodePlace(context, placePoint.first, placePoint.second)
                if (name == null) {
                    geocodeFailures++
                } else {
                    geocodeCache[coordKey] = name
                    if (name.isNotBlank()) placeNames[uri] = name
                    else placeScanned.add(work.key)
                }
            }
        }
        if (work.damaged) {
            val isDamaged = when {
                item.sizeBytes <= 0L -> true
                visionDecodeFailed != null -> visionDecodeFailed == true
                else -> isDamagedMedia(context, item)
            }
            if (isDamaged) damaged.add(uri) else damaged.remove(uri)
            damagedScanned.add(work.key)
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
                ocrScanned, placeScanned, damaged, damagedScanned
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
                    ocrScanned, placeScanned, damaged, damagedScanned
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
