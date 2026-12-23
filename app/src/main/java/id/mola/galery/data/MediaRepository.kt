package id.mola.galery.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import id.mola.galery.model.MediaItem

const val MOLA_TRASH_PREFIX = ".trash-mola."
const val MOLA_HIDE_PREFIX = ".hide-mola."

fun isMolaTrashName(name: String): Boolean = name.startsWith(MOLA_TRASH_PREFIX)

fun isMolaHideName(name: String): Boolean = name.startsWith(MOLA_HIDE_PREFIX)

fun molaTrashName(name: String): String =
    if (isMolaTrashName(name)) name else MOLA_TRASH_PREFIX + name

fun molaHideName(name: String): String =
    if (isMolaHideName(name)) name else MOLA_HIDE_PREFIX + name

fun restoredMolaName(name: String): String =
    if (isMolaTrashName(name)) name.removePrefix(MOLA_TRASH_PREFIX) else name

fun unhiddenMolaName(name: String): String =
    if (isMolaHideName(name)) name.removePrefix(MOLA_HIDE_PREFIX) else name

fun displayMolaName(name: String): String {
    var result = name
    while (isMolaTrashName(result) || isMolaHideName(result)) {
        result = restoredMolaName(unhiddenMolaName(result))
    }
    return result
}

fun molaPlainIdentity(item: MediaItem, includeNormal: Boolean = false): String? {
    if (item.sizeBytes <= 0L) return null
    if (!includeNormal && !isMolaHideName(item.name) &&
        !isMolaTrashName(item.name) && item.vaultId == null
    ) {
        return null
    }
    return listOf(
        displayMolaName(item.name).lowercase(),
        item.sizeBytes.toString(),
        item.dateTakenMillis.toString(),
        item.widthPx.toString(),
        item.heightPx.toString(),
        item.video.toString()
    ).joinToString("|")
}

fun distinctMolaPlainItems(
    items: List<MediaItem>,
    includeNormal: Boolean = false
): List<MediaItem> {
    val seenUris = mutableSetOf<String>()
    val seenIdentities = mutableSetOf<String>()
    return items.filter { item ->
        if (!seenUris.add(item.uriString)) return@filter false
        val identity = molaPlainIdentity(item, includeNormal) ?: return@filter true
        seenIdentities.add(identity)
    }
}

private fun cleanupProvenEmptyMolaRow(context: Context, item: MediaItem) {
    if (!isMolaHideName(item.name) && !isMolaTrashName(item.name)) return
    if (readableMediaLength(context, item.uri) != 0L) return
    val pending = runCatching {
        context.contentResolver.query(
            item.uri,
            arrayOf(MediaStore.MediaColumns.IS_PENDING),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) != 0 else false
        } ?: false
    }.getOrDefault(false)
    if (pending) return
    runCatching {
        context.contentResolver.delete(item.uri, null, null) > 0
    }.getOrDefault(false)
    removeRescuePreferenceUris(context, listOf(item.uri))
}

fun loadMedia(context: Context): List<MediaItem>? {
    val images = loadFromCollection(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false) ?: return null
    val videos = loadFromCollection(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true) ?: return null
    val trashAnchors = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getStringSet("mola_trash", emptySet())
        .orEmpty()
        .map { canonicalHiddenUri(it).toString() }
        .toSet()
    val hiddenAnchors = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getStringSet("hidden", emptySet())
        .orEmpty()
        .map { canonicalHiddenUri(it).toString() }
        .toSet()
    val listed = (images + videos)
        .filterNot {
            it.trashed || isMolaTrashName(it.name) || it.uriString in trashAnchors
        }
        .mapNotNull { item ->
            if (isMolaHideName(item.name) || item.uriString in hiddenAnchors) {
                val validated = validatedRescueItem(context, item)
                if (validated == null) cleanupProvenEmptyMolaRow(context, item)
                validated
            } else {
                item
            }
        }
    val listedUris = listed.map { it.uriString }.toSet()
    val rescued = rescuePlainItems(context, "hidden")
        .filterNot { it.trashed || isMolaTrashName(it.name) || it.uriString in listedUris }
    return distinctMolaPlainItems(listed + rescued)
        .sortedByDescending { it.timestampSeconds }
}

