package id.mola.galery.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import com.google.zxing.qrcode.QRCodeWriter
import java.math.BigDecimal
import java.util.Currency
import java.util.Locale
import id.mola.galery.model.MediaItem

enum class QrCodeKind {
    PaymentWithAmount,
    PaymentWithoutAmount,
    Link,
    Wifi,
    Phone,
    Email,
    Sms,
    Location,
    Contact,
    Text
}

data class QrCodeResult(
    val content: String,
    val label: String,
    val merchantName: String? = null,
    val kind: QrCodeKind = QrCodeKind.Text,
    val amountLabel: String? = null,
    val currencyCode: String? = null,
    val countryName: String? = null,
    val merchantCity: String? = null
)

data class QrCurrency(
    val code: String,
    val numericCode: String,
    val fractionDigits: Int,
    val displayName: String
)

fun qrCurrencies(): List<QrCurrency> {
    return Currency.getAvailableCurrencies()
        .filter { it.numericCode > 0 && it.defaultFractionDigits >= 0 }
        .map {
            QrCurrency(
                code = it.currencyCode,
                numericCode = it.numericCode.toString().padStart(3, '0'),
                fractionDigits = it.defaultFractionDigits,
                displayName = it.getDisplayName(Locale.ENGLISH)
            )
        }
        .distinctBy { it.code }
        .sortedBy { it.code }
}

fun qrCurrencyByCode(code: String?): QrCurrency? {
    if (code.isNullOrBlank()) return null
    return qrCurrencies().firstOrNull { it.code.equals(code, ignoreCase = true) }
}

fun parseQrAmountInput(text: String, currency: QrCurrency): BigDecimal? {
    var clean = text.trim().replace(" ", "")
    if (clean.isEmpty()) return null
    val hasDot = clean.contains('.')
    val hasComma = clean.contains(',')
    clean = when {
        hasDot && hasComma -> {
            if (clean.lastIndexOf(',') > clean.lastIndexOf('.')) {
                clean.replace(".", "").replace(',', '.')
            } else {
                clean.replace(",", "")
            }
        }
        hasComma -> clean.replace(',', '.')
        hasDot && currency.fractionDigits == 0 -> clean.replace(".", "")
        else -> clean
    }
    if (!clean.matches(Regex("[0-9]+(\\.[0-9]+)?"))) return null
    val value = clean.toBigDecimalOrNull() ?: return null
    if (value <= BigDecimal.ZERO) return null
    val fraction = clean.substringAfter('.', "")
    if (fraction.length > currency.fractionDigits) return null
    return value
}

fun formatQrAmount(value: BigDecimal, currency: QrCurrency): String {
    val scaled = value.setScale(currency.fractionDigits)
    val plain = scaled.toPlainString()
    val parts = plain.split(".")
    val grouped = parts[0].reversed().chunked(3).joinToString(".").reversed()
    val number = if (parts.size > 1 && parts[1].trimEnd('0').isNotEmpty()) {
        grouped + "," + parts[1].trimEnd('0')
    } else {
        grouped
    }
    return if (currency.code == "IDR") "Rp" + number else currency.code + " " + number
}

fun buildPaymentPayload(
    content: String,
    amount: BigDecimal,
    currency: QrCurrency
): String? {
    val fields = parseTlvOrdered(content) ?: return null
    if (parseEmvcoPayload(content) == null) return null
    val updated = linkedMapOf<String, String>()
    for ((tag, value) in fields) {
        if (tag != "63") updated[tag] = value
    }
    updated["01"] = "12"
    updated["53"] = currency.numericCode
    updated["54"] = amount.setScale(currency.fractionDigits).toPlainString()
    val body = updated.entries
        .sortedBy { it.key.toIntOrNull() ?: 99 }
        .joinToString("") { (tag, value) ->
            tag + value.length.toString().padStart(2, '0') + value
        }
    val crcInput = body + "6304"
    val crc = crc16Ccitt(crcInput).toString(16).uppercase().padStart(4, '0')
    return crcInput + crc
}

