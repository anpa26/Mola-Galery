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
import android.os.SystemClock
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
import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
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
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.withTimeoutOrNull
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
import id.mola.galery.data.RECENTLY_SHARED_KEY
import id.mola.galery.data.RECENTLY_VIEWED_KEY
import id.mola.galery.data.prepareShareUris
import id.mola.galery.data.recordRecentMedia
import id.mola.galery.data.checkQrCodes
import id.mola.galery.data.QrCodeResult
import id.mola.galery.data.MediaInfoMetadata
import id.mola.galery.data.mediaInfoMetadataFor
import id.mola.galery.data.saveMediaInfoMetadata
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

private data class ViewerInfoDetails(
    val sizeBytes: Long,
    val widthPx: Int,
    val heightPx: Int,
    val mimeType: String,
    val device: String,
    val camera: String,
    val values: List<String>
)

private fun parseExifNumber(value: String?): Double? {
    val clean = value?.trim().orEmpty()
    if (clean.isBlank()) return null
    val parts = clean.split("/")
    return if (parts.size == 2) {
        val numerator = parts[0].toDoubleOrNull() ?: return null
        val denominator = parts[1].toDoubleOrNull() ?: return null
        if (denominator == 0.0) null else numerator / denominator
    } else {
        clean.toDoubleOrNull()
    }
}

