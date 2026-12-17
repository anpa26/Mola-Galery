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
    private val session: OrtSession = ortSession(
        context,
        if (FeatureModel.hasFile(context, "sface_fp32.onnx")) "sface_fp32.onnx" else "sface_int8.onnx"
    )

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
        val modelName = if (FeatureModel.hasFile(context, "efficientdet_lite4.tflite")) {
            "efficientdet_lite4.tflite"
        } else {
            "efficientdet_lite0.tflite"
        }
        val model = FeatureModel.file(context, modelName).readBytes()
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


val CLIP_CATEGORIES = listOf(
    "real_person", "anime", "screenshot", "real_animal", "illustration",
    "food", "landscape", "document", "toy", "statue"
)

class MobileClip(context: Context) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = ortSession(context, "mobileclip_vision.onnx")
    private val prompts: Array<FloatArray> = run {
        val bytes = context.assets.open("mobileclip_prompts.bin").use { it.readBytes() }
        require(bytes.size == CLIP_CATEGORIES.size * 512 * 4)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        Array(CLIP_CATEGORIES.size) {
            val prompt = FloatArray(512) { buffer.get() }
            var norm = 0f
            for (value in prompt) norm += value * value
            norm = sqrt(norm)
            require(norm in 0.9f..1.1f)
            FloatArray(512) { prompt[it] / norm }
        }
    }

    fun embed(source: Bitmap): FloatArray? {
        val side = min(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        val cropped = if (side == source.width && side == source.height) source
            else Bitmap.createBitmap(source, left, top, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, 256, 256, true)
        try {
            val pixels = IntArray(256 * 256)
            scaled.getPixels(pixels, 0, 256, 0, 0, 256, 256)
            val plane = 256 * 256
            val buffer = FloatBuffer.allocate(3 * plane)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                buffer.put(i, ((pixel shr 16) and 0xFF) / 255f)
                buffer.put(plane + i, ((pixel shr 8) and 0xFF) / 255f)
                buffer.put(2 * plane + i, (pixel and 0xFF) / 255f)
            }
            buffer.rewind()
            val tensor = OnnxTensor.createTensor(
                environment, buffer, longArrayOf(1, 3, 256, 256)
            )
            try {
                val result = session.run(mapOf("pixel_values" to tensor))
                try {
                    val out = (result[0] as OnnxTensor).floatBuffer
                    val embedding = FloatArray(512) { out.get(it) }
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
            if (scaled != source) scaled.recycle()
            if (cropped != source && cropped != scaled) cropped.recycle()
        }
    }

    fun scores(embedding: FloatArray): Map<String, Float> {
        val result = mutableMapOf<String, Float>()
        for (index in CLIP_CATEGORIES.indices) {
            var dot = 0f
            val prompt = prompts[index]
            for (i in 0 until min(512, embedding.size)) dot += embedding[i] * prompt[i]
            result[CLIP_CATEGORIES[index]] = dot
        }
        return result
    }

    fun close() {
        runCatching { session.close() }
    }
}
