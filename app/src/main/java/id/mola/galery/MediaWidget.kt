package id.mola.galery

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val WIDGET_PREFS = "mola_widget"
private const val WIDGET_CORNER_DP = 24f
private const val WIDGET_LABEL_HEIGHT_DP = 24
private const val WIDGET_MAX_BITMAP_PX = 1440
const val WIDGET_MAX_ITEMS = 10
private const val WIDGET_ROTATE_MS = 5000
private const val WIDGET_VIDEO_FRAME_MS = 42
private const val WIDGET_VIDEO_MAX_FRAMES = 30
private const val WIDGET_TOTAL_PIXEL_BUDGET = 1_500_000f
private const val WIDGET_BASE_INSET_DP = 6
const val WIDGET_MIN_SCALE_PERCENT = 70
const val WIDGET_MAX_SCALE_PERCENT = 100
const val WIDGET_MIN_OFFSET_DP = -24
const val WIDGET_MAX_OFFSET_DP = 24

private fun widgetPixelBudget(context: Context): Float {
    val metrics = context.resources.displayMetrics
    val screenPixels = metrics.widthPixels.toFloat() * metrics.heightPixels.toFloat()
    if (screenPixels <= 0f) return WIDGET_TOTAL_PIXEL_BUDGET
    return minOf(WIDGET_TOTAL_PIXEL_BUDGET, screenPixels * 0.55f)
}

data class WidgetMediaItem(
    val uri: Uri,
    val video: Boolean,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val cropScale: Float = 1f
)

fun encodeWidgetMediaItems(items: List<WidgetMediaItem>): String =
    items.joinToString("\n") { item ->
        listOf(
            item.uri.toString(),
            if (item.video) "1" else "0",
            item.centerX.toString(),
            item.centerY.toString(),
            item.cropScale.toString()
        ).joinToString("|")
    }

fun decodeWidgetMediaItems(text: String?): List<WidgetMediaItem> =
    text.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split("|")
        if (parts.size < 2) return@mapNotNull null
        val uri = runCatching { Uri.parse(parts[0]) }.getOrNull() ?: return@mapNotNull null
        WidgetMediaItem(
            uri = uri,
            video = parts[1] == "1",
            centerX = parts.getOrNull(2)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.5f,
            centerY = parts.getOrNull(3)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.5f,
            cropScale = parts.getOrNull(4)?.toFloatOrNull()?.coerceIn(1f, 4f) ?: 1f
        )
    }.take(WIDGET_MAX_ITEMS).toList()

fun saveWidgetMediaList(context: Context, widgetId: Int, items: List<WidgetMediaItem>) {
    val limited = items.take(WIDGET_MAX_ITEMS)
    val editor = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE).edit()
        .putString("items_$widgetId", encodeWidgetMediaItems(limited))
    limited.firstOrNull()?.let { first ->
        editor.putString("uri_$widgetId", first.uri.toString())
        editor.putBoolean("video_$widgetId", first.video)
    }
    editor.apply()
}

fun saveWidgetMedia(context: Context, widgetId: Int, uri: Uri, video: Boolean) {
    saveWidgetMediaList(context, widgetId, listOf(WidgetMediaItem(uri, video)))
}

private fun loadWidgetMediaList(context: Context, widgetId: Int): List<WidgetMediaItem> {
    val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
    val items = decodeWidgetMediaItems(prefs.getString("items_$widgetId", null))
    if (items.isNotEmpty()) return items
    val uri = prefs.getString("uri_$widgetId", null)
        ?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return emptyList()
    return listOf(WidgetMediaItem(uri, prefs.getBoolean("video_$widgetId", false)))
}

fun updateMediaWidget(context: Context, widgetId: Int) {
    val appContext = context.applicationContext
    Thread {
        runCatching {
            val manager = AppWidgetManager.getInstance(appContext)
            manager.updateAppWidget(widgetId, buildWidgetViews(appContext, widgetId))
        }
    }.start()
}

fun updateAllMediaWidgets(context: Context) {
    val appContext = context.applicationContext
    Thread {
        val manager = AppWidgetManager.getInstance(appContext)
        listOf(
            MediaWidgetSmallProvider::class.java,
            MediaWidgetLargeProvider::class.java,
            MediaWidgetWideProvider::class.java
        ).forEach { provider ->
            val ids = runCatching {
                manager.getAppWidgetIds(ComponentName(appContext, provider))
            }.getOrDefault(intArrayOf())
            ids.forEach { widgetId ->
                runCatching {
                    manager.updateAppWidget(widgetId, buildWidgetViews(appContext, widgetId))
                }
            }
        }
    }.start()
}

