package id.mola.galery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import id.mola.galery.ui.AppTheme
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import id.mola.galery.data.MediaThumbnailFetcher
import android.util.Log
import coil3.memory.MemoryCache
import coil3.disk.DiskCache
import okio.Path.Companion.toOkioPath
import id.mola.galery.ui.CrashScreen
import id.mola.galery.ui.MolaScreen
import id.mola.galery.util.crashFile
import id.mola.galery.util.installCrashHandler

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val startMs = android.os.SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        Log.d("MolaStartup", "onCreate start")
        installCrashHandler(this)
        val prefs = getSharedPreferences("mola", MODE_PRIVATE)
        AppTheme.mode = prefs.getInt("theme_mode", 1)
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(this)
                .memoryCache {
                    MemoryCache.Builder().maxSizePercent(this@MainActivity, 0.30).build()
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
            MaterialTheme(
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
                Surface(modifier = Modifier.fillMaxSize(), color = AppTheme.bg) {
                    var crashText by remember {
                        mutableStateOf(
                            crashFile(this@MainActivity)
                                .takeIf { it.exists() }
                                ?.readText()
                        )
                    }
                    val currentCrash = crashText
                    if (currentCrash != null) {
                        CrashScreen(crashText = currentCrash) {
                            crashFile(this@MainActivity).delete()
                            crashText = null
                        }
                    } else {
                        LaunchedEffect(Unit) {
                            Log.d(
                                "MolaStartup",
                                "first composition +" +
                                    (android.os.SystemClock.elapsedRealtime() - startMs) + "ms"
                            )
                        }
                        MolaScreen()
                    }
                }
            }
        }
    }
}
