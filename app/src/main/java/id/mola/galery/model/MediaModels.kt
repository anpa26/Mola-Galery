package id.mola.galery.model

import android.net.Uri
import androidx.compose.runtime.Immutable

@Immutable
data class MediaItem(
    val uri: Uri,
    val name: String,
    val timestampSeconds: Long,
    val video: Boolean,
    val durationMs: Long,
    val album: String,
    val dateTakenMillis: Long = 0L,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val ownerPackage: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val modifiedSeconds: Long = 0L,
    val sizeBytes: Long = 0L,
    val trashed: Boolean = false,
    val vaultId: String? = null
) {
    val uriString: String = uri.toString()
}
