package id.mola.galery.data

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import id.mola.galery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Bucket thumbnail size matching the grid cell for the column count, so
// a 5-column grid decodes 216px instead of 384px (MIUI sizes thumbnails
// exactly to the cell). Buckets keep cache variants per photo small.
fun gridThumbSize(screenWidthPx: Int, columns: Int): Int =
    ThumbnailDiskCache.bucketSize(screenWidthPx / columns.coerceAtLeast(1))

// Warms Coil's memory cache and Mola's JPEG thumbnail disk cache for
// items just outside the viewport, so scrolling reveals finished
// thumbnails instead of starting loads. Concurrency 8 like MIUI's Glide
// executors; callers cancel via collectLatest when the viewport moves
// and pause during fast flings.
suspend fun prefetchThumbnails(
    context: Context,
    items: List<MediaItem>,
    thumbSize: Int,
    alreadyPrefetched: MutableSet<String>
) {
    val pending = items.filter { it.uriString + "@" + thumbSize !in alreadyPrefetched }
    if (pending.isEmpty()) return
    if (alreadyPrefetched.size > 3000) alreadyPrefetched.clear()
    val imageLoader = SingletonImageLoader.get(context)
    val gate = Semaphore(8)
    coroutineScope {
        pending.map { item ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val result = runCatching {
                        imageLoader.execute(
                            ImageRequest.Builder(context)
                                .data(thumbUri(item))
                                .size(thumbSize)
                                .crossfade(false)
                                .diskCachePolicy(CachePolicy.DISABLED)
                                .build()
                        )
                    }.getOrNull()
                    // Only mark done after a completed load. Marking before
                    // would permanently skip items whose prefetch was
                    // cancelled by the next scroll range.
                    if (result != null) alreadyPrefetched += item.uriString + "@" + thumbSize
                }
            }
        }.awaitAll()
    }
}
