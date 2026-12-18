package id.mola.galery.data

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class QwenVerdict(
    val realPerson: Boolean = false,
    val realAnimal: Boolean = false,
    val anime: Boolean = false,
    val screenshot: Boolean = false,
    val illustration: Boolean = false,
    val toy: Boolean = false,
    val statue: Boolean = false,
    val food: Boolean = false,
    val landscape: Boolean = false,
    val document: Boolean = false,
    val aesthetic: Float = 5f,
    val text: String = "",
    val keywords: String = ""
) {
    fun scores(): Map<String, Float> {
        fun value(flag: Boolean) = if (flag) 0.32f else 0.08f
        return mapOf(
            "real_person" to value(realPerson),
            "real_animal" to value(realAnimal),
            "anime" to value(anime),
            "screenshot" to value(screenshot),
            "illustration" to value(illustration),
            "toy" to value(toy),
            "statue" to value(statue),
            "food" to value(food),
            "landscape" to value(landscape),
            "document" to value(document)
        )
    }
}

private data class QwenSpec(
    val dir: String,
    val visionFile: String,
    val embedFile: String,
    val decoderFile: String,
    val patchSize: Int,
    val hiddenSize: Int,
    val layers: Int,
    val kvHeads: Int,
    val mean: FloatArray,
    val std: FloatArray,
    val embedWithImage: Boolean,
    val fp16Kv: Boolean
)

private fun qwenSpec(tier: ModelTier): QwenSpec = when (tier) {
    ModelTier.LIGHT -> QwenSpec(
        "light", "vision_encoder_q4f16.onnx", "embed_tokens_q4f16.onnx",
        "decoder_model_merged_q4f16.onnx", 16, 2048, 28, 8,
        floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f),
        embedWithImage = false, fp16Kv = true
    )
    ModelTier.BALANCED -> QwenSpec(
        "balanced", "vision_encoder_q4f16.onnx", "embed_tokens_q4f16.onnx",
        "decoder_model_merged_q4f16.onnx", 14, 2048, 36, 2,
        floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f),
        floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f),
        embedWithImage = false, fp16Kv = true
    )
    else -> QwenSpec(
        "smart", "vision.onnx", "embedding.onnx", "text.onnx",
        16, 2560, 36, 8,
        floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f),
        embedWithImage = true, fp16Kv = false
    )
}

class QwenVl(context: Context) {
    private val tier: ModelTier = IndexingModel.effectiveTier(context)
        ?: throw IllegalStateException("Indexing model not downloaded")
    private val spec = qwenSpec(tier)
    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val baseDir: File = IndexingModel.file(context, spec.dir)
    private val tokenizer = QwenTokenizer(File(baseDir, "tokenizer.json"))
    private val visionSession: OrtSession = createOrtSession(
        context, IndexingModel, File(baseDir, spec.visionFile).absolutePath, threads = 4
    )
    private val embedSession: OrtSession = createOrtSession(
        context, IndexingModel, File(baseDir, spec.embedFile).absolutePath, threads = 4
    )
    private val decoderSession: OrtSession = createOrtSession(
        context, IndexingModel, File(baseDir, spec.decoderFile).absolutePath, threads = 4
    )

