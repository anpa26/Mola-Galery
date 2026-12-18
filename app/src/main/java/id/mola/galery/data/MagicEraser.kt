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
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.exp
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
            val pipeline: EraserPipeline = when (AiEraserModel.effectiveTier(context)) {
                ModelTier.ULTRA -> MatPipeline(context)
                ModelTier.SMART -> LamaPipeline(context)
                ModelTier.BALANCED -> ZitsPipeline(context)
                else -> AotPipeline(context)
            }
            try {
            clusters.forEachIndexed { index, cluster ->
                currentCoroutineContext().ensureActive()
                val start = 0.05f + 0.93f * index / clusters.size
                val span = 0.93f / clusters.size
                eraseCluster(pipeline, result, cluster) { value ->
                    onProgress(start + span * value)
                }
            }
            } finally {
                pipeline.close()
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
            val generated = pipeline.inpaint(crop, mask, onProgress)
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
    fun close() {}
    suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap
}

private class OrtInpaintSession(
    context: Context,
    fileName: String,
    forcePlainCpu: Boolean = false
) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = createOrtSession(
        context, AiEraserModel,
        AiEraserModel.file(context, fileName).absolutePath, threads = 6,
        forcePlainCpu = forcePlainCpu
    )

    fun run(inputs: Map<String, Pair<FloatBuffer, LongArray>>): List<FloatBuffer> {
        val tensors = inputs.mapValues { (_, value) ->
            OnnxTensor.createTensor(environment, value.first, value.second)
        }
        try {
            val result = session.run(tensors)
            try {
                return result.map { entry ->
                    val buffer = (entry.value as OnnxTensor).floatBuffer
                    val copy = FloatBuffer.allocate(buffer.remaining())
                    copy.put(buffer)
                    copy.rewind()
                    copy
                }
            } finally {
                result.close()
            }
        } finally {
            tensors.values.forEach { it.close() }
        }
    }

    fun runRaw(tensors: Map<String, OnnxTensor>): List<FloatBuffer> {
        val result = session.run(tensors)
        try {
            return result.map { entry ->
                val buffer = (entry.value as OnnxTensor).floatBuffer
                val copy = FloatBuffer.allocate(buffer.remaining())
                copy.put(buffer)
                copy.rewind()
                copy
            }
        } finally {
            result.close()
        }
    }

    fun close() {
        runCatching { session.close() }
    }
}

private fun bitmapToChw(bitmap: Bitmap, scale: Float, offset: Float): FloatBuffer {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val plane = width * height
    val buffer = FloatBuffer.allocate(3 * plane)
    for (i in pixels.indices) {
        val pixel = pixels[i]
        buffer.put(i, ((pixel shr 16) and 0xFF) * scale + offset)
        buffer.put(plane + i, ((pixel shr 8) and 0xFF) * scale + offset)
        buffer.put(2 * plane + i, (pixel and 0xFF) * scale + offset)
    }
    buffer.rewind()
    return buffer
}

private fun maskToBuffer(mask: Bitmap, invert: Boolean): FloatBuffer {
    val width = mask.width
    val height = mask.height
    val pixels = IntArray(width * height)
    mask.getPixels(pixels, 0, width, 0, 0, width, height)
    val buffer = FloatBuffer.allocate(width * height)
    for (i in pixels.indices) {
        val hole = if (((pixels[i] ushr 24) and 0xFF) > 127) 1f else 0f
        buffer.put(i, if (invert) 1f - hole else hole)
    }
    buffer.rewind()
    return buffer
}

private fun chwToBitmap(buffer: FloatBuffer, size: Int, scale: Float, offset: Float): Bitmap {
    val plane = size * size
    val pixels = IntArray(plane)
    for (i in 0 until plane) {
        val red = (buffer.get(i) * scale + offset).roundToInt().coerceIn(0, 255)
        val green = (buffer.get(plane + i) * scale + offset).roundToInt().coerceIn(0, 255)
        val blue = (buffer.get(2 * plane + i) * scale + offset).roundToInt().coerceIn(0, 255)
        pixels[i] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
    return bitmap
}

private class AotPipeline(context: Context) : EraserPipeline {
    private val model = OrtInpaintSession(context, "aot.onnx")

    override suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        onProgress(0.15f)
        val size = crop.width
        val shape = longArrayOf(1, 3, size.toLong(), size.toLong())
        val maskShape = longArrayOf(1, 1, size.toLong(), size.toLong())
        val output = model.run(
            mapOf(
                "image" to (bitmapToChw(crop, 1f / 255f, 0f) to shape),
                "mask" to (maskToBuffer(mask, invert = false) to maskShape)
            )
        )[0]
        onProgress(0.95f)
        return chwToBitmap(output, size, 255f, 0f)
    }

    override fun close() = model.close()
}

