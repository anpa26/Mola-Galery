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

class MediaThumbnailFetcher(
    private val uri: Uri,
    private val options: Options,
    private val targetPx: Int
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val parts = uri.fragment.orEmpty().split('_')
        val modified = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val sizeBytes = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val sourceWidth = parts.getOrNull(2)?.toIntOrNull() ?: 0
        val sourceHeight = parts.getOrNull(3)?.toIntOrNull() ?: 0
        val cleanUri = uri.buildUpon().fragment(null).build()
        val bucket = ThumbnailDiskCache.bucketSize(targetPx)
        val bitmap = ThumbnailDiskCache.load(
            options.context, cleanUri, bucket, modified, sizeBytes, sourceWidth, sourceHeight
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
            if (target <= 0 || target > 720) return null
            return MediaThumbnailFetcher(data, options, target)
        }
    }
}
