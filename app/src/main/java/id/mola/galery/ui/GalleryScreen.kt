package id.mola.galery.ui

import android.Manifest
import coil3.request.crossfade
import coil3.request.ImageRequest
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.derivedStateOf
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.DisposableEffect
import android.os.Looper
import android.os.Handler
import android.database.ContentObserver
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.PointerEventPass as PointerPass
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import java.io.File
import id.mola.galery.data.AiEraserModel
import id.mola.galery.data.FeatureModel
import id.mola.galery.data.StabilizerModel
import id.mola.galery.data.IndexingModel
import id.mola.galery.data.isMolaLighterEnhanceEnabled
import id.mola.galery.data.isMolaLighterEraserEnabled
import id.mola.galery.data.isMolaLighterIndexEnabled
import id.mola.galery.data.isMolaLighterStabilizerEnabled
import id.mola.galery.data.isOptionalModelDownloadDisabled
import id.mola.galery.data.setMolaLighterEnhanceEnabled
import id.mola.galery.data.setMolaLighterEraserEnabled
import id.mola.galery.data.setMolaLighterIndexEnabled
import id.mola.galery.data.setMolaLighterStabilizerEnabled
import id.mola.galery.data.ComputeBackend
import id.mola.galery.data.ModelTier
import id.mola.galery.data.OptionalModelPack
import id.mola.galery.data.deleteMediaDirectly
import id.mola.galery.data.loadMedia
import id.mola.galery.data.gridThumbSize
import id.mola.galery.data.loadMediaFirst
import id.mola.galery.data.ThumbnailWorker
import id.mola.galery.data.ViewerCacheWorker
import id.mola.galery.data.loadMediaRatings
import id.mola.galery.data.saveMediaRatings
import id.mola.galery.data.MediaInfoMetadata
import id.mola.galery.data.loadMediaInfoMetadata
import id.mola.galery.data.RECENTLY_SHARED_KEY
import id.mola.galery.data.RECENTLY_VIEWED_KEY
import id.mola.galery.data.loadRecentMediaUris
import id.mola.galery.data.recordRecentMedia
import id.mola.galery.data.prepareShareUris
import id.mola.galery.data.prefetchThumbnails
import id.mola.galery.data.ViewerImageCache
import id.mola.galery.data.loadTrash
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.data.MolaVault
import id.mola.galery.data.canManageMedia
import id.mola.galery.data.moveToMolaTrash
import id.mola.galery.data.restoreFromMolaTrash
import id.mola.galery.data.specificMediaStoreUris
import id.mola.galery.data.hideMedia
import id.mola.galery.data.unhideMedia
import id.mola.galery.data.isMolaHideName
import id.mola.galery.data.displayMolaName
import id.mola.galery.data.distinctMolaPlainItems
import id.mola.galery.data.loadCachedInsights
import id.mola.galery.data.hasIndexedMediaItems
import id.mola.galery.data.loadSearchIndex
import id.mola.galery.data.loadDamagedUris
import id.mola.galery.data.loadPhotoAnalysis
import id.mola.galery.data.isLowQualityMedia
import id.mola.galery.data.PhotoAnalysis
import id.mola.galery.data.loadDuplicateGroups
import id.mola.galery.data.DuplicateGroup
import id.mola.galery.data.SearchIndexEntry
import id.mola.galery.data.buildSearchIndexEntry
import id.mola.galery.data.parseSearchQuery
import id.mola.galery.data.searchScore
import id.mola.galery.data.AppUpdateChecker
import id.mola.galery.data.IndexingWorker
import id.mola.galery.data.MediaInsightsState
import id.mola.galery.data.resetPeoplePetsData
import id.mola.galery.data.excludeFromPeople
import id.mola.galery.data.excludeFromPets
import id.mola.galery.data.excludeFromPersonGroup
import id.mola.galery.data.addToPeopleManual
import id.mola.galery.data.addToPetsManual
import id.mola.galery.data.moveToPersonGroup
import id.mola.galery.data.PersonGroup
import id.mola.galery.data.profileImageFile
import id.mola.galery.data.extractProfileFaceEmbedding
import id.mola.galery.data.saveProfileFaceEmbedding
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import id.mola.galery.data.MediaInsights
import id.mola.galery.data.rankFeatured
import id.mola.galery.data.rankWallpaper
import id.mola.galery.data.groupTrips
import androidx.work.WorkInfo
import androidx.work.WorkManager
import android.util.Log
import android.provider.Settings
import java.util.Calendar
import id.mola.galery.model.MediaItem
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.MolaGlass
import id.mola.galery.ui.glass.LiquidSwitch
import id.mola.galery.ui.glass.rememberGlassBackdrop
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberSolidGlassBackdrop
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.LiquidBottomTab
import id.mola.galery.ui.glass.LiquidBottomTabs
import id.mola.galery.ui.glass.backdrop.Backdrop
import id.mola.galery.ui.glass.backdrop.backdrops.rememberCombinedBackdrop
import id.mola.galery.util.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class CollectionsData(
    val peopleItems: List<MediaItem>,
    val petItems: List<MediaItem>,
    val tripItems: List<MediaItem>,
    val featuredRanked: List<MediaItem>,
    val wallpaperRanked: List<MediaItem>,
    val memorySelection: Pair<String, List<MediaItem>>,
    val peopleByUri: Map<String, MediaItem> = emptyMap()
)

private data class CollectionsDerived(
    val albumList: List<Map.Entry<String, List<MediaItem>>> = emptyList(),
    val recentlySharedItems: List<MediaItem> = emptyList(),
    val recentlyViewedItems: List<MediaItem> = emptyList(),
    val recentDayItems: List<MediaItem> = emptyList(),
    val photoItems: List<MediaItem> = emptyList(),
    val videoItems: List<MediaItem> = emptyList(),
    val screenshotItems: List<MediaItem> = emptyList(),
    val pinnedCovers: Map<String, MediaItem?> = emptyMap()
)

private sealed interface LibraryGridEntry {
    data class DateHeader(
        val key: String,
        val title: String,
        val count: Int,
        val yearMode: Boolean
    ) : LibraryGridEntry

    data class Media(
        val item: MediaItem,
        val index: Int
    ) : LibraryGridEntry
}

private data class LayoutMetrics(
    val headerTop: Dp,
    val headerContentHeight: Dp,
    val collectionsHeaderContentHeight: Dp,
    val gridTop: Dp,
    val searchGridTop: Dp,
    val collectionsTop: Dp,
    val sectionTop: Dp,
    val bottomContent: Dp
)

@Composable
private fun rememberLayoutMetrics(): LayoutMetrics {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val statusTop = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
    val navigationBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    val headerTop = if (statusTop > 24.dp) statusTop else 24.dp
    val headerContentHeight = (54f * density.fontScale).dp.coerceAtLeast(54.dp)
    val collectionsHeaderContentHeight = (44f * density.fontScale).dp.coerceAtLeast(44.dp)
    val gridTop = headerTop + 8.dp + headerContentHeight + 13.dp
    return LayoutMetrics(
        headerTop = headerTop,
        headerContentHeight = headerContentHeight,
        collectionsHeaderContentHeight = collectionsHeaderContentHeight,
        gridTop = gridTop,
        searchGridTop = gridTop + 64.dp,
        collectionsTop = headerTop + 8.dp + collectionsHeaderContentHeight + 13.dp,
        sectionTop = statusTop + 6.dp + collectionsHeaderContentHeight + 12.dp,
        bottomContent = navigationBottom + 14.dp + 53.dp + 16.dp
    )
}

private fun Modifier.hiddenPageLayout(hidden: Boolean): Modifier =
    if (!hidden) {
        this
    } else {
        layout { measurable, _ ->
            val placeable = measurable.measure(Constraints.fixed(0, 0))
            layout(0, 0) { placeable.place(0, 0) }
        }
    }

