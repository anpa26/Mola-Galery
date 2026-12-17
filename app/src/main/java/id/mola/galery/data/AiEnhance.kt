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
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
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

    suspend fun enhance(
        context: Context,
        uri: Uri,
        outScale: Int,
        denoise: Float,
        onProgress: (Float) -> Unit
    ): Bitmap {
        if (!FeatureModel.isDownloaded(context)) {
            throw IllegalStateException(
                "Mola Galery Feature model not downloaded yet."
            )
        }
        val source = decodeCapped(context, uri, outScale)
        val prepared = denoiseBlend(source, denoise.coerceIn(0f, 100f) / 100f)
        val enhanced = if (FeatureModel.hasFile(context, "realesrgan_x4plus_fp16.onnx")) {
            runCatching { runOnnxModel(context, prepared, onProgress) }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    if (FeatureModel.hasFile(context, "realesr_general_x4v3.tflite")) {
                        runModel(context, prepared, onProgress)
                    } else {
                        throw error
                    }
                }
        } else {
            runModel(context, prepared, onProgress)
        }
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

    private suspend fun runModel(
        context: Context,
        source: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val model = loadModel(context)
        var gpuDelegate: GpuDelegate? = null
        var interpreter: Interpreter? = null
        try {
            interpreter = try {
                val compat = CompatibilityList()
                if (compat.isDelegateSupportedOnThisDevice) {
                    val delegate = GpuDelegate(compat.bestOptionsForThisDevice)
                    gpuDelegate = delegate
                    Interpreter(
                        model,
                        Interpreter.Options().addDelegate(delegate).setNumThreads(4)
                    )
                } else {
                    Interpreter(model, Interpreter.Options().setNumThreads(4))
                }
            } catch (error: Throwable) {
                gpuDelegate?.close()
                gpuDelegate = null
                Interpreter(model, Interpreter.Options().setNumThreads(4))
            }
            val active = interpreter ?: throw IllegalStateException("AI model unavailable")
            val inputShape = active.getInputTensor(0).shape()
            val tileSize = if (inputShape.size >= 3 && inputShape[1] > 0) inputShape[1] else TILE
            if (inputShape.any { it <= 0 }) {
                active.resizeInput(0, intArrayOf(1, tileSize, tileSize, 3))
                active.allocateTensors()
            }
            val step = tileSize - OVERLAP * 2
            val tilesX = max(1, ceil(source.width.toFloat() / step).toInt())
            val tilesY = max(1, ceil(source.height.toFloat() / step).toInt())
            val totalTiles = tilesX * tilesY
            val sourcePixels = IntArray(source.width * source.height)
            source.getPixels(sourcePixels, 0, source.width, 0, 0, source.width, source.height)
            val outWidth = source.width * SCALE
            val outHeight = source.height * SCALE
            val outPixels = IntArray(outWidth * outHeight)
            val input = ByteBuffer.allocateDirect(tileSize * tileSize * 3 * 4)
                .order(ByteOrder.nativeOrder())
            val output = ByteBuffer.allocateDirect(tileSize * SCALE * tileSize * SCALE * 3 * 4)
                .order(ByteOrder.nativeOrder())
            var done = 0
            for (tileY in 0 until tilesY) {
                for (tileX in 0 until tilesX) {
                    currentCoroutineContext().ensureActive()
                    val startX = tileX * step - OVERLAP
                    val startY = tileY * step - OVERLAP
                    input.rewind()
                    for (y in 0 until tileSize) {
                        val sourceY = (startY + y).coerceIn(0, source.height - 1)
                        for (x in 0 until tileSize) {
                            val sourceX = (startX + x).coerceIn(0, source.width - 1)
                            val pixel = sourcePixels[sourceY * source.width + sourceX]
                            input.putFloat(((pixel shr 16) and 0xFF) / 255f)
                            input.putFloat(((pixel shr 8) and 0xFF) / 255f)
                            input.putFloat((pixel and 0xFF) / 255f)
                        }
                    }
                    output.rewind()
                    active.run(input, output)
                    output.rewind()
                    val validX = tileX * step
                    val validY = tileY * step
                    val validWidth = min(step, source.width - validX)
                    val validHeight = min(step, source.height - validY)
                    val outTile = tileSize * SCALE
                    for (y in 0 until validHeight * SCALE) {
                        val tileRow = (OVERLAP * SCALE + y) * outTile
                        val outRow = (validY * SCALE + y) * outWidth + validX * SCALE
                        for (x in 0 until validWidth * SCALE) {
                            val index = tileRow + OVERLAP * SCALE + x
                            val plane = outTile * outTile
                            val red = (output.getFloat(index * 4) * 255f).roundToInt().coerceIn(0, 255)
                            val green = (output.getFloat((plane + index) * 4) * 255f).roundToInt().coerceIn(0, 255)
                            val blue = (output.getFloat((plane * 2 + index) * 4) * 255f).roundToInt().coerceIn(0, 255)
                            outPixels[outRow + x] =
                                (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                        }
                    }
                    done++
                    onProgress(done.toFloat() / totalTiles)
                }
            }
            val result = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
            result.setPixels(outPixels, 0, outWidth, 0, 0, outWidth, outHeight)
            return result
        } catch (error: CancellationException) {
            throw error
        } finally {
            interpreter?.close()
            gpuDelegate?.close()
        }
    }

    private suspend fun runOnnxModel(
        context: Context,
        source: Bitmap,
        onProgress: (Float) -> Unit
    ): Bitmap {
        val environment = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions()
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        options.setIntraOpNumThreads(4)
        runCatching { options.addNnapi() }
        val session = environment.createSession(
            FeatureModel.file(context, "realesrgan_x4plus_fp16.onnx").readBytes(), options
        )
        try {
            val tileSize = 128
            val step = tileSize - OVERLAP * 2
            val tilesX = max(1, ceil(source.width.toFloat() / step).toInt())
            val tilesY = max(1, ceil(source.height.toFloat() / step).toInt())
            val totalTiles = tilesX * tilesY
            val sourcePixels = IntArray(source.width * source.height)
            source.getPixels(sourcePixels, 0, source.width, 0, 0, source.width, source.height)
            val outWidth = source.width * SCALE
            val outHeight = source.height * SCALE
            val outPixels = IntArray(outWidth * outHeight)
            var done = 0
            for (tileY in 0 until tilesY) {
                for (tileX in 0 until tilesX) {
                    currentCoroutineContext().ensureActive()
                    val startX = tileX * step - OVERLAP
                    val startY = tileY * step - OVERLAP
                    val plane = tileSize * tileSize
                    val buffer = FloatBuffer.allocate(3 * plane)
                    for (y in 0 until tileSize) {
                        val sourceY = (startY + y).coerceIn(0, source.height - 1)
                        for (x in 0 until tileSize) {
                            val sourceX = (startX + x).coerceIn(0, source.width - 1)
                            val pixel = sourcePixels[sourceY * source.width + sourceX]
                            val index = y * tileSize + x
                            buffer.put(index, ((pixel shr 16) and 0xFF) / 255f)
                            buffer.put(plane + index, ((pixel shr 8) and 0xFF) / 255f)
                            buffer.put(2 * plane + index, (pixel and 0xFF) / 255f)
                        }
                    }
                    buffer.rewind()
                    val tensor = OnnxTensor.createTensor(
                        environment, buffer,
                        longArrayOf(1, 3, tileSize.toLong(), tileSize.toLong())
                    )
                    try {
                        val result = session.run(mapOf("input" to tensor))
                        try {
                            val output = (result[0] as OnnxTensor).floatBuffer
                            val outTile = tileSize * SCALE
                            val outPlane = outTile * outTile
                            val validX = tileX * step
                            val validY = tileY * step
                            val validWidth = min(step, source.width - validX)
                            val validHeight = min(step, source.height - validY)
                            for (y in 0 until validHeight * SCALE) {
                                val tileRow = (OVERLAP * SCALE + y) * outTile
                                val outRow = (validY * SCALE + y) * outWidth + validX * SCALE
                                for (x in 0 until validWidth * SCALE) {
                                    val index = tileRow + OVERLAP * SCALE + x
                                    val red = (output.get(index) * 255f).roundToInt().coerceIn(0, 255)
                                    val green = (output.get(outPlane + index) * 255f).roundToInt().coerceIn(0, 255)
                                    val blue = (output.get(outPlane * 2 + index) * 255f).roundToInt().coerceIn(0, 255)
                                    outPixels[outRow + x] =
                                        (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                                }
                            }
                        } finally {
                            result.close()
                        }
                    } finally {
                        tensor.close()
                    }
                    done++
                    onProgress(done.toFloat() / totalTiles)
                }
            }
            val resultBitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
            resultBitmap.setPixels(outPixels, 0, outWidth, 0, 0, outWidth, outHeight)
            return resultBitmap
        } finally {
            session.close()
        }
    }

    private fun loadModel(context: Context): ByteBuffer {
        val modelFile = FeatureModel.file(context, "realesr_general_x4v3.tflite")
        FileInputStream(modelFile).use { stream ->
            return stream.channel.map(
                FileChannel.MapMode.READ_ONLY,
                0L,
                modelFile.length()
            )
        }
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
