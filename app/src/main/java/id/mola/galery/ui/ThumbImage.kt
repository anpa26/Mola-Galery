package id.mola.galery.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import id.mola.galery.data.ThumbMemoryCache
import id.mola.galery.data.ThumbnailDiskCache
import id.mola.galery.data.thumbMemoryKey
import id.mola.galery.model.MediaItem
import kotlinx.coroutines.delay

@Composable
fun ThumbImage(
    item: MediaItem,
    sizePx: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    colorFilter: ColorFilter? = null,
    synchronousOnly: Boolean = false
) {
    val context = LocalContext.current
    val bucket = ThumbnailDiskCache.bucketSize(sizePx)
    val key = thumbMemoryKey(item, bucket)
    var bitmap by remember(key) {
        mutableStateOf<Bitmap?>(ThumbMemoryCache.getAny(item, bucket))
    }
    LaunchedEffect(key) {
        if (synchronousOnly) return@LaunchedEffect
        ThumbMemoryCache.get(item, bucket)?.let {
            bitmap = it
            return@LaunchedEffect
        }
        repeat(3) { attempt ->
            val loaded = ThumbMemoryCache.load(context, item, bucket)
            if (loaded != null) {
                bitmap = loaded
                return@LaunchedEffect
            }
            if (attempt < 2) delay(350)
        }
    }
    val current = bitmap
    if (current != null && !current.isRecycled) {
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = contentScale,
            colorFilter = colorFilter,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier)
    }
}