fun renderQrBitmap(payload: String, sizePx: Int = 1024): Bitmap? {
    return runCatching {
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap.setPixel(
                    x, y,
                    if (matrix.get(x, y)) android.graphics.Color.BLACK
                    else android.graphics.Color.WHITE
                )
            }
        }
        bitmap
    }.getOrNull()
}

fun checkQrCodes(context: Context, item: MediaItem): List<QrCodeResult> {
    var previousMaxDimension = 0
    for (maxDimension in listOf(1024, 2048, 3072)) {
        val bitmap = decodeSampledBitmap(context, item, maxDimension) ?: return emptyList()
        try {
            val decodedMaxDimension = maxOf(bitmap.width, bitmap.height)
            if (decodedMaxDimension == previousMaxDimension) return emptyList()
            previousMaxDimension = decodedMaxDimension
            val contents = decodeQrBitmap(bitmap)
            if (contents.isNotEmpty()) return contents.map { describeQrCode(it) }
        } finally {
            bitmap.recycle()
        }
    }
    return emptyList()
}

private fun decodeQrBitmap(bitmap: Bitmap): List<String> {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0 || bitmap.isRecycled) return emptyList()
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val source = RGBLuminanceSource(width, height, pixels)
    val binary = BinaryBitmap(HybridBinarizer(source))
    val fast = decodeBinary(binary, tryHarder = false)
    if (fast.isNotEmpty()) return fast
    return decodeBinary(binary, tryHarder = true)
}

private fun decodeBinary(binary: BinaryBitmap, tryHarder: Boolean): List<String> {
    val hints = if (tryHarder) {
        mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true
        )
    } else {
        mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
    }
    val multiple = runCatching {
        QRCodeMultiReader().decodeMultiple(binary, hints)
            .map { it.text }
            .filter { it.isNotBlank() }
            .distinct()
    }.getOrDefault(emptyList())
    if (multiple.isNotEmpty() || !tryHarder) return multiple
    val single = runCatching {
        MultiFormatReader().decode(binary, hints).text
    }.getOrNull()
    return if (single.isNullOrBlank()) emptyList() else listOf(single)
}

