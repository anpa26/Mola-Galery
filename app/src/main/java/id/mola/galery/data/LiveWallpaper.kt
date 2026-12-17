package id.mola.galery.data

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.media3.common.C
import androidx.media3.common.MediaItem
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
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.sin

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
            } else {
                @Suppress("DEPRECATION")
                manager.setBitmap(cropped)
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
                .putLong("wallpaper_generation", System.currentTimeMillis()).commit()
            true
        }.getOrDefault(false)
    }

    fun preparePhoto(context: Context, uris: List<Uri>): Boolean {
        return runCatching {
            val selected = uris.distinct().take(20)
            check(selected.isNotEmpty())
            val dir = File(context.filesDir, "wallpaper")
            dir.mkdirs()
            val temps = mutableListOf<File>()
            for ((index, uri) in selected.withIndex()) {
                val temp = File(dir, "photo_new_$index.tmp")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: error("empty")
                temps += temp
            }
            dir.listFiles()?.filter { it.name.startsWith("photo_") && it.name.endsWith(".bin") }
                ?.forEach { it.delete() }
            for ((index, temp) in temps.withIndex()) {
                check(temp.renameTo(File(dir, "photo_$index.bin")))
            }
            context.getSharedPreferences("mola", Context.MODE_PRIVATE)
                .edit().putString("wallpaper_mode", "photo")
                .putInt("wallpaper_photo_count", temps.size)
                .putLong("wallpaper_generation", System.currentTimeMillis()).commit()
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
    val slideshow: Boolean,
    val intervalSeconds: Int,
    val fps: Int,
    val blur: Boolean,
    val particles: Boolean,
    val gyro: Boolean,
    val generation: Long
)

class LiveWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = WallpaperEngine()

    inner class WallpaperEngine : Engine(), SensorEventListener {
        private var player: ExoPlayer? = null
        private var visible = false
        private var surfaceWidth = 0
        private var surfaceHeight = 0
        private var settings = readSettings()
        private var handlerThread: HandlerThread? = null
        private var handler: Handler? = null
        private var sensorManager: SensorManager? = null
        private var gyroSensor: Sensor? = null
        private var rotationSensor: Sensor? = null
        private var appliedGeneration = -1L
        private var touchX = 0f
        private var touchY = 0f
        private var basePitch: Float? = null
        private var baseRoll: Float? = null
        private var sensorRegistered = false
        private var swipeX = 0f
        private var swipeY = 0f
        private var gyroX = 0f
        private var gyroY = 0f
        private var lastGyroTime = 0L
        private var photoIndex = 0
        private var currentBitmap: Bitmap? = null
        private var nextBitmap: Bitmap? = null
        private var currentBlur: Bitmap? = null
        private var nextBlur: Bitmap? = null
        private var fadeStart = 0L
        private var lastSwitch = 0L
        private val particles = List(64) { index ->
            floatArrayOf(
                ((index * 37) % 100) / 100f,
                ((index * 53) % 100) / 100f,
                2.5f + (index % 5) * 1.2f,
                0.03f + (index % 7) * 0.008f,
                0.35f + (index % 6) * 0.09f
            )
        }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val frameRunnable = object : Runnable {
            override fun run() {
                if (!active() || settings.mode != "photo") return
                drawPhotoFrame()
                if (needsFrames()) {
                    handler?.postDelayed(this, (1000 / settings.fps.coerceIn(10, 60)).toLong())
                }
            }
        }
        private val prefsListener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key != null && key.startsWith("wallpaper_")) {
                    handler?.post { applySettings() } ?: applySettings()
                }
            }

        private fun readSettings(): WallpaperSettings {
            val prefs = getSharedPreferences("mola", Context.MODE_PRIVATE)
            return WallpaperSettings(
                mode = prefs.getString("wallpaper_mode", "video") ?: "video",
                intensity = prefs.getInt("wallpaper_intensity", 70).coerceIn(0, 100) / 100f,
                slideshow = prefs.getBoolean("wallpaper_slideshow", true),
                intervalSeconds = prefs.getInt("wallpaper_interval", 10).coerceIn(5, 120),
                fps = prefs.getInt("wallpaper_fps", 30).coerceIn(10, 60),
                blur = prefs.getBoolean("wallpaper_blur", true),
                particles = prefs.getBoolean("wallpaper_particles", true),
                gyro = prefs.getBoolean("wallpaper_gyro", true),
                generation = prefs.getLong("wallpaper_generation", 0L)
            )
        }

        private fun active(): Boolean = visible || isPreview

        private fun needsFrames(): Boolean =
            settings.particles || settings.gyro && settings.intensity > 0f ||
                settings.slideshow && LiveWallpaper.photoFiles(this@LiveWallpaperService).size > 1 ||
                fadeStart > 0L

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(prefsListener)
            sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        }

        private fun currentLoop(): Boolean =
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .getBoolean("wallpaper_loop", true)

        private fun applyLoopMode() {
            val loop = currentLoop()
            player?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }

        private fun applySettings() {
            val previousMode = settings.mode
            settings = readSettings()
            val mediaChanged = settings.generation != appliedGeneration
            if (settings.mode != previousMode || mediaChanged) {
                photoIndex = 0
                recyclePhotoBitmaps()
                lastSwitch = System.currentTimeMillis()
                basePitch = null
                baseRoll = null
                gyroX = 0f
                gyroY = 0f
            }
            if (!active()) return
            if (settings.mode == "photo") {
                stopPlayer()
                startPhoto()
            } else {
                stopPhoto()
                if (player == null || mediaChanged) startPlayer(surfaceHolder) else applyLoopMode()
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            settings = readSettings()
            if (settings.generation != appliedGeneration) {
                photoIndex = 0
                recyclePhotoBitmaps()
            }
            if (settings.mode == "photo") startPhoto() else startPlayer(holder)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            if (settings.mode == "photo") {
                ensureHandler()
                handler?.post {
                    recyclePhotoBitmaps()
                    drawPhotoFrame()
                    scheduleFrames()
                }
            } else {
                player?.setVideoSurface(holder.surface)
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
            swipeX = ((xOffset - 0.5f) * 2f).coerceIn(-1f, 1f)
            swipeY = ((yOffset - 0.5f) * 2f).coerceIn(-1f, 1f)
            if (active() && settings.mode == "photo" && !needsFrames()) {
                ensureHandler()
                handler?.post { drawPhotoFrame() }
            }
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (settings.mode != "photo" || surfaceWidth <= 0 || surfaceHeight <= 0) return
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    touchX = ((event.x / surfaceWidth) * 2f - 1f).coerceIn(-1f, 1f)
                    touchY = ((event.y / surfaceHeight) * 2f - 1f).coerceIn(-1f, 1f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchX = 0f
                    touchY = 0f
                }
            }
            if (active() && !needsFrames()) {
                ensureHandler()
                handler?.post { drawPhotoFrame() }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            settings = readSettings()
            if (visible && settings.generation != appliedGeneration) {
                photoIndex = 0
                recyclePhotoBitmaps()
                lastSwitch = System.currentTimeMillis()
                if (settings.mode != "photo") stopPlayer()
            }
            if (visible) {
                if (settings.mode == "photo") {
                    startPhoto()
                } else if (player == null) {
                    startPlayer(surfaceHolder)
                } else {
                    applyLoopMode()
                    if (!currentLoop() && player?.playbackState == Player.STATE_ENDED) {
                        player?.seekTo(0)
                    }
                    player?.play()
                }
            } else {
                player?.pause()
                stopPhotoRendering()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            player?.setVideoSurface(null)
            stopPhotoRendering()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(prefsListener)
            stopPhoto()
            stopPlayer()
            handlerThread?.quitSafely()
            handlerThread = null
            handler = null
            super.onDestroy()
        }

        private fun startPlayer(holder: SurfaceHolder) {
            val videoFile = LiveWallpaper.file(this@LiveWallpaperService)
            if (!videoFile.isFile) return
            appliedGeneration = settings.generation
            stopPlayer()
            player = ExoPlayer.Builder(this@LiveWallpaperService).build().apply {
                volume = 0f
                repeatMode = if (currentLoop()) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                setVideoSurface(holder.surface)
                setMediaItem(MediaItem.fromUri(Uri.fromFile(videoFile)))
                prepare()
                if (active()) play()
            }
        }

        private fun stopPlayer() {
            player?.release()
            player = null
        }

        private fun ensureHandler() {
            if (handlerThread == null) {
                handlerThread = HandlerThread("mola-wallpaper").apply { start() }
                handler = Handler(handlerThread!!.looper)
            }
        }

        private fun startPhoto() {
            ensureHandler()
            registerSensor()
            handler?.post {
                if (lastSwitch == 0L) lastSwitch = System.currentTimeMillis()
                drawPhotoFrame()
                scheduleFrames()
            }
        }

        private fun scheduleFrames() {
            handler?.removeCallbacks(frameRunnable)
            if (active() && settings.mode == "photo" && needsFrames()) {
                handler?.postDelayed(frameRunnable, (1000 / settings.fps.coerceIn(10, 60)).toLong())
            }
        }

        private fun stopPhotoRendering() {
            handler?.removeCallbacks(frameRunnable)
            unregisterSensor()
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
            val sensor = rotationSensor ?: gyroSensor ?: return
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
            sensorRegistered = true
            lastGyroTime = 0L
            basePitch = null
            baseRoll = null
        }

        private fun unregisterSensor() {
            if (!sensorRegistered) return
            sensorManager?.unregisterListener(this)
            sensorRegistered = false
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (!active() || settings.mode != "photo" || !settings.gyro) return
            if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR ||
                event.sensor.type == Sensor.TYPE_ROTATION_VECTOR
            ) {
                val matrix = FloatArray(9)
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                val orientation = FloatArray(3)
                SensorManager.getOrientation(matrix, orientation)
                val pitch = orientation[1]
                val roll = orientation[2]
                if (basePitch == null || baseRoll == null) {
                    basePitch = pitch
                    baseRoll = roll
                    return
                }
                var deltaRoll = roll - (baseRoll ?: roll)
                var deltaPitch = pitch - (basePitch ?: pitch)
                if (deltaRoll > Math.PI) deltaRoll -= (2 * Math.PI).toFloat()
                if (deltaRoll < -Math.PI) deltaRoll += (2 * Math.PI).toFloat()
                if (deltaPitch > Math.PI) deltaPitch -= (2 * Math.PI).toFloat()
                if (deltaPitch < -Math.PI) deltaPitch += (2 * Math.PI).toFloat()
                val targetX = (deltaRoll * 2.4f).coerceIn(-1f, 1f)
                val targetY = (deltaPitch * 2.4f).coerceIn(-1f, 1f)
                gyroX += (targetX - gyroX) * 0.18f
                gyroY += (targetY - gyroY) * 0.18f
                baseRoll = (baseRoll ?: roll) + deltaRoll * 0.002f
                basePitch = (basePitch ?: pitch) + deltaPitch * 0.002f
                return
            }
            if (lastGyroTime == 0L) {
                lastGyroTime = event.timestamp
                return
            }
            val dt = ((event.timestamp - lastGyroTime) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastGyroTime = event.timestamp
            gyroX = (gyroX * 0.98f - event.values[1] * dt * 1.6f).coerceIn(-1f, 1f)
            gyroY = (gyroY * 0.98f + event.values[0] * dt * 1.6f).coerceIn(-1f, 1f)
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

        private fun blurredCopy(bitmap: Bitmap): Bitmap {
            val width = 48
            val height = (48f * bitmap.height / bitmap.width).toInt().coerceIn(24, 96)
            return Bitmap.createScaledBitmap(bitmap, width, height, true)
        }

        private fun ensureCurrentBitmap(files: List<File>) {
            if (currentBitmap != null || files.isEmpty()) return
            photoIndex = photoIndex.coerceIn(0, files.lastIndex)
            currentBitmap = decodePhoto(files[photoIndex])
            currentBlur = currentBitmap?.let { blurredCopy(it) }
        }

        private fun maybeAdvanceSlideshow(files: List<File>, now: Long) {
            if (!settings.slideshow || files.size < 2 || fadeStart > 0L) return
            if (now - lastSwitch < settings.intervalSeconds * 1000L) return
            val nextIndex = (photoIndex + 1) % files.size
            nextBitmap = decodePhoto(files[nextIndex])
            nextBlur = nextBitmap?.let { blurredCopy(it) }
            if (nextBitmap != null) {
                fadeStart = now
                photoIndex = nextIndex
            } else {
                lastSwitch = now
            }
        }

        private fun drawCover(canvas: Canvas, bitmap: Bitmap, alpha: Int, parallax: Float) {
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            val zoom = 1.10f + settings.intensity * 0.24f
            val scale = maxOf(width / bitmap.width, height / bitmap.height) * zoom
            val drawnWidth = bitmap.width * scale
            val drawnHeight = bitmap.height * scale
            val maxOffsetX = maxOf(0f, (drawnWidth - width) / 2f)
            val maxOffsetY = maxOf(0f, (drawnHeight - height) / 2f)
            val offsetX = ((swipeX + gyroX * 0.9f + touchX * 0.7f) * settings.intensity * parallax)
                .coerceIn(-1f, 1f) * maxOffsetX
            val offsetY = ((swipeY * 0.7f + gyroY * 0.9f + touchY * 0.7f) * settings.intensity * parallax)
                .coerceIn(-1f, 1f) * maxOffsetY
            val left = (width - drawnWidth) / 2f - offsetX
            val top = (height - drawnHeight) / 2f - offsetY
            paint.alpha = alpha
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(left, top, left + drawnWidth, top + drawnHeight),
                paint
            )
            paint.alpha = 255
        }

        private fun drawPhotoFrame() {
            if (settings.mode != "photo") return
            val files = LiveWallpaper.photoFiles(this@LiveWallpaperService)
            if (files.isEmpty()) return
            ensureCurrentBitmap(files)
            if (currentBitmap != null) appliedGeneration = settings.generation
            val now = System.currentTimeMillis()
            maybeAdvanceSlideshow(files, now)
            var fade = 0f
            if (fadeStart > 0L) {
                fade = ((now - fadeStart) / 800f).coerceIn(0f, 1f)
                if (fade >= 1f) {
                    currentBitmap?.recycle()
                    currentBlur?.recycle()
                    currentBitmap = nextBitmap
                    currentBlur = nextBlur
                    nextBitmap = null
                    nextBlur = null
                    fadeStart = 0L
                    fade = 0f
                    lastSwitch = now
                }
            }
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            try {
                canvas.drawColor(Color.BLACK)
                val current = currentBitmap
                if (current != null) {
                    if (settings.blur) {
                        currentBlur?.let { drawCover(canvas, it, 255, 0.35f) }
                        paint.color = Color.BLACK
                        paint.alpha = 70
                        canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), paint)
                        paint.alpha = 255
                    }
                    drawCover(canvas, current, if (settings.blur) 238 else 255, 1f)
                }
                val next = nextBitmap
                if (next != null && fade > 0f) {
                    if (settings.blur) {
                        nextBlur?.let { drawCover(canvas, it, (fade * 255).toInt(), 0.35f) }
                    }
                    drawCover(canvas, next, (fade * 255).toInt(), 1f)
                }
                if (settings.particles) {
                    paint.color = Color.WHITE
                    for (particle in particles) {
                        particle[1] -= particle[3] / settings.fps.coerceIn(10, 60)
                        particle[0] += sin((now / 2400f) + particle[2]) * 0.00012f
                        if (particle[1] < -0.02f) particle[1] = 1.02f
                        if (particle[0] < -0.02f) particle[0] = 1.02f
                        if (particle[0] > 1.02f) particle[0] = -0.02f
                        paint.alpha = (particle[4] * 255).toInt()
                        canvas.drawCircle(
                            particle[0] * canvas.width,
                            particle[1] * canvas.height,
                            particle[2] * canvas.width / 360f,
                            paint
                        )
                    }
                    paint.alpha = 255
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        private fun recyclePhotoBitmaps() {
            currentBitmap?.recycle()
            nextBitmap?.recycle()
            currentBlur?.recycle()
            nextBlur?.recycle()
            currentBitmap = null
            nextBitmap = null
            currentBlur = null
            nextBlur = null
            fadeStart = 0L
        }
    }
}