private val monthNames = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
)
private val fullMonthNames = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
)
private val CardColor: Color get() = AppTheme.card
private val GrayColor: Color get() = AppTheme.secondary
private val BlueColor = Color(0xFF409CFF)
private val CyanColor = Color(0xFF4CC3FF)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MolaScreen() {
    val context = LocalContext.current
    val layoutMetrics = rememberLayoutMetrics()
    val requiredPermissions = remember {
        when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS
            )
            else -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.ACCESS_MEDIA_LOCATION
            )
        }
    }
    fun mediaPermissionGranted(): Boolean = listOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        Manifest.permission.READ_EXTERNAL_STORAGE
    ).any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var hasPermission by remember { mutableStateOf(mediaPermissionGranted()) }
    var permissionDenied by remember { mutableStateOf(false) }
    var locationPermissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_MEDIA_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        locationPermissionGranted = granted
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasPermission = mediaPermissionGranted()
        permissionDenied = !hasPermission
        locationPermissionGranted = Build.VERSION.SDK_INT < 29 ||
            result[Manifest.permission.ACCESS_MEDIA_LOCATION] == true ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_MEDIA_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }
    val updateInfo by AppUpdateChecker.available.collectAsState()
    val whatsNewInfo by AppUpdateChecker.whatsNew.collectAsState()
    val updateDownloadState by AppUpdateChecker.download.collectAsState()
    var updateDismissed by remember { mutableStateOf(false) }
    val updateScope = rememberCoroutineScope()
    val updateLifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            delay(30000)
            AppUpdateChecker.check(context)
        }
    }
    DisposableEffect(updateLifecycleOwner, hasPermission) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (hasPermission) {
                        updateScope.launch {
                            delay(30000)
                            AppUpdateChecker.check(context)
                        }
                    }
                }
                Lifecycle.Event.ON_STOP -> updateDismissed = false
                else -> Unit
            }
        }
        updateLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { updateLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var allItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var fullMediaLoaded by remember { mutableStateOf(false) }
    var reloadToken by remember { mutableIntStateOf(0) }
    var openedIndex by remember { mutableStateOf<Int?>(null) }
    var openedItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var contextItem by remember { mutableStateOf<MediaItem?>(null) }
    var albumMenuName by remember { mutableStateOf<String?>(null) }
    var albumMenuCover by remember { mutableStateOf<MediaItem?>(null) }
    var albumMenuCount by remember { mutableIntStateOf(0) }
    var albumMenuCanReindex by remember { mutableStateOf(false) }
    var contextWallpaperOpen by remember { mutableStateOf(false) }
    var saveFrameItem by remember { mutableStateOf<MediaItem?>(null) }
    var contextPeopleOpen by remember { mutableStateOf(false) }
    var contextMovePersonOpen by remember { mutableStateOf(false) }
    var contextRatingOpen by remember { mutableStateOf(false) }
    var contextPeopleAnchor by remember { mutableStateOf<IntRect?>(null) }
    var contextMovePersonAnchor by remember { mutableStateOf<IntRect?>(null) }
    var contextWallpaperAnchor by remember { mutableStateOf<IntRect?>(null) }
    var contextRatingAnchor by remember { mutableStateOf<IntRect?>(null) }
    var inCollections by remember { mutableStateOf(false) }
    var collectionsDetail by remember { mutableStateOf(false) }
    var collectionsSectionPageOpen by remember { mutableStateOf(false) }
    var collectionsSectionPageReset by remember { mutableIntStateOf(0) }
    var collectionsSectionHeader by remember { mutableStateOf<CollectionSectionHeaderState?>(null) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var showSelectedOpen by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    var searchMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var debouncedSearchQuery by remember { mutableStateOf("") }
    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            debouncedSearchQuery = searchQuery
        } else {
            delay(220)
            debouncedSearchQuery = searchQuery
        }
    }
    var searchSegment by remember { mutableIntStateOf(0) }
    var cachedOcrTexts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var cachedPlaceNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(searchMode) {
        if (searchMode && cachedOcrTexts.isEmpty() && cachedPlaceNames.isEmpty()) {
            val index = withContext(Dispatchers.IO) { loadSearchIndex(context) }
            cachedOcrTexts = index.first
            cachedPlaceNames = index.second
        }
    }
    var mediaTypeFilter by remember { mutableIntStateOf(0) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var selectMenuOpen by remember { mutableStateOf(false) }
    var selectRatingOpen by remember { mutableStateOf(false) }
    var selectPeopleOpen by remember { mutableStateOf(false) }
    var filterSubmenuAnchor by remember { mutableStateOf<IntRect?>(null) }
    var selectPeopleAnchor by remember { mutableStateOf<IntRect?>(null) }
    var selectMovePersonAnchor by remember { mutableStateOf<IntRect?>(null) }
    var selectRatingAnchor by remember { mutableStateOf<IntRect?>(null) }
    var selectMovePersonOpen by remember { mutableStateOf(false) }
    val preferences = remember { context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE) }
    var collectionsCardSize by remember { mutableIntStateOf(preferences.getInt("collections_size", 1)) }
    var fullHdr by remember { mutableStateOf(preferences.getBoolean("hdr", true)) }
    var zoomToFill by remember { mutableStateOf(preferences.getBoolean("zoom_to_fill", true)) }
    var featuredContent by remember { mutableStateOf(preferences.getBoolean("featured_content", true)) }
    var autoplayMotion by remember { mutableStateOf(preferences.getBoolean("autoplay_motion", true)) }
    var loopVideo by remember { mutableStateOf(preferences.getBoolean("loop_video", true)) }
    var showRatingControls by remember {
        mutableStateOf(preferences.getBoolean("show_rating_controls", false))
    }
    var mediaRatings by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var mediaInfoMetadata by remember { mutableStateOf<Map<String, MediaInfoMetadata>>(emptyMap()) }
    var recentlySharedUris by remember { mutableStateOf<List<String>>(emptyList()) }
    var recentlyViewedUris by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        delay(1500)
        val loaded = withContext(Dispatchers.IO) {
            listOf(
                loadMediaRatings(context),
                loadMediaInfoMetadata(context),
                loadRecentMediaUris(context, RECENTLY_SHARED_KEY),
                loadRecentMediaUris(context, RECENTLY_VIEWED_KEY)
            )
        }
        @Suppress("UNCHECKED_CAST")
        mediaRatings = loaded[0] as Map<String, Int>
        @Suppress("UNCHECKED_CAST")
        mediaInfoMetadata = loaded[1] as Map<String, MediaInfoMetadata>
        @Suppress("UNCHECKED_CAST")
        recentlySharedUris = loaded[2] as List<String>
        @Suppress("UNCHECKED_CAST")
        recentlyViewedUris = loaded[3] as List<String>
    }
    val shareScope = rememberCoroutineScope()
    fun shareMedia(uris: Collection<Uri>, mimeType: String = "*/*") {
        val originalUris = uris.toList()
        if (originalUris.isEmpty()) return
        shareScope.launch {
            val preparedUris = runCatching {
                prepareShareUris(context, originalUris)
            }.getOrNull() ?: return@launch
            if (preparedUris.isEmpty()) return@launch
            recentlySharedUris = recordRecentMedia(
                context,
                RECENTLY_SHARED_KEY,
                originalUris
            )
            val intent = Intent(
                if (preparedUris.size == 1) {
                    Intent.ACTION_SEND
                } else {
                    Intent.ACTION_SEND_MULTIPLE
                }
            ).apply {
                type = mimeType
                if (preparedUris.size == 1) {
                    putExtra(Intent.EXTRA_STREAM, preparedUris.first())
                } else {
                    putParcelableArrayListExtra(
                        Intent.EXTRA_STREAM,
                        ArrayList(preparedUris)
                    )
                }
                clipData = ClipData.newUri(
                    context.contentResolver,
                    "Share",
                    preparedUris.first()
                ).apply {
                    preparedUris.drop(1).forEach { uri ->
                        addItem(ClipData.Item(uri))
                    }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share"))
        }
    }
    var hideDamagedFiles by remember {
        mutableStateOf(preferences.getBoolean("hide_damaged_files", false))
    }
    var hideDuplicateFiles by remember {
        mutableStateOf(preferences.getBoolean("hide_duplicate_files", false))
    }
    var hideLowQualityMedia by remember {
        mutableStateOf(preferences.getBoolean("hide_low_quality_media", false))
    }
    var cachedDamagedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var cachedDuplicateGroups by remember { mutableStateOf<List<DuplicateGroup>>(emptyList()) }
    var lowQualityExcluded by remember {
        mutableStateOf(preferences.getStringSet("low_quality_excluded", emptySet())!!.toSet())
    }
    var damagedExcluded by remember {
        mutableStateOf(preferences.getStringSet("damaged_excluded", emptySet())!!.toSet())
    }
    var duplicatesExcluded by remember {
        mutableStateOf(preferences.getStringSet("duplicates_excluded", emptySet())!!.toSet())
    }
    var cachedAnalysis by remember { mutableStateOf<Map<String, PhotoAnalysis>>(emptyMap()) }
    var insightsFromScan by remember { mutableStateOf(false) }
    LaunchedEffect(fullMediaLoaded) {
        if (fullMediaLoaded) {
            cachedDamagedUris = withContext(Dispatchers.IO) { loadDamagedUris(context) }
            cachedAnalysis = withContext(Dispatchers.IO) { loadPhotoAnalysis(context) }
            cachedDuplicateGroups = withContext(Dispatchers.IO) { loadDuplicateGroups(context) }
        }
    }
    remember { AppTheme.mode = preferences.getInt("theme_mode", 0); true }
    AppTheme.systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    var favorites by remember {
        mutableStateOf(preferences.getStringSet("favorites", emptySet())!!.map { Uri.parse(it) }.toSet())
    }
    var hiddenUris by remember {
        val stored = preferences.getStringSet("hidden", emptySet())!!.map { canonicalMediaUri(it) }.toSet()
        preferences.edit().putStringSet("hidden", stored.map { it.toString() }.toSet()).apply()
        mutableStateOf(stored)
    }
    var showHidden by remember { mutableStateOf(false) }
    var showDuplicates by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var trashItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var insights by remember { mutableStateOf(id.mola.galery.data.MediaInsights()) }
    var peopleInsightsLoaded by remember { mutableStateOf(false) }
    var collectionsOpened by remember { mutableStateOf(false) }
    val insightsScope = rememberCoroutineScope()
    var cachedInsightsDeferred by remember {
        mutableStateOf<Deferred<id.mola.galery.data.MediaInsights>?>(null)
    }
    fun ensureCachedInsights(): Deferred<id.mola.galery.data.MediaInsights> {
        val running = cachedInsightsDeferred
        if (running != null && running.isActive) return running
        val deferred = insightsScope.async(Dispatchers.IO) { loadCachedInsights(context) }
        cachedInsightsDeferred = deferred
        return deferred
    }
    fun applyCachedInsights(cached: id.mola.galery.data.MediaInsights) {
        if (!peopleInsightsLoaded && !insightsFromScan && !insights.scanning) {
            insights = cached
            peopleInsightsLoaded = true
        }
    }
    LaunchedEffect(collectionsOpened) {
        if (!collectionsOpened || peopleInsightsLoaded) return@LaunchedEffect
        applyCachedInsights(ensureCachedInsights().await())
    }
    LaunchedEffect(selectMenuOpen) {
        if (!selectMenuOpen) {
            selectPeopleOpen = false
            selectMovePersonOpen = false
            return@LaunchedEffect
        }
        if (peopleInsightsLoaded) return@LaunchedEffect
        applyCachedInsights(ensureCachedInsights().await())
    }
    val sharedInsights by MediaInsightsState.state.collectAsState()
    LaunchedEffect(sharedInsights) {
        sharedInsights?.let {
            insights = it
            insightsFromScan = true
            peopleInsightsLoaded = true
        }
    }
    var workerIndexingPercent by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(collectionsOpened) {
        if (!collectionsOpened) return@LaunchedEffect
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkFlow("mola-indexing")
            .collect { infos ->
                val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
                val scanning = running?.progress?.getBoolean("scanning", false) == true
                workerIndexingPercent = if (scanning) {
                    running.progress.getFloat("progress", 0f).coerceIn(0f, 100f)
                } else {
                    null
                }
                Log.d(
                    "MolaInsights",
                    "workinfo states=" + infos.map { it.state } +
                        " scanning=" + scanning + " percent=" + workerIndexingPercent
                )
            }
    }
    var specialFilter by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableIntStateOf(0) }
    var ratingFilter by remember { mutableIntStateOf(0) }
    var dateFilter by remember { mutableIntStateOf(0) }
    var navCollapsed by remember { mutableStateOf(false) }
    var sortByAdded by remember { mutableStateOf(true) }
    var gridColumns by remember { mutableIntStateOf(preferences.getInt("grid_columns", 3).coerceIn(3, 15)) }
    val gridThumbPx = remember(gridColumns) {
        gridThumbSize(context.resources.displayMetrics.widthPixels, gridColumns)
    }
    var submenuMenu by remember { mutableIntStateOf(0) }
    var submenuIndex by remember { mutableIntStateOf(0) }
    var openSections by remember {
        mutableStateOf(
            mapOf(
                "memories" to true, "pinned" to true, "album" to true, "people" to true,
                "featured" to true, "shared" to true, "recent_days" to true,
                "trips" to true, "media_types" to true,
                "utilities" to true, "wallpaper" to false
            )
        )
    }
    var collectionsMenuOpen by remember { mutableStateOf(false) }
    var settingsSheetOpen by remember { mutableStateOf(false) }
    var hiddenSettingsOpen by remember { mutableStateOf(false) }
    var showCreateAlbum by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }
    var backdropGeneration by remember { mutableIntStateOf(0) }
    var pendingConfirm by remember { mutableStateOf<GlassConfirm?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    val vaultUnlockGeneration by MolaCodeSession.unlockGeneration.collectAsState()
    var vaultHiddenItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var vaultTrashItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var codePrompt by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var pendingVaultIds by remember { mutableStateOf<List<String>>(emptyList()) }
    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !inCollections && selectedAlbum == null && !searchMode &&
                !selectMode && !showHidden && !showTrash && !showDuplicates &&
                specialFilter == null
            ) {
                navCollapsed = true
            }
        }
    }
    val collectionsListState = rememberLazyListState()
    var collectionsComposed by remember { mutableStateOf(false) }
    LaunchedEffect(inCollections) {
        if (inCollections) {
            collectionsComposed = true
            collectionsOpened = true
        }
    }
    LaunchedEffect(hasPermission, fullMediaLoaded) {
        if (!hasPermission || !fullMediaLoaded || peopleInsightsLoaded) {
            return@LaunchedEffect
        }
        delay(20000)
        while (gridState.isScrollInProgress) delay(300)
        if (!peopleInsightsLoaded) {
            applyCachedInsights(ensureCachedInsights().await())
        }
    }
    var wasViewerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(openedIndex) {
        if (openedIndex != null) wasViewerOpen = true
        else if (wasViewerOpen) { wasViewerOpen = false; backdropGeneration++ }
    }
    val glassBackdrop = rememberGlassBackdrop(backdropGeneration)
    LaunchedEffect(glassBackdrop, gridState, collectionsListState) {
        snapshotFlow {
            (gridState.isScrollInProgress || collectionsListState.isScrollInProgress) to id.mola.galery.ui.glass.MolaGlass.quality
        }.collect { (scrolling, _) ->
            glassBackdrop.captureScale = id.mola.galery.ui.glass.MolaGlass.captureScale(scrolling)
        }
    }
    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            delay(20000)
            while (gridState.isScrollInProgress) delay(300)
            warmVideoPlayer(context)
        }
    }
    val refreshScope = rememberCoroutineScope()
    var refreshJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun scheduleRefresh() {
        refreshJob?.cancel()
        refreshJob = refreshScope.launch {
            delay(500)
            reloadToken++
        }
    }
    fun collectionRemoveLabel(): String? = when {
        showDuplicates -> "Remove from Duplicates"
        specialFilter == "damaged" -> "Remove from Damaged Files"
        specialFilter == "low_quality" -> "Remove from Low Quality Media"
        specialFilter == "people" -> "Remove from People"
        specialFilter == "pets" -> "Remove from Pets"
        specialFilter?.startsWith("person:") == true -> {
            val groupId = specialFilter?.removePrefix("person:")?.toIntOrNull()
            val group = insights.personGroups.firstOrNull { it.id == groupId }
            "Remove from " + (group?.name ?: ("Person " + ((groupId ?: 0) + 1)))
        }
        else -> null
    }
    fun confirmRemoveFromCollection(uris: Set<Uri>) {
        val label = collectionRemoveLabel() ?: return
        if (uris.isEmpty()) return
        val filter = specialFilter
        val duplicates = showDuplicates
        val groupId = filter?.removePrefix("person:")?.toIntOrNull()
        val group = insights.personGroups.firstOrNull { it.id == groupId }
        val uriStrings = uris.map { it.toString() }.toSet()
        pendingConfirm = GlassConfirm(
            title = label + "?",
            message = if (uriStrings.size == 1) {
                "This item will be removed from this collection. " +
                    "The file stays in your library, and indexing will not add it back."
            } else {
                uriStrings.size.toString() + " items will be removed from this collection. " +
                    "The files stay in your library, and indexing will not add them back."
            },
            confirmLabel = "Remove",
            destructive = false
        ) {
            when {
                duplicates -> {
                    duplicatesExcluded = duplicatesExcluded + uriStrings
                    preferences.edit()
                        .putStringSet("duplicates_excluded", duplicatesExcluded).apply()
                    selectMode = false
                    selectedUris = emptySet()
                }
                filter == "damaged" -> {
                    damagedExcluded = damagedExcluded + uriStrings
                    preferences.edit()
                        .putStringSet("damaged_excluded", damagedExcluded).apply()
                    selectMode = false
                    selectedUris = emptySet()
                }
                filter == "low_quality" -> {
                    lowQualityExcluded = lowQualityExcluded + uriStrings
                    preferences.edit()
                        .putStringSet("low_quality_excluded", lowQualityExcluded).apply()
                    selectMode = false
                    selectedUris = emptySet()
                }
                else -> refreshScope.launch {
                    withContext(Dispatchers.IO) {
                        when {
                            filter == "people" -> excludeFromPeople(context, uriStrings)
                            filter == "pets" -> excludeFromPets(context, uriStrings)
                            group != null -> excludeFromPersonGroup(context, group, uriStrings)
                        }
                        MediaInsightsState.publish(loadCachedInsights(context))
                    }
                    selectMode = false
                    selectedUris = emptySet()
                }
            }
        }
    }
    fun saveHiddenPrefs() {
        preferences.edit().putStringSet("hidden", hiddenUris.map { it.toString() }.toSet()).apply()
    }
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
    DisposableEffect(hasPermission) {
        if (!hasPermission) return@DisposableEffect onDispose { }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) { scheduleRefresh() }
        }
        context.contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer
        )
        context.contentResolver.registerContentObserver(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, hasPermission) {
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false
                else if (hasPermission) scheduleRefresh()
                else {
                    hasPermission = mediaPermissionGranted()
                    if (hasPermission) permissionDenied = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val pendingIds = pendingVaultIds
        pendingVaultIds = emptyList()
        if (pendingIds.isNotEmpty()) {
            refreshScope.launch {
                withContext(Dispatchers.IO) {
                    if (result.resultCode == Activity.RESULT_OK) {
                        MolaVault.activatePending(context, pendingIds)
                    } else {
                        MolaVault.rollbackPending(context, pendingIds)
                    }
                }
                reloadToken++
            }
        }
        if (result.resultCode == Activity.RESULT_OK) {
            selectMode = false
            selectedUris = emptySet()
            reloadToken++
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


    fun requireMolaCode(title: String, message: String, action: () -> Unit) {
        if (MolaCodeSession.unlocked) action()
        else codePrompt = title to action
    }
    fun requireMolaCodeFresh(title: String, action: () -> Unit) {
        codePrompt = title to action
    }
    fun toggleHide(item: MediaItem) {
        val currentlyHidden = item.vaultId != null || item.uri in hiddenUris || isMolaHideName(item.name)
        if (!currentlyHidden && MolaCode.encryptionEnabled(context) && !MolaCodeSession.unlocked) {
            requireMolaCode(
                "Mola Code",
                "Enter your Mola Code to encrypt this file."
            ) { toggleHide(item) }
            return
        }
        if (item.vaultId != null && !MolaCodeSession.unlocked) {
            requireMolaCode(
                "Mola Code",
                "Enter your Mola Code to unhide this file."
            ) { toggleHide(item) }
            return
        }
        refreshScope.launch {
            if (currentlyHidden) {
                val renamed = withContext(Dispatchers.IO) { unhideMedia(context, item) }
                if (renamed) {
                    hiddenUris = hiddenUris - item.uri
                    saveHiddenPrefs()
                    reloadToken++
                }
            } else {
                val renamed = withContext(Dispatchers.IO) { hideMedia(context, item) }
                if (renamed) {
                    reloadToken++
                } else if (MolaCode.encryptionEnabled(context)) {
                    val pending = withContext(Dispatchers.IO) {
                        MolaVault.pendingIdsForUris(context, listOf(item.uri))
                    }
                    if (pending.isNotEmpty()) {
                        launchSystemDelete(listOf(item.uri), permanent = true)
                    } else {
                        pendingConfirm = GlassConfirm(
                            title = "Could Not Hide File",
                            message = "The file was not hidden or encrypted. It remains in your library.",
                            confirmLabel = "OK",
                            destructive = false
                        ) {}
                    }
                } else {
                    hiddenUris = hiddenUris + item.uri
                    saveHiddenPrefs()
                }
            }
        }
    }
    fun deleteItemsWithCode(
        items: List<MediaItem>,
        permanent: Boolean,
        onDone: () -> Unit
    ) {
        if (!permanent && MolaCode.encryptionEnabled(context) && !MolaCodeSession.unlocked) {
            requireMolaCode(
                "Mola Code",
                "Enter your Mola Code to encrypt deleted files."
            ) { deleteItemsWithCode(items, permanent, onDone) }
            return
        }
        if (permanent && items.any { it.vaultId != null } && !MolaCodeSession.unlocked) {
            requireMolaCode(
                "Mola Code",
                "Enter your Mola Code to delete encrypted files."
            ) { deleteItemsWithCode(items, permanent, onDone) }
            return
        }
        refreshScope.launch {
            val remaining = withContext(Dispatchers.IO) {
                if (permanent) deleteMediaDirectly(context, items)
                else moveToMolaTrash(context, items)
            }
            if (remaining.isEmpty()) {
                onDone()
                reloadToken++
            } else if (Build.VERSION.SDK_INT >= 30) {
                launchSystemDelete(remaining, permanent)
            }
        }
    }
    fun restoreItemsWithCode(items: List<MediaItem>, onDone: () -> Unit) {
        if (items.any { it.vaultId != null } && !MolaCodeSession.unlocked) {
            requireMolaCode(
                "Mola Code",
                "Enter your Mola Code to restore encrypted files."
            ) { restoreItemsWithCode(items, onDone) }
            return
        }
        refreshScope.launch {
            val remaining = withContext(Dispatchers.IO) {
                restoreFromMolaTrash(context, items)
            }
            if (remaining.isEmpty()) {
                onDone()
                reloadToken++
            } else if (Build.VERSION.SDK_INT >= 30) {
                val specific = specificMediaStoreUris(remaining)
                val request = if (specific.isEmpty()) null else runCatching {
                    MediaStore.createTrashRequest(context.contentResolver, specific, false)
                }.getOrNull()
                if (request != null) {
                    maybeOfferManageMedia {
                        deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                    }
                } else {
                    reloadToken++
                }
            }
        }
    }
    LaunchedEffect(hasPermission, reloadToken) {
        if (hasPermission) {
            if (allItems.isEmpty()) {
                isLoading = true
                val first = withContext(Dispatchers.IO) { loadMediaFirst(context) }
                if (!first.isNullOrEmpty() && allItems.isEmpty()) {
                    allItems = first
                    isLoading = false
                    Log.d("MolaStartup", "first screen count=" + first.size)
                    delay(250)
                }
            }
            val previousCount = allItems.size
            var attempt = 0
            var accepted: List<MediaItem>? = null
            var lastSuspectCount = -1
            while (attempt < 4 && accepted == null) {
                val loaded = withContext(Dispatchers.IO) { loadMedia(context) }
                val suspect = loaded == null ||
                    (previousCount >= 20 && loaded.size < previousCount / 2)
                if (!suspect) {
                    accepted = loaded
                } else if (loaded != null && loaded.size == lastSuspectCount && attempt >= 2) {
                    accepted = loaded
                } else {
                    if (loaded != null) lastSuspectCount = loaded.size
                    attempt++
                    if (attempt < 4) delay(700)
                }
            }
            if (accepted != null) {
                Log.d("MolaStartup", "media loaded count=" + accepted.size)
                var waited = 0
                while (gridState.isScrollInProgress && waited < 3000) {
                    delay(120)
                    waited += 120
                }
                if (accepted != allItems) allItems = accepted
                if (!fullMediaLoaded) {
                    fullMediaLoaded = true
                    ThumbnailWorker.schedule(context)
                }
                ViewerCacheWorker.schedule(context)
            }
            isLoading = false
        }
    }

    LaunchedEffect(gridColumns) { preferences.edit().putInt("grid_columns", gridColumns).apply() }
    LaunchedEffect(collectionsCardSize) { preferences.edit().putInt("collections_size", collectionsCardSize).apply() }
    LaunchedEffect(fullHdr) { preferences.edit().putBoolean("hdr", fullHdr).putBoolean("full_hdr", fullHdr).apply() }
    LaunchedEffect(zoomToFill) { preferences.edit().putBoolean("zoom_to_fill", zoomToFill).apply() }
    LaunchedEffect(featuredContent) { preferences.edit().putBoolean("featured_content", featuredContent).apply() }
    LaunchedEffect(autoplayMotion) { preferences.edit().putBoolean("autoplay_motion", autoplayMotion).apply() }
    LaunchedEffect(loopVideo) { preferences.edit().putBoolean("loop_video", loopVideo).apply() }
    LaunchedEffect(showRatingControls) {
        preferences.edit().putBoolean("show_rating_controls", showRatingControls).apply()
    }
    LaunchedEffect(hideDamagedFiles) {
        preferences.edit().putBoolean("hide_damaged_files", hideDamagedFiles).apply()
    }
    LaunchedEffect(hideDuplicateFiles) {
        preferences.edit().putBoolean("hide_duplicate_files", hideDuplicateFiles).apply()
    }
    LaunchedEffect(hideLowQualityMedia) {
        preferences.edit().putBoolean("hide_low_quality_media", hideLowQualityMedia).apply()
    }
    LaunchedEffect(favorites) {
        preferences.edit().putStringSet("favorites", favorites.map { it.toString() }.toSet()).apply()
    }
    LaunchedEffect(showTrash, reloadToken, vaultUnlockGeneration) {
        if (showTrash) {
            val loaded = withContext(Dispatchers.IO) { loadTrash(context) }
            val vaultLoaded = withContext(Dispatchers.IO) {
                MolaVault.materializeItems(context, "trash")
            }
            if (vaultLoaded != vaultTrashItems) vaultTrashItems = vaultLoaded
            val merged = distinctMolaPlainItems(vaultLoaded + (loaded ?: emptyList()), includeNormal = true)
                .sortedByDescending { it.timestampSeconds }
            if (merged != trashItems) trashItems = merged
        }
    }
    LaunchedEffect(showHidden, reloadToken, vaultUnlockGeneration) {
        if (showHidden) {
            val vaultLoaded = withContext(Dispatchers.IO) {
                MolaVault.materializeItems(context, "hidden")
            }
            if (vaultLoaded != vaultHiddenItems) vaultHiddenItems = vaultLoaded
        }
    }
    val initialAutoLockGeneration = remember {
        MolaCodeSession.autoLockGeneration.value
    }
    LaunchedEffect(Unit) {
        MolaCodeSession.autoLockGeneration.collect { generation ->
            if (generation > initialAutoLockGeneration) {
                showHidden = false
                showTrash = false
            }
        }
    }
    var wasVaultAreaOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showHidden, showTrash) {
        if (showHidden || showTrash) {
            wasVaultAreaOpen = true
        } else if (wasVaultAreaOpen) {
            wasVaultAreaOpen = false
            vaultHiddenItems = emptyList()
            vaultTrashItems = emptyList()
            MolaCodeSession.lock()
            withContext(Dispatchers.IO) { MolaVault.clearDecryptedCache(context) }
        }
    }

    val hiddenKeys = remember(hiddenUris, allItems) {
        hiddenUris.map { it.toString() }.toSet() +
            allItems.filter { isMolaHideName(it.name) }.map { it.uriString }.toSet()
    }
    val nonHiddenItems = remember(allItems, hiddenKeys) {
        allItems.filter { it.uriString !in hiddenKeys }
    }
    val insightsSignature = remember(nonHiddenItems) {
        var hash = nonHiddenItems.size.toLong()
        for (item in nonHiddenItems) {
            if (!item.video) hash = hash * 31 + item.timestampSeconds + item.sizeBytes
        }
        hash
    }
    LaunchedEffect(hasPermission, fullMediaLoaded) {
        if (hasPermission && fullMediaLoaded && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED &&
            !preferences.getBoolean("notification_offered", false)
        ) {
            delay(1200)
            preferences.edit().putBoolean("notification_offered", true).apply()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(insightsSignature, hasPermission, locationPermissionGranted, collectionsOpened, fullMediaLoaded) {
        if (hasPermission && fullMediaLoaded && nonHiddenItems.isNotEmpty()) {
            if (collectionsOpened) {
                IndexingWorker.schedule(context)
                delay(300)
            } else {
                delay(20000)
                while (gridState.isScrollInProgress) delay(300)
                IndexingWorker.schedule(context)
            }
        }
    }
    LaunchedEffect(hasPermission, allItems.isNotEmpty()) {
        if (hasPermission && allItems.isNotEmpty() && Build.VERSION.SDK_INT >= 29 &&
            !locationPermissionGranted &&
            !preferences.getBoolean("media_location_offered", false)
        ) {
            delay(15000)
            if (pendingConfirm == null) {
                preferences.edit().putBoolean("media_location_offered", true).apply()
                pendingConfirm = GlassConfirm(
                    title = "Show Trips and Map?",
                    message = "Allow Mola to read photo locations so Trips and Map can group photos taken in real places. Locations stay on this device.",
                    confirmLabel = "Allow",
                    destructive = false,
                    cancelLabel = "Not Now"
                ) {
                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                }
            }
        }
    }
    val rawDamagedUris = if (insightsFromScan) insights.damagedUris else cachedDamagedUris
    val damagedUris = remember(rawDamagedUris, damagedExcluded) {
        rawDamagedUris - damagedExcluded
    }
    val rawDuplicateGroups = if (insightsFromScan || insights.duplicateGroups.isNotEmpty()) {
        insights.duplicateGroups
    } else {
        cachedDuplicateGroups
    }
    val duplicateGroups = remember(rawDuplicateGroups, duplicatesExcluded) {
        rawDuplicateGroups.mapNotNull { group ->
            val kept = group.uris.filter { it !in duplicatesExcluded }
            if (kept.size < 2) null
            else group.copy(
                uris = kept,
                keepUri = if (group.keepUri in kept) group.keepUri else kept.first()
            )
        }
    }
    val duplicateExtras = remember(duplicateGroups) {
        duplicateGroups.flatMap { group ->
            group.uris.filter { it != group.keepUri }
        }.toSet()
    }
    val effectiveAnalysis = if (insights.analysis.isNotEmpty()) insights.analysis else cachedAnalysis
    val lowQualityUris = remember(nonHiddenItems, effectiveAnalysis, lowQualityExcluded) {
        nonHiddenItems.filter { isLowQualityMedia(it, effectiveAnalysis[it.uriString]) }
            .map { it.uriString }.toSet() - lowQualityExcluded
    }
    val baseItems = remember(
        nonHiddenItems, hideDamagedFiles, damagedUris, hideDuplicateFiles, duplicateExtras,
        hideLowQualityMedia, lowQualityUris
    ) {
        nonHiddenItems.filter { item ->
            (!hideDamagedFiles || item.uriString !in damagedUris) &&
                (!hideDuplicateFiles || item.uriString !in duplicateExtras) &&
                (!hideLowQualityMedia || item.uriString !in lowQualityUris)
        }
    }
    val baseItemUris = remember(baseItems) { baseItems.map { it.uriString }.toSet() }
    var visiblePersonGroups by remember { mutableStateOf<List<PersonGroup>>(emptyList()) }
    LaunchedEffect(baseItemUris, insights.personGroups) {
        val visibleUris = baseItemUris
        val groups = insights.personGroups
        visiblePersonGroups = withContext(Dispatchers.Default) {
            groups.mapNotNull { group ->
                val keptUris = group.uris.filterTo(mutableSetOf()) { it in visibleUris }
                when {
                    keptUris.isEmpty() -> null
                    group.name == null && keptUris.size < 2 -> null
                    else -> group.copy(
                        uris = keptUris,
                        coverUri = group.coverUri?.takeIf { it in keptUris }
                            ?: keptUris.firstOrNull()
                    )
                }
            }
        }
    }
    val collectionsDataNeeded = collectionsOpened || specialFilter != null
    var collectionsData by remember {
        mutableStateOf(
            CollectionsData(
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                "Memories" to emptyList()
            )
        )
    }
    var collectionsComputedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(
        baseItems, favorites, collectionsDataNeeded,
        insights.peopleUris, insights.petUris, insights.locations, insights.analysis,
        insights.photoEmbeddings, insights.duplicateGroups, insights.damagedUris,
        insights.personGroups
    ) {
        if (!collectionsDataNeeded) return@LaunchedEffect
        if (insights.scanning && collectionsComputedOnce) delay(1200)
        val items = baseItems
        val favoriteSet = favorites
        val currentInsights = insights
        val previousData = collectionsData
        val fastData = withContext(Dispatchers.Default) {
            val peopleItems = items.filter { it.uriString in currentInsights.peopleUris }
            val tripGroups = groupTrips(items, currentInsights)
            val tripItems = if (tripGroups.isNotEmpty()) {
                val byUri = items.associateBy { it.uriString }
                tripGroups.flatMap { group -> group.uris.mapNotNull { byUri[it] } }
            } else items.filter {
                it.uriString in currentInsights.locations ||
                    (it.lat != 0.0 || it.lng != 0.0) ||
                    it.album.contains("Travel", true) || it.album.contains("Trips", true) ||
                    it.album.contains("Trip", true)
            }
            previousData.copy(
                peopleItems = peopleItems,
                petItems = items.filter { it.uriString in currentInsights.petUris },
                tripItems = tripItems,
                peopleByUri = peopleItems.associateBy { it.uriString }
            )
        }
        collectionsData = fastData
        collectionsComputedOnce = true
        delay(700)
        while (collectionsListState.isScrollInProgress) delay(300)
        collectionsData = withContext(Dispatchers.Default) {
            val profileGroup = currentInsights.personGroups.firstOrNull { it.profile }
            fastData.copy(
                featuredRanked = rankFeatured(items, favoriteSet, currentInsights),
                wallpaperRanked = rankWallpaper(items, currentInsights),
                memorySelection = selectMemories(
                    items,
                    favoriteSet,
                    currentInsights.locations.keys,
                    profileGroup?.name,
                    profileGroup?.uris.orEmpty()
                )
            )
        }
    }
    LaunchedEffect(
        baseItems, insights.peopleUris, insights.petUris,
        peopleInsightsLoaded, collectionsOpened
    ) {
        if (!peopleInsightsLoaded || collectionsOpened) return@LaunchedEffect
        if (insights.scanning && collectionsComputedOnce) delay(1200)
        val items = baseItems
        val peopleUris = insights.peopleUris
        val petUris = insights.petUris
        val preloaded = withContext(Dispatchers.Default) {
            val people = items.filter { it.uriString in peopleUris }
            Triple(
                people,
                items.filter { it.uriString in petUris },
                people.associateBy { it.uriString }
            )
        }
        if (!collectionsOpened) {
            collectionsData = collectionsData.copy(
                peopleItems = preloaded.first,
                petItems = preloaded.second,
                peopleByUri = preloaded.third
            )
            collectionsComputedOnce = true
        }
    }
    val peopleItems = collectionsData.peopleItems
    val petItems = collectionsData.petItems
    val tripItems = collectionsData.tripItems
    val featuredRanked = collectionsData.featuredRanked
    val wallpaperRanked = collectionsData.wallpaperRanked
    val memorySelection = collectionsData.memorySelection
    val memoryItems = memorySelection.second
    val memoryUris = remember(memoryItems) { memoryItems.map { it.uri }.toSet() }
    val duplicateRanked = remember(nonHiddenItems, hideDamagedFiles, damagedUris, duplicateGroups, showDuplicates) {
        if (!showDuplicates) emptyList()
        else {
            val source = if (hideDamagedFiles) {
                nonHiddenItems.filter { it.uriString !in damagedUris }
            } else {
                nonHiddenItems
            }
            val byUri = source.associateBy { it.uriString }
            duplicateGroups.flatMap { group -> group.uris.mapNotNull { byUri[it] } }
        }
    }
    var albumsByName by remember { mutableStateOf<Map<String, List<MediaItem>>>(emptyMap()) }
    LaunchedEffect(baseItems, collectionsOpened, searchMode) {
        if (!collectionsOpened && !searchMode) return@LaunchedEffect
        val items = baseItems
        albumsByName = withContext(Dispatchers.Default) { items.groupBy { it.album } }
    }
    var searchIndex by remember { mutableStateOf<Map<String, SearchIndexEntry>>(emptyMap()) }
    LaunchedEffect(allItems, trashItems, insights.ocrTexts, insights.placeNames, insights.personGroups, cachedOcrTexts, cachedPlaceNames, mediaInfoMetadata, searchMode) {
        delay(if (searchMode) 0 else 20000)
        while (gridState.isScrollInProgress || collectionsListState.isScrollInProgress) delay(300)
        if (insights.scanning && searchIndex.isNotEmpty()) delay(1200)
        val ocrTexts = if (insights.ocrTexts.isNotEmpty()) insights.ocrTexts else cachedOcrTexts
        val placeNames = if (insights.placeNames.isNotEmpty()) insights.placeNames else cachedPlaceNames
        val personNamesByUri = mutableMapOf<String, MutableList<String>>()
        for (group in insights.personGroups) {
            val groupName = group.name?.takeIf { it.isNotBlank() } ?: continue
            for (uri in group.uris) {
                personNamesByUri.getOrPut(uri) { mutableListOf() } += groupName
            }
        }
        val itemsToIndex = allItems + trashItems
        searchIndex = withContext(Dispatchers.Default) {
            itemsToIndex.associate { item ->
                item.uriString to buildSearchIndexEntry(
                    item, placeNames[item.uriString], ocrTexts[item.uriString],
                    personNamesByUri[item.uriString]?.joinToString(" "),
                    mediaInfoMetadata[item.uriString]?.searchText
                )
            }
        }
    }
    LaunchedEffect(
        collectionsData, collectionsCardSize, collectionsOpened,
        peopleInsightsLoaded, visiblePersonGroups
    ) {
        if (!collectionsOpened) return@LaunchedEffect
        val cardBucket = listOf(384, 512, 720)[collectionsCardSize.coerceIn(0, 2)]
        val peopleCovers = peopleItems.take(1) + petItems.take(1) +
            visiblePersonGroups.take(8).mapNotNull { group ->
                group.coverUri?.let { collectionsData.peopleByUri[it] }
                    ?: group.uris.firstNotNullOfOrNull { collectionsData.peopleByUri[it] }
            }
        val covers = if (collectionsOpened) {
            (
                memoryItems.take(6) + featuredRanked.take(6) + wallpaperRanked.take(6) +
                    peopleCovers + tripItems.take(6) +
                    baseItems.take(6) +
                    albumsByName.values.mapNotNull { it.firstOrNull() }
                ).distinctBy { it.uriString }
        } else {
            peopleCovers.distinctBy { it.uriString }
        }
        if (covers.isNotEmpty()) {
            delay(1200)
            while (collectionsListState.isScrollInProgress) delay(300)
            prefetchThumbnails(context, covers.take(8), cardBucket, mutableSetOf())
            if (covers.size > 8) {
                delay(2000)
                while (collectionsListState.isScrollInProgress) delay(300)
                prefetchThumbnails(context, covers.drop(8).take(16), cardBucket, mutableSetOf())
            }
        }
    }
    var visibleItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    LaunchedEffect(
        allItems, selectedAlbum, debouncedSearchQuery, mediaTypeFilter, searchMode,
        favorites, filter, ratingFilter, mediaRatings, recentlySharedUris, recentlyViewedUris, sortByAdded, hiddenUris, showHidden, showDuplicates,
        showTrash, trashItems, specialFilter, nonHiddenItems, hiddenKeys,
        if (specialFilter == "people") insights.peopleUris else null,
        if (specialFilter == "pets") insights.petUris else null,
        if (specialFilter == "map") insights.locations else null,
        if (specialFilter?.startsWith("person:") == true) insights.personGroups else null,
        memoryUris, featuredRanked, wallpaperRanked, duplicateRanked, tripItems,
        cachedOcrTexts, cachedPlaceNames, hideDamagedFiles, damagedUris, hideDuplicateFiles, duplicateExtras, hideLowQualityMedia, lowQualityUris, searchIndex, vaultHiddenItems
    ) {
        if (insights.scanning && specialFilter != null) delay(600)
        visibleItems = withContext(Dispatchers.Default) {
        val duplicateUris = duplicateRanked.map { it.uriString }.toSet()
        val featuredUris = featuredRanked.map { it.uriString }.toSet()
        val wallpaperUris = wallpaperRanked.map { it.uriString }.toSet()
        val tripUris = tripItems.map { it.uriString }.toSet()
        if (showHidden && !showTrash) {
            return@withContext distinctMolaPlainItems(
                vaultHiddenItems + allItems.filter { it.uriString in hiddenKeys },
                includeNormal = true
            ).sortedByDescending { it.timestampSeconds }
        }
        val sourceItems = if (showTrash) trashItems else allItems
        val searching = searchMode && debouncedSearchQuery.isNotBlank()
        val parsedSearch = if (searching) parseSearchQuery(debouncedSearchQuery) else null
        val searchScores = if (parsedSearch != null && !parsedSearch.isEmpty) {
            sourceItems.mapNotNull { item ->
                searchScore(
                    item, parsedSearch, searchIndex[item.uriString]
                )?.let { item.uriString to it }
            }.toMap()
        } else {
            emptyMap()
        }
        val todayCalendar = Calendar.getInstance()
        val filtered = sourceItems.filter { item ->
            (showTrash || if (showHidden) item.uriString in hiddenKeys else item.uriString !in hiddenKeys) &&
                (if (specialFilter?.startsWith("person:") == true) {
                    val groupId = specialFilter?.removePrefix("person:")?.toIntOrNull()
                    item.uriString in (insights.personGroups.firstOrNull { it.id == groupId }?.uris ?: emptySet())
                } else true) &&
                when (specialFilter) {
                    "memories" -> item.uri in memoryUris
                    "people" -> item.uriString in insights.peopleUris
                    "pets" -> item.uriString in insights.petUris
                    "featured" -> item.uriString in featuredUris
                    "recent_days" -> item.timestampSeconds >= System.currentTimeMillis() / 1000 - 7L * 24 * 3600
                    "wallpaper" -> item.uriString in wallpaperUris
                    "trips" -> item.uriString in tripUris
                    "map" -> item.uriString in insights.locations ||
                        (item.lat != 0.0 || item.lng != 0.0)
                    "damaged" -> item.uriString in damagedUris
                    "low_quality" -> item.uriString in lowQualityUris
                    "rated" -> (mediaRatings[item.uriString] ?: 0) > 0
                    "recently_shared" -> item.uriString in recentlySharedUris
                    "recently_viewed" -> item.uriString in recentlyViewedUris
                    else -> true
                } &&
                (specialFilter == "damaged" || showTrash || showHidden ||
                    !hideDamagedFiles || item.uriString !in damagedUris) &&
                (showDuplicates || specialFilter == "damaged" || showTrash || showHidden ||
                    !hideDuplicateFiles || item.uriString !in duplicateExtras) &&
                (specialFilter == "low_quality" || showTrash || showHidden ||
                    !hideLowQualityMedia || item.uriString !in lowQualityUris) &&
                (!showDuplicates || item.uriString in duplicateUris) &&
                (selectedAlbum == null || item.album == selectedAlbum) &&
                (mediaTypeFilter == 0 || (mediaTypeFilter == 1 && !item.video) ||
                    (mediaTypeFilter == 2 && item.video) ||
                    (mediaTypeFilter == 3 && item.album.contains("Screenshot", true))) &&
                (ratingFilter == 0 || mediaRatings[item.uriString] == ratingFilter) &&
                when (filter) {
                    1 -> item.uri in favorites
                    2 -> item.ownerPackage == context.packageName || item.album == "Mola Galery" ||
                        item.name.startsWith("Edit_", true)
                    3 -> item.dateTakenMillis > 0 && (item.album.contains("Camera", true) ||
                        item.album.contains("DCIM", true))
                    4 -> item.album.isBlank()
                    else -> true
                } &&
                (!searching || parsedSearch == null || parsedSearch.isEmpty ||
                    item.uriString in searchScores)
        }
        val rankedOrder = when {
            showDuplicates -> duplicateRanked
            specialFilter == "featured" -> featuredRanked
            specialFilter == "wallpaper" -> wallpaperRanked
            specialFilter == "trips" -> tripItems
            else -> null
        }
        if (specialFilter == "recently_shared" || specialFilter == "recently_viewed") {
            val recentOrder = if (specialFilter == "recently_shared") {
                recentlySharedUris
            } else {
                recentlyViewedUris
            }
            val rank = recentOrder.withIndex().associate { it.value to it.index }
            filtered.sortedBy { rank[it.uriString] ?: Int.MAX_VALUE }
        } else if (rankedOrder != null) {
            val rank = rankedOrder.withIndex().associate { it.value.uriString to it.index }
            filtered.sortedBy { rank[it.uriString] ?: Int.MAX_VALUE }
        } else if (searching && searchScores.isNotEmpty()) {
            filtered.sortedWith(
                compareByDescending<MediaItem> { searchScores[it.uriString] ?: 0 }
                    .thenByDescending { it.timestampSeconds }
            )
        } else if (sortByAdded) filtered else filtered.sortedByDescending { it.timestampSeconds }
        }
    }

    val libraryDateGrouping = (dateFilter == 2 || dateFilter == 3) &&
        selectedAlbum == null && !searchMode && specialFilter == null &&
        !showHidden && !showTrash && !showDuplicates
    var libraryGridItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    LaunchedEffect(visibleItems, libraryDateGrouping) {
        val items = visibleItems
        libraryGridItems = if (!libraryDateGrouping) {
            items
        } else {
            withContext(Dispatchers.Default) {
                items.sortedWith(
                    compareByDescending<MediaItem> {
                        if (it.dateTakenMillis > 0) it.dateTakenMillis else it.timestampSeconds * 1000
                    }.thenByDescending { it.timestampSeconds }
                )
            }
        }
    }
    var libraryGridEntries by remember { mutableStateOf<List<LibraryGridEntry>>(emptyList()) }
    LaunchedEffect(libraryGridItems, libraryDateGrouping, dateFilter) {
        val items = libraryGridItems
        libraryGridEntries = withContext(Dispatchers.Default) {
        if (!libraryDateGrouping) {
            items.mapIndexed { index, item ->
                LibraryGridEntry.Media(item, index)
            }
        } else {
            val monthNames = listOf(
                "January", "February", "March", "April", "May", "June",
                "July", "August", "September", "October", "November", "December"
            )
            val calendar = Calendar.getInstance()
            val sections = linkedMapOf<String, MutableList<Pair<Int, MediaItem>>>()
            items.forEachIndexed { index, item ->
                calendar.timeInMillis =
                    if (item.dateTakenMillis > 0) item.dateTakenMillis else item.timestampSeconds * 1000
                val year = calendar.get(Calendar.YEAR)
                val key = if (dateFilter == 3) {
                    year.toString()
                } else {
                    val month = calendar.get(Calendar.MONTH) + 1
                    "$year-${month.toString().padStart(2, '0')}"
                }
                sections.getOrPut(key) { mutableListOf() } += index to item
            }
            buildList<LibraryGridEntry> {
                sections.forEach { (key, sectionItems) ->
                    val title = if (dateFilter == 3) {
                        key
                    } else {
                        val year = key.substringBefore('-')
                        val month = key.substringAfter('-').toIntOrNull()?.coerceIn(1, 12) ?: 1
                        "${monthNames[month - 1]} $year"
                    }
                    add(
                        LibraryGridEntry.DateHeader(
                            key = "date-header:$dateFilter:$key",
                            title = title,
                            count = sectionItems.size,
                            yearMode = dateFilter == 3
                        )
                    )
                    sectionItems.forEach { (index, item) ->
                        add(LibraryGridEntry.Media(item, index))
                    }
                }
            }
        }
        }
    }
    var libraryGridIndexByUri by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(libraryGridItems) {
        val items = libraryGridItems
        libraryGridIndexByUri = withContext(Dispatchers.Default) {
            items.withIndex().associate { it.value.uriString to it.index }
        }
    }
    val effectiveGridColumns = when {
        libraryDateGrouping && dateFilter == 3 -> 3
        libraryDateGrouping && dateFilter == 2 -> gridColumns.coerceIn(3, 4)
        else -> gridColumns
    }
    val effectiveGridThumbPx = remember(effectiveGridColumns) {
        gridThumbSize(context.resources.displayMetrics.widthPixels, effectiveGridColumns)
    }
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val cellBadgeScale = remember(screenWidthDp, effectiveGridColumns) {
        (screenWidthDp.toFloat() / effectiveGridColumns / 133f).coerceIn(0.4f, 1.15f)
    }
    val libraryScrollSubtitle by remember(
        libraryGridEntries, dateFilter, inCollections, collectionsDetail,
        selectedAlbum, searchMode, specialFilter, showHidden, showTrash, showDuplicates
    ) {
        derivedStateOf {
            if (inCollections || collectionsDetail || selectedAlbum != null || searchMode ||
                specialFilter != null || showHidden || showTrash || showDuplicates
            ) {
                null
            } else {
                var first: MediaItem? = null
                var last: MediaItem? = null
                for (info in gridState.layoutInfo.visibleItemsInfo) {
                    val item = (libraryGridEntries.getOrNull(info.index) as? LibraryGridEntry.Media)?.item
                    if (item != null) {
                        if (first == null) first = item
                        last = item
                    }
                }
                if (first == null || last == null) {
                    null
                } else {
                    fun dateParts(item: MediaItem): Triple<Int, Int, Int> {
                        val calendar = Calendar.getInstance()
                        calendar.timeInMillis =
                            if (item.dateTakenMillis > 0) item.dateTakenMillis
                            else item.timestampSeconds * 1000
                        return Triple(
                            calendar.get(Calendar.YEAR),
                            calendar.get(Calendar.MONTH),
                            calendar.get(Calendar.DAY_OF_MONTH)
                        )
                    }
                    val (firstYear, firstMonth, firstDay) = dateParts(first)
                    val (lastYear, lastMonth, lastDay) = dateParts(last)
                    when {
                        dateFilter == 3 -> {
                            if (firstYear == lastYear) firstYear.toString()
                            else "$firstYear-$lastYear"
                        }
                        dateFilter == 2 -> {
                            if (firstYear == lastYear && firstMonth == lastMonth) {
                                "${fullMonthNames[firstMonth]} $firstYear"
                            } else if (firstYear == lastYear) {
                                "${monthNames[firstMonth]}-${monthNames[lastMonth]} $firstYear"
                            } else {
                                "${monthNames[firstMonth]} $firstYear-${monthNames[lastMonth]} $lastYear"
                            }
                        }
                        firstYear == lastYear && firstMonth == lastMonth && firstDay == lastDay ->
                            "$firstDay ${fullMonthNames[firstMonth]} $firstYear"
                        firstYear == lastYear && firstMonth == lastMonth ->
                            "${monthNames[firstMonth]} $firstDay-$lastDay, $firstYear"
                        firstYear == lastYear ->
                            "${monthNames[firstMonth]} $firstDay-${monthNames[lastMonth]} $lastDay, $firstYear"
                        else ->
                            "${monthNames[firstMonth]} $firstDay, $firstYear-${monthNames[lastMonth]} $lastDay, $lastYear"
                    }
                }
            }
        }
    }

    LaunchedEffect(showHidden, showTrash, showDuplicates, specialFilter, selectedAlbum, searchMode, filter, mediaTypeFilter, ratingFilter, dateFilter) {
        gridState.scrollToItem(0)
    }
    val emptyHeader = !isLoading && visibleItems.isEmpty() && !searchMode &&
        filter == 0 && mediaTypeFilter == 0 && ratingFilter == 0
    LaunchedEffect(emptyHeader) {
        if (emptyHeader) {
            selectMode = false
            selectedUris = emptySet()
            filterMenuOpen = false
            selectMenuOpen = false
            submenuIndex = 0
        }
    }

    val prefetchedThumbs = remember { mutableSetOf<String>() }
    val gridHiddenBehindCollections = inCollections && !collectionsDetail &&
        selectedAlbum == null && !searchMode
    LaunchedEffect(libraryGridItems, libraryGridIndexByUri, effectiveGridColumns, effectiveGridThumbPx, gridHiddenBehindCollections, searchSegment) {
        if (libraryGridItems.isEmpty() || gridHiddenBehindCollections ||
            (searchMode && searchSegment == 1)
        ) {
            return@LaunchedEffect
        }
        var previousFirst = 0
        var previousTime = 0L
        snapshotFlow {
            val visibleIndices = gridState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                (info.key as? String)?.let { libraryGridIndexByUri[it] }
            }
            if (visibleIndices.isEmpty()) 0 to -1
            else visibleIndices.first() to visibleIndices.last()
        }.distinctUntilChanged().collectLatest { (first, last) ->
            delay(if (first == 0 && !gridState.isScrollInProgress) 0 else 350)
            val now = System.currentTimeMillis()
            val deltaItems = kotlin.math.abs(first - previousFirst)
            val deltaMs = now - previousTime
            if (previousTime > 0 && deltaMs in 1..250 && deltaItems > effectiveGridColumns * 4 &&
                gridState.isScrollInProgress
            ) {
                while (gridState.isScrollInProgress) delay(120)
            }
            previousTime = System.currentTimeMillis()
            val scrollingDown = first >= previousFirst
            previousFirst = first
            val aheadRows = 1
            val behindRows = 0
            val start = if (last < 0) {
                0
            } else {
                (first - (if (scrollingDown) behindRows else aheadRows) * effectiveGridColumns)
                    .coerceAtLeast(0)
            }
            var endExclusive = if (last < 0) {
                minOf(36, libraryGridItems.size)
            } else {
                minOf(
                    libraryGridItems.size,
                    last + 1 + (if (scrollingDown) aheadRows else behindRows) * effectiveGridColumns
                )
            }
            if (first == 0) {
                endExclusive = maxOf(endExclusive, minOf(36, libraryGridItems.size))
            }
            if (endExclusive > start) {
                prefetchThumbnails(
                    context,
                    libraryGridItems.subList(start, endExclusive),
                    effectiveGridThumbPx,
                    prefetchedThumbs
                )
            }
        }
    }

    LaunchedEffect(libraryGridItems, libraryGridIndexByUri, effectiveGridColumns, gridHiddenBehindCollections, searchSegment, fullMediaLoaded) {
        if (!fullMediaLoaded || libraryGridItems.isEmpty() || gridHiddenBehindCollections ||
            (searchMode && searchSegment == 1)
        ) {
            return@LaunchedEffect
        }
        delay(10000)
        snapshotFlow {
            val visibleIndices = gridState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                (info.key as? String)?.let { libraryGridIndexByUri[it] }
            }
            if (visibleIndices.isEmpty()) 0 to -1
            else visibleIndices.first() to visibleIndices.last()
        }.distinctUntilChanged().collectLatest { (first, last) ->
            delay(800)
            while (gridState.isScrollInProgress) delay(120)
            val start = first.coerceIn(0, libraryGridItems.size)
            val endExclusive = if (last < 0) {
                minOf(12, libraryGridItems.size)
            } else {
                minOf(libraryGridItems.size, last + 1 + effectiveGridColumns)
            }
            if (endExclusive > start) {
                ViewerImageCache.prefetchVisible(
                    context,
                    libraryGridItems.subList(start, endExclusive)
                )
            }
        }
    }

    val openedItemIndex = openedIndex
    val viewerOpen = openedItemIndex != null && openedItems.isNotEmpty()

    if (!viewerOpen && (pendingConfirm != null || selectRatingOpen || showSelectedOpen || selectMenuOpen || selectedAlbum != null || searchMode || selectMode || filterMenuOpen || showHidden || showDuplicates || showTrash || specialFilter != null || dateFilter != 0 || collectionsDetail)) {
        BackHandler {
            when {
                pendingConfirm != null -> pendingConfirm = null
                selectMovePersonOpen -> selectMovePersonOpen = false
                selectPeopleOpen -> selectPeopleOpen = false
                selectRatingOpen -> selectRatingOpen = false
                showSelectedOpen -> showSelectedOpen = false
                selectMenuOpen -> selectMenuOpen = false
                filterMenuOpen -> filterMenuOpen = false
                selectMode -> {
                    selectMode = false
                    selectedUris = emptySet()
                }
                collectionsDetail -> {
                    collectionsDetail = false
                    selectedAlbum = null
                    showHidden = false
                    showDuplicates = false
                    showTrash = false
                    specialFilter = null
                    filter = 0
                    mediaTypeFilter = 0
                }
                showHidden -> showHidden = false
                showDuplicates -> showDuplicates = false
                showTrash -> showTrash = false
                specialFilter != null -> specialFilter = null
                dateFilter != 0 -> dateFilter = 0
                searchMode -> {
                    searchMode = false
                    searchQuery = ""
                }
                else -> selectedAlbum = null
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppTheme.bg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (viewerOpen) 0f else 1f }
                .glassSource(glassBackdrop)
                .background(AppTheme.bg)
        ) {
            when {
                !hasPermission -> {
                    Box(modifier = Modifier.fillMaxSize().background(AppTheme.bg))
                }
                isLoading && allItems.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BlueColor)
                    }
                }
                else -> {
                    val showCollections = inCollections && !collectionsDetail && selectedAlbum == null && !searchMode
                    val selectModeState by rememberUpdatedState(selectMode)
                    val visibleItemsState by rememberUpdatedState(libraryGridItems)
                    val libraryGridIndexByUriState = rememberUpdatedState(libraryGridIndexByUri)
                    val albumSegmentState by rememberUpdatedState(searchMode && searchSegment == 1)
                    val dragHaptic = LocalHapticFeedback.current
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(if (showCollections) 0f else 1f)
                                .hiddenPageLayout(showCollections)
                                .drawWithContent { if (!showCollections) drawContent() }
                                .then(
                                    if (showCollections) Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent(PointerPass.Initial).changes.forEach { it.consume() }
                                            }
                                        }
                                    } else Modifier
                                )
                        ) {
                                LazyVerticalGrid(
                                    state = gridState,
                                    columns = GridCells.Fixed(effectiveGridColumns),
                                    modifier = Modifier.pointerInput(gridColumns) {
                                        awaitPointerEventScope {
                                            var initialDistance = 0f
                                            var zoomAccumulator = 1f
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val pressedChanges = event.changes.filter { it.pressed }
                                                if (pressedChanges.size == 2) {
                                                    val distance = (pressedChanges[0].position - pressedChanges[1].position).getDistance()
                                                    if (initialDistance > 0f && distance > 0f) {
                                                        zoomAccumulator *= distance / initialDistance
                                                        if (zoomAccumulator > 1.25f && gridColumns > 3) {
                                                            gridColumns -= 1
                                                            zoomAccumulator = 1f
                                                        } else if (zoomAccumulator < 0.8f && gridColumns < 15) {
                                                            gridColumns += 1
                                                            zoomAccumulator = 1f
                                                        }
                                                    }
                                                    initialDistance = distance
                                                    pressedChanges.forEach { it.consume() }
                                                } else {
                                                    initialDistance = 0f
                                                    zoomAccumulator = 1f
                                                }
                                            }
                                        }
                                    }.pointerInput(Unit) {
                                        fun itemIndexAt(position: androidx.compose.ui.geometry.Offset): Int? {
                                            val y = position.y - gridState.layoutInfo.beforeContentPadding
                                            val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                                position.x >= info.offset.x &&
                                                    position.x < info.offset.x + info.size.width &&
                                                    y >= info.offset.y &&
                                                    y < info.offset.y + info.size.height
                                            } ?: return null
                                            return (info.key as? String)
                                                ?.let { libraryGridIndexByUriState.value[it] }
                                                ?.takeIf { it in visibleItemsState.indices }
                                        }
                                        awaitPointerEventScope {
                                            while (true) {
                                                val downEvent = awaitPointerEvent(PointerPass.Initial)
                                                val down = downEvent.changes.singleOrNull { it.pressed && !it.previousPressed }
                                                if (down == null || !selectModeState || albumSegmentState) {
                                                    continue
                                                }
                                                val startPosition = down.position
                                                var dragPosition = startPosition
                                                var dragging = false
                                                var selectTarget: Boolean? = null
                                                val visited = mutableSetOf<Int>()
                                                fun applyAt(position: androidx.compose.ui.geometry.Offset) {
                                                    val index = itemIndexAt(position) ?: return
                                                    if (!visited.add(index)) return
                                                    val uri = visibleItemsState[index].uri
                                                    val target = selectTarget
                                                        ?: (uri !in selectedUris).also { selectTarget = it }
                                                    selectedUris = if (target) selectedUris + uri else selectedUris - uri
                                                }
                                                var autoScrollJob: kotlinx.coroutines.Job? = null
                                                var waitRelease = false
                                                while (true) {
                                                    val event = awaitPointerEvent(PointerPass.Initial)
                                                    val pressed = event.changes.filter { it.pressed }
                                                    if (pressed.size != 1) { waitRelease = pressed.isNotEmpty(); break }
                                                    val change = pressed.single()
                                                    dragPosition = change.position
                                                    if (!dragging) {
                                                        val dragDelta = dragPosition - startPosition
                                                        if (dragDelta.getDistance() <= viewConfiguration.touchSlop) {
                                                            continue
                                                        }
                                                        if (kotlin.math.abs(dragDelta.y) > kotlin.math.abs(dragDelta.x) * 1.2f) {
                                                            break
                                                        }
                                                        if (itemIndexAt(startPosition) == null) { waitRelease = true; break }
                                                        dragging = true
                                                        dragHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        applyAt(startPosition)
                                                        autoScrollJob = refreshScope.launch {
                                                            while (dragging) {
                                                                val topEdge = 192.dp.toPx()
                                                                val bottomEdge = size.height - 96.dp.toPx()
                                                                val delta = when {
                                                                    dragPosition.y < topEdge -> -18f
                                                                    dragPosition.y > bottomEdge -> 18f
                                                                    else -> 0f
                                                                }
                                                                if (delta != 0f) {
                                                                    gridState.scrollBy(delta)
                                                                    applyAt(dragPosition)
                                                                }
                                                                delay(16)
                                                            }
                                                        }
                                                    }
                                                    event.changes.forEach { it.consume() }
                                                    applyAt(dragPosition)
                                                }
                                                dragging = false
                                                autoScrollJob?.cancel()
                                                while (waitRelease) {
                                                    val event = awaitPointerEvent(PointerPass.Initial)
                                                    if (event.changes.none { it.pressed }) break
                                                }
                                            }
                                        }
                                    }.fillMaxSize(),
                                    contentPadding = PaddingValues(top = if (searchMode) layoutMetrics.searchGridTop else layoutMetrics.gridTop, bottom = layoutMetrics.bottomContent),
                                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    if (searchMode && searchSegment == 1) {
                                        val matchingAlbums = albumsByName
                                            .filter { debouncedSearchQuery.isBlank() || it.key.contains(debouncedSearchQuery, true) }
                                            .entries.toList()
                                        items(matchingAlbums, key = { it.key }, contentType = { "album" }) { albumEntry ->
                                            val albumName = albumEntry.key
                                            val albumItems = albumEntry.value
                                            Box(
                                                modifier = Modifier
                                                    .padding(1.dp)
                                                    .aspectRatio(1f)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(CardColor)
                                                    .combinedClickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                        onClick = {
                                                            selectedAlbum = albumName
                                                            collectionsDetail = false
                                                            inCollections = false
                                                            searchMode = false
                                                            searchQuery = ""
                                                        },
                                                        onLongClick = {
                                                            albumMenuCanReindex =
                                                                (isMolaLighterIndexEnabled(context) ||
                                                                    IndexingModel.isDownloaded(context)) &&
                                                                    hasIndexedMediaItems(
                                                                        context,
                                                                        albumItems
                                                                    )
                                                            albumMenuName = albumName
                                                            albumMenuCover =
                                                                albumItems.firstOrNull()
                                                            albumMenuCount =
                                                                albumItems.size
                                                        }
                                                    )
                                            ) {
                                                ThumbImage(
                                                    item = albumItems.first(),
                                                    sizePx = 384,
                                                    contentDescription = albumName,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .fillMaxWidth()
                                                        .height(56.dp)
                                                        .background(
                                                            Brush.verticalGradient(
                                                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.74f))
                                                            )
                                                        )
                                                )
                                                Text(
                                                    text = albumName,
                                                    color = Color.White,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .padding(start = 12.dp, bottom = 10.dp, end = 12.dp)
                                                )
                                            }
                                        }
                                    } else {
                                        itemsIndexed(
                                            libraryGridEntries,
                                            key = { _, entry ->
                                                when (entry) {
                                                    is LibraryGridEntry.DateHeader -> entry.key
                                                    is LibraryGridEntry.Media -> entry.item.uriString
                                                }
                                            },
                                            span = { _, entry ->
                                                if (entry is LibraryGridEntry.DateHeader) {
                                                    GridItemSpan(maxLineSpan)
                                                } else {
                                                    GridItemSpan(1)
                                                }
                                            },
                                            contentType = { _, entry ->
                                                when (entry) {
                                                    is LibraryGridEntry.DateHeader -> "date-header"
                                                    is LibraryGridEntry.Media ->
                                                        if (entry.item.video) "video" else "photo"
                                                }
                                            }
                                        ) { _, entry ->
                                            when (entry) {
                                                is LibraryGridEntry.DateHeader -> {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .background(AppTheme.bg)
                                                            .padding(
                                                                start = 16.dp,
                                                                end = 16.dp,
                                                                top = if (entry.yearMode) 24.dp else 20.dp,
                                                                bottom = 10.dp
                                                            ),
                                                        verticalAlignment = Alignment.Bottom
                                                    ) {
                                                        Text(
                                                            text = entry.title,
                                                            color = AppTheme.text,
                                                            fontSize = if (entry.yearMode) 30.sp else 24.sp,
                                                            lineHeight = if (entry.yearMode) 34.sp else 28.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Text(
                                                            text = if (entry.count == 1) {
                                                                "1 Item"
                                                            } else {
                                                                "${entry.count} Items"
                                                            },
                                                            color = GrayColor,
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                    }
                                                }
                                                is LibraryGridEntry.Media -> {
                                                    val item = entry.item
                                                    val index = entry.index
                                                    val cellLongClick = remember(item, index) {
                                                        {
                                                            if (!selectMode) contextItem = item
                                                        }
                                                    }
                                                    val cellClick = remember(item, index, libraryGridItems) {
                                                        {
                                                            if (selectMode) {
                                                                selectedUris = if (item.uri in selectedUris) {
                                                                    selectedUris - item.uri
                                                                } else {
                                                                    selectedUris + item.uri
                                                                }
                                                            } else {
                                                                openedItems = libraryGridItems
                                                                openedIndex = index
                                                            }
                                                        }
                                                    }
                                                    MediaCell(
                                                        item = item,
                                                        thumbSize = effectiveGridThumbPx,
                                                        badgeScale = cellBadgeScale,
                                                        favorite = item.uri in favorites,
                                                        selected = item.uri in selectedUris,
                                                        selectMode = selectMode,
                                                        onLongClick = cellLongClick,
                                                        onClick = cellClick
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                        }
                        if (!showCollections && !isLoading && visibleItems.isEmpty() && !(searchMode && searchSegment == 1)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(34.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "No Items",
                                    color = AppTheme.text,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = when {
                                        specialFilter == "damaged" -> "Photos and videos that could not be read will appear here."
                                        specialFilter == "recently_shared" -> "Photos and videos you share will appear here."
                                        specialFilter == "recently_viewed" -> "Photos and videos you view will appear here."
                                        showHidden -> "Photos and videos you hide will appear here."
                                        showTrash -> "Deleted photos and videos will appear here."
                                        searchMode -> "No photos or videos match your search."
                                        selectedAlbum != null -> "This album has no photos or videos."
                                        filter != 0 || mediaTypeFilter != 0 || ratingFilter != 0 -> "No photos or videos match this filter."
                                        else -> "Photos and videos on this device will appear here."
                                    },
                                    color = GrayColor,
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        if (collectionsComposed) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zIndex(if (showCollections) 1f else 0f)
                                    .hiddenPageLayout(!showCollections)
                                    .drawWithContent { if (showCollections) drawContent() }
                                    .then(
                                        if (!showCollections) Modifier.pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    awaitPointerEvent(PointerPass.Initial).changes.forEach { it.consume() }
                                                }
                                            }
                                        } else Modifier
                                    )
                            ) {
                                CollectionsScreen(
                                        listState = collectionsListState,
                                        allItems = baseItems,
                                        favorites = favorites,
                                        mediaRatings = mediaRatings,
                                        recentlySharedUris = recentlySharedUris,
                                        recentlyViewedUris = recentlyViewedUris,
                                        memoryItems = memoryItems,
                                        memoryLabel = memorySelection.first,
                                        peopleItems = peopleItems,
                                        peopleByUri = collectionsData.peopleByUri,
                                        petItems = petItems,
                                        personGroups = visiblePersonGroups,
                                        tripItems = tripItems,
                                        featuredItems = featuredRanked.take(60),
                                        wallpaperItems = wallpaperRanked.take(60),
                                        insights = insights,
                                        insightsScanning = insights.scanning,
                                        indexingPercent = if (insights.scanning) {
                                            (insights.progress * 100f).coerceIn(0f, 100f)
                                        } else {
                                            workerIndexingPercent
                                        },
                                        onSpecialClick = { khusus ->
                                            specialFilter = khusus
                                            filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0
                                            searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet()
                                            selectedAlbum = null
                                            showHidden = false
                                            showDuplicates = false
                                            showTrash = false
                                            collectionsDetail = true
                                        },
                                        onShareClick = {
                                            collectionsDetail = false
                                            inCollections = false
                                            selectMode = true
                                        },
                                        openSections = openSections,
                                        collectionsCardSize = collectionsCardSize,
                                        featuredContent = featuredContent,
                                        onUtilityClick = { utilityName ->
                                            val needsCode = when (utilityName) {
                                                "Hidden" -> MolaCode.hiddenLockEnabled(context) ||
                                                    MolaVault.hasEncryptedEntries(context)
                                                "Recently Deleted" -> MolaCode.trashLockEnabled(context) ||
                                                    MolaVault.hasEncryptedEntries(context)
                                                else -> false
                                            }
                                            if (needsCode) {
                                                requireMolaCodeFresh(
                                                    "Mola Code"
                                                ) {
                                                    when (utilityName) {
                                                        "Hidden" -> { showHidden = true; showDuplicates = false; showTrash = false; specialFilter = null; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                        "Recently Deleted" -> { showTrash = true; showHidden = false; showDuplicates = false; specialFilter = null; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                    }
                                                    reloadToken++
                                                }
                                            } else when (utilityName) {
                                                "Hidden" -> { showHidden = true; showDuplicates = false; showTrash = false; specialFilter = null; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                "Duplicates" -> { showDuplicates = true; showHidden = false; showTrash = false; specialFilter = null; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                "Recently Deleted" -> { showTrash = true; showHidden = false; showDuplicates = false; specialFilter = null; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                "Map" -> { specialFilter = "map"; showHidden = false; showDuplicates = false; showTrash = false; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                "Low Quality Media" -> { specialFilter = "low_quality"; showHidden = false; showDuplicates = false; showTrash = false; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                "Damaged Files" -> { specialFilter = "damaged"; showHidden = false; showDuplicates = false; showTrash = false; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                "Recently Shared" -> { specialFilter = "recently_shared"; showHidden = false; showDuplicates = false; showTrash = false; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                                "Recently Viewed" -> { specialFilter = "recently_viewed"; showHidden = false; showDuplicates = false; showTrash = false; selectedAlbum = null; filter = 0; mediaTypeFilter = 0; ratingFilter = 0; dateFilter = 0; searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet(); collectionsDetail = true }
                                            }
                                        },
                                        onOpenSectionsChange = { openSections = it },
                                        onAlbumClick = {
                                            selectedAlbum = it
                                            showHidden = false; showDuplicates = false; showTrash = false; specialFilter = null
                                            collectionsDetail = true
                                        },
                                        onAlbumLongClick = { name, cover, count ->
                                            albumMenuCanReindex =
                                                (isMolaLighterIndexEnabled(context) ||
                                                    IndexingModel.isDownloaded(context)) &&
                                                    hasIndexedMediaItems(
                                                        context,
                                                        albumsByName[name].orEmpty()
                                                    )
                                            albumMenuName = name
                                            albumMenuCover = cover
                                            albumMenuCount = count
                                        },
                                        onMediaTypeClick = {
                                            mediaTypeFilter = it
                                            filter = 0; ratingFilter = 0; dateFilter = 0
                                            searchMode = false; searchQuery = ""; selectMode = false; selectedUris = emptySet()
                                            showHidden = false; showDuplicates = false; showTrash = false; specialFilter = null; selectedAlbum = null
                                            collectionsDetail = true
                                        },
                                        onFavoritesClick = {
                                            filter = 1
                                            showHidden = false; showDuplicates = false; showTrash = false; specialFilter = null; selectedAlbum = null
                                            collectionsDetail = true
                                        },
                                        onRecentClick = {
                                            filter = 0
                                            showHidden = false; showDuplicates = false; showTrash = false; specialFilter = "recent_saved"; selectedAlbum = null
                                            collectionsDetail = true
                                        },
                                        onCreateAlbumClick = { showCreateAlbum = true },
                                        onSectionPageChange = { collectionsSectionPageOpen = it },
                                        onSectionHeaderChange = { collectionsSectionHeader = it },
                                        sectionPageResetToken = collectionsSectionPageReset,
                                        detailOpen = collectionsDetail || selectMode || searchMode
                                    )
                            }
                        }
                    }
                }
            }
        }

        CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop) {
            if (hasPermission && inCollections && !collectionsDetail && !collectionsSectionPageOpen && selectedAlbum == null && !searchMode) {
                CollectionsOverlay(
                    openSections = openSections,
                    collectionsCardSize = collectionsCardSize,
                    onCollectionsCardSizeChange = { collectionsCardSize = it },
                    fullHdr = fullHdr,
                    onFullHdrChange = { fullHdr = it; preferences.edit().putBoolean("hdr", it).apply() },
                    zoomToFill = zoomToFill,
                    onZoomToFillChange = { zoomToFill = it; preferences.edit().putBoolean("zoom_to_fill", it).apply() },
                    featuredContent = featuredContent,
                    onFeaturedContentChange = { featuredContent = it; preferences.edit().putBoolean("featured", it).apply() },
                    autoplayMotion = autoplayMotion,
                    onAutoplayMotionChange = { autoplayMotion = it },
                    loopVideo = loopVideo,
                    onLoopVideoChange = { loopVideo = it },
                    showRatingControls = showRatingControls,
                    onShowRatingControlsChange = { showRatingControls = it },
                    hideDamagedFiles = hideDamagedFiles,
                    onHideDamagedFilesChange = { hideDamagedFiles = it },
                    hideDuplicateFiles = hideDuplicateFiles,
                    onHideDuplicateFilesChange = { hideDuplicateFiles = it },
                    hideLowQualityMedia = hideLowQualityMedia,
                    onHideLowQualityMediaChange = { hideLowQualityMedia = it },
                    onOpenSectionsChange = { openSections = it },
                    collectionsMenuOpen = collectionsMenuOpen,
                    onCollectionsMenuChange = { collectionsMenuOpen = it },
                    settingsSheetOpen = settingsSheetOpen,
                    onSettingsSheetChange = { settingsSheetOpen = it },
                    hiddenSettingsOpen = hiddenSettingsOpen,
                    onHiddenSettingsChange = { hiddenSettingsOpen = it },
                    onAboutClick = { showAbout = true },
                    onMediaChanged = {
                        hiddenUris = preferences.getStringSet("hidden", emptySet())!!
                            .map { canonicalMediaUri(it) }.toSet()
                        reloadToken++
                    }
                )
            }
            val sectionHeader = collectionsSectionHeader
            if (hasPermission && sectionHeader != null && inCollections && !collectionsDetail &&
                selectedAlbum == null && !searchMode && !selectMode && openedIndex == null
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp)
                        .heightIn(min = 44.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(44.dp)
                            .liquidGlass(CircleShape, pressEffect = true)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { sectionHeader.onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        BackIcon(AppTheme.text, Modifier.size(21.dp))
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .heightIn(min = 44.dp)
                            .widthIn(min = 158.dp, max = 224.dp)
                            .liquidGlass(RoundedCornerShape(50))
                            .padding(horizontal = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = sectionHeader.title,
                            color = AppTheme.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (sectionHeader.subtitle.isNotBlank()) {
                            Text(
                                text = sectionHeader.subtitle,
                                color = GrayColor,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (sectionHeader.rightLabel != null && sectionHeader.onRightAction != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .height(44.dp)
                                .widthIn(min = 44.dp)
                                .liquidGlass(RoundedCornerShape(50), pressEffect = true)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { sectionHeader.onRightAction.invoke() }
                                .padding(horizontal = if (sectionHeader.rightLabel == "+") 0.dp else 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = sectionHeader.rightLabel,
                                color = AppTheme.text,
                                fontSize = if (sectionHeader.rightLabel == "+") 28.sp else 16.sp,
                                fontWeight = if (sectionHeader.rightLabel == "+") FontWeight.Light else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            if (hasPermission && !(inCollections && !collectionsDetail && selectedAlbum == null && !searchMode)) {
                ScreenHeader(
                    title = when {
                        searchMode -> "Search"
                        showTrash -> "Recently Deleted"
                        showHidden -> "Hidden"
                        showDuplicates -> "Duplicates"
                        specialFilter == "memories" -> "Memories"
                        specialFilter == "featured" -> "Featured Photos"
                        specialFilter == "recent_days" -> "Recent Days"
                        specialFilter == "wallpaper" -> "Wallpaper Suggestions"
                        specialFilter == "people" -> "People"
                        specialFilter?.startsWith("person:") == true -> {
                            val groupId = specialFilter?.removePrefix("person:")?.toIntOrNull()
                            insights.personGroups.firstOrNull { it.id == groupId }?.name
                                ?: "Person " + ((groupId ?: 0) + 1)
                        }
                        specialFilter == "pets" -> "Pets"
                        specialFilter == "trips" -> "Trips"
                        specialFilter == "map" -> "Map"
                        specialFilter == "damaged" -> "Damaged Files"
                        specialFilter == "low_quality" -> "Low Quality Media"
                        specialFilter == "recent_saved" -> "Recently Saved"
                        specialFilter == "recently_shared" -> "Recently Shared"
                        specialFilter == "recently_viewed" -> "Recently Viewed"
                        specialFilter == "rated" -> "Rated"
                        selectedAlbum != null -> selectedAlbum.orEmpty()
                        collectionsDetail && filter == 1 -> "Favorites"
                        collectionsDetail && mediaTypeFilter == 1 -> "Photos"
                        collectionsDetail && mediaTypeFilter == 2 -> "Videos"
                        collectionsDetail && mediaTypeFilter == 3 -> "Screenshots"
                        else -> "Library"
                    },
                    subtitle = when {
                        emptyHeader -> null
                        searchMode -> "Some Results May Not Appear"
                        visibleItems.isEmpty() -> "No Items"
                        else -> libraryScrollSubtitle
                            ?: "${visibleItems.size} Item${if (visibleItems.size == 1) "" else "s"}"
                    },
                    graySubtitle = searchMode,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .liquidGlass(
                            RoundedCornerShape(0.dp),
                            useLens = false,
                            tintAlpha = 0.08f,
                            blurDp = 1.2f,
                            brightness = 0f,
                            saturationBoost = 0.15f,
                            showShadow = false
                        )
                ) {
                    if (!emptyHeader) {
                        Row(
                            modifier = Modifier
                                .height(44.dp)
                                .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.14f, blurDp = 1.5f, brightness = 0f, saturationBoost = 0.15f, showShadow = false, pressEffect = true)
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                        selectMenuOpen = false
                                        filterMenuOpen = !filterMenuOpen
                                        submenuMenu = 0
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (searchMode) {
                                    EllipsisIcon(AppTheme.text, Modifier.size(21.dp))
                                } else {
                                    FilterIcon(AppTheme.text, Modifier.size(21.dp))
                                }
                            }
                            if (selectMode && !searchMode) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                            filterMenuOpen = false
                                            selectMenuOpen = !selectMenuOpen
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    EllipsisIcon(AppTheme.text, Modifier.size(21.dp))
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .height(44.dp)
                                .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.14f, blurDp = 1.5f, brightness = 0f, saturationBoost = 0.15f, showShadow = false, pressEffect = true)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    if (selectMode) {
                                            selectMode = false
                                            selectMenuOpen = false
                                            selectedUris = emptySet()
                                        } else {
                                            selectMode = true
                                        }
                                    }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (selectMode) "Done" else "Select",
                                    color = AppTheme.text,
                                    fontSize = 16.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (hasPermission && searchMode) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = layoutMetrics.gridTop + 8.dp)
                        .liquidGlass(RoundedCornerShape(50), pressEffect = true)
                        .padding(3.dp)
                ) {
                    SegmentOption("Photos", searchSegment == 0, Modifier.weight(1f)) {
                        searchSegment = 0
                    }
                    SegmentOption(
                        "Collections",
                        searchSegment == 1,
                        Modifier.weight(1f)
                    ) {
                        searchSegment = 1
                    }
                }
            }

            if (hasPermission && openedIndex == null && !(inCollections && !collectionsDetail && selectedAlbum == null && !searchMode)) {
                GridGlassScrollbar(
                    gridState = gridState,
                    columns = effectiveGridColumns,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(top = (if (searchMode) layoutMetrics.searchGridTop else layoutMetrics.gridTop) + 12.dp, bottom = layoutMetrics.bottomContent + 12.dp, end = 3.dp)
                )
            }
            if (selectMenuOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { selectMenuOpen = false }
                )
            }
            AnimatedVisibility(
                visible = selectMenuOpen,
                enter = fadeIn(tween(MolaGlass.duration(220))),
                exit = fadeOut(tween(MolaGlass.duration(240))),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 8.dp, end = 96.dp)
            ) {
                val menuProgress = rememberFluidPopupProgress(selectMenuOpen)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(menuProgress, TransformOrigin(0.92f, 0.03f))
                        .width(262.dp)
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    MenuRow("Select All", false, icon = {
                        CheckIcon(AppTheme.text, Modifier.size(17.dp))
                    }) {
                        selectedUris = visibleItems.map { it.uri }.toSet()
                        selectMenuOpen = false
                    }
                    if (showTrash) {
                        MenuRow("Restore Selected", false, icon = {
                            CheckIcon(AppTheme.text, Modifier.size(17.dp))
                        }) {
                            selectMenuOpen = false
                            val restoreUris = selectedUris.toList()
                            if (restoreUris.isNotEmpty()) {
                                pendingConfirm = GlassConfirm(
                                    title = "Restore ${restoreUris.size} Item${if (restoreUris.size == 1) "" else "s"}?",
                                    message = "Restored items will return to your library.",
                                    confirmLabel = "Restore",
                                    destructive = false
                                ) {
                                    val restoreItems = visibleItems.filter { it.uri in restoreUris }
                                    restoreItemsWithCode(restoreItems) {
                                        selectMode = false
                                        selectedUris = emptySet()
                                    }
                                }
                            }
                        }
                    }
                    val removeLabel = collectionRemoveLabel()
                    if (removeLabel != null && selectedUris.isNotEmpty()) {
                        MenuRow(removeLabel, false, icon = {
                            EyeOffIcon(AppTheme.text, Modifier.size(17.dp))
                        }) {
                            selectMenuOpen = false
                            confirmRemoveFromCollection(selectedUris)
                        }
                    }
                    val selectedPhotoUris = visibleItems
                        .filter { it.uri in selectedUris && !it.video }
                        .map { it.uriString }
                        .toSet()
                    if (!showTrash && selectedPhotoUris.isNotEmpty()) {
                        val canAddToPeople = selectedPhotoUris.any {
                            it !in insights.peopleUris
                        }
                        val canAddToPets = selectedPhotoUris.any {
                            it !in insights.petUris
                        }
                        val targetGroups = insights.personGroups.filter { group ->
                            !selectedPhotoUris.all { it in group.uris }
                        }
                        if (canAddToPeople || canAddToPets || targetGroups.isNotEmpty()) {
                            MenuRow(
                                "Add to People & Pets",
                                false,
                                panah = true,
                                icon = {
                                    PersonIcon(AppTheme.text, Modifier.size(17.dp))
                                },
                                onClickAt = { anchor ->
                                    selectPeopleAnchor = anchor
                                    selectPeopleOpen = true
                                }
                            ) {}
                        }
                    }
                    if (showRatingControls && selectedUris.isNotEmpty()) {
                        MenuRow("Rating", false, icon = {
                            StarIcon(
                                color = Color(0xFFFFC107),
                                modifier = Modifier.size(17.dp),
                                filled = true
                            )
                        },
                        onClickAt = { anchor ->
                            selectRatingAnchor = anchor
                            selectRatingOpen = true
                        }) {}
                    }
                    MenuRow("Deselect All", false, icon = {
                        CloseIcon(AppTheme.text, Modifier.size(15.dp))
                    }) {
                        selectedUris = emptySet()
                        selectMenuOpen = false
                    }
                }
            }
            if (filterMenuOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { filterMenuOpen = false
                            submenuIndex = 0 }
                )
            }
            AnimatedVisibility(
                visible = filterMenuOpen,
                enter = fadeIn(tween(MolaGlass.duration(220))),
                exit = fadeOut(tween(MolaGlass.duration(240))),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 8.dp, end = 96.dp)
            ) {
                val menuProgress = rememberFluidPopupProgress(filterMenuOpen)
                Column(
                    modifier = Modifier
                        .fluidGlassPopup(menuProgress, TransformOrigin(0.92f, 0.03f))
                        .width(262.dp)
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .padding(10.dp)
                ) {
                    when (submenuMenu) {
                        1 -> {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Media Types",
                                    color = AppTheme.text,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { submenuMenu = 0 },
                                    contentAlignment = Alignment.Center
                                ) {
                                    ChevronIcon(GrayColor, Modifier.size(15.dp), down = true)
                                }
                            }
                            listOf("All Types", "Photos", "Videos", "Screenshots")
                                .forEachIndexed { index, name ->
                                    MenuRow(name, mediaTypeFilter == index) {
                                        mediaTypeFilter = index
                                    }
                                }
                        }
                        2 -> {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "View Options",
                                    color = AppTheme.text,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { submenuMenu = 0 },
                                    contentAlignment = Alignment.Center
                                ) {
                                    ChevronIcon(GrayColor, Modifier.size(15.dp), down = true)
                                }
                            }
                            (3..15).toList().forEach { columns ->
                                MenuRow("$columns Columns", gridColumns == columns) {
                                    gridColumns = columns
                                }
                            }
                        }
                        3 -> {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Rating",
                                    color = AppTheme.text,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { submenuMenu = 0 },
                                    contentAlignment = Alignment.Center
                                ) {
                                    ChevronIcon(GrayColor, Modifier.size(15.dp), down = true)
                                }
                            }
                            MenuRow("All Rating", ratingFilter == 0, icon = {
                                StarIcon(AppTheme.text, Modifier.size(19.dp))
                            }) {
                                ratingFilter = 0
                            }
                            (1..5).forEach { rating ->
                                MenuRow(
                                    if (rating == 1) "1 Star" else "$rating Stars",
                                    ratingFilter == rating,
                                    icon = {
                                        StarIcon(
                                            Color(0xFFFFC107),
                                            Modifier.size(19.dp),
                                            filled = true
                                        )
                                    }
                                ) {
                                    ratingFilter = rating
                                }
                            }
                        }
                        else -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(AppTheme.overlay.copy(alpha = 0.12f))
                                    .padding(3.dp)
                            ) {
                                MenuSegmentOption("Added", sortByAdded, Modifier.weight(1f)) {
                                    sortByAdded = true
                                }
                                MenuSegmentOption("Taken", !sortByAdded, Modifier.weight(1f)) {
                                    sortByAdded = false
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Filter:",
                                color = GrayColor,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                            listOf(
                                "All Items", "Favorites", "Edited",
                                "Taken by Me", "Not in an Album"
                            ).forEachIndexed { index, name ->
                                MenuRow(name, filter == index, icon = {
                                    when (index) {
                                        0 -> GridIcon(AppTheme.text, Modifier.size(19.dp))
                                        1 -> HeartIcon(AppTheme.text, Modifier.size(19.dp))
                                        2 -> SlidersIcon(AppTheme.text, Modifier.size(19.dp))
                                        3 -> TakenByMeIcon(AppTheme.text, Modifier.size(19.dp))
                                        else -> NotInAlbumIcon(AppTheme.text, Modifier.size(19.dp))
                                    }
                                }) {
                                    filter = index
                                }
                            }
                            MenuRow("Media Types", false, panah = true, icon = {
                                VideoCameraIcon(AppTheme.text, Modifier.size(19.dp))
                            },
                            onClickAt = { anchor ->
                                filterSubmenuAnchor = anchor
                                submenuIndex = 1
                            }) {}
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .padding(horizontal = 12.dp)
                                    .background(AppTheme.overlay.copy(alpha = 0.18f))
                            )
                            MenuRow("View Options", false, panah = true, icon = {
                                LibraryIcon(AppTheme.text, Modifier.size(19.dp))
                            },
                            onClickAt = { anchor ->
                                filterSubmenuAnchor = anchor
                                submenuIndex = 2
                            }) {}
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .padding(horizontal = 12.dp)
                                    .background(AppTheme.overlay.copy(alpha = 0.18f))
                            )
                            MenuRow("Rating", false, panah = true, icon = {
                                StarIcon(
                                    if (ratingFilter > 0) Color(0xFFFFC107) else AppTheme.text,
                                    Modifier.size(19.dp),
                                    filled = ratingFilter > 0
                                )
                            },
                            onClickAt = { anchor ->
                                filterSubmenuAnchor = anchor
                                submenuIndex = 3
                            }) {}
                        }
                    }
                }
            }

            var lastSubmenuIndex by remember { mutableIntStateOf(1) }
            if (submenuIndex != 0) lastSubmenuIndex = submenuIndex
            StackedGlassPopup(
                visible = submenuIndex != 0,
                anchor = filterSubmenuAnchor,
                widthDp = 262,
                estimatedHeightDp = when (lastSubmenuIndex) { 1 -> 208; 2 -> 631; else -> 302 },
                horizontalInsetDp = 10,
                verticalInsetDp = 10,
                onDismiss = { submenuIndex = 0 }
            ) { progress ->
                Column(
                    modifier = Modifier
                        .width(262.dp)
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                        .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                        .padding(10.dp)
                ) {
                    when (lastSubmenuIndex) {
                        1 -> {
                            listOf("All Types", "Photos", "Videos", "Screenshots")
                                .forEachIndexed { index, name ->
                                    MenuRow(name, mediaTypeFilter == index) {
                                        mediaTypeFilter = index
                                    }
                                }
                        }
                        2 -> {
                            (3..15).toList().forEach { columns ->
                                MenuRow("$columns Columns", gridColumns == columns) {
                                    gridColumns = columns
                                }
                            }
                        }
                        else -> {
                            MenuRow("All Rating", ratingFilter == 0, icon = {
                                StarIcon(AppTheme.text, Modifier.size(19.dp))
                            }) {
                                ratingFilter = 0
                            }
                            (1..5).forEach { rating ->
                                MenuRow(
                                    if (rating == 1) "1 Star" else "$rating Stars",
                                    ratingFilter == rating,
                                    icon = {
                                        StarIcon(
                                            Color(0xFFFFC107),
                                            Modifier.size(19.dp),
                                            filled = true
                                        )
                                    }
                                ) {
                                    ratingFilter = rating
                                }
                            }
                        }
                    }
                }
            }

            if (!settingsSheetOpen && !hiddenSettingsOpen && !showCreateAlbum) Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    selectMode -> {
                        val count = selectedUris.size
                        Box(
                            modifier = Modifier
                                .size(53.dp)
                                .alpha(if (count > 0) 1f else 0.55f)
                                .liquidGlass(CircleShape, pressEffect = true)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = count > 0) {
                                    shareMedia(selectedUris)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            ShareIcon(AppTheme.text, Modifier.size(22.dp))
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .height(49.dp)
                                .alpha(if (count > 0) 1f else 0.55f)
                                .liquidGlass(RoundedCornerShape(50), pressEffect = true)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = count > 0) {
                                    showSelectedOpen = true
                                }
                                .padding(horizontal = 22.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (count > 0) "Show Selected ($count)" else "Select Items",
                                color = AppTheme.text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .size(53.dp)
                                .alpha(if (count > 0) 1f else 0.55f)
                                .liquidGlass(CircleShape, pressEffect = true)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = count > 0) {
                                    val deleteUris = selectedUris.toList()
                                    pendingConfirm = GlassConfirm(
                                        title = if (showTrash) "Delete Permanently?" else "Delete ${deleteUris.size} Item${if (deleteUris.size == 1) "" else "s"}?",
                                        message = if (showTrash) {
                                            "These items will be permanently deleted. This cannot be undone."
                                        } else {
                                            "These items will be moved to Recently Deleted."
                                        },
                                        confirmLabel = if (showTrash) "Delete Permanently" else "Delete"
                                    ) {
                                        val deleteItems = visibleItems.filter { it.uri in deleteUris }
                                        val permanent = showTrash
                                        deleteItemsWithCode(deleteItems, permanent) {
                                            selectMode = false
                                            selectedUris = emptySet()
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            TrashIcon(AppTheme.text, Modifier.size(22.dp))
                        }
                    }
                    searchMode -> {
                        Box(
                            modifier = Modifier
                                .size(53.dp)
                                .liquidGlass(CircleShape, tintAlpha = 0.10f, pressEffect = true)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    searchMode = false
                                    searchQuery = ""
                                    collectionsDetail = false
                                    inCollections = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            CollectionsIcon(AppTheme.text, Modifier.size(22.dp))
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(53.dp)
                                .padding(horizontal = 12.dp)
                                .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.10f)
                                .padding(horizontal = 17.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SearchIcon(GrayColor, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(text = "Search", color = GrayColor, fontSize = 17.sp)
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = AppTheme.text, fontSize = 17.sp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(21.dp)
                                        .clip(CircleShape)
                                        .background(AppTheme.card2)
                                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { searchQuery = "" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    CloseIcon(AppTheme.secondary, Modifier.size(11.dp))
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(53.dp)
                                .liquidGlass(CircleShape, tintAlpha = 0.10f, pressEffect = true)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    searchMode = false
                                    searchQuery = ""
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            CloseIcon(AppTheme.text, Modifier.size(20.dp))
                        }
                    }
                    else -> {
                        val collapsedNav = navCollapsed && !inCollections &&
                            selectedAlbum == null && !searchMode
                        val searchNavSize by animateDpAsState(
                            targetValue = 53.dp,
                            animationSpec = tween(MolaGlass.duration(280)),
                            label = "searchNavSize"
                        )
                        AnimatedContent(
                            targetState = collapsedNav,
                            transitionSpec = {
                                val direction = if (targetState) 1 else -1
                                (
                                    fadeIn(tween(MolaGlass.duration(220))) +
                                        scaleIn(
                                            animationSpec = tween(MolaGlass.duration(280)),
                                            initialScale = 0.94f,
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        ) +
                                        slideInHorizontally(tween(MolaGlass.duration(280))) { width ->
                                            direction * width / 14
                                        }
                                    ) togetherWith (
                                    fadeOut(tween(MolaGlass.duration(160))) +
                                        scaleOut(
                                            animationSpec = tween(MolaGlass.duration(220)),
                                            targetScale = 0.96f,
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        ) +
                                        slideOutHorizontally(tween(MolaGlass.duration(220))) { width ->
                                            -direction * width / 18
                                        }
                                    ) using SizeTransform(clip = false) { _, _ ->
                                    tween(MolaGlass.duration(280))
                                }
                            },
                            label = "libraryNavChange",
                            modifier = Modifier.weight(1f)
                        ) { collapsed ->
                            if (collapsed) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(53.dp)
                                            .liquidGlass(CircleShape, tintAlpha = 0.10f, pressEffect = true)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) { navCollapsed = false },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        LibraryIcon(CyanColor, Modifier.size(25.dp))
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    DateNavPill(dateFilter) { value ->
                                        dateFilter = value
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    NavPill(inCollections) { collections ->
                                        collectionsSectionPageReset++
                                        navCollapsed = false
                                        inCollections = collections
                                        collectionsDetail = false
                                        selectedAlbum = null
                                        showTrash = false
                                        showHidden = false
                                        showDuplicates = false
                                        specialFilter = null
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(searchNavSize)
                                .liquidGlass(CircleShape, tintAlpha = 0.10f, pressEffect = true)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    showHidden = false; showDuplicates = false; showTrash = false; specialFilter = null; selectedAlbum = null; collectionsDetail = false
                                    searchMode = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SearchIcon(AppTheme.text, Modifier.size(23.dp))
                        }
                    }
                }
            }

            val albumMenu = albumMenuName
            if (albumMenu != null) {
                BackHandler { albumMenuName = null }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { albumMenuName = null },
                    contentAlignment = Alignment.Center
                ) {
                    val previewSize = minOf(
                        320.dp,
                        maxWidth - 56.dp,
                        (maxHeight - 300.dp).coerceAtLeast(180.dp)
                    )
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 28.dp, vertical = 24.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {},
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(previewSize)
                                .clip(RoundedCornerShape(20.dp))
                                .background(AppTheme.card2)
                        ) {
                            val cover = albumMenuCover
                            if (cover != null) {
                                ThumbImage(
                                    item = cover,
                                    sizePx = 720,
                                    contentDescription = albumMenu,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CollectionsIcon(
                                        AppTheme.secondary,
                                        Modifier.size(48.dp)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .height(72.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.38f),
                                                Color.Black.copy(alpha = 0.74f)
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 16.dp, bottom = 12.dp, end = 16.dp)
                            ) {
                                Text(
                                    text = albumMenu,
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = albumMenuCount.toString() +
                                        if (albumMenuCount == 1) " Item" else " Items",
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 13.sp
                                )
                            }
                        }
                        if (albumMenuCanReindex && albumMenuCount > 0) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Column(
                                modifier = Modifier
                                    .width(270.dp)
                                    .liquidGlass(RoundedCornerShape(16.dp), useLens = false)
                                    .border(
                                        0.5.dp,
                                        AppTheme.overlay.copy(alpha = 0.22f),
                                        RoundedCornerShape(16.dp)
                                    )
                            ) {
                                ContextMenuRow(
                                    "Reindex This Album",
                                    false,
                                    { RotateIcon(AppTheme.text, Modifier.size(20.dp)) }
                                ) {
                                    albumMenuName = null
                                    if (isMolaLighterIndexEnabled(context) ||
                                        IndexingModel.isDownloaded(context)
                                    ) {
                                        collectionsOpened = true
                                        IndexingWorker.schedule(
                                            context,
                                            replace = true,
                                            reindexAlbum = albumMenu
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val menuItem = contextItem
            if (menuItem != null) {
                BackHandler {
                    when {
                        contextRatingOpen -> contextRatingOpen = false
                        contextMovePersonOpen -> contextMovePersonOpen = false
                        contextPeopleOpen -> contextPeopleOpen = false
                        contextWallpaperOpen -> contextWallpaperOpen = false
                        else -> contextItem = null
                    }
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            contextItem = null
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val peekMaxHeight = maxHeight
                    val previewSize = minOf(
                        320.dp,
                        maxWidth - 56.dp,
                        (maxHeight - 440.dp).coerceAtLeast(180.dp)
                    )
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 28.dp, vertical = 24.dp)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(previewSize)
                                .clip(RoundedCornerShape(20.dp))
                                .background(AppTheme.card2)
                        ) {
                            ThumbImage(
                                item = menuItem,
                                sizePx = 720,
                                contentDescription = menuItem.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (menuItem.video) {
                                Text(
                                    text = "▶ ${formatDuration(menuItem.durationMs)}",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(12.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Column(
                            modifier = Modifier
                                .align(Alignment.Start)
                                .width(270.dp)
                                .heightIn(
                                    max = (peekMaxHeight - previewSize - 62.dp)
                                        .coerceAtLeast(160.dp)
                                )
                                .verticalScroll(rememberScrollState())
                                .liquidGlass(RoundedCornerShape(16.dp), useLens = false)
                                .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                        ) {
                            if (showTrash) {
                                ContextMenuRow("Restore", false, { CheckIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                    val target = menuItem
                                    contextItem = null
                                    restoreItemsWithCode(listOf(target)) {}
                                }
                                ContextMenuDivider()
                                ContextMenuRow("Delete Permanently", true, { TrashIcon(Color(0xFFFF6B61), Modifier.size(20.dp)) }) {
                                    val target = menuItem
                                    contextItem = null
                                    pendingConfirm = GlassConfirm(
                                        title = "Delete Permanently?",
                                        message = "\"" + displayMolaName(target.name) + "\" will be permanently deleted. This cannot be undone.",
                                        confirmLabel = "Delete Permanently"
                                    ) {
                                        deleteItemsWithCode(listOf(target), permanent = true) {}
                                    }
                                }
                            } else {
                            ContextMenuRow("Copy", false, { CopyIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newUri(context.contentResolver, displayMolaName(menuItem.name), menuItem.uri)
                                )
                                contextItem = null
                            }
                            ContextMenuDivider()
                            ContextMenuRow("Share", false, { ShareIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                val target = menuItem
                                contextItem = null
                                shareMedia(
                                    listOf(target.uri),
                                    if (target.video) "video/*" else "image/*"
                                )
                            }
                            ContextMenuDivider()
                            val isFavorite = menuItem.uri in favorites
                            ContextMenuRow(
                                if (isFavorite) "Unfavorite" else "Favorite",
                                false,
                                { HeartIcon(AppTheme.text, Modifier.size(20.dp), filled = isFavorite) }
                            ) {
                                favorites = if (isFavorite) favorites - menuItem.uri else favorites + menuItem.uri
                                contextItem = null
                            }
                            ContextMenuDivider()
                            ContextMenuRow("Show in All Photos", false, { LibraryIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                if (menuItem.vaultId != null || menuItem.uri.toString() in hiddenKeys) {
                                    toggleHide(menuItem)
                                }
                                selectedAlbum = null
                                searchMode = false
                                searchQuery = ""
                                filter = 0
                                mediaTypeFilter = 0
                                specialFilter = null
                                showHidden = false
                                showDuplicates = false
                                showTrash = false
                                selectMode = false
                                selectedUris = emptySet()
                                collectionsDetail = false
                                inCollections = false
                                contextItem = null
                            }
                            ContextMenuDivider()
                            val isHidden = menuItem.vaultId != null || menuItem.uri.toString() in hiddenKeys
                            ContextMenuRow(
                                if (isHidden) "Unhide" else "Hide",
                                false,
                                { EyeOffIcon(AppTheme.text, Modifier.size(20.dp)) }
                            ) {
                                toggleHide(menuItem)
                                contextItem = null
                            }
                            if (!menuItem.video) {
                                ContextMenuDivider()
                                ContextMenuRow(
                                    "Add to People & Pets", false,
                                    { PersonIcon(AppTheme.text, Modifier.size(20.dp)) },
                                    onClickAt = { anchor ->
                                        contextPeopleAnchor = anchor
                                        contextPeopleOpen = true
                                    }
                                ) {}
                            }
                            if (!menuItem.video) {
                                ContextMenuDivider()
                                ContextMenuRow(
                                    "Set as Wallpaper", false,
                                    { LibraryIcon(AppTheme.text, Modifier.size(20.dp)) },
                                    onClickAt = { anchor ->
                                        contextWallpaperAnchor = anchor
                                        contextWallpaperOpen = true
                                    }
                                ) {}
                            }
                            if (!menuItem.video) {
                                ContextMenuDivider()
                                ContextMenuRow("Set Live Wallpaper", false, { PlayIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                    contextItem = null
                                    val targetItem = menuItem
                                    val albumPhotos = allItems.filter { !it.video && it.album == targetItem.album }
                                    val uris = (listOf(targetItem) + albumPhotos.filter { it.uri != targetItem.uri })
                                        .take(20).map { it.uri }
                                    refreshScope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            id.mola.galery.data.LiveWallpaper.preparePhoto(context, uris)
                                        }
                                        if (ok) id.mola.galery.data.LiveWallpaper.launchPreview(context)
                                    }
                                }
                            }
                            if (menuItem.video) {
                                ContextMenuDivider()
                                ContextMenuRow(
                                    "Set Live Wallpaper", false,
                                    { PlayIcon(AppTheme.text, Modifier.size(20.dp)) },
                                    onClickAt = { anchor ->
                                        contextWallpaperAnchor = anchor
                                        contextWallpaperOpen = true
                                    }
                                ) {}
                            }
                            if (menuItem.video) {
                                ContextMenuDivider()
                                ContextMenuRow("Save Frame as Photo", false, { LibraryIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                    saveFrameItem = menuItem
                                    contextItem = null
                                }
                            }
                            val contextRemoveLabel = collectionRemoveLabel()
                            if (contextRemoveLabel != null) {
                                ContextMenuDivider()
                                ContextMenuRow(
                                    contextRemoveLabel,
                                    false,
                                    { EyeOffIcon(AppTheme.text, Modifier.size(20.dp)) }
                                ) {
                                    contextItem = null
                                    confirmRemoveFromCollection(setOf(menuItem.uri))
                                }
                            }
                            if (showRatingControls) {
                                ContextMenuDivider()
                                ContextMenuRow(
                                    "Rating",
                                    false,
                                    {
                                        StarIcon(
                                            color = Color(0xFFFFC107),
                                            modifier = Modifier.size(20.dp),
                                            filled = true
                                        )
                                    }
                                ,
                                    onClickAt = { anchor ->
                                        contextRatingAnchor = anchor
                                        contextRatingOpen = true
                                    }
                                ) {}
                            }
                            ContextMenuDivider()
                            ContextMenuRow("Remove", true, { TrashIcon(Color(0xFFFF6B61), Modifier.size(20.dp)) }) {
                                contextItem = null
                                pendingConfirm = GlassConfirm(
                                    title = "Delete This ${if (menuItem.video) "Video" else "Photo"}?",
                                    message = "\"" + displayMolaName(menuItem.name) + "\" will be moved to Recently Deleted.",
                                    confirmLabel = "Delete"
                                ) {
                                    deleteItemsWithCode(listOf(menuItem), permanent = false) {}
                                }
                            }
                            }
                        }
                    }

                    if (!menuItem.video) {
                        StackedGlassPopup(
                            visible = contextPeopleOpen,
                            anchor = contextPeopleAnchor,
                            widthDp = 270,
                            estimatedHeightDp = 220,
                            horizontalInsetDp = 0,
                            verticalInsetDp = 0,
                            onDismiss = { contextPeopleOpen = false }
                        ) { progress ->
                            Column(
                                modifier = Modifier
                                    .width(270.dp)
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState())
                                    .liquidGlass(RoundedCornerShape(16.dp), useLens = false)
                                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            ) {
                                if (menuItem.uriString !in insights.peopleUris) {
                                    ContextMenuRow("Add to People", false, { PersonIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                        contextPeopleOpen = false
                                        contextMovePersonOpen = false
                                        contextItem = null
                                        val targetUri = menuItem.uriString
                                        refreshScope.launch {
                                            withContext(Dispatchers.IO) {
                                                addToPeopleManual(context, targetUri)
                                                MediaInsightsState.publish(loadCachedInsights(context))
                                            }
                                        }
                                    }
                                }
                                if (menuItem.uriString !in insights.petUris) {
                                    if (menuItem.uriString !in insights.peopleUris) ContextMenuDivider()
                                    ContextMenuRow("Add to Pets", false, { CheckIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                        contextPeopleOpen = false
                                        contextMovePersonOpen = false
                                        contextItem = null
                                        val targetUri = menuItem.uriString
                                        refreshScope.launch {
                                            withContext(Dispatchers.IO) {
                                                addToPetsManual(context, targetUri)
                                                MediaInsightsState.publish(loadCachedInsights(context))
                                            }
                                        }
                                    }
                                }
                                val currentGroup = insights.personGroups.firstOrNull {
                                    menuItem.uriString in it.uris
                                }
                                val targetGroups = insights.personGroups.filter {
                                    it.id != currentGroup?.id
                                }
                                if (targetGroups.isNotEmpty()) {
                                    if (menuItem.uriString !in insights.peopleUris ||
                                        menuItem.uriString !in insights.petUris
                                    ) ContextMenuDivider()
                                    ContextMenuRow(
                                        if (currentGroup != null) "Move to Person" else "Add to Person",
                                        false,
                                        { PersonIcon(AppTheme.text, Modifier.size(20.dp)) }
                                    ,
                                        onClickAt = { anchor ->
                                            contextMovePersonAnchor = anchor
                                            contextMovePersonOpen = true
                                        }
                                    ) {}
                                }
                            }
                        }
                    }
                        StackedGlassPopup(
                            visible = contextWallpaperOpen,
                            anchor = contextWallpaperAnchor,
                            widthDp = 270,
                            estimatedHeightDp = 120,
                            horizontalInsetDp = 0,
                            verticalInsetDp = 0,
                            onDismiss = { contextWallpaperOpen = false }
                        ) { progress ->
                            Column(
                                modifier = Modifier
                                    .width(270.dp)
                                    .liquidGlass(RoundedCornerShape(16.dp), useLens = false)
                                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            ) {
                                if (menuItem.video) {
                                    listOf("Loop" to true, "Play Once" to false).forEachIndexed { index, (label, loop) ->
                                        if (index > 0) ContextMenuDivider()
                                        ContextMenuRow(label, false, { CheckIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                            contextWallpaperOpen = false
                                            contextItem = null
                                            val targetUri = menuItem.uri
                                            refreshScope.launch {
                                                val ok = withContext(Dispatchers.IO) {
                                                    id.mola.galery.data.LiveWallpaper.prepare(context, targetUri, loop)
                                                }
                                                if (ok) id.mola.galery.data.LiveWallpaper.launchPreview(context)
                                            }
                                        }
                                    }
                                } else {
                                    listOf("Home Screen" to false, "Lock Screen" to true).forEachIndexed { index, (label, lock) ->
                                        if (index > 0) ContextMenuDivider()
                                        ContextMenuRow(label, false, { CheckIcon(AppTheme.text, Modifier.size(20.dp)) }) {
                                            contextWallpaperOpen = false
                                            contextItem = null
                                            val targetUri = menuItem.uri
                                            refreshScope.launch {
                                                withContext(Dispatchers.IO) {
                                                    id.mola.galery.data.StaticWallpaper.set(context, targetUri, lock)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    if (!menuItem.video) {
                        StackedGlassPopup(
                            visible = contextMovePersonOpen,
                            anchor = contextMovePersonAnchor,
                            widthDp = 270,
                            estimatedHeightDp = 320,
                            horizontalInsetDp = 0,
                            verticalInsetDp = 0,
                            onDismiss = { contextMovePersonOpen = false }
                        ) { progress ->
                            Column(
                                modifier = Modifier
                                    .width(270.dp)
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState())
                                    .liquidGlass(RoundedCornerShape(16.dp), useLens = false)
                                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            ) {
                                val currentGroup = insights.personGroups.firstOrNull {
                                    menuItem.uriString in it.uris
                                }
                                insights.personGroups.filter { it.id != currentGroup?.id }
                                    .forEachIndexed { index, group ->
                                        if (index > 0) ContextMenuDivider()
                                        ContextMenuRow(
                                            (group.name ?: ("Person " + (group.id + 1))) +
                                                " \u00b7 " + group.uris.size,
                                            false,
                                            { CheckIcon(AppTheme.text, Modifier.size(20.dp)) }
                                        ) {
                                            contextPeopleOpen = false
                                            contextMovePersonOpen = false
                                            contextItem = null
                                            val targetUri = menuItem.uriString
                                            refreshScope.launch {
                                                withContext(Dispatchers.IO) {
                                                    moveToPersonGroup(context, targetUri, group)
                                                    MediaInsightsState.publish(loadCachedInsights(context))
                                                }
                                            }
                                        }
                                    }
                            }
                        }
                    }
                    if (showRatingControls) {
                        val currentRating = mediaRatings[menuItem.uriString] ?: 0
                        fun applyContextRating(rating: Int) {
                            val updated = mediaRatings.toMutableMap()
                            if (rating in 1..5) {
                                updated[menuItem.uriString] = rating
                            } else {
                                updated.remove(menuItem.uriString)
                            }
                            mediaRatings = updated
                            saveMediaRatings(context, updated)
                            contextRatingOpen = false
                        }
                        StackedGlassPopup(
                            visible = contextRatingOpen,
                            anchor = contextRatingAnchor,
                            widthDp = 270,
                            estimatedHeightDp = 340,
                            horizontalInsetDp = 0,
                            verticalInsetDp = 0,
                            onDismiss = { contextRatingOpen = false }
                        ) { progress ->
                            Column(
                                modifier = Modifier
                                    .width(270.dp)
                                    .liquidGlass(
                                        RoundedCornerShape(28.dp),
                                        useLens = false,
                                        tintAlpha = 0.52f,
                                        brightness = -0.12f)
                                    .border(
                                        0.5.dp,
                                        Color.White.copy(alpha = 0.22f),
                                        RoundedCornerShape(28.dp)
                                    )
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {}
                                    .padding(16.dp)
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
                                            ) { contextRatingOpen = false },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CloseIcon(Color.White, Modifier.size(16.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = displayMolaName(menuItem.name),
                                    color = Color(0xFFC7C7CC),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Choose a star rating for this " +
                                        if (menuItem.video) {
                                            "video. Your rating is saved on this device."
                                        } else {
                                            "photo. Your rating is saved on this device."
                                        },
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
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) { applyContextRating(rating) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            StarIcon(
                                                color = if (rating <= currentRating) {
                                                    Color(0xFFFFC107)
                                                } else {
                                                    Color(0xFF8E8E93)
                                                },
                                                modifier = Modifier.size(32.dp),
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
                                        ) { applyContextRating(0) },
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
                    }
                }
            }
            if (showCreateAlbum) {
                BackHandler { showCreateAlbum = false }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showCreateAlbum = false }
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .fillMaxWidth()
                            .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                            .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .padding(22.dp)
                    ) {
                        Text(text = "New Album", color = AppTheme.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppTheme.overlay.copy(alpha = 0.10f))
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (newAlbumName.isEmpty()) {
                                Text(text = "Album name", color = GrayColor, fontSize = 16.sp)
                            }
                            BasicTextField(
                                value = newAlbumName,
                                onValueChange = { newAlbumName = it },
                                singleLine = true,
                                textStyle = TextStyle(color = AppTheme.text, fontSize = 16.sp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GlassPopupButton("Cancel", null, Modifier.weight(1f)) { showCreateAlbum = false }
                            GlassPopupButton("Create", Color(0xFF0055D4), Modifier.weight(1f)) {
                                val cleanName = newAlbumName.trim()
                                if (cleanName.isNotEmpty()) {
                                    val existing = preferences.getStringSet("created_albums", emptySet())!!.toSet()
                                    preferences.edit().putStringSet("created_albums", existing + cleanName).apply()
                                    newAlbumName = ""
                                    showCreateAlbum = false
                                    selectedAlbum = cleanName
                                    collectionsDetail = true
                                    inCollections = true
                                }
                            }
                        }
                    }
                }
            }
            GlassConfirmPopup(pendingConfirm) { pendingConfirm = null }
            AboutMolaPopup(showAbout) { showAbout = false }
            val activeCodePrompt = codePrompt
            if (activeCodePrompt != null) {
                MolaCodeLockScreen(
                    title = activeCodePrompt.first,
                    message = "Enter your Mola Code to continue.",
                    onUnlocked = {
                        codePrompt = null
                        activeCodePrompt.second()
                    },
                    onCancel = { codePrompt = null }
                )
            }
            WhatsNewPopup(
                info = whatsNewInfo?.takeIf {
                    hasPermission && !viewerOpen &&
                        pendingConfirm == null && !showAbout && codePrompt == null
                },
                onDismiss = { AppUpdateChecker.dismissWhatsNew(context) }
            )
            UpdateAvailablePopup(
                info = updateInfo?.takeIf {
                    hasPermission && whatsNewInfo == null && !updateDismissed && !viewerOpen &&
                        pendingConfirm == null && !showAbout && codePrompt == null
                },
                downloadState = updateDownloadState,
                onLater = { updateDismissed = true },
                onDownload = {
                    refreshScope.launch { AppUpdateChecker.downloadApk(context) }
                },
                onCancelDownload = { AppUpdateChecker.cancelDownload() },
                onInstall = { file -> AppUpdateChecker.installApk(context, file) },
                onOpenRelease = {
                    updateInfo?.releaseUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                }
            )
            val selectedItems = remember(selectedUris, visibleItems, allItems, trashItems) {
                val byUri = HashMap<Uri, MediaItem>()
                for (item in visibleItems) byUri.putIfAbsent(item.uri, item)
                for (item in allItems) byUri.putIfAbsent(item.uri, item)
                for (item in trashItems) byUri.putIfAbsent(item.uri, item)
                visibleItems.filter { it.uri in selectedUris } +
                    selectedUris.mapNotNull { byUri[it] }
                        .filter { item -> visibleItems.none { it.uri == item.uri } }
            }
            LaunchedEffect(showSelectedOpen, selectedUris) {
                if (showSelectedOpen && selectedUris.isEmpty()) showSelectedOpen = false
            }

            if (selectedUris.isNotEmpty()) {
                val selectedPhotoUris = visibleItems
                    .filter { it.uri in selectedUris && !it.video }
                    .map { it.uriString }
                    .toSet()
                if (selectedPhotoUris.isNotEmpty()) {
                    val canAddToPeople = selectedPhotoUris.any { it !in insights.peopleUris }
                    val canAddToPets = selectedPhotoUris.any { it !in insights.petUris }
                    val targetGroups = insights.personGroups.filter { group ->
                        !selectedPhotoUris.all { it in group.uris }
                    }
                    fun finishPeopleAction(action: () -> Unit) {
                        selectMenuOpen = false
                        selectPeopleOpen = false
                        selectMovePersonOpen = false
                        refreshScope.launch {
                            withContext(Dispatchers.IO) {
                                action()
                                MediaInsightsState.publish(loadCachedInsights(context))
                            }
                            selectMode = false
                            selectedUris = emptySet()
                        }
                    }
                        StackedGlassPopup(
                            visible = selectPeopleOpen,
                            anchor = selectPeopleAnchor,
                            widthDp = 262,
                            estimatedHeightDp = 190,
                            horizontalInsetDp = 10,
                            verticalInsetDp = 10,
                            onDismiss = { selectPeopleOpen = false }
                        ) { progress ->
                            Column(
                                modifier = Modifier
                                    .width(262.dp)
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState())
                                    .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                                    .padding(10.dp)
                            ) {
                                if (canAddToPeople) {
                                    MenuRow("Add to People", false, icon = {
                                        PersonIcon(AppTheme.text, Modifier.size(17.dp))
                                    }) {
                                        finishPeopleAction {
                                            addToPeopleManual(context, selectedPhotoUris)
                                        }
                                    }
                                }
                                if (canAddToPets) {
                                    MenuRow("Add to Pets", false, icon = {
                                        CheckIcon(AppTheme.text, Modifier.size(17.dp))
                                    }) {
                                        finishPeopleAction {
                                            addToPetsManual(context, selectedPhotoUris)
                                        }
                                    }
                                }
                                if (targetGroups.isNotEmpty()) {
                                    val anyInGroup = selectedPhotoUris.any { uri ->
                                        insights.personGroups.any { uri in it.uris }
                                    }
                                    MenuRow(
                                        if (anyInGroup) "Move to Person" else "Add to Person",
                                        false,
                                        panah = true,
                                        icon = {
                                            PersonIcon(AppTheme.text, Modifier.size(17.dp))
                                        }
                                    ,
                                        onClickAt = { anchor ->
                                            selectMovePersonAnchor = anchor
                                            selectMovePersonOpen = true
                                        }
                                    ) {}
                                }
                            }
                        }
                        StackedGlassPopup(
                            visible = selectMovePersonOpen,
                            anchor = selectMovePersonAnchor,
                            widthDp = 262,
                            estimatedHeightDp = 320,
                            horizontalInsetDp = 10,
                            verticalInsetDp = 10,
                            onDismiss = { selectMovePersonOpen = false }
                        ) { progress ->
                            Column(
                                modifier = Modifier
                                    .width(262.dp)
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState())
                                    .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                                    .padding(10.dp)
                            ) {
                                targetGroups.forEach { group ->
                                    MenuRow(
                                        (group.name ?: ("Person " + (group.id + 1))) +
                                            " \u00b7 " + group.uris.size,
                                        false,
                                        icon = {
                                            CheckIcon(AppTheme.text, Modifier.size(17.dp))
                                        }
                                    ) {
                                        finishPeopleAction {
                                            moveToPersonGroup(context, selectedPhotoUris, group)
                                        }
                                    }
                                }
                            }
                        }
                }
            }
            if (selectedUris.isNotEmpty()) {
                val selectedRatings = selectedUris.map {
                    mediaRatings[it.toString()] ?: 0
                }
                val commonRating = selectedRatings.firstOrNull()
                    ?.takeIf { rating -> selectedRatings.all { it == rating } }
                    ?: 0
                val anyRated = selectedRatings.any { it > 0 }
                fun applySelectedRating(rating: Int) {
                    val updated = mediaRatings.toMutableMap()
                    selectedUris.forEach { uri ->
                        if (rating in 1..5) {
                            updated[uri.toString()] = rating
                        } else {
                            updated.remove(uri.toString())
                        }
                    }
                    mediaRatings = updated
                    saveMediaRatings(context, updated)
                    selectRatingOpen = false
                }
                StackedGlassPopup(
                    visible = selectRatingOpen,
                    anchor = selectRatingAnchor,
                    widthDp = 262,
                    estimatedHeightDp = 320,
                    horizontalInsetDp = 10,
                    verticalInsetDp = 10,
                    onDismiss = { selectRatingOpen = false }
                ) { progress ->
                    Column(
                        modifier = Modifier
                            .width(262.dp)
                            .liquidGlass(
                                RoundedCornerShape(28.dp),
                                useLens = false,
                                tintAlpha = 0.52f,
                                brightness = -0.12f)
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.22f),
                                RoundedCornerShape(28.dp)
                            )
                            .clickable(
                                interactionSource = remember {
                                    MutableInteractionSource()
                                },
                                indication = null
                            ) {}
                            .padding(16.dp)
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
                                        interactionSource = remember {
                                            MutableInteractionSource()
                                        },
                                        indication = null
                                    ) { selectRatingOpen = false },
                                contentAlignment = Alignment.Center
                            ) {
                                CloseIcon(Color.White, Modifier.size(16.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${selectedUris.size} selected item" +
                                if (selectedUris.size == 1) "" else "s",
                            color = Color(0xFFC7C7CC),
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Choose a star rating for the selected " +
                                "photos and videos. Your rating is saved " +
                                "on this device.",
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
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember {
                                                MutableInteractionSource()
                                            },
                                            indication = null
                                        ) { applySelectedRating(rating) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    StarIcon(
                                        color = if (rating <= commonRating) {
                                            Color(0xFFFFC107)
                                        } else {
                                            Color(0xFF8E8E93)
                                        },
                                        modifier = Modifier.size(32.dp),
                                        filled = rating <= commonRating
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
                                    if (anyRated) {
                                        Color(0xFFFF6B61).copy(alpha = 0.16f)
                                    } else {
                                        Color.White.copy(alpha = 0.08f)
                                    }
                                )
                                .clickable(
                                    interactionSource = remember {
                                        MutableInteractionSource()
                                    },
                                    indication = null,
                                    enabled = anyRated
                                ) { applySelectedRating(0) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Remove Rating",
                                color = if (anyRated) {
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
            }
            val pinnedSaveFrameItem = saveFrameItem
            if (pinnedSaveFrameItem != null) {
                key(pinnedSaveFrameItem.uri) {
                    SaveFramePage(
                        item = pinnedSaveFrameItem,
                        startMs = 0L,
                        onCancel = { saveFrameItem = null },
                        onSaved = { saveFrameItem = null }
                    )
                }
            }
            ShowSelectedSheet(
                visible = showSelectedOpen && selectMode,
                items = selectedItems,
                favorites = favorites,
                columns = gridColumns,
                thumbSize = gridThumbPx,
                onSend = { pendingUris ->
                    selectedUris = pendingUris
                    shareMedia(pendingUris)
                },
                onSelect = { pendingUris ->
                    selectedUris = pendingUris
                    showSelectedOpen = false
                },
                onDismiss = { showSelectedOpen = false }
            )
            PermissionSheet(
                visible = !hasPermission,
                denied = permissionDenied,
                onContinue = { permissionLauncher.launch(requiredPermissions) }
            )
            if (viewerOpen) {
                BackHandler { openedIndex = null; openedItems = emptyList() }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                ) {
                    MediaViewer(
                        items = openedItems,
                        initialIndex = (openedItemIndex ?: 0).coerceIn(0, openedItems.lastIndex),
                        favorites = favorites,
                        fullHdr = fullHdr,
                        zoomToFill = zoomToFill,
                        autoplayMotion = autoplayMotion,
                        loopVideo = loopVideo,
                        showRatingControls = showRatingControls,
                        mediaRatings = mediaRatings,
                        onMediaRatingsChange = { updated ->
                            mediaRatings = updated
                            saveMediaRatings(context, updated)
                        },
                        onFavoritesChange = { favorites = it },
                        onMediaInfoMetadataChanged = {
                            mediaInfoMetadata = loadMediaInfoMetadata(context)
                        },
                        onRecentMediaChanged = {
                            recentlySharedUris = loadRecentMediaUris(
                                context,
                                RECENTLY_SHARED_KEY
                            )
                            recentlyViewedUris = loadRecentMediaUris(
                                context,
                                RECENTLY_VIEWED_KEY
                            )
                        },
                        hiddenUris = hiddenKeys.map { Uri.parse(it) }.toSet(),
                        onToggleHidden = { item -> toggleHide(item) },
                        inTrash = showTrash,
                        onBack = {
                            openedIndex = null
                            openedItems = emptyList()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String?,
    graySubtitle: Boolean = false,
    centerTitleWithActions: Boolean = false,
    modifier: Modifier = Modifier,
    tumindak: @Composable () -> Unit
) {
    val headerTextShadow = if (MolaGlass.plain) {
        null
    } else {
        Shadow(
            color = if (AppTheme.dark) Color.Black.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.55f),
            offset = Offset(0f, 1f),
            blurRadius = 3f
        )
    }
    val titleStyle = TextStyle(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        shadow = headerTextShadow,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    )
    val subtitleStyle = TextStyle(
        fontSize = if (graySubtitle) 12.sp else 15.sp,
        lineHeight = if (graySubtitle) 15.sp else 18.sp,
        fontWeight = if (graySubtitle) FontWeight.Normal else FontWeight.SemiBold,
        shadow = headerTextShadow,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    )
    val layoutMetrics = rememberLayoutMetrics()
    val headerTop = layoutMetrics.headerTop
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = headerTop + 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = if (subtitle != null) layoutMetrics.headerContentHeight else layoutMetrics.collectionsHeaderContentHeight)
                .padding(top = if (centerTitleWithActions) 3.dp else 0.dp)
        ) {
            if (centerTitleWithActions) {
                Box(
                    modifier = Modifier.heightIn(min = layoutMetrics.collectionsHeaderContentHeight),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = title,
                        color = AppTheme.text,
                        style = titleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = title,
                    color = AppTheme.text,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = if (graySubtitle) GrayColor else AppTheme.text,
                    style = subtitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 3.dp)
        ) {
            tumindak()
        }
    }
}

@Composable
fun SegmentOption(name: String, checked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(if (checked) (if (AppTheme.dark) Color.Black else Color.White) else Color.Transparent)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name,
            color = if (checked) AppTheme.text else AppTheme.secondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun MenuRow(
    name: String,
    selected: Boolean,
    panah: Boolean = false,
    icon: (@Composable () -> Unit)? = null,
    onClickAt: ((IntRect) -> Unit)? = null,
    onClick: () -> Unit
) {
    var rowAnchor by remember { mutableStateOf<IntRect?>(null) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(47.dp)
            .then(
                if (onClickAt != null) {
                    Modifier.onGloballyPositioned { coordinates ->
                        val position = coordinates.positionInRoot()
                        rowAnchor = IntRect(
                            position.x.toInt(),
                            position.y.toInt(),
                            position.x.toInt() + coordinates.size.width,
                            position.y.toInt() + coordinates.size.height
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(15.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                val anchor = rowAnchor
                if (onClickAt != null && anchor != null) onClickAt(anchor) else onClick()
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(16.dp), contentAlignment = Alignment.Center) {
            if (selected) CheckIcon(AppTheme.text, Modifier.size(14.dp))
        }
        if (icon != null) {
            Spacer(modifier = Modifier.width(4.dp))
            Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                icon.invoke()
            }
            Spacer(modifier = Modifier.width(4.dp))
        } else {
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(text = name, color = AppTheme.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (panah) ChevronIcon(GrayColor, Modifier.size(14.dp))
    }
}

@Composable
fun MenuSegmentOption(name: String, checked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(17.dp))
            .background(if (checked) AppTheme.overlay.copy(alpha = 0.30f) else Color.Transparent)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name,
            color = if (checked) AppTheme.text else AppTheme.overlay.copy(alpha = 0.85f),
            fontSize = 12.sp
        )
    }
}

@Composable
fun CollectionSection(
    title: String,
    kebukak: Boolean,
    onOpenChange: () -> Unit,
    onTitleClick: () -> Unit,
    extra: @Composable (() -> Unit)? = null,
    item: @Composable () -> Unit
) {
    if (!kebukak) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTitleClick() }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = AppTheme.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(3.dp))
                ChevronIcon(AppTheme.secondary, Modifier.size(17.dp))
            }
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onOpenChange() }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                ChevronIcon(BlueColor, Modifier.size(16.dp))
            }
        }
        return
    }
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTitleClick() }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = AppTheme.text,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(3.dp))
                ChevronIcon(AppTheme.secondary, Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.weight(1f))
            if (extra != null) {
                extra()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Box(
                modifier = Modifier
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onOpenChange() }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                ChevronIcon(BlueColor, Modifier.size(16.dp), down = true)
            }
        }
        item()
    }
}

data class CollectionSectionHeaderState(
    val title: String,
    val subtitle: String,
    val rightLabel: String? = null,
    val onBack: () -> Unit,
    val onRightAction: (() -> Unit)? = null
)

private data class CollectionPageEntry(
    val title: String,
    val subtitle: String = "",
    val coverItem: MediaItem? = null,
    val coverUri: Uri? = null,
    val heart: Boolean = false,
    val icon: String? = null,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionPageCard(entry: CollectionPageEntry, modifier: Modifier, hero: Boolean = false) {
    val context = LocalContext.current
    val hasCover = entry.coverItem != null || entry.coverUri != null
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(if (hero) 20.dp else 16.dp))
            .background(CardColor)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = entry.onClick,
                onLongClick = entry.onLongClick
            )
    ) {
        if (entry.coverItem != null) {
            ThumbImage(
                item = entry.coverItem,
                sizePx = if (hero) 900 else 420,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (entry.coverUri != null) {
            AsyncImage(
                model = remember(entry.coverUri) {
                    ImageRequest.Builder(context).data(entry.coverUri).size(if (hero) 900 else 420).crossfade(false).build()
                },
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (entry.icon != null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (entry.icon) {
                    "map" -> MapIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "trash" -> TrashIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "copy" -> CopyIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "warning" -> WarningIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "person" -> PersonIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "clock" -> ClockIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "share" -> ShareIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "star" -> StarIcon(Color(0xFFFFC107), Modifier.size(if (hero) 44.dp else 30.dp), filled = true)
                    "collections" -> CollectionsIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "library" -> LibraryIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    "video" -> VideoCameraIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                    else -> EyeOffIcon(AppTheme.secondary, Modifier.size(if (hero) 44.dp else 30.dp))
                }
            }
        }
        if (hasCover && entry.title.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(if (hero) 72.dp else 56.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.74f))
                        )
                    )
            )
        }
        if (entry.heart) {
            Box(modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                HeartIcon(if (hasCover) Color.White else AppTheme.text, Modifier.size(17.dp), filled = true)
            }
        }
        if (entry.title.isNotBlank()) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 10.dp, end = 12.dp)
            ) {
                Text(
                    text = entry.title,
                    color = if (hasCover) Color.White else AppTheme.text,
                    fontSize = if (hero) 17.sp else 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.subtitle.isNotBlank()) {
                    Text(
                        text = entry.subtitle,
                        color = if (hasCover) Color.White.copy(alpha = 0.82f) else GrayColor,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionSectionPage(
    title: String,
    subtitle: String,
    heading: String,
    subheading: String,
    hero: CollectionPageEntry?,
    entries: List<CollectionPageEntry>,
    emptyText: String,
    sortLabel: String? = null,
    onSortClick: (() -> Unit)? = null,
    rightLabel: String? = null,
    onRightAction: (() -> Unit)? = null,
    onHeaderChange: (CollectionSectionHeaderState?) -> Unit = {},
    onBack: () -> Unit
) {
    LaunchedEffect(title, subtitle, rightLabel) {
        onHeaderChange(CollectionSectionHeaderState(title, subtitle, rightLabel, onBack, onRightAction))
    }
    val layoutMetrics = rememberLayoutMetrics()
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = layoutMetrics.sectionTop, bottom = layoutMetrics.bottomContent),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(3) }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = heading,
                        color = AppTheme.text,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    ChevronIcon(AppTheme.secondary, Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
        if (hero != null) {
            item(span = { GridItemSpan(3) }) {
                CollectionPageCard(hero, Modifier.fillMaxWidth().height(240.dp), hero = true)
            }
        }
        item(span = { GridItemSpan(3) }) {
            Row(
                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = subheading,
                    color = AppTheme.text,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (sortLabel != null && onSortClick != null) {
                    Text(
                        text = sortLabel,
                        color = BlueColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSortClick() }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                }
            }
        }
        if (entries.isEmpty()) {
            item(span = { GridItemSpan(3) }) {
                LargeCard(title, emptyText, { CollectionsIcon(AppTheme.secondary, Modifier.size(27.dp)) })
            }
        } else {
            items(entries, key = { it.title + "|" + (it.coverItem?.uriString ?: it.coverUri?.toString() ?: it.icon.orEmpty()) }) { entry ->
                CollectionPageCard(entry, Modifier.fillMaxWidth().aspectRatio(0.82f))
            }
        }
    }
}

@Composable
fun LargeCard(
    title: String,
    text: String,
    icon: @Composable () -> Unit,
    corner: @Composable (() -> Unit)? = null,
    onClick: () -> Unit = {}
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardColor)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(16.dp)
    ) {
        Column {
            icon()
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                color = AppTheme.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(text = text, color = GrayColor, fontSize = 14.sp)
        }
        if (corner != null) {
            Box(modifier = Modifier.align(Alignment.TopEnd)) { corner() }
        }
    }
}

@Composable
fun SpecialCard(title: String, item: List<MediaItem>, cardSize: Int = 1, onClick: () -> Unit) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(end = 4.dp)
    ) {
        itemsIndexed(item.take(12), key = { _, media -> media.uri.toString() }, contentType = { _, media -> if (media.video) "video" else "photo" }) { index, media ->
            Box(
                modifier = Modifier
                    .size(listOf(110.dp, 150.dp, 220.dp)[cardSize])
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardColor)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            ) {
                ThumbImage(
                    item = media,
                    sizePx = listOf(330, 450, 660)[cardSize],
                    contentDescription = media.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (index == 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.74f))
                                )
                            )
                    )
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 12.dp, bottom = 10.dp, end = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SmallPill(name: String, onClick: () -> Unit = {}) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(50))
            .background(CardColor)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = name, color = BlueColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun selectMemories(
    items: List<MediaItem>,
    favorites: Set<Uri>,
    locationUris: Set<String>,
    profileName: String? = null,
    profileUris: Set<String> = emptySet()
): Pair<String, List<MediaItem>> {
    if (items.isEmpty()) return "Memories" to emptyList()
    fun withProfile(label: String, selected: List<MediaItem>): Pair<String, List<MediaItem>> {
        if (profileName.isNullOrBlank() || profileUris.isEmpty()) return label to selected
        val sorted = selected.sortedByDescending { it.uriString in profileUris }
        return if (sorted.any { it.uriString in profileUris }) {
            "Memories with $profileName" to sorted
        } else {
            label to sorted
        }
    }
    val today = Calendar.getInstance()
    fun millisOf(item: MediaItem): Long =
        if (item.dateTakenMillis > 0) item.dateTakenMillis else item.timestampSeconds * 1000
    val sameDay = mutableListOf<MediaItem>()
    val sameMonth = mutableListOf<MediaItem>()
    val calendar = Calendar.getInstance()
    for (item in items) {
        calendar.timeInMillis = millisOf(item)
        if (calendar.get(Calendar.YEAR) < today.get(Calendar.YEAR) &&
            calendar.get(Calendar.MONTH) == today.get(Calendar.MONTH)
        ) {
            sameMonth += item
            if (calendar.get(Calendar.DAY_OF_MONTH) == today.get(Calendar.DAY_OF_MONTH)) {
                sameDay += item
            }
        }
    }
    if (sameDay.isNotEmpty()) return withProfile("Today's Memories", sameDay)
    if (sameMonth.isNotEmpty()) return withProfile("This Month in Previous Years", sameMonth)
    val olderThanMonth = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
    val favoriteMemories = items.filter { it.uri in favorites && millisOf(it) < olderThanMonth }
    if (favoriteMemories.isNotEmpty()) return withProfile("Favorite Memories", favoriteMemories)
    val placeMemories = items.filter {
        it.uri.toString() in locationUris && millisOf(it) < olderThanMonth
    }
    if (placeMemories.isNotEmpty()) return withProfile("Places You've Been", placeMemories)
    val profilePhotos = items.filter { !it.video && it.uriString in profileUris }
    val highlights = (profilePhotos + items.filter { !it.video && it.uriString !in profileUris }
        .sortedByDescending { it.widthPx.toLong() * it.heightPx })
        .distinctBy { it.uriString }
        .take(24)
    if (highlights.isNotEmpty()) return withProfile("Highlights from Your Library", highlights)
    return withProfile("Memories", items.take(24))
}

@Composable
fun IndexingCard(percent: Float) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 11.dp, bottom = 8.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(CardColor.copy(alpha = if (AppTheme.dark) 0.72f else 0.88f))
            .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.14f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Indexing",
                color = AppTheme.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.width(6.dp))
            var showInfo by remember { mutableStateOf(false) }
            Box {
                Box(
                    modifier = Modifier
                        .offset(y = 0.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .border(MolaGlass.borderWidth, GrayColor.copy(alpha = 0.6f), CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showInfo = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "?",
                        color = GrayColor,
                        fontSize = 10.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (showInfo) {
                    val popupOffsetY = with(androidx.compose.ui.platform.LocalDensity.current) {
                        24.dp.roundToPx()
                    }
                    Popup(
                        alignment = Alignment.TopStart,
                        offset = IntOffset(0, popupOffsetY),
                        onDismissRequest = { showInfo = false },
                        properties = PopupProperties(
                            focusable = true,
                            dismissOnBackPress = true,
                            dismissOnClickOutside = true
                        )
                    ) {
                        val popupShape = RoundedCornerShape(20.dp)
                        Column(
                            modifier = Modifier
                                .width(264.dp)
                                .shadow(12.dp, popupShape)
                                .clip(popupShape)
                                .background(
                                    CardColor.copy(alpha = if (AppTheme.dark) 0.92f else 0.94f)
                                )
                                .border(
                                    0.5.dp,
                                    AppTheme.overlay.copy(alpha = 0.14f),
                                    popupShape
                                )
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = "Why indexing?",
                                color = AppTheme.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Indexing detects your media. It may feel heavy while it runs, but the process runs in the background.",
                                color = GrayColor,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = id.mola.galery.data.MolaNotifications.percentLabel(percent),
                color = AppTheme.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(AppTheme.text.copy(alpha = 0.18f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((percent / 100f).coerceIn(0f, 1f))
                    .height(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(BlueColor)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = buildAnnotatedString {
                append("Indexing runs in the background. If it stops, ")
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "battery",
                        styles = TextLinkStyles(
                            style = SpanStyle(color = BlueColor, fontWeight = FontWeight.SemiBold)
                        )
                    ) {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    android.net.Uri.parse("package:" + context.packageName)
                                )
                            )
                        }.onFailure {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                )
                            }
                        }
                    }
                ) {
                    append("disable battery restriction")
                }
                append(" for Mola.")
            },
            color = GrayColor,
            fontSize = 13.sp
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CollectionsScreen(
    listState: LazyListState,
    allItems: List<MediaItem>,
    favorites: Set<Uri>,
    mediaRatings: Map<String, Int> = emptyMap(),
    recentlySharedUris: List<String> = emptyList(),
    recentlyViewedUris: List<String> = emptyList(),
    memoryItems: List<MediaItem>,
    memoryLabel: String,
    peopleItems: List<MediaItem>,
    peopleByUri: Map<String, MediaItem> = emptyMap(),
    petItems: List<MediaItem>,
    personGroups: List<PersonGroup> = emptyList(),
    tripItems: List<MediaItem>,
    featuredItems: List<MediaItem> = emptyList(),
    wallpaperItems: List<MediaItem> = emptyList(),
    insights: MediaInsights = MediaInsights(),
    insightsScanning: Boolean,
    indexingPercent: Float?,
    onSpecialClick: (String) -> Unit,
    onShareClick: () -> Unit,
    openSections: Map<String, Boolean>,
    collectionsCardSize: Int,
    featuredContent: Boolean,
    onUtilityClick: (String) -> Unit,
    onOpenSectionsChange: (Map<String, Boolean>) -> Unit,
    onAlbumClick: (String) -> Unit,
    onAlbumLongClick: (String, MediaItem?, Int) -> Unit,
    onMediaTypeClick: (Int) -> Unit,
    onFavoritesClick: () -> Unit,
    onRecentClick: () -> Unit,
    onCreateAlbumClick: () -> Unit,
    onSectionPageChange: (Boolean) -> Unit = {},
    onSectionHeaderChange: (CollectionSectionHeaderState?) -> Unit = {},
    sectionPageResetToken: Int = 0,
    detailOpen: Boolean = false
) {
    val context = LocalContext.current
    val layoutMetrics = rememberLayoutMetrics()
    val preferences = remember { context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE) }
    var collectionsDerived by remember { mutableStateOf(CollectionsDerived()) }
    LaunchedEffect(allItems, favorites, tripItems, mediaRatings, recentlySharedUris, recentlyViewedUris) {
        val items = allItems
        val favoriteSet = favorites
        val trips = tripItems
        val ratings = mediaRatings
        val sharedUris = recentlySharedUris
        val viewedUris = recentlyViewedUris
        collectionsDerived = withContext(Dispatchers.Default) {
            val byUri = items.associateBy { it.uriString }
            val recentThreshold = System.currentTimeMillis() / 1000 - 7L * 24 * 3600
            CollectionsDerived(
                albumList = items.groupBy { it.album }.entries.sortedByDescending { it.value.size },
                recentlySharedItems = sharedUris.mapNotNull { byUri[it] },
                recentlyViewedItems = viewedUris.mapNotNull { byUri[it] },
                recentDayItems = items.filter { it.timestampSeconds >= recentThreshold },
                photoItems = items.filter { !it.video },
                videoItems = items.filter { it.video },
                screenshotItems = items.filter { it.album.contains("Screenshot", true) },
                pinnedCovers = mapOf(
                    "Favorites" to items.filter { it.uri in favoriteSet }.maxByOrNull { it.timestampSeconds },
                    "Rated" to items.filter { (ratings[it.uriString] ?: 0) > 0 }
                        .maxWithOrNull(
                            compareBy<MediaItem> { ratings[it.uriString] ?: 0 }
                                .thenBy { it.timestampSeconds }
                        ),
                    "Recently Saved" to items.maxByOrNull { it.timestampSeconds },
                    "Map" to trips.maxByOrNull { it.timestampSeconds }
                )
            )
        }
    }
    val albumList = collectionsDerived.albumList
    val recentlySharedItems = collectionsDerived.recentlySharedItems
    val recentlyViewedItems = collectionsDerived.recentlyViewedItems
    var visiblePinned by remember {
        val saved = preferences.getStringSet(
            "pinned_visible",
            setOf("Favorites", "Rated", "Recently Saved", "Map")
        )!!.toSet()
        val migrated = if (preferences.getBoolean("pinned_rated_added", false)) {
            saved
        } else {
            preferences.edit().putBoolean("pinned_rated_added", true).apply()
            saved + "Rated"
        }
        mutableStateOf(migrated)
    }
    var editPinnedMode by remember { mutableStateOf(false) }
    var createdAlbums by remember {
        mutableStateOf(preferences.getStringSet("created_albums", emptySet())!!.toSet())
    }
    val defaultOrder = listOf("memories", "pinned", "album", "people", "featured", "shared", "recent_days", "trips", "media_types", "utilities", "wallpaper")
    var sectionOrder by remember {
        val saved = preferences.getString("section_order", null)
            ?.split(",")
            ?.filter { it in defaultOrder }
            ?.distinct()
            .orEmpty()
        val migrated = if (saved.isEmpty()) {
            defaultOrder
        } else {
            saved.toMutableList().apply {
                if ("media_types" !in this) {
                    val utilitiesIndex = indexOf("utilities")
                    if (utilitiesIndex >= 0) {
                        add(utilitiesIndex, "media_types")
                    } else {
                        add("media_types")
                    }
                }
                defaultOrder.forEach { id ->
                    if (id !in this) add(id)
                }
            }
        }
        mutableStateOf(migrated)
    }
    var reorderMode by remember { mutableStateOf(false) }
    var sectionPage by remember { mutableStateOf<String?>(null) }
    var peopleSortByName by remember { mutableStateOf(false) }
    fun openSectionPage(id: String) {
        sectionPage = id
        onSectionPageChange(true)
    }
    fun closeSectionPage() {
        sectionPage = null
        onSectionPageChange(false)
    }
    BackHandler(enabled = sectionPage != null && !detailOpen) { closeSectionPage() }
    LaunchedEffect(sectionPageResetToken) {
        if (sectionPageResetToken > 0 && sectionPage != null) closeSectionPage()
    }
    LaunchedEffect(sectionPage) {
        if (sectionPage == null) onSectionHeaderChange(null)
    }
    val sectionName = mapOf(
        "memories" to "Memories", "pinned" to "Pinned", "album" to "Albums",
        "people" to "People & Pets", "featured" to "Featured Photos",
        "shared" to "Shared Albums", "recent_days" to "Recent Days",
        "trips" to "Trips", "media_types" to "Media Types",
        "utilities" to "Utilities", "wallpaper" to "Wallpaper Suggestions"
    )
    val recentDayItems = collectionsDerived.recentDayItems
    val photoItems = collectionsDerived.photoItems
    val videoItems = collectionsDerived.videoItems
    val screenshotItems = collectionsDerived.screenshotItems
    val pinnedCovers = collectionsDerived.pinnedCovers
    fun toggleSection(id: String) {
        onOpenSectionsChange(openSections + (id to !(openSections[id] ?: true)))
    }
    fun onPinnedChange(name: String) {
        visiblePinned = if (name in visiblePinned) visiblePinned - name else visiblePinned + name
        preferences.edit().putStringSet("pinned_visible", visiblePinned).apply()
    }
    fun moveSection(id: String, arah: Int) {
        val index = sectionOrder.indexOf(id)
        val target = index + arah
        if (index < 0 || target !in sectionOrder.indices) return
        sectionOrder = sectionOrder.toMutableList().apply {
            val draggedSection = removeAt(index)
            add(target, draggedSection)
        }
        preferences.edit().putString("section_order", sectionOrder.joinToString(",")).apply()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val currentSectionPage = sectionPage
        if (currentSectionPage != null) {
            fun mediaEntries(items: List<MediaItem>, special: String): List<CollectionPageEntry> =
                items.map { media ->
                    CollectionPageEntry(
                        title = "",
                        coverItem = media,
                        heart = media.uri in favorites,
                        onClick = { onSpecialClick(special) }
                    )
                }
            fun countLabel(count: Int): String = "$count Item" + if (count == 1) "" else "s"
            when (currentSectionPage) {
                "people" -> {
                    val sortedGroups = if (peopleSortByName) {
                        personGroups.sortedBy { (it.name ?: "Person ${it.id + 1}").lowercase() }
                    } else {
                        personGroups.sortedByDescending { it.uris.size }
                    }
                    CollectionSectionPage(
                        title = "People & Pets",
                        subtitle = if (insightsScanning) "Finding People & Pets" else countLabel(peopleItems.size + petItems.size),
                        heading = "Groups",
                        subheading = "People",
                        hero = CollectionPageEntry(
                            title = "People",
                            subtitle = countLabel(peopleItems.size),
                            coverItem = peopleItems.firstOrNull(),
                            icon = "person",
                            onClick = { onSpecialClick("people") }
                        ),
                        entries = listOf(
                            CollectionPageEntry(
                                title = "Pets",
                                subtitle = countLabel(petItems.size),
                                coverItem = petItems.firstOrNull(),
                                icon = "person",
                                onClick = { onSpecialClick("pets") }
                            )
                        ) + sortedGroups.map { group ->
                            val cover = group.coverUri?.let { peopleByUri[it] }
                                ?: group.uris.firstNotNullOfOrNull { peopleByUri[it] }
                            val coverUri = cover?.uri ?: if (group.profile) {
                                profileImageFile(context).takeIf { it.exists() }?.let { Uri.fromFile(it) }
                            } else {
                                null
                            }
                            CollectionPageEntry(
                                title = group.name ?: "Person ${group.id + 1}",
                                subtitle = countLabel(group.uris.size),
                                coverItem = cover,
                                coverUri = if (cover == null) coverUri else null,
                                heart = group.profile || !group.name.isNullOrBlank(),
                                icon = "person",
                                onClick = { onSpecialClick("person:" + group.id) }
                            )
                        },
                        emptyText = "People and pets found in your library will appear here.",
                        sortLabel = "Sort",
                        onSortClick = { peopleSortByName = !peopleSortByName },
                        onHeaderChange = onSectionHeaderChange,
                        onBack = { closeSectionPage() }
                    )
                }
                "album" -> {
                    val albumEntries = albumList.map { (albumName, albumItems) ->
                        CollectionPageEntry(
                            title = albumName,
                            subtitle = countLabel(albumItems.size),
                            coverItem = albumItems.firstOrNull(),
                            icon = "collections",
                            onClick = { onAlbumClick(albumName) },
                            onLongClick = { onAlbumLongClick(albumName, albumItems.firstOrNull(), albumItems.size) }
                        )
                    } + createdAlbums.filter { created -> albumList.none { it.key == created } }.sorted().map { albumName ->
                        CollectionPageEntry(
                            title = albumName,
                            subtitle = countLabel(0),
                            icon = "collections",
                            onClick = { onAlbumClick(albumName) },
                            onLongClick = { onAlbumLongClick(albumName, null, 0) }
                        )
                    }
                    CollectionSectionPage(
                        title = "Albums",
                        subtitle = countLabel(albumEntries.size).replace("Item", "Album"),
                        heading = "Albums",
                        subheading = "All Albums",
                        hero = albumEntries.firstOrNull(),
                        entries = albumEntries.drop(1),
                        emptyText = "Albums will appear here when added to your library.",
                        rightLabel = "+",
                        onRightAction = { onCreateAlbumClick() },
                        onHeaderChange = onSectionHeaderChange,
                        onBack = { closeSectionPage() }
                    )
                }
                "pinned" -> {
                    val pinnedEntries = listOf("Favorites", "Rated", "Recently Saved", "Map")
                        .filter { editPinnedMode || it in visiblePinned }
                        .map { pinnedName ->
                            CollectionPageEntry(
                                title = pinnedName,
                                coverItem = pinnedCovers[pinnedName],
                                heart = pinnedName == "Favorites",
                                icon = when (pinnedName) { "Map" -> "map"; "Rated" -> "star"; else -> "clock" },
                                onClick = {
                                    if (editPinnedMode) {
                                        onPinnedChange(pinnedName)
                                    } else {
                                        when (pinnedName) {
                                            "Favorites" -> onFavoritesClick()
                                            "Rated" -> onSpecialClick("rated")
                                            "Recently Saved" -> onRecentClick()
                                            else -> onUtilityClick("Map")
                                        }
                                    }
                                }
                            )
                        }
                    CollectionSectionPage(
                        title = "Pinned",
                        subtitle = countLabel(pinnedEntries.size),
                        heading = "Pinned",
                        subheading = "All Pinned",
                        hero = pinnedEntries.firstOrNull(),
                        entries = pinnedEntries.drop(1),
                        emptyText = "Nothing is pinned. Tap Edit to choose.",
                        rightLabel = if (editPinnedMode) "Done" else "Edit",
                        onRightAction = { editPinnedMode = !editPinnedMode },
                        onHeaderChange = onSectionHeaderChange,
                        onBack = { closeSectionPage() }
                    )
                }
                "media_types" -> {
                    val mediaTypeEntries = listOf(
                        CollectionPageEntry(
                            title = "Photos",
                            subtitle = countLabel(photoItems.size),
                            coverItem = photoItems.firstOrNull(),
                            icon = "library",
                            onClick = { onMediaTypeClick(1) }
                        ),
                        CollectionPageEntry(
                            title = "Videos",
                            subtitle = countLabel(videoItems.size),
                            coverItem = videoItems.firstOrNull(),
                            icon = "video",
                            onClick = { onMediaTypeClick(2) }
                        ),
                        CollectionPageEntry(
                            title = "Screenshots",
                            subtitle = countLabel(screenshotItems.size),
                            coverItem = screenshotItems.firstOrNull(),
                            icon = "library",
                            onClick = { onMediaTypeClick(3) }
                        )
                    )
                    CollectionSectionPage(
                        title = "Media Types",
                        subtitle = countLabel(mediaTypeEntries.size).replace("Item", "Type"),
                        heading = "Media Types",
                        subheading = "All Media Types",
                        hero = mediaTypeEntries.firstOrNull(),
                        entries = mediaTypeEntries.drop(1),
                        emptyText = "Media types will appear here when available.",
                        onHeaderChange = onSectionHeaderChange,
                        onBack = { closeSectionPage() }
                    )
                }
                "utilities" -> {
                    val utilityEntries = listOf(
                        CollectionPageEntry("Hidden", icon = "eye", onClick = { onUtilityClick("Hidden") }),
                        CollectionPageEntry("Map", coverItem = tripItems.firstOrNull(), icon = "map", onClick = { onUtilityClick("Map") }),
                        CollectionPageEntry("Recently Deleted", icon = "trash", onClick = { onUtilityClick("Recently Deleted") }),
                        CollectionPageEntry("Duplicates", icon = "copy", onClick = { onUtilityClick("Duplicates") }),
                        CollectionPageEntry("Damaged Files", icon = "warning", onClick = { onUtilityClick("Damaged Files") }),
                        CollectionPageEntry("Low Quality Media", icon = "eye", onClick = { onUtilityClick("Low Quality Media") }),
                        CollectionPageEntry(
                            "Recently Shared",
                            subtitle = countLabel(recentlySharedItems.size),
                            coverItem = recentlySharedItems.firstOrNull(),
                            icon = "share",
                            onClick = { onUtilityClick("Recently Shared") }
                        ),
                        CollectionPageEntry(
                            "Recently Viewed",
                            subtitle = countLabel(recentlyViewedItems.size),
                            coverItem = recentlyViewedItems.firstOrNull(),
                            icon = "clock",
                            onClick = { onUtilityClick("Recently Viewed") }
                        )
                    )
                    CollectionSectionPage(
                        title = "Utilities",
                        subtitle = countLabel(utilityEntries.size),
                        heading = "Utilities",
                        subheading = "All Utilities",
                        hero = utilityEntries.firstOrNull(),
                        entries = utilityEntries.drop(1),
                        emptyText = "Utilities will appear here.",
                        onHeaderChange = onSectionHeaderChange,
                        onBack = { closeSectionPage() }
                    )
                }
                "shared" -> {
                    CollectionSectionPage(
                        title = "Shared Albums",
                        subtitle = "Pick photos and videos to share",
                        heading = "Shared Albums",
                        subheading = "Pick to Share",
                        hero = CollectionPageEntry(
                            title = "Start Sharing",
                            subtitle = "Pick photos and videos in Library",
                            coverItem = allItems.firstOrNull(),
                            icon = "person",
                            onClick = { onShareClick() }
                        ),
                        entries = allItems.take(60).map { media ->
                            CollectionPageEntry(
                                title = "",
                                coverItem = media,
                                heart = media.uri in favorites,
                                onClick = { onShareClick() }
                            )
                        },
                        emptyText = "Photos and videos you can share will appear here.",
                        onHeaderChange = onSectionHeaderChange,
                        onBack = { closeSectionPage() }
                    )
                }
                else -> {
                    val pageItems = when (currentSectionPage) {
                        "memories" -> memoryItems
                        "featured" -> featuredItems
                        "recent_days" -> recentDayItems
                        "trips" -> tripItems
                        "wallpaper" -> wallpaperItems
                        else -> emptyList()
                    }
                    val pageTitle = sectionName[currentSectionPage].orEmpty()
                    val mediaPageEntries = mediaEntries(pageItems, currentSectionPage)
                    CollectionSectionPage(
                        title = pageTitle,
                        subtitle = if (currentSectionPage == "memories") memoryLabel else countLabel(pageItems.size),
                        heading = if (currentSectionPage == "memories") memoryLabel else pageTitle,
                        subheading = pageTitle,
                        hero = mediaPageEntries.firstOrNull()?.copy(
                            title = if (currentSectionPage == "memories") memoryLabel else pageTitle,
                            subtitle = countLabel(pageItems.size)
                        ),
                        entries = mediaPageEntries.drop(1),
                        emptyText = "$pageTitle will appear here when available.",
                        onHeaderChange = onSectionHeaderChange,
                        onBack = { closeSectionPage() }
                    )
                }
            }
        } else if (reorderMode) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = layoutMetrics.collectionsTop, start = 16.dp, end = 16.dp, bottom = layoutMetrics.bottomContent),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Reorder",
                            color = AppTheme.text, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        SmallPill("Done") { reorderMode = false }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
                items(sectionOrder, key = { it }, contentType = { it }) { id ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardColor)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sectionName[id].orEmpty(),
                            color = AppTheme.text, fontSize = 16.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { moveSection(id, -1) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ChevronIcon(BlueColor, Modifier.size(20.dp), up = true)
                        }
                        Box(
                            modifier = Modifier
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { moveSection(id, 1) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ChevronIcon(BlueColor, Modifier.size(20.dp), down = true)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = layoutMetrics.collectionsTop, bottom = layoutMetrics.bottomContent)
            ) {
                if (indexingPercent != null) {
                    item(key = "indexing", contentType = "indexing") {
                        IndexingCard(indexingPercent)
                    }
                }
                items(sectionOrder, key = { it }) { id ->
                    when (id) {
                        "memories" -> CollectionSection("Memories", openSections["memories"] == true, { toggleSection("memories") }, { openSectionPage("memories") }) {
                            if (memoryItems.isEmpty()) {
                                LargeCard(
                                    "No Memories",
                                    "Memories from your library will appear here.",
                                    { ClockIcon(AppTheme.secondary, Modifier.size(27.dp)) }
                                )
                            } else {
                                SpecialCard(memoryLabel, memoryItems, collectionsCardSize) { onSpecialClick("memories") }
                            }
                        }
                        "pinned" -> CollectionSection(
                            "Pinned", openSections["pinned"] == true, { toggleSection("pinned") }, { openSectionPage("pinned") },
                            extra = {
                                SmallPill(if (editPinnedMode) "Done" else "Edit") {
                                    editPinnedMode = !editPinnedMode
                                }
                            }
                        ) {
                            val pinnedList = listOf("Favorites", "Rated", "Recently Saved", "Map")
                                .filter { editPinnedMode || it in visiblePinned }
                            if (pinnedList.isEmpty()) {
                                Text(
                                    text = "Nothing is pinned. Tap Edit to choose.",
                                    color = GrayColor, fontSize = 14.sp,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                )
                            } else {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(end = 4.dp)
                                ) {
                                    items(pinnedList, key = { it }, contentType = { "pinned" }) { pinnedName ->
                                        PinnedCard(
                                            pinnedName,
                                            pinnedName == "Favorites",
                                            pinnedCovers[pinnedName]?.uri,
                                            pinnedName == "Map",
                                            star = pinnedName == "Rated",
                                            modifier = Modifier
                                                .width(listOf(110.dp, 150.dp, 220.dp)[collectionsCardSize])
                                                .alpha(
                                                    if (editPinnedMode && pinnedName !in visiblePinned) 0.35f else 1f
                                                ),
                                            coverItem = pinnedCovers[pinnedName],
                                            cardHeight = listOf(110.dp, 150.dp, 220.dp)[collectionsCardSize]
                                        ) {
                                            if (editPinnedMode) {
                                                onPinnedChange(pinnedName)
                                            } else {
                                                when (pinnedName) {
                                                    "Favorites" -> onFavoritesClick()
                                                    "Rated" -> onSpecialClick("rated")
                                                    "Recently Saved" -> onRecentClick()
                                                    else -> onUtilityClick("Map")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "album" -> CollectionSection(
                            "Albums", openSections["album"] == true, { toggleSection("album") }, { openSectionPage("album") },
                            extra = { SmallPill("Create") { onCreateAlbumClick() } }
                        ) {
                            if (albumList.isEmpty() && createdAlbums.isEmpty()) {
                                LargeCard(
                                    "No Albums Available",
                                    "Albums will appear here when added to your library.",
                                    { CollectionsIcon(AppTheme.secondary, Modifier.size(27.dp)) }
                                )
                            } else {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(end = 4.dp)
                                ) {
                                    items(albumList, key = { it.key }, contentType = { "album" }) { (albumName, albumItems) ->
                                        Box(
                                            modifier = Modifier
                                                                                    .width(listOf(110.dp, 150.dp, 220.dp)[collectionsCardSize])
                                                .height(listOf(110.dp, 150.dp, 220.dp)[collectionsCardSize])
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(CardColor)
                                                .combinedClickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    onClick = { onAlbumClick(albumName) },
                                                    onLongClick = {
                                                        onAlbumLongClick(
                                                            albumName,
                                                            albumItems.firstOrNull(),
                                                            albumItems.size
                                                        )
                                                    }
                                                )
                                        ) {
                                            ThumbImage(
                                                item = albumItems.first(),
                                                sizePx = listOf(330, 450, 660)[collectionsCardSize],
                                                contentDescription = albumName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .fillMaxWidth()
                                                    .height(56.dp)
                                                    .background(
                                                        Brush.verticalGradient(
                                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.74f))
                                                        )
                                                    )
                                            )
                                            Text(
                                                text = albumName,
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(start = 12.dp, bottom = 10.dp, end = 12.dp)
                                            )
                                        }
                                    }
                                    items(createdAlbums.filter { created -> albumList.none { it.key == created } }.sorted(), key = { "created-$it" }) { albumName ->
                                        Box(
                                            modifier = Modifier
                                                                                    .width(listOf(110.dp, 150.dp, 220.dp)[collectionsCardSize])
                                                .height(listOf(110.dp, 150.dp, 220.dp)[collectionsCardSize])
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(CardColor)
                                                .combinedClickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    onClick = { onAlbumClick(albumName) },
                                                    onLongClick = {
                                                        onAlbumLongClick(
                                                            albumName, null, 0
                                                        )
                                                    }
                                                )
                                                .padding(12.dp)
                                        ) {
                                            CollectionsIcon(AppTheme.secondary, Modifier.size(27.dp))
                                            Text(
                                                text = albumName,
                                                color = AppTheme.text,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.align(Alignment.BottomStart)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        "people" -> CollectionSection(
                            "People & Pets", openSections["people"] == true, { toggleSection("people") }, { openSectionPage("people") }
                        ) {
                            if (peopleItems.isEmpty() && petItems.isEmpty() && insightsScanning) {
                                LargeCard(
                                    "Detecting People & Pets",
                                    "Mola is scanning your media on this device. Results will appear here.",
                                    { PersonIcon(AppTheme.secondary, Modifier.size(27.dp)) }
                                )
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    PinnedCard(
                                        if (peopleItems.isEmpty()) "People" else "People \u00b7 ${peopleItems.size}",
                                        false,
                                        peopleItems.firstOrNull()?.uri,
                                        false,
                                        Modifier.weight(1f),
                                        coverItem = peopleItems.firstOrNull()
                                    ) { onSpecialClick("people") }
                                    PinnedCard(
                                        if (petItems.isEmpty()) "Pets" else "Pets \u00b7 ${petItems.size}",
                                        false,
                                        petItems.firstOrNull()?.uri,
                                        false,
                                        Modifier.weight(1f),
                                        coverItem = petItems.firstOrNull()
                                    ) { onSpecialClick("pets") }
                                }
                                if (personGroups.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(
                                            personGroups.take(24),
                                            key = { it.id },
                                            contentType = { "person" }
                                        ) { group ->
                                            val cover = group.coverUri?.let { peopleByUri[it] }
                                                ?: group.uris.firstNotNullOfOrNull { peopleByUri[it] }
                                            val coverUri = cover?.uri ?: if (group.profile) {
                                                profileImageFile(context)
                                                    .takeIf { it.exists() }
                                                    ?.let { Uri.fromFile(it) }
                                            } else {
                                                null
                                            }
                                            PinnedCard(
                                                "${group.name ?: "Person ${group.id + 1}"} \u00b7 ${group.uris.size}",
                                                false,
                                                coverUri,
                                                false,
                                                Modifier.width(110.dp),
                                                coverItem = cover
                                            ) { onSpecialClick("person:" + group.id) }
                                        }
                                    }
                                }
                            }
                        }
                        "featured" -> if (featuredContent) {
                            CollectionSection(
                                "Featured Photos", openSections["featured"] == true, { toggleSection("featured") }, { openSectionPage("featured") }
                            ) {
                                if (featuredItems.isEmpty()) {
                                    LargeCard(
                                        "No Featured Photos Available",
                                        "Favorite and high-resolution photos will appear here.",
                                        { LibraryIcon(AppTheme.secondary, Modifier.size(27.dp)) }
                                    )
                                } else {
                                    SpecialCard("Featured Photos", featuredItems, collectionsCardSize) { onSpecialClick("featured") }
                                }
                            }
                        }
                        "shared" -> CollectionSection(
                            "Shared Albums", openSections["shared"] == true, { toggleSection("shared") }, { openSectionPage("shared") }
                        ) {
                            LargeCard(
                                "Shared Albums",
                                "Pick photos and videos in Library, then share them with people you choose.",
                                { PersonIcon(AppTheme.secondary, Modifier.size(27.dp)) },
                                corner = { SmallPill("Start Sharing") { onShareClick() } }
                            ) { onShareClick() }
                        }
                        "recent_days" -> CollectionSection(
                            "Recent Days", openSections["recent_days"] == true, { toggleSection("recent_days") }, { openSectionPage("recent_days") }
                        ) {
                            if (recentDayItems.isEmpty()) {
                                LargeCard(
                                    "No Days Available",
                                    "No photos or videos added in the last 7 days.",
                                    { ClockIcon(AppTheme.secondary, Modifier.size(27.dp)) }
                                )
                            } else {
                                SpecialCard("Last 7 Days", recentDayItems, collectionsCardSize) { onSpecialClick("recent_days") }
                            }
                        }
                        "trips" -> CollectionSection(
                            "Trips", openSections["trips"] == true, { toggleSection("trips") }, { openSectionPage("trips") }
                        ) {
                            if (tripItems.isEmpty()) {
                                LargeCard(
                                    if (insightsScanning) "Reading Photo Locations" else "No Trips",
                                    if (insightsScanning) {
                                        "Mola is reading location data from your media on this device."
                                    } else {
                                        "Photos with location data or in trip albums will appear here."
                                    },
                                    { MapIcon(AppTheme.secondary, Modifier.size(27.dp)) }
                                )
                            } else {
                                SpecialCard("Trips", tripItems, collectionsCardSize) { onSpecialClick("trips") }
                            }
                        }
                        "media_types" -> CollectionSection(
                            "Media Types", openSections["media_types"] == true,
                            { toggleSection("media_types") }, { openSectionPage("media_types") }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MediaTypeCard(
                                        "Photos",
                                        photoItems.size,
                                        Modifier.weight(1f),
                                        onClick = { onMediaTypeClick(1) }
                                    ) {
                                        LibraryIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                    MediaTypeCard(
                                        "Videos",
                                        videoItems.size,
                                        Modifier.weight(1f),
                                        onClick = { onMediaTypeClick(2) }
                                    ) {
                                        VideoCameraIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                }
                                MediaTypeCard(
                                    "Screenshots",
                                    screenshotItems.size,
                                    Modifier.fillMaxWidth(),
                                    onClick = { onMediaTypeClick(3) }
                                ) {
                                    StackIcon(AppTheme.text, Modifier.size(20.dp))
                                }
                            }
                        }
                        "utilities" -> CollectionSection(
                            "Utilities", openSections["utilities"] == true, { toggleSection("utilities") }, { openSectionPage("utilities") }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    UtilityCard("Hidden", onClick = { onUtilityClick("Hidden") }, locked = true, modifier = Modifier.weight(1f)) {
                                        EyeOffIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                    UtilityCard("Map", onClick = { onUtilityClick("Map") }, locked = false, modifier = Modifier.weight(1f)) {
                                        MapIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    UtilityCard("Recently Deleted", onClick = { onUtilityClick("Recently Deleted") }, locked = true, modifier = Modifier.weight(1f)) {
                                        TrashIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                    UtilityCard("Duplicates", onClick = { onUtilityClick("Duplicates") }, locked = false, modifier = Modifier.weight(1f)) {
                                        CopyIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    UtilityCard("Damaged Files", onClick = { onUtilityClick("Damaged Files") }, locked = false, modifier = Modifier.weight(1f)) {
                                        WarningIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                    UtilityCard("Low Quality Media", onClick = { onUtilityClick("Low Quality Media") }, locked = false, modifier = Modifier.weight(1f)) {
                                        EyeOffIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    UtilityCard("Recently Shared", onClick = { onUtilityClick("Recently Shared") }, locked = false, modifier = Modifier.weight(1f)) {
                                        ShareIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                    UtilityCard("Recently Viewed", onClick = { onUtilityClick("Recently Viewed") }, locked = false, modifier = Modifier.weight(1f)) {
                                        ClockIcon(AppTheme.text, Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                        "wallpaper" -> CollectionSection(
                            "Wallpaper Suggestions", openSections["wallpaper"] == true,
                            { toggleSection("wallpaper") }, { openSectionPage("wallpaper") }
                        ) {
                            if (wallpaperItems.isEmpty()) {
                                LargeCard(
                                    "No Wallpaper Suggestions",
                                    "High-resolution portrait photos will be suggested as wallpaper here.",
                                    { LibraryIcon(AppTheme.secondary, Modifier.size(27.dp)) }
                                )
                            } else {
                                SpecialCard("Wallpaper Suggestions", wallpaperItems, collectionsCardSize) { onSpecialClick("wallpaper") }
                            }
                        }
                    }
                }
                item {
                    Text(
                        text = "Reorder",
                        color = BlueColor,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { reorderMode = true }
                            .padding(horizontal = 20.dp, vertical = 18.dp)
                    )
                }
            }
        }

    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CollectionsOverlay(
    openSections: Map<String, Boolean>,
    collectionsCardSize: Int,
    onCollectionsCardSizeChange: (Int) -> Unit,
    fullHdr: Boolean,
    onFullHdrChange: (Boolean) -> Unit,
    zoomToFill: Boolean,
    onZoomToFillChange: (Boolean) -> Unit,
    featuredContent: Boolean,
    onFeaturedContentChange: (Boolean) -> Unit,
    autoplayMotion: Boolean,
    onAutoplayMotionChange: (Boolean) -> Unit,
    loopVideo: Boolean,
    onLoopVideoChange: (Boolean) -> Unit,
    showRatingControls: Boolean,
    onShowRatingControlsChange: (Boolean) -> Unit,
    hideDamagedFiles: Boolean,
    onHideDamagedFilesChange: (Boolean) -> Unit,
    hideDuplicateFiles: Boolean,
    onHideDuplicateFilesChange: (Boolean) -> Unit,
    hideLowQualityMedia: Boolean,
    onHideLowQualityMediaChange: (Boolean) -> Unit,
    onOpenSectionsChange: (Map<String, Boolean>) -> Unit,
    collectionsMenuOpen: Boolean,
    onCollectionsMenuChange: (Boolean) -> Unit,
    settingsSheetOpen: Boolean,
    onSettingsSheetChange: (Boolean) -> Unit,
    hiddenSettingsOpen: Boolean,
    onHiddenSettingsChange: (Boolean) -> Unit,
    onAboutClick: () -> Unit = {},
    onMediaChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val profileSheetBackdrop = rememberGlassBackdrop()
    val profilePreferences = remember(context) {
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
    }
    var profileName by remember {
        mutableStateOf(profilePreferences.getString("profile_name", null)?.takeIf { it.isNotBlank() } ?: "Mola Galery")
    }
    var editProfileNameOpen by remember { mutableStateOf(false) }
    var profileNameDraft by remember { mutableStateOf(profileName) }
    var profileNameError by remember { mutableStateOf<String?>(null) }
    var profileMessage by remember { mutableStateOf<String?>(null) }
    var profileImageVersion by remember { mutableStateOf(0) }
    val profileScope = rememberCoroutineScope()
    val profileImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        profileScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) {
                        sample *= 2
                    }
                    val decoded = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(
                            it, null,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                    } ?: error("image")
                    val orientation = runCatching {
                        context.contentResolver.openInputStream(uri)?.use {
                            ExifInterface(it).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL
                            )
                        } ?: ExifInterface.ORIENTATION_NORMAL
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                    val rotation = when (orientation) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                    val bitmap = if (rotation == 0f) {
                        decoded
                    } else {
                        val matrix = Matrix().apply { postRotate(rotation) }
                        Bitmap.createBitmap(
                            decoded, 0, 0, decoded.width, decoded.height, matrix, true
                        ).also { if (it != decoded) decoded.recycle() }
                    }
                    try {
                        profileImageFile(context).outputStream().use { output ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
                        }
                        val embedding = extractProfileFaceEmbedding(context, bitmap)
                        saveProfileFaceEmbedding(context, embedding)
                        MediaInsightsState.publish(loadCachedInsights(context))
                        embedding != null
                    } finally {
                        bitmap.recycle()
                    }
                }.getOrNull()
            }
            profileImageVersion++
            profileMessage = when {
                result == null -> "That image could not be used as your profile photo."
                result -> "Indexing will match this face as $profileName in People and Memories."
                isMolaLighterIndexEnabled(context) ->
                    "Profile photo saved. Turn off Mola Lighter Index so indexing can match this face."
                !IndexingModel.isDownloaded(context) ->
                    "Profile photo saved. Download Mola Indexing Feature so indexing can match this face."
                else -> "Profile photo saved, but no clear face was detected for matching."
            }
        }
    }
    BackHandler(enabled = editProfileNameOpen || hiddenSettingsOpen || settingsSheetOpen || collectionsMenuOpen) {
        if (editProfileNameOpen) editProfileNameOpen = false
        else if (hiddenSettingsOpen) onHiddenSettingsChange(false)
        else if (settingsSheetOpen) onSettingsSheetChange(false) else onCollectionsMenuChange(false)
    }
    Box(modifier = Modifier.fillMaxSize()) {
            ScreenHeader(
            title = "Collections",
            subtitle = null,
            centerTitleWithActions = true,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .liquidGlass(
                    RoundedCornerShape(0.dp),
                    useLens = false,
                    tintAlpha = 0.08f,
                    blurDp = 1.2f,
                    brightness = 0f,
                    saturationBoost = 0.15f,
                    showShadow = false
                )
        ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .liquidGlass(CircleShape, tintAlpha = 0.14f, blurDp = 1.5f, brightness = 0f, saturationBoost = 0.15f, showShadow = false, pressEffect = true)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onCollectionsMenuChange(!collectionsMenuOpen) },
                    contentAlignment = Alignment.Center
                ) {
                    EllipsisIcon(AppTheme.text, Modifier.size(21.dp))
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .liquidGlass(CircleShape, tintAlpha = 0.14f, blurDp = 1.5f, brightness = 0f, saturationBoost = 0.15f, showShadow = false, pressEffect = true)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSettingsSheetChange(true) },
                            onLongClick = { onHiddenSettingsChange(true) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    PersonIcon(AppTheme.text, Modifier.size(21.dp))
                }
            }

    if (collectionsMenuOpen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onCollectionsMenuChange(false) }
        )
    }
    AnimatedVisibility(
        visible = collectionsMenuOpen,
        enter = fadeIn(tween(MolaGlass.duration(220))),
        exit = fadeOut(tween(MolaGlass.duration(240))),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(top = 8.dp, end = 68.dp)
    ) {
        val menuProgress = rememberFluidPopupProgress(collectionsMenuOpen)
        Column(
            modifier = Modifier
                .fluidGlassPopup(menuProgress, TransformOrigin(0.92f, 0.03f))
                .width(240.dp)
                .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                listOf(0, 1, 2).forEach { ukuran ->
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (collectionsCardSize == ukuran) AppTheme.overlay.copy(alpha = 0.30f) else Color.Transparent)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onCollectionsCardSizeChange(ukuran) },
                        contentAlignment = Alignment.Center
                    ) {
                        GridIcon(AppTheme.text, Modifier.size(listOf(14.dp, 18.dp, 22.dp)[ukuran]))
                    }
                }
            }
            MenuRow("Show All", openSections.values.all { it }) {
                onOpenSectionsChange(openSections.mapValues { true })
                onCollectionsMenuChange(false)
            }
            MenuRow("Collapse All", openSections.values.none { it }) {
                onOpenSectionsChange(openSections.mapValues { false })
                onCollectionsMenuChange(false)
            }
        }
    }

    if (settingsSheetOpen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSettingsSheetChange(false) }
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.88f).dp)
                .liquidGlass(
                    RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
                    useLens = false,
                    tintAlpha = 0.58f,
                    blurDp = 28f,
                    exportedBackdrop = profileSheetBackdrop
                )
                .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                if (profileName.equals("Mola Galery", true)) {
                                    profileNameDraft = ""
                                    profileNameError = "Change your name first before set profile icon"
                                    editProfileNameOpen = true
                                } else {
                                    profileImageLauncher.launch(arrayOf("image/*"))
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(AppTheme.text),
                            contentAlignment = Alignment.Center
                        ) {
                            val profileFile = remember(profileImageVersion) {
                                profileImageFile(context).takeIf { it.exists() }
                            }
                            if (profileFile != null) {
                                AsyncImage(
                                    model = remember(profileFile, profileImageVersion) {
                                        ImageRequest.Builder(context)
                                            .data(profileFile)
                                            .memoryCacheKey("profile-image-$profileImageVersion")
                                            .diskCacheKey("profile-image-$profileImageVersion")
                                            .size(384)
                                            .crossfade(false)
                                            .build()
                                    },
                                    contentDescription = profileName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                PersonIcon(AppTheme.bg, Modifier.size(56.dp))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(AppTheme.card2)
                                .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            PencilIcon(AppTheme.text, Modifier.size(14.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier.widthIn(max = 260.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = profileName,
                            color = AppTheme.text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .offset(x = 38.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    profileNameDraft =
                                        if (profileName.equals("Mola Galery", true)) "" else profileName
                                    profileNameError = null
                                    editProfileNameOpen = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            PencilIcon(AppTheme.text, Modifier.size(17.dp))
                        }
                    }
                    if (profileMessage != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = profileMessage.orEmpty(),
                            color = GrayColor,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(39.dp)
                        .clip(CircleShape)
                        .background(AppTheme.card2)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSettingsSheetChange(false) },
                    contentAlignment = Alignment.Center
                ) {
                    CloseIcon(AppTheme.text, Modifier.size(16.dp))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            SettingsRow("View Full HDR", fullHdr, onFullHdrChange, profileSheetBackdrop)
            Text(
                text = "Automatically adjust the display to show the full dynamic range (HDR) of photos.",
                color = GrayColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
            SettingsRow("Zoom to Fill Screen", zoomToFill, onZoomToFillChange, profileSheetBackdrop)
            Text(
                text = "When viewing a photo, hide everything else and focus on the image.",
                color = GrayColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
            SettingsRow("Show Featured Content", featuredContent, onFeaturedContentChange, profileSheetBackdrop)
            Spacer(modifier = Modifier.height(10.dp))
            SettingsRow("Autoplay Motion", autoplayMotion, onAutoplayMotionChange, profileSheetBackdrop)
            Spacer(modifier = Modifier.height(10.dp))
            SettingsRow("Loop Video", loopVideo, onLoopVideoChange, profileSheetBackdrop)
            Spacer(modifier = Modifier.height(10.dp))
            SettingsRow("Show Rating Controls", showRatingControls, onShowRatingControlsChange, profileSheetBackdrop)
            Text(
                text = "Add Rating to the three-dot menu in the viewer, select mode, and the press-and-hold grid menu so you can rate photos and videos from 1 to 5 stars.",
                color = GrayColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
            SettingsRow("Hide Damaged Files", hideDamagedFiles, onHideDamagedFilesChange, profileSheetBackdrop)
            Text(
                text = "Hide photos and videos that could not be read from Library, Search, and Collections. They stay listed under Utilities, Damaged Files.",
                color = GrayColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
            SettingsRow("Hide Duplicate Files", hideDuplicateFiles, onHideDuplicateFilesChange, profileSheetBackdrop)
            Text(
                text = "Keep only the best copy of each duplicate group in Library, Search, and Collections. All copies stay listed under Utilities, Duplicates.",
                color = GrayColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
            SettingsRow("Hide Low Quality Media", hideLowQualityMedia, onHideLowQualityMediaChange, profileSheetBackdrop)
            Text(
                text = "Hide blurry, poorly exposed, or very small photos and low-resolution videos from Library, Search, and Collections. They stay listed under Utilities, Low Quality Media.",
                color = GrayColor,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
            Spacer(modifier = Modifier.height(18.dp))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "About Mola",
                    color = BlueColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onAboutClick() }
                        .padding(horizontal = 22.dp, vertical = 12.dp)
                )
            }
        }
    }
    if (editProfileNameOpen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { editProfileNameOpen = false }
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(22.dp)
            ) {
                Text(text = "Edit Name", color = AppTheme.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.overlay.copy(alpha = 0.10f))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (profileNameDraft.isEmpty()) {
                        Text(text = "Your name", color = GrayColor, fontSize = 16.sp)
                    }
                    BasicTextField(
                        value = profileNameDraft,
                        onValueChange = {
                            profileNameDraft = it.take(40)
                            profileNameError = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = AppTheme.text, fontSize = 16.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (profileNameError != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = profileNameError.orEmpty(),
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
                    GlassPopupButton("Cancel", null, Modifier.weight(1f)) { editProfileNameOpen = false }
                    GlassPopupButton("Save", Color(0xFF0055D4), Modifier.weight(1f)) {
                        val cleanName = profileNameDraft.trim()
                        if (cleanName.isBlank() || cleanName.equals("Mola Galery", true)) {
                            profileNameError =
                                "Change your name first. The default name cannot be used."
                        } else {
                            profileName = cleanName
                            profilePreferences.edit().putString("profile_name", cleanName).apply()
                            profileNameError = null
                            editProfileNameOpen = false
                            profileScope.launch {
                                withContext(Dispatchers.IO) {
                                    MediaInsightsState.publish(loadCachedInsights(context))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (hiddenSettingsOpen) {
        HiddenSettingsPage({ onHiddenSettingsChange(false) }, onMediaChanged)
    }
    }
}

@Composable
fun MolaGlassSlider(value: Float, onValueChange: (Float) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val thumbScaleX by animateFloatAsState(
        targetValue = if (pressed && !MolaGlass.reduceAnimation) 1.12f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "molaGlassSliderScaleX"
    )
    val thumbScaleY by animateFloatAsState(
        targetValue = if (pressed && !MolaGlass.reduceAnimation) 1.05f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "molaGlassSliderScaleY"
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        pressed = true
                        val thumbWidth = 34.dp.toPx()
                        fun update(x: Float) {
                            val travel = (size.width - thumbWidth).coerceAtLeast(1f)
                            dragValue = ((x - thumbWidth / 2f) / travel).coerceIn(0f, 1f)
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
                        dragValue?.let { currentOnValueChange(it) }
                        dragValue = null
                        pressed = false
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val fraction = (dragValue ?: value).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .height(18.dp)
                .then(
                    if (pressed) {
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AppTheme.overlay.copy(alpha = 0.10f))
                    } else {
                        Modifier.liquidGlass(RoundedCornerShape(50), tintAlpha = 0.16f)
                    }
                )
                .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.18f), RoundedCornerShape(50))
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(17.dp + (maxWidth - 34.dp) * fraction)
                .height(18.dp)
                .clip(RoundedCornerShape(50))
                .background(BlueColor.copy(alpha = 0.38f))
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = maxWidth * 0.5f - 0.5.dp)
                .width(1.dp)
                .height(8.dp)
                .background(AppTheme.overlay.copy(alpha = 0.35f))
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = (maxWidth - 34.dp) * fraction)
                .size(width = 34.dp, height = 26.dp)
                .graphicsLayer {
                    scaleX = thumbScaleX
                    scaleY = thumbScaleY
                }
                .then(
                    if (pressed) {
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (AppTheme.dark) Color(0xFF2C2C2E) else Color.White)
                    } else {
                        Modifier
                            .shadow(5.dp, RoundedCornerShape(50), clip = false)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.10f, pressEffect = true)
                    }
                )
                .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.28f), RoundedCornerShape(50))
        )
    }
}

@Composable
fun AppearancePicker() {
    val context = LocalContext.current
    Text(text = "Appearance", color = GrayColor, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        listOf("Light" to 0, "Dark" to 1, "System" to 2).forEach { (label, value) ->
            val selected = AppTheme.mode == value
            Column(
                modifier = Modifier.weight(1f)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        AppTheme.mode = value
                        context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE).edit().putInt("theme_mode", value).apply()
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(86.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(if (selected) 2.5.dp else 0.5.dp, if (selected) BlueColor else AppTheme.overlay.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                ) {
                    when (value) {
                        0 -> Box(Modifier.fillMaxSize().background(Color(0xFFF2F2F7)))
                        1 -> Box(Modifier.fillMaxSize().background(Color.Black))
                        else -> Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxSize().background(Color(0xFFF2F2F7)))
                            Box(Modifier.weight(1f).fillMaxSize().background(Color.Black))
                        }
                    }
                    Column(Modifier.fillMaxSize().padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.fillMaxWidth(0.62f).height(7.dp).clip(RoundedCornerShape(50)).background(if (value == 0) Color(0xFF111114) else Color.White))
                        Box(Modifier.fillMaxWidth(0.85f).height(5.dp).clip(RoundedCornerShape(50)).background(Color(0xFF98989F)))
                        Box(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(8.dp)).background(if (value == 0) Color.White else Color(0xFF2C2C2E)))
                    }
                    if (selected) {
                        Box(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(20.dp).clip(CircleShape).background(BlueColor),
                            contentAlignment = Alignment.Center
                        ) { CheckIcon(Color.White, Modifier.size(11.dp)) }
                    }
                }
                Spacer(modifier = Modifier.height(7.dp))
                Text(text = label, color = if (selected) BlueColor else AppTheme.text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
fun HiddenSettingsPage(onClose: () -> Unit, onMediaChanged: () -> Unit = {}) {
    val context = LocalContext.current
    var lighterIndex by remember { mutableStateOf(isMolaLighterIndexEnabled(context)) }
    var lighterStabilizer by remember {
        mutableStateOf(isMolaLighterStabilizerEnabled(context))
    }
    var lighterEnhance by remember {
        mutableStateOf(isMolaLighterEnhanceEnabled(context))
    }
    var lighterEraser by remember {
        mutableStateOf(isMolaLighterEraserEnabled(context))
    }
    var resetConfirm by remember { mutableStateOf<GlassConfirm?>(null) }
    var intruderPhotosOpen by remember { mutableStateOf(false) }
    var intruderPhotosRefresh by remember { mutableStateOf(0) }
    var customOptions by remember { mutableStateOf(customFontOptions(context)) }
    val settingsScope = rememberCoroutineScope()
    var importError by remember { mutableStateOf<String?>(null) }
    val fontOptions = AppFontOptions + customOptions
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val displayName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "CustomFont.ttf"
        val extension = displayName.substringAfterLast('.', "").lowercase()
        if (extension !in setOf("ttf", "otf")) {
            importError = "Please choose a .ttf or .otf font file."
            return@rememberLauncherForActivityResult
        }
        val safeBase = displayName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .trim()
            .ifBlank { "CustomFont" }
        val dir = customFontsDir(context)
        var target = File(dir, "$safeBase.$extension")
        var suffix = 1
        while (target.exists()) {
            target = File(dir, "$safeBase ($suffix).$extension")
            suffix++
        }
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: error("empty")
        }.isSuccess
        if (!copied || !isValidFontFile(target)) {
            target.delete()
            importError = "That file could not be read as a font."
            return@rememberLauncherForActivityResult
        }
        importError = null
        customOptions = customFontOptions(context)
        val importedId = "custom:" + target.name
        AppTheme.fontId = importedId
        context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE)
            .edit().putString("font_id", importedId).apply()
    }
    val settingsBackdrop = rememberGlassBackdrop()
    val settingsScrollState = rememberScrollState()
    LaunchedEffect(settingsBackdrop, settingsScrollState) {
        snapshotFlow { settingsScrollState.isScrollInProgress to id.mola.galery.ui.glass.MolaGlass.quality }.collect { (scrolling, _) ->
            settingsBackdrop.captureScale = id.mola.galery.ui.glass.MolaGlass.captureScale(scrolling)
        }
    }
    val inlineBackdrop = rememberSolidGlassBackdrop(AppTheme.card)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppTheme.bg)
    ) {
        CompositionLocalProvider(LocalGlassBackdrop provides inlineBackdrop) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .glassSource(settingsBackdrop)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.size(44.dp))
                Spacer(modifier = Modifier.width(14.dp))
                Text(text = "Settings", color = AppTheme.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(settingsScrollState).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp)
            ) {
                AppearancePicker()
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = "Mola Glass", color = GrayColor, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppTheme.card).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.Top,
                    horizontalAlignment = Alignment.Start
                ) {
                    Box(modifier = Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                        MolaGlassSlider(MolaGlass.quality) { MolaGlass.setQuality(context, it) }
                    }
                }
                Text(
                    text = "Move left for lighter glass, or right for richer liquid glass across Mola.",
                    color = GrayColor,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppTheme.card).padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.Top,
                    horizontalAlignment = Alignment.Start
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Reduce Animation", color = AppTheme.text, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        LiquidSwitch(
                            checked = MolaGlass.reduceAnimation,
                            onCheckedChange = { MolaGlass.setReduceAnimation(context, it) }
                        )
                    }
                }
                Text(
                    text = "Popups and navigation move faster with less animation, so Mola feels lighter.",
                    color = GrayColor,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = "Font", color = GrayColor, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppTheme.card)
                ) {
                    fontOptions.forEachIndexed { index, option ->
                        val selected = AppTheme.fontId == option.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    AppTheme.fontId = option.id
                                    context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE)
                                        .edit().putString("font_id", option.id).apply()
                                }
                                .padding(horizontal = 18.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = option.name, color = AppTheme.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFamily = option.family)
                                Text(text = "Mola Galery 123", color = GrayColor, fontSize = 14.sp, fontFamily = option.family)
                            }
                            if (selected) CheckIcon(BlueColor, Modifier.size(20.dp))
                            if (option.id.startsWith("custom:")) {
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(
                                    modifier = Modifier.size(36.dp)
                                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                            resetConfirm = GlassConfirm(
                                                title = "Delete Font?",
                                                message = "Deletes \"${option.name}\" from this device. The font file you imported from is not touched.",
                                                confirmLabel = "Delete",
                                                destructive = true
                                            ) {
                                                settingsScope.launch {
                                                    val deleted = withContext(Dispatchers.IO) { deleteCustomFont(context, option.id) }
                                                    if (deleted) {
                                                        if (AppTheme.fontId == option.id) {
                                                            AppTheme.fontId = "system"
                                                            context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE)
                                                                .edit().putString("font_id", "system").apply()
                                                        }
                                                        customOptions = customFontOptions(context)
                                                    }
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) { TrashIcon(Color(0xFFFF453A), Modifier.size(19.dp)) }
                            }
                        }
                        if (index < fontOptions.lastIndex) {
                            Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
                        }
                    }
                }
                if (importError != null) {
                    Text(
                        text = importError.orEmpty(),
                        color = Color(0xFFFF453A),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
                Text(
                    text = "The selected font is used across the whole app and saved on this device. Tap + to import a .ttf or .otf font.",
                    color = GrayColor,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = "People & Pets", color = GrayColor, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppTheme.card)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                resetConfirm = GlassConfirm(
                                    title = "Reset People & Pets Data?",
                                    message = "Deletes face groups stored on this device and rescans. Your photos and videos are not deleted.",
                                    confirmLabel = "Reset",
                                    destructive = true
                                ) {
                                    resetPeoplePetsData(context)
                                    IndexingWorker.schedule(context)
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Reset People & Pets Data", color = Color(0xFFFF453A), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Text(
                    text = "Deletes face groups stored on this device and rescans.",
                    color = GrayColor,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                MolaCodeSettings(onMediaChanged)
                Spacer(modifier = Modifier.height(14.dp))
                MolaAdvanceSecuritySettings(
                    intruderPhotosRefresh = intruderPhotosRefresh,
                    onIntruderPhotosOpen = { intruderPhotosOpen = true }
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = "Mola Feature Configuration", color = GrayColor, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppTheme.card)
                ) {
                    MolaLighterSwitchRow(
                        name = "Mola Lighter Index",
                        checked = lighterIndex
                    ) { enabled ->
                        lighterIndex = enabled
                        setMolaLighterIndexEnabled(context, enabled)
                    }
                    Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
                    MolaLighterSwitchRow(
                        name = "Mola Lighter Enhance",
                        checked = lighterEnhance
                    ) { enabled ->
                        lighterEnhance = enabled
                        setMolaLighterEnhanceEnabled(context, enabled)
                    }
                    Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
                    MolaLighterSwitchRow(
                        name = "Mola Lighter Eraser",
                        checked = lighterEraser
                    ) { enabled ->
                        lighterEraser = enabled
                        setMolaLighterEraserEnabled(context, enabled)
                    }
                    Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
                    MolaLighterSwitchRow(
                        name = "Mola Lighter Stabilizer",
                        checked = lighterStabilizer
                    ) { enabled ->
                        lighterStabilizer = enabled
                        setMolaLighterStabilizerEnabled(context, enabled)
                    }
                }
                Text(
                    text = "Mola Lighter tools use built-in processing, so they work without downloading feature models. They apply from now on; downloaded models and existing results stay.",
                    color = GrayColor,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = "Optional Model", color = GrayColor, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppTheme.card)
                ) {
                    OptionalModelRow(
                        pack = IndexingModel,
                        name = "Mola Indexing Feature",
                        onConfirm = { resetConfirm = it }
                    )
                    Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
                    OptionalModelRow(
                        pack = FeatureModel,
                        name = "Mola Enhance Feature",
                        onConfirm = { resetConfirm = it }
                    )
                    Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
                    OptionalModelRow(
                        pack = StabilizerModel,
                        name = "Mola Stabilizer Feature",
                        onConfirm = { resetConfirm = it }
                    )
                    Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
                    OptionalModelRow(
                        pack = AiEraserModel,
                        name = "Mola Eraser Feature",
                        onConfirm = { resetConfirm = it }
                    )
                }
                Text(
                    text = "Optional models run on this device. Download only the features you use; larger tiers are smarter but heavier.",
                    color = GrayColor,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                WallpaperEngineSettings()
            }
        }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides settingsBackdrop) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 16.dp, top = 10.dp)
                    .size(44.dp)
                    .liquidGlass(CircleShape, pressEffect = true)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
                contentAlignment = Alignment.Center
            ) { BackIcon(AppTheme.text, Modifier.size(21.dp)) }
            GlassConfirmPopup(resetConfirm) { resetConfirm = null }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 14.dp)
                    .size(57.dp)
                    .liquidGlass(CircleShape, tintAlpha = 0.10f, pressEffect = true)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        importLauncher.launch(arrayOf("*/*"))
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(text = "+", color = AppTheme.text, fontSize = 30.sp, fontWeight = FontWeight.Light)
            }
        }
        if (intruderPhotosOpen) {
            IntruderPhotosPage {
                intruderPhotosOpen = false
                intruderPhotosRefresh++
            }
        }
    }
}

