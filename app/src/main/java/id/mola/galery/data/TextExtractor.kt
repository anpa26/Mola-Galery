package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import android.media.ExifInterface
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import id.mola.galery.model.MediaItem
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { result -> if (continuation.isActive) continuation.resume(result) }
    addOnFailureListener { error -> if (continuation.isActive) continuation.resumeWithException(error) }
    addOnCanceledListener { continuation.cancel() }
}

private fun exifRotation(context: Context, item: MediaItem): Int = runCatching {
    context.contentResolver.openInputStream(item.uri)?.use { stream ->
        when (ExifInterface(stream).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } ?: 0
}.getOrDefault(0)

private fun decodeForOcr(context: Context, item: MediaItem): Bitmap? {
    var sourceWidth = item.widthPx
    var sourceHeight = item.heightPx
    if (sourceWidth <= 0 || sourceHeight <= 0) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
        }
        sourceWidth = bounds.outWidth
        sourceHeight = bounds.outHeight
    }
    if (sourceWidth <= 0 || sourceHeight <= 0) return null
    var sample = 1
    while (maxOf(sourceWidth, sourceHeight) / (sample * 2) >= 3072) {
        sample *= 2
    }
    var decoded = runCatching {
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        }
    }.getOrNull() ?: return null
    val rotation = exifRotation(context, item)
    if (rotation != 0) {
        val rotated = Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height,
            Matrix().apply { postRotate(rotation.toFloat()) }, true
        )
        if (rotated != decoded) {
            decoded.recycle()
            decoded = rotated
        }
    }
    val scale = when {
        decoded.width < 720 -> 2.5f
        decoded.width < 1080 -> 2f
        decoded.width < 1600 -> 1.5f
        else -> 1f
    }
    if (scale == 1f) return decoded
    val targetWidth = (decoded.width * scale).toInt().coerceAtMost(3072)
    val targetHeight = (decoded.height * targetWidth / decoded.width).coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
    if (scaled != decoded) decoded.recycle()
    return scaled
}

private fun contrastVariant(source: Bitmap): Bitmap {
    val processed = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    1.18f, 0f, 0f, 0f, -18f,
                    0f, 1.18f, 0f, 0f, -18f,
                    0f, 0f, 1.18f, 0f, -18f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }
    Canvas(processed).drawBitmap(source, 0f, 0f, paint)
    return processed
}

private fun grayscaleVariant(source: Bitmap): Bitmap {
    val processed = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val matrix = ColorMatrix().apply { setSaturation(0f) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(matrix)
    }
    Canvas(processed).drawBitmap(source, 0f, 0f, paint)
    return processed
}


private fun sharpenVariant(source: Bitmap): Bitmap {
    val width = source.width
    val height = source.height
    if (width < 3 || height < 3) return source.copy(Bitmap.Config.ARGB_8888, false)
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val output = IntArray(width * height)
    fun channel(pixel: Int, shift: Int) = (pixel shr shift) and 0xFF
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            if (x == 0 || y == 0 || x == width - 1 || y == height - 1) {
                output[i] = pixels[i]
                continue
            }
            var red = 5 * channel(pixels[i], 16) - channel(pixels[i - 1], 16) -
                channel(pixels[i + 1], 16) - channel(pixels[i - width], 16) - channel(pixels[i + width], 16)
            var green = 5 * channel(pixels[i], 8) - channel(pixels[i - 1], 8) -
                channel(pixels[i + 1], 8) - channel(pixels[i - width], 8) - channel(pixels[i + width], 8)
            var blue = 5 * channel(pixels[i], 0) - channel(pixels[i - 1], 0) -
                channel(pixels[i + 1], 0) - channel(pixels[i - width], 0) - channel(pixels[i + width], 0)
            red = red.coerceIn(0, 255); green = green.coerceIn(0, 255); blue = blue.coerceIn(0, 255)
            output[i] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    result.setPixels(output, 0, width, 0, 0, width, height)
    return result
}

