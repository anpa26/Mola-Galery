package id.mola.galery.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.mola.galery.model.MediaItem
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.MolaGlass
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberGlassBackdrop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun formatFrameTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val tenths = ((ms % 1000L) / 100L).coerceAtLeast(0L)
    return String.format(
        Locale.US, "%d:%02d.%d", totalSeconds / 60L, totalSeconds % 60L, tenths
    )
}

private class FrameReader(context: Context, uri: Uri) {
    private val retriever = MediaMetadataRetriever()
    val durationMs: Long
    private val videoWidth: Int
    private val videoHeight: Int
    private val rotation: Int

    init {
        retriever.setDataSource(context, uri)
        durationMs = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLongOrNull() ?: 0L
        videoWidth = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
        )?.toIntOrNull() ?: 0
        videoHeight = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
        )?.toIntOrNull() ?: 0
        rotation = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
        )?.toIntOrNull() ?: 0
    }

    fun frameAt(ms: Long, maxWidth: Int): Bitmap? {
        val raw = runCatching {
            if (videoWidth > 0 && videoHeight > 0) {
                val scale = if (maxWidth > 0 && videoWidth > maxWidth) {
                    maxWidth.toFloat() / videoWidth.toFloat()
                } else {
                    1f
                }
                val width = (videoWidth * scale).toInt().coerceAtLeast(1)
                val height = (videoHeight * scale).toInt().coerceAtLeast(1)
                retriever.getScaledFrameAtTime(
                    ms * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    width,
                    height
                )
            } else {
                retriever.getFrameAtTime(
                    ms * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST
                )
            }
        }.getOrNull() ?: return null
        if (rotation == 0) return raw
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    fun close() {
        runCatching { retriever.release() }
    }
}

private fun saveFrameBitmap(context: Context, bitmap: Bitmap, index: Int): Boolean {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val name = if (index > 0) "Frame_${stamp}_$index.jpg" else "Frame_$stamp.jpg"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Mola Galery")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
    }
    val newUri = context.contentResolver.insert(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
    ) ?: return false
    val written = runCatching {
        context.contentResolver.openOutputStream(newUri)?.use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
        } ?: false
    }.getOrDefault(false)
    if (Build.VERSION.SDK_INT >= 29) {
        val finalValues = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, if (written) 0 else 1)
        }
        context.contentResolver.update(newUri, finalValues, null, null)
    }
    if (!written) {
        runCatching { context.contentResolver.delete(newUri, null, null) }
    }
    return written
}