@Composable
fun PinnedCard(name: String, heart: Boolean, coverUri: Uri?, map: Boolean, modifier: Modifier, coverItem: MediaItem? = null, star: Boolean = false, cardHeight: Dp = 112.dp, onClick: () -> Unit) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .height(cardHeight)
            .clip(RoundedCornerShape(16.dp))
            .background(CardColor)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
    ) {
        if (coverUri != null || coverItem != null) {
            if (coverItem != null) {
                ThumbImage(
                    item = coverItem,
                    sizePx = 384,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AsyncImage(
                    model = remember(coverUri) {
                        ImageRequest.Builder(context).data(coverUri).size(384).crossfade(false).build()
                    },
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(52.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.74f))
                        )
                    )
            )
        }
        if (heart || map || star) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                if (heart) {
                    HeartIcon(if (coverUri != null) Color.White else AppTheme.text, Modifier.size(17.dp), filled = true)
                } else if (star) {
                    StarIcon(Color(0xFFFFC107), Modifier.size(17.dp), filled = true)
                } else {
                    MapIcon(if (coverUri != null) Color.White else AppTheme.text, Modifier.size(17.dp))
                }
            }
        }
        Text(
            text = name,
            color = if (coverUri != null) Color.White else AppTheme.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 10.dp, end = 12.dp)
        )
    }
}