private fun formatExifDecimal(value: Double, decimals: Int = 1): String {
    val formatted = String.format(Locale.US, "%." + decimals + "f", value)
    return formatted.trimEnd('0').trimEnd('.')
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MediaViewer(
    items: List<MediaItem>,
    initialIndex: Int,
    favorites: Set<Uri>,
    fullHdr: Boolean,
    zoomToFill: Boolean,
    autoplayMotion: Boolean,
    loopVideo: Boolean,
    showRatingControls: Boolean = false,
    mediaRatings: Map<String, Int> = emptyMap(),
    onMediaRatingsChange: (Map<String, Int>) -> Unit = {},
    onFavoritesChange: (Set<Uri>) -> Unit,
    onRecentMediaChanged: () -> Unit = {},
    onMediaInfoMetadataChanged: () -> Unit = {},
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
    LaunchedEffect(currentItem.uri) {
        recordRecentMedia(context, RECENTLY_VIEWED_KEY, listOf(currentItem.uri))
        onRecentMediaChanged()
    }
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
    var ratingPopupOpen by remember { mutableStateOf(false) }
    var locationPickerOpen by remember { mutableStateOf(false) }
    val currentRating = mediaRatings[currentItem.uriString] ?: 0
    fun setCurrentRating(rating: Int) {
        val updated = if (rating in 1..5) {
            mediaRatings + (currentItem.uriString to rating)
        } else {
            mediaRatings - currentItem.uriString
        }
        onMediaRatingsChange(updated)
    }
    var slideshowPlaying by remember { mutableStateOf(false) }
    var addToSubmenuOpen by remember { mutableStateOf(false) }
    var wallpaperSubmenuOpen by remember { mutableStateOf(false) }
    var adjustInfoSubmenuOpen by remember { mutableStateOf(false) }
    var saveFrameItem by remember { mutableStateOf<MediaItem?>(null) }
    var saveFrameStartMs by remember { mutableLongStateOf(0L) }
    var adjustOpen by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var editorItem by remember { mutableStateOf<MediaItem?>(null) }
    var pendingConfirm by remember { mutableStateOf<GlassConfirm?>(null) }
    var codePrompt by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingVaultIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var extractingText by remember { mutableStateOf(false) }
    var extractedText by remember { mutableStateOf<String?>(null) }
    var extractedCopied by remember { mutableStateOf(false) }
    var checkingQrCode by remember { mutableStateOf(false) }
    var holdChecking by remember { mutableStateOf(false) }
    var holdCheckToken by remember { mutableIntStateOf(0) }
    var qrCodeResults by remember { mutableStateOf<List<QrCodeResult>?>(null) }
    var qrCodeItemUri by remember { mutableStateOf<Uri?>(null) }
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
    fun startQrCheck(targetItem: MediaItem) {
        if (targetItem.video) return
        checkingQrCode = true
        qrCodeResults = null
        qrCodeItemUri = targetItem.uri
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { checkQrCodes(context, targetItem) }
                    .getOrDefault(emptyList())
            }
            if (qrCodeItemUri == targetItem.uri) {
                checkingQrCode = false
                qrCodeResults = result
            }
        }
    }
    fun startHoldCheck(targetItem: MediaItem) {
        if (targetItem.video || checkingQrCode || holdChecking || extractingText) return
        holdChecking = true
        qrCodeResults = null
        qrCodeItemUri = targetItem.uri
        val token = ++holdCheckToken
        scope.launch {
            val qrResult = withContext(Dispatchers.IO) {
                runCatching { checkQrCodes(context, targetItem) }
                    .getOrDefault(emptyList())
            }
            if (token != holdCheckToken || qrCodeItemUri != targetItem.uri) return@launch
            if (qrResult.isNotEmpty()) {
                holdChecking = false
                qrCodeResults = qrResult
                return@launch
            }
            val textResult = withContext(Dispatchers.IO) {
                runCatching { id.mola.galery.data.extractText(context, targetItem) }
                    .getOrDefault("")
            }
            if (token != holdCheckToken || qrCodeItemUri != targetItem.uri) return@launch
            holdChecking = false
            if (textResult.isBlank()) {
                qrCodeItemUri = null
            } else {
                extractedCopied = false
                extractedText = textResult
            }
        }
    }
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
    BackHandler(enabled = locationPickerOpen || pendingConfirm != null || ratingPopupOpen || personNameOpen || extractedText != null || extractingText || checkingQrCode || holdChecking || qrCodeResults != null || ellipsisMenuOpen || adjustOpen || infoOpen || slideshowPlaying || editorOpen) {
        when {
            locationPickerOpen -> locationPickerOpen = false
            pendingConfirm != null -> pendingConfirm = null
            ratingPopupOpen -> ratingPopupOpen = false
            addToSubmenuOpen -> addToSubmenuOpen = false
            wallpaperSubmenuOpen -> wallpaperSubmenuOpen = false
            adjustInfoSubmenuOpen -> adjustInfoSubmenuOpen = false
            personNameOpen -> if (!personNameSaving) personNameOpen = false
            extractedText != null || extractingText -> { extractedText = null; extractingText = false }
            checkingQrCode || holdChecking || qrCodeResults != null -> {
                checkingQrCode = false
                holdChecking = false
                holdCheckToken++
                qrCodeResults = null
                qrCodeItemUri = null
            }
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
    LaunchedEffect(currentItem.uri) {
        if (qrCodeItemUri != null && qrCodeItemUri != currentItem.uri) {
            checkingQrCode = false
            qrCodeResults = null
            qrCodeItemUri = null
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
            ViewerInfoDetails(
                sizeBytes = currentItem.sizeBytes,
                widthPx = currentItem.widthPx,
                heightPx = currentItem.heightPx,
                mimeType = "",
                device = currentItem.album.ifBlank { "Library" },
                camera = if (currentItem.video) "Videos" else "Photos",
                values = List(5) { "-" }
            )
        )
    }
    val initialInfoMetadata = remember(currentItem.uri) {
        mediaInfoMetadataFor(context, currentItem.uri)
    }
    var infoLocationText by remember(currentItem.uri) {
        mutableStateOf(initialInfoMetadata.location)
    }
    var manualLocationPoint by remember(currentItem.uri) {
        mutableStateOf(initialInfoMetadata.point)
    }
    var locationStatus by remember(currentItem.uri) { mutableStateOf<String?>(null) }
    var locationStatusError by remember(currentItem.uri) { mutableStateOf(false) }
    var locationResolveJob by remember(currentItem.uri) {
        mutableStateOf<kotlinx.coroutines.Job?>(null)
    }
    fun saveInfoMetadata(
        location: String = infoLocationText,
        point: Pair<Double, Double>? = manualLocationPoint
    ) {
        saveMediaInfoMetadata(
            context,
            currentItem.uri,
            MediaInfoMetadata(
                location = location,
                latitude = point?.first,
                longitude = point?.second
            )
        )
        onMediaInfoMetadataChanged()
    }
    fun resolveInfoLocation(rawText: String) {
        val text = rawText.trim()
        locationResolveJob?.cancel()
        if (text.isBlank()) {
            manualLocationPoint = null
            locationStatus = null
            locationStatusError = false
            saveInfoMetadata(location = "", point = null)
            return
        }
        locationStatus = "Finding location..."
        locationStatusError = false
        locationResolveJob = scope.launch {
            val resolved = withContext(Dispatchers.IO) {
                val coordinateParts = text.split(",").map { it.trim() }
                val typedPoint = if (coordinateParts.size == 2) {
                    val lat = coordinateParts[0].toDoubleOrNull()
                    val lng = coordinateParts[1].toDoubleOrNull()
                    if (lat != null && lng != null &&
                        lat in -90.0..90.0 && lng in -180.0..180.0 &&
                        (lat != 0.0 || lng != 0.0)
                    ) {
                        lat to lng
                    } else {
                        null
                    }
                } else {
                    null
                }
                if (typedPoint != null) {
                    val placeName = runCatching {
                        if (!Geocoder.isPresent()) {
                            null
                        } else {
                            @Suppress("DEPRECATION")
                            Geocoder(context, Locale.getDefault())
                                .getFromLocation(typedPoint.first, typedPoint.second, 1)
                                ?.firstOrNull()
                                ?.let { address ->
                                    listOfNotNull(
                                        address.locality ?: address.subAdminArea,
                                        address.adminArea,
                                        address.countryName
                                    ).distinct().joinToString(", ").ifBlank { null }
                                }
                        }
                    }.getOrNull()
                    typedPoint to (placeName ?: text)
                } else if (!Geocoder.isPresent()) {
                    null
                } else {
                    runCatching {
                        @Suppress("DEPRECATION")
                        Geocoder(context, Locale.getDefault())
                            .getFromLocationName(text, 1)
                            ?.firstOrNull()
                            ?.let { address ->
                                val point = address.latitude to address.longitude
                                val placeName = listOfNotNull(
                                    address.featureName?.takeIf {
                                        it.isNotBlank() &&
                                            it.toDoubleOrNull() == null
                                    },
                                    address.locality ?: address.subAdminArea,
                                    address.adminArea,
                                    address.countryName
                                ).distinct().joinToString(", ")
                                point to placeName.ifBlank { text }
                            }
                    }.getOrNull()
                }
            }
            if (infoLocationText.trim() != text) return@launch
            if (resolved != null) {
                manualLocationPoint = resolved.first
                infoLocationText = resolved.second
                locationStatus = "Location saved"
                locationStatusError = false
                saveInfoMetadata(location = resolved.second, point = resolved.first)
            } else {
                manualLocationPoint = null
                locationStatus = "Couldn't find that place. Try a city name or coordinates."
                locationStatusError = true
                saveInfoMetadata(location = text, point = null)
            }
        }
    }
    LaunchedEffect(currentItem.uri) {
        delay(700)
        val loaded = withContext(Dispatchers.IO) {
            var sizeBytes = currentItem.sizeBytes
            var widthPx = currentItem.widthPx
            var heightPx = currentItem.heightPx
            var mimeType = ""
            runCatching {
                context.contentResolver.query(
                    currentItem.uri,
                    arrayOf(
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.MediaColumns.WIDTH,
                        MediaStore.MediaColumns.HEIGHT,
                        MediaStore.MediaColumns.MIME_TYPE
                    ),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        sizeBytes = cursor.getLong(0)
                        widthPx = cursor.getInt(1)
                        heightPx = cursor.getInt(2)
                        mimeType = cursor.getString(3).orEmpty()
                    }
                }
            }
            if (mimeType.isBlank()) {
                mimeType = context.contentResolver.getType(currentItem.uri).orEmpty()
            }
            var device = currentItem.album.ifBlank { "Library" }
            var camera = if (currentItem.video) "Videos" else "Photos"
            var values = List(5) { "-" }
            if (currentItem.video) {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, currentItem.uri)
                        val durationMs = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_DURATION
                        )?.toLongOrNull() ?: currentItem.durationMs
                        val bitrate = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_BITRATE
                        )?.toLongOrNull() ?: 0L
                        val frameRate = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE
                        )?.toFloatOrNull()
                        val rotation = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                        )?.toIntOrNull() ?: 0
                        val seconds = (durationMs / 1000L).coerceAtLeast(0L)
                        values = listOf(
                            String.format(
                                Locale.US,
                                "%d:%02d",
                                seconds / 60L,
                                seconds % 60L
                            ),
                            if (bitrate > 0L) {
                                formatExifDecimal(bitrate / 1000000.0) + " Mbps"
                            } else {
                                "-"
                            },
                            frameRate?.takeIf { it > 0f }?.let {
                                formatExifDecimal(it.toDouble(), 0) + " fps"
                            } ?: "-",
                            mimeType.substringAfter('/').uppercase(Locale.US)
                                .ifBlank { "-" },
                            if (rotation != 0) rotation.toString() + "°" else "-"
                        )
                    } finally {
                        retriever.release()
                    }
                }
            } else {
                runCatching {
                    context.contentResolver.openInputStream(currentItem.uri)?.use { stream ->
                        val exif = ExifInterface(stream)
                        val make = exif.getAttribute(ExifInterface.TAG_MAKE)
                            ?.trim().orEmpty()
                        val model = exif.getAttribute(ExifInterface.TAG_MODEL)
                            ?.trim().orEmpty()
                        val lens = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)
                            ?.trim().orEmpty()
                        device = listOf(make, model)
                            .filter { it.isNotBlank() }
                            .distinctBy { it.lowercase(Locale.US) }
                            .joinToString(" ")
                            .ifBlank { device }
                        camera = lens.ifBlank { camera }
                        val focal = parseExifNumber(
                            exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)
                        )
                        val aperture = parseExifNumber(
                            exif.getAttribute(ExifInterface.TAG_F_NUMBER)
                        )
                        val exposure = parseExifNumber(
                            exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)
                        )
                        val iso = exif.getAttribute(
                            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY
                        )?.trim().orEmpty()
                        val bias = parseExifNumber(
                            exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)
                        )
                        values = listOf(
                            focal?.let { formatExifDecimal(it, 0) + " mm" } ?: "-",
                            aperture?.let { "ƒ" + formatExifDecimal(it, 2) } ?: "-",
                            exposure?.let {
                                if (it >= 1.0) {
                                    formatExifDecimal(it) + " s"
                                } else if (it > 0.0) {
                                    "1/" + formatExifDecimal(1.0 / it, 0) + " s"
                                } else {
                                    "-"
                                }
                            } ?: "-",
                            iso.takeIf { it.isNotBlank() }?.let { "ISO " + it } ?: "-",
                            bias?.let { formatExifDecimal(it) + " ev" } ?: "-"
                        )
                    }
                }
            }
            ViewerInfoDetails(
                sizeBytes = sizeBytes,
                widthPx = widthPx,
                heightPx = heightPx,
                mimeType = mimeType,
                device = device,
                camera = camera,
                values = values
            )
        }
        details = loaded
    }
    var exifLocationPoint by remember(currentItem.uri) {
        mutableStateOf<Pair<Double, Double>?>(null)
    }
    var exifPlaceName by remember(currentItem.uri) { mutableStateOf<String?>(null) }
    val displayLocationPoint = manualLocationPoint ?: exifLocationPoint
    val displayPlaceName = if (manualLocationPoint != null) {
        infoLocationText.trim().ifBlank { exifPlaceName }
    } else {
        exifPlaceName
    }
    var showLocationInPill by remember(currentItem.uri) { mutableStateOf(false) }
    LaunchedEffect(currentItem.uri, displayPlaceName, showLocationInPill) {
        if (displayPlaceName.isNullOrBlank()) {
            showLocationInPill = false
        } else if (!showLocationInPill) {
            delay(3000)
            showLocationInPill = true
        }
    }
    LaunchedEffect(currentItem.uri) {
        delay(700)
        val point = withContext(Dispatchers.IO) {
            loadCachedLocation(context, currentItem.uri.toString())
                ?: readMediaLocation(context, currentItem)
        }
        exifLocationPoint = point
        if (point != null && exifPlaceName == null) {
            exifPlaceName = withContext(Dispatchers.IO) {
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

    val viewerDensity = LocalDensity.current
    val statusTop = with(viewerDensity) { WindowInsets.statusBars.getTop(viewerDensity).toDp() }
    val navBottom = with(viewerDensity) { WindowInsets.navigationBars.getBottom(viewerDensity).toDp() }
    fun MediaItem.tallPortrait() = widthPx > 0 && heightPx > widthPx * 1.6f
    val fillBounds = !zoomToFill && !infoOpen && currentItem.tallPortrait()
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
                .padding(
                    top = when {
                        zoomToFill && !infoOpen -> 0.dp
                        fillBounds -> statusTop + 39.dp
                        else -> 86.dp
                    },
                    bottom = when {
                        zoomToFill && !infoOpen -> 0.dp
                        fillBounds -> navBottom + 78.dp
                        else -> 110.dp
                    }
                )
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
                    item.video && pagerState.settledPage == page -> VideoPlayer(item, autoplayMotion, loopVideo, videoMuted, fillBounds = !zoomToFill && !infoOpen && item.tallPortrait(), scrolling = pagerState.isScrollInProgress && kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.02f, onReady = { videoView = it }, onRelease = { if (videoView == it) videoView = null }, onHdrChanged = { hdr -> if (item.uri == currentItem.uri) currentVideoHdr = hdr })
                    item.video -> ThumbImage(
                        item = item,
                        sizePx = 720,
                        contentDescription = item.name,
                        contentScale = if (!zoomToFill && !infoOpen && item.tallPortrait()) ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> ZoomableImage(
                        item, zoomToFill,
                        fillBounds = !zoomToFill && !infoOpen && item.tallPortrait(),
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
                        },
                        onLongPress = {
                            if (pagerState.currentPage == page) startHoldCheck(item)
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
                            .liquidGlass(CircleShape, tintAlpha = 0.28f, pressEffect = true)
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
                            targetState = showLocationInPill && !displayPlaceName.isNullOrBlank(),
                            animationSpec = tween(400),
                            label = "datePillLocationTime",
                            modifier = Modifier.fillMaxWidth()
                        ) { locationPhase ->
                            if (locationPhase) {
                                LocationMarqueeText(
                                    text = displayPlaceName.orEmpty(),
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
                            .liquidGlass(CircleShape, tintAlpha = 0.28f, pressEffect = true)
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
                                ) { _, amount -> totalDrag += amount }
                            }
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 26.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1C1C1E), RoundedCornerShape(20.dp))
                                .padding(horizontal = 17.dp, vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.padding(vertical = 13.dp)) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = SimpleDateFormat(
                                                "EEEE, d MMMM yyyy\n'at' HH.mm",
                                                Locale.US
                                            ).format(Date(currentItem.timestampSeconds * 1000)),
                                            color = Color.White,
                                            fontSize = 16.sp,
                                            lineHeight = 21.sp
                                        )
                                        Text(
                                            text = displayMolaName(currentItem.name),
                                            color = Color(0xFF98989F),
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = if (adjustOpen) "Done" else "Adjust",
                                        color = Color(0xFF0A84FF),
                                        fontSize = 15.sp,
                                        modifier = Modifier
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                if (adjustOpen) {
                                                    adjustOpen = false
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) {
                                                            runCatching {
                                                                val calendar = Calendar.getInstance().apply {
                                                                    set(
                                                                        yearText.toIntOrNull()
                                                                            ?: initialCalendar.get(Calendar.YEAR),
                                                                        ((monthText.toIntOrNull() ?: 1) - 1)
                                                                            .coerceIn(0, 11),
                                                                        (dayText.toIntOrNull() ?: 1)
                                                                            .coerceIn(1, 31),
                                                                        (hourText.toIntOrNull() ?: 0)
                                                                            .coerceIn(0, 23),
                                                                        (minuteText.toIntOrNull() ?: 0)
                                                                            .coerceIn(0, 59),
                                                                        0
                                                                    )
                                                                }
                                                                val values = ContentValues().apply {
                                                                    put(
                                                                        MediaStore.MediaColumns.DATE_TAKEN,
                                                                        calendar.timeInMillis
                                                                    )
                                                                    put(
                                                                        MediaStore.MediaColumns.DATE_MODIFIED,
                                                                        calendar.timeInMillis / 1000
                                                                    )
                                                                }
                                                                context.contentResolver.update(
                                                                    currentItem.uri,
                                                                    values,
                                                                    null,
                                                                    null
                                                                )
                                                            }
                                                        }
                                                    }
                                                } else {
                                                    adjustOpen = true
                                                }
                                            }
                                            .padding(start = 10.dp, top = 3.dp, bottom = 3.dp)
                                    )
                                }
                                if (adjustOpen) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        listOf(
                                            Triple("Day", dayText, 2),
                                            Triple("Month", monthText, 2),
                                            Triple("Year", yearText, 4),
                                            Triple("Hour", hourText, 2),
                                            Triple("Minute", minuteText, 2)
                                        ).forEachIndexed { index, (label, textValue, maxLength) ->
                                            Column(
                                                modifier = Modifier.weight(
                                                    if (index == 2) 1.5f else 1f
                                                ),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(44.dp)
                                                        .background(
                                                            Color(0xFF2C2C2E),
                                                            RoundedCornerShape(12.dp)
                                                        )
                                                        .padding(horizontal = 6.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    BasicTextField(
                                                        value = textValue,
                                                        onValueChange = { value ->
                                                            val clean = value.filter { it.isDigit() }
                                                                .take(maxLength)
                                                            when (index) {
                                                                0 -> dayText = clean
                                                                1 -> monthText = clean
                                                                2 -> yearText = clean
                                                                3 -> hourText = clean
                                                                else -> minuteText = clean
                                                            }
                                                        },
                                                        textStyle = TextStyle(
                                                            color = Color.White,
                                                            fontSize = 15.sp,
                                                            textAlign = TextAlign.Center
                                                        ),
                                                        keyboardOptions = KeyboardOptions(
                                                            keyboardType = KeyboardType.Number
                                                        ),
                                                        singleLine = true,
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(5.dp))
                                                Text(
                                                    text = label,
                                                    color = Color(0xFF98989F),
                                                    fontSize = 12.sp
                                                )
                                            }
                                            if (index == 2) {
                                                Text(
                                                    text = "•",
                                                    color = Color.White,
                                                    fontSize = 16.sp
                                                )
                                            }
                                            if (index == 3) {
                                                Text(
                                                    text = ":",
                                                    color = Color.White,
                                                    fontSize = 16.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(Color(0xFF545458).copy(alpha = 0.45f))
                            )
                            Row(
                                modifier = Modifier.padding(vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = details.device,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .background(
                                            Color(0xFF2C2C2E),
                                            RoundedCornerShape(7.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = when (
                                            details.mimeType.substringAfter('/')
                                                .lowercase(Locale.US)
                                        ) {
                                            "jpeg" -> "JPEG"
                                            "quicktime" -> "MOV"
                                            "" -> if (currentItem.video) "VIDEO" else "PHOTO"
                                            else -> details.mimeType.substringAfter('/')
                                                .uppercase(Locale.US)
                                        },
                                        color = Color(0xFFD8D8DC),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(Color(0xFF545458).copy(alpha = 0.45f))
                            )
                            Column(modifier = Modifier.padding(vertical = 13.dp)) {
                                Text(
                                    text = details.camera,
                                    color = Color(0xFF98989F),
                                    fontSize = 14.5.sp,
                                    lineHeight = 21.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        if (currentItem.video) {
                                            val seconds = (currentItem.durationMs / 1000L)
                                                .coerceAtLeast(0L)
                                            append(
                                                String.format(
                                                    Locale.US,
                                                    "%d:%02d",
                                                    seconds / 60L,
                                                    seconds % 60L
                                                )
                                            )
                                        } else if (details.widthPx > 0 && details.heightPx > 0) {
                                            append(
                                                String.format(
                                                    Locale.US,
                                                    "%.1f MP",
                                                    details.widthPx.toDouble() *
                                                        details.heightPx.toDouble() / 1000000.0
                                                )
                                            )
                                        }
                                        if (details.widthPx > 0 && details.heightPx > 0) {
                                            if (isNotEmpty()) append(" • ")
                                            append("${details.widthPx} × ${details.heightPx}")
                                        }
                                        if (details.sizeBytes > 0L) {
                                            if (isNotEmpty()) append(" • ")
                                            append(
                                                if (details.sizeBytes >= 1048576L) {
                                                    String.format(
                                                        Locale.US,
                                                        "%.1f MB",
                                                        details.sizeBytes / 1048576.0
                                                    )
                                                } else {
                                                    String.format(
                                                        Locale.US,
                                                        "%.0f KB",
                                                        details.sizeBytes / 1024.0
                                                    )
                                                }
                                            )
                                        }
                                        if (isEmpty()) append("-")
                                    },
                                    color = Color(0xFF98989F),
                                    fontSize = 14.5.sp,
                                    lineHeight = 21.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(Color(0xFF545458).copy(alpha = 0.45f))
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                details.values.take(5).forEachIndexed { index, value ->
                                    if (index > 0) {
                                        Box(
                                            modifier = Modifier
                                                .width(0.5.dp)
                                                .height(20.dp)
                                                .background(
                                                    Color(0xFF545458).copy(alpha = 0.45f)
                                                )
                                        )
                                    }
                                    Text(
                                        text = value,
                                        color = Color(0xFF98989F),
                                        fontSize = 15.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 2.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(51.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF1C1C1E))
                                .clickable(
                                    interactionSource = remember {
                                        MutableInteractionSource()
                                    },
                                    indication = null
                                ) { locationPickerOpen = true }
                                .padding(
                                    start = 19.dp,
                                    end = if (manualLocationPoint != null ||
                                        infoLocationText.isNotBlank()
                                    ) {
                                        8.dp
                                    } else {
                                        19.dp
                                    }
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MapIcon(Color(0xFF0A84FF), Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = if (displayLocationPoint != null ||
                                    infoLocationText.isNotBlank()
                                ) {
                                    "Adjust Location"
                                } else {
                                    "Add Location..."
                                },
                                color = Color(0xFF0A84FF),
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (manualLocationPoint != null ||
                                infoLocationText.isNotBlank()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clickable(
                                            interactionSource = remember {
                                                MutableInteractionSource()
                                            },
                                            indication = null
                                        ) {
                                            infoLocationText = ""
                                            resolveInfoLocation("")
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "×",
                                        color = Color(0xFF98989F),
                                        fontSize = 22.sp
                                    )
                                }
                            }
                        }
                        locationStatus?.let { status ->
                            Text(
                                text = status,
                                color = if (locationStatusError) {
                                    Color(0xFFFF453A)
                                } else {
                                    Color(0xFF98989F)
                                },
                                fontSize = 13.sp,
                                modifier = Modifier.padding(start = 19.dp, top = 8.dp)
                            )
                        }
                        displayLocationPoint?.let { point ->
                            Spacer(modifier = Modifier.height(14.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Color(0xFF1C1C1E),
                                        RoundedCornerShape(20.dp)
                                    )
                                    .padding(horizontal = 17.dp, vertical = 13.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    MapIcon(Color(0xFF0A84FF), Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = displayPlaceName ?: "Location",
                                            color = Color.White,
                                            fontSize = 16.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "%.6f, %.6f",
                                                point.first,
                                                point.second
                                            ),
                                            color = Color(0xFF98989F),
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
                                        .clickable(
                                            interactionSource = remember {
                                                MutableInteractionSource()
                                            },
                                            indication = null
                                        ) {
                                            val label = Uri.encode(
                                                displayPlaceName ?: "Photo location"
                                            )
                                            val geoUri = Uri.parse(
                                                "geo:" + point.first + "," + point.second +
                                                    "?q=" + point.first + "," + point.second +
                                                    "(" + label + ")"
                                            )
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, geoUri)
                                                )
                                            }
                                        }
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        drawRect(Color(0xFF1E2B26))
                                        val road = Color(0xFF3A4A42)
                                        val roadLight = Color(0xFF54655B)
                                        val river = Color(0xFF1D4E5F)
                                        drawLine(
                                            river,
                                            Offset(-size.width * 0.1f, size.height * 0.85f),
                                            Offset(size.width * 0.45f, size.height * 0.55f),
                                            size.height * 0.16f
                                        )
                                        drawLine(
                                            river,
                                            Offset(size.width * 0.45f, size.height * 0.55f),
                                            Offset(size.width * 1.1f, size.height * 0.7f),
                                            size.height * 0.16f
                                        )
                                        for (i in 0..4) {
                                            val y = size.height * (0.12f + i * 0.2f)
                                            drawLine(
                                                road,
                                                Offset(0f, y),
                                                Offset(size.width, y - size.height * 0.08f),
                                                7f
                                            )
                                            val x = size.width * (0.08f + i * 0.22f)
                                            drawLine(
                                                road,
                                                Offset(x, 0f),
                                                Offset(x + size.width * 0.06f, size.height),
                                                7f
                                            )
                                        }
                                        drawLine(
                                            roadLight,
                                            Offset(0f, size.height * 0.62f),
                                            Offset(size.width, size.height * 0.3f),
                                            12f
                                        )
                                        drawLine(
                                            roadLight,
                                            Offset(size.width * 0.3f, 0f),
                                            Offset(size.width * 0.62f, size.height),
                                            12f
                                        )
                                        drawCircle(
                                            Color.White.copy(alpha = 0.14f),
                                            size.height * 0.3f,
                                            center
                                        )
                                        drawCircle(
                                            Color.White.copy(alpha = 0.1f),
                                            size.height * 0.2f,
                                            center
                                        )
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
                                        Text(
                                            text = "Open in Maps",
                                            color = Color.White,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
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
                            .liquidGlass(CircleShape, tintAlpha = 0.28f, pressEffect = true)
                            .border(0.5.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                val target = currentItem
                                scope.launch {
                                    val preparedUri = runCatching {
                                        prepareShareUris(context, listOf(target.uri))
                                    }.getOrNull()?.firstOrNull() ?: return@launch
                                    recordRecentMedia(
                                        context,
                                        RECENTLY_SHARED_KEY,
                                        listOf(target.uri)
                                    )
                                    onRecentMediaChanged()
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = if (target.video) "video/*" else "image/*"
                                        putExtra(Intent.EXTRA_STREAM, preparedUri)
                                        clipData = ClipData.newUri(
                                            context.contentResolver,
                                            "Share",
                                            preparedUri
                                        )
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(intent, "Share")
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        ShareIcon(Color.White, Modifier.size(22.dp))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .height(54.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.28f, pressEffect = true)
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
                            .liquidGlass(CircleShape, tintAlpha = 0.28f, pressEffect = true)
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
                        ) {
                            ellipsisMenuOpen = false
                            addToSubmenuOpen = false
                            wallpaperSubmenuOpen = false
                            adjustInfoSubmenuOpen = false
                        }
                )
            }
            AnimatedVisibility(
                visible = ellipsisMenuOpen,
                enter = fadeIn(tween(220)),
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
                                                            if (details.mimeType.isNotBlank()) put(MediaStore.MediaColumns.MIME_TYPE, details.mimeType)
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
                    if (showRatingControls) {
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                    MenuRow(
                        if (currentRating > 0) "Rating · $currentRating" else "Rating",
                        false,
                        icon = {
                            StarIcon(
                                color = if (currentRating > 0) {
                                    Color(0xFFFFC107)
                                } else {
                                    Color.White
                                },
                                modifier = Modifier.size(19.dp),
                                filled = currentRating > 0
                            )
                        }
                    ) {
                        chromeVisible = true
                        ratingPopupOpen = true
                    }
                    }
                    if (currentItem.video) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Set Live Wallpaper", false, panah = true, icon = {
                            PlayIcon(Color.White, Modifier.size(19.dp))
                        }) { wallpaperSubmenuOpen = true }
                    }
                    if (!currentItem.video) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Set as Wallpaper", false, panah = true, icon = {
                            LibraryIcon(Color.White, Modifier.size(19.dp))
                        }) { wallpaperSubmenuOpen = true }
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
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Check QR Code", false, icon = {
                            QrCodeIcon(Color.White, Modifier.size(19.dp))
                        }) {
                            ellipsisMenuOpen = false
                            startQrCheck(currentItem)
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
                    if (currentItem.video) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                        MenuRow("Save Frame as Photo", false, icon = {
                            LibraryIcon(Color.White, Modifier.size(19.dp))
                        }) {
                            ellipsisMenuOpen = false
                            saveFrameStartMs = videoPositionMs.toLong()
                            saveFrameItem = currentItem
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.18f)))
                    MenuRow("Add To", false, panah = true, icon = {
                        LibraryIcon(Color.White, Modifier.size(19.dp))
                    }) { addToSubmenuOpen = true }
                    MenuRow("Adjust Info", false, panah = true, icon = {
                        InfoIcon(Color.White, Modifier.size(19.dp))
                    }) { adjustInfoSubmenuOpen = true }
                }
            }

            if (wallpaperSubmenuOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { wallpaperSubmenuOpen = false }
                )
            }
            AnimatedVisibility(
                visible = wallpaperSubmenuOpen,
                enter = scaleIn(animationSpec = tween(260, easing = FastOutSlowInEasing), initialScale = 0.86f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeIn(tween(220)),
                exit = scaleOut(animationSpec = tween(190, easing = FastOutSlowInEasing), targetScale = 0.90f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 260.dp, end = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(300.dp)
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false, tintAlpha = 0.55f, blurDp = 18f)
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(14.dp)
                ) {
                    if (currentItem.video) {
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
                    } else {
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
                }
            }
            if (addToSubmenuOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { addToSubmenuOpen = false }
                )
            }
            AnimatedVisibility(
                visible = addToSubmenuOpen,
                enter = scaleIn(animationSpec = tween(260, easing = FastOutSlowInEasing), initialScale = 0.86f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeIn(tween(220)),
                exit = scaleOut(animationSpec = tween(190, easing = FastOutSlowInEasing), targetScale = 0.90f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 420.dp, end = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(300.dp)
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState())
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false, tintAlpha = 0.55f, blurDp = 18f)
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(14.dp)
                ) {
                    items.map { it.album }.distinct().filter { it.isNotBlank() }.take(6)
                        .forEach { targetAlbum ->
                            MenuRow(targetAlbum, false) {
                                addToSubmenuOpen = false
                                ellipsisMenuOpen = false
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            val collectionUri = if (currentItem.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                                            val values = ContentValues().apply {
                                                put(MediaStore.MediaColumns.DISPLAY_NAME, currentItem.name)
                                                if (details.mimeType.isNotBlank()) put(MediaStore.MediaColumns.MIME_TYPE, details.mimeType)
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
            }

            if (adjustInfoSubmenuOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { adjustInfoSubmenuOpen = false }
                )
            }
            AnimatedVisibility(
                visible = adjustInfoSubmenuOpen,
                enter = scaleIn(animationSpec = tween(260, easing = FastOutSlowInEasing), initialScale = 0.86f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeIn(tween(220)),
                exit = scaleOut(animationSpec = tween(190, easing = FastOutSlowInEasing), targetScale = 0.90f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 430.dp, end = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .width(300.dp)
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false, tintAlpha = 0.55f, blurDp = 18f)
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(14.dp)
                ) {
                    MenuRow("Adjust Date & Time", false, icon = {
                        InfoIcon(Color.White, Modifier.size(19.dp))
                    }) {
                        adjustInfoSubmenuOpen = false
                        ellipsisMenuOpen = false
                        infoOpen = true
                        adjustOpen = true
                    }
                    MenuRow("Adjust Location", false, icon = {
                        MapIcon(Color.White, Modifier.size(19.dp))
                    }) {
                        adjustInfoSubmenuOpen = false
                        ellipsisMenuOpen = false
                        locationPickerOpen = true
                    }
                }
            }
            if (ratingPopupOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { ratingPopupOpen = false }
                )
            }
            AnimatedVisibility(
                visible = ratingPopupOpen,
                enter = scaleIn(animationSpec = tween(260, easing = FastOutSlowInEasing), initialScale = 0.86f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeIn(tween(220)),
                exit = scaleOut(animationSpec = tween(190, easing = FastOutSlowInEasing), targetScale = 0.90f, transformOrigin = TransformOrigin(0.92f, 0.03f)) + fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 132.dp, end = 16.dp)
            ) {
                    Column(
                        modifier = Modifier
                            .width(300.dp)
                            .liquidGlass(
                                RoundedCornerShape(28.dp),
                                useLens = false,
                                tintAlpha = 0.52f,
                                brightness = -0.12f
                            )
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.22f),
                                RoundedCornerShape(28.dp)
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                            .padding(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Rating",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { ratingPopupOpen = false },
                                contentAlignment = Alignment.Center
                            ) {
                                CloseIcon(Color.White, Modifier.size(16.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = displayMolaName(currentItem.name),
                            color = Color(0xFFC7C7CC),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Choose a star rating for this ${if (currentItem.video) "video" else "photo"}. Your rating is saved on this device.",
                            color = Color(0xFFC7C7CC),
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            (1..5).forEach { rating ->
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { setCurrentRating(rating) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    StarIcon(
                                        color = if (rating <= currentRating) {
                                            Color(0xFFFFC107)
                                        } else {
                                            Color(0xFF8E8E93)
                                        },
                                        modifier = Modifier.size(38.dp),
                                        filled = rating <= currentRating
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (currentRating > 0) {
                                        Color(0xFFFF6B61).copy(alpha = 0.16f)
                                    } else {
                                        Color.White.copy(alpha = 0.08f)
                                    }
                                )
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    enabled = currentRating > 0
                                ) { setCurrentRating(0) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Remove Rating",
                                color = if (currentRating > 0) {
                                    Color(0xFFFF6B61)
                                } else {
                                    Color(0xFF8E8E93)
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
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
            if (holdChecking) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 112.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .liquidGlass(
                                RoundedCornerShape(999.dp),
                                useLens = false,
                                tintAlpha = 0.45f,
                                blurDp = 6f
                            )
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = "Checking...",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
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
            if (checkingQrCode || qrCodeResults != null) {
                QrCodePopup(
                    checking = checkingQrCode,
                    results = qrCodeResults,
                    onDismiss = {
                        checkingQrCode = false
                        qrCodeResults = null
                        qrCodeItemUri = null
                    }
                )
            }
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
            if (locationPickerOpen) {
                LocationMapPicker(
                    initialPoint = displayLocationPoint,
                    initialName = displayPlaceName.orEmpty(),
                    onDismiss = { locationPickerOpen = false },
                    onSetLocation = { point, name ->
                        locationResolveJob?.cancel()
                        manualLocationPoint = point
                        infoLocationText = name
                        locationStatus = "Location saved"
                        locationStatusError = false
                        saveInfoMetadata(location = name, point = point)
                        locationPickerOpen = false
                    }
                )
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
        val pinnedSaveFrameItem = saveFrameItem
        if (pinnedSaveFrameItem != null) {
            key(pinnedSaveFrameItem.uri) {
                SaveFramePage(
                    item = pinnedSaveFrameItem,
                    startMs = saveFrameStartMs,
                    onCancel = {
                        saveFrameItem = null
                        backdropGeneration++
                    },
                    onSaved = { count ->
                        saveFrameItem = null
                        backdropGeneration++
                        personNameNotice = if (count == 1) {
                            "Frame saved as photo"
                        } else {
                            "$count frames saved as photos"
                        }
                    }
                )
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
    fillBounds: Boolean = false,
    editState: EditState = EditState(),
    isCurrent: Boolean = false,
    shouldDecode: Boolean = false,
    onHdrState: (Boolean, Boolean) -> Unit = { _, _ -> },
    onPagerLockChange: (Boolean) -> Unit = {},
    onLongPress: () -> Unit = {}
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
    val hapticFeedback = LocalHapticFeedback.current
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
        val fitScale = if (fillBounds) {
            maxOf(boxSize.width / imageWidth, boxSize.height / imageHeight)
        } else {
            minOf(boxSize.width / imageWidth, boxSize.height / imageHeight)
        }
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
        val fitScale = if (fillBounds) {
            maxOf(boxSize.width.toFloat() / orientedWidth, boxSize.height.toFloat() / orientedHeight)
        } else {
            minOf(boxSize.width.toFloat() / orientedWidth, boxSize.height.toFloat() / orientedHeight)
        }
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
            .pointerInput(isCurrent) {
                awaitPointerEventScope {
                    var holdPointerId: PointerId? = null
                    var holdStartPosition = Offset.Zero
                    var holdStartTimeMs = 0L
                    var holdFired = false
                    val suppressedPointerIds = mutableSetOf<PointerId>()
                    while (true) {
                        val remainingMs = if (isCurrent && holdPointerId != null && !holdFired) {
                            holdStartTimeMs + viewConfiguration.longPressTimeoutMillis -
                                SystemClock.uptimeMillis()
                        } else {
                            null
                        }
                        val event = if (remainingMs != null) {
                            withTimeoutOrNull(remainingMs.coerceAtLeast(1L)) {
                                awaitPointerEvent(PointerEventPass.Initial)
                            }
                        } else {
                            awaitPointerEvent(PointerEventPass.Initial)
                        }
                        if (event == null) {
                            if (isCurrent && holdPointerId != null && !holdFired) {
                                holdFired = true
                                hapticFeedback.performHapticFeedback(
                                    HapticFeedbackType.LongPress
                                )
                                onLongPress()
                            }
                            continue
                        }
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
                        suppressedPointerIds.removeAll { suppressedId ->
                            event.changes.any { it.id == suppressedId && !it.pressed }
                        }
                        if (!isCurrent) {
                            holdPointerId = null
                            holdFired = false
                            continue
                        }
                        val trackedId = holdPointerId
                        if (trackedId == null) {
                            if (pressed.size == 1 &&
                                pressed.first().id !in suppressedPointerIds
                            ) {
                                val change = pressed.first()
                                holdPointerId = change.id
                                holdStartPosition = change.position
                                holdStartTimeMs = change.uptimeMillis
                                holdFired = false
                            }
                        } else {
                            val tracked = event.changes.firstOrNull { it.id == trackedId }
                            if (holdFired) {
                                tracked?.consume()
                                if (tracked == null || !tracked.pressed) {
                                    holdPointerId = null
                                    holdFired = false
                                }
                            } else if (pressed.size != 1 || tracked == null || !tracked.pressed) {
                                if (pressed.size > 1) {
                                    suppressedPointerIds.addAll(pressed.map { it.id })
                                }
                                holdPointerId = null
                            } else if ((tracked.position - holdStartPosition).getDistance() >
                                viewConfiguration.touchSlop
                            ) {
                                suppressedPointerIds.add(trackedId)
                                holdPointerId = null
                            }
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
                        contentScale = if (fillBounds) ContentScale.Crop else ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        colorFilter = colorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    ThumbImage(
                        item = item,
                        sizePx = 720,
                        contentDescription = item.name,
                        contentScale = if (fillBounds) ContentScale.Crop else ContentScale.Fit,
                        colorFilter = colorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = item.name,
                    contentScale = if (fillBounds) ContentScale.Crop else ContentScale.Fit,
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
                val fitScale = if (fillBounds) {
                    maxOf(boxSize.width.toFloat() / tileOrientedWidth, boxSize.height.toFloat() / tileOrientedHeight)
                } else {
                    minOf(boxSize.width.toFloat() / tileOrientedWidth, boxSize.height.toFloat() / tileOrientedHeight)
                }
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
fun VideoPlayer(item: MediaItem, autoplayMotion: Boolean, loopVideo: Boolean, muted: Boolean, fillBounds: Boolean = false, scrolling: Boolean, onReady: (VideoController) -> Unit, onRelease: (VideoController) -> Unit, onHdrChanged: (Boolean) -> Unit = {}) {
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
    VideoPlayerReady(item, probe, autoplayMotion, loopVideo, muted, fillBounds, scrolling, onReady, onRelease, onHdrChanged)
}

@Composable
private fun VideoPlayerReady(item: MediaItem, probe: VideoProbe, autoplayMotion: Boolean, loopVideo: Boolean, muted: Boolean, fillBounds: Boolean, scrolling: Boolean, onReady: (VideoController) -> Unit, onRelease: (VideoController) -> Unit, onHdrChanged: (Boolean) -> Unit = {}) {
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
    Box(
        modifier = Modifier.fillMaxSize().then(if (fillBounds) Modifier.clipToBounds() else Modifier),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ratio = if (probe.width > 0 && probe.height > 0) {
                probe.width.toFloat() / probe.height.toFloat()
            } else if (item.widthPx > 0 && item.heightPx > 0) {
                item.widthPx.toFloat() / item.heightPx.toFloat()
            } else 16f / 9f
            val boxRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else ratio
            val fillSurface = fillBounds && !probe.hdr
            val surfaceWidth = when {
                fillSurface -> maxWidth
                ratio > boxRatio -> maxWidth
                else -> maxHeight * ratio
            }
            val surfaceHeight = when {
                fillSurface -> maxWidth / ratio
                ratio > boxRatio -> maxWidth / ratio
                else -> maxHeight
            }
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
                contentScale = if (fillBounds) ContentScale.Crop else ContentScale.Fit,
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
