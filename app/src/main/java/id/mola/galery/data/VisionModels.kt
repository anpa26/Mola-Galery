package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class DetectedFace(
    val box: RectF,
    val score: Float,
    val landmarks: FloatArray? = null
)

data class DetectedPet(
    val box: RectF,
    val score: Float,
    val dog: Boolean,
    val classId: Int = if (dog) 17 else 16
)

data class DetectedObject(val box: RectF, val score: Float, val classId: Int)

private fun bitmapToNchw(bitmap: Bitmap): FloatBuffer {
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

private fun ortSession(context: Context, asset: String): OrtSession {
    val model = FeatureModel.file(context, asset).readBytes()
    val options = OrtSession.SessionOptions()
    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    options.setIntraOpNumThreads(2)
    return OrtEnvironment.getEnvironment().createSession(model, options)
}

class YuNetFaceDetector(context: Context) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = ortSession(context, "yunet_face.onnx")

    fun detect(source: Bitmap, minScore: Float = 0.55f): List<DetectedFace> {
        val size = 640
        val scale = min(size.toFloat() / source.width, size.toFloat() / source.height)
        val scaledWidth = max(1, (source.width * scale).toInt())
        val scaledHeight = max(1, (source.height * scale).toInt())
        val padX = (size - scaledWidth) / 2f
        val padY = (size - scaledHeight) / 2f
        val canvasBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(android.graphics.Color.BLACK)
            val scaled = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
            canvas.drawBitmap(scaled, padX, padY, Paint(Paint.FILTER_BITMAP_FLAG))
            if (scaled != source) scaled.recycle()
            val tensor = OnnxTensor.createTensor(
                environment, bitmapToNchw(canvasBitmap),
                longArrayOf(1, 3, size.toLong(), size.toLong())
            )
            try {
                val result = session.run(mapOf("input" to tensor))
                try {
                    val faces = mutableListOf<DetectedFace>()
                    val strides = intArrayOf(8, 16, 32)
                    for (level in 0..2) {
                        val stride = strides[level]
                        val cols = size / stride
                        val cls = (result[level] as OnnxTensor).floatBuffer
                        val obj = (result[3 + level] as OnnxTensor).floatBuffer
                        val bbox = (result[6 + level] as OnnxTensor).floatBuffer
                        val kps = (result[9 + level] as OnnxTensor).floatBuffer
                        val count = cols * cols
                        for (i in 0 until count) {
                            val score = sqrt(
                                max(0f, cls.get(i)) * max(0f, obj.get(i))
                            )
                            if (score < minScore) continue
                            val row = i / cols
                            val col = i % cols
                            val cx = (col + bbox.get(i * 4)) * stride
                            val cy = (row + bbox.get(i * 4 + 1)) * stride
                            val w = exp(bbox.get(i * 4 + 2).coerceIn(-4f, 4f)) * stride
                            val h = exp(bbox.get(i * 4 + 3).coerceIn(-4f, 4f)) * stride
                            val landmarks = FloatArray(10)
                            for (k in 0 until 5) {
                                landmarks[k * 2] =
                                    ((col + kps.get(i * 10 + k * 2)) * stride - padX) / scale
                                landmarks[k * 2 + 1] =
                                    ((row + kps.get(i * 10 + k * 2 + 1)) * stride - padY) / scale
                            }
                            val box = RectF(
                                (cx - w / 2f - padX) / scale,
                                (cy - h / 2f - padY) / scale,
                                (cx + w / 2f - padX) / scale,
                                (cy + h / 2f - padY) / scale
                            )
                            if (box.width() >= 12f && box.height() >= 12f) {
                                faces += DetectedFace(box, score, landmarks)
                            }
                        }
                    }
                    return nonMaxSuppression(faces)
                } finally {
                    result.close()
                }
            } finally {
                tensor.close()
            }
        } finally {
            canvasBitmap.recycle()
        }
    }

    fun close() {
        runCatching { session.close() }
    }
}

private fun iou(a: RectF, b: RectF): Float {
    val left = max(a.left, b.left)
    val top = max(a.top, b.top)
    val right = min(a.right, b.right)
    val bottom = min(a.bottom, b.bottom)
    if (right <= left || bottom <= top) return 0f
    val intersection = (right - left) * (bottom - top)
    val union = a.width() * a.height() + b.width() * b.height() - intersection
    return if (union > 0f) intersection / union else 0f
}

private fun nonMaxSuppression(faces: List<DetectedFace>): List<DetectedFace> {
    val sorted = faces.sortedByDescending { it.score }.toMutableList()
    val kept = mutableListOf<DetectedFace>()
    while (sorted.isNotEmpty()) {
        val best = sorted.removeAt(0)
        kept += best
        sorted.removeAll { iou(best.box, it.box) > 0.3f }
    }
    return kept
}

