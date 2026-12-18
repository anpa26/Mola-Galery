package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object CutOut {
    private const val MAX_SIDE = 4096
    private const val MODEL_SIDE = 1024

    @Volatile
    private var cachedTier: ModelTier? = null

    @Volatile
    private var cachedSessions: List<OrtRunner> = emptyList()

    private fun sessionsFor(context: Context, tier: ModelTier): List<OrtRunner> {
        synchronized(this) {
            if (cachedTier == tier && cachedSessions.isNotEmpty()) return cachedSessions
            cachedSessions.forEach { it.close() }
            val files = CutOutModel.filesFor(tier)
            val created = files.map { OrtRunner(context, it.path) }
            cachedTier = tier
            cachedSessions = created
            return created
        }
    }

    private fun evictSessions() {
        synchronized(this) {
            cachedSessions.forEach { it.close() }
            cachedSessions = emptyList()
            cachedTier = null
        }
    }

    suspend fun cutout(
        context: Context,
        uri: Uri,
        baseBitmap: Bitmap?,
        pointX: Float,
        pointY: Float,
        frameAspect: Float,
        flip: Boolean,
        rotation: Float,
        onProgress: (Float) -> Unit
    ): Bitmap {
        if (!CutOutModel.isDownloaded(context)) {
            throw IllegalStateException("Mola CutOut Feature model not downloaded yet.")
        }
        onProgress(0.02f)
        val decoded = if (baseBitmap == null) decodeCapped(context, uri) else null
        val base = baseBitmap ?: decoded ?: throw IllegalStateException("Could not read this photo")
        try {
            currentCoroutineContext().ensureActive()
            val point = mapPoint(pointX, pointY, base.width, base.height, frameAspect, flip, rotation)
            val tier = CutOutModel.effectiveTier(context) ?: ModelTier.LIGHT
            val sessions = sessionsFor(context, tier)
            onProgress(0.15f)
            val mask = try {
                when (tier) {
                    ModelTier.LIGHT -> fastSamMask(sessions[0], base, point, onProgress)
                    ModelTier.BALANCED -> efficientSamMask(sessions, base, point, onProgress)
                    ModelTier.SMART -> edgeSamMask(sessions, base, point, onProgress)
                    ModelTier.ULTRA -> mobileSamMask(sessions, base, point, onProgress)
                }
            } catch (error: Throwable) {
                if (error !is CancellationException) evictSessions()
                throw error
            }
            currentCoroutineContext().ensureActive()
            onProgress(0.92f)
            val result = applyMask(base, mask)
            if (mask != result && !mask.isRecycled) mask.recycle()
            onProgress(1f)
            return result
        } finally {
            if (decoded != null && !decoded.isRecycled) decoded.recycle()
        }
    }

    private fun mapPoint(
        dx: Float,
        dy: Float,
        baseWidth: Int,
        baseHeight: Int,
        frameAspect: Float,
        flip: Boolean,
        rotation: Float
    ): Pair<Float, Float> {
        val rotated = ((rotation % 360f) + 360f) % 360f
        val quarterTurn = rotated == 90f || rotated == 270f
        val displayWidth = if (quarterTurn) baseHeight else baseWidth
        val displayHeight = if (quarterTurn) baseWidth else baseHeight
        val displayAspect = displayWidth.toFloat() / displayHeight.toFloat()
        val visibleWidthFraction: Float
        val visibleHeightFraction: Float
        if (displayAspect > frameAspect) {
            visibleWidthFraction = frameAspect / displayAspect
            visibleHeightFraction = 1f
        } else {
            visibleWidthFraction = 1f
            visibleHeightFraction = displayAspect / frameAspect
        }
        var ux = (1f - visibleWidthFraction) / 2f + dx.coerceIn(0f, 1f) * visibleWidthFraction
        val uy = (1f - visibleHeightFraction) / 2f + dy.coerceIn(0f, 1f) * visibleHeightFraction
        if (flip) ux = 1f - ux
        val imageX: Float
        val imageY: Float
        when (rotated) {
            90f -> {
                imageX = uy
                imageY = 1f - ux
            }
            180f -> {
                imageX = 1f - ux
                imageY = 1f - uy
            }
            270f -> {
                imageX = 1f - uy
                imageY = ux
            }
            else -> {
                imageX = ux
                imageY = uy
            }
        }
        return Pair(imageX * baseWidth, imageY * baseHeight)
    }

    private fun scaledSize(width: Int, height: Int): Pair<Int, Int> {
        val scale = MODEL_SIDE.toFloat() / max(width, height)
        return Pair(
            max(1, (width * scale).roundToInt()),
            max(1, (height * scale).roundToInt())
        )
    }

    private fun resized(base: Bitmap, width: Int, height: Int): Bitmap =
        if (base.width == width && base.height == height) base
        else Bitmap.createScaledBitmap(base, width, height, true)

    private fun pixels(bitmap: Bitmap): IntArray {
        val values = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(values, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return values
    }

    private fun nchw(bitmap: Bitmap, transform: (Int, Int) -> Float): FloatBuffer {
        val values = pixels(bitmap)
        val plane = bitmap.width * bitmap.height
        val buffer = FloatBuffer.allocate(plane * 3)
        for (channel in 0..2) {
            for (value in values) {
                val component = when (channel) {
                    0 -> (value shr 16) and 0xFF
                    1 -> (value shr 8) and 0xFF
                    else -> value and 0xFF
                }
                buffer.put(transform(component, channel))
            }
        }
        buffer.rewind()
        return buffer
    }

    private fun maskBitmap(
        values: FloatArray,
        width: Int,
        height: Int,
        sigmoid: Boolean
    ): Bitmap {
        val argb = IntArray(width * height)
        for (index in values.indices) {
            val raw = values[index]
            val alpha = if (sigmoid) {
                (1f / (1f + exp(-raw * 2f)) * 255f).roundToInt()
            } else {
                (raw.coerceIn(0f, 1f) * 255f).roundToInt()
            }.coerceIn(0, 255)
            argb[index] = (alpha shl 24) or 0x00FFFFFF
        }
        return Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun maskToBase(mask: Bitmap, base: Bitmap): Bitmap {
        if (mask.width == base.width && mask.height == base.height) return mask
        val scaled = Bitmap.createScaledBitmap(mask, base.width, base.height, true)
        if (scaled != mask) mask.recycle()
        return scaled
    }

    private fun applyMask(base: Bitmap, mask: Bitmap): Bitmap {
        val sized = maskToBase(mask, base)
        val result = base.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IllegalStateException("Could not read this photo")
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawBitmap(sized, 0f, 0f, paint)
        if (sized != mask && !sized.isRecycled) sized.recycle()
        return result
    }

    private fun fastSamMask(
        session: OrtRunner,
        base: Bitmap,
        point: Pair<Float, Float>,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val (nw, nh) = scaledSize(base.width, base.height)
        val small = resized(base, nw, nh)
        val canvas = Bitmap.createBitmap(MODEL_SIDE, MODEL_SIDE, Bitmap.Config.ARGB_8888)
        val draw = Canvas(canvas)
        draw.drawColor(0xFF727272.toInt())
        draw.drawBitmap(small, 0f, 0f, null)
        if (small != base) small.recycle()
        val input = nchw(canvas) { value, _ -> value / 255f }
        canvas.recycle()
        val outputs = session.run(
            mapOf("images" to TensorInput.Floats(input, longArrayOf(1, 3, 1024, 1024)))
        )
        onProgress(0.8f)
        val detections = outputs[0].values
        val prototypes = outputs[1].values
        val anchors = 21504
        val scaleX = nw.toFloat() / base.width
        val scaleY = nh.toFloat() / base.height
        val px = point.first * scaleX
        val py = point.second * scaleY
        var best = -1
        var bestArea = Float.MAX_VALUE
        var fallback = -1
        var fallbackScore = -1f
        for (index in 0 until anchors) {
            val score = detections[4 * anchors + index]
            if (score < 0.25f) continue
            val cx = detections[index]
            val cy = detections[anchors + index]
            val w = detections[2 * anchors + index]
            val h = detections[3 * anchors + index]
            if (kotlin.math.abs(px - cx) <= w / 2f && kotlin.math.abs(py - cy) <= h / 2f) {
                if (score > fallbackScore) {
                    fallbackScore = score
                    fallback = index
                }
                val area = w * h
                if (score >= 0.4f && area < bestArea) {
                    bestArea = area
                    best = index
                }
            }
        }
        val chosen = if (best >= 0) best else fallback
        if (chosen < 0) throw IllegalStateException("No object found there, try another spot")
        val cx = detections[chosen]
        val cy = detections[anchors + chosen]
        val w = detections[2 * anchors + chosen]
        val h = detections[3 * anchors + chosen]
        val maskValues = FloatArray(256 * 256)
        val left = (cx - w / 2f) / 4f
        val top = (cy - h / 2f) / 4f
        val right = (cx + w / 2f) / 4f
        val bottom = (cy + h / 2f) / 4f
        for (y in 0 until 256) {
            for (x in 0 until 256) {
                if (x < left || x > right || y < top || y > bottom) continue
                var sum = 0f
                for (channel in 0 until 32) {
                    val coefficient = detections[(5 + channel) * anchors + chosen]
                    sum += coefficient * prototypes[channel * 256 * 256 + y * 256 + x]
                }
                maskValues[y * 256 + x] = 1f / (1f + exp(-sum))
            }
        }
        val mask256 = maskBitmap(maskValues, 256, 256, sigmoid = false)
        val mask1024 = Bitmap.createScaledBitmap(mask256, MODEL_SIDE, MODEL_SIDE, true)
        mask256.recycle()
        val cropped = Bitmap.createBitmap(mask1024, 0, 0, nw, nh)
        if (cropped != mask1024) mask1024.recycle()
        return maskToBase(cropped, base)
    }

    private fun efficientSamMask(
        sessions: List<OrtRunner>,
        base: Bitmap,
        point: Pair<Float, Float>,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val (nw, nh) = scaledSize(base.width, base.height)
        val small = resized(base, nw, nh)
        val input = nchw(small) { value, _ -> value / 255f }
        if (small != base) small.recycle()
        val embedding = sessions[0].run(
            mapOf(
                "batched_images" to TensorInput.Floats(
                    input, longArrayOf(1, 3, nh.toLong(), nw.toLong())
                )
            )
        )[0]
        onProgress(0.65f)
        val px = point.first * nw / base.width
        val py = point.second * nh / base.height
        val outputs = sessions[1].run(
            mapOf(
                "image_embeddings" to TensorInput.Floats(
                    FloatBuffer.wrap(embedding.values), embedding.shape
                ),
                "batched_point_coords" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(px, py)), longArrayOf(1, 1, 1, 2)
                ),
                "batched_point_labels" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(1f)), longArrayOf(1, 1, 1)
                ),
                "orig_im_size" to TensorInput.Longs(
                    LongBuffer.wrap(longArrayOf(nh.toLong(), nw.toLong())), longArrayOf(2)
                )
            )
        )
        onProgress(0.85f)
        val masks = outputs[0].values
        val scores = outputs[1].values
        var best = 0
        for (index in scores.indices) {
            if (scores[index] > scores[best]) best = index
        }
        val plane = nw * nh
        val values = masks.copyOfRange(best * plane, min(masks.size, (best + 1) * plane))
        return maskToBase(maskBitmap(values, nw, nh, sigmoid = true), base)
    }

    private fun edgeSamMask(
        sessions: List<OrtRunner>,
        base: Bitmap,
        point: Pair<Float, Float>,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val (nw, nh) = scaledSize(base.width, base.height)
        val small = resized(base, nw, nh)
        val canvas = Bitmap.createBitmap(MODEL_SIDE, MODEL_SIDE, Bitmap.Config.ARGB_8888)
        Canvas(canvas).drawBitmap(small, 0f, 0f, null)
        if (small != base) small.recycle()
        val means = floatArrayOf(123.675f, 116.28f, 103.53f)
        val stds = floatArrayOf(58.395f, 57.12f, 57.375f)
        val values = pixels(canvas)
        canvas.recycle()
        val plane = MODEL_SIDE * MODEL_SIDE
        val input = FloatBuffer.allocate(plane * 3)
        for (channel in 0..2) {
            for (y in 0 until MODEL_SIDE) {
                for (x in 0 until MODEL_SIDE) {
                    if (x >= nw || y >= nh) {
                        input.put(0f)
                    } else {
                        val value = values[y * MODEL_SIDE + x]
                        val component = when (channel) {
                            0 -> (value shr 16) and 0xFF
                            1 -> (value shr 8) and 0xFF
                            else -> value and 0xFF
                        }
                        input.put((component - means[channel]) / stds[channel])
                    }
                }
            }
        }
        input.rewind()
        val embedding = sessions[0].run(
            mapOf("image" to TensorInput.Floats(input, longArrayOf(1, 3, 1024, 1024)))
        )[0]
        onProgress(0.65f)
        val px = point.first * nw / base.width
        val py = point.second * nh / base.height
        val outputs = sessions[1].run(
            mapOf(
                "image_embeddings" to TensorInput.Floats(
                    FloatBuffer.wrap(embedding.values), embedding.shape
                ),
                "point_coords" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(px, py)), longArrayOf(1, 1, 2)
                ),
                "point_labels" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(1f)), longArrayOf(1, 1)
                )
            )
        )
        onProgress(0.85f)
        val scores = outputs[0].values
        val masks = outputs[1].values
        var best = 0
        for (index in scores.indices) {
            if (scores[index] > scores[best]) best = index
        }
        val plane256 = 256 * 256
        val chosen = masks.copyOfRange(best * plane256, min(masks.size, (best + 1) * plane256))
        val mask256 = maskBitmap(chosen, 256, 256, sigmoid = true)
        val mask1024 = Bitmap.createScaledBitmap(mask256, MODEL_SIDE, MODEL_SIDE, true)
        mask256.recycle()
        val cropped = Bitmap.createBitmap(mask1024, 0, 0, nw, nh)
        if (cropped != mask1024) mask1024.recycle()
        return maskToBase(cropped, base)
    }

    private fun mobileSamMask(
        sessions: List<OrtRunner>,
        base: Bitmap,
        point: Pair<Float, Float>,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val (nw, nh) = scaledSize(base.width, base.height)
        val small = resized(base, nw, nh)
        val values = pixels(small)
        if (small != base) small.recycle()
        val input = FloatBuffer.allocate(values.size * 3)
        for (value in values) {
            input.put(((value shr 16) and 0xFF).toFloat())
            input.put(((value shr 8) and 0xFF).toFloat())
            input.put((value and 0xFF).toFloat())
        }
        input.rewind()
        val embedding = sessions[0].run(
            mapOf(
                "input_image" to TensorInput.Floats(
                    input, longArrayOf(nh.toLong(), nw.toLong(), 3)
                )
            )
        )[0]
        onProgress(0.65f)
        val px = point.first * nw / base.width
        val py = point.second * nh / base.height
        val outputs = sessions[1].run(
            mapOf(
                "image_embeddings" to TensorInput.Floats(
                    FloatBuffer.wrap(embedding.values), embedding.shape
                ),
                "point_coords" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(px, py, 0f, 0f)), longArrayOf(1, 2, 2)
                ),
                "point_labels" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(1f, -1f)), longArrayOf(1, 2)
                ),
                "mask_input" to TensorInput.Floats(
                    FloatBuffer.allocate(256 * 256), longArrayOf(1, 1, 256, 256)
                ),
                "has_mask_input" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(0f)), longArrayOf(1)
                ),
                "orig_im_size" to TensorInput.Floats(
                    FloatBuffer.wrap(floatArrayOf(nh.toFloat(), nw.toFloat())), longArrayOf(2)
                )
            )
        )
        onProgress(0.85f)
        val plane = nw * nh
        val chosen = outputs[0].values.copyOfRange(0, min(outputs[0].values.size, plane))
        return maskToBase(maskBitmap(chosen, nw, nh, sigmoid = true), base)
    }

    private fun decodeCapped(context: Context, uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IllegalStateException("Could not read this photo")
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }
        if (!matrix.isIdentity) {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) bitmap.recycle()
            bitmap = rotated
        }
        val longest = max(bitmap.width, bitmap.height)
        if (longest > MAX_SIDE) {
            val ratio = MAX_SIDE.toFloat() / longest
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
                (bitmap.height * ratio).roundToInt().coerceAtLeast(1),
                true
            )
            if (scaled != bitmap) bitmap.recycle()
            bitmap = scaled
        }
        return bitmap
    }

    fun saveBitmap(context: Context, bitmap: Bitmap): Uri {
        val name = "CutOut_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Mola Galery")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ) ?: throw IllegalStateException("Could not save cutout photo")
        context.contentResolver.openOutputStream(uri)?.use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        } ?: throw IllegalStateException("Could not save cutout photo")
        if (Build.VERSION.SDK_INT >= 29) {
            val finalValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, finalValues, null, null)
        }
        return uri
    }
}