private fun binarizeVariant(source: Bitmap): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val histogram = IntArray(256)
    val gray = IntArray(pixels.size)
    for (i in pixels.indices) {
        val pixel = pixels[i]
        val value = (0.299f * ((pixel shr 16) and 0xFF) +
            0.587f * ((pixel shr 8) and 0xFF) +
            0.114f * (pixel and 0xFF)).toInt().coerceIn(0, 255)
        gray[i] = value
        histogram[value]++
    }
    val total = pixels.size.toFloat()
    var sum = 0f
    for (i in 0..255) sum += i * histogram[i]
    var sumBackground = 0f
    var weightBackground = 0f
    var maxVariance = 0f
    var threshold = 128
    for (i in 0..255) {
        weightBackground += histogram[i]
        if (weightBackground == 0f) continue
        val weightForeground = total - weightBackground
        if (weightForeground == 0f) break
        sumBackground += i * histogram[i]
        val meanBackground = sumBackground / weightBackground
        val meanForeground = (sum - sumBackground) / weightForeground
        val variance = weightBackground * weightForeground *
            (meanBackground - meanForeground) * (meanBackground - meanForeground)
        if (variance > maxVariance) {
            maxVariance = variance
            threshold = i
        }
    }
    var darkCount = 0
    for (value in gray) if (value <= threshold) darkCount++
    val invert = darkCount > pixels.size / 2
    val output = IntArray(pixels.size)
    for (i in gray.indices) {
        val isText = if (invert) gray[i] > threshold else gray[i] <= threshold
        output[i] = if (isText) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    result.setPixels(output, 0, width, 0, 0, width, height)
    return result
}

private fun detectTextRegions(source: Bitmap): List<Rect> {
    val targetWidth = min(800, source.width)
    if (targetWidth < 120) return emptyList()
    val scale = targetWidth.toFloat() / source.width
    val targetHeight = max(1, (source.height * scale).toInt())
    val small = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    try {
        val pixels = IntArray(targetWidth * targetHeight)
        small.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            gray[i] = (0.299f * ((pixel shr 16) and 0xFF) +
                0.587f * ((pixel shr 8) and 0xFF) +
                0.114f * (pixel and 0xFF)).toInt()
        }
        val cell = 14
        val cols = (targetWidth + cell - 1) / cell
        val rows = (targetHeight + cell - 1) / cell
        val active = BooleanArray(cols * rows)
        for (y in 1 until targetHeight - 1) {
            for (x in 1 until targetWidth - 1) {
                val i = y * targetWidth + x
                val gx = abs(gray[i + 1] - gray[i - 1])
                val gy = abs(gray[i + targetWidth] - gray[i - targetWidth])
                if (gx + gy > 90) {
                    active[(y / cell) * cols + (x / cell)] = true
                }
            }
        }
        val visited = BooleanArray(cols * rows)
        val regions = mutableListOf<Rect>()
        val queue = ArrayDeque<Int>()
        for (start in active.indices) {
            if (!active[start] || visited[start]) continue
            queue.clear()
            queue.add(start)
            visited[start] = true
            var minCol = cols; var maxCol = 0; var minRow = rows; var maxRow = 0
            var count = 0
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                count++
                val col = current % cols
                val row = current / cols
                if (col < minCol) minCol = col
                if (col > maxCol) maxCol = col
                if (row < minRow) minRow = row
                if (row > maxRow) maxRow = row
                for (dy in -1..1) {
                    for (dx in -2..2) {
                        val nextCol = col + dx
                        val nextRow = row + dy
                        if (nextCol !in 0 until cols || nextRow !in 0 until rows) continue
                        val next = nextRow * cols + nextCol
                        if (active[next] && !visited[next]) {
                            visited[next] = true
                            queue.add(next)
                        }
                    }
                }
            }
            val widthCells = maxCol - minCol + 1
            val heightCells = maxRow - minRow + 1
            val density = count.toFloat() / (widthCells * heightCells)
            if (count >= 6 && widthCells >= 3 && heightCells in 1..40 && density >= 0.18f) {
                regions += Rect(
                    (minCol * cell / scale).toInt(),
                    (minRow * cell / scale).toInt(),
                    (((maxCol + 1) * cell) / scale).toInt(),
                    (((maxRow + 1) * cell) / scale).toInt()
                )
            }
        }
        val merged = mutableListOf<Rect>()
        for (region in regions.sortedWith(compareBy({ it.top }, { it.left }))) {
            val existing = merged.firstOrNull { Rect.intersects(it, region) }
            if (existing != null) existing.union(region) else merged += Rect(region)
        }
        return merged
            .map { rect ->
                val padX = max(16, rect.width() / 12)
                val padY = max(12, rect.height() / 4)
                Rect(
                    max(0, rect.left - padX), max(0, rect.top - padY),
                    min(source.width, rect.right + padX), min(source.height, rect.bottom + padY)
                )
            }
            .filter { it.width() >= 80 && it.height() >= 24 }
            .filter { it.width().toLong() * it.height() < source.width.toLong() * source.height * 0.92 }
            .sortedWith(compareBy({ it.top }, { it.left }))
            .take(8)
    } finally {
        if (small != source) small.recycle()
    }
}