    fun analyze(source: Bitmap): Pair<QwenVerdict, FloatArray>? {
        val features = visionFeatures(source) ?: return null
        try {
            val pooled = poolFeatures(features.tensor, features.tokens)
            val prompt = "Look at this image carefully. Answer with only one JSON object, " +
                "no markdown, no explanation. Judge what the image actually is, not what " +
                "it depicts. real_person is true only for a real living human photographed " +
                "in real life. real_animal is true only for a real living animal " +
                "photographed in real life. A drawn, animated, rendered, or printed human " +
                "or animal is never real, even if the species or character is recognizable " +
                "and even if it looks realistic. Anime, cartoon, manga, illustration, " +
                "painting, digital art, game graphics, CGI, cosplay illustration, sticker, " +
                "poster, plush toy, figurine, statue, mannequin, screenshot, photo of a " +
                "screen, and document are never real living beings: for those, " +
                "real_person and real_animal must both be false. If the image mixes a " +
                "drawing with a real photo, count a real being only when a clearly " +
                "photographic real person or animal is a separate subject in the scene; " +
                "when unsure, answer false. Set anime true for anime, cartoon, manga, or " +
                "animated style. Set illustration true for any drawn, painted, rendered, " +
                "or digital artwork. Set screenshot true for app, game, website, or " +
                "screen captures and photos of screens. Set toy true for plush, figurine, " +
                "doll, or toy. Set statue true for statue, sculpture, or mannequin. " +
                "Set document true for documents, receipts, papers, or text pages. " +
                "person_confidence and animal_confidence say how sure you are that a " +
                "real living person or animal is present: below 55 when it might be " +
                "drawn, rendered, a toy, or only partly visible, above 80 only for a " +
                "clearly photographic real subject. " +
                "Fields: {\"real_person\":true/false,\"real_animal\":true/false," +
                "\"anime\":true/false,\"screenshot\":true/false,\"illustration\":true/false," +
                "\"toy\":true/false,\"statue\":true/false,\"food\":true/false," +
                "\"person_confidence\":0-100,\"animal_confidence\":0-100," +
                "\"landscape\":true/false,\"document\":true/false,\"aesthetic\":1-10," +
                "\"text\":\"visible text, max 120 chars, empty if none\"," +
                "\"keywords\":\"5 comma separated search keywords\"}"
            val answer = generate(features, prompt, 192) ?: return null
            return parseVerdict(answer) to pooled
        } finally {
            features.tensor.close()
        }
    }

    fun extractText(source: Bitmap): String {
        val features = visionFeatures(source, 896 * 896) ?: return ""
        try {
            val answer = generate(
                features,
                "Transcribe all visible text in this image exactly, in reading order, " +
                    "keeping line breaks. Include text on signs, labels, screens, and " +
                    "documents. Do not translate, summarize, correct, or invent text. " +
                    "Reply with only the transcribed text, no explanation and no " +
                    "markdown. If there is no visible text, reply with nothing.",
                320
            ) ?: return ""
            return answer.trim()
        } finally {
            features.tensor.close()
        }
    }

    fun embedImage(source: Bitmap): FloatArray? {
        val features = visionFeatures(source) ?: return null
        try {
            return poolFeatures(features.tensor, features.tokens)
        } finally {
            features.tensor.close()
        }
    }

    fun faceEmbedding(source: Bitmap, face: DetectedFace): FloatArray? {
        val box = face.box
        val padX = box.width() * 0.35f
        val padY = box.height() * 0.35f
        val left = max(0, (box.left - padX).toInt())
        val top = max(0, (box.top - padY).toInt())
        val right = min(source.width, (box.right + padX).toInt())
        val bottom = min(source.height, (box.bottom + padY).toInt())
        if (right - left < 24 || bottom - top < 24) return null
        val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
        try {
            val pooled = embedImage(crop) ?: return null
            return reduceEmbedding(pooled)
        } finally {
            crop.recycle()
        }
    }

    private fun poolFeatures(tensor: OnnxTensor, tokens: Int): FloatArray {
        val buffer = tensor.floatBuffer
        val pooled = FloatArray(spec.hiddenSize)
        for (token in 0 until tokens) {
            val offset = token * spec.hiddenSize
            for (i in 0 until spec.hiddenSize) pooled[i] += buffer.get(offset + i)
        }
        var norm = 0f
        for (value in pooled) norm += value * value
        norm = sqrt(norm)
        if (norm > 0f) for (i in pooled.indices) pooled[i] /= norm
        return pooled
    }

    private data class VisionFeatures(val tensor: OnnxTensor, val tokens: Int, val rows: Int, val cols: Int)

