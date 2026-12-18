package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs

class RaftFlow(private val context: Context) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var session: OrtSession
    private var plainCpu = false
    val tier: ModelTier? = StabilizerModel.effectiveTier(context)
    private val fileName: String
    private val pixels = IntArray(480 * 360)
    private val scratch = FloatArray(3 * 480 * 360)
    private var buffer1: FloatBuffer = ByteBuffer.allocateDirect(3 * 480 * 360 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var buffer2: FloatBuffer = ByteBuffer.allocateDirect(3 * 480 * 360 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var cachedBitmap: Bitmap? = null
    private val dxs = FloatArray(60 * 45)
    private val dys = FloatArray(60 * 45)
    init {
        fileName = when (tier) {
            ModelTier.LIGHT -> "fastflownet.onnx"
            ModelTier.BALANCED -> "neuflow.onnx"
            ModelTier.SMART -> "raft_large.onnx"
            else -> throw IllegalStateException("Stabilizer model not downloaded")
        }
        session = createOrtSession(
            context, StabilizerModel,
            StabilizerModel.file(context, fileName).absolutePath, threads = 6
        )
    }

    fun medianMotion(first: Bitmap, second: Bitmap): Pair<Float, Float> {
        val inputFirst = if (first.width == 480 && first.height == 360) first
            else Bitmap.createScaledBitmap(first, 480, 360, true)
        val inputSecond = if (second.width == 480 && second.height == 360) second
            else Bitmap.createScaledBitmap(second, 480, 360, true)
        try {
            return medianMotionInternal(inputFirst, inputSecond, first.width, first.height)
        } finally {
            if (inputFirst != first) inputFirst.recycle()
            if (inputSecond != second) inputSecond.recycle()
        }
    }

    private fun medianMotionInternal(
        first: Bitmap,
        second: Bitmap,
        originalWidth: Int,
        originalHeight: Int
    ): Pair<Float, Float> {
        val width = first.width
        val height = first.height
        val shape = longArrayOf(1, 3, height.toLong(), width.toLong())
        if (first === cachedBitmap) {
            buffer1.rewind()
            toBuffer(second, buffer2)
        } else {
            cachedBitmap = null
            toBuffer(first, buffer1)
            toBuffer(second, buffer2)
        }
        val result = try {
            runOnce(shape)
        } catch (error: ai.onnxruntime.OrtException) {
            if (plainCpu) throw error
            plainCpu = true
            runCatching { session.close() }
            session = createOrtSession(
                context, StabilizerModel,
                StabilizerModel.file(context, fileName).absolutePath, threads = 6,
                forcePlainCpu = true
            )
            buffer1.rewind()
            buffer2.rewind()
            runOnce(shape)
        }
        try {
            val flowTensor = result[0] as OnnxTensor
            val flow = flowTensor.floatBuffer
            val plane = width * height
            val step = 16
            var count = 0
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    val offset = y * width + x
                    val dx = flow.get(offset)
                    val dy = flow.get(plane + offset)
                    if (abs(dx) < 48f && abs(dy) < 48f) {
                        dxs[count] = dx
                        dys[count] = dy
                        count++
                    }
                    x += step
                }
                y += step
            }
            val motion = if (count == 0) {
                0f to 0f
            } else {
                val scaleX = originalWidth.toFloat() / width
                val scaleY = originalHeight.toFloat() / height
                median(dxs, count) * scaleX to median(dys, count) * scaleY
            }
            val swap = buffer1
            buffer1 = buffer2
            buffer2 = swap
            cachedBitmap = second
            return motion
        } finally {
            result.close()
        }
    }

    private fun runOnce(shape: LongArray): OrtSession.Result {
        val tensor1 = OnnxTensor.createTensor(environment, buffer1, shape)
        val tensor2 = OnnxTensor.createTensor(environment, buffer2, shape)
        try {
            val names = session.inputNames.toList()
            return session.run(mapOf(names[0] to tensor1, names[1] to tensor2))
        } finally {
            tensor1.close()
            tensor2.close()
        }
    }

    private fun toBuffer(bitmap: Bitmap, buffer: FloatBuffer): FloatBuffer {
        val width = bitmap.width
        val height = bitmap.height
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        for (i in pixels.indices) {
            val pixel = pixels[i]
            scratch[i] = ((pixel shr 16) and 0xFF).toFloat()
            scratch[plane + i] = ((pixel shr 8) and 0xFF).toFloat()
            scratch[2 * plane + i] = (pixel and 0xFF).toFloat()
        }
        buffer.clear()
        buffer.put(scratch, 0, 3 * plane)
        buffer.rewind()
        return buffer
    }

    private fun median(values: FloatArray, count: Int): Float {
        val sorted = values.copyOf(count).sortedArray()
        return sorted[count / 2]
    }

    fun close() {
        runCatching { session.close() }
    }
}
