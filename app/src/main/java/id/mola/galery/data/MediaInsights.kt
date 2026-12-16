package id.mola.galery.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

data class MediaInsights(
    val peopleUris: Set<String> = emptySet(),
    val petUris: Set<String> = emptySet(),
    val locations: Map<String, Pair<Double, Double>> = emptyMap(),
    val scanning: Boolean = false,
    val progress: Float = 0f
)

// Single in-process source of truth for indexing state. The background
// worker usually wins the scan mutex before the UI scan starts, so the UI
// callback alone never sees scanning=true; both paths publish here and the
// Collections bar collects this flow.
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

// Cache identity must be stable across sessions: DATE_ADDED never changes
// for a row, while DATE_MODIFIED changes on rename (hide/trash), metadata
// rescans and other apps touching the file, which made every reopen look
// like a full rescan. uri + added + size is enough: content edits change
// size, and a same-size same-row edit keeping face/EXIF results is fine.
private fun scanKey(item: MediaItem): String =
    item.uriString + "|" + item.timestampSeconds + "|" + item.sizeBytes

// Previous key formats, still accepted as cache hits and migrated forward
// so an update never triggers a mass rescan.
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
        locations = locations
    )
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
        // commit(), not apply(): this runs on IO, and apply()'s async flush
        // is lost when the process is killed right after closing the app,
        // which made the next open rescan everything.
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
    while (sourceWidth / (sample * 2) >= 640 && sourceHeight / (sample * 2) >= 480) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = runCatching {
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
    }.getOrNull() ?: return null
    val targetWidth = minOf(640, decoded.width)
    if (targetWidth < 40) {
        decoded.recycle()
        return null
    }
    val targetHeight = (decoded.height.toFloat() * targetWidth / decoded.width).toInt()
    if (targetHeight < 40) {
        decoded.recycle()
        return null
    }
    val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
    if (decoded != scaled && !decoded.isRecycled) decoded.recycle()
    return scaled
}

private val PET_LABELS = setOf("cat", "dog", "kitten", "puppy")

// ML Kit bundled models: face detection + image labeling (cat/dog) on one
// decoded bitmap. Returns (hasFace, isPet).
private suspend fun detectVision(
    context: Context,
    item: MediaItem,
    faceDetector: com.google.mlkit.vision.face.FaceDetector,
    labeler: com.google.mlkit.vision.label.ImageLabeler
): Pair<Boolean, Boolean> {
    val bitmap = decodeSmallBitmap(context, item) ?: return false to looksLikePet(item)
    return try {
        val image = InputImage.fromBitmap(bitmap, 0)
        val faces = runCatching { faceDetector.process(image).awaitTask() }.getOrDefault(emptyList())
        val labels = runCatching { labeler.process(image).awaitTask() }.getOrDefault(emptyList())
        val isPet = looksLikePet(item) || labels.any { label ->
            label.confidence >= 0.55f && label.text.lowercase() in PET_LABELS
        }
        faces.isNotEmpty() to isPet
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
    // items arrive sorted newest-first from loadMedia; no re-sort needed.
    val photos = items.filter { !it.video }.take(1500)

    var dirty = false
    // EXIF locations scanned before ACCESS_MEDIA_LOCATION was granted are
    // redacted nulls. Once permission arrives, rescan locations only (face
    // cache stays). If locations already exist, permission was effective.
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

    // Delta first: only new/changed files (or pet-status changes) need work.
    // A full cache hit publishes nothing, saves nothing, decodes nothing.
    data class Pending(val item: MediaItem, val key: String, val face: Boolean, val location: Boolean)
    val pending = mutableListOf<Pending>()
    for (item in photos) {
        val key = scanKey(item)
        val faceCached = key in faceScanned || modifiedScanKey(item) in faceScanned ||
            legacyScanKey(item) in faceScanned
        val locationCached = key in locationScanned || modifiedScanKey(item) in locationScanned ||
            legacyScanKey(item) in locationScanned
        if (faceCached && key !in faceScanned) { faceScanned.add(key); dirty = true }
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
        val cachedResult = MediaInsights(people.toSet(), pets.toSet(), locations.toMap(), scanning = false)
        // Only clear a previous scanning state; do not churn state on every
        // delta-empty check.
        if (MediaInsightsState.state.value?.scanning == true) {
            MediaInsightsState.publish(cachedResult)
            onProgress(cachedResult)
        }
        return cachedResult
    }

    var lastPercent = -1
    fun publish(scanning: Boolean, progress: Float = 0f) {
        val value = MediaInsights(
            peopleUris = people.toSet(),
            petUris = pets.toSet(),
            locations = locations.toMap(),
            scanning = scanning,
            progress = progress
        )
        Log.d("MolaInsights", "publish scanning=" + scanning + " progress=" + (progress * 100).toInt() + "%")
        MediaInsightsState.publish(value)
        onProgress(value)
    }

    publish(true, 0f)
    // ML Kit models initialise only when there is real face work. A delta of
    // pet-heuristic or location-only items must not pay model init, which
    // otherwise looks like a rescan on every open.
    val needsVision = pending.any { it.face }
    val faceDetector = if (needsVision) FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.08f)
            .build()
    ) else null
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
            val (hasFace, isPet) = detectVision(context, item, faceDetector, labeler)
            if (hasFace) people.add(uri) else people.remove(uri)
            if (isPet) pets.add(uri) else pets.remove(uri)
            faceScanned.add(work.key)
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
            changedSincePublish = 0
        }
    }
    } finally {
        // Persist progress even when the scan is cancelled (reload, leaving
        // Collections, process teardown). Without this, everything since
        // the last periodic save was rescanned on the next open.
        faceDetector?.close()
        labeler?.close()
        if (dirty) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                saveInsights(context, people, pets, locations, faceScanned, locationScanned)
            }
        }
    }
    val result = MediaInsights(people.toSet(), pets.toSet(), locations.toMap(), scanning = false, progress = 1f)
    MediaInsightsState.publish(result)
    onProgress(result)
    return result
}