fun specificMediaStoreUris(uris: List<Uri>): List<Uri> = uris.mapNotNull { uri ->
    val id = uri.lastPathSegment?.toLongOrNull()
    if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY && id != null && id > 0) {
        uri.buildUpon().clearQuery().fragment(null).build()
    } else {
        null
    }
}

fun canManageMedia(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 31 && MediaStore.canManageMedia(context)

fun loadMediaFirst(context: Context, limit: Int = 60): List<MediaItem>? {
    val images = loadFromCollection(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, limit) ?: return null
    val videos = loadFromCollection(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, limit) ?: return null
    return (images + videos)
        .filterNot { it.trashed || isMolaTrashName(it.name) }
        .sortedByDescending { it.timestampSeconds }
        .take(limit)
}

fun loadTrash(context: Context): List<MediaItem>? {
    val images = loadFromCollection(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false) ?: return null
    val videos = loadFromCollection(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true) ?: return null
    val listed = (images + videos)
        .filter { it.trashed || isMolaTrashName(it.name) }
        .mapNotNull { item ->
            val validated = validatedRescueItem(context, item)
            if (validated == null) cleanupProvenEmptyMolaRow(context, item)
            validated
        }
    val listedUris = listed.map { it.uriString }.toSet()
    val rescued = rescuePlainItems(context, "trash")
        .filterNot { it.uriString in listedUris }
    return distinctMolaPlainItems(listed + rescued, includeNormal = true)
        .sortedByDescending { it.timestampSeconds }
}

fun loadMediaItemByUri(context: Context, uri: Uri): MediaItem? {
    val video = uri.pathSegments.contains("video")
    val columns = mutableListOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_TAKEN,
        MediaStore.MediaColumns.WIDTH,
        MediaStore.MediaColumns.HEIGHT,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.SIZE
    )
    if (video) columns += MediaStore.Video.Media.DURATION
    if (Build.VERSION.SDK_INT >= 30) {
        columns += MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        columns += MediaStore.MediaColumns.IS_TRASHED
    }
    if (!video) {
        columns += MediaStore.Images.Media.LATITUDE
        columns += MediaStore.Images.Media.LONGITUDE
    }
    val cursor = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
            context.contentResolver.query(uri, columns.toTypedArray(), queryArgs, null)
        } else {
            context.contentResolver.query(uri, columns.toTypedArray(), null, null, null)
        }
    }.getOrNull() ?: return loadMediaItemFromFiles(context, uri)
    return cursor.use { k ->
        if (!k.moveToFirst()) return@use loadMediaItemFromFiles(context, uri)
        fun index(name: String) = k.getColumnIndex(name)
        fun longValue(name: String): Long {
            val i = index(name)
            return if (i >= 0 && !k.isNull(i)) k.getLong(i) else 0L
        }
        fun intValue(name: String): Int {
            val i = index(name)
            return if (i >= 0 && !k.isNull(i)) k.getInt(i) else 0
        }
        fun stringValue(name: String): String {
            val i = index(name)
            return if (i >= 0) k.getString(i).orEmpty() else ""
        }
        val id = longValue(MediaStore.MediaColumns._ID)
        if (id <= 0) return@use loadMediaItemFromFiles(context, uri)
        val collection = if (video) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        MediaItem(
            uri = ContentUris.withAppendedId(collection, id),
            name = stringValue(MediaStore.MediaColumns.DISPLAY_NAME).ifBlank { "Untitled" },
            timestampSeconds = longValue(MediaStore.MediaColumns.DATE_ADDED),
            video = video,
            durationMs = if (video) longValue(MediaStore.Video.Media.DURATION) else 0L,
            album = stringValue(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME).ifBlank { "More" },
            dateTakenMillis = longValue(MediaStore.MediaColumns.DATE_TAKEN),
            widthPx = intValue(MediaStore.MediaColumns.WIDTH),
            heightPx = intValue(MediaStore.MediaColumns.HEIGHT),
            ownerPackage = stringValue(MediaStore.MediaColumns.OWNER_PACKAGE_NAME),
            lat = if (!video) {
                val i = index(MediaStore.Images.Media.LATITUDE)
                if (i >= 0 && !k.isNull(i)) k.getDouble(i) else 0.0
            } else 0.0,
            lng = if (!video) {
                val i = index(MediaStore.Images.Media.LONGITUDE)
                if (i >= 0 && !k.isNull(i)) k.getDouble(i) else 0.0
            } else 0.0,
            modifiedSeconds = longValue(MediaStore.MediaColumns.DATE_MODIFIED),
            sizeBytes = longValue(MediaStore.MediaColumns.SIZE),
            trashed = intValue(MediaStore.MediaColumns.IS_TRASHED) != 0
        )
    }
}

