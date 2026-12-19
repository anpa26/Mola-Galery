package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.ImageDecoder
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.os.Build
import android.util.LruCache
import id.mola.galery.model.MediaItem
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class ViewerTile(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val bitmap: Bitmap,
    val sharpened: Boolean = false
)

class ViewerTiles(
    val tiles: List<ViewerTile>,
    val orientedWidth: Int,
    val orientedHeight: Int
)

object ViewerImageCache {
    const val PRIORITY_CURRENT = 0
    const val PRIORITY_TOUCH = 1
    const val PRIORITY_NEIGHBOR = 2
    const val PRIORITY_PREFETCH = 3

    private const val DISK_MAX_BYTES = 384L * 1024 * 1024
    private const val DISK_JPEG_QUALITY = 92
    private const val TILE_MAX_PX = 1024

    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 4)
        .coerceIn(64L * 1024 * 1024, 192L * 1024 * 1024)
        .toInt()

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.width.toLong() * value.height * 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private val tileMaxBytes: Int = (Runtime.getRuntime().maxMemory() / 8)
        .coerceIn(24L * 1024 * 1024, 64L * 1024 * 1024)
        .toInt()

    private val tileCache = object : LruCache<String, Bitmap>(tileMaxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.width.toLong() * value.height * 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()
    private val tileInFlight = ConcurrentHashMap<String, CompletableDeferred<ViewerTiles?>>()
    private val orientationCache = ConcurrentHashMap<String, Int>()
    private val diskWriting = ConcurrentHashMap.newKeySet<String>()
    private val tilePrefetched = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var latestTileKey: String? = null
    private val prefetchGate = Semaphore(2)

    private class DecoderHolder(val decoder: BitmapRegionDecoder) {
        var recycled = false
    }

    private class DecoderPool(val holders: List<DecoderHolder>) {
        val gate = Semaphore(holders.size)
        val free = java.util.concurrent.ConcurrentLinkedQueue<DecoderHolder>().apply {
            addAll(holders)
        }
    }

    private val decoderPools = LinkedHashMap<String, DecoderPool>(4, 0.75f, true)
    private val activeHighPriority = AtomicInteger(0)
    private val diskWriteCount = AtomicInteger(0)

    private class LoadPriority(val value: Int) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<LoadPriority>
    }

    private class PriorityRunnable(
        val priority: Int,
        val sequence: Long,
        val block: Runnable
    ) : Runnable, Comparable<PriorityRunnable> {
        override fun run() = block.run()
        override fun compareTo(other: PriorityRunnable): Int {
            val byPriority = priority.compareTo(other.priority)
            return if (byPriority != 0) byPriority else sequence.compareTo(other.sequence)
        }
    }

    private val decodeSequence = java.util.concurrent.atomic.AtomicLong(0)

    private val decodeExecutor = ThreadPoolExecutor(
        4, 4, 30L, TimeUnit.SECONDS,
        PriorityBlockingQueue<Runnable>()
    ) { runnable ->
        Thread(runnable, "mola-viewer-decode").apply { isDaemon = true }
    }

    private val decodeDispatcher = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            val priority = context[LoadPriority]?.value ?: PRIORITY_NEIGHBOR
            decodeExecutor.execute(
                PriorityRunnable(priority, decodeSequence.incrementAndGet(), block)
            )
        }
    }

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun key(item: MediaItem, targetLongPx: Int): String =
        "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}|$targetLongPx"

    fun targetLongPx(context: Context, item: MediaItem): Int {
        val metrics = context.resources.displayMetrics
        val screenWidthPx = metrics.widthPixels.toFloat()
        val screenHeightPx = metrics.heightPixels.toFloat()
        val displayedLongPx = if (item.widthPx > 0 && item.heightPx > 0) {
            val fitScale = minOf(screenWidthPx / item.widthPx, screenHeightPx / item.heightPx)
            maxOf(item.widthPx, item.heightPx) * fitScale
        } else {
            maxOf(screenWidthPx, screenHeightPx)
        }
        val exact = displayedLongPx.toInt().coerceAtLeast(1)
        return ((exact + 15) / 16) * 16
    }

    fun get(item: MediaItem, targetLongPx: Int): Bitmap? =
        cache.get(key(item, targetLongPx))?.takeIf { !it.isRecycled }

    fun isHighPriorityLoading(): Boolean = activeHighPriority.get() > 0

    fun prefetch(context: Context, item: MediaItem) {
        if (item.video) return
        val appContext = context.applicationContext
        backgroundScope.launch {
            launch { runCatching { ThumbMemoryCache.load(appContext, item, 720) } }
            runCatching {
                load(appContext, item, targetLongPx(appContext, item), PRIORITY_TOUCH)
            }
        }
    }

    fun prefetchVisible(context: Context, items: List<MediaItem>) {
        val appContext = context.applicationContext
        val photos = items.filter { !it.video }
            .distinctBy { it.uriString }
            .take(36)
        for (item in photos) {
            val target = targetLongPx(appContext, item)
            if (get(item, target) != null) continue
            backgroundScope.launch {
                prefetchGate.withPermit {
                    runCatching { load(appContext, item, target, PRIORITY_PREFETCH) }
                }
            }
        }
    }

    fun prefetchTiles(context: Context, item: MediaItem, bitmap: Bitmap, boxWidth: Int, boxHeight: Int) {
        if (item.video || boxWidth <= 0 || boxHeight <= 0 || bitmap.isRecycled) return
        val key = "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}|$boxWidth,$boxHeight"
        if (!tilePrefetched.add(key)) return
        if (tilePrefetched.size > 32) tilePrefetched.clear().also { tilePrefetched.add(key) }
        val appContext = context.applicationContext
        backgroundScope.launch {
            val originalLong = maxOf(item.widthPx, item.heightPx)
            if (originalLong <= 0) return@launch
            val orientedWidth: Int
            val orientedHeight: Int
            if (bitmap.width >= bitmap.height) {
                orientedWidth = originalLong
                orientedHeight = (originalLong.toFloat() * bitmap.height / bitmap.width).toInt()
                    .coerceAtLeast(1)
            } else {
                orientedHeight = originalLong
                orientedWidth = (originalLong.toFloat() * bitmap.width / bitmap.height).toInt()
                    .coerceAtLeast(1)
            }
            val fitScale = minOf(
                boxWidth.toFloat() / orientedWidth,
                boxHeight.toFloat() / orientedHeight
            )
            val imageLeft = (boxWidth - orientedWidth * fitScale) / 2f
            val imageTop = (boxHeight - orientedHeight * fitScale) / 2f
            val sharpen = !bitmap.hasAlpha() && bitmap.colorSpace?.isWideGamut != true &&
                !(Build.VERSION.SDK_INT >= 34 && bitmap.hasGainmap())
            for (scale in listOf(2.5f, 5f)) {
                if (scale < 5f && originalLong <= targetLongPx(appContext, item)) continue
                val visibleWidth = boxWidth / scale
                val visibleHeight = boxHeight / scale
                val visibleLeft = (boxWidth - visibleWidth) / 2f
                val visibleTop = (boxHeight - visibleHeight) / 2f
                val marginX = visibleWidth * 0.04f + 16f
                val marginY = visibleHeight * 0.04f + 16f
                val rect = Rect(
                    (((visibleLeft - marginX - imageLeft) / fitScale).toInt())
                        .coerceIn(0, orientedWidth),
                    (((visibleTop - marginY - imageTop) / fitScale).toInt())
                        .coerceIn(0, orientedHeight),
                    (((visibleLeft + visibleWidth + marginX - imageLeft) / fitScale).toInt() + 1)
                        .coerceIn(0, orientedWidth),
                    (((visibleTop + visibleHeight + marginY - imageTop) / fitScale).toInt() + 1)
                        .coerceIn(0, orientedHeight)
                )
                if (rect.width() <= 0 || rect.height() <= 0) continue
                var sample = 1
                while (sample < 8 && sample * 2 <= 1f / (fitScale * scale)) {
                    sample *= 2
                }
                runCatching {
                    loadTiles(
                        appContext, item, rect, sample, bitmap.colorSpace,
                        sharpenMaxZoom = scale == 5f && sharpen,
                        priority = PRIORITY_PREFETCH
                    )
                }
            }
        }
    }

    suspend fun load(
        context: Context,
        item: MediaItem,
        targetLongPx: Int,
        priority: Int = PRIORITY_CURRENT
    ): Bitmap? {
        get(item, targetLongPx)?.let { return it }
        val key = key(item, targetLongPx)
        val deferred = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()
        if (priority <= PRIORITY_TOUCH) activeHighPriority.incrementAndGet()
        try {
            val bitmap = withContext(NonCancellable + decodeDispatcher + LoadPriority(priority)) {
                get(item, targetLongPx) ?: decodeScreenSize(context.applicationContext, item, targetLongPx)
                    ?.also { cache.put(key, it) }
            }
            deferred.complete(bitmap)
            return bitmap
        } catch (error: Throwable) {
            deferred.complete(null)
            if (error is CancellationException) throw error
            return null
        } finally {
            if (priority <= PRIORITY_TOUCH) activeHighPriority.decrementAndGet()
            inFlight.remove(key, deferred)
        }
    }

    private fun decodeScreenSize(context: Context, item: MediaItem, targetLongPx: Int): Bitmap? {
        diskFile(context, item, targetLongPx)?.let { file ->
            if (file.exists()) {
                val cached = runCatching {
                    BitmapFactory.decodeFile(
                        file.absolutePath,
                        BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                    )
                }.getOrNull()
                if (cached != null && maxOf(cached.width, cached.height) <= targetLongPx + 16) {
                    if (diskWriteCount.get() % 64 == 0) {
                        runCatching { file.setLastModified(System.currentTimeMillis()) }
                    }
                    return cached
                }
                runCatching { file.delete() }
            }
        }
        val decoded = decodeOriginal(context, item, targetLongPx) ?: return null
        storeDiskAsync(context, item, targetLongPx, decoded)
        return decoded
    }

    private fun decodeOriginal(context: Context, item: MediaItem, targetLongPx: Int): Bitmap? =
        runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, item.uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val longSide = maxOf(info.size.width, info.size.height)
                if (longSide > targetLongPx) {
                    val ratio = targetLongPx.toFloat() / longSide
                    decoder.setTargetSize(
                        (info.size.width * ratio).toInt().coerceAtLeast(1),
                        (info.size.height * ratio).toInt().coerceAtLeast(1)
                    )
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_DEFAULT
                decoder.isMutableRequired = false
            }
        }.getOrNull()

    private fun supportedName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".heic") || lower.endsWith(".heif") ||
            lower.endsWith(".png") || lower.endsWith(".webp") ||
            lower.endsWith(".bmp") || lower.endsWith(".gif") ||
            lower.endsWith(".avif")
    }

    fun isDiskEligibleItem(item: MediaItem): Boolean {
        if (item.video) return false
        if (!supportedName(item.name)) return false
        return maxOf(item.widthPx, item.heightPx) > 720
    }

    fun diskExists(context: Context, item: MediaItem): Boolean {
        val targetLongPx = targetLongPx(context, item)
        return diskFile(context, item, targetLongPx)?.exists() == true
    }

    fun diskBytes(context: Context): Long = runCatching {
        diskDir(context).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }.getOrDefault(0L)

    fun pregenerateDisk(context: Context, item: MediaItem): Boolean {
        if (!isDiskEligibleItem(item)) return false
        val appContext = context.applicationContext
        val targetLongPx = targetLongPx(appContext, item)
        val file = diskFile(appContext, item, targetLongPx) ?: return false
        if (file.exists()) return true
        if (!diskWriting.add(file.name)) return file.exists()
        try {
            if (file.exists()) return true
            val decoded = decodeOriginal(appContext, item, targetLongPx) ?: return false
            try {
                if (!diskEligible(item, decoded)) return false
                return storeDisk(appContext, file, decoded)
            } finally {
                decoded.recycle()
            }
        } finally {
            diskWriting.remove(file.name)
        }
    }

    private fun diskEligible(item: MediaItem, bitmap: Bitmap): Boolean {
        if (!supportedName(item.name)) return false
        if (bitmap.hasAlpha()) return false
        if (bitmap.colorSpace?.isWideGamut == true) return false
        if (Build.VERSION.SDK_INT >= 34 && bitmap.hasGainmap()) return false
        return bitmap.width.toLong() * bitmap.height > 720L * 720L
    }

    private fun diskDir(context: Context): File = File(context.filesDir, "viewer")

    private fun diskFile(context: Context, item: MediaItem, targetLongPx: Int): File? {
        if (!supportedName(item.name)) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key(item, targetLongPx).toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(diskDir(context), digest + "_" + targetLongPx + ".jpg")
    }

    private fun storeDisk(context: Context, file: File, bitmap: Bitmap): Boolean {
        val stored = runCatching {
            val directory = diskDir(context)
            if (!directory.exists()) directory.mkdirs()
            val temp = File(directory, file.name + "." + Thread.currentThread().id + ".tmp")
            temp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, DISK_JPEG_QUALITY, out)
            }
            if (file.exists()) file.delete()
            temp.renameTo(file)
        }.getOrDefault(false)
        if (stored && diskWriteCount.incrementAndGet() % 64 == 0) pruneDisk(context)
        return stored
    }

    private fun storeDiskAsync(context: Context, item: MediaItem, targetLongPx: Int, bitmap: Bitmap) {
        if (!diskEligible(item, bitmap)) return
        val file = diskFile(context, item, targetLongPx) ?: return
        if (file.exists() || !diskWriting.add(file.name)) return
        backgroundScope.launch {
            try {
                storeDisk(context, file, bitmap)
            } finally {
                diskWriting.remove(file.name)
            }
        }
    }

    private fun pruneDisk(context: Context) {
        runCatching {
            val files = diskDir(context).listFiles()?.filter { it.isFile } ?: return
            var total = files.sumOf { it.length() }
            if (total <= DISK_MAX_BYTES) return
            val target = DISK_MAX_BYTES * 85 / 100
            for (file in files.sortedBy { it.lastModified() }) {
                if (total <= target) break
                total -= file.length()
                file.delete()
            }
        }
    }

    suspend fun loadTiles(
        context: Context,
        item: MediaItem,
        visibleRect: Rect,
        sampleSize: Int,
        colorSpace: ColorSpace? = null,
        sharpenMaxZoom: Boolean = false,
        priority: Int = PRIORITY_CURRENT,
        onProgress: ((ViewerTiles) -> Unit)? = null
    ): ViewerTiles? {
        val sample = sampleSize.coerceIn(1, 8)
        val key = "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}|" +
            "${visibleRect.left},${visibleRect.top},${visibleRect.right},${visibleRect.bottom}|$sample|" +
            (colorSpace?.name ?: "") + if (sharpenMaxZoom) "|unsharp" else ""
        if (priority == PRIORITY_CURRENT) latestTileKey = key
        val deferred = CompletableDeferred<ViewerTiles?>()
        val existing = tileInFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()
        try {
            val result = withContext(decodeDispatcher + LoadPriority(priority)) {
                if (priority == PRIORITY_CURRENT && latestTileKey != key) {
                    null
                } else {
                    decodeTiles(
                        context.applicationContext, item, visibleRect,
                        sample, colorSpace, sharpenMaxZoom,
                        isStale = { priority == PRIORITY_CURRENT && latestTileKey != key },
                        onProgress = onProgress
                    )
                }
            }
            deferred.complete(result)
            return result
        } catch (error: Throwable) {
            deferred.complete(null)
            if (error is CancellationException) throw error
            return null
        } finally {
            tileInFlight.remove(key, deferred)
        }
    }

    private fun orientation(context: Context, item: MediaItem): Int {
        val key = "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}"
        orientationCache[key]?.let { return it }
        val orientation = runCatching {
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        orientationCache[key] = orientation
        return orientation
    }

    private fun createRegionDecoder(context: Context, item: MediaItem): BitmapRegionDecoder? =
        runCatching {
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                if (Build.VERSION.SDK_INT >= 31) {
                    BitmapRegionDecoder.newInstance(stream)
                } else {
                    @Suppress("DEPRECATION")
                    BitmapRegionDecoder.newInstance(stream, false)
                }
            }
        }.getOrNull()

    private fun decoderPool(context: Context, item: MediaItem): DecoderPool? {
        val key = "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}"
        synchronized(decoderPools) {
            decoderPools[key]?.let { return it }
        }
        val first = createRegionDecoder(context, item) ?: return null
        val holders = mutableListOf(DecoderHolder(first))
        createRegionDecoder(context, item)?.let { holders += DecoderHolder(it) }
        val pool = DecoderPool(holders)
        val evicted = mutableListOf<DecoderPool>()
        synchronized(decoderPools) {
            decoderPools[key]?.let { existing ->
                for (holder in holders) runCatching { holder.decoder.recycle() }
                return existing
            }
            decoderPools[key] = pool
            while (decoderPools.size > 3) {
                val oldestKey = decoderPools.keys.first()
                if (oldestKey == key) break
                decoderPools.remove(oldestKey)?.let { evicted += it }
            }
        }
        for (old in evicted) {
            for (holder in old.holders) {
                synchronized(holder) {
                    holder.recycled = true
                    runCatching { holder.decoder.recycle() }
                }
            }
        }
        return pool
    }

    private suspend fun decodeTiles(
        context: Context,
        item: MediaItem,
        visibleRect: Rect,
        sample: Int,
        colorSpace: ColorSpace?,
        sharpenMaxZoom: Boolean = false,
        isStale: () -> Boolean = { false },
        onProgress: ((ViewerTiles) -> Unit)? = null
    ): ViewerTiles? {
        val orientation = orientation(context, item)
        if (orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        ) {
            return null
        }
        val pool = decoderPool(context, item) ?: return null
        val probe = pool.holders.first()
        val storedWidth: Int
        val storedHeight: Int
        synchronized(probe) {
            if (probe.recycled) return null
            storedWidth = probe.decoder.width
            storedHeight = probe.decoder.height
        }
        if (storedWidth <= 0 || storedHeight <= 0) return null
        val rotated = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270
        val orientedWidth = if (rotated) storedHeight else storedWidth
        val orientedHeight = if (rotated) storedWidth else storedHeight
        val visible = Rect(
            visibleRect.left.coerceIn(0, orientedWidth),
            visibleRect.top.coerceIn(0, orientedHeight),
            visibleRect.right.coerceIn(0, orientedWidth),
            visibleRect.bottom.coerceIn(0, orientedHeight)
        )
        if (visible.width() <= 0 || visible.height() <= 0) return null
        val rects = mutableListOf<Rect>()
        var top = (visible.top / TILE_MAX_PX) * TILE_MAX_PX
        while (top < visible.bottom) {
            val bottom = minOf(top + TILE_MAX_PX, orientedHeight)
            var left = (visible.left / TILE_MAX_PX) * TILE_MAX_PX
            while (left < visible.right) {
                val right = minOf(left + TILE_MAX_PX, orientedWidth)
                rects += Rect(left, top, right, bottom)
                left = right
            }
            top = bottom
        }
        val centerX = visible.centerX().toLong()
        val centerY = visible.centerY().toLong()
        rects.sortBy { rect ->
            val dx = rect.centerX().toLong() - centerX
            val dy = rect.centerY().toLong() - centerY
            dx * dx + dy * dy
        }
        val tiles = java.util.Collections.synchronizedList(mutableListOf<ViewerTile>())
        fun emit() {
            if (isStale()) return
            val snapshot = synchronized(tiles) { tiles.toList() }
            if (snapshot.isNotEmpty()) {
                onProgress?.invoke(ViewerTiles(snapshot, orientedWidth, orientedHeight))
            }
        }
        coroutineScope {
            val jobs = rects.map { rect ->
                async(decodeDispatcher) {
                    if (isStale() || !isActive) return@async
                    val tileKey = "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}|" +
                        "${rect.left},${rect.top},${rect.right},${rect.bottom}|$sample|${colorSpace?.name ?: ""}"
                    val cached = tileCache.get(tileKey)?.takeIf { !it.isRecycled }
                    val bitmap = cached ?: pool.gate.withPermit {
                        if (isStale() || !isActive) return@withPermit null
                        val holder = pool.free.poll() ?: return@withPermit null
                        try {
                            synchronized(holder) {
                                if (holder.recycled || isStale()) {
                                    null
                                } else {
                                    decodeTile(
                                        holder.decoder, orientation, storedWidth, storedHeight,
                                        rect, sample, colorSpace
                                    )
                                }
                            }
                        } finally {
                            pool.free.offer(holder)
                        }
                    }?.also { tileCache.put(tileKey, it) }
                    if (bitmap != null && !isStale()) {
                        tiles += ViewerTile(rect.left, rect.top, rect.right, rect.bottom, bitmap)
                        emit()
                    }
                }
            }
            jobs.awaitAll()
        }
        currentCoroutineContext().ensureActive()
        if (tiles.isEmpty() || isStale()) return null
        if (sharpenMaxZoom) {
            val plain = synchronized(tiles) { tiles.toList() }
            val sharpenKey = "${item.uri}|${item.modifiedSeconds}|${item.sizeBytes}|" +
                "${visible.left},${visible.top},${visible.right},${visible.bottom}|$sample|unsharp"
            val sharpened = tileCache.get(sharpenKey)?.takeIf { !it.isRecycled }
                ?: runCatching {
                    val compositeWidth = maxOf(1, (visible.width() + sample - 1) / sample)
                    val compositeHeight = maxOf(1, (visible.height() + sample - 1) / sample)
                    val composite = Bitmap.createBitmap(
                        compositeWidth, compositeHeight, Bitmap.Config.ARGB_8888
                    )
                    try {
                        val canvas = Canvas(composite)
                        val paint = Paint().apply { isFilterBitmap = true }
                        for (tile in plain) {
                            if (tile.bitmap.isRecycled) continue
                            canvas.drawBitmap(
                                tile.bitmap,
                                null,
                                RectF(
                                    (tile.left - visible.left).toFloat() / sample,
                                    (tile.top - visible.top).toFloat() / sample,
                                    (tile.right - visible.left).toFloat() / sample,
                                    (tile.bottom - visible.top).toFloat() / sample
                                ),
                                paint
                            )
                        }
                        composite.setHasAlpha(false)
                        unsharpMask(composite)
                    } finally {
                        if (!composite.isRecycled) composite.recycle()
                    }
                }.getOrNull()?.also { tileCache.put(sharpenKey, it) }
            if (sharpened != null && !sharpened.isRecycled && !isStale()) {
                tiles += ViewerTile(
                    visible.left, visible.top, visible.right, visible.bottom,
                    sharpened, sharpened = true
                )
                emit()
            }
        }
        if (isStale()) return null
        return ViewerTiles(synchronized(tiles) { tiles.toList() }, orientedWidth, orientedHeight)
    }

    private fun unsharpMask(source: Bitmap): Bitmap? {
        if (source.isRecycled || source.width < 32 || source.height < 32) return null
        val longSide = maxOf(source.width, source.height)
        val work = if (longSide > 2560) {
            val ratio = 2560f / longSide
            Bitmap.createScaledBitmap(
                source,
                (source.width * ratio).toInt().coerceAtLeast(1),
                (source.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            source
        }
        try {
            val down = Bitmap.createScaledBitmap(
                work,
                maxOf(1, work.width / 2),
                maxOf(1, work.height / 2),
                true
            )
            val blurred = Bitmap.createScaledBitmap(down, work.width, work.height, true)
            if (down != blurred && down != work && !down.isRecycled) down.recycle()
            try {
                val count = work.width * work.height
                val pixels = IntArray(count)
                val blurPixels = IntArray(count)
                work.getPixels(pixels, 0, work.width, 0, 0, work.width, work.height)
                blurred.getPixels(blurPixels, 0, work.width, 0, 0, work.width, work.height)
                val threshold = 3
                for (i in 0 until count) {
                    val pixel = pixels[i]
                    val blur = blurPixels[i]
                    val red = (pixel shr 16) and 0xFF
                    val redDiff = red - ((blur shr 16) and 0xFF)
                    val redAdjusted = when {
                        redDiff > threshold -> redDiff - threshold
                        redDiff < -threshold -> redDiff + threshold
                        else -> 0
                    }
                    val green = (pixel shr 8) and 0xFF
                    val greenDiff = green - ((blur shr 8) and 0xFF)
                    val greenAdjusted = when {
                        greenDiff > threshold -> greenDiff - threshold
                        greenDiff < -threshold -> greenDiff + threshold
                        else -> 0
                    }
                    val blue = pixel and 0xFF
                    val blueDiff = blue - (blur and 0xFF)
                    val blueAdjusted = when {
                        blueDiff > threshold -> blueDiff - threshold
                        blueDiff < -threshold -> blueDiff + threshold
                        else -> 0
                    }
                    val sharpenedRed = (red + redAdjusted * 45 / 100).coerceIn(0, 255)
                    val sharpenedGreen = (green + greenAdjusted * 45 / 100).coerceIn(0, 255)
                    val sharpenedBlue = (blue + blueAdjusted * 45 / 100).coerceIn(0, 255)
                    pixels[i] = (pixel and -16777216) or
                        (sharpenedRed shl 16) or (sharpenedGreen shl 8) or sharpenedBlue
                }
                val output = Bitmap.createBitmap(work.width, work.height, Bitmap.Config.ARGB_8888)
                output.setPixels(pixels, 0, work.width, 0, 0, work.width, work.height)
                output.setHasAlpha(false)
                return output
            } finally {
                if (blurred != work && !blurred.isRecycled) blurred.recycle()
            }
        } finally {
            if (work != source && !work.isRecycled) work.recycle()
        }
    }

    private fun decodeTile(
        decoder: BitmapRegionDecoder,
        orientation: Int,
        storedWidth: Int,
        storedHeight: Int,
        orientedRect: Rect,
        sample: Int,
        colorSpace: ColorSpace?
    ): Bitmap? {
        val storedRect = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> Rect(
                orientedRect.top,
                storedHeight - orientedRect.right,
                orientedRect.bottom,
                storedHeight - orientedRect.left
            )
            ExifInterface.ORIENTATION_ROTATE_180 -> Rect(
                storedWidth - orientedRect.right,
                storedHeight - orientedRect.bottom,
                storedWidth - orientedRect.left,
                storedHeight - orientedRect.top
            )
            ExifInterface.ORIENTATION_ROTATE_270 -> Rect(
                storedWidth - orientedRect.bottom,
                orientedRect.left,
                storedWidth - orientedRect.top,
                orientedRect.right
            )
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Rect(
                storedWidth - orientedRect.right,
                orientedRect.top,
                storedWidth - orientedRect.left,
                orientedRect.bottom
            )
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> Rect(
                orientedRect.left,
                storedHeight - orientedRect.bottom,
                orientedRect.right,
                storedHeight - orientedRect.top
            )
            else -> Rect(orientedRect)
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            if (colorSpace != null) inPreferredColorSpace = colorSpace
        }
        val raw = runCatching { decoder.decodeRegion(storedRect, options) }.getOrNull()
            ?: return null
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return raw
        }
        val transformed = runCatching {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        }.getOrNull() ?: return raw
        if (transformed != raw) raw.recycle()
        return transformed
    }

    fun trimToFraction(fraction: Float) {
        cache.trimToSize((maxBytes * fraction.coerceIn(0f, 1f)).toInt())
        tileCache.trimToSize((tileMaxBytes * fraction.coerceIn(0f, 1f)).toInt())
    }
}
