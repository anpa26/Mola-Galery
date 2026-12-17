package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.Size
import id.mola.galery.model.MediaItem
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

object ThumbnailDiskCache {
    private const val MAX_BYTES = 256L * 1024 * 1024
    private const val JPEG_QUALITY = 88
    private val writeCount = AtomicInteger(0)

    fun bucketSize(targetPx: Int): Int = when {
        targetPx <= 144 -> 144
        targetPx <= 180 -> 180
        targetPx <= 216 -> 216
        targetPx <= 288 -> 288
        targetPx <= 384 -> 384
        targetPx <= 512 -> 512
        else -> 720
    }

    fun dir(context: Context): File = File(context.cacheDir, "thumbs")

    fun fileFor(context: Context, uri: Uri, size: Int, modifiedSeconds: Long, sizeBytes: Long): File {
        val collection = if (uri.path.orEmpty().contains("/video/")) "v" else "i"
        val id = uri.lastPathSegment ?: uri.toString().hashCode().toString()
        return File(dir(context), collection + id + "_" + size + "_" + modifiedSeconds + "_" + sizeBytes + ".jpg")
    }

    fun exists(context: Context, item: MediaItem, size: Int): Boolean =
        fileFor(context, item.uri, size, item.modifiedSeconds, item.sizeBytes).exists()

    fun load(context: Context, uri: Uri, size: Int, modifiedSeconds: Long, sizeBytes: Long): Bitmap? {
        val file = fileFor(context, uri, size, modifiedSeconds, sizeBytes)
        if (file.exists()) {
            val cached = runCatching {
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                )
            }.getOrNull()
            if (cached != null) {
                if (writeCount.get() % 16 == 0) runCatching { file.setLastModified(System.currentTimeMillis()) }
                return cached
            }
            runCatching { file.delete() }
        }
        val generated = generate(context, uri, size) ?: return null
        val result = if (size <= 384 && generated.config != Bitmap.Config.RGB_565) {
            runCatching { generated.copy(Bitmap.Config.RGB_565, false) }.getOrNull()
                ?.also { generated.recycle() } ?: generated
        } else {
            generated
        }
        store(context, file, result)
        return result
    }

    fun generateForItem(context: Context, item: MediaItem, size: Int): Boolean {
        if (exists(context, item, size)) return true
        val bitmap = generate(context, item.uri, size) ?: return false
        val file = fileFor(context, item.uri, size, item.modifiedSeconds, item.sizeBytes)
        val stored = store(context, file, bitmap)
        bitmap.recycle()
        return stored
    }

    private fun store(context: Context, file: File, bitmap: Bitmap): Boolean {
        val ok = runCatching {
            val directory = dir(context)
            if (!directory.exists()) directory.mkdirs()
            val temp = File(directory, file.name + ".tmp")
            temp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            if (file.exists()) file.delete()
            temp.renameTo(file)
        }.getOrDefault(false)
        if (ok && writeCount.incrementAndGet() % 128 == 0) prune(context)
        return ok
    }

    fun prune(context: Context) {
        runCatching {
            val files = dir(context).listFiles()?.filter { it.isFile } ?: return
            var total = files.sumOf { it.length() }
            if (total <= MAX_BYTES) return
            val target = MAX_BYTES * 85 / 100
            for (file in files.sortedBy { it.lastModified() }) {
                if (total <= target) break
                total -= file.length()
                file.delete()
            }
            Log.d("MolaThumbs", "pruned cache to " + total / (1024 * 1024) + "MB")
        }
    }

    fun generate(context: Context, uri: Uri, targetPx: Int): Bitmap? {
        repeat(2) {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(targetPx, targetPx), null)
            }.getOrNull()?.let { return it }
        }
        val resolver = context.contentResolver
        val type = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        if (type.startsWith("video")) {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, uri)
                val frame = retriever.getFrameAtTime(0) ?: retriever.getFrameAtTime(1000000) ?: return null
                val scale = targetPx.toFloat() / maxOf(frame.width, frame.height)
                if (scale >= 1f) frame else Bitmap.createScaledBitmap(
                    frame,
                    (frame.width * scale).toInt().coerceAtLeast(1),
                    (frame.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it != frame) frame.recycle() }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= targetPx) {
            sample *= 2
        }
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        var decoded = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
        }.getOrNull()
        if (decoded == null) {
            decodeOptions.inSampleSize = sample * 2
            decoded = runCatching {
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
            }.getOrNull()
        }
        if (decoded == null) return null
        val longEdge = maxOf(decoded.width, decoded.height)
        if (longEdge <= targetPx) return decoded
        val scale = targetPx.toFloat() / longEdge
        return Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true
        ).also { if (it != decoded) decoded.recycle() }
    }
}

fun thumbUri(item: MediaItem): Uri =
    item.uri.buildUpon().fragment(item.modifiedSeconds.toString() + "_" + item.sizeBytes).build()
