package id.mola.galery.data

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.Base64
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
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
import android.util.Size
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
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
    val coverUri: String?,
    val name: String? = null,
    val profile: Boolean = false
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
    val damagedUris: Set<String> = emptySet(),
    val complete: Boolean = true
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

internal fun scanKey(item: MediaItem): String =
    item.uriString + "|" + item.timestampSeconds + "|" + item.sizeBytes

private fun modifiedScanKey(item: MediaItem): String =
    item.uriString + "|" + item.modifiedSeconds + "|" + item.sizeBytes

private fun legacyScanKey(item: MediaItem): String =
    item.uriString + "|" + item.timestampSeconds + "|" + item.widthPx + "x" + item.heightPx

fun hasIndexedMediaItems(context: Context, items: List<MediaItem>): Boolean {
    if (items.isEmpty()) return false
    val keys = items.mapTo(mutableSetOf()) { scanKey(it) }
    val exactKeys = keys.toMutableSet()
    for (item in items) {
        exactKeys.add(modifiedScanKey(item))
        exactKeys.add(legacyScanKey(item))
    }
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val faceScanned = prefs.getStringSet("face_scanned", emptySet()).orEmpty()
    val ocrScanned = prefs.getStringSet("ocr_scanned", emptySet()).orEmpty()
    val damagedScanned = prefs.getStringSet("damaged_scanned", emptySet()).orEmpty()
    for (key in keys) {
        if ("v26:" + key in faceScanned || "v26-builtin:" + key in faceScanned ||
            "analysis-v20:" + key in faceScanned ||
            "analysis-v20-builtin:" + key in faceScanned ||
            "ocr12:" + key in ocrScanned || "v3:" + key in damagedScanned
        ) return true
    }
    val prefixedMarkers = faceScanned + ocrScanned + damagedScanned
    if (prefixedMarkers.any { marker ->
            marker in keys || marker.substringAfter(':', "") in keys
        }
    ) return true
    val exactMarkers = prefs.getStringSet("location_scanned", emptySet()).orEmpty() +
        prefs.getStringSet("place_scanned", emptySet()).orEmpty()
    return exactMarkers.any { it in exactKeys }
}

fun loadCachedInsights(context: Context, includeSearchIndex: Boolean = true): MediaInsights {
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val locations = prefs.getStringSet("locations", emptySet()).orEmpty().mapNotNull { entry ->
        val parts = entry.split("|")
        if (parts.size != 3) return@mapNotNull null
        val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
        val lng = parts[2].toDoubleOrNull() ?: return@mapNotNull null
        parts[0] to (lat to lng)
    }.toMap()
    var analysis: Map<String, PhotoAnalysis> = emptyMap()
    var photoEmbeddings: Map<String, FloatArray> = emptyMap()
    var searchIndex: Pair<Map<String, String>, Map<String, String>> =
        emptyMap<String, String>() to emptyMap()
    var duplicateGroups: List<DuplicateGroup> = emptyList()
    var personGroups: List<PersonGroup> = emptyList()
    val loaders = listOf(
        Thread { analysis = loadPhotoAnalysis(context) },
        Thread { photoEmbeddings = loadPhotoEmbeddings(context) },
        Thread {
            if (includeSearchIndex) searchIndex = loadSearchIndex(context)
        },
        Thread { duplicateGroups = loadDuplicateGroups(context) },
        Thread {
            personGroups = cachedPersonGroups(context)
                ?: personGroupsFor(
                    context, loadFaceEmbeddings(context), embeddingsFromDisk = true
                )
        }
    )
    loaders.forEach { it.start() }
    loaders.forEach { it.join() }
    val manualLocations = loadMediaInfoMetadata(context)
    val mergedLocations = if (manualLocations.isEmpty()) {
        locations
    } else {
        locations.toMutableMap().apply {
            for ((uri, metadata) in manualLocations) {
                metadata.point?.let { put(uri, it) }
            }
        }
    }
    val mergedPlaceNames = if (manualLocations.isEmpty()) {
        searchIndex.second
    } else {
        searchIndex.second.toMutableMap().apply {
            for ((uri, metadata) in manualLocations) {
                if (metadata.location.isNotBlank()) put(uri, metadata.location)
            }
        }
    }
    return MediaInsights(
        peopleUris = (prefs.getStringSet("people", emptySet()).orEmpty().toSet() +
            personGroups.flatMap { it.uris } + manualPeopleUris(context)) -
            excludedPeopleUris(context),
        petUris = (prefs.getStringSet("pets", emptySet()).orEmpty().toSet() +
            manualPetUris(context)) - excludedPetUris(context),
        locations = mergedLocations,
        personGroups = personGroups,
        analysis = analysis,
        photoEmbeddings = photoEmbeddings,
        duplicateGroups = duplicateGroups,
        ocrTexts = searchIndex.first,
        placeNames = mergedPlaceNames,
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

private const val FACE_MODEL_MARKER = "edgeface-xxs-v24"

private fun faceModelMarker(context: Context, key: String): String? =
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getString(key, null)

private fun saveFaceModelMarker(context: Context, key: String) {
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE).edit()
        .putString(key, FACE_MODEL_MARKER).apply()
}

fun loadFaceEmbeddings(context: Context): Map<String, List<FloatArray>> {
    if (IndexingModel.isDownloaded(context) &&
        faceModelMarker(context, "face_embeddings_model") != FACE_MODEL_MARKER
    ) {
        return emptyMap()
    }
    val file = embeddingsFile(context)
    if (!file.exists()) return emptyMap()
    val result = mutableMapOf<String, MutableList<FloatArray>>()
    runCatching {
        file.forEachLine { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size != 2) return@forEachLine
            val bytes = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull()
                ?: return@forEachLine
            if (bytes.size < 128 * 4 || bytes.size % 4 != 0) return@forEachLine
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val embedding = FloatArray(bytes.size / 4) { buffer.getFloat(it * 4) }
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
                    val buffer = ByteBuffer.allocate(embedding.size * 4)
                        .order(ByteOrder.LITTLE_ENDIAN)
                    for (value in embedding) buffer.putFloat(value)
                    writer.write(uri + "|" + Base64.encodeToString(buffer.array(), Base64.NO_WRAP))
                    writer.newLine()
                }
            }
        }
        saveFaceModelMarker(context, "face_embeddings_model")
    }
}

fun profileImageFile(context: Context): File = File(context.filesDir, "profile_image.jpg")

private fun profileFaceFile(context: Context): File = File(context.filesDir, "profile_face.txt")

fun customProfileName(context: Context): String? =
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getString("profile_name", null)
        ?.trim()
        ?.takeIf { it.isNotBlank() && !it.equals("Mola Galery", true) }

fun loadProfileFaceEmbedding(context: Context): FloatArray? {
    val file = profileFaceFile(context)
    if (!file.exists()) return null
    val bytes = runCatching {
        Base64.decode(file.readText().trim(), Base64.NO_WRAP)
    }.getOrNull() ?: return null
    if (bytes.size < 128 * 4 || bytes.size % 4 != 0) return null
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    return FloatArray(bytes.size / 4) { buffer.getFloat(it * 4) }
}

private fun profileFaceModelKey(context: Context): String =
    "indexing-v24-" + (IndexingModel.effectiveTier(context)?.key ?: "none")

fun saveProfileFaceEmbedding(context: Context, embedding: FloatArray?) {
    val file = profileFaceFile(context)
    if (embedding == null || embedding.size < 128) {
        runCatching { file.delete() }
        context.getSharedPreferences("mola", Context.MODE_PRIVATE).edit()
            .remove("profile_face_model").apply()
        return
    }
    runCatching {
        val buffer = ByteBuffer.allocate(embedding.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (value in embedding) buffer.putFloat(value)
        file.writeText(Base64.encodeToString(buffer.array(), Base64.NO_WRAP))
        context.getSharedPreferences("mola", Context.MODE_PRIVATE).edit()
            .putString("profile_face_model", profileFaceModelKey(context)).apply()
    }
}

private fun ensureProfileFaceEmbedding(context: Context) {
    if (customProfileName(context) == null || isMolaLighterIndexEnabled(context) ||
        !IndexingModel.isDownloaded(context)
    ) return
    val marker = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getString("profile_face_model", null)
    if (marker == profileFaceModelKey(context) && loadProfileFaceEmbedding(context) != null) return
    val image = profileImageFile(context)
    if (!image.isFile) return
    val bitmap = runCatching { BitmapFactory.decodeFile(image.absolutePath) }.getOrNull() ?: return
    try {
        saveProfileFaceEmbedding(context, extractProfileFaceEmbedding(context, bitmap))
    } finally {
        bitmap.recycle()
    }
}

fun extractProfileFaceEmbedding(context: Context, bitmap: Bitmap): FloatArray? =
    extractLargestFaceEmbedding(context, bitmap).first

private fun mlKitLandmarks(
    face: com.google.mlkit.vision.face.Face
): FloatArray? {
    fun point(type: Int): Pair<Float, Float>? =
        face.getLandmark(type)?.position?.let { it.x to it.y }
    val eyeA = point(com.google.mlkit.vision.face.FaceLandmark.LEFT_EYE) ?: return null
    val eyeB = point(com.google.mlkit.vision.face.FaceLandmark.RIGHT_EYE) ?: return null
    val nose = point(com.google.mlkit.vision.face.FaceLandmark.NOSE_BASE) ?: return null
    val mouthA = point(com.google.mlkit.vision.face.FaceLandmark.MOUTH_LEFT) ?: return null
    val mouthB = point(com.google.mlkit.vision.face.FaceLandmark.MOUTH_RIGHT) ?: return null
    val eyes = listOf(eyeA, eyeB).sortedBy { it.first }
    val mouth = listOf(mouthA, mouthB).sortedBy { it.first }
    return floatArrayOf(
        eyes[0].first, eyes[0].second, eyes[1].first, eyes[1].second,
        nose.first, nose.second,
        mouth[0].first, mouth[0].second, mouth[1].first, mouth[1].second
    )
}

private fun extractLargestFaceEmbedding(
    context: Context,
    bitmap: Bitmap
): Pair<FloatArray?, String?> {
    if (isMolaLighterIndexEnabled(context) ||
        !IndexingModel.isDownloaded(context)
    ) return null to "model"
    val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(0.04f)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .build()
    )
    val embedder = runCatching { PhotoEmbedder(context) }.getOrNull()
    if (embedder == null) {
        detector.close()
        return null to "model"
    }
    try {
        val faces = runCatching {
            com.google.android.gms.tasks.Tasks.await(
                detector.process(InputImage.fromBitmap(bitmap, 0))
            )
        }.getOrDefault(emptyList())
            .mapNotNull { face ->
                face.boundingBox?.let {
                    DetectedFace(RectF(it), 0.82f, mlKitLandmarks(face))
                }
            }
            .filter { it.box.width() >= 36f && it.box.height() >= 36f }
            .sortedByDescending { it.box.width() * it.box.height() }
        val face = faces.firstOrNull() ?: return null to "noface"
        val second = faces.getOrNull(1)
        if (second != null &&
            second.box.width() * second.box.height() >
            face.box.width() * face.box.height() * 0.72f
        ) {
            return null to "ambiguous"
        }
        val embedding = embedder.faceEmbedding(bitmap, face)
        return if (embedding == null) null to "noface" else embedding to null
    } finally {
        detector.close()
        embedder.close()
    }
}

private fun extractFaceEmbeddings(
    context: Context,
    bitmap: Bitmap
): List<FloatArray> {
    if (isMolaLighterIndexEnabled(context) ||
        !IndexingModel.isDownloaded(context)
    ) return emptyList()
    val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(0.04f)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .build()
    )
    val embedder = runCatching { PhotoEmbedder(context) }.getOrNull()
    if (embedder == null) {
        detector.close()
        return emptyList()
    }
    try {
        val faces = runCatching {
            com.google.android.gms.tasks.Tasks.await(
                detector.process(InputImage.fromBitmap(bitmap, 0))
            )
        }.getOrDefault(emptyList())
            .mapNotNull { face ->
                face.boundingBox?.let {
                    DetectedFace(RectF(it), 0.82f, mlKitLandmarks(face))
                }
            }
            .filter { it.box.width() >= 36f && it.box.height() >= 36f }
            .sortedByDescending { it.box.width() * it.box.height() }
            .take(8)
        return faces.mapNotNull { embedder.faceEmbedding(bitmap, it) }
    } finally {
        detector.close()
        embedder.close()
    }
}

data class NamedPersonSeed(val uri: String, val embedding: FloatArray)

data class NamedPerson(
    val name: String,
    val coverUri: String?,
    val seeds: List<NamedPersonSeed>
)

private fun namedPeopleFile(context: Context): File = File(context.filesDir, "named_people.txt")

private val namedPeopleLock = Any()

