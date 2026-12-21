package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.Locale

suspend fun prepareShareUris(context: Context, uris: Collection<Uri>): List<Uri> {
    val stripMetadata = MolaAdvanceSecurity.shareWithoutMetadataEnabled(context)
    val stripLocation = MolaAdvanceSecurity.shareWithoutLocationEnabled(context)
    if (!stripMetadata && !stripLocation) return uris.toList()
    return withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "shared_clean").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        directory.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) file.delete()
        }
        uris.mapIndexed { index, uri ->
            val prepared = prepareShareFile(
                context = context,
                uri = uri,
                directory = directory,
                index = index,
                stripMetadata = stripMetadata
            )
            FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                prepared
            )
        }
    }
}

private fun prepareShareFile(
    context: Context,
    uri: Uri,
    directory: File,
    index: Int,
    stripMetadata: Boolean
): File {
    val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
    val displayName = queryDisplayName(context, uri)
    val extension = extensionFor(mimeType, displayName)
    val baseName = if (stripMetadata) {
        "Mola-${index + 1}"
    } else {
        displayName.substringBeforeLast('.', displayName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "Mola-${index + 1}" }
    }
    val output = File(
        directory,
        baseName + "-" + System.currentTimeMillis() + "-" + index + "." + extension
    )
    try {
        when {
            mimeType.startsWith("video/") -> remuxVideoWithoutMetadata(context, uri, output)
            mimeType.startsWith("image/") && stripMetadata ->
                stripImageMetadata(context, uri, output, mimeType)
            mimeType.startsWith("image/") ->
                stripImageLocation(context, uri, output, mimeType)
            else -> throw IllegalStateException("Unsupported share type")
        }
    } catch (error: Throwable) {
        output.delete()
        throw error
    }
    if (!output.exists() || output.length() <= 0L) {
        output.delete()
        throw IllegalStateException("Could not prepare shared file")
    }
    return output
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    var name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                name = cursor.getString(0).orEmpty()
            }
        }
    }
    return name.ifBlank { "Mola" }
}

private fun extensionFor(mimeType: String, displayName: String): String {
    val fromName = displayName.substringAfterLast('.', "")
        .lowercase(Locale.US)
        .takeIf { it.length in 2..5 && it.all { char -> char.isLetterOrDigit() } }
    return when (mimeType) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/avif" -> "avif"
        "video/mp4" -> "mp4"
        "video/quicktime" -> "mov"
        "video/webm" -> "webm"
        "video/3gpp" -> "3gp"
        "video/ogg" -> "ogv"
        else -> fromName ?: if (mimeType.startsWith("video/")) "mp4" else "jpg"
    }
}

private fun stripImageLocation(
    context: Context,
    uri: Uri,
    output: File,
    mimeType: String
) {
    copyUriToFile(context, uri, output)
    val removed = runCatching {
        val exif = ExifInterface(output.absolutePath)
        listOf(
            "GPSVersionID",
            "GPSLatitudeRef",
            "GPSLatitude",
            "GPSLongitudeRef",
            "GPSLongitude",
            "GPSAltitudeRef",
            "GPSAltitude",
            "GPSTimeStamp",
            "GPSSatellites",
            "GPSStatus",
            "GPSMeasureMode",
            "GPSDOP",
            "GPSSpeedRef",
            "GPSSpeed",
            "GPSTrackRef",
            "GPSTrack",
            "GPSImgDirectionRef",
            "GPSImgDirection",
            "GPSMapDatum",
            "GPSDestLatitudeRef",
            "GPSDestLatitude",
            "GPSDestLongitudeRef",
            "GPSDestLongitude",
            "GPSDestBearingRef",
            "GPSDestBearing",
            "GPSDestDistanceRef",
            "GPSDestDistance",
            "GPSProcessingMethod",
            "GPSAreaInformation",
            "GPSDateStamp",
            "GPSDifferential",
            "GPSHPositioningError"
        ).forEach { tag -> exif.setAttribute(tag, null) }
        exif.saveAttributes()
    }.isSuccess
    if (!removed) {
        stripImageMetadata(context, uri, output, mimeType)
    }
}