private fun loadMediaItemFromFiles(context: Context, uri: Uri): MediaItem? {
    val id = uri.lastPathSegment?.toLongOrNull() ?: return null
    if (id <= 0) return null
    val columns = mutableListOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_TAKEN,
        MediaStore.MediaColumns.WIDTH,
        MediaStore.MediaColumns.HEIGHT,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.SIZE,
        MediaStore.Files.FileColumns.MEDIA_TYPE
    )
    if (Build.VERSION.SDK_INT >= 30) {
        columns += MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        columns += MediaStore.MediaColumns.IS_TRASHED
    }
    val selection = MediaStore.MediaColumns._ID + " = ?"
    val selectionArgs = arrayOf(id.toString())
    val cursor = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                putString(
                    android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                    selection
                )
                putStringArray(
                    android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    selectionArgs
                )
            }
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                columns.toTypedArray(),
                queryArgs,
                null
            )
        } else {
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                columns.toTypedArray(),
                selection,
                selectionArgs,
                null
            )
        }
    }.getOrNull() ?: return null
    return cursor.use { k ->
        if (!k.moveToFirst()) return@use null
        fun index(name: String) = k.getColumnIndex(name)
        fun longValue(name: String): Long {
            val i = index(name)
            return if (i >= 0 && !k.isNull(i)) k.getLong(i) else 0L
        }
        fun intValue(name: String): Int {
            val i = index(name)
            return if (i >= 0 && !k.isNull(i)) k.getInt(i) else 0
        }
        fun stringValue(name: String): String {
            val i = index(name)
            return if (i >= 0) k.getString(i).orEmpty() else ""
        }
        val mediaType = intValue(MediaStore.Files.FileColumns.MEDIA_TYPE)
        val video = when (mediaType) {
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> true
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> false
            else -> uri.pathSegments.contains("video")
        }
        val collection = if (video) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        MediaItem(
            uri = ContentUris.withAppendedId(collection, id),
            name = stringValue(MediaStore.MediaColumns.DISPLAY_NAME).ifBlank { "Untitled" },
            timestampSeconds = longValue(MediaStore.MediaColumns.DATE_ADDED),
            video = video,
            durationMs = 0L,
            album = stringValue(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME).ifBlank { "More" },
            dateTakenMillis = longValue(MediaStore.MediaColumns.DATE_TAKEN),
            widthPx = intValue(MediaStore.MediaColumns.WIDTH),
            heightPx = intValue(MediaStore.MediaColumns.HEIGHT),
            ownerPackage = stringValue(MediaStore.MediaColumns.OWNER_PACKAGE_NAME),
            modifiedSeconds = longValue(MediaStore.MediaColumns.DATE_MODIFIED),
            sizeBytes = longValue(MediaStore.MediaColumns.SIZE),
            trashed = intValue(MediaStore.MediaColumns.IS_TRASHED) != 0
        )
    }
}

