/*
 * Adapted from Kyant0/AndroidLiquidGlass catalog LiquidBottomTabs,
 * LiquidBottomTab and InteractiveHighlight (Apache-2.0),
 * https://github.com/Kyant0/AndroidLiquidGlass
 * Package renamed, Capsule shape replaced with RoundedCornerShape(50),
 * theme colors taken from AppTheme, accent kept as Mola cyan.
 * See THIRD_PARTY_NOTICES.md.
 */
package id.mola.galery.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import id.mola.galery.ui.AppTheme
import id.mola.galery.ui.glass.backdrop.RuntimeShader
import id.mola.galery.ui.glass.backdrop.asComposeShader
import id.mola.galery.ui.glass.backdrop.backdrops.layerBackdrop
import id.mola.galery.ui.glass.backdrop.backdrops.rememberCombinedBackdrop
import id.mola.galery.ui.glass.backdrop.backdrops.rememberLayerBackdrop
import id.mola.galery.ui.glass.backdrop.drawBackdrop
import id.mola.galery.ui.glass.backdrop.effects.blur
import id.mola.galery.ui.glass.backdrop.effects.lens
import id.mola.galery.ui.glass.backdrop.effects.colorControls
import id.mola.galery.ui.glass.backdrop.highlight.Highlight
import id.mola.galery.ui.glass.backdrop.isRuntimeShaderSupported
import id.mola.galery.ui.glass.backdrop.shadow.InnerShadow
import id.mola.galery.ui.glass.backdrop.shadow.Shadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private val LocalLiquidBottomTabScale =
    staticCompositionLocalOf { { 1f } }

@Composable
fun RowScope.LiquidBottomTab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scale = LocalLiquidBottomTabScale.current
    Column(
        modifier
            .clip(RoundedCornerShape(50))
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val tabScale = scale()
                scaleX = tabScale
                scaleY = tabScale
            },
        verticalArrangement = Arrangement.spacedBy(2f.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}

