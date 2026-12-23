package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import id.mola.galery.model.MediaItem
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

object ThumbMemoryCache {
    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 8)
        .coerceIn(32L * 1024 * 1024, 96L * 1024 * 1024)
        .toInt()

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(
        (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
    )
    private val allBuckets = listOf(720, 512, 384, 288, 216, 180, 144)

    fun get(item: MediaItem, sizePx: Int): Bitmap? {
        val bucket = ThumbnailDiskCache.bucketSize(sizePx)
        return cache.get(thumbMemoryKey(item, bucket))?.takeIf { !it.isRecycled }
    }

    fun getAny(item: MediaItem, sizePx: Int): Bitmap? {
        get(item, sizePx)?.let { return it }
        val bucket = ThumbnailDiskCache.bucketSize(sizePx)
        val ordered = allBuckets.filter { it < bucket } + allBuckets.filter { it > bucket }.reversed()
        for (fallback in ordered) {
            cache.get(thumbMemoryKey(item, fallback))?.takeIf { !it.isRecycled }?.let { return it }
        }
        return null
    }

    suspend fun load(context: Context, item: MediaItem, sizePx: Int): Bitmap? {
        val bucket = ThumbnailDiskCache.bucketSize(sizePx)
        get(item, bucket)?.let { return it }
        val key = thumbMemoryKey(item, bucket)
        val deferred = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()
        try {
            val bitmap = withContext(NonCancellable + decodeDispatcher) {
                get(item, bucket) ?: ThumbnailDiskCache.load(
                    context.applicationContext,
                    item.uri,
                    bucket,
                    item.modifiedSeconds,
                    item.sizeBytes,
                    item.widthPx,
                    item.heightPx
                )?.also { cache.put(key, it) }
            }
            deferred.complete(bitmap)
            return bitmap
        } catch (error: Throwable) {
            deferred.complete(null)
            if (error is CancellationException) throw error
            return null
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    fun trimToFraction(fraction: Float) {
        cache.trimToSize((maxBytes * fraction.coerceIn(0f, 1f)).toInt())
    }
}