fun widgetSizeDp(
    context: Context,
    manager: AppWidgetManager,
    widgetId: Int,
    options: Bundle?
): Pair<Int, Int> {
    val bundle = options ?: runCatching { manager.getAppWidgetOptions(widgetId) }.getOrNull()
    val landscapeNow =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (Build.VERSION.SDK_INT >= 31 && bundle != null) {
        val sizes = runCatching {
            bundle.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        }.getOrNull()?.filter { it.width > 0f && it.height > 0f }.orEmpty()
        if (sizes.isNotEmpty()) {
            val exact = if (landscapeNow) {
                sizes.maxByOrNull { it.width }
            } else {
                sizes.minByOrNull { it.width }
            }
            if (exact != null) {
                return exact.width.roundToInt().coerceAtLeast(1) to
                    exact.height.roundToInt().coerceAtLeast(1)
            }
        }
    }
    val minWidth = bundle?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
    val maxWidth = bundle?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
    val minHeight = bundle?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
    val maxHeight = bundle?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
    val landscape =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val width = if (landscape) maxWidth else minWidth
    val height = if (landscape) minHeight else maxHeight
    if (width > 0 && height > 0) return width to height
    val info = runCatching { manager.getAppWidgetInfo(widgetId) }.getOrNull()
    val fallbackWidth = info?.minWidth?.takeIf { it > 0 } ?: 110
    val fallbackHeight = info?.minHeight?.takeIf { it > 0 } ?: 110
    return fallbackWidth to fallbackHeight
}

enum class WidgetTextPlacement {
    INSIDE,
    BELOW,
    NONE
}

enum class WidgetTextSize(val sp: Float) {
    SMALL(11f),
    MEDIUM(13f),
    LARGE(16f)
}

const val WIDGET_DEFAULT_TEXT = "Mola Galery"
const val WIDGET_MAX_TEXT_LENGTH = 32

private val legacyWidgetTextMigrationLock = Any()

private fun migrateLegacyWidgetTextPlacement(context: Context, requestedWidgetId: Int) {
    synchronized(legacyWidgetTextMigrationLock) {
        val appContext = context.applicationContext
        val legacyPreferences = appContext.getSharedPreferences("mola", Context.MODE_PRIVATE)
        if (!legacyPreferences.contains("show_widget_name")) return
        val placement = if (legacyPreferences.getBoolean("show_widget_name", true)) {
            WidgetTextPlacement.BELOW
        } else {
            WidgetTextPlacement.NONE
        }
        val manager = AppWidgetManager.getInstance(appContext)
        val widgetIds = mutableSetOf<Int>()
        var providersLoaded = true
        listOf(
            MediaWidgetSmallProvider::class.java,
            MediaWidgetLargeProvider::class.java,
            MediaWidgetWideProvider::class.java
        ).forEach { provider ->
            runCatching {
                manager.getAppWidgetIds(ComponentName(appContext, provider))
            }.onSuccess { ids ->
                widgetIds.addAll(ids.toList())
            }.onFailure {
                providersLoaded = false
            }
        }
        if (requestedWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            widgetIds.add(requestedWidgetId)
        }
        val widgetPreferences = appContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        val editor = widgetPreferences.edit()
        widgetIds.forEach { widgetId ->
            if (!widgetPreferences.contains("label_placement_$widgetId")) {
                editor.putString("label_placement_$widgetId", placement.name)
            }
        }
        editor.apply()
        if (providersLoaded) {
            legacyPreferences.edit().remove("show_widget_name").apply()
        }
    }
}

fun loadWidgetTextPlacement(context: Context, widgetId: Int): WidgetTextPlacement {
    migrateLegacyWidgetTextPlacement(context, widgetId)
    val stored = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getString("label_placement_$widgetId", null)
    return WidgetTextPlacement.entries.firstOrNull { it.name == stored }
        ?: WidgetTextPlacement.BELOW
}

fun loadWidgetCustomText(context: Context, widgetId: Int): String {
    return context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getString("label_text_$widgetId", null)
        .orEmpty()
        .take(WIDGET_MAX_TEXT_LENGTH)
}

