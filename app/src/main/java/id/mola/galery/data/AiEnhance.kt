package id.mola.galery.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object AiEnhance {
    private const val TILE = 128
    private const val OVERLAP = 16
    private const val SCALE = 4

    private class CachedSession(
        val fileName: String,
        var session: OrtSession,
        var plainCpu: Boolean = false
    )

    @Volatile
    private var cachedSession: CachedSession? = null

    private fun obtainSession(
        context: Context,
        fileName: String,
        modelPath: String,
        pack: OptionalModelPack = FeatureModel
    ): CachedSession {
        synchronized(this) {
            val cached = cachedSession
            if (cached != null && cached.fileName == fileName) return cached
            cached?.let { runCatching { it.session.close() } }
            val created = CachedSession(
                fileName,
                createOrtSession(context, pack, modelPath, threads = 6)
            )
            cachedSession = created
            return created
        }
    }

    suspend fun enhance(
        context: Context,
        uri: Uri,
        outScale: Int,
        denoise: Float,
        onProgress: (Float) -> Unit
    ): Bitmap {
        if (!FeatureModel.isDownloaded(context)) {
            throw IllegalStateException(
                "Mola Enhance Feature model not downloaded yet."
            )
        }
        val source = decodeCapped(context, uri, outScale)
        val prepared = denoiseBlend(source, denoise.coerceIn(0f, 100f) / 100f)
        val enhanced = runOnnxModel(context, prepared, onProgress)
        val finalBitmap = if (outScale == 2) {
            Bitmap.createScaledBitmap(enhanced, enhanced.width / 2, enhanced.height / 2, true)
                .also { if (it != enhanced && !enhanced.isRecycled) enhanced.recycle() }
        } else {
            enhanced
        }
        if (prepared != source && !prepared.isRecycled) prepared.recycle()
        if (!source.isRecycled) source.recycle()
        return finalBitmap
    }

    private val maxZoomMutex = Mutex()
    private val maxZoomGeneration = java.util.concurrent.atomic.AtomicInteger(0)

    suspend fun improveMaxZoom(context: Context, source: Bitmap): Bitmap? {
        if (!IndexingModel.hasPulse(context)) return null
        if (source.isRecycled || source.hasAlpha()) return null
        if (source.width < 32 || source.height < 32) return null
        val generation = maxZoomGeneration.incrementAndGet()
        return maxZoomMutex.withLock {
            if (generation != maxZoomGeneration.get()) return@withLock null
            val longSide = max(source.width, source.height)
            val inputScale = min(0.5f, 640f / longSide)
            val inputWidth = max(1, (source.width * inputScale).roundToInt())
            val inputHeight = max(1, (source.height * inputScale).roundToInt())
            val input = if (inputWidth == source.width && inputHeight == source.height) {
                source
            } else {
                Bitmap.createScaledBitmap(source, inputWidth, inputHeight, true)
            }
            try {
                val enhanced = runOnnxModel(
                    context,
                    input,
                    "pulse.onnx",
                    IndexingModel.file(context, "pulse.onnx").absolutePath,
                    IndexingModel,
                    scale = 2
                ) { }
                try {
                    val base = Bitmap.createScaledBitmap(
                        source, enhanced.width, enhanced.height, true
                    )
                    try {
                        val result = Bitmap.createBitmap(
                            enhanced.width, enhanced.height, Bitmap.Config.ARGB_8888
                        )
                        val canvas = Canvas(result)
                        canvas.drawBitmap(base, 0f, 0f, null)
                        canvas.drawBitmap(
                            enhanced, 0f, 0f,
                            Paint().apply { alpha = 20 }
                        )
                        result
                    } finally {
                        if (!base.isRecycled) base.recycle()
                    }
                } finally {
                    if (!enhanced.isRecycled) enhanced.recycle()
                }
            } finally {
                if (input != source && !input.isRecycled) input.recycle()
            }
        }
    }

    private fun decodeCapped(context: Context, uri: Uri, outScale: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val maxSide = if (outScale == 4) 1280 else 1920
        val maxPixels = if (outScale == 4) 1_400_000 else 2_600_000
        var sample = 1
        while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide ||
            (bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > maxPixels
        ) {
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
        }
        if (!matrix.isIdentity) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        val longest = max(bitmap.width, bitmap.height)
        if (longest > maxSide) {
            val ratio = maxSide.toFloat() / longest
            bitmap = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
                (bitmap.height * ratio).roundToInt().coerceAtLeast(1),
                true
            )
        }
        return bitmap
    }

    private fun denoiseBlend(source: Bitmap, amount: Float): Bitmap {
        if (amount <= 0.01f) return source
        val smallWidth = max(1, source.width / 4)
        val smallHeight = max(1, source.height / 4)
        val blurred = Bitmap.createScaledBitmap(
            Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true),
            source.width, source.height, true
        )
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawBitmap(source, 0f, 0f, null)
        val paint = Paint().apply { alpha = (amount * 0.55f * 255).roundToInt() }
        canvas.drawBitmap(blurred, 0f, 0f, paint)
        return result
    }

    private suspend fun runOnnxModel(
        context: Context,
        source: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val fileName = when (FeatureModel.effectiveTier(context)) {
            ModelTier.LIGHT -> "span.onnx"
            ModelTier.BALANCED -> "compact.onnx"
            else -> "omnisr.onnx"
        }
        return runOnnxModel(
            context, source, fileName,
            FeatureModel.file(context, fileName).absolutePath,
            FeatureModel, onProgress = onProgress
        )
    }

    private suspend fun runOnnxModel(
        context: Context,
        source: Bitmap,
        fileName: String,
        modelPath: String,
        pack: OptionalModelPack,
        scale: Int = SCALE,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val environment = OrtEnvironment.getEnvironment()
        val cached = obtainSession(context, fileName, modelPath, pack)
        var session = cached.session
        var plainCpu = cached.plainCpu
        try {
            val inputInfo = session.inputInfo.values.first().info as ai.onnxruntime.TensorInfo
            val fp16 = inputInfo.type == ai.onnxruntime.OnnxJavaType.FLOAT16
            val fixedTile = inputInfo.shape.getOrNull(2)?.toInt() ?: 0
            val tileSize = if (fixedTile > OVERLAP * 2) fixedTile else TILE
            val step = tileSize - OVERLAP * 2
            val tilesX = max(1, ceil(source.width.toFloat() / step).toInt())
            val tilesY = max(1, ceil(source.height.toFloat() / step).toInt())
            val totalTiles = tilesX * tilesY
            val sourcePixels = IntArray(source.width * source.height)
            source.getPixels(sourcePixels, 0, source.width, 0, 0, source.width, source.height)
            val outWidth = source.width * scale
            val outHeight = source.height * scale
            val outPixels = IntArray(outWidth * outHeight)
            val plane = tileSize * tileSize
            val values = FloatArray(3 * plane)
            val tileOutput = FloatArray(3 * tileSize * scale * tileSize * scale)
            val inputBuffer = ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
            var done = 0
            for (tileY in 0 until tilesY) {
                for (tileX in 0 until tilesX) {
                    currentCoroutineContext().ensureActive()
                    val startX = tileX * step - OVERLAP
                    val startY = tileY * step - OVERLAP
                    for (y in 0 until tileSize) {
                        val sourceY = (startY + y).coerceIn(0, source.height - 1)
                        for (x in 0 until tileSize) {
                            val sourceX = (startX + x).coerceIn(0, source.width - 1)
                            val pixel = sourcePixels[sourceY * source.width + sourceX]
                            val index = y * tileSize + x
                            values[index] = ((pixel shr 16) and 0xFF) / 255f
                            values[plane + index] = ((pixel shr 8) and 0xFF) / 255f
                            values[2 * plane + index] = (pixel and 0xFF) / 255f
                        }
                    }
                    fun runTile(): FloatArray {
                        val shape = longArrayOf(1, 3, tileSize.toLong(), tileSize.toLong())
                        val tensor = if (fp16) {
                            inputBuffer.clear()
                            for (value in values) inputBuffer.putShort(floatToHalf(value).toShort())
                            inputBuffer.flip()
                            OnnxTensor.createTensor(
                                environment, inputBuffer, shape,
                                ai.onnxruntime.OnnxJavaType.FLOAT16
                            )
                        } else {
                            inputBuffer.clear()
                            inputBuffer.asFloatBuffer().put(values)
                            inputBuffer.rewind()
                            OnnxTensor.createTensor(
                                environment, inputBuffer.asFloatBuffer(), shape
                            )
                        }
                        try {
                            val result = session.run(mapOf(session.inputNames.first() to tensor))
                            try {
                                val outputTensor = result[0] as OnnxTensor
                                val outShape = outputTensor.info.shape
                                val outTile = tileSize * scale
                                if (outShape.size == 4 &&
                                    (outShape[1] != 3L || outShape[2] != outTile.toLong() ||
                                        outShape[3] != outTile.toLong())
                                ) {
                                    throw ai.onnxruntime.OrtException(
                                        "Unexpected Enhance output shape " +
                                            outShape.joinToString("x")
                                    )
                                }
                                if (fp16) {
                                    val buffer = outputTensor.byteBuffer
                                        .order(ByteOrder.nativeOrder())
                                    for (i in tileOutput.indices) {
                                        tileOutput[i] =
                                            halfToFloat(buffer.getShort(i * 2).toInt() and 0xFFFF)
                                    }
                                } else {
                                    outputTensor.floatBuffer.get(tileOutput)
                                }
                                return tileOutput
                            } finally {
                                result.close()
                            }
                        } finally {
                            tensor.close()
                        }
                    }
                    val output = try {
                        runTile()
                    } catch (error: ai.onnxruntime.OrtException) {
                        if (plainCpu) throw error
                        plainCpu = true
                        runCatching { session.close() }
                        session = createOrtSession(
                            context, pack, modelPath,
                            threads = 6,
                            forcePlainCpu = true
                        )
                        cached.session = session
                        cached.plainCpu = true
                        runTile()
                    }
                    val outTile = tileSize * scale
                    val outPlane = outTile * outTile
                    val validX = tileX * step
                    val validY = tileY * step
                    val validWidth = min(step, source.width - validX)
                    val validHeight = min(step, source.height - validY)
                    for (y in 0 until validHeight * scale) {
                        val tileRow = (OVERLAP * scale + y) * outTile
                        val outRow = (validY * scale + y) * outWidth + validX * scale
                        for (x in 0 until validWidth * scale) {
                            val index = tileRow + OVERLAP * scale + x
                            val red = (output[index] * 255f).roundToInt().coerceIn(0, 255)
                            val green = (output[outPlane + index] * 255f)
                                .roundToInt().coerceIn(0, 255)
                            val blue = (output[outPlane * 2 + index] * 255f)
                                .roundToInt().coerceIn(0, 255)
                            outPixels[outRow + x] =
                                (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                        }
                    }
                    done++
                    onProgress(done.toFloat() / totalTiles)
                }
            }
            val resultBitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
            resultBitmap.setPixels(outPixels, 0, outWidth, 0, 0, outWidth, outHeight)
            return resultBitmap
        } catch (error: Throwable) {
            if (error !is CancellationException) {
                synchronized(this) {
                    if (cachedSession === cached) cachedSession = null
                }
                runCatching { session.close() }
            }
            throw error
        }
    }

    private fun floatToHalf(value: Float): Int {
        val bits = value.toRawBits()
        val sign = (bits shr 16) and 0x8000
        val exponent = ((bits shr 23) and 0xFF) - 112
        val fraction = bits and 0x7FFFFF
        return when {
            exponent >= 31 -> sign or 0x7C00
            exponent <= 0 -> {
                if (exponent < -10) sign
                else sign or ((fraction or 0x800000) shr (14 - exponent))
            }
            else -> sign or (exponent shl 10) or (fraction shr 13)
        }
    }

    private fun halfToFloat(half: Int): Float {
        val sign = (half shr 15) and 1
        val exponent = (half shr 10) and 0x1F
        val fraction = half and 0x3FF
        val value = when {
            exponent == 0 -> fraction / 1024f * 0.00006097555f
            exponent == 31 -> if (fraction == 0) Float.POSITIVE_INFINITY else Float.NaN
            else -> {
                var result = 1f + fraction / 1024f
                var power = exponent - 15
                while (power > 0) {
                    result *= 2f
                    power--
                }
                while (power < 0) {
                    result /= 2f
                    power++
                }
                result
            }
        }
        return if (sign == 1) -value else value
    }

    fun saveBitmap(context: Context, bitmap: Bitmap): Uri {
        val name = "Enhance_" +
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
        ) ?: throw IllegalStateException("Could not save enhanced photo")
        context.contentResolver.openOutputStream(uri)?.use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)
        } ?: throw IllegalStateException("Could not save enhanced photo")
        if (Build.VERSION.SDK_INT >= 29) {
            val finalValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, finalValues, null, null)
        }
        return uri
    }
}
