package id.mola.galery.ui

import android.content.Intent
import android.provider.Settings
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mola.galery.data.AppUpdateChecker
import id.mola.galery.ui.glass.MolaGlass
import id.mola.galery.ui.glass.liquidGlass
import java.io.File
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import kotlin.math.pow
import kotlin.math.roundToInt


@Composable
fun rememberFluidPopupProgress(visible: Boolean): State<Float> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        progress.animateTo(
            targetValue = if (visible) 1f else 0f,
            animationSpec = tween(
                durationMillis = MolaGlass.duration(if (visible) 340 else 230),
                easing = FastOutSlowInEasing
            )
        )
    }
    return remember(progress) { derivedStateOf { progress.value } }
}

fun Modifier.fluidGlassPopup(
    progress: State<Float>,
    origin: TransformOrigin = TransformOrigin(0.5f, 0.5f)
): Modifier {
    return graphicsLayer {
        val morph = progress.value.coerceIn(0f, 1f)
        val settle = morph.pow(0.82f)
        if (MolaGlass.reduceAnimation) {
            scaleX = 0.97f + 0.03f * settle
            scaleY = 0.94f + 0.06f * morph
            translationX = (1f - morph) * (0.5f - origin.pivotFractionX) * 8f
            translationY = (1f - morph) * (0.5f - origin.pivotFractionY) * 10f
        } else {
            scaleX = 0.86f + 0.14f * settle
            scaleY = 0.68f + 0.32f * morph
            translationX = (1f - morph) * (0.5f - origin.pivotFractionX) * 28f
            translationY = (1f - morph) * (0.5f - origin.pivotFractionY) * 36f
        }
        alpha = (morph * 1.35f).coerceIn(0f, 1f)
        transformOrigin = origin
    }
}

@Composable
fun BoxScope.StackedGlassPopup(
    visible: Boolean,
    anchor: IntRect?,
    widthDp: Int,
    estimatedHeightDp: Int,
    horizontalInsetDp: Int,
    verticalInsetDp: Int,
    onDismiss: () -> Unit,
    content: @Composable (Float) -> Unit
) {
    var lastAnchor by remember { mutableStateOf<IntRect?>(null) }
    if (anchor != null) lastAnchor = anchor
    var measuredHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.roundToPx() }
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.roundToPx() }
    val widthPx = with(density) { widthDp.dp.roundToPx() }
    val marginPx = with(density) { 12.dp.roundToPx() }
    val heightPx = if (measuredHeightPx > 0) {
        measuredHeightPx
    } else {
        with(density) { estimatedHeightDp.dp.roundToPx() }
    }
    val target = lastAnchor
    val rawX = if (target != null) {
        target.right + with(density) { horizontalInsetDp.dp.roundToPx() } - widthPx
    } else {
        screenWidthPx - widthPx - marginPx
    }
    val rawY = if (target != null) {
        target.top - with(density) { verticalInsetDp.dp.roundToPx() }
    } else {
        marginPx * 4
    }
    val popupX = rawX.coerceIn(
        marginPx,
        (screenWidthPx - widthPx - marginPx).coerceAtLeast(marginPx)
    )
    val popupY = rawY.coerceIn(
        marginPx,
        (screenHeightPx - heightPx - marginPx).coerceAtLeast(marginPx)
    )
    val origin = if (target != null && heightPx > 0) {
        TransformOrigin(
            ((target.left + target.right) / 2f - popupX) / widthPx.toFloat(),
            ((target.top + target.bottom) / 2f - popupY) / heightPx.toFloat()
        )
    } else {
        TransformOrigin(0.92f, 0.03f)
    }
    if (visible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
        )
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(MolaGlass.duration(220))),
        exit = fadeOut(tween(MolaGlass.duration(240))),
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset { IntOffset(popupX, popupY) }
    ) {
        val progress = rememberFluidPopupProgress(visible)
        Box(
            modifier = Modifier
                .fluidGlassPopup(progress, origin)
                .onSizeChanged { measuredHeightPx = it.height }
        ) {
            content(1f)
        }
    }
}

