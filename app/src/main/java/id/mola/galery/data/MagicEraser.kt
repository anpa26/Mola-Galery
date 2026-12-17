package id.mola.galery.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class EraserStroke(
    val points: List<Pair<Float, Float>>,
    val diameter: Float
)

object MagicEraser {
    private const val MODEL_SIZE = 512
    private const val MAX_SIDE = 4096

    private class MappedStroke(
        val points: List<Pair<Float, Float>>,
        val diameterPx: Float
    ) {
        val left: Float = points.minOf { it.first } - diameterPx / 2f
        val top: Float = points.minOf { it.second } - diameterPx / 2f
        val right: Float = points.maxOf { it.first } + diameterPx / 2f
        val bottom: Float = points.maxOf { it.second } + diameterPx / 2f
    }

    suspend fun erase(
        context: Context,
        uri: Uri,
        baseBitmap: Bitmap?,
        strokes: List<EraserStroke>,
        frameAspect: Float,
        flip: Boolean,
        rotation: Float,
        prompt: String = "",
        onProgress: (Float) -> Unit
    ): Bitmap {
        if (!AiEraserModel.isDownloaded(context)) {
            throw IllegalStateException(
                "AI Eraser model not downloaded yet."
            )
        }
        if (strokes.isEmpty()) throw IllegalStateException("Paint over what you want to erase first")
        onProgress(0.02f)
        val decoded = if (baseBitmap == null) decodeCapped(context, uri) else null
        val base = baseBitmap ?: decoded ?: throw IllegalStateException("Could not read this photo")
        currentCoroutineContext().ensureActive()
        val mapped = strokes.map { mapStroke(it, base.width, base.height, frameAspect, flip, rotation) }
        val clusters = clusterStrokes(mapped)
        val result = base.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IllegalStateException("Could not read this photo")
        try {
            val selectedTier = AiEraserModel.selectedTier(context)
            val pipeline: EraserPipeline = when {
                selectedTier == ModelTier.SMART &&
                    AiEraserModel.isTierDownloaded(context, ModelTier.SMART) ->
                    DiffusionPipeline(context, "pintar/", 30, 8f)
                selectedTier == ModelTier.BALANCED &&
                    AiEraserModel.isTierDownloaded(context, ModelTier.BALANCED) ->
                    DiffusionPipeline(context, "", 20, 7.5f)
                AiEraserModel.isTierDownloaded(context, ModelTier.SMART) ->
                    DiffusionPipeline(context, "pintar/", 30, 8f)
                AiEraserModel.isTierDownloaded(context, ModelTier.BALANCED) ->
                    DiffusionPipeline(context, "", 20, 7.5f)
                else -> MiGanPipeline(context)
            }
            clusters.forEachIndexed { index, cluster ->
                currentCoroutineContext().ensureActive()
                val start = 0.05f + 0.93f * index / clusters.size
                val span = 0.93f / clusters.size
                eraseCluster(pipeline, result, cluster, prompt) { value ->
                    onProgress(start + span * value)
                }
            }
            onProgress(1f)
            return result
        } catch (error: Throwable) {
            if (!result.isRecycled) result.recycle()
            throw error
        } finally {
            if (decoded != null && !decoded.isRecycled) decoded.recycle()
        }
    }

    private fun mapStroke(
        stroke: EraserStroke,
        baseWidth: Int,
        baseHeight: Int,
        frameAspect: Float,
        flip: Boolean,
        rotation: Float
    ): MappedStroke {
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
        val visibleLeft = (1f - visibleWidthFraction) / 2f
        val visibleTop = (1f - visibleHeightFraction) / 2f
        val points = stroke.points.map { (dx, dy) ->
            var ux = visibleLeft + dx.coerceIn(0f, 1f) * visibleWidthFraction
            val uy = visibleTop + dy.coerceIn(0f, 1f) * visibleHeightFraction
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
            Pair(imageX * baseWidth, imageY * baseHeight)
        }
        val diameterPx = stroke.diameter * visibleWidthFraction * displayWidth
        return MappedStroke(points, max(2f, diameterPx))
    }

