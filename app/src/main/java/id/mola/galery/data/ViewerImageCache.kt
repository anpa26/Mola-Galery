package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import id.mola.galery.model.MediaItem
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

object ViewerImageCache {
    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 6)
        .coerceIn(48L * 1024 * 1024, 128L * 1024 * 1024)
        .toInt()

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.width.toLong() * value.height * 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(2)

    private fun key(item: MediaItem): String =
        "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}"

    fun get(item: MediaItem): Bitmap? =
        cache.get(key(item))?.takeIf { !it.isRecycled }

    suspend fun load(context: Context, item: MediaItem, targetLongPx: Int): Bitmap? {
        get(item)?.let { return it }
        val key = key(item)
        val deferred = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()
        try {
            val bitmap = withContext(NonCancellable + decodeDispatcher) {
                get(item) ?: runCatching {
                    val source = ImageDecoder.createSource(context.applicationContext.contentResolver, item.uri)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        val longSide = maxOf(info.size.width, info.size.height)
                        if (longSide > targetLongPx) {
                            val ratio = targetLongPx.toFloat() / longSide
                            decoder.setTargetSize(
                                (info.size.width * ratio).toInt().coerceAtLeast(1),
                                (info.size.height * ratio).toInt().coerceAtLeast(1)
                            )
                        }
                        decoder.allocator = ImageDecoder.ALLOCATOR_DEFAULT
                        decoder.isMutableRequired = false
                    }
                }.getOrNull()?.also { cache.put(key, it) }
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