@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    indicatorVisible: Boolean = true,
    contentHorizontalPadding: Dp = 4.dp,
    content: @Composable RowScope.() -> Unit
) {
    val indicatorHeight = height - 8.dp
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (indicatorVisible) 1f else 0f,
        animationSpec = tween(MolaGlass.duration(180)),
        label = "liquidBottomTabsIndicatorAlpha"
    )
    val backdrop = LocalGlassBackdrop.current
    val isLightTheme = !AppTheme.dark
    val accentColor = Color(0xFF4CC3FF)
    val containerColor =
        if (isLightTheme) Color(0xFFFAFAFA).copy(0.18f)
        else Color(0xFF121212).copy(0.18f)

    val tabsBackdrop = rememberLayerBackdrop()
    tabsBackdrop.captureScale = MolaGlass.captureScale(false)

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val density = LocalDensity.current
        val contentHorizontalPaddingPx = with(density) {
            contentHorizontalPadding.toPx()
        }
        val tabWidth =
            (constraints.maxWidth.toFloat() - contentHorizontalPaddingPx * 2f) / tabsCount

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        var currentIndex by remember {
            mutableIntStateOf(selectedTabIndex())
        }
        val dampedDragAnimation = remember(animationScope) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = (height.value + 6f) / indicatorHeight.value,
                onDragStarted = {},
                onDragStopped = {
                    val targetIndex = targetValue.fastRoundToInt().coerceIn(0, tabsCount - 1)
                    currentIndex = targetIndex
                    animateToValue(targetIndex.toFloat())
                },
                onDrag = { _, dragAmount ->
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    )
                }
            )
        }
        LaunchedEffect(selectedTabIndex) {
            snapshotFlow { selectedTabIndex() }
                .collectLatest { index ->
                    currentIndex = index
                }
        }
        LaunchedEffect(dampedDragAnimation) {
            snapshotFlow { currentIndex }
                .drop(1)
                .collectLatest { index ->
                    dampedDragAnimation.animateToValue(index.toFloat())
                    onTabSelected(index)
                }
        }

        val interactiveHighlight = remember(animationScope) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, offset ->
                    Offset(
                        if (isLtr) {
                            contentHorizontalPaddingPx +
                                (dampedDragAnimation.value + 0.5f) * tabWidth
                        } else {
                            size.width - contentHorizontalPaddingPx -
                                (dampedDragAnimation.value + 0.5f) * tabWidth
                        },
                        size.height / 2f
                    )
                }
            )
        }

        if (MolaGlass.plain) {
            Box(
                Modifier
                    .background(AppTheme.card, RoundedCornerShape(50))
                    .height(height)
                    .fillMaxWidth()
            )
        }

        Row(
            Modifier
                .then(
                    if (MolaGlass.plain) {
                        Modifier.zIndex(1f)
                    } else {
                        Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { RoundedCornerShape(50) },
                    effects = {
                        colorControls(saturation = 1f + 0.5f * MolaGlass.saturationScale)
                        blur(2f.dp.toPx() * MolaGlass.blurScale)
                        if (size.isSpecified && MolaGlass.lensEnabled) lens(30f.dp.toPx() * MolaGlass.lensScale, 42f.dp.toPx() * MolaGlass.lensScale, chromaticAberration = MolaGlass.chromaticAberration)
                    },
                    onDrawSurface = { drawRect(containerColor) }
                        )
                    }
                )
                .then(if (MolaGlass.plain) Modifier else interactiveHighlight.modifier)
                .height(height)
                .fillMaxWidth()
                .padding(horizontal = contentHorizontalPadding, vertical = 4f.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        if (!MolaGlass.plain) CompositionLocalProvider(
            LocalLiquidBottomTabScale provides {
                lerp(1f, 1.2f, dampedDragAnimation.pressProgress)
            }
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { RoundedCornerShape(50) },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress
                            colorControls(saturation = 1f + 0.5f * MolaGlass.saturationScale)
                            blur(2f.dp.toPx() * MolaGlass.blurScale)
                            if (size.isSpecified && MolaGlass.lensEnabled) lens(
                                30f.dp.toPx() * progress * MolaGlass.lensScale,
                                42f.dp.toPx() * progress * MolaGlass.lensScale,
                                chromaticAberration = MolaGlass.chromaticAberration
                            )
                        },
                        highlight = {
                            val progress = dampedDragAnimation.pressProgress
                            Highlight.Default.copy(alpha = progress * MolaGlass.highlightScale)
                        },
                        onDrawSurface = { drawRect(containerColor) }
                    )
                    .then(interactiveHighlight.modifier)
                    .height(indicatorHeight)
                    .fillMaxWidth()
                    .padding(horizontal = contentHorizontalPadding),
                    verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        Box(
            Modifier
                .padding(horizontal = contentHorizontalPadding)
                .alpha(indicatorAlpha)
                .graphicsLayer {
                    if (MolaGlass.plain) {
                        scaleX = dampedDragAnimation.scaleX
                        scaleY = dampedDragAnimation.scaleY
                    }
                    translationX =
                        if (isLtr) dampedDragAnimation.value * tabWidth
                        else size.width - (dampedDragAnimation.value + 1f) * tabWidth
                }
                .then(
                    if (indicatorVisible) interactiveHighlight.gestureModifier
                    else Modifier
                )
                .then(
                    if (indicatorVisible) dampedDragAnimation.modifier
                    else Modifier
                )
                .then(
                    if (MolaGlass.plain) {
                        Modifier.background(AppTheme.card2, RoundedCornerShape(50))
                    } else {
                        Modifier.drawBackdrop(
                    backdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop),
                    shape = { RoundedCornerShape(50) },
                    effects = {
                        val progress = dampedDragAnimation.pressProgress
                        if (size.isSpecified && MolaGlass.lensEnabled) lens(
                            16f.dp.toPx() * progress * MolaGlass.lensScale,
                            26f.dp.toPx() * progress * MolaGlass.lensScale,
                            chromaticAberration = MolaGlass.chromaticAberration
                        )
                    },
                    highlight = {
                        val progress = dampedDragAnimation.pressProgress
                        Highlight.Default.copy(alpha = progress * MolaGlass.highlightScale)
                    },
                    shadow = {
                        val progress = dampedDragAnimation.pressProgress
                        Shadow(alpha = progress)
                    },
                    innerShadow = {
                        val progress = dampedDragAnimation.pressProgress
                        InnerShadow(
                            radius = 8f.dp * progress,
                            alpha = progress * MolaGlass.highlightScale
                        )
                    },
                    layerBlock = {
                        scaleX = dampedDragAnimation.scaleX
                        scaleY = dampedDragAnimation.scaleY
                        val velocity = dampedDragAnimation.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val progress = dampedDragAnimation.pressProgress
                        drawRect(
                            if (isLightTheme) {
                                Color.Black.copy(0.1f)
                            } else {
                                Color.White.copy(0.1f)
                            },
                            alpha = 1f - progress
                        )
                        drawRect(Color.Black.copy(alpha = 0.03f * progress))
                    }
                        )
                    }
                )
                .height(indicatorHeight)
                .fillMaxWidth(1f / tabsCount)
        )
    }
}

