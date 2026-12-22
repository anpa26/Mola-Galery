package id.mola.galery

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.video.VideoFrameDecoder
import id.mola.galery.data.MediaThumbnailFetcher
import id.mola.galery.data.MolaAdvanceSecurity
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.data.hideMedia
import id.mola.galery.data.isMolaHideName
import id.mola.galery.data.loadMedia
import id.mola.galery.data.loadMediaRatings
import id.mola.galery.data.saveMediaRatings
import id.mola.galery.data.unhideMedia
import id.mola.galery.model.MediaItem
import id.mola.galery.ui.AppTheme
import id.mola.galery.ui.MediaViewer
import id.mola.galery.ui.MolaCodeLockScreen
import id.mola.galery.ui.appFontFamily
import id.mola.galery.util.installCrashHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath

private val videoExtensions = setOf(
    "mp4", "m4v", "mov", "mkv", "webm", "3gp", "3gpp", "avi", "mpg", "mpeg", "ts", "wmv", "flv"
)

private fun viewerUri(intent: Intent): Uri? {
    intent.data?.let { return it }
    val clip = intent.clipData
    if (clip != null && clip.itemCount > 0) {
        clip.getItemAt(0).uri?.let { return it }
    }
    @Suppress("DEPRECATION")
    return intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
}

private fun normalizedUri(uri: Uri): String =
    uri.buildUpon().clearQuery().fragment(null).build().toString()

private fun sameMedia(left: Uri, right: Uri): Boolean {
    if (normalizedUri(left) == normalizedUri(right)) return true
    if (left.authority != MediaStore.AUTHORITY || right.authority != MediaStore.AUTHORITY) {
        return false
    }
    val leftId = left.lastPathSegment?.toLongOrNull() ?: return false
    val rightId = right.lastPathSegment?.toLongOrNull() ?: return false
    if (leftId != rightId) return false
    val leftKind = left.pathSegments.firstOrNull { it == "images" || it == "video" }
    val rightKind = right.pathSegments.firstOrNull { it == "images" || it == "video" }
    return leftKind != null && leftKind == rightKind
}

class MediaViewerActivity : ComponentActivity() {
    private val intentState = mutableStateOf<Intent?>(null)

    override fun onResume() {
        super.onResume()
        MolaCodeSession.onActivityResumed(this)
        AppTheme.applyWindowAppearance(this, forceBlack = true)
        MolaAdvanceSecurity.apply(this, window)
    }