private fun stripImageMetadata(
    context: Context,
    uri: Uri,
    output: File,
    mimeType: String
) {
    val stripped = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Could not read image")
        val cleaned = when (mimeType) {
            "image/jpeg" -> stripJpegMetadata(bytes)
            "image/png" -> stripPngMetadata(bytes)
            "image/webp" -> stripWebpMetadata(bytes)
            else -> null
        } ?: throw IllegalStateException("Unsupported image metadata format")
        FileOutputStream(output).use { it.write(cleaned) }
    }.isSuccess
    if (!stripped) {
        reencodeImageWithoutMetadata(context, uri, output, mimeType)
    }
}

private fun copyUriToFile(context: Context, uri: Uri, output: File) {
    val input = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Could not read media")
    input.use { stream ->
        FileOutputStream(output).use { fileOutput -> stream.copyTo(fileOutput) }
    }
}

private fun stripJpegMetadata(bytes: ByteArray): ByteArray? {
    if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) {
        return null
    }
    val output = java.io.ByteArrayOutputStream(bytes.size)
    output.write(bytes, 0, 2)
    var offset = 2
    while (offset + 3 < bytes.size) {
        if (bytes[offset] != 0xFF.toByte()) return null
        var markerOffset = offset + 1
        while (markerOffset < bytes.size && bytes[markerOffset] == 0xFF.toByte()) {
            markerOffset++
        }
        if (markerOffset >= bytes.size) return null
        val marker = bytes[markerOffset].toInt() and 0xFF
        offset = markerOffset - 1
        if (marker == 0xDA) {
            output.write(bytes, offset, bytes.size - offset)
            return output.toByteArray()
        }
        if (marker == 0xD9) {
            output.write(bytes, offset, 2)
            return output.toByteArray()
        }
        if (offset + 3 >= bytes.size) return null
        val length = ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
        if (length < 2 || offset + 2 + length > bytes.size) return null
        val remove = marker == 0xE1 || marker == 0xED || marker == 0xFE
        if (!remove) {
            output.write(bytes, offset, 2 + length)
        }
        offset += 2 + length
    }
    return null
}

private fun stripPngMetadata(bytes: ByteArray): ByteArray? {
    val signature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    if (bytes.size < signature.size ||
        !bytes.copyOfRange(0, signature.size).contentEquals(signature)
    ) {
        return null
    }
    val keep = setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP")
    val output = java.io.ByteArrayOutputStream(bytes.size)
    output.write(signature)
    var offset = signature.size
    while (offset + 12 <= bytes.size) {
        val length = readInt32(bytes, offset)
        if (length < 0 || offset + 12 + length > bytes.size) return null
        val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
        if (type in keep) {
            output.write(bytes, offset, 12 + length)
        }
        offset += 12 + length
        if (type == "IEND") return output.toByteArray()
    }
    return null
}

private fun stripWebpMetadata(bytes: ByteArray): ByteArray? {
    if (bytes.size < 20 ||
        String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
        String(bytes, 8, 4, Charsets.US_ASCII) != "WEBP"
    ) {
        return null
    }
    val keep = setOf("VP8 ", "VP8L", "VP8X", "ANIM", "ANMF", "ALPH")
    val chunks = java.io.ByteArrayOutputStream(bytes.size)
    var offset = 12
    while (offset + 8 <= bytes.size) {
        val type = String(bytes, offset, 4, Charsets.US_ASCII)
        val length = readInt32LittleEndian(bytes, offset + 4)
        if (length < 0 || offset + 8 + length > bytes.size) return null
        if (type in keep) {
            val chunk = bytes.copyOfRange(offset, offset + 8 + length + (length and 1))
            if (type == "VP8X" && chunk.size > 8) {
                chunk[8] = (chunk[8].toInt() and 0x0C.inv()).toByte()
            }
            chunks.write(chunk)
        }
        offset += 8 + length + (length and 1)
    }
    val chunkBytes = chunks.toByteArray()
    if (chunkBytes.isEmpty()) return null
    val output = java.io.ByteArrayOutputStream(chunkBytes.size + 12)
    output.write("RIFF".toByteArray(Charsets.US_ASCII))
    writeInt32LittleEndian(output, chunkBytes.size + 4)
    output.write("WEBP".toByteArray(Charsets.US_ASCII))
    output.write(chunkBytes)
    return output.toByteArray()
}

private fun readInt32(bytes: ByteArray, offset: Int): Int {
    return ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)
}

private fun readInt32LittleEndian(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}

