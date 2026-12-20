package id.mola.galery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import id.mola.galery.ui.AppTheme
import id.mola.galery.ui.appFontFamily
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.em
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import id.mola.galery.data.MediaThumbnailFetcher
import id.mola.galery.data.ThumbMemoryCache
import id.mola.galery.data.ViewerImageCache
import android.util.Log
import coil3.memory.MemoryCache
import coil3.disk.DiskCache
import okio.Path.Companion.toOkioPath
import id.mola.galery.ui.CrashScreen
import id.mola.galery.ui.MolaScreen
import id.mola.galery.ui.MolaCodeLockScreen
import id.mola.galery.data.MolaAdvanceSecurity
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.data.MolaVault
import id.mola.galery.util.crashFile
import id.mola.galery.util.installCrashHandler

class MainActivity : ComponentActivity() {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val fraction = when {
            level >= TRIM_MEMORY_COMPLETE -> 0f
            level >= TRIM_MEMORY_MODERATE -> 0.25f
            level >= TRIM_MEMORY_BACKGROUND -> 0.5f
            level >= TRIM_MEMORY_UI_HIDDEN -> 0.75f
            level >= TRIM_MEMORY_RUNNING_CRITICAL -> 0.5f
            level >= TRIM_MEMORY_RUNNING_LOW -> 0.75f
            else -> return
        }
        ThumbMemoryCache.trimToFraction(fraction)
        ViewerImageCache.trimToFraction(fraction)
        runCatching {
            SingletonImageLoader.get(this).memoryCache?.let { cache ->
                cache.trimToSize((cache.maxSize * fraction).toLong())
            }
        }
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
        val startMs = android.os.SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        AppTheme.applyWindowAppearance(this)
        enableEdgeToEdge(
            statusBarStyle = if (AppTheme.appearanceDark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0),
            navigationBarStyle = if (AppTheme.appearanceDark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        )
        MolaAdvanceSecurity.apply(this, window)
        Log.d("MolaStartup", "onCreate start")
        installCrashHandler(this)
        runCatching {
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val modes = display?.supportedModes.orEmpty()
            val current = display?.mode
            val best = modes.filter {
                current == null || (it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight)
            }.maxByOrNull { it.refreshRate } ?: modes.maxByOrNull { it.refreshRate }
            if (best != null) {
                val attributes = window.attributes
                attributes.preferredDisplayModeId = best.modeId
                attributes.preferredRefreshRate = best.refreshRate
                window.attributes = attributes
            }
        }
        val initialCrashText = runCatching {
            val file = crashFile(this)
            val text = file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
            if (file.exists()) file.delete()
            text
        }.getOrNull()
        runCatching { MolaVault.clearDecryptedCache(this) }
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(this)
                .memoryCache {
                    MemoryCache.Builder().maxSizePercent(this@MainActivity, 0.20).build()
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
            val dark = AppTheme.dark
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                )
            }
            val baseTypography = Typography()
            fun tight(style: TextStyle) = style.copy(lineHeight = 1.2.em, fontFamily = appFontFamily(this, AppTheme.fontId))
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
                    LocalTextStyle provides LocalTextStyle.current.copy(lineHeight = 1.2.em, fontFamily = appFontFamily(this, AppTheme.fontId))
                ) {
                Surface(modifier = Modifier.fillMaxSize(), color = AppTheme.bg) {
                    var crashText by remember { mutableStateOf(initialCrashText) }
                    var appUnlocked by remember {
                        mutableStateOf(!MolaCode.appLockEnabled(this@MainActivity))
                    }
                    var everUnlocked by remember { mutableStateOf(appUnlocked) }
                    val initialAutoLockGeneration = remember {
                        MolaCodeSession.autoLockGeneration.value
                    }
                    LaunchedEffect(Unit) {
                        MolaCodeSession.autoLockGeneration.collect { generation ->
                            if (generation > initialAutoLockGeneration &&
                                MolaCode.appLockEnabled(this@MainActivity)
                            ) {
                                appUnlocked = false
                            }
                        }
                    }
                    val currentCrash = crashText
                    if (currentCrash != null) {
                        CrashScreen(crashText = currentCrash) {
                            crashFile(this@MainActivity).delete()
                            crashText = null
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (everUnlocked) {
                                LaunchedEffect(Unit) {
                                    Log.d(
                                        "MolaStartup",
                                        "first composition +" +
                                            (android.os.SystemClock.elapsedRealtime() - startMs) + "ms"
                                    )
                                }
                                MolaScreen()
                            }
                            if (!appUnlocked) {
                                BackHandler { }
                                MolaCodeLockScreen(
                                    title = "Mola Code",
                                    message = "Enter your Mola Code to open Mola Galery.",
                                    onUnlocked = {
                                        appUnlocked = true
                                        everUnlocked = true
                                    }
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
