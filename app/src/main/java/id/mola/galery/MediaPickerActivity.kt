package id.mola.galery

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import id.mola.galery.data.MolaAdvanceSecurity
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.data.gridThumbSize
import id.mola.galery.data.isMolaHideName
import id.mola.galery.data.loadMedia
import id.mola.galery.model.MediaItem
import id.mola.galery.ui.AppTheme
import id.mola.galery.ui.CloseIcon
import id.mola.galery.ui.MediaCell
import id.mola.galery.ui.MolaCodeLockScreen
import id.mola.galery.ui.appFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PickerRequest(
    val allowMultiple: Boolean,
    val maxItems: Int,
    val wantsImages: Boolean,
    val wantsVideos: Boolean,
    val imageSubtypes: Set<String>,
    val videoSubtypes: Set<String>
)

private fun parsePickerRequest(intent: Intent): PickerRequest {
    val mimeTypes = mutableListOf<String>()
    intent.type?.let { mimeTypes += it.lowercase() }
    intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.forEach { mimeTypes += it.lowercase() }
    intent.data?.let { data ->
        val path = data.path.orEmpty()
        when {
            path.contains("/images") -> mimeTypes += "image/*"
            path.contains("/video") -> mimeTypes += "video/*"
        }
    }
    val wantsImages = mimeTypes.isEmpty() || mimeTypes.any { it == "*/*" || it.startsWith("image/") }
    val wantsVideos = mimeTypes.isEmpty() || mimeTypes.any { it == "*/*" || it.startsWith("video/") }
    fun subtypes(prefix: String): Set<String> {
        val specific = mimeTypes
            .filter { it.startsWith(prefix) && !it.endsWith("/*") }
            .map { it.removePrefix(prefix) }
            .toSet()
        val wildcard = mimeTypes.any { it == "*/*" || it == prefix + "*" }
        return if (wildcard) emptySet() else specific
    }
    val maxItems = listOf(
        "android.provider.extra.PICK_IMAGES_MAX",
        "android.intent.extra.PICK_IMAGES_MAX",
        "maxItems",
        "max_items"
    ).firstNotNullOfOrNull { key ->
        intent.getIntExtra(key, 0).takeIf { it > 0 }
    } ?: 0
    val allowMultiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) ||
        intent.getBooleanExtra("android.intent.extra.ALLOW_MULTIPLE", false) ||
        maxItems > 1
    return PickerRequest(
        allowMultiple = allowMultiple,
        maxItems = maxItems,
        wantsImages = wantsImages,
        wantsVideos = wantsVideos,
        imageSubtypes = subtypes("image/"),
        videoSubtypes = subtypes("video/")
    )
}

private fun extensionOf(name: String): String =
    name.substringAfterLast('.', "").lowercase()

private fun subtypeMatches(item: MediaItem, subtypes: Set<String>): Boolean {
    if (subtypes.isEmpty()) return true
    val extension = extensionOf(item.name)
    val aliases = when (extension) {
        "jpg", "jpeg", "jpe" -> setOf("jpeg", "jpg")
        "tif", "tiff" -> setOf("tiff", "tif")
        "mpg", "mpeg" -> setOf("mpeg", "mpg")
        "mov" -> setOf("quicktime", "mov")
        "mkv" -> setOf("x-matroska", "mkv")
        "3gp" -> setOf("3gpp", "3gp")
        else -> setOf(extension)
    }
    return aliases.any { it in subtypes }
}

private fun mimeTypeOf(item: MediaItem): String {
    val extension = extensionOf(item.name)
    return when (extension) {
        "jpg", "jpeg", "jpe" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "avif" -> "image/avif"
        "bmp" -> "image/bmp"
        "mp4", "m4v" -> "video/mp4"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "avi" -> "video/x-msvideo"
        else -> if (item.video) "video/*" else "image/*"
    }
}