    private fun clusterStrokes(strokes: List<MappedStroke>): List<List<MappedStroke>> {
        val clusters = mutableListOf<MutableList<MappedStroke>>()
        for (stroke in strokes) {
            var target: MutableList<MappedStroke>? = null
            for (cluster in clusters) {
                val pad = max(64f, 0.35f * max(
                    cluster.maxOf { it.right } - cluster.minOf { it.left },
                    cluster.maxOf { it.bottom } - cluster.minOf { it.top }
                ))
                val overlaps = stroke.left < cluster.maxOf { it.right } + pad &&
                    stroke.right > cluster.minOf { it.left } - pad &&
                    stroke.top < cluster.maxOf { it.bottom } + pad &&
                    stroke.bottom > cluster.minOf { it.top } - pad
                if (overlaps) {
                    target = cluster
                    break
                }
            }
            if (target != null) target.add(stroke) else clusters.add(mutableListOf(stroke))
        }
        var merged = true
        while (merged && clusters.size > 1) {
            merged = false
            outer@ for (i in clusters.indices) {
                for (j in i + 1 until clusters.size) {
                    val a = clusters[i]
                    val b = clusters[j]
                    val pad = max(64f, 0.35f * max(
                        max(a.maxOf { it.right }, b.maxOf { it.right }) -
                            min(a.minOf { it.left }, b.minOf { it.left }),
                        max(a.maxOf { it.bottom }, b.maxOf { it.bottom }) -
                            min(a.minOf { it.top }, b.minOf { it.top })
                    ))
                    val overlaps = a.minOf { it.left } < b.maxOf { it.right } + pad &&
                        a.maxOf { it.right } > b.minOf { it.left } - pad &&
                        a.minOf { it.top } < b.maxOf { it.bottom } + pad &&
                        a.maxOf { it.bottom } > b.minOf { it.top } - pad
                    if (overlaps) {
                        a.addAll(b)
                        clusters.removeAt(j)
                        merged = true
                        break@outer
                    }
                }
            }
        }
        return clusters
    }

    private suspend fun eraseCluster(
        pipeline: EraserPipeline,
        result: Bitmap,
        cluster: List<MappedStroke>,
        prompt: String,
        onProgress: (Float) -> Unit
    ) {
        val boundsLeft = cluster.minOf { it.left }
        val boundsTop = cluster.minOf { it.top }
        val boundsRight = cluster.maxOf { it.right }
        val boundsBottom = cluster.maxOf { it.bottom }
        val boundsWidth = boundsRight - boundsLeft
        val boundsHeight = boundsBottom - boundsTop
        val pad = max(48f, 0.4f * max(boundsWidth, boundsHeight))
        val side = max(boundsWidth, boundsHeight) + pad * 2f
        val originX = (boundsLeft + boundsRight) / 2f - side / 2f
        val originY = (boundsTop + boundsBottom) / 2f - side / 2f
        val crop = renderCrop(result, originX, originY, side)
        val mask = renderMask(cluster, originX, originY, side, dilate = true)
        try {
            val generated = pipeline.inpaint(crop, mask, prompt, onProgress)
            try {
                composite(result, cluster, originX, originY, side, generated)
            } finally {
                generated.recycle()
            }
        } finally {
            crop.recycle()
            mask.recycle()
        }
    }

