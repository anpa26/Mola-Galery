package id.mola.galery.ui

import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberGlassBackdrop

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import id.mola.galery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

data class EditState(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val preset: Int = 0,
    val flip: Boolean = false,
    val rotation: Float = 0f,
    val straighten: Float = 0f,
    val skewV: Float = 0f,
    val skewP: Float = 0f,
    val cropAspect: Float? = null,
    val ratioName: String = "Original",
    val lockRatio: Boolean = false
) {
    val hasEdits: Boolean
        get() = copy(lockRatio = false) != EditState()
}

private data class Preset(
    val name: String,
    val saturation: Float = 1f,
    val contrast: Float = 1f,
    val brightness: Float = 1f,
    val sepia: Float = 0f,
    val hueDegrees: Float = 0f,
    val grayscale: Float = 0f
)

private val presets = listOf(
    Preset("Original"),
    Preset("Vivid", saturation = 1.55f, contrast = 1.12f),
    Preset("Vivid Warm", saturation = 1.5f, contrast = 1.1f, sepia = 0.28f, hueDegrees = -8f),
    Preset("Vivid Cool", saturation = 1.45f, contrast = 1.1f, brightness = 1.03f, hueDegrees = 14f),
    Preset("Dramatic", saturation = 0.72f, contrast = 1.38f, brightness = 0.94f),
    Preset("Dramatic Warm", saturation = 0.8f, contrast = 1.34f, brightness = 0.96f, sepia = 0.34f),
    Preset("Dramatic Cool", saturation = 0.78f, contrast = 1.34f, brightness = 0.97f, hueDegrees = 16f),
    Preset("Mono", contrast = 1.08f, grayscale = 1f),
    Preset("Silvertone", contrast = 0.92f, brightness = 1.1f, grayscale = 0.92f),
    Preset("Noir", contrast = 1.55f, brightness = 0.9f, grayscale = 1f)
)

private val ratios = listOf(
    "Free" to null,
    "Original" to null,
    "1:1" to 1f,
    "4:3" to 4f / 3f,
    "3:4" to 3f / 4f,
    "16:9" to 16f / 9f,
    "9:16" to 9f / 16f
)

private var copiedEdits: EditState? = null

private fun identityMatrix() = floatArrayOf(
    1f, 0f, 0f, 0f, 0f,
    0f, 1f, 0f, 0f, 0f,
    0f, 0f, 1f, 0f, 0f,
    0f, 0f, 0f, 1f, 0f
)

private fun multiplyMatrix(a: FloatArray, b: FloatArray): FloatArray {
    val result = FloatArray(20)
    for (row in 0 until 4) {
        for (col in 0 until 5) {
            var sum = if (col == 4) a[row * 5 + 4] else 0f
            for (k in 0 until 4) {
                sum += a[row * 5 + k] * b[k * 5 + col]
            }
            result[row * 5 + col] = sum
        }
    }
    return result
}