private class InteractiveHighlight(
    val animationScope: CoroutineScope,
    val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset }
) {

    private val pressProgressAnimationSpec =
        spring(0.85f, 300f, 0.001f)
    private val positionAnimationSpec =
        spring(0.85f, 300f, Offset.VisibilityThreshold)

    private val pressProgressAnimation =
        Animatable(0f, 0.001f)
    private val positionAnimation =
        Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

    private var startPosition = Offset.Zero
    val pressProgress: Float get() = pressProgressAnimation.value
    val offset: Offset get() = positionAnimation.value - startPosition

    private val shader =
        if (isRuntimeShaderSupported()) {
            RuntimeShader(
                """
uniform float2 size;
layout(color) uniform half4 color;
uniform float radius;
uniform float2 position;

half4 main(float2 coord) {
    float dist = distance(coord, position);
    float intensity = smoothstep(radius, radius * 0.5, dist);
    return color * intensity;
}"""
            )
        } else {
            null
        }

    val modifier: Modifier =
        Modifier.drawWithContent {
            val progress = if (MolaGlass.reduceAnimation) 0f else pressProgressAnimation.value
            if (progress > 0f) {
                if (shader != null) {
                    drawRect(
                        Color.White.copy(0.08f * progress),
                        blendMode = BlendMode.Plus
                    )
                    shader.apply {
                        val position = position(size, positionAnimation.value)
                        setFloatUniform("size", size.width, size.height)
                        setColorUniform("color", Color.White.copy(0.15f * progress))
                        setFloatUniform("radius", size.minDimension * 1.5f)
                        setFloatUniform(
                            "position",
                            position.x.fastCoerceIn(0f, size.width),
                            position.y.fastCoerceIn(0f, size.height)
                        )
                    }
                    drawRect(
                        ShaderBrush(shader.asComposeShader()),
                        blendMode = BlendMode.Plus
                    )
                } else {
                    drawRect(
                        Color.White.copy(0.25f * progress),
                        blendMode = BlendMode.Plus
                    )
                }
            }

            drawContent()
        }

    val gestureModifier: Modifier =
        Modifier.pointerInput(animationScope) {
            inspectDragGestures(
                onDragStart = { down ->
                    startPosition = down.position
                    animationScope.launch {
                        launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
                        launch { positionAnimation.snapTo(startPosition) }
                    }
                },
                onDragEnd = {
                    animationScope.launch {
                        launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                        launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                    }
                },
                onDragCancel = {
                    animationScope.launch {
                        launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                        launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                    }
                }
            ) { change, _ ->
                animationScope.launch { positionAnimation.snapTo(change.position) }
            }
        }
}