    private fun visionFeatures(source: Bitmap, maxPixels: Int = 640 * 640): VisionFeatures? {
        val factor = spec.patchSize * 2
        val resized = smartResize(source, factor, 256 * 256, maxPixels)
        val bitmap = if (resized.first == source.width && resized.second == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, resized.first, resized.second, true)
        }
        try {
            val gridH = bitmap.height / spec.patchSize
            val gridW = bitmap.width / spec.patchSize
            val patches = patchify(bitmap, gridH, gridW)
            val patchDim = 3 * 2 * spec.patchSize * spec.patchSize
            val pixelTensor = OnnxTensor.createTensor(
                environment, patches,
                longArrayOf((gridH * gridW).toLong(), patchDim.toLong())
            )
            val gridTensor = OnnxTensor.createTensor(
                environment,
                LongBuffer.wrap(longArrayOf(1L, gridH.toLong(), gridW.toLong())),
                longArrayOf(1, 3)
            )
            try {
                val result = visionSession.run(
                    mapOf("pixel_values" to pixelTensor, "image_grid_thw" to gridTensor)
                )
                val tensor = result[0] as OnnxTensor
                val tokens = tensor.info.shape[0].toInt()
                return VisionFeatures(tensor, tokens, gridH / 2, gridW / 2)
            } finally {
                pixelTensor.close()
                gridTensor.close()
            }
        } finally {
            if (bitmap != source) bitmap.recycle()
        }
    }

    private fun smartResize(
        source: Bitmap,
        factor: Int,
        minPixels: Int,
        maxPixels: Int
    ): Pair<Int, Int> {
        var hBar = max(factor, (source.height.toFloat() / factor).roundToInt() * factor)
        var wBar = max(factor, (source.width.toFloat() / factor).roundToInt() * factor)
        if (hBar * wBar > maxPixels) {
            val beta = sqrt(source.height.toDouble() * source.width / maxPixels)
            hBar = max(factor, floor(source.height / beta / factor).toInt() * factor)
            wBar = max(factor, floor(source.width / beta / factor).toInt() * factor)
        } else if (hBar * wBar < minPixels) {
            val beta = sqrt(minPixels.toDouble() / (source.height * source.width))
            hBar = ceil(source.height * beta / factor).toInt() * factor
            wBar = ceil(source.width * beta / factor).toInt() * factor
        }
        return wBar to hBar
    }

    private fun patchify(bitmap: Bitmap, gridH: Int, gridW: Int): FloatBuffer {
        val patch = spec.patchSize
        val merge = 2
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val patchDim = 3 * 2 * patch * patch
        val buffer = FloatBuffer.allocate(gridH * gridW * patchDim)
        var patchIndex = 0
        for (blockY in 0 until gridH / merge) {
            for (blockX in 0 until gridW / merge) {
                for (mergeY in 0 until merge) {
                    for (mergeX in 0 until merge) {
                        val gridY = blockY * merge + mergeY
                        val gridX = blockX * merge + mergeX
                        var offset = patchIndex * patchDim
                        for (channel in 0 until 3) {
                            for (temporal in 0 until 2) {
                                for (y in 0 until patch) {
                                    for (x in 0 until patch) {
                                        val pixel = pixels[
                                            (gridY * patch + y) * bitmap.width +
                                                gridX * patch + x
                                        ]
                                        val raw = when (channel) {
                                            0 -> (pixel shr 16) and 0xFF
                                            1 -> (pixel shr 8) and 0xFF
                                            else -> pixel and 0xFF
                                        }
                                        buffer.put(
                                            offset++,
                                            (raw / 255f - spec.mean[channel]) / spec.std[channel]
                                        )
                                    }
                                }
                            }
                        }
                        patchIndex++
                    }
                }
            }
        }
        buffer.rewind()
        return buffer
    }

    private fun generate(
        features: VisionFeatures,
        question: String,
        maxTokens: Int
    ): String? {
        val imageTokens = features.tokens
        val ids = mutableListOf<Int>()
        ids += 151644
        ids += tokenizer.encode("system\nYou are a helpful assistant.")
        ids += 151645
        ids += tokenizer.encode("\n")
        ids += 151644
        ids += tokenizer.encode("user\n")
        ids += 151652
        val imageStart = ids.size
        repeat(imageTokens) { ids += 151655 }
        ids += 151653
        ids += tokenizer.encode(question)
        ids += 151645
        ids += tokenizer.encode("\n")
        ids += 151644
        ids += tokenizer.encode("assistant\n")

        val positionIds = buildPositionIds(
            ids.size, imageStart, imageTokens, features.rows, features.cols
        )
        var nextPosition = positionIds.max() + 1

        var past = emptyPast()
        val results = mutableListOf<OrtSession.Result>()
        val generated = mutableListOf<Int>()
        try {
            var embeds = embedPrompt(ids, features.tensor)
            var seqLen = ids.size
            var totalLen = ids.size
            var positions = positionIds
            while (generated.size < maxTokens) {
                val inputs = mutableMapOf<String, OnnxTensor>()
                inputs["inputs_embeds"] = embeds
                inputs["attention_mask"] = OnnxTensor.createTensor(
                    environment,
                    LongBuffer.wrap(LongArray(totalLen) { 1L }),
                    longArrayOf(1, totalLen.toLong())
                )
                inputs["position_ids"] = OnnxTensor.createTensor(
                    environment, LongBuffer.wrap(positions),
                    longArrayOf(3, 1, seqLen.toLong())
                )
                inputs.putAll(past)
                val result = decoderSession.run(inputs)
                results += result
                val logits = result[0] as OnnxTensor
                val nextId = argmaxLastRow(logits, seqLen)
                val newPast = mutableMapOf<String, OnnxTensor>()
                for (layer in 0 until spec.layers) {
                    newPast["past_key_values.$layer.key"] =
                        result.get("present.$layer.key").get() as OnnxTensor
                    newPast["past_key_values.$layer.value"] =
                        result.get("present.$layer.value").get() as OnnxTensor
                }
                past.values.forEach { runCatching { it.close() } }
                past = newPast
                inputs["attention_mask"]?.close()
                inputs["position_ids"]?.close()
                embeds.close()
                if (nextId == 151645 || nextId == 151643) break
                generated += nextId
                totalLen++
                seqLen = 1
                positions = longArrayOf(
                    nextPosition.toLong(), nextPosition.toLong(), nextPosition.toLong()
                )
                nextPosition++
                embeds = embedPrompt(listOf(nextId), null)
            }
            return tokenizer.decode(generated)
        } finally {
            past.values.forEach { runCatching { it.close() } }
            results.forEach { runCatching { it.close() } }
        }
    }

    private fun buildPositionIds(
        seqLen: Int,
        imageStart: Int,
        imageTokens: Int,
        rows: Int,
        cols: Int
    ): LongArray {
        val positions = LongArray(3 * seqLen)
        var current = 0
        for (i in 0 until seqLen) {
            if (i in imageStart until imageStart + imageTokens) {
                val index = i - imageStart
                val row = index / max(1, cols)
                val col = index % max(1, cols)
                positions[i] = current.toLong()
                positions[seqLen + i] = (current + row).toLong()
                positions[2 * seqLen + i] = (current + col).toLong()
                if (i == imageStart + imageTokens - 1) {
                    current += max(rows, cols)
                }
            } else {
                positions[i] = current.toLong()
                positions[seqLen + i] = current.toLong()
                positions[2 * seqLen + i] = current.toLong()
                current++
            }
        }
        return positions
    }

    private fun embedPrompt(ids: List<Int>, imageFeatures: OnnxTensor?): OnnxTensor {
        val idTensor = OnnxTensor.createTensor(
            environment,
            LongBuffer.wrap(LongArray(ids.size) { ids[it].toLong() }),
            longArrayOf(1, ids.size.toLong())
        )
        try {
            if (spec.embedWithImage) {
                val emptyFeatures = if (imageFeatures == null) {
                    OnnxTensor.createTensor(
                        environment, FloatBuffer.allocate(0),
                        longArrayOf(0, spec.hiddenSize.toLong())
                    )
                } else {
                    null
                }
                try {
                    val result = embedSession.run(
                        mapOf(
                            "input_ids" to idTensor,
                            "image_features" to (imageFeatures ?: emptyFeatures!!)
                        )
                    )
                    return result[0] as OnnxTensor
                } finally {
                    emptyFeatures?.close()
                }
            }
            val result = embedSession.run(mapOf("input_ids" to idTensor))
            val embeds = result[0] as OnnxTensor
            if (imageFeatures != null) {
                val target = embeds.floatBuffer
                val source = imageFeatures.floatBuffer
                val imageStart = ids.indexOf(151655)
                val imageTokens = ids.count { it == 151655 }
                for (token in 0 until imageTokens) {
                    val dstOffset = (imageStart + token) * spec.hiddenSize
                    val srcOffset = token * spec.hiddenSize
                    for (i in 0 until spec.hiddenSize) {
                        target.put(dstOffset + i, source.get(srcOffset + i))
                    }
                }
            }
            return embeds
        } finally {
            idTensor.close()
        }
    }

    private fun emptyPast(): MutableMap<String, OnnxTensor> {
        val past = mutableMapOf<String, OnnxTensor>()
        for (layer in 0 until spec.layers) {
            for (kind in listOf("key", "value")) {
                past["past_key_values.$layer.$kind"] = if (spec.fp16Kv) {
                    OnnxTensor.createTensor(
                        environment,
                        ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()),
                        longArrayOf(1, spec.kvHeads.toLong(), 0, 128),
                        OnnxJavaType.FLOAT16
                    )
                } else {
                    OnnxTensor.createTensor(
                        environment, FloatBuffer.allocate(0),
                        longArrayOf(1, spec.kvHeads.toLong(), 0, 128)
                    )
                }
            }
        }
        return past
    }

    private fun argmaxLastRow(logits: OnnxTensor, seqLen: Int): Int {
        val vocab = 151936
        val offset = (seqLen - 1) * vocab
        var bestId = 0
        var bestValue = Float.NEGATIVE_INFINITY
        if (spec.fp16Kv) {
            val buffer = logits.byteBuffer.order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until vocab) {
                val value = halfToFloat(buffer.getShort((offset + i) * 2).toInt() and 0xFFFF)
                if (value > bestValue) {
                    bestValue = value
                    bestId = i
                }
            }
        } else {
            val buffer = logits.floatBuffer
            for (i in 0 until vocab) {
                val value = buffer.get(offset + i)
                if (value > bestValue) {
                    bestValue = value
                    bestId = i
                }
            }
        }
        return bestId
    }

    private fun halfToFloat(half: Int): Float {
        val sign = (half shr 15) and 1
        val exponent = (half shr 10) and 0x1F
        val fraction = half and 0x3FF
        val value = when {
            exponent == 0 -> fraction / 1024f * 0.00006097555f
            exponent == 31 -> if (fraction == 0) Float.POSITIVE_INFINITY else Float.NaN
            else -> {
                var result = 1f + fraction / 1024f
                var power = exponent - 15
                while (power > 0) {
                    result *= 2f
                    power--
                }
                while (power < 0) {
                    result /= 2f
                    power++
                }
                result
            }
        }
        return if (sign == 1) -value else value
    }

    private fun parseVerdict(answer: String): QwenVerdict {
        val jsonText = answer.substringAfter('{', "").substringBeforeLast('}', "")
        if (jsonText.isBlank()) return QwenVerdict(keywords = answer.take(200))
        return runCatching {
            val json = JSONObject("{$jsonText}")
            val fiction = json.optBoolean("anime") || json.optBoolean("illustration") ||
                json.optBoolean("screenshot") || json.optBoolean("toy") ||
                json.optBoolean("statue") || json.optBoolean("document")
            QwenVerdict(
                realPerson = json.optBoolean("real_person") && !fiction &&
                    json.optInt("person_confidence", 70) >= 55,
                realAnimal = json.optBoolean("real_animal") && !fiction &&
                    json.optInt("animal_confidence", 70) >= 55,
                anime = json.optBoolean("anime"),
                screenshot = json.optBoolean("screenshot"),
                illustration = json.optBoolean("illustration"),
                toy = json.optBoolean("toy"),
                statue = json.optBoolean("statue"),
                food = json.optBoolean("food"),
                landscape = json.optBoolean("landscape"),
                document = json.optBoolean("document"),
                aesthetic = json.optDouble("aesthetic", 5.0).toFloat().coerceIn(1f, 10f),
                text = json.optString("text"),
                keywords = json.optString("keywords")
            )
        }.getOrDefault(QwenVerdict(keywords = answer.take(200)))
    }

    fun close() {
        runCatching { visionSession.close() }
        runCatching { embedSession.close() }
        runCatching { decoderSession.close() }
    }
}

