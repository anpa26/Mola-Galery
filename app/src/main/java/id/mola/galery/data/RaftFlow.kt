package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.nio.FloatBuffer
import kotlin.math.abs

class RaftFlow(context: Context) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val model = context.assets.open("raft_small.onnx").use { it.readBytes() }
        val options = OrtSession.SessionOptions()
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        options.setIntraOpNumThreads(4)
        runCatching { options.addNnapi() }
        session = environment.createSession(model, options)
    }

    fun medianMotion(first: Bitmap, second: Bitmap): Pair<Float, Float> {
        val width = first.width
        val height = first.height
        val shape = longArrayOf(1, 3, height.toLong(), width.toLong())
        val tensor1 = OnnxTensor.createTensor(environment, toBuffer(first), shape)
        val tensor2 = OnnxTensor.createTensor(environment, toBuffer(second), shape)
        try {
            val result = session.run(mapOf("frame1" to tensor1, "frame2" to tensor2))
            try {
                val flow = (result[0] as OnnxTensor).floatBuffer
                val plane = width * height
                val step = 8
                val countX = (width + step - 1) / step
                val countY = (height + step - 1) / step
                val dxs = FloatArray(countX * countY)
                val dys = FloatArray(countX * countY)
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
                if (count == 0) return 0f to 0f
                return median(dxs, count) to median(dys, count)
            } finally {
                result.close()
            }
        } finally {
            tensor1.close()
            tensor2.close()
        }
    }

    private fun toBuffer(bitmap: Bitmap): FloatBuffer {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val buffer = FloatBuffer.allocate(3 * width * height)
        val plane = width * height
        for (i in pixels.indices) {
            val pixel = pixels[i]
            buffer.put(i, ((pixel shr 16) and 0xFF).toFloat())
            buffer.put(plane + i, ((pixel shr 8) and 0xFF).toFloat())
            buffer.put(2 * plane + i, (pixel and 0xFF).toFloat())
        }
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
