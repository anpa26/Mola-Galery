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
import kotlin.math.exp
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

private data class PromptEntry(val label: String, val prompt: String, val embedding: FloatArray)

private fun loadPrompts(context: Context, asset: String): List<PromptEntry> {
    val bytes = context.assets.open(asset).use { it.readBytes() }
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val magic = ByteArray(4)
    buffer.get(magic)
    require(String(magic, Charsets.US_ASCII) == "MIP1")
    val count = buffer.int
    val dim = buffer.int
    val entries = mutableListOf<PromptEntry>()
    repeat(count) {
        val labelLength = buffer.get().toInt() and 0xFF
        val labelBytes = ByteArray(labelLength)
        buffer.get(labelBytes)
        val promptLength = buffer.short.toInt() and 0xFFFF
        val promptBytes = ByteArray(promptLength)
        buffer.get(promptBytes)
        val embedding = FloatArray(dim)
        buffer.asFloatBuffer().get(embedding)
        buffer.position(buffer.position() + dim * 4)
        entries += PromptEntry(
            String(labelBytes, Charsets.UTF_8),
            String(promptBytes, Charsets.UTF_8),
            embedding
        )
    }
    return entries
}

private interface IndexingBackend {
    fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>?
    fun embedImage(source: Bitmap): FloatArray?
    fun extractText(source: Bitmap): String
    fun close()
}

private class ClipBackend(
    private val context: Context,
    private val tier: ModelTier
) : IndexingBackend {
    private val dir = IndexingModel.file(
        context, if (tier == ModelTier.LIGHT) "light" else "balanced"
    )
    private val session = SafeSession(
        context,
        File(
            dir,
            if (tier == ModelTier.LIGHT) "visual_wfp16.onnx" else "vision_model_q4f16.onnx"
        ).absolutePath
    )
    private val prompts = loadPrompts(
        context,
        if (tier == ModelTier.LIGHT) "indexing_prompts_light.bin"
        else "indexing_prompts_balanced.bin"
    )
    private val size = if (tier == ModelTier.LIGHT) 256 else 224
    private val mean = if (tier == ModelTier.LIGHT) {
        floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
    } else {
        floatArrayOf(0.5f, 0.5f, 0.5f)
    }
    private val std = if (tier == ModelTier.LIGHT) {
        floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)
    } else {
        floatArrayOf(0.5f, 0.5f, 0.5f)
    }
    private val scoreScale = if (tier == ModelTier.LIGHT) 1f else 2.2f
    private val floor = if (tier == ModelTier.LIGHT) 0.15f else 0.11f

    override fun embedImage(source: Bitmap): FloatArray? {
        val pixels = bitmapPixels(
            source, size, size, mean, std,
            centerCropSquare = tier == ModelTier.LIGHT
        )
        val result = session.run {
            mapOf(
                "pixel_values" to floatTensor(
                    pixels, longArrayOf(1, 3, size.toLong(), size.toLong())
                )
            )
        }
        try {
            val output = result[if (tier == ModelTier.LIGHT) 0 else 1] as OnnxTensor
            return normalize(tensorFloats(output))
        } finally {
            result.close()
        }
    }

    override fun analyze(source: Bitmap): Pair<IndexingVerdict, FloatArray>? {
        val embedding = embedImage(source) ?: return null
        val byLabel = mutableMapOf<String, MutableList<Float>>()
        val keywordScores = mutableListOf<Pair<String, Float>>()
        for (entry in prompts) {
            var dot = 0f
            for (i in embedding.indices) dot += embedding[i] * entry.embedding[i]
            if (entry.label == "keyword") {
                keywordScores += entry.prompt to dot
            } else {
                byLabel.getOrPut(entry.label) { mutableListOf() } += dot
            }
        }
        fun classScore(label: String): Float {
            val scores = byLabel[label]?.sortedDescending() ?: return 0f
            val top = scores.take(2)
            return top.average().toFloat() * scoreScale
        }
        val scores = listOf(
            "real_person", "real_animal", "anime", "screenshot", "illustration",
            "toy", "statue", "food", "landscape", "document"
        ).associateWith { classScore(it) }
        val fiction = maxOf(
            scores.getValue("anime"), scores.getValue("illustration"),
            scores.getValue("screenshot"), scores.getValue("toy"),
            scores.getValue("statue"), scores.getValue("document")
        )
        fun fictionFlag(label: String): Boolean {
            val score = scores.getValue(label)
            return score >= floor && score >= max(
                scores.getValue("real_person"), scores.getValue("real_animal")
            ) - 0.01f
        }
        val good = classScore("aesthetic_good")
        val bad = classScore("aesthetic_bad")
        val aesthetic = (5f + (good - bad) * 45f).coerceIn(1f, 10f)
        val keywords = keywordScores.sortedByDescending { it.second }
            .take(5)
            .filter { it.second * scoreScale >= floor * 0.75f }
            .joinToString(" ") { it.first }
        val verdict = IndexingVerdict(
            realPerson = scores.getValue("real_person") >= floor &&
                scores.getValue("real_person") >= fiction - 0.015f,
            realAnimal = scores.getValue("real_animal") >= floor &&
                scores.getValue("real_animal") >= fiction - 0.015f,
            anime = fictionFlag("anime"),
            screenshot = fictionFlag("screenshot"),
            illustration = fictionFlag("illustration"),
            toy = fictionFlag("toy"),
            statue = fictionFlag("statue"),
            food = scores.getValue("food") >= floor &&
                scores.getValue("food") >= fiction - 0.02f,
            landscape = scores.getValue("landscape") >= floor &&
                scores.getValue("landscape") >= fiction - 0.02f,
            document = fictionFlag("document"),
            aesthetic = aesthetic,
            keywords = keywords,
            scoresOverride = scores
        )
        return verdict to embedding
    }

    override fun extractText(source: Bitmap): String = ""

    override fun close() {
        session.close()
    }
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
    private val dir = IndexingModel.file(context, "smart")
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
        val odIds = generate(
            features, "Locate the objects with category name in the image.", 120
        )
        val labels = mutableListOf<String>()
        var current = mutableListOf<Int>()
        for (id in odIds) {
            if (id in 50269..51268) {
                if (current.isNotEmpty()) {
                    labels += tokenizer.decode(current).trim().lowercase()
                    current = mutableListOf()
                }
            } else {
                current += id
            }
        }
        if (current.isNotEmpty()) labels += tokenizer.decode(current).trim().lowercase()
        val text = (caption + " " + labels.joinToString(" ")).lowercase()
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