data class GlassConfirm(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val destructive: Boolean = true,
    val cancelLabel: String = "Cancel",
    val onCancel: (() -> Unit)? = null,
    val onConfirm: () -> Unit
)

@Composable
fun GlassPopupButton(
    label: String,
    tintColor: Color?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .liquidGlass(
                RoundedCornerShape(50),
                useLens = true,
                tintAlpha = if (tintColor != null) 0.72f else null,
                brightness = if (tintColor != null) -0.16f else -0.06f,
                tintColor = tintColor, pressEffect = true)
            .border(
                0.5.dp,
                (tintColor ?: AppTheme.overlay).copy(alpha = if (tintColor != null) 0.60f else 0.22f),
                RoundedCornerShape(50)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled
            ) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (tintColor != null) Color.White else AppTheme.text,
            fontSize = if (label.length > 12) 13.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
        )
    }
}

@Composable
fun GlassConfirmPopup(confirm: GlassConfirm?, onDismiss: () -> Unit) {
    if (confirm != null) BackHandler { onDismiss() }
    var lastConfirm by remember { mutableStateOf<GlassConfirm?>(null) }
    if (confirm != null) lastConfirm = confirm
    AnimatedVisibility(
        visible = confirm != null,
        enter = fadeIn(tween(MolaGlass.duration(160))),
        exit = fadeOut(tween(MolaGlass.duration(240)))
    ) {
        val current = lastConfirm ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            val popupProgress = rememberFluidPopupProgress(confirm != null)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(popupProgress, TransformOrigin(0.5f, 0.5f))
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = current.title,
                        color = AppTheme.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = current.message,
                        color = AppTheme.secondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GlassPopupButton(
                            label = current.cancelLabel,
                            tintColor = null,
                            modifier = Modifier.weight(1f)
                        ) {
                            onDismiss()
                            current.onCancel?.invoke()
                        }
                        GlassPopupButton(
                            label = current.confirmLabel,
                            tintColor = if (current.destructive) Color(0xFFD70015) else Color(0xFF0055D4),
                            modifier = Modifier.weight(1f)
                        ) {
                            onDismiss()
                            current.onConfirm()
                        }
                    }
                }
        }
    }
}

@Composable
fun AboutMolaPopup(visible: Boolean, onDismiss: () -> Unit) {
    if (visible) BackHandler { onDismiss() }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(MolaGlass.duration(160))),
        exit = fadeOut(tween(MolaGlass.duration(240)))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            val popupProgress = rememberFluidPopupProgress(visible)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(popupProgress, TransformOrigin(0.5f, 0.5f))
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .liquidGlass(
                            RoundedCornerShape(28.dp),
                            useLens = false,
                            tintAlpha = 0.68f,
                            blurDp = 28f,
                            brightness = -0.14f)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(horizontal = 24.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id.mola.galery.R.drawable.ic_launcher_foreground),
                            contentDescription = "Mola Galery",
                            modifier = Modifier.size(84.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Mola Galery",
                        color = AppTheme.text,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Version 1.3",
                        color = AppTheme.secondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "A liquid glass photo gallery for Android. Browse,\norganize, edit, and relive your photos\nand videos, all on this device.",
                        color = AppTheme.secondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    val context = LocalContext.current
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Created by ",
                            color = AppTheme.secondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "anpa26",
                            color = Color(0xFF409CFF),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/anpa26"))
                                    )
                                }
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Licensed under GPL-3.0",
                        color = AppTheme.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    GlassPopupButton(
                        label = "Close",
                        tintColor = Color(0xFF0055D4),
                        modifier = Modifier.fillMaxWidth()
                    ) { onDismiss() }
                }
        }
    }
}

