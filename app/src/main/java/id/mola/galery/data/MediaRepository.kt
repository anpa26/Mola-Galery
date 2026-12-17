package id.mola.galery.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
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

fun loadMedia(context: Context): List<MediaItem>? {
    val images = loadFromCollection(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false) ?: return null
    val videos = loadFromCollection(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true) ?: return null
    return (images + videos)
        .filterNot { it.trashed || isMolaTrashName(it.name) }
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
    return (images + videos)
        .filter { it.trashed || isMolaTrashName(it.name) }
        .sortedByDescending { it.timestampSeconds }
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
    for (item in renamed) {
        renameMedia(context, item, restoredMolaName(item.name))
    }
    remaining += trashMediaDirectly(context, systemTrashed, false)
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
    return !isMolaHideName(item.name) || renameMedia(context, item, unhiddenMolaName(item.name))
}
