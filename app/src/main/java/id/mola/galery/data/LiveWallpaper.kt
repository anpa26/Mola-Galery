package id.mola.galery.data

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.wallpaper.WallpaperService
import android.view.Surface
import android.view.SurfaceHolder
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper

object StaticWallpaper {
    fun set(context: Context, uri: Uri, lockScreen: Boolean): Boolean =
        setInternal(context, uri, lockScreen, markStaticMode = true)

    fun setFallback(context: Context, uri: Uri): Boolean =
        setInternal(context, uri, lockScreen = false, markStaticMode = false)

    private fun setInternal(
        context: Context,
        uri: Uri,
        lockScreen: Boolean,
        markStaticMode: Boolean
    ): Boolean {
        return runCatching {
            val manager = WallpaperManager.getInstance(context)
            val targetWidth = manager.desiredMinimumWidth.coerceAtLeast(720)
            val targetHeight = manager.desiredMinimumHeight.coerceAtLeast(1280)
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetWidth &&
                bounds.outHeight / (sample * 2) >= targetHeight
            ) {
                sample *= 2
            }
            val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            var bitmap = context.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, options)
            } ?: error("empty")
            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    androidx.exifinterface.media.ExifInterface(stream).getAttributeInt(
                        androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                        androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL)
            val matrix = android.graphics.Matrix()
            when (orientation) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            }
            if (!matrix.isIdentity) {
                val rotated = android.graphics.Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
                )
                if (rotated != bitmap && !bitmap.isRecycled) bitmap.recycle()
                bitmap = rotated
            }
            val scale = maxOf(
                targetWidth.toFloat() / bitmap.width,
                targetHeight.toFloat() / bitmap.height
            )
            val scaledWidth = (bitmap.width * scale).toInt().coerceAtLeast(targetWidth)
            val scaledHeight = (bitmap.height * scale).toInt().coerceAtLeast(targetHeight)
            val scaled = android.graphics.Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
            if (scaled != bitmap && !bitmap.isRecycled) bitmap.recycle()
            val cropped = android.graphics.Bitmap.createBitmap(
                scaled,
                ((scaledWidth - targetWidth) / 2).coerceAtLeast(0),
                ((scaledHeight - targetHeight) / 2).coerceAtLeast(0),
                targetWidth.coerceAtMost(scaledWidth),
                targetHeight.coerceAtMost(scaledHeight)
            )
            if (cropped != scaled && !scaled.isRecycled) scaled.recycle()
            val which = if (lockScreen && android.os.Build.VERSION.SDK_INT >= 24) {
                WallpaperManager.FLAG_LOCK
            } else {
                WallpaperManager.FLAG_SYSTEM
            }
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                val activeInfo = manager.wallpaperInfo
                if (!markStaticMode && activeInfo != null &&
                    activeInfo.packageName != context.packageName
                ) {
                    error("another live wallpaper is active")
                }
                if (which == WallpaperManager.FLAG_SYSTEM && activeInfo != null) {
                    manager.clear(WallpaperManager.FLAG_SYSTEM)
                }
                manager.setBitmap(cropped, null, true, which)
                if (markStaticMode && which == WallpaperManager.FLAG_SYSTEM &&
                    manager.wallpaperInfo != null
                ) {
                    error("live wallpaper still active")
                }
            } else {
                @Suppress("DEPRECATION")
                manager.setBitmap(cropped)
            }
            if (which == WallpaperManager.FLAG_SYSTEM && !markStaticMode) {
                val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
                val editor = prefs.edit()
                if (android.os.Build.VERSION.SDK_INT >= 24) {
                    editor.putInt(
                        "wallpaper_fallback_id",
                        manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
                    )
                }
                editor.commit()
            }
            if (which == WallpaperManager.FLAG_SYSTEM && markStaticMode) {
                context.getSharedPreferences("mola", Context.MODE_PRIVATE).edit()
                    .putString("wallpaper_mode", "static")
                    .putLong(
                        "wallpaper_generation",
                        maxOf(
                            System.currentTimeMillis(),
                            context.getSharedPreferences("mola", Context.MODE_PRIVATE)
                                .getLong("wallpaper_generation", 0L) + 1L
                        )
                    ).commit()
            }
            if (!cropped.isRecycled) cropped.recycle()
            true
        }.getOrDefault(false)
    }
}

