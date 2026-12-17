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
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

object StaticWallpaper {
    fun set(context: Context, uri: Uri, lockScreen: Boolean): Boolean {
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
                manager.setBitmap(cropped, null, true, which)
                if (manager.wallpaperInfo != null) {
                    manager.clear(which)
                    manager.setBitmap(cropped, null, true, which)
                }
            } else {
                @Suppress("DEPRECATION")
                manager.setBitmap(cropped)
            }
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
            true
        }.getOrDefault(false)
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
    val threeDPanorama: Boolean,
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
        @Volatile private var visible = true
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
        private var depthMap: FloatArray? = null
        private var segmentationMask: FloatArray? = null
        private var maskWidth = 0
        private var maskHeight = 0
        private var builtWithSegmentation = false
        private var depthSeparation = 0.55f
        private var currentPhotoKey = ""
        private val attempted3dKeys = mutableSetOf<String>()
        private var foregroundBitmap: Bitmap? = null
        private var backgroundPlate: Bitmap? = null
        private var plateMarginX = 0f
        private var plateMarginY = 0f
        private var depthWidth = 0
        private var depthHeight = 0
        private var lastDepthAttemptMs = 0L
        private var depthBuildPending = false
        private var cameraX = 0f
        private var cameraY = 0f
        private var ortSession: OrtSession? = null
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
                gyro = prefs.getBoolean("wallpaper_gyro", true),
                threeDPanorama = prefs.getBoolean(
                    "wallpaper_3d_panorama",
                    prefs.getBoolean("wallpaper_spatial", true)
                ),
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
            settings.intensity > 0f && (settings.gyro || settings.panorama || settings.threeDPanorama)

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
            val previousThreeDPanorama = settings.threeDPanorama
            settings = readSettings()
            if (settings.threeDPanorama != previousThreeDPanorama) {
                ensureHandler()
                handler?.post {
                    depthMap = null
                    depthWidth = 0
                    depthHeight = 0
                    segmentationMask = null
                    maskWidth = 0
                    maskHeight = 0
                    recycleSpatialLayers()
                    currentBitmap?.let { build3dLayers(it) }
                    if (active() && settings.mode == "photo") {
                        drawPhotoFrame()
                        scheduleFrames()
                    }
                }
            }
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
            if (settings.mode == "photo") {
                ensureHandler()
                handler?.post {
                    drawPhotoFrame()
                    scheduleFrames()
                }
            } else if (settings.mode == "video" && player == null) {
                if (active()) startPlayer(holder)
            } else if (settings.mode == "video") {
                attachPlayerSurface(holder)
                ensurePlayerPlaying()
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
            ensureHandler()
            handler?.post {
                runCatching { ortSession?.close() }
                ortSession = null
            }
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
            appliedGeneration = settings.generation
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
                        if (playbackState == Player.STATE_READY) playerRetryCount = 0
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

        private fun estimateDepth(bitmap: Bitmap): FloatArray? {
            if (!settings.threeDPanorama) return null
            val model = FeatureModel.file(
                this@LiveWallpaperService,
                "depth_anything_v2_small_q8.onnx"
            )
            if (!model.isFile || model.length() != 27258801L) return null
            return runCatching {
                val size = 364
                val scaled = Bitmap.createScaledBitmap(bitmap, size, size, true)
                val pixels = IntArray(size * size)
                scaled.getPixels(pixels, 0, size, 0, 0, size, size)
                if (scaled != bitmap) scaled.recycle()
                val input = FloatArray(3 * size * size)
                val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
                val std = floatArrayOf(0.229f, 0.224f, 0.225f)
                for (index in pixels.indices) {
                    val pixel = pixels[index]
                    input[index] = ((pixel shr 16 and 0xFF) / 255f - mean[0]) / std[0]
                    input[size * size + index] = ((pixel shr 8 and 0xFF) / 255f - mean[1]) / std[1]
                    input[2 * size * size + index] = ((pixel and 0xFF) / 255f - mean[2]) / std[2]
                }
                val session = ortSession ?: run {
                    val options = OrtSession.SessionOptions().apply {
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        setIntraOpNumThreads(2)
                    }
                    OrtEnvironment.getEnvironment().createSession(model.absolutePath, options)
                        .also { ortSession = it }
                }
                val tensor = OnnxTensor.createTensor(
                    OrtEnvironment.getEnvironment(),
                    FloatBuffer.wrap(input),
                    longArrayOf(1, 3, size.toLong(), size.toLong())
                )
                val output = session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                    val buffer = (result[0] as OnnxTensor).floatBuffer
                    FloatArray(size * size).also { buffer.get(it) }
                }
                tensor.close()
                val sorted = output.copyOf().also { it.sort() }
                val low = sorted[(sorted.size * 0.02f).toInt()]
                val high = sorted[(sorted.size * 0.98f).toInt()]
                val range = (high - low).coerceAtLeast(0.0001f)
                var depth = FloatArray(output.size) { index ->
                    val normalized = ((output[index] - low) / range).coerceIn(0f, 1f)
                    val stretched = ((normalized - 0.5f) * 1.15f + 0.5f).coerceIn(0f, 1f)
                    Math.pow(stretched.toDouble(), 0.92).toFloat()
                }
                repeat(4) {
                    val blurred = FloatArray(depth.size)
                    for (y in 0 until size) {
                        for (x in 0 until size) {
                            var sum = 0f
                            var count = 0
                            for (dy in -1..1) {
                                val yy = (y + dy).coerceIn(0, size - 1)
                                for (dx in -1..1) {
                                    val xx = (x + dx).coerceIn(0, size - 1)
                                    sum += depth[yy * size + xx]
                                    count++
                                }
                            }
                            blurred[y * size + x] = sum / count
                        }
                    }
                    depth = blurred
                }
                depthWidth = size
                depthHeight = size
                depth
            }.getOrNull()
        }


        private fun estimateSegmentation(bitmap: Bitmap): FloatArray? {
            if (!settings.threeDPanorama) return null
            val model = FeatureModel.file(
                this@LiveWallpaperService,
                "birefnet_lite_512_fp16.onnx"
            )
            if (!model.isFile || model.length() != 100426205L) return null
            return runCatching {
                val size = 512
                val scaled = Bitmap.createScaledBitmap(bitmap, size, size, true)
                val pixels = IntArray(size * size)
                scaled.getPixels(pixels, 0, size, 0, 0, size, size)
                if (scaled != bitmap) scaled.recycle()
                val input = FloatArray(3 * size * size)
                val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
                val std = floatArrayOf(0.229f, 0.224f, 0.225f)
                for (index in pixels.indices) {
                    val pixel = pixels[index]
                    input[index] = ((pixel shr 16 and 0xFF) / 255f - mean[0]) / std[0]
                    input[size * size + index] = ((pixel shr 8 and 0xFF) / 255f - mean[1]) / std[1]
                    input[2 * size * size + index] = ((pixel and 0xFF) / 255f - mean[2]) / std[2]
                }
                val options = OrtSession.SessionOptions().apply {
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    setIntraOpNumThreads(2)
                    setInterOpNumThreads(1)
                }
                val session = OrtEnvironment.getEnvironment()
                    .createSession(model.absolutePath, options)
                try {
                    val tensor = OnnxTensor.createTensor(
                        OrtEnvironment.getEnvironment(),
                        FloatBuffer.wrap(input),
                        longArrayOf(1, 3, size.toLong(), size.toLong())
                    )
                    try {
                        val logits = session.run(
                            mapOf(session.inputNames.first() to tensor)
                        ).use { result ->
                            val buffer = (result[0] as OnnxTensor).floatBuffer
                            FloatArray(size * size).also { buffer.get(it) }
                        }
                        var foregroundCount = 0
                        val mask = FloatArray(logits.size) { index ->
                            val logit = logits[index].coerceIn(-30f, 30f)
                            val value = (1.0 / (1.0 + Math.exp(-logit.toDouble()))).toFloat()
                            if (value > 0.5f) foregroundCount++
                            value
                        }
                        val fraction = foregroundCount.toFloat() / mask.size
                        if (fraction < 0.001f || fraction > 0.98f) {
                            null
                        } else {
                            maskWidth = size
                            maskHeight = size
                            mask
                        }
                    } finally {
                        tensor.close()
                    }
                } finally {
                    session.close()
                }
            }.getOrNull()
        }

        private fun cache3dBase(): String? =
            currentPhotoKey.takeIf { it.isNotEmpty() }?.let { "cache3d_v2_$it" }

        private fun loadCached3dLayers(bitmap: Bitmap): Boolean {
            val base = cache3dBase() ?: return false
            return runCatching {
                val dir = File(filesDir, "wallpaper")
                val metadata = File(dir, "${base}_meta.txt").readLines()
                    .mapNotNull { line ->
                        val parts = line.split("=", limit = 2)
                        if (parts.size == 2) parts[0] to parts[1] else null
                    }.toMap()
                if (metadata["width"]?.toIntOrNull() != bitmap.width ||
                    metadata["height"]?.toIntOrNull() != bitmap.height
                ) return@runCatching false
                val foreground = BitmapFactory.decodeFile(File(dir, "${base}_foreground.png").absolutePath)
                    ?: return@runCatching false
                val plate = BitmapFactory.decodeFile(File(dir, "${base}_plate.png").absolutePath)
                if (plate == null || foreground.width != bitmap.width ||
                    foreground.height != bitmap.height || plate.width <= bitmap.width ||
                    plate.height <= bitmap.height
                ) {
                    foreground.recycle()
                    plate?.recycle()
                    return@runCatching false
                }
                val cachedDepthWidth = metadata["depthWidth"]?.toIntOrNull() ?: 0
                val cachedDepthHeight = metadata["depthHeight"]?.toIntOrNull() ?: 0
                val depthFile = File(dir, "${base}_depth.bin")
                if (cachedDepthWidth > 0 && cachedDepthHeight > 0 &&
                    depthFile.length() == cachedDepthWidth.toLong() * cachedDepthHeight * 4L
                ) {
                    val bytes = depthFile.readBytes()
                    val floats = FloatArray(cachedDepthWidth * cachedDepthHeight)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                        .asFloatBuffer().get(floats)
                    depthMap = floats
                    depthWidth = cachedDepthWidth
                    depthHeight = cachedDepthHeight
                }
                var foregroundDepthSum = 0f
                var foregroundDepthCount = 0
                var backgroundDepthSum = 0f
                var backgroundDepthCount = 0
                for (row in 0 until 64) {
                    val v = row / 63f
                    for (column in 0 until 64) {
                        val u = column / 63f
                        val alpha = subjectAlpha(u, v)
                        val depth = sampleDepth(u, v)
                        if (alpha > 0.7f) {
                            foregroundDepthSum += depth
                            foregroundDepthCount++
                        } else if (alpha < 0.3f) {
                            backgroundDepthSum += depth
                            backgroundDepthCount++
                        }
                    }
                }
                depthSeparation = if (foregroundDepthCount > 0 && backgroundDepthCount > 0) {
                    ((foregroundDepthSum / foregroundDepthCount) -
                        (backgroundDepthSum / backgroundDepthCount)).coerceIn(0.1f, 1f)
                } else {
                    0.55f
                }
                foregroundBitmap = foreground
                backgroundPlate = plate
                plateMarginX = metadata["plateMarginX"]?.toFloatOrNull() ?: 0.09f
                plateMarginY = metadata["plateMarginY"]?.toFloatOrNull() ?: 0.09f
                depthSeparation = (metadata["depthSeparation"]?.toFloatOrNull() ?: 0.55f)
                    .coerceIn(0.1f, 1f)
                builtWithSegmentation = metadata["segmentation"] == "1"
                true
            }.getOrDefault(false)
        }

        private fun saveCached3dLayers(bitmap: Bitmap) {
            val base = cache3dBase() ?: return
            val foreground = foregroundBitmap ?: return
            val plate = backgroundPlate ?: return
            runCatching {
                val dir = File(filesDir, "wallpaper").apply { mkdirs() }
                fun writeBitmap(source: Bitmap, name: String) {
                    val temp = File(dir, "$name.tmp")
                    temp.outputStream().use { output ->
                        check(source.compress(Bitmap.CompressFormat.PNG, 100, output))
                    }
                    val target = File(dir, name)
                    if (target.exists()) target.delete()
                    check(temp.renameTo(target))
                }
                writeBitmap(foreground, "${base}_foreground.png")
                writeBitmap(plate, "${base}_plate.png")
                val depth = depthMap
                if (depth != null && depthWidth > 0 && depthHeight > 0) {
                    val buffer = ByteBuffer.allocate(depth.size * 4)
                        .order(ByteOrder.LITTLE_ENDIAN)
                    buffer.asFloatBuffer().put(depth)
                    File(dir, "${base}_depth.bin").writeBytes(buffer.array())
                }
                File(dir, "${base}_meta.txt").writeText(
                    listOf(
                        "width=${bitmap.width}",
                        "height=${bitmap.height}",
                        "plateMarginX=$plateMarginX",
                        "plateMarginY=$plateMarginY",
                        "depthSeparation=$depthSeparation",
                        "depthWidth=$depthWidth",
                        "depthHeight=$depthHeight",
                        "segmentation=${if (builtWithSegmentation) 1 else 0}"
                    ).joinToString("\n")
                )
                dir.listFiles()?.filter {
                    it.name.startsWith("cache3d_") && !it.name.startsWith(base)
                }?.forEach { it.delete() }
            }
        }

        private fun begin3dBuildAttempt(): Boolean {
            val base = cache3dBase() ?: return true
            val marker = File(File(filesDir, "wallpaper"), "${base}_attempt")
            if (marker.isFile && base !in attempted3dKeys &&
                System.currentTimeMillis() - marker.lastModified() < 15L * 60L * 1000L
            ) return false
            attempted3dKeys += base
            runCatching {
                marker.parentFile?.mkdirs()
                marker.writeText(System.currentTimeMillis().toString())
            }
            return true
        }

        private fun end3dBuildAttempt() {
            val base = cache3dBase() ?: return
            runCatching { File(File(filesDir, "wallpaper"), "${base}_attempt").delete() }
        }

        private fun build3dLayers(bitmap: Bitmap) {
            if (bitmap.isRecycled) return
            depthMap = null
            depthWidth = 0
            depthHeight = 0
            segmentationMask = null
            maskWidth = 0
            maskHeight = 0
            recycleSpatialLayers()
            if (!settings.threeDPanorama) return
            if (loadCached3dLayers(bitmap)) return
            if (!begin3dBuildAttempt()) return
            try {
                depthMap = estimateDepth(bitmap)
                segmentationMask = estimateSegmentation(bitmap)
                if (depthMap != null || segmentationMask != null) {
                    buildSpatialLayers(bitmap)
                }
                builtWithSegmentation = segmentationMask != null &&
                    foregroundBitmap != null && backgroundPlate != null
                if (foregroundBitmap != null && backgroundPlate != null) {
                    saveCached3dLayers(bitmap)
                }
            } finally {
                end3dBuildAttempt()
                runCatching { ortSession?.close() }
                ortSession = null
            }
        }

        private fun recycleSpatialLayers() {
            foregroundBitmap?.recycle()
            foregroundBitmap = null
            backgroundPlate?.recycle()
            backgroundPlate = null
            plateMarginX = 0f
            plateMarginY = 0f
            builtWithSegmentation = false
        }

        private fun sampleMask(u: Float, v: Float): Float {
            val mask = segmentationMask ?: return -1f
            if (maskWidth <= 0 || maskHeight <= 0) return -1f
            val x = (u * (maskWidth - 1)).coerceIn(0f, (maskWidth - 1).toFloat())
            val y = (v * (maskHeight - 1)).coerceIn(0f, (maskHeight - 1).toFloat())
            val x0 = x.toInt()
            val y0 = y.toInt()
            val x1 = minOf(x0 + 1, maskWidth - 1)
            val y1 = minOf(y0 + 1, maskHeight - 1)
            val fx = x - x0
            val fy = y - y0
            val top = mask[y0 * maskWidth + x0] * (1f - fx) +
                mask[y0 * maskWidth + x1] * fx
            val bottom = mask[y1 * maskWidth + x0] * (1f - fx) +
                mask[y1 * maskWidth + x1] * fx
            return top * (1f - fy) + bottom * fy
        }

        private fun subjectAlpha(u: Float, v: Float): Float {
            val depthAlpha = smoothStep(0.40f, 0.60f, sampleDepth(u, v))
            val mask = sampleMask(u, v)
            if (mask < 0f) return depthAlpha
            val depthFill = if (mask > 0.12f) depthAlpha * 0.85f else 0f
            return maxOf(mask, depthFill).coerceIn(0f, 1f)
        }

        private fun backgroundBlend(u: Float, v: Float): Float {
            val depthBlend = smoothStep(0.34f, 0.52f, sampleDepth(u, v))
            val mask = sampleMask(u, v)
            if (mask < 0f) return depthBlend
            return maxOf(smoothStep(0.04f, 0.35f, mask), depthBlend * 0.35f)
                .coerceIn(0f, 1f)
        }

        private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
            val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun buildSpatialLayers(bitmap: Bitmap) {
            runCatching {
                val width = bitmap.width
                val height = bitmap.height
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                val foregroundPixels = IntArray(pixels.size)
                for (y in 0 until height) {
                    val v = if (height > 1) y.toFloat() / (height - 1) else 0f
                    for (x in 0 until width) {
                        val u = if (width > 1) x.toFloat() / (width - 1) else 0f
                        val alpha = subjectAlpha(u, v)
                        val index = y * width + x
                        foregroundPixels[index] = if (alpha <= 0.001f) 0 else {
                            val a = (alpha * 255f).toInt().coerceIn(0, 255)
                            (a shl 24) or (pixels[index] and 0x00FFFFFF)
                        }
                    }
                }
                val foreground = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                foreground.setPixels(foregroundPixels, 0, width, 0, 0, width, height)
                val filled = inpaintBackground(bitmap)
                val filledPixels = IntArray(width * height)
                filled.getPixels(filledPixels, 0, width, 0, 0, width, height)
                if (filled != bitmap) filled.recycle()
                val backgroundPixels = IntArray(pixels.size)
                for (y in 0 until height) {
                    val v = if (height > 1) y.toFloat() / (height - 1) else 0f
                    for (x in 0 until width) {
                        val u = if (width > 1) x.toFloat() / (width - 1) else 0f
                        val t = backgroundBlend(u, v)
                        val index = y * width + x
                        backgroundPixels[index] = if (t <= 0.001f) pixels[index] else {
                            val source = pixels[index]
                            val fill = filledPixels[index]
                            val r = (((source shr 16) and 0xFF) * (1f - t) +
                                ((fill shr 16) and 0xFF) * t).toInt()
                            val g = (((source shr 8) and 0xFF) * (1f - t) +
                                ((fill shr 8) and 0xFF) * t).toInt()
                            val b = ((source and 0xFF) * (1f - t) +
                                (fill and 0xFF) * t).toInt()
                            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                }
                val background = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                background.setPixels(backgroundPixels, 0, width, 0, 0, width, height)
                val marginX = (width * 0.09f).toInt().coerceAtLeast(8)
                val marginY = (height * 0.09f).toInt().coerceAtLeast(8)
                val plate = Bitmap.createBitmap(
                    width + marginX * 2,
                    height + marginY * 2,
                    Bitmap.Config.ARGB_8888
                )
                val plateCanvas = Canvas(plate)
                for (tileY in -1..1) {
                    for (tileX in -1..1) {
                        val left = marginX + tileX * width
                        val top = marginY + tileY * height
                        val matrix = Matrix()
                        matrix.postScale(
                            if (tileX % 2 != 0) -1f else 1f,
                            if (tileY % 2 != 0) -1f else 1f
                        )
                        matrix.postTranslate(
                            (if (tileX % 2 != 0) left + width else left).toFloat(),
                            (if (tileY % 2 != 0) top + height else top).toFloat()
                        )
                        plateCanvas.drawBitmap(background, matrix, paint)
                    }
                }
                background.recycle()
                foregroundBitmap = foreground
                backgroundPlate = plate
                plateMarginX = marginX.toFloat() / width
                plateMarginY = marginY.toFloat() / height
            }.onFailure {
                recycleSpatialLayers()
            }
        }

        private fun inpaintBackground(bitmap: Bitmap): Bitmap {
            val smallWidth = minOf(288, bitmap.width).coerceAtLeast(1)
            val smallHeight = (bitmap.height.toFloat() * smallWidth / bitmap.width)
                .toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, smallWidth, smallHeight, true)
            val colors = IntArray(smallWidth * smallHeight)
            scaled.getPixels(colors, 0, smallWidth, 0, 0, smallWidth, smallHeight)
            if (scaled != bitmap) scaled.recycle()
            val filled = BooleanArray(colors.size)
            var knownCount = 0
            for (y in 0 until smallHeight) {
                val v = if (smallHeight > 1) y.toFloat() / (smallHeight - 1) else 0f
                for (x in 0 until smallWidth) {
                    val u = if (smallWidth > 1) x.toFloat() / (smallWidth - 1) else 0f
                    val mask = sampleMask(u, v)
                    val known = if (mask >= 0f) {
                        mask < 0.04f && sampleDepth(u, v) < 0.72f
                    } else {
                        sampleDepth(u, v) < 0.40f
                    }
                    if (known) {
                        filled[y * smallWidth + x] = true
                        knownCount++
                    }
                }
            }
            if (knownCount >= colors.size * 0.02f && knownCount < colors.size) {
                val queue = ArrayDeque<Int>()
                val queued = BooleanArray(colors.size)
                fun enqueue(index: Int) {
                    if (!queued[index]) {
                        queued[index] = true
                        queue.addLast(index)
                    }
                }
                for (index in colors.indices) {
                    if (!filled[index]) continue
                    val x = index % smallWidth
                    val y = index / smallWidth
                    if ((x > 0 && !filled[index - 1]) ||
                        (x < smallWidth - 1 && !filled[index + 1]) ||
                        (y > 0 && !filled[index - smallWidth]) ||
                        (y < smallHeight - 1 && !filled[index + smallWidth])
                    ) enqueue(index)
                }
                while (queue.isNotEmpty()) {
                    val index = queue.removeFirst()
                    val x = index % smallWidth
                    val y = index / smallWidth
                    val neighbors = intArrayOf(
                        if (x > 0) index - 1 else -1,
                        if (x < smallWidth - 1) index + 1 else -1,
                        if (y > 0) index - smallWidth else -1,
                        if (y < smallHeight - 1) index + smallWidth else -1
                    )
                    for (neighbor in neighbors) {
                        if (neighbor < 0 || filled[neighbor]) continue
                        val nx = neighbor % smallWidth
                        val ny = neighbor / smallWidth
                        var r = 0
                        var g = 0
                        var b = 0
                        var count = 0
                        val around = intArrayOf(
                            if (nx > 0) neighbor - 1 else -1,
                            if (nx < smallWidth - 1) neighbor + 1 else -1,
                            if (ny > 0) neighbor - smallWidth else -1,
                            if (ny < smallHeight - 1) neighbor + smallWidth else -1
                        )
                        for (other in around) {
                            if (other < 0 || !filled[other]) continue
                            r += (colors[other] shr 16) and 0xFF
                            g += (colors[other] shr 8) and 0xFF
                            b += colors[other] and 0xFF
                            count++
                        }
                        if (count == 0) continue
                        colors[neighbor] = (0xFF shl 24) or
                            ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                        filled[neighbor] = true
                        enqueue(neighbor)
                    }
                }
                repeat(6) {
                    val blurred = colors.copyOf()
                    for (y in 0 until smallHeight) {
                        for (x in 0 until smallWidth) {
                            var r = 0
                            var g = 0
                            var b = 0
                            var count = 0
                            for (dy in -1..1) {
                                val yy = (y + dy).coerceIn(0, smallHeight - 1)
                                for (dx in -1..1) {
                                    val xx = (x + dx).coerceIn(0, smallWidth - 1)
                                    val color = colors[yy * smallWidth + xx]
                                    r += (color shr 16) and 0xFF
                                    g += (color shr 8) and 0xFF
                                    b += color and 0xFF
                                    count++
                                }
                            }
                            blurred[y * smallWidth + x] = (0xFF shl 24) or
                                ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                        }
                    }
                    blurred.copyInto(colors)
                }
            }
            val small = Bitmap.createBitmap(smallWidth, smallHeight, Bitmap.Config.ARGB_8888)
            small.setPixels(colors, 0, smallWidth, 0, 0, smallWidth, smallHeight)
            if (smallWidth == bitmap.width && smallHeight == bitmap.height) return small
            val result = Bitmap.createScaledBitmap(small, bitmap.width, bitmap.height, true)
            if (result != small) small.recycle()
            return result
        }

        private fun ensureCurrentBitmap(files: List<File>) {
            if (files.isEmpty()) return
            if (currentBitmap == null) {
                photoIndex = photoIndex.coerceIn(0, files.lastIndex)
                val file = files[photoIndex]
                currentBitmap = decodePhoto(file)
                currentPhotoKey = "${file.length()}_${file.lastModified()}"
                lastDepthAttemptMs = 0L
            }
        }

        private fun schedule3dBuild() {
            if (!settings.threeDPanorama || depthBuildPending) return
            val hasLayers = foregroundBitmap != null && backgroundPlate != null
            if (hasLayers && builtWithSegmentation) return
            val bitmap = currentBitmap ?: return
            val now = System.currentTimeMillis()
            if (now - lastDepthAttemptMs < 5000L) return
            lastDepthAttemptMs = now
            if (hasLayers && !builtWithSegmentation) {
                val model = FeatureModel.file(
                    this@LiveWallpaperService,
                    "birefnet_lite_512_fp16.onnx"
                )
                if (!model.isFile || model.length() != 100426205L) return
            }
            depthBuildPending = true
            handler?.post {
                depthBuildPending = false
                if (destroyed || currentBitmap !== bitmap || bitmap.isRecycled) return@post
                build3dLayers(bitmap)
                if (active() && settings.mode == "photo") {
                    drawPhotoFrame()
                    scheduleFrames()
                }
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

        private fun sampleDepth(u: Float, v: Float): Float {
            val depth = depthMap ?: return 0.38f
            val x = (u * (depthWidth - 1)).coerceIn(0f, (depthWidth - 1).toFloat())
            val y = (v * (depthHeight - 1)).coerceIn(0f, (depthHeight - 1).toFloat())
            val x0 = x.toInt()
            val y0 = y.toInt()
            val x1 = minOf(x0 + 1, depthWidth - 1)
            val y1 = minOf(y0 + 1, depthHeight - 1)
            val fx = x - x0
            val fy = y - y0
            val top = depth[y0 * depthWidth + x0] * (1f - fx) +
                depth[y0 * depthWidth + x1] * fx
            val bottom = depth[y1 * depthWidth + x0] * (1f - fx) +
                depth[y1 * depthWidth + x1] * fx
            return top * (1f - fy) + bottom * fy
        }

        private fun draw3dPanorama(canvas: Canvas, bitmap: Bitmap) {
            val foreground = foregroundBitmap
            val plate = backgroundPlate
            if (foreground == null || plate == null) {
                drawWarped(canvas, bitmap)
                return
            }
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            val strength = 0.35f + settings.intensity
            val panoramaFactor = if (settings.panorama) 1.35f else 1f
            val scale = maxOf(width / bitmap.width, height / bitmap.height) * settings.zoom
            val drawnWidth = bitmap.width * scale
            val drawnHeight = bitmap.height * scale
            val left = (width - drawnWidth) / 2f
            val top = (height - drawnHeight) / 2f
            val foregroundDepthFactor = 0.75f + depthSeparation * 0.45f
            val backgroundDepthFactor = 1.15f - depthSeparation * 0.35f
            val foregroundRawX = -cameraX * width * 0.042f * strength *
                foregroundDepthFactor * panoramaFactor
            val foregroundRawY = -cameraY * height * 0.036f * strength *
                foregroundDepthFactor * panoramaFactor
            val backgroundRawX = -cameraX * width * 0.011f * strength *
                backgroundDepthFactor * panoramaFactor
            val backgroundRawY = -cameraY * height * 0.009f * strength *
                backgroundDepthFactor * panoramaFactor
            val foregroundShiftX = foregroundRawX * distanceX(foregroundRawX)
            val foregroundShiftY = foregroundRawY * distanceY(foregroundRawY)
            val backgroundShiftX = backgroundRawX * distanceX(backgroundRawX)
            val backgroundShiftY = backgroundRawY * distanceY(backgroundRawY)
            paint.alpha = 255
            if (drawnWidth < width || drawnHeight < height) {
                val backdropScale = maxOf(width / plate.width, height / plate.height)
                val backdropWidth = plate.width * backdropScale
                val backdropHeight = plate.height * backdropScale
                canvas.drawBitmap(
                    plate,
                    null,
                    RectF(
                        (width - backdropWidth) / 2f + backgroundShiftX,
                        (height - backdropHeight) / 2f + backgroundShiftY,
                        (width + backdropWidth) / 2f + backgroundShiftX,
                        (height + backdropHeight) / 2f + backgroundShiftY
                    ),
                    paint
                )
            }
            val plateWidth = drawnWidth * (1f + plateMarginX * 2f)
            val plateHeight = drawnHeight * (1f + plateMarginY * 2f)
            val plateLeft = left - drawnWidth * plateMarginX + backgroundShiftX
            val plateTop = top - drawnHeight * plateMarginY + backgroundShiftY
            canvas.drawBitmap(
                plate,
                null,
                RectF(plateLeft, plateTop, plateLeft + plateWidth, plateTop + plateHeight),
                paint
            )
            val meshWidth = 64
            val meshHeight = 96
            val verts = FloatArray((meshWidth + 1) * (meshHeight + 1) * 2)
            var index = 0
            for (row in 0..meshHeight) {
                val v = row.toFloat() / meshHeight
                for (column in 0..meshWidth) {
                    val u = column.toFloat() / meshWidth
                    val inner = (sampleDepth(u, v) - 0.62f) * 0.45f
                    verts[index++] = left + u * drawnWidth + foregroundShiftX -
                        cameraX * inner * width * 0.006f * strength * panoramaFactor
                    verts[index++] = top + v * drawnHeight + foregroundShiftY -
                        cameraY * inner * height * 0.005f * strength * panoramaFactor
                }
            }
            canvas.drawBitmapMesh(foreground, meshWidth, meshHeight, verts, 0, null, 0, paint)
        }

        private fun drawWarped(canvas: Canvas, bitmap: Bitmap) {
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            val strength = 0.35f + settings.intensity
            val maxShiftX = width * (if (settings.panorama) 0.09f else 0.07f) * strength
            val maxShiftY = height * (if (settings.panorama) 0.075f else 0.064f) * strength
            val coverScale = maxOf(width / bitmap.width, height / bitmap.height)
            val coverWidth = bitmap.width * coverScale
            val coverHeight = bitmap.height * coverScale
            val marginX = 1.0f * maxShiftX *
                maxOf(settings.leftDistance, settings.rightDistance)
            val marginY = 1.0f * maxShiftY *
                maxOf(settings.upDistance, settings.downDistance)
            val zoomX = (width + marginX * 2f) / coverWidth
            val zoomY = (height + marginY * 2f) / coverHeight
            val zoom = (maxOf(zoomX, zoomY, 1f) + 0.005f) * settings.zoom
            val scale = coverScale * zoom
            val drawnWidth = bitmap.width * scale
            val drawnHeight = bitmap.height * scale
            val left = (width - drawnWidth) / 2f
            val top = (height - drawnHeight) / 2f
            val meshWidth = 96
            val meshHeight = 144
            val verts = FloatArray((meshWidth + 1) * (meshHeight + 1) * 2)
            var index = 0
            for (row in 0..meshHeight) {
                val v = row.toFloat() / meshHeight
                for (column in 0..meshWidth) {
                    val u = column.toFloat() / meshWidth
                    val depth = (sampleDepth(u, v) - 0.42f) * 0.9f
                    val shiftX = -cameraX * depth * maxShiftX
                    val shiftY = -cameraY * depth * maxShiftY
                    verts[index++] = left + u * drawnWidth + shiftX * distanceX(shiftX)
                    verts[index++] = top + v * drawnHeight + shiftY * distanceY(shiftY)
                }
            }
            paint.alpha = 255
            canvas.drawBitmapMesh(bitmap, meshWidth, meshHeight, verts, 0, null, 0, paint)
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
                    if (settings.threeDPanorama && foregroundBitmap != null &&
                        backgroundPlate != null
                    ) draw3dPanorama(canvas, current)
                    else if (settings.panorama) drawPanorama(canvas, current)
                    else drawCover(canvas, current)
                    drawn = true
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
            if (drawn) {
                appliedGeneration = settings.generation
                schedule3dBuild()
            }
        }

        private fun recyclePhotoBitmaps() {
            currentBitmap?.recycle()
            currentBitmap = null
            recycleSpatialLayers()
            depthMap = null
            depthWidth = 0
            depthHeight = 0
            segmentationMask = null
            maskWidth = 0
            maskHeight = 0
            currentPhotoKey = ""
            depthSeparation = 0.55f
        }
    }
}
