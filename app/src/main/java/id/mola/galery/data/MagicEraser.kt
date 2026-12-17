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
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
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
        onProgress: (Float) -> Unit
    ): Bitmap {
        if (strokes.isEmpty()) throw IllegalStateException("Paint over what you want to erase first")
        onProgress(0.05f)
        val decoded = if (baseBitmap == null) decodeCapped(context, uri) else null
        val base = baseBitmap ?: decoded ?: throw IllegalStateException("Could not read this photo")
        currentCoroutineContext().ensureActive()
        val mapped = strokes.map { mapStroke(it, base.width, base.height, frameAspect, flip, rotation) }
        val clusters = clusterStrokes(mapped)
        val result = base.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IllegalStateException("Could not read this photo")
        var gpuDelegate: GpuDelegate? = null
        var interpreter: Interpreter? = null
        try {
            interpreter = try {
                val compat = CompatibilityList()
                if (compat.isDelegateSupportedOnThisDevice) {
                    val delegate = GpuDelegate(compat.bestOptionsForThisDevice)
                    gpuDelegate = delegate
                    Interpreter(loadModel(context), Interpreter.Options().addDelegate(delegate).setNumThreads(4))
                } else {
                    Interpreter(loadModel(context), Interpreter.Options().setNumThreads(4))
                }
            } catch (error: Throwable) {
                gpuDelegate?.close()
                gpuDelegate = null
                Interpreter(loadModel(context), Interpreter.Options().setNumThreads(4))
            }
            val active = interpreter ?: throw IllegalStateException("AI model unavailable")
            clusters.forEachIndexed { index, cluster ->
                currentCoroutineContext().ensureActive()
                val start = 0.1f + 0.85f * index / clusters.size
                onProgress(start)
                eraseCluster(active, result, cluster)
                onProgress(0.1f + 0.85f * (index + 1) / clusters.size)
            }
            onProgress(1f)
            return result
        } catch (error: CancellationException) {
            if (!result.isRecycled) result.recycle()
            throw error
        } catch (error: Throwable) {
            if (!result.isRecycled) result.recycle()
            throw error
        } finally {
            interpreter?.close()
            gpuDelegate?.close()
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

    private fun eraseCluster(interpreter: Interpreter, result: Bitmap, cluster: List<MappedStroke>) {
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
        val cropPixels = IntArray(MODEL_SIZE * MODEL_SIZE)
        crop.getPixels(cropPixels, 0, MODEL_SIZE, 0, 0, MODEL_SIZE, MODEL_SIZE)
        val maskPixels = IntArray(MODEL_SIZE * MODEL_SIZE)
        mask.getPixels(maskPixels, 0, MODEL_SIZE, 0, 0, MODEL_SIZE, MODEL_SIZE)
        val plane = MODEL_SIZE * MODEL_SIZE
        val input = ByteBuffer.allocateDirect(4 * plane * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until plane) {
            val keep = 1f - ((maskPixels[i] ushr 24) and 0xFF) / 255f
            input.putFloat(i * 4, keep - 0.5f)
            val pixel = cropPixels[i]
            input.putFloat((plane + i) * 4, (((pixel shr 16) and 0xFF) / 127.5f - 1f) * keep)
            input.putFloat((plane * 2 + i) * 4, (((pixel shr 8) and 0xFF) / 127.5f - 1f) * keep)
            input.putFloat((plane * 3 + i) * 4, ((pixel and 0xFF) / 127.5f - 1f) * keep)
        }
        val output = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder())
        interpreter.run(input, output)
        composite(result, cluster, originX, originY, side, output)
        crop.recycle()
        mask.recycle()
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
        output: ByteBuffer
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
        val plane = MODEL_SIZE * MODEL_SIZE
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
                val generatedRed = sampleOutput(output, 0, plane, modelX, modelY)
                val generatedGreen = sampleOutput(output, plane, plane, modelX, modelY)
                val generatedBlue = sampleOutput(output, plane * 2, plane, modelX, modelY)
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

    private fun sampleOutput(output: ByteBuffer, offset: Int, plane: Int, x: Float, y: Float): Float {
        val x0 = floor(x).toInt().coerceIn(0, MODEL_SIZE - 1)
        val y0 = floor(y).toInt().coerceIn(0, MODEL_SIZE - 1)
        val x1 = min(MODEL_SIZE - 1, x0 + 1)
        val y1 = min(MODEL_SIZE - 1, y0 + 1)
        val fx = x - x0
        val fy = y - y0
        fun valueAt(px: Int, py: Int) =
            (output.getFloat((offset + py * MODEL_SIZE + px) * 4) + 1f) * 127.5f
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

    private fun loadModel(context: Context): ByteBuffer {
        val descriptor = context.assets.openFd("migan_fp16.tflite")
        FileInputStream(descriptor.fileDescriptor).use { stream ->
            return stream.channel.map(
                FileChannel.MapMode.READ_ONLY,
                descriptor.startOffset,
                descriptor.declaredLength
            )
        }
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