object LiveWallpaper {
    fun file(context: Context): File = File(File(context.filesDir, "wallpaper"), "video.mp4")

    fun photoFiles(context: Context): List<File> {
        val dir = File(context.filesDir, "wallpaper")
        val count = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .getInt("wallpaper_photo_count", 0)
        return (0 until count).map { File(dir, "photo_$it.bin") }.filter { it.isFile }
    }

    fun prepare(context: Context, uri: Uri, loop: Boolean): Boolean {
        return runCatching {
            val target = file(context)
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "video.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: error("empty")
            if (target.exists()) target.delete()
            check(temp.renameTo(target))
            val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            prefs.edit().putBoolean("wallpaper_loop", loop)
                .putString("wallpaper_mode", "video")
                .putLong(
                    "wallpaper_generation",
                    maxOf(
                        System.currentTimeMillis(),
                        prefs.getLong("wallpaper_generation", 0L) + 1L
                    )
                ).commit()
            setVideoFallback(context, target)
            true
        }.getOrDefault(false)
    }

    private fun setVideoFallback(context: Context, videoFile: File) {
        runCatching {
            val retriever = android.media.MediaMetadataRetriever()
            val frame = try {
                retriever.setDataSource(videoFile.absolutePath)
                retriever.getFrameAtTime(
                    1000000L,
                    android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                ) ?: retriever.getFrameAtTime(
                    0L,
                    android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
            } finally {
                runCatching { retriever.release() }
            } ?: return
            val poster = File(videoFile.parentFile, "poster.jpg")
            poster.outputStream().use { output ->
                frame.compress(Bitmap.CompressFormat.JPEG, 92, output)
            }
            frame.recycle()
            StaticWallpaper.setFallback(context, Uri.fromFile(poster))
        }
    }

    fun preparePhoto(context: Context, uris: List<Uri>): Boolean {
        return runCatching {
            val target = uris.firstOrNull() ?: error("empty")
            val dir = File(context.filesDir, "wallpaper")
            dir.mkdirs()
            val temp = File(dir, "photo_new_0.tmp")
            context.contentResolver.openInputStream(target)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: error("empty")
            check(temp.isFile && temp.length() > 0L)
            dir.listFiles()?.filter { it.name.startsWith("photo_") && it.name.endsWith(".bin") }
                ?.forEach { it.delete() }
            check(temp.renameTo(File(dir, "photo_0.bin")))
            val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            prefs.edit().putString("wallpaper_mode", "photo")
                .putInt("wallpaper_photo_count", 1)
                .putLong(
                    "wallpaper_generation",
                    maxOf(
                        System.currentTimeMillis(),
                        prefs.getLong("wallpaper_generation", 0L) + 1L
                    )
                ).commit()
            StaticWallpaper.setFallback(context, Uri.fromFile(File(dir, "photo_0.bin")))
            true
        }.getOrDefault(false)
    }

    fun launchPreview(context: Context) {
        val component = ComponentName(context, LiveWallpaperService::class.java)
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        runCatching { context.startActivity(intent) }
            .onFailure {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_SET_WALLPAPER))
                }
            }
    }
}

private data class WallpaperSettings(
    val mode: String,
    val intensity: Float,
    val gyro: Boolean,
    val panorama: Boolean,
    val generation: Long,
    val leftSensitivity: Float,
    val rightSensitivity: Float,
    val upSensitivity: Float,
    val downSensitivity: Float,
    val leftDistance: Float,
    val rightDistance: Float,
    val upDistance: Float,
    val downDistance: Float,
    val gyroSensitivity: Float,
    val zoom: Float
)

class LiveWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = WallpaperEngine()

    inner class WallpaperEngine : Engine(), SensorEventListener {
        private var player: ExoPlayer? = null
        @Volatile private var visible = false
        @Volatile private var surfaceValid = false
        @Volatile private var destroyed = false
        private var attachedSurface: Surface? = null
        private var playerRetryCount = 0
        private var lastPlayerRecoveryMs = 0L
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile private var surfaceWidth = 0
        @Volatile private var surfaceHeight = 0
        @Volatile private var settings = readSettings()
        private var handlerThread: HandlerThread? = null
        private var handler: Handler? = null
        private var sensorManager: SensorManager? = null
        private var gyroSensor: Sensor? = null
        private var rotationSensor: Sensor? = null
        @Volatile private var appliedGeneration = -1L
        private var baseGravityX: Float? = null
        private var baseGravityY: Float? = null
        private var baseGravityZ: Float? = null
        private var sensorRegistered = false
        @Volatile private var swipeX = 0f
        @Volatile private var swipeY = 0f
        private var gyroX = 0f
        private var gyroY = 0f
        private var lastGyroTime = 0L
        @Volatile private var photoIndex = 0
        private var currentBitmap: Bitmap? = null
        @Volatile private var bitmapGeneration = -1L
        private var cameraX = 0f
        private var cameraY = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val frameRunnable = object : Runnable {
            override fun run() {
                if (destroyed) return
                try {
                    if (active() && settings.mode == "photo") drawPhotoFrame()
                } catch (_: Throwable) {
                } finally {
                    if (!destroyed && active() && settings.mode == "photo" && needsFrames()) {
                        handler?.postDelayed(this, frameIntervalMs())
                    }
                }
            }
        }
        private val playerWatchdog = object : Runnable {
            override fun run() {
                if (destroyed) return
                val latest = readSettings()
                if (latest.generation != settings.generation || latest.mode != settings.mode) {
                    applySettings()
                    if (active() && settings.mode == "video") {
                        mainHandler.postDelayed(this, 2000L)
                    }
                    return
                }
                if (active() && settings.mode == "video") {
                    ensurePlayerPlaying()
                    mainHandler.postDelayed(this, 2000L)
                }
            }
        }
        private val prefsListener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key != null && key.startsWith("wallpaper_")) {
                    mainHandler.post { applySettings() }
                }
            }

        private fun readSettings(): WallpaperSettings {
            val prefs = getSharedPreferences("mola", Context.MODE_PRIVATE)
            return WallpaperSettings(
                mode = prefs.getString("wallpaper_mode", "video") ?: "video",
                intensity = prefs.getInt("wallpaper_intensity", 70).coerceIn(0, 100) / 100f,
                gyro = prefs.getBoolean("wallpaper_gyro", false),
                panorama = prefs.getBoolean("wallpaper_panorama", false),
                generation = prefs.getLong("wallpaper_generation", 0L),
                leftSensitivity = prefs.getInt("wallpaper_left_sensitivity", 100).coerceIn(0, 200) / 100f,
                rightSensitivity = prefs.getInt("wallpaper_right_sensitivity", 100).coerceIn(0, 200) / 100f,
                upSensitivity = prefs.getInt("wallpaper_up_sensitivity", 100).coerceIn(0, 200) / 100f,
                downSensitivity = prefs.getInt("wallpaper_down_sensitivity", 100).coerceIn(0, 200) / 100f,
                leftDistance = prefs.getInt("wallpaper_left_distance", 100).coerceIn(0, 200) / 100f,
                rightDistance = prefs.getInt("wallpaper_right_distance", 100).coerceIn(0, 200) / 100f,
                upDistance = prefs.getInt("wallpaper_up_distance", 100).coerceIn(0, 200) / 100f,
                downDistance = prefs.getInt("wallpaper_down_distance", 100).coerceIn(0, 200) / 100f,
                gyroSensitivity = prefs.getInt("wallpaper_gyro_sensitivity", 100).coerceIn(0, 200) / 100f,
                zoom = prefs.getInt("wallpaper_zoom", 100).coerceIn(50, 160) / 100f
            )
        }

        private fun active(): Boolean = surfaceValid && (visible || isPreview)

        private fun needsFrames(): Boolean =
            settings.intensity > 0f && (settings.gyro || settings.panorama)

        private fun displayRefreshRate(): Float {
            val displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            val modes = display?.supportedModes.orEmpty()
            val matching = modes.filter {
                surfaceWidth <= 0 || surfaceHeight <= 0 ||
                    (it.physicalWidth == surfaceWidth && it.physicalHeight == surfaceHeight)
            }
            return (matching.maxOfOrNull { it.refreshRate }
                ?: modes.maxOfOrNull { it.refreshRate }
                ?: display?.refreshRate
                ?: 60f).coerceIn(60f, 144f)
        }

        private fun frameIntervalMs(): Long =
            (1000f / displayRefreshRate()).toLong().coerceAtLeast(1L)

        private fun applySurfaceFrameRate(holder: SurfaceHolder) {
            if (android.os.Build.VERSION.SDK_INT < 30) return
            runCatching {
                holder.surface.setFrameRate(
                    displayRefreshRate(),
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                )
            }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            ensureHandler()
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(prefsListener)
            sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        }

        private fun currentLoop(): Boolean =
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .getBoolean("wallpaper_loop", true)

        private fun applyLoopMode() {
            val loop = currentLoop()
            player?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }

        private fun requestRecyclePhotoBitmaps() {
            ensureHandler()
            handler?.post { recyclePhotoBitmaps() }
        }

        private fun applySettings() {
            if (destroyed) return
            val previousMode = settings.mode
            settings = readSettings()
            val mediaChanged = settings.generation != appliedGeneration
            if (settings.mode != previousMode || mediaChanged) {
                photoIndex = 0
                requestRecyclePhotoBitmaps()
                ensureHandler()
                handler?.post {
                    baseGravityX = null
                    baseGravityY = null
                    baseGravityZ = null
                    gyroX = 0f
                    gyroY = 0f
                    cameraX = 0f
                    cameraY = 0f
                }
                if (settings.mode == "video" && mediaChanged) stopPlayer()
            }
            if (!active()) {
                if (settings.mode == "photo") stopPlayer() else stopPhoto()
                if (settings.mode != "video") stopPlayer()
                return
            }
            if (settings.mode == "photo") {
                stopPlayer()
                startPhoto()
            } else if (settings.mode == "video") {
                stopPhoto()
                if (player == null || mediaChanged) startPlayer(surfaceHolder) else ensurePlayerPlaying()
            } else {
                stopPhoto()
                stopPlayer()
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceValid = holder.surface.isValid
            applySurfaceFrameRate(holder)
            settings = readSettings()
            val mediaChanged = settings.generation != appliedGeneration
            if (mediaChanged) {
                photoIndex = 0
                requestRecyclePhotoBitmaps()
                if (settings.mode == "video") stopPlayer()
            }
            playerRetryCount = 0
            if (settings.mode == "photo") {
                stopPlayer()
                startPhoto()
            } else if (settings.mode == "video") {
                stopPhoto()
                if (player == null || mediaChanged) {
                    startPlayer(holder)
                } else {
                    attachPlayerSurface(holder)
                    ensurePlayerPlaying()
                }
            } else {
                stopPhoto()
                stopPlayer()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            surfaceValid = holder.surface.isValid
            applySurfaceFrameRate(holder)
            settings = readSettings()
            val mediaChanged = settings.generation != appliedGeneration
            if (mediaChanged) {
                photoIndex = 0
                requestRecyclePhotoBitmaps()
                if (settings.mode == "video") stopPlayer()
            }
            if (settings.mode == "photo") {
                stopPlayer()
                ensureHandler()
                handler?.post {
                    drawPhotoFrame()
                    scheduleFrames()
                }
            } else if (settings.mode == "video" && (player == null || mediaChanged)) {
                stopPhoto()
                if (active()) startPlayer(holder)
            } else if (settings.mode == "video") {
                stopPhoto()
                attachPlayerSurface(holder)
                ensurePlayerPlaying()
            } else {
                stopPhoto()
                stopPlayer()
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            swipeX = if (xOffsetStep > 0f) ((xOffset - 0.5f) * 2f).coerceIn(-1f, 1f) else 0f
            swipeY = if (yOffsetStep > 0f) ((yOffset - 0.5f) * 2f).coerceIn(-1f, 1f) else 0f
            if (active() && settings.mode == "photo" && !needsFrames()) {
                ensureHandler()
                handler?.post { drawPhotoFrame() }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            settings = readSettings()
            val mediaChanged = settings.generation != appliedGeneration
            if (visible && mediaChanged) {
                photoIndex = 0
                requestRecyclePhotoBitmaps()
                if (settings.mode == "video") stopPlayer()
            }
            if (visible || isPreview) {
                playerRetryCount = 0
                if (settings.mode == "photo") {
                    stopPlayer()
                    startPhoto()
                } else if (settings.mode == "video") {
                    stopPhoto()
                    val currentPlayer = player
                    if (currentPlayer == null || mediaChanged) {
                        startPlayer(surfaceHolder)
                    } else {
                        attachPlayerSurface(surfaceHolder)
                        if (visible && !currentLoop() && currentPlayer.playbackState == Player.STATE_ENDED) {
                            currentPlayer.seekTo(0)
                            currentPlayer.play()
                            schedulePlayerWatchdog()
                        } else {
                            ensurePlayerPlaying()
                        }
                    }
                } else {
                    stopPhoto()
                    stopPlayer()
                }
            } else {
                mainHandler.removeCallbacks(playerWatchdog)
                player?.pause()
                stopPhotoRendering()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceValid = false
            mainHandler.removeCallbacks(playerWatchdog)
            player?.pause()
            player?.setVideoSurface(null)
            attachedSurface = null
            stopPhotoRendering()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            destroyed = true
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(prefsListener)
            mainHandler.removeCallbacks(playerWatchdog)
            stopPhoto()
            stopPlayer()
            handlerThread?.quitSafely()
            handlerThread = null
            handler = null
            super.onDestroy()
        }

        private fun schedulePlayerWatchdog() {
            mainHandler.removeCallbacks(playerWatchdog)
            if (!destroyed && active() && settings.mode == "video") {
                mainHandler.postDelayed(playerWatchdog, 2000L)
            }
        }

        private fun attachPlayerSurface(holder: SurfaceHolder) {
            val currentPlayer = player ?: return
            val surface = holder.surface
            if (!surface.isValid) {
                surfaceValid = false
                return
            }
            surfaceValid = true
            if (attachedSurface != surface) {
                currentPlayer.setVideoSurface(surface)
                attachedSurface = surface
            }
        }

        private fun recoverPlayer() {
            if (destroyed || !active() || settings.mode != "video") return
            val now = System.currentTimeMillis()
            if (playerRetryCount >= 5 && now - lastPlayerRecoveryMs > 30000L) {
                playerRetryCount = 0
            }
            if (playerRetryCount >= 5 || now - lastPlayerRecoveryMs < 750L) {
                schedulePlayerWatchdog()
                return
            }
            playerRetryCount++
            lastPlayerRecoveryMs = now
            stopPlayer()
            startPlayer(surfaceHolder)
        }

        private fun ensurePlayerPlaying() {
            if (destroyed || !active() || settings.mode != "video") return
            val currentPlayer = player
            if (currentPlayer == null) {
                startPlayer(surfaceHolder)
                return
            }
            attachPlayerSurface(surfaceHolder)
            if (!surfaceValid) return
            applyLoopMode()
            when {
                currentPlayer.playerError != null -> recoverPlayer()
                currentPlayer.playbackState == Player.STATE_ENDED -> {
                    if (currentLoop()) {
                        currentPlayer.seekTo(0)
                        currentPlayer.play()
                    }
                }
                currentPlayer.playbackState == Player.STATE_IDLE -> {
                    currentPlayer.prepare()
                    currentPlayer.play()
                }
                !currentPlayer.playWhenReady -> currentPlayer.play()
            }
            schedulePlayerWatchdog()
        }

        private fun startPlayer(holder: SurfaceHolder) {
            if (destroyed || settings.mode != "video") return
            val videoFile = LiveWallpaper.file(this@LiveWallpaperService)
            if (!videoFile.isFile || !holder.surface.isValid) {
                schedulePlayerWatchdog()
                return
            }
            surfaceValid = true
            val playerGeneration = settings.generation
            stopPlayer()
            val createdPlayer = ExoPlayer.Builder(this@LiveWallpaperService)
                .setLooper(Looper.getMainLooper())
                .build()
            player = createdPlayer
            createdPlayer.apply {
                volume = 0f
                setWakeMode(C.WAKE_MODE_LOCAL)
                repeatMode = if (currentLoop()) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if (player === createdPlayer) recoverPlayer()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (player !== createdPlayer) return
                        if (playbackState == Player.STATE_READY) {
                            playerRetryCount = 0
                            appliedGeneration = playerGeneration
                        }
                        if (playbackState == Player.STATE_ENDED && currentLoop() && active()) {
                            createdPlayer.seekTo(0)
                            createdPlayer.play()
                        }
                    }
                })
                setVideoSurface(holder.surface)
                attachedSurface = holder.surface
                setMediaItem(MediaItem.fromUri(Uri.fromFile(videoFile)))
                prepare()
                if (active()) play()
            }
            schedulePlayerWatchdog()
        }

        private fun stopPlayer() {
            mainHandler.removeCallbacks(playerWatchdog)
            player?.release()
            player = null
            attachedSurface = null
        }

        private fun ensureHandler() {
            if (handlerThread == null) {
                handlerThread = HandlerThread("mola-wallpaper").apply { start() }
                handler = Handler(handlerThread!!.looper)
            }
        }

        private fun startPhoto() {
            ensureHandler()
            handler?.post {
                if (destroyed || settings.mode != "photo") return@post
                registerSensor()
                if (active()) {
                    drawPhotoFrame()
                    scheduleFrames()
                }
            }
        }

        private fun scheduleFrames() {
            handler?.removeCallbacks(frameRunnable)
            if (!destroyed && active() && settings.mode == "photo" && needsFrames()) {
                handler?.postDelayed(frameRunnable, frameIntervalMs())
            }
        }

        private fun stopPhotoRendering() {
            handler?.removeCallbacks(frameRunnable)
            handler?.post { unregisterSensor() }
        }

        private fun stopPhoto() {
            stopPhotoRendering()
            handler?.post { recyclePhotoBitmaps() }
        }

        private fun registerSensor() {
            if (!settings.gyro) {
                unregisterSensor()
                return
            }
            if (sensorRegistered) return
            val candidates = listOfNotNull(
                sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY),
                sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR),
                sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR),
                sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
                gyroSensor
            ).distinctBy { it.type }
            for (sensor in candidates) {
                if (sensorManager?.registerListener(this, sensor, 8000, 0, handler) == true) {
                    sensorRegistered = true
                    break
                }
            }
            lastGyroTime = 0L
            baseGravityX = null
            baseGravityY = null
            baseGravityZ = null
        }

        private fun unregisterSensor() {
            if (!sensorRegistered) return
            sensorManager?.unregisterListener(this)
            sensorRegistered = false
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (!active() || settings.mode != "photo" || !settings.gyro) return
            val gravity = when (event.sensor.type) {
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER ->
                    floatArrayOf(event.values[0], event.values[1], event.values[2])
                Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                    val matrix = FloatArray(9)
                    SensorManager.getRotationMatrixFromVector(matrix, event.values)
                    floatArrayOf(matrix[3] * 9.81f, matrix[4] * 9.81f, matrix[5] * 9.81f)
                }
                else -> null
            }
            if (gravity != null) {
                if (baseGravityX == null || baseGravityY == null || baseGravityZ == null) {
                    baseGravityX = gravity[0]
                    baseGravityY = gravity[1]
                    baseGravityZ = gravity[2]
                    return
                }
                val deltaX = gravity[0] - (baseGravityX ?: gravity[0])
                val deltaZ = gravity[2] - (baseGravityZ ?: gravity[2])
                val targetX = (-deltaX / 1.85f * settings.gyroSensitivity).coerceIn(-1f, 1f)
                val targetY = (-deltaZ / 1.45f * settings.gyroSensitivity).coerceIn(-1f, 1f)
                gyroX += (targetX - gyroX) * 0.45f
                gyroY += (targetY - gyroY) * 0.45f
                baseGravityX = (baseGravityX ?: gravity[0]) + deltaX * 0.00005f
                baseGravityZ = (baseGravityZ ?: gravity[2]) + deltaZ * 0.00005f
                return
            }
            if (lastGyroTime == 0L) {
                lastGyroTime = event.timestamp
                return
            }
            val dt = ((event.timestamp - lastGyroTime) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastGyroTime = event.timestamp
            gyroX = (gyroX * 0.995f - event.values[1] * dt * 2.9f * settings.gyroSensitivity).coerceIn(-1f, 1f)
            gyroY = (gyroY * 0.995f - event.values[0] * dt * 3.8f * settings.gyroSensitivity).coerceIn(-1f, 1f)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        private fun decodePhoto(file: File): Bitmap? {
            if (!file.isFile) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) {
                sample *= 2
            }
            var bitmap = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            ) ?: return null
            val orientation = runCatching {
                androidx.exifinterface.media.ExifInterface(file.absolutePath).getAttributeInt(
                    androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                    androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL)
            val matrix = Matrix()
            when (orientation) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            }
            if (!matrix.isIdentity) {
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated != bitmap && !bitmap.isRecycled) bitmap.recycle()
                bitmap = rotated
            }
            return bitmap
        }

        private fun ensureCurrentBitmap(files: List<File>) {
            if (files.isEmpty()) return
            if (currentBitmap == null || bitmapGeneration != settings.generation) {
                recyclePhotoBitmaps()
                photoIndex = photoIndex.coerceIn(0, files.lastIndex)
                val file = files[photoIndex]
                currentBitmap = decodePhoto(file)
                bitmapGeneration = settings.generation
            }
        }

        private fun updateCamera() {
            val rawX = gyroX + swipeX * 0.75f
            val rawY = gyroY + swipeY * 0.65f
            val targetX = (rawX * if (rawX >= 0f) settings.rightSensitivity else settings.leftSensitivity)
                .coerceIn(-1f, 1f)
            val targetY = (rawY * if (rawY >= 0f) settings.downSensitivity else settings.upSensitivity)
                .coerceIn(-1f, 1f)
            cameraX += (targetX - cameraX) * 0.45f
            cameraY += (targetY - cameraY) * 0.45f
        }

        private fun distanceX(offset: Float): Float =
            if (offset < 0f) settings.leftDistance else settings.rightDistance

        private fun distanceY(offset: Float): Float =
            if (offset < 0f) settings.upDistance else settings.downDistance

        private fun drawPanorama(canvas: Canvas, bitmap: Bitmap) {
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            val coverScale = maxOf(width / bitmap.width, height / bitmap.height)
            val excessX = bitmap.width * coverScale - width
            val excessY = bitmap.height * coverScale - height
            val neededZoom = if (excessX < width * 0.18f || excessY < height * 0.18f) 1.22f else 1f
            val scale = coverScale * neededZoom * settings.zoom
            val drawnWidth = bitmap.width * scale
            val drawnHeight = bitmap.height * scale
            val maxOffsetX = maxOf(0f, (drawnWidth - width) / 2f)
            val maxOffsetY = maxOf(0f, (drawnHeight - height) / 2f)
            val range = 0.45f + settings.intensity * 1.05f
            val travelX = maxOf(maxOffsetX, width * 0.09f)
            val travelY = maxOf(maxOffsetY, height * 0.07f)
            val limitX = if (drawnWidth >= width) maxOffsetX else travelX
            val limitY = if (drawnHeight >= height) maxOffsetY else travelY
            val rawOffsetX = -cameraX * range * travelX
            val rawOffsetY = -cameraY * range * travelY
            val offsetX = (rawOffsetX * distanceX(rawOffsetX)).coerceIn(-limitX, limitX)
            val offsetY = (rawOffsetY * distanceY(rawOffsetY)).coerceIn(-limitY, limitY)
            val left = (width - drawnWidth) / 2f + offsetX
            val top = (height - drawnHeight) / 2f + offsetY
            paint.alpha = 255
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(left, top, left + drawnWidth, top + drawnHeight),
                paint
            )
        }

        private fun drawCover(canvas: Canvas, bitmap: Bitmap) {
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            val maxDistance = maxOf(
                settings.leftDistance, settings.rightDistance,
                settings.upDistance, settings.downDistance
            )
            val zoom = (1.07f + settings.intensity * 0.07f * maxDistance) * settings.zoom
            val scale = maxOf(width / bitmap.width, height / bitmap.height) * zoom
            val drawnWidth = bitmap.width * scale
            val drawnHeight = bitmap.height * scale
            val maxOffsetX = maxOf(0f, (drawnWidth - width) / 2f)
            val maxOffsetY = maxOf(0f, (drawnHeight - height) / 2f)
            val travelX = maxOf(maxOffsetX, width * 0.09f)
            val travelY = maxOf(maxOffsetY, height * 0.07f)
            val limitX = if (drawnWidth >= width) maxOffsetX else travelX
            val limitY = if (drawnHeight >= height) maxOffsetY else travelY
            val rawOffsetX = -cameraX * settings.intensity * travelX * 1.35f
            val rawOffsetY = -cameraY * settings.intensity * travelY * 1.55f
            val offsetX = (rawOffsetX * distanceX(rawOffsetX)).coerceIn(-limitX, limitX)
            val offsetY = (rawOffsetY * distanceY(rawOffsetY)).coerceIn(-limitY, limitY)
            val left = (width - drawnWidth) / 2f + offsetX
            val top = (height - drawnHeight) / 2f + offsetY
            paint.alpha = 255
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(left, top, left + drawnWidth, top + drawnHeight),
                paint
            )
        }

        private fun drawPhotoFrame() {
            if (destroyed || settings.mode != "photo" || !surfaceValid) return
            val files = LiveWallpaper.photoFiles(this@LiveWallpaperService)
            ensureCurrentBitmap(files)
            val holder = surfaceHolder
            if (!holder.surface.isValid) {
                surfaceValid = false
                return
            }
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            var drawn = false
            try {
                canvas.drawColor(Color.BLACK)
                updateCamera()
                val current = currentBitmap
                if (current != null && !current.isRecycled) {
                    if (settings.panorama) drawPanorama(canvas, current)
                    else drawCover(canvas, current)
                    drawn = true
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
            if (drawn) {
                appliedGeneration = settings.generation
            }
        }

        private fun recyclePhotoBitmaps() {
            currentBitmap?.recycle()
            currentBitmap = null
            bitmapGeneration = -1L
        }
    }
}
