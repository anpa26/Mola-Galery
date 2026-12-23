package id.mola.galery.data

import android.content.Context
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
    val pending = items.filter {
        ThumbMemoryCache.get(it, thumbSize) == null &&
            it.uriString + "@" + thumbSize !in alreadyPrefetched
    }
    if (pending.isEmpty()) return
    if (alreadyPrefetched.size > 3000) alreadyPrefetched.clear()
    val gate = Semaphore((Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 2))
    coroutineScope {
        pending.map { item ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val result = runCatching {
                        ThumbMemoryCache.load(context, item, thumbSize)
                    }.getOrNull()
                    if (result != null) alreadyPrefetched += item.uriString + "@" + thumbSize
                }
            }
        }.awaitAll()
    }
}
