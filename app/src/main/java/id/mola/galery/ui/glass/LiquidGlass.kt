/*
 * Liquid glass built on Kyant0/AndroidLiquidGlass (backdrop), Apache-2.0.
 * The engine under id.mola.galery.ui.glass.backdrop is vendored from
 * https://github.com/Kyant0/AndroidLiquidGlass with package renamed and
 * upstream attribution kept in each file. See THIRD_PARTY_NOTICES.md.
 */
package id.mola.galery.ui.glass

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import id.mola.galery.ui.glass.backdrop.internal.clipOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import id.mola.galery.ui.AppTheme
import id.mola.galery.ui.glass.backdrop.Backdrop
import id.mola.galery.ui.glass.backdrop.backdrops.LayerBackdrop
import id.mola.galery.ui.glass.backdrop.backdrops.layerBackdrop
import id.mola.galery.ui.glass.backdrop.backdrops.rememberCanvasBackdrop
import id.mola.galery.ui.glass.backdrop.backdrops.rememberLayerBackdrop
import id.mola.galery.ui.glass.backdrop.drawBackdrop
import id.mola.galery.ui.glass.backdrop.effects.blur
import id.mola.galery.ui.glass.backdrop.effects.colorControls
import id.mola.galery.ui.glass.backdrop.effects.lens
import id.mola.galery.ui.glass.backdrop.highlight.Highlight
import id.mola.galery.ui.glass.backdrop.shadow.Shadow
import kotlin.math.min

val LocalGlassBackdrop = staticCompositionLocalOf<Backdrop> {
    error("Glass backdrop not provided")
}

fun glassSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

object MolaGlass {
    var quality by mutableFloatStateOf(0f)
        private set
    var reduceAnimation by mutableStateOf(true)
        private set
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        val preferences = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        quality = preferences.getFloat("mola_glass_quality", 0f).coerceIn(0f, 1f)
        reduceAnimation = preferences.getBoolean("reduce_animation", true)
        loaded = true
    }

    fun setQuality(context: Context, value: Float) {
        loaded = true
        quality = value.coerceIn(0f, 1f)
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .edit().putFloat("mola_glass_quality", quality).apply()
    }

    fun setReduceAnimation(context: Context, value: Boolean) {
        loaded = true
        reduceAnimation = value
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .edit().putBoolean("reduce_animation", value).apply()
    }

    fun duration(normalMillis: Int): Int {
        return if (reduceAnimation) (normalMillis * 0.35f).toInt().coerceAtLeast(60) else normalMillis
    }

    private val offset: Float get() = (quality - 0.5f) * 2f
    val plain: Boolean get() = quality <= 0f
    val borderWidth get() = if (plain) 0.25.dp else 0.5.dp
    val liquidAmount: Float get() = (quality / 0.1f).coerceIn(0f, 1f)
    val blurScale: Float get() = (if (offset < 0f) 1f + offset * 0.45f else 1f + offset * 0.30f) * liquidAmount
    val lensScale: Float get() = (if (offset < 0f) 1f + offset * 0.65f else 1f + offset * 0.40f) * liquidAmount
    val highlightScale: Float get() = (if (offset < 0f) 1f + offset * 0.50f else 1f + offset * 0.15f) * liquidAmount
    val saturationScale: Float get() = (if (offset < 0f) 1f + offset * 0.55f else 1f + offset * 0.25f) * liquidAmount
    val chromaticAberration: Boolean get() = quality > 0.2f
    val lensEnabled: Boolean get() = quality > 0f

    fun captureScale(moving: Boolean): Float {
        if (plain) return 0f
        val rest = when {
            quality <= 0.5f -> 0.25f + quality * 0.5f
            else -> 0.5f + (quality - 0.5f)
        } * (0.35f + 0.65f * liquidAmount)
        return if (moving) rest * 0.5f else rest
    }
}

@Composable
fun rememberGlassBackdrop(generation: Int = 0): LayerBackdrop {
    MolaGlass.load(LocalContext.current)
    val drawContentBlock: ContentDrawScope.() -> Unit = remember {
        {
            drawRect(AppTheme.bg, size = Size(size.width * 2f, size.height * 2f))
            drawContent()
        }
    }
    val backdrop = androidx.compose.runtime.key(generation) { rememberLayerBackdrop(onDraw = drawContentBlock) }
    backdrop.captureScale = MolaGlass.captureScale(false)
    return backdrop
}

@Composable
fun rememberSolidGlassBackdrop(color: Color): Backdrop {
    val draw: DrawScope.() -> Unit = remember(color) {
        { drawRect(color) }
    }
    return rememberCanvasBackdrop(draw)
}

fun Modifier.glassSource(backdrop: LayerBackdrop): Modifier {
    return if (glassSupported() && !MolaGlass.plain) layerBackdrop(backdrop) else this
}


private const val COLOR_VIBRANCY = 1f
private const val BLUR_DP = 2f
private const val LENS_HEIGHT = 0.60f
private const val LENS_AMOUNT = 0.9f
private const val LENS_MAX_DP = 48f
private const val GLASS_TINT_ALPHA = 0.12f