private class SmolBackend(context: Context) : IndexingBackend {
    private val dir = IndexingModel.file(context, "ultra")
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
        meanPool(visionFeatures(source), 64, 960)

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
        val start = (pre.size + 2) * 960
        System.arraycopy(features, 0, embeds, start, min(features.size, 64 * 960))
        return embeds to ids.size
    }

    private fun emptyPast(): MutableMap<String, Pair<FloatArray, LongArray>> {
        val past = mutableMapOf<String, Pair<FloatArray, LongArray>>()
        for (layer in 0 until 32) {
            for (kind in listOf("key", "value")) {
                past["past_key_values.$layer.$kind"] =
                    FloatArray(0) to longArrayOf(1, 5, 0, 64)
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
                    embeds, longArrayOf(1, sequence.toLong(), 960)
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

    private fun yesNoDiff(features: FloatArray, question: String): Float {
        val (embeds, length) = promptEmbeds(features, question)
        val (logits, _) = decoderStep(embeds, length, length, 0, emptyPast())
        val offset = logits.size - 49280
        return logits[offset + 9230] - logits[offset + 2838]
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
        val embedding = meanPool(features, 64, 960)
        val questions = linkedMapOf(
            "real_person" to "Is there a real living person photographed in this " +
                "image? Anime, cartoon, illustration, plush toy, figurine and " +
                "statue do not count. Answer only Yes or No.",
            "real_animal" to "Is there a real living animal photographed in this " +
                "image? Anime, cartoon, illustration, plush toy and statue do " +
                "not count. Answer only Yes or No.",
            "anime" to "Is this image anime, cartoon or manga artwork? " +
                "Answer only Yes or No.",
            "screenshot" to "Is this image a screenshot of a phone or computer " +
                "screen? Answer only Yes or No.",
            "illustration" to "Is this image a drawing, painting, illustration " +
                "or digital artwork instead of a photograph? Answer only Yes or No.",
            "toy" to "Is there a plush toy, stuffed animal, doll or figurine " +
                "in this image? Answer only Yes or No.",
            "statue" to "Is there a statue, sculpture or mannequin in this " +
                "image? Answer only Yes or No.",
            "food" to "Is there food or drink in this image? Answer only Yes or No.",
            "landscape" to "Is this image mainly a landscape or nature scenery? " +
                "Answer only Yes or No.",
            "document" to "Is this image a document, receipt or page of printed " +
                "text? Answer only Yes or No."
        )
        val diffs = questions.mapValues { yesNoDiff(features, it.value) }
        val scores = diffs.mapValues { (_, diff) ->
            (1f / (1f + exp(-diff / 2f))) * 0.35f
        }
        fun flag(label: String, threshold: Float = 0.5f): Boolean =
            (diffs[label] ?: 0f) > threshold
        val fiction = flag("anime", 1f) || flag("illustration", 1f) ||
            flag("screenshot", 1f) || flag("toy", 1f) || flag("statue", 1f) ||
            flag("document", 1f)
        val caption = generate(
            features, "Describe this image in one sentence.", 48
        )
        val ocr = if (flag("document", 1f) || flag("screenshot", 1f)) {
            val raw = generate(
                features,
                "Transcribe all visible text in this image exactly. " +
                    "Reply with only the text.",
                160
            )
            if (raw.length >= 4) raw else ""
        } else {
            ""
        }
        val aestheticDiff = yesNoDiff(
            features,
            "Is this a beautiful, high-quality, well-composed photograph? " +
                "Answer only Yes or No."
        )
        val verdict = IndexingVerdict(
            realPerson = flag("real_person") && !fiction,
            realAnimal = flag("real_animal") && !fiction,
            anime = flag("anime", 1f),
            screenshot = flag("screenshot", 1f),
            illustration = flag("illustration", 1f),
            toy = flag("toy", 1f),
            statue = flag("statue", 1f),
            food = flag("food"),
            landscape = flag("landscape"),
            document = flag("document", 1f),
            aesthetic = (5f + aestheticDiff).coerceIn(1f, 10f),
            text = ocr,
            keywords = caption,
            scoresOverride = scores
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

class IndexingEngine(context: Context) {
    private val tier: ModelTier = IndexingModel.effectiveTier(context)
        ?: throw IllegalStateException("Indexing model not downloaded")
    private val backend: IndexingBackend = when (tier) {
        ModelTier.LIGHT, ModelTier.BALANCED -> ClipBackend(context, tier)
        ModelTier.SMART -> FlorenceBackend(context)
        ModelTier.ULTRA -> SmolBackend(context)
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
