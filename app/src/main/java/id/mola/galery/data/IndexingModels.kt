package id.mola.galery.data

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class IndexingVerdict(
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
    val keywords: String = "",
    val scoresOverride: Map<String, Float>? = null
) {
    fun scores(): Map<String, Float> {
        scoresOverride?.let { return it }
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

private val environment: OrtEnvironment get() = OrtEnvironment.getEnvironment()

private class SafeSession(
    private val context: Context,
    private val path: String,
    private val threads: Int = 4
) {
    private var session: OrtSession = createOrtSession(
        context, IndexingModel, path, threads = threads
    )
    private var plainCpu = false

    val inputNames: Set<String> get() = session.inputNames
    val outputNames: List<String> get() = session.outputNames.toList()

    fun run(build: () -> Map<String, OnnxTensor>): OrtSession.Result {
        val inputs = build()
        try {
            return session.run(inputs)
        } catch (error: OrtException) {
            inputs.values.forEach { runCatching { it.close() } }
            if (plainCpu) throw error
            plainCpu = true
            runCatching { session.close() }
            session = createOrtSession(
                context, IndexingModel, path, threads = threads, forcePlainCpu = true
            )
            val retry = build()
            try {
                return session.run(retry)
            } finally {
                retry.values.forEach { runCatching { it.close() } }
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    fun close() {
        runCatching { session.close() }
    }
}

private fun floatTensor(data: FloatArray, shape: LongArray): OnnxTensor {
    val buffer = ByteBuffer.allocateDirect(data.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    buffer.put(data)
    buffer.rewind()
    return OnnxTensor.createTensor(environment, buffer, shape)
}

private fun floatTensor(buffer: FloatBuffer, shape: LongArray): OnnxTensor {
    buffer.rewind()
    return OnnxTensor.createTensor(environment, buffer, shape)
}

private fun longTensor(data: LongArray, shape: LongArray): OnnxTensor {
    val buffer = ByteBuffer.allocateDirect(data.size * 8)
        .order(ByteOrder.nativeOrder()).asLongBuffer()
    buffer.put(data)
    buffer.rewind()
    return OnnxTensor.createTensor(environment, buffer, shape)
}

private fun tensorFloats(tensor: OnnxTensor): FloatArray {
    val buffer = tensor.floatBuffer
    val out = FloatArray(buffer.remaining())
    buffer.get(out)
    return out
}

private fun normalize(values: FloatArray): FloatArray {
    var norm = 0f
    for (value in values) norm += value * value
    norm = sqrt(norm)
    if (norm > 0f) for (i in values.indices) values[i] /= norm
    return values
}

private fun meanPool(data: FloatArray, tokens: Int, dim: Int): FloatArray {
    val pooled = FloatArray(dim)
    for (token in 0 until tokens) {
        val offset = token * dim
        for (i in 0 until dim) pooled[i] += data[offset + i]
    }
    return normalize(pooled)
}

private fun bitmapPixels(
    source: Bitmap,
    width: Int,
    height: Int,
    mean: FloatArray,
    std: FloatArray,
    centerCropSquare: Boolean = false
): FloatArray {
    val prepared = if (centerCropSquare) {
        val scale = max(width.toFloat() / source.width, height.toFloat() / source.height)
        val scaledWidth = max(width, (source.width * scale + 0.5f).toInt())
        val scaledHeight = max(height, (source.height * scale + 0.5f).toInt())
        val scaled = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        val cropped = Bitmap.createBitmap(
            scaled, (scaledWidth - width) / 2, (scaledHeight - height) / 2, width, height
        )
        if (scaled !== cropped && scaled !== source) scaled.recycle()
        cropped
    } else if (source.width == width && source.height == height) {
        source
    } else {
        Bitmap.createScaledBitmap(source, width, height, true)
    }
    try {
        val pixels = IntArray(width * height)
        prepared.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        val out = FloatArray(3 * plane)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            out[i] = (((pixel shr 16) and 0xFF) / 255f - mean[0]) / std[0]
            out[plane + i] = (((pixel shr 8) and 0xFF) / 255f - mean[1]) / std[1]
            out[2 * plane + i] = ((pixel and 0xFF) / 255f - mean[2]) / std[2]
        }
        return out
    } finally {
        if (prepared !== source) prepared.recycle()
    }
}

class BpeTokenizer(file: File) {
    private val vocab: Map<String, Int>
    private val merges: Map<Pair<String, String>, Int>
    private val idToToken: Map<Int, String>
    val addedTokens: Map<String, Int>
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
        val added = mutableMapOf<String, Int>()
        val addedJson = json.optJSONArray("added_tokens")
        if (addedJson != null) {
            for (i in 0 until addedJson.length()) {
                val item = addedJson.getJSONObject(i)
                added[item.getString("content")] = item.getInt("id")
            }
        }
        addedTokens = added
        idToToken = parsedVocab.entries.associate { it.value to it.key } +
            added.entries.associate { it.value to it.key }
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
        val addedIds = addedTokens.values.toSet()
        for (id in ids) {
            if (id in addedIds) continue
            val token = idToToken[id] ?: continue
            for (char in token) {
                byteDecoder[char]?.let { bytes += it.toByte() }
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}

private interface IndexingBackend {
    fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>?
    fun embedImage(source: Bitmap): FloatArray?
    fun extractText(source: Bitmap): String
    fun close()
}

private val ANIMAL_WORDS = setOf(
    "dog", "cat", "bird", "horse", "cow", "sheep", "goat", "pig", "chicken",
    "duck", "rabbit", "fish", "elephant", "bear", "zebra", "giraffe", "lion",
    "tiger", "monkey", "panda", "deer", "fox", "wolf", "animal", "pet",
    "kitten", "puppy", "butterfly", "snake", "turtle", "frog"
)
private val PERSON_WORDS = setOf(
    "person", "man", "woman", "boy", "girl", "people", "child", "baby",
    "face", "selfie", "human", "lady", "gentleman", "kid", "men", "women"
)
private val FOOD_WORDS = setOf(
    "food", "cake", "pizza", "burger", "rice", "noodle", "fruit", "coffee",
    "bread", "dish", "meal", "vegetable", "dessert", "drink", "cup"
)
private val LANDSCAPE_WORDS = setOf(
    "landscape", "mountain", "beach", "ocean", "sea", "forest", "sunset",
    "river", "lake", "sky", "scenery", "waterfall", "island"
)

private fun wordsOf(text: String): Set<String> =
    text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet()

private class FlorenceBackend(context: Context) : IndexingBackend {
    private val dir = IndexingModel.file(context, "balanced")
    private val tokenizer = BpeTokenizer(File(dir, "tokenizer.json"))
    private val vision = SafeSession(
        context, File(dir, "vision_encoder_q4f16.onnx").absolutePath
    )
    private val embed = SafeSession(
        context, File(dir, "embed_tokens_int8.onnx").absolutePath
    )
    private val encoder = SafeSession(
        context, File(dir, "encoder_model_q4f16.onnx").absolutePath
    )
    private val decoder = SafeSession(
        context, File(dir, "decoder_model_q4f16.onnx").absolutePath
    )
    private val decoderWithPast = SafeSession(
        context, File(dir, "decoder_with_past_model_q4f16.onnx").absolutePath
    )

    private fun visionFeatures(source: Bitmap): FloatArray {
        val pixels = bitmapPixels(
            source, 768, 768,
            floatArrayOf(0.485f, 0.456f, 0.406f),
            floatArrayOf(0.229f, 0.224f, 0.225f)
        )
        val result = vision.run {
            mapOf("pixel_values" to floatTensor(pixels, longArrayOf(1, 3, 768, 768)))
        }
        try {
            return tensorFloats(result[0] as OnnxTensor)
        } finally {
            result.close()
        }
    }

    override fun embedImage(source: Bitmap): FloatArray? =
        meanPool(visionFeatures(source), 577, 768)

    private fun embedIds(ids: List<Int>): FloatArray {
        val result = embed.run {
            mapOf(
                "input_ids" to longTensor(
                    ids.map { it.toLong() }.toLongArray(),
                    longArrayOf(1, ids.size.toLong())
                )
            )
        }
        try {
            return tensorFloats(result[0] as OnnxTensor)
        } finally {
            result.close()
        }
    }

    private fun generate(features: FloatArray, prompt: String, maxNew: Int): List<Int> {
        val promptIds = listOf(0) + tokenizer.encode(prompt) + listOf(2)
        val promptEmbeds = embedIds(promptIds)
        val sequence = 577 + promptIds.size
        val encoderInput = FloatArray(sequence * 768)
        System.arraycopy(features, 0, encoderInput, 0, features.size)
        System.arraycopy(promptEmbeds, 0, encoderInput, features.size, promptEmbeds.size)
        val attention = LongArray(sequence) { 1L }
        val encoderResult = encoder.run {
            mapOf(
                "inputs_embeds" to floatTensor(
                    encoderInput, longArrayOf(1, sequence.toLong(), 768)
                ),
                "attention_mask" to longTensor(attention, longArrayOf(1, sequence.toLong()))
            )
        }
        val encoderHidden: FloatArray
        try {
            encoderHidden = tensorFloats(encoderResult[0] as OnnxTensor)
        } finally {
            encoderResult.close()
        }
        val startEmbeds = embedIds(listOf(2))
        val firstResult = decoder.run {
            mapOf(
                "encoder_attention_mask" to longTensor(
                    attention, longArrayOf(1, sequence.toLong())
                ),
                "encoder_hidden_states" to floatTensor(
                    encoderHidden, longArrayOf(1, sequence.toLong(), 768)
                ),
                "inputs_embeds" to floatTensor(startEmbeds, longArrayOf(1, 1, 768))
            )
        }
        var past = mutableMapOf<String, Pair<FloatArray, LongArray>>()
        var next: Int
        try {
            val names = decoder.outputNames
            val logits = tensorFloats(firstResult[0] as OnnxTensor)
            next = argmax(logits, logits.size - 51289, 51289)
            for (index in 1 until names.size) {
                val tensor = firstResult[index] as OnnxTensor
                past[names[index].replace("present.", "past_key_values.")] =
                    tensorFloats(tensor) to tensor.info.shape.clone()
            }
        } finally {
            firstResult.close()
        }
        val encoderPast = past.filterKeys { it.contains(".encoder.") }
        val padEmbeds = embedIds(listOf(1))
        val output = mutableListOf<Int>()
        var pastLength = 1
        while (next != 2 && output.size < maxNew) {
            output += next
            val tokenEmbeds = embedIds(listOf(next))
            val embeds16 = FloatArray(16 * 768)
            System.arraycopy(tokenEmbeds, 0, embeds16, 0, 768)
            for (slot in 1 until 16) {
                System.arraycopy(padEmbeds, 0, embeds16, slot * 768, 768)
            }
            val pastSnapshot = past
            val result = decoderWithPast.run {
                val inputs = mutableMapOf<String, OnnxTensor>(
                    "encoder_attention_mask" to longTensor(
                        attention, longArrayOf(1, sequence.toLong())
                    ),
                    "inputs_embeds" to floatTensor(embeds16, longArrayOf(1, 16, 768))
                )
                for ((name, value) in pastSnapshot) {
                    inputs[name] = floatTensor(value.first, value.second)
                }
                inputs
            }
            try {
                val names = decoderWithPast.outputNames
                val logits = tensorFloats(result[0] as OnnxTensor)
                next = argmax(logits, 0, 51289)
                val newPast = encoderPast.toMutableMap()
                for (index in 1 until names.size) {
                    val tensor = result[index] as OnnxTensor
                    val shape = tensor.info.shape.clone()
                    val data = tensorFloats(tensor)
                    val keep = pastLength + 1
                    val sliced = sliceKv(data, shape, keep)
                    shape[2] = keep.toLong()
                    newPast[names[index].replace("present.", "past_key_values.")] =
                        sliced to shape
                }
                past = newPast
                pastLength++
            } finally {
                result.close()
            }
        }
        return output
    }

    private fun sliceKv(data: FloatArray, shape: LongArray, keep: Int): FloatArray {
        val heads = shape[1].toInt()
        val sequence = shape[2].toInt()
        val dim = shape[3].toInt()
        val out = FloatArray(heads * keep * dim)
        for (head in 0 until heads) {
            System.arraycopy(
                data, head * sequence * dim, out, head * keep * dim, keep * dim
            )
        }
        return out
    }

    private fun argmax(data: FloatArray, offset: Int, length: Int): Int {
        var best = 0
        var bestValue = Float.NEGATIVE_INFINITY
        for (i in 0 until length) {
            val value = data[offset + i]
            if (value > bestValue) {
                bestValue = value
                best = i
            }
        }
        return best
    }

    override fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        val features = visionFeatures(source)
        val embedding = meanPool(features, 577, 768)
        val caption = tokenizer.decode(
            generate(
                features,
                "Describe with a paragraph what is shown in the image.",
                80
            )
        ).trim()
        val labels = listOf(caption.lowercase())
        val text = caption.lowercase()
        val words = wordsOf(text)
        val anime = words.any { it in setOf("anime", "cartoon", "manga", "animated") }
        val illustration = anime || words.any {
            it in setOf(
                "illustration", "drawing", "painting", "rendered", "render",
                "sketch", "artwork", "poster"
            )
        }
        val screenshot = words.any {
            it in setOf("screenshot", "screen", "interface", "website", "app")
        }
        val toy = words.any {
            it in setOf("plush", "stuffed", "figurine", "toy", "doll", "teddy")
        }
        val statue = words.any {
            it in setOf("statue", "sculpture", "mannequin", "monument")
        }
        val document = words.any {
            it in setOf("document", "receipt", "certificate", "page", "paper")
        }
        val fiction = anime || illustration || screenshot || toy || statue || document
        val labelWords = labels.flatMap { wordsOf(it) }.toSet()
        val ocr = if (document || screenshot) {
            val raw = tokenizer.decode(
                generate(features, "What is the text in the image?", 120)
            ).trim()
            if (raw.length >= 4) raw else ""
        } else {
            ""
        }
        val verdict = IndexingVerdict(
            realPerson = !fiction && (labelWords + words).any { it in PERSON_WORDS },
            realAnimal = !fiction && (labelWords + words).any { it in ANIMAL_WORDS },
            anime = anime,
            screenshot = screenshot,
            illustration = illustration,
            toy = toy,
            statue = statue,
            food = (labelWords + words).any { it in FOOD_WORDS },
            landscape = (labelWords + words).any { it in LANDSCAPE_WORDS },
            document = document,
            aesthetic = 5f,
            text = ocr,
            keywords = caption
        )
        return verdict to embedding
    }

    override fun extractText(source: Bitmap): String {
        val features = visionFeatures(source)
        val raw = tokenizer.decode(
            generate(features, "What is the text in the image?", 256)
        ).trim()
        return if (raw.length >= 4) raw else ""
    }

    override fun close() {
        vision.close()
        embed.close()
        encoder.close()
        decoder.close()
        decoderWithPast.close()
    }
}

private class SmolBackend(
    context: Context,
    dirName: String,
    private val hidden: Int,
    private val layers: Int,
    private val kvHeads: Int
) : IndexingBackend {
    private val dir = IndexingModel.file(context, dirName)
    private val tokenizer = BpeTokenizer(File(dir, "tokenizer.json"))
    private val vision = SafeSession(
        context, File(dir, "vision_encoder_q4f16.onnx").absolutePath
    )
    private val embed = SafeSession(
        context, File(dir, "embed_tokens_q4f16.onnx").absolutePath
    )
    private val decoder = SafeSession(
        context, File(dir, "decoder_model_merged_q4.onnx").absolutePath
    )

    private fun visionFeatures(source: Bitmap): FloatArray {
        val scale = 512f / max(source.width, source.height)
        val width = max(1, (source.width * scale + 0.5f).toInt())
        val height = max(1, (source.height * scale + 0.5f).toInt())
        val resized = if (source.width == width && source.height == height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        val canvas = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        try {
            val paint = android.graphics.Paint()
            android.graphics.Canvas(canvas).drawBitmap(resized, 0f, 0f, paint)
            val pixels = bitmapPixels(
                canvas, 512, 512,
                floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f)
            )
            val mask = ByteArray(512 * 512)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    mask[y * 512 + x] = 1
                }
            }
            val result = vision.run {
                val maskBuffer = ByteBuffer.allocateDirect(mask.size)
                maskBuffer.put(mask)
                maskBuffer.rewind()
                mapOf(
                    "pixel_values" to floatTensor(pixels, longArrayOf(1, 1, 3, 512, 512)),
                    "pixel_attention_mask" to OnnxTensor.createTensor(
                        environment, maskBuffer, longArrayOf(1, 1, 512, 512),
                        OnnxJavaType.BOOL
                    )
                )
            }
            try {
                return tensorFloats(result[0] as OnnxTensor)
            } finally {
                result.close()
            }
        } finally {
            canvas.recycle()
            if (resized !== source) resized.recycle()
        }
    }

    override fun embedImage(source: Bitmap): FloatArray? =
        meanPool(visionFeatures(source), 64, hidden)

    private fun embedIds(ids: List<Int>): FloatArray {
        val result = embed.run {
            mapOf(
                "input_ids" to longTensor(
                    ids.map { it.toLong() }.toLongArray(),
                    longArrayOf(1, ids.size.toLong())
                )
            )
        }
        try {
            return tensorFloats(result[0] as OnnxTensor)
        } finally {
            result.close()
        }
    }

    private fun promptEmbeds(features: FloatArray, question: String): Pair<FloatArray, Int> {
        val pre = listOf(1) + tokenizer.encode("User:")
        val post = tokenizer.encode(question) + listOf(49279) +
            tokenizer.encode("\nAssistant:")
        val ids = pre + listOf(49189, 49152) + List(64) { 49190 } + listOf(49189) + post
        val embeds = embedIds(ids)
        val start = (pre.size + 2) * hidden
        System.arraycopy(features, 0, embeds, start, min(features.size, 64 * hidden))
        return embeds to ids.size
    }

    private fun emptyPast(): MutableMap<String, Pair<FloatArray, LongArray>> {
        val past = mutableMapOf<String, Pair<FloatArray, LongArray>>()
        for (layer in 0 until layers) {
            for (kind in listOf("key", "value")) {
                past["past_key_values.$layer.$kind"] =
                    FloatArray(0) to longArrayOf(1, kvHeads.toLong(), 0, 64)
            }
        }
        return past
    }

    private fun decoderStep(
        embeds: FloatArray,
        sequence: Int,
        total: Int,
        positionOffset: Int,
        past: Map<String, Pair<FloatArray, LongArray>>
    ): Pair<FloatArray, MutableMap<String, Pair<FloatArray, LongArray>>> {
        val result = decoder.run {
            val inputs = mutableMapOf<String, OnnxTensor>(
                "inputs_embeds" to floatTensor(
                    embeds, longArrayOf(1, sequence.toLong(), hidden.toLong())
                ),
                "attention_mask" to longTensor(
                    LongArray(total) { 1L }, longArrayOf(1, total.toLong())
                ),
                "position_ids" to longTensor(
                    LongArray(sequence) { (positionOffset + it).toLong() },
                    longArrayOf(1, sequence.toLong())
                )
            )
            for ((name, value) in past) {
                inputs[name] = floatTensor(value.first, value.second)
            }
            inputs
        }
        try {
            val names = decoder.outputNames
            val logits = tensorFloats(result[0] as OnnxTensor)
            val newPast = mutableMapOf<String, Pair<FloatArray, LongArray>>()
            for (index in 1 until names.size) {
                val tensor = result[index] as OnnxTensor
                newPast[names[index].replace("present.", "past_key_values.")] =
                    tensorFloats(tensor) to tensor.info.shape.clone()
            }
            return logits to newPast
        } finally {
            result.close()
        }
    }

    private fun generate(features: FloatArray, question: String, maxNew: Int): String {
        val (embeds, length) = promptEmbeds(features, question)
        var past: Map<String, Pair<FloatArray, LongArray>> = emptyPast()
        var current = embeds
        var sequence = length
        var total = length
        var position = 0
        val output = mutableListOf<Int>()
        val recent = mutableListOf<Int>()
        while (output.size < maxNew) {
            val (logits, newPast) = decoderStep(current, sequence, total, position, past)
            past = newPast
            val offset = logits.size - 49280
            var best = 0
            var bestValue = Float.NEGATIVE_INFINITY
            for (i in 0 until 49280) {
                var value = logits[offset + i]
                if (i in recent) value -= 2f
                if (value > bestValue) {
                    bestValue = value
                    best = i
                }
            }
            if (best == 49279 || best == 2) break
            output += best
            recent += best
            if (recent.size > 24) recent.removeAt(0)
            total++
            position = total - 1
            sequence = 1
            current = embedIds(listOf(best))
        }
        return tokenizer.decode(output).trim()
    }

    override fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        val features = visionFeatures(source)
        val embedding = meanPool(features, 64, hidden)
        val answer = generate(
            features,
            "Look at this image carefully. Answer with only one JSON object, " +
                "no markdown, no explanation. Judge what the image actually is, " +
                "not what it depicts. real_person is true only for a real living " +
                "human photographed in real life. real_animal is true only for a " +
                "real living animal photographed in real life. Anime, cartoon, " +
                "manga, illustration, painting, digital art, game graphics, CGI, " +
                "sticker, poster, plush toy, figurine, statue, mannequin, " +
                "screenshot, photo of a screen, and document are never real " +
                "living beings: for those, real_person and real_animal must " +
                "both be false. When unsure, answer false. Fields: " +
                "{\"real_person\":true/false,\"real_animal\":true/false," +
                "\"anime\":true/false,\"screenshot\":true/false," +
                "\"illustration\":true/false,\"toy\":true/false," +
                "\"statue\":true/false,\"food\":true/false," +
                "\"landscape\":true/false,\"document\":true/false," +
                "\"aesthetic\":1-10,\"text\":\"visible text, max 120 chars, " +
                "empty if none\",\"keywords\":\"5 comma separated search " +
                "keywords\"}",
            192
        )
        val json = runCatching {
            JSONObject(answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1))
        }.getOrNull() ?: return null
        fun flag(name: String): Boolean = json.optBoolean(name, false)
        val fiction = flag("anime") || flag("illustration") || flag("screenshot") ||
            flag("toy") || flag("statue") || flag("document")
        val verdict = IndexingVerdict(
            realPerson = flag("real_person") && !fiction,
            realAnimal = flag("real_animal") && !fiction,
            anime = flag("anime"),
            screenshot = flag("screenshot"),
            illustration = flag("illustration"),
            toy = flag("toy"),
            statue = flag("statue"),
            food = flag("food"),
            landscape = flag("landscape"),
            document = flag("document"),
            aesthetic = json.optDouble("aesthetic", 5.0).toFloat().coerceIn(1f, 10f),
            text = json.optString("text", "").trim(),
            keywords = json.optString("keywords", "").trim()
        )
        return verdict to embedding
    }

    override fun extractText(source: Bitmap): String {
        val features = visionFeatures(source)
        val raw = generate(
            features,
            "Transcribe all visible text in this image exactly, in reading " +
                "order. Reply with only the transcribed text. If there is no " +
                "visible text, reply with nothing.",
            256
        )
        return if (raw.length >= 4) raw else ""
    }

    override fun close() {
        vision.close()
        embed.close()
        decoder.close()
    }
}

private class QwenBackend(context: Context) : IndexingBackend {
    private val qwen = QwenVl(context)

    override fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        val (verdict, embedding) = qwen.analyze(source) ?: return null
        return IndexingVerdict(
            realPerson = verdict.realPerson,
            realAnimal = verdict.realAnimal,
            anime = verdict.anime,
            screenshot = verdict.screenshot,
            illustration = verdict.illustration,
            toy = verdict.toy,
            statue = verdict.statue,
            food = verdict.food,
            landscape = verdict.landscape,
            document = verdict.document,
            aesthetic = verdict.aesthetic,
            text = verdict.text,
            keywords = verdict.keywords
        ) to embedding
    }

    override fun embedImage(source: Bitmap): FloatArray? = qwen.embedImage(source)

    override fun extractText(source: Bitmap): String = qwen.extractText(source)

    override fun close() {
        qwen.close()
    }
}

class IndexingEngine(context: Context) {
    private val tier: ModelTier = IndexingModel.effectiveTier(context)
        ?: throw IllegalStateException("Indexing model not downloaded")
    private val backend: IndexingBackend = when (tier) {
        ModelTier.LIGHT -> SmolBackend(context, "light", 576, 30, 3)
        ModelTier.BALANCED -> FlorenceBackend(context)
        ModelTier.SMART -> SmolBackend(context, "smart", 960, 32, 5)
        ModelTier.ULTRA -> QwenBackend(context)
    }

    fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? =
        backend.analyze(source)

    fun embedImage(source: Bitmap): FloatArray? = backend.embedImage(source)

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

    fun extractText(source: Bitmap): String = backend.extractText(source)

    fun close() {
        backend.close()
    }
}
