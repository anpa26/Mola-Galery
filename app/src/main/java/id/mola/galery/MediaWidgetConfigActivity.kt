package id.mola.galery

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mola.galery.data.MolaAdvanceSecurity
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.ui.AppTheme
import id.mola.galery.ui.CheckIcon
import id.mola.galery.ui.ChevronIcon
import id.mola.galery.ui.CloseIcon
import id.mola.galery.ui.glass.LiquidSwitch
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberGlassBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MediaWidgetConfigActivity : ComponentActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pickerLaunched = false
    private var pickedItems by mutableStateOf<List<WidgetMediaItem>>(emptyList())
    private var cropIndex by mutableIntStateOf(0)
    private var textPlacement by mutableStateOf(WidgetTextPlacement.BELOW)
    private var customText by mutableStateOf("")
    private var textSize by mutableStateOf(WidgetTextSize.MEDIUM)
    private var textBold by mutableStateOf(true)
    private var playOnce by mutableStateOf(false)
    private var widgetWidthScalePercent by mutableIntStateOf(WIDGET_MAX_SCALE_PERCENT)
    private var widgetHeightScalePercent by mutableIntStateOf(WIDGET_MAX_SCALE_PERCENT)
    private var widgetHorizontalOffsetDp by mutableIntStateOf(0)
    private var widgetVerticalOffsetDp by mutableIntStateOf(0)

    private val pickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK ||
            widgetId == AppWidgetManager.INVALID_APPWIDGET_ID
        ) {
            finish()
            return@registerForActivityResult
        }
        val data = result.data
        val uris = mutableListOf<Uri>()
        val clip = data?.clipData
        if (clip != null) {
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index).uri?.let { uris += it }
            }
        }
        if (uris.isEmpty()) data?.data?.let { uris += it }
        val items = uris.distinct().take(WIDGET_MAX_ITEMS).map { uri ->
            val type = runCatching { contentResolver.getType(uri) }.getOrNull()
            WidgetMediaItem(uri = uri, video = type?.startsWith("video/") == true)
        }
        if (items.isEmpty()) {
            finish()
            return@registerForActivityResult
        }
        pickedItems = items
        cropIndex = 0
    }

    override fun onResume() {
        super.onResume()
        MolaCodeSession.onActivityResumed(this)
        AppTheme.applyWindowAppearance(this)
        MolaAdvanceSecurity.apply(this, window)
    }

    override fun onStop() {
        MolaCodeSession.onActivityStopped(this)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindowAppearance(this)
        MolaAdvanceSecurity.apply(this, window)
        setResult(Activity.RESULT_CANCELED)
        widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        pickerLaunched = savedInstanceState?.getBoolean("picker_launched", false) == true
        pickedItems = decodeWidgetMediaItems(savedInstanceState?.getString("picked_items"))
        cropIndex = savedInstanceState?.getInt("crop_index", 0) ?: 0
        textPlacement = savedInstanceState?.getString("label_placement")
            ?.let { stored ->
                WidgetTextPlacement.entries.firstOrNull { it.name == stored }
            }
            ?: loadWidgetTextPlacement(this, widgetId)
        customText = savedInstanceState?.getString("label_text")
            ?: loadWidgetCustomText(this, widgetId)
        textSize = savedInstanceState?.getString("label_size")
            ?.let { stored -> WidgetTextSize.entries.firstOrNull { it.name == stored } }
            ?: loadWidgetTextSize(this, widgetId)
        textBold = savedInstanceState?.getBoolean("label_bold")
            ?: loadWidgetTextBold(this, widgetId)
        playOnce = savedInstanceState?.getBoolean("video_play_once")
            ?: loadWidgetPlayOnce(this, widgetId)
        val savedLegacyScale = savedInstanceState
            ?.takeIf { it.containsKey("scale_percent") }
            ?.getInt("scale_percent")
        widgetWidthScalePercent = savedInstanceState
            ?.takeIf { it.containsKey("width_scale_percent") }
            ?.getInt("width_scale_percent")
            ?: savedLegacyScale
            ?: loadWidgetWidthScalePercent(this, widgetId)
        widgetHeightScalePercent = savedInstanceState
            ?.takeIf { it.containsKey("height_scale_percent") }
            ?.getInt("height_scale_percent")
            ?: savedLegacyScale
            ?: loadWidgetHeightScalePercent(this, widgetId)
        widgetHorizontalOffsetDp = savedInstanceState
            ?.takeIf { it.containsKey("horizontal_offset_dp") }
            ?.getInt("horizontal_offset_dp")
            ?: loadWidgetHorizontalOffsetDp(this, widgetId)
        widgetVerticalOffsetDp = savedInstanceState
            ?.takeIf { it.containsKey("vertical_offset_dp") }
            ?.getInt("vertical_offset_dp")
            ?: loadWidgetVerticalOffsetDp(this, widgetId)
        val manager = AppWidgetManager.getInstance(this)
        val (widthDp, heightDp) = widgetSizeDp(this, manager, widgetId, null)
        setContent {
            AppTheme.systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppTheme.bg)
            ) {
                val items = pickedItems
                if (items.isNotEmpty() && cropIndex in items.indices) {
                    WidgetCropScreen(
                        item = items[cropIndex],
                        index = cropIndex,
                        total = items.size,
                        widthDp = widthDp,
                        heightDp = heightDp,
                        textPlacement = textPlacement,
                        onTextPlacementChange = { textPlacement = it },
                        customText = customText,
                        onCustomTextChange = { customText = it },
                        textSize = textSize,
                        onTextSizeChange = { textSize = it },
                        textBold = textBold,
                        onTextBoldChange = { textBold = it },
                        showPlayback = items.size == 1 && items.first().video,
                        playOnce = playOnce,
                        onPlayOnceChange = { playOnce = it },
                        widthScalePercent = widgetWidthScalePercent,
                        onWidthScalePercentChange = { widgetWidthScalePercent = it },
                        heightScalePercent = widgetHeightScalePercent,
                        onHeightScalePercentChange = { widgetHeightScalePercent = it },
                        horizontalOffsetDp = widgetHorizontalOffsetDp,
                        onHorizontalOffsetDpChange = { widgetHorizontalOffsetDp = it },
                        verticalOffsetDp = widgetVerticalOffsetDp,
                        onVerticalOffsetDpChange = { widgetVerticalOffsetDp = it },
                        onCancel = { finish() },
                        onDone = { cropped ->
                            val updated = items.toMutableList()
                            updated[cropIndex] = cropped
                            pickedItems = updated
                            if (cropIndex >= updated.lastIndex) {
                                saveWidgetMediaList(this@MediaWidgetConfigActivity, widgetId, updated)
                                saveWidgetTextSettings(
                                    this@MediaWidgetConfigActivity,
                                    widgetId,
                                    textPlacement,
                                    customText,
                                    textSize,
                                    textBold,
                                    playOnce,
                                    widgetWidthScalePercent,
                                    widgetHeightScalePercent,
                                    widgetHorizontalOffsetDp,
                                    widgetVerticalOffsetDp
                                )
                                updateMediaWidget(this@MediaWidgetConfigActivity, widgetId)
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent().putExtra(
                                        AppWidgetManager.EXTRA_APPWIDGET_ID,
                                        widgetId
                                    )
                                )
                                finish()
                            } else {
                                cropIndex += 1
                            }
                        }
                    )
                }
            }
        }
        if (!pickerLaunched) {
            pickerLaunched = true
            pickerLauncher.launch(
                Intent(this, MediaPickerActivity::class.java).apply {
                    action = Intent.ACTION_GET_CONTENT
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    putExtra("maxItems", WIDGET_MAX_ITEMS)
                }
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("picker_launched", pickerLaunched)
        outState.putString("picked_items", encodeWidgetMediaItems(pickedItems))
        outState.putInt("crop_index", cropIndex)
        outState.putString("label_placement", textPlacement.name)
        outState.putString("label_text", customText)
        outState.putString("label_size", textSize.name)
        outState.putBoolean("label_bold", textBold)
        outState.putBoolean("video_play_once", playOnce)
        outState.putInt("width_scale_percent", widgetWidthScalePercent)
        outState.putInt("height_scale_percent", widgetHeightScalePercent)
        outState.putInt("horizontal_offset_dp", widgetHorizontalOffsetDp)
        outState.putInt("vertical_offset_dp", widgetVerticalOffsetDp)
        super.onSaveInstanceState(outState)
    }
}