private sealed class TensorInput {
    class Floats(val buffer: FloatBuffer, val shape: LongArray) : TensorInput()
    class Longs(val buffer: LongBuffer, val shape: LongArray) : TensorInput()
}

private class TensorOutput(val values: FloatArray, val shape: LongArray)

private class OrtRunner(
    private val context: Context,
    private val fileName: String
) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var plainCpu = false
    private var session: OrtSession = createOrtSession(
        context, CutOutModel,
        CutOutModel.file(context, fileName).absolutePath, threads = 6
    )

    fun run(inputs: Map<String, TensorInput>): List<TensorOutput> {
        try {
            return runOnce(inputs)
        } catch (error: OrtException) {
            if (plainCpu) throw error
            plainCpu = true
            runCatching { session.close() }
            session = createOrtSession(
                context, CutOutModel,
                CutOutModel.file(context, fileName).absolutePath, threads = 6,
                forcePlainCpu = true
            )
            inputs.values.forEach {
                when (it) {
                    is TensorInput.Floats -> it.buffer.rewind()
                    is TensorInput.Longs -> it.buffer.rewind()
                }
            }
            return runOnce(inputs)
        }
    }

    private fun runOnce(inputs: Map<String, TensorInput>): List<TensorOutput> {
        val tensors = inputs.mapValues { (_, value) ->
            when (value) {
                is TensorInput.Floats ->
                    OnnxTensor.createTensor(environment, value.buffer, value.shape)
                is TensorInput.Longs ->
                    OnnxTensor.createTensor(environment, value.buffer, value.shape)
            }
        }
        try {
            val result = session.run(tensors)
            try {
                return result.map { entry ->
                    val tensor = entry.value as OnnxTensor
                    val buffer = tensor.floatBuffer
                    val values = FloatArray(buffer.remaining())
                    buffer.get(values)
                    TensorOutput(values, tensor.info.shape)
                }
            } finally {
                result.close()
            }
        } finally {
            tensors.values.forEach { runCatching { it.close() } }
        }
    }

    fun close() {
        runCatching { session.close() }
    }
}
