package id.mola.galery.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun mergeOcrText(first: String, second: String): String {
    if (first.isBlank()) return second.trim()
    if (second.isBlank()) return first.trim()
    fun normalized(line: String): String =
        line.lowercase().filter { it.isLetterOrDigit() }
    val lines = first.lines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    val seen = lines.map { normalized(it) }.toMutableSet()
    val whole = normalized(first)
    for (line in second.lines()) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) continue
        val key = normalized(trimmed)
        if (key.length < 2 || key in seen || whole.contains(key)) continue
        lines += trimmed
        seen += key
    }
    return lines.joinToString("\n")
}

class PaddleOcr(context: Context) {
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val detSession: OrtSession = createSession(context, "ppocr_det.onnx")
    private val recSession: OrtSession = createSession(context, "ppocr_latin_rec.onnx")
    private val dictionary: List<String> =
        FeatureModel.file(context, "ppocr_latin_dict.txt").readLines()

    private fun createSession(context: Context, name: String): OrtSession =
        createOrtSession(
            context,
            FeatureModel,
            FeatureModel.file(context, name).readBytes(),
            threads = 2,
            forcePlainCpu = true
        )

    fun recognize(source: Bitmap): String {
        val boxes = detectBoxes(source)
        if (boxes.isEmpty()) return ""
        return recognizeBoxes(source, boxes)
    }