@Composable
fun UtilityCard(
    name: String,
    locked: Boolean,
    modifier: Modifier,
    onClick: () -> Unit = {},
    icon: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .height(47.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardColor)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = name, color = AppTheme.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (locked) LockIcon(AppTheme.secondary, Modifier.size(14.dp))
    }
}

@Composable
fun WallpaperEngineSettings() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE)
    }
    var gyro by remember { mutableStateOf(prefs.getBoolean("wallpaper_gyro", false)) }
    var panorama by remember { mutableStateOf(prefs.getBoolean("wallpaper_panorama", false)) }
    val values = remember {
        androidx.compose.runtime.mutableStateMapOf<String, Int>().apply {
            put("wallpaper_intensity", prefs.getInt("wallpaper_intensity", 70))
            put("wallpaper_left_sensitivity", prefs.getInt("wallpaper_left_sensitivity", 100))
            put("wallpaper_right_sensitivity", prefs.getInt("wallpaper_right_sensitivity", 100))
            put("wallpaper_up_sensitivity", prefs.getInt("wallpaper_up_sensitivity", 100))
            put("wallpaper_down_sensitivity", prefs.getInt("wallpaper_down_sensitivity", 100))
            put("wallpaper_left_distance", prefs.getInt("wallpaper_left_distance", 100))
            put("wallpaper_right_distance", prefs.getInt("wallpaper_right_distance", 100))
            put("wallpaper_up_distance", prefs.getInt("wallpaper_up_distance", 100))
            put("wallpaper_down_distance", prefs.getInt("wallpaper_down_distance", 100))
            put("wallpaper_gyro_sensitivity", prefs.getInt("wallpaper_gyro_sensitivity", 100))
            put("wallpaper_zoom", prefs.getInt("wallpaper_zoom", 100))
        }
    }
    Text(text = "Wallpaper Engine", color = GrayColor, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppTheme.card)
    ) {
        WallpaperToggleRow("Gyro Parallax", gyro) {
            gyro = it
            prefs.edit().putBoolean("wallpaper_gyro", it).apply()
        }
        WallpaperDivider()
        WallpaperToggleRow("Panorama Parallax", panorama) {
            panorama = it
            prefs.edit().putBoolean("wallpaper_panorama", it).apply()
        }
        if (gyro || panorama) {
            WallpaperDivider()
            WallpaperSectionLabel("Movement")
            WallpaperValueStepper(values, prefs, "Parallax Intensity", "wallpaper_intensity", 0, 100)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Left Distance", "wallpaper_left_distance", 0, 200)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Right Distance", "wallpaper_right_distance", 0, 200)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Up Distance", "wallpaper_up_distance", 0, 200)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Down Distance", "wallpaper_down_distance", 0, 200)
            WallpaperDivider()
            WallpaperSectionLabel("Sensitivity")
            WallpaperValueStepper(values, prefs, "Left Sensitivity", "wallpaper_left_sensitivity", 0, 200)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Right Sensitivity", "wallpaper_right_sensitivity", 0, 200)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Up Sensitivity", "wallpaper_up_sensitivity", 0, 200)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Down Sensitivity", "wallpaper_down_sensitivity", 0, 200)
            WallpaperDivider()
            WallpaperValueStepper(values, prefs, "Gyro Sensitivity", "wallpaper_gyro_sensitivity", 0, 200)
            WallpaperDivider()
            WallpaperSectionLabel("Image")
            WallpaperValueStepper(values, prefs, "Zoom", "wallpaper_zoom", 50, 160, 5)
        }
    }
    Text(
        text = "Gyro Parallax moves the whole image as you tilt your phone. Panorama Parallax gives wider, room-like movement with gyro and home-screen swiping. Distance sets how far the image can move in each direction, Sensitivity sets how strongly tilting or swiping reacts, and Zoom sets the image size. Rendering and sensors only run while the wallpaper is visible.",
        color = GrayColor,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
    )
}