fun loadWidgetTextSize(context: Context, widgetId: Int): WidgetTextSize {
    val stored = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getString("label_size_$widgetId", null)
    return WidgetTextSize.entries.firstOrNull { it.name == stored }
        ?: WidgetTextSize.MEDIUM
}

fun loadWidgetTextBold(context: Context, widgetId: Int): Boolean {
    return context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean("label_bold_$widgetId", true)
}

fun loadWidgetWidthScalePercent(context: Context, widgetId: Int): Int {
    val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
    val legacy = prefs.getInt("scale_percent_$widgetId", WIDGET_MAX_SCALE_PERCENT)
    return prefs.getInt("width_scale_percent_$widgetId", legacy)
        .coerceIn(WIDGET_MIN_SCALE_PERCENT, WIDGET_MAX_SCALE_PERCENT)
}

fun loadWidgetHeightScalePercent(context: Context, widgetId: Int): Int {
    val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
    val legacy = prefs.getInt("scale_percent_$widgetId", WIDGET_MAX_SCALE_PERCENT)
    return prefs.getInt("height_scale_percent_$widgetId", legacy)
        .coerceIn(WIDGET_MIN_SCALE_PERCENT, WIDGET_MAX_SCALE_PERCENT)
}

fun loadWidgetHorizontalOffsetDp(context: Context, widgetId: Int): Int {
    return context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getInt("horizontal_offset_dp_$widgetId", 0)
        .coerceIn(WIDGET_MIN_OFFSET_DP, WIDGET_MAX_OFFSET_DP)
}

fun loadWidgetVerticalOffsetDp(context: Context, widgetId: Int): Int {
    return context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getInt("vertical_offset_dp_$widgetId", 0)
        .coerceIn(WIDGET_MIN_OFFSET_DP, WIDGET_MAX_OFFSET_DP)
}

fun loadWidgetPlayOnce(context: Context, widgetId: Int): Boolean {
    return context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean("video_play_once_$widgetId", false)
}

fun saveWidgetTextSettings(
    context: Context,
    widgetId: Int,
    placement: WidgetTextPlacement,
    customText: String,
    textSize: WidgetTextSize,
    bold: Boolean,
    playOnce: Boolean,
    widthScalePercent: Int = WIDGET_MAX_SCALE_PERCENT,
    heightScalePercent: Int = WIDGET_MAX_SCALE_PERCENT,
    horizontalOffsetDp: Int = 0,
    verticalOffsetDp: Int = 0
) {
    context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE).edit()
        .putString("label_placement_$widgetId", placement.name)
        .putString(
            "label_text_$widgetId",
            customText.trim().take(WIDGET_MAX_TEXT_LENGTH)
        )
        .putString("label_size_$widgetId", textSize.name)
        .putBoolean("label_bold_$widgetId", bold)
        .putBoolean("video_play_once_$widgetId", playOnce)
        .putInt(
            "width_scale_percent_$widgetId",
            widthScalePercent.coerceIn(WIDGET_MIN_SCALE_PERCENT, WIDGET_MAX_SCALE_PERCENT)
        )
        .putInt(
            "height_scale_percent_$widgetId",
            heightScalePercent.coerceIn(WIDGET_MIN_SCALE_PERCENT, WIDGET_MAX_SCALE_PERCENT)
        )
        .putInt(
            "horizontal_offset_dp_$widgetId",
            horizontalOffsetDp.coerceIn(WIDGET_MIN_OFFSET_DP, WIDGET_MAX_OFFSET_DP)
        )
        .putInt(
            "vertical_offset_dp_$widgetId",
            verticalOffsetDp.coerceIn(WIDGET_MIN_OFFSET_DP, WIDGET_MAX_OFFSET_DP)
        )
        .remove("scale_percent_$widgetId")
        .putBoolean("video_played_$widgetId", false)
        .apply()
}

private const val ACTION_WIDGET_VIDEO_PLAYED = "id.mola.galery.WIDGET_VIDEO_PLAYED"

