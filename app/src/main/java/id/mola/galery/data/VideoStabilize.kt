package id.mola.galery.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object VideoStabilize {
    private const val MAX_FRAMES = 3600
    private const val ZOOM = 1.09f

    @Volatile
    private var cachedFlow: RaftFlow? = null

    private fun obtainFlow(context: Context): RaftFlow? {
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

    suspend fun stabilize(
        context: Context,
        uri: Uri,
        strength: Float,
        quality: Float = 50f,
        onProgress: (Float) -> Unit
    ): File {
        if (!StabilizerModel.isDownloaded(context)) {
            throw IllegalStateException(
                "Mola Stabilizer Feature model not downloaded yet."
            )
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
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
            val frameCount = min(
                MAX_FRAMES,
                max(2, (durationMs / 1000.0 * fps).roundToInt())
            )
            val corrections = analyze(context, retriever, frameCount, width, height, fps, strength, quality) { value ->
                onProgress(value * 0.45f)
            }
            val output = File(context.cacheDir, "stabilized_${System.currentTimeMillis()}.mp4")
            render(
                context, uri, retriever, output, width, height, fps, frameCount, corrections
            ) { value -> onProgress(0.45f + value * 0.55f) }
            onProgress(1f)
            return output
        } finally {
            runCatching { retriever.release() }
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
        retriever: MediaMetadataRetriever,
        frameCount: Int,
        width: Int,
        height: Int,
        fps: Float,
        strength: Float,
        quality: Float,
        onProgress: (Float) -> Unit
    ): List<Pair<Float, Float>> {
        val q = quality.coerceIn(10f, 100f) / 100f
        val tierScale = when (StabilizerModel.effectiveTier(context)) {
            ModelTier.SMART -> 0.55f
            ModelTier.BALANCED -> 0.75f
            else -> 1f
        }
        val sampleFps = (1.5f + q * 4.5f) * tierScale
        val maxSamples = ((45f + q * 135f) * tierScale).roundToInt().coerceAtLeast(12)
        val analysisWidth = 480
        val analysisHeight = 360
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
        val sampleX = FloatArray(sampleIndices.size)
        val sampleY = FloatArray(sampleIndices.size)
        var raft: RaftFlow? = obtainFlow(context)
        var previousBitmap: Bitmap? = null
        var previousGray: IntArray? = null
        var sumX = 0f
        var sumY = 0f
        suspend fun handleSample(position: Int, scaled: Bitmap) {
            currentCoroutineContext().ensureActive()
            val previous = previousBitmap
            if (previous != null) {
                var motion: Pair<Float, Float>? = null
                val engine = raft
                if (engine != null) {
                    motion = runCatching { engine.medianMotion(previous, scaled) }
                        .getOrElse {
                            evictFlow(engine)
                            raft = null
                            null
                        }
                }
                if (motion == null) {
                    val gray = grayscale(scaled)
                    val prevGray = previousGray ?: grayscale(previous)
                    motion = estimateMotion(prevGray, gray, analysisWidth, analysisHeight)
                    previousGray = gray
                } else {
                    previousGray = null
                }
                if (motion.first.isFinite()) sumX += motion.first
                if (motion.second.isFinite()) sumY += motion.second
            }
            sampleX[position] = sumX
            sampleY[position] = sumY
            previousBitmap?.let { if (it != scaled && !it.isRecycled) it.recycle() }
            previousBitmap = scaled
            onProgress((position + 1).toFloat() / sampleIndices.size)
        }
        try {
            var position = 0
            if (frameCount <= 240) {
                val frameBytes = max(1L, width.toLong() * height.toLong() * 4L)
                val batchSize = (32L * 1024L * 1024L / frameBytes).toInt().coerceIn(1, 6)
                var index = 0
                while (position < sampleIndices.size && index < frameCount) {
                    currentCoroutineContext().ensureActive()
                    val batch = min(batchSize, frameCount - index)
                    val frames = runCatching { retriever.getFramesAtIndex(index, batch) }
                        .getOrNull()
                    if (frames.isNullOrEmpty()) break
                    try {
                        for (frame in frames) {
                            if (position < sampleIndices.size &&
                                index == sampleIndices[position]
                            ) {
                                val scaled = Bitmap.createScaledBitmap(
                                    frame, analysisWidth, analysisHeight, true
                                ).let {
                                    if (it === frame) {
                                        frame.copy(Bitmap.Config.ARGB_8888, false)
                                    } else {
                                        it
                                    }
                                }
                                handleSample(position, scaled)
                                position++
                            }
                            index++
                            if (index >= frameCount) break
                        }
                    } finally {
                        frames.forEach { if (!it.isRecycled) it.recycle() }
                    }
                    if (frames.size < batch && index < frameCount) break
                }
            }
            while (position < sampleIndices.size) {
                currentCoroutineContext().ensureActive()
                val frameIndex = sampleIndices[position]
                val timeUs = (frameIndex * 1_000_000.0 / fps).toLong()
                val scaled = runCatching {
                    retriever.getScaledFrameAtTime(
                        timeUs, MediaMetadataRetriever.OPTION_CLOSEST,
                        analysisWidth, analysisHeight
                    )
                }.getOrNull() ?: runCatching {
                    retriever.getFramesAtIndex(frameIndex, 1).firstOrNull()?.let { frame ->
                        Bitmap.createScaledBitmap(frame, analysisWidth, analysisHeight, true)
                            .also { if (it != frame && !frame.isRecycled) frame.recycle() }
                    }
                }.getOrNull()
                if (scaled != null) {
                    handleSample(position, scaled)
                } else {
                    sampleX[position] = sumX
                    sampleY[position] = sumY
                    onProgress((position + 1).toFloat() / sampleIndices.size)
                }
                position++
            }
        } finally {
            previousBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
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
        val window = max(5, (fps * (0.3f + strength.coerceIn(0f, 100f) / 100f * 0.9f)).roundToInt()).let {
            if (it % 2 == 0) it + 1 else it
        }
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

    private fun estimateMotion(
        previous: IntArray,
        current: IntArray,
        width: Int,
        height: Int
    ): Pair<Float, Float> {
        val block = 32
        val search = 14
        val shiftsX = mutableListOf<Int>()
        val shiftsY = mutableListOf<Int>()
        var blockY = search
        while (blockY + block + search < height) {
            var blockX = search
            while (blockX + block + search < width) {
                var bestScore = Long.MAX_VALUE
                var bestX = 0
                var bestY = 0
                var dy = -search
                while (dy <= search) {
                    var dx = -search
                    while (dx <= search) {
                        var score = 0L
                        var y = 0
                        while (y < block) {
                            val prevRow = (blockY + y) * width + blockX
                            val currRow = (blockY + dy + y) * width + blockX + dx
                            var x = 0
                            while (x < block) {
                                score += abs(previous[prevRow + x] - current[currRow + x])
                                x += 2
                            }
                            y += 2
                        }
                        if (score < bestScore) {
                            bestScore = score
                            bestX = dx
                            bestY = dy
                        }
                        dx += 2
                    }
                    dy += 2
                }
                val averageError = bestScore.toFloat() / ((block / 2) * (block / 2))
                if (averageError < 28f && (abs(bestX) < search || abs(bestY) < search)) {
                    shiftsX.add(bestX)
                    shiftsY.add(bestY)
                }
                blockX += block + 16
            }
            blockY += block + 16
        }
        if (shiftsX.isEmpty()) return 0f to 0f
        return median(shiftsX).toFloat() to median(shiftsY).toFloat()
    }

    private fun median(values: List<Int>): Int {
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
        fps: Float,
        frameCount: Int,
        corrections: List<Pair<Float, Float>>,
        onProgress: (Float) -> Unit
    ) {
        val outWidth = width - width % 2
        val outHeight = height - height % 2
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outWidth, outHeight)
        val bitrate = (outWidth.toLong() * outHeight * fps * 0.16f)
            .roundToInt().coerceIn(2_000_000, 45_000_000)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps.roundToInt())
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        format.setInteger(MediaFormat.KEY_PRIORITY, 0)
        format.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        format.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
        )
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        var audioExtractor: MediaExtractor? = null
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()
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
            val bufferInfo = MediaCodec.BufferInfo()
            suspend fun drain(endOfStream: Boolean) {
                val deadline = System.currentTimeMillis() + 5000
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (endOfStream && System.currentTimeMillis() > deadline) return
                    val index = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000 else 0)
                    when {
                        index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) return
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrack = muxer!!.addTrack(encoder.outputFormat)
                            if (audioFormat != null) audioTrack = muxer!!.addTrack(audioFormat)
                            muxer!!.start()
                            muxerStarted = true
                        }
                        index >= 0 -> {
                            val buffer = encoder.getOutputBuffer(index)
                            if (buffer != null && muxerStarted && bufferInfo.size > 0 &&
                                bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                            ) {
                                buffer.position(bufferInfo.offset)
                                buffer.limit(bufferInfo.offset + bufferInfo.size)
                                muxer!!.writeSampleData(videoTrack, buffer, bufferInfo)
                            }
                            val done = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            encoder.releaseOutputBuffer(index, false)
                            if (done) return
                        }
                        else -> if (!endOfStream) return
                    }
                }
            }
            val renderer = SurfaceRenderer(inputSurface, outWidth, outHeight)
            try {
                val frameBytes = max(1L, outWidth.toLong() * outHeight.toLong() * 4L)
                val batchSize = (64L * 1024L * 1024L / frameBytes).toInt().coerceIn(2, 8)
                var lastProgress = -1f
                var index = 0
                while (index < frameCount) {
                    currentCoroutineContext().ensureActive()
                    val batch = min(batchSize, frameCount - index)
                    val frames = runCatching { retriever.getFramesAtIndex(index, batch) }
                        .getOrNull() ?: emptyList()
                    if (frames.isEmpty()) break
                    try {
                        for (frame in frames) {
                            if (index >= frameCount) break
                            currentCoroutineContext().ensureActive()
                            val correction = corrections[index]
                            val ptsNs = (index * 1_000_000_000.0 / fps).toLong()
                            renderer.draw(frame, correction.first, correction.second, ZOOM, ptsNs)
                            if (!frame.isRecycled) frame.recycle()
                            drain(false)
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
            } finally {
                renderer.release()
            }
            encoder.signalEndOfInputStream()
            drain(true)
            if (muxerStarted && audioTrack >= 0 && audioExtractor != null) {
                copyAudio(audioExtractor, muxer!!, audioTrack)
            }
            onProgress(1f)
        } catch (error: CancellationException) {
            runCatching { output.delete() }
            throw error
        } catch (error: Throwable) {
            runCatching { output.delete() }
            throw error
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    private suspend fun copyAudio(extractor: MediaExtractor, muxer: MediaMuxer, track: Int) {
        val buffer = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var samples = 0
        while (true) {
            if (++samples % 64 == 0) currentCoroutineContext().ensureActive()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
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
        val name = "Stabilized_" +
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

private class SurfaceRenderer(surface: Surface, private val width: Int, private val height: Int) {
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
    private var textureAllocated = false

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
            GLES20.GL_VERTEX_SHADER,
            "attribute vec4 aPosition; attribute vec2 aTexCoord; varying vec2 vTexCoord;" +
                "uniform vec2 uOffset; uniform float uZoom;" +
                "void main(){ vec2 p = aPosition.xy * uZoom + uOffset;" +
                " gl_Position = vec4(p, 0.0, 1.0); vTexCoord = aTexCoord; }"
        )
        val fragmentShader = compile(
            GLES20.GL_FRAGMENT_SHADER,
            "precision mediump float; varying vec2 vTexCoord; uniform sampler2D uTexture;" +
                "void main(){ gl_FragColor = texture2D(uTexture, vTexCoord); }"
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
        if (textureAllocated && bitmap.width == width && bitmap.height == height) {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        } else {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            textureAllocated = bitmap.width == width && bitmap.height == height
        }
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, positionBuffer)
        GLES20.glEnableVertexAttribArray(texHandle)
        GLES20.glVertexAttribPointer(texHandle, 2, GLES20.GL_FLOAT, false, 0, texBuffer)
        GLES20.glUniform1i(textureHandle, 0)
        GLES20.glUniform1f(zoomHandle, zoom)
        GLES20.glUniform2f(
            offsetHandle,
            shiftX / width * 2f,
            -shiftY / height * 2f
        )
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(texHandle)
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