private fun decodeSampledBitmap(
    context: Context,
    item: MediaItem,
    maxDimension: Int
): Bitmap? {
    val resolver = context.contentResolver
    var sourceWidth = item.widthPx
    var sourceHeight = item.heightPx
    if (sourceWidth <= 0 || sourceHeight <= 0) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            resolver.openInputStream(item.uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
        }
        sourceWidth = bounds.outWidth
        sourceHeight = bounds.outHeight
    }
    if (sourceWidth <= 0 || sourceHeight <= 0) return null
    var sample = 1
    while (maxOf(sourceWidth, sourceHeight) / sample > maxDimension) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    val decoded = runCatching {
        resolver.openInputStream(item.uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }.getOrNull() ?: return null
    val lowerName = item.name.lowercase()
    val mayHaveExif = lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
        lowerName.endsWith(".heic") || lowerName.endsWith(".heif")
    if (!mayHaveExif) return decoded
    val orientation = runCatching {
        resolver.openInputStream(item.uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        else -> return decoded
    }
    val rotated = runCatching {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    }.getOrNull() ?: return decoded
    if (rotated !== decoded) decoded.recycle()
    return rotated
}

private fun describeQrCode(content: String): QrCodeResult {
    val emvco = parseEmvcoPayload(content)
    if (emvco != null) {
        val amount = emvco["54"]
        val currency = emvco["53"]
        val merchantName = emvco["59"]?.takeIf { it.isNotBlank() }
        val merchantCity = emvco["60"]?.takeIf { it.isNotBlank() }
        val scheme = detectPaymentScheme(emvco)
        val countryCode = emvco["58"]?.trim()?.uppercase()
            ?.takeIf { it.length == 2 && it.all { char -> char.isLetter() } }
            ?: scheme?.countryCode
        val formattedAmount = amount?.let {
            formatPaymentAmount(it, currency, scheme?.label == "QRIS")
        }
        val qrCurrency = qrCurrencies().firstOrNull { it.numericCode == currency }
            ?: countryCode?.let { currencyForCountry(it) }
            ?: qrCurrencyByCode("IDR")
        return QrCodeResult(
            content = content,
            label = scheme?.label ?: "Payment QR",
            merchantName = merchantName,
            kind = if (amount.isNullOrBlank()) {
                QrCodeKind.PaymentWithoutAmount
            } else {
                QrCodeKind.PaymentWithAmount
            },
            amountLabel = formattedAmount,
            currencyCode = qrCurrency?.code,
            countryName = countryCode?.let { countryDisplayName(it) },
            merchantCity = merchantCity
        )
    }
    val kind = when {
        content.startsWith("http://", true) ||
            content.startsWith("https://", true) -> QrCodeKind.Link
        content.startsWith("WIFI:", true) -> QrCodeKind.Wifi
        content.startsWith("BEGIN:VCARD", true) -> QrCodeKind.Contact
        content.startsWith("mailto:", true) -> QrCodeKind.Email
        content.startsWith("tel:", true) -> QrCodeKind.Phone
        content.startsWith("sms:", true) ||
            content.startsWith("smsto:", true) -> QrCodeKind.Sms
        content.startsWith("geo:", true) -> QrCodeKind.Location
        else -> QrCodeKind.Text
    }
    val label = when (kind) {
        QrCodeKind.Link -> "Link"
        QrCodeKind.Wifi -> "Wi-Fi"
        QrCodeKind.Contact -> "Contact"
        QrCodeKind.Email -> "Email"
        QrCodeKind.Phone -> "Phone"
        QrCodeKind.Sms -> "SMS"
        QrCodeKind.Location -> "Location"
        else -> "Text"
    }
    val contactCountry = if (kind == QrCodeKind.Contact) {
        contactCountryName(content)
    } else {
        null
    }
    return QrCodeResult(content, label, kind = kind, countryName = contactCountry)
}

private data class PaymentScheme(
    val label: String,
    val countryCode: String
)

private fun detectPaymentScheme(fields: Map<String, String>): PaymentScheme? {
    val guis = mutableListOf<String>()
    for ((tag, value) in fields) {
        val tagNumber = tag.toIntOrNull() ?: continue
        if (tagNumber !in 26..51) continue
        val subFields = parseTlv(value) ?: continue
        subFields["00"]?.trim()?.uppercase()?.let { guis.add(it) }
    }
    for (gui in guis) {
        val scheme = when {
            gui == "ID.CO.QRIS.WWW" || gui.contains("QRIS") ->
                PaymentScheme("QRIS", "ID")
            gui.contains("DUITNOW") -> PaymentScheme("DuitNow", "MY")
            gui.contains("PROMPTPAY") || gui == "A000000677010111" ||
                gui == "A000000677010112" -> PaymentScheme("PromptPay", "TH")
            gui.contains("PAYNOW") -> PaymentScheme("PayNow", "SG")
            gui.contains("VIETQR") || gui == "A000000727" ->
                PaymentScheme("VietQR", "VN")
            gui.contains("KHQR") -> PaymentScheme("KHQR", "KH")
            gui.contains("QRPH") || gui.contains("PH.PAYMENTS") ||
                gui.contains("PAYMENTS.PH") -> PaymentScheme("QR Ph", "PH")
            else -> null
        }
        if (scheme != null) return scheme
    }
    return null
}

private fun countryDisplayName(countryCode: String): String? {
    val name = Locale.Builder().setRegion(countryCode).build()
        .getDisplayCountry(Locale.ENGLISH)
    return name.takeIf { it.isNotBlank() && !it.equals(countryCode, true) }
        ?: countryCode
}

private fun currencyForCountry(countryCode: String): QrCurrency? {
    val code = runCatching {
        Currency.getInstance(
            Locale.Builder().setRegion(countryCode).build()
        ).currencyCode
    }.getOrNull() ?: return null
    return qrCurrencyByCode(code)
}

private fun contactCountryName(content: String): String? {
    val address = content.lineSequence()
        .firstOrNull { line ->
            line.substringBefore(':').substringBefore(';')
                .equals("ADR", ignoreCase = true)
        }
        ?.substringAfter(':', "")
        ?.trim()
        ?: return null
    val country = address.split(';').lastOrNull()?.trim()
        ?.takeIf { it.isNotBlank() } ?: return null
    return if (country.length == 2 && country.all { it.isLetter() }) {
        countryDisplayName(country.uppercase())
    } else {
        country
    }
}

private fun parseEmvcoPayload(payload: String): Map<String, String>? {
    val fields = parseTlv(payload) ?: return null
    if (fields["00"] != "01") return null
    val crc = fields["63"] ?: return null
    if (crc.length != 4 || payload.length < 8) return null
    val crcInput = payload.dropLast(4)
    if (!crcInput.endsWith("6304")) return null
    val expected = crc16Ccitt(crcInput).toString(16).uppercase().padStart(4, '0')
    if (crc.uppercase() != expected) return null
    return fields
}

private fun parseTlvOrdered(payload: String): List<Pair<String, String>>? {
    if (payload.length < 8) return null
    val fields = mutableListOf<Pair<String, String>>()
    var index = 0
    while (index < payload.length) {
        if (index + 4 > payload.length) return null
        val tag = payload.substring(index, index + 2)
        val lengthText = payload.substring(index + 2, index + 4)
        if (!tag.all { it.isDigit() } || !lengthText.all { it.isDigit() }) {
            return null
        }
        val length = lengthText.toInt()
        val valueStart = index + 4
        val valueEnd = valueStart + length
        if (valueEnd > payload.length) return null
        fields.add(tag to payload.substring(valueStart, valueEnd))
        index = valueEnd
    }
    return if (index == payload.length) fields else null
}

private fun parseTlv(payload: String): Map<String, String>? {
    if (payload.length < 8) return null
    val fields = mutableMapOf<String, String>()
    var index = 0
    while (index < payload.length) {
        if (index + 4 > payload.length) return null
        val tag = payload.substring(index, index + 2)
        val lengthText = payload.substring(index + 2, index + 4)
        if (!tag.all { it.isDigit() } || !lengthText.all { it.isDigit() }) {
            return null
        }
        val length = lengthText.toInt()
        val valueStart = index + 4
        val valueEnd = valueStart + length
        if (valueEnd > payload.length) return null
        fields[tag] = payload.substring(valueStart, valueEnd)
        index = valueEnd
    }
    return if (index == payload.length) fields else null
}

private fun formatPaymentAmount(
    amount: String,
    currency: String?,
    assumeRupiah: Boolean
): String? {
    val value = amount.toBigDecimalOrNull() ?: return null
    val plain = value.stripTrailingZeros().toPlainString()
    val parts = plain.split(".")
    val whole = parts[0].removePrefix("-")
    val grouped = whole.reversed().chunked(3).joinToString(".").reversed()
    val fraction = parts.getOrNull(1)?.trimEnd('0').orEmpty()
    val number = buildString {
        if (plain.startsWith("-")) append("-")
        append(grouped)
        if (fraction.isNotEmpty()) {
            append(",")
            append(fraction)
        }
    }
    val code = qrCurrencies().firstOrNull { it.numericCode == currency }?.code
    return when {
        code == "IDR" -> "Rp" + number
        code != null -> code + " " + number
        currency == null && assumeRupiah -> "Rp" + number
        else -> number
    }
}

private fun crc16Ccitt(input: String): Int {
    var crc = 0xFFFF
    for (byte in input.toByteArray(Charsets.UTF_8)) {
        crc = crc xor ((byte.toInt() and 0xFF) shl 8)
        repeat(8) {
            crc = if (crc and 0x8000 != 0) {
                (crc shl 1) xor 0x1021
            } else {
                crc shl 1
            }
            crc = crc and 0xFFFF
        }
    }
    return crc
}
