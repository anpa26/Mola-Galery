package id.mola.galery.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.location.Geocoder
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberGlassBackdrop
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAP_TILE_SIZE = 256.0
private const val MAP_MIN_ZOOM = 3f
private const val MAP_MAX_ZOOM = 19f

private data class MapTileKey(val zoom: Int, val x: Int, val y: Int)

private fun mapWorldSize(zoom: Float): Double = MAP_TILE_SIZE * 2.0.pow(zoom.toDouble())

private fun longitudeToWorldX(longitude: Double, zoom: Float): Double =
    (longitude + 180.0) / 360.0 * mapWorldSize(zoom)

private fun latitudeToWorldY(latitude: Double, zoom: Float): Double {
    val clamped = latitude.coerceIn(-85.05112878, 85.05112878)
    val radians = Math.toRadians(clamped)
    return (1.0 - ln(tan(radians) + 1.0 / cos(radians)) / PI) / 2.0 *
        mapWorldSize(zoom)
}

private fun worldXToLongitude(worldX: Double, zoom: Float): Double {
    val worldSize = mapWorldSize(zoom)
    val wrapped = ((worldX % worldSize) + worldSize) % worldSize
    return wrapped / worldSize * 360.0 - 180.0
}

private fun worldYToLatitude(worldY: Double, zoom: Float): Double {
    val worldSize = mapWorldSize(zoom)
    val clamped = worldY.coerceIn(0.0, worldSize)
    val mercator = PI * (1.0 - 2.0 * clamped / worldSize)
    return Math.toDegrees(atan(sinh(mercator)))
}

private fun placeNameFromAddress(address: android.location.Address): String =
    listOfNotNull(
        address.featureName?.takeIf { it.isNotBlank() && it.toDoubleOrNull() == null },
        address.locality ?: address.subAdminArea,
        address.adminArea,
        address.countryName
    ).distinct().joinToString(", ")

private val mapTilePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
    colorFilter = ColorMatrixColorFilter(
        android.graphics.ColorMatrix(
            floatArrayOf(
                0.893f, 0.134f, 0.013f, 0f, 0f,
                0.040f, 0.987f, 0.013f, 0f, 0f,
                0.040f, 0.134f, 0.866f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
}

private fun mapTileKeys(
    centerLatitude: Double,
    centerLongitude: Double,
    zoom: Float,
    mapSize: IntSize,
    margin: Int
): List<MapTileKey> {
    if (mapSize.width <= 0 || mapSize.height <= 0) return emptyList()
    val tileZoom = floor(zoom.toDouble()).toInt().coerceIn(3, 19)
    val scale = 2.0.pow((zoom - tileZoom).toDouble())
    val centerX = longitudeToWorldX(centerLongitude, tileZoom.toFloat())
    val centerY = latitudeToWorldY(centerLatitude, tileZoom.toFloat())
    val left = centerX - mapSize.width / (2.0 * scale)
    val top = centerY - mapSize.height / (2.0 * scale)
    val right = centerX + mapSize.width / (2.0 * scale)
    val bottom = centerY + mapSize.height / (2.0 * scale)
    val tileCount = 1 shl tileZoom
    val firstX = floor(left / MAP_TILE_SIZE).toInt() - margin
    val lastX = floor(right / MAP_TILE_SIZE).toInt() + margin
    val firstY = (floor(top / MAP_TILE_SIZE).toInt() - margin)
        .coerceIn(0, tileCount - 1)
    val lastY = (floor(bottom / MAP_TILE_SIZE).toInt() + margin)
        .coerceIn(0, tileCount - 1)
    return buildList {
        for (tileY in firstY..lastY) {
            for (tileX in firstX..lastX) {
                val wrappedX = ((tileX % tileCount) + tileCount) % tileCount
                add(MapTileKey(tileZoom, wrappedX, tileY))
            }
        }
    }.distinct()
}

@Composable
private fun LocationPinIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width / 2f, size.height)
            cubicTo(
                size.width * 0.20f, size.height * 0.62f,
                0f, size.height * 0.46f,
                0f, size.height * 0.36f
            )
            cubicTo(
                0f, size.height * 0.16f,
                size.width * 0.22f, 0f,
                size.width / 2f, 0f
            )
            cubicTo(
                size.width * 0.78f, 0f,
                size.width, size.height * 0.16f,
                size.width, size.height * 0.36f
            )
            cubicTo(
                size.width, size.height * 0.46f,
                size.width * 0.80f, size.height * 0.62f,
                size.width / 2f, size.height
            )
            close()
        }
        drawPath(path, color)
        drawCircle(
            color = Color.White,
            radius = size.width * 0.19f,
            center = Offset(size.width / 2f, size.height * 0.36f)
        )
    }
}

