package id.mola.galery.data

import android.content.Context
import android.net.Uri

const val RECENTLY_SHARED_KEY = "recently_shared_uris"
const val RECENTLY_VIEWED_KEY = "recently_viewed_uris"

fun loadRecentMediaUris(context: Context, key: String): List<String> {
    val stored = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getString(key, "")
        .orEmpty()
    if (stored.isBlank()) return emptyList()
    return stored.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

fun recordRecentMedia(context: Context, key: String, uris: Collection<Uri>): List<String> {
    if (uris.isEmpty()) return loadRecentMediaUris(context, key)
    val updated = (uris.map { it.toString() } + loadRecentMediaUris(context, key))
        .distinct()
        .take(200)
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .edit()
        .putString(key, updated.joinToString("\n"))
        .apply()
    return updated
}
