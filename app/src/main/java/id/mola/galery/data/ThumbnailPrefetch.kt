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

fun gridThumbSize(screenWidthPx: Int, columns: Int): Int =
    ThumbnailDiskCache.bucketSize(screenWidthPx / columns.coerceAtLeast(1))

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
    val gate = Semaphore(4)
    coroutineScope {
        pending.map { item ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val result = runCatching {
                        imageLoader.execute(
                            ImageRequest.Builder(context)
                                .data(thumbUri(item))
                                .size(thumbSize)
                                .memoryCacheKey(thumbMemoryKey(item, thumbSize))
                                .crossfade(false)
                                .diskCachePolicy(CachePolicy.DISABLED)
                                .build()
                        )
                    }.getOrNull()
                    if (result != null) alreadyPrefetched += item.uriString + "@" + thumbSize
                }
            }
        }.awaitAll()
    }
}