@Composable
fun ExtractedTextPopup(
    visible: Boolean,
    extracting: Boolean,
    text: String,
    copied: Boolean,
    onCopyAgain: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val link = remember(text) {
        Regex("""https?://[^\s]+|www\.[^\s]+""").find(text)?.value
            ?.trimEnd('.', ',', ')', ']', '}')
    }
    if (visible) BackHandler { onDismiss() }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(MolaGlass.duration(160))),
        exit = fadeOut(tween(MolaGlass.duration(240)))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            val popupProgress = rememberFluidPopupProgress(visible)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(popupProgress, TransformOrigin(0.5f, 0.5f))
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Extracted Text",
                        color = AppTheme.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when {
                            extracting -> "Reading text from this photo..."
                            text.isBlank() -> "No text found in this photo."
                            copied -> "Copied to clipboard"
                            else -> "Text found"
                        },
                        color = if (copied && text.isNotBlank()) Color(0xFF30D158) else AppTheme.secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    if (text.isNotBlank()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(AppTheme.overlay.copy(alpha = 0.08f))
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = text,
                                color = AppTheme.text,
                                fontSize = 14.sp,
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GlassPopupButton(
                            label = "Close",
                            tintColor = null,
                            modifier = Modifier.weight(1f)
                        ) { onDismiss() }
                        GlassPopupButton(
                            label = if (copied) "Copy Again" else "Copy",
                            tintColor = if (link == null) Color(0xFF0055D4) else null,
                            modifier = Modifier.weight(1f)
                        ) { onCopyAgain() }
                        if (link != null) {
                            GlassPopupButton(
                                label = "Open",
                                tintColor = Color(0xFF0055D4),
                                modifier = Modifier.weight(1f)
                            ) {
                                onDismiss()
                                val url = if (link.startsWith("www.", true)) {
                                    "https://" + link
                                } else {
                                    link
                                }
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    )
                                }
                            }
                        }
                    }
                }
        }
    }
}

@Composable
fun PermissionSheet(visible: Boolean, denied: Boolean, onContinue: () -> Unit) {
    if (visible) BackHandler { }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(MolaGlass.duration(220))),
        exit = fadeOut(tween(MolaGlass.duration(240)))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {},
            contentAlignment = Alignment.BottomCenter
        ) {
            val popupProgress = rememberFluidPopupProgress(visible)
                val configuration = LocalConfiguration.current
                val fontScale = LocalDensity.current.fontScale
                val compactSheet = configuration.screenHeightDp < 720 || fontScale > 1.15f
                val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(popupProgress, TransformOrigin(0.5f, 1f))
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .heightIn(max = (configuration.screenHeightDp * 0.86f).dp)
                        .liquidGlass(
                            sheetShape,
                            useLens = true,
                            tintAlpha = if (AppTheme.dark) 0.32f else 0.18f,
                            blurDp = 4f,
                            lensScale = 0.35f,
                            brightness = -0.08f,
                            highlightAlpha = 0f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .navigationBarsPadding()
                        .padding(
                            start = 28.dp,
                            end = 28.dp,
                            top = if (compactSheet) 16.dp else 24.dp,
                            bottom = if (compactSheet) 28.dp else 36.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                    Spacer(modifier = Modifier.height(if (compactSheet) 4.dp else 12.dp))
                    Box(
                        modifier = Modifier
                            .size(if (compactSheet) 72.dp else 92.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id.mola.galery.R.drawable.ic_launcher_foreground),
                            contentDescription = "Mola Galery",
                            modifier = Modifier.size(if (compactSheet) 72.dp else 92.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(if (compactSheet) 14.dp else 18.dp))
                    Text(
                        text = "Privacy for your Media",
                        color = AppTheme.text,
                        fontSize = if (compactSheet) 27.sp else 30.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (denied) {
                            "Access is still off.\nTap Continue to try again,\nor open Settings to allow it there."
                        } else {
                            "Your library stays on this device.\nAllow all photos and videos,\nor select only the items\nyou want to show."
                        },
                        color = if (denied) Color(0xFFFF9F0A) else AppTheme.secondary,
                        fontSize = 16.sp,
                        fontWeight = if (denied) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 340.dp)
                    )
                    Spacer(modifier = Modifier.height(if (compactSheet) 18.dp else 22.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(if (compactSheet) 16.dp else 20.dp)
                    ) {
                        PrivacyPoint(
                            title = "Stays on your device",
                            message = "Your library is read locally and never leaves this phone.",
                            color = Color(0xFF30D158)
                        ) { LibraryIcon(it, Modifier.size(22.dp)) }
                        PrivacyPoint(
                            title = "You choose the access",
                            message = "Allow all photos and videos, or select only specific items.",
                            color = Color(0xFF409CFF)
                        ) { CheckIcon(it, Modifier.size(22.dp)) }
                        PrivacyPoint(
                            title = "No uploads",
                            message = "Mola does not upload, sell, or share your photos and videos.",
                            color = Color(0xFFBF5AF2)
                        ) { LockIcon(it, Modifier.size(22.dp)) }
                    }
                    }
                    Spacer(modifier = Modifier.height(if (compactSheet) 22.dp else 28.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .liquidGlass(
                                RoundedCornerShape(50),
                                useLens = true,
                                tintAlpha = 0.72f,
                                brightness = -0.16f,
                                tintColor = Color(0xFF0055D4), pressEffect = true)
                            .border(MolaGlass.borderWidth, Color(0xFF0055D4).copy(alpha = 0.60f), RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onContinue() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Continue",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                    if (denied) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val context = LocalContext.current
                        Text(
                            text = "Open Settings",
                            color = Color(0xFF409CFF),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:" + context.packageName)
                                            )
                                        )
                                    }
                                }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
        }
    }
}