fun readableMediaLength(context: Context, uri: Uri): Long? {
    val statSize = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
    }.getOrNull()
    if (statSize != null && statSize > 0L) return statSize
    val firstByte = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.read() }
    }.getOrNull() ?: return statSize?.takeIf { it == 0L }
    return if (firstByte < 0) 0L else 1L
}

private fun decodedImageBounds(context: Context, uri: Uri): Pair<Int, Int>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
    }
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        return bounds.outWidth to bounds.outHeight
    }
    return runCatching {
        var width = 0
        var height = 0
        val bitmap = ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(context.contentResolver, uri)
        ) { decoder, info, _ ->
            width = info.size.width
            height = info.size.height
            decoder.setTargetSize(1, 1)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        bitmap.recycle()
        if (width > 0 && height > 0) width to height else null
    }.getOrNull()
}

private fun validatedRescueItem(context: Context, item: MediaItem): MediaItem? {
    val length = readableMediaLength(context, item.uri) ?: return null
    if (length <= 0L) return null
    val sizeBytes = if (length > 1L) length else item.sizeBytes
    if (sizeBytes <= 0L) return null
    if (item.video) {
        return item.copy(sizeBytes = sizeBytes)
    }
    val bounds = decodedImageBounds(context, item.uri) ?: return null
    return item.copy(
        sizeBytes = sizeBytes,
        widthPx = bounds.first,
        heightPx = bounds.second
    )
}

private fun anchoredRescueItem(context: Context, kind: String, uri: Uri): MediaItem? {
    val length = readableMediaLength(context, uri) ?: return null
    if (length <= 0L) return null
    val video = uri.pathSegments.contains("video")
    val prefix = if (kind == "hidden") MOLA_HIDE_PREFIX else MOLA_TRASH_PREFIX
    val mimeType = runCatching { context.contentResolver.getType(uri) }
        .getOrNull()
        .orEmpty()
        .lowercase()
    val extension = when (mimeType) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/gif" -> "gif"
        "image/avif" -> "avif"
        "image/bmp", "image/x-ms-bmp" -> "bmp"
        "video/quicktime" -> "mov"
        "video/x-matroska" -> "mkv"
        "video/webm" -> "webm"
        else -> if (video) "mp4" else "jpg"
    }
    val bounds = if (video) null else decodedImageBounds(context, uri) ?: return null
    return MediaItem(
        uri = uri,
        name = prefix + "Recovered." + extension,
        timestampSeconds = 0L,
        video = video,
        durationMs = 0L,
        album = "More",
        widthPx = bounds?.first ?: 0,
        heightPx = bounds?.second ?: 0,
        sizeBytes = length
    )
}

private fun rescuePreferenceKey(kind: String): String =
    if (kind == "hidden") "hidden" else "mola_trash"

private fun rescueItemsFromFiles(context: Context, kind: String): List<MediaItem> {
    val prefix = if (kind == "hidden") MOLA_HIDE_PREFIX else MOLA_TRASH_PREFIX
    val columns = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_TAKEN,
        MediaStore.MediaColumns.WIDTH,
        MediaStore.MediaColumns.HEIGHT,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.SIZE,
        MediaStore.Files.FileColumns.MEDIA_TYPE
    )
    val selection = MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?"
    val selectionArgs = arrayOf(prefix + "%")
    val cursor = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(
                    android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    selectionArgs
                )
            }
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                columns,
                queryArgs,
                null
            )
        } else {
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                columns,
                selection,
                selectionArgs,
                null
            )
        }
    }.getOrNull() ?: return emptyList()
    val result = mutableListOf<MediaItem>()
    cursor.use { k ->
        fun index(name: String) = k.getColumnIndex(name)
        while (k.moveToNext()) {
            val mediaTypeIndex = index(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val mediaType = if (mediaTypeIndex >= 0) k.getInt(mediaTypeIndex) else 0
            val nameIndex = index(MediaStore.MediaColumns.DISPLAY_NAME)
            val storedName = if (nameIndex >= 0) k.getString(nameIndex).orEmpty() else ""
            val video = when (mediaType) {
                MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> true
                MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> false
                else -> storedName.substringAfterLast('.', "").lowercase() in
                    setOf("mp4", "mov", "mkv", "webm", "3gp", "avi")
            }
            val idIndex = index(MediaStore.MediaColumns._ID)
            if (idIndex < 0) continue
            val id = k.getLong(idIndex)
            val collection = if (video) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val direct = loadMediaItemByUri(
                context,
                ContentUris.withAppendedId(collection, id)
            )
            if (direct != null) result += direct
        }
    }
    return result
}