fun loadNamedPeople(context: Context): List<NamedPerson> = synchronized(namedPeopleLock) {
    val file = namedPeopleFile(context)
    if (!file.exists()) return emptyList()
    val byName = linkedMapOf<String, NamedPerson>()
    runCatching {
        file.forEachLine { line ->
            val parts = line.split("|")
            if (parts.size != 4) return@forEachLine
            val name = runCatching {
                String(Base64.decode(parts[0], Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return@forEachLine
            val bytes = runCatching { Base64.decode(parts[3], Base64.NO_WRAP) }.getOrNull()
                ?: return@forEachLine
            if (bytes.size < 128 * 4 || bytes.size % 4 != 0) return@forEachLine
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val embedding = FloatArray(bytes.size / 4) { buffer.getFloat(it * 4) }
            val key = name.lowercase()
            val existing = byName[key]
            val seed = NamedPersonSeed(parts[2], embedding)
            byName[key] = if (existing == null) {
                NamedPerson(name, parts[1].takeIf { it.isNotBlank() }, listOf(seed))
            } else {
                existing.copy(
                    coverUri = parts[1].takeIf { it.isNotBlank() } ?: existing.coverUri,
                    seeds = existing.seeds.filter { it.uri != seed.uri } + seed
                )
            }
        }
    }
    return byName.values.toList()
}

private fun saveNamedPeople(context: Context, people: List<NamedPerson>) {
    synchronized(namedPeopleLock) {
    runCatching {
        val target = namedPeopleFile(context)
        val temp = File(context.filesDir, "named_people.txt.tmp")
        temp.bufferedWriter().use { writer ->
            for (person in people) {
                val encodedName = Base64.encodeToString(
                    person.name.toByteArray(Charsets.UTF_8), Base64.NO_WRAP
                )
                for (seed in person.seeds) {
                    val buffer = ByteBuffer.allocate(seed.embedding.size * 4)
                        .order(ByteOrder.LITTLE_ENDIAN)
                    for (value in seed.embedding) buffer.putFloat(value)
                    writer.write(
                        encodedName + "|" + person.coverUri.orEmpty() + "|" + seed.uri + "|" +
                            Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
                    )
                    writer.newLine()
                }
            }
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }
    }
}

data class SetPersonNameResult(val success: Boolean, val message: String)

fun setPersonName(context: Context, item: MediaItem, rawName: String): SetPersonNameResult {
    val name = rawName.trim().take(40)
    if (name.isBlank() || name.equals("Mola Galery", true)) {
        return SetPersonNameResult(false, "Enter a name for this person first.")
    }
    if (isMolaLighterIndexEnabled(context)) {
        return SetPersonNameResult(
            false,
            "Turn off Mola Lighter Index to set a person name with the indexing model."
        )
    }
    if (!IndexingModel.isDownloaded(context)) {
        return SetPersonNameResult(
            false,
            "Mola Indexing Feature model not downloaded yet."
        )
    }
    val bitmap = decodeSmallBitmap(context, item)
        ?: return SetPersonNameResult(false, "No clear face was detected in this photo.")
    val (embedding, error) = try {
        extractLargestFaceEmbedding(context, bitmap)
    } finally {
        bitmap.recycle()
    }
    if (embedding == null) {
        return SetPersonNameResult(
            false,
            when (error) {
                "model" -> "Mola Indexing Feature model not downloaded yet."
                "ambiguous" ->
                    "More than one clear face is in this photo. " +
                        "Use a photo where this person has the largest face."
                else -> "No clear face was detected in this photo."
            }
        )
    }
    return synchronized(namedPeopleLock) {
    val people = loadNamedPeople(context)
        .map { person ->
            if (person.name.equals(name, true)) {
                person
            } else {
                person.copy(seeds = person.seeds.filter { it.uri != item.uriString })
            }
        }
        .filter { it.seeds.isNotEmpty() }
        .toMutableList()
    val index = people.indexOfFirst { it.name.equals(name, true) }
    val seed = NamedPersonSeed(item.uriString, embedding)
    if (index >= 0) {
        val existing = people[index]
        people[index] = existing.copy(
            coverUri = item.uriString,
            seeds = (existing.seeds.filter { it.uri != seed.uri } + seed).takeLast(8)
        )
    } else {
        people += NamedPerson(name, item.uriString, listOf(seed))
    }
    saveNamedPeople(context, people)
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val encodedName = Base64.encodeToString(
        name.lowercase().toByteArray(Charsets.UTF_8), Base64.NO_WRAP
    )
    prefs.edit()
        .putStringSet(
            "people_excluded",
            excludedPeopleUris(context) - item.uriString
        )
        .putStringSet(
            "person_name_excluded",
            prefs.getStringSet("person_name_excluded", emptySet()).orEmpty()
                .filter { it != encodedName + "\t" + item.uriString }
                .toSet()
        )
        .commit()
    val savedName = people.first { it.name.equals(name, true) }.name
    SetPersonNameResult(
        true,
        "Saved as $savedName."
    )
    }
}

fun personNameForUri(context: Context, uri: String): String? =
    (cachedPersonGroups(context)
        ?: personGroupsFor(context, loadFaceEmbeddings(context), embeddingsFromDisk = true))
        .firstOrNull { !it.name.isNullOrBlank() && uri in it.uris }
        ?.name

private fun excludedPeopleUris(context: Context): Set<String> =
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("people_excluded", emptySet()).orEmpty().toSet()

private fun excludedPetUris(context: Context): Set<String> =
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("pets_excluded", emptySet()).orEmpty().toSet()

private fun excludedPersonNameUris(context: Context): Map<String, Set<String>> {
    val entries = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("person_name_excluded", emptySet()).orEmpty()
    val result = mutableMapOf<String, MutableSet<String>>()
    for (entry in entries) {
        val parts = entry.split("\t", limit = 2)
        if (parts.size != 2) continue
        val name = runCatching {
            String(Base64.decode(parts[0], Base64.NO_WRAP), Charsets.UTF_8)
        }.getOrNull() ?: continue
        result.getOrPut(name) { mutableSetOf() } += parts[1]
    }
    return result
}

private fun personExclusionsFile(context: Context): File =
    File(context.filesDir, "person_exclusions.txt")

private fun loadPersonExclusions(context: Context): Map<String, List<FloatArray>> {
    val file = personExclusionsFile(context)
    if (!file.exists()) return emptyMap()
    val result = mutableMapOf<String, MutableList<FloatArray>>()
    runCatching {
        file.forEachLine { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size != 2) return@forEachLine
            val bytes = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull()
                ?: return@forEachLine
            if (bytes.size < 128 * 4 || bytes.size % 4 != 0) return@forEachLine
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            result.getOrPut(parts[0]) { mutableListOf() } +=
                FloatArray(bytes.size / 4) { buffer.getFloat(it * 4) }
        }
    }
    return result
}

fun excludeFromPeople(context: Context, uris: Set<String>) {
    if (uris.isEmpty()) return
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    prefs.edit()
        .putStringSet("people_excluded", excludedPeopleUris(context) + uris)
        .putStringSet("people_manual", manualPeopleUris(context) - uris)
        .commit()
}

fun excludeFromPets(context: Context, uris: Set<String>) {
    if (uris.isEmpty()) return
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    prefs.edit()
        .putStringSet("pets_excluded", excludedPetUris(context) + uris)
        .putStringSet("pets_manual", manualPetUris(context) - uris)
        .commit()
}

private fun manualPeopleUris(context: Context): Set<String> =
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("people_manual", emptySet()).orEmpty().toSet()

private fun manualPetUris(context: Context): Set<String> =
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("pets_manual", emptySet()).orEmpty().toSet()

fun addToPeopleManual(context: Context, uri: String) {
    addToPeopleManual(context, setOf(uri))
}

fun addToPeopleManual(context: Context, uris: Set<String>) {
    if (uris.isEmpty()) return
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    prefs.edit()
        .putStringSet("people_manual", manualPeopleUris(context) + uris)
        .putStringSet("people_excluded", excludedPeopleUris(context) - uris)
        .commit()
}

fun addToPetsManual(context: Context, uri: String) {
    addToPetsManual(context, setOf(uri))
}

fun addToPetsManual(context: Context, uris: Set<String>) {
    if (uris.isEmpty()) return
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    prefs.edit()
        .putStringSet("pets_manual", manualPetUris(context) + uris)
        .putStringSet("pets_excluded", excludedPetUris(context) - uris)
        .commit()
}

private data class PersonAssignment(
    val uri: String,
    val anchorUri: String,
    val name: String?
)

private fun personAssignments(context: Context): List<PersonAssignment> =
    context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        .getStringSet("person_manual_assignments", emptySet()).orEmpty()
        .mapNotNull { entry ->
            val parts = entry.split("\t")
            if (parts.size != 3) return@mapNotNull null
            val name = parts[2].takeIf { it.isNotBlank() }?.let { encoded ->
                runCatching {
                    String(Base64.decode(encoded, Base64.NO_WRAP), Charsets.UTF_8)
                }.getOrNull()
            }
            PersonAssignment(parts[0], parts[1], name)
        }

fun moveToPersonGroup(context: Context, uri: String, target: PersonGroup) {
    moveToPersonGroup(context, setOf(uri), target)
}

fun moveToPersonGroup(context: Context, uris: Set<String>, target: PersonGroup) {
    if (uris.isEmpty()) return
    val anchor = target.coverUri?.takeIf { it !in uris }
        ?: target.uris.firstOrNull { it !in uris }
        ?: target.coverUri
        ?: target.uris.firstOrNull() ?: return
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val encodedName = target.name?.takeIf { it.isNotBlank() }?.let {
        Base64.encodeToString(it.lowercase().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }.orEmpty()
    val kept = prefs.getStringSet("person_manual_assignments", emptySet()).orEmpty()
        .filter { it.split("\t").firstOrNull() !in uris }
    prefs.edit()
        .putStringSet(
            "person_manual_assignments",
            (kept + uris.map { it + "\t" + anchor + "\t" + encodedName }).toSet()
        )
        .putStringSet("people_manual", manualPeopleUris(context) + uris)
        .putStringSet("people_excluded", excludedPeopleUris(context) - uris)
        .commit()
}

fun excludeFromPersonGroup(context: Context, group: PersonGroup, uris: Set<String>) {
    if (uris.isEmpty()) return
    val assignmentPrefs =
        context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    assignmentPrefs.edit().putStringSet(
        "person_manual_assignments",
        assignmentPrefs.getStringSet("person_manual_assignments", emptySet()).orEmpty()
            .filter { it.split("\t").firstOrNull() !in uris }.toSet()
    ).commit()
    val groupName = group.name?.takeIf { it.isNotBlank() }
    if (groupName != null) {
        val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
        val encodedName = Base64.encodeToString(
            groupName.lowercase().toByteArray(Charsets.UTF_8), Base64.NO_WRAP
        )
        val existing = prefs.getStringSet("person_name_excluded", emptySet()).orEmpty()
        prefs.edit()
            .putStringSet(
                "person_name_excluded",
                existing + uris.map { encodedName + "\t" + it }
            )
            .commit()
        return
    }
    val embeddings = loadFaceEmbeddings(context)
    val exclusions = loadPersonExclusions(context)
        .mapValues { it.value.toMutableList() }.toMutableMap()
    for (uri in uris) {
        val faceEmbeddings = embeddings[uri].orEmpty()
        if (faceEmbeddings.isNotEmpty()) {
            exclusions[uri] = faceEmbeddings.toMutableList()
        }
    }
    runCatching {
        personExclusionsFile(context).bufferedWriter().use { writer ->
            for ((uri, list) in exclusions) {
                for (embedding in list) {
                    val buffer = ByteBuffer.allocate(embedding.size * 4)
                        .order(ByteOrder.LITTLE_ENDIAN)
                    for (value in embedding) buffer.putFloat(value)
                    writer.write(
                        uri + "|" + Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
                    )
                    writer.newLine()
                }
            }
        }
    }
}

data class PersonIdentity(
    val id: Int,
    val name: String,
    val profile: Boolean,
    val embeddings: List<FloatArray>,
    val seedUris: Set<String>,
    val coverUri: String?
)

private fun ensurePersonExclusionEmbeddings(context: Context) {
    if (isMolaLighterIndexEnabled(context) ||
        !IndexingModel.isDownloaded(context)
    ) return
    if (faceModelMarker(context, "person_exclusions_model") == FACE_MODEL_MARKER) return
    val exclusions = loadPersonExclusions(context)
    if (exclusions.isNotEmpty()) {
        val updated = mutableMapOf<String, List<FloatArray>>()
        for (uri in exclusions.keys) {
            val item = MediaItem(
                android.net.Uri.parse(uri), "", 0L, false, 0L, ""
            )
            val bitmap = decodeSmallBitmap(context, item) ?: continue
            val embeddings = try {
                extractFaceEmbeddings(context, bitmap)
            } finally {
                bitmap.recycle()
            }
            if (embeddings.isNotEmpty()) updated[uri] = embeddings
        }
        runCatching {
            personExclusionsFile(context).bufferedWriter().use { writer ->
                for ((uri, list) in updated) {
                    for (embedding in list) {
                        val buffer = ByteBuffer.allocate(embedding.size * 4)
                            .order(ByteOrder.LITTLE_ENDIAN)
                        for (value in embedding) buffer.putFloat(value)
                        writer.write(
                            uri + "|" + Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
                        )
                        writer.newLine()
                    }
                }
            }
        }
    }
    saveFaceModelMarker(context, "person_exclusions_model")
}

private fun ensureNamedSeedEmbeddings(context: Context) {
    if (isMolaLighterIndexEnabled(context) ||
        !IndexingModel.isDownloaded(context)
    ) return
    val people = loadNamedPeople(context)
    val modelChanged =
        faceModelMarker(context, "named_people_model") != FACE_MODEL_MARKER
    if (!modelChanged &&
        people.none { person -> person.seeds.any { it.embedding.size < 512 } }
    ) {
        return
    }
    val updated = people.map { person ->
        person.copy(seeds = person.seeds.mapNotNull { seed ->
            if (!modelChanged && seed.embedding.size >= 512) {
                return@mapNotNull seed
            }
            val item = MediaItem(
                android.net.Uri.parse(seed.uri), "", 0L, false, 0L, ""
            )
            val bitmap = decodeSmallBitmap(context, item) ?: return@mapNotNull null
            val embedding = try {
                extractLargestFaceEmbedding(context, bitmap).first
            } finally {
                bitmap.recycle()
            }
            embedding?.let { NamedPersonSeed(seed.uri, it) }
        })
    }.filter { it.seeds.isNotEmpty() }
    saveNamedPeople(context, updated)
    saveFaceModelMarker(context, "named_people_model")
}

private fun personGroupsCacheFile(context: Context): File =
    File(context.filesDir, "person_groups_cache.txt")

private val personGroupsLock = Any()
private val personGroupsMemoryCache = linkedMapOf<Long, List<PersonGroup>>()

private fun fileContentHash(file: File): Long {
    if (!file.isFile) return 0L
    val crc = java.util.zip.CRC32()
    runCatching {
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                crc.update(buffer, 0, read)
            }
        }
    }
    return crc.value * 31L + file.length()
}

private fun embeddingsContentHash(embeddings: Map<String, List<FloatArray>>): Long {
    var total = 0L
    for ((uri, list) in embeddings) {
        var entry = uri.hashCode().toLong()
        for (embedding in list) {
            var hash = embedding.size.toLong()
            for (value in embedding) {
                hash = hash * 31L + value.toRawBits().toLong()
            }
            entry = entry * 31L + hash
        }
        total += entry
    }
    return total
}

private fun personGroupsFingerprint(
    context: Context,
    embeddingsHash: Long
): Long {
    val insightsPrefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val appPrefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
    var hash = embeddingsHash
    hash = hash * 31L + fileContentHash(namedPeopleFile(context))
    hash = hash * 31L + fileContentHash(profileFaceFile(context))
    hash = hash * 31L + fileContentHash(personExclusionsFile(context))
    hash = hash * 31L + fileContentHash(profileImageFile(context))
    hash = hash * 31L + (customProfileName(context)?.hashCode()?.toLong() ?: 0L)
    hash = hash * 31L + (appPrefs.getString("profile_face_model", null)?.hashCode()?.toLong() ?: 0L)
    hash = hash * 31L + (faceModelMarker(context, "face_embeddings_model")?.hashCode()?.toLong() ?: 0L)
    hash = hash * 31L + (faceModelMarker(context, "named_people_model")?.hashCode()?.toLong() ?: 0L)
    hash = hash * 31L + (faceModelMarker(context, "person_exclusions_model")?.hashCode()?.toLong() ?: 0L)
    hash = hash * 31L + insightsPrefs.getStringSet("people_excluded", emptySet()).orEmpty().hashCode().toLong()
    hash = hash * 31L + insightsPrefs.getStringSet("person_name_excluded", emptySet()).orEmpty().hashCode().toLong()
    hash = hash * 31L + insightsPrefs.getStringSet("person_manual_assignments", emptySet()).orEmpty().hashCode().toLong()
    hash = hash * 31L + if (IndexingModel.isDownloaded(context)) 1L else 0L
    return hash
}

private fun loadPersonGroupsCache(context: Context, fingerprint: Long): List<PersonGroup>? {
    synchronized(personGroupsLock) {
        personGroupsMemoryCache[fingerprint]?.let { return it }
    }
    val file = personGroupsCacheFile(context)
    if (!file.isFile) return null
    val groups = runCatching {
        val lines = file.readLines()
        if (lines.isEmpty() || lines.first().toLongOrNull() != fingerprint) {
            return@runCatching null
        }
        lines.drop(1).filter { it.isNotBlank() }.map { line ->
            val parts = line.split("\t")
            val name = parts.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { encoded ->
                String(Base64.decode(encoded, Base64.NO_WRAP), Charsets.UTF_8)
            }
            PersonGroup(
                id = parts[0].toInt(),
                uris = parts.drop(4).filter { it.isNotBlank() }.toSet(),
                coverUri = parts.getOrNull(3)?.takeIf { it.isNotBlank() },
                name = name,
                profile = parts.getOrNull(1) == "1"
            )
        }
    }.getOrNull() ?: return null
    synchronized(personGroupsLock) {
        personGroupsMemoryCache[fingerprint] = groups
        while (personGroupsMemoryCache.size > 4) {
            personGroupsMemoryCache.remove(personGroupsMemoryCache.keys.first())
        }
    }
    return groups
}

private fun savePersonGroupsCache(
    context: Context,
    fingerprint: Long,
    groups: List<PersonGroup>
) {
    synchronized(personGroupsLock) {
        personGroupsMemoryCache[fingerprint] = groups
        while (personGroupsMemoryCache.size > 4) {
            personGroupsMemoryCache.remove(personGroupsMemoryCache.keys.first())
        }
    }
    runCatching {
        val target = personGroupsCacheFile(context)
        val temp = File(context.filesDir, "person_groups_cache.txt.tmp")
        temp.bufferedWriter().use { writer ->
            writer.write(fingerprint.toString())
            writer.newLine()
            for (group in groups) {
                val encodedName = group.name?.takeIf { it.isNotBlank() }?.let {
                    Base64.encodeToString(it.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                }.orEmpty()
                writer.write(
                    group.id.toString() + "\t" + (if (group.profile) "1" else "0") +
                        "\t" + encodedName + "\t" + group.coverUri.orEmpty() +
                        group.uris.joinToString("") { "\t" + it }
                )
                writer.newLine()
            }
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }
}

fun cachedPersonGroups(context: Context): List<PersonGroup>? {
    val fingerprint = personGroupsFingerprint(
        context,
        fileContentHash(embeddingsFile(context))
    )
    return loadPersonGroupsCache(context, fingerprint)
}

fun personGroupsFor(
    context: Context,
    embeddings: Map<String, List<FloatArray>>,
    embeddingsFromDisk: Boolean = false
): List<PersonGroup> = synchronized(personGroupsLock) {
    val embeddingsHash = if (embeddingsFromDisk) {
        fileContentHash(embeddingsFile(context))
    } else {
        embeddingsContentHash(embeddings)
    }
    val fingerprint = personGroupsFingerprint(context, embeddingsHash)
    loadPersonGroupsCache(context, fingerprint)?.let { return@synchronized it }
    val groups = computePersonGroups(context, embeddings)
    val settledFingerprint = personGroupsFingerprint(context, embeddingsHash)
    savePersonGroupsCache(context, settledFingerprint, groups)
    groups
}

private fun computePersonGroups(
    context: Context,
    embeddings: Map<String, List<FloatArray>>
): List<PersonGroup> {
    ensureProfileFaceEmbedding(context)
    ensureNamedSeedEmbeddings(context)
    ensurePersonExclusionEmbeddings(context)
    val profileName = customProfileName(context)
    val namedPeople = loadNamedPeople(context)
    val identities = mutableListOf<PersonIdentity>()
    if (profileName != null) {
        val namedAsProfile = namedPeople.filter { it.name.equals(profileName, true) }
        val profileEmbeddings = listOfNotNull(loadProfileFaceEmbedding(context)) +
            namedAsProfile.flatMap { person -> person.seeds.map { it.embedding } }
        if (profileEmbeddings.isNotEmpty()) {
            identities += PersonIdentity(
                id = 0,
                name = profileName,
                profile = true,
                embeddings = profileEmbeddings,
                seedUris = namedAsProfile.flatMap { person ->
                    person.seeds.map { it.uri }
                }.toSet(),
                coverUri = namedAsProfile.firstNotNullOfOrNull { it.coverUri }
            )
        }
    }
    namedPeople
        .filter { profileName == null || !it.name.equals(profileName, true) }
        .forEachIndexed { index, person ->
            identities += PersonIdentity(
                id = -(index + 1),
                name = person.name,
                profile = false,
                embeddings = person.seeds.map { it.embedding },
                seedUris = person.seeds.map { it.uri }.toSet(),
                coverUri = person.coverUri
            )
        }
    val peopleExcluded = excludedPeopleUris(context)
    val nameExcluded = excludedPersonNameUris(context)
    val clusteredGroups = clusterPeople(
        embeddings, identities, loadPersonExclusions(context), nameExcluded
    )
        .mapNotNull { group ->
            val removed = peopleExcluded +
                (group.name?.lowercase()?.let { nameExcluded[it] } ?: emptySet())
            val keptUris = group.uris - removed
            when {
                keptUris.isEmpty() -> null
                group.name == null && keptUris.size < 2 -> null
                else -> group.copy(
                    uris = keptUris,
                    coverUri = group.coverUri?.takeIf { it in keptUris }
                        ?: keptUris.firstOrNull()
                )
            }
        }
    var groups = clusteredGroups
    for (assignment in personAssignments(context)) {
        val targetIndex = groups.indexOfFirst { group ->
            if (assignment.name != null) {
                group.name?.lowercase() == assignment.name
            } else {
                assignment.anchorUri in group.uris
            }
        }
        if (targetIndex < 0) continue
        groups = groups.mapIndexedNotNull { index, group ->
            val kept = if (index == targetIndex) {
                group.uris + assignment.uri
            } else {
                group.uris - assignment.uri
            }
            when {
                kept.isEmpty() -> null
                group.name == null && kept.size < 2 -> null
                else -> group.copy(
                    uris = kept,
                    coverUri = group.coverUri?.takeIf { it in kept }
                        ?: kept.firstOrNull()
                )
            }
        }
    }
    val profileFile = profileImageFile(context).takeIf { it.isFile }
    if (profileFile == null) return groups
    return groups.map { group ->
        if (group.profile) {
            group.copy(coverUri = android.net.Uri.fromFile(profileFile).toString())
        } else {
            group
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
            if (parts.size < 8) return@forEachLine
            result[parts[0]] = PhotoAnalysis(
                aesthetic = parts[1].toFloatOrNull() ?: 0f,
                sharpness = parts[2].toFloatOrNull() ?: 0f,
                exposure = parts[3].toFloatOrNull() ?: 0f,
                topCalm = parts[4].toFloatOrNull() ?: 0f,
                faceCenterY = parts[5].toFloatOrNull() ?: -1f,
                perceptualHash = parts[6].toLongOrNull() ?: 0L,
                exactHash = parts[7],
                screenScore = parts.getOrNull(8)?.toFloatOrNull() ?: -1f,
                textScore = parts.getOrNull(9)?.toFloatOrNull() ?: -1f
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
                        value.perceptualHash + "|" + value.exactHash + "|" +
                        value.screenScore + "|" + value.textScore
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

fun clusterPeople(
    embeddings: Map<String, List<FloatArray>>,
    identities: List<PersonIdentity> = emptyList(),
    unnamedExclusions: Map<String, List<FloatArray>> = emptyMap(),
    identityExclusions: Map<String, Set<String>> = emptyMap()
): List<PersonGroup> {
    class Cluster(
        var centroid: FloatArray,
        val uris: MutableSet<String>,
        val members: MutableList<Pair<String, FloatArray>>
    ) {
        val sum: FloatArray = FloatArray(centroid.size)
    }
    fun dot(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        for (i in 0 until min(a.size, b.size)) sum += a[i] * b[i]
        return sum
    }
    fun normalized(values: FloatArray): FloatArray {
        var norm = 0f
        for (value in values) norm += value * value
        norm = sqrt(norm)
        if (norm <= 0f) return values.copyOf()
        return FloatArray(values.size) { values[it] / norm }
    }
    fun addMember(cluster: Cluster, uri: String, embedding: FloatArray) {
        cluster.members += uri to embedding
        for (i in cluster.sum.indices) cluster.sum[i] += embedding[i]
        cluster.centroid = normalized(cluster.sum)
    }
    fun sampledMembers(cluster: Cluster): List<Pair<String, FloatArray>> {
        val members = cluster.members
        if (members.size <= 48) return members
        val stride = members.size / 48.0
        return List(48) { members[(it * stride).toInt()] }
    }
    fun clusterNearestScore(cluster: Cluster, embedding: FloatArray): Float =
        sampledMembers(cluster).maxOfOrNull { dot(embedding, it.second) } ?: -1f
    val unique = mutableListOf<Pair<String, FloatArray>>()
    for ((uri, list) in embeddings.entries.sortedBy { it.key }) {
        for (embedding in list) {
            if (embedding.size < 512) continue
            val normalizedEmbedding = normalized(embedding.copyOf())
            val duplicate = unique.any { (otherUri, other) ->
                otherUri == uri && dot(normalizedEmbedding, other) > 0.98f
            }
            if (!duplicate) unique += uri to normalizedEmbedding
        }
    }
    val normalizedIdentities = identities.mapNotNull { identity ->
        val seeds = identity.embeddings
            .filter { it.size >= 512 }
            .map { normalized(it.copyOf()) }
        if (seeds.isEmpty() || identity.name.isBlank()) null else identity to seeds
    }
    val identityUris = normalizedIdentities.map { (identity, _) ->
        identity.seedUris.toMutableSet()
    }
    val identityBestScore = normalizedIdentities.map { mutableMapOf<String, Float>() }
    val remaining = mutableListOf<Pair<String, FloatArray>>()
    val identityCentroids = normalizedIdentities.map { entry ->
        val sum = FloatArray(entry.second.first().size)
        for (seed in entry.second) for (i in sum.indices) sum[i] += seed[i]
        normalized(sum)
    }
    for ((uri, embedding) in unique) {
        var bestIndex = -1
        var bestScore = 0.48f
        var secondScore = -1f
        for ((index, entry) in normalizedIdentities.withIndex()) {
            val seedScores = entry.second.map { seed -> dot(embedding, seed) }
                .sortedDescending()
            val topMean = seedScores.take(2).average().toFloat()
            val score = 0.55f * dot(embedding, identityCentroids[index]) +
                0.45f * topMean
            if (score > bestScore) {
                if (bestIndex >= 0) secondScore = max(secondScore, bestScore)
                bestScore = score
                bestIndex = index
            } else if (score > secondScore) {
                secondScore = score
            }
        }
        if (bestIndex >= 0 && secondScore > 0.40f &&
            bestScore - secondScore < 0.04f
        ) {
            bestIndex = -1
        }
        if (bestIndex >= 0) {
            identityUris[bestIndex] += uri
            val scores = identityBestScore[bestIndex]
            scores[uri] = max(scores[uri] ?: 0f, bestScore)
        } else {
            remaining += uri to embedding
        }
    }
    val clusters = mutableListOf<Cluster>()
    for ((uri, embedding) in remaining) {
        var best: Cluster? = null
        var bestScore = 0.45f
        var secondScore = -1f
        for (cluster in clusters) {
            val centroidScore = dot(embedding, cluster.centroid)
            val nearestScore = clusterNearestScore(cluster, embedding)
            val score = centroidScore * 0.72f + nearestScore * 0.28f
            if (score > bestScore) {
                if (best != null) secondScore = max(secondScore, bestScore)
                bestScore = score
                best = cluster
            } else if (score > secondScore) {
                secondScore = score
            }
        }
        if (best != null && secondScore > 0.43f &&
            bestScore - secondScore < 0.025f
        ) {
            best = null
        }
        if (best != null &&
            clusterNearestScore(best, embedding) < 0.42f
        ) {
            best = null
        }
        if (best == null) {
            val created = Cluster(
                embedding.copyOf(), mutableSetOf(uri), mutableListOf()
            )
            addMember(created, uri, embedding)
            clusters += created
        } else {
            best.uris += uri
            val nearDuplicate = sampledMembers(best).any { dot(embedding, it.second) > 0.98f }
            if (!nearDuplicate) {
                addMember(best, uri, embedding)
            }
        }
    }
    var merged = true
    while (merged && clusters.size > 1) {
        merged = false
        var bestPair: Pair<Int, Int>? = null
        var bestScore = 0.50f
        for (i in clusters.indices) {
            for (j in i + 1 until clusters.size) {
                val score = dot(clusters[i].centroid, clusters[j].centroid)
                if (score > bestScore) {
                    val left = clusters[i].members.take(40)
                    val right = clusters[j].members.take(40)
                    var cross = 0f
                    for (a in left) for (b in right) cross += dot(a.second, b.second)
                    cross /= max(1, left.size * right.size)
                    if (cross >= 0.42f) {
                        bestScore = score
                        bestPair = i to j
                    }
                }
            }
        }
        val pair = bestPair
        if (pair != null) {
            val target = clusters[pair.first]
            val source = clusters[pair.second]
            target.uris += source.uris
            for (member in source.members) {
                if (sampledMembers(target).none { dot(member.second, it.second) > 0.98f }) {
                    addMember(target, member.first, member.second)
                }
            }
            clusters.removeAt(pair.second)
            merged = true
        }
    }
    if (clusters.size > 1) {
        repeat(2) {
            val reassigned = clusters.map { mutableListOf<Pair<String, FloatArray>>() }
            for ((uri, embedding) in remaining) {
                var bestIndex = -1
                var bestScore = 0.45f
                var secondScore = -1f
                for ((index, cluster) in clusters.withIndex()) {
                    val centroidScore = dot(embedding, cluster.centroid)
                    val nearestScore = clusterNearestScore(cluster, embedding)
                    val score = centroidScore * 0.72f + nearestScore * 0.28f
                    if (score > bestScore) {
                        if (bestIndex >= 0) secondScore = max(secondScore, bestScore)
                        bestScore = score
                        bestIndex = index
                    } else if (score > secondScore) {
                        secondScore = score
                    }
                }
                if (bestIndex >= 0 && secondScore > 0.43f &&
                    bestScore - secondScore < 0.025f
                ) {
                    bestIndex = -1
                }
                if (bestIndex >= 0) reassigned[bestIndex] += uri to embedding
            }
            for ((index, cluster) in clusters.withIndex()) {
                cluster.uris.clear()
                cluster.uris += reassigned[index].map { it.first }
                if (reassigned[index].isNotEmpty()) {
                    cluster.members.clear()
                    cluster.sum.fill(0f)
                    for (member in reassigned[index]) {
                        if (sampledMembers(cluster).none {
                                dot(member.second, it.second) > 0.98f
                            }
                        ) {
                            addMember(cluster, member.first, member.second)
                        }
                    }
                }
            }
            clusters.removeAll { it.uris.isEmpty() }
            if (clusters.size <= 1) return@repeat
        }
    }
    for ((uri, excludedEmbeddings) in unnamedExclusions) {
        val candidates = clusters.filter { uri in it.uris }
        if (candidates.isEmpty()) continue
        val target = candidates.maxByOrNull { cluster ->
            excludedEmbeddings
                .filter { it.size >= 512 }
                .maxOfOrNull { dot(normalized(it.copyOf()), cluster.centroid) } ?: -1f
        }
        target?.uris?.remove(uri)
    }
    clusters.removeAll { it.uris.isEmpty() }
    data class GroupCandidate(
        val identityIndex: Int?,
        val clusterIndex: Int?,
        val score: Float
    )
    val embeddingsByUri = unique.groupBy({ it.first }, { it.second })
    val candidatesByUri = mutableMapOf<String, MutableList<GroupCandidate>>()
    identityUris.forEachIndexed { index, uris ->
        val excluded = identityExclusions[
            normalizedIdentities[index].first.name.lowercase()
        ].orEmpty()
        for (uri in uris) {
            if (uri in excluded) continue
            val score = if (uri in normalizedIdentities[index].first.seedUris) {
                1f
            } else {
                identityBestScore[index][uri] ?: 0f
            }
            candidatesByUri.getOrPut(uri) { mutableListOf() } +=
                GroupCandidate(index, null, score)
        }
    }
    clusters.forEachIndexed { index, cluster ->
        for (uri in cluster.uris) {
            val score = (embeddingsByUri[uri]?.maxOfOrNull {
                dot(it, cluster.centroid)
            } ?: 0f) + min(cluster.uris.size, 50) * 0.0006f
            candidatesByUri.getOrPut(uri) { mutableListOf() } +=
                GroupCandidate(null, index, score)
        }
    }
    for (candidates in candidatesByUri.values) {
        candidates.sortWith(
            compareByDescending<GroupCandidate> { it.identityIndex != null }
                .thenByDescending { it.score }
        )
    }
    val chosenIndexByUri = candidatesByUri.keys.associateWith { 0 }.toMutableMap()
    fun chosenCandidate(uri: String): GroupCandidate? {
        val candidates = candidatesByUri[uri] ?: return null
        return candidates.getOrNull(chosenIndexByUri[uri] ?: 0)
    }
    var guard = candidatesByUri.values.sumOf { it.size } + clusters.size + 1
    while (guard-- > 0) {
        val clusterCounts = mutableMapOf<Int, Int>()
        for (uri in candidatesByUri.keys) {
            val clusterIndex = chosenCandidate(uri)?.clusterIndex ?: continue
            clusterCounts[clusterIndex] = (clusterCounts[clusterIndex] ?: 0) + 1
        }
        val singletonUri = candidatesByUri.keys.firstOrNull { uri ->
            val candidate = chosenCandidate(uri)
            candidate?.clusterIndex != null &&
                clusterCounts[candidate.clusterIndex] == 1 &&
                (chosenIndexByUri[uri] ?: 0) + 1 < (candidatesByUri[uri]?.size ?: 0)
        } ?: break
        chosenIndexByUri[singletonUri] = (chosenIndexByUri[singletonUri] ?: 0) + 1
    }
    val finalIdentityUris = normalizedIdentities.map { mutableSetOf<String>() }
    val finalClusterUris = clusters.map { mutableSetOf<String>() }
    for (uri in candidatesByUri.keys) {
        val candidate = chosenCandidate(uri) ?: continue
        if (candidate.identityIndex != null) {
            finalIdentityUris[candidate.identityIndex] += uri
        } else if (candidate.clusterIndex != null) {
            finalClusterUris[candidate.clusterIndex] += uri
        }
    }
    val hasProfile = normalizedIdentities.any { it.first.profile }
    val groups = clusters.indices
        .filter { finalClusterUris[it].size >= 2 }
        .sortedByDescending { finalClusterUris[it].size }
        .mapIndexed { index, clusterIndex ->
            val cluster = clusters[clusterIndex]
            val uris = finalClusterUris[clusterIndex]
            PersonGroup(
                index + if (hasProfile) 1 else 0,
                uris.toSet(),
                cluster.members
                    .filter { it.first in uris }
                    .maxByOrNull { dot(it.second, cluster.centroid) }?.first
                    ?: uris.firstOrNull()
            )
        }
    val identityGroups = normalizedIdentities.mapIndexed { index, entry ->
        val identity = entry.first
        val uris = finalIdentityUris[index]
        PersonGroup(
            id = identity.id,
            uris = uris.toSet(),
            coverUri = identity.coverUri?.takeIf { it in uris }
                ?: identityBestScore[index]
                    .filterKeys { it in uris }
                    .maxByOrNull { it.value }?.key
                ?: identity.seedUris.firstOrNull { it in uris }
                ?: uris.firstOrNull(),
            name = identity.name,
            profile = identity.profile
        )
    }
    val profileGroups = identityGroups.filter { it.profile }
    val namedGroups = identityGroups.filter { !it.profile }
        .sortedByDescending { it.uris.size }
    return profileGroups + namedGroups + groups
}

fun resetPeoplePetsData(context: Context) {
    val prefs = context.getSharedPreferences(INSIGHTS_PREFS, Context.MODE_PRIVATE)
    val keptStages = prefs.getStringSet("stage_scanned", emptySet()).orEmpty()
        .filterNot {
            it.startsWith("people@") || it.startsWith("animal@") ||
                it.startsWith("face_embedding@") || it.startsWith("qr@")
        }.toSet()
    prefs.edit()
        .remove("people").remove("pets").remove("face_scanned")
        .remove("completed_signature").remove("completed_until")
        .remove("people_manual").remove("pets_manual")
        .remove("person_manual_assignments")
        .putStringSet("stage_scanned", keptStages).commit()
    runCatching { embeddingsFile(context).delete() }
    runCatching { personGroupsCacheFile(context).delete() }
    synchronized(personGroupsLock) { personGroupsMemoryCache.clear() }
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
    placeFailed: Map<String, Pair<Int, Long>> = emptyMap(),
    stageScanned: Set<String> = emptySet()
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
        .putStringSet("stage_scanned", stageScanned)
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
    if (looksLikeScreenshotMetadata(item)) return false
    val text = (displayMolaName(item.name) + " " + item.album).lowercase()
    val tokens = text.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }.toSet()
    return PET_KEYWORDS.any { it in tokens } ||
        text.contains("my cat") || text.contains("my dog") ||
        text.contains("kucingku") || text.contains("anjingku")
}

private fun decodeSmallBitmap(
    context: Context,
    item: MediaItem,
    longSideLimit: Int = INDEXING_DETAIL_LONG_SIDE
): Bitmap? {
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
    while (max(sourceWidth, sourceHeight) / (sample * 2) >= longSideLimit) {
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
    if (longSide <= longSideLimit) return decoded
    val scale = longSideLimit.toFloat() / longSide
    val targetWidth = max(1, (decoded.width * scale).toInt())
    val targetHeight = max(1, (decoded.height * scale).toInt())
    val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
    if (decoded != scaled && !decoded.isRecycled) decoded.recycle()
    return scaled
}

private const val INDEXING_THUMB_LONG_SIDE = 640
private const val INDEXING_DETAIL_LONG_SIDE = 1280

private fun decodeIndexingBitmap(context: Context, item: MediaItem): Bitmap? {
    val sourceLongSide = max(item.widthPx, item.heightPx)
    if (item.widthPx <= 0 || item.heightPx <= 0 ||
        sourceLongSide <= INDEXING_THUMB_LONG_SIDE
    ) {
        return decodeSmallBitmap(context, item, INDEXING_THUMB_LONG_SIDE)
    }
    val requestSize = if (item.widthPx >= item.heightPx) {
        Size(
            INDEXING_THUMB_LONG_SIDE,
            max(1, INDEXING_THUMB_LONG_SIDE * item.heightPx / item.widthPx)
        )
    } else {
        Size(
            max(1, INDEXING_THUMB_LONG_SIDE * item.widthPx / item.heightPx),
            INDEXING_THUMB_LONG_SIDE
        )
    }
    var thumbnail = runCatching {
        context.contentResolver.loadThumbnail(item.uri, requestSize, null)
    }.getOrNull()
    if (thumbnail != null && thumbnail.config == Bitmap.Config.HARDWARE) {
        val copied = runCatching {
            thumbnail.copy(Bitmap.Config.ARGB_8888, false)
        }.getOrNull()
        thumbnail.recycle()
        thumbnail = copied
    }
    if (thumbnail == null) {
        return decodeSmallBitmap(context, item, INDEXING_THUMB_LONG_SIDE)
    }
    val thumbLongSide = max(thumbnail.width, thumbnail.height)
    val sourceAspect = item.widthPx.toFloat() / item.heightPx
    val thumbAspect = thumbnail.width.toFloat() / max(1, thumbnail.height)
    if (thumbLongSide < 384 || abs(thumbAspect - sourceAspect) / sourceAspect > 0.03f) {
        thumbnail.recycle()
        return decodeSmallBitmap(context, item, INDEXING_THUMB_LONG_SIDE)
    }
    if (thumbLongSide <= INDEXING_THUMB_LONG_SIDE + 80) return thumbnail
    val scale = INDEXING_THUMB_LONG_SIDE.toFloat() / thumbLongSide
    val scaled = Bitmap.createScaledBitmap(
        thumbnail,
        max(1, (thumbnail.width * scale).toInt()),
        max(1, (thumbnail.height * scale).toInt()),
        true
    )
    if (scaled != thumbnail) thumbnail.recycle()
    return scaled
}

private val PET_LABELS = setOf("cat", "dog", "kitten", "puppy")

private val ANIMAL_LABEL_THRESHOLDS = mapOf(
    "cat" to 0.50f, "dog" to 0.50f, "kitten" to 0.50f, "puppy" to 0.50f,
    "pet" to 0.58f, "himalayan" to 0.52f, "ragdoll" to 0.52f,
    "pixie-bob" to 0.52f, "sphynx" to 0.52f, "dalmatian" to 0.52f,
    "shikoku" to 0.52f, "basset hound" to 0.52f, "cairn terrier" to 0.52f,
    "shetland sheepdog" to 0.52f, "cavalier" to 0.55f,
    "bird" to 0.58f, "bear" to 0.58f, "cattle" to 0.58f, "horse" to 0.58f,
    "penguin" to 0.58f, "duck" to 0.58f, "turtle" to 0.58f,
    "crocodile" to 0.58f, "gerbil" to 0.58f, "bull" to 0.60f,
    "waterfowl" to 0.60f, "seal" to 0.60f, "pomacentridae" to 0.60f,
    "butterfly" to 0.62f, "insect" to 0.65f
)

private val FICTION_LABELS = setOf(
    "comics", "fiction", "superhero", "supervillain", "superman",
    "cartoon", "animation", "anime", "illustration", "drawing",
    "painting", "sketch"
)

private val PERSON_SUPPORT_LABELS = setOf(
    "smile", "hair", "skin", "dude", "crew", "team", "crowd", "baby",
    "grandparent", "model", "singer", "musician", "standing", "sitting",
    "dance", "eating", "swimming", "running", "beard", "moustache",
    "bangs", "eyelash", "mouth", "ear", "hand", "glasses"
)

private val SCREEN_LABELS = mapOf(
    "screenshot" to 0.78f, "web page" to 0.72f, "icon" to 0.62f,
    "menu" to 0.58f, "presentation" to 0.62f, "receipt" to 0.66f,
    "newspaper" to 0.66f, "news" to 0.58f, "paper" to 0.58f,
    "whiteboard" to 0.62f, "blackboard" to 0.62f
)

private fun mergeLabels(
    target: MutableMap<String, Float>,
    labels: List<com.google.mlkit.vision.label.ImageLabel>
) {
    for (label in labels) {
        val key = label.text.lowercase()
        target[key] = max(target[key] ?: 0f, label.confidence)
    }
}

private fun cropRegion(
    source: Bitmap,
    leftFraction: Float,
    topFraction: Float,
    rightFraction: Float,
    bottomFraction: Float
): Pair<Bitmap, RectF> {
    val left = (source.width * leftFraction).toInt().coerceIn(0, source.width - 1)
    val top = (source.height * topFraction).toInt().coerceIn(0, source.height - 1)
    val right = (source.width * rightFraction).toInt().coerceIn(left + 1, source.width)
    val bottom = (source.height * bottomFraction).toInt().coerceIn(top + 1, source.height)
    val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
    return crop to RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
}

private fun squareCrop(source: Bitmap, vertical: Float): Pair<Bitmap, RectF> {
    val side = min(source.width, source.height)
    val left = (source.width - side) / 2
    val top = ((source.height - side) * vertical).toInt().coerceIn(0, source.height - side)
    val crop = Bitmap.createBitmap(source, left, top, side, side)
    return crop to RectF(left.toFloat(), top.toFloat(), (left + side).toFloat(), (top + side).toFloat())
}

private fun enhancedBitmap(source: Bitmap): Bitmap {
    val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val saturation = ColorMatrix().apply { setSaturation(1.42f) }
    val contrast = ColorMatrix(
        floatArrayOf(
            1.18f, 0f, 0f, 0f, -23f,
            0f, 1.18f, 0f, 0f, -23f,
            0f, 0f, 1.18f, 0f, -23f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    contrast.postConcat(saturation)
    Canvas(output).drawBitmap(
        source, 0f, 0f,
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(contrast)
        }
    )
    return output
}

private fun plausibleFace(face: DetectedFace, bitmap: Bitmap, strict: Boolean): Boolean {
    val width = face.box.width()
    val height = face.box.height()
    if (width < 18f || height < 18f) return false
    val aspect = width / max(1f, height)
    if (aspect !in 0.48f..1.75f) return false
    val areaRatio = width * height / max(1f, bitmap.width.toFloat() * bitmap.height)
    if (areaRatio !in 0.0015f..0.72f) return false
    if (face.box.centerX() !in -width * 0.25f..bitmap.width + width * 0.25f) return false
    if (face.box.centerY() !in -height * 0.25f..bitmap.height + height * 0.25f) return false
    val landmarks = face.landmarks
    if (strict && landmarks != null && landmarks.size >= 10) {
        val eyeLeftX = landmarks[0]
        val eyeLeftY = landmarks[1]
        val eyeRightX = landmarks[2]
        val eyeRightY = landmarks[3]
        val noseX = landmarks[4]
        val noseY = landmarks[5]
        val mouthY = (landmarks[7] + landmarks[9]) / 2f
        if (abs(eyeLeftY - eyeRightY) > height * 0.28f) return false
        if (abs(eyeRightX - eyeLeftX) !in width * 0.14f..width * 0.88f) return false
        if (noseY < min(eyeLeftY, eyeRightY) - height * 0.12f) return false
        if (mouthY < noseY - height * 0.10f) return false
        if (noseX !in face.box.left - width * 0.18f..face.box.right + width * 0.18f) return false
    }
    return true
}

private fun mapFace(face: DetectedFace, region: RectF): DetectedFace {
    val landmarks = face.landmarks?.copyOf()
    if (landmarks != null) {
        for (index in 0 until 5) {
            landmarks[index * 2] += region.left
            landmarks[index * 2 + 1] += region.top
        }
    }
    return DetectedFace(
        RectF(
            face.box.left + region.left, face.box.top + region.top,
            face.box.right + region.left, face.box.bottom + region.top
        ),
        face.score,
        landmarks
    )
}

private fun mapObject(item: DetectedObject, region: RectF): DetectedObject =
    DetectedObject(
        RectF(
            item.box.left + region.left, item.box.top + region.top,
            item.box.right + region.left, item.box.bottom + region.top
        ),
        item.score,
        item.classId
    )

private data class VisionResult(
    val hasFace: Boolean,
    val isPet: Boolean,
    val embeddings: List<FloatArray>,
    val analysis: PhotoAnalysis? = null,
    val photoEmbedding: FloatArray? = null,
    val ocrText: String? = null,
    val decodeFailed: Boolean = false
)

private fun builtInIndexingVerdict(
    item: MediaItem,
    labels: Map<String, Float>,
    visualScores: Pair<Float, Float>
): IndexingVerdict {
    val fictionScore = FICTION_LABELS.maxOfOrNull { labels[it] ?: 0f } ?: 0f
    val personScore = max(labels["person"] ?: 0f, labels["selfie"] ?: 0f)
    val animalScore = ANIMAL_LABEL_THRESHOLDS.keys
        .maxOfOrNull { labels[it] ?: 0f } ?: 0f
    val strongAnimal = ANIMAL_LABEL_THRESHOLDS.any { (name, threshold) ->
        (labels[name] ?: 0f) >= max(threshold + 0.18f, 0.78f)
    }
    val screenLabelScore = SCREEN_LABELS.entries.maxOfOrNull { (name, floor) ->
        val confidence = labels[name] ?: 0f
        if (confidence >= 0.55f) max(floor, confidence) else 0f
    } ?: 0f
    val screenScore = max(visualScores.first, screenLabelScore)
    val screenshotMetadata = looksLikeScreenshotMetadata(item)
    val toyScore = maxOf(
        labels["stuffed toy"] ?: 0f,
        labels["plush"] ?: 0f,
        labels["toy"] ?: 0f
    )
    val statueScore = labels["statue"] ?: 0f
    val documentScore = maxOf(
        labels["document"] ?: 0f,
        labels["paper"] ?: 0f,
        labels["receipt"] ?: 0f,
        labels["newspaper"] ?: 0f
    )
    val nonLiving = fictionScore >= 0.45f || screenScore >= 0.62f ||
        toyScore >= 0.68f || statueScore >= 0.68f
    return IndexingVerdict(
        realPerson = !nonLiving &&
            ((labels["person"] ?: 0f) >= 0.72f ||
                (labels["selfie"] ?: 0f) >= 0.68f),
        realAnimal = !nonLiving && strongAnimal,
        anime = fictionScore >= 0.60f,
        screenshot = screenScore >= 0.68f ||
            (screenshotMetadata && screenScore >= 0.55f),
        illustration = fictionScore >= 0.52f,
        toy = toyScore >= 0.68f,
        statue = statueScore >= 0.68f,
        document = documentScore >= 0.78f,
        animalScore = animalScore,
        personScore = personScore,
        animeScore = fictionScore,
        screenScore = screenScore
    )
}

private suspend fun detectVision(
    context: Context,
    item: MediaItem,
    faceDetector: com.google.mlkit.vision.face.FaceDetector,
    labeler: com.google.mlkit.vision.label.ImageLabeler,
    embedder: PhotoEmbedder? = null,
    nima: NimaAesthetic? = null,
    wantAnalysis: Boolean = false,
    textRecognizer: com.google.mlkit.vision.text.TextRecognizer? = null,
    wantOcr: Boolean = false,
    cachedOcrText: String = ""
): VisionResult {
    val bitmap = decodeIndexingBitmap(context, item)
        ?: return VisionResult(false, false, emptyList(), decodeFailed = true)
    var detailBitmap: Bitmap? = null
    fun loadDetailBitmap(): Bitmap? {
        if (detailBitmap == null &&
            max(item.widthPx, item.heightPx) > INDEXING_THUMB_LONG_SIDE + 80
        ) {
            detailBitmap = decodeSmallBitmap(context, item, INDEXING_DETAIL_LONG_SIDE)
        }
        return detailBitmap
    }
    try {
        val image = InputImage.fromBitmap(bitmap, 0)
        val labels = mutableMapOf<String, Float>()
        mergeLabels(
            labels,
            runCatching { labeler.process(image).awaitTask() }.getOrDefault(emptyList())
        )
        val visualScores = screenAndTextScores(bitmap)
        val ocrText = if (wantOcr) {
            var mlKitText = if (textRecognizer != null) {
                runCatching { recognizeBitmapText(textRecognizer, bitmap) }.getOrDefault("")
            } else {
                ""
            }
            val thumbWords = mlKitText.split(Regex("\\s+")).count { it.length >= 2 }
            if (textRecognizer != null &&
                (visualScores.second >= 0.20f || visualScores.first >= 0.30f ||
                    thumbWords >= 1)
            ) {
                val detail = loadDetailBitmap()
                if (detail != null) {
                    val detailText = runCatching {
                        recognizeBitmapText(textRecognizer, detail)
                    }.getOrDefault("")
                    mlKitText = mergeOcrText(detailText, mlKitText)
                }
            }
            val qwenText = if (embedder != null) {
                runCatching { embedder.ocrText(bitmap) }.getOrDefault("")
            } else {
                ""
            }
            mergeOcrText(mlKitText, qwenText)
        } else {
            cachedOcrText
        }
        val verdict = embedder?.verdict(bitmap)
            ?: if (isMolaLighterIndexEnabled(context)) {
                builtInIndexingVerdict(item, labels, visualScores)
            } else {
                throw IllegalStateException("Indexing verdict unavailable")
            }
        val clipEmbedding = if (embedder != null && embedder.hasClip) {
            runCatching { embedder.embed(bitmap) }.getOrNull()
        } else {
            null
        }
        val clipScores = if (clipEmbedding != null && embedder != null) {
            runCatching { embedder.clipScores(clipEmbedding) }.getOrNull()
        } else {
            null
        }
        fun clipScore(name: String): Float = clipScores?.get(name) ?: -1f
        val clipScreen = max(clipScore("screenshot"), clipScore("document"))
        val clipPhoto = maxOf(
            clipScore("real_person"), clipScore("real_animal"),
            clipScore("food"), clipScore("landscape"),
            clipScore("anime"), clipScore("illustration"),
            clipScore("toy"), clipScore("statue")
        )
        val clipAnime = max(clipScore("anime"), clipScore("illustration"))
        var screenScore = if (verdict != null) {
            max(
                visualScores.first * 0.45f + verdict.screenScore * 0.55f,
                if (verdict.screenScore >= 0.62f) verdict.screenScore else 0f
            )
        } else {
            visualScores.first
        }
        val screenLabelScore = SCREEN_LABELS.entries.maxOfOrNull { (name, floor) ->
            val confidence = labels[name] ?: 0f
            if (confidence >= 0.55f) max(floor, confidence) else 0f
        } ?: 0f
        if (screenLabelScore > 0f && screenScore >= 0.34f) {
            screenScore = max(screenScore, screenLabelScore)
        }
        val ocrWords = ocrText.split(Regex("\\s+")).count { it.length >= 2 }
        if ((ocrWords >= 18 || ocrText.length >= 140) && screenScore >= 0.32f) {
            screenScore = max(screenScore, 0.76f)
        } else if (ocrWords >= 9 && screenScore >= 0.38f) {
            screenScore = max(screenScore, 0.64f)
        }
        if (clipScores != null && clipScreen > clipPhoto + 0.035f && screenScore >= 0.30f) {
            screenScore = max(screenScore, 0.72f)
        } else if (clipScores != null && clipScreen > clipPhoto + 0.055f && screenScore >= 0.22f) {
            screenScore = max(screenScore, 0.64f)
        }
        val screenshotMetadata = looksLikeScreenshotMetadata(item)
        val screenUi = screenScore >= 0.62f ||
            (screenshotMetadata && screenScore >= 0.50f) ||
            (screenLabelScore >= 0.72f && screenScore >= 0.44f)
        if (screenUi) {
            var analysis: PhotoAnalysis? = null
            var photoEmbedding: FloatArray? = null
            if (wantAnalysis) {
                val analyzed = analyzeBitmap(
                    bitmap, emptyList(), embedder, nima, visualScores,
                    precomputedEmbedding = clipEmbedding
                )
                analysis = analyzed.first.copy(
                    faceCenterY = -1f,
                    exactHash = exactFileHash(context, item),
                    screenScore = screenScore,
                    textScore = max(visualScores.second, min(1f, ocrWords / 22f))
                )
                photoEmbedding = (clipEmbedding ?: analyzed.second)?.let { reduceEmbedding(it) }
            }
            return VisionResult(
                false, false, emptyList(), analysis, photoEmbedding,
                if (wantOcr) ocrText else null
            )
        }

        val faces = mutableListOf<DetectedFace>()
        fun addFace(face: DetectedFace, strict: Boolean = false) {
            if (!plausibleFace(face, bitmap, strict)) return
            val duplicate = faces.any { existing ->
                val overlap = RectF()
                overlap.setIntersect(existing.box, face.box) &&
                    overlap.width() * overlap.height() >
                    0.30f * min(
                        existing.box.width() * existing.box.height(),
                        face.box.width() * face.box.height()
                    )
            }
            if (!duplicate) faces += face
        }
        val mlFaces = runCatching { faceDetector.process(image).awaitTask() }
            .getOrDefault(emptyList())
        for (face in mlFaces) {
            val box = face.boundingBox ?: continue
            addFace(DetectedFace(RectF(box), 0.82f, mlKitLandmarks(face)))
        }

        val objects = verdict?.objects.orEmpty().toMutableList()
        fun hasPersonObject(): Boolean = objects.any {
            it.classId == 0 && it.score >= 0.45f &&
                it.box.width() * it.box.height() >= bitmap.width * bitmap.height * 0.008f
        }
        fun hasAnimalObject(): Boolean = objects.any {
            it.classId in 14..23 &&
                it.score >= (if (it.classId in 15..16) 0.38f else 0.45f) &&
                it.box.width() * it.box.height() >= bitmap.width * bitmap.height * 0.003f
        }
        val labelHint = (labels["person"] ?: 0f) >= 0.38f ||
            (labels["selfie"] ?: 0f) >= 0.38f ||
            PERSON_SUPPORT_LABELS.any { (labels[it] ?: 0f) >= 0.42f } ||
            ANIMAL_LABEL_THRESHOLDS.keys.any { (labels[it] ?: 0f) >= 0.38f }
        val objectHint = objects.any {
            (it.classId == 0 && it.score >= 0.32f) ||
                (it.classId in 14..23 && it.score >= 0.28f)
        }
        val subjectHint = labelHint || objectHint
        val personHint = (labels["person"] ?: 0f) >= 0.38f ||
            (labels["selfie"] ?: 0f) >= 0.38f ||
            PERSON_SUPPORT_LABELS.any { (labels[it] ?: 0f) >= 0.42f } ||
            objects.any { it.classId == 0 && it.score >= 0.32f }
        val aspectRatio = bitmap.width.toFloat() / max(1, bitmap.height)

        val faceHint = personHint || hasPersonObject()
        if (faces.isEmpty() && faceHint) {
            val enhanced = enhancedBitmap(bitmap)
            try {
                if (faces.isEmpty()) {
                    val enhancedFaces = runCatching {
                        faceDetector.process(InputImage.fromBitmap(enhanced, 0)).awaitTask()
                    }.getOrDefault(emptyList())
                    for (face in enhancedFaces) {
                        val box = face.boundingBox ?: continue
                        addFace(DetectedFace(RectF(box), 0.76f, mlKitLandmarks(face)))
                    }
                }
            } finally {
                enhanced.recycle()
            }
        }
        if (faces.isEmpty() && faceHint && bitmap.height > bitmap.width) {
            for (vertical in listOf(0f, 0.5f)) {
                val crop = squareCrop(bitmap, vertical)
                try {
                    if (faces.isEmpty()) {
                        val cropFaces = runCatching {
                            faceDetector.process(InputImage.fromBitmap(crop.first, 0)).awaitTask()
                        }.getOrDefault(emptyList())
                        for (face in cropFaces) {
                            val box = face.boundingBox ?: continue
                            addFace(
                                mapFace(
                                    DetectedFace(RectF(box), 0.76f, mlKitLandmarks(face)),
                                    crop.second
                                )
                            )
                        }
                    }
                } finally {
                    if (crop.first != bitmap) crop.first.recycle()
                }
                if (faces.isNotEmpty()) break
            }
        }
        if (faces.isEmpty() && faceHint) {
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
                                    val tileLandmarks = mlKitLandmarks(face)?.let { points ->
                                        FloatArray(points.size) { index ->
                                            if (index % 2 == 0) {
                                                left + points[index] / 2f
                                            } else {
                                                top + points[index] / 2f
                                            }
                                        }
                                    }
                                    addFace(
                                        DetectedFace(
                                            RectF(
                                                left + box.left / 2f, top + box.top / 2f,
                                                left + box.right / 2f, top + box.bottom / 2f
                                            ), 0.75f, tileLandmarks
                                        )
                                    )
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

        val personObjectCount = objects.count {
            it.classId == 0 && it.score >= 0.45f
        }
        if (faceHint && (faces.isEmpty() || personObjectCount > faces.size ||
                faces.any { it.box.width() < 56f || it.box.height() < 56f })
        ) {
            val detail = loadDetailBitmap()
            if (detail != null) {
                val scaleX = bitmap.width.toFloat() / max(1, detail.width)
                val scaleY = bitmap.height.toFloat() / max(1, detail.height)
                val detailFaces = runCatching {
                    faceDetector.process(InputImage.fromBitmap(detail, 0)).awaitTask()
                }.getOrDefault(emptyList())
                for (face in detailFaces) {
                    val box = face.boundingBox ?: continue
                    val landmarks = mlKitLandmarks(face)?.let { points ->
                        FloatArray(points.size) { index ->
                            if (index % 2 == 0) points[index] * scaleX
                            else points[index] * scaleY
                        }
                    }
                    addFace(
                        DetectedFace(
                            RectF(
                                box.left * scaleX, box.top * scaleY,
                                box.right * scaleX, box.bottom * scaleY
                            ), 0.80f, landmarks
                        )
                    )
                }
            }
        }
        if ((faces.isEmpty() || !hasAnimalObject()) && subjectHint) {
            val center = squareCrop(bitmap, 0.5f)
            try {
                mergeLabels(
                    labels,
                    runCatching {
                        labeler.process(InputImage.fromBitmap(center.first, 0)).awaitTask()
                    }.getOrDefault(emptyList())
                )
            } finally {
                if (center.first != bitmap) center.first.recycle()
            }
        }
        if (faces.isEmpty() && subjectHint && bitmap.height > bitmap.width) {
            val top = squareCrop(bitmap, 0f)
            try {
                mergeLabels(
                    labels,
                    runCatching {
                        labeler.process(InputImage.fromBitmap(top.first, 0)).awaitTask()
                    }.getOrDefault(emptyList())
                )
            } finally {
                if (top.first != bitmap) top.first.recycle()
            }
        }

        val objectLabelTargets = listOfNotNull(
            objects.filter { it.classId == 0 && it.score >= 0.32f }
                .maxByOrNull { it.score },
            objects.filter { it.classId in 14..23 && it.score >= 0.28f }
                .maxByOrNull { it.score }
        ).distinct()
        for (target in objectLabelTargets) {
            val padX = target.box.width() * 0.16f
            val padY = target.box.height() * 0.16f
            val left = max(0, (target.box.left - padX).toInt())
            val top = max(0, (target.box.top - padY).toInt())
            val right = min(bitmap.width, (target.box.right + padX).toInt())
            val bottom = min(bitmap.height, (target.box.bottom + padY).toInt())
            if (right - left < 48 || bottom - top < 48) continue
            val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
            try {
                mergeLabels(
                    labels,
                    runCatching {
                        labeler.process(InputImage.fromBitmap(crop, 0)).awaitTask()
                    }.getOrDefault(emptyList())
                )
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
        }

        val dedupedObjects = mutableListOf<DetectedObject>()
        for (candidate in objects.sortedByDescending { it.score }) {
            val duplicate = dedupedObjects.any { kept ->
                if (kept.classId != candidate.classId) {
                    false
                } else {
                    val overlap = RectF()
                    if (!overlap.setIntersect(kept.box, candidate.box)) {
                        false
                    } else {
                        val intersection = overlap.width() * overlap.height()
                        val union = kept.box.width() * kept.box.height() +
                            candidate.box.width() * candidate.box.height() - intersection
                        union > 0f && intersection / union > 0.5f
                    }
                }
            }
            if (!duplicate) dedupedObjects += candidate
        }
        objects.clear()
        objects += dedupedObjects

        val fictionLabel = FICTION_LABELS.maxOfOrNull { labels[it] ?: 0f } ?: 0f
        val personSupport = PERSON_SUPPORT_LABELS.maxOfOrNull { labels[it] ?: 0f } ?: 0f
        val toyLabel = max(labels["stuffed toy"] ?: 0f, labels["plush"] ?: 0f)
        val statueLabel = labels["statue"] ?: 0f
        val realPersonEvidence = max(labels["person"] ?: 0f, labels["selfie"] ?: 0f)
        val clipPerson = clipScore("real_person")
        val clipAnimal = clipScore("real_animal")
        val clipReal = max(clipPerson, clipAnimal)
        val clipIllustrated = clipScores != null &&
            clipAnime > clipReal + 0.02f
        val personObject = objects.filter {
            it.classId == 0 && it.score >= 0.48f &&
                it.box.width() * it.box.height() >= bitmap.width * bitmap.height * 0.008f &&
                it.box.width() / max(1f, it.box.height()) in 0.16f..2.4f
        }.maxByOrNull { it.score }
        val clipToyStatue = clipScores != null && faces.isEmpty() && personObject == null &&
            max(clipScore("toy"), clipScore("statue")) > clipReal + 0.025f
        val illustrated = fictionLabel >= 0.68f ||
            (fictionLabel >= 0.52f && realPersonEvidence < 0.62f) ||
            (clipScores == null && fictionLabel >= 0.50f &&
                !(faces.any { it.score >= 0.75f } && realPersonEvidence >= 0.85f)) ||
            clipIllustrated
        val strongRealPerson = faces.any { it.score >= 0.75f } &&
            ((realPersonEvidence >= 0.60f && personObject != null) ||
                (realPersonEvidence >= 0.85f && personSupport >= 0.55f))
        val animalLabelStrong = ANIMAL_LABEL_THRESHOLDS.any { (name, threshold) ->
            (labels[name] ?: 0f) >= threshold
        }
        val strongRealAnimal = (objects.any {
            it.classId in 14..23 && it.score >= 0.55f
        } && animalLabelStrong) || (objects.any {
            it.classId in 14..23 && it.score >= 0.70f
        } && ANIMAL_LABEL_THRESHOLDS.keys.any { (labels[it] ?: 0f) >= 0.45f })
        val animeScore = verdict.animeScore
        val animeSuspicious = animeScore >= 0.28f || fictionLabel >= 0.45f
        val personCandidate = faces.isNotEmpty() || personObject != null ||
            realPersonEvidence >= 0.60f
        val animalObject = objects.filter {
            it.classId in 14..23 && it.score >= 0.38f
        }.maxByOrNull { it.score }
        val animalCandidate = animalObject != null || animalLabelStrong ||
            objects.any { it.classId in 14..23 && it.score >= 0.28f } ||
            ANIMAL_LABEL_THRESHOLDS.keys.any { (labels[it] ?: 0f) >= 0.45f }
        fun subjectAnimeScore(centerX: Float, top: Float, side: Float): Float? {
            val cropSide = min(
                min(bitmap.width, bitmap.height),
                max(48, side.toInt())
            )
            if (cropSide < 48) return null
            val left = (centerX - cropSide / 2f).toInt()
                .coerceIn(0, bitmap.width - cropSide)
            val cropTop = top.toInt().coerceIn(0, bitmap.height - cropSide)
            val crop = Bitmap.createBitmap(bitmap, left, cropTop, cropSide, cropSide)
            try {
                return embedder?.animeScore(crop)
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
        }
        val largestFace = faces.maxByOrNull { it.box.width() * it.box.height() }
        val personCropAnimeScore = if (animeSuspicious && personCandidate) {
            when {
                personObject != null -> {
                    val side = max(
                        personObject.box.width() * 1.5f,
                        personObject.box.height() * 0.55f
                    )
                    subjectAnimeScore(
                        personObject.box.centerX(),
                        personObject.box.top - side * 0.08f,
                        side
                    )
                }
                largestFace != null -> {
                    val side = largestFace.box.width() * 2.6f
                    subjectAnimeScore(
                        largestFace.box.centerX(),
                        largestFace.box.centerY() - side * 0.42f,
                        side
                    )
                }
                else -> {
                    val side = min(bitmap.width, bitmap.height).toFloat()
                    subjectAnimeScore(
                        bitmap.width / 2f,
                        (bitmap.height - side) / 2f,
                        side
                    )
                }
            }
        } else {
            null
        }
        val animalCropAnimeScore = if (animeSuspicious && animalCandidate) {
            if (animalObject != null) {
                val side = max(animalObject.box.width(), animalObject.box.height()) * 1.25f
                subjectAnimeScore(
                    animalObject.box.centerX(),
                    animalObject.box.centerY() - side / 2f,
                    side
                )
            } else {
                val side = min(bitmap.width, bitmap.height).toFloat()
                subjectAnimeScore(
                    bitmap.width / 2f,
                    (bitmap.height - side) / 2f,
                    side
                )
            }
        } else {
            null
        }
        fun animeVeto(cropScore: Float?, exceptionalReal: Boolean): Boolean {
            if (!animeSuspicious) return false
            if (cropScore == null) return animeScore >= 0.60f || illustrated
            if (cropScore >= 0.58f) return true
            if (animeScore >= 0.90f && cropScore >= 0.32f) return true
            if (animeScore >= 0.75f && cropScore >= 0.38f) return true
            if (cropScore >= 0.45f) {
                return !(exceptionalReal && animeScore < 0.60f && fictionLabel < 0.45f)
            }
            return false
        }
        fun animeRescue(cropScore: Float?, strongReal: Boolean, veto: Boolean): Boolean =
            animeSuspicious && strongReal && !veto && cropScore != null &&
                cropScore < 0.45f && (fictionLabel < 0.68f || cropScore < 0.30f)
        val personAnimeVeto = personCandidate && animeVeto(
            personCropAnimeScore,
            faces.isNotEmpty() && realPersonEvidence >= 0.85f &&
                (personObject?.score ?: 0f) >= 0.70f
        )
        val animalAnimeVeto = animalCandidate && animeVeto(
            animalCropAnimeScore,
            (animalObject?.score ?: 0f) >= 0.65f && animalLabelStrong
        )
        val personAnimeRescue = animeRescue(
            personCropAnimeScore, strongRealPerson, personAnimeVeto
        )
        val animalAnimeRescue = animeRescue(
            animalCropAnimeScore, strongRealAnimal, animalAnimeVeto
        )
        val illustratedBlock = illustrated ||
            (faces.isEmpty() && personObject == null &&
                (toyLabel >= 0.78f || statueLabel >= 0.78f || clipToyStatue))
        val personNonLiving = personAnimeVeto ||
            (illustratedBlock && !personAnimeRescue)
        val animalNonLiving = animalAnimeVeto ||
            (illustratedBlock && !animalAnimeRescue)
        val livingFaces = if (personNonLiving) emptyList() else faces
        val verdictFictionPerson = verdict.screenshot || verdict.toy ||
            verdict.statue || verdict.document || personAnimeVeto ||
            ((verdict.anime || verdict.illustration) && !personAnimeRescue)
        val verdictFictionAnimal = verdict.screenshot || verdict.toy ||
            verdict.statue || verdict.document || animalAnimeVeto ||
            ((verdict.anime || verdict.illustration) && !animalAnimeRescue)
        val embeddings = mutableListOf<FloatArray>()
        if (embedder != null && !personNonLiving && !verdictFictionPerson) {
            val eligibleFaces = livingFaces.filter { it.score >= 0.65f }.take(8)
            val detailSource = if (eligibleFaces.any {
                    it.box.width() < 112f || it.box.height() < 112f
                }
            ) {
                loadDetailBitmap()
            } else {
                null
            }
            for (face in eligibleFaces) {
                var embedding: FloatArray? = null
                if (detailSource != null) {
                    val scaleX = detailSource.width.toFloat() / max(1, bitmap.width)
                    val scaleY = detailSource.height.toFloat() / max(1, bitmap.height)
                    val landmarks = face.landmarks?.let { points ->
                        FloatArray(points.size) { index ->
                            if (index % 2 == 0) points[index] * scaleX
                            else points[index] * scaleY
                        }
                    }
                    val detailFace = DetectedFace(
                        RectF(
                            face.box.left * scaleX, face.box.top * scaleY,
                            face.box.right * scaleX, face.box.bottom * scaleY
                        ), face.score, landmarks
                    )
                    if (detailFace.box.width() >= 48f &&
                        detailFace.box.height() >= 48f
                    ) {
                        embedding = runCatching {
                            embedder.faceEmbedding(detailSource, detailFace)
                        }.getOrNull()
                    }
                }
                if (embedding == null && face.box.width() >= 48f &&
                    face.box.height() >= 48f
                ) {
                    embedding = runCatching {
                        embedder.faceEmbedding(bitmap, face)
                    }.getOrNull()
                }
                if (embedding != null) embeddings += embedding
            }
        }

        val labelPerson = (labels["person"] ?: 0f) >= 0.72f ||
            (labels["selfie"] ?: 0f) >= 0.68f ||
            ((labels["person"] ?: 0f) >= 0.60f && personSupport >= 0.60f)
        val clipPersonWins = clipScores == null ||
            (clipPerson >= max(clipAnime, clipScreen) - 0.01f &&
                clipPerson >= max(clipScore("toy"), clipScore("statue")) - 0.04f)
        val corroboratedFaces = livingFaces
        val verdictDeniesPerson = !verdict.realPerson
        val fallbackPerson = corroboratedFaces.isNotEmpty() ||
            (personObject != null && (clipScores != null || personObject.score >= 0.62f ||
                labelPerson)) ||
            labelPerson
        val strongFallbackPerson = labelPerson ||
            (corroboratedFaces.any { it.score >= 0.75f } && realPersonEvidence >= 0.60f)
        val hasPerson = !personNonLiving && !verdictFictionPerson &&
            (verdict.realPerson || personAnimeRescue ||
                (clipPersonWins && fallbackPerson &&
                    (!verdictDeniesPerson || strongFallbackPerson)))

        fun overlapRatio(a: RectF, b: RectF): Float {
            val overlap = RectF()
            if (!overlap.setIntersect(a, b)) return 0f
            return overlap.width() * overlap.height() /
                max(1f, min(a.width() * a.height(), b.width() * b.height()))
        }
        fun distinctAnimal(animal: DetectedObject): Boolean {
            if (personObject != null && overlapRatio(animal.box, personObject.box) > 0.35f) {
                return false
            }
            return livingFaces.none { overlapRatio(animal.box, it.box) > 0.20f }
        }
        fun clipAnimalWins(scores: Map<String, Float>?): Boolean {
            if (scores == null) return true
            val animal = scores["real_animal"] ?: -1f
            val nonLivingScore = maxOf(
                scores["anime"] ?: -1f, scores["illustration"] ?: -1f,
                scores["toy"] ?: -1f, scores["statue"] ?: -1f,
                scores["screenshot"] ?: -1f, scores["document"] ?: -1f
            )
            return animal >= nonLivingScore - 0.01f
        }
        fun cropClipAnimalWins(scores: Map<String, Float>?): Boolean {
            if (scores == null) return true
            val animal = scores["real_animal"] ?: -1f
            val other = maxOf(
                scores["real_person"] ?: -1f, scores["anime"] ?: -1f,
                scores["illustration"] ?: -1f, scores["toy"] ?: -1f,
                scores["statue"] ?: -1f, scores["screenshot"] ?: -1f,
                scores["document"] ?: -1f
            )
            return animal > other + 0.01f
        }
        var isPet = false
        if (!animalNonLiving) {
            val strongAnimals = objects.filter {
                it.classId in 14..23 &&
                    it.score >= (if (it.classId in 15..16) 0.55f else 0.60f) &&
                    it.box.width() * it.box.height() >= bitmap.width * bitmap.height * 0.003f &&
                    distinctAnimal(it)
            }
            isPet = strongAnimals.any { animal ->
                (animalAnimeRescue || clipAnimalWins(clipScores)) &&
                    !(clipScores != null && clipPerson > clipAnimal + 0.03f &&
                        animal.score < 0.55f)
            }
        }
        if (!isPet && !animalNonLiving) {
            val lowAnimals = objects.filter {
                it.classId in 14..23 && it.score >= 0.38f &&
                    it.box.width() * it.box.height() >= bitmap.width * bitmap.height * 0.003f &&
                    distinctAnimal(it)
            }.sortedByDescending { it.score }.take(3)
            for (animal in lowAnimals) {
                val padX = animal.box.width() * 0.18f
                val padY = animal.box.height() * 0.18f
                val left = max(0, (animal.box.left - padX).toInt())
                val top = max(0, (animal.box.top - padY).toInt())
                val right = min(bitmap.width, (animal.box.right + padX).toInt())
                val bottom = min(bitmap.height, (animal.box.bottom + padY).toInt())
                if (right - left < 32 || bottom - top < 32) continue
                val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                try {
                    val cropLabels = mutableMapOf<String, Float>()
                    mergeLabels(
                        cropLabels,
                        runCatching {
                            labeler.process(InputImage.fromBitmap(crop, 0)).awaitTask()
                        }.getOrDefault(emptyList())
                    )
                    val cropClip = embedder?.clipScoresForBitmap(crop)
                    val labelOk = ANIMAL_LABEL_THRESHOLDS.any { (name, threshold) ->
                        (cropLabels[name] ?: 0f) >= threshold
                    }
                    if (labelOk && (animalAnimeRescue || cropClipAnimalWins(cropClip))) {
                        isPet = true
                        break
                    }
                } finally {
                    if (crop !== bitmap) crop.recycle()
                }
            }
        }
        if (!isPet && !animalNonLiving && !hasPerson) {
            val animalLabelFloor = if (!verdict.realAnimal) 0.90f else 0.72f
            val strongAnimalLabel = ANIMAL_LABEL_THRESHOLDS.any { (name, threshold) ->
                (labels[name] ?: 0f) >= max(threshold + 0.12f, animalLabelFloor)
            }
            isPet = strongAnimalLabel &&
                (animalAnimeRescue || clipAnimalWins(clipScores)) &&
                (animalAnimeRescue || clipScores == null ||
                    clipAnimal >= clipPerson - 0.01f)
        }
        if (!isPet && !animalNonLiving && !verdictFictionAnimal &&
            verdict.animalScore >= 0.20f &&
            ANIMAL_LABEL_THRESHOLDS.any { (name, threshold) ->
                (labels[name] ?: 0f) >= threshold
            }
        ) {
            isPet = true
        }
        if (animalAnimeRescue && strongRealAnimal) isPet = true
        if (verdict.realAnimal && !animalNonLiving && !verdictFictionAnimal) isPet = true
        if (verdictFictionAnimal) isPet = false
        if (!verdict.realAnimal && verdict.realPerson &&
            verdict.animalScore < 0.20f
        ) {
            isPet = false
        }

        var analysis: PhotoAnalysis? = null
        var photoEmbedding: FloatArray? = null
        if (wantAnalysis) {
            val analysisFaces = if (livingFaces.isNotEmpty()) {
                livingFaces
            } else if (!personNonLiving && personObject != null) {
                listOf(
                    DetectedFace(
                        RectF(
                            personObject.box.left,
                            personObject.box.top,
                            personObject.box.right,
                            personObject.box.top + personObject.box.height() * 0.34f
                        ),
                        personObject.score
                    )
                )
            } else {
                emptyList()
            }
            val analyzed = analyzeBitmap(
                bitmap, analysisFaces, embedder, nima, visualScores,
                precomputedEmbedding = clipEmbedding
            )
            analysis = analyzed.first.copy(
                exactHash = exactFileHash(context, item),
                screenScore = max(analyzed.first.screenScore, screenScore),
                textScore = max(visualScores.second, min(1f, ocrWords / 22f))
            )
            photoEmbedding = (clipEmbedding ?: analyzed.second)?.let { reduceEmbedding(it) }
        }
        return VisionResult(
            hasPerson, isPet, embeddings, analysis, photoEmbedding,
            if (wantOcr) ocrText else null
        )
    } finally {
        detailBitmap?.recycle()
        bitmap.recycle()
    }
}

private fun analyzeOnly(
    context: Context,
    item: MediaItem,
    embedder: PhotoEmbedder?,
    nima: NimaAesthetic?
): Pair<PhotoAnalysis?, FloatArray?> {
    val bitmap = decodeIndexingBitmap(context, item) ?: return null to null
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
    recognizer: com.google.mlkit.vision.text.TextRecognizer?,
    embedder: PhotoEmbedder? = null
): String {
    val bitmap = decodeIndexingBitmap(context, item) ?: return ""
    var detailBitmap: Bitmap? = null
    try {
        var mlKitText = if (recognizer != null) {
            runCatching { recognizeBitmapText(recognizer, bitmap) }.getOrDefault("")
        } else {
            ""
        }
        if (recognizer != null &&
            max(item.widthPx, item.heightPx) > INDEXING_THUMB_LONG_SIDE + 80
        ) {
            val visualScores = screenAndTextScores(bitmap)
            val thumbWords = mlKitText.split(Regex("\\s+")).count { it.length >= 2 }
            if (visualScores.second >= 0.30f || visualScores.first >= 0.40f ||
                thumbWords >= 2
            ) {
                detailBitmap = decodeSmallBitmap(
                    context, item, INDEXING_DETAIL_LONG_SIDE
                )
                val detail = detailBitmap
                if (detail != null) {
                    val detailText = runCatching {
                        recognizeBitmapText(recognizer, detail)
                    }.getOrDefault("")
                    if (detailText.length > mlKitText.length) mlKitText = detailText
                }
            }
        }
        val qwenText = if (embedder != null) {
            runCatching { embedder.ocrText(bitmap) }.getOrDefault("")
        } else {
            ""
        }
        return mergeOcrText(mlKitText, qwenText)
    } finally {
        detailBitmap?.recycle()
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

private fun indexingWorkerCount(context: Context, pendingSize: Int): Int {
    val cores = Runtime.getRuntime().availableProcessors()
    var workers = when {
        cores >= 8 -> 6
        cores >= 6 -> 5
        cores >= 4 -> 3
        else -> 2
    }
    val activityManager = context.getSystemService(ActivityManager::class.java)
    val memoryInfo = ActivityManager.MemoryInfo()
    activityManager?.getMemoryInfo(memoryInfo)
    val totalRamGb = memoryInfo.totalMem / (1024L * 1024L * 1024L)
    workers = when {
        totalRamGb in 1..2 -> min(workers, 3)
        totalRamGb in 3..4 -> min(workers, 4)
        else -> workers
    }
    return min(pendingSize, workers).coerceAtLeast(1)
}

private fun indexingThreadsPerWorker(workerCount: Int): Int =
    max(1, Runtime.getRuntime().availableProcessors() / max(1, workerCount))

private val STAGE_VERSIONS = linkedMapOf(
    "people" to "yolo26n-1",
    "screenshot" to "screen-1",
    "anime" to "anime-1",
    "animal" to "yolo26n-1",
    "nima" to "nima-1",
    "ocr" to "ocr12",
    "face_embedding" to "edgeface-xxs-v24"
)

private val STAGE_DEPENDENTS = mapOf(
    "people" to listOf("anime", "face_embedding"),
    "face_embedding" to listOf("nima")
)

private fun stageMarker(stage: String, key: String): String =
    stage + "@" + STAGE_VERSIONS.getValue(stage) + ":" + key

private fun librarySignature(context: Context, items: List<MediaItem>): String {
    val photos = items.filter { !it.video }
    val videos = items.filter { it.video }.take(1500)
    val lighterIndex = isMolaLighterIndexEnabled(context)
    val locationGranted = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    var signatureHash = 1125899906842597L
    for (item in photos) signatureHash = signatureHash * 31 + scanKey(item).hashCode()
    for (item in videos) signatureHash = signatureHash * 31 + scanKey(item).hashCode()
    return signatureHash.toString() + "|" + photos.size + "|" + videos.size +
        "|" + locationGranted + if (lighterIndex) "|vision26-builtin" else "|vision26" +
        "|stages:" + STAGE_VERSIONS.entries.joinToString(",") { it.key + "@" + it.value }
}

private val scanMutex = Mutex()

suspend fun scanMediaInsights(
    context: Context,
    items: List<MediaItem>,
    shouldPause: () -> Boolean = { false },
    onScanActive: (Boolean, Float) -> Unit = { _, _ -> },
    forceReindexKeys: Set<String> = emptySet(),
    onProgress: (MediaInsights) -> Unit
): MediaInsights = scanMutex.withLock {
    scanMediaInsightsLocked(
        context, items, shouldPause, onScanActive, forceReindexKeys, onProgress
    )
}

private suspend fun scanMediaInsightsLocked(
    context: Context,
    items: List<MediaItem>,
    shouldPause: () -> Boolean = { false },
    onScanActive: (Boolean, Float) -> Unit = { _, _ -> },
    forceReindexKeys: Set<String> = emptySet(),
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
    val photos = items.filter { !it.video }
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
    val lighterIndex = isMolaLighterIndexEnabled(context)
    val faceMarkerPrefix = if (lighterIndex) "v26-builtin:" else "v26:"
    val analysisMarkerPrefix =
        if (lighterIndex) "analysis-v20-builtin:" else "analysis-v20:"
    val locationGranted = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    val librarySignature = librarySignature(context, items)
    val nowMs = System.currentTimeMillis()
    if (forceReindexKeys.isEmpty() &&
        prefs.getString("completed_signature", null) == librarySignature &&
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
    ensureProfileFaceEmbedding(context)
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
    val stageScanned = prefs.getStringSet("stage_scanned", emptySet()).orEmpty().toMutableSet()
    val legacyQrCacheFile = File(context.filesDir, "qr_codes_cache.txt")
    val legacyQrTempFile = File(context.filesDir, "qr_codes_cache.tmp")
    var legacyQrMigrated = false
    if (legacyQrCacheFile.isFile || legacyQrTempFile.isFile ||
        stageScanned.any { it.startsWith("qr@") }
    ) {
        val vetoedKeys = mutableSetOf<String>()
        if (legacyQrCacheFile.isFile) {
            runCatching {
                legacyQrCacheFile.forEachLine { line ->
                    val tab = line.indexOf('\t')
                    if (tab <= 0 || line.substring(tab + 1).isBlank()) {
                        return@forEachLine
                    }
                    val parts = line.substring(0, tab).split("|")
                    if (parts.size == 3) {
                        vetoedKeys.add(parts[0] + "|" + parts[2] + "|" + parts[1])
                    }
                }
            }
        }
        val visionStages = setOf(
            "people", "screenshot", "anime", "animal", "face_embedding", "nima"
        )
        stageScanned.removeAll { marker ->
            marker.startsWith("qr@") ||
                (marker.substringBefore('@') in visionStages &&
                    marker.substringAfter(':') in vetoedKeys)
        }
        faceScanned.removeAll { marker ->
            vetoedKeys.any { key ->
                marker == "v26:" + key || marker == "v26-builtin:" + key ||
                    marker == "analysis-v20:" + key ||
                    marker == "analysis-v20-builtin:" + key
            }
        }
        vetoedKeys.forEach { analysisFailed.remove(it) }
        saveInsights(
            context, people, pets, locations, faceScanned, locationScanned,
            ocrScanned, placeScanned, damaged, damagedScanned,
            analysisFailed, placeFailed, stageScanned
        )
        runCatching { legacyQrCacheFile.delete() }
        runCatching { legacyQrTempFile.delete() }
        legacyQrMigrated = true
    }
    val knownStageKeys = stageScanned.mapTo(mutableSetOf()) {
        it.substringBefore('@') + "|" + it.substringAfter(':')
    }
    var stageMigrated = false
    for (item in photos) {
        val key = scanKey(item)
        fun seed(stage: String, done: Boolean) {
            if (done && stage + "|" + key !in knownStageKeys) {
                stageScanned.add(stageMarker(stage, key))
                knownStageKeys.add(stage + "|" + key)
                stageMigrated = true
            }
        }
        val visionDone = (faceMarkerPrefix + key) in faceScanned ||
            (lighterIndex && ("v26:" + key) in faceScanned)
        seed("people", visionDone)
        seed("screenshot", visionDone)
        seed("anime", visionDone)
        seed("animal", visionDone)
        seed("face_embedding", visionDone)
        seed(
            "nima",
            (analysisMarkerPrefix + key) in faceScanned ||
                (lighterIndex && ("analysis-v20:" + key) in faceScanned)
        )
        seed("ocr", "ocr12:" + key in ocrScanned)
    }
    val forceItems = items.filter { scanKey(it) in forceReindexKeys }
    val forceUris = forceItems.map { it.uriString }.toSet()

    var dirty = stageMigrated || legacyQrMigrated
    if (forceItems.isNotEmpty()) {
        for (item in forceItems) {
            val key = scanKey(item)
            val uri = item.uriString
            people.remove(uri)
            pets.remove(uri)
            damaged.remove(uri)
            locations.remove(uri)
            photoAnalysis.remove(uri)
            photoEmbeddings.remove(uri)
            ocrTexts.remove(uri)
            placeNames.remove(uri)
            faceScanned.removeAll { it.endsWith(":" + key) }
            stageScanned.removeAll { it.endsWith(":" + key) }
            ocrScanned.remove("ocr12:" + key)
            damagedScanned.remove("v3:" + key)
            locationScanned.remove(key)
            locationScanned.remove(modifiedScanKey(item))
            locationScanned.remove(legacyScanKey(item))
            placeScanned.remove(key)
            analysisFailed.remove(key)
            placeFailed.remove(key)
        }
        dirty = true
        Log.d("MolaInsights", "force reindex items=" + forceItems.size)
    }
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
        val faceCached = (faceMarkerPrefix + key) in faceScanned ||
            (lighterIndex && ("v26:" + key) in faceScanned)
        val locationCached = key in locationScanned || modifiedScanKey(item) in locationScanned ||
            legacyScanKey(item) in locationScanned
        val staleFaceMarkers = faceScanned.filter {
            it.endsWith(":" + key) && it != faceMarkerPrefix + key &&
                it != analysisMarkerPrefix + key &&
                (!lighterIndex || (it != "v26:" + key &&
                    it != "analysis-v20:" + key)) &&
                it != "v20:" + key &&
                it != "analysis-v16:" + key &&
                (it.startsWith("v26-builtin") || it.startsWith("analysis-v20-builtin") ||
                    it.startsWith("v25") || it.startsWith("v24") || it.startsWith("v23") || it.startsWith("v22") || it.startsWith("v21") || it.startsWith("v20") || it.startsWith("v19") || it.startsWith("v18") || it.startsWith("v6") || it.startsWith("v7") || it.startsWith("v9") ||
                    it.startsWith("v10") || it.startsWith("v11") || it.startsWith("v15") || it.startsWith("v16") ||
                    it.startsWith("analysis-v10") || it.startsWith("analysis-v11") ||
                    it.startsWith("analysis-v19") ||
                    it.startsWith("analysis-v18") ||
                    it.startsWith("analysis-v17") ||
                    it.startsWith("analysis-v16") ||
                    it.startsWith("analysis-v15"))
        }
        if (staleFaceMarkers.isNotEmpty()) {
            faceScanned.removeAll(staleFaceMarkers.toSet()); dirty = true
        }
        if (locationCached && key !in locationScanned) { locationScanned.add(key); dirty = true }
        val analysisRetryAt = analysisFailed[key]?.second ?: 0L
        val cachedAnalysis = photoAnalysis[item.uriString]
        val analysisCached = (cachedAnalysis != null && cachedAnalysis.screenScore >= 0f &&
            ((analysisMarkerPrefix + key) in faceScanned ||
                (lighterIndex && ("analysis-v20:" + key) in faceScanned))) ||
            analysisRetryAt > nowMs
        val ocrCached = "ocr12:" + key in ocrScanned
        val hasPoint = item.uriString in locations || item.lat != 0.0 || item.lng != 0.0
        val placeRetryAt = placeFailed[key]?.second ?: 0L
        val placeCached = !hasPoint || item.uriString in placeNames || key in placeScanned ||
            placeRetryAt > nowMs
        val damagedCached = ("v3:" + key) in damagedScanned
        val force = key in forceReindexKeys
        val missingStages = STAGE_VERSIONS.keys.filterTo(mutableSetOf()) { stage ->
            stageMarker(stage, key) !in stageScanned
        }
        if (force) missingStages.addAll(STAGE_VERSIONS.keys)
        val expandedStages = missingStages.toMutableSet()
        var expanded = true
        while (expanded) {
            expanded = false
            for (stage in expandedStages.toList()) {
                if (expandedStages.addAll(STAGE_DEPENDENTS[stage].orEmpty())) {
                    expanded = true
                }
            }
        }
        val visionStages = setOf("people", "screenshot", "anime", "animal", "face_embedding")
        val facePending = force || !faceCached ||
            expandedStages.any { it in visionStages }
        val analysisPending = force || !analysisCached || "nima" in expandedStages
        val ocrPending = force || !ocrCached || "ocr" in expandedStages
        if (facePending || !locationCached || analysisPending ||
            ocrPending || !placeCached || !damagedCached
        ) {
            pending += Pending(
                item, key, face = facePending,
                location = force || !locationCached,
                analysis = analysisPending, ocr = ocrPending,
                place = force || !placeCached,
                damaged = force || !damagedCached
            )
        }
    }
    for (item in videos) {
        val key = scanKey(item)
        if (key in forceReindexKeys || ("v3:" + key) !in damagedScanned) {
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
        if (dirty || stageMigrated) saveInsights(
            context, people, pets, locations, faceScanned, locationScanned,
            ocrScanned, placeScanned, damaged, damagedScanned, analysisFailed, placeFailed,
            stageScanned
        )
        val cachedGroups = cachedPersonGroups(context)
            ?: personGroupsFor(context, loadFaceEmbeddings(context), embeddingsFromDisk = true)
        val cachedResult = MediaInsights(
            (people.toSet() + cachedGroups.flatMap { it.uris } +
                manualPeopleUris(context)) - excludedPeopleUris(context),
            (pets.toSet() + manualPetUris(context)) - excludedPetUris(context),
            locations.toMap(), scanning = false,
            personGroups = cachedGroups,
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
    forceUris.forEach { embeddings.remove(it) }
    var lastPercent = -1
    var lastPublishedGroups: List<PersonGroup>? = null
    var lastPublishedGroupsAtMs = 0L
    fun publish(scanning: Boolean, progress: Float = 0f) {
        val nowMs = System.currentTimeMillis()
        val cachedGroups = lastPublishedGroups
        val groups = if (scanning && cachedGroups != null &&
            nowMs - lastPublishedGroupsAtMs < 10000L
        ) {
            cachedGroups
        } else {
            personGroupsFor(context, embeddings).also {
                lastPublishedGroups = it
                lastPublishedGroupsAtMs = nowMs
            }
        }
        val value = MediaInsights(
            peopleUris = (people.toSet() + groups.flatMap { it.uris } +
                manualPeopleUris(context)) - excludedPeopleUris(context),
            petUris = (pets.toSet() + manualPetUris(context)) -
                excludedPetUris(context),
            locations = locations.toMap(),
            scanning = scanning,
            progress = progress,
            personGroups = groups,
            analysis = photoAnalysis.toMap(),
            photoEmbeddings = photoEmbeddings.toMap(),
            duplicateGroups = duplicateGroups,
            ocrTexts = ocrTexts.toMap(),
            placeNames = placeNames.toMap(),
            damagedUris = damaged.toSet(),
            complete = !scanning
        )
        Log.d("MolaInsights", "publish scanning=" + scanning + " progress=" + (progress * 100).toInt() + "%")
        MediaInsightsState.publish(value)
        onScanActive(scanning, progress)
        onProgress(value)
    }

    publish(true, 0f)
    val workerCount = indexingWorkerCount(context, pending.size)
    val needsVision = pending.any { it.face }
    val needsAnalysis = pending.any { it.analysis }
    val needsOcr = pending.any { it.ocr }
    class IndexWorker {
        val faceDetector = if (needsVision) FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.04f)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .build()
        ) else null
        val photoEmbedder = if (!lighterIndex &&
            (needsAnalysis || needsVision || needsOcr)
        ) {
            runCatching {
                PhotoEmbedder(context, indexingThreadsPerWorker(workerCount))
            }.getOrNull()
        } else {
            null
        }
        val nima = photoEmbedder?.let { NimaAesthetic(it) }
        val labeler = if (needsVision) ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(0.35f).build()
        ) else null
        val textRecognizer = if (needsOcr) runCatching {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }.getOrNull() else null

        fun close() {
            faceDetector?.close()
            labeler?.close()
            photoEmbedder?.close()
            textRecognizer?.close()
        }
    }
    Log.d(
        "MolaInsights",
        "scan workers=" + workerCount +
            " threadsPerWorker=" + indexingThreadsPerWorker(workerCount)
    )
    val workers = List(workerCount) { IndexWorker() }
    val geocodeCache = mutableMapOf<String, String>()
    for ((uri, name) in placeNames) {
        val point = locations[uri] ?: continue
        val coordKey = String.format(Locale.US, "%.3f,%.3f", point.first, point.second)
        geocodeCache.putIfAbsent(coordKey, name)
    }
    var geocodeFailures = 0
    var changedSincePublish = 0
    data class ItemResult(
        val vision: VisionResult?,
        val analyzed: Pair<PhotoAnalysis?, FloatArray?>?,
        val location: Pair<Double, Double>?,
        val ocrRaw: String?,
        val damaged: Boolean?,
        val failed: Boolean = false
    )
    suspend fun computeItem(worker: IndexWorker, work: Pending): ItemResult {
        val item = work.item
        val uri = item.uriString
        var vision: VisionResult? = null
        if (work.face && worker.faceDetector != null && worker.labeler != null) {
            vision = detectVision(
                context, item, worker.faceDetector, worker.labeler,
                worker.photoEmbedder, worker.nima, wantAnalysis = work.analysis,
                textRecognizer = worker.textRecognizer, wantOcr = work.ocr,
                cachedOcrText = ocrTexts[uri].orEmpty()
            )
        }
        val analyzed = if (work.analysis && !work.face) {
            analyzeOnly(context, item, worker.photoEmbedder, worker.nima)
        } else {
            null
        }
        val location = if (work.location) readMediaLocation(context, item) else null
        val ocrRaw = if (work.ocr) {
            vision?.ocrText ?: if (worker.textRecognizer != null ||
                worker.photoEmbedder != null
            ) {
                ocrOnly(context, item, worker.textRecognizer, worker.photoEmbedder)
            } else {
                ""
            }
        } else {
            null
        }
        val damagedFlag = if (work.damaged) {
            if (item.sizeBytes <= 0L) true else isDamagedMedia(context, item)
        } else {
            null
        }
        return ItemResult(vision, analyzed, location, ocrRaw, damagedFlag)
    }
    var failedCount = 0
    try {
        var index = 0
        var lastPublishAtMs = 0L
        var lastProgressAtMs = 0L
        val workChannel = Channel<Pending>(workers.size * 4)
        val resultChannel = Channel<Pair<Pending, ItemResult>>(workers.size * 4)
        kotlinx.coroutines.coroutineScope {
            val producer = launch(kotlinx.coroutines.Dispatchers.Default) {
                for (work in pending) workChannel.send(work)
                workChannel.close()
            }
            val workerJobs = workers.map { worker ->
                launch(kotlinx.coroutines.Dispatchers.Default) {
                    for (work in workChannel) {
                        while (shouldPause()) {
                            kotlinx.coroutines.delay(150)
                            currentCoroutineContext().ensureActive()
                        }
                        val result = try {
                            computeItem(worker, work)
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            Log.d(
                                "MolaInsights",
                                "item failed uri=" + work.item.uriString +
                                    " error=" + error.javaClass.simpleName +
                                    ": " + error.message
                            )
                            ItemResult(null, null, null, null, null, failed = true)
                        }
                        resultChannel.send(work to result)
                    }
                }
            }
            launch {
                producer.join()
                workerJobs.forEach { it.join() }
                resultChannel.close()
            }
            for ((work, result) in resultChannel) {
                val item = work.item
                val uri = item.uriString
                if (result.failed) {
                    failedCount++
                    val count = (analysisFailed[work.key]?.first ?: 0) + 1
                    if (count >= 3) {
                        analysisFailed[work.key] =
                            count to (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
                        faceScanned.add(faceMarkerPrefix + work.key)
                        ocrScanned.add("ocr12:" + work.key)
                        damagedScanned.add("v3:" + work.key)
                        locationScanned.add(work.key)
                        for (stage in STAGE_VERSIONS.keys) {
                            stageScanned.add(stageMarker(stage, work.key))
                        }
                    } else {
                        analysisFailed[work.key] = count to System.currentTimeMillis()
                    }
                }
                val vision = result.vision
                if (vision != null) {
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
                    faceScanned.add(faceMarkerPrefix + work.key)
                    for (stage in listOf(
                        "people", "screenshot", "anime", "animal", "face_embedding"
                    )) {
                        stageScanned.add(stageMarker(stage, work.key))
                    }
                    if (vision.analysis != null) {
                        photoAnalysis[uri] = vision.analysis
                        analysisFailed.remove(work.key)
                        faceScanned.add(analysisMarkerPrefix + work.key)
                        stageScanned.add(stageMarker("nima", work.key))
                    } else if (work.analysis) {
                        val count = (analysisFailed[work.key]?.first ?: 0) + 1
                        analysisFailed[work.key] =
                            count to (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
                    }
                    if (vision.photoEmbedding != null) {
                        photoEmbeddings[uri] = vision.photoEmbedding
                    }
                }
                val analyzed = result.analyzed
                if (analyzed != null) {
                    if (analyzed.first != null) {
                        val previous = photoAnalysis[uri]
                        photoAnalysis[uri] = analyzed.first!!.copy(
                            faceCenterY = previous?.faceCenterY ?: -1f,
                            screenScore = max(
                                analyzed.first!!.screenScore, previous?.screenScore ?: -1f
                            ),
                            textScore = max(
                                analyzed.first!!.textScore, previous?.textScore ?: -1f
                            )
                        )
                        analysisFailed.remove(work.key)
                        faceScanned.add(analysisMarkerPrefix + work.key)
                        stageScanned.add(stageMarker("nima", work.key))
                    } else {
                        val count = (analysisFailed[work.key]?.first ?: 0) + 1
                        analysisFailed[work.key] =
                            count to (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
                    }
                    if (analyzed.second != null) photoEmbeddings[uri] = analyzed.second!!
                }
                if (work.location && !result.failed) {
                    val point = result.location
                    if (point != null) locations[uri] = point else locations.remove(uri)
                    locationScanned.add(work.key)
                }
                if (work.ocr && !result.failed) {
                    val normalized = normalizeSearchText(result.ocrRaw.orEmpty()).take(3000)
                    if (normalized.isNotBlank()) ocrTexts[uri] = normalized
                    else ocrTexts.remove(uri)
                    ocrScanned.add("ocr12:" + work.key)
                    stageScanned.add(stageMarker("ocr", work.key))
                }
                val placePoint = locations[uri] ?: if (item.lat != 0.0 || item.lng != 0.0) {
                    item.lat to item.lng
                } else {
                    null
                }
                val placeRetryAt = placeFailed[work.key]?.second ?: 0L
                if (!result.failed && placePoint != null && uri !in placeNames && work.key !in placeScanned &&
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
                        val name = reverseGeocodePlace(
                            context, placePoint.first, placePoint.second
                        )
                        if (name == null) {
                            geocodeFailures++
                            val count = (placeFailed[work.key]?.first ?: 0) + 1
                            val backoffDays = when (count) {
                                1 -> 1L
                                2 -> 3L
                                else -> 7L
                            }
                            placeFailed[work.key] = count to
                                (System.currentTimeMillis() +
                                    backoffDays * 24 * 60 * 60 * 1000)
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
                if (work.damaged && !result.failed) {
                    if (result.damaged == true) damaged.add(uri) else damaged.remove(uri)
                    damagedScanned.add("v3:" + work.key)
                }
                dirty = true
                changedSincePublish++
                index++
                val fraction = index.toFloat() / pending.size
                val percent = (fraction * 100).toInt()
                val nowMs = System.currentTimeMillis()
                if (percent != lastPercent &&
                    (nowMs - lastPublishAtMs >= 750L || index == pending.size)
                ) {
                    lastPercent = percent
                    lastPublishAtMs = nowMs
                    lastProgressAtMs = nowMs
                    publish(true, fraction)
                } else if (nowMs - lastProgressAtMs >= 750L) {
                    lastProgressAtMs = nowMs
                    val current = MediaInsightsState.state.value
                    if (current != null && current.scanning) {
                        val updated = current.copy(progress = fraction, complete = false)
                        MediaInsightsState.publish(updated)
                        onScanActive(true, fraction)
                        onProgress(updated)
                    } else {
                        onScanActive(true, fraction)
                    }
                }
                if (changedSincePublish >= 50) {
                    saveInsights(
                        context, people, pets, locations, faceScanned, locationScanned,
                        ocrScanned, placeScanned, damaged, damagedScanned,
                        analysisFailed, placeFailed, stageScanned
                    )
                    saveFaceEmbeddings(context, embeddings)
                    savePhotoAnalysis(context, photoAnalysis)
                    savePhotoEmbeddings(context, photoEmbeddings)
                    saveSearchIndex(context, ocrTexts, placeNames)
                    changedSincePublish = 0
                }
            }
        }
    } finally {
        workers.forEach { it.close() }
        if (dirty) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                saveInsights(
                    context, people, pets, locations, faceScanned, locationScanned,
                    ocrScanned, placeScanned, damaged, damagedScanned,
                    analysisFailed, placeFailed, stageScanned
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
    val finalGroups = personGroupsFor(context, embeddings)
    val result = MediaInsights(
        (people.toSet() + finalGroups.flatMap { it.uris } +
            manualPeopleUris(context)) - excludedPeopleUris(context),
        (pets.toSet() + manualPetUris(context)) - excludedPetUris(context),
        locations.toMap(),
        scanning = false, progress = 1f, personGroups = finalGroups,
        analysis = photoAnalysis.toMap(),
        photoEmbeddings = photoEmbeddings.toMap(),
        duplicateGroups = duplicateGroups,
        ocrTexts = ocrTexts.toMap(),
        placeNames = placeNames.toMap(),
        damagedUris = damaged.toSet(),
        complete = failedCount == 0
    )
    Log.d("MolaInsights", "scan finished failed=" + failedCount + " pending=" + pending.size)
    MediaInsightsState.publish(result)
    onScanActive(false, 1f)
    onProgress(result)
    return result
}