class SFaceEmbedder(context: Context) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = ortSession(context, "sface_int8.onnx")

    fun embed(source: Bitmap, face: DetectedFace): FloatArray? {
        val aligned = alignFace(source, face) ?: return null
        try {
            val tensor = OnnxTensor.createTensor(
                environment, bitmapToNchw(aligned), longArrayOf(1, 3, 112, 112)
            )
            try {
                val result = session.run(mapOf("data" to tensor))
                try {
                    val buffer = (result[0] as OnnxTensor).floatBuffer
                    val embedding = FloatArray(128) { buffer.get(it) }
                    var norm = 0f
                    for (value in embedding) norm += value * value
                    norm = sqrt(norm)
                    if (norm <= 0f || norm.isNaN()) return null
                    for (i in embedding.indices) embedding[i] /= norm
                    return embedding
                } finally {
                    result.close()
                }
            } finally {
                tensor.close()
            }
        } finally {
            aligned.recycle()
        }
    }

    fun close() {
        runCatching { session.close() }
    }
}

private val FACE_TEMPLATE = floatArrayOf(
    38.2946f, 51.6963f,
    73.5318f, 51.5014f,
    56.0252f, 71.7366f,
    41.5493f, 92.3655f,
    70.7299f, 92.2041f
)

private fun alignFace(source: Bitmap, face: DetectedFace): Bitmap? {
    val landmarks = face.landmarks
    val output = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawColor(android.graphics.Color.BLACK)
    if (landmarks == null || landmarks.size < 10) {
        val box = RectF(face.box)
        val expandX = box.width() * 0.25f
        val expandY = box.height() * 0.25f
        box.inset(-expandX, -expandY)
        val left = max(0, box.left.toInt())
        val top = max(0, box.top.toInt())
        val right = min(source.width, box.right.toInt())
        val bottom = min(source.height, box.bottom.toInt())
        if (right - left < 16 || bottom - top < 16) {
            output.recycle()
            return null
        }
        val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
        val scaled = Bitmap.createScaledBitmap(crop, 112, 112, true)
        canvas.drawBitmap(scaled, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        if (scaled != crop) scaled.recycle()
        crop.recycle()
        return output
    }
    var meanSrcX = 0f
    var meanSrcY = 0f
    var meanDstX = 0f
    var meanDstY = 0f
    for (i in 0 until 5) {
        meanSrcX += landmarks[i * 2]
        meanSrcY += landmarks[i * 2 + 1]
        meanDstX += FACE_TEMPLATE[i * 2]
        meanDstY += FACE_TEMPLATE[i * 2 + 1]
    }
    meanSrcX /= 5f; meanSrcY /= 5f; meanDstX /= 5f; meanDstY /= 5f
    var numerator = 0f
    var denominator = 0f
    for (i in 0 until 5) {
        val sx = landmarks[i * 2] - meanSrcX
        val sy = landmarks[i * 2 + 1] - meanSrcY
        val dx = FACE_TEMPLATE[i * 2] - meanDstX
        val dy = FACE_TEMPLATE[i * 2 + 1] - meanDstY
        numerator += sx * dx + sy * dy
        denominator += sx * sx + sy * sy
    }
    if (denominator <= 0f) {
        output.recycle()
        return null
    }
    var cross = 0f
    for (i in 0 until 5) {
        val sx = landmarks[i * 2] - meanSrcX
        val sy = landmarks[i * 2 + 1] - meanSrcY
        val dx = FACE_TEMPLATE[i * 2] - meanDstX
        val dy = FACE_TEMPLATE[i * 2 + 1] - meanDstY
        cross += sx * dy - sy * dx
    }
    val a = numerator / denominator
    val b = cross / denominator
    val matrix = Matrix()
    matrix.setValues(
        floatArrayOf(
            a, -b, meanDstX - a * meanSrcX + b * meanSrcY,
            b, a, meanDstY - b * meanSrcX - a * meanSrcY,
            0f, 0f, 1f
        )
    )
    canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    return output
}

class EfficientDetPets(context: Context) {
    private val interpreter: Interpreter

    init {
        val model = FeatureModel.file(context, "efficientdet_lite0.tflite").readBytes()
        val buffer = ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder())
        buffer.put(model)
        buffer.rewind()
        val options = Interpreter.Options().setNumThreads(2)
        interpreter = Interpreter(buffer, options)
    }

    fun detect(source: Bitmap): List<DetectedPet> =
        detectObjects(source).filter { it.classId in 15..24 }.map {
            DetectedPet(it.box, it.score, dog = it.classId == 17, classId = it.classId)
        }

    fun detectObjects(source: Bitmap): List<DetectedObject> {
        val inputTensor = interpreter.getInputTensor(0)
        val shape = inputTensor.shape()
        val height = shape[1]
        val width = shape[2]
        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        try {
            val pixels = IntArray(width * height)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)
            val input: Any = if (inputTensor.dataType() == DataType.UINT8) {
                val bytes = ByteBuffer.allocateDirect(width * height * 3)
                    .order(ByteOrder.nativeOrder())
                for (pixel in pixels) {
                    bytes.put(((pixel shr 16) and 0xFF).toByte())
                    bytes.put(((pixel shr 8) and 0xFF).toByte())
                    bytes.put((pixel and 0xFF).toByte())
                }
                bytes.rewind()
                bytes
            } else {
                val floats = ByteBuffer.allocateDirect(width * height * 3 * 4)
                    .order(ByteOrder.nativeOrder())
                for (pixel in pixels) {
                    floats.putFloat(((pixel shr 16) and 0xFF) / 127.5f - 1f)
                    floats.putFloat(((pixel shr 8) and 0xFF) / 127.5f - 1f)
                    floats.putFloat((pixel and 0xFF) / 127.5f - 1f)
                }
                floats.rewind()
                floats
            }
            val outputs = mutableMapOf<Int, Any>()
            var boxes: Array<Array<FloatArray>>? = null
            var classes: Array<FloatArray>? = null
            var scores: Array<FloatArray>? = null
            for (i in 0 until interpreter.outputTensorCount) {
                val outShape = interpreter.getOutputTensor(i).shape()
                when {
                    outShape.size == 3 && outShape[2] == 4 -> {
                        boxes = Array(outShape[0]) { Array(outShape[1]) { FloatArray(4) } }
                        outputs[i] = boxes
                    }
                    outShape.size == 2 -> {
                        val array = Array(outShape[0]) { FloatArray(outShape[1]) }
                        outputs[i] = array
                        if (classes == null) classes = array else scores = array
                    }
                    else -> outputs[i] = FloatArray(max(1, outShape.fold(1) { acc, v -> acc * v }))
                }
            }
            interpreter.runForMultipleInputsOutputs(arrayOf(input), outputs)
            val boxArray = boxes?.firstOrNull() ?: return emptyList()
            val classArray = classes?.firstOrNull() ?: return emptyList()
            val scoreArray = scores?.firstOrNull() ?: return emptyList()
            val objects = mutableListOf<DetectedObject>()
            for (i in boxArray.indices) {
                val score = scoreArray.getOrElse(i) { 0f }
                val classId = classArray.getOrElse(i) { -1f }.toInt()
                if (score < 0.28f) continue
                if (classId != 0 && classId !in 15..24) continue
                val box = boxArray[i]
                val rect = RectF(
                    box[1] * source.width,
                    box[0] * source.height,
                    box[3] * source.width,
                    box[2] * source.height
                )
                if (rect.width() >= 20f && rect.height() >= 20f) {
                    objects += DetectedObject(rect, score, classId)
                }
            }
            return objects.sortedByDescending { it.score }
        } finally {
            if (scaled != source) scaled.recycle()
        }
    }

    fun close() {
        runCatching { interpreter.close() }
    }
}