private fun resultText(result: Text): String = result.textBlocks
    .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
    .joinToString("\n\n") { block ->
        block.lines.joinToString("\n") { line -> line.text }
    }
    .trim()

private fun resultScore(text: String): Int {
    val alphanumeric = text.count { it.isLetterOrDigit() }
    val words = text.split(Regex("\\s+")).count { word ->
        word.count { it.isLetterOrDigit() } >= 2
    }
    val lines = text.count { it == '\n' } + if (text.isEmpty()) 0 else 1
    val symbols = text.count {
        !it.isLetterOrDigit() && !it.isWhitespace() &&
            it !in ".,:;!?@#%&*()[]{}+-_/\\'\""
    }
    val singleLetters = text.split(Regex("\\s+")).count { word ->
        word.count { it.isLetterOrDigit() } == 1
    }
    return (alphanumeric + words * 4 + lines * 2 - symbols * 3 - singleLetters * 2)
        .coerceAtLeast(0)
}

suspend fun recognizeBitmapText(
    recognizer: com.google.mlkit.vision.text.TextRecognizer,
    bitmap: Bitmap
): String {
    var candidate = bitmap
    var scaled: Bitmap? = null
    if (bitmap.width in 1 until 900) {
        val targetWidth = min(1920, (bitmap.width * 1.5f).toInt())
        val targetHeight = max(1, bitmap.height * targetWidth / bitmap.width)
        scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        candidate = scaled
    }
    val variants = mutableListOf<Bitmap>()
    try {
        val candidates = mutableListOf<Pair<String, Int>>()
        suspend fun pass(image: Bitmap) {
            val text = runCatching {
                recognizer.process(InputImage.fromBitmap(image, 0)).awaitTask()
            }.getOrNull()?.let { resultText(it) }.orEmpty()
            if (text.isNotBlank()) candidates += text to resultScore(text)
        }
        pass(candidate)
        var bestScore = candidates.maxOfOrNull { it.second } ?: 0
        if (bestScore >= 90) {
            return candidates.maxByOrNull { it.second }?.first.orEmpty()
        }
        val contrast = contrastVariant(candidate).also { variants += it }
        pass(contrast)
        bestScore = candidates.maxOfOrNull { it.second } ?: 0
        if (bestScore < 70) {
            val sharp = sharpenVariant(contrast).also { variants += it }
            pass(sharp)
            bestScore = candidates.maxOfOrNull { it.second } ?: 0
        }
        if (bestScore < 45) {
            val grayscale = grayscaleVariant(candidate).also { variants += it }
            pass(grayscale)
            bestScore = candidates.maxOfOrNull { it.second } ?: 0
        }
        if (candidates.isEmpty()) return ""
        val ranked = candidates.sortedByDescending { it.second }
        var merged = ranked.first().first
        for ((text, score) in ranked.drop(1)) {
            if (score >= max(12, bestScore * 45 / 100)) {
                merged = mergeOcrText(merged, text)
            }
        }
        return merged
    } finally {
        variants.forEach { if (!it.isRecycled) it.recycle() }
        scaled?.recycle()
    }
}