@Composable
fun WallpaperValueStepper(
    values: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Int>,
    prefs: android.content.SharedPreferences,
    name: String,
    key: String,
    min: Int,
    max: Int,
    step: Int = 10
) {
    val value = values[key] ?: min
    WallpaperStepperRow(name, "$value%") { delta ->
        val next = (value + delta * step).coerceIn(min, max)
        values[key] = next
        prefs.edit().putInt(key, next).apply()
    }
}

@Composable
fun WallpaperSectionLabel(name: String) {
    Text(
        text = name,
        color = GrayColor,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 2.dp)
    )
}

@Composable
fun WallpaperDivider() {
    Box(modifier = Modifier.fillMaxWidth().padding(start = 18.dp).height(MolaGlass.borderWidth).background(AppTheme.overlay.copy(alpha = 0.12f)))
}

@Composable
fun WallpaperToggleRow(name: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = name, color = AppTheme.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        LiquidSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun WallpaperStepperRow(name: String, value: String, onDelta: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = name, color = AppTheme.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(
            text = "-",
            color = BlueColor,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDelta(-1) }
                .padding(horizontal = 10.dp)
        )
        Text(text = value, color = GrayColor, fontSize = 15.sp)
        Text(
            text = "+",
            color = BlueColor,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDelta(1) }
                .padding(horizontal = 10.dp)
        )
    }
}