@Composable
fun Modifier.liquidGlass(
    shape: CornerBasedShape,
    light: Boolean = false,
    useLens: Boolean = true,
    tintAlpha: Float? = null,
    blurDp: Float? = null,
    lensScale: Float = 1f,
    brightness: Float = -0.06f,
    saturationBoost: Float = 0.5f,
    backdropOverride: Backdrop? = null,
    tintColor: Color? = null,
    highlightAlpha: Float = 1f,
    exportedBackdrop: LayerBackdrop? = null,
    showShadow: Boolean = true,
    pressEffect: Boolean = false
): Modifier = composed {
    val base = liquidGlassBase(
        shape,
        light,
        useLens,
        tintAlpha,
        blurDp,
        lensScale,
        brightness,
        saturationBoost,
        backdropOverride,
        tintColor,
        highlightAlpha,
        exportedBackdrop,
        showShadow
    )
    if (!pressEffect) {
        return@composed base
    }
    var pressed by remember { mutableStateOf(false) }
    var touchPosition by remember { mutableStateOf(Offset.Zero) }
    val glow by animateFloatAsState(
        if (pressEffect && pressed && !MolaGlass.plain && !MolaGlass.reduceAnimation) 1f else 0f,
        animationSpec = tween(MolaGlass.duration(180), easing = FastOutSlowInEasing),
        label = "glassGlow"
    )
    val pressScale by animateFloatAsState(
        if (pressEffect && pressed && useLens && !MolaGlass.reduceAnimation) 0.965f else 1f,
        animationSpec = tween(MolaGlass.duration(150), easing = FastOutSlowInEasing),
        label = "glassPressScale"
    )
    Modifier
        .graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
            transformOrigin = TransformOrigin.Center
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressedChange = event.changes.firstOrNull { it.pressed }
                    if (pressedChange != null) {
                        touchPosition = pressedChange.position
                        pressed = true
                    } else {
                        pressed = false
                    }
                }
            }
        }
        .then(base)
        .drawWithContent {
            drawContent()
            if (glow > 0f) {
                val outline = shape.createOutline(size, layoutDirection, this)
                drawContext.canvas.save()
                drawContext.canvas.clipOutline(outline, Path())
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.38f * glow),
                            Color.White.copy(alpha = 0.14f * glow),
                            Color.Transparent
                        ),
                        center = touchPosition,
                        radius = 84.dp.toPx()
                    ),
                    size = size
                )
                drawContext.canvas.restore()
            }
        }
}

@Composable
private fun Modifier.liquidGlassBase(
    shape: CornerBasedShape,
    light: Boolean = false,
    useLens: Boolean = true,
    tintAlpha: Float? = null,
    blurDp: Float? = null,
    lensScale: Float = 1f,
    brightness: Float = -0.06f,
    saturationBoost: Float = 0.5f,
    backdropOverride: Backdrop? = null,
    tintColor: Color? = null,
    highlightAlpha: Float = 1f,
    exportedBackdrop: LayerBackdrop? = null,
    showShadow: Boolean = true
): Modifier {
    val light = light || !AppTheme.dark
    MolaGlass.load(LocalContext.current)
    if (!glassSupported()) {
        return background(
            tintColor?.copy(alpha = (tintAlpha ?: 0.80f))
                ?: if (light) Color.White.copy(alpha = 0.55f) else Color(0xFF121212).copy(alpha = tintAlpha ?: 0.80f),
            shape
        ).then(
            if (useLens) {
                Modifier.border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.35f), shape)
            } else {
                Modifier
            }
        )
    }
    val backdrop = backdropOverride ?: LocalGlassBackdrop.current
    val density = LocalDensity.current
    val blurPx = with(density) {
        ((blurDp ?: if (useLens) BLUR_DP else 2.5f) * MolaGlass.blurScale).dp.toPx()
    }
    val lensHeightPx = with(density) { (LENS_HEIGHT * LENS_MAX_DP * lensScale * MolaGlass.lensScale).dp.toPx() }
    val lensAmountPx = with(density) { (LENS_AMOUNT * LENS_MAX_DP * lensScale * MolaGlass.lensScale).dp.toPx() }
    val glassTint = if (tintColor != null) {
        tintColor.copy(alpha = (tintAlpha ?: 0.55f))
    } else if (light) {
        Color.White.copy(alpha = (tintAlpha ?: if (useLens) 0.18f else 0.50f))
    } else {
        Color(0xFF1C1C1E).copy(
            alpha = (tintAlpha ?: if (useLens) GLASS_TINT_ALPHA else 0.38f)
        )
    }

    if (MolaGlass.plain) {
        return background(tintColor?.copy(alpha = 1f) ?: AppTheme.card, shape)
            .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.08f), shape)
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            colorControls(brightness = brightness * MolaGlass.liquidAmount, saturation = 1f + saturationBoost * COLOR_VIBRANCY * MolaGlass.saturationScale)
            blur(blurPx)
            if (useLens && MolaGlass.lensEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && size.isSpecified) {
                lens(
                    refractionHeight = min(lensHeightPx, size.minDimension * 0.48f),
                    refractionAmount = min(lensAmountPx, size.minDimension * 0.9f),
                    depthEffect = true,
                    chromaticAberration = MolaGlass.chromaticAberration
                )
            }
        },
        highlight = if (useLens && MolaGlass.lensEnabled) {
            { Highlight(alpha = highlightAlpha * MolaGlass.highlightScale) }
        } else {
            null
        },
        shadow = if (useLens && MolaGlass.lensEnabled && showShadow) {
            { Shadow.Default }
        } else {
            null
        },
        exportedBackdrop = exportedBackdrop,
        onDrawSurface = {
            drawRect(color = glassTint, size = size)
        }
    )
}