private class LamaPipeline(context: Context) : EraserPipeline {
    private val model = OrtInpaintSession(context, "lama.onnx")

    override suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        onProgress(0.15f)
        val size = crop.width
        val shape = longArrayOf(1, 3, size.toLong(), size.toLong())
        val maskShape = longArrayOf(1, 1, size.toLong(), size.toLong())
        val output = model.run(
            mapOf(
                "image" to (bitmapToChw(crop, 1f / 255f, 0f) to shape),
                "mask" to (maskToBuffer(mask, invert = false) to maskShape)
            )
        )[0]
        onProgress(0.95f)
        return chwToBitmap(output, size, 1f, 0f)
    }

    override fun close() = model.close()
}

private class MatPipeline(context: Context) : EraserPipeline {
    private val model = OrtInpaintSession(context, "mat.onnx")

    override suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        onProgress(0.15f)
        val size = crop.width
        val shape = longArrayOf(1, 3, size.toLong(), size.toLong())
        val maskShape = longArrayOf(1, 1, size.toLong(), size.toLong())
        val output = model.run(
            mapOf(
                "image" to (bitmapToChw(crop, 2f / 255f, -1f) to shape),
                "mask" to (maskToBuffer(mask, invert = true) to maskShape)
            )
        )[0]
        onProgress(0.95f)
        return chwToBitmap(output, size, 127.5f, 127.5f)
    }

    override fun close() = model.close()
}

private class ZitsPipeline(context: Context) : EraserPipeline {
    private val edgeLine = OrtInpaintSession(context, "zits_edge_line.onnx", forcePlainCpu = true)
    private val ssu = OrtInpaintSession(context, "zits_ssu.onnx", forcePlainCpu = true)
    private val inpaintModel = OrtInpaintSession(context, "zits_inpaint.onnx", forcePlainCpu = true)

