package id.mola.galery.data

import android.net.Uri
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.Dimension

// Thumbnails come from Mola's own JPEG disk cache (ThumbnailDiskCache),
// read before any MediaProvider IPC, like MIUI Gallery's Glide disk
// cache. Sizes are bucketed (216/288/384/512/720) so column changes do
// not explode cache variants.
class MediaThumbnailFetcher(
    private val uri: Uri,
    private val options: Options,
    private val targetPx: Int
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val fragment = uri.fragment.orEmpty()
        val modified = fragment.substringBefore('_').toLongOrNull() ?: 0L
        val sizeBytes = fragment.substringAfter('_', "").toLongOrNull() ?: 0L
        val cleanUri = uri.buildUpon().fragment(null).build()
        val bucket = ThumbnailDiskCache.bucketSize(targetPx)
        val bitmap = ThumbnailDiskCache.load(
            options.context, cleanUri, bucket, modified, sizeBytes
        ) ?: return null
        return ImageFetchResult(
            image = bitmap.asImage(shareable = true),
            isSampled = true,
            dataSource = DataSource.DISK
        )
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != "content" || data.authority != "media") return null
            val width = (options.size.width as? Dimension.Pixels)?.px ?: return null
            val height = (options.size.height as? Dimension.Pixels)?.px ?: return null
            val target = maxOf(width, height)
            // Thumbnails only. Full-size viewer/editor requests keep the
            // normal Coil decode path.
            if (target <= 0 || target > 720) return null
            return MediaThumbnailFetcher(data, options, target)
        }
    }
}