fun rescuePlainItems(context: Context, kind: String): List<MediaItem> {
    val stored = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getStringSet(rescuePreferenceKey(kind), emptySet())
        .orEmpty()
    val emptyAnchors = mutableListOf<Uri>()
    val fromPreference = stored.mapNotNull { raw ->
        val uri = canonicalHiddenUri(raw)
        val direct = loadMediaItemByUri(context, uri)
            ?.let { validatedRescueItem(context, it) }
        val rescued = direct ?: anchoredRescueItem(context, kind, uri)
        if (rescued == null && readableMediaLength(context, uri) == 0L) {
            emptyAnchors += uri
        }
        rescued
    }
    if (emptyAnchors.isNotEmpty()) {
        removeRescuePreferenceUris(context, emptyAnchors)
    }
    val fromFiles = rescueItemsFromFiles(context, kind)
        .mapNotNull { item ->
            val validated = validatedRescueItem(context, item)
            if (validated == null) cleanupProvenEmptyMolaRow(context, item)
            validated
        }
    return distinctMolaPlainItems(fromPreference + fromFiles, includeNormal = true)
}

fun saveRescuePreferenceUri(context: Context, kind: String, uri: Uri): Boolean {
    val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
    val key = rescuePreferenceKey(kind)
    val kept = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
    kept += uri.toString()
    return prefs.edit().putStringSet(key, kept).commit()
}

fun removeRescuePreferenceUris(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val prefs = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
    val removed = uris.map { it.toString() }.toSet()
    val editor = prefs.edit()
    for (key in listOf("hidden", "mola_trash")) {
        val kept = prefs.getStringSet(key, emptySet())
            .orEmpty()
            .filterNot { canonicalHiddenUri(it).toString() in removed }
            .toSet()
        editor.putStringSet(key, kept)
    }
    editor.commit()
}