fun animeFaceCandidate(source: Bitmap): DetectedFace? {
    val scale = min(160f / max(1, source.width), 160f / max(1, source.height))
    val width = max(32, (source.width * scale).toInt())
    val height = max(32, (source.height * scale).toInt())
    val scaled = Bitmap.createScaledBitmap(source, width, height, true)
    try {
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        fun red(pixel: Int): Int = (pixel shr 16) and 0xFF
        fun green(pixel: Int): Int = (pixel shr 8) and 0xFF
        fun blue(pixel: Int): Int = pixel and 0xFF
        fun luminance(pixel: Int): Float =
            0.299f * red(pixel) + 0.587f * green(pixel) + 0.114f * blue(pixel)
        fun skinLike(pixel: Int): Boolean {
            val r = red(pixel)
            val g = green(pixel)
            val b = blue(pixel)
            val spread = max(r, max(g, b)) - min(r, min(g, b))
            return r > 72 && g > 38 && b > 24 && r >= g - 12 && g >= b - 18 &&
                r - b > 16 && r - g < 98 && spread in 18..132 &&
                !(r > 242 && g > 238 && b > 232)
        }
        data class Component(
            val count: Int,
            val left: Int,
            val top: Int,
            val right: Int,
            val bottom: Int,
            val centerX: Float,
            val centerY: Float
        )
        fun components(mask: BooleanArray, minCount: Int): List<Component> {
            val visited = BooleanArray(mask.size)
            val result = mutableListOf<Component>()
            val queue = IntArray(mask.size)
            for (start in mask.indices) {
                if (!mask[start] || visited[start]) continue
                var head = 0
                var tail = 0
                queue[tail++] = start
                visited[start] = true
                var count = 0
                var left = width
                var top = height
                var right = 0
                var bottom = 0
                var sumX = 0L
                var sumY = 0L
                while (head < tail) {
                    val index = queue[head++]
                    val x = index % width
                    val y = index / width
                    count++
                    sumX += x
                    sumY += y
                    left = min(left, x)
                    top = min(top, y)
                    right = max(right, x)
                    bottom = max(bottom, y)
                    val neighbors = intArrayOf(index - 1, index + 1, index - width, index + width)
                    for ((neighborIndex, neighbor) in neighbors.withIndex()) {
                        if (neighbor !in mask.indices || visited[neighbor] || !mask[neighbor]) {
                            continue
                        }
                        if (neighborIndex == 0 && x == 0) continue
                        if (neighborIndex == 1 && x == width - 1) continue
                        visited[neighbor] = true
                        queue[tail++] = neighbor
                    }
                }
                if (count >= minCount) {
                    result += Component(
                        count, left, top, right, bottom,
                        sumX.toFloat() / count, sumY.toFloat() / count
                    )
                }
            }
            return result
        }
        val skinMask = BooleanArray(pixels.size) { skinLike(pixels[it]) }
        val darkMask = BooleanArray(pixels.size) {
            luminance(pixels[it]) < 78f && !skinMask[it]
        }
        val skinComponents = components(skinMask, max(24, pixels.size / 180))
        val darkComponents = components(darkMask, 3)
        var best: DetectedFace? = null
        var bestScore = 0f
        for (skin in skinComponents) {
            val boxWidth = skin.right - skin.left + 1
            val boxHeight = skin.bottom - skin.top + 1
            if (boxWidth < width * 0.09f || boxHeight < height * 0.09f) continue
            val aspect = boxWidth.toFloat() / max(1, boxHeight)
            if (aspect !in 0.42f..1.75f) continue
            val fill = skin.count.toFloat() / max(1, boxWidth * boxHeight)
            if (fill < 0.30f) continue
            val areaRatio = skin.count.toFloat() / pixels.size
            if (areaRatio !in 0.006f..0.52f) continue
            val eyes = darkComponents.filter { dark ->
                val darkWidth = dark.right - dark.left + 1
                val darkHeight = dark.bottom - dark.top + 1
                dark.centerX in skin.left.toFloat()..skin.right.toFloat() &&
                    dark.centerY in skin.top.toFloat()..skin.bottom.toFloat() &&
                    dark.count >= max(3, boxWidth * boxHeight / 900) &&
                    dark.count <= boxWidth * boxHeight * 0.09f &&
                    darkWidth in 2..max(3, (boxWidth * 0.42f).toInt()) &&
                    darkHeight in 2..max(3, (boxHeight * 0.36f).toInt())
            }
            var pairScore = 0f
            for (leftEye in eyes) {
                for (rightEye in eyes) {
                    if (leftEye.centerX >= rightEye.centerX) continue
                    val leftX = (leftEye.centerX - skin.left) / boxWidth
                    val rightX = (rightEye.centerX - skin.left) / boxWidth
                    val leftY = (leftEye.centerY - skin.top) / boxHeight
                    val rightY = (rightEye.centerY - skin.top) / boxHeight
                    if (leftX !in 0.06f..0.48f || rightX !in 0.52f..0.94f) continue
                    if (leftY !in 0.18f..0.70f || rightY !in 0.18f..0.70f) continue
                    if (abs(leftY - rightY) > 0.16f) continue
                    if (rightX - leftX < 0.18f) continue
                    val sizeRatio = max(leftEye.count, rightEye.count).toFloat() /
                        max(1, min(leftEye.count, rightEye.count))
                    if (sizeRatio > 5.5f) continue
                    val symmetry = 1f - abs((leftX + rightX) / 2f - 0.5f) * 1.4f
                    val score = fill * 0.42f + symmetry.coerceIn(0f, 1f) * 0.34f +
                        min(1f, areaRatio * 5f) * 0.24f
                    if (score > pairScore) pairScore = score
                }
            }
            if (pairScore > bestScore && pairScore >= 0.48f) {
                bestScore = pairScore
                best = DetectedFace(
                    RectF(
                        skin.left / scale,
                        skin.top / scale,
                        (skin.right + 1) / scale,
                        (skin.bottom + 1) / scale
                    ),
                    pairScore
                )
            }
        }
        return best
    } finally {
        if (scaled != source) scaled.recycle()
    }
}