@Composable
private fun WidgetCropScreen(
    item: WidgetMediaItem,
    index: Int,
    total: Int,
    widthDp: Int,
    heightDp: Int,
    textPlacement: WidgetTextPlacement,
    onTextPlacementChange: (WidgetTextPlacement) -> Unit,
    customText: String,
    onCustomTextChange: (String) -> Unit,
    textSize: WidgetTextSize,
    onTextSizeChange: (WidgetTextSize) -> Unit,
    textBold: Boolean,
    onTextBoldChange: (Boolean) -> Unit,
    showPlayback: Boolean,
    playOnce: Boolean,
    onPlayOnceChange: (Boolean) -> Unit,
    widthScalePercent: Int,
    onWidthScalePercentChange: (Int) -> Unit,
    heightScalePercent: Int,
    onHeightScalePercentChange: (Int) -> Unit,
    horizontalOffsetDp: Int,
    onHorizontalOffsetDpChange: (Int) -> Unit,
    verticalOffsetDp: Int,
    onVerticalOffsetDpChange: (Int) -> Unit,
    onCancel: () -> Unit,
    onDone: (WidgetMediaItem) -> Unit
) {
    val (imageWidthDp, imageHeightDp) = widgetImageSizeDp(
        widthDp,
        heightDp,
        textPlacement,
        widthScalePercent,
        heightScalePercent
    )
    val widgetRatio = imageWidthDp / imageHeightDp.coerceAtLeast(1f)
    val displayText = customText.trim().ifBlank { WIDGET_DEFAULT_TEXT }
    var openMenu by remember { mutableStateOf(WidgetCropMenu.NONE) }
    var settingsOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(40.dp) }
    var previewHeight by remember { mutableStateOf(0.dp) }
    BackHandler(enabled = openMenu != WidgetCropMenu.NONE || settingsOpen) {
        if (openMenu != WidgetCropMenu.NONE) {
            openMenu = WidgetCropMenu.NONE
        } else {
            settingsOpen = false
        }
    }
    val context = LocalContext.current
    var bitmap by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    var loadFailed by remember(item.uri) { mutableStateOf(false) }
    LaunchedEffect(item.uri) {
        val loaded = withContext(Dispatchers.IO) {
            decodeWidgetBitmap(context, item.uri, item.video, 900, 900)
                ?: runCatching {
                    context.contentResolver.loadThumbnail(item.uri, Size(900, 900), null)
                }.getOrNull()
        }
        bitmap = loaded
        loadFailed = loaded == null
    }
    var centerX by remember(item.uri, index) { mutableFloatStateOf(item.centerX) }
    var centerY by remember(item.uri, index) { mutableFloatStateOf(item.centerY) }
    var cropScale by remember(item.uri, index) { mutableFloatStateOf(item.cropScale) }

    fun visibleFractions(source: Bitmap): Pair<Float, Float> {
        val sourceRatio = source.width.toFloat() / source.height.toFloat()
        val baseWidth: Float
        val baseHeight: Float
        if (sourceRatio > widgetRatio) {
            baseWidth = widgetRatio / sourceRatio
            baseHeight = 1f
        } else {
            baseWidth = 1f
            baseHeight = sourceRatio / widgetRatio
        }
        return (baseWidth / cropScale) to (baseHeight / cropScale)
    }

    val backdrop = rememberGlassBackdrop()
    Box(modifier = Modifier.fillMaxSize()) {
    if (!settingsOpen) {
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
    Box(modifier = Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .glassSource(backdrop)
            .background(AppTheme.bg)
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.onSizeChanged {
                headerHeight = with(density) { it.height.toDp() }
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AppTheme.card)
                    .clickable { onCancel() },
                contentAlignment = Alignment.Center
            ) {
                CloseIcon(AppTheme.text, Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Crop Widget",
                    color = AppTheme.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (total > 1) {
                        "Item ${index + 1} of $total • Drag to move, pinch to zoom"
                    } else {
                        "Drag to move, pinch to zoom"
                    },
                    color = AppTheme.secondary,
                    fontSize = 13.sp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .liquidGlass(RoundedCornerShape(50), pressEffect = true)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { settingsOpen = true }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Settings",
                    color = AppTheme.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        bottom = if (textPlacement == WidgetTextPlacement.BELOW) {
                            30.dp
                        } else {
                            0.dp
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
            val source = bitmap
            Box(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .aspectRatio(widgetRatio)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppTheme.card),
                contentAlignment = Alignment.Center
            ) {
                if (source != null) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(source, widgetRatio) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    cropScale = (cropScale * zoom).coerceIn(1f, 4f)
                                    val (visibleWidth, visibleHeight) = visibleFractions(source)
                                    centerX = (centerX - pan.x / size.width * visibleWidth)
                                        .coerceIn(visibleWidth / 2f, 1f - visibleWidth / 2f)
                                    centerY = (centerY - pan.y / size.height * visibleHeight)
                                        .coerceIn(visibleHeight / 2f, 1f - visibleHeight / 2f)
                                }
                            }
                    ) {
                        val (visibleWidth, visibleHeight) = visibleFractions(source)
                        val clampedX = centerX.coerceIn(visibleWidth / 2f, 1f - visibleWidth / 2f)
                        val clampedY = centerY.coerceIn(visibleHeight / 2f, 1f - visibleHeight / 2f)
                        val srcWidth = (source.width * visibleWidth).roundToInt().coerceAtLeast(1)
                        val srcHeight = (source.height * visibleHeight).roundToInt().coerceAtLeast(1)
                        val srcLeft = (clampedX * source.width - srcWidth / 2f).roundToInt()
                            .coerceIn(0, (source.width - srcWidth).coerceAtLeast(0))
                        val srcTop = (clampedY * source.height - srcHeight / 2f).roundToInt()
                            .coerceIn(0, (source.height - srcHeight).coerceAtLeast(0))
                        drawImage(
                            image = source.asImageBitmap(),
                            srcOffset = IntOffset(srcLeft, srcTop),
                            srcSize = IntSize(srcWidth, srcHeight),
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                        )
                    }
                    if (item.video) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.55f))
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Video plays in the widget",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else if (loadFailed) {
                    Text(
                        text = "Cannot load this media",
                        color = AppTheme.secondary,
                        fontSize = 15.sp
                    )
                } else {
                    CircularProgressIndicator(color = AppTheme.secondary)
                }
                if (textPlacement == WidgetTextPlacement.INSIDE) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.4f))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = displayText,
                            color = Color.White,
                            fontSize = textSize.sp.sp,
                            fontWeight = if (textBold) {
                                FontWeight.Bold
                            } else {
                                FontWeight.Normal
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 240.dp)
                        )
                    }
                }
            }
            }
            if (textPlacement == WidgetTextPlacement.BELOW) {
                Text(
                    text = displayText,
                    color = AppTheme.text,
                    fontSize = textSize.sp.sp,
                    fontWeight = if (textBold) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
                        .widthIn(max = 320.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppTheme.card)
                    .clickable {
                        centerX = 0.5f
                        centerY = 0.5f
                        cropScale = 1f
                    }
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Reset",
                    color = AppTheme.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppTheme.card)
                    .clickable {
                        onDone(item.copy(centerX = 0.5f, centerY = 0.5f, cropScale = 1f))
                    }
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Skip",
                    color = AppTheme.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF409CFF))
                    .clickable {
                        onDone(
                            item.copy(
                                centerX = centerX,
                                centerY = centerY,
                                cropScale = cropScale
                            )
                        )
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(
                    text = if (index >= total - 1) "Done" else "Next",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
    }
    }
    } else {
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
        Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .glassSource(backdrop)
                .background(AppTheme.bg)
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.onSizeChanged {
                    headerHeight = with(density) { it.height.toDp() }
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AppTheme.card)
                        .clickable {
                            openMenu = WidgetCropMenu.NONE
                            settingsOpen = false
                        },
                    contentAlignment = Alignment.Center
                ) {
                    CloseIcon(AppTheme.text, Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        color = AppTheme.text,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Text, size, position and playback for this widget",
                        color = AppTheme.secondary,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.width(52.dp))
            }
            Spacer(modifier = Modifier.height(18.dp))
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(
                            widthDp.toFloat() / heightDp.toFloat().coerceAtLeast(1f)
                        )
                        .liquidGlass(RoundedCornerShape(26.dp), showShadow = false)
                        .onSizeChanged {
                            previewHeight = with(density) { it.height.toDp() }
                        }
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val previewWidth = maxWidth
                        val unit = previewWidth / widthDp.coerceAtLeast(1)
                        val (contentWidthDp, contentHeightDp) = widgetContentSizeDp(
                            widthDp,
                            heightDp,
                            widthScalePercent,
                            heightScalePercent
                        )
                        val basePaddingXDp =
                            ((widthDp - contentWidthDp) / 2f).coerceAtLeast(0f)
                        val basePaddingYDp =
                            ((heightDp - contentHeightDp) / 2f).coerceAtLeast(0f)
                        val previewOffsetXDp = horizontalOffsetDp.toFloat()
                            .coerceIn(-basePaddingXDp, basePaddingXDp)
                        val previewOffsetYDp = verticalOffsetDp.toFloat()
                            .coerceIn(-basePaddingYDp, basePaddingYDp)
                        Column(
                            modifier = Modifier
                                .size(
                                    width = unit * contentWidthDp,
                                    height = unit * contentHeightDp
                                )
                                .align(Alignment.Center)
                                .offset(
                                    x = unit * previewOffsetXDp,
                                    y = unit * previewOffsetYDp
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(
                                        RoundedCornerShape(
                                            24.dp *
                                                minOf(
                                                    widthScalePercent,
                                                    heightScalePercent
                                                ) / 100f *
                                                (previewWidth.value /
                                                    widthDp.coerceAtLeast(1))
                                        )
                                    )
                                    .background(AppTheme.bg),
                                contentAlignment = Alignment.Center
                            ) {
                                val source = bitmap
                                if (source != null) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val (visibleWidth, visibleHeight) =
                                            visibleFractions(source)
                                        val clampedX = centerX.coerceIn(
                                            visibleWidth / 2f,
                                            1f - visibleWidth / 2f
                                        )
                                        val clampedY = centerY.coerceIn(
                                            visibleHeight / 2f,
                                            1f - visibleHeight / 2f
                                        )
                                        val srcWidth = (source.width * visibleWidth)
                                            .roundToInt().coerceAtLeast(1)
                                        val srcHeight = (source.height * visibleHeight)
                                            .roundToInt().coerceAtLeast(1)
                                        val srcLeft = (
                                            clampedX * source.width - srcWidth / 2f
                                            ).roundToInt()
                                            .coerceIn(
                                                0,
                                                (source.width - srcWidth).coerceAtLeast(0)
                                            )
                                        val srcTop = (
                                            clampedY * source.height - srcHeight / 2f
                                            ).roundToInt()
                                            .coerceIn(
                                                0,
                                                (source.height - srcHeight).coerceAtLeast(0)
                                            )
                                        drawImage(
                                            image = source.asImageBitmap(),
                                            srcOffset = IntOffset(srcLeft, srcTop),
                                            srcSize = IntSize(srcWidth, srcHeight),
                                            dstOffset = IntOffset.Zero,
                                            dstSize = IntSize(
                                                size.width.roundToInt(),
                                                size.height.roundToInt()
                                            )
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Mola",
                                        color = AppTheme.secondary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (textPlacement == WidgetTextPlacement.INSIDE) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(
                                                start = 12.dp,
                                                end = 12.dp,
                                                bottom = 10.dp
                                            )
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.Black.copy(alpha = 0.4f))
                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = displayText,
                                            color = Color.White,
                                            fontSize = textSize.sp.sp,
                                            fontWeight = if (textBold) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 240.dp)
                                        )
                                    }
                                }
                            }
                            if (textPlacement == WidgetTextPlacement.BELOW) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(unit * 24f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = displayText,
                                        color = AppTheme.text,
                                        fontSize = textSize.sp.sp,
                                        fontWeight = if (textBold) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 320.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                WidgetGlassDropdown(
                    label = "Text Position",
                    value = when (textPlacement) {
                        WidgetTextPlacement.INSIDE -> "Inside Widget"
                        WidgetTextPlacement.BELOW -> "Below Widget"
                        WidgetTextPlacement.NONE -> "No Text"
                    },
                    expanded = openMenu == WidgetCropMenu.POSITION,
                    onClick = {
                        openMenu = if (openMenu == WidgetCropMenu.POSITION) {
                            WidgetCropMenu.NONE
                        } else {
                            WidgetCropMenu.POSITION
                        }
                    }
                )
                if (textPlacement != WidgetTextPlacement.NONE) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .liquidGlass(RoundedCornerShape(50), showShadow = false)
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Widget Text",
                            color = AppTheme.secondary,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (customText.isEmpty()) {
                                Text(
                                    text = WIDGET_DEFAULT_TEXT,
                                    color = AppTheme.secondary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                            BasicTextField(
                                value = customText,
                                onValueChange = {
                                    onCustomTextChange(it.take(WIDGET_MAX_TEXT_LENGTH))
                                },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = AppTheme.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                cursorBrush = SolidColor(AppTheme.text),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (customText.isEmpty()) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Default",
                                color = AppTheme.secondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WidgetGlassDropdown(
                            label = "Text Size",
                            value = when (textSize) {
                                WidgetTextSize.SMALL -> "Small"
                                WidgetTextSize.MEDIUM -> "Medium"
                                WidgetTextSize.LARGE -> "Large"
                            },
                            expanded = openMenu == WidgetCropMenu.SIZE,
                            onClick = {
                                openMenu = if (openMenu == WidgetCropMenu.SIZE) {
                                    WidgetCropMenu.NONE
                                } else {
                                    WidgetCropMenu.SIZE
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            modifier = Modifier
                                .height(52.dp)
                                .liquidGlass(RoundedCornerShape(50), showShadow = false)
                                .padding(start = 16.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Bold",
                                color = AppTheme.secondary,
                                fontSize = 14.sp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            LiquidSwitch(
                                checked = textBold,
                                onCheckedChange = onTextBoldChange
                            )
                        }
                    }
                }
                if (showPlayback) {
                    Spacer(modifier = Modifier.height(10.dp))
                    WidgetGlassDropdown(
                        label = "Video Playback",
                        value = if (playOnce) "Play Once" else "Loop",
                        expanded = openMenu == WidgetCropMenu.PLAYBACK,
                        onClick = {
                            openMenu = if (openMenu == WidgetCropMenu.PLAYBACK) {
                                WidgetCropMenu.NONE
                            } else {
                                WidgetCropMenu.PLAYBACK
                            }
                        }
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(26.dp), showShadow = false)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    WidgetGlassSlider(
                        label = "Widget Width",
                        valueText = "$widthScalePercent%",
                        value = widthScalePercent,
                        valueRange = WIDGET_MIN_SCALE_PERCENT..WIDGET_MAX_SCALE_PERCENT,
                        onValueChange = onWidthScalePercentChange
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    WidgetGlassSlider(
                        label = "Widget Height",
                        valueText = "$heightScalePercent%",
                        value = heightScalePercent,
                        valueRange = WIDGET_MIN_SCALE_PERCENT..WIDGET_MAX_SCALE_PERCENT,
                        onValueChange = onHeightScalePercentChange
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    WidgetGlassSlider(
                        label = "Horizontal Position",
                        valueText = when {
                            horizontalOffsetDp > 0 -> "+$horizontalOffsetDp dp"
                            else -> "$horizontalOffsetDp dp"
                        },
                        value = horizontalOffsetDp,
                        valueRange = WIDGET_MIN_OFFSET_DP..WIDGET_MAX_OFFSET_DP,
                        onValueChange = onHorizontalOffsetDpChange,
                        centerMark = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    WidgetGlassSlider(
                        label = "Vertical Position",
                        valueText = when {
                            verticalOffsetDp > 0 -> "+$verticalOffsetDp dp"
                            else -> "$verticalOffsetDp dp"
                        },
                        value = verticalOffsetDp,
                        valueRange = WIDGET_MIN_OFFSET_DP..WIDGET_MAX_OFFSET_DP,
                        onValueChange = onVerticalOffsetDpChange,
                        centerMark = true
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
        if (openMenu != WidgetCropMenu.NONE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = headerHeight + 32.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { openMenu = WidgetCropMenu.NONE }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            val menuOffset = previewHeight + 10.dp + when (openMenu) {
                WidgetCropMenu.POSITION -> headerHeight + 80.dp
                WidgetCropMenu.SIZE -> headerHeight + 204.dp
                WidgetCropMenu.PLAYBACK -> if (
                    textPlacement == WidgetTextPlacement.NONE
                ) {
                    headerHeight + 142.dp
                } else {
                    headerHeight + 266.dp
                }
                WidgetCropMenu.NONE -> headerHeight + 80.dp
            }
            AnimatedVisibility(
                visible = openMenu != WidgetCropMenu.NONE,
                enter = scaleIn(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                    initialScale = 0.88f,
                    transformOrigin = TransformOrigin(0.5f, 0f)
                ) + fadeIn(tween(220)),
                exit = scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.92f,
                    transformOrigin = TransformOrigin(0.5f, 0f)
                ) + fadeOut(tween(160)),
                modifier = Modifier.offset(y = menuOffset)
            ) {
                when (openMenu) {
                    WidgetCropMenu.POSITION -> WidgetGlassMenu(
                        options = listOf(
                            Triple(
                                "Inside Widget",
                                "At the bottom, over the picture",
                                textPlacement == WidgetTextPlacement.INSIDE
                            ),
                            Triple(
                                "Below Widget",
                                "Under the picture, outside it",
                                textPlacement == WidgetTextPlacement.BELOW
                            ),
                            Triple(
                                "No Text",
                                "Hide the text",
                                textPlacement == WidgetTextPlacement.NONE
                            )
                        ),
                        onSelect = { optionIndex ->
                            onTextPlacementChange(
                                listOf(
                                    WidgetTextPlacement.INSIDE,
                                    WidgetTextPlacement.BELOW,
                                    WidgetTextPlacement.NONE
                                )[optionIndex]
                            )
                            openMenu = WidgetCropMenu.NONE
                        }
                    )
                    WidgetCropMenu.SIZE -> WidgetGlassMenu(
                        options = listOf(
                            Triple(
                                "Small",
                                "Smaller text",
                                textSize == WidgetTextSize.SMALL
                            ),
                            Triple(
                                "Medium",
                                "Default size",
                                textSize == WidgetTextSize.MEDIUM
                            ),
                            Triple(
                                "Large",
                                "Bigger text",
                                textSize == WidgetTextSize.LARGE
                            )
                        ),
                        onSelect = { optionIndex ->
                            onTextSizeChange(
                                listOf(
                                    WidgetTextSize.SMALL,
                                    WidgetTextSize.MEDIUM,
                                    WidgetTextSize.LARGE
                                )[optionIndex]
                            )
                            openMenu = WidgetCropMenu.NONE
                        }
                    )
                    WidgetCropMenu.PLAYBACK -> WidgetGlassMenu(
                        options = listOf(
                            Triple("Loop", "Repeat the video", !playOnce),
                            Triple("Play Once", "Play once, then stop", playOnce)
                        ),
                        onSelect = { optionIndex ->
                            onPlayOnceChange(optionIndex == 1)
                            openMenu = WidgetCropMenu.NONE
                        }
                    )
                    WidgetCropMenu.NONE -> Spacer(modifier = Modifier.height(1.dp))
                }
            }
        }
        }
    }
    }
    }
}

private enum class WidgetCropMenu {
    NONE,
    POSITION,
    SIZE,
    PLAYBACK
}

@Composable
private fun WidgetGlassDropdown(
    label: String,
    value: String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .liquidGlass(RoundedCornerShape(50), showShadow = false)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClick() }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = AppTheme.secondary,
            fontSize = 14.sp,
            maxLines = 1
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = value,
            color = AppTheme.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(8.dp))
        ChevronIcon(
            AppTheme.text,
            Modifier.size(18.dp),
            down = !expanded,
            up = expanded
        )
    }
}

@Composable
private fun WidgetGlassMenu(
    options: List<Triple<String, String, Boolean>>,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(24.dp), useLens = false)
            .border(
                0.5.dp,
                AppTheme.overlay.copy(alpha = 0.22f),
                RoundedCornerShape(24.dp)
            )
            .padding(10.dp)
    ) {
        options.forEachIndexed { optionIndex, (label, description, selected) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(optionIndex) }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        color = AppTheme.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = description,
                        color = AppTheme.secondary,
                        fontSize = 13.sp
                    )
                }
                if (selected) {
                    CheckIcon(AppTheme.text, Modifier.size(18.dp))
                } else {
                    Spacer(modifier = Modifier.size(18.dp))
                }
            }
            if (optionIndex < options.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp)
                        .height(0.5.dp)
                        .background(AppTheme.overlay.copy(alpha = 0.12f))
                )
            }
        }
    }
}