private fun scheduleWidgetVideoStop(context: Context, widgetId: Int, delayMs: Long) {
    runCatching {
        val manager = AppWidgetManager.getInstance(context)
        val provider = manager.getAppWidgetInfo(widgetId)?.provider ?: return
        val intent = Intent(context, Class.forName(provider.className)).apply {
            action = ACTION_WIDGET_VIDEO_PLAYED
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            widgetId + 200000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setWindow(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + delayMs,
            1000L,
            pending
        )
    }
}

fun widgetContentSizeDp(
    widthDp: Int,
    heightDp: Int,
    widthScalePercent: Int,
    heightScalePercent: Int
): Pair<Float, Float> {
    val widthScale = widthScalePercent.coerceIn(
        WIDGET_MIN_SCALE_PERCENT,
        WIDGET_MAX_SCALE_PERCENT
    ) / 100f
    val heightScale = heightScalePercent.coerceIn(
        WIDGET_MIN_SCALE_PERCENT,
        WIDGET_MAX_SCALE_PERCENT
    ) / 100f
    val contentWidth = (widthDp - WIDGET_BASE_INSET_DP * 2).coerceAtLeast(1) * widthScale
    val contentHeight = (heightDp - WIDGET_BASE_INSET_DP * 2).coerceAtLeast(1) * heightScale
    return contentWidth to contentHeight
}

fun widgetImageSizeDp(
    widthDp: Int,
    heightDp: Int,
    placement: WidgetTextPlacement,
    widthScalePercent: Int,
    heightScalePercent: Int
): Pair<Float, Float> {
    val (contentWidth, contentHeight) = widgetContentSizeDp(
        widthDp,
        heightDp,
        widthScalePercent,
        heightScalePercent
    )
    val imageHeight = if (placement == WidgetTextPlacement.BELOW) {
        (contentHeight - WIDGET_LABEL_HEIGHT_DP).coerceAtLeast(1f)
    } else {
        contentHeight
    }
    return contentWidth.coerceAtLeast(1f) to imageHeight
}

fun shapedBitmap(
    source: Bitmap,
    targetWidth: Int,
    targetHeight: Int,
    radiusPx: Float,
    centerX: Float = 0.5f,
    centerY: Float = 0.5f,
    cropScale: Float = 1f
): Bitmap {
    val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val bleedPx = 2f
    val rect = RectF(
        -bleedPx,
        -bleedPx,
        targetWidth.toFloat() + bleedPx,
        targetHeight.toFloat() + bleedPx
    )
    canvas.clipPath(
        Path().apply {
            addRoundRect(rect, radiusPx + bleedPx, radiusPx + bleedPx, Path.Direction.CW)
        }
    )
    val targetRatio = rect.width() / rect.height()
    val sourceRatio = source.width.toFloat() / source.height.toFloat()
    val scale = cropScale.coerceIn(1f, 4f)
    val baseCropWidth: Float
    val baseCropHeight: Float
    if (sourceRatio > targetRatio) {
        baseCropWidth = source.height * targetRatio
        baseCropHeight = source.height.toFloat()
    } else {
        baseCropWidth = source.width.toFloat()
        baseCropHeight = source.width / targetRatio
    }
    val cropWidth = (baseCropWidth / scale).coerceIn(1f, source.width.toFloat())
    val cropHeight = (baseCropHeight / scale).coerceIn(1f, source.height.toFloat())
    val centerPxX = (centerX.coerceIn(0f, 1f) * source.width)
        .coerceIn(cropWidth / 2f, source.width - cropWidth / 2f)
    val centerPxY = (centerY.coerceIn(0f, 1f) * source.height)
        .coerceIn(cropHeight / 2f, source.height - cropHeight / 2f)
    val left = (centerPxX - cropWidth / 2f).roundToInt()
        .coerceIn(0, (source.width - cropWidth.roundToInt()).coerceAtLeast(0))
    val top = (centerPxY - cropHeight / 2f).roundToInt()
        .coerceIn(0, (source.height - cropHeight.roundToInt()).coerceAtLeast(0))
    val sourceRect = Rect(
        left,
        top,
        (left + cropWidth.roundToInt()).coerceAtMost(source.width),
        (top + cropHeight.roundToInt()).coerceAtMost(source.height)
    )
    canvas.drawBitmap(source, sourceRect, rect, paint)
    return output
}

private fun applyWidgetOrientation(source: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        else -> return source
    }
    val rotated = runCatching {
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }.getOrNull() ?: return source
    if (rotated != source) source.recycle()
    return rotated
}

