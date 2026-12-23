package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.Size
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import id.mola.galery.model.MediaItem
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

object ThumbnailDiskCache {
    private const val MAX_BYTES = 256L * 1024 * 1024
    private const val JPEG_QUALITY = 85
    private val writeCount = AtomicInteger(0)
    private val loadCount = AtomicInteger(0)
    private val locks = Array(64) { Any() }
    @Volatile private var migrated = false

    private fun lockFor(file: File): Any =
        locks[(file.name.hashCode() and Int.MAX_VALUE) % locks.size]

    private fun ensureMigrated(context: Context) {
        if (migrated) return
        synchronized(locks[0]) {
            if (migrated) return
            migrated = true
            runCatching {
                val target = File(context.filesDir, "thumbs")
                val legacy = File(context.cacheDir, "thumbs")
                if (!target.exists() && legacy.isDirectory) {
                    if (!legacy.renameTo(target)) {
                        target.mkdirs()
                        legacy.listFiles()?.forEach { file ->
                            if (file.isFile) {
                                runCatching { file.copyTo(File(target, file.name), overwrite = false) }
                            }
                        }
                    }
                }
                target.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.endsWith(".jpg") &&
                        !file.name.endsWith("_v3.jpg")
                    ) {
                        runCatching { file.delete() }
                    }
                }
            }
        }
    }

    fun bucketSize(targetPx: Int): Int = when {
        targetPx <= 96 -> 96
        targetPx <= 120 -> 120
        targetPx <= 144 -> 144
        targetPx <= 180 -> 180
        targetPx <= 216 -> 216
        targetPx <= 288 -> 288
        targetPx <= 384 -> 384
        targetPx <= 512 -> 512
        else -> 720
    }

    fun dir(context: Context): File {
        ensureMigrated(context)
        return File(context.filesDir, "thumbs")
    }

    fun fileFor(
        context: Context,
        uri: Uri,
        size: Int,
        modifiedSeconds: Long,
        sizeBytes: Long,
        sourceWidth: Int = 0,
        sourceHeight: Int = 0
    ): File {
        val collection = if (uri.path.orEmpty().contains("/video/")) "v" else "i"
        val id = uri.lastPathSegment ?: uri.toString().hashCode().toString()
        return File(
            dir(context),
            collection + id + "_" + size + "_" + modifiedSeconds + "_" + sizeBytes +
                "_" + sourceWidth + "x" + sourceHeight + "_v3.jpg"
        )
    }

    fun exists(context: Context, item: MediaItem, size: Int): Boolean =
        fileFor(
            context,
            item.uri,
            size,
            item.modifiedSeconds,
            item.sizeBytes,
            item.widthPx,
            item.heightPx
        ).exists()

    fun load(
        context: Context,
        uri: Uri,
        size: Int,
        modifiedSeconds: Long,
        sizeBytes: Long,
        sourceWidth: Int = 0,
        sourceHeight: Int = 0
    ): Bitmap? {
        val file = fileFor(
            context,
            uri,
            size,
            modifiedSeconds,
            sizeBytes,
            sourceWidth,
            sourceHeight
        )
        fun decodeCached(): Bitmap? {
            if (!file.exists()) return null
            val cached = runCatching {
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                )
            }.getOrNull()
            if (cached != null) {
                if (loadCount.incrementAndGet() % 64 == 0) {
                    runCatching { file.setLastModified(System.currentTimeMillis()) }
                }
                return cached
            }
            runCatching { file.delete() }
            return null
        }
        decodeCached()?.let { return it }
        synchronized(lockFor(file)) {
            decodeCached()?.let { return it }
            val generated = flattenAlpha(
                generate(context, uri, size, sourceWidth, sourceHeight) ?: return null
            )
            val result = if (size <= 720 && generated.config != Bitmap.Config.RGB_565) {
                runCatching { generated.copy(Bitmap.Config.RGB_565, false) }.getOrNull()
                    ?.also { generated.recycle() } ?: generated
            } else {
                generated
            }
            store(context, file, result)
            return result
        }
    }

    fun generateForItem(context: Context, item: MediaItem, size: Int): Boolean {
        val file = fileFor(
            context,
            item.uri,
            size,
            item.modifiedSeconds,
            item.sizeBytes,
            item.widthPx,
            item.heightPx
        )
        if (file.exists()) return true
        synchronized(lockFor(file)) {
            if (file.exists()) return true
            val bitmap = flattenAlpha(
                generate(context, item.uri, size, item.widthPx, item.heightPx) ?: return false
            )
            val stored = store(context, file, bitmap)
            bitmap.recycle()
            return stored
        }
    }

    private fun store(context: Context, file: File, bitmap: Bitmap): Boolean {
        val ok = runCatching {
            val directory = dir(context)
            if (!directory.exists()) directory.mkdirs()
            val temp = File(directory, file.name + "." + Thread.currentThread().id + ".tmp")
            temp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            if (file.exists()) file.delete()
            temp.renameTo(file)
        }.getOrDefault(false)
        if (ok && writeCount.incrementAndGet() % 512 == 0) prune(context)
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

    private fun flattenAlpha(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val flattened = runCatching {
            Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(bitmap, 0f, 0f, null)
            }
        }.getOrNull() ?: return bitmap
        bitmap.recycle()
        return flattened
    }

    private fun cropToAspect(bitmap: Bitmap, sourceWidth: Int, sourceHeight: Int): Bitmap {
        if (sourceWidth <= 0 || sourceHeight <= 0) return bitmap
        val sourceAspect = sourceWidth.toFloat() / sourceHeight
        val bitmapAspect = bitmap.width.toFloat() / bitmap.height
        if (kotlin.math.abs(bitmapAspect - sourceAspect) / sourceAspect < 0.02f) return bitmap
        val cropped = runCatching {
            if (bitmapAspect > sourceAspect) {
                val width = (bitmap.height * sourceAspect).toInt().coerceIn(1, bitmap.width)
                Bitmap.createBitmap(bitmap, (bitmap.width - width) / 2, 0, width, bitmap.height)
            } else {
                val height = (bitmap.width / sourceAspect).toInt().coerceIn(1, bitmap.height)
                Bitmap.createBitmap(bitmap, 0, (bitmap.height - height) / 2, bitmap.width, height)
            }
        }.getOrNull() ?: return bitmap
        if (cropped != bitmap) bitmap.recycle()
        return cropped
    }

    fun generate(
        context: Context,
        uri: Uri,
        targetPx: Int,
        sourceWidth: Int = 0,
        sourceHeight: Int = 0
    ): Bitmap? {
        val requestSize = if (sourceWidth > 0 && sourceHeight > 0) {
            if (sourceWidth >= sourceHeight) {
                Size(
                    targetPx,
                    (targetPx.toFloat() * sourceHeight / sourceWidth).toInt().coerceAtLeast(1)
                )
            } else {
                Size(
                    (targetPx.toFloat() * sourceWidth / sourceHeight).toInt().coerceAtLeast(1),
                    targetPx
                )
            }
        } else {
            Size(targetPx, targetPx)
        }
        repeat(2) {
            runCatching {
                context.contentResolver.loadThumbnail(uri, requestSize, null)
            }.getOrNull()?.let { return cropToAspect(it, sourceWidth, sourceHeight) }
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
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return decodeWithImageDecoder(context, uri, targetPx)
        }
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
        if (decoded == null) return decodeWithImageDecoder(context, uri, targetPx)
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

    private fun decodeWithImageDecoder(
        context: Context,
        uri: Uri,
        targetPx: Int
    ): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(context.contentResolver, uri)
        ) { decoder, info, _ ->
            val longSide = maxOf(info.size.width, info.size.height)
            if (longSide > targetPx) {
                val ratio = targetPx.toFloat() / longSide
                decoder.setTargetSize(
                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                    (info.size.height * ratio).toInt().coerceAtLeast(1)
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
        }
    }.getOrNull()
}

fun thumbUri(item: MediaItem): Uri =
    item.uri.buildUpon().fragment(
        item.modifiedSeconds.toString() + "_" + item.sizeBytes + "_" +
            item.widthPx + "_" + item.heightPx
    ).build()

fun thumbMemoryKey(item: MediaItem, size: Int): String =
    item.uriString + "_" + size + "_" + item.modifiedSeconds + "_" + item.sizeBytes +
        "_" + item.widthPx + "x" + item.heightPx

fun thumbRequest(context: Context, item: MediaItem, sizePx: Int): ImageRequest {
    val bucket = ThumbnailDiskCache.bucketSize(sizePx)
    return ImageRequest.Builder(context)
        .data(thumbUri(item))
        .size(bucket)
        .memoryCacheKey(thumbMemoryKey(item, bucket))
        .placeholderMemoryCacheKey(thumbMemoryKey(item, if (bucket == 384) 288 else 384))
        .diskCachePolicy(CachePolicy.DISABLED)
        .crossfade(false)
        .build()
}