suspend fun extractText(context: Context, item: MediaItem): String {
    val bitmap = decodeForOcr(context, item) ?: return ""
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val variants = mutableListOf<Bitmap>()
    return try {
        var bestText = ""
        var bestScore = 0
        suspend fun pass(candidate: Bitmap, rotationDegrees: Int) {
            val result = recognizer.process(
                InputImage.fromBitmap(candidate, rotationDegrees)
            ).awaitTask()
            val text = resultText(result)
            val score = resultScore(text)
            if (score > bestScore) {
                bestScore = score
                bestText = text
            }
        }
        val contrast = contrastVariant(bitmap).also { variants.add(it) }
        val regions = runCatching { detectTextRegions(bitmap) }.getOrDefault(emptyList())
        if (regions.isNotEmpty()) {
            val cropTexts = mutableListOf<String>()
            for (region in regions) {
                val crop = Bitmap.createBitmap(
                    contrast, region.left, region.top, region.width(), region.height()
                )
                variants.add(crop)
                val upscale = when {
                    crop.height < 120 -> 3f
                    crop.height < 240 -> 2f
                    crop.height < 480 -> 1.5f
                    else -> 1f
                }
                val candidate = if (upscale > 1f) {
                    Bitmap.createScaledBitmap(
                        crop,
                        min(3072, (crop.width * upscale).toInt()),
                        min(3072, (crop.height * upscale).toInt()),
                        true
                    ).also { variants.add(it) }
                } else {
                    crop
                }
                val sharpCrop = sharpenVariant(candidate).also { variants.add(it) }
                val result = runCatching {
                    recognizer.process(InputImage.fromBitmap(sharpCrop, 0)).awaitTask()
                }.getOrNull()
                val text = result?.let { resultText(it) }.orEmpty()
                if (text.isNotBlank()) cropTexts += text
            }
            val mergedText = cropTexts.distinct().joinToString("\n\n").trim()
            val mergedScore = resultScore(mergedText)
            if (mergedScore > bestScore) {
                bestScore = mergedScore
                bestText = mergedText
            }
        }
        pass(contrast, 0)
        if (bestScore < 160) {
            val sharp = sharpenVariant(contrast).also { variants.add(it) }
            pass(sharp, 0)
        }
        if (bestScore < 120) {
            pass(bitmap, 0)
        }
        if (bestScore < 120) {
            val binarized = binarizeVariant(bitmap).also { variants.add(it) }
            pass(binarized, 0)
        }
        if (bestScore < 120) {
            val grayscale = grayscaleVariant(bitmap).also { variants.add(it) }
            pass(grayscale, 0)
        }
        if (bestScore < 80) {
            for (rotation in intArrayOf(90, 180, 270)) {
                pass(contrast, rotation)
                if (bestScore >= 120) break
            }
        }
        val qwenText = if (!isMolaLighterIndexEnabled(context) &&
            IndexingModel.isDownloaded(context)
        ) {
            runCatching {
                val embedder = PhotoEmbedder(context)
                try {
                    embedder.extractText(bitmap)
                } finally {
                    embedder.close()
                }
            }.getOrDefault("")
        } else {
            ""
        }
        mergeOcrText(bestText, qwenText)
    } finally {
        recognizer.close()
        variants.forEach { if (!it.isRecycled) it.recycle() }
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}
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