@Composable
fun SaveFramePage(
    item: MediaItem,
    startMs: Long,
    onCancel: () -> Unit,
    onSaved: (Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var durationMs by remember(item.uri) {
        mutableLongStateOf(item.durationMs.coerceAtLeast(0L))
    }
    var positionMs by remember(item.uri) {
        mutableLongStateOf(startMs.coerceAtLeast(0L))
    }
    var playing by remember(item.uri) { mutableStateOf(false) }
    var videoRatio by remember(item.uri) {
        mutableFloatStateOf(
            if (item.widthPx > 0 && item.heightPx > 0) {
                item.widthPx.toFloat() / item.heightPx.toFloat()
            } else {
                16f / 9f
            }
        )
    }
    var marks by remember(item.uri) { mutableStateOf<List<Long>>(emptyList()) }
    var markThumbs by remember(item.uri) { mutableStateOf<Map<Long, Bitmap>>(emptyMap()) }
    var saving by remember(item.uri) { mutableStateOf(false) }
    var saveFailed by remember(item.uri) { mutableStateOf(false) }

    val player = remember(item.uri) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context)
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2000, 8000, 500, 1000)
                    .setTargetBufferBytes(8 * 1024 * 1024)
                    .build()
            )
            .build().apply {
                volume = 0f
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
                playWhenReady = false
                setWakeMode(androidx.media3.common.C.WAKE_MODE_LOCAL)
                setVideoScalingMode(androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                addListener(object : androidx.media3.common.Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == androidx.media3.common.Player.STATE_READY) {
                            if (duration > 0L) durationMs = duration
                        } else if (playbackState == androidx.media3.common.Player.STATE_ENDED) {
                            playing = false
                            if (duration > 0L) positionMs = duration
                        }
                    }

                    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            val displayRatio = videoSize.width.toFloat() /
                                videoSize.height.toFloat() * videoSize.pixelWidthHeightRatio
                            videoRatio = if (videoSize.unappliedRotationDegrees % 180 != 0) {
                                1f / displayRatio
                            } else {
                                displayRatio
                            }
                        }
                    }
                })
                setMediaItem(androidx.media3.common.MediaItem.fromUri(item.uri))
                prepare()
                if (startMs > 0L) seekTo(startMs)
            }
    }
    DisposableEffect(player) {
        onDispose {
            runCatching { player.pause() }
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { runCatching { player.release() } },
                150
            )
        }
    }
    LaunchedEffect(player, playing) {
        if (playing) {
            if (player.playbackState == androidx.media3.common.Player.STATE_ENDED) {
                player.seekTo(0L)
                positionMs = 0L
            }
            player.play()
            while (playing) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                if (player.duration > 0L) durationMs = player.duration
                delay(50L)
            }
        } else {
            player.pause()
            if (player.playbackState != androidx.media3.common.Player.STATE_IDLE) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
        }
    }

    BackHandler { if (!saving) onCancel() }

    val backdrop = rememberGlassBackdrop()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .glassSource(backdrop)
                .background(Color(0xFF1C1C1E))
        )
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.28f, pressEffect = true)
                            .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = !saving
                            ) { onCancel() }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Cancel", color = Color.White, fontSize = 15.sp)
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "Save Frame as Photo",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.28f, pressEffect = true)
                            .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = !saving
                            ) {
                                saving = true
                                saveFailed = false
                                playing = false
                                val targets = if (marks.isEmpty()) {
                                    listOf(positionMs)
                                } else {
                                    marks.sorted()
                                }
                                scope.launch {
                                    val saved = withContext(Dispatchers.IO) {
                                        val reader = runCatching {
                                            FrameReader(context, item.uri)
                                        }.getOrNull() ?: return@withContext 0
                                        try {
                                            var count = 0
                                            targets.forEachIndexed { index, ms ->
                                                val bitmap = reader.frameAt(ms, 0)
                                                if (bitmap != null) {
                                                    if (saveFrameBitmap(
                                                            context,
                                                            bitmap,
                                                            if (targets.size > 1) index + 1 else 0
                                                        )
                                                    ) {
                                                        count++
                                                    }
                                                    bitmap.recycle()
                                                }
                                            }
                                            count
                                        } finally {
                                            reader.close()
                                        }
                                    }
                                    saving = false
                                    if (saved > 0) {
                                        onSaved(saved)
                                    } else {
                                        saveFailed = true
                                    }
                                }
                            }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = if (marks.isEmpty()) {
                                    "Save"
                                } else {
                                    "Save ${marks.size}"
                                },
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = !saving
                        ) {
                            if (!playing && durationMs > 0L && positionMs >= durationMs) {
                                player.seekTo(0L)
                                positionMs = 0L
                            }
                            playing = !playing
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val boxRatio = if (maxHeight.value > 0f) {
                        maxWidth.value / maxHeight.value
                    } else {
                        videoRatio
                    }
                    val viewWidth = if (videoRatio > boxRatio) {
                        maxWidth
                    } else {
                        maxHeight * videoRatio
                    }
                    val viewHeight = if (videoRatio > boxRatio) {
                        maxWidth / videoRatio
                    } else {
                        maxHeight
                    }
                    AndroidView(
                        factory = { viewContext ->
                            android.view.TextureView(viewContext).also { textureView ->
                                textureView.isOpaque = false
                                player.setVideoTextureView(textureView)
                            }
                        },
                        modifier = Modifier.size(viewWidth, viewHeight)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .liquidGlass(CircleShape, tintAlpha = 0.28f, pressEffect = true)
                            .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = !saving
                            ) {
                                if (!playing && durationMs > 0L && positionMs >= durationMs) {
                                    player.seekTo(0L)
                                    positionMs = 0L
                                }
                                playing = !playing
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (playing) {
                            PauseIcon(Color.White, Modifier.size(20.dp))
                        } else {
                            PlayIcon(Color.White, Modifier.size(20.dp))
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = formatFrameTime(positionMs),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = " / " + formatFrameTime(durationMs),
                        color = Color(0xFF98989F),
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    val alreadyMarked = positionMs in marks
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .liquidGlass(RoundedCornerShape(50), tintAlpha = 0.28f, pressEffect = true)
                            .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = !saving && !alreadyMarked
                            ) {
                                val mark = positionMs
                                marks = (marks + mark).sorted()
                                scope.launch {
                                    val thumb = withContext(Dispatchers.IO) {
                                        val reader = runCatching {
                                            FrameReader(context, item.uri)
                                        }.getOrNull() ?: return@withContext null
                                        try {
                                            reader.frameAt(mark, 240)
                                        } finally {
                                            reader.close()
                                        }
                                    }
                                    if (thumb != null) {
                                        markThumbs = markThumbs + (mark to thumb)
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (alreadyMarked) "Marked" else "Mark Frame",
                            color = if (alreadyMarked) Color(0xFF98989F) else Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                FrameScrubber(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    marks = marks,
                    enabled = !saving,
                    onSeek = {
                        playing = false
                        positionMs = it
                        player.seekTo(it)
                    }
                )
                if (marks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(marks, key = { it }) { mark ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 72.dp, height = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF2C2C2E))
                                        .clickable(
                                            interactionSource = remember {
                                                MutableInteractionSource()
                                            },
                                            indication = null
                                        ) {
                                            playing = false
                                            positionMs = mark
                                            player.seekTo(mark)
                                        }
                                ) {
                                    val thumb = markThumbs[mark]
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                            .clickable(
                                                interactionSource = remember {
                                                    MutableInteractionSource()
                                                },
                                                indication = null
                                            ) {
                                                marks = marks - mark
                                                markThumbs = markThumbs - mark
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CloseIcon(Color.White, Modifier.size(10.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = formatFrameTime(mark),
                                    color = Color(0xFF98989F),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
                if (saveFailed) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "The frame could not be saved. Try another frame.",
                        color = Color(0xFFFF6B61),
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun FrameScrubber(
    positionMs: Long,
    durationMs: Long,
    marks: List<Long>,
    enabled: Boolean,
    onSeek: (Long) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .pointerInput(durationMs, enabled) {
                if (!enabled || durationMs <= 0L) return@pointerInput
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onSeek((fraction * durationMs).toLong())
                }
            }
            .pointerInput(durationMs, enabled) {
                if (!enabled || durationMs <= 0L) return@pointerInput
                detectDragGestures { change, _ ->
                    change.consume()
                    val fraction = (change.position.x / size.width.toFloat())
                        .coerceIn(0f, 1f)
                    onSeek((fraction * durationMs).toLong())
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val width = maxWidth
        val fraction = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.25f))
        )
        Box(
            modifier = Modifier
                .width(width * fraction)
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White)
        )
        if (durationMs > 0L) {
            marks.forEach { mark ->
                val markFraction = (mark.toFloat() / durationMs.toFloat())
                    .coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .offset(x = width * markFraction - 3.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFFC107))
                )
            }
        }
        Box(
            modifier = Modifier
                .offset(x = width * fraction - 9.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(MolaGlass.borderWidth, Color.Black.copy(alpha = 0.25f), CircleShape)
        )
    }
}
