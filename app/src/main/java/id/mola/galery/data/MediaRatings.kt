package id.mola.galery.data

import android.content.Context

fun loadMediaRatings(context: Context): Map<String, Int> =
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getStringSet("media_ratings", emptySet())
        .orEmpty()
        .mapNotNull { entry ->
            val separator = entry.lastIndexOf('\t')
            if (separator <= 0) {
                null
            } else {
                val rating = entry.substring(separator + 1).toIntOrNull()
                    ?.takeIf { it in 1..5 }
                rating?.let { entry.substring(0, separator) to it }
            }
        }
        .toMap()

fun saveMediaRatings(context: Context, ratings: Map<String, Int>) {
    context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .edit()
        .putStringSet(
            "media_ratings",
            ratings.map { (uri, rating) -> "$uri\t$rating" }.toSet()
        )
        .apply()
}