@Composable
private fun PrivacyPoint(
    title: String,
    message: String,
    color: Color,
    icon: @Composable (Color) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(50))
                .background(color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            icon(color)
        }
        Spacer(modifier = Modifier.size(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = AppTheme.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = message,
                color = AppTheme.secondary,
                fontSize = 14.sp
            )
        }
    }
}

private fun formatReleaseNotes(raw: String?): String? {
    return raw
        ?.replace("\r\n", "\n")
        ?.lineSequence()
        ?.map { line ->
            line.trimEnd()
                .trimStart()
                .replace(Regex("^#{1,6}\\s+"), "")
                .replace("**", "")
                .replace("`", "")
        }
        ?.fold(mutableListOf<String>()) { lines, line ->
            if (line.isNotBlank() || (lines.isNotEmpty() && lines.last().isNotBlank())) {
                lines.add(line)
            }
            lines
        }
        ?.dropLastWhile { it.isBlank() }
        ?.joinToString("\n")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

@Composable
private fun ReleaseNotesBox(rawNotes: String?) {
    val notes = formatReleaseNotes(rawNotes) ?: return
    Spacer(modifier = Modifier.height(14.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 240.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AppTheme.overlay.copy(alpha = 0.08f))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = notes,
            color = AppTheme.text,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.verticalScroll(rememberScrollState())
        )
    }
}

@Composable
fun WhatsNewPopup(
    info: AppUpdateChecker.WhatsNewInfo?,
    onDismiss: () -> Unit
) {
    if (info != null) {
        BackHandler { onDismiss() }
    }
    var lastInfo by remember { mutableStateOf<AppUpdateChecker.WhatsNewInfo?>(null) }
    if (info != null) lastInfo = info
    AnimatedVisibility(
        visible = info != null,
        enter = fadeIn(tween(MolaGlass.duration(160))),
        exit = fadeOut(tween(MolaGlass.duration(240)))
    ) {
        val current = lastInfo ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            val popupProgress = rememberFluidPopupProgress(info != null)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(popupProgress, TransformOrigin(0.5f, 0.5f))
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .liquidGlass(
                            RoundedCornerShape(28.dp),
                            useLens = false,
                            tintAlpha = 0.68f,
                            blurDp = 28f,
                            brightness = -0.14f)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "What's New",
                        color = AppTheme.text,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Mola Galery " + current.version,
                        color = AppTheme.secondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    ReleaseNotesBox(current.notes)
                    Spacer(modifier = Modifier.height(18.dp))
                    GlassPopupButton(
                        label = "Done",
                        tintColor = Color(0xFF0055D4),
                        modifier = Modifier.fillMaxWidth()
                    ) { onDismiss() }
                }
        }
    }
}