    private fun renderCrop(source: Bitmap, originX: Float, originY: Float, side: Float): Bitmap {
        val crop = Bitmap.createBitmap(MODEL_SIZE, MODEL_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(crop)
        val scale = MODEL_SIZE / side
        val paint = Paint().apply { isFilterBitmap = true }
        val srcLeft = max(0f, originX)
        val srcTop = max(0f, originY)
        val srcRight = min(source.width.toFloat(), originX + side)
        val srcBottom = min(source.height.toFloat(), originY + side)
        fun drawRegion(src: Rect, dst: RectF) {
            if (src.width() > 0 && src.height() > 0 && dst.width() > 0f && dst.height() > 0f) {
                canvas.drawBitmap(source, src, dst, paint)
            }
        }
        val dstLeft = (srcLeft - originX) * scale
        val dstTop = (srcTop - originY) * scale
        val dstRight = (srcRight - originX) * scale
        val dstBottom = (srcBottom - originY) * scale
        drawRegion(
            Rect(srcLeft.toInt(), srcTop.toInt(), ceil(srcRight).toInt(), ceil(srcBottom).toInt()),
            RectF(dstLeft, dstTop, dstRight, dstBottom)
        )
        if (dstLeft > 0f) {
            drawRegion(
                Rect(0, srcTop.toInt(), 1, ceil(srcBottom).toInt()),
                RectF(0f, dstTop, dstLeft, dstBottom)
            )
        }
        if (dstRight < MODEL_SIZE) {
            drawRegion(
                Rect(source.width - 1, srcTop.toInt(), source.width, ceil(srcBottom).toInt()),
                RectF(dstRight, dstTop, MODEL_SIZE.toFloat(), dstBottom)
            )
        }
        if (dstTop > 0f) {
            drawRegion(
                Rect(srcLeft.toInt(), 0, ceil(srcRight).toInt(), 1),
                RectF(dstLeft, 0f, dstRight, dstTop)
            )
        }
        if (dstBottom < MODEL_SIZE) {
            drawRegion(
                Rect(srcLeft.toInt(), source.height - 1, ceil(srcRight).toInt(), source.height),
                RectF(dstLeft, dstBottom, dstRight, MODEL_SIZE.toFloat())
            )
        }
        if (dstLeft > 0f && dstTop > 0f) {
            drawRegion(Rect(0, 0, 1, 1), RectF(0f, 0f, dstLeft, dstTop))
        }
        if (dstRight < MODEL_SIZE && dstTop > 0f) {
            drawRegion(
                Rect(source.width - 1, 0, source.width, 1),
                RectF(dstRight, 0f, MODEL_SIZE.toFloat(), dstTop)
            )
        }
        if (dstLeft > 0f && dstBottom < MODEL_SIZE) {
            drawRegion(
                Rect(0, source.height - 1, 1, source.height),
                RectF(0f, dstBottom, dstLeft, MODEL_SIZE.toFloat())
            )
        }
        if (dstRight < MODEL_SIZE && dstBottom < MODEL_SIZE) {
            drawRegion(
                Rect(source.width - 1, source.height - 1, source.width, source.height),
                RectF(dstRight, dstBottom, MODEL_SIZE.toFloat(), MODEL_SIZE.toFloat())
            )
        }
        return crop
    }

    private fun renderMask(
        cluster: List<MappedStroke>,
        originX: Float,
        originY: Float,
        side: Float,
        dilate: Boolean,
        size: Int = MODEL_SIZE
    ): Bitmap {
        val mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(mask)
        val scale = size / side
        canvas.scale(scale, scale)
        canvas.translate(-originX, -originY)
        for (stroke in cluster) {
            val paint = Paint().apply {
                color = android.graphics.Color.WHITE
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                isAntiAlias = true
                strokeWidth = if (dilate) stroke.diameterPx * 1.12f + side * 0.008f else stroke.diameterPx
            }
            if (stroke.points.size == 1) {
                val fill = Paint(paint).apply { style = Paint.Style.FILL }
                canvas.drawCircle(stroke.points[0].first, stroke.points[0].second, paint.strokeWidth / 2f, fill)
            } else {
                val path = Path()
                path.moveTo(stroke.points[0].first, stroke.points[0].second)
                for (point in stroke.points.drop(1)) {
                    path.lineTo(point.first, point.second)
                }
                canvas.drawPath(path, paint)
            }
        }
        return mask
    }

    private fun composite(
        result: Bitmap,
        cluster: List<MappedStroke>,
        originX: Float,
        originY: Float,
        side: Float,
        generated: Bitmap
    ) {
        val featherPx = max(2f, side / 220f)
        val maskSize = min(1024, max(128, side.roundToInt()))
        val rawMask = renderMask(cluster, originX, originY, side, dilate = true, size = maskSize)
        val blurFactor = max(2, (featherPx * maskSize / side).roundToInt())
        val small = Bitmap.createScaledBitmap(
            rawMask,
            max(1, maskSize / blurFactor),
            max(1, maskSize / blurFactor),
            true
        )
        val featherMask = Bitmap.createScaledBitmap(small, maskSize, maskSize, true)
        val featherPixels = IntArray(maskSize * maskSize)
        featherMask.getPixels(featherPixels, 0, maskSize, 0, 0, maskSize, maskSize)
        val margin = featherPx * 2f + side * 0.01f
        val regionLeft = max(0, floor(cluster.minOf { it.left } - margin).toInt())
        val regionTop = max(0, floor(cluster.minOf { it.top } - margin).toInt())
        val regionRight = min(result.width, ceil(cluster.maxOf { it.right } + margin).toInt())
        val regionBottom = min(result.height, ceil(cluster.maxOf { it.bottom } + margin).toInt())
        val regionWidth = regionRight - regionLeft
        val regionHeight = regionBottom - regionTop
        if (regionWidth <= 0 || regionHeight <= 0) {
            rawMask.recycle()
            small.recycle()
            featherMask.recycle()
            return
        }
        val pixels = IntArray(regionWidth * regionHeight)
        result.getPixels(pixels, 0, regionWidth, regionLeft, regionTop, regionWidth, regionHeight)
        val generatedPixels = IntArray(MODEL_SIZE * MODEL_SIZE)
        generated.getPixels(generatedPixels, 0, MODEL_SIZE, 0, 0, MODEL_SIZE, MODEL_SIZE)
        for (y in 0 until regionHeight) {
            val imageY = regionTop + y
            val maskY = ((imageY - originY) / side * maskSize).coerceIn(0f, maskSize - 1f)
            val modelY = ((imageY - originY) / side * MODEL_SIZE).coerceIn(0f, MODEL_SIZE - 1f)
            for (x in 0 until regionWidth) {
                val imageX = regionLeft + x
                val maskX = ((imageX - originX) / side * maskSize).coerceIn(0f, maskSize - 1f)
                val alpha = sampleAlpha(featherPixels, maskSize, maskX, maskY)
                if (alpha <= 0.003f) continue
                val modelX = ((imageX - originX) / side * MODEL_SIZE).coerceIn(0f, MODEL_SIZE - 1f)
                val generatedRed = sampleChannel(generatedPixels, 16, modelX, modelY)
                val generatedGreen = sampleChannel(generatedPixels, 8, modelX, modelY)
                val generatedBlue = sampleChannel(generatedPixels, 0, modelX, modelY)
                val index = y * regionWidth + x
                val original = pixels[index]
                val red = blend((original shr 16) and 0xFF, generatedRed, alpha)
                val green = blend((original shr 8) and 0xFF, generatedGreen, alpha)
                val blue = blend(original and 0xFF, generatedBlue, alpha)
                pixels[index] = ((original ushr 24) shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        result.setPixels(pixels, 0, regionWidth, regionLeft, regionTop, regionWidth, regionHeight)
        rawMask.recycle()
        small.recycle()
        featherMask.recycle()
    }

    private fun sampleAlpha(pixels: IntArray, size: Int, x: Float, y: Float): Float {
        val x0 = floor(x).toInt().coerceIn(0, size - 1)
        val y0 = floor(y).toInt().coerceIn(0, size - 1)
        val x1 = min(size - 1, x0 + 1)
        val y1 = min(size - 1, y0 + 1)
        val fx = x - x0
        val fy = y - y0
        fun alphaAt(px: Int, py: Int) = ((pixels[py * size + px] ushr 24) and 0xFF) / 255f
        val top = alphaAt(x0, y0) * (1f - fx) + alphaAt(x1, y0) * fx
        val bottom = alphaAt(x0, y1) * (1f - fx) + alphaAt(x1, y1) * fx
        return top * (1f - fy) + bottom * fy
    }

    private fun sampleChannel(pixels: IntArray, shift: Int, x: Float, y: Float): Float {
        val x0 = floor(x).toInt().coerceIn(0, MODEL_SIZE - 1)
        val y0 = floor(y).toInt().coerceIn(0, MODEL_SIZE - 1)
        val x1 = min(MODEL_SIZE - 1, x0 + 1)
        val y1 = min(MODEL_SIZE - 1, y0 + 1)
        val fx = x - x0
        val fy = y - y0
        fun valueAt(px: Int, py: Int) = ((pixels[py * MODEL_SIZE + px] shr shift) and 0xFF).toFloat()
        val top = valueAt(x0, y0) * (1f - fx) + valueAt(x1, y0) * fx
        val bottom = valueAt(x0, y1) * (1f - fx) + valueAt(x1, y1) * fx
        return top * (1f - fy) + bottom * fy
    }

    private fun blend(original: Int, generated: Float, alpha: Float): Int {
        return (original * (1f - alpha) + generated.coerceIn(0f, 255f) * alpha)
            .roundToInt().coerceIn(0, 255)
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
        val name = "Erase_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Mola Galery")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ) ?: throw IllegalStateException("Could not save erased photo")
        context.contentResolver.openOutputStream(uri)?.use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)
        } ?: throw IllegalStateException("Could not save erased photo")
        if (Build.VERSION.SDK_INT >= 29) {
            val finalValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, finalValues, null, null)
        }
        return uri
    }
}

