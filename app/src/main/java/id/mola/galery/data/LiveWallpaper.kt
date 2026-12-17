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
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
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
    val fps: Int,
    val gyro: Boolean,
    val spatial: Boolean,
    val generation: Long
)

class LiveWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = WallpaperEngine()

    inner class WallpaperEngine : Engine(), SensorEventListener {
        private var player: ExoPlayer? = null
        private var visible = true
        private var surfaceValid = false
        private var lastDiagWrite = 0L
        private var lastSensorEvent = 0L
        private var lastFrame = 0L
        private var sensorName = "none"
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
        private var baseGravityX: Float? = null
        private var baseGravityY: Float? = null
        private var sensorRegistered = false
        private var swipeX = 0f
        private var swipeY = 0f
        private var gyroX = 0f
        private var gyroY = 0f
        private var lastGyroTime = 0L
        private var photoIndex = 0
        private var currentBitmap: Bitmap? = null
        private var backgroundBitmap: Bitmap? = null
        private var subjectBitmap: Bitmap? = null
        private var spatialReady = false
        private var ortSession: OrtSession? = null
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
                fps = prefs.getInt("wallpaper_fps", 30).coerceIn(10, 60),
                gyro = prefs.getBoolean("wallpaper_gyro", true),
                spatial = prefs.getBoolean("wallpaper_spatial", true),
                generation = prefs.getLong("wallpaper_generation", 0L)
            )
        }

        private fun active(): Boolean = surfaceValid && (visible || isPreview)

        private fun needsFrames(): Boolean =
            settings.gyro && settings.intensity > 0f

        private fun writeDiagnostics(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastDiagWrite < 2000L) return
            lastDiagWrite = now
            getSharedPreferences("mola", Context.MODE_PRIVATE).edit()
                .putString("diag_wallpaper_mode", settings.mode)
                .putBoolean("diag_wallpaper_visible", visible)
                .putBoolean("diag_wallpaper_preview", isPreview)
                .putBoolean("diag_wallpaper_surface", surfaceValid)
                .putString("diag_wallpaper_sensor", sensorName)
                .putBoolean("diag_wallpaper_sensor_registered", sensorRegistered)
                .putLong("diag_wallpaper_last_sensor", lastSensorEvent)
                .putLong("diag_wallpaper_last_frame", lastFrame)
                .putInt("diag_wallpaper_photos", LiveWallpaper.photoFiles(this@LiveWallpaperService).size)
                .putBoolean("diag_wallpaper_bitmap", currentBitmap != null)
                .putBoolean("diag_wallpaper_spatial", spatialReady)
                .apply()
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(prefsListener)
            sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            sensorName = (rotationSensor ?: gyroSensor)?.name ?: "none"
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
                baseGravityX = null
                baseGravityY = null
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
            surfaceValid = true
            writeDiagnostics(true)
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
            swipeX = if (xOffsetStep > 0f) ((xOffset - 0.5f) * 2f).coerceIn(-1f, 1f) else 0f
            swipeY = if (yOffsetStep > 0f) ((yOffset - 0.5f) * 2f).coerceIn(-1f, 1f) else 0f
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
            writeDiagnostics(true)
            settings = readSettings()
            if (visible && settings.generation != appliedGeneration) {
                photoIndex = 0
                recyclePhotoBitmaps()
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
            surfaceValid = false
            writeDiagnostics(true)
            player?.setVideoSurface(null)
            stopPhotoRendering()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            getSharedPreferences("mola", Context.MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(prefsListener)
            stopPhoto()
            stopPlayer()
            runCatching { ortSession?.close() }
            ortSession = null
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
            val candidates = listOfNotNull(
                sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY),
                sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR),
                sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR),
                sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
                gyroSensor
            ).distinctBy { it.type }
            for (sensor in candidates) {
                if (sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME) == true) {
                    sensorRegistered = true
                    sensorName = sensor.name
                    break
                }
            }
            lastGyroTime = 0L
            baseGravityX = null
            baseGravityY = null
            writeDiagnostics(true)
        }

        private fun unregisterSensor() {
            if (!sensorRegistered) return
            sensorManager?.unregisterListener(this)
            sensorRegistered = false
            writeDiagnostics(true)
        }

        override fun onSensorChanged(event: SensorEvent) {
            lastSensorEvent = System.currentTimeMillis()
            if (!active() || settings.mode != "photo" || !settings.gyro) return
            val gravity = when (event.sensor.type) {
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER ->
                    floatArrayOf(event.values[0], event.values[1])
                Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                    val matrix = FloatArray(9)
                    SensorManager.getRotationMatrixFromVector(matrix, event.values)
                    floatArrayOf(matrix[6] * 9.81f, matrix[7] * 9.81f)
                }
                else -> null
            }
            if (gravity != null) {
                if (baseGravityX == null || baseGravityY == null) {
                    baseGravityX = gravity[0]
                    baseGravityY = gravity[1]
                    return
                }
                val deltaX = gravity[0] - (baseGravityX ?: gravity[0])
                val deltaY = gravity[1] - (baseGravityY ?: gravity[1])
                val targetX = (-deltaX / 4.5f).coerceIn(-1f, 1f)
                val targetY = (deltaY / 4.5f).coerceIn(-1f, 1f)
                gyroX += (targetX - gyroX) * 0.22f
                gyroY += (targetY - gyroY) * 0.22f
                baseGravityX = (baseGravityX ?: gravity[0]) + deltaX * 0.002f
                baseGravityY = (baseGravityY ?: gravity[1]) + deltaY * 0.002f
                writeDiagnostics()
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
            writeDiagnostics()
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

        private fun subjectMask(bitmap: Bitmap): Bitmap? {
            if (!settings.spatial) return null
            val model = FeatureModel.file(this@LiveWallpaperService, "u2netp.onnx")
            if (!model.isFile || model.length() != 4574861L) return null
            return runCatching {
                val size = 320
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
                var min = Float.MAX_VALUE
                var max = -Float.MAX_VALUE
                for (value in output) {
                    if (value < min) min = value
                    if (value > max) max = value
                }
                val range = (max - min).coerceAtLeast(0.0001f)
                val maskPixels = IntArray(size * size)
                var subjectPixels = 0
                for (index in output.indices) {
                    val normalized = ((output[index] - min) / range).coerceIn(0f, 1f)
                    val alpha = ((normalized - 0.35f) / 0.3f).coerceIn(0f, 1f)
                    if (alpha > 0.5f) subjectPixels++
                    maskPixels[index] = (alpha * 255).toInt() shl 24 or 0x00FFFFFF
                }
                val fraction = subjectPixels.toFloat() / maskPixels.size
                if (fraction < 0.01f || fraction > 0.92f) return@runCatching null
                Bitmap.createBitmap(maskPixels, size, size, Bitmap.Config.ARGB_8888)
            }.getOrNull()
        }

        private fun buildSpatialLayers(bitmap: Bitmap) {
            backgroundBitmap = null
            subjectBitmap = null
            spatialReady = false
            val maskSmall = subjectMask(bitmap) ?: return
            val mask = Bitmap.createScaledBitmap(maskSmall, bitmap.width, bitmap.height, true)
            if (mask != maskSmall) maskSmall.recycle()
            val subject = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Canvas(subject).apply {
                drawBitmap(bitmap, 0f, 0f, null)
                drawBitmap(mask, 0f, 0f, Paint().apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                })
            }
            val softWidth = 64
            val softHeight = (64f * bitmap.height / bitmap.width).toInt().coerceIn(32, 128)
            val soft = Bitmap.createScaledBitmap(bitmap, softWidth, softHeight, true)
            val softFull = Bitmap.createScaledBitmap(soft, bitmap.width, bitmap.height, true)
            if (softFull != soft) soft.recycle()
            val background = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Canvas(background).apply {
                drawBitmap(bitmap, 0f, 0f, null)
                val layer = saveLayer(null, null)
                drawBitmap(softFull, 0f, 0f, null)
                drawBitmap(mask, 0f, 0f, Paint().apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                })
                restoreToCount(layer)
            }
            if (softFull != bitmap) softFull.recycle()
            mask.recycle()
            backgroundBitmap = background
            subjectBitmap = subject
            spatialReady = true
        }

        private fun ensureCurrentBitmap(files: List<File>) {
            if (currentBitmap != null || files.isEmpty()) return
            photoIndex = photoIndex.coerceIn(0, files.lastIndex)
            currentBitmap = decodePhoto(files[photoIndex])
            currentBitmap?.let { buildSpatialLayers(it) }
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
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            try {
                canvas.drawColor(Color.BLACK)
                val background = backgroundBitmap
                val subject = subjectBitmap
                val current = currentBitmap
                if (background != null && subject != null) {
                    drawCover(canvas, background, 255, 0.35f)
                    drawCover(canvas, subject, 255, 1.35f)
                } else if (current != null) {
                    drawCover(canvas, current, 255, 1f)
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
                lastFrame = System.currentTimeMillis()
                writeDiagnostics()
            }
        }

        private fun recyclePhotoBitmaps() {
            currentBitmap?.recycle()
            backgroundBitmap?.recycle()
            subjectBitmap?.recycle()
            currentBitmap = null
            backgroundBitmap = null
            subjectBitmap = null
            spatialReady = false
        }
    }
}