    override suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val size = crop.width
        val half = size / 2
        onProgress(0.05f)
        val cropHalf = Bitmap.createScaledBitmap(crop, half, half, true)
        val maskHalf = downscaleMask(mask, half)
        val edge = cannyEdge(cropHalf)
        val line = FloatBuffer.allocate(half * half)
        val halfShape = longArrayOf(1, 1, half.toLong(), half.toLong())
        val structure = edgeLine.run(
            mapOf(
                "image" to (bitmapToChw(cropHalf, 2f / 255f, -1f) to
                    longArrayOf(1, 3, half.toLong(), half.toLong())),
                "edge" to (edge to halfShape),
                "line" to (line to halfShape),
                "mask" to (maskHalf to halfShape)
            )
        )
        cropHalf.recycle()
        onProgress(0.35f)
        val maskHalfArray = FloatArray(half * half)
        maskHalf.rewind()
        maskHalf.get(maskHalfArray)
        val edgePred = structure[0]
        val linePred = structure[1]
        val edgeHalf = FloatBuffer.allocate(half * half)
        val lineHalf = FloatBuffer.allocate(half * half)
        for (i in 0 until half * half) {
            val hole = maskHalfArray[i] > 0.5f
            val edgeValue = if (hole) sigmoid(edgePred.get(i)) else edge.get(i)
            edgeHalf.put(i, if (edgeValue >= 0.25f) 1f else 0f)
            val lineValue = if (hole) sigmoid((linePred.get(i) + 0.05f) * 4f) else 0f
            lineHalf.put(i, lineValue)
        }
        edgeHalf.rewind()
        lineHalf.rewind()
        val edgeFull = sharpenUpsample(edgeHalf, half)
        val lineFull = sharpenUpsample(lineHalf, half)
        onProgress(0.55f)
        val maskArray = FloatArray(size * size)
        val maskBuffer = maskToBuffer(mask, invert = false)
        maskBuffer.get(maskArray)
        val (relPos, direct) = maskedPositionalEncoding(maskArray, size)
        val shape = longArrayOf(1, 1, size.toLong(), size.toLong())
        val output = runInpaint(crop, maskArray, edgeFull, lineFull, relPos, direct, shape)
        onProgress(0.95f)
        return chwToBitmap(output, size, 255f, 0f)
    }

    private fun runInpaint(
        crop: Bitmap,
        maskArray: FloatArray,
        edgeFull: FloatBuffer,
        lineFull: FloatBuffer,
        relPos: LongArray,
        direct: LongArray,
        shape: LongArray
    ): FloatBuffer {
        val size = crop.width
        val environment = OrtEnvironment.getEnvironment()
        val sessionField = inpaintModel
        val maskBuffer = FloatBuffer.allocate(size * size)
        maskBuffer.put(maskArray)
        maskBuffer.rewind()
        val tensors = mutableListOf<OnnxTensor>()
        fun floatTensor(buffer: FloatBuffer, tensorShape: LongArray): OnnxTensor {
            val tensor = OnnxTensor.createTensor(environment, buffer, tensorShape)
            tensors += tensor
            return tensor
        }
        fun longTensor(values: LongArray, tensorShape: LongArray): OnnxTensor {
            val tensor = OnnxTensor.createTensor(environment, java.nio.LongBuffer.wrap(values), tensorShape)
            tensors += tensor
            return tensor
        }
        try {
            return sessionField.runRaw(
                mapOf(
                    "image" to floatTensor(
                        bitmapToChw(crop, 1f / 255f, 0f),
                        longArrayOf(1, 3, size.toLong(), size.toLong())
                    ),
                    "mask" to floatTensor(maskBuffer, shape),
                    "edge" to floatTensor(edgeFull, shape),
                    "line" to floatTensor(lineFull, shape),
                    "rel_pos" to longTensor(relPos, longArrayOf(1, size.toLong(), size.toLong())),
                    "direct" to longTensor(direct, longArrayOf(1, size.toLong(), size.toLong(), 4))
                )
            )[0]
        } finally {
            tensors.forEach { it.close() }
        }
    }

    private fun sharpenUpsample(input: FloatBuffer, half: Int): FloatBuffer {
        val shape = longArrayOf(1, 1, half.toLong(), half.toLong())
        val output = ssu.run(mapOf("input" to (input to shape)))[0]
        val result = FloatBuffer.allocate(output.remaining())
        while (output.hasRemaining()) {
            result.put(sigmoid((output.get() + 2f) * 2f))
        }
        result.rewind()
        return result
    }

    private fun downscaleMask(mask: Bitmap, half: Int): FloatBuffer {
        val size = mask.width
        val pixels = IntArray(size * size)
        mask.getPixels(pixels, 0, size, 0, 0, size, size)
        val buffer = FloatBuffer.allocate(half * half)
        val block = size / half
        for (y in 0 until half) {
            for (x in 0 until half) {
                var hole = 0f
                for (dy in 0 until block) {
                    for (dx in 0 until block) {
                        val alpha = (pixels[(y * block + dy) * size + x * block + dx] ushr 24) and 0xFF
                        if (alpha > 127) hole = 1f
                    }
                }
                buffer.put(y * half + x, hole)
            }
        }
        buffer.rewind()
        return buffer
    }

    private fun cannyEdge(bitmap: Bitmap): FloatBuffer {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val gray = FloatArray(width * height)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            gray[i] = (0.299f * ((pixel shr 16) and 0xFF) +
                0.587f * ((pixel shr 8) and 0xFF) +
                0.114f * (pixel and 0xFF)) / 255f
        }
        val blurred = gaussianBlur(gray, width, height)
        val magnitude = FloatArray(width * height)
        val direction = IntArray(width * height)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val gx = -blurred[i - width - 1] - 2f * blurred[i - 1] - blurred[i + width - 1] +
                    blurred[i - width + 1] + 2f * blurred[i + 1] + blurred[i + width + 1]
                val gy = -blurred[i - width - 1] - 2f * blurred[i - width] - blurred[i - width + 1] +
                    blurred[i + width - 1] + 2f * blurred[i + width] + blurred[i + width + 1]
                magnitude[i] = kotlin.math.sqrt(gx * gx + gy * gy)
                val angle = kotlin.math.atan2(gy, gx) * 180f / Math.PI.toFloat()
                direction[i] = when {
                    angle < 22.5f && angle >= -22.5f || angle >= 157.5f || angle < -157.5f -> 0
                    angle >= 22.5f && angle < 67.5f || angle < -112.5f && angle >= -157.5f -> 1
                    angle >= 67.5f && angle < 112.5f || angle < -67.5f && angle >= -112.5f -> 2
                    else -> 3
                }
            }
        }
        val suppressed = FloatArray(width * height)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val (a, b) = when (direction[i]) {
                    0 -> magnitude[i - 1] to magnitude[i + 1]
                    1 -> magnitude[i - width + 1] to magnitude[i + width - 1]
                    2 -> magnitude[i - width] to magnitude[i + width]
                    else -> magnitude[i - width - 1] to magnitude[i + width + 1]
                }
                if (magnitude[i] >= a && magnitude[i] >= b) suppressed[i] = magnitude[i]
            }
        }
        val output = FloatBuffer.allocate(width * height)
        val strong = BooleanArray(width * height)
        val weak = BooleanArray(width * height)
        for (i in suppressed.indices) {
            if (suppressed[i] >= 0.2f) strong[i] = true
            else if (suppressed[i] >= 0.1f) weak[i] = true
        }
        val queue = ArrayDeque<Int>()
        val edge = BooleanArray(width * height)
        for (i in strong.indices) {
            if (strong[i]) {
                edge[i] = true
                queue.add(i)
            }
        }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % width
            val y = i / width
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue
                    val next = ny * width + nx
                    if (weak[next] && !edge[next]) {
                        edge[next] = true
                        queue.add(next)
                    }
                }
            }
        }
        for (i in edge.indices) output.put(i, if (edge[i]) 1f else 0f)
        output.rewind()
        return output
    }

    private fun gaussianBlur(gray: FloatArray, width: Int, height: Int): FloatArray {
        val kernel = floatArrayOf(0.06136f, 0.24477f, 0.38774f, 0.24477f, 0.06136f)
        val temp = FloatArray(width * height)
        val result = FloatArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0f
                for (k in -2..2) {
                    sum += kernel[k + 2] * gray[y * width + (x + k).coerceIn(0, width - 1)]
                }
                temp[y * width + x] = sum
            }
        }
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0f
                for (k in -2..2) {
                    sum += kernel[k + 2] * temp[(y + k).coerceIn(0, height - 1) * width + x]
                }
                result[y * width + x] = sum
            }
        }
        return result
    }

    private fun maskedPositionalEncoding(
        mask: FloatArray,
        size: Int
    ): Pair<LongArray, LongArray> {
        val half = size / 2
        val distance = IntArray(half * half) { -1 }
        val queue = ArrayDeque<Int>()
        for (y in 0 until half) {
            for (x in 0 until half) {
                var hole = false
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        if (mask[(y * 2 + dy) * size + x * 2 + dx] > 0.5f) hole = true
                    }
                }
                if (!hole) {
                    distance[y * half + x] = 0
                    queue.add(y * half + x)
                }
            }
        }
        val nearestX = IntArray(half * half)
        val nearestY = IntArray(half * half)
        for (i in distance.indices) {
            if (distance[i] == 0) {
                nearestX[i] = i % half
                nearestY[i] = i / half
            }
        }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % half
            val y = i / half
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= half || ny >= half) continue
                    val next = ny * half + nx
                    if (distance[next] < 0) {
                        distance[next] = distance[i] + 1
                        nearestX[next] = nearestX[i]
                        nearestY[next] = nearestY[i]
                        queue.add(next)
                    }
                }
            }
        }
        val relPos = LongArray(size * size)
        val direct = LongArray(size * size * 4)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val i = y * size + x
                if (mask[i] <= 0.5f) continue
                val hx = x / 2
                val hy = y / 2
                val hi = hy * half + hx
                val dist = if (distance[hi] < 0) 127 else min(127, distance[hi])
                relPos[i] = dist.toLong()
                val dx = nearestX[hi] - hx
                val dy = nearestY[hi] - hy
                val base = i * 4
                direct[base] = if (dy < 0 && kotlin.math.abs(dy) >= kotlin.math.abs(dx)) 1L else 0L
                direct[base + 1] = if (dy > 0 && kotlin.math.abs(dy) >= kotlin.math.abs(dx)) 1L else 0L
                direct[base + 2] = if (dx < 0 && kotlin.math.abs(dx) > kotlin.math.abs(dy)) 1L else 0L
                direct[base + 3] = if (dx > 0 && kotlin.math.abs(dx) > kotlin.math.abs(dy)) 1L else 0L
            }
        }
        return relPos to direct
    }

    private fun sigmoid(value: Float): Float = 1f / (1f + exp(-value))

    override fun close() {
        edgeLine.close()
        ssu.close()
        inpaintModel.close()
    }
}
