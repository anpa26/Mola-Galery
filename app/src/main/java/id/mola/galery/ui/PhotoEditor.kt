package id.mola.galery.ui

import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.MolaGlass
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.LiquidBottomTab
import id.mola.galery.ui.glass.LiquidBottomTabs
import id.mola.galery.ui.glass.rememberGlassBackdrop

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import id.mola.galery.data.AiEnhance
import id.mola.galery.data.EraserStroke
import id.mola.galery.data.AiEraserModel
import id.mola.galery.data.FeatureModel
import id.mola.galery.data.ModelTier
import id.mola.galery.data.OptionalModelPack
import id.mola.galery.data.StabilizerModel
import id.mola.galery.data.isMolaLighterEnhanceEnabled
import id.mola.galery.data.isMolaLighterEraserEnabled
import id.mola.galery.data.isMolaLighterStabilizerEnabled
import id.mola.galery.data.MagicEraser
import id.mola.galery.data.VideoEditOptions
import id.mola.galery.data.VideoStabilize
import id.mola.galery.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
    val exposure: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val sharpness: Float = 0f,
    val vignette: Float = 0f,
    val bokeh: Float = 0f,
    val preset: Int = 0,
    val presetIntensity: Float = 100f,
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

private fun channelMatrix(r: Float, g: Float, b: Float, shift: Float = 0f): FloatArray = floatArrayOf(
    r, 0f, 0f, 0f, shift,
    0f, g, 0f, 0f, shift,
    0f, 0f, b, 0f, shift,
    0f, 0f, 0f, 1f, 0f
)

fun editColorMatrix(state: EditState, presetOverride: Int? = null): FloatArray {
    val preset = presets[(presetOverride ?: state.preset).coerceIn(presets.indices)]
    var matrix = identityMatrix()
    matrix = multiplyMatrix(
        contrastBrightnessMatrix(1f + state.contrast / 100f, 1f + state.brightness / 100f),
        matrix
    )
    matrix = multiplyMatrix(saturationMatrix(1f + state.saturation / 100f), matrix)
    val exposureScale = Math.pow(2.0, state.exposure / 100.0).toFloat()
    matrix = multiplyMatrix(channelMatrix(exposureScale, exposureScale, exposureScale), matrix)
    matrix = multiplyMatrix(
        contrastBrightnessMatrix(1f + state.highlights / 250f, 1f + state.highlights / 400f), matrix
    )
    matrix = multiplyMatrix(channelMatrix(1f, 1f, 1f, state.shadows * 0.45f), matrix)
    matrix = multiplyMatrix(
        channelMatrix(1f + state.warmth / 220f, 1f + state.warmth / 600f, 1f - state.warmth / 220f), matrix
    )
    matrix = multiplyMatrix(
        channelMatrix(1f + state.tint / 350f, 1f - state.tint / 220f, 1f + state.tint / 350f), matrix
    )
    if (state.sharpness > 0f) {
        matrix = multiplyMatrix(contrastBrightnessMatrix(1f + state.sharpness / 500f, 1f), matrix)
    }
    val intensity = if (presetOverride != null && presetOverride != state.preset) {
        1f
    } else {
        (state.presetIntensity / 100f).coerceIn(0f, 1f)
    }
    matrix = multiplyMatrix(saturationMatrix(1f + (preset.saturation - 1f) * intensity), matrix)
    matrix = multiplyMatrix(
        contrastBrightnessMatrix(
            1f + (preset.contrast - 1f) * intensity,
            1f + (preset.brightness - 1f) * intensity
        ),
        matrix
    )
    if (preset.sepia > 0f) matrix = multiplyMatrix(sepiaMatrix(preset.sepia * intensity), matrix)
    if (preset.hueDegrees != 0f) matrix = multiplyMatrix(hueMatrix(preset.hueDegrees * intensity), matrix)
    if (preset.grayscale > 0f) {
        matrix = multiplyMatrix(saturationMatrix(1f - preset.grayscale * intensity), matrix)
    }
    return matrix
}


private fun blurredBitmap(source: android.graphics.Bitmap, strength: Float): android.graphics.Bitmap {
    val factor = (1f - (strength / 100f).coerceIn(0f, 1f) * 0.92f).coerceAtLeast(0.04f)
    val smallWidth = (source.width * factor).roundToInt().coerceAtLeast(1)
    val smallHeight = (source.height * factor).roundToInt().coerceAtLeast(1)
    val small = android.graphics.Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true)
    return android.graphics.Bitmap.createScaledBitmap(small, source.width, source.height, true)
}

private fun sharpenedBitmap(source: android.graphics.Bitmap, amount: Float): android.graphics.Bitmap {
    if (amount == 0f) return source
    if (amount < 0f) return blurredBitmap(source, -amount * 0.6f)
    val a = amount / 100f * 0.8f
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val out = pixels.copyOf()
    for (y in 1 until height - 1) {
        for (x in 1 until width - 1) {
            val i = y * width + x
            var r = 0f; var g = 0f; var b = 0f
            val center = pixels[i]
            r += android.graphics.Color.red(center) * (1f + 4f * a)
            g += android.graphics.Color.green(center) * (1f + 4f * a)
            b += android.graphics.Color.blue(center) * (1f + 4f * a)
            for (n in intArrayOf(i - 1, i + 1, i - width, i + width)) {
                r -= android.graphics.Color.red(pixels[n]) * a
                g -= android.graphics.Color.green(pixels[n]) * a
                b -= android.graphics.Color.blue(pixels[n]) * a
            }
            out[i] = android.graphics.Color.rgb(
                r.roundToInt().coerceIn(0, 255),
                g.roundToInt().coerceIn(0, 255),
                b.roundToInt().coerceIn(0, 255)
            )
        }
    }
    return android.graphics.Bitmap.createBitmap(out, width, height, android.graphics.Bitmap.Config.ARGB_8888)
}