private fun writeInt32LittleEndian(output: java.io.ByteArrayOutputStream, value: Int) {
    output.write(value and 0xFF)
    output.write((value shr 8) and 0xFF)
    output.write((value shr 16) and 0xFF)
    output.write((value shr 24) and 0xFF)
}

private fun reencodeImageWithoutMetadata(
    context: Context,
    uri: Uri,
    output: File,
    mimeType: String
) {
    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    var sample = 1
    while (bounds.outWidth / sample > 8192 || bounds.outHeight / sample > 8192) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val source = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
    } ?: throw IllegalStateException("Could not read image")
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
    }
    val bitmap = if (matrix.isIdentity) {
        source
    } else {
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
    val format = if (mimeType == "image/png" || bitmap.hasAlpha()) {
        Bitmap.CompressFormat.PNG
    } else {
        Bitmap.CompressFormat.JPEG
    }
    FileOutputStream(output).use { stream ->
        if (!bitmap.compress(format, 95, stream)) {
            throw IllegalStateException("Could not prepare image")
        }
    }
}

private fun remuxVideoWithoutMetadata(context: Context, uri: Uri, output: File) {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
        extractor.setDataSource(context, uri, null)
        val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
        val outputFormat = when (mimeType) {
            "video/webm" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            "video/3gpp" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP
            "video/ogg" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
            else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        }
        muxer = MediaMuxer(output.absolutePath, outputFormat)
        val trackMap = mutableMapOf<Int, Int>()
        var maxInputSize = 1024 * 1024
        for (trackIndex in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(trackIndex)
            val trackMime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (!trackMime.startsWith("video/") && !trackMime.startsWith("audio/")) {
                continue
            }
            extractor.selectTrack(trackIndex)
            val cleanFormat = cleanTrackFormat(format, trackMime)
            trackMap[trackIndex] = muxer.addTrack(cleanFormat)
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                maxInputSize = maxOf(
                    maxInputSize,
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                )
            }
        }
        if (trackMap.isEmpty()) throw IllegalStateException("No shareable video tracks")
        val rotation = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                )?.toIntOrNull() ?: 0
            } finally {
                retriever.release()
            }
        }.getOrDefault(0)
        if (rotation != 0) muxer.setOrientationHint(rotation)
        muxer.start()
        var buffer = ByteBuffer.allocateDirect(maxInputSize)
        val info = MediaCodec.BufferInfo()
        var samples = 0
        while (true) {
            val trackIndex = extractor.sampleTrackIndex
            if (trackIndex < 0) break
            val outputTrack = trackMap[trackIndex]
            if (outputTrack == null) {
                extractor.advance()
                continue
            }
            val sampleSize = extractor.sampleSize.toInt()
            if (sampleSize > buffer.capacity()) {
                buffer = ByteBuffer.allocateDirect(sampleSize)
            }
            buffer.clear()
            val readSize = extractor.readSampleData(buffer, 0)
            if (readSize < 0) break
            info.offset = 0
            info.size = readSize
            info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
            info.flags = if (
                extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            ) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(outputTrack, buffer, info)
            samples++
            extractor.advance()
        }
        if (samples == 0) throw IllegalStateException("No video samples")
        muxer.stop()
    } finally {
        runCatching { muxer?.release() }
        extractor.release()
    }
}

private fun cleanTrackFormat(format: MediaFormat, mimeType: String): MediaFormat {
    val clean = if (mimeType.startsWith("video/")) {
        MediaFormat.createVideoFormat(
            mimeType,
            format.getInteger(MediaFormat.KEY_WIDTH),
            format.getInteger(MediaFormat.KEY_HEIGHT)
        )
    } else {
        MediaFormat.createAudioFormat(
            mimeType,
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        )
    }
    listOf("csd-0", "csd-1", "csd-2").forEach { key ->
        if (format.containsKey(key)) {
            clean.setByteBuffer(key, format.getByteBuffer(key)?.duplicate())
        }
    }
    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
        clean.setInteger(
            MediaFormat.KEY_MAX_INPUT_SIZE,
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
        )
    }
    if (mimeType.startsWith("video/") && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
        runCatching {
            clean.setInteger(
                MediaFormat.KEY_FRAME_RATE,
                format.getInteger(MediaFormat.KEY_FRAME_RATE)
            )
        }
    }
    return clean
}