private fun saturationMatrix(saturation: Float): FloatArray {
    val inv = 1f - saturation
    val r = 0.213f
    val g = 0.715f
    val b = 0.072f
    return floatArrayOf(
        inv * r + saturation, inv * g, inv * b, 0f, 0f,
        inv * r, inv * g + saturation, inv * b, 0f, 0f,
        inv * r, inv * g, inv * b + saturation, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
}

private fun contrastBrightnessMatrix(contrast: Float, brightness: Float): FloatArray {
    val shift = (1f - contrast) * 127.5f + (brightness - 1f) * 255f
    return floatArrayOf(
        contrast, 0f, 0f, 0f, shift,
        0f, contrast, 0f, 0f, shift,
        0f, 0f, contrast, 0f, shift,
        0f, 0f, 0f, 1f, 0f
    )
}

private fun sepiaMatrix(amount: Float): FloatArray {
    val sepia = floatArrayOf(
        0.393f, 0.769f, 0.189f, 0f, 0f,
        0.349f, 0.686f, 0.168f, 0f, 0f,
        0.272f, 0.534f, 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
    val identity = identityMatrix()
    return FloatArray(20) { identity[it] + (sepia[it] - identity[it]) * amount }
}

private fun hueMatrix(degrees: Float): FloatArray {
    if (degrees == 0f) return identityMatrix()
    val radians = Math.toRadians(degrees.toDouble())
    val cosA = cos(radians).toFloat()
    val sinA = sin(radians).toFloat()
    return floatArrayOf(
        0.213f + cosA * 0.787f - sinA * 0.213f,
        0.715f - cosA * 0.715f - sinA * 0.715f,
        0.072f - cosA * 0.072f + sinA * 0.928f, 0f, 0f,
        0.213f - cosA * 0.213f + sinA * 0.143f,
        0.715f + cosA * 0.285f + sinA * 0.140f,
        0.072f - cosA * 0.072f - sinA * 0.283f, 0f, 0f,
        0.213f - cosA * 0.213f - sinA * 0.787f,
        0.715f - cosA * 0.715f + sinA * 0.715f,
        0.072f + cosA * 0.928f + sinA * 0.072f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
}

fun editColorMatrix(state: EditState, presetOverride: Int? = null): FloatArray {
    val preset = presets[(presetOverride ?: state.preset).coerceIn(presets.indices)]
    var matrix = identityMatrix()
    matrix = multiplyMatrix(
        contrastBrightnessMatrix(1f + state.contrast / 100f, 1f + state.brightness / 100f),
        matrix
    )
    matrix = multiplyMatrix(saturationMatrix(1f + state.saturation / 100f), matrix)
    matrix = multiplyMatrix(saturationMatrix(preset.saturation), matrix)
    matrix = multiplyMatrix(contrastBrightnessMatrix(preset.contrast, preset.brightness), matrix)
    if (preset.sepia > 0f) matrix = multiplyMatrix(sepiaMatrix(preset.sepia), matrix)
    if (preset.hueDegrees != 0f) matrix = multiplyMatrix(hueMatrix(preset.hueDegrees), matrix)
    if (preset.grayscale > 0f) matrix = multiplyMatrix(saturationMatrix(1f - preset.grayscale), matrix)
    return matrix
}

fun saveEditedCopy(context: Context, uri: Uri, state: EditState) {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        android.graphics.BitmapFactory.decodeStream(it, null, bounds)
    }
    var sample = 1
    while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) sample *= 2
    val readOptions = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    val source = context.contentResolver.openInputStream(uri)?.use {
        android.graphics.BitmapFactory.decodeStream(it, null, readOptions)
    } ?: return
    val transform = android.graphics.Matrix().apply {
        if (state.flip) postScale(-1f, 1f)
        val totalRotation = state.rotation + state.straighten
        if (totalRotation != 0f) postRotate(totalRotation)
        if (state.skewP != 0f || state.skewV != 0f) {
            postSkew(
                tan(Math.toRadians(state.skewP.toDouble())).toFloat(),
                tan(Math.toRadians(state.skewV.toDouble())).toFloat()
            )
        }
    }
    var working = if (state.flip || state.rotation != 0f || state.straighten != 0f ||
        state.skewP != 0f || state.skewV != 0f
    ) {
        android.graphics.Bitmap.createBitmap(source, 0, 0, source.width, source.height, transform, true)
    } else {
        source
    }
    val aspect = state.cropAspect
    if (aspect != null && aspect > 0f) {
        val currentAspect = working.width.toFloat() / working.height.toFloat()
        working = if (currentAspect > aspect) {
            val cropWidth = (working.height * aspect).roundToInt().coerceIn(1, working.width)
            android.graphics.Bitmap.createBitmap(
                working, (working.width - cropWidth) / 2, 0, cropWidth, working.height
            )
        } else {
            val cropHeight = (working.width / aspect).roundToInt().coerceIn(1, working.height)
            android.graphics.Bitmap.createBitmap(
                working, 0, (working.height - cropHeight) / 2, working.width, cropHeight
            )
        }
    }
    val result = android.graphics.Bitmap.createBitmap(
        working.width, working.height, android.graphics.Bitmap.Config.ARGB_8888
    )
    val canvas = android.graphics.Canvas(result)
    val paint = android.graphics.Paint().apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(
            android.graphics.ColorMatrix(editColorMatrix(state))
        )
    }
    canvas.drawBitmap(working, 0f, 0f, paint)
    val newName = "Edit_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Mola Galery")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
    }
    val newUri = context.contentResolver.insert(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
    ) ?: return
    context.contentResolver.openOutputStream(newUri)?.use { output ->
        result.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, output)
    }
    if (Build.VERSION.SDK_INT >= 29) {
        val finalValues = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        context.contentResolver.update(newUri, finalValues, null, null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoEditor(
    item: MediaItem,
    initialState: EditState,
    onCancel: () -> Unit,
    onDone: (EditState) -> Unit
) {
    androidx.compose.runtime.DisposableEffect(Unit) { AppTheme.forceDark = true; onDispose { AppTheme.forceDark = false } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember(item.uri) { mutableStateOf(initialState) }
    var tab by remember(item.uri) { mutableIntStateOf(2) }
    var axis by remember(item.uri) { mutableIntStateOf(0) }
    var moreOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var history by remember(item.uri) { mutableStateOf<List<EditState>>(emptyList()) }
    var future by remember(item.uri) { mutableStateOf<List<EditState>>(emptyList()) }

    fun pushHistory() {
        history = (history + draft).takeLast(40)
        future = emptyList()
    }

    fun update(newState: EditState, record: Boolean = true) {
        if (record) pushHistory()
        draft = newState
    }

    val editorBackdrop = rememberGlassBackdrop()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF242426))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .glassSource(editorBackdrop)
        ) {
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF242426).copy(alpha = 0.82f))
            )
        }
        CompositionLocalProvider(LocalGlassBackdrop provides editorBackdrop) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EditorPill("Cancel", dim = false) { onCancel() }
            Spacer(modifier = Modifier.weight(1f))
            EditorPill(
                if (saving) "Saving..." else "Done",
                dim = !draft.hasEdits || saving
            ) {
                if (!saving) {
                    saving = true
                    val stateToSave = draft
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { saveEditedCopy(context, item.uri, stateToSave) }
                        }
                        saving = false
                        onDone(stateToSave)
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .liquidGlass(RoundedCornerShape(50))
                    .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .padding(3.dp)
            ) {
                EditorToolButton({ FlipIcon(Color.White, Modifier.size(21.dp)) }) {
                    update(draft.copy(flip = !draft.flip))
                }
                EditorToolButton({ RotateIcon(Color.White, Modifier.size(21.dp)) }) {
                    update(draft.copy(rotation = (draft.rotation + 90f) % 360f))
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .liquidGlass(RoundedCornerShape(50))
                    .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .padding(3.dp)
            ) {
                EditorToolButton({ AspectIcon(Color.White, Modifier.size(21.dp)) }) {
                    tab = if (tab == 3) 2 else 3
                }
                EditorToolButton({ EllipsisIcon(Color.White, Modifier.size(21.dp)) }) {
                    moreOpen = !moreOpen
                }
            }
        }

        if (item.video) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "The editor is for photos only. Videos cannot be edited in Mola yet.",
                    color = Color.White,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val originalAspect = if (item.widthPx > 0 && item.heightPx > 0) {
                    val base = item.widthPx.toFloat() / item.heightPx.toFloat()
                    if (draft.rotation % 180f != 0f) 1f / base else base
                } else {
                    0.75f
                }
                val aspect = draft.cropAspect ?: originalAspect
                val density = LocalDensity.current
                var frameWidth = maxWidth
                var frameHeight = frameWidth / aspect
                if (frameHeight > maxHeight) {
                    frameHeight = maxHeight
                    frameWidth = frameHeight * aspect
                }
                val frameWidthPx = with(density) { frameWidth.toPx() }
                val frameHeightPx = with(density) { frameHeight.toPx() }
                Box(
                    modifier = Modifier
                        .size(frameWidth, frameHeight)
                        .border(1.5.dp, Color.White)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(0.dp))
                    ) {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(
                                ColorMatrix(editColorMatrix(draft))
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val straightenScale = 1f + abs(draft.straighten) / 90f
                                    scaleX = straightenScale * if (draft.flip) -1f else 1f
                                    scaleY = straightenScale
                                    rotationZ = draft.rotation + draft.straighten
                                    rotationX = draft.skewV
                                    rotationY = draft.skewP
                                    cameraDistance = 12f * density.density
                                }
                        )
                    }
                    CropHandle(Alignment.TopStart, -2, -2, true, true, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory) {
                        draft = it
                    }
                    CropHandle(Alignment.TopEnd, 2, -2, false, true, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory) {
                        draft = it
                    }
                    CropHandle(Alignment.BottomStart, -2, 2, true, false, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory) {
                        draft = it
                    }
                    CropHandle(Alignment.BottomEnd, 2, 2, false, false, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory) {
                        draft = it
                    }
                    EdgeHandle(Alignment.TopCenter, true, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory) {
                        draft = it
                    }
                    EdgeHandle(Alignment.BottomCenter, false, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory) {
                        draft = it
                    }
                    EdgeHandle(Alignment.CenterStart, true, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory, vertical = true) {
                        draft = it
                    }
                    EdgeHandle(Alignment.CenterEnd, false, frameWidthPx, frameHeightPx, draft, draft.lockRatio, ::pushHistory, vertical = true) {
                        draft = it
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(142.dp)) {
                when (tab) {
                    0 -> Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                            .liquidGlass(RoundedCornerShape(24.dp), useLens = false)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AdjustRow("Brightness", draft.brightness, ::pushHistory) {
                            draft = draft.copy(brightness = it)
                        }
                        AdjustRow("Contrast", draft.contrast, ::pushHistory) {
                            draft = draft.copy(contrast = it)
                        }
                        AdjustRow("Saturation", draft.saturation, ::pushHistory) {
                            draft = draft.copy(saturation = it)
                        }
                    }
                    1 -> LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                            .liquidGlass(RoundedCornerShape(24.dp), useLens = false)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
                            .padding(vertical = 10.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(15.dp)
                    ) {
                        itemsIndexed(presets) { index, preset ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(60.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { update(draft.copy(preset = index)) }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .then(
                                            if (draft.preset == index) {
                                                Modifier.border(2.5.dp, Color.White, RoundedCornerShape(13.dp))
                                                    .padding(2.dp)
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(Color(0xFF1C1C1E))
                                ) {
                                    AsyncImage(
                                        model = item.uri,
                                        contentDescription = preset.name,
                                        contentScale = ContentScale.Crop,
                                        colorFilter = ColorFilter.colorMatrix(
                                            ColorMatrix(editColorMatrix(draft, index))
                                        ),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Text(
                                    text = preset.name,
                                    color = if (draft.preset == index) Color.White else Color(0xFFC9C9CE),
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                    3 -> FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ratios.forEach { (name, value) ->
                            val selected = draft.ratioName == name
                            Box(
                                modifier = Modifier
                                    .height(42.dp)
                                    .then(
                                        if (selected) {
                                            Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                                        } else {
                                            Modifier.liquidGlass(RoundedCornerShape(50))
                                                .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                        }
                                    )
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        update(
                                            draft.copy(
                                                ratioName = name,
                                                cropAspect = if (name == "Original") null else value
                                            )
                                        )
                                        tab = 2
                                    }
                                    .padding(horizontal = 19.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = name,
                                    color = if (selected) Color.Black else Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    else -> Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)
                        ) {
                            AxisButton(0, axis) { axis = 0 }
                            AxisButton(1, axis) { axis = 1 }
                            AxisButton(2, axis) { axis = 2 }
                        }
                        val axisValue = when (axis) {
                            0 -> draft.straighten
                            1 -> draft.skewV
                            else -> draft.skewP
                        }
                        Ruler(axisValue, ::pushHistory) { newValue ->
                            draft = when (axis) {
                                0 -> draft.copy(straighten = newValue.coerceIn(-45f, 45f))
                                1 -> draft.copy(skewV = newValue.coerceIn(-20f, 20f))
                                else -> draft.copy(skewP = newValue.coerceIn(-20f, 20f))
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Row(
                    modifier = Modifier
                        .liquidGlass(RoundedCornerShape(50))
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                        .padding(4.dp)
                ) {
                    EditorTab("Adjust", tab == 0, { DialIcon(it, Modifier.size(18.dp)) }) { tab = 0 }
                    EditorTab("Filters", tab == 1, { FilterCirclesIcon(it, Modifier.size(18.dp)) }) { tab = 1 }
                    EditorTab("Crop", tab == 2 || tab == 3, { CropIcon(it, Modifier.size(18.dp)) }) { tab = 2 }
                }
            }
        }
    }

    if (moreOpen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    moreOpen = false
                }
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 104.dp, end = 16.dp)
                    .width(280.dp)
                    .liquidGlass(RoundedCornerShape(16.dp), useLens = false)
                    .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(vertical = 6.dp)
            ) {
                EditorMenuRow("Copy Edits", draft.hasEdits) {
                    copiedEdits = draft
                    moreOpen = false
                }
                EditorMenuRow("Paste Edits", copiedEdits != null) {
                    copiedEdits?.let { update(it) }
                    moreOpen = false
                }
                EditorMenuDivider()
                EditorMenuRow("Save as Duplicate", draft.hasEdits && !saving) {
                    moreOpen = false
                    saving = true
                    val stateToSave = draft
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { saveEditedCopy(context, item.uri, stateToSave) }
                        }
                        saving = false
                    }
                }
                EditorMenuDivider()
                EditorMenuRow("Undo", history.isNotEmpty()) {
                    if (history.isNotEmpty()) {
                        future = future + draft
                        draft = history.last()
                        history = history.dropLast(1)
                    }
                    moreOpen = false
                }
                EditorMenuRow("Redo", future.isNotEmpty()) {
                    if (future.isNotEmpty()) {
                        history = history + draft
                        draft = future.last()
                        future = future.dropLast(1)
                    }
                    moreOpen = false
                }
                EditorMenuDivider()
                EditorMenuRow(
                    if (draft.lockRatio) "Unlock Aspect Ratio" else "Lock Aspect Ratio",
                    true,
                    checked = draft.lockRatio
                ) {
                    draft = draft.copy(lockRatio = !draft.lockRatio)
                    moreOpen = false
                }
            }
        }
    }
        }
    }
}

