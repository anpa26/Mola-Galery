package id.mola.galery.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VideoEditOptions(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = Long.MAX_VALUE,
    val colorMatrix: FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    ),
    val cropAspect: Float? = null,
    val flip: Boolean = false,
    val rotationDegrees: Float = 0f,
    val straightenDegrees: Float = 0f,
    val skewVertical: Float = 0f,
    val skewPerspective: Float = 0f,
    val sharpness: Float = 0f,
    val vignette: Float = 0f,
    val bokeh: Float = 0f,
    val stabilize: Boolean = false,
    val stabilizeStrength: Float = 60f,
    val stabilizeQuality: Float = 50f
)

object VideoStabilize {
    private const val MAX_FRAMES = 3600
    private const val ZOOM = 1.09f
    private const val ANALYSIS_CACHE_VERSION = 1
    private const val ANALYSIS_MEMORY_CACHE_LIMIT = 4
    private const val ANALYSIS_DISK_CACHE_LIMIT = 24

    private data class VideoMeta(
        val durationMs: Long,
        val rotation: Int,
        val width: Int,
        val height: Int,
        val fps: Float
    )

    private data class TrimPlan(
        val trimStartMs: Long,
        val trimEndMs: Long,
        val frameCount: Int,
        val startFrame: Int
    )