@Composable
fun UpdateAvailablePopup(
    info: AppUpdateChecker.UpdateInfo?,
    downloadState: AppUpdateChecker.DownloadState,
    onLater: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: (File) -> Unit,
    onOpenRelease: () -> Unit
) {
    val downloading = downloadState is AppUpdateChecker.DownloadState.Downloading
    if (info != null) {
        BackHandler {
            if (downloading) onCancelDownload() else onLater()
        }
    }
    var lastInfo by remember { mutableStateOf<AppUpdateChecker.UpdateInfo?>(null) }
    if (info != null) lastInfo = info
    AnimatedVisibility(
        visible = info != null,
        enter = fadeIn(tween(MolaGlass.duration(160))),
        exit = fadeOut(tween(MolaGlass.duration(240)))
    ) {
        val current = lastInfo ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (!downloading) onLater()
                }
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            val popupProgress = rememberFluidPopupProgress(info != null)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(popupProgress, TransformOrigin(0.5f, 0.5f))
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .liquidGlass(
                            RoundedCornerShape(28.dp),
                            useLens = false,
                            tintAlpha = 0.68f,
                            blurDp = 28f,
                            brightness = -0.14f)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Update Available",
                        color = AppTheme.text,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Mola Galery " + current.version + " is available.",
                        color = AppTheme.secondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    ReleaseNotesBox(current.notes)
                    when (val state = downloadState) {
                        is AppUpdateChecker.DownloadState.Downloading -> {
                            Spacer(modifier = Modifier.height(18.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(AppTheme.overlay.copy(alpha = 0.16f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(state.fraction.coerceIn(0f, 1f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0xFF409CFF))
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Downloading " +
                                    (state.fraction.coerceIn(0f, 1f) * 100f).toInt() + "%",
                                color = AppTheme.secondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            GlassPopupButton(
                                label = "Cancel",
                                tintColor = null,
                                modifier = Modifier.fillMaxWidth()
                            ) { onCancelDownload() }
                        }
                        is AppUpdateChecker.DownloadState.Ready -> {
                            Spacer(modifier = Modifier.height(18.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                GlassPopupButton(
                                    label = "Later",
                                    tintColor = null,
                                    modifier = Modifier.weight(1f)
                                ) { onLater() }
                                GlassPopupButton(
                                    label = "Install Now",
                                    tintColor = Color(0xFF0055D4),
                                    modifier = Modifier.weight(1f)
                                ) { onInstall(state.file) }
                            }
                        }
                        is AppUpdateChecker.DownloadState.Failed -> {
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = state.message,
                                color = Color(0xFFFF9F0A),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                GlassPopupButton(
                                    label = "Later",
                                    tintColor = null,
                                    modifier = Modifier.weight(1f)
                                ) { onLater() }
                                GlassPopupButton(
                                    label = if (current.apkUrl == null) "Open Release" else "Try Again",
                                    tintColor = Color(0xFF0055D4),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (current.apkUrl == null) onOpenRelease() else onDownload()
                                }
                            }
                        }
                        AppUpdateChecker.DownloadState.Idle -> {
                            Spacer(modifier = Modifier.height(18.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                GlassPopupButton(
                                    label = "Later",
                                    tintColor = null,
                                    modifier = Modifier.weight(1f)
                                ) { onLater() }
                                GlassPopupButton(
                                    label = if (current.apkUrl == null) "Open Release" else "Download",
                                    tintColor = Color(0xFF0055D4),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (current.apkUrl == null) onOpenRelease() else onDownload()
                                }
                            }
                        }
                    }
                }
        }
    }
}