@Composable
private fun EditorPill(name: String, dim: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(37.dp)
            .liquidGlass(RoundedCornerShape(50))
            .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(horizontal = 17.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name,
            color = if (dim) Color(0xFFAEAEB2) else Color.White,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun EditorToolButton(icon: @Composable () -> Unit, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 39.dp)
            .clip(RoundedCornerShape(50))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun EditorTab(
    name: String,
    selected: Boolean,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit
) {
    val color = if (selected) Color.White else Color(0xFFB9B9BF)
    Column(
        modifier = Modifier
            .width(78.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(top = 5.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFFD60A))
            )
        } else {
            Spacer(modifier = Modifier.height(4.dp))
        }
        icon(color)
        Text(text = name, color = color, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun AxisButton(index: Int, selectedAxis: Int, onClick: () -> Unit) {
    val selected = index == selectedAxis
    Box(
        modifier = Modifier
            .size(55.dp)
            .liquidGlass(CircleShape)
            .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent, CircleShape)
            .border(
                1.dp,
                if (selected) Color.White else Color.White.copy(alpha = 0.30f),
                CircleShape
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        when (index) {
            0 -> AxisStraightenIcon(Color.White, Modifier.size(25.dp))
            1 -> AxisVerticalIcon(Color.White, Modifier.size(25.dp))
            else -> AxisHorizontalIcon(Color.White, Modifier.size(25.dp))
        }
    }
}

@Composable
private fun Ruler(value: Float, onDragStart: () -> Unit, onValueChange: (Float) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    val currentValue by rememberUpdatedState(value)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(64.dp)
            .liquidGlass(RoundedCornerShape(18.dp), useLens = false)
            .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
            .padding(vertical = 4.dp)
            .pointerInput(Unit) {
                val pxPerDegree = 3.dp.toPx()
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dragging = true
                        val startValue = currentValue
                        var totalDrag = 0f
                        currentOnDragStart()
                        var up = false
                        while (!up) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                up = true
                            } else {
                                val delta = change.position.x - change.previousPosition.x
                                if (delta != 0f) {
                                    change.consume()
                                    totalDrag += delta
                                    currentOnValueChange(startValue + totalDrag / pxPerDegree)
                                }
                            }
                        }
                        dragging = false
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val spacing = 13.dp.toPx()
            val offsetPx = (-value * 3.dp.toPx()) % spacing
            var x = size.width / 2f + offsetPx
            while (x > 0f) x -= spacing
            while (x < size.width) {
                val distanceFromCenter = abs(x - size.width / 2f) / (size.width / 2f)
                val alpha = (1f - distanceFromCenter).coerceIn(0.08f, 0.55f)
                drawLine(
                    color = Color.White.copy(alpha = alpha),
                    start = Offset(x, 9.dp.toPx()),
                    end = Offset(x, size.height - 9.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
                x += spacing
            }
            drawLine(
                color = Color(0xFFFFD60A),
                start = Offset(size.width / 2f, 5.dp.toPx()),
                end = Offset(size.width / 2f, size.height - 5.dp.toPx()),
                strokeWidth = 2.5.dp.toPx()
            )
        }
        if (dragging) {
            Text(
                text = "${value.roundToInt()}°",
                color = Color(0xFFFFD60A),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

@Composable
private fun AdjustRow(
    name: String,
    value: Float,
    onChangeStart: () -> Unit,
    onValueChange: (Float) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(34.dp)
    ) {
        Text(text = name, color = Color(0xFFECECF0), fontSize = 12.5.sp, modifier = Modifier.width(76.dp))
        GlassSlider(value, onChangeStart, onValueChange, Modifier.weight(1f))
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = value.roundToInt().toString(),
            color = Color(0xFFC7C7CC),
            fontSize = 12.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(32.dp)
        )
    }
}

@Composable
private fun GlassSlider(
    value: Float,
    onChangeStart: () -> Unit,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var recorded by remember { mutableStateOf(false) }
    val currentOnChangeStart by rememberUpdatedState(onChangeStart)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    BoxWithConstraints(
        modifier = modifier
            .height(34.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        if (!recorded) {
                            currentOnChangeStart()
                            recorded = true
                        }
                        currentOnValueChange((down.position.x / size.width).coerceIn(0f, 1f) * 200f - 100f)
                        var up = false
                        while (!up) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                up = true
                            } else {
                                change.consume()
                                currentOnValueChange(
                                    (change.position.x / size.width).coerceIn(0f, 1f) * 200f - 100f
                                )
                            }
                        }
                        recorded = false
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val fraction = ((value + 100f) / 200f).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.18f))
        )
        Box(
            modifier = Modifier
                .offset(x = maxWidth * 0.5f - 0.5.dp)
                .width(1.dp)
                .height(12.dp)
                .background(Color.White.copy(alpha = 0.45f))
        )
        Box(
            modifier = Modifier
                .offset(x = if (fraction >= 0.5f) maxWidth * 0.5f else maxWidth * fraction)
                .width(maxWidth * abs(fraction - 0.5f))
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.65f))
        )
        Box(
            modifier = Modifier
                .offset(x = maxWidth * fraction - 11.dp)
                .size(22.dp)
                .shadow(8.dp, CircleShape, clip = false)
                .liquidGlass(CircleShape)
                .border(0.5.dp, Color.White.copy(alpha = 0.45f), CircleShape)
        )
    }
}