fun loadFromCollection(context: Context, collectionUri: Uri, video: Boolean, limit: Int = 0): List<MediaItem>? {
    val columns = mutableListOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_TAKEN,
        MediaStore.MediaColumns.WIDTH,
        MediaStore.MediaColumns.HEIGHT,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.SIZE
    )
    if (video) columns += MediaStore.Video.Media.DURATION
    if (Build.VERSION.SDK_INT >= 30) {
        columns += MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        columns += MediaStore.MediaColumns.IS_TRASHED
    }
    if (!video) {
        columns += MediaStore.Images.Media.LATITUDE
        columns += MediaStore.Images.Media.LONGITUDE
    }
    val result = mutableListOf<MediaItem>()
    val cursor = if (Build.VERSION.SDK_INT >= 30) {
        val queryArgs = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            putStringArray(android.content.ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.MediaColumns.DATE_ADDED))
            putInt(android.content.ContentResolver.QUERY_ARG_SORT_DIRECTION, android.content.ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            if (limit > 0) putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        runCatching { context.contentResolver.query(collectionUri, columns.toTypedArray(), queryArgs, null) }.getOrNull()
    } else {
        runCatching {
            context.contentResolver.query(
                collectionUri,
                columns.toTypedArray(),
                null,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC" + if (limit > 0) " LIMIT " + limit else ""
            )
        }.getOrNull()
    }
    if (cursor == null) return null
    cursor.use { k ->
        fun index(name: String) = k.getColumnIndex(name)
        val idIndex = index(MediaStore.MediaColumns._ID)
        val nameIndex = index(MediaStore.MediaColumns.DISPLAY_NAME)
        val timestampIndex = index(MediaStore.MediaColumns.DATE_ADDED)
        val albumIndex = index(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val dateTakenIndex = index(MediaStore.MediaColumns.DATE_TAKEN)
        val widthIndex = index(MediaStore.MediaColumns.WIDTH)
        val heightIndex = index(MediaStore.MediaColumns.HEIGHT)
        val durationIndex = if (video) index(MediaStore.Video.Media.DURATION) else -1
        val ownerIndex = if (Build.VERSION.SDK_INT >= 30) index(MediaStore.MediaColumns.OWNER_PACKAGE_NAME) else -1
        val trashedIndex = if (Build.VERSION.SDK_INT >= 30) index(MediaStore.MediaColumns.IS_TRASHED) else -1
        val modifiedIndex = index(MediaStore.MediaColumns.DATE_MODIFIED)
        val sizeIndex = index(MediaStore.MediaColumns.SIZE)
        val latIndex = if (!video) index(MediaStore.Images.Media.LATITUDE) else -1
        val lngIndex = if (!video) index(MediaStore.Images.Media.LONGITUDE) else -1
        while (k.moveToNext()) {
            val id = k.getLong(idIndex)
            result += MediaItem(
                uri = ContentUris.withAppendedId(collectionUri, id),
                name = if (nameIndex >= 0) k.getString(nameIndex) ?: "Untitled" else "Untitled",
                timestampSeconds = if (timestampIndex >= 0) k.getLong(timestampIndex) else 0L,
                video = video,
                durationMs = if (durationIndex >= 0) k.getLong(durationIndex) else 0L,
                album = if (albumIndex >= 0) k.getString(albumIndex) ?: "More" else "More",
                dateTakenMillis = if (dateTakenIndex >= 0) k.getLong(dateTakenIndex) else 0L,
                widthPx = if (widthIndex >= 0) k.getInt(widthIndex) else 0,
                heightPx = if (heightIndex >= 0) k.getInt(heightIndex) else 0,
                ownerPackage = if (ownerIndex >= 0) k.getString(ownerIndex).orEmpty() else "",
                lat = if (latIndex >= 0) k.getDouble(latIndex) else 0.0,
                lng = if (lngIndex >= 0) k.getDouble(lngIndex) else 0.0,
                modifiedSeconds = if (modifiedIndex >= 0) k.getLong(modifiedIndex) else 0L,
                sizeBytes = if (sizeIndex >= 0) k.getLong(sizeIndex) else 0L,
                trashed = trashedIndex >= 0 && k.getInt(trashedIndex) != 0
            )
        }
    }
    return result
}

fun deleteMediaDirectly(context: Context, items: List<MediaItem>): List<Uri> {
    val remaining = mutableListOf<Uri>()
    for (item in items) {
        if (item.vaultId != null) {
            MolaVault.deleteEntry(context, item.vaultId)
            continue
        }
        val owned = Build.VERSION.SDK_INT < 30 || item.ownerPackage == context.packageName || canManageMedia(context)
        val deleted = owned && runCatching {
            context.contentResolver.delete(item.uri, null, null) > 0
        }.getOrDefault(false)
        if (!deleted) remaining += item.uri
    }
    return remaining
}

fun trashMediaDirectly(context: Context, items: List<MediaItem>, trash: Boolean): List<Uri> {
    if (Build.VERSION.SDK_INT < 30) return items.map { it.uri }
    val remaining = mutableListOf<Uri>()
    for (item in items) {
        val owned = item.ownerPackage == context.packageName || canManageMedia(context)
        val updated = owned && runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_TRASHED, if (trash) 1 else 0)
            }
            context.contentResolver.update(item.uri, values, null, null) > 0
        }.getOrDefault(false)
        if (!updated) remaining += item.uri
    }
    return remaining
}