fun decodeWidgetBitmap(
    context: Context,
    uri: Uri,
    video: Boolean,
    targetWidth: Int,
    targetHeight: Int
): Bitmap? {
    if (video) {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val storedWidth = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
            )?.toIntOrNull() ?: 0
            val storedHeight = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
            )?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
            )?.toIntOrNull() ?: 0
            val frameWidth = if (rotation == 90 || rotation == 270) storedHeight else storedWidth
            val frameHeight = if (rotation == 90 || rotation == 270) storedWidth else storedHeight
            if (frameWidth > 0 && frameHeight > 0) {
                val coverScale = maxOf(
                    targetWidth.toFloat() / frameWidth,
                    targetHeight.toFloat() / frameHeight
                )
                val requestWidth = (frameWidth * coverScale).roundToInt().coerceAtLeast(1)
                val requestHeight = (frameHeight * coverScale).roundToInt().coerceAtLeast(1)
                retriever.getScaledFrameAtTime(
                    0,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    requestWidth,
                    requestHeight
                ) ?: retriever.getFrameAtTime(0)
            } else {
                retriever.getFrameAtTime(0)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val rotated = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
        orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
        orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
        orientation == ExifInterface.ORIENTATION_TRANSVERSE
    val orientedWidth = if (rotated) bounds.outHeight else bounds.outWidth
    val orientedHeight = if (rotated) bounds.outWidth else bounds.outHeight
    var sample = 1
    while (orientedWidth / (sample * 2) >= targetWidth &&
        orientedHeight / (sample * 2) >= targetHeight
    ) {
        sample *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    var decoded = runCatching {
        resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOptions)
        }
    }.getOrNull()
    if (decoded == null) {
        decodeOptions.inSampleSize = sample * 2
        decoded = runCatching {
            resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOptions)
            }
        }.getOrNull()
    }
    val bitmap = decoded ?: return null
    return applyWidgetOrientation(bitmap, orientation)
}

private fun widgetOpenPendingIntent(
    context: Context,
    widgetId: Int,
    item: WidgetMediaItem,
    index: Int
): PendingIntent {
    val openIntent = Intent(context, MediaViewerActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        setDataAndType(item.uri, if (item.video) "video/*" else "image/*")
        putExtra("mola_autoplay", item.video)
        putExtra("mola_widget_index", index)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return PendingIntent.getActivity(
        context,
        widgetId * 1000 + index + 1,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

private fun decodeWidgetVideoFrames(
    context: Context,
    item: WidgetMediaItem,
    targetWidth: Int,
    targetHeight: Int,
    radiusPx: Float
): Pair<List<Bitmap>, Int> {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, item.uri)
        val durationMs = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: 0L
        val storedWidth = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
        )?.toIntOrNull() ?: 0
        val storedHeight = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
        )?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
        )?.toIntOrNull() ?: 0
        val frameWidth = if (rotation == 90 || rotation == 270) storedHeight else storedWidth
        val frameHeight = if (rotation == 90 || rotation == 270) storedWidth else storedHeight
        if (durationMs <= WIDGET_VIDEO_FRAME_MS * 2 || frameWidth <= 0 || frameHeight <= 0) {
            return emptyList<Bitmap>() to WIDGET_VIDEO_FRAME_MS
        }
        val totalFrames = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT
        )?.toIntOrNull() ?: 0
        val sourceFps = if (totalFrames > 0) {
            totalFrames * 1000f / durationMs.toFloat()
        } else {
            0f
        }
        val useFrameIndex = Build.VERSION.SDK_INT >= 30 && sourceFps > 0f
        val frameStep = if (useFrameIndex) {
            (sourceFps * WIDGET_VIDEO_FRAME_MS / 1000f).toInt().coerceAtLeast(1)
        } else {
            1
        }
        val intervalMs = if (useFrameIndex) {
            (frameStep * 1000f / sourceFps).roundToInt().coerceIn(16, 200)
        } else {
            WIDGET_VIDEO_FRAME_MS
        }
        val availableFrames = if (useFrameIndex) {
            (totalFrames + frameStep - 1) / frameStep
        } else {
            (durationMs / WIDGET_VIDEO_FRAME_MS).toInt()
        }
        val frameCount = minOf(WIDGET_VIDEO_MAX_FRAMES, availableFrames).coerceAtLeast(2)
        val budgetScale = sqrt(
            widgetPixelBudget(context) /
                (frameCount.toFloat() * targetWidth * targetHeight)
        ).coerceAtMost(1f)
        val frameTargetWidth = (targetWidth * budgetScale).roundToInt().coerceAtLeast(1)
        val frameTargetHeight = (targetHeight * budgetScale).roundToInt().coerceAtLeast(1)
        val coverScale = maxOf(
            frameTargetWidth.toFloat() / frameWidth,
            frameTargetHeight.toFloat() / frameHeight
        )
        val requestWidth = (frameWidth * coverScale).roundToInt().coerceAtLeast(1)
        val requestHeight = (frameHeight * coverScale).roundToInt().coerceAtLeast(1)
        val frames = mutableListOf<Bitmap>()
        fun addFrame(frame: Bitmap) {
            frames += shapedBitmap(
                frame,
                frameTargetWidth,
                frameTargetHeight,
                radiusPx * budgetScale,
                item.centerX,
                item.centerY,
                item.cropScale
            )
            if (frame !== frames.last() && !frame.isRecycled) frame.recycle()
        }
        if (useFrameIndex) {
            var nextIndex = 0
            val framePixels = frameWidth.toLong() * frameHeight.toLong()
            val batchWanted = (16_000_000L / (framePixels * frameStep))
                .toInt().coerceIn(1, 4)
            while (frames.size < frameCount && nextIndex < totalFrames) {
                val batchSpan = minOf(frameStep * batchWanted, totalFrames - nextIndex)
                val batch = runCatching {
                    retriever.getFramesAtIndex(nextIndex, batchSpan)
                }.getOrNull().orEmpty()
                if (batch.isEmpty()) break
                batch.forEachIndexed { offset, frame ->
                    if (offset % frameStep == 0 && frames.size < frameCount) {
                        addFrame(frame)
                    } else if (!frame.isRecycled) {
                        frame.recycle()
                    }
                }
                nextIndex += batchSpan
            }
        }
        if (frames.size < 2) {
            frames.forEach { if (!it.isRecycled) it.recycle() }
            frames.clear()
            for (index in 0 until frameCount) {
                val timeUs = index.toLong() * intervalMs * 1000L
                val frame = runCatching {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        requestWidth,
                        requestHeight
                    )
                }.getOrNull() ?: continue
                addFrame(frame)
            }
        }
        if (frames.size >= 2) {
            frames to intervalMs
        } else {
            emptyList<Bitmap>() to WIDGET_VIDEO_FRAME_MS
        }
    } catch (_: Exception) {
        emptyList<Bitmap>() to WIDGET_VIDEO_FRAME_MS
    } finally {
        runCatching { retriever.release() }
    }
}