@Composable
private fun WidgetGlassSlider(
    label: String,
    valueText: String,
    value: Int,
    valueRange: IntRange,
    onValueChange: (Int) -> Unit,
    centerMark: Boolean = false
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = AppTheme.secondary,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = valueText,
                color = AppTheme.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(valueRange) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown()
                            down.consume()
                            fun update(positionX: Float) {
                                val thumbPx = 34.dp.toPx()
                                val usablePx = (size.width - thumbPx).coerceAtLeast(1f)
                                val fraction = ((positionX - thumbPx / 2f) / usablePx)
                                    .coerceIn(0f, 1f)
                                val span = valueRange.last - valueRange.first
                                currentOnValueChange(
                                    (valueRange.first + fraction * span)
                                        .roundToInt()
                                        .coerceIn(valueRange.first, valueRange.last)
                                )
                            }
                            update(down.position.x)
                            var up = false
                            while (!up) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) {
                                    up = true
                                } else {
                                    change.consume()
                                    update(change.position.x)
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val span = (valueRange.last - valueRange.first).coerceAtLeast(1)
            val targetFraction = ((value - valueRange.first).toFloat() / span).coerceIn(0f, 1f)
            val fraction by animateFloatAsState(
                targetFraction,
                animationSpec = tween(70, easing = FastOutSlowInEasing),
                label = "widgetSliderFraction"
            )
            val thumbWidth = 34.dp
            val usableWidth = (maxWidth - thumbWidth).coerceAtLeast(1.dp)
            val thumbCenter = thumbWidth / 2 + usableWidth * fraction
            val activeStart = if (centerMark) {
                minOf(thumbCenter, maxWidth / 2)
            } else {
                thumbWidth / 2
            }
            val activeEnd = if (centerMark) {
                maxOf(thumbCenter, maxWidth / 2)
            } else {
                thumbCenter
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = thumbWidth / 2)
                    .width(usableWidth)
                    .height(10.dp)
                    .liquidGlass(RoundedCornerShape(50), showShadow = false)
                    .border(
                        0.5.dp,
                        AppTheme.overlay.copy(alpha = 0.18f),
                        RoundedCornerShape(50)
                    )
            )
            if (activeEnd > activeStart) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = activeStart)
                        .width(activeEnd - activeStart)
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF409CFF).copy(alpha = 0.55f))
                )
            }
            if (centerMark) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = maxWidth / 2 - 0.5.dp)
                        .width(1.dp)
                        .height(16.dp)
                        .background(AppTheme.secondary.copy(alpha = 0.55f))
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = thumbCenter - thumbWidth / 2)
                    .size(width = thumbWidth, height = 26.dp)
                    .liquidGlass(RoundedCornerShape(50), showShadow = false, pressEffect = true)
                    .border(
                        0.5.dp,
                        Color.White.copy(alpha = 0.45f),
                        RoundedCornerShape(50)
                    )
            )
        }
    }
}