private fun applyBokehAndVignette(
    source: android.graphics.Bitmap,
    state: EditState
): android.graphics.Bitmap {
    if (state.bokeh <= 0f && state.vignette == 0f) return source
    var result = source
    if (state.bokeh > 0f) {
        val blurred = blurredBitmap(source, state.bokeh)
        val composed = android.graphics.Bitmap.createBitmap(
            source.width, source.height, android.graphics.Bitmap.Config.ARGB_8888
        )
        val canvas = android.graphics.Canvas(composed)
        canvas.drawBitmap(blurred, 0f, 0f, null)
        val sharpLayer = android.graphics.Bitmap.createBitmap(
            source.width, source.height, android.graphics.Bitmap.Config.ARGB_8888
        )
        val sharpCanvas = android.graphics.Canvas(sharpLayer)
        sharpCanvas.drawBitmap(source, 0f, 0f, null)
        val radius = kotlin.math.max(source.width, source.height) * 0.42f
        val maskPaint = android.graphics.Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
            shader = android.graphics.RadialGradient(
                source.width / 2f, source.height / 2f, radius,
                intArrayOf(android.graphics.Color.WHITE, android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        sharpCanvas.drawRect(0f, 0f, source.width.toFloat(), source.height.toFloat(), maskPaint)
        canvas.drawBitmap(sharpLayer, 0f, 0f, null)
        result = composed
    }
    if (state.vignette != 0f) {
        val canvas = android.graphics.Canvas(result)
        val alpha = (abs(state.vignette) / 100f * 190f).roundToInt().coerceIn(0, 255)
        val edge = if (state.vignette > 0f) {
            android.graphics.Color.argb(alpha, 0, 0, 0)
        } else {
            android.graphics.Color.argb(alpha, 255, 255, 255)
        }
        val radius = kotlin.math.max(result.width, result.height) * 0.75f
        val paint = android.graphics.Paint().apply {
            shader = android.graphics.RadialGradient(
                result.width / 2f, result.height / 2f, radius,
                intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, edge),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, result.width.toFloat(), result.height.toFloat(), paint)
    }
    return result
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
    var result = android.graphics.Bitmap.createBitmap(
        working.width, working.height, android.graphics.Bitmap.Config.ARGB_8888
    )
    val canvas = android.graphics.Canvas(result)
    val paint = android.graphics.Paint().apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(
            android.graphics.ColorMatrix(editColorMatrix(state))
        )
    }
    canvas.drawBitmap(working, 0f, 0f, paint)
    result = applyBokehAndVignette(sharpenedBitmap(result, state.sharpness), state)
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
    ForceDarkEffect()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember(item.uri) { mutableStateOf(initialState) }
    var tab by remember(item.uri) { mutableIntStateOf(if (item.video) 5 else 2) }
    var axis by remember(item.uri) { mutableIntStateOf(0) }
    var adjustTool by remember(item.uri) { mutableIntStateOf(0) }
    var moreOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var enhanceScale by remember { mutableIntStateOf(2) }
    var enhanceDenoise by remember { mutableStateOf(50f) }
    var enhanceProgress by remember { mutableStateOf<Float?>(null) }
    var enhanceMessage by remember { mutableStateOf<String?>(null) }
    var enhanceJob by remember { mutableStateOf<Job?>(null) }
    var enhancedBitmap by remember(item.uri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var stabilizeStrength by remember { mutableStateOf(60f) }
    var stabilizeQuality by remember { mutableStateOf(50f) }
    var stabilizedFile by remember(item.uri) { mutableStateOf<java.io.File?>(null) }
    var trimStartMs by remember(item.uri) { mutableLongStateOf(0L) }
    var trimEndMs by remember(item.uri) {
        mutableLongStateOf(if (item.durationMs > 0L) item.durationMs else Long.MAX_VALUE)
    }
    var videoExporting by remember { mutableStateOf(false) }
    var aiMode by remember(item.uri) { mutableIntStateOf(0) }
    var enhanceTier by remember(item.uri) { mutableStateOf(FeatureModel.effectiveTier(context)) }
    var eraserTier by remember(item.uri) { mutableStateOf(AiEraserModel.effectiveTier(context)) }
    var stabilizerTier by remember(item.uri) { mutableStateOf(StabilizerModel.effectiveTier(context)) }
    val lighterStabilizer = remember(item.uri) { isMolaLighterStabilizerEnabled(context) }
    val lighterEnhance = remember(item.uri) { isMolaLighterEnhanceEnabled(context) }
    val lighterEraser = remember(item.uri) { isMolaLighterEraserEnabled(context) }
    var modelDropdown by remember { mutableStateOf<ModelDropdownRequest?>(null) }
    var brushSize by remember { mutableIntStateOf(35) }
    var eraserStrokes by remember(item.uri) { mutableStateOf<List<EraserStroke>>(emptyList()) }
    var eraserRedo by remember(item.uri) { mutableStateOf<List<EraserStroke>>(emptyList()) }
    var currentStrokePoints by remember(item.uri) { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var erasedBitmap by remember(item.uri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var erasedBeforeBitmap by remember(item.uri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var showBefore by remember(item.uri) { mutableStateOf(false) }
    var videoPlaying by remember(item.uri) { mutableStateOf(true) }
    var videoPositionMs by remember(item.uri) { mutableLongStateOf(0L) }
    var videoSeekMs by remember(item.uri) { mutableLongStateOf(0L) }
    var videoSeekAbsoluteMs by remember(item.uri) { mutableLongStateOf(0L) }
    var videoSeekNonce by remember(item.uri) { mutableIntStateOf(0) }
    var scrubWasPlaying by remember(item.uri) { mutableStateOf(false) }

    fun seekVideoTo(absoluteMs: Long) {
        val endMs = if (trimEndMs == Long.MAX_VALUE) {
            absoluteMs
        } else {
            maxOf(trimStartMs, trimEndMs - 50L)
        }
        val targetMs = absoluteMs.coerceIn(trimStartMs, maxOf(trimStartMs, endMs))
        videoPositionMs = targetMs
        videoSeekAbsoluteMs = targetMs
        videoSeekMs = if (stabilizedFile != null) {
            (targetMs - trimStartMs).coerceAtLeast(0L)
        } else {
            targetMs
        }
        videoSeekNonce++
    }
    var history by remember(item.uri) { mutableStateOf<List<EditState>>(emptyList()) }
    var future by remember(item.uri) { mutableStateOf<List<EditState>>(emptyList()) }

    LaunchedEffect(enhanceMessage) {
        if (enhanceMessage != null && enhanceMessage != "Cancelling...") {
            delay(3500)
            enhanceMessage = null
        }
    }

    LaunchedEffect(draft.flip, draft.rotation, draft.cropAspect) {
        eraserStrokes = emptyList()
        eraserRedo = emptyList()
        currentStrokePoints = emptyList()
    }

    fun pushHistory() {
        history = (history + draft).takeLast(40)
        future = emptyList()
    }

    fun update(newState: EditState, record: Boolean = true) {
        if (record) pushHistory()
        draft = newState
    }

    fun videoOptions(stabilize: Boolean): VideoEditOptions = VideoEditOptions(
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        colorMatrix = editColorMatrix(draft),
        cropAspect = draft.cropAspect,
        flip = draft.flip,
        rotationDegrees = draft.rotation,
        straightenDegrees = draft.straighten,
        skewVertical = draft.skewV,
        skewPerspective = draft.skewP,
        sharpness = draft.sharpness,
        vignette = draft.vignette,
        bokeh = draft.bokeh,
        stabilize = stabilize,
        stabilizeStrength = stabilizeStrength,
        stabilizeQuality = stabilizeQuality
    )

    val hasTrimEdits = item.video &&
        (trimStartMs > 0L || (item.durationMs > 0L && trimEndMs < item.durationMs))

    LaunchedEffect(draft, trimStartMs, trimEndMs, stabilizeStrength, stabilizeQuality) {
        if (item.video && enhanceProgress == null) stabilizedFile = null
    }

    LaunchedEffect(
        item.video, item.uri, trimStartMs, trimEndMs, stabilizeQuality,
        stabilizerTier, lighterStabilizer, enhanceProgress != null
    ) {
        if (!item.video || enhanceProgress != null) return@LaunchedEffect
        if (!lighterStabilizer && !StabilizerModel.isDownloaded(context)) {
            return@LaunchedEffect
        }
        delay(900)
        VideoStabilize.precompute(
            context,
            item.uri,
            VideoEditOptions(
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                stabilize = true,
                stabilizeQuality = stabilizeQuality
            )
        )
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
                model = coil3.request.ImageRequest.Builder(LocalContext.current)
                    .data(item.uri).size(720).build(),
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
            Box(
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                enhanceMessage?.let { message ->
                    Box(
                        modifier = Modifier.widthIn(max = 230.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.32f, blurDp = 2f)
                            .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            message,
                            color = Color.White, fontSize = 12.sp, lineHeight = 14.sp,
                            textAlign = TextAlign.Center, maxLines = 2
                        )
                    }
                }
            }
            EditorPill(
                if (saving) "Saving..." else "Done",
                dim = (!draft.hasEdits && !hasTrimEdits && enhancedBitmap == null &&
                    erasedBitmap == null && stabilizedFile == null) ||
                    saving || enhanceProgress != null
            ) {
                if (!saving && enhanceProgress == null) {
                    saving = true
                    val stateToSave = draft
                    val bitmapToSave = enhancedBitmap
                    val erasedToSave = erasedBitmap
                    val videoToSave = stabilizedFile
                    val needsVideoExport = item.video && videoToSave == null &&
                        (stateToSave.hasEdits || hasTrimEdits)
                    val optionsToSave = if (needsVideoExport) videoOptions(false) else null
                    scope.launch {
                        var exportFailed = false
                        val ok = try {
                            val exported = if (optionsToSave != null) {
                                videoExporting = true
                                enhanceProgress = 0f
                                val progressFlow = MutableStateFlow(0f)
                                val watcher = launch {
                                    progressFlow.collect { enhanceProgress = it }
                                }
                                try {
                                    withContext(Dispatchers.Default) {
                                        VideoStabilize.export(
                                            context, item.uri, optionsToSave
                                        ) { value -> progressFlow.value = value }
                                    }
                                } finally {
                                    watcher.cancel()
                                    enhanceProgress = null
                                    videoExporting = false
                                }
                            } else {
                                null
                            }
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    when {
                                        exported != null ->
                                            VideoStabilize.saveToGallery(context, exported)
                                        videoToSave != null ->
                                            VideoStabilize.saveToGallery(context, videoToSave)
                                        erasedToSave != null ->
                                            MagicEraser.saveBitmap(
                                                context,
                                                erasedToSave
                                            )
                                        bitmapToSave != null ->
                                            AiEnhance.saveBitmap(
                                                context,
                                                bitmapToSave
                                            )
                                        else ->
                                            saveEditedCopy(context, item.uri, stateToSave)
                                    }
                                }.isSuccess
                            }
                        } catch (error: CancellationException) {
                            exportFailed = true
                            false
                        } catch (error: Throwable) {
                            exportFailed = true
                            false
                        }
                        saving = false
                        if (ok || (!exportFailed && bitmapToSave == null &&
                                erasedToSave == null && videoToSave == null &&
                                optionsToSave == null)
                        ) {
                            onDone(stateToSave)
                        } else {
                            if (item.video) tab = 5 else tab = 4
                            enhanceMessage = when {
                                item.video -> "Could not save edited video."
                                erasedToSave != null -> "Could not save erased photo."
                                else -> "Could not save enhanced photo."
                            }
                        }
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
                    .liquidGlass(RoundedCornerShape(50), pressEffect = true)
                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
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
                    .liquidGlass(RoundedCornerShape(50), pressEffect = true)
                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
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
            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val originalAspect = if (item.widthPx > 0 && item.heightPx > 0) {
                    val base = item.widthPx.toFloat() / item.heightPx.toFloat()
                    if (draft.rotation % 180f != 0f) 1f / base else base
                } else {
                    16f / 9f
                }
                val aspect = draft.cropAspect ?: originalAspect
                var frameWidth = maxWidth
                var frameHeight = frameWidth / aspect
                if (frameHeight > maxHeight) {
                    frameHeight = maxHeight
                    frameWidth = frameHeight * aspect
                }
                Box(
                    modifier = Modifier.size(frameWidth, frameHeight)
                        .clip(RoundedCornerShape(0.dp))
                        .border(1.5.dp, Color.White)
                ) {
                    val stabilized = stabilizedFile
                    if (stabilized != null && enhanceProgress == null) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            EditorVideoPreview(
                                Uri.fromFile(stabilized), item.widthPx, item.heightPx,
                                playing = videoPlaying,
                                onTogglePlay = { videoPlaying = !videoPlaying },
                                onPositionChanged = { videoPositionMs = trimStartMs + it },
                                seekRequestMs = videoSeekMs,
                                seekNonce = videoSeekNonce,
                                trimStartMs = 0L,
                                trimEndMs = trimEndMs - trimStartMs,
                                modifier = Modifier.fillMaxSize().graphicsLayer {
                                    alpha = if (showBefore) 0f else 1f
                                }
                            )
                            EditorVideoPreview(
                                item.uri, item.widthPx, item.heightPx,
                                playing = videoPlaying,
                                onTogglePlay = { videoPlaying = !videoPlaying },
                                showPlayIcon = false,
                                showControls = false,
                                interactive = false,
                                seekRequestMs = videoSeekAbsoluteMs,
                                seekNonce = videoSeekNonce,
                                trimStartMs = trimStartMs,
                                trimEndMs = trimEndMs,
                                cropAspect = draft.cropAspect,
                                modifier = Modifier.fillMaxSize().graphicsLayer {
                                    alpha = if (showBefore) 1f else 0f
                                }
                            )
                        }
                    } else {
                        EditorVideoPreview(
                            item.uri, item.widthPx, item.heightPx,
                            playing = videoPlaying && enhanceProgress == null,
                            onTogglePlay = { videoPlaying = !videoPlaying },
                            onPositionChanged = { videoPositionMs = it },
                            seekRequestMs = videoSeekMs,
                            seekNonce = videoSeekNonce,
                            trimStartMs = trimStartMs,
                            trimEndMs = trimEndMs,
                            cropAspect = draft.cropAspect,
                            colorMatrix = editColorMatrix(draft),
                            flip = draft.flip,
                            rotationDegrees = draft.rotation + draft.straighten,
                            straightenDegrees = draft.straighten,
                            skewVertical = draft.skewV,
                            skewPerspective = draft.skewP,
                            vignette = draft.vignette,
                            bokeh = draft.bokeh,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    enhanceProgress?.let { progress ->
                        LiquidFillLoading(
                            progress, Modifier.fillMaxSize(),
                            if (videoExporting) "Exporting" else "Stabilizing"
                        )
                    }
                    if (stabilizedFile != null && enhanceProgress == null) {
                        Box(
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                                .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.32f, blurDp = 2f)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                if (showBefore) "Before" else "After",
                                color = Color.White, fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 12.dp, bottom = 72.dp)
                                .size(44.dp)
                                .liquidGlass(CircleShape, tintAlpha = 0.32f, blurDp = 2f, pressEffect = true)
                                .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), CircleShape)
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            showBefore = true
                                            tryAwaitRelease()
                                            showBefore = false
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            CompareIcon(Color.White, Modifier.size(22.dp))
                        }
                    }
                }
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
                        Box(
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
                        ) {
                            val previewFilter = ColorFilter.colorMatrix(ColorMatrix(editColorMatrix(draft)))
                            val blurRadius = (draft.bokeh / 100f * 18f).dp +
                                if (draft.sharpness < 0f) (-draft.sharpness / 100f * 6f).dp else 0.dp
                            val enhanced = enhancedBitmap
                            val erased = erasedBitmap
                            val erasedBefore = erasedBeforeBitmap
                            if (erased != null && !showBefore) {
                                Image(
                                    bitmap = erased.asImageBitmap(),
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = previewFilter,
                                    modifier = Modifier.fillMaxSize()
                                        .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
                                )
                            } else if (erased != null && showBefore && erasedBefore != null) {
                                Image(
                                    bitmap = erasedBefore.asImageBitmap(),
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = previewFilter,
                                    modifier = Modifier.fillMaxSize()
                                        .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
                                )
                            } else if (enhanced != null && !showBefore) {
                                Image(
                                    bitmap = enhanced.asImageBitmap(),
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = previewFilter,
                                    modifier = Modifier.fillMaxSize()
                                        .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
                                )
                            } else {
                                AsyncImage(
                                    model = item.uri,
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = previewFilter,
                                    modifier = Modifier.fillMaxSize()
                                        .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
                                )
                            }
                            if (draft.bokeh > 0f) {
                                AsyncImage(
                                    model = item.uri,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = previewFilter,
                                    modifier = Modifier.fillMaxSize()
                                        .graphicsLayer { alpha = 0.99f }
                                        .drawWithContent {
                                            drawContent()
                                            drawRect(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(Color.White, Color.White, Color.Transparent),
                                                    center = center,
                                                    radius = size.maxDimension * 0.42f
                                                ),
                                                blendMode = BlendMode.DstIn
                                            )
                                        }
                                )
                            }
                            if (draft.vignette != 0f) {
                                val edgeColor = if (draft.vignette > 0f) Color.Black else Color.White
                                Box(
                                    modifier = Modifier.fillMaxSize().background(
                                        Brush.radialGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.Transparent,
                                                edgeColor.copy(alpha = abs(draft.vignette) / 100f * 0.75f)
                                            ),
                                            radius = frameWidthPx.coerceAtLeast(frameHeightPx) * 0.75f
                                        )
                                    )
                                )
                            }
                        }
                    }
                    if (tab == 4 && aiMode == 1 && enhanceProgress == null) {
                        val brushDiameter = 0.02f + brushSize / 100f * 0.18f
                        Canvas(
                            modifier = Modifier.fillMaxSize().pointerInput(brushDiameter) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val down = awaitFirstDown()
                                        down.consume()
                                        val points = mutableListOf(
                                            Pair(
                                                (down.position.x / size.width).coerceIn(0f, 1f),
                                                (down.position.y / size.height).coerceIn(0f, 1f)
                                            )
                                        )
                                        currentStrokePoints = points.toList()
                                        var up = false
                                        while (!up) {
                                            val event = awaitPointerEvent()
                                            for (change in event.changes) {
                                                change.consume()
                                                if (change.pressed) {
                                                    val point = Pair(
                                                        (change.position.x / size.width).coerceIn(0f, 1f),
                                                        (change.position.y / size.height).coerceIn(0f, 1f)
                                                    )
                                                    val last = points.last()
                                                    val dx = (point.first - last.first) * size.width
                                                    val dy = (point.second - last.second) * size.height
                                                    if (dx * dx + dy * dy > 16f) {
                                                        points.add(point)
                                                        currentStrokePoints = points.toList()
                                                    }
                                                } else {
                                                    up = true
                                                }
                                            }
                                        }
                                        eraserStrokes = eraserStrokes + EraserStroke(points.toList(), brushDiameter)
                                        eraserRedo = emptyList()
                                        currentStrokePoints = emptyList()
                                    }
                                }
                            }
                        ) {
                            val allStrokes = eraserStrokes.map { it.points to it.diameter } +
                                if (currentStrokePoints.isNotEmpty()) {
                                    listOf(currentStrokePoints to brushDiameter)
                                } else {
                                    emptyList()
                                }
                            for ((points, diameter) in allStrokes) {
                                val widthPx = diameter * size.width
                                if (points.size == 1) {
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.35f),
                                        radius = widthPx / 2f + 1.5.dp.toPx(),
                                        center = Offset(points[0].first * size.width, points[0].second * size.height)
                                    )
                                    drawCircle(
                                        color = Color(0xFFFF453A).copy(alpha = 0.45f),
                                        radius = widthPx / 2f,
                                        center = Offset(points[0].first * size.width, points[0].second * size.height)
                                    )
                                } else {
                                    val path = Path()
                                    path.moveTo(points[0].first * size.width, points[0].second * size.height)
                                    for (point in points.drop(1)) {
                                        path.lineTo(point.first * size.width, point.second * size.height)
                                    }
                                    drawPath(
                                        path,
                                        color = Color.White.copy(alpha = 0.35f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                                            width = widthPx + 3.dp.toPx(),
                                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                            join = androidx.compose.ui.graphics.StrokeJoin.Round
                                        )
                                    )
                                    drawPath(
                                        path,
                                        color = Color(0xFFFF453A).copy(alpha = 0.45f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                                            width = widthPx,
                                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                            join = androidx.compose.ui.graphics.StrokeJoin.Round
                                        )
                                    )
                                }
                            }
                        }
                    }
                    enhanceProgress?.let { progress ->
                        LiquidFillLoading(
                            progress, Modifier.fillMaxSize(),
                            if (aiMode == 1) "Erasing" else "Enhancing"
                        )
                    }
                    if ((enhancedBitmap != null || erasedBitmap != null) && enhanceProgress == null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .size(44.dp)
                                .liquidGlass(CircleShape, tintAlpha = 0.32f, blurDp = 2f, pressEffect = true)
                                .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), CircleShape)
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            showBefore = true
                                            tryAwaitRelease()
                                            showBefore = false
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            CompareIcon(Color.White, Modifier.size(22.dp))
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.32f, blurDp = 2f)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                if (showBefore) "Before" else "After",
                                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    if (!(tab == 4 && aiMode == 1)) {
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
        }

        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            Box(
                modifier = Modifier.fillMaxWidth().then(
                    if (tab == 3) {
                        Modifier.heightIn(min = 112.dp)
                    } else {
                        Modifier.height(
                            when (tab) {
                                0 -> 126.dp
                                1 -> 132.dp
                                4 -> if (item.video) 176.dp else 150.dp
                                5 -> 150.dp
                                else -> 128.dp
                            }
                        )
                    }
                )
            ) {
                when (tab) {
                    5 -> TrimTimeline(
                        uri = item.uri,
                        durationMs = item.durationMs,
                        startMs = trimStartMs,
                        endMs = trimEndMs,
                        positionMs = videoPositionMs,
                        enabled = enhanceProgress == null,
                        onSeek = { seekVideoTo(it) },
                        onScrubbing = { scrubbing ->
                            if (scrubbing) {
                                scrubWasPlaying = videoPlaying
                                videoPlaying = false
                            } else if (scrubWasPlaying) {
                                videoPlaying = true
                            }
                        }
                    ) { start, end ->
                        trimStartMs = start
                        trimEndMs = end
                    }
                    0 -> Column(modifier = Modifier.fillMaxWidth()) {
                        val tools = listOf(
                            "Brightness", "Contrast", "Saturation", "Exposure", "Highlights",
                            "Shadows", "Warmth", "Tint", "Sharpness", "Vignette", "Bokeh"
                        )
                        val values = listOf(
                            draft.brightness, draft.contrast, draft.saturation, draft.exposure,
                            draft.highlights, draft.shadows, draft.warmth, draft.tint,
                            draft.sharpness, draft.vignette, draft.bokeh
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(tools) { index, name ->
                                val selected = adjustTool == index
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.width(56.dp).clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { adjustTool = index }
                                ) {
                                    Box(
                                        modifier = Modifier.size(42.dp).then(
                                            if (selected) Modifier.liquidGlass(CircleShape, tintAlpha = 0.32f, blurDp = 2f, pressEffect = true)
                                                .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), CircleShape)
                                            else Modifier
                                        ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AdjustToolIcon(
                                            index,
                                            if (selected) Color(0xFFFF9F0A) else Color.White,
                                            Modifier.size(24.dp)
                                        )
                                    }
                                    Text(
                                        text = name,
                                        color = if (selected) Color.White else Color(0xFFC7C7CC),
                                        fontSize = 9.5.sp,
                                        lineHeight = 11.sp,
                                        maxLines = 1
                                    )
                                    Box(
                                        modifier = Modifier.size(4.dp).clip(CircleShape).background(
                                            if (values[index] != 0f) Color(0xFFFF9F0A) else Color.Transparent
                                        )
                                    )
                                }
                            }
                        }
                        Ruler(values[adjustTool], ::pushHistory, suffix = "") { newValue ->
                            val v = if (adjustTool == 10) newValue.coerceIn(0f, 100f) else newValue.coerceIn(-100f, 100f)
                            draft = when (adjustTool) {
                                0 -> draft.copy(brightness = v)
                                1 -> draft.copy(contrast = v)
                                2 -> draft.copy(saturation = v)
                                3 -> draft.copy(exposure = v)
                                4 -> draft.copy(highlights = v)
                                5 -> draft.copy(shadows = v)
                                6 -> draft.copy(warmth = v)
                                7 -> draft.copy(tint = v)
                                8 -> draft.copy(sharpness = v)
                                9 -> draft.copy(vignette = v)
                                else -> draft.copy(bokeh = v)
                            }
                        }
                    }
                    1 -> Column(modifier = Modifier.fillMaxWidth()) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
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
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 4.dp)
                                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.28f, blurDp = 2f)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = preset.name,
                                            color = Color.White,
                                            fontSize = 9.sp,
                                            lineHeight = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Ruler(draft.presetIntensity, ::pushHistory, suffix = "") {
                        draft = draft.copy(presetIntensity = it.coerceIn(0f, 100f))
                    }
                    }
                    3 -> FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 10.dp),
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
                                            Modifier.liquidGlass(RoundedCornerShape(50), pressEffect = true)
                                                .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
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
                    4 -> if (item.video) Column(
                        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Stabilize", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.weight(1f))
                            if (!lighterStabilizer) stabilizerTier?.let { tier ->
                                ModelTierPill(tier, enabled = enhanceProgress == null) { anchor ->
                                    modelDropdown = ModelDropdownRequest(
                                        pack = StabilizerModel,
                                        tiers = StabilizerModel.downloadedTiers(context),
                                        selected = tier,
                                        anchor = anchor
                                    ) { chosen ->
                                        StabilizerModel.setSelectedTier(context, chosen)
                                        stabilizerTier = chosen
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Box(
                                modifier = Modifier.height(34.dp)
                                    .liquidGlass(
                                        RoundedCornerShape(50), tintAlpha = 0.55f, blurDp = 2f,
                                        tintColor = if (enhanceProgress != null) Color(0xFF48484A) else Color(0xFF0A84FF), pressEffect = true)
                                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (enhanceProgress != null) {
                                            enhanceJob?.cancel()
                                            enhanceMessage = "Cancelling..."
                                        } else if (!lighterStabilizer &&
                                            !StabilizerModel.isDownloaded(context)
                                        ) {
                                            enhanceMessage =
                                                "Mola Stabilizer Feature model not downloaded yet."
                                        } else {
                                            enhanceMessage = null
                                            enhanceProgress = 0f
                                            val optionsToStabilize = videoOptions(true)
                                            val progressFlow = MutableStateFlow(0f)
                                            enhanceJob = scope.launch {
                                                val watcher = launch {
                                                    progressFlow.collect { enhanceProgress = it }
                                                }
                                                try {
                                                    val result = withContext(Dispatchers.Default) {
                                                        VideoStabilize.export(
                                                            context, item.uri, optionsToStabilize
                                                        ) { value -> progressFlow.value = value }
                                                    }
                                                    stabilizedFile = result
                                                    showBefore = false
                                                    enhanceMessage = "Tap Done to save stabilized video."
                                                } catch (error: CancellationException) {
                                                    enhanceMessage = "Stabilize cancelled."
                                                } catch (error: Throwable) {
                                                    enhanceMessage = "Stabilize failed: ${error.message ?: "unknown error"}"
                                                } finally {
                                                    watcher.cancel()
                                                    enhanceProgress = null
                                                    enhanceJob = null
                                                }
                                            }
                                        }
                                    }
                                    .padding(horizontal = 15.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    when {
                                        enhanceProgress != null -> "Cancel"
                                        stabilizedFile == null -> "Stabilize"
                                        else -> "Again"
                                    },
                                    color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Box(
                            modifier = Modifier.fillMaxWidth().height(22.dp).padding(top = 9.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Text(
                                "Strength ${stabilizeStrength.roundToInt()}",
                                color = Color(0xFFC7C7CC), fontSize = 12.sp, lineHeight = 14.sp
                            )
                        }
                        Ruler(stabilizeStrength, {}, suffix = "", heightDp = 34) {
                            if (enhanceProgress == null) stabilizeStrength = it.coerceIn(0f, 100f)
                        }
                        Box(
                            modifier = Modifier.fillMaxWidth().height(20.dp).padding(top = 6.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Text(
                                "Quality ${stabilizeQuality.roundToInt()}%",
                                color = Color(0xFFC7C7CC), fontSize = 12.sp, lineHeight = 14.sp
                            )
                        }
                        Ruler(stabilizeQuality, {}, suffix = "%", heightDp = 34) {
                            if (enhanceProgress == null) stabilizeQuality = it.coerceIn(10f, 100f)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    } else Column(
                        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier
                                    .liquidGlass(RoundedCornerShape(50), pressEffect = true)
                                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                    .padding(3.dp)
                            ) {
                                listOf("Enhance", "Eraser").forEachIndexed { mode, label ->
                                    val selected = aiMode == mode
                                    Box(
                                        modifier = Modifier.height(28.dp)
                                            .then(
                                                if (selected) Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                                                else Modifier
                                            )
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                enabled = enhanceProgress == null
                                            ) { aiMode = mode }
                                            .padding(horizontal = 11.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            label,
                                            color = if (selected) Color.Black else Color.White,
                                            fontSize = 13.sp, fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            if (aiMode == 0) {
                                enhanceTier?.takeUnless { lighterEnhance }?.let { tier ->
                                    ModelTierPill(tier, enabled = enhanceProgress == null) { anchor ->
                                        modelDropdown = ModelDropdownRequest(
                                            pack = FeatureModel,
                                            tiers = FeatureModel.downloadedTiers(context),
                                            selected = tier,
                                            anchor = anchor
                                        ) { chosen ->
                                            FeatureModel.setSelectedTier(context, chosen)
                                            enhanceTier = chosen
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                            } else {
                                eraserTier?.takeUnless { lighterEraser }?.let { tier ->
                                    ModelTierPill(tier, enabled = enhanceProgress == null) { anchor ->
                                        modelDropdown = ModelDropdownRequest(
                                            pack = AiEraserModel,
                                            tiers = AiEraserModel.downloadedTiers(context),
                                            selected = tier,
                                            anchor = anchor
                                        ) { chosen ->
                                            AiEraserModel.setSelectedTier(context, chosen)
                                            eraserTier = chosen
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                            }
                            val actionEnabled = enhanceProgress != null ||
                                (aiMode == 0 && !item.video) ||
                                (aiMode == 1)
                            Box(
                                modifier = Modifier.height(34.dp)
                                    .liquidGlass(
                                        RoundedCornerShape(50), tintAlpha = 0.55f, blurDp = 2f,
                                        tintColor = if (actionEnabled && enhanceProgress == null) {
                                            Color(0xFF0A84FF)
                                        } else {
                                            Color(0xFF48484A)
                                        }, pressEffect = true)
                                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        enabled = actionEnabled
                                    ) {
                                        if (enhanceProgress != null) {
                                            enhanceJob?.cancel()
                                            enhanceMessage = "Cancelling..."
                                        } else if (aiMode == 1 && !lighterEraser && !AiEraserModel.isDownloaded(context)) {
                                            enhanceMessage =
                                                "Mola Eraser Feature model not downloaded yet."
                                        } else if (aiMode == 1 && eraserStrokes.isEmpty()) {
                                            enhanceMessage = "Paint over what you want to erase first."
                                        } else if (aiMode == 1) {
                                            enhanceMessage = null
                                            enhanceProgress = 0f
                                            val strokesToErase = eraserStrokes
                                            val baseToErase = erasedBitmap ?: enhancedBitmap
                                            val frameAspect = draft.cropAspect ?: run {
                                                val baseAspect = if (item.widthPx > 0 && item.heightPx > 0) {
                                                    item.widthPx.toFloat() / item.heightPx.toFloat()
                                                } else {
                                                    0.75f
                                                }
                                                if (draft.rotation % 180f != 0f) 1f / baseAspect else baseAspect
                                            }
                                            val flipToErase = draft.flip
                                            val rotationToErase = draft.rotation
                                            val progressFlow = MutableStateFlow(0f)
                                            enhanceJob = scope.launch {
                                                val watcher = launch {
                                                    progressFlow.collect { enhanceProgress = it }
                                                }
                                                try {
                                                    val result = withContext(Dispatchers.Default) {
                                                        MagicEraser.erase(
                                                            context, item.uri, baseToErase, strokesToErase,
                                                            frameAspect, flipToErase, rotationToErase
                                                        ) { value -> progressFlow.value = value }
                                                    }
                                                    erasedBeforeBitmap = baseToErase
                                                    erasedBitmap = result
                                                    eraserStrokes = emptyList()
                                                    eraserRedo = emptyList()
                                                    showBefore = false
                                                    enhanceMessage = "Tap Done to save. Hold compare for before."
                                                } catch (error: CancellationException) {
                                                    enhanceMessage = "Erase cancelled."
                                                } catch (error: Throwable) {
                                                    enhanceMessage = "Magic Eraser failed: ${error.message ?: "unknown error"}"
                                                } finally {
                                                    watcher.cancel()
                                                    enhanceProgress = null
                                                    enhanceJob = null
                                                }
                                            }
                                        } else if (!lighterEnhance && !FeatureModel.isDownloaded(context)) {
                                            enhanceMessage =
                                                "Mola Enhance Feature model not downloaded yet."
                                        } else {
                                            enhanceMessage = null
                                            enhanceProgress = 0f
                                            val progressFlow = MutableStateFlow(0f)
                                            enhanceJob = scope.launch {
                                                val watcher = launch {
                                                    progressFlow.collect { enhanceProgress = it }
                                                }
                                                try {
                                                    val result = withContext(Dispatchers.Default) {
                                                        AiEnhance.enhance(
                                                            context, item.uri, enhanceScale, enhanceDenoise
                                                        ) { value -> progressFlow.value = value }
                                                    }
                                                    enhancedBitmap = result
                                                    erasedBitmap = null
                                                    erasedBeforeBitmap = null
                                                    showBefore = false
                                                    enhanceMessage = "Tap Done to save. Hold compare for before."
                                                } catch (error: CancellationException) {
                                                    enhanceMessage = "Enhance cancelled."
                                                } catch (error: Throwable) {
                                                    enhanceMessage = "AI Enhance failed: ${error.message ?: "unknown error"}"
                                                } finally {
                                                    watcher.cancel()
                                                    enhanceProgress = null
                                                    enhanceJob = null
                                                }
                                            }
                                        }
                                    }
                                    .padding(horizontal = 15.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    when {
                                        enhanceProgress != null -> "Cancel"
                                        aiMode == 1 -> "Erase"
                                        enhancedBitmap == null -> "Enhance"
                                        else -> "Again"
                                    },
                                    color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (aiMode == 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(2, 4).forEach { scale ->
                                    val selected = enhanceScale == scale
                                    Box(
                                        modifier = Modifier.height(30.dp)
                                            .then(
                                                if (selected) Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                                                else Modifier.liquidGlass(RoundedCornerShape(50), pressEffect = true)
                                                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                            )
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                enabled = enhanceProgress == null
                                            ) { enhanceScale = scale }
                                            .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "${scale}x",
                                            color = if (selected) Color.Black else Color.White,
                                            fontSize = 14.sp, fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    "Denoise ${enhanceDenoise.roundToInt()}",
                                    color = Color(0xFFC7C7CC), fontSize = 12.sp, lineHeight = 14.sp
                                )
                            }
                            Ruler(enhanceDenoise, {}, suffix = "", heightDp = 40) {
                                if (enhanceProgress == null) enhanceDenoise = it.coerceIn(0f, 100f)
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (eraserStrokes.isEmpty()) {
                                        "Paint over what to erase"
                                    } else {
                                        "Brush $brushSize"
                                    },
                                    color = Color(0xFFC7C7CC), fontSize = 12.sp, lineHeight = 14.sp
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                listOf("Clear").forEach { label ->
                                    val enabled = enhanceProgress == null && when (label) {
                                        "Undo" -> eraserStrokes.isNotEmpty()
                                        "Redo" -> eraserRedo.isNotEmpty()
                                        else -> eraserStrokes.isNotEmpty() || eraserRedo.isNotEmpty()
                                    }
                                    Box(
                                        modifier = Modifier.height(30.dp)
                                            .liquidGlass(RoundedCornerShape(50), tintAlpha = if (enabled) 0.32f else 0.12f, blurDp = 2f, pressEffect = true)
                                            .border(MolaGlass.borderWidth, Color.White.copy(alpha = if (enabled) 0.35f else 0.15f), RoundedCornerShape(50))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                enabled = enabled
                                            ) {
                                                when (label) {
                                                    "Undo" -> {
                                                        eraserRedo = eraserRedo + eraserStrokes.last()
                                                        eraserStrokes = eraserStrokes.dropLast(1)
                                                    }
                                                    "Redo" -> {
                                                        eraserStrokes = eraserStrokes + eraserRedo.last()
                                                        eraserRedo = eraserRedo.dropLast(1)
                                                    }
                                                    else -> {
                                                        eraserStrokes = emptyList()
                                                        eraserRedo = emptyList()
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            label,
                                            color = if (enabled) Color.White else Color(0xFF8E8E93),
                                            fontSize = 12.5.sp, fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                            }
                            Ruler(brushSize.toFloat(), {}, suffix = "", heightDp = 40) {
                                if (enhanceProgress == null) {
                                    brushSize = it.roundToInt().coerceIn(1, 100)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    else -> Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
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
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                if (item.video) {
                    LiquidBottomTabs(
                        selectedTabIndex = {
                            when (tab) {
                                5 -> 0
                                0 -> 1
                                1 -> 2
                                2, 3 -> 3
                                else -> 4
                            }
                        },
                        onTabSelected = {
                            tab = when (it) {
                                0 -> 5
                                1 -> 0
                                2 -> 1
                                3 -> 2
                                else -> 4
                            }
                        },
                        tabsCount = 5,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    ) {
                        EditorTab("Trim", tab == 5, { TrimIcon(it, Modifier.size(20.dp)) }) { tab = 5 }
                        EditorTab("Adjust", tab == 0, { DialIcon(it, Modifier.size(20.dp)) }) { tab = 0 }
                        EditorTab("Filters", tab == 1, { FilterCirclesIcon(it, Modifier.size(20.dp)) }) { tab = 1 }
                        EditorTab("Crop", tab == 2 || tab == 3, { CropIcon(it, Modifier.size(20.dp)) }) { tab = 2 }
                        EditorTab("AI", tab == 4, { SparklesIcon(it, Modifier.size(20.dp)) }) { tab = 4 }
                    }
                } else {
                    LiquidBottomTabs(
                        selectedTabIndex = { if (tab == 3) 2 else if (tab == 4) 3 else tab },
                        onTabSelected = { tab = if (it == 3) 4 else it },
                        tabsCount = 4,
                        modifier = Modifier.width(344.dp)
                    ) {
                        EditorTab("Adjust", tab == 0, { DialIcon(it, Modifier.size(20.dp)) }) { tab = 0 }
                        EditorTab("Filters", tab == 1, { FilterCirclesIcon(it, Modifier.size(20.dp)) }) { tab = 1 }
                        EditorTab("Crop", tab == 2 || tab == 3, { CropIcon(it, Modifier.size(20.dp)) }) { tab = 2 }
                        EditorTab("AI", tab == 4, { SparklesIcon(it, Modifier.size(20.dp)) }) { tab = 4 }
                    }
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
                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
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
                val eraserActive = !item.video && tab == 4 && aiMode == 1
                EditorMenuRow(
                    "Undo",
                    if (eraserActive) {
                        enhanceProgress == null && eraserStrokes.isNotEmpty()
                    } else {
                        history.isNotEmpty()
                    }
                ) {
                    if (eraserActive) {
                        if (enhanceProgress == null && eraserStrokes.isNotEmpty()) {
                            eraserRedo = eraserRedo + eraserStrokes.last()
                            eraserStrokes = eraserStrokes.dropLast(1)
                        }
                    } else if (history.isNotEmpty()) {
                        future = future + draft
                        draft = history.last()
                        history = history.dropLast(1)
                    }
                    moreOpen = false
                }
                EditorMenuRow(
                    "Redo",
                    if (eraserActive) {
                        enhanceProgress == null && eraserRedo.isNotEmpty()
                    } else {
                        future.isNotEmpty()
                    }
                ) {
                    if (eraserActive) {
                        if (enhanceProgress == null && eraserRedo.isNotEmpty()) {
                            eraserStrokes = eraserStrokes + eraserRedo.last()
                            eraserRedo = eraserRedo.dropLast(1)
                        }
                    } else if (future.isNotEmpty()) {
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

    modelDropdown?.let { request ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    modelDropdown = null
                }
        ) {
            val density = LocalDensity.current
            val popupWidth = 176.dp
            val popupHeight = 44.dp * request.tiers.size + 12.dp
            val anchorLeft = with(density) { request.anchor.left.toDp() }
            val anchorRight = with(density) { request.anchor.right.toDp() }
            val anchorTop = with(density) { request.anchor.top.toDp() }
            val popupX = if (anchorRight > maxWidth / 2) {
                (anchorRight - popupWidth).coerceAtLeast(16.dp)
            } else {
                anchorLeft.coerceAtMost(maxWidth - popupWidth - 16.dp)
            }
            val popupY = (anchorTop - popupHeight - 8.dp).coerceAtLeast(16.dp)
            Column(
                modifier = Modifier
                    .offset(x = popupX, y = popupY)
                    .width(popupWidth)
                    .liquidGlass(RoundedCornerShape(16.dp), useLens = false)
                    .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(vertical = 6.dp)
            ) {
                request.tiers.forEachIndexed { index, tier ->
                    if (index > 0) EditorMenuDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                request.onSelect(tier)
                                modelDropdown = null
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.width(16.dp), contentAlignment = Alignment.Center) {
                            if (tier == request.selected) CheckIcon(Color.White, Modifier.size(15.dp))
                        }
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = tier.label,
                            color = Color.White,
                            fontSize = 15.sp,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
        }
    }
}

private data class ModelDropdownRequest(
    val pack: OptionalModelPack,
    val tiers: List<ModelTier>,
    val selected: ModelTier,
    val anchor: Rect,
    val onSelect: (ModelTier) -> Unit
)

@Composable
private fun ModelTierPill(tier: ModelTier, enabled: Boolean, onClick: (Rect) -> Unit) {
    var anchor by remember { mutableStateOf<Rect?>(null) }
    Row(
        modifier = Modifier
            .height(34.dp)
            .onGloballyPositioned { anchor = it.boundsInRoot() }
            .liquidGlass(RoundedCornerShape(50), tintAlpha = if (enabled) 0.32f else 0.12f, blurDp = 2f, pressEffect = true)
            .border(
                0.5.dp,
                Color.White.copy(alpha = if (enabled) 0.35f else 0.15f),
                RoundedCornerShape(50)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled
            ) { anchor?.let(onClick) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = tier.label,
            color = if (enabled) Color.White else Color(0xFF8E8E93),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun LiquidFillLoading(progress: Float, modifier: Modifier = Modifier, label: String = "Enhancing") {
    val transition = rememberInfiniteTransition(label = "liquidFill")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "liquidPhase"
    )
    val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(350),
        label = "liquidProgress"
    )
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val fillTop = size.height * (1f - animatedProgress)
            val amplitude = 6.dp.toPx()
            val wavelength = size.width * 0.55f
            val path = Path().apply {
                moveTo(0f, size.height)
                lineTo(0f, fillTop)
                var x = 0f
                while (x <= size.width) {
                    val y = fillTop + sin((x / wavelength) * Math.PI * 2 + phase).toFloat() * amplitude
                    lineTo(x, y)
                    x += 6.dp.toPx()
                }
                lineTo(size.width, size.height)
                close()
            }
            drawPath(
                path,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.34f)
                    ),
                    startY = fillTop,
                    endY = size.height
                )
            )
            val wavePath = Path().apply {
                var x = 0f
                while (x <= size.width) {
                    val y = fillTop + sin((x / wavelength) * Math.PI * 2 + phase).toFloat() * amplitude
                    if (x == 0f) moveTo(x, y) else lineTo(x, y)
                    x += 6.dp.toPx()
                }
            }
            drawPath(
                wavePath,
                color = Color.White.copy(alpha = 0.9f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.32f, blurDp = 2f)
                .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Text(
                "$label ${(progress * 100).roundToInt()}%",
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun EditorPill(name: String, dim: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(37.dp)
            .liquidGlass(RoundedCornerShape(50), pressEffect = true)
            .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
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
private fun androidx.compose.foundation.layout.RowScope.EditorTab(
    name: String,
    selected: Boolean,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit
) {
    val color = if (selected) Color.White else Color(0xFFB9B9BF)
    LiquidBottomTab(onClick = onClick) {
        icon(color)
        Text(
            text = name,
            color = color,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun AxisButton(index: Int, selectedAxis: Int, onClick: () -> Unit) {
    val selected = index == selectedAxis
    Box(
        modifier = Modifier
            .size(55.dp)
            .liquidGlass(CircleShape, pressEffect = true)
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
private fun Ruler(value: Float, onDragStart: () -> Unit, suffix: String = "°", heightDp: Int = 56, onValueChange: (Float) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    val currentValue by rememberUpdatedState(value)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(heightDp.dp)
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
                    start = Offset(x, size.height / 2f - 8.dp.toPx()),
                    end = Offset(x, size.height / 2f + 8.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
                x += spacing
            }
            drawLine(
                color = Color(0xFFFF9F0A),
                start = Offset(size.width / 2f, size.height / 2f - 12.dp.toPx()),
                end = Offset(size.width / 2f, size.height / 2f + 12.dp.toPx()),
                strokeWidth = 2.5.dp.toPx()
            )
        }
        if (dragging) {
            Text(
                text = "${value.roundToInt()}$suffix",
                color = Color(0xFFFF9F0A),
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
                .liquidGlass(CircleShape, pressEffect = true)
                .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.45f), CircleShape)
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
        Box(modifier = Modifier.width(16.dp), contentAlignment = Alignment.Center) {
            if (checked) CheckIcon(Color.White, Modifier.size(15.dp))
        }
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = name,
            color = if (enabled) Color.White else Color(0xFF636366),
            fontSize = 16.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun EditorMenuDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(MolaGlass.borderWidth)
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


private fun formatTrimTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val tenths = ((ms.coerceAtLeast(0L) % 1000L) / 100L).toInt()
    return "%d:%02d.%d".format(minutes, seconds, tenths)
}

@Composable
private fun TrimTimeline(
    uri: Uri,
    durationMs: Long,
    startMs: Long,
    endMs: Long,
    positionMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    onScrubbing: (Boolean) -> Unit,
    onChange: (Long, Long) -> Unit
) {
    val currentStart by rememberUpdatedState(startMs)
    val currentEnd by rememberUpdatedState(endMs)
    val currentPosition by rememberUpdatedState(positionMs)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnScrubbing by rememberUpdatedState(onScrubbing)
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Trim", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                if (durationMs > 0L) {
                    "${formatTrimTime(startMs)} - ${formatTrimTime(endMs)}"
                } else {
                    "Duration unavailable"
                },
                color = Color(0xFFC7C7CC), fontSize = 12.sp
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        if (durationMs > 0L) {
            val minDuration = minOf(500L, durationMs)
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth().height(76.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1C1C1E))
            ) {
                val density = LocalDensity.current
                val widthPx = with(density) { maxWidth.toPx() }
                Row(modifier = Modifier.fillMaxSize()) {
                    repeat(8) {
                        AsyncImage(
                            model = uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                }
                val startFraction = (startMs.toFloat() / durationMs).coerceIn(0f, 1f)
                val endFraction = (endMs.toFloat() / durationMs).coerceIn(0f, 1f)
                if (startFraction > 0f) {
                    Box(
                        modifier = Modifier.fillMaxHeight()
                            .width(maxWidth * startFraction)
                            .background(Color.Black.copy(alpha = 0.62f))
                    )
                }
                if (endFraction < 1f) {
                    Box(
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                            .width(maxWidth * (1f - endFraction))
                            .background(Color.Black.copy(alpha = 0.62f))
                    )
                }
                Box(
                    modifier = Modifier
                        .offset(x = maxWidth * startFraction)
                        .width(maxWidth * (endFraction - startFraction))
                        .fillMaxHeight()
                        .border(2.dp, Color.White, RoundedCornerShape(10.dp))
                        .pointerInput(durationMs, enabled, widthPx) {
                            if (!enabled) return@pointerInput
                            val playheadHitPx = 18.dp.toPx()
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitFirstDown()
                                    down.consume()
                                    val playheadLocalX =
                                        (currentPosition - currentStart).toFloat() /
                                            durationMs * widthPx
                                    val scrubbing =
                                        abs(down.position.x - playheadLocalX) <= playheadHitPx
                                    fun seekAt(localX: Float) {
                                        val fraction = currentStart.toFloat() / durationMs +
                                            localX / widthPx
                                        currentOnSeek(
                                            (fraction.coerceIn(0f, 1f) * durationMs).toLong()
                                        )
                                    }
                                    if (scrubbing) {
                                        currentOnScrubbing(true)
                                        seekAt(down.position.x)
                                    }
                                    var lastX = down.position.x
                                    var moved = false
                                    var selectionStart = currentStart
                                    val length = currentEnd - currentStart
                                    var released = false
                                    while (!released) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes
                                            .firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            released = true
                                        } else if (scrubbing) {
                                            seekAt(change.position.x)
                                        } else {
                                            if (!moved && abs(change.position.x - down.position.x) >
                                                viewConfiguration.touchSlop
                                            ) {
                                                moved = true
                                            }
                                            if (moved) {
                                                val delta = ((change.position.x - lastX) /
                                                    widthPx * durationMs).toLong()
                                                selectionStart = (selectionStart + delta)
                                                    .coerceIn(0L, durationMs - length)
                                                currentOnChange(
                                                    selectionStart, selectionStart + length
                                                )
                                            }
                                            lastX = change.position.x
                                        }
                                        change.consume()
                                    }
                                    if (scrubbing) {
                                        currentOnScrubbing(false)
                                    } else if (!moved) {
                                        seekAt(down.position.x)
                                    }
                                }
                            }
                        }
                )
                Box(
                    modifier = Modifier
                        .offset(x = maxWidth * startFraction)
                        .width(26.dp).fillMaxHeight()
                        .clip(RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp))
                        .background(Color.White)
                        .pointerInput(durationMs, enabled) {
                            if (!enabled) return@pointerInput
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val delta = (dragAmount.x / widthPx * durationMs).toLong()
                                val newStart = (currentStart + delta)
                                    .coerceIn(0L, currentEnd - minDuration)
                                currentOnChange(newStart, currentEnd)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.width(3.dp).height(28.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFF48484A))
                    )
                }
                Box(
                    modifier = Modifier
                        .offset(x = maxWidth * endFraction - 26.dp)
                        .width(26.dp).fillMaxHeight()
                        .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                        .background(Color.White)
                        .pointerInput(durationMs, enabled) {
                            if (!enabled) return@pointerInput
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val delta = (dragAmount.x / widthPx * durationMs).toLong()
                                val newEnd = (currentEnd + delta)
                                    .coerceIn(currentStart + minDuration, durationMs)
                                currentOnChange(currentStart, newEnd)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.width(3.dp).height(28.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFF48484A))
                    )
                }
                val playheadFraction =
                    (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                val playheadAlpha =
                    if (positionMs in startMs..endMs) 1f else 0.45f
                Box(
                    modifier = Modifier
                        .offset(x = maxWidth * playheadFraction - 1.25.dp)
                        .width(2.5.dp).fillMaxHeight()
                        .background(Color.White.copy(alpha = playheadAlpha))
                )
                Box(
                    modifier = Modifier
                        .offset(x = maxWidth * playheadFraction - 5.dp, y = 4.dp)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = playheadAlpha))
                        .border(
                            1.dp, Color.Black.copy(alpha = 0.35f * playheadAlpha),
                            CircleShape
                        )
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(formatTrimTime(0L), color = Color(0xFFC7C7CC), fontSize = 11.sp)
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    formatTrimTime(positionMs.coerceIn(startMs, endMs)),
                    color = Color.White, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    formatTrimTime(durationMs),
                    color = Color(0xFFC7C7CC), fontSize = 11.sp
                )
            }
        }
    }
}

private fun formatPlayerTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

@Composable
private fun EditorVideoPreview(
    uri: Uri,
    widthPx: Int,
    heightPx: Int,
    playing: Boolean = true,
    onTogglePlay: () -> Unit = {},
    showPlayIcon: Boolean = true,
    showControls: Boolean = true,
    interactive: Boolean = true,
    onPositionChanged: (Long) -> Unit = {},
    seekRequestMs: Long = 0L,
    seekNonce: Int = 0,
    trimStartMs: Long = 0L,
    trimEndMs: Long = Long.MAX_VALUE,
    cropAspect: Float? = null,
    colorMatrix: FloatArray? = null,
    flip: Boolean = false,
    rotationDegrees: Float = 0f,
    straightenDegrees: Float = 0f,
    skewVertical: Float = 0f,
    skewPerspective: Float = 0f,
    vignette: Float = 0f,
    bokeh: Float = 0f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentPlaying by rememberUpdatedState(playing)
    var videoRatio by remember(uri) {
        mutableStateOf(if (widthPx > 0 && heightPx > 0) widthPx.toFloat() / heightPx.toFloat() else 16f / 9f)
    }
    var errorRetries by remember(uri) { mutableIntStateOf(0) }
    var muted by remember(uri) { mutableStateOf(true) }
    var positionMs by remember(uri) { mutableLongStateOf(0L) }
    var durationMs by remember(uri) { mutableLongStateOf(0L) }
    var scrubFraction by remember(uri) { mutableStateOf<Float?>(null) }
    val player = remember(uri) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context)
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2000, 8000, 500, 1000)
                    .setTargetBufferBytes(8 * 1024 * 1024)
                    .build()
            )
            .setTrackSelector(
                androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context).apply {
                    setParameters(buildUponParameters().setMaxVideoSize(1920, 1920))
                }
            )
            .build().apply {
            volume = 0f
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            playWhenReady = currentPlaying
            setWakeMode(androidx.media3.common.C.WAKE_MODE_LOCAL)
            setVideoScalingMode(androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == androidx.media3.common.Player.STATE_READY && currentPlaying) {
                        play()
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (errorRetries < 2) {
                        errorRetries++
                        seekTo(0)
                        prepare()
                        if (currentPlaying) play()
                    }
                }

                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        val displayRatio = videoSize.width.toFloat() / videoSize.height.toFloat() *
                            videoSize.pixelWidthHeightRatio
                        videoRatio = if (videoSize.unappliedRotationDegrees % 180 != 0) {
                            1f / displayRatio
                        } else {
                            displayRatio
                        }
                    }
                }
            })
            setMediaItem(androidx.media3.common.MediaItem.fromUri(uri))
            prepare()
        }
    }
    LaunchedEffect(player, playing) {
        if (playing) player.play() else player.pause()
    }
    LaunchedEffect(player, muted) {
        player.volume = if (muted) 0f else 1f
    }
    val currentOnPositionChanged by rememberUpdatedState(onPositionChanged)
    LaunchedEffect(player, showControls) {
        if (!showControls) return@LaunchedEffect
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            currentOnPositionChanged(positionMs)
            if (player.duration > 0L) durationMs = player.duration
            delay(100)
        }
    }
    LaunchedEffect(player, seekNonce) {
        if (seekNonce > 0) {
            player.seekTo(seekRequestMs)
            positionMs = seekRequestMs
        }
    }
    LaunchedEffect(player, trimStartMs, trimEndMs, playing) {
        val position = player.currentPosition
        if (position < trimStartMs || position >= trimEndMs) {
            player.seekTo(trimStartMs)
        }
        while (playing && trimEndMs != Long.MAX_VALUE) {
            delay(100)
            if (player.currentPosition >= trimEndMs) player.seekTo(trimStartMs)
        }
    }
    DisposableEffect(player) {
        onDispose {
            runCatching { player.pause() }
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { player.release() } }, 150)
        }
    }
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val ratio = videoRatio
        val boxRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else ratio
        val viewWidth = if (ratio > boxRatio) maxWidth else maxHeight * ratio
        val viewHeight = if (ratio > boxRatio) maxWidth / ratio else maxHeight
        val cropScale = if (cropAspect != null && cropAspect > 0f) {
            maxOf(ratio / cropAspect, cropAspect / ratio)
        } else {
            1f
        }
        val straightenScale = 1f + abs(straightenDegrees) / 90f
        Box(
            modifier = Modifier.size(viewWidth, viewHeight)
                .graphicsLayer {
                    scaleX = cropScale * straightenScale * if (flip) -1f else 1f
                    scaleY = cropScale * straightenScale
                    rotationZ = rotationDegrees
                    rotationX = skewVertical
                    rotationY = skewPerspective
                    cameraDistance = 12f * density
                    if (colorMatrix != null && Build.VERSION.SDK_INT >= 31) {
                        renderEffect = android.graphics.RenderEffect
                            .createColorFilterEffect(
                                android.graphics.ColorMatrixColorFilter(
                                    android.graphics.ColorMatrix(colorMatrix)
                                )
                            ).asComposeRenderEffect()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { viewContext ->
                    android.view.TextureView(viewContext).also { textureView ->
                        textureView.isOpaque = false
                        player.setVideoTextureView(textureView)
                    }
                },
                modifier = Modifier.fillMaxSize().then(
                    if (bokeh > 0f) Modifier.blur((bokeh / 100f * 8f).dp) else Modifier
                )
            )
            if (vignette != 0f) {
                val edgeColor = if (vignette > 0f) Color.Black else Color.White
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Transparent,
                                edgeColor.copy(alpha = abs(vignette) / 100f * 0.75f)
                            )
                        )
                    )
                )
            }
            if (interactive) {
                Box(
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(uri) {
                            detectTapGestures(onTap = { onTogglePlay() })
                        }
                )
            }
            if (!playing && showPlayIcon) {
                Box(
                    modifier = Modifier.size(56.dp)
                        .liquidGlass(CircleShape, tintAlpha = 0.32f, blurDp = 2f)
                        .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    PlayIcon(Color.White, Modifier.size(24.dp))
                }
            }
        }
        if (showControls) {
            val effectiveEndMs = when {
                trimEndMs == Long.MAX_VALUE -> durationMs
                durationMs > 0L -> minOf(trimEndMs, durationMs)
                else -> trimEndMs
            }
            val rangeMs = (effectiveEndMs - trimStartMs).coerceAtLeast(1L)
            val progressFraction = scrubFraction
                ?: ((positionMs - trimStartMs).toFloat() / rangeMs).coerceIn(0f, 1f)
            val displayMs = scrubFraction?.let { (it * rangeMs).toLong() }
                ?: (positionMs - trimStartMs).coerceIn(0L, rangeMs)
            fun seekToFraction(fraction: Float) {
                val targetMs = trimStartMs +
                    (fraction.coerceIn(0f, 1f) * rangeMs).toLong()
                player.seekTo(
                    targetMs.coerceAtMost(
                        (effectiveEndMs - 50L).coerceAtLeast(trimStartMs)
                    )
                )
                positionMs = targetMs
            }
            Row(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .width(viewWidth)
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.32f, blurDp = 2f)
                    .border(
                        0.5.dp, Color.White.copy(alpha = 0.35f),
                        RoundedCornerShape(50)
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(40.dp)
                        .clip(CircleShape)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { onTogglePlay() },
                    contentAlignment = Alignment.Center
                ) {
                    if (playing) {
                        PauseIcon(Color.White, Modifier.size(20.dp))
                    } else {
                        PlayIcon(Color.White, Modifier.size(20.dp))
                    }
                }
                Text(
                    formatPlayerTime(displayMs),
                    color = Color.White, fontSize = 11.sp
                )
                BoxWithConstraints(
                    modifier = Modifier.weight(1f).height(32.dp)
                        .padding(horizontal = 8.dp)
                        .pointerInput(trimStartMs, effectiveEndMs) {
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitFirstDown()
                                    down.consume()
                                    var fraction =
                                        (down.position.x / size.width).coerceIn(0f, 1f)
                                    scrubFraction = fraction
                                    seekToFraction(fraction)
                                    var lastSeekMs = System.currentTimeMillis()
                                    var released = false
                                    while (!released) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes
                                            .firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            released = true
                                        } else {
                                            fraction = (change.position.x / size.width)
                                                .coerceIn(0f, 1f)
                                            scrubFraction = fraction
                                            val nowMs = System.currentTimeMillis()
                                            if (nowMs - lastSeekMs >= 120L) {
                                                seekToFraction(fraction)
                                                lastSeekMs = nowMs
                                            }
                                        }
                                        change.consume()
                                    }
                                    seekToFraction(fraction)
                                    scrubFraction = null
                                }
                            }
                        },
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.35f))
                    )
                    Box(
                        modifier = Modifier.fillMaxWidth(progressFraction).height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White)
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = (maxWidth - 12.dp) * progressFraction)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }
                Text(
                    formatPlayerTime(rangeMs),
                    color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp
                )
                Box(
                    modifier = Modifier.size(40.dp)
                        .clip(CircleShape)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { muted = !muted },
                    contentAlignment = Alignment.Center
                ) {
                    SpeakerIcon(Color.White, muted, Modifier.size(20.dp))
                }
            }
        }
    }
}