private fun buildWidgetViews(
    context: Context,
    widgetId: Int,
    options: Bundle? = null
): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_media)
    if (Build.VERSION.SDK_INT >= 31) {
        views.setViewOutlinePreferredRadius(R.id.widget_image_container, WIDGET_CORNER_DP, TypedValue.COMPLEX_UNIT_DIP)
        views.setViewOutlinePreferredRadius(R.id.widget_flipper, WIDGET_CORNER_DP, TypedValue.COMPLEX_UNIT_DIP)
        views.setViewOutlinePreferredRadius(R.id.widget_video_flipper, WIDGET_CORNER_DP, TypedValue.COMPLEX_UNIT_DIP)
    }
    val items = loadWidgetMediaList(context, widgetId)
    val manager = AppWidgetManager.getInstance(context)
    val (widthDp, heightDp) = widgetSizeDp(context, manager, widgetId, options)
    val textPlacement = loadWidgetTextPlacement(context, widgetId)
    val widthScalePercent = loadWidgetWidthScalePercent(context, widgetId)
    val heightScalePercent = loadWidgetHeightScalePercent(context, widgetId)
    val (contentWidthDp, contentHeightDp) = widgetContentSizeDp(
        widthDp,
        heightDp,
        widthScalePercent,
        heightScalePercent
    )
    val (imageWidthDp, imageHeightDp) = widgetImageSizeDp(
        widthDp,
        heightDp,
        textPlacement,
        widthScalePercent,
        heightScalePercent
    )
    val density = context.resources.displayMetrics.density
    val basePaddingXDp = ((widthDp - contentWidthDp) / 2f).coerceAtLeast(0f)
    val basePaddingYDp = ((heightDp - contentHeightDp) / 2f).coerceAtLeast(0f)
    val offsetXDp = loadWidgetHorizontalOffsetDp(context, widgetId).toFloat()
        .coerceIn(-basePaddingXDp, basePaddingXDp)
    val offsetYDp = loadWidgetVerticalOffsetDp(context, widgetId).toFloat()
        .coerceIn(-basePaddingYDp, basePaddingYDp)
    val paddingLeft = ((basePaddingXDp + offsetXDp) * density).roundToInt().coerceAtLeast(0)
    val paddingRight = ((basePaddingXDp - offsetXDp) * density).roundToInt().coerceAtLeast(0)
    val paddingTop = ((basePaddingYDp + offsetYDp) * density).roundToInt().coerceAtLeast(0)
    val paddingBottom = ((basePaddingYDp - offsetYDp) * density).roundToInt().coerceAtLeast(0)
    views.setViewPadding(
        R.id.widget_root,
        paddingLeft,
        paddingTop,
        paddingRight,
        paddingBottom
    )
    val scale = minOf(
        1f,
        WIDGET_MAX_BITMAP_PX / (imageWidthDp * density),
        WIDGET_MAX_BITMAP_PX / (imageHeightDp * density)
    )
    val targetWidth = (imageWidthDp * density * scale).roundToInt().coerceAtLeast(1)
    val targetHeight = (imageHeightDp * density * scale).roundToInt().coerceAtLeast(1)
    val radiusPx = WIDGET_CORNER_DP * density * scale
    val labelText = loadWidgetCustomText(context, widgetId)
        .ifBlank { WIDGET_DEFAULT_TEXT }
    val labelSizeSp = loadWidgetTextSize(context, widgetId).sp
    val labelBold = loadWidgetTextBold(context, widgetId)
    listOf(
        R.id.widget_label,
        R.id.widget_label_normal,
        R.id.widget_label_inside,
        R.id.widget_label_inside_normal
    ).forEach { labelId ->
        views.setTextViewText(labelId, labelText)
        views.setTextViewTextSize(labelId, TypedValue.COMPLEX_UNIT_SP, labelSizeSp)
    }

    val children = mutableListOf<Pair<Bitmap, Int>>()
    var flipIntervalMs = WIDGET_ROTATE_MS
    var showPlay = false
    var videoMode = false
    val playOnce = loadWidgetPlayOnce(context, widgetId)
    val alreadyPlayed = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean("video_played_$widgetId", false)
    if (items.size == 1 && items.first().video && !(playOnce && alreadyPlayed)) {
        val (frames, frameIntervalMs) = decodeWidgetVideoFrames(
            context,
            items.first(),
            targetWidth,
            targetHeight,
            radiusPx
        )
        if (frames.isNotEmpty()) {
            flipIntervalMs = frameIntervalMs
            videoMode = true
            frames.forEach { frame -> children += frame to 0 }
            if (playOnce) {
                scheduleWidgetVideoStop(
                    context,
                    widgetId,
                    frames.size.toLong() * frameIntervalMs + 200L
                )
            }
        }
    }
    if (children.isEmpty() && items.isNotEmpty()) {
        val budgetScale = sqrt(
            widgetPixelBudget(context) /
                (items.size.toFloat() * targetWidth * targetHeight)
        ).coerceAtMost(1f)
        val itemWidth = (targetWidth * budgetScale).roundToInt().coerceAtLeast(1)
        val itemHeight = (targetHeight * budgetScale).roundToInt().coerceAtLeast(1)
        items.forEachIndexed { index, item ->
            val bitmap = decodeWidgetBitmap(context, item.uri, item.video, itemWidth, itemHeight)
                ?: runCatching {
                    context.contentResolver.loadThumbnail(
                        item.uri,
                        Size(itemWidth, itemHeight),
                        null
                    )
                }.getOrNull()
            if (bitmap != null) {
                children += shapedBitmap(
                    bitmap,
                    itemWidth,
                    itemHeight,
                    radiusPx * budgetScale,
                    item.centerX,
                    item.centerY,
                    item.cropScale
                ) to index
                bitmap.recycle()
            }
        }
        showPlay = items.size == 1 && items.first().video && !(playOnce && alreadyPlayed)
    }

    views.removeAllViews(R.id.widget_flipper)
    views.removeAllViews(R.id.widget_video_flipper)
    if (children.isNotEmpty()) {
        val flipperId = if (videoMode) R.id.widget_video_flipper else R.id.widget_flipper
        views.setImageViewBitmap(R.id.widget_poster, children.first().first)
        views.setViewVisibility(R.id.widget_poster, View.VISIBLE)
        children.forEach { (bitmap, itemIndex) ->
            val child = RemoteViews(context.packageName, R.layout.widget_media_item)
            if (Build.VERSION.SDK_INT >= 31) {
                child.setViewOutlinePreferredRadius(
                    R.id.widget_item_image,
                    WIDGET_CORNER_DP,
                    TypedValue.COMPLEX_UNIT_DIP
                )
            }
            child.setImageViewBitmap(R.id.widget_item_image, bitmap)
            child.setOnClickPendingIntent(
                R.id.widget_item_image,
                widgetOpenPendingIntent(context, widgetId, items[itemIndex], itemIndex)
            )
            views.addView(flipperId, child)
        }
        views.setInt(
            flipperId,
            "setFlipInterval",
            if (children.size > 1) flipIntervalMs else Int.MAX_VALUE
        )
        views.setDisplayedChild(flipperId, 0)
        views.setViewVisibility(
            R.id.widget_flipper,
            if (videoMode) View.GONE else View.VISIBLE
        )
        views.setViewVisibility(
            R.id.widget_video_flipper,
            if (videoMode) View.VISIBLE else View.GONE
        )
        views.setViewVisibility(R.id.widget_placeholder, View.GONE)
        views.setViewVisibility(R.id.widget_play, if (showPlay) View.VISIBLE else View.GONE)
        views.setViewVisibility(
            R.id.widget_label,
            if (textPlacement == WidgetTextPlacement.BELOW && labelBold) {
                View.VISIBLE
            } else {
                View.GONE
            }
        )
        views.setViewVisibility(
            R.id.widget_label_normal,
            if (textPlacement == WidgetTextPlacement.BELOW && !labelBold) {
                View.VISIBLE
            } else {
                View.GONE
            }
        )
        views.setViewVisibility(
            R.id.widget_label_inside,
            if (textPlacement == WidgetTextPlacement.INSIDE && labelBold) {
                View.VISIBLE
            } else {
                View.GONE
            }
        )
        views.setViewVisibility(
            R.id.widget_label_inside_normal,
            if (textPlacement == WidgetTextPlacement.INSIDE && !labelBold) {
                View.VISIBLE
            } else {
                View.GONE
            }
        )
        views.setOnClickPendingIntent(
            R.id.widget_root,
            widgetOpenPendingIntent(context, widgetId, items.first(), 0)
        )
    } else {
        views.setViewVisibility(R.id.widget_poster, View.GONE)
        views.setViewVisibility(R.id.widget_flipper, View.GONE)
        views.setViewVisibility(R.id.widget_video_flipper, View.GONE)
        views.setViewVisibility(R.id.widget_placeholder, View.VISIBLE)
        views.setViewVisibility(R.id.widget_play, View.GONE)
        views.setViewVisibility(R.id.widget_label, View.GONE)
        views.setViewVisibility(R.id.widget_label_normal, View.GONE)
        views.setViewVisibility(R.id.widget_label_inside, View.GONE)
        views.setViewVisibility(R.id.widget_label_inside_normal, View.GONE)
        val configIntent = Intent(context, MediaWidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pending = PendingIntent.getActivity(
            context,
            widgetId + 100000,
            configIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, pending)
    }
    return views
}