@Composable
fun MolaLighterSwitchRow(
    name: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            color = AppTheme.text,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        LiquidSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun OptionalModelRow(pack: OptionalModelPack, name: String, onConfirm: (GlassConfirm) -> Unit) {
    val context = LocalContext.current
    val rowScope = rememberCoroutineScope()
    val modelState by pack.state.collectAsState()
    var tier by remember(pack) { mutableStateOf(pack.selectedTier(context)) }
    var compute by remember(pack) { mutableStateOf(pack.selectedCompute(context)) }
    LaunchedEffect(pack, tier) { pack.refresh(context, tier) }
    val downloadDisabled = isOptionalModelDownloadDisabled(context, pack.packKey)
    val downloadButtonEnabled = modelState.downloaded || modelState.downloading ||
        !downloadDisabled
    val sizeLabel = formatModelSize(pack.totalBytes(tier))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = name, color = AppTheme.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = when {
                        modelState.downloaded -> "$sizeLabel, downloaded"
                        downloadDisabled -> "$sizeLabel, download disabled"
                        modelState.downloading && modelState.tier == tier ->
                            "$sizeLabel, ${(modelState.progress * 100).toInt()}% downloaded"
                        modelState.error != null && modelState.tier == tier -> "$sizeLabel, ${modelState.error}"
                        modelState.downloadedTier != null && pack.tiers.size > 1 ->
                            "$sizeLabel, ${modelState.downloadedTier?.label} downloaded"
                        else -> sizeLabel
                    },
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
            if (!modelState.downloading && modelState.progress > 0f && !modelState.downloaded && modelState.tier == tier) {
                Box(
                    modifier = Modifier.size(36.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            onConfirm(
                                GlassConfirm(
                                    title = "Delete Model?",
                                    message = if (pack.tiers.size > 1) "Deletes the partially downloaded $name ${tier.label} model from this device. You can download it again later." else "Deletes the partially downloaded $name model from this device. You can download it again later.",
                                    confirmLabel = "Delete",
                                    destructive = true
                                ) {
                                    rowScope.launch {
                                        withContext(Dispatchers.IO) { pack.deleteDownload(context, tier) }
                                        pack.refresh(context, tier)
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) { TrashIcon(Color(0xFFFF453A), Modifier.size(19.dp)) }
                Spacer(modifier = Modifier.width(4.dp))
            }
            Box(
                modifier = Modifier.height(36.dp)
                    .liquidGlass(
                        RoundedCornerShape(50),
                        tintAlpha = 0.55f,
                        blurDp = 2f,
                        tintColor = when {
                            modelState.downloaded -> Color(0xFFD70015)
                            downloadButtonEnabled -> BlueColor
                            else -> Color(0xFF8E8E93)
                        }, pressEffect = true)
                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = 0.35f), RoundedCornerShape(50))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = downloadButtonEnabled
                    ) {
                        when {
                            modelState.downloaded -> onConfirm(
                                GlassConfirm(
                                    title = "Delete Model?",
                                    message = if (pack.tiers.size > 1) "Deletes the $name ${tier.label} model from this device and frees $sizeLabel. Other downloaded tiers stay. You can download it again later." else "Deletes the $name model from this device and frees $sizeLabel. You can download it again later.",
                                    confirmLabel = "Delete",
                                    destructive = true
                                ) {
                                    rowScope.launch {
                                        withContext(Dispatchers.IO) { pack.deleteDownload(context, tier) }
                                        pack.refresh(context, tier)
                                    }
                                }
                            )
                            modelState.downloading -> pack.cancelDownload(context)
                            else -> pack.startDownload(context, tier)
                        }
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        modelState.downloaded -> "Delete"
                        modelState.downloading -> "Cancel"
                        modelState.progress > 0f && modelState.tier == tier -> "Resume"
                        else -> "Download"
                    },
                    color = if (downloadButtonEnabled) {
                        Color.White
                    } else {
                        Color.White.copy(alpha = 0.55f)
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (pack.tiers.size > 1) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(AppTheme.overlay.copy(alpha = 0.10f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            pack.tiers.keys.sortedBy { it.ordinal }.forEach { option ->
                val selected = tier == option
                Box(
                    modifier = Modifier.weight(1f).height(32.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) AppTheme.card else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = !modelState.downloading && !downloadDisabled
                        ) {
                            tier = option
                            pack.setSelectedTier(context, option)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.label,
                        color = if (downloadDisabled) {
                            GrayColor.copy(alpha = 0.55f)
                        } else if (selected) {
                            AppTheme.text
                        } else {
                            GrayColor
                        },
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        }
        if (pack.showCompute) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(AppTheme.overlay.copy(alpha = 0.10f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            ComputeBackend.entries.forEach { option ->
                val selected = compute == option
                Box(
                    modifier = Modifier.weight(if (option == ComputeBackend.HETEROGENEOUS) 1.9f else 1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) AppTheme.card else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            compute = option
                            pack.setSelectedCompute(context, option)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.label,
                        color = if (selected) AppTheme.text else GrayColor,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
        }
        if (modelState.downloading || (modelState.progress > 0f && modelState.tier == tier)) {
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(AppTheme.overlay.copy(alpha = 0.18f))
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(modelState.progress.coerceIn(0f, 1f))
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(BlueColor)
                )
            }
        }
    }
}

fun formatModelSize(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    return if (mb >= 1000.0) {
        String.format(java.util.Locale.US, "%.2f GB", mb / 1000.0)
    } else if (mb >= 100.0) {
        String.format(java.util.Locale.US, "%.0f MB", mb)
    } else {
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}

@Composable
fun SettingsRow(name: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, backdrop: Backdrop? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(57.dp)
            .clip(RoundedCornerShape(27.dp))
            .background(AppTheme.overlay.copy(alpha = 0.08f))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = name, color = AppTheme.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        LiquidSwitch(checked = checked, onCheckedChange = onCheckedChange, backdropOverride = backdrop)
    }
}

@Composable
fun MediaTypeCard(
    name: String,
    count: Int,
    modifier: Modifier,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .height(47.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardColor)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = name, color = AppTheme.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(text = "$count", color = GrayColor, fontSize = 14.sp)
    }
}

@Composable
fun NavPill(inCollections: Boolean, onSelect: (Boolean) -> Unit) {
    LiquidBottomTabs(
        selectedTabIndex = { if (inCollections) 1 else 0 },
        onTabSelected = { onSelect(it == 1) },
        tabsCount = 2,
        modifier = Modifier.width(168.dp),
        height = 53.dp
    ) {
        listOf(false, true).forEach { collections ->
            val active = inCollections == collections
            val color = if (active) CyanColor else AppTheme.text
            LiquidBottomTab(onClick = { onSelect(collections) }) {
                if (collections) {
                    CollectionsIcon(color, Modifier.size(25.dp))
                } else {
                    LibraryIcon(color, Modifier.size(25.dp))
                }
                Text(
                    text = if (collections) "Collections" else "Library",
                    color = color,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun DateNavPill(dateFilter: Int, onSelect: (Int) -> Unit) {
    val options = listOf("Year" to 3, "Month" to 2, "All" to 0)
    LiquidBottomTabs(
        selectedTabIndex = {
            options.indexOfFirst { it.second == dateFilter }.coerceAtLeast(0)
        },
        onTabSelected = { onSelect(options[it].second) },
        tabsCount = options.size,
        modifier = Modifier.width(184.dp),
        height = 53.dp,
        indicatorVisible = options.any { it.second == dateFilter }
    ) {
        options.forEach { (label, value) ->
            val active = dateFilter == value
            LiquidBottomTab(onClick = { onSelect(value) }) {
                Text(
                    text = label,
                    color = if (active) CyanColor else AppTheme.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun ContextMenuRow(
    name: String,
    destructive: Boolean,
    icon: @Composable () -> Unit,
    onClickAt: ((IntRect) -> Unit)? = null,
    onClick: () -> Unit
) {
    var rowAnchor by remember { mutableStateOf<IntRect?>(null) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .then(
                if (onClickAt != null) {
                    Modifier.onGloballyPositioned { coordinates ->
                        val position = coordinates.positionInRoot()
                        rowAnchor = IntRect(
                            position.x.toInt(),
                            position.y.toInt(),
                            position.x.toInt() + coordinates.size.width,
                            position.y.toInt() + coordinates.size.height
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                val anchor = rowAnchor
                if (onClickAt != null && anchor != null) onClickAt(anchor) else onClick()
            }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            color = if (destructive) Color(0xFFFF6B61) else AppTheme.text,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f)
        )
        icon()
    }
}

@Composable
fun ContextMenuDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp)
            .height(MolaGlass.borderWidth)
            .background(AppTheme.overlay.copy(alpha = 0.14f))
    )
}

@Composable
private fun ShowSelectedSheet(
    visible: Boolean,
    items: List<MediaItem>,
    favorites: Set<Uri>,
    columns: Int,
    thumbSize: Int,
    onSend: (Set<Uri>) -> Unit,
    onSelect: (Set<Uri>) -> Unit,
    onDismiss: () -> Unit
) {
    var sheetItems by remember { mutableStateOf(items) }
    var pendingUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    LaunchedEffect(visible) {
        if (visible) {
            sheetItems = items
            pendingUris = items.map { it.uri }.toSet()
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(MolaGlass.duration(220))),
        exit = fadeOut(tween(MolaGlass.duration(180)))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() },
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(tween(MolaGlass.duration(340))) { it } + fadeIn(tween(MolaGlass.duration(220))),
                exit = slideOutVertically(tween(MolaGlass.duration(240))) { it } + fadeOut(tween(MolaGlass.duration(160)))
            ) {
                val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.78f)
                        .background(
                            if (AppTheme.dark) {
                                Color(0xFF1C1C1E).copy(alpha = 0.88f)
                            } else {
                                Color(0xFFE5E5EA).copy(alpha = 0.92f)
                            },
                            sheetShape
                        )
                        .liquidGlass(
                            sheetShape,
                            useLens = true,
                            tintAlpha = if (AppTheme.dark) 0.62f else 0.34f,
                            blurDp = 12f,
                            lensScale = 0.35f,
                            brightness = -0.08f,
                            highlightAlpha = 0f,
                            tintColor = if (AppTheme.dark) {
                                Color(0xFF1C1C1E)
                            } else {
                                Color(0xFFE5E5EA)
                            }
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .navigationBarsPadding()
                        .padding(top = 18.dp, bottom = 16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .padding(horizontal = 20.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .size(44.dp)
                                .background(AppTheme.card2.copy(alpha = 0.72f), CircleShape)
                                .liquidGlass(
                                    CircleShape,
                                    tintAlpha = 0.22f,
                                    tintColor = AppTheme.card2, pressEffect = true)
                                .border(
                                    0.5.dp,
                                    AppTheme.overlay.copy(alpha = 0.22f),
                                    CircleShape
                                )
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    enabled = pendingUris.isNotEmpty()
                                ) { onSend(pendingUris) },
                            contentAlignment = Alignment.Center
                        ) {
                            ShareIcon(AppTheme.text, Modifier.size(22.dp))
                        }
                        Text(
                            text = "Items",
                            color = AppTheme.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .height(38.dp)
                                .width(76.dp)
                                .background(
                                        AppTheme.card2.copy(alpha = 0.72f),
                                        RoundedCornerShape(50)
                                    )
                                    .liquidGlass(
                                        RoundedCornerShape(50),
                                        tintAlpha = 0.22f,
                                        tintColor = AppTheme.card2, pressEffect = true)
                                .border(
                                    0.5.dp,
                                    AppTheme.overlay.copy(alpha = 0.22f),
                                    RoundedCornerShape(50)
                                )
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { onSelect(pendingUris) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Select",
                                color = AppTheme.text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns.coerceIn(3, 15)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(16.dp)),
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        items(sheetItems, key = { it.uri.toString() }) { item ->
                            MediaCell(
                                item = item,
                                thumbSize = thumbSize,
                                badgeScale = ((LocalConfiguration.current.screenWidthDp - 32).toFloat() /
                                    columns.coerceIn(3, 15) / 133f).coerceIn(0.4f, 1.15f),
                                favorite = item.uri in favorites,
                                selected = item.uri in pendingUris,
                                selectMode = true,
                                onClick = {
                                    pendingUris = if (item.uri in pendingUris) {
                                        pendingUris - item.uri
                                    } else {
                                        pendingUris + item.uri
                                    }
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .height(44.dp)
                                .widthIn(min = 150.dp)
                                .background(
                                        AppTheme.card2.copy(alpha = 0.72f),
                                        RoundedCornerShape(50)
                                    )
                                    .liquidGlass(
                                        RoundedCornerShape(50),
                                        tintAlpha = 0.22f,
                                        tintColor = AppTheme.card2, pressEffect = true)
                                .border(
                                    0.5.dp,
                                    AppTheme.overlay.copy(alpha = 0.22f),
                                    RoundedCornerShape(50)
                                )
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Selected (${pendingUris.size})",
                                color = AppTheme.text,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCell(
    item: MediaItem,
    thumbSize: Int = 384,
    badgeScale: Float = 1f,
    favorite: Boolean = false,
    selected: Boolean,
    selectMode: Boolean,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit
) {
    val cellContext = LocalContext.current
    val cellScope = rememberCoroutineScope()
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .background(AppTheme.card2)
            .pointerInput(item.uri, selectMode, item.video) {
                if (selectMode || item.video) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent(PointerPass.Initial).changes
                            .firstOrNull { it.pressed && !it.previousPressed }
                            ?: continue
                        val startPosition = down.position
                        var prefetchJob: kotlinx.coroutines.Job? = cellScope.launch {
                            delay(30)
                            ViewerImageCache.prefetch(cellContext, item)
                        }
                        var tracking = true
                        while (tracking) {
                            val event = awaitPointerEvent(PointerPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                tracking = false
                            } else if ((change.position - startPosition).getDistance() >
                                viewConfiguration.touchSlop
                            ) {
                                prefetchJob?.cancel()
                                prefetchJob = null
                                tracking = false
                            }
                        }
                    }
                }
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        ThumbImage(
            item = item,
            sizePx = thumbSize,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (selected) {
                        Modifier
                            .graphicsLayer {
                                scaleX = 0.86f
                                scaleY = 0.86f
                            }
                            .clip(RoundedCornerShape(8.dp))
                    } else {
                        Modifier
                    }
                )
        )
        if (item.video || favorite) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height((30f * badgeScale).dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f))
                        )
                    )
            )
        }
        if (favorite) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = (6f * badgeScale).dp, bottom = (5f * badgeScale).dp)
                    .size((16f * badgeScale).dp)
            ) {
                HeartIcon(
                    Color.Black.copy(alpha = 0.65f),
                    Modifier
                        .offset(x = 0.5.dp, y = 1.dp)
                        .size((16f * badgeScale).dp),
                    filled = true
                )
                HeartIcon(Color.White, Modifier.size((16f * badgeScale).dp), filled = true)
            }
        }
        if (item.video) {
            Text(
                text = "${formatDuration(item.durationMs)}",
                color = Color.White,
                fontSize = (11f * badgeScale).sp,
                lineHeight = (13f * badgeScale).sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.85f),
                        offset = Offset(0f, 1f),
                        blurRadius = 4f
                    )
                ),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = if (selectMode) (38f * badgeScale).dp else (6f * badgeScale).dp, bottom = (5f * badgeScale).dp)
            )
        }
        if (selectMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding((7f * badgeScale).dp)
                    .size((25f * badgeScale).dp)
                    .clip(CircleShape)
                    .background(if (selected) BlueColor else Color.Black.copy(alpha = 0.45f))
                    .border((1.5f * badgeScale).dp, Color.White.copy(alpha = 0.9f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    CheckIcon(AppTheme.text, Modifier.size((14f * badgeScale).dp))
                }
            }
        }
    }
}

@Composable
fun GridGlassScrollbar(gridState: LazyGridState, columns: Int, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(gridState.isScrollInProgress, dragging) {
        if (gridState.isScrollInProgress || dragging) {
            shown = true
        } else {
            delay(900)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(MolaGlass.duration(280)), label = "scrollbarAlpha")
    val thumbWidth by animateDpAsState(if (dragging) 11.dp else 5.dp, tween(MolaGlass.duration(160)), label = "scrollbarWidth")
    val metrics by remember(gridState, columns) {
        derivedStateOf {
            val info = gridState.layoutInfo
            val total = info.totalItemsCount
            val visible = info.visibleItemsInfo
            if (total <= 0 || visible.isEmpty() || columns <= 0) {
                null
            } else {
                val totalRows = (total + columns - 1) / columns
                val first = visible.first()
                val firstRow = first.index / columns
                val rowHeight = first.size.height.coerceAtLeast(1)
                val nextRowItem = visible.firstOrNull { it.index / columns > firstRow }
                val spacing = if (nextRowItem != null) {
                    (nextRowItem.offset.y - first.offset.y - rowHeight).coerceAtLeast(0)
                } else {
                    0
                }
                val rowStride = (rowHeight + spacing).coerceAtLeast(1)
                val contentHeight = totalRows.toLong() * rowHeight + (totalRows - 1).coerceAtLeast(0).toLong() * spacing
                val totalHeight = info.beforeContentPadding + contentHeight + info.afterContentPadding
                val maxScroll = (totalHeight - info.viewportSize.height).toFloat()
                if (maxScroll <= 0f) {
                    null
                } else {
                    val currentScroll = (firstRow.toFloat() * rowStride - first.offset.y)
                        .coerceIn(0f, maxScroll)
                    val progress = (currentScroll / maxScroll).coerceIn(0f, 1f)
                    val thumbFraction = (info.viewportSize.height.toFloat() / totalHeight.toFloat()).coerceIn(0.08f, 1f)
                    ScrollbarMetrics(progress, thumbFraction, maxScroll, rowStride.toFloat(), totalRows, total)
                }
            }
        }
    }
    val current = metrics ?: return
    var trackHeightPx by remember { mutableIntStateOf(0) }
    val metricsState by rememberUpdatedState(current)
    BoxWithConstraints(
        modifier = modifier
            .width(28.dp)
            .onSizeChanged { trackHeightPx = it.height }
            .pointerInput(gridState, columns) {
                awaitPointerEventScope {
                    while (true) {
                        val downEvent = awaitPointerEvent(PointerPass.Initial)
                        val down = downEvent.changes.singleOrNull { it.pressed && !it.previousPressed }
                            ?: continue
                        val startY = down.position.y
                        var active = false
                        var lastTarget = -1L
                        var scrollJob: kotlinx.coroutines.Job? = null
                        val startMetrics = metricsState
                        val startTrack = trackHeightPx.toFloat()
                        val startThumbPx = if (startTrack > 0f) {
                            (startTrack * startMetrics.thumbFraction).coerceAtLeast(36.dp.toPx())
                        } else {
                            0f
                        }
                        val startTravel = (startTrack - startThumbPx).coerceAtLeast(1f)
                        val thumbTop = startTravel * startMetrics.progress
                        val grabOffset = if (startY in thumbTop..(thumbTop + startThumbPx)) {
                            startY - thumbTop
                        } else {
                            startThumbPx / 2f
                        }
                        while (true) {
                            val event = awaitPointerEvent(PointerPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (!active && kotlin.math.abs(change.position.y - startY) > viewConfiguration.touchSlop) {
                                active = true
                                dragging = true
                            }
                            if (active) {
                                change.consume()
                                val m = metricsState
                                val track = trackHeightPx.toFloat()
                                if (track > 0f) {
                                    val thumbPx = (track * m.thumbFraction).coerceAtLeast(36.dp.toPx())
                                    val travel = (track - thumbPx).coerceAtLeast(1f)
                                    val progress = ((change.position.y - grabOffset) / travel).coerceIn(0f, 1f)
                                    val targetScroll = progress * m.maxScrollPx
                                    val targetRow = (targetScroll / m.rowStridePx).toInt()
                                        .coerceIn(0, (m.totalRows - 1).coerceAtLeast(0))
                                    val targetIndex = (targetRow * columns)
                                        .coerceIn(0, (m.totalItems - 1).coerceAtLeast(0))
                                    val targetOffset = (targetScroll - targetRow * m.rowStridePx)
                                        .toInt().coerceAtLeast(0)
                                    val targetKey = targetIndex.toLong() * 100000L + targetOffset
                                    if (targetKey != lastTarget) {
                                        lastTarget = targetKey
                                        scrollJob?.cancel()
                                        scrollJob = scope.launch {
                                            gridState.scrollToItem(targetIndex, targetOffset)
                                        }
                                    }
                                }
                            }
                        }
                        if (active) dragging = false
                    }
                }
            }
    ) {
        if (alpha > 0.01f) {
            val thumbHeight = (maxHeight * current.thumbFraction).coerceAtLeast(36.dp)
            val travel = (maxHeight - thumbHeight).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .graphicsLayer {
                        translationY = (travel * current.progress).toPx()
                        this.alpha = alpha
                    }
                    .width(thumbWidth)
                    .height(thumbHeight)
                    .liquidGlass(
                        RoundedCornerShape(50),
                        useLens = true,
                        tintAlpha = if (dragging) 0.14f else 0.08f,
                        blurDp = 0.5f,
                        lensScale = if (dragging) 0.55f else 0.4f,
                        brightness = 0f,
                        saturationBoost = 0.15f)
                    .border(MolaGlass.borderWidth, AppTheme.overlay.copy(alpha = if (dragging) 0.55f else 0.45f), RoundedCornerShape(50))
            )
        }
    }
}

private data class ScrollbarMetrics(
    val progress: Float,
    val thumbFraction: Float,
    val maxScrollPx: Float,
    val rowStridePx: Float,
    val totalRows: Int,
    val totalItems: Int
)

fun canonicalMediaUri(raw: String): Uri {
    val parsed = Uri.parse(raw)
    val segments = parsed.pathSegments
    val id = segments.lastOrNull()?.toLongOrNull() ?: return parsed
    val collection = when {
        segments.contains("video") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        segments.contains("images") || segments.contains("image") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        else -> return parsed
    }
    return android.content.ContentUris.withAppendedId(collection, id)
}
