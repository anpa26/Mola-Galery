package id.mola.galery.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject

data class MediaInfoMetadata(
    val location: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null
) {
    val point: Pair<Double, Double>?
        get() {
            val lat = latitude ?: return null
            val lng = longitude ?: return null
            return if (lat in -90.0..90.0 && lng in -180.0..180.0 &&
                (lat != 0.0 || lng != 0.0)
            ) {
                lat to lng
            } else {
                null
            }
        }

    val searchText: String
        get() = location.trim()
}

private const val MEDIA_INFO_METADATA_KEY = "media_info_metadata"

fun loadMediaInfoMetadata(context: Context): Map<String, MediaInfoMetadata> {
    val raw = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getString(MEDIA_INFO_METADATA_KEY, null)
        .orEmpty()
    if (raw.isBlank()) return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        buildMap {
            val keys = root.keys()
            while (keys.hasNext()) {
                val uri = keys.next()
                val value = root.optJSONObject(uri) ?: continue
                val metadata = MediaInfoMetadata(
                    location = value.optString("location").trim(),
                    latitude = if (value.has("latitude") && !value.isNull("latitude")) {
                        value.optDouble("latitude").takeIf { !it.isNaN() }
                    } else {
                        null
                    },
                    longitude = if (value.has("longitude") && !value.isNull("longitude")) {
                        value.optDouble("longitude").takeIf { !it.isNaN() }
                    } else {
                        null
                    }
                )
                if (metadata.location.isNotBlank() || metadata.point != null) {
                    put(uri, metadata)
                }
            }
        }
    }.getOrDefault(emptyMap())
}

fun mediaInfoMetadataFor(context: Context, uri: Uri): MediaInfoMetadata {
    return loadMediaInfoMetadata(context)[uri.toString()] ?: MediaInfoMetadata()
}

fun saveMediaInfoMetadata(
    context: Context,
    uri: Uri,
    metadata: MediaInfoMetadata
) {
    val preferences = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
    val root = runCatching {
        JSONObject(preferences.getString(MEDIA_INFO_METADATA_KEY, null).orEmpty())
    }.getOrDefault(JSONObject())
    val point = metadata.point
    val clean = MediaInfoMetadata(
        location = metadata.location.trim(),
        latitude = point?.first,
        longitude = point?.second
    )
    if (clean.location.isBlank() && clean.point == null) {
        root.remove(uri.toString())
    } else {
        val value = JSONObject().put("location", clean.location)
        if (point != null) {
            value.put("latitude", point.first)
            value.put("longitude", point.second)
        }
        root.put(uri.toString(), value)
    }
    preferences.edit()
        .putString(MEDIA_INFO_METADATA_KEY, root.toString())
        .apply()
}