private fun displayNameTaken(context: Context, item: MediaItem, name: String): Boolean {
    val collectionUri = if (item.video) {
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    } else {
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }
    val cursor = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                putString(
                    android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                    MediaStore.MediaColumns.DISPLAY_NAME + " = ?"
                )
                putStringArray(
                    android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    arrayOf(name)
                )
            }
            context.contentResolver.query(
                collectionUri,
                arrayOf(MediaStore.MediaColumns._ID),
                queryArgs,
                null
            )
        } else {
            context.contentResolver.query(
                collectionUri,
                arrayOf(MediaStore.MediaColumns._ID),
                MediaStore.MediaColumns.DISPLAY_NAME + " = ?",
                arrayOf(name),
                null
            )
        }
    }.getOrNull() ?: return false
    return cursor.use { k ->
        val ownId = item.uri.lastPathSegment
        var taken = false
        while (k.moveToNext()) {
            if (k.getLong(0).toString() != ownId) taken = true
        }
        taken
    }
}

private fun uniqueDisplayName(context: Context, item: MediaItem, wanted: String): String {
    if (!displayNameTaken(context, item, wanted)) return wanted
    val dot = wanted.lastIndexOf('.')
    val base = if (dot > 0) wanted.substring(0, dot) else wanted
    val extension = if (dot > 0) wanted.substring(dot) else ""
    var suffix = 1
    while (true) {
        val candidate = base + " (" + suffix + ")" + extension
        if (!displayNameTaken(context, item, candidate)) return candidate
        suffix++
    }
}

private fun renameMedia(context: Context, item: MediaItem, wanted: String): Boolean {
    if (item.name == wanted) return true
    val target = uniqueDisplayName(context, item, wanted)
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, target)
        }
        context.contentResolver.update(item.uri, values, null, null) > 0
    }.getOrDefault(false)
}

fun moveToMolaTrash(context: Context, items: List<MediaItem>): List<Uri> {
    val remaining = mutableListOf<Uri>()
    for (item in items) {
        if (item.vaultId != null || isMolaTrashName(item.name)) continue
        if (MolaCode.encryptionEnabled(context)) {
            val result = MolaVault.encryptItem(context, item, "trash")
            if (result == null) {
                remaining += item.uri
            } else if (result.second != null) {
                remaining += result.second!!
            }
        } else if (!renameMedia(context, item, molaTrashName(item.name))) {
            remaining += item.uri
        }
    }
    return remaining
}

fun restoreFromMolaTrash(context: Context, items: List<MediaItem>): List<Uri> {
    val vaultItems = items.filter { it.vaultId != null }
    val renamed = items.filter { it.vaultId == null && isMolaTrashName(it.name) }
    val systemTrashed = items.filter { it.vaultId == null && !isMolaTrashName(it.name) }
    val remaining = mutableListOf<Uri>()
    for (item in vaultItems) {
        MolaVault.restoreEntry(context, item.vaultId!!)
    }
    val restored = mutableListOf<Uri>()
    for (item in renamed) {
        if (renameMedia(context, item, restoredMolaName(item.name))) restored += item.uri
    }
    val systemRemaining = trashMediaDirectly(context, systemTrashed, false)
    restored += systemTrashed.map { it.uri }.filterNot { it in systemRemaining }
    removeRescuePreferenceUris(context, restored)
    remaining += systemRemaining
    return remaining
}

fun hideMedia(context: Context, item: MediaItem, allowEncryption: Boolean = true): Boolean {
    if (item.vaultId != null || isMolaHideName(item.name)) return true
    if (allowEncryption && MolaCode.encryptionEnabled(context)) {
        val result = MolaVault.encryptItem(context, item, "hidden") ?: return false
        return result.second == null
    }
    return renameMedia(context, item, molaHideName(item.name))
}

