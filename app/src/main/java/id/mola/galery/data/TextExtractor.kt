package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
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

private fun resultText(result: Text): String = result.textBlocks
    .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
    .joinToString("\n\n") { block ->
        block.lines.joinToString("\n") { line -> line.text }
    }
    .trim()

private fun resultScore(text: String): Int {
    val alphanumeric = text.count { it.isLetterOrDigit() }
    val words = text.split(Regex("\\s+")).count { word -> word.any { it.isLetterOrDigit() } }
    val lines = text.count { it == '\n' } + if (text.isEmpty()) 0 else 1
    return alphanumeric + words * 4 + lines * 2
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
        pass(contrast, 0)
        if (bestScore < 120) {
            pass(bitmap, 0)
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
        bestText
    } finally {
        recognizer.close()
        variants.forEach { if (!it.isRecycled) it.recycle() }
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}