    private fun detectBoxes(source: Bitmap): List<Rect> {
        val longSide = max(source.width, source.height)
        val scale = min(1f, 1280f / longSide)
        var width = max(32, (source.width * scale / 32).roundToInt() * 32)
        var height = max(32, (source.height * scale / 32).roundToInt() * 32)
        width = min(width, 1600)
        height = min(height, 1600)
        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        try {
            val pixels = IntArray(width * height)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)
            val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
            val std = floatArrayOf(0.229f, 0.224f, 0.225f)
            val plane = width * height
            val buffer = FloatBuffer.allocate(3 * plane)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                buffer.put(i, (((pixel and 0xFF) / 255f) - mean[0]) / std[0])
                buffer.put(plane + i, ((((pixel shr 8) and 0xFF) / 255f) - mean[1]) / std[1])
                buffer.put(2 * plane + i, ((((pixel shr 16) and 0xFF) / 255f) - mean[2]) / std[2])
            }
            buffer.rewind()
            val tensor = OnnxTensor.createTensor(
                environment, buffer, longArrayOf(1, 3, height.toLong(), width.toLong())
            )
            val probability = try {
                val result = detSession.run(mapOf("x" to tensor))
                try {
                    val output = (result[0] as OnnxTensor).floatBuffer
                    FloatArray(plane) { output.get(it) }
                } finally {
                    result.close()
                }
            } finally {
                tensor.close()
            }
            val visited = BooleanArray(plane)
            val stack = IntArray(plane)
            val boxes = mutableListOf<Rect>()
            for (start in 0 until plane) {
                if (visited[start] || probability[start] < 0.3f) continue
                var stackSize = 0
                stack[stackSize++] = start
                visited[start] = true
                var minX = width
                var maxX = 0
                var minY = height
                var maxY = 0
                var area = 0
                var scoreSum = 0f
                while (stackSize > 0) {
                    val current = stack[--stackSize]
                    val x = current % width
                    val y = current / width
                    area++
                    scoreSum += probability[current]
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    val neighbors = intArrayOf(current - 1, current + 1, current - width, current + width)
                    for ((direction, next) in neighbors.withIndex()) {
                        if (next < 0 || next >= plane || visited[next]) continue
                        if (direction == 0 && x == 0) continue
                        if (direction == 1 && x == width - 1) continue
                        if (probability[next] < 0.3f) continue
                        visited[next] = true
                        stack[stackSize++] = next
                    }
                }
                val boxWidth = maxX - minX + 1
                val boxHeight = maxY - minY + 1
                if (boxWidth < 8 || boxHeight < 5 || area < 24) continue
                if (scoreSum / area < 0.45f) continue
                val expand = (area * 1.5f / max(1, 2 * (boxWidth + boxHeight))).roundToInt()
                    .coerceIn(2, 24)
                val ratioX = source.width.toFloat() / width
                val ratioY = source.height.toFloat() / height
                boxes += Rect(
                    max(0, ((minX - expand) * ratioX).toInt()),
                    max(0, ((minY - expand) * ratioY).toInt()),
                    min(source.width, ((maxX + expand) * ratioX).toInt()),
                    min(source.height, ((maxY + expand) * ratioY).toInt())
                )
            }
            return mergeLineBoxes(boxes)
        } finally {
            if (scaled != source) scaled.recycle()
        }
    }

    private fun mergeLineBoxes(boxes: List<Rect>): List<Rect> {
        val sorted = boxes.sortedWith(compareBy({ it.top }, { it.left }))
        val merged = mutableListOf<Rect>()
        for (box in sorted) {
            val existing = merged.lastOrNull()
            if (existing != null) {
                val overlapY = min(existing.bottom, box.bottom) - max(existing.top, box.top)
                val minHeight = min(existing.height(), box.height())
                val gapX = box.left - existing.right
                if (overlapY > minHeight * 0.5f && gapX in -minHeight..(minHeight * 2)) {
                    existing.union(box)
                    continue
                }
            }
            merged += Rect(box)
        }
        return merged.filter { it.width() >= 12 && it.height() >= 8 }
            .sortedWith(compareBy({ it.top }, { it.left }))
            .take(60)
    }

    private fun recognizeBoxes(source: Bitmap, boxes: List<Rect>): String =
        boxes.chunked(8)
            .map { recognizeBoxBatch(source, it) }
            .filter { it.isNotBlank() }
            .joinToString("\n")

    private fun recognizeBoxBatch(source: Bitmap, boxes: List<Rect>): String {
        val crops = boxes.mapNotNull { box ->
            val left = box.left.coerceIn(0, source.width - 1)
            val top = box.top.coerceIn(0, source.height - 1)
            val right = box.right.coerceIn(left + 1, source.width)
            val bottom = box.bottom.coerceIn(top + 1, source.height)
            val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            val targetWidth = (48f * crop.width / max(1, crop.height)).roundToInt()
                .coerceIn(16, 640)
            val scaled = Bitmap.createScaledBitmap(crop, targetWidth, 48, true)
            if (scaled != crop) crop.recycle()
            scaled
        }
        try {
            if (crops.isEmpty()) return ""
            val batch = crops.size
            val maxWidth = crops.maxOf { it.width }
            val plane = 48 * maxWidth
            val buffer = FloatBuffer.allocate(batch * 3 * plane)
            for ((index, crop) in crops.withIndex()) {
                val pixels = IntArray(crop.width * 48)
                crop.getPixels(pixels, 0, crop.width, 0, 0, crop.width, 48)
                val base = index * 3 * plane
                for (y in 0 until 48) {
                    for (x in 0 until crop.width) {
                        val pixel = pixels[y * crop.width + x]
                        val offset = y * maxWidth + x
                        buffer.put(base + offset, ((pixel and 0xFF) / 255f - 0.5f) / 0.5f)
                        buffer.put(base + plane + offset, (((pixel shr 8) and 0xFF) / 255f - 0.5f) / 0.5f)
                        buffer.put(base + 2 * plane + offset, (((pixel shr 16) and 0xFF) / 255f - 0.5f) / 0.5f)
                    }
                }
            }
            buffer.rewind()
            val tensor = OnnxTensor.createTensor(
                environment, buffer, longArrayOf(batch.toLong(), 3, 48, maxWidth.toLong())
            )
            try {
                val result = recSession.run(mapOf("x" to tensor))
                try {
                    val output = result[0] as? OnnxTensor ?: return ""
                    val shape = output.info.shape
                    if (shape.size < 3 || shape[0] < batch || shape[1] <= 0 || shape[2] <= 1) {
                        return ""
                    }
                    val steps = shape[1].toInt()
                    val classes = shape[2].toInt()
                    val values = output.floatBuffer
                    if (values.capacity() < batch * steps * classes) return ""
                    val lines = mutableListOf<String>()
                    for (index in 0 until batch) {
                        val builder = StringBuilder()
                        var previous = -1
                        for (step in 0 until steps) {
                            val offset = (index * steps + step) * classes
                            var bestIndex = 0
                            var bestValue = values.get(offset)
                            for (cls in 1 until classes) {
                                val value = values.get(offset + cls)
                                if (value > bestValue) {
                                    bestValue = value
                                    bestIndex = cls
                                }
                            }
                            if (bestIndex != 0 && bestIndex != previous) {
                                when {
                                    bestIndex == classes - 1 -> builder.append(' ')
                                    bestIndex - 1 in dictionary.indices ->
                                        builder.append(dictionary[bestIndex - 1])
                                }
                            }
                            previous = bestIndex
                        }
                        val line = builder.toString().trim()
                        if (line.count { it.isLetterOrDigit() } >= 2) lines += line
                    }
                    return lines.joinToString("\n")
                } finally {
                    result.close()
                }
            } finally {
                tensor.close()
            }
        } finally {
            crops.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    fun close() {
        runCatching { detSession.close() }
        runCatching { recSession.close() }
    }
}