abstract class MediaWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_WIDGET_VIDEO_PLAYED) {
            val widgetId = intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID
            )
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean("video_played_$widgetId", true)
                    .apply()
                updateMediaWidget(context, widgetId)
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        Thread {
            try {
                appWidgetIds.forEach { widgetId ->
                    runCatching {
                        appWidgetManager.updateAppWidget(
                            widgetId,
                            buildWidgetViews(context, widgetId)
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val pendingResult = goAsync()
        Thread {
            try {
                runCatching {
                    appWidgetManager.updateAppWidget(
                        appWidgetId,
                        buildWidgetViews(context, appWidgetId, newOptions)
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val editor = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE).edit()
        appWidgetIds.forEach { widgetId ->
            editor.remove("items_$widgetId")
            editor.remove("uri_$widgetId")
            editor.remove("video_$widgetId")
            editor.remove("label_placement_$widgetId")
            editor.remove("label_text_$widgetId")
            editor.remove("label_size_$widgetId")
            editor.remove("label_bold_$widgetId")
            editor.remove("video_play_once_$widgetId")
            editor.remove("video_played_$widgetId")
            editor.remove("scale_percent_$widgetId")
        }
        editor.apply()
    }
}

class MediaWidgetSmallProvider : MediaWidgetProvider()
class MediaWidgetLargeProvider : MediaWidgetProvider()
class MediaWidgetWideProvider : MediaWidgetProvider()
