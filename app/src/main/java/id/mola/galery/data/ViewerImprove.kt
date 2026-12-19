package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import id.mola.galery.model.MediaItem
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

object ViewerImprove {
    private const val MODEL_FILE = "fsrcnn_x2.onnx"
    private const val MAX_INPUT_PIXELS = 720_000
    private const val BLEND = 0.85f

    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 12)
        .coerceIn(16L * 1024 * 1024, 48L * 1024 * 1024)
        .toInt()

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.width.toLong() * value.height * 4)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var plainCpu = false

    private fun key(item: MediaItem, targetLongPx: Int): String =
        "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}|$targetLongPx"

    fun get(item: MediaItem, targetLongPx: Int): Bitmap? =
        cache.get(key(item, targetLongPx))?.takeIf { !it.isRecycled }

    fun isAvailable(context: Context): Boolean =
        IndexingModel.hasFile(context, MODEL_FILE)

    suspend fun load(
        context: Context,
        item: MediaItem,
        targetLongPx: Int,
        source: Bitmap
    ): Bitmap? {
        get(item, targetLongPx)?.let { return it }
        if (!isAvailable(context)) return null
        if (source.isRecycled || source.hasAlpha()) return null
        if (source.colorSpace?.isWideGamut == true) return null
        if (Build.VERSION.SDK_INT >= 34 && source.hasGainmap()) return null
        val key = key(item, targetLongPx)
        val deferred = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()
        try {
            val bitmap = withContext(NonCancellable + Dispatchers.Default) {
                get(item, targetLongPx) ?: runCatching {
                    improve(context.applicationContext, source)
                }.getOrNull()?.also { cache.put(key, it) }
            }
            deferred.complete(bitmap)
            return bitmap
        } catch (error: Throwable) {
            deferred.complete(null)
            if (error is CancellationException) throw error
            return null
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    private fun obtainSession(context: Context, forcePlainCpu: Boolean): OrtSession {
        synchronized(this) {
            val current = session
            if (current != null && (!forcePlainCpu || plainCpu)) return current
            if (current != null) runCatching { current.close() }
            val created = createOrtSession(
                context,
                IndexingModel,
                IndexingModel.file(context, MODEL_FILE).absolutePath,
                threads = 4,
                forcePlainCpu = forcePlainCpu
            )
            session = created
            plainCpu = forcePlainCpu
            return created
        }
    }

    private fun improve(context: Context, source: Bitmap): Bitmap {
        var inputWidth = max(1, source.width / 2)
        var inputHeight = max(1, source.height / 2)
        val pixels = inputWidth.toLong() * inputHeight
        if (pixels > MAX_INPUT_PIXELS) {
            val ratio = kotlin.math.sqrt(MAX_INPUT_PIXELS.toDouble() / pixels).toFloat()
            inputWidth = max(1, (inputWidth * ratio).toInt())
            inputHeight = max(1, (inputHeight * ratio).toInt())
        }
        val small = Bitmap.createScaledBitmap(source, inputWidth, inputHeight, true)
        val smallPixels = IntArray(inputWidth * inputHeight)
        try {
            small.getPixels(smallPixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
        } finally {
            if (small != source && !small.isRecycled) small.recycle()
        }
        val values = FloatArray(inputWidth * inputHeight)
        for (index in smallPixels.indices) {
            val pixel = smallPixels[index]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            values[index] = (0.299f * red + 0.587f * green + 0.114f * blue) / 255f
        }
        val output = runModel(context, values, inputWidth, inputHeight)
        val outputWidth = inputWidth * 2
        val outputHeight = inputHeight * 2
        val sourcePixels = IntArray(source.width * source.height)
        source.getPixels(sourcePixels, 0, source.width, 0, 0, source.width, source.height)
        val resultPixels = IntArray(sourcePixels.size)
        for (y in 0 until source.height) {
            val outputY = min(outputHeight - 1, y * outputHeight / source.height)
            val sourceRow = y * source.width
            val outputRow = outputY * outputWidth
            for (x in 0 until source.width) {
                val outputX = min(outputWidth - 1, x * outputWidth / source.width)
                val pixel = sourcePixels[sourceRow + x]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                val sourceLuma = 0.299f * red + 0.587f * green + 0.114f * blue
                val improvedLuma = output[outputRow + outputX] * 255f
                val delta = ((improvedLuma - sourceLuma) * BLEND).roundToInt()
                val newRed = (red + delta).coerceIn(0, 255)
                val newGreen = (green + delta).coerceIn(0, 255)
                val newBlue = (blue + delta).coerceIn(0, 255)
                resultPixels[sourceRow + x] =
                    (pixel and (0xFF shl 24)) or (newRed shl 16) or
                        (newGreen shl 8) or newBlue
            }
        }
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        result.setPixels(resultPixels, 0, source.width, 0, 0, source.width, source.height)
        return result
    }

    private fun runModel(
        context: Context,
        values: FloatArray,
        width: Int,
        height: Int
    ): FloatArray {
        fun runOnce(activeSession: OrtSession): FloatArray {
            val buffer = ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
            buffer.asFloatBuffer().put(values)
            buffer.rewind()
            val tensor = OnnxTensor.createTensor(
                OrtEnvironment.getEnvironment(),
                buffer.asFloatBuffer(),
                longArrayOf(1, height.toLong(), width.toLong(), 1)
            )
            try {
                val result = activeSession.run(
                    mapOf(activeSession.inputNames.first() to tensor)
                )
                try {
                    val outputTensor = result[0] as OnnxTensor
                    val shape = outputTensor.info.shape
                    if (shape.size != 4 || shape[1] != 1L ||
                        shape[2] != height * 2L || shape[3] != width * 2L
                    ) {
                        throw OrtException(
                            "Unexpected viewer improve output shape " +
                                shape.joinToString("x")
                        )
                    }
                    val output = FloatArray(width * 2 * height * 2)
                    outputTensor.floatBuffer.get(output)
                    return output
                } finally {
                    result.close()
                }
            } finally {
                tensor.close()
            }
        }
        return try {
            runOnce(obtainSession(context, forcePlainCpu = false))
        } catch (error: OrtException) {
            if (plainCpu) throw error
            runOnce(obtainSession(context, forcePlainCpu = true))
        }
    }
}