    private data class AnalysisKey(
        val uri: String,
        val sizeBytes: Long,
        val modifiedSeconds: Long,
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val fpsBits: Int,
        val trimStartMs: Long,
        val trimEndMs: Long,
        val quality: Int,
        val mode: String
    ) {
        fun diskName(): String {
            val raw = listOf(
                ANALYSIS_CACHE_VERSION, uri, sizeBytes, modifiedSeconds, durationMs,
                width, height, fpsBits, trimStartMs, trimEndMs, quality, mode
            ).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) } + ".bin"
        }
    }

    private class MotionPath(
        val cumulativeX: FloatArray,
        val cumulativeY: FloatArray,
        val fps: Float,
        val width: Int,
        val height: Int,
        val analysisWidth: Int,
        val analysisHeight: Int
    ) {
        val frameCount: Int get() = cumulativeX.size

        fun corrections(strength: Float): List<Pair<Float, Float>> {
            val window = max(
                5,
                (fps * (0.3f + strength.coerceIn(0f, 100f) / 100f * 0.9f)).roundToInt()
            ).let { if (it % 2 == 0) it + 1 else it }
            val amount = 0.35f + strength.coerceIn(0f, 100f) / 100f * 0.65f
            val scaleX = width.toFloat() / analysisWidth
            val scaleY = height.toFloat() / analysisHeight
            val maxShiftX = width * (ZOOM - 1f) / 2f * 0.92f
            val maxShiftY = height * (ZOOM - 1f) / 2f * 0.92f
            val prefixX = prefixSums(cumulativeX)
            val prefixY = prefixSums(cumulativeY)
            return List(frameCount) { i ->
                val smoothX = movingAverage(prefixX, i, window, frameCount)
                val smoothY = movingAverage(prefixY, i, window, frameCount)
                val correctionX = ((smoothX - cumulativeX[i]) * scaleX * amount)
                    .coerceIn(-maxShiftX, maxShiftX)
                val correctionY = ((smoothY - cumulativeY[i]) * scaleY * amount)
                    .coerceIn(-maxShiftY, maxShiftY)
                correctionX to correctionY
            }
        }
    }

    private class AnalysisEntry(
        val progress: MutableStateFlow<Float>,
        val deferred: Deferred<MotionPath>
    ) {
        @Volatile var precomputeRequested: Boolean = false
        val waiters = AtomicInteger(0)
    }

    private class PreparedAnalysis(
        val path: MotionPath?,
        val entry: AnalysisEntry?
    )

    private val analysisScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val analysisLock = Any()
    private val analysisMemoryCache = LinkedHashMap<AnalysisKey, MotionPath>(8, 0.75f, true)
    private val analysisInFlight = HashMap<AnalysisKey, AnalysisEntry>()

    @Volatile
    private var cachedFlow: RaftFlow? = null

    private fun obtainFlow(context: Context): RaftFlow? {
        if (isMolaLighterStabilizerEnabled(context)) return null
        val tier = StabilizerModel.effectiveTier(context)
        synchronized(this) {
            val cached = cachedFlow
            if (cached != null && cached.tier == tier) return cached
            cached?.close()
            cachedFlow = null
            val created = runCatching { RaftFlow(context) }.getOrNull()
            cachedFlow = created
            return created
        }
    }

    private fun evictFlow(flow: RaftFlow) {
        synchronized(this) {
            if (cachedFlow === flow) cachedFlow = null
        }
        flow.close()
    }

    private fun hardwareCodecNames(mime: String, encoder: Boolean): List<String?> {
        val names = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    info.isEncoder == encoder && info.isHardwareAccelerated &&
                        info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                        (!encoder || runCatching {
                            info.getCapabilitiesForType(mime).colorFormats.contains(
                                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                            )
                        }.getOrDefault(false))
                }
                .map { it.name }
        }.getOrDefault(emptyList())
        return names + listOf<String?>(null)
    }

    private fun throughputFormat(base: MediaFormat, operatingRate: Int): MediaFormat {
        return MediaFormat(base).apply {
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (operatingRate > 0) {
                setInteger(MediaFormat.KEY_OPERATING_RATE, operatingRate)
            } else {
                removeKey(MediaFormat.KEY_OPERATING_RATE)
            }
        }
    }

    private fun startEncoder(base: MediaFormat): Pair<MediaCodec, Surface> {
        var lastError: Throwable? = null
        for (name in hardwareCodecNames(MediaFormat.MIMETYPE_VIDEO_AVC, true)) {
            for (rate in intArrayOf(Int.MAX_VALUE, 240, 0)) {
                for (speedTuned in booleanArrayOf(true, false)) {
                    var codec: MediaCodec? = null
                    var surface: Surface? = null
                    try {
                        codec = if (name == null) {
                            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                        } else {
                            MediaCodec.createByCodecName(name)
                        }
                        val format = throughputFormat(base, rate)
                        if (speedTuned) {
                            format.setInteger(
                                MediaFormat.KEY_BITRATE_MODE,
                                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                            )
                            runCatching {
                                val range = codec.codecInfo
                                    .getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                                    .encoderCapabilities.complexityRange
                                format.setInteger(
                                    MediaFormat.KEY_COMPLEXITY,
                                    range.lower + (range.upper - range.lower) / 4
                                )
                            }
                        }
                        codec.configure(
                            format, null, null,
                            MediaCodec.CONFIGURE_FLAG_ENCODE
                        )
                        surface = codec.createInputSurface()
                        codec.start()
                        return codec to surface
                    } catch (error: Throwable) {
                        lastError = error
                        runCatching { surface?.release() }
                        runCatching { codec?.release() }
                    }
                }
            }
        }
        throw lastError ?: IllegalStateException("Could not start video encoder")
    }

    private fun startDecoder(base: MediaFormat, mime: String, surface: Surface): MediaCodec {
        var lastError: Throwable? = null
        for (name in hardwareCodecNames(mime, false)) {
            for (rate in intArrayOf(Int.MAX_VALUE, 240, 0)) {
                var codec: MediaCodec? = null
                try {
                    codec = if (name == null) {
                        MediaCodec.createDecoderByType(mime)
                    } else {
                        MediaCodec.createByCodecName(name)
                    }
                    codec.configure(throughputFormat(base, rate), surface, null, 0)
                    codec.start()
                    return codec
                } catch (error: Throwable) {
                    lastError = error
                    runCatching { codec?.release() }
                }
            }
        }
        throw lastError ?: IllegalStateException("Could not start video decoder")
    }

    suspend fun stabilize(
        context: Context,
        uri: Uri,
        strength: Float,
        quality: Float = 50f,
        onProgress: (Float) -> Unit
    ): File = export(
        context, uri,
        VideoEditOptions(
            stabilize = true,
            stabilizeStrength = strength,
            stabilizeQuality = quality
        ),
        onProgress
    )

    suspend fun precompute(context: Context, uri: Uri, options: VideoEditOptions) {
        if (!options.stabilize) return
        if (!StabilizerModel.isDownloaded(context) &&
            !isMolaLighterStabilizerEnabled(context)
        ) return
        val appContext = context.applicationContext
        try {
            withContext(Dispatchers.Default) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(appContext, uri)
                    val meta = readMeta(appContext, uri, retriever)
                    val plan = trimPlan(meta, options)
                    val key = analysisKey(appContext, uri, meta, plan, options)
                    val entry = prepareAnalysis(
                        appContext, uri, meta, plan, options, key, true
                    ).entry ?: return@withContext
                    try {
                        entry.deferred.await()
                    } catch (error: CancellationException) {
                        releaseAnalysis(key, entry, precompute = true)
                        throw error
                    } catch (error: Throwable) {
                    }
                } finally {
                    runCatching { retriever.release() }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
        }
    }

    suspend fun export(
        context: Context,
        uri: Uri,
        options: VideoEditOptions,
        onProgress: (Float) -> Unit
    ): File {
        if (options.stabilize && !StabilizerModel.isDownloaded(context) &&
            !isMolaLighterStabilizerEnabled(context)
        ) {
            throw IllegalStateException(
                "Mola Stabilizer Feature model not downloaded yet."
            )
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val meta = readMeta(context, uri, retriever)
            val plan = trimPlan(meta, options)
            val corrections = if (options.stabilize) {
                val path = motionPath(context, uri, meta, plan, options) { value ->
                    onProgress(value * 0.45f)
                }
                path.corrections(options.stabilizeStrength)
            } else {
                List(plan.frameCount) { 0f to 0f }
            }
            val output = File(
                context.cacheDir,
                if (options.stabilize) {
                    "stabilized_${System.currentTimeMillis()}.mp4"
                } else {
                    "edited_${System.currentTimeMillis()}.mp4"
                }
            )
            val renderStart = if (options.stabilize) 0.45f else 0f
            render(
                context, uri, retriever, output, meta.width, meta.height, meta.rotation,
                meta.fps, plan.frameCount, corrections, options,
                plan.trimStartMs, plan.trimEndMs, plan.startFrame
            ) { value -> onProgress(renderStart + value * (1f - renderStart)) }
            onProgress(1f)
            return output
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun readMeta(
        context: Context,
        uri: Uri,
        retriever: MediaMetadataRetriever
    ): VideoMeta {
        val durationMs = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: throw IllegalStateException("Could not read this video")
        val rotation = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
        )?.toIntOrNull() ?: 0
        var width = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
        )?.toIntOrNull() ?: 0
        var height = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
        )?.toIntOrNull() ?: 0
        if (rotation == 90 || rotation == 270) {
            val swap = width
            width = height
            height = swap
        }
        if (width <= 0 || height <= 0) throw IllegalStateException("Could not read this video")
        val captureFps = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE
        )?.toFloatOrNull()
        val fps = (trackFrameRate(context, uri) ?: captureFps ?: 30f)
            .coerceIn(12f, 120f)
        return VideoMeta(durationMs, rotation, width, height, fps)
    }

    private fun trimPlan(meta: VideoMeta, options: VideoEditOptions): TrimPlan {
        val trimStartMs = options.trimStartMs.coerceIn(0L, max(0L, meta.durationMs - 100L))
        val trimEndMs = options.trimEndMs.coerceIn(trimStartMs + 100L, meta.durationMs)
        val frameCount = min(
            MAX_FRAMES,
            max(2, ((trimEndMs - trimStartMs) / 1000.0 * meta.fps).roundToInt())
        )
        val startFrame = (trimStartMs / 1000.0 * meta.fps).roundToInt()
        return TrimPlan(trimStartMs, trimEndMs, frameCount, startFrame)
    }

    private fun analysisKey(
        context: Context,
        uri: Uri,
        meta: VideoMeta,
        plan: TrimPlan,
        options: VideoEditOptions
    ): AnalysisKey {
        var sizeBytes = 0L
        var modifiedSeconds = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    android.provider.OpenableColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED
                ),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    if (!cursor.isNull(0)) sizeBytes = cursor.getLong(0)
                    if (!cursor.isNull(1)) modifiedSeconds = cursor.getLong(1)
                }
            }
        }
        val mode = if (isMolaLighterStabilizerEnabled(context)) {
            "lighter"
        } else {
            StabilizerModel.effectiveTier(context)?.key ?: "none"
        }
        return AnalysisKey(
            uri = uri.toString(),
            sizeBytes = sizeBytes,
            modifiedSeconds = modifiedSeconds,
            durationMs = meta.durationMs,
            width = meta.width,
            height = meta.height,
            fpsBits = meta.fps.toRawBits(),
            trimStartMs = plan.trimStartMs,
            trimEndMs = plan.trimEndMs,
            quality = options.stabilizeQuality.roundToInt().coerceIn(10, 100),
            mode = mode
        )
    }

    private suspend fun motionPath(
        context: Context,
        uri: Uri,
        meta: VideoMeta,
        plan: TrimPlan,
        options: VideoEditOptions,
        onProgress: (Float) -> Unit
    ): MotionPath {
        val key = analysisKey(context, uri, meta, plan, options)
        val prepared = prepareAnalysis(context, uri, meta, plan, options, key, false)
        prepared.path?.let { cached ->
            onProgress(1f)
            return cached
        }
        val entry = prepared.entry
            ?: throw IllegalStateException("Could not analyze this video")
        entry.waiters.incrementAndGet()
        try {
            return coroutineScope {
                val watcher = launch {
                    entry.progress.collect { value -> onProgress(value) }
                }
                try {
                    entry.deferred.await()
                } finally {
                    watcher.cancel()
                }
            }
        } catch (error: CancellationException) {
            releaseAnalysis(key, entry, precompute = false)
            throw error
        } finally {
            entry.waiters.decrementAndGet()
        }
    }

    private fun prepareAnalysis(
        context: Context,
        uri: Uri,
        meta: VideoMeta,
        plan: TrimPlan,
        options: VideoEditOptions,
        key: AnalysisKey,
        precompute: Boolean
    ): PreparedAnalysis {
        synchronized(analysisLock) {
            analysisMemoryCache[key]?.let { return PreparedAnalysis(it, null) }
            analysisInFlight[key]?.let { existing ->
                if (precompute) existing.precomputeRequested = true
                return PreparedAnalysis(null, existing)
            }
        }
        loadDiskAnalysis(context, key, meta, plan)?.let { cached ->
            synchronized(analysisLock) { putMemoryAnalysis(key, cached) }
            return PreparedAnalysis(cached, null)
        }
        synchronized(analysisLock) {
            analysisMemoryCache[key]?.let { return PreparedAnalysis(it, null) }
            analysisInFlight[key]?.let { existing ->
                if (precompute) existing.precomputeRequested = true
                return PreparedAnalysis(null, existing)
            }
            val progress = MutableStateFlow(0f)
            val appContext = context.applicationContext
            val quality = key.quality.toFloat()
            lateinit var entry: AnalysisEntry
            val deferred = analysisScope.async {
                try {
                    val retriever = MediaMetadataRetriever()
                    val path = try {
                        retriever.setDataSource(appContext, uri)
                        analyze(
                            appContext, uri, retriever, plan.frameCount,
                            meta.width, meta.height, meta.fps, quality, plan.startFrame
                        ) { value -> progress.value = value }
                    } finally {
                        runCatching { retriever.release() }
                    }
                    synchronized(analysisLock) { putMemoryAnalysis(key, path) }
                    saveDiskAnalysis(appContext, key, path)
                    progress.value = 1f
                    path
                } finally {
                    synchronized(analysisLock) {
                        if (analysisInFlight[key] === entry) analysisInFlight.remove(key)
                    }
                }
            }
            entry = AnalysisEntry(progress, deferred)
            entry.precomputeRequested = precompute
            analysisInFlight[key] = entry
            return PreparedAnalysis(null, entry)
        }
    }

    private fun releaseAnalysis(key: AnalysisKey, entry: AnalysisEntry, precompute: Boolean) {
        val cancel = synchronized(analysisLock) {
            if (precompute) entry.precomputeRequested = false
            val shouldCancel = !entry.precomputeRequested &&
                if (precompute) entry.waiters.get() == 0 else entry.waiters.get() <= 1
            if (shouldCancel && analysisInFlight[key] === entry) {
                analysisInFlight.remove(key)
            }
            shouldCancel
        }
        if (cancel) entry.deferred.cancel()
    }

    private fun putMemoryAnalysis(key: AnalysisKey, path: MotionPath) {
        analysisMemoryCache[key] = path
        while (analysisMemoryCache.size > ANALYSIS_MEMORY_CACHE_LIMIT) {
            val eldest = analysisMemoryCache.keys.firstOrNull() ?: break
            analysisMemoryCache.remove(eldest)
        }
    }

    private fun analysisCacheDir(context: Context): File =
        File(context.cacheDir, "stabilize-analysis").apply { mkdirs() }

    private fun loadDiskAnalysis(
        context: Context,
        key: AnalysisKey,
        meta: VideoMeta,
        plan: TrimPlan
    ): MotionPath? {
        val file = File(analysisCacheDir(context), key.diskName())
        if (!file.isFile) return null
        return runCatching {
            val bytes = file.readBytes()
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            if (buffer.remaining() < 28) return null
            if (buffer.int != ANALYSIS_CACHE_VERSION) return null
            val frameCount = buffer.int
            val fps = buffer.float
            val width = buffer.int
            val height = buffer.int
            val analysisWidth = buffer.int
            val analysisHeight = buffer.int
            if (frameCount != plan.frameCount || frameCount !in 2..MAX_FRAMES) return null
            if (width != meta.width || height != meta.height) return null
            if (fps.toRawBits() != meta.fps.toRawBits()) return null
            if (analysisWidth <= 0 || analysisHeight <= 0) return null
            if (buffer.remaining() != frameCount * 8) return null
            val cumulativeX = FloatArray(frameCount) { buffer.float }
            val cumulativeY = FloatArray(frameCount) { buffer.float }
            if (cumulativeX.any { !it.isFinite() } || cumulativeY.any { !it.isFinite() }) {
                return null
            }
            runCatching { file.setLastModified(System.currentTimeMillis()) }
            MotionPath(
                cumulativeX, cumulativeY, fps, width, height, analysisWidth, analysisHeight
            )
        }.getOrNull()
    }

    private fun saveDiskAnalysis(context: Context, key: AnalysisKey, path: MotionPath) {
        runCatching {
            val dir = analysisCacheDir(context)
            val target = File(dir, key.diskName())
            val temp = File(dir, key.diskName() + ".tmp")
            val buffer = ByteBuffer.allocate(28 + path.frameCount * 8)
                .order(ByteOrder.BIG_ENDIAN)
            buffer.putInt(ANALYSIS_CACHE_VERSION)
            buffer.putInt(path.frameCount)
            buffer.putFloat(path.fps)
            buffer.putInt(path.width)
            buffer.putInt(path.height)
            buffer.putInt(path.analysisWidth)
            buffer.putInt(path.analysisHeight)
            path.cumulativeX.forEach { buffer.putFloat(it) }
            path.cumulativeY.forEach { buffer.putFloat(it) }
            temp.writeBytes(buffer.array())
            if (!temp.renameTo(target)) {
                target.writeBytes(buffer.array())
                temp.delete()
            }
            dir.listFiles { file -> file.extension == "bin" }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(ANALYSIS_DISK_CACHE_LIMIT)
                ?.forEach { runCatching { it.delete() } }
        }
    }

    private fun trackFrameRate(context: Context, uri: Uri): Float? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/")) continue
                if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) return null
                val rate = runCatching {
                    format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                }.getOrNull() ?: runCatching {
                    format.getFloat(MediaFormat.KEY_FRAME_RATE)
                }.getOrNull()
                return rate?.takeIf { it.isFinite() && it > 0f }
            }
            return null
        } catch (error: Throwable) {
            return null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private suspend fun analyze(
        context: Context,
        uri: Uri,
        retriever: MediaMetadataRetriever,
        frameCount: Int,
        width: Int,
        height: Int,
        fps: Float,
        quality: Float,
        startFrame: Int,
        onProgress: (Float) -> Unit
    ): MotionPath {
        val q = quality.coerceIn(10f, 100f) / 100f
        val tierScale = if (isMolaLighterStabilizerEnabled(context)) {
            1f
        } else {
            when (StabilizerModel.effectiveTier(context)) {
                ModelTier.SMART -> 0.55f
                ModelTier.BALANCED -> 0.75f
                else -> 1f
            }
        }
        val sampleFps = (1.5f + q * 4.5f) * tierScale
        val maxSamples = ((45f + q * 135f) * tierScale).roundToInt().coerceAtLeast(12)
        val lighter = isMolaLighterStabilizerEnabled(context)
        val analysisWidth = if (lighter) 320 else 480
        val analysisHeight = if (lighter) 240 else 360
        val step = max(
            max(1, kotlin.math.ceil(fps / sampleFps).toInt()),
            kotlin.math.ceil(frameCount / maxSamples.toFloat()).toInt()
        )
        val sampleIndices = mutableListOf<Int>()
        var sample = 0
        while (sample < frameCount) {
            sampleIndices.add(sample)
            sample += step
        }
        if (sampleIndices.last() != frameCount - 1) sampleIndices.add(frameCount - 1)
        val sampleBitmaps = arrayOfNulls<Bitmap>(sampleIndices.size)
        val extractedCount = AtomicInteger(0)
        coroutineScope {
            val nextPosition = AtomicInteger(0)
            List(min(4, sampleIndices.size)) {
                launch(Dispatchers.Default) {
                    val workerRetriever = MediaMetadataRetriever()
                    try {
                        workerRetriever.setDataSource(context, uri)
                        while (true) {
                            ensureActive()
                            val position = nextPosition.getAndIncrement()
                            if (position >= sampleIndices.size) break
                            val frameIndex = sampleIndices[position]
                            val timeUs =
                                ((startFrame + frameIndex) * 1_000_000.0 / fps).toLong()
                            sampleBitmaps[position] = extractSampleFrame(
                                workerRetriever, timeUs, startFrame + frameIndex,
                                analysisWidth, analysisHeight
                            )
                            onProgress(
                                extractedCount.incrementAndGet().toFloat() /
                                    sampleIndices.size * 0.5f
                            )
                        }
                    } finally {
                        runCatching { workerRetriever.release() }
                    }
                }
            }.joinAll()
        }
        for (position in sampleIndices.indices) {
            if (sampleBitmaps[position] == null) {
                currentCoroutineContext().ensureActive()
                val frameIndex = sampleIndices[position]
                val timeUs = ((startFrame + frameIndex) * 1_000_000.0 / fps).toLong()
                sampleBitmaps[position] = extractSampleFrame(
                    retriever, timeUs, startFrame + frameIndex,
                    analysisWidth, analysisHeight
                )
            }
        }
        val motions = arrayOfNulls<Pair<Float, Float>>(sampleIndices.size)
        motions[0] = 0f to 0f
        try {
            var raft: RaftFlow? = obtainFlow(context)
            if (raft != null) {
                for (position in 1 until sampleIndices.size) {
                    currentCoroutineContext().ensureActive()
                    val previous = sampleBitmaps[position - 1]
                    val current = sampleBitmaps[position]
                    val engine = raft
                    if (previous != null && current != null && engine != null) {
                        motions[position] =
                            runCatching { engine.medianMotion(previous, current) }
                                .getOrElse {
                                    evictFlow(engine)
                                    raft = null
                                    null
                                }
                    }
                    onProgress(
                        0.5f + position.toFloat() / sampleIndices.size * 0.5f
                    )
                }
            }
            if (motions.any { it == null }) {
                val grays = arrayOfNulls<IntArray>(sampleIndices.size)
                coroutineScope {
                    val nextPosition = AtomicInteger(0)
                    List(min(4, sampleIndices.size)) {
                        launch(Dispatchers.Default) {
                            while (true) {
                                ensureActive()
                                val position = nextPosition.getAndIncrement()
                                if (position >= sampleIndices.size) break
                                grays[position] =
                                    sampleBitmaps[position]?.let { grayscale(it) }
                            }
                        }
                    }.joinAll()
                }
                coroutineScope {
                    val nextPosition = AtomicInteger(1)
                    List(min(4, max(1, sampleIndices.size - 1))) {
                        launch(Dispatchers.Default) {
                            while (true) {
                                ensureActive()
                                val position = nextPosition.getAndIncrement()
                                if (position >= sampleIndices.size) break
                                if (motions[position] == null) {
                                    val previousGray = grays[position - 1]
                                    val gray = grays[position]
                                    motions[position] =
                                        if (previousGray != null && gray != null) {
                                            lucasKanadeMotion(
                                                previousGray, gray,
                                                analysisWidth, analysisHeight
                                            )
                                        } else {
                                            0f to 0f
                                        }
                                }
                            }
                        }
                    }.joinAll()
                }
            }
        } finally {
            sampleBitmaps.forEach { bitmap ->
                if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
            }
        }
        val sampleX = FloatArray(sampleIndices.size)
        val sampleY = FloatArray(sampleIndices.size)
        var sumX = 0f
        var sumY = 0f
        for (position in sampleIndices.indices) {
            val motion = motions[position] ?: (0f to 0f)
            if (motion.first.isFinite()) sumX += motion.first
            if (motion.second.isFinite()) sumY += motion.second
            sampleX[position] = sumX
            sampleY[position] = sumY
        }
        onProgress(1f)
        val cumulativeX = FloatArray(frameCount)
        val cumulativeY = FloatArray(frameCount)
        for (position in sampleIndices.indices) {
            val startIndex = sampleIndices[position]
            val endIndex = if (position + 1 < sampleIndices.size) {
                sampleIndices[position + 1]
            } else {
                frameCount - 1
            }
            val nextX = if (position + 1 < sampleIndices.size) sampleX[position + 1] else sampleX[position]
            val nextY = if (position + 1 < sampleIndices.size) sampleY[position + 1] else sampleY[position]
            val span = max(1, endIndex - startIndex)
            for (i in startIndex..endIndex) {
                val fraction = (i - startIndex).toFloat() / span
                cumulativeX[i] = sampleX[position] + (nextX - sampleX[position]) * fraction
                cumulativeY[i] = sampleY[position] + (nextY - sampleY[position]) * fraction
            }
        }
        return MotionPath(
            cumulativeX, cumulativeY, fps, width, height, analysisWidth, analysisHeight
        )
    }

    private fun extractSampleFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        frameIndex: Int,
        width: Int,
        height: Int
    ): Bitmap? {
        return runCatching {
            retriever.getScaledFrameAtTime(
                timeUs, MediaMetadataRetriever.OPTION_CLOSEST, width, height
            )?.let { frame ->
                if (frame.width == width && frame.height == height) {
                    frame
                } else {
                    Bitmap.createScaledBitmap(frame, width, height, true)
                        .also { if (it != frame && !frame.isRecycled) frame.recycle() }
                }
            }
        }.getOrNull() ?: runCatching {
            retriever.getFramesAtIndex(frameIndex, 1).firstOrNull()?.let { frame ->
                Bitmap.createScaledBitmap(frame, width, height, true)
                    .also { if (it != frame && !frame.isRecycled) frame.recycle() }
            }
        }.getOrNull()
    }

    private fun grayscale(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            pixels[i] = (red * 299 + green * 587 + blue * 114) / 1000
        }
        return pixels
    }

    private fun lucasKanadeMotion(
        previous: IntArray,
        current: IntArray,
        width: Int,
        height: Int
    ): Pair<Float, Float> {
        if (previous.size < width * height || current.size < width * height) {
            return 0f to 0f
        }
        val levels = 3
        val prevPyramid = buildPyramid(previous, width, height, levels)
        val currPyramid = buildPyramid(current, width, height, levels)
        val displacementsX = mutableListOf<Float>()
        val displacementsY = mutableListOf<Float>()
        val margin = 24
        val step = 24
        var pointY = margin
        while (pointY < height - margin) {
            var pointX = margin
            while (pointX < width - margin) {
                if (cornerScore(previous, width, height, pointX, pointY) > 900f) {
                    val tracked = trackPoint(
                        prevPyramid, currPyramid, pointX.toFloat(), pointY.toFloat()
                    )
                    if (tracked != null) {
                        val dx = tracked.first - pointX
                        val dy = tracked.second - pointY
                        if (abs(dx) <= 48f && abs(dy) <= 48f) {
                            displacementsX.add(dx)
                            displacementsY.add(dy)
                        }
                    }
                }
                pointX += step
            }
            pointY += step
        }
        if (displacementsX.size < 6) return 0f to 0f
        val medianX = median(displacementsX)
        val medianY = median(displacementsY)
        val inliersX = mutableListOf<Float>()
        val inliersY = mutableListOf<Float>()
        for (i in displacementsX.indices) {
            if (abs(displacementsX[i] - medianX) <= 2.5f &&
                abs(displacementsY[i] - medianY) <= 2.5f
            ) {
                inliersX.add(displacementsX[i])
                inliersY.add(displacementsY[i])
            }
        }
        if (inliersX.size < 6) return medianX to medianY
        return median(inliersX) to median(inliersY)
    }

    private class PyramidLevel(val pixels: FloatArray, val width: Int, val height: Int)

    private fun buildPyramid(
        source: IntArray,
        width: Int,
        height: Int,
        levels: Int
    ): List<PyramidLevel> {
        val result = mutableListOf<PyramidLevel>()
        var pixels = FloatArray(source.size) { source[it].toFloat() }
        var levelWidth = width
        var levelHeight = height
        result.add(PyramidLevel(pixels, levelWidth, levelHeight))
        repeat(levels - 1) {
            val nextWidth = max(1, levelWidth / 2)
            val nextHeight = max(1, levelHeight / 2)
            val next = FloatArray(nextWidth * nextHeight)
            for (y in 0 until nextHeight) {
                val sourceY = min(levelHeight - 1, y * 2)
                for (x in 0 until nextWidth) {
                    val sourceX = min(levelWidth - 1, x * 2)
                    val rightX = min(levelWidth - 1, sourceX + 1)
                    val bottomY = min(levelHeight - 1, sourceY + 1)
                    next[y * nextWidth + x] = (
                        pixels[sourceY * levelWidth + sourceX] +
                            pixels[sourceY * levelWidth + rightX] +
                            pixels[bottomY * levelWidth + sourceX] +
                            pixels[bottomY * levelWidth + rightX]
                        ) * 0.25f
                }
            }
            pixels = next
            levelWidth = nextWidth
            levelHeight = nextHeight
            result.add(PyramidLevel(pixels, levelWidth, levelHeight))
        }
        return result
    }

    private fun cornerScore(
        pixels: IntArray,
        width: Int,
        height: Int,
        centerX: Int,
        centerY: Int
    ): Float {
        var xx = 0f
        var yy = 0f
        var xy = 0f
        val radius = 3
        for (y in centerY - radius..centerY + radius) {
            if (y <= 0 || y >= height - 1) continue
            for (x in centerX - radius..centerX + radius) {
                if (x <= 0 || x >= width - 1) continue
                val index = y * width + x
                val gx = (pixels[index + 1] - pixels[index - 1]) * 0.5f
                val gy = (pixels[index + width] - pixels[index - width]) * 0.5f
                xx += gx * gx
                yy += gy * gy
                xy += gx * gy
            }
        }
        val trace = xx + yy
        val determinant = xx * yy - xy * xy
        if (trace <= 0f) return 0f
        return determinant / trace
    }

    private fun trackPoint(
        previous: List<PyramidLevel>,
        current: List<PyramidLevel>,
        startX: Float,
        startY: Float
    ): Pair<Float, Float>? {
        var guessX = startX
        var guessY = startY
        for (levelIndex in previous.lastIndex downTo 0) {
            val scale = 1f / (1 shl levelIndex)
            val prevLevel = previous[levelIndex]
            val currLevel = current[levelIndex]
            val pointX = startX * scale
            val pointY = startY * scale
            var currentX = guessX * scale
            var currentY = guessY * scale
            val radius = 6
            for (iteration in 0 until 6) {
                var xx = 0f
                var yy = 0f
                var xy = 0f
                var xt = 0f
                var yt = 0f
                var samples = 0
                for (offsetY in -radius..radius) {
                    for (offsetX in -radius..radius) {
                        val prevValue = sampleBilinear(
                            prevLevel, pointX + offsetX, pointY + offsetY
                        ) ?: continue
                        val sampleX = currentX + offsetX
                        val sampleY = currentY + offsetY
                        val currValue = sampleBilinear(currLevel, sampleX, sampleY)
                            ?: continue
                        val gx = (
                            (sampleBilinear(currLevel, sampleX + 1f, sampleY) ?: currValue) -
                                (sampleBilinear(currLevel, sampleX - 1f, sampleY) ?: currValue)
                            ) * 0.5f
                        val gy = (
                            (sampleBilinear(currLevel, sampleX, sampleY + 1f) ?: currValue) -
                                (sampleBilinear(currLevel, sampleX, sampleY - 1f) ?: currValue)
                            ) * 0.5f
                        val difference = prevValue - currValue
                        xx += gx * gx
                        yy += gy * gy
                        xy += gx * gy
                        xt += gx * difference
                        yt += gy * difference
                        samples++
                    }
                }
                if (samples < 40) return null
                val determinant = xx * yy - xy * xy
                if (abs(determinant) < 1f) return null
                var deltaX = (yy * xt - xy * yt) / determinant
                var deltaY = (xx * yt - xy * xt) / determinant
                if (!deltaX.isFinite() || !deltaY.isFinite()) return null
                deltaX = deltaX.coerceIn(-8f, 8f)
                deltaY = deltaY.coerceIn(-8f, 8f)
                currentX += deltaX
                currentY += deltaY
                if (abs(deltaX) < 0.01f && abs(deltaY) < 0.01f) break
            }
            guessX = currentX / scale
            guessY = currentY / scale
        }
        val base = previous[0]
        if (guessX < 4f || guessY < 4f ||
            guessX >= base.width - 4f || guessY >= base.height - 4f
        ) return null
        return guessX to guessY
    }

    private fun sampleBilinear(level: PyramidLevel, x: Float, y: Float): Float? {
        if (x < 0f || y < 0f || x >= level.width - 1f || y >= level.height - 1f) {
            return null
        }
        val x0 = x.toInt()
        val y0 = y.toInt()
        val fractionX = x - x0
        val fractionY = y - y0
        val index = y0 * level.width + x0
        val top = level.pixels[index] * (1f - fractionX) +
            level.pixels[index + 1] * fractionX
        val bottom = level.pixels[index + level.width] * (1f - fractionX) +
            level.pixels[index + level.width + 1] * fractionX
        return top * (1f - fractionY) + bottom * fractionY
    }

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    private fun prefixSums(values: FloatArray): FloatArray {
        val prefix = FloatArray(values.size + 1)
        for (i in values.indices) prefix[i + 1] = prefix[i] + values[i]
        return prefix
    }

    private fun movingAverage(prefix: FloatArray, index: Int, window: Int, count: Int): Float {
        val half = window / 2
        val start = max(0, index - half)
        val end = min(count - 1, index + half)
        return (prefix[end + 1] - prefix[start]) / (end - start + 1)
    }

    private suspend fun render(
        context: Context,
        uri: Uri,
        retriever: MediaMetadataRetriever,
        output: File,
        width: Int,
        height: Int,
        rotation: Int,
        fps: Float,
        frameCount: Int,
        corrections: List<Pair<Float, Float>>,
        options: VideoEditOptions,
        trimStartMs: Long,
        trimEndMs: Long,
        startFrame: Int,
        onProgress: (Float) -> Unit
    ) {
        val userRotation = ((options.rotationDegrees % 360f) + 360f) % 360f
        var baseWidth = width
        var baseHeight = height
        if (userRotation == 90f || userRotation == 270f) {
            baseWidth = height
            baseHeight = width
        }
        val cropAspect = options.cropAspect?.takeIf { it > 0f }
        if (cropAspect != null) {
            val baseAspect = baseWidth.toFloat() / baseHeight.toFloat()
            if (baseAspect > cropAspect) {
                baseWidth = (baseHeight * cropAspect).roundToInt()
            } else {
                baseHeight = (baseWidth / cropAspect).roundToInt()
            }
        }
        val outWidth = max(2, baseWidth - baseWidth % 2)
        val outHeight = max(2, baseHeight - baseHeight % 2)
        val zoom = if (options.stabilize) ZOOM else 1f
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outWidth, outHeight)
        val bitrate = (outWidth.toLong() * outHeight * fps * 0.12f)
            .roundToInt().coerceIn(2_000_000, 32_000_000)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps.roundToInt())
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 4)
        format.setInteger(MediaFormat.KEY_PRIORITY, 0)
        format.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        format.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
        )
        val (encoder, inputSurface) = startEncoder(format)
        val drainStop = AtomicBoolean(false)
        val drainEndSignalledAtMs = AtomicLong(0L)
        val drainError = AtomicReference<Throwable?>(null)
        var drainThread: Thread? = null
        var muxer: MediaMuxer? = null
        var audioExtractor: MediaExtractor? = null
        try {
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrack = -1
            var audioTrack = -1
            var muxerStarted = false
            audioExtractor = MediaExtractor()
            audioExtractor.setDataSource(context, uri, null)
            var audioFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val trackFormat = audioExtractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioExtractor.selectTrack(i)
                    audioFormat = trackFormat
                    break
                }
            }
            drainThread = Thread({
                val bufferInfo = MediaCodec.BufferInfo()
                try {
                    while (!drainStop.get()) {
                        val endSignalledAtMs = drainEndSignalledAtMs.get()
                        if (endSignalledAtMs > 0L &&
                            System.currentTimeMillis() - endSignalledAtMs > 5000L
                        ) {
                            break
                        }
                        val index = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
                        when {
                            index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                videoTrack = muxer!!.addTrack(encoder.outputFormat)
                                if (audioFormat != null) {
                                    audioTrack = muxer!!.addTrack(audioFormat)
                                }
                                muxer!!.start()
                                muxerStarted = true
                            }
                            index >= 0 -> {
                                val buffer = encoder.getOutputBuffer(index)
                                if (buffer != null && muxerStarted &&
                                    bufferInfo.size > 0 &&
                                    bufferInfo.flags and
                                        MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                                ) {
                                    buffer.position(bufferInfo.offset)
                                    buffer.limit(bufferInfo.offset + bufferInfo.size)
                                    muxer!!.writeSampleData(videoTrack, buffer, bufferInfo)
                                }
                                val done = bufferInfo.flags and
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                                encoder.releaseOutputBuffer(index, false)
                                if (done) break
                            }
                        }
                    }
                } catch (error: Throwable) {
                    drainError.set(error)
                }
            }, "mola-video-drain").apply { start() }
            var renderedFrames = 0
            try {
                renderedFrames = renderGpuFrames(
                    context, uri, inputSurface, outWidth, outHeight, rotation,
                    fps, frameCount, corrections, options, trimStartMs, trimEndMs, zoom,
                    onRendered = { renderedFrames = it },
                    onProgress = onProgress
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (renderedFrames > 0) throw error
            }
            if (renderedFrames == 0) {
                val renderer = SurfaceRenderer(inputSurface, outWidth, outHeight, width, height, options)
                try {
                    val frameBytes = max(1L, outWidth.toLong() * outHeight.toLong() * 4L)
                    val batchSize = (64L * 1024L * 1024L / frameBytes).toInt().coerceIn(2, 8)
                    var lastProgress = -1f
                    var index = 0
                    while (index < frameCount) {
                        currentCoroutineContext().ensureActive()
                        val batch = min(batchSize, frameCount - index)
                        val frames = runCatching { retriever.getFramesAtIndex(index + startFrame, batch) }
                            .getOrNull() ?: emptyList()
                        if (frames.isEmpty()) break
                        try {
                            for (frame in frames) {
                                if (index >= frameCount) break
                                currentCoroutineContext().ensureActive()
                                val correction = corrections[index]
                                val ptsNs = (index * 1_000_000_000.0 / fps).toLong()
                                renderer.draw(frame, correction.first, correction.second, zoom, ptsNs)
                                if (!frame.isRecycled) frame.recycle()
                                index++
                                val progress = index.toFloat() / frameCount * 0.92f
                                if (progress - lastProgress >= 0.01f || index == frameCount) {
                                    lastProgress = progress
                                    onProgress(progress)
                                }
                            }
                        } finally {
                            frames.forEach { if (!it.isRecycled) it.recycle() }
                        }
                    }
                    renderedFrames = index
                } finally {
                    renderer.release()
                }
            }
            if (renderedFrames == 0) throw IllegalStateException("Could not render this video")
            encoder.signalEndOfInputStream()
            drainEndSignalledAtMs.set(System.currentTimeMillis())
            drainThread?.join(6000)
            drainError.get()?.let { throw it }
            if (muxerStarted && audioTrack >= 0 && audioExtractor != null) {
                copyAudio(audioExtractor, muxer!!, audioTrack, trimStartMs, trimEndMs)
            }
            onProgress(1f)
        } catch (error: CancellationException) {
            runCatching { output.delete() }
            throw error
        } catch (error: Throwable) {
            runCatching { output.delete() }
            throw error
        } finally {
            drainStop.set(true)
            runCatching { drainThread?.join(2000) }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { inputSurface.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    private suspend fun renderGpuFrames(
        context: Context,
        uri: Uri,
        inputSurface: Surface,
        outWidth: Int,
        outHeight: Int,
        rotation: Int,
        fps: Float,
        frameCount: Int,
        corrections: List<Pair<Float, Float>>,
        options: VideoEditOptions,
        trimStartMs: Long,
        trimEndMs: Long,
        zoom: Float,
        onRendered: (Int) -> Unit,
        onProgress: (Float) -> Unit
    ): Int {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var renderer: GpuRenderer? = null
        val feederStop = AtomicBoolean(false)
        val feederError = AtomicReference<Throwable?>(null)
        var feederThread: Thread? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    extractor.selectTrack(i)
                    trackFormat = format
                    break
                }
            }
            val format = trackFormat ?: throw IllegalStateException("No video track")
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("No video track")
            val sourceWidth = format.getInteger(MediaFormat.KEY_WIDTH)
            val sourceHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
            renderer = GpuRenderer(
                inputSurface, outWidth, outHeight, sourceWidth, sourceHeight, rotation, options
            )
            decoder = startDecoder(format, mime, renderer.decoderSurface)
            val trimStartUs = trimStartMs * 1000L
            val trimEndUs = trimEndMs * 1000L
            if (trimStartUs > 0L) {
                extractor.seekTo(trimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val activeDecoder = decoder
                ?: throw IllegalStateException("Could not start video decoder")
            feederThread = Thread({
                try {
                    var inputDone = false
                    while (!inputDone && !feederStop.get()) {
                        val inputIndex = activeDecoder.dequeueInputBuffer(10_000)
                        if (inputIndex < 0) continue
                        val buffer = activeDecoder.getInputBuffer(inputIndex)
                        val sampleTimeUs = extractor.sampleTime
                        val size = if (buffer == null || sampleTimeUs < 0L ||
                            sampleTimeUs > trimEndUs
                        ) {
                            -1
                        } else {
                            extractor.readSampleData(buffer, 0)
                        }
                        if (size < 0) {
                            activeDecoder.queueInputBuffer(
                                inputIndex, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            activeDecoder.queueInputBuffer(
                                inputIndex, 0, size, sampleTimeUs, 0
                            )
                            extractor.advance()
                        }
                    }
                } catch (error: Throwable) {
                    feederError.set(error)
                }
            }, "mola-video-feed").apply { start() }
            val info = MediaCodec.BufferInfo()
            var outputDone = false
            var rendered = 0
            var firstPtsUs = -1L
            var lastPtsNs = -1L
            var lastProgress = -1f
            var stalls = 0
            while (!outputDone && rendered < frameCount) {
                currentCoroutineContext().ensureActive()
                feederError.get()?.let { throw it }
                var progressed = false
                val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)
                if (outputIndex >= 0) {
                    progressed = true
                    val endOfStream =
                        info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val ptsUs = info.presentationTimeUs
                    val renderFrame = (!endOfStream || info.size > 0) &&
                        ptsUs >= trimStartUs && ptsUs <= trimEndUs
                    decoder.releaseOutputBuffer(outputIndex, renderFrame)
                    if (renderFrame) {
                        if (renderer.awaitFrame(500)) {
                            if (firstPtsUs < 0) firstPtsUs = trimStartUs
                            val relativeUs = max(0L, ptsUs - firstPtsUs)
                            val frameIndex = (relativeUs * fps / 1_000_000.0)
                                .roundToInt().coerceIn(0, corrections.lastIndex)
                            val correction = corrections[frameIndex]
                            var ptsNs = relativeUs * 1000L
                            if (ptsNs <= lastPtsNs) {
                                ptsNs = lastPtsNs + max(1L, (1_000_000_000.0 / fps).toLong())
                            }
                            lastPtsNs = ptsNs
                            onRendered(rendered + 1)
                            renderer.draw(correction.first, correction.second, zoom, ptsNs)
                            rendered++
                            val progress = rendered.toFloat() / frameCount * 0.92f
                            if (progress - lastProgress >= 0.01f || rendered == frameCount) {
                                lastProgress = progress
                                onProgress(progress)
                            }
                        }
                    }
                    if (endOfStream || ptsUs > trimEndUs) outputDone = true
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    progressed = true
                }
                if (progressed) {
                    stalls = 0
                } else if (++stalls > 1200) {
                    break
                }
            }
            if (rendered == 0) throw IllegalStateException("GPU render produced no frames")
            return rendered
        } finally {
            feederStop.set(true)
            runCatching { feederThread?.join(2000) }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { renderer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun copyAudio(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        track: Int,
        trimStartMs: Long,
        trimEndMs: Long
    ) {
        val buffer = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        val trimStartUs = trimStartMs * 1000L
        val trimEndUs = trimEndMs * 1000L
        if (trimStartUs > 0L) {
            extractor.seekTo(trimStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        }
        var samples = 0
        while (true) {
            if (++samples % 64 == 0) currentCoroutineContext().ensureActive()
            val sampleTimeUs = extractor.sampleTime
            if (sampleTimeUs < 0L || sampleTimeUs > trimEndUs) break
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            if (sampleTimeUs < trimStartUs) {
                extractor.advance()
                continue
            }
            info.offset = 0
            info.size = size
            info.presentationTimeUs = sampleTimeUs - trimStartUs
            info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(track, buffer, info)
            extractor.advance()
        }
    }

    fun saveToGallery(context: Context, file: File): Uri {
        val name = (if (file.name.startsWith("edited_")) "Edit_" else "Stabilized_") +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Mola Galery")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values
        ) ?: throw IllegalStateException("Could not save stabilized video")
        context.contentResolver.openOutputStream(uri)?.use { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not save stabilized video")
        if (Build.VERSION.SDK_INT >= 29) {
            val finalValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, finalValues, null, null)
        }
        return uri
    }

}


private class VideoEditUniforms(
    options: VideoEditOptions,
    displayWidth: Int,
    displayHeight: Int
) {
    val cropScaleX: Float
    val cropScaleY: Float
    val flip: Float = if (options.flip) -1f else 1f
    val cosAngle: Float
    val sinAngle: Float
    val straightenScale: Float =
        1f / (1f + kotlin.math.abs(options.straightenDegrees) / 90f)
    val skewX: Float = kotlin.math.tan(
        Math.toRadians(options.skewPerspective.toDouble())
    ).toFloat()
    val skewY: Float = kotlin.math.tan(
        Math.toRadians(options.skewVertical.toDouble())
    ).toFloat()
    val colorMatrix = FloatArray(16)
    val colorOffset = FloatArray(4)
    val texelX: Float = 1f / max(1, displayWidth)
    val texelY: Float = 1f / max(1, displayHeight)
    val sharpness: Float = options.sharpness / 100f * 0.8f
    val vignette: Float = options.vignette / 100f
    val bokeh: Float = (options.bokeh / 100f).coerceIn(0f, 1f)

    init {
        val displayAspect = displayWidth.toFloat() / max(1, displayHeight).toFloat()
        val userRotation = ((options.rotationDegrees % 360f) + 360f) % 360f
        val rotatedAspect = if (userRotation == 90f || userRotation == 270f) {
            1f / displayAspect
        } else {
            displayAspect
        }
        val cropAspect = options.cropAspect?.takeIf { it > 0f } ?: rotatedAspect
        if (cropAspect < rotatedAspect) {
            cropScaleX = cropAspect / rotatedAspect
            cropScaleY = 1f
        } else {
            cropScaleX = 1f
            cropScaleY = rotatedAspect / cropAspect
        }
        val angle = Math.toRadians(
            (options.rotationDegrees + options.straightenDegrees).toDouble()
        )
        cosAngle = kotlin.math.cos(angle).toFloat()
        sinAngle = kotlin.math.sin(angle).toFloat()
        val matrix = options.colorMatrix
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                colorMatrix[col * 4 + row] =
                    matrix.getOrElse(row * 5 + col) { if (row == col) 1f else 0f }
            }
            colorOffset[row] = matrix.getOrElse(row * 5 + 4) { 0f } / 255f
        }
    }

    fun apply(program: Int) {
        fun location(name: String) = GLES20.glGetUniformLocation(program, name)
        GLES20.glUseProgram(program)
        GLES20.glUniform2f(location("uCropScale"), cropScaleX, cropScaleY)
        GLES20.glUniform1f(location("uFlip"), flip)
        GLES20.glUniform2f(location("uUserCosSin"), cosAngle, sinAngle)
        GLES20.glUniform1f(location("uStraightenScale"), straightenScale)
        GLES20.glUniform2f(location("uSkew"), skewX, skewY)
        GLES20.glUniformMatrix4fv(location("uColorMatrix"), 1, false, colorMatrix, 0)
        GLES20.glUniform4fv(location("uColorOffset"), 1, colorOffset, 0)
        GLES20.glUniform2f(location("uTexel"), texelX, texelY)
        GLES20.glUniform1f(location("uSharpness"), sharpness)
        GLES20.glUniform1f(location("uVignette"), vignette)
        GLES20.glUniform1f(location("uBokeh"), bokeh)
    }
}

private fun videoEditVertexShader(external: Boolean): String {
    val metadata = if (external) {
        "uniform mat4 uTexMatrix; uniform int uRotation;" +
            "vec2 rotateMetadata(vec2 uv){" +
            " if (uRotation == 90) return vec2(1.0 - uv.y, uv.x);" +
            " if (uRotation == 270) return vec2(uv.y, 1.0 - uv.x);" +
            " if (uRotation == 180) return vec2(1.0 - uv.x, 1.0 - uv.y);" +
            " return uv; }"
    } else {
        ""
    }
    val finish = if (external) {
        "vec2 uv = q * 0.5 + 0.5;" +
            "vTexCoord = (uTexMatrix * vec4(rotateMetadata(uv), 0.0, 1.0)).xy;"
    } else {
        "vTexCoord = vec2(q.x * 0.5 + 0.5, 0.5 - q.y * 0.5);"
    }
    return "attribute vec4 aPosition; attribute vec2 aTexCoord;" +
        "varying vec2 vTexCoord; varying vec2 vPos;" +
        "uniform vec2 uOffset; uniform float uZoom;" +
        "uniform vec2 uCropScale; uniform float uFlip;" +
        "uniform vec2 uUserCosSin; uniform float uStraightenScale;" +
        "uniform vec2 uSkew;" + metadata +
        "void main(){" +
        "vPos = aPosition.xy;" +
        "vec2 q = aPosition.xy * uCropScale;" +
        "float c = uUserCosSin.x; float s = uUserCosSin.y;" +
        "q = vec2(c * q.x - s * q.y, s * q.x + c * q.y);" +
        "q.x *= uFlip;" +
        "q = vec2(q.x + uSkew.x * q.y, q.y + uSkew.y * q.x);" +
        "q *= uStraightenScale;" +
        "q = q / uZoom - uOffset / uZoom;" +
        finish +
        "gl_Position = vec4(aPosition.xy, 0.0, 1.0); }"
}

private fun videoEditFragmentShader(external: Boolean): String {
    val extension = if (external) "#extension GL_OES_EGL_image_external : require\n" else ""
    val sampler = if (external) "samplerExternalOES" else "sampler2D"
    return extension +
        "precision mediump float; varying vec2 vTexCoord; varying vec2 vPos;" +
        "uniform $sampler uTexture;" +
        "uniform mat4 uColorMatrix; uniform vec4 uColorOffset;" +
        "uniform vec2 uTexel; uniform float uSharpness;" +
        "uniform float uVignette; uniform float uBokeh;" +
        "vec3 sampleColor(vec2 uv){ return texture2D(uTexture, uv).rgb; }" +
        "void main(){" +
        "vec4 base = texture2D(uTexture, vTexCoord);" +
        "vec3 color = base.rgb;" +
        "if (uSharpness != 0.0 || uBokeh > 0.0) {" +
        "vec2 step = uTexel * (1.5 + uBokeh * 10.0);" +
        "vec3 blur = (sampleColor(vTexCoord + vec2(step.x, 0.0)) +" +
        "sampleColor(vTexCoord - vec2(step.x, 0.0)) +" +
        "sampleColor(vTexCoord + vec2(0.0, step.y)) +" +
        "sampleColor(vTexCoord - vec2(0.0, step.y)) +" +
        "sampleColor(vTexCoord + step) + sampleColor(vTexCoord - step) +" +
        "sampleColor(vTexCoord + vec2(step.x, -step.y)) +" +
        "sampleColor(vTexCoord + vec2(-step.x, step.y))) * 0.125;" +
        "if (uBokeh > 0.0) {" +
        "float edge = smoothstep(0.45, 1.15, length(vPos));" +
        "color = mix(color, blur, edge * uBokeh * 0.85); }" +
        "if (uSharpness > 0.0) color += uSharpness * (color - blur);" +
        "else if (uSharpness < 0.0) color = mix(color, blur, -uSharpness * 0.6);" +
        "}" +
        "color = (uColorMatrix * vec4(color, 1.0)).rgb + uColorOffset.rgb;" +
        "if (uVignette != 0.0) {" +
        "float edge = smoothstep(0.45, 1.25, length(vPos));" +
        "if (uVignette > 0.0) color *= 1.0 - edge * uVignette * 0.75;" +
        "else color = mix(color, vec3(1.0), edge * -uVignette * 0.75);" +
        "}" +
        "gl_FragColor = vec4(clamp(color, 0.0, 1.0), base.a); }"
}

private class SurfaceRenderer(
    surface: Surface,
    private val width: Int,
    private val height: Int,
    displayWidth: Int,
    displayHeight: Int,
    options: VideoEditOptions
) {
    private val editUniforms = VideoEditUniforms(options, displayWidth, displayHeight)
    private val display: EGLDisplay
    private val context: EGLContext
    private val eglSurface: EGLSurface
    private val program: Int
    private val textureId: Int
    private val positionBuffer: FloatBuffer
    private val texBuffer: FloatBuffer
    private val positionHandle: Int
    private val texHandle: Int
    private val textureHandle: Int
    private val zoomHandle: Int
    private val offsetHandle: Int
    private var textureWidth = 0
    private var textureHeight = 0

    init {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(display, version, 0, version, 1)
        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, 0x40,
            0x3142, 1, EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        val config = configs[0] ?: throw IllegalStateException("EGL config unavailable")
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        eglSurface = EGL14.eglCreateWindowSurface(
            display, config, surface, intArrayOf(EGL14.EGL_NONE), 0
        )
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        val vertexShader = compile(
            GLES20.GL_VERTEX_SHADER, videoEditVertexShader(external = false)
        )
        val fragmentShader = compile(
            GLES20.GL_FRAGMENT_SHADER, videoEditFragmentShader(external = false)
        )
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        texHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
        textureHandle = GLES20.glGetUniformLocation(program, "uTexture")
        zoomHandle = GLES20.glGetUniformLocation(program, "uZoom")
        offsetHandle = GLES20.glGetUniformLocation(program, "uOffset")
        editUniforms.apply(program)
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        positionBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        texBuffer = floatBuffer(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer {
        val buffer = ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(values)
        buffer.position(0)
        return buffer
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }

    fun draw(bitmap: Bitmap, shiftX: Float, shiftY: Float, zoom: Float, ptsNs: Long) {
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        if (textureWidth == bitmap.width && textureHeight == bitmap.height) {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        } else {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            textureWidth = bitmap.width
            textureHeight = bitmap.height
        }
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, positionBuffer)
        if (texHandle >= 0) {
            GLES20.glEnableVertexAttribArray(texHandle)
            GLES20.glVertexAttribPointer(texHandle, 2, GLES20.GL_FLOAT, false, 0, texBuffer)
        }
        GLES20.glUniform1i(textureHandle, 0)
        GLES20.glUniform1f(zoomHandle, zoom)
        GLES20.glUniform2f(
            offsetHandle,
            shiftX / width * 2f,
            -shiftY / height * 2f
        )
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionHandle)
        if (texHandle >= 0) GLES20.glDisableVertexAttribArray(texHandle)
        android.opengl.EGLExt.eglPresentationTimeANDROID(display, eglSurface, ptsNs)
        EGL14.eglSwapBuffers(display, eglSurface)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
        GLES20.glDeleteProgram(program)
        EGL14.eglMakeCurrent(
            display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
        )
        EGL14.eglDestroySurface(display, eglSurface)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }
}

private class GpuRenderer(
    surface: Surface,
    private val width: Int,
    private val height: Int,
    sourceWidth: Int,
    sourceHeight: Int,
    private val rotation: Int,
    options: VideoEditOptions
) {
    private val editUniforms = VideoEditUniforms(
        options,
        if (rotation == 90 || rotation == 270) sourceHeight else sourceWidth,
        if (rotation == 90 || rotation == 270) sourceWidth else sourceHeight
    )
    private val display: EGLDisplay
    private val context: EGLContext
    private val eglSurface: EGLSurface
    private val program: Int
    private val textureId: Int
    private val surfaceTexture: SurfaceTexture
    val decoderSurface: Surface
    private val callbackThread: HandlerThread
    private val frameLock = Object()
    private var frameAvailable = false
    private val positionBuffer: FloatBuffer
    private val texBuffer: FloatBuffer
    private val positionHandle: Int
    private val texHandle: Int
    private val textureHandle: Int
    private val texMatrixHandle: Int
    private val rotationHandle: Int
    private val zoomHandle: Int
    private val offsetHandle: Int
    private val texMatrix = FloatArray(16)

    init {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(display, version, 0, version, 1)
        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, 0x40,
            0x3142, 1, EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        val config = configs[0] ?: throw IllegalStateException("EGL config unavailable")
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        eglSurface = EGL14.eglCreateWindowSurface(
            display, config, surface, intArrayOf(EGL14.EGL_NONE), 0
        )
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        val vertexShader = compile(
            GLES20.GL_VERTEX_SHADER, videoEditVertexShader(external = true)
        )
        val fragmentShader = compile(
            GLES20.GL_FRAGMENT_SHADER, videoEditFragmentShader(external = true)
        )
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) throw IllegalStateException("GPU shader link failed")
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        texHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
        textureHandle = GLES20.glGetUniformLocation(program, "uTexture")
        texMatrixHandle = GLES20.glGetUniformLocation(program, "uTexMatrix")
        rotationHandle = GLES20.glGetUniformLocation(program, "uRotation")
        zoomHandle = GLES20.glGetUniformLocation(program, "uZoom")
        offsetHandle = GLES20.glGetUniformLocation(program, "uOffset")
        editUniforms.apply(program)
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(0x8D65, textureId)
        GLES20.glTexParameteri(0x8D65, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(0x8D65, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(0x8D65, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(0x8D65, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        surfaceTexture = SurfaceTexture(textureId)
        surfaceTexture.setDefaultBufferSize(sourceWidth, sourceHeight)
        callbackThread = HandlerThread("mola-stabilize-gl").apply { start() }
        surfaceTexture.setOnFrameAvailableListener({
            synchronized(frameLock) {
                frameAvailable = true
                frameLock.notifyAll()
            }
        }, Handler(callbackThread.looper))
        decoderSurface = Surface(surfaceTexture)
        positionBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        texBuffer = floatBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer {
        val buffer = ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(values)
        buffer.position(0)
        return buffer
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) throw IllegalStateException("GPU shader compile failed")
        return shader
    }

    fun awaitFrame(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(frameLock) {
            while (!frameAvailable) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) return false
                frameLock.wait(remaining)
            }
            frameAvailable = false
            return true
        }
    }

    fun draw(shiftX: Float, shiftY: Float, zoom: Float, ptsNs: Long) {
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        surfaceTexture.updateTexImage()
        surfaceTexture.getTransformMatrix(texMatrix)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(0x8D65, textureId)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, positionBuffer)
        if (texHandle >= 0) {
            GLES20.glEnableVertexAttribArray(texHandle)
            GLES20.glVertexAttribPointer(texHandle, 2, GLES20.GL_FLOAT, false, 0, texBuffer)
        }
        GLES20.glUniform1i(textureHandle, 0)
        GLES20.glUniformMatrix4fv(texMatrixHandle, 1, false, texMatrix, 0)
        GLES20.glUniform1i(rotationHandle, rotation)
        GLES20.glUniform1f(zoomHandle, zoom)
        GLES20.glUniform2f(offsetHandle, shiftX / width * 2f, -shiftY / height * 2f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionHandle)
        if (texHandle >= 0) GLES20.glDisableVertexAttribArray(texHandle)
        android.opengl.EGLExt.eglPresentationTimeANDROID(display, eglSurface, ptsNs)
        EGL14.eglSwapBuffers(display, eglSurface)
    }

    fun release() {
        runCatching { decoderSurface.release() }
        runCatching { surfaceTexture.release() }
        runCatching { callbackThread.quitSafely() }
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
        GLES20.glDeleteProgram(program)
        EGL14.eglMakeCurrent(
            display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
        )
        EGL14.eglDestroySurface(display, eglSurface)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }
}