@Composable
fun LocationMapPicker(
    initialPoint: Pair<Double, Double>?,
    initialName: String,
    onDismiss: () -> Unit,
    onSetLocation: (Pair<Double, Double>, String) -> Unit
) {
    ForceDarkEffect()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glassBackdrop = rememberGlassBackdrop()
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val startPoint = initialPoint ?: (-2.5489 to 118.0149)
    var centerLatitude by remember { mutableStateOf(startPoint.first) }
    var centerLongitude by remember { mutableStateOf(startPoint.second) }
    var selectedPoint by remember { mutableStateOf(startPoint) }
    var zoom by remember {
        mutableFloatStateOf(if (initialPoint == null) 5f else 15f)
    }
    var searchText by remember { mutableStateOf(initialName) }
    var selectedName by remember {
        mutableStateOf(initialName.trim())
    }
    var status by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var autoSearchQuery by remember { mutableStateOf<String?>(null) }
    var searchFlash by remember { mutableStateOf(false) }
    var pinPop by remember { mutableStateOf(false) }
    val pinScale by animateFloatAsState(
        targetValue = if (pinPop) 1.18f else 1f,
        animationSpec = tween(180),
        label = "locationPinPop"
    )
    var reverseJob by remember { mutableStateOf<Job?>(null) }
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    var tiles by remember { mutableStateOf<Map<MapTileKey, Bitmap>>(emptyMap()) }
    var tileLoadFailed by remember { mutableStateOf(false) }

    fun reverseGeocode(point: Pair<Double, Double>) {
        reverseJob?.cancel()
        reverseJob = scope.launch {
            delay(250)
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    if (!Geocoder.isPresent()) {
                        null
                    } else {
                        @Suppress("DEPRECATION")
                        Geocoder(context, Locale.getDefault())
                            .getFromLocation(point.first, point.second, 1)
                            ?.firstOrNull()
                            ?.let(::placeNameFromAddress)
                            ?.ifBlank { null }
                    }
                }.getOrNull()
            }
            if (selectedPoint == point) {
                selectedName = name ?: String.format(
                    Locale.US,
                    "%.6f, %.6f",
                    point.first,
                    point.second
                )
            }
        }
    }

    fun choosePoint(point: Pair<Double, Double>, moveCenter: Boolean = false) {
        val cleanPoint = point.first.coerceIn(-85.05112878, 85.05112878) to
            point.second.coerceIn(-180.0, 180.0)
        selectedPoint = cleanPoint
        if (moveCenter) {
            centerLatitude = cleanPoint.first
            centerLongitude = cleanPoint.second
        }
        selectedName = String.format(
            Locale.US,
            "%.6f, %.6f",
            cleanPoint.first,
            cleanPoint.second
        )
        status = null
        statusError = false
        pinPop = true
        scope.launch {
            delay(200)
            pinPop = false
        }
        reverseGeocode(cleanPoint)
    }

    fun searchPlace(queryText: String = searchText) {
        val query = queryText.trim()
        if (query.isBlank()) return
        searchJob?.cancel()
        searching = true
        status = "Finding place..."
        statusError = false
        searchJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                val parts = query.split(",").map { it.trim() }
                val typedPoint = if (parts.size == 2) {
                    val latitude = parts[0].toDoubleOrNull()
                    val longitude = parts[1].toDoubleOrNull()
                    if (latitude != null && longitude != null &&
                        latitude in -90.0..90.0 && longitude in -180.0..180.0
                    ) {
                        latitude to longitude
                    } else {
                        null
                    }
                } else {
                    null
                }
                if (typedPoint != null) {
                    typedPoint to query
                } else {
                    runCatching {
                        if (!Geocoder.isPresent()) {
                            null
                        } else {
                            @Suppress("DEPRECATION")
                            Geocoder(context, Locale.getDefault())
                                .getFromLocationName(query, 1)
                                ?.firstOrNull()
                                ?.let { address ->
                                    (address.latitude to address.longitude) to
                                        placeNameFromAddress(address).ifBlank { query }
                                }
                        }
                    }.getOrNull()
                }
            }
            searching = false
            if (result == null) {
                status = "Couldn't find that place."
                statusError = true
            } else {
                centerLatitude = result.first.first
                centerLongitude = result.first.second
                selectedPoint = result.first
                selectedName = result.second
                zoom = maxOf(zoom, 14f)
                status = "Found: " + result.second.substringBefore(",")
                statusError = false
                pinPop = true
                scope.launch {
                    delay(200)
                    pinPop = false
                }
                reverseGeocode(result.first)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (initialPoint == null && initialName.isNotBlank()) {
            searchPlace()
        } else if (initialPoint != null && initialName.isBlank()) {
            reverseGeocode(initialPoint)
        }
    }

    LaunchedEffect(autoSearchQuery) {
        val query = autoSearchQuery ?: return@LaunchedEffect
        if (query.isBlank()) return@LaunchedEffect
        delay(600)
        if (searchText.trim() == query) {
            searchPlace(query)
        }
    }

    LaunchedEffect(status, searching) {
        if (status != null && !searching) {
            delay(2200)
            status = null
            statusError = false
        }
    }

    val requestedTiles = remember { mutableSetOf<MapTileKey>() }
    var latestVisibleTiles = remember { emptySet<MapTileKey>() }

    LaunchedEffect(Unit) {
        snapshotFlow {
            mapTileKeys(centerLatitude, centerLongitude, zoom, mapSize, 1)
        }.distinctUntilChanged().collect { visibleKeys ->
            latestVisibleTiles = visibleKeys.toSet()
            val parentKeys = visibleKeys.mapNotNull { key ->
                if (key.zoom <= 3) {
                    null
                } else {
                    MapTileKey(key.zoom - 1, key.x / 2, key.y / 2)
                }
            }.distinct()
            (visibleKeys + parentKeys).forEach { key ->
                if (!requestedTiles.add(key)) return@forEach
                scope.launch(Dispatchers.IO) {
                    val cacheDirectory = File(context.cacheDir, "location-map-tiles")
                    runCatching { cacheDirectory.mkdirs() }
                    val cacheFile = File(
                        cacheDirectory,
                        "${key.zoom}_${key.x}_${key.y}.png"
                    )
                    val bitmap = if (cacheFile.isFile) {
                        runCatching {
                            BitmapFactory.decodeFile(cacheFile.absolutePath)
                        }.getOrNull()
                    } else {
                        null
                    } ?: runCatching {
                        val connection = URL(
                            "https://tile.openstreetmap.org/" +
                                "${key.zoom}/${key.x}/${key.y}.png"
                        ).openConnection() as HttpURLConnection
                        connection.connectTimeout = 8000
                        connection.readTimeout = 8000
                        connection.setRequestProperty(
                            "User-Agent",
                            "Mola Galery Android location picker"
                        )
                        connection.setRequestProperty("Accept", "image/png")
                        connection.inputStream.use { input ->
                            val bytes = input.readBytes()
                            val decoded = BitmapFactory.decodeByteArray(
                                bytes,
                                0,
                                bytes.size
                            )
                            if (decoded != null) {
                                runCatching { cacheFile.writeBytes(bytes) }
                            }
                            decoded
                        }
                    }.getOrNull()
                    withContext(Dispatchers.Main) {
                        if (bitmap == null) {
                            requestedTiles.remove(key)
                            if (tiles.isEmpty()) tileLoadFailed = true
                        } else {
                            tileLoadFailed = false
                            if (key !in tiles) {
                                val updated = LinkedHashMap(tiles)
                                updated[key] = bitmap
                                while (updated.size > 224) {
                                    val evict = updated.keys.firstOrNull {
                                        it !in latestVisibleTiles
                                    } ?: break
                                    updated.remove(evict)
                                    requestedTiles.remove(evict)
                                }
                                tiles = updated
                            }
                        }
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101418))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .glassSource(glassBackdrop)
                .onSizeChanged { mapSize = it }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val firstEvent = awaitPointerEvent()
                            val firstDown = firstEvent.changes.firstOrNull { it.pressed }
                                ?: continue
                            firstDown.consume()
                            val downTime = firstDown.uptimeMillis
                            val downPosition = firstDown.position
                            var lastCentroid = firstDown.position
                            var lastDistance = 0f
                            var moved = 0f
                            var pointerCount = 1
                            var lastPressedCount = 1
                            var finished = false
                            while (!finished) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) {
                                    val up = event.changes.firstOrNull()
                                    if (pointerCount == 1 && moved < viewConfiguration.touchSlop &&
                                        up != null && up.uptimeMillis - downTime < 500
                                    ) {
                                        val centerX = longitudeToWorldX(
                                            centerLongitude,
                                            zoom
                                        )
                                        val centerY = latitudeToWorldY(
                                            centerLatitude,
                                            zoom
                                        )
                                        val worldX = centerX +
                                            (downPosition.x - size.width / 2.0)
                                        val worldY = centerY +
                                            (downPosition.y - size.height / 2.0)
                                        choosePoint(
                                            worldYToLatitude(worldY, zoom) to
                                                worldXToLongitude(worldX, zoom)
                                        )
                                    }
                                    finished = true
                                } else {
                                    pointerCount = maxOf(pointerCount, pressed.size)
                                    val centroid = Offset(
                                        pressed.map { it.position.x }.average().toFloat(),
                                        pressed.map { it.position.y }.average().toFloat()
                                    )
                                    val distance = if (pressed.size >= 2) {
                                        val dx = pressed[0].position.x -
                                            pressed[1].position.x
                                        val dy = pressed[0].position.y -
                                            pressed[1].position.y
                                        kotlin.math.sqrt(dx * dx + dy * dy)
                                    } else {
                                        0f
                                    }
                                    if (pressed.size != lastPressedCount) {
                                        lastPressedCount = pressed.size
                                        lastCentroid = centroid
                                        lastDistance = distance
                                        event.changes.forEach { it.consume() }
                                        continue
                                    }
                                    val pan = centroid - lastCentroid
                                    if (pressed.size == 1) {
                                        moved += kotlin.math.sqrt(
                                            pan.x * pan.x + pan.y * pan.y
                                        )
                                    }
                                    if (pan != Offset.Zero || distance > 0f) {
                                        val oldZoom = zoom
                                        val newZoom = if (distance > 0f && lastDistance > 0f) {
                                            (zoom + ln((distance / lastDistance).toDouble()) /
                                                ln(2.0)).toFloat()
                                                .coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
                                        } else {
                                            zoom
                                        }
                                        val zoomScale = 2.0.pow(
                                            (newZoom - oldZoom).toDouble()
                                        )
                                        val anchorWorldX = (
                                            longitudeToWorldX(
                                                centerLongitude,
                                                oldZoom
                                            ) + lastCentroid.x - size.width / 2.0
                                            ) * zoomScale
                                        val anchorWorldY = (
                                            latitudeToWorldY(
                                                centerLatitude,
                                                oldZoom
                                            ) + lastCentroid.y - size.height / 2.0
                                            ) * zoomScale
                                        val centerX = anchorWorldX -
                                            (centroid.x - size.width / 2.0)
                                        val centerY = anchorWorldY -
                                            (centroid.y - size.height / 2.0)
                                        val latitude = worldYToLatitude(centerY, newZoom)
                                        val longitude = worldXToLongitude(centerX, newZoom)
                                        centerLatitude = latitude
                                        centerLongitude = longitude
                                        zoom = newZoom
                                    }
                                    lastCentroid = centroid
                                    if (distance > 0f) lastDistance = distance
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                }
        ) {
            drawRect(Color(0xFFDCE8DD))
            val tileZoom = floor(zoom.toDouble()).toInt().coerceIn(3, 19)
            val scale = 2.0.pow((zoom - tileZoom).toDouble())
            val drawnTileSize = (MAP_TILE_SIZE * scale).toFloat()
            val centerX = longitudeToWorldX(centerLongitude, tileZoom.toFloat())
            val centerY = latitudeToWorldY(centerLatitude, tileZoom.toFloat())
            val left = centerX - size.width / (2.0 * scale)
            val top = centerY - size.height / (2.0 * scale)
            val tileCount = 1 shl tileZoom
            val firstX = floor(left / MAP_TILE_SIZE).toInt()
            val lastX = floor(
                (centerX + size.width / (2.0 * scale)) / MAP_TILE_SIZE
            ).toInt()
            val firstY = floor(top / MAP_TILE_SIZE).toInt()
            val lastY = floor(
                (centerY + size.height / (2.0 * scale)) / MAP_TILE_SIZE
            ).toInt()
            for (tileY in firstY..lastY) {
                if (tileY !in 0 until tileCount) continue
                for (tileX in firstX..lastX) {
                    val wrappedX = ((tileX % tileCount) + tileCount) % tileCount
                    val drawX = ((tileX * MAP_TILE_SIZE - left) * scale).toFloat()
                    val drawY = ((tileY * MAP_TILE_SIZE - top) * scale).toFloat()
                    val destination = RectF(
                        drawX,
                        drawY,
                        drawX + drawnTileSize + 0.75f,
                        drawY + drawnTileSize + 0.75f
                    )
                    val bitmap = tiles[MapTileKey(tileZoom, wrappedX, tileY)]
                    var drawn = false
                    if (bitmap != null && !bitmap.isRecycled) {
                        drawContext.canvas.nativeCanvas.drawBitmap(
                            bitmap,
                            null,
                            destination,
                            mapTilePaint
                        )
                        drawn = true
                    } else {
                        for (level in 1..3) {
                            val parentZoom = tileZoom - level
                            if (parentZoom < 3) break
                            val parent = tiles[
                                MapTileKey(
                                    parentZoom,
                                    wrappedX shr level,
                                    tileY shr level
                                )
                            ] ?: continue
                            if (parent.isRecycled) continue
                            val divisions = 1 shl level
                            val sourceSize = 256 / divisions
                            val sourceLeft = (wrappedX % divisions) * sourceSize
                            val sourceTop = (tileY % divisions) * sourceSize
                            drawContext.canvas.nativeCanvas.drawBitmap(
                                parent,
                                Rect(
                                    sourceLeft,
                                    sourceTop,
                                    sourceLeft + sourceSize,
                                    sourceTop + sourceSize
                                ),
                                destination,
                                mapTilePaint
                            )
                            drawn = true
                            break
                        }
                        if (!drawn && tileZoom < 19) {
                            for (childY in 0..1) {
                                for (childX in 0..1) {
                                    val child = tiles[
                                        MapTileKey(
                                            tileZoom + 1,
                                            wrappedX * 2 + childX,
                                            tileY * 2 + childY
                                        )
                                    ] ?: continue
                                    if (child.isRecycled) continue
                                    val half = drawnTileSize / 2f
                                    drawContext.canvas.nativeCanvas.drawBitmap(
                                        child,
                                        null,
                                        RectF(
                                            drawX + childX * half,
                                            drawY + childY * half,
                                            drawX + (childX + 1) * half + 0.75f,
                                            drawY + (childY + 1) * half + 0.75f
                                        ),
                                        mapTilePaint
                                    )
                                    drawn = true
                                }
                            }
                        }
                    }
                    if (!drawn) {
                        drawRect(
                            color = Color(0xFFCBD8CC),
                            topLeft = Offset(drawX, drawY),
                            size = Size(drawnTileSize, drawnTileSize)
                        )
                    }
                }
            }
            val selectedX = size.width / 2f + (
                longitudeToWorldX(selectedPoint.second, zoom) -
                    longitudeToWorldX(centerLongitude, zoom)
                ).toFloat()
            val selectedY = size.height / 2f + (
                latitudeToWorldY(selectedPoint.first, zoom) -
                    latitudeToWorldY(centerLatitude, zoom)
                ).toFloat()
            drawOval(
                color = Color.Black.copy(alpha = 0.28f),
                topLeft = Offset(selectedX - 8.dp.toPx(), selectedY - 3.dp.toPx()),
                size = Size(16.dp.toPx(), 6.dp.toPx())
            )
            val pinWidth = 34.dp.toPx() * pinScale
            val pinHeight = 44.dp.toPx() * pinScale
            val pinLeft = selectedX - pinWidth / 2f
            val pinTop = selectedY - pinHeight
            val pinPath = Path().apply {
                moveTo(selectedX, selectedY)
                cubicTo(
                    selectedX - pinWidth * 0.30f, selectedY - pinHeight * 0.38f,
                    pinLeft, selectedY - pinHeight * 0.54f,
                    pinLeft, selectedY - pinHeight * 0.64f
                )
                cubicTo(
                    pinLeft, selectedY - pinHeight * 0.84f,
                    selectedX - pinWidth * 0.31f, pinTop,
                    selectedX, pinTop
                )
                cubicTo(
                    selectedX + pinWidth * 0.31f, pinTop,
                    pinLeft + pinWidth, selectedY - pinHeight * 0.84f,
                    pinLeft + pinWidth, selectedY - pinHeight * 0.64f
                )
                cubicTo(
                    pinLeft + pinWidth, selectedY - pinHeight * 0.54f,
                    selectedX + pinWidth * 0.30f, selectedY - pinHeight * 0.38f,
                    selectedX, selectedY
                )
                close()
            }
            drawContext.canvas.save()
            drawContext.canvas.translate(0f, 4.dp.toPx())
            drawPath(path = pinPath, color = Color.Black.copy(alpha = 0.25f))
            drawContext.canvas.restore()
            drawPath(path = pinPath, color = Color(0xFFFF3B30))
            drawCircle(
                color = Color.White,
                radius = pinWidth * 0.19f,
                center = Offset(selectedX, selectedY - pinHeight * 0.64f)
            )
        }

        CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop) {
            val nameParts = selectedName.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val displayName = nameParts.firstOrNull()
                ?.takeIf { it.toDoubleOrNull() == null }
                ?: "Selected location"
            val displaySub = if (displayName == "Selected location") {
                ""
            } else {
                nameParts.drop(1).take(2).joinToString(", ")
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .liquidGlass(
                                CircleShape,
                                tintColor = Color(0xFF1C1C1E),
                                tintAlpha = 0.42f,
                                blurDp = 2f,
                                lensScale = 1.7f,
                                saturationBoost = 0.9f
                            )
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.14f),
                                CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        BackIcon(Color.White, Modifier.size(20.dp))
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .liquidGlass(
                                RoundedCornerShape(26.dp),
                                tintColor = Color(0xFF1C1C1E),
                                tintAlpha = 0.42f,
                                blurDp = 2f,
                                lensScale = 1.7f,
                                saturationBoost = 0.9f
                            )
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.14f),
                                RoundedCornerShape(26.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = if (initialPoint != null) {
                                "Adjust Location"
                            } else {
                                "Add Location"
                            },
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = "Tap to Choose",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.5.sp,
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .liquidGlass(
                                CircleShape,
                                tintColor = Color(0xFF1C1C1E),
                                tintAlpha = 0.42f,
                                blurDp = 2f,
                                lensScale = 1.7f,
                                saturationBoost = 0.9f
                            )
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.14f),
                                CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                searchFlash = true
                                scope.launch {
                                    delay(700)
                                    searchFlash = false
                                }
                                runCatching { searchFocusRequester.requestFocus() }
                                keyboardController?.show()
                                searchPlace()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        SearchIcon(Color.White, Modifier.size(21.dp))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(
                            RoundedCornerShape(22.dp),
                            tintColor = Color(0xFF1C1C1E),
                            tintAlpha = 0.48f,
                            blurDp = 4f,
                            lensScale = 1.35f,
                            saturationBoost = 0.9f
                        )
                        .border(
                            0.5.dp,
                            Color.White.copy(alpha = 0.14f),
                            RoundedCornerShape(22.dp)
                        )
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF3B30).copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        LocationPinIcon(
                            Color(0xFFFF3B30),
                            Modifier
                                .width(17.dp)
                                .height(21.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            color = Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (displaySub.isNotBlank()) {
                            Text(
                                text = displaySub,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.6f, %.6f",
                                selectedPoint.first,
                                selectedPoint.second
                            ),
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 12.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                val toastText = status ?: if (tileLoadFailed) {
                    "Map tiles could not load. Check your connection."
                } else {
                    null
                }
                if (toastText != null) {
                    Text(
                        text = toastText,
                        color = if (statusError) {
                            Color(0xFFFF6961)
                        } else {
                            Color.White
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .liquidGlass(
                                RoundedCornerShape(50),
                                tintColor = Color(0xFF1C1C1E),
                                tintAlpha = 0.55f,
                                blurDp = 4f,
                                lensScale = 1.25f,
                                saturationBoost = 0.9f
                            )
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.14f),
                                RoundedCornerShape(50)
                            )
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                Text(
                    text = "© OpenStreetMap contributors",
                    color = Color.Black.copy(alpha = 0.55f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.End)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.55f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(
                            RoundedCornerShape(50),
                            tintColor = Color(0xFF1C1C1E),
                            tintAlpha = 0.45f,
                            blurDp = 2f,
                            lensScale = 1.6f,
                            saturationBoost = 0.9f
                        )
                        .border(
                            if (searchFlash) 2.dp else 0.5.dp,
                            if (searchFlash) {
                                Color(0xFF0A84FF).copy(alpha = 0.85f)
                            } else {
                                Color.White.copy(alpha = 0.14f)
                            },
                            RoundedCornerShape(50)
                        )
                        .padding(start = 18.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SearchIcon(
                        Color.White.copy(alpha = 0.65f),
                        Modifier.size(19.dp)
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (searchText.isEmpty()) {
                            Text(
                                text = "Search place",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 15.5.sp,
                                maxLines = 1
                            )
                        }
                        BasicTextField(
                            value = searchText,
                            onValueChange = {
                                searchText = it
                                status = null
                                statusError = false
                                autoSearchQuery = it.trim()
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 15.5.sp
                            ),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(
                                onSearch = { searchPlace() }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchFocusRequester)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0A84FF))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                onSetLocation(
                                    selectedPoint,
                                    selectedName.ifBlank {
                                        String.format(
                                            Locale.US,
                                            "%.6f, %.6f",
                                            selectedPoint.first,
                                            selectedPoint.second
                                        )
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        CheckIcon(Color.White, Modifier.size(21.dp))
                    }
                }
            }
        }
    }
}
