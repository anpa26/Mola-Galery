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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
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

    @Volatile
    private var cachedTier: ModelTier? = null

    @Volatile
    private var cachedPipeline: EraserPipeline? = null

    private fun obtainPipeline(context: Context): EraserPipeline {
        val tier = AiEraserModel.effectiveTier(context) ?: ModelTier.LIGHT
        synchronized(this) {
            val cached = cachedPipeline
            if (cached != null && cachedTier == tier) return cached
            cached?.close()
            val pipeline: EraserPipeline = when (tier) {
                ModelTier.ULTRA -> MatPipeline(context)
                ModelTier.SMART -> MadfPipeline(context)
                ModelTier.BALANCED -> LamaPipeline(context)
                else -> AotPipeline(context)
            }
            cachedTier = tier
            cachedPipeline = pipeline
            return pipeline
        }
    }

    private fun evictPipeline(pipeline: EraserPipeline) {
        synchronized(this) {
            if (cachedPipeline === pipeline) {
                cachedPipeline = null
                cachedTier = null
            }
        }
        pipeline.close()
    }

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
        val lighter = isMolaLighterEraserEnabled(context)
        if (!lighter && !AiEraserModel.isDownloaded(context)) {
            throw IllegalStateException(
                "Mola Eraser Feature model not downloaded yet."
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
            val pipeline: EraserPipeline = if (lighter) {
                ClassicEraserPipeline()
            } else {
                obtainPipeline(context)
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
            } catch (error: Throwable) {
                if (!lighter && error !is CancellationException) evictPipeline(pipeline)
                throw error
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
        val maskX0 = IntArray(regionWidth)
        val maskFx = FloatArray(regionWidth)
        val modelX0 = IntArray(regionWidth)
        val modelFx = FloatArray(regionWidth)
        for (x in 0 until regionWidth) {
            val imageX = regionLeft + x
            val maskX = ((imageX - originX) / side * maskSize).coerceIn(0f, maskSize - 1f)
            maskX0[x] = floor(maskX).toInt().coerceIn(0, maskSize - 1)
            maskFx[x] = maskX - maskX0[x]
            val modelX = ((imageX - originX) / side * MODEL_SIZE).coerceIn(0f, MODEL_SIZE - 1f)
            modelX0[x] = floor(modelX).toInt().coerceIn(0, MODEL_SIZE - 1)
            modelFx[x] = modelX - modelX0[x]
        }
        for (y in 0 until regionHeight) {
            val imageY = regionTop + y
            val maskY = ((imageY - originY) / side * maskSize).coerceIn(0f, maskSize - 1f)
            val maskY0 = floor(maskY).toInt().coerceIn(0, maskSize - 1)
            val maskY1 = min(maskSize - 1, maskY0 + 1)
            val maskFy = maskY - maskY0
            val modelY = ((imageY - originY) / side * MODEL_SIZE).coerceIn(0f, MODEL_SIZE - 1f)
            val modelY0 = floor(modelY).toInt().coerceIn(0, MODEL_SIZE - 1)
            val modelY1 = min(MODEL_SIZE - 1, modelY0 + 1)
            val modelFy = modelY - modelY0
            val maskRow0 = maskY0 * maskSize
            val maskRow1 = maskY1 * maskSize
            val modelRow0 = modelY0 * MODEL_SIZE
            val modelRow1 = modelY1 * MODEL_SIZE
            val rowIndex = y * regionWidth
            for (x in 0 until regionWidth) {
                val mx0 = maskX0[x]
                val mx1 = min(maskSize - 1, mx0 + 1)
                val mfx = maskFx[x]
                val alphaTop = ((featherPixels[maskRow0 + mx0] ushr 24) and 0xFF) * (1f - mfx) +
                    ((featherPixels[maskRow0 + mx1] ushr 24) and 0xFF) * mfx
                val alphaBottom = ((featherPixels[maskRow1 + mx0] ushr 24) and 0xFF) * (1f - mfx) +
                    ((featherPixels[maskRow1 + mx1] ushr 24) and 0xFF) * mfx
                val alpha = (alphaTop * (1f - maskFy) + alphaBottom * maskFy) / 255f
                if (alpha <= 0.003f) continue
                val gx0 = modelX0[x]
                val gx1 = min(MODEL_SIZE - 1, gx0 + 1)
                val gfx = modelFx[x]
                val p00 = generatedPixels[modelRow0 + gx0]
                val p10 = generatedPixels[modelRow0 + gx1]
                val p01 = generatedPixels[modelRow1 + gx0]
                val p11 = generatedPixels[modelRow1 + gx1]
                fun channel(shift: Int): Float {
                    val top = ((p00 shr shift) and 0xFF) * (1f - gfx) +
                        ((p10 shr shift) and 0xFF) * gfx
                    val bottom = ((p01 shr shift) and 0xFF) * (1f - gfx) +
                        ((p11 shr shift) and 0xFF) * gfx
                    return top * (1f - modelFy) + bottom * modelFy
                }
                val index = rowIndex + x
                val original = pixels[index]
                val red = blend((original shr 16) and 0xFF, channel(16), alpha)
                val green = blend((original shr 8) and 0xFF, channel(8), alpha)
                val blue = blend(original and 0xFF, channel(0), alpha)
                pixels[index] = ((original ushr 24) shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        result.setPixels(pixels, 0, regionWidth, regionLeft, regionTop, regionWidth, regionHeight)
        rawMask.recycle()
        small.recycle()
        featherMask.recycle()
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

private class ClassicEraserPipeline : EraserPipeline {
    private class Level(
        val width: Int,
        val height: Int,
        val red: FloatArray,
        val green: FloatArray,
        val blue: FloatArray,
        val known: BooleanArray
    )

    override suspend fun inpaint(
        crop: Bitmap,
        mask: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val width = crop.width
        val height = crop.height
        val pixels = IntArray(width * height)
        crop.getPixels(pixels, 0, width, 0, 0, width, height)
        val maskPixels = IntArray(width * height)
        mask.getPixels(maskPixels, 0, width, 0, 0, width, height)
        val levels = mutableListOf(
            Level(
                width, height,
                FloatArray(pixels.size) { ((pixels[it] shr 16) and 0xFF).toFloat() },
                FloatArray(pixels.size) { ((pixels[it] shr 8) and 0xFF).toFloat() },
                FloatArray(pixels.size) { (pixels[it] and 0xFF).toFloat() },
                BooleanArray(pixels.size) { ((maskPixels[it] shr 24) and 0xFF) < 128 }
            )
        )
        while (levels.size < 6) {
            val fine = levels.last()
            if (min(fine.width, fine.height) <= 32) break
            val coarseWidth = max(1, (fine.width + 1) / 2)
            val coarseHeight = max(1, (fine.height + 1) / 2)
            val red = FloatArray(coarseWidth * coarseHeight)
            val green = FloatArray(coarseWidth * coarseHeight)
            val blue = FloatArray(coarseWidth * coarseHeight)
            val known = BooleanArray(coarseWidth * coarseHeight)
            for (y in 0 until coarseHeight) {
                for (x in 0 until coarseWidth) {
                    var count = 0
                    var sumRed = 0f
                    var sumGreen = 0f
                    var sumBlue = 0f
                    for (dy in 0..1) {
                        for (dx in 0..1) {
                            val fineX = min(fine.width - 1, x * 2 + dx)
                            val fineY = min(fine.height - 1, y * 2 + dy)
                            val index = fineY * fine.width + fineX
                            if (!fine.known[index]) continue
                            count++
                            sumRed += fine.red[index]
                            sumGreen += fine.green[index]
                            sumBlue += fine.blue[index]
                        }
                    }
                    val index = y * coarseWidth + x
                    if (count > 0) {
                        known[index] = true
                        red[index] = sumRed / count
                        green[index] = sumGreen / count
                        blue[index] = sumBlue / count
                    }
                }
            }
            levels.add(Level(coarseWidth, coarseHeight, red, green, blue, known))
        }
        for (levelIndex in levels.lastIndex downTo 0) {
            currentCoroutineContext().ensureActive()
            val level = levels[levelIndex]
            if (levelIndex < levels.lastIndex) {
                val coarse = levels[levelIndex + 1]
                for (y in 0 until level.height) {
                    val coarseY = min(coarse.height - 1, y / 2)
                    for (x in 0 until level.width) {
                        val index = y * level.width + x
                        if (level.known[index]) continue
                        val coarseIndex = coarseY * coarse.width +
                            min(coarse.width - 1, x / 2)
                        level.red[index] = coarse.red[coarseIndex]
                        level.green[index] = coarse.green[coarseIndex]
                        level.blue[index] = coarse.blue[coarseIndex]
                    }
                }
            } else if (level.known.none { it }) {
                level.red.fill(128f)
                level.green.fill(128f)
                level.blue.fill(128f)
            }
            val iterations = when (levelIndex) {
                levels.lastIndex -> 160
                0 -> 14
                1 -> 24
                else -> 48
            }
            repeat(iterations) { iteration ->
                if (iteration % 16 == 0) currentCoroutineContext().ensureActive()
                val reverse = iteration % 2 == 1
                val yRange = if (reverse) {
                    level.height - 1 downTo 0
                } else {
                    0 until level.height
                }
                for (y in yRange) {
                    val xRange = if (reverse) {
                        level.width - 1 downTo 0
                    } else {
                        0 until level.width
                    }
                    for (x in xRange) {
                        val index = y * level.width + x
                        if (level.known[index]) continue
                        var count = 0
                        var sumRed = 0f
                        var sumGreen = 0f
                        var sumBlue = 0f
                        fun addNeighbor(neighbor: Int) {
                            count++
                            sumRed += level.red[neighbor]
                            sumGreen += level.green[neighbor]
                            sumBlue += level.blue[neighbor]
                        }
                        if (x > 0) addNeighbor(index - 1)
                        if (x + 1 < level.width) addNeighbor(index + 1)
                        if (y > 0) addNeighbor(index - level.width)
                        if (y + 1 < level.height) addNeighbor(index + level.width)
                        if (count > 0) {
                            level.red[index] = sumRed / count
                            level.green[index] = sumGreen / count
                            level.blue[index] = sumBlue / count
                        }
                    }
                }
            }
            onProgress(
                (levels.size - levelIndex).toFloat() / (levels.size + 1)
            )
        }
        val full = levels[0]
        val output = IntArray(width * height) { index ->
            (pixels[index] and 0xFF000000.toInt()) or
                (full.red[index].roundToInt().coerceIn(0, 255) shl 16) or
                (full.green[index].roundToInt().coerceIn(0, 255) shl 8) or
                full.blue[index].roundToInt().coerceIn(0, 255)
        }
        onProgress(1f)
        return Bitmap.createBitmap(output, width, height, Bitmap.Config.ARGB_8888)
    }
}

private class OrtInpaintSession(
    private val context: Context,
    private val fileName: String,
    forcePlainCpu: Boolean = false
) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var plainCpu = forcePlainCpu
    private var session: OrtSession = createOrtSession(
        context, AiEraserModel,
        AiEraserModel.file(context, fileName).absolutePath, threads = 6,
        forcePlainCpu = forcePlainCpu
    )

    fun run(inputs: Map<String, Pair<FloatBuffer, LongArray>>): List<FloatBuffer> {
        val outputs = try {
            runOnce(inputs)
        } catch (error: ai.onnxruntime.OrtException) {
            if (plainCpu) throw error
            switchToPlainCpu()
            inputs.values.forEach { it.first.rewind() }
            runOnce(inputs)
        }
        if (!hasNonFinite(outputs)) return outputs
        if (plainCpu) {
            sanitize(outputs)
            return outputs
        }
        switchToPlainCpu()
        inputs.values.forEach { it.first.rewind() }
        val retryOutputs = runOnce(inputs)
        if (hasNonFinite(retryOutputs)) sanitize(retryOutputs)
        return retryOutputs
    }

    private fun switchToPlainCpu() {
        plainCpu = true
        runCatching { session.close() }
        session = createOrtSession(
            context, AiEraserModel,
            AiEraserModel.file(context, fileName).absolutePath, threads = 6,
            forcePlainCpu = true
        )
    }

    private fun hasNonFinite(outputs: List<FloatBuffer>): Boolean {
        for (buffer in outputs) {
            val duplicate = buffer.duplicate()
            duplicate.rewind()
            while (duplicate.hasRemaining()) {
                if (!duplicate.get().isFinite()) return true
            }
        }
        return false
    }

    private fun sanitize(outputs: List<FloatBuffer>) {
        for (buffer in outputs) {
            for (index in 0 until buffer.capacity()) {
                val value = buffer.get(index)
                if (!value.isFinite()) {
                    buffer.put(index, if (value == Float.POSITIVE_INFINITY) 1f else 0f)
                }
            }
            buffer.rewind()
        }
    }

    private fun runOnce(inputs: Map<String, Pair<FloatBuffer, LongArray>>): List<FloatBuffer> {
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


    fun close() {
        runCatching { session.close() }
    }
}

private fun directFloatBuffer(capacity: Int): FloatBuffer =
    ByteBuffer.allocateDirect(capacity * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

private fun bitmapToChw(bitmap: Bitmap, scale: Float, offset: Float): FloatBuffer {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val plane = width * height
    val values = FloatArray(3 * plane)
    for (i in pixels.indices) {
        val pixel = pixels[i]
        values[i] = ((pixel shr 16) and 0xFF) * scale + offset
        values[plane + i] = ((pixel shr 8) and 0xFF) * scale + offset
        values[2 * plane + i] = (pixel and 0xFF) * scale + offset
    }
    val buffer = directFloatBuffer(values.size)
    buffer.put(values)
    buffer.rewind()
    return buffer
}

private fun maskToBuffer(mask: Bitmap, invert: Boolean): FloatBuffer {
    val width = mask.width
    val height = mask.height
    val pixels = IntArray(width * height)
    mask.getPixels(pixels, 0, width, 0, 0, width, height)
    val values = FloatArray(width * height)
    for (i in pixels.indices) {
        val hole = if (((pixels[i] ushr 24) and 0xFF) > 127) 1f else 0f
        values[i] = if (invert) 1f - hole else hole
    }
    val buffer = directFloatBuffer(values.size)
    buffer.put(values)
    buffer.rewind()
    return buffer
}

private fun chwToBitmap(
    buffer: FloatBuffer,
    size: Int,
    scale: Float,
    offset: Float,
    fallback: Bitmap? = null
): Bitmap {
    val plane = size * size
    val values = FloatArray(3 * plane)
    buffer.rewind()
    buffer.get(values)
    val fallbackPixels = fallback?.let {
        IntArray(plane).also { pixels ->
            it.getPixels(pixels, 0, size, 0, 0, size, size)
        }
    }
    fun channel(value: Float, fallbackValue: Int): Int {
        val scaled = value * scale + offset
        return if (scaled.isNaN()) fallbackValue else scaled.coerceIn(0f, 255f).roundToInt()
    }
    val pixels = IntArray(plane)
    for (i in 0 until plane) {
        val fallbackPixel = fallbackPixels?.get(i) ?: 0
        val red = channel(values[i], (fallbackPixel shr 16) and 0xFF)
        val green = channel(values[plane + i], (fallbackPixel shr 8) and 0xFF)
        val blue = channel(values[2 * plane + i], fallbackPixel and 0xFF)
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
        return chwToBitmap(output, size, 255f, 0f, crop)
    }

    override fun close() = model.close()
}

private class MadfPipeline(context: Context) : EraserPipeline {
    private val model = OrtInpaintSession(context, "madf.onnx")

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
        return chwToBitmap(output, size, 255f, 0f, crop)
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
        return chwToBitmap(output, size, 1f, 0f, crop)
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
        return chwToBitmap(output, size, 127.5f, 127.5f, crop)
    }

    override fun close() = model.close()
}
