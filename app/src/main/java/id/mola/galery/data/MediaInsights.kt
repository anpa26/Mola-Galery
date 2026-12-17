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
import android.media.ExifInterface
import android.os.Build
import android.util.Log
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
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
    val personGroups: List<PersonGroup> = emptyList()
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

fun loadCachedInsights(context: Context): MediaInsights {
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val locations = prefs.getStringSet("locations", emptySet()).orEmpty().mapNotNull { entry ->
        val parts = entry.split("|")
        if (parts.size != 3) return@mapNotNull null
        val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
        val lng = parts[2].toDoubleOrNull() ?: return@mapNotNull null
        parts[0] to (lat to lng)
    }.toMap()
    return MediaInsights(
        peopleUris = prefs.getStringSet("people", emptySet()).orEmpty().toSet(),
        petUris = prefs.getStringSet("pets", emptySet()).orEmpty().toSet(),
        locations = locations,
        personGroups = clusterPeople(loadFaceEmbeddings(context))
    )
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

fun clusterPeople(embeddings: Map<String, List<FloatArray>>): List<PersonGroup> {
    data class Cluster(val centroid: FloatArray, val uris: MutableSet<String>, var count: Int)
    val clusters = mutableListOf<Cluster>()
    for ((uri, list) in embeddings.entries.sortedBy { it.key }) {
        for (embedding in list) {
            var best: Cluster? = null
            var bestScore = 0.363f
            for (cluster in clusters) {
                var dot = 0f
                for (i in 0 until 128) dot += embedding[i] * cluster.centroid[i]
                if (dot > bestScore) {
                    bestScore = dot
                    best = cluster
                }
            }
            if (best == null) {
                clusters += Cluster(embedding.copyOf(), mutableSetOf(uri), 1)
            } else {
                best.uris += uri
                best.count++
                for (i in 0 until 128) {
                    best.centroid[i] += (embedding[i] - best.centroid[i]) / best.count
                }
                var norm = 0f
                for (value in best.centroid) norm += value * value
                norm = sqrt(norm)
                if (norm > 0f) for (i in 0 until 128) best.centroid[i] /= norm
            }
        }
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
    locationScanned: Set<String>
) {
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE).edit()
        .putStringSet("people", people)
        .putStringSet("pets", pets)
        .putStringSet("locations", locations.map { (uri, point) ->
            uri + "|" + point.first + "|" + point.second
        }.toSet())
        .putStringSet("face_scanned", faceScanned)
        .putStringSet("location_scanned", locationScanned)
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
    val embeddings: List<FloatArray>
)

private suspend fun detectVision(
    context: Context,
    item: MediaItem,
    faceDetector: com.google.mlkit.vision.face.FaceDetector,
    labeler: com.google.mlkit.vision.label.ImageLabeler,
    yuNet: YuNetFaceDetector?,
    sFace: SFaceEmbedder?,
    petDetector: EfficientDetPets?
): VisionResult {
    val bitmap = decodeSmallBitmap(context, item)
        ?: return VisionResult(false, looksLikePet(item), emptyList())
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
            for (face in faces.take(8)) {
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
        return VisionResult(faces.isNotEmpty(), isPet, embeddings)
    } finally {
        bitmap.recycle()
    }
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

    data class Pending(val item: MediaItem, val key: String, val face: Boolean, val location: Boolean)
    val pending = mutableListOf<Pending>()
    for (item in photos) {
        val key = scanKey(item)
        val faceCached = ("v2:" + key) in faceScanned
        val locationCached = key in locationScanned || modifiedScanKey(item) in locationScanned ||
            legacyScanKey(item) in locationScanned
        if (faceCached && ("v2:" + key) !in faceScanned) { faceScanned.add("v2:" + key); dirty = true }
        if (locationCached && key !in locationScanned) { locationScanned.add(key); dirty = true }
        val petMismatch = looksLikePet(item) != (item.uriString in pets)
        if (!faceCached || !locationCached || petMismatch) {
            pending += Pending(item, key, face = !faceCached, location = !locationCached)
        }
    }
    Log.d(
        "MolaInsights",
        "scan delta=" + pending.size +
            " face=" + pending.count { it.face } +
            " location=" + pending.count { it.location } +
            " cached=" + (photos.size - pending.size) + " total=" + photos.size
    )
    if (pending.isEmpty()) {
        if (dirty) saveInsights(context, people, pets, locations, faceScanned, locationScanned)
        val cachedResult = MediaInsights(
            people.toSet(), pets.toSet(), locations.toMap(), scanning = false,
            personGroups = clusterPeople(loadFaceEmbeddings(context))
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
            personGroups = clusterPeople(embeddings)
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
    val labeler = if (needsVision) ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.5f).build()
    ) else null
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
        if (work.face && faceDetector != null && labeler != null) {
            val vision = detectVision(context, item, faceDetector, labeler, yuNet, sFace, petDetector)
            if (vision.hasFace) people.add(uri) else people.remove(uri)
            if (vision.isPet) pets.add(uri) else pets.remove(uri)
            if (vision.embeddings.isNotEmpty()) {
                embeddings[uri] = vision.embeddings.toMutableList()
            } else {
                embeddings.remove(uri)
            }
            faceScanned.add("v2:" + work.key)
        } else if (looksLikePet(item)) {
            pets.add(uri)
        } else {
            pets.remove(uri)
        }
        if (work.location) {
            val point = readMediaLocation(context, item)
            if (point != null) locations[uri] = point else locations.remove(uri)
            locationScanned.add(work.key)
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
            saveInsights(context, people, pets, locations, faceScanned, locationScanned)
            saveFaceEmbeddings(context, embeddings)
            changedSincePublish = 0
        }
    }
    } finally {
        faceDetector?.close()
        labeler?.close()
        yuNet?.close()
        sFace?.close()
        petDetector?.close()
        if (dirty) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                saveInsights(context, people, pets, locations, faceScanned, locationScanned)
                saveFaceEmbeddings(context, embeddings)
            }
        }
    }
    val result = MediaInsights(
        people.toSet(), pets.toSet(), locations.toMap(),
        scanning = false, progress = 1f, personGroups = clusterPeople(embeddings)
    )
    MediaInsightsState.publish(result)
    onProgress(result)
    return result
}