fun unhideMedia(context: Context, item: MediaItem): Boolean {
    if (item.vaultId != null) return MolaVault.restoreEntry(context, item.vaultId)
    val renamed = !isMolaHideName(item.name) ||
        renameMedia(context, item, unhiddenMolaName(item.name))
    if (renamed) removeRescuePreferenceUris(context, listOf(item.uri))
    return renamed
}

data class ExistingEncryptionResult(
    val total: Int,
    val encrypted: Int,
    val failed: Int,
    val pendingIds: List<String>,
    val pendingUris: List<Uri>
)

fun canonicalHiddenUri(raw: String): Uri {
    val parsed = Uri.parse(raw)
    val segments = parsed.pathSegments
    val id = segments.lastOrNull()?.toLongOrNull() ?: return parsed
    val collection = when {
        segments.contains("video") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        segments.contains("images") || segments.contains("image") ->
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        else -> return parsed
    }
    return ContentUris.withAppendedId(collection, id)
}

fun plainHiddenAndTrashItems(context: Context): List<Pair<MediaItem, String>>? {
    val media = loadMedia(context) ?: return null
    val trash = loadTrash(context) ?: return null
    val hiddenUris = context.getSharedPreferences("mola", Context.MODE_PRIVATE)
        .getStringSet("hidden", emptySet())
        .orEmpty()
        .map { canonicalHiddenUri(it).toString() }
        .toSet()
    val trashUris = trash.map { it.uriString }.toSet()
    val hidden = media
        .filter { it.uriString !in trashUris }
        .filter { isMolaHideName(it.name) || it.uriString in hiddenUris }
        .map { it to "hidden" }
    val seenUris = mutableSetOf<String>()
    val seenIdentities = mutableSetOf<String>()
    return (trash.map { it to "trash" } + hidden)
        .filter { it.first.sizeBytes > 0L }
        .filter { entry ->
            if (!seenUris.add(entry.first.uriString)) return@filter false
            val identity = molaPlainIdentity(entry.first)
                ?: listOf(
                    displayMolaName(entry.first.name).lowercase(),
                    entry.first.sizeBytes.toString(),
                    entry.first.dateTakenMillis.toString(),
                    entry.first.widthPx.toString(),
                    entry.first.heightPx.toString(),
                    entry.first.video.toString()
                ).joinToString("|")
            seenIdentities.add(identity)
        }
}

fun removeHiddenPreferenceUris(context: Context, uris: List<Uri>) {
    removeRescuePreferenceUris(context, uris)
}

fun encryptExistingHiddenAndTrash(
    context: Context,
    onProgress: (Int, Int) -> Unit = { _, _ -> }
): ExistingEncryptionResult? {
    if (!MolaCodeSession.unlocked) return null
    val items = plainHiddenAndTrashItems(context) ?: return null
    var encrypted = 0
    var failed = 0
    val pendingIds = mutableListOf<String>()
    val pendingUris = mutableListOf<Uri>()
    val encryptedUris = mutableListOf<Uri>()
    onProgress(0, items.size)
    for ((index, entry) in items.withIndex()) {
        val (item, kind) = entry
        val existingPending = MolaVault.pendingIdsForUris(context, listOf(item.uri))
        if (existingPending.isNotEmpty()) {
            pendingIds += existingPending
            pendingUris += item.uri
        } else {
            val result = MolaVault.encryptItem(context, item, kind)
            when {
                result == null -> failed++
                result.second == null -> {
                    encrypted++
                    encryptedUris += item.uri
                }
                else -> {
                    pendingIds += result.first
                    pendingUris += result.second!!
                }
            }
        }
        onProgress(index + 1, items.size)
    }
    removeHiddenPreferenceUris(context, encryptedUris)
    return ExistingEncryptionResult(
        total = items.size,
        encrypted = encrypted,
        failed = failed,
        pendingIds = pendingIds.distinct(),
        pendingUris = pendingUris.distinct()
    )
}