class MediaPickerActivity : ComponentActivity() {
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
        enableEdgeToEdge(
            statusBarStyle = if (AppTheme.appearanceDark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0),
            navigationBarStyle = if (AppTheme.appearanceDark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        )
        MolaAdvanceSecurity.apply(this, window)
        val request = parsePickerRequest(intent)
        val prefs = getSharedPreferences("mola", MODE_PRIVATE)
        val columns = prefs.getInt("grid_columns", 3).coerceIn(3, 15)
        setResult(Activity.RESULT_CANCELED)
        setContent {
            AppTheme.systemDark = isSystemInDarkTheme()
            val dark = AppTheme.dark
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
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
                    Surface(modifier = Modifier.fillMaxSize(), color = AppTheme.bg) {
                        var unlocked by remember {
                            mutableStateOf(!MolaCode.appLockEnabled(this@MediaPickerActivity))
                        }
                        var everUnlocked by remember { mutableStateOf(unlocked) }
                        val initialAutoLockGeneration = remember {
                            MolaCodeSession.autoLockGeneration.value
                        }
                        LaunchedEffect(Unit) {
                            MolaCodeSession.autoLockGeneration.collect { generation ->
                                if (generation > initialAutoLockGeneration &&
                                    MolaCode.appLockEnabled(this@MediaPickerActivity)
                                ) {
                                    unlocked = false
                                }
                            }
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (everUnlocked) {
                                MediaPickerScreen(
                                    request = request,
                                    columns = columns,
                                    onCancel = { finish() },
                                    onPicked = { picked -> deliverResult(picked) }
                                )
                            }
                            if (!unlocked) {
                                BackHandler { finish() }
                                MolaCodeLockScreen(
                                    title = "Mola Code",
                                    message = "Enter your Mola Code to pick media.",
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

    private fun deliverResult(picked: List<MediaItem>) {
        if (picked.isEmpty()) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        val result = Intent().apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val first = picked.first()
            setDataAndType(first.uri, mimeTypeOf(first))
            val clip = ClipData.newUri(contentResolver, "media", first.uri)
            picked.drop(1).forEach { item ->
                clip.addItem(ClipData.Item(item.uri))
            }
            clipData = clip
            if (picked.size > 1) {
                putParcelableArrayListExtra(
                    Intent.EXTRA_STREAM,
                    ArrayList<Uri>(picked.map { it.uri })
                )
            }
        }
        callingPackage?.let { target ->
            picked.forEach { item ->
                runCatching {
                    grantUriPermission(target, item.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }
        setResult(Activity.RESULT_OK, result)
        finish()
    }
}

@Composable
private fun MediaPickerScreen(
    request: PickerRequest,
    columns: Int,
    onCancel: () -> Unit,
    onPicked: (List<MediaItem>) -> Unit
) {
    val context = LocalContext.current
    val permissions = remember {
        when {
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
    }
    fun hasPermission(): Boolean = permissions.any { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
    var granted by remember { mutableStateOf(hasPermission()) }
    var asked by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = hasPermission()
        asked = true
    }
    LaunchedEffect(Unit) {
        if (!granted) permissionLauncher.launch(permissions)
    }
    var items by remember { mutableStateOf<List<MediaItem>?>(null) }
    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        items = withContext(Dispatchers.IO) {
            val hiddenUris = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
                .getStringSet("hidden", emptySet()).orEmpty()
            loadMedia(context).orEmpty().filter { item ->
                !isMolaHideName(item.name) && item.uriString !in hiddenUris &&
                    if (item.video) {
                        request.wantsVideos && subtypeMatches(item, request.videoSubtypes)
                    } else {
                        request.wantsImages && subtypeMatches(item, request.imageSubtypes)
                    }
            }
        }
    }
    var segment by remember { mutableStateOf(0) }
    val visibleItems = remember(items, segment) {
        val all = items.orEmpty()
        when (segment) {
            1 -> all.filter { !it.video }
            2 -> all.filter { it.video }
            else -> all
        }
    }
    var selected by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val title = when {
        request.allowMultiple -> "Select Media"
        request.wantsImages && !request.wantsVideos -> "Select Photo"
        request.wantsVideos && !request.wantsImages -> "Select Video"
        else -> "Select Media"
    }
    fun toggle(item: MediaItem) {
        if (!request.allowMultiple) {
            onPicked(listOf(item))
            return
        }
        selected = if (selected.any { it.uri == item.uri }) {
            selected.filterNot { it.uri == item.uri }
        } else if (request.maxItems <= 0 || selected.size < request.maxItems) {
            selected + item
        } else {
            selected
        }
    }
    val screenWidthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.roundToPx()
    }
    val thumbSize = remember(screenWidthPx, columns) { gridThumbSize(screenWidthPx, columns) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppTheme.bg)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 12.dp),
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
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    text = title,
                    color = AppTheme.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                if (request.allowMultiple) {
                    val limitText = if (request.maxItems > 0) {
                        " of " + request.maxItems
                    } else {
                        ""
                    }
                    Text(
                        text = selected.size.toString() + limitText + " selected",
                        color = AppTheme.secondary,
                        fontSize = 13.sp
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            if (request.allowMultiple) {
                val enabled = selected.isNotEmpty()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (enabled) Color(0xFF409CFF) else AppTheme.card2)
                        .clickable(enabled = enabled) { onPicked(selected) }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Done",
                        color = if (enabled) Color.White else AppTheme.secondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        if (request.wantsImages && request.wantsVideos) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(AppTheme.card)
                    .padding(3.dp)
            ) {
                listOf("All", "Photos", "Videos").forEachIndexed { index, label ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(17.dp))
                            .background(if (segment == index) AppTheme.card2 else Color.Transparent)
                            .clickable { segment = index }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = AppTheme.text,
                            fontSize = 14.sp,
                            fontWeight = if (segment == index) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            when {
                !granted && asked -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "No Access",
                            color = AppTheme.text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Allow photo and video access to pick media.",
                            color = AppTheme.secondary,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        Box(
                            modifier = Modifier
                                .padding(top = 20.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xFF409CFF))
                                .clickable { permissionLauncher.launch(permissions) }
                                .padding(horizontal = 24.dp, vertical = 11.dp)
                        ) {
                            Text(
                                text = "Allow Access",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                items == null -> {
                    CircularProgressIndicator(
                        color = AppTheme.secondary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                visibleItems.isEmpty() -> {
                    Text(
                        text = "No Items",
                        color = AppTheme.secondary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        items(visibleItems, key = { it.uriString }, contentType = { "media" }) { item ->
                            MediaCell(
                                item = item,
                                thumbSize = thumbSize,
                                badgeScale = (LocalConfiguration.current.screenWidthDp.toFloat() /
                                    columns / 133f).coerceIn(0.4f, 1.15f),
                                selected = selected.any { it.uri == item.uri },
                                selectMode = request.allowMultiple,
                                onLongClick = { toggle(item) },
                                onClick = { toggle(item) }
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.navigationBarsPadding())
    }
}