class QwenTokenizer(file: File) {
    private val vocab: Map<String, Int>
    private val merges: Map<Pair<String, String>, Int>
    private val idToToken: Map<Int, String>
    private val byteEncoder: Map<Int, Char>
    private val byteDecoder: Map<Char, Int>
    private val cache = mutableMapOf<String, List<String>>()
    private val pattern = Regex(
        "(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\\r\\n\\p{L}\\p{N}]?\\p{L}+|\\p{N}|" +
            " ?[^\\s\\p{L}\\p{N}]+[\\r\\n]*|\\s*[\\r\\n]+|\\s+(?!\\S)|\\s+"
    )

    init {
        val json = JSONObject(file.readText())
        val model = json.getJSONObject("model")
        val vocabJson = model.getJSONObject("vocab")
        val parsedVocab = mutableMapOf<String, Int>()
        val keys = vocabJson.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            parsedVocab[key] = vocabJson.getInt(key)
        }
        vocab = parsedVocab
        idToToken = parsedVocab.entries.associate { it.value to it.key }
        val mergesJson = model.getJSONArray("merges")
        val parsedMerges = mutableMapOf<Pair<String, String>, Int>()
        for (i in 0 until mergesJson.length()) {
            val item = mergesJson.get(i)
            val pair = if (item is org.json.JSONArray) {
                item.getString(0) to item.getString(1)
            } else {
                val parts = item.toString().split(" ")
                if (parts.size == 2) parts[0] to parts[1] else continue
            }
            parsedMerges[pair] = i
        }
        merges = parsedMerges
        val printable = mutableListOf<Int>()
        printable += 33..126
        printable += 161..172
        printable += 174..255
        val encoder = mutableMapOf<Int, Char>()
        printable.forEach { encoder[it] = it.toChar() }
        var next = 256
        for (byte in 0..255) {
            if (byte !in encoder) {
                encoder[byte] = next.toChar()
                next++
            }
        }
        byteEncoder = encoder
        byteDecoder = encoder.entries.associate { it.value to it.key }
    }

    fun encode(text: String): List<Int> {
        val ids = mutableListOf<Int>()
        for (match in pattern.findAll(text)) {
            val bytes = match.value.toByteArray(Charsets.UTF_8)
            val mapped = buildString {
                for (byte in bytes) append(byteEncoder[byte.toInt() and 0xFF])
            }
            for (token in bpe(mapped)) {
                vocab[token]?.let { ids += it }
            }
        }
        return ids
    }

    private fun bpe(token: String): List<String> {
        cache[token]?.let { return it }
        var word = token.map { it.toString() }
        while (word.size > 1) {
            var bestPair: Pair<String, String>? = null
            var bestRank = Int.MAX_VALUE
            for (i in 0 until word.size - 1) {
                val pair = word[i] to word[i + 1]
                val rank = merges[pair] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestPair = pair
                }
            }
            val pair = bestPair ?: break
            val merged = mutableListOf<String>()
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == pair.first && word[i + 1] == pair.second) {
                    merged += pair.first + pair.second
                    i += 2
                } else {
                    merged += word[i]
                    i++
                }
            }
            word = merged
        }
        cache[token] = word
        return word
    }

    fun decode(ids: List<Int>): String {
        val bytes = mutableListOf<Byte>()
        for (id in ids) {
            val token = idToToken[id] ?: continue
            for (char in token) {
                byteDecoder[char]?.let { bytes += it.toByte() }
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}