    override fun onStop() {
        MolaCodeSession.onActivityStopped(this)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindowAppearance(this, forceBlack = true)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0),
            navigationBarStyle = SystemBarStyle.dark(0)
        )
        MolaAdvanceSecurity.apply(this, window)
        installCrashHandler(this)
        intentState.value = intent
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(this)
                .memoryCache {
                    MemoryCache.Builder().maxSizePercent(this@MediaViewerActivity, 0.20).build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("image_cache").toOkioPath())
                        .maxSizeBytes(256L * 1024 * 1024)
                        .build()
                }
                .components {
                    add(MediaThumbnailFetcher.Factory())
                    add(VideoFrameDecoder.Factory())
                }
                .build()
        )
        setContent {
            AppTheme.systemDark = isSystemInDarkTheme()
            val dark = true
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.dark(0),
                    navigationBarStyle = SystemBarStyle.dark(0)
                )
            }
            val baseTypography = Typography()
            fun tight(style: TextStyle) =
                style.copy(lineHeight = 1.2.em, fontFamily = appFontFamily(this, AppTheme.fontId))
            MaterialTheme(
                typography = Typography(
                    displayLarge = tight(baseTypography.displayLarge),
                    displayMedium = tight(baseTypography.displayMedium),
                    displaySmall = tight(baseTypography.displaySmall),
                    headlineLarge = tight(baseTypography.headlineLarge),
                    headlineMedium = tight(baseTypography.headlineMedium),
                    headlineSmall = tight(baseTypography.headlineSmall),
                    titleLarge = tight(baseTypography.titleLarge),
                    titleMedium = tight(baseTypography.titleMedium),
                    titleSmall = tight(baseTypography.titleSmall),
                    bodyLarge = tight(baseTypography.bodyLarge),
                    bodyMedium = tight(baseTypography.bodyMedium),
                    bodySmall = tight(baseTypography.bodySmall),
                    labelLarge = tight(baseTypography.labelLarge),
                    labelMedium = tight(baseTypography.labelMedium),
                    labelSmall = tight(baseTypography.labelSmall)
                ),
                colorScheme = if (dark) darkColorScheme(
                    primary = Color(0xFFE53935),
                    background = Color.Black,
                    surface = Color(0xFF1C1C1E),
                    onBackground = Color.White,
                    onSurface = Color.White
                ) else lightColorScheme(
                    primary = Color(0xFFE53935),
                    background = Color(0xFFF2F2F7),
                    surface = Color.White,
                    onBackground = Color(0xFF111114),
                    onSurface = Color(0xFF111114)
                )
            ) {
                CompositionLocalProvider(
                    LocalTextStyle provides LocalTextStyle.current.copy(
                        lineHeight = 1.2.em,
                        fontFamily = appFontFamily(this, AppTheme.fontId)
                    )
                ) {
                    Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
                        val currentIntent = intentState.value
                        val uri = currentIntent?.let { viewerUri(it) }
                        if (currentIntent == null || uri == null) {
                            ViewerErrorScreen(onClose = { finish() })
                        } else {
                            key(normalizedUri(uri)) {
                                var unlocked by remember {
                                    mutableStateOf(!MolaCode.appLockEnabled(this@MediaViewerActivity))
                                }
                                var everUnlocked by remember { mutableStateOf(unlocked) }
                                val initialAutoLockGeneration = remember {
                                    MolaCodeSession.autoLockGeneration.value
                                }
                                LaunchedEffect(Unit) {
                                    MolaCodeSession.autoLockGeneration.collect { generation ->
                                        if (generation > initialAutoLockGeneration &&
                                            MolaCode.appLockEnabled(this@MediaViewerActivity)
                                        ) {
                                            unlocked = false
                                        }
                                    }
                                }
                                Box(modifier = Modifier.fillMaxSize()) {
                                    if (everUnlocked) {
                                        ViewerScreen(
                                            intent = currentIntent,
                                            uri = uri,
                                            onClose = { finish() }
                                        )
                                    }
                                    if (!unlocked) {
                                        BackHandler { finish() }
                                        MolaCodeLockScreen(
                                            title = "Mola Code",
                                            message = "Enter your Mola Code to open Mola Viewer.",
                                            onUnlocked = {
                                                unlocked = true
                                                everUnlocked = true
                                            },
                                            onCancel = { finish() }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intentState.value = intent
    }
}

@Composable
private fun ViewerErrorScreen(onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Cannot Open File",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "This photo or video could not be opened.",
            color = Color(0xFFC7C7CC),
            fontSize = 15.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
        Box(
            modifier = Modifier
                .padding(top = 20.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF409CFF))
                .clickable { onClose() }
                .padding(horizontal = 24.dp, vertical = 11.dp)
        ) {
            Text(
                text = "Close",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ViewerScreen(intent: Intent, uri: Uri, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE) }
    var resolved by remember { mutableStateOf<Pair<List<MediaItem>, Int>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        val result = withContext(Dispatchers.IO) { resolveViewerItems(context, intent, uri) }
        if (result == null) failed = true else resolved = result
    }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("favorites", emptySet())!!.map { Uri.parse(it) }.toSet())
    }
    var mediaRatings by remember { mutableStateOf(loadMediaRatings(context)) }
    var hiddenUris by remember {
        mutableStateOf(prefs.getStringSet("hidden", emptySet())!!.map { Uri.parse(it) }.toSet())
    }
    var pendingHide by remember { mutableStateOf<MediaItem?>(null) }
    val scope = rememberCoroutineScope()
    fun applyToggleHidden(item: MediaItem) {
        val currentlyHidden = item.uri in hiddenUris || isMolaHideName(item.name)
        scope.launch {
            val changed = withContext(Dispatchers.IO) {
                if (currentlyHidden) unhideMedia(context, item) else hideMedia(context, item)
            }
            hiddenUris = if (currentlyHidden) {
                if (changed) hiddenUris - item.uri else hiddenUris
            } else {
                hiddenUris + item.uri
            }
            prefs.edit()
                .putStringSet("hidden", hiddenUris.map { it.toString() }.toSet())
                .apply()
        }
    }
    fun toggleHidden(item: MediaItem) {
        val currentlyHidden = item.uri in hiddenUris || isMolaHideName(item.name)
        if (!currentlyHidden && MolaCode.encryptionEnabled(context) && !MolaCodeSession.unlocked) {
            pendingHide = item
        } else {
            applyToggleHidden(item)
        }
    }
    BackHandler { onClose() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val current = resolved
        when {
            failed -> ViewerErrorScreen(onClose = onClose)
            current == null -> CircularProgressIndicator(
                color = Color(0xFFC7C7CC),
                modifier = Modifier.align(Alignment.Center)
            )
            else -> MediaViewer(
                items = current.first,
                initialIndex = current.second,
                favorites = favorites,
                fullHdr = prefs.getBoolean("hdr", true),
                zoomToFill = prefs.getBoolean("zoom_to_fill", true),
                autoplayMotion = intent.getBooleanExtra("mola_autoplay", false) ||
                    prefs.getBoolean("autoplay_motion", true),
                loopVideo = intent.getBooleanExtra("mola_autoplay", false) ||
                    prefs.getBoolean("loop_video", true),
                showRatingControls = prefs.getBoolean("show_rating_controls", false),
                mediaRatings = mediaRatings,
                onMediaRatingsChange = { updated ->
                    mediaRatings = updated
                    saveMediaRatings(context, updated)
                },
                onFavoritesChange = { updated ->
                    favorites = updated
                    prefs.edit()
                        .putStringSet("favorites", updated.map { it.toString() }.toSet())
                        .apply()
                },
                hiddenUris = hiddenUris,
                onToggleHidden = { item -> toggleHidden(item) },
                onBack = onClose
            )
        }
        val hideItem = pendingHide
        if (hideItem != null) {
            MolaCodeLockScreen(
                title = "Mola Code",
                message = "Enter your Mola Code to encrypt this file.",
                onUnlocked = {
                    pendingHide = null
                    applyToggleHidden(hideItem)
                },
                onCancel = { pendingHide = null }
            )
        }
    }
}

private fun resolveViewerItems(
    context: android.content.Context,
    intent: Intent,
    uri: Uri
): Pair<List<MediaItem>, Int>? {
    val readable = runCatching {
        context.contentResolver.openInputStream(uri)?.use { true } ?: false
    }.getOrDefault(false)
    if (!readable) return null
    val mimeType = (intent.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull())
        ?.lowercase()
        .orEmpty()
    var name = ""
    var sizeBytes = 0L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) name = cursor.getString(nameIndex).orEmpty()
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) sizeBytes = cursor.getLong(sizeIndex)
            }
        }
    }
    if (name.isBlank()) {
        name = Uri.decode(uri.lastPathSegment.orEmpty()).substringAfterLast('/')
    }
    if (name.isBlank()) name = "Untitled"
    val extension = name.substringAfterLast('.', "").lowercase()
    val video = when {
        mimeType.startsWith("video/") -> true
        mimeType.startsWith("image/") -> false
        else -> extension in videoExtensions
    }
    var timestampSeconds = 0L
    var dateTakenMillis = 0L
    var widthPx = 0
    var heightPx = 0
    var durationMs = 0L
    var album = ""
    var ownerPackage = ""
    var modifiedSeconds = 0L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.DATE_TAKEN,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.SIZE
            ),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                fun longColumn(column: String): Long {
                    val index = cursor.getColumnIndex(column)
                    return if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else 0L
                }
                fun intColumn(column: String): Int {
                    val index = cursor.getColumnIndex(column)
                    return if (index >= 0 && !cursor.isNull(index)) cursor.getInt(index) else 0
                }
                timestampSeconds = longColumn(MediaStore.MediaColumns.DATE_ADDED)
                dateTakenMillis = longColumn(MediaStore.MediaColumns.DATE_TAKEN)
                widthPx = intColumn(MediaStore.MediaColumns.WIDTH)
                heightPx = intColumn(MediaStore.MediaColumns.HEIGHT)
                modifiedSeconds = longColumn(MediaStore.MediaColumns.DATE_MODIFIED)
                if (sizeBytes <= 0L) sizeBytes = longColumn(MediaStore.MediaColumns.SIZE)
                val albumIndex = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                if (albumIndex >= 0) album = cursor.getString(albumIndex).orEmpty()
            }
        }
    }
    if (video) {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Video.Media.DURATION),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) durationMs = cursor.getLong(0)
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 30) {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) ownerPackage = cursor.getString(0).orEmpty()
            }
        }
    }
    if (timestampSeconds <= 0L) {
        timestampSeconds = if (dateTakenMillis > 0L) {
            dateTakenMillis / 1000
        } else {
            System.currentTimeMillis() / 1000
        }
    }
    val single = MediaItem(
        uri = uri,
        name = name,
        timestampSeconds = timestampSeconds,
        video = video,
        durationMs = durationMs,
        album = album,
        dateTakenMillis = dateTakenMillis,
        widthPx = widthPx,
        heightPx = heightPx,
        ownerPackage = ownerPackage,
        modifiedSeconds = modifiedSeconds,
        sizeBytes = sizeBytes
    )
    val permissions = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    val hasPermission = permissions.any { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
    if (!hasPermission || isMolaHideName(name)) return listOf(single) to 0
    val hiddenUris = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getStringSet("hidden", emptySet()).orEmpty()
    val library = loadMedia(context).orEmpty()
        .filterNot { isMolaHideName(it.name) || it.uriString in hiddenUris }
    val index = library.indexOfFirst { it.video == video && sameMedia(it.uri, uri) }
    return if (index >= 0) library to index else listOf(single) to 0
}