private interface EraserPipeline {
    suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        prompt: String,
        onProgress: (Float) -> Unit
    ): Bitmap
}

private class MiGanPipeline(private val context: Context) : EraserPipeline {
    override suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        prompt: String,
        onProgress: (Float) -> Unit
    ): Bitmap {
        onProgress(0.1f)
        currentCoroutineContext().ensureActive()
        val size = 512
        val cropPixels = IntArray(size * size)
        crop.getPixels(cropPixels, 0, size, 0, 0, size, size)
        val maskPixels = IntArray(size * size)
        mask.getPixels(maskPixels, 0, size, 0, 0, size, size)
        val plane = size * size
        val input = ByteBuffer.allocateDirect(4 * plane * 4).order(ByteOrder.nativeOrder())
        for (index in 0 until plane) {
            val erase = ((maskPixels[index] ushr 24) and 0xFF) / 255f
            input.putFloat(index * 4, (1f - erase) - 0.5f)
        }
        for (channel in 0 until 3) {
            val shift = 16 - channel * 8
            for (index in 0 until plane) {
                val erase = ((maskPixels[index] ushr 24) and 0xFF) / 255f
                val value = ((cropPixels[index] shr shift) and 0xFF) / 127.5f - 1f
                input.putFloat(((channel + 1) * plane + index) * 4, value * (1f - erase))
            }
        }
        input.rewind()
        val output = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder())
        val modelBytes = AiEraserModel.file(context, "migan_fp16.tflite").readBytes()
        val modelBuffer = ByteBuffer.allocateDirect(modelBytes.size).order(ByteOrder.nativeOrder())
        modelBuffer.put(modelBytes)
        modelBuffer.rewind()
        var gpuDelegate: GpuDelegate? = null
        var interpreter: Interpreter? = null
        try {
            interpreter = try {
                val compat = CompatibilityList()
                if (compat.isDelegateSupportedOnThisDevice) {
                    val delegate = GpuDelegate(compat.bestOptionsForThisDevice)
                    gpuDelegate = delegate
                    Interpreter(modelBuffer, Interpreter.Options().addDelegate(delegate).setNumThreads(4))
                } else {
                    Interpreter(modelBuffer, Interpreter.Options().setNumThreads(4))
                }
            } catch (error: Throwable) {
                gpuDelegate?.close()
                gpuDelegate = null
                modelBuffer.rewind()
                Interpreter(modelBuffer, Interpreter.Options().setNumThreads(4))
            }
            onProgress(0.35f)
            interpreter.run(input, output)
        } finally {
            interpreter?.close()
            gpuDelegate?.close()
        }
        currentCoroutineContext().ensureActive()
        val pixels = IntArray(plane)
        for (index in 0 until plane) {
            val red = ((output.getFloat(index * 4) + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
            val green = ((output.getFloat((plane + index) * 4) + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
            val blue = ((output.getFloat((plane * 2 + index) * 4) + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
            pixels[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        onProgress(1f)
        return bitmap
    }
}

private class DiffusionPipeline(
    private val context: Context,
    private val prefix: String,
    private val steps: Int,
    private val guidance: Float
) : EraserPipeline {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val latentSize = 64
    private val latentPlane = latentSize * latentSize
    private val alphasCumprod: DoubleArray = run {
        val betas = DoubleArray(1000) { index ->
            val start = sqrt(0.00085)
            val end = sqrt(0.012)
            val value = start + (end - start) * index / 999.0
            value * value
        }
        val alphas = DoubleArray(1000)
        var product = 1.0
        for (index in 0 until 1000) {
            product *= 1.0 - betas[index]
            alphas[index] = product
        }
        alphas
    }

    private fun session(path: String): OrtSession {
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
            setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            setMemoryPatternOptimization(false)
            setCPUArenaAllocator(false)
        }
        return env.createSession(AiEraserModel.file(context, path).absolutePath, options)
    }

    private fun runFloat(
        session: OrtSession,
        inputs: Map<String, OnnxTensor>,
        outputName: String
    ): FloatArray {
        session.run(inputs).use { result ->
            val tensor = result.get(outputName).get() as OnnxTensor
            return when (tensor.info.type) {
                OnnxJavaType.FLOAT16 -> {
                    val buffer = tensor.shortBuffer
                    FloatArray(buffer.remaining()) { halfToFloat(buffer.get(it)) }
                }
                OnnxJavaType.BFLOAT16 -> {
                    val buffer = tensor.shortBuffer
                    FloatArray(buffer.remaining()) {
                        Float.fromBits((buffer.get(it).toInt() and 0xFFFF) shl 16)
                    }
                }
                OnnxJavaType.DOUBLE -> {
                    val buffer = tensor.doubleBuffer
                    FloatArray(buffer.remaining()) { buffer.get(it).toFloat() }
                }
                else -> {
                    val buffer = tensor.floatBuffer
                    val values = FloatArray(buffer.remaining())
                    buffer.get(values)
                    values
                }
            }
        }
    }

    private fun halfToFloat(bits: Short): Float {
        val value = bits.toInt() and 0xFFFF
        val sign = (value ushr 15) and 1
        val exponent = (value ushr 10) and 0x1F
        val fraction = value and 0x3FF
        val result = when {
            exponent == 0 -> fraction / 1024f * 0.00006103515625f
            exponent == 31 -> if (fraction == 0) Float.POSITIVE_INFINITY else Float.NaN
            else -> (1f + fraction / 1024f) * Math.pow(2.0, (exponent - 15).toDouble()).toFloat()
        }
        return if (sign == 1) -result else result
    }

    private fun floatToHalf(value: Float): Short {
        if (value.isNaN()) return 0x7E00.toShort()
        val bits = value.toRawBits()
        val sign = (bits ushr 16) and 0x8000
        var exponent = ((bits ushr 23) and 0xFF) - 112
        var fraction = bits and 0x7FFFFF
        if (exponent >= 31) return (sign or 0x7C00).toShort()
        if (exponent <= 0) {
            if (exponent < -10) return sign.toShort()
            fraction = fraction or 0x800000
            val shift = 14 - exponent
            var halfFraction = fraction ushr shift
            if ((fraction ushr (shift - 1)) and 1 != 0 &&
                ((halfFraction and 1) != 0 || (fraction and ((1 shl (shift - 1)) - 1)) != 0)
            ) {
                halfFraction++
            }
            return (sign or halfFraction).toShort()
        }
        if ((fraction and 0x1000) != 0 && ((fraction and 0x2000) != 0 || (fraction and 0xFFF) != 0)) {
            fraction += 0x2000
            if ((fraction and 0x800000) != 0) {
                fraction = 0
                exponent++
                if (exponent >= 31) return (sign or 0x7C00).toShort()
            }
        }
        return (sign or (exponent shl 10) or (fraction ushr 13)).toShort()
    }

    private fun floatTensor(
        session: OrtSession,
        name: String,
        values: FloatArray,
        shape: LongArray
    ): OnnxTensor {
        val type = (session.inputInfo[name]?.info as? TensorInfo)?.type
        return when (type) {
            OnnxJavaType.FLOAT16 -> {
                val buffer = ByteBuffer.allocateDirect(values.size * 2)
                    .order(ByteOrder.nativeOrder())
                val shorts = buffer.asShortBuffer()
                for (value in values) shorts.put(floatToHalf(value))
                buffer.rewind()
                OnnxTensor.createTensor(env, buffer, shape, OnnxJavaType.FLOAT16)
            }
            OnnxJavaType.BFLOAT16 -> {
                val buffer = ByteBuffer.allocateDirect(values.size * 2)
                    .order(ByteOrder.nativeOrder())
                val shorts = buffer.asShortBuffer()
                for (value in values) shorts.put((value.toRawBits() ushr 16).toShort())
                buffer.rewind()
                OnnxTensor.createTensor(env, buffer, shape, OnnxJavaType.BFLOAT16)
            }
            OnnxJavaType.DOUBLE -> OnnxTensor.createTensor(
                env,
                java.nio.DoubleBuffer.wrap(DoubleArray(values.size) { values[it].toDouble() }),
                shape
            )
            else -> OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape)
        }
    }

    private fun intTensor(
        session: OrtSession,
        name: String,
        values: LongArray,
        shape: LongArray
    ): OnnxTensor {
        val type = (session.inputInfo[name]?.info as? TensorInfo)?.type
        return if (type == OnnxJavaType.INT32) {
            OnnxTensor.createTensor(
                env,
                java.nio.IntBuffer.wrap(IntArray(values.size) { values[it].toInt() }),
                shape
            )
        } else {
            OnnxTensor.createTensor(env, LongBuffer.wrap(values), shape)
        }
    }

    private fun timestepTensor(session: OrtSession, timestep: Int): OnnxTensor {
        val info = session.inputInfo["timestep"]?.info as? TensorInfo
        val shape = info?.shape?.map { if (it <= 0L) 1L else it }?.toLongArray()
            ?: longArrayOf()
        val count = shape.fold(1L) { acc, value -> acc * value }.toInt().coerceAtLeast(1)
        return when (info?.type) {
            OnnxJavaType.INT64 -> OnnxTensor.createTensor(
                env, LongBuffer.wrap(LongArray(count) { timestep.toLong() }), shape
            )
            OnnxJavaType.INT32 -> OnnxTensor.createTensor(
                env, java.nio.IntBuffer.wrap(IntArray(count) { timestep }), shape
            )
            else -> floatTensor(
                session, "timestep", FloatArray(count) { timestep.toFloat() }, shape
            )
        }
    }

    override suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        prompt: String,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val cleanPrompt = prompt.trim().ifEmpty {
            "seamless natural background matching the surrounding photo, photorealistic, high detail"
        }
        val negative = "blurry, distorted, deformed, watermark, text, artifacts, low quality"
        onProgress(0.02f)
        val textEmbeddings = encodeText(cleanPrompt, negative)
        currentCoroutineContext().ensureActive()
        onProgress(0.06f)
        val maskedLatent = encodeMaskedImage(crop, mask)
        currentCoroutineContext().ensureActive()
        onProgress(0.1f)
        val maskLatent = downsampleMask(mask)
        var latent = gaussianLatent()
        val timesteps = IntArray(steps) { index ->
            (951f - index * (951f / max(1, steps - 1))).roundToInt().coerceAtLeast(1)
        }
        System.gc()
        session(prefix + "unet/model.onnx").use { unet ->
            val input = FloatArray(9 * latentPlane)
            System.arraycopy(maskLatent, 0, input, 4 * latentPlane, latentPlane)
            System.arraycopy(maskedLatent, 0, input, 5 * latentPlane, 4 * latentPlane)
            for ((stepIndex, timestep) in timesteps.withIndex()) {
                currentCoroutineContext().ensureActive()
                System.arraycopy(latent, 0, input, 0, 4 * latentPlane)
                val predictions = Array(2) { batch ->
                    currentCoroutineContext().ensureActive()
                    val sampleTensor = floatTensor(unet, "sample", input, longArrayOf(1, 9, 64, 64))
                    val timestepTensor = timestepTensor(unet, timestep)
                    val textTensor = floatTensor(
                        unet,
                        "encoder_hidden_states",
                        textEmbeddings.copyOfRange(batch * 77 * 768, (batch + 1) * 77 * 768),
                        longArrayOf(1, 77, 768)
                    )
                    try {
                        runFloat(
                            unet,
                            mapOf(
                                "sample" to sampleTensor,
                                "timestep" to timestepTensor,
                                "encoder_hidden_states" to textTensor
                            ),
                            "out_sample"
                        )
                    } finally {
                        sampleTensor.close()
                        timestepTensor.close()
                        textTensor.close()
                    }
                }
                val noise = FloatArray(4 * latentPlane)
                for (index in noise.indices) {
                    val unconditional = predictions[0][index]
                    val conditional = predictions[1][index]
                    noise[index] = unconditional + guidance * (conditional - unconditional)
                }
                latent = ddimStep(latent, noise, timestep, timesteps.getOrNull(stepIndex + 1))
                onProgress(0.1f + 0.82f * (stepIndex + 1) / steps)
            }
        }
        currentCoroutineContext().ensureActive()
        val bitmap = decodeLatent(latent)
        onProgress(1f)
        return bitmap
    }

    private fun encodeText(prompt: String, negative: String): FloatArray {
        val tokenizer = ClipTokenizer(
            AiEraserModel.file(context, prefix + "tokenizer/vocab.json"),
            AiEraserModel.file(context, prefix + "tokenizer/merges.txt")
        )
        val encoded = listOf(tokenizer.encode(negative), tokenizer.encode(prompt))
        val embeddings = FloatArray(2 * 77 * 768)
        session(prefix + "text_encoder/model.onnx").use { encoder ->
            for (batch in 0 until 2) {
                val ids = LongArray(77) { encoded[batch][it].toLong() }
                val input = intTensor(encoder, "input_ids", ids, longArrayOf(1, 77))
                val mask = if ("attention_mask" in encoder.inputNames) {
                    intTensor(encoder, "attention_mask", LongArray(77) { 1L }, longArrayOf(1, 77))
                } else {
                    null
                }
                try {
                    val inputs = if (mask == null) {
                        mapOf("input_ids" to input)
                    } else {
                        mapOf("input_ids" to input, "attention_mask" to mask)
                    }
                    val output = runFloat(encoder, inputs, "last_hidden_state")
                    System.arraycopy(output, 0, embeddings, batch * 77 * 768, 77 * 768)
                } finally {
                    input.close()
                    mask?.close()
                }
            }
        }
        return embeddings
    }

    private fun encodeMaskedImage(crop: Bitmap, mask: Bitmap): FloatArray {
        val size = 512
        val cropPixels = IntArray(size * size)
        crop.getPixels(cropPixels, 0, size, 0, 0, size, size)
        val maskPixels = IntArray(size * size)
        mask.getPixels(maskPixels, 0, size, 0, 0, size, size)
        val plane = size * size
        val input = FloatArray(3 * plane)
        for (index in 0 until plane) {
            val erased = ((maskPixels[index] ushr 24) and 0xFF) > 127
            val pixel = cropPixels[index]
            input[index] = if (erased) 0f else ((pixel shr 16) and 0xFF) / 127.5f - 1f
            input[plane + index] = if (erased) 0f else ((pixel shr 8) and 0xFF) / 127.5f - 1f
            input[plane * 2 + index] = if (erased) 0f else (pixel and 0xFF) / 127.5f - 1f
        }
        session(prefix + "vae_encoder/model.onnx").use { encoder ->
            val tensor = floatTensor(encoder, "sample", input, longArrayOf(1, 3, 512, 512))
            try {
                val outputName = if ("latent_dist" in encoder.outputNames) {
                    "latent_dist"
                } else {
                    "latent_sample"
                }
                val distribution = runFloat(encoder, mapOf("sample" to tensor), outputName)
                return FloatArray(4 * latentPlane) { index -> distribution[index] * 0.18215f }
            } finally {
                tensor.close()
            }
        }
    }

    private fun downsampleMask(mask: Bitmap): FloatArray {
        val small = Bitmap.createScaledBitmap(mask, latentSize, latentSize, true)
        val pixels = IntArray(latentPlane)
        small.getPixels(pixels, 0, latentSize, 0, 0, latentSize, latentSize)
        small.recycle()
        return FloatArray(latentPlane) { index ->
            if (((pixels[index] ushr 24) and 0xFF) > 127) 1f else 0f
        }
    }

    private fun gaussianLatent(): FloatArray {
        val random = Random(System.nanoTime())
        return FloatArray(4 * latentPlane) {
            var u = 0.0
            while (u == 0.0) u = random.nextDouble()
            val v = random.nextDouble()
            (sqrt(-2.0 * ln(u)) * kotlin.math.cos(2.0 * Math.PI * v)).toFloat()
        }
    }

    private fun ddimStep(
        latent: FloatArray,
        noise: FloatArray,
        timestep: Int,
        previousTimestep: Int?
    ): FloatArray {
        val alpha = alphasCumprod[timestep]
        val alphaPrevious = if (previousTimestep == null) 1.0 else alphasCumprod[previousTimestep]
        val sqrtAlpha = sqrt(alpha)
        val sqrtOneMinusAlpha = sqrt(1.0 - alpha)
        val sqrtAlphaPrevious = sqrt(alphaPrevious)
        val sqrtOneMinusAlphaPrevious = sqrt(1.0 - alphaPrevious)
        return FloatArray(latent.size) { index ->
            val predictedOriginal =
                (latent[index] - sqrtOneMinusAlpha * noise[index]) / sqrtAlpha
            (sqrtAlphaPrevious * predictedOriginal +
                sqrtOneMinusAlphaPrevious * noise[index]).toFloat()
        }
    }

    private fun decodeLatent(latent: FloatArray): Bitmap {
        val scaled = FloatArray(latent.size) { index -> latent[index] / 0.18215f }
        session(prefix + "vae_decoder/model.onnx").use { decoder ->
            val tensor = floatTensor(decoder, "latent_sample", scaled, longArrayOf(1, 4, 64, 64))
            try {
                val output = runFloat(decoder, mapOf("latent_sample" to tensor), "sample")
                val size = 512
                val plane = size * size
                val pixels = IntArray(plane)
                for (index in 0 until plane) {
                    val red = ((output[index] + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
                    val green = ((output[plane + index] + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
                    val blue = ((output[plane * 2 + index] + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
                    pixels[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                }
                val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
                return bitmap
            } finally {
                tensor.close()
            }
        }
    }
}

private class ClipTokenizer(vocabFile: File, mergesFile: File) {
    private val encoder: Map<String, Int> = run {
        val json = JSONObject(vocabFile.readText())
        val map = HashMap<String, Int>(json.length())
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = json.getInt(key)
        }
        map
    }
    private val ranks: Map<Pair<String, String>, Int> = run {
        val map = HashMap<Pair<String, String>, Int>()
        mergesFile.readLines().drop(1).forEachIndexed { index, line ->
            val parts = line.trim().split(" ")
            if (parts.size == 2) map[parts[0] to parts[1]] = index
        }
        map
    }
    private val byteEncoder: Map<Int, Char> = run {
        val bytes = mutableListOf<Int>()
        bytes.addAll((33..126).toList())
        bytes.addAll((161..172).toList())
        bytes.addAll((174..255).toList())
        val chars = bytes.map { it.toChar() }.toMutableList()
        var extra = 0
        for (byte in 0..255) {
            if (byte !in bytes) {
                bytes.add(byte)
                chars.add((256 + extra).toChar())
                extra++
            }
        }
        bytes.zip(chars).toMap()
    }
    private val pattern = Regex(
        "<\\|startoftext\\|>|<\\|endoftext\\|>|'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}]+",
        RegexOption.IGNORE_CASE
    )
    private val cache = HashMap<String, String>()

    fun encode(text: String): IntArray {
        val tokens = mutableListOf(49406)
        val cleaned = text.lowercase().replace(Regex("\\s+"), " ").trim()
        for (match in pattern.findAll(cleaned)) {
            val bytes = match.value.toByteArray(Charsets.UTF_8)
            val encoded = bytes.map { byteEncoder[it.toInt() and 0xFF]!! }.joinToString("")
            for (piece in bpe(encoded).split(" ")) {
                encoder[piece]?.let { tokens.add(it) }
            }
            if (tokens.size >= 76) break
        }
        val trimmed = tokens.take(76).toMutableList()
        trimmed.add(49407)
        while (trimmed.size < 77) trimmed.add(49407)
        return trimmed.toIntArray()
    }

    private fun bpe(token: String): String {
        cache[token]?.let { return it }
        var word = token.map { it.toString() }.toMutableList()
        if (word.isEmpty()) return token
        word[word.lastIndex] = word.last() + "</w>"
        while (word.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestPair: Pair<String, String>? = null
            for (index in 0 until word.size - 1) {
                val pair = word[index] to word[index + 1]
                val rank = ranks[pair] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestPair = pair
                }
            }
            val pair = bestPair ?: break
            val merged = mutableListOf<String>()
            var index = 0
            while (index < word.size) {
                if (index < word.size - 1 && word[index] == pair.first && word[index + 1] == pair.second) {
                    merged.add(pair.first + pair.second)
                    index += 2
                } else {
                    merged.add(word[index])
                    index++
                }
            }
            word = merged
            if (word.size == 1) break
        }
        val result = word.joinToString(" ")
        cache[token] = result
        return result
    }
}
