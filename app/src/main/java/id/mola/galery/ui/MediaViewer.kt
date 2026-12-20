package id.mola.galery.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.request.crossfade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import id.mola.galery.data.deleteMediaDirectly
import id.mola.galery.data.canManageMedia
import id.mola.galery.data.moveToMolaTrash
import id.mola.galery.data.restoreFromMolaTrash
import id.mola.galery.data.specificMediaStoreUris
import id.mola.galery.data.displayMolaName
import id.mola.galery.data.loadCachedInsights
import id.mola.galery.data.loadCachedLocation
import id.mola.galery.data.MediaInsightsState
import id.mola.galery.data.personNameForUri
import id.mola.galery.data.readMediaLocation
import id.mola.galery.data.setPersonName
import id.mola.galery.data.ThumbMemoryCache
import id.mola.galery.data.ViewerImageCache
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.data.MolaVault
import android.provider.Settings
import id.mola.galery.model.MediaItem
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.rememberGlassBackdrop
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.util.formatDate
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MediaViewer(
    items: List<MediaItem>,
    initialIndex: Int,
    favorites: Set<Uri>,
    fullHdr: Boolean,
    zoomToFill: Boolean,
    autoplayMotion: Boolean,
    loopVideo: Boolean,
    onFavoritesChange: (Set<Uri>) -> Unit,
    hiddenUris: Set<Uri>,
    onToggleHidden: (MediaItem) -> Unit,
    inTrash: Boolean = false,
    onBack: () -> Unit
) {
    ForceDarkEffect()
    val context = LocalContext.current
    val viewerItems = remember { items }
    if (viewerItems.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, viewerItems.lastIndex)
    ) { viewerItems.size }
    val currentPage = pagerState.currentPage.coerceIn(0, viewerItems.lastIndex)
    val currentItem = viewerItems[currentPage]
    var pagerLocked by remember(currentItem.uri) { mutableStateOf(false) }
    var currentHasGainmap by remember(currentItem.uri) { mutableStateOf(false) }
    var currentWideGamut by remember(currentItem.uri) { mutableStateOf(false) }
    var currentVideoHdr by remember(currentItem.uri) { mutableStateOf(false) }
    DisposableEffect(fullHdr, currentItem.uri, currentHasGainmap, currentWideGamut, currentVideoHdr) {
        var activityContext: android.content.Context? = context
        while (activityContext is android.content.ContextWrapper &&
            activityContext !is android.app.Activity
        ) {
            activityContext = activityContext.baseContext
        }
        val window = (activityContext as? android.app.Activity)?.window
        val hdrActive = fullHdr && ((!currentItem.video && currentHasGainmap &&
            Build.VERSION.SDK_INT >= 34) || (currentItem.video && currentVideoHdr))
        val brightnessActive = fullHdr && ((!currentItem.video && (currentHasGainmap || currentWideGamut)) || (currentItem.video && currentVideoHdr))
        if (window != null) {
            window.colorMode = when {
                hdrActive -> android.content.pm.ActivityInfo.COLOR_MODE_HDR
                !currentItem.video && currentWideGamut ->
                    android.content.pm.ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
                else -> android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
            }
            val attributes = window.attributes
            attributes.screenBrightness = if (brightnessActive) 1f
                else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attributes
        }
        onDispose {
            if (window != null) {
                window.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
                val restoredAttributes = window.attributes
                restoredAttributes.screenBrightness =
                    android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = restoredAttributes
            }
        }
    }
    var backdropGeneration by remember { mutableIntStateOf(0) }
    val glassBackdrop = rememberGlassBackdrop(backdropGeneration)
    var infoOpen by remember { mutableStateOf(false) }
    var ellipsisMenuOpen by remember { mutableStateOf(false) }
    var slideshowPlaying by remember { mutableStateOf(false) }
    var addToSubmenuOpen by remember { mutableStateOf(false) }
    var wallpaperSubmenuOpen by remember { mutableStateOf(false) }
    var adjustOpen by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var editorItem by remember { mutableStateOf<MediaItem?>(null) }
    var pendingConfirm by remember { mutableStateOf<GlassConfirm?>(null) }
    var codePrompt by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingVaultIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var extractingText by remember { mutableStateOf(false) }
    var extractedText by remember { mutableStateOf<String?>(null) }
    var extractedCopied by remember { mutableStateOf(false) }
    var personNameOpen by remember { mutableStateOf(false) }
    var personNameItem by remember { mutableStateOf<MediaItem?>(null) }
    var personNameDraft by remember { mutableStateOf("") }
    var personNameError by remember { mutableStateOf<String?>(null) }
    var personNameSaving by remember { mutableStateOf(false) }
    var personNameNotice by remember { mutableStateOf<String?>(null) }
    fun maybeOfferManageMedia(systemAction: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 31 && !canManageMedia(context)) {
            pendingConfirm = GlassConfirm(
                title = "Delete Without Asking Each Time?",
                message = "Allow Mola to manage media so deleting photos and videos no longer shows a system dialog for every file. You can change this anytime in Settings.",
                confirmLabel = "Open Settings",
                destructive = false,
                cancelLabel = "Continue",
                onCancel = systemAction
            ) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:" + context.packageName))
                    )
                }.onFailure { systemAction() }
            }
        } else {
            systemAction()
        }
    }
    var editState by remember(currentItem.uri) { mutableStateOf(EditState()) }
    var videoView by remember { mutableStateOf<VideoController?>(null) }
    var chromeVisible by remember { mutableStateOf(false) }
    var videoChromeHidden by remember(currentItem.uri) { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var videoPositionMs by remember { mutableIntStateOf(0) }
    var videoDurationMs by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var videoMuted by remember { mutableStateOf(context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE).getBoolean("video_muted", false)) }
    val initialCalendar = remember(currentItem.uri) { Calendar.getInstance().apply { timeInMillis = currentItem.timestampSeconds * 1000 } }
    var dayText by remember(currentItem.uri) { mutableStateOf(initialCalendar.get(Calendar.DAY_OF_MONTH).toString()) }
    var monthText by remember(currentItem.uri) { mutableStateOf((initialCalendar.get(Calendar.MONTH) + 1).toString()) }
    var yearText by remember(currentItem.uri) { mutableStateOf(initialCalendar.get(Calendar.YEAR).toString()) }
    var hourText by remember(currentItem.uri) { mutableStateOf(initialCalendar.get(Calendar.HOUR_OF_DAY).toString()) }
    var minuteText by remember(currentItem.uri) { mutableStateOf(initialCalendar.get(Calendar.MINUTE).toString()) }
    val scope = rememberCoroutineScope()
    val infoProgress by animateFloatAsState(
        targetValue = if (infoOpen) 1f else 0f,
        animationSpec = tween(300),
        label = "infoProgress"
    )
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val infoScale = minOf(
        (configuration.screenWidthDp - 112f) / configuration.screenWidthDp,
        (configuration.screenHeightDp - 526f) / (configuration.screenHeightDp - 196f)
    ).coerceIn(0.3f, 1f)
    BackHandler(enabled = pendingConfirm != null || personNameOpen || extractedText != null || extractingText || ellipsisMenuOpen || adjustOpen || infoOpen || slideshowPlaying || editorOpen) {
        when {
            pendingConfirm != null -> pendingConfirm = null
            personNameOpen -> if (!personNameSaving) personNameOpen = false
            extractedText != null || extractingText -> { extractedText = null; extractingText = false }
            editorOpen -> { editorOpen = false; backdropGeneration++ }
            ellipsisMenuOpen -> ellipsisMenuOpen = false
            adjustOpen -> adjustOpen = false
            infoOpen -> infoOpen = false
            slideshowPlaying -> slideshowPlaying = false
        }
    }
    LaunchedEffect(videoView, currentItem.uri) {
        while (true) {
            videoView?.let {
                isPlaying = it.isPlaying
                if (!scrubbing) videoPositionMs = it.currentPosition
                videoDurationMs = it.duration.coerceAtLeast(0)
            }
            delay(250)
        }
    }
    LaunchedEffect(slideshowPlaying) {
        while (slideshowPlaying && viewerItems.size > 1) {
            delay(2500)
            val next = (currentPage + 1) % viewerItems.size
            pagerState.animateScrollToPage(next)
        }
    }
    LaunchedEffect(personNameNotice) {
        if (personNameNotice != null) {
            delay(3500)
            personNameNotice = null
        }
    }
    var details by remember(currentItem.uri) {
        mutableStateOf(
            Triple(
                currentItem.sizeBytes,
                currentItem.widthPx to currentItem.heightPx,
                ""
            )
        )
    }
    LaunchedEffect(currentItem.uri) {
        delay(700)
        val loaded = withContext(Dispatchers.IO) {
            var ukuran = currentItem.sizeBytes
            var widthPx = currentItem.widthPx
            var heightPx = currentItem.heightPx
            var jinis = ""
            runCatching {
                context.contentResolver.query(
                    currentItem.uri,
                    arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.MIME_TYPE),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        ukuran = cursor.getLong(0)
                        widthPx = cursor.getInt(1)
                        heightPx = cursor.getInt(2)
                        jinis = cursor.getString(3).orEmpty()
                    }
                }
            }
            Triple(ukuran, widthPx to heightPx, jinis)
        }
        details = loaded
    }
    var infoLocation by remember(currentItem.uri) {
        mutableStateOf<Pair<Double, Double>?>(null)
    }
    var infoPlaceName by remember(currentItem.uri) { mutableStateOf<String?>(null) }
    var showLocationInPill by remember(currentItem.uri) { mutableStateOf(false) }
    LaunchedEffect(currentItem.uri, infoPlaceName, showLocationInPill) {
        if (infoPlaceName.isNullOrBlank()) {
            showLocationInPill = false
        } else if (!showLocationInPill) {
            delay(3000)
            showLocationInPill = true
        }
    }
    LaunchedEffect(currentItem.uri) {
        delay(700)
        val point = infoLocation ?: withContext(Dispatchers.IO) {
            loadCachedLocation(context, currentItem.uri.toString())
                ?: readMediaLocation(context, currentItem)
        }
        infoLocation = point
        if (point != null && infoPlaceName == null) {
            infoPlaceName = withContext(Dispatchers.IO) {
                runCatching {
                    @Suppress("DEPRECATION")
                    Geocoder(context, Locale.getDefault())
                        .getFromLocation(point.first, point.second, 1)
                        ?.firstOrNull()
                        ?.let { address ->
                            listOfNotNull(
                                address.locality ?: address.subAdminArea,
                                address.adminArea,
                                address.countryName
                            ).distinct().joinToString(", ").ifBlank { null }
                        }
                }.getOrNull() ?: String.format(Locale.US, "%.4f, %.4f", point.first, point.second)
            }
        }
    }
    val stripState = rememberLazyListState(
        initialFirstVisibleItemIndex = (initialIndex - 3).coerceIn(0, viewerItems.lastIndex)
    )
    var stripFirstRun by remember { mutableStateOf(true) }
    LaunchedEffect(pagerState.settledPage) {
        if (stripFirstRun) {
            stripFirstRun = false
        } else {
            stripState.animateScrollToItem(
                (pagerState.settledPage - 3).coerceAtLeast(0)
            )
        }
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val pendingIds = pendingVaultIds
        pendingVaultIds = emptyList()
        if (pendingIds.isNotEmpty()) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    if (result.resultCode == Activity.RESULT_OK) {
                        MolaVault.activatePending(context, pendingIds)
                    } else {
                        MolaVault.rollbackPending(context, pendingIds)
                    }
                }
                if (result.resultCode == Activity.RESULT_OK) onBack()
            }
        } else if (result.resultCode == Activity.RESULT_OK) {
            onBack()
        }
    }
    fun launchSystemDelete(remaining: List<Uri>, permanent: Boolean) {
        val specific = specificMediaStoreUris(remaining)
        if (specific.isEmpty() || Build.VERSION.SDK_INT < 30) return
        pendingVaultIds = MolaVault.pendingIdsForUris(context, specific)
        val request = runCatching {
            if (permanent || pendingVaultIds.isNotEmpty()) {
                MediaStore.createDeleteRequest(context.contentResolver, specific)
            } else {
                MediaStore.createTrashRequest(context.contentResolver, specific, true)
            }
        }.getOrNull() ?: return
        maybeOfferManageMedia {
            deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }
    }
    fun deleteWithCode(item: MediaItem, permanent: Boolean) {
        val needsCode = (!permanent && MolaCode.encryptionEnabled(context)) ||
            (permanent && item.vaultId != null)
        if (needsCode && !MolaCodeSession.unlocked) {
            codePrompt = { deleteWithCode(item, permanent) }
            return
        }
        scope.launch {
            val remaining = withContext(Dispatchers.IO) {
                if (permanent) deleteMediaDirectly(context, listOf(item))
                else moveToMolaTrash(context, listOf(item))
            }
            if (remaining.isEmpty()) onBack()
            else launchSystemDelete(remaining, permanent)
        }
    }
    fun restoreWithCode(item: MediaItem) {
        if (item.vaultId != null && !MolaCodeSession.unlocked) {
            codePrompt = { restoreWithCode(item) }
            return
        }
        scope.launch {
            val remaining = withContext(Dispatchers.IO) {
                restoreFromMolaTrash(context, listOf(item))
            }
            if (remaining.isEmpty()) {
                onBack()
            } else if (Build.VERSION.SDK_INT >= 30) {
                val specific = specificMediaStoreUris(remaining)
                val request = if (specific.isEmpty()) null else runCatching {
                    MediaStore.createTrashRequest(context.contentResolver, specific, false)
                }.getOrNull()
                if (request != null) {
                    maybeOfferManageMedia {
                        deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .glassSource(glassBackdrop)
        ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !pagerLocked,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = if (zoomToFill && !infoOpen) 0.dp else 86.dp, bottom = if (zoomToFill && !infoOpen) 0.dp else 110.dp)
                .graphicsLayer {
                    val scale = 1f + (infoScale - 1f) * infoProgress
                    scaleX = scale
                    scaleY = scale
                    translationY = -165.dp.toPx() * infoProgress
                }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (currentItem.video) videoChromeHidden = !videoChromeHidden else if (zoomToFill) chromeVisible = !chromeVisible
                }
        ) { page ->
            val item = viewerItems[page.coerceIn(0, viewerItems.lastIndex)]
            key(item.uri) {
                when {
                    item.video && pagerState.settledPage == page -> VideoPlayer(item, autoplayMotion, loopVideo, videoMuted, pagerState.isScrollInProgress && kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.02f, { videoView = it }, { if (videoView == it) videoView = null }) { hdr -> if (item.uri == currentItem.uri) currentVideoHdr = hdr }
                    item.video -> ThumbImage(
                        item = item,
                        sizePx = 720,
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> ZoomableImage(
                        item, zoomToFill,
                        if (pagerState.currentPage == page) editState else EditState(),
                        isCurrent = pagerState.currentPage == page,
                        shouldDecode = kotlin.math.abs(pagerState.currentPage - page) <= 1,
                        onHdrState = { gainmap, wideGamut ->
                            if (pagerState.currentPage == page) {
                                currentHasGainmap = gainmap
                                currentWideGamut = wideGamut
                            }
                        },
                        onPagerLockChange = { locked ->
                            if (pagerState.currentPage == page) pagerLocked = locked
                        }
                    )
                }
            }
        }
        }

        CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop) {
          if (infoOpen || ellipsisMenuOpen || (currentItem.video && !videoChromeHidden) || (!currentItem.video && (!zoomToFill || chromeVisible))) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .liquidGlass(CircleShape, tintAlpha = 0.28f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        BackIcon(Color.White, Modifier.size(24.dp))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Column(
                        modifier = Modifier
                            .width(158.dp)
                            .height(49.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.28f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = dateTitle(currentItem.timestampSeconds),
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Crossfade(
                            targetState = showLocationInPill && !infoPlaceName.isNullOrBlank(),
                            animationSpec = tween(400),
                            label = "datePillLocationTime",
                            modifier = Modifier.fillMaxWidth()
                        ) { locationPhase ->
                            if (locationPhase) {
                                LocationMarqueeText(
                                    text = infoPlaceName.orEmpty(),
                                    onFinished = { showLocationInPill = false }
                                )
                            } else {
                                Text(
                                    text = SimpleDateFormat("HH.mm", Locale.US)
                                        .format(Date(currentItem.timestampSeconds * 1000)),
                                    color = Color(0xFFC7C7CC),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .liquidGlass(CircleShape, tintAlpha = 0.28f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                chromeVisible = true
                                ellipsisMenuOpen = !ellipsisMenuOpen
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        EllipsisIcon(Color.White, Modifier.size(21.dp))
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                AnimatedVisibility(
                    visible = infoOpen,
                    modifier = Modifier.weight(1f).padding(top = 48.dp),
                    enter = slideInVertically(animationSpec = tween(300)) { it } + fadeIn(tween(300)),
                    exit = slideOutVertically(animationSpec = tween(260)) { it } + fadeOut(tween(260))
                ) {
                  Column(
                      modifier = Modifier
                          .fillMaxSize()
                          .pointerInput(pagerState.currentPage) {
                              var totalDrag = 0f
                              detectHorizontalDragGestures(
                                  onDragEnd = {
                                      val target = when {
                                          totalDrag < -80f -> pagerState.currentPage + 1
                                          totalDrag > 80f -> pagerState.currentPage - 1
                                          else -> pagerState.currentPage
                                      }.coerceIn(0, items.lastIndex)
                                      if (target != pagerState.currentPage) {
                                          slideshowPlaying = false
                                          scope.launch { pagerState.animateScrollToPage(target) }
                                      }
                                      totalDrag = 0f
                                  },
                                  onDragCancel = { totalDrag = 0f }
                              ) { _, jumlah -> totalDrag += jumlah }
                          }
                          .verticalScroll(rememberScrollState())
                          .padding(bottom = 12.dp)
                  ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .liquidGlass(RoundedCornerShape(28.dp), useLens = false, tintAlpha = 0.55f, blurDp = 18f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                            .background(Color.Black.copy(alpha = 0.18f), RoundedCornerShape(28.dp))

                            .padding(20.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                text = SimpleDateFormat("EEEE, d MMMM yyyy 'at' HH.mm", Locale.US)
                                    .format(Date(currentItem.timestampSeconds * 1000)),
                                color = Color.White,
                                fontSize = 15.sp,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (adjustOpen) "Done" else "Adjust",
                                color = Color(0xFF409CFF),
                                fontSize = 15.sp,
                                modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    if (adjustOpen) {
                                adjustOpen = false
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            val calendar = Calendar.getInstance().apply {
                                                set(
                                                    yearText.toIntOrNull() ?: initialCalendar.get(Calendar.YEAR),
                                                    ((monthText.toIntOrNull() ?: 1) - 1).coerceIn(0, 11),
                                                    (dayText.toIntOrNull() ?: 1).coerceIn(1, 31),
                                                    (hourText.toIntOrNull() ?: 0).coerceIn(0, 23),
                                                    (minuteText.toIntOrNull() ?: 0).coerceIn(0, 59),
                                                    0
                                                )
                                            }
                                            val newUri = calendar.timeInMillis
                                                val values = ContentValues().apply {
                                                    put(MediaStore.MediaColumns.DATE_TAKEN, newUri)
                                                    put(MediaStore.MediaColumns.DATE_MODIFIED, newUri / 1000)
                                                }
                                            context.contentResolver.update(currentItem.uri, values, null, null)
                                        }
                                    }
                                }
                                    } else {
                                        adjustOpen = true
                                    }
                                }
                            )
                        }
                        Text(
                            text = displayMolaName(currentItem.name),
                            color = Color(0xFFC7C7CC),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (adjustOpen) {
                            Spacer(modifier = Modifier.height(14.dp))
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(
                            Triple("Day", dayText, 2),
                            Triple("Month", monthText, 2),
                            Triple("Year", yearText, 4),
                            Triple("Hour", hourText, 2),
                            Triple("Minute", minuteText, 2)
                        ).forEachIndexed { index, (label, nilaiTeks, maxLength) ->
                            Column(modifier = Modifier.weight(if (index == 2) 1.5f else 1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .liquidGlass(RoundedCornerShape(14.dp), useLens = false, tintAlpha = 0.45f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BasicTextField(
                                        value = nilaiTeks,
                                        onValueChange = { newUri ->
                                            val clean = newUri.filter { it.isDigit() }.take(maxLength)
                                            when (index) {
                                                0 -> dayText = clean
                                                1 -> monthText = clean
                                                2 -> yearText = clean
                                                3 -> hourText = clean
                                                else -> minuteText = clean
                                            }
                                        },
                                        textStyle = TextStyle(color = Color.White, fontSize = 17.sp, textAlign = TextAlign.Center),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(text = label, color = Color(0xFFC7C7CC), fontSize = 12.sp)
                            }
                            if (index == 2) Text(text = "•", color = Color.White, fontSize = 16.sp)
                            if (index == 3) Text(text = ":", color = Color.White, fontSize = 16.sp)
                        }
                    }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = currentItem.album.ifBlank { "Library" },
                                color = Color.White,
                                fontSize = 17.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = details.third.substringAfter('/').uppercase().ifBlank { if (currentItem.video) "VIDEO" else "PHOTO" },
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (currentItem.video) "Videos" else "Photos",
                            color = Color(0xFFC7C7CC),
                            fontSize = 15.sp
                        )
                        Text(
                            text = buildString {
                                if (details.second.first > 0) append("${details.second.first} × ${details.second.second}")
                                if (details.first > 0) {
                                    if (isNotEmpty()) append(" • ")
                                    append(String.format(Locale.US, "%.1f MB", details.first / 1048576.0))
                                }
                                if (isEmpty()) append("-")
                            },
                            color = Color(0xFFC7C7CC),
                            fontSize = 15.sp
                        )
                        infoLocation?.let { point ->
                            Spacer(modifier = Modifier.height(14.dp))
                            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MapIcon(Color(0xFF409CFF), Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = infoPlaceName ?: "Location",
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.6f, %.6f", point.first, point.second),
                                        color = Color(0xFFC7C7CC),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                        val label = Uri.encode(infoPlaceName ?: "Photo location")
                                        val geoUri = Uri.parse(
                                            "geo:" + point.first + "," + point.second +
                                                "?q=" + point.first + "," + point.second + "(" + label + ")"
                                        )
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
                                        }
                                    }
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(Color(0xFF1E2B26))
                                    val road = Color(0xFF3A4A42)
                                    val roadLight = Color(0xFF54655B)
                                    val river = Color(0xFF1D4E5F)
                                    drawLine(river, Offset(-size.width * 0.1f, size.height * 0.85f), Offset(size.width * 0.45f, size.height * 0.55f), size.height * 0.16f)
                                    drawLine(river, Offset(size.width * 0.45f, size.height * 0.55f), Offset(size.width * 1.1f, size.height * 0.7f), size.height * 0.16f)
                                    for (i in 0..4) {
                                        val y = size.height * (0.12f + i * 0.2f)
                                        drawLine(road, Offset(0f, y), Offset(size.width, y - size.height * 0.08f), 7f)
                                        val x = size.width * (0.08f + i * 0.22f)
                                        drawLine(road, Offset(x, 0f), Offset(x + size.width * 0.06f, size.height), 7f)
                                    }
                                    drawLine(roadLight, Offset(0f, size.height * 0.62f), Offset(size.width, size.height * 0.3f), 12f)
                                    drawLine(roadLight, Offset(size.width * 0.3f, 0f), Offset(size.width * 0.62f, size.height), 12f)
                                    drawCircle(Color.White.copy(alpha = 0.14f), size.height * 0.3f, center)
                                    drawCircle(Color.White.copy(alpha = 0.1f), size.height * 0.2f, center)
                                }
                                Box(modifier = Modifier.align(Alignment.Center)) {
                                    MapIcon(Color(0xFFFF453A), Modifier.size(42.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(10.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(text = "Open in Maps", color = Color.White, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                  }
                }

                if (currentItem.video && !infoOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .height(44.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.32f, blurDp = 2f, lensScale = 0.8f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                            .padding(start = 6.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    videoView?.let { isPlaying = it.toggle() }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isPlaying) PauseIcon(Color.White, Modifier.size(20.dp)) else PlayIcon(Color.White, Modifier.size(20.dp))
                        }
                        Text(
                            text = String.format(Locale.US, "%d:%02d", videoPositionMs / 60000, (videoPositionMs / 1000) % 60),
                            color = Color.White, fontSize = 13.sp
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .pointerInput(videoDurationMs) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val down = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                            val change = down.changes.firstOrNull { it.pressed } ?: continue
                                            if (videoDurationMs <= 0) continue
                                            val wasPlaying = videoView?.isPlaying == true
                                            if (wasPlaying) videoView?.pause()
                                            scrubbing = true
                                            fun seekAt(x: Float) {
                                                val fraction = (x / size.width).coerceIn(0f, 1f)
                                                val target = (fraction * videoDurationMs).toInt()
                                                videoPositionMs = target
                                                videoView?.seekTo(target)
                                            }
                                            seekAt(change.position.x)
                                            change.consume()
                                            var up = false
                                            while (!up) {
                                                val event = awaitPointerEvent()
                                                val c = event.changes.firstOrNull() ?: break
                                                if (c.pressed) {
                                                    seekAt(c.position.x)
                                                    c.consume()
                                                } else {
                                                    up = true
                                                    c.consume()
                                                }
                                            }
                                            scrubbing = false
                                            if (wasPlaying) videoView?.start()
                                        }
                                    }
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.35f))
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (videoDurationMs > 0) (videoPositionMs.toFloat() / videoDurationMs).coerceIn(0f, 1f) else 0f)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White)
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%d:%02d", videoDurationMs / 60000, (videoDurationMs / 1000) % 60),
                            color = Color(0xFFC7C7CC), fontSize = 13.sp
                        )
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    videoMuted = !videoMuted
                                    context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE)
                                        .edit().putBoolean("video_muted", videoMuted).apply()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SpeakerIcon(Color.White, videoMuted, Modifier.size(20.dp))
                        }
                    }
                }


                LazyRow(
                    state = stripState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    itemsIndexed(viewerItems, key = { _, item -> item.uri.toString() }, contentType = { _, item -> if (item.video) "video" else "photo" }) { index, item ->
                        val checked = index == pagerState.currentPage
                        ThumbImage(
                            item = item,
                            sizePx = 144,
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(34.dp)
                                .height(if (checked) 44.dp else 34.dp)
                                .alpha(if (checked) 1f else 0.5f)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFF1C1C1E))
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    slideshowPlaying = false
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(53.dp)
                            .liquidGlass(CircleShape, tintAlpha = 0.28f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = if (currentItem.video) "video/*" else "image/*"
                                    putExtra(Intent.EXTRA_STREAM, currentItem.uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share"))
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        ShareIcon(Color.White, Modifier.size(22.dp))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .height(54.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.28f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    onFavoritesChange(
                                        if (currentItem.uri in favorites) favorites - currentItem.uri
                                        else favorites + currentItem.uri
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            HeartIcon(
                                color = Color.White,
                                modifier = Modifier.size(23.dp),
                                filled = currentItem.uri in favorites
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(
                                    if (infoOpen) Color.White.copy(alpha = 0.16f)
                                    else Color.Transparent
                                )
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { infoOpen = !infoOpen },
                            contentAlignment = Alignment.Center
                        ) {
                            InfoIcon(Color.White, Modifier.size(23.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(
                                    if (editorOpen) Color.White.copy(alpha = 0.16f)
                                    else Color.Transparent
                                )
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    if (!editorOpen) editorItem = currentItem
                                    editorOpen = !editorOpen
                                    if (editorOpen) infoOpen = false
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SlidersIcon(Color.White, Modifier.size(23.dp))
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .size(53.dp)
                            .liquidGlass(CircleShape, tintAlpha = 0.28f)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, ) {
                                val targetUri = currentItem.uri
                                pendingConfirm = if (inTrash) {
                                    GlassConfirm(
                                        title = "Restore This ${if (currentItem.video) "Video" else "Photo"}?",
                                        message = "It will return to your library.",
                                        confirmLabel = "Restore",
                                        destructive = false
                                    ) {
                                        restoreWithCode(currentItem)
                                    }
                                } else {
                                    GlassConfirm(
                                        title = "Delete This ${if (currentItem.video) "Video" else "Photo"}?",
                                        message = "\"" + displayMolaName(currentItem.name) + "\" will be moved to Recently Deleted.",
                                        confirmLabel = "Delete"
                                    ) {
                                        deleteWithCode(currentItem, permanent = false)
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (inTrash) {
                            CheckIcon(Color.White, Modifier.size(22.dp))
                        } else {
                            TrashIcon(Color.White, Modifier.size(22.dp))
                        }
                    }
                }
            }
          }
            if (ellipsisMenuOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { ellipsisMenuOpen = false }
                )
            }
            AnimatedVisibility(
                visible = ellipsisMenuOpen,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(140)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 6.dp, end = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(300.dp)
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false, tintAlpha = 0.55f, blurDp = 18f)
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .padding(14.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("Copy", "Duplicate", if (inTrash) "Delete Permanently" else if (currentItem.vaultId != null || currentItem.uri in hiddenUris) "Unhide" else "Hide").forEach { menuLabel ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                        ellipsisMenuOpen = false
                                        when (menuLabel) {
                                            "Copy" -> {
                                                val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboardManager.setPrimaryClip(ClipData.newUri(context.contentResolver, displayMolaName(currentItem.name), currentItem.uri))
                                            }
                                            "Duplicate" -> scope.launch {
                                                withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        val collectionUri = if (currentItem.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                                                        val values = ContentValues().apply {
                                                            put(MediaStore.MediaColumns.DISPLAY_NAME, "Copy of " + displayMolaName(currentItem.name))
                                                            if (details.third.isNotBlank()) put(MediaStore.MediaColumns.MIME_TYPE, details.third)
                                                        }
                                                        val newUri = context.contentResolver.insert(collectionUri, values)
                                                        if (newUri != null) {
                                                            context.contentResolver.openInputStream(currentItem.uri)?.use { input ->
                                                                context.contentResolver.openOutputStream(newUri)?.use { output -> input.copyTo(output) }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            "Delete Permanently" -> {
                                                val targetUri = currentItem.uri
                                                pendingConfirm = GlassConfirm(
                                                    title = "Delete Permanently?",
                                                    message = "\"" + displayMolaName(currentItem.name) + "\" will be permanently deleted. This cannot be undone.",
                                                    confirmLabel = "Delete Permanently"
                                                ) {
                                                    deleteWithCode(currentItem, permanent = true)
                                                }
                                            }
                                            else -> {
                                                onToggleHidden(currentItem)
                                                onBack()
                                            }
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                when (menuLabel) {
                                    "Copy" -> CopyIcon(Color.White, Modifier.size(22.dp))
                                    "Duplicate" -> StackIcon(Color.White, Modifier.size(22.dp))
                                    "Delete Permanently" -> TrashIcon(Color(0xFFFF6B61), Modifier.size(22.dp))
                                    else -> EyeOffIcon(Color.White, Modifier.size(22.dp))
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = menuLabel,
                                    color = if (menuLabel == "Delete Permanently") Color(0xFFFF6B61) else Color.White,
                                    fontSize = if (menuLabel.length > 10) 11.sp else 13.sp,
                                    maxLines = 1,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                    MenuRow("Start Slideshow", false, icon = {
                        CollectionsIcon(Color.White, Modifier.size(19.dp))
                    }) {
                        ellipsisMenuOpen = false
                        slideshowPlaying = true
                    }
                    if (currentItem.video) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Set Live Wallpaper", false, panah = true, icon = {
                            PlayIcon(Color.White, Modifier.size(19.dp))
                        }) { wallpaperSubmenuOpen = !wallpaperSubmenuOpen }
                        if (wallpaperSubmenuOpen) {
                            listOf("Loop" to true, "Play Once" to false).forEach { (label, loop) ->
                                MenuRow(label, false) {
                                    wallpaperSubmenuOpen = false
                                    ellipsisMenuOpen = false
                                    val targetUri = currentItem.uri
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            id.mola.galery.data.LiveWallpaper.prepare(context, targetUri, loop)
                                        }
                                        if (ok) id.mola.galery.data.LiveWallpaper.launchPreview(context)
                                    }
                                }
                            }
                        }
                    }
                    if (!currentItem.video) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Set as Wallpaper", false, panah = true, icon = {
                            LibraryIcon(Color.White, Modifier.size(19.dp))
                        }) { wallpaperSubmenuOpen = !wallpaperSubmenuOpen }
                        if (wallpaperSubmenuOpen) {
                            listOf("Home Screen" to false, "Lock Screen" to true).forEach { (label, lock) ->
                                MenuRow(label, false) {
                                    wallpaperSubmenuOpen = false
                                    ellipsisMenuOpen = false
                                    val targetUri = currentItem.uri
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            id.mola.galery.data.StaticWallpaper.set(context, targetUri, lock)
                                        }
                                    }
                                }
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Set Live Wallpaper", false, icon = {
                            PlayIcon(Color.White, Modifier.size(19.dp))
                        }) {
                            ellipsisMenuOpen = false
                            val targetItem = currentItem
                            val albumPhotos = viewerItems.filter { !it.video && it.album == targetItem.album }
                            val uris = (listOf(targetItem) + albumPhotos.filter { it.uri != targetItem.uri })
                                .take(20).map { it.uri }
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    id.mola.galery.data.LiveWallpaper.preparePhoto(context, uris)
                                }
                                if (ok) id.mola.galery.data.LiveWallpaper.launchPreview(context)
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Extract Text", false, icon = {
                            TextIcon(Color.White, Modifier.size(19.dp))
                        }) {
                            ellipsisMenuOpen = false
                            val targetItem = currentItem
                            extractingText = true
                            extractedText = null
                            extractedCopied = false
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { id.mola.galery.data.extractText(context, targetItem) }
                                        .getOrDefault("")
                                }
                                extractingText = false
                                extractedText = result
                                if (result.isNotBlank()) {
                                    val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboardManager.setPrimaryClip(ClipData.newPlainText("Extracted Text", result))
                                    extractedCopied = true
                                }
                            }
                        }
                        if (!inTrash) {
                            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                            MenuRow("Set Person Name", false, icon = {
                                PersonIcon(Color.White, Modifier.size(19.dp))
                            }) {
                                ellipsisMenuOpen = false
                                val targetItem = currentItem
                                personNameItem = targetItem
                                personNameDraft = ""
                                personNameError = null
                                personNameSaving = false
                                personNameOpen = true
                                scope.launch {
                                    val existingName = withContext(Dispatchers.IO) {
                                        runCatching {
                                            personNameForUri(context, targetItem.uriString)
                                        }.getOrNull()
                                    }
                                    if (personNameOpen && personNameItem?.uri == targetItem.uri &&
                                        personNameDraft.isEmpty()
                                    ) {
                                        personNameDraft = existingName.orEmpty()
                                    }
                                }
                            }
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                    MenuRow("Add To", false, panah = true, icon = {
                        LibraryIcon(Color.White, Modifier.size(19.dp))
                    }) { addToSubmenuOpen = !addToSubmenuOpen }
                    if (addToSubmenuOpen) {
                        items.map { it.album }.distinct().filter { it.isNotBlank() }.take(6).forEach { targetAlbum ->
                            MenuRow(targetAlbum, false) {
                                addToSubmenuOpen = false
                                ellipsisMenuOpen = false
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            val collectionUri = if (currentItem.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                                            val values = ContentValues().apply {
                                                put(MediaStore.MediaColumns.DISPLAY_NAME, currentItem.name)
                                                if (details.third.isNotBlank()) put(MediaStore.MediaColumns.MIME_TYPE, details.third)
                                                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/" + targetAlbum)
                                            }
                                            val newUri = context.contentResolver.insert(collectionUri, values)
                                            if (newUri != null) {
                                                context.contentResolver.openInputStream(currentItem.uri)?.use { input ->
                                                    context.contentResolver.openOutputStream(newUri)?.use { output -> input.copyTo(output) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    MenuRow("Adjust Info", false, panah = true, icon = {
                        InfoIcon(Color.White, Modifier.size(19.dp))
                    }) {
                        ellipsisMenuOpen = false
                        infoOpen = true
                        adjustOpen = true
                    }
                }
            }
            GlassConfirmPopup(pendingConfirm) { pendingConfirm = null }
            val activeCodePrompt = codePrompt
            if (activeCodePrompt != null) {
                MolaCodeLockScreen(
                    title = "Mola Code",
                    message = "Enter your Mola Code to continue.",
                    onUnlocked = {
                        codePrompt = null
                        activeCodePrompt()
                    },
                    onCancel = { codePrompt = null }
                )
            }
            ExtractedTextPopup(
                visible = extractingText || extractedText != null,
                extracting = extractingText,
                text = extractedText.orEmpty(),
                copied = extractedCopied,
                onCopyAgain = {
                    val result = extractedText.orEmpty()
                    if (result.isNotBlank()) {
                        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboardManager.setPrimaryClip(ClipData.newPlainText("Extracted Text", result))
                        extractedCopied = true
                    }
                },
                onDismiss = { extractedText = null; extractingText = false }
            )
            if (personNameOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { if (!personNameSaving) personNameOpen = false }
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .fillMaxWidth()
                            .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.22f),
                                RoundedCornerShape(28.dp)
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                            .padding(22.dp)
                    ) {
                        Text(
                            text = "Set Person Name",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Indexing will match this face as this person " +
                                "in People & Pets.",
                            color = Color(0xFFC7C7CC),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (personNameDraft.isEmpty()) {
                                Text(
                                    text = "Person name",
                                    color = Color(0xFFC7C7CC),
                                    fontSize = 16.sp
                                )
                            }
                            BasicTextField(
                                value = personNameDraft,
                                onValueChange = {
                                    personNameDraft = it.take(40)
                                    personNameError = null
                                },
                                singleLine = true,
                                enabled = !personNameSaving,
                                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (personNameError != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = personNameError.orEmpty(),
                                color = Color(0xFFFF453A),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GlassPopupButton("Cancel", null, Modifier.weight(1f)) {
                                if (!personNameSaving) personNameOpen = false
                            }
                            GlassPopupButton(
                                if (personNameSaving) "Saving..." else "Save",
                                Color(0xFF0055D4),
                                Modifier.weight(1f)
                            ) {
                                val targetItem = personNameItem
                                if (!personNameSaving && targetItem != null) {
                                    personNameSaving = true
                                    personNameError = null
                                    val draft = personNameDraft
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching {
                                                setPersonName(context, targetItem, draft)
                                            }.getOrNull()
                                        }
                                        personNameSaving = false
                                        if (result?.success == true) {
                                            personNameOpen = false
                                            personNameNotice = result.message
                                            withContext(Dispatchers.IO) {
                                                MediaInsightsState.publish(
                                                    loadCachedInsights(context)
                                                )
                                            }
                                        } else {
                                            personNameError = result?.message
                                                ?: "That name could not be saved."
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val activePersonNameNotice = personNameNotice
            if (activePersonNameNotice != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 64.dp, start = 28.dp, end = 28.dp)
                        .widthIn(max = 360.dp)
                        .liquidGlass(RoundedCornerShape(50), useLens = false)
                        .border(
                            0.5.dp,
                            Color.White.copy(alpha = 0.22f),
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 18.dp, vertical = 11.dp)
                ) {
                    Text(
                        text = activePersonNameNotice,
                        color = Color.White,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        val pinnedEditorItem = editorItem
        if (editorOpen && pinnedEditorItem != null) {
            key(pinnedEditorItem.uri) {
            PhotoEditor(
                item = pinnedEditorItem,
                initialState = editState,
                onCancel = { editorOpen = false; backdropGeneration++ },
                onDone = { newState ->
                    editState = newState
                    editorOpen = false
                    backdropGeneration++
                }
            )
            }
        }
    }
}

fun dateTitle(timestampSeconds: Long): String {
    val currentItem = Calendar.getInstance()
    val date = Calendar.getInstance().apply { timeInMillis = timestampSeconds * 1000 }
    val sameDay = currentItem.get(Calendar.YEAR) == date.get(Calendar.YEAR) &&
        currentItem.get(Calendar.DAY_OF_YEAR) == date.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return "Today"
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val sameYesterday = yesterday.get(Calendar.YEAR) == date.get(Calendar.YEAR) &&
        yesterday.get(Calendar.DAY_OF_YEAR) == date.get(Calendar.DAY_OF_YEAR)
    if (sameYesterday) return "Yesterday"
    return SimpleDateFormat("d MMMM yyyy", Locale.US).format(Date(timestampSeconds * 1000))
}

private const val MAX_ZOOM_SCALE = 15f

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ZoomableImage(
    item: MediaItem,
    zoomToFill: Boolean,
    editState: EditState = EditState(),
    isCurrent: Boolean = false,
    shouldDecode: Boolean = false,
    onHdrState: (Boolean, Boolean) -> Unit = { _, _ -> },
    onPagerLockChange: (Boolean) -> Unit = {}
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var multiTouch by remember { mutableStateOf(false) }
    var touchCentroid by remember { mutableStateOf<Offset?>(null) }
    val zoomed = scale > 1.01f
    LaunchedEffect(zoomed, multiTouch, isCurrent) {
        if (isCurrent) onPagerLockChange(zoomed || multiTouch)
    }
    DisposableEffect(isCurrent) {
        onDispose {
            if (isCurrent) onPagerLockChange(false)
        }
    }
    val context = LocalContext.current
    val targetLongPx = remember(item.uri, item.widthPx, item.heightPx) {
        ViewerImageCache.targetLongPx(context, item)
    }
    var decoded by remember(item.uri) {
        mutableStateOf<Bitmap?>(ViewerImageCache.get(item, targetLongPx))
    }
    var boxSize by remember(item.uri) { mutableStateOf(IntSize.Zero) }
    fun clampOffset(candidate: Offset, forScale: Float): Offset {
        if (forScale <= 1f || boxSize.width <= 0 || boxSize.height <= 0) {
            return Offset.Zero
        }
        val bitmap = decoded
        var imageWidth = bitmap?.width?.toFloat() ?: item.widthPx.toFloat()
        var imageHeight = bitmap?.height?.toFloat() ?: item.heightPx.toFloat()
        if (imageWidth <= 0f || imageHeight <= 0f) return Offset.Zero
        val rotation = ((editState.rotation % 360f) + 360f) % 360f
        if (rotation == 90f || rotation == 270f) {
            val swap = imageWidth
            imageWidth = imageHeight
            imageHeight = swap
        }
        val fitScale = minOf(
            boxSize.width / imageWidth,
            boxSize.height / imageHeight
        )
        val maxOffsetX = maxOf(
            0f,
            (imageWidth * fitScale * forScale - boxSize.width) / 2f
        )
        val maxOffsetY = maxOf(
            0f,
            (imageHeight * fitScale * forScale - boxSize.height) / 2f
        )
        return Offset(
            candidate.x.coerceIn(-maxOffsetX, maxOffsetX),
            candidate.y.coerceIn(-maxOffsetY, maxOffsetY)
        )
    }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val oldScale = scale
        val newScale = (oldScale * zoomChange).coerceIn(1f, MAX_ZOOM_SCALE)
        val ratio = if (oldScale > 0f) newScale / oldScale else 1f
        val centroid = touchCentroid
        val anchored = if (centroid != null && boxSize.width > 0 && boxSize.height > 0) {
            val center = Offset(boxSize.width / 2f, boxSize.height / 2f)
            centroid - center - (centroid - panChange - center - offset) * ratio
        } else {
            offset + panChange
        }
        scale = newScale
        offset = clampOffset(anchored, newScale)
    }
    LaunchedEffect(scale, boxSize, decoded, editState.rotation) {
        offset = clampOffset(offset, scale)
    }
    var tiles by remember(item.uri) {
        mutableStateOf<List<id.mola.galery.data.ViewerTile>>(emptyList())
    }
    var tileOrientedWidth by remember(item.uri) { mutableIntStateOf(0) }
    var tileOrientedHeight by remember(item.uri) { mutableIntStateOf(0) }
    LaunchedEffect(item.uri, isCurrent, shouldDecode, targetLongPx) {
        if (!shouldDecode) return@LaunchedEffect
        ViewerImageCache.get(item, targetLongPx)?.let {
            decoded = it
            return@LaunchedEffect
        }
        if (!isCurrent) {
            delay(50)
            var waitedMs = 0
            while (ViewerImageCache.isHighPriorityLoading() && waitedMs < 3000) {
                delay(50)
                waitedMs += 50
            }
        }
        val bitmap = ViewerImageCache.load(
            context,
            item,
            targetLongPx,
            if (isCurrent) ViewerImageCache.PRIORITY_CURRENT
            else ViewerImageCache.PRIORITY_NEIGHBOR
        )
        if (bitmap != null) decoded = bitmap
    }
    LaunchedEffect(decoded, isCurrent) {
        if (isCurrent) {
            val bitmap = decoded
            val gainmap = bitmap != null && Build.VERSION.SDK_INT >= 34 && bitmap.hasGainmap()
            val wideGamut = bitmap?.colorSpace?.isWideGamut == true
            onHdrState(gainmap, wideGamut)
        }
    }
    LaunchedEffect(decoded, isCurrent, boxSize) {
        val bitmap = decoded
        if (isCurrent && bitmap != null && boxSize.width > 0 && boxSize.height > 0) {
            ViewerImageCache.prefetchTiles(context, item, bitmap, boxSize.width, boxSize.height)
        }
    }
    val scaleBucket = (scale * 8).toInt()
    val offsetBucketX = (offset.x / 32f).toInt()
    val offsetBucketY = (offset.y / 32f).toInt()
    val decodedReady = decoded != null
    val highZoom = scale >= 10f
    LaunchedEffect(
        item.uri, scaleBucket, offsetBucketX, offsetBucketY, boxSize, decodedReady,
        highZoom
    ) {
        val bitmap = decoded ?: return@LaunchedEffect
        if (scale < 1.05f || boxSize.width <= 0 || boxSize.height <= 0) return@LaunchedEffect
        val maxZoom = highZoom
        val originalLong = maxOf(item.widthPx, item.heightPx)
        if (originalLong <= 0) return@LaunchedEffect
        if (originalLong <= targetLongPx && !maxZoom) return@LaunchedEffect
        val orientedWidth: Int
        val orientedHeight: Int
        if (bitmap.width >= bitmap.height) {
            orientedWidth = originalLong
            orientedHeight = (originalLong.toFloat() * bitmap.height / bitmap.width).toInt()
                .coerceAtLeast(1)
        } else {
            orientedHeight = originalLong
            orientedWidth = (originalLong.toFloat() * bitmap.width / bitmap.height).toInt()
                .coerceAtLeast(1)
        }
        val fitScale = minOf(
            boxSize.width.toFloat() / orientedWidth,
            boxSize.height.toFloat() / orientedHeight
        )
        val displayedWidth = orientedWidth * fitScale
        val displayedHeight = orientedHeight * fitScale
        val imageLeft = (boxSize.width - displayedWidth) / 2f
        val imageTop = (boxSize.height - displayedHeight) / 2f
        val centerX = boxSize.width / 2f
        val centerY = boxSize.height / 2f
        val visibleLeft = centerX + (0f - centerX - offset.x) / scale
        val visibleTop = centerY + (0f - centerY - offset.y) / scale
        val visibleRight = centerX + (boxSize.width - centerX - offset.x) / scale
        val visibleBottom = centerY + (boxSize.height - centerY - offset.y) / scale
        val marginX = (visibleRight - visibleLeft) * 0.04f + 16f
        val marginY = (visibleBottom - visibleTop) * 0.04f + 16f
        val rect = Rect(
            (((visibleLeft - marginX - imageLeft) / fitScale).toInt()).coerceIn(0, orientedWidth),
            (((visibleTop - marginY - imageTop) / fitScale).toInt()).coerceIn(0, orientedHeight),
            (((visibleRight + marginX - imageLeft) / fitScale).toInt() + 1).coerceIn(0, orientedWidth),
            (((visibleBottom + marginY - imageTop) / fitScale).toInt() + 1).coerceIn(0, orientedHeight)
        )
        if (rect.width() <= 0 || rect.height() <= 0) return@LaunchedEffect
        val effectivePxPerOriginal = fitScale * scale
        var sample = 1
        while (sample < 8 && sample * 2 <= 1f / effectivePxPerOriginal) {
            sample *= 2
        }
        currentCoroutineContext().ensureActive()
        val result = ViewerImageCache.loadTiles(
            context, item, rect, sample, bitmap.colorSpace,
            onProgress = { progress ->
                tiles = progress.tiles
                tileOrientedWidth = progress.orientedWidth
                tileOrientedHeight = progress.orientedHeight
            }
        ) ?: return@LaunchedEffect
        currentCoroutineContext().ensureActive()
        tiles = result.tiles
        tileOrientedWidth = result.orientedWidth
        tileOrientedHeight = result.orientedHeight
    }
    val sharpAlpha by animateFloatAsState(
        targetValue = if (decoded != null) 1f else 0f,
        animationSpec = tween(60),
        label = "viewerSharpAlpha"
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        multiTouch = pressed.size >= 2
                        if (pressed.isNotEmpty()) {
                            touchCentroid = Offset(
                                pressed.sumOf { it.position.x.toDouble() }.toFloat() /
                                    pressed.size,
                                pressed.sumOf { it.position.y.toDouble() }.toFloat() /
                                    pressed.size
                            )
                        }
                    }
                }
            }
            .transformable(transformState, canPan = { scale > 1f }),
        contentAlignment = Alignment.Center
    ) {
        val bitmap = decoded
        val colorFilter = if (editState == EditState()) null else ColorFilter.colorMatrix(
            ColorMatrix(editColorMatrix(editState))
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    clip = true
                    scaleX = scale * if (editState.flip) -1f else 1f
                    scaleY = scale
                    rotationZ = editState.rotation + editState.straighten
                    translationX = offset.x
                    translationY = offset.y
                }
        ) {
            if (sharpAlpha < 0.99f) {
                val gridBitmap = remember(item.uri) { ThumbMemoryCache.getAny(item, 720) }
                if (gridBitmap != null && !gridBitmap.isRecycled) {
                    Image(
                        bitmap = gridBitmap.asImageBitmap(),
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        colorFilter = colorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    ThumbImage(
                        item = item,
                        sizePx = 720,
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        colorFilter = colorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    colorFilter = colorFilter,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = sharpAlpha }
                )
            }
            if (scale >= 1.05f && tiles.isNotEmpty() &&
                tileOrientedWidth > 0 && tileOrientedHeight > 0 &&
                boxSize.width > 0 && boxSize.height > 0
            ) {
                val fitScale = minOf(
                    boxSize.width.toFloat() / tileOrientedWidth,
                    boxSize.height.toFloat() / tileOrientedHeight
                )
                val imageLeft = (boxSize.width - tileOrientedWidth * fitScale) / 2f
                val imageTop = (boxSize.height - tileOrientedHeight * fitScale) / 2f
                Canvas(modifier = Modifier.fillMaxSize()) {
                    for (tile in tiles) {
                        if (tile.bitmap.isRecycled) continue
                        val tileLeftPx = (imageLeft + tile.left * fitScale).roundToInt()
                        val tileTopPx = (imageTop + tile.top * fitScale).roundToInt()
                        val tileRightPx = (imageLeft + tile.right * fitScale).roundToInt()
                        val tileBottomPx = (imageTop + tile.bottom * fitScale).roundToInt()
                        val clipLeftPx = (imageLeft + tile.clipLeft * fitScale).roundToInt()
                        val clipTopPx = (imageTop + tile.clipTop * fitScale).roundToInt()
                        val clipRightPx = (imageLeft + tile.clipRight * fitScale).roundToInt()
                        val clipBottomPx = (imageTop + tile.clipBottom * fitScale).roundToInt()
                        if (tileRightPx <= tileLeftPx || tileBottomPx <= tileTopPx ||
                            clipRightPx <= clipLeftPx || clipBottomPx <= clipTopPx
                        ) {
                            continue
                        }
                        clipRect(
                            left = clipLeftPx.toFloat(),
                            top = clipTopPx.toFloat(),
                            right = clipRightPx.toFloat(),
                            bottom = clipBottomPx.toFloat()
                        ) {
                            drawImage(
                                image = tile.bitmap.asImageBitmap(),
                                dstOffset = IntOffset(tileLeftPx, tileTopPx),
                                dstSize = IntSize(
                                    tileRightPx - tileLeftPx,
                                    tileBottomPx - tileTopPx
                                ),
                                colorFilter = colorFilter,
                                filterQuality = FilterQuality.High
                            )
                        }
                    }
                }
            }
        }
    }
}

data class VideoProbe(val hdr: Boolean, val dolbyVision: Boolean, val frameRate: Float, val width: Int, val height: Int)

private val videoProbeCache = java.util.concurrent.ConcurrentHashMap<String, VideoProbe>()

fun warmVideoPlayer(context: Context) {
    runCatching { VideoPlayerPool.release(context, VideoPlayerPool.acquire(context)) }
}

private object VideoPlayerPool {
    private var pooled: ExoPlayer? = null

    fun acquire(context: Context): ExoPlayer {
        pooled?.let {
            pooled = null
            return it
        }
        val renderers = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        val trackSelector = DefaultTrackSelector(context)
        trackSelector.parameters = trackSelector.buildUponParameters()
            .setAllowVideoMixedMimeTypeAdaptiveness(true)
            .setAllowVideoMixedDecoderSupportAdaptiveness(true)
            .setAllowAudioMixedMimeTypeAdaptiveness(true)
            .build()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2500, 15000, 250, 500)
            .setTargetBufferBytes(16 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        return ExoPlayer.Builder(context, renderers)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
    }

    fun release(context: Context, player: ExoPlayer) {
        if (pooled != null) {
            runCatching { player.release() }
            return
        }
        runCatching {
            player.playWhenReady = false
            player.stop()
            player.clearMediaItems()
            player.clearVideoSurface()
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.volume = 1f
        }
        pooled = player
    }
}

fun probeVideo(context: Context, uri: Uri): VideoProbe {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        var probe = VideoProbe(false, false, 0f, 0, 0)
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("video/")) continue
            val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                runCatching { format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) }.getOrDefault(0)
            } else 0
            val dolbyVision = mime.contains("dolby-vision") || mime.contains("dvhe") || mime.contains("dvh1")
            val hdr = dolbyVision || transfer == MediaFormat.COLOR_TRANSFER_ST2084 ||
                transfer == MediaFormat.COLOR_TRANSFER_HLG
            val fps = when {
                format.containsKey(MediaFormat.KEY_FRAME_RATE) ->
                    runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                        .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
                else -> 0f
            }
            var width = runCatching { format.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
            var height = runCatching { format.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                runCatching { format.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0)
            } else 0
            if (rotation == 90 || rotation == 270) {
                val swap = width
                width = height
                height = swap
            }
            probe = VideoProbe(hdr, dolbyVision, fps, width, height)
            break
        }
        probe
    } catch (e: Exception) {
        VideoProbe(false, false, 0f, 0, 0)
    } finally {
        runCatching { extractor.release() }
    }
}

class VideoController(private val context: Context, private val uri: Uri, probe: VideoProbe) {
    var probe: VideoProbe = probe
        private set
    private var exo: ExoPlayer? = null
    private var playerListener: Player.Listener? = null
    private var playerErrored = false
    private var fallback: MediaPlayer? = null
    private var triedFallback = false
    private var errorRetries = 0
    private var surface: Surface? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var textureView: TextureView? = null
    private var surfaceView: SurfaceView? = null
    private var prepared = false
    private var released = false
    private var muted = false
    private var looping = false
    var desiredPlaying: Boolean? = null
        private set
    var onPrepared: (() -> Unit)? = null
    var onRendering: (() -> Unit)? = null
    val isPlaying: Boolean get() = runCatching { exo?.isPlaying == true || fallback?.isPlaying == true }.getOrDefault(false)
    val currentPosition: Int get() = runCatching {
        (exo?.currentPosition ?: fallback?.currentPosition?.toLong() ?: 0L).toInt()
    }.getOrDefault(0)
    val duration: Int get() = runCatching {
        val exoDuration = exo?.duration ?: C.TIME_UNSET
        if (exoDuration != C.TIME_UNSET && exoDuration > 0) exoDuration.toInt()
        else fallback?.duration ?: 0
    }.getOrDefault(0)

    private fun applyFrameRate(target: Surface?) {
        if (target == null || probe.frameRate <= 0f) return
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                target.setFrameRate(probe.frameRate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
        }
    }

    fun updateProbe(value: VideoProbe) {
        probe = value
        applyFrameRate(surface)
        applyTransform()
    }

    fun attachTexture(view: TextureView) {
        if (textureView == view) return
        textureView = view
        surfaceView = null
        released = false
        view.isOpaque = false
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyTransform() }
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                if (textureView != view) return
                updateTextureSurface(texture)
                view.post { if (textureView == view && !released) createPlayer() }
            }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                applyTransform()
            }
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                if (textureView == view) {
                    releasePlayers()
                    surface?.release()
                    surface = null
                    surfaceTexture = null
                }
                return true
            }
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
        }
        if (view.isAvailable) {
            view.surfaceTexture?.let { updateTextureSurface(it) }
            view.post { if (textureView == view && !released) createPlayer() }
        }
        exo?.let { player ->
            runCatching { player.setVideoTextureView(view) }
            if (desiredPlaying == true) runCatching { player.play() }
        }
        fallback?.let { player ->
            surface?.let { runCatching { player.setSurface(it) } }
        }
    }

    fun attachSurface(view: SurfaceView) {
        if (surfaceView == view) return
        surfaceView = view
        textureView = null
        released = false
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (surfaceView != view) return
                surface = holder.surface
                applyFrameRate(surface)
                view.post { if (surfaceView == view && !released) createPlayer() }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (surfaceView == view) {
                    releasePlayers()
                    surface = null
                }
            }
        })
        if (view.holder.surface?.isValid == true) {
            surface = view.holder.surface
            applyFrameRate(surface)
            view.post { if (surfaceView == view && !released) createPlayer() }
        }
        exo?.let { player ->
            surface?.let { runCatching { player.setVideoSurface(it) } }
            if (desiredPlaying == true) runCatching { player.play() }
        }
        fallback?.let { player ->
            surface?.let { runCatching { player.setSurface(it) } }
        }
    }

    private fun updateTextureSurface(texture: SurfaceTexture) {
        if (surfaceTexture == texture && surface != null) return
        val old = surface
        surfaceTexture = texture
        surface = Surface(texture)
        applyFrameRate(surface)
        if (old != null && old != surface) {
            runCatching { exo?.setVideoSurface(surface) }
            runCatching { fallback?.setSurface(surface) }
            old.release()
        }
    }

    private fun createPlayer() {
        if (exo != null || fallback != null || released) return
        val currentSurface = surface ?: return
        try {
            val player = VideoPlayerPool.acquire(context)
            exo = player
            playerErrored = false
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            player.setWakeMode(C.WAKE_MODE_LOCAL)
            player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            if (textureView != null) player.setVideoTextureView(textureView)
            else player.setVideoSurface(currentSurface)
            player.volume = if (muted) 0f else 1f
            player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY && !prepared) {
                        prepared = true
                        applyTransform()
                        onPrepared?.invoke()
                        if (desiredPlaying == true) player.play()
                    }
                    if (playbackState == Player.STATE_ENDED && !looping) desiredPlaying = false
                }
                override fun onRenderedFirstFrame() {
                    onRendering?.invoke()
                }
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    applyTransform()
                }
                override fun onPlayerError(error: PlaybackException) {
                    if (!released && errorRetries < 2) {
                        errorRetries++
                        triedFallback = true
                        playerErrored = true
                        playerListener?.let { runCatching { player.removeListener(it) } }
                        playerListener = null
                        runCatching { player.release() }
                        if (exo == player) exo = null
                        prepared = false
                        createFallback()
                    }
                }
            }
            playerListener = listener
            player.addListener(listener)
            player.playWhenReady = desiredPlaying == true
            player.setMediaItem(ExoMediaItem.fromUri(uri))
            player.prepare()
        } catch (e: Exception) {
            runCatching { exo?.release() }
            exo = null
            if (!triedFallback) {
                triedFallback = true
                createFallback()
            }
        }
    }

    private fun createFallback() {
        if (fallback != null || released) return
        val currentSurface = surface ?: return
        val created = MediaPlayer()
        fallback = created
        try {
            created.setSurface(currentSurface)
            created.setDataSource(context, uri)
            created.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
            created.isLooping = looping
            created.setOnPreparedListener {
                if (fallback != it) return@setOnPreparedListener
                prepared = true
                applyTransform()
                onPrepared?.invoke()
                if (desiredPlaying == true) runCatching { it.start() }
            }
            created.setOnCompletionListener {
                if (!it.isLooping) desiredPlaying = false
            }
            created.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onRendering?.invoke()
                false
            }
            created.setOnVideoSizeChangedListener { _, _, _ -> applyTransform() }
            created.setOnErrorListener { player, _, _ ->
                if (!released && fallback == player) {
                    fallback = null
                    prepared = false
                    runCatching { player.release() }
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (!released && exo == null && fallback == null) createPlayer()
                    }, 600)
                }
                true
            }
            created.prepareAsync()
        } catch (e: Exception) {
            if (fallback == created) fallback = null
            runCatching { created.release() }
        }
    }

    private fun applyTransform() {
        val view = textureView ?: return
        val videoSize = exo?.videoSize
        var videoWidth = videoSize?.width ?: 0
        var videoHeight = videoSize?.height ?: 0
        if (videoWidth == 0 || videoHeight == 0) {
            videoWidth = runCatching { fallback?.videoWidth ?: 0 }.getOrDefault(0)
            videoHeight = runCatching { fallback?.videoHeight ?: 0 }.getOrDefault(0)
        }
        if (videoWidth == 0 || videoHeight == 0) {
            videoWidth = probe.width
            videoHeight = probe.height
        }
        if (view.width == 0 || view.height == 0 || videoWidth == 0 || videoHeight == 0) return
        val viewAspect = view.width.toFloat() / view.height.toFloat()
        val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
        val matrix = Matrix()
        if (videoAspect > viewAspect) {
            matrix.setScale(1f, viewAspect / videoAspect, view.width / 2f, view.height / 2f)
        } else {
            matrix.setScale(videoAspect / viewAspect, 1f, view.width / 2f, view.height / 2f)
        }
        view.setTransform(matrix)
    }

    fun setMuted(value: Boolean) {
        muted = value
        runCatching { exo?.volume = if (value) 0f else 1f }
        runCatching { fallback?.setVolume(if (value) 0f else 1f, if (value) 0f else 1f) }
    }

    fun setLooping(value: Boolean) {
        looping = value
        runCatching { exo?.repeatMode = if (value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
        runCatching { fallback?.isLooping = value }
    }

    fun start() {
        desiredPlaying = true
        if (exo == null && fallback == null) {
            textureView?.let { view ->
                if (view.isAvailable) {
                    view.surfaceTexture?.let { updateTextureSurface(it) }
                    view.post { if (!released) createPlayer() }
                }
            }
            surfaceView?.let { view ->
                if (view.holder.surface?.isValid == true) {
                    surface = view.holder.surface
                    view.post { if (!released) createPlayer() }
                }
            }
        }
        runCatching {
            val player = exo
            if (player != null && prepared) {
                if (player.duration != C.TIME_UNSET && player.duration > 0 &&
                    player.currentPosition >= player.duration - 500
                ) player.seekTo(0)
                player.play()
            }
        }
        runCatching {
            val player = fallback
            if (player != null && prepared) {
                if (player.duration > 0 && player.currentPosition >= player.duration - 500) {
                    player.seekTo(0)
                }
                player.start()
            }
        }
    }

    fun pause() {
        desiredPlaying = false
        runCatching { exo?.pause() }
        runCatching { if (fallback?.isPlaying == true) fallback?.pause() }
    }

    fun pauseForScroll() {
        runCatching { exo?.pause() }
        runCatching { if (fallback?.isPlaying == true) fallback?.pause() }
    }

    fun toggle(): Boolean {
        if (isPlaying || desiredPlaying == true) pause() else start()
        return desiredPlaying == true
    }

    fun seekTo(positionMs: Int) {
        runCatching { exo?.seekTo(positionMs.toLong()) }
        if (prepared) runCatching { fallback?.seekTo(positionMs) }
    }

    private fun releasePlayers() {
        prepared = false
        val player = exo
        exo = null
        if (player != null) {
            playerListener?.let { runCatching { player.removeListener(it) } }
            playerListener = null
            if (playerErrored) runCatching { player.release() }
            else VideoPlayerPool.release(context, player)
        }
        val current = fallback
        fallback = null
        if (current != null) {
            runCatching { current.setOnPreparedListener(null) }
            runCatching { current.setOnErrorListener(null) }
            runCatching { current.setOnCompletionListener(null) }
            runCatching { current.setOnInfoListener(null) }
            runCatching { current.setSurface(null) }
            runCatching { current.release() }
        }
    }

    fun release() {
        released = true
        releasePlayers()
        desiredPlaying = null
        if (textureView != null) {
            surface?.release()
        }
        surface = null
        surfaceTexture = null
        textureView?.surfaceTextureListener = null
        textureView = null
        surfaceView = null
    }
}

@Composable
fun VideoPlayer(item: MediaItem, autoplayMotion: Boolean, loopVideo: Boolean, muted: Boolean, scrolling: Boolean, onReady: (VideoController) -> Unit, onRelease: (VideoController) -> Unit, onHdrChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val probeKey = "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}"
    var probe by remember(item.uri) {
        mutableStateOf(
            videoProbeCache[probeKey]
                ?: VideoProbe(false, false, 0f, item.widthPx, item.heightPx)
        )
    }
    LaunchedEffect(item.uri) {
        if (videoProbeCache[probeKey] == null) {
            val loaded = withContext(Dispatchers.IO) { probeVideo(context, item.uri) }
            videoProbeCache[probeKey] = loaded
            probe = loaded
        }
    }
    VideoPlayerReady(item, probe, autoplayMotion, loopVideo, muted, scrolling, onReady, onRelease, onHdrChanged)
}

@Composable
private fun VideoPlayerReady(item: MediaItem, probe: VideoProbe, autoplayMotion: Boolean, loopVideo: Boolean, muted: Boolean, scrolling: Boolean, onReady: (VideoController) -> Unit, onRelease: (VideoController) -> Unit, onHdrChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val controller = remember(item.uri) { VideoController(context, item.uri, probe) }
    var rendering by remember(item.uri) { mutableStateOf(false) }
    var resumeAfterScroll by remember(item.uri) { mutableStateOf(false) }
    val autoplayState = androidx.compose.runtime.rememberUpdatedState(autoplayMotion)
    val scrollingState = androidx.compose.runtime.rememberUpdatedState(scrolling)
    val mutedState = androidx.compose.runtime.rememberUpdatedState(muted)
    val loopState = androidx.compose.runtime.rememberUpdatedState(loopVideo)
    LaunchedEffect(probe, controller) {
        controller.updateProbe(probe)
        onHdrChanged(probe.hdr)
    }
    LaunchedEffect(muted, controller) {
        controller.setMuted(muted)
    }
    LaunchedEffect(loopVideo, controller) {
        controller.setLooping(loopVideo)
    }
    LaunchedEffect(scrolling, controller) {
        val current = controller
        if (scrolling) {
            if (current.isPlaying) {
                resumeAfterScroll = true
                current.pauseForScroll()
            }
        } else if (resumeAfterScroll) {
            resumeAfterScroll = false
            if (current.desiredPlaying == true) current.start()
        }
    }
    DisposableEffect(controller) {
        onHdrChanged(probe.hdr)
        controller.onRendering = { rendering = true }
        controller.onPrepared = {
            controller.setMuted(mutedState.value)
            controller.setLooping(loopState.value)
            if (controller.desiredPlaying == null) {
                if (autoplayState.value) controller.start() else controller.seekTo(1)
            } else if (controller.desiredPlaying == false && controller.currentPosition == 0) {
                controller.seekTo(1)
            }
        }
        if (autoplayState.value && !scrollingState.value) controller.start()
        onReady(controller)
        onDispose {
            onHdrChanged(false)
            controller.pause()
            onRelease(controller)
            Handler(Looper.getMainLooper()).postDelayed({ controller.release() }, 150)
        }
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ratio = if (probe.width > 0 && probe.height > 0) {
                probe.width.toFloat() / probe.height.toFloat()
            } else if (item.widthPx > 0 && item.heightPx > 0) {
                item.widthPx.toFloat() / item.heightPx.toFloat()
            } else 16f / 9f
            val boxRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else ratio
            val surfaceWidth = if (ratio > boxRatio) maxWidth else maxHeight * ratio
            val surfaceHeight = if (ratio > boxRatio) maxWidth / ratio else maxHeight
            if (probe.hdr) {
                AndroidView(
                    factory = { viewContext ->
                        SurfaceView(viewContext).also { surfaceView ->
                            controller.attachSurface(surfaceView)
                        }
                    },
                    modifier = Modifier.size(surfaceWidth, surfaceHeight)
                )
            } else {
                AndroidView(
                    factory = { viewContext ->
                        TextureView(viewContext).also { textureView ->
                            controller.attachTexture(textureView)
                        }
                    },
                    modifier = Modifier.size(surfaceWidth, surfaceHeight)
                )
            }
        }
        if (!rendering) {
            ThumbImage(
                item = item,
                sizePx = 720,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                synchronousOnly = true,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun LocationMarqueeText(text: String, onFinished: () -> Unit) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily
    val textWidthPx = remember(text, fontFamily) {
        textMeasurer.measure(
            text = AnnotatedString(text),
            style = TextStyle(fontSize = 12.sp, fontFamily = fontFamily),
            maxLines = 1,
            softWrap = false
        ).size.width
    }
    var containerWidthPx by remember(text) { mutableIntStateOf(0) }
    val offsetX = remember(text) { Animatable(0f) }
    val overflowPx = textWidthPx - containerWidthPx
    LaunchedEffect(text, containerWidthPx, textWidthPx) {
        if (containerWidthPx == 0 || textWidthPx == 0) return@LaunchedEffect
        offsetX.snapTo(0f)
        if (overflowPx <= 0) {
            delay(3000)
        } else {
            delay(700)
            val speedPxPerSecond = with(density) { 42.dp.toPx() }
            offsetX.animateTo(
                targetValue = -overflowPx.toFloat(),
                animationSpec = tween(
                    durationMillis = (overflowPx / speedPxPerSecond * 1000).toInt().coerceAtLeast(600),
                    easing = LinearEasing
                )
            )
            delay(700)
        }
        onFinished()
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(50))
            .onSizeChanged { containerWidthPx = it.width },
        contentAlignment = if (overflowPx > 0 && containerWidthPx > 0) Alignment.CenterStart else Alignment.Center
    ) {
        Text(
            text = text,
            color = Color(0xFFC7C7CC),
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            textAlign = if (overflowPx > 0) TextAlign.Start else TextAlign.Center,
            modifier = Modifier
                .requiredWidth(with(density) { textWidthPx.toDp() })
                .offset { IntOffset(offsetX.value.toInt(), 0) }
        )
    }
}