@Composable
private fun EditorMenuRow(
    name: String,
    enabled: Boolean,
    checked: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(47.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled
            ) { onClick() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            color = if (enabled) Color.White else Color(0xFF636366),
            fontSize = 16.sp,
            modifier = Modifier.weight(1f)
        )
        if (checked) CheckIcon(Color.White, Modifier.size(15.dp))
    }
}

@Composable
private fun EditorMenuDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(0.5.dp)
            .background(Color.White.copy(alpha = 0.14f))
    )
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.CropHandle(
    alignment: Alignment,
    offsetX: Int,
    offsetY: Int,
    left: Boolean,
    top: Boolean,
    frameWidthPx: Float,
    frameHeightPx: Float,
    draft: EditState,
    locked: Boolean,
    onDragStart: () -> Unit,
    onDraftChange: (EditState) -> Unit
) {
    val currentFrameWidth by rememberUpdatedState(frameWidthPx)
    val currentFrameHeight by rememberUpdatedState(frameHeightPx)
    val currentDraft by rememberUpdatedState(draft)
    val currentOnDraftChange by rememberUpdatedState(onDraftChange)
    Box(
        modifier = Modifier
            .align(alignment)
            .offset(x = offsetX.dp, y = offsetY.dp)
            .size(34.dp)
            .pointerInput(locked) {
                if (!locked) {
                    detectDragGestures(
                        onDragStart = { onDragStart() }
                    ) { change, dragAmount ->
                        change.consume()
                        val signX = if (left) -1f else 1f
                        val signY = if (top) -1f else 1f
                        val newWidth = (currentFrameWidth + dragAmount.x * signX).coerceAtLeast(110f)
                        val newHeight = (currentFrameHeight + dragAmount.y * signY).coerceAtLeast(110f)
                        currentOnDraftChange(
                            currentDraft.copy(
                                cropAspect = (newWidth / newHeight).coerceIn(0.3f, 3f),
                                ratioName = "Free"
                            )
                        )
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.size(22.dp).align(
            when {
                left && top -> Alignment.TopStart
                !left && top -> Alignment.TopEnd
                left -> Alignment.BottomStart
                else -> Alignment.BottomEnd
            }
        )) {
            val stroke = 3.5.dp.toPx()
            val horizontalStart = if (left) Offset(0f, if (top) stroke / 2 else size.height - stroke / 2)
            else Offset(0f, if (top) stroke / 2 else size.height - stroke / 2)
            drawLine(
                Color.White,
                horizontalStart,
                Offset(size.width, horizontalStart.y),
                strokeWidth = stroke
            )
            val verticalX = if (left) stroke / 2 else size.width - stroke / 2
            drawLine(
                Color.White,
                Offset(verticalX, 0f),
                Offset(verticalX, size.height),
                strokeWidth = stroke
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.EdgeHandle(
    alignment: Alignment,
    startSide: Boolean,
    frameWidthPx: Float,
    frameHeightPx: Float,
    draft: EditState,
    locked: Boolean,
    onDragStart: () -> Unit,
    vertical: Boolean = false,
    onDraftChange: (EditState) -> Unit
) {
    val currentFrameWidth by rememberUpdatedState(frameWidthPx)
    val currentFrameHeight by rememberUpdatedState(frameHeightPx)
    val currentDraft by rememberUpdatedState(draft)
    val currentOnDraftChange by rememberUpdatedState(onDraftChange)
    Box(
        modifier = Modifier
            .align(alignment)
            .size(if (vertical) 24.dp else 34.dp, if (vertical) 34.dp else 24.dp)
            .pointerInput(locked, vertical) {
                if (!locked) {
                    detectDragGestures(onDragStart = { onDragStart() }) { change, dragAmount ->
                        change.consume()
                        val newAspect = if (vertical) {
                            val sign = if (startSide) -1f else 1f
                            ((currentFrameWidth + dragAmount.x * sign).coerceAtLeast(110f) / currentFrameHeight)
                        } else {
                            val sign = if (startSide) -1f else 1f
                            (currentFrameWidth / (currentFrameHeight + dragAmount.y * sign).coerceAtLeast(110f))
                        }
                        currentOnDraftChange(
                            currentDraft.copy(
                                cropAspect = newAspect.coerceIn(0.3f, 3f),
                                ratioName = "Free"
                            )
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(if (vertical) 4.dp else 24.dp, if (vertical) 24.dp else 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White)
        )
    }
}
