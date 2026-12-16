package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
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
    while (sourceWidth / (sample * 2) >= 2048 && sourceHeight / (sample * 2) >= 2048) {
        sample *= 2
    }
    val decoded = runCatching {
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
    // Preprocess for OCR accuracy: upscale small images, boost contrast.
    val scale = when {
        decoded.width < 720 -> 2f
        decoded.width < 1080 -> 1.5f
        else -> 1f
    }
    val targetWidth = (decoded.width * scale).toInt().coerceAtMost(2560)
    val targetHeight = (decoded.height * targetWidth / decoded.width).coerceAtLeast(1)
    val processed = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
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
    Canvas(processed).drawBitmap(
        decoded,
        null,
        android.graphics.Rect(0, 0, targetWidth, targetHeight),
        paint
    )
    if (decoded != processed) decoded.recycle()
    return processed
}

suspend fun extractText(context: Context, item: MediaItem): String {
    val bitmap = decodeForOcr(context, item) ?: return ""
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    return try {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitTask()
        result.textBlocks
            .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
            .joinToString("\n\n") { block ->
                block.lines.joinToString("\n") { line -> line.text }
            }
            .trim()
    } finally {
        recognizer.close()
        bitmap.recycle()
    }
}
