package id.mola.galery.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import id.mola.galery.data.QrCodeKind
import id.mola.galery.data.QrCodeResult
import id.mola.galery.data.buildPaymentPayload
import id.mola.galery.data.parseQrAmountInput
import id.mola.galery.data.qrCurrencyByCode
import id.mola.galery.data.renderQrBitmap
import id.mola.galery.ui.glass.MolaGlass
import id.mola.galery.ui.glass.liquidGlass
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun QrCodePopup(
    checking: Boolean,
    results: List<QrCodeResult>?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var amounts by remember(results) { mutableStateOf<Map<Int, String>>(emptyMap()) }

    fun copyContent(content: String) {
        val clipboardManager = context.getSystemService(
            Context.CLIPBOARD_SERVICE
        ) as ClipboardManager
        clipboardManager.setPrimaryClip(ClipData.newPlainText("QR Code", content))
        onDismiss()
    }

    fun openPayment(payload: String) {
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                val bitmap = renderQrBitmap(payload) ?: return@withContext null
                val directory = File(context.cacheDir, "qr_payment").apply { mkdirs() }
                val file = File(directory, "payment-qr.png")
                runCatching {
                    FileOutputStream(file).use { output ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                    }
                    FileProvider.getUriForFile(
                        context,
                        context.packageName + ".fileprovider",
                        file
                    )
                }.getOrNull()
            }
            onDismiss()
            if (uri != null) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Payment QR")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(intent, "Open payment QR"))
                }
            }
        }
    }

    fun openResult(result: QrCodeResult, index: Int) {
        when (result.kind) {
            QrCodeKind.PaymentWithAmount -> openPayment(result.content)
            QrCodeKind.PaymentWithoutAmount -> {
                val currency = qrCurrencyByCode(result.currencyCode ?: "IDR")
                    ?: return
                val amount = parseQrAmountInput(amounts[index].orEmpty(), currency) ?: return
                val payload = buildPaymentPayload(result.content, amount, currency) ?: return
                openPayment(payload)
            }
            QrCodeKind.Link, QrCodeKind.Location -> {
                onDismiss()
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(result.content))
                    )
                }
            }
            QrCodeKind.Phone -> {
                onDismiss()
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_DIAL, Uri.parse(result.content))
                    )
                }
            }
            QrCodeKind.Email, QrCodeKind.Sms -> {
                onDismiss()
                val uriText = if (result.kind == QrCodeKind.Sms) {
                    result.content.replaceFirst("smsto:", "sms:", ignoreCase = true)
                        .replaceFirst("sms:", "smsto:", ignoreCase = true)
                } else {
                    result.content
                }
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_SENDTO, Uri.parse(uriText))
                    )
                }
            }
            QrCodeKind.Wifi -> {
                val fields = parseWifiFields(result.content)
                val ssid = fields["S"].orEmpty()
                val password = fields["P"].orEmpty()
                val type = fields["T"].orEmpty()
                var opened = false
                if (Build.VERSION.SDK_INT >= 30 && ssid.isNotBlank()) {
                    val builder = WifiNetworkSuggestion.Builder().setSsid(ssid)
                    if (password.isNotBlank() && !type.equals("nopass", true)) {
                        builder.setWpa2Passphrase(password)
                    }
                    if (fields["H"].equals("true", true)) {
                        builder.setIsHiddenSsid(true)
                    }
                    val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS).apply {
                        putParcelableArrayListExtra(
                            Settings.EXTRA_WIFI_NETWORK_LIST,
                            arrayListOf(builder.build())
                        )
                    }
                    opened = runCatching {
                        context.startActivity(intent)
                        true
                    }.getOrDefault(false)
                }
                if (opened) onDismiss() else copyContent(result.content)
            }
            QrCodeKind.Contact -> {
                val name = vcardValue(result.content, "FN")
                val phone = vcardValue(result.content, "TEL")
                val email = vcardValue(result.content, "EMAIL")
                val intent = Intent(
                    Intent.ACTION_INSERT,
                    ContactsContract.Contacts.CONTENT_URI
                ).apply {
                    if (!name.isNullOrBlank()) {
                        putExtra(ContactsContract.Intents.Insert.NAME, name)
                    }
                    if (!phone.isNullOrBlank()) {
                        putExtra(ContactsContract.Intents.Insert.PHONE, phone)
                    }
                    if (!email.isNullOrBlank()) {
                        putExtra(ContactsContract.Intents.Insert.EMAIL, email)
                    }
                }
                val opened = runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (opened) onDismiss() else copyContent(result.content)
            }
            QrCodeKind.Text -> copyContent(result.content)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onDismiss() }
            .imePadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        val popupProgress = rememberFluidPopupProgress(true)
        Column(
            modifier = Modifier
                .fluidGlassPopup(popupProgress, androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f))
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .liquidGlass(
                    RoundedCornerShape(28.dp),
                    useLens = false,
                    tintAlpha = 0.62f,
                    blurDp = 8f,
                )
                .border(MolaGlass.borderWidth, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(horizontal = 22.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (checking || results.isNullOrEmpty()) {
                Text(
                    text = if (checking) {
                        "Checking for a QR code..."
                    } else {
                        "No QR code found in this photo."
                    },
                    color = Color(0xFFC7C7CC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }
            if (checking || results.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(20.dp))
                GlassPopupButton(
                    label = "Cancel",
                    tintColor = null,
                    modifier = Modifier.fillMaxWidth()
                ) { onDismiss() }
            }
            results.orEmpty().forEachIndexed { index, result ->
                val currency = qrCurrencyByCode(result.currencyCode ?: "IDR")
                    ?: qrCurrencyByCode("IDR")!!
                val amountText = amounts[index].orEmpty()
                val parsedAmount = if (result.kind == QrCodeKind.PaymentWithoutAmount) {
                    parseQrAmountInput(amountText, currency)
                } else {
                    null
                }
                if (index > 0) {
                    Spacer(modifier = Modifier.height(16.dp))
                }
                Text(
                    text = if (result.countryName.isNullOrBlank()) {
                        result.label
                    } else {
                        result.label + " \u00B7 " + result.countryName
                    },
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                val merchantLine = listOfNotNull(
                    result.merchantName?.takeIf { it.isNotBlank() },
                    result.merchantCity?.takeIf { it.isNotBlank() }
                ).joinToString(" \u00B7 ")
                if (merchantLine.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = merchantLine,
                        color = Color(0xFFC7C7CC),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (result.kind == QrCodeKind.PaymentWithAmount &&
                    !result.amountLabel.isNullOrBlank()
                ) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = result.amountLabel,
                        color = Color.White,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (result.kind == QrCodeKind.PaymentWithoutAmount) {
                    if (parsedAmount != null) {
                        val customPayload = remember(
                            result.content,
                            parsedAmount,
                            currency.code
                        ) {
                            buildPaymentPayload(result.content, parsedAmount, currency)
                        }
                        val customQrBitmap by produceState<Bitmap?>(
                            initialValue = null,
                            customPayload
                        ) {
                            value = null
                            if (customPayload != null) {
                                delay(100)
                                value = withContext(Dispatchers.Default) {
                                    renderQrBitmap(customPayload, 512)
                                }
                            }
                        }
                        val previewBitmap = customQrBitmap
                        if (previewBitmap != null) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White)
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.size(196.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.22f),
                                RoundedCornerShape(50)
                            )
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (amountText.isEmpty()) {
                            Text(
                                text = "Amount",
                                color = Color(0xFF8E8E93),
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = amountText,
                            onValueChange = { value ->
                                amounts = amounts + (index to value.filter {
                                    it.isDigit() || it == '.' || it == ','
                                })
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal
                            ),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (amountText.isNotEmpty() && parsedAmount == null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (currency.fractionDigits == 0) {
                                "Enter a whole amount above 0."
                            } else {
                                "Enter an amount above 0 with up to " +
                                    currency.fractionDigits + " decimal places."
                            },
                            color = Color(0xFFFF9F0A),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else if (result.kind != QrCodeKind.PaymentWithAmount) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = friendlyQrContent(result),
                            color = Color.White,
                            fontSize = 14.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassPopupButton(
                        label = "Cancel",
                        tintColor = null,
                        modifier = Modifier.weight(1f)
                    ) { onDismiss() }
                    GlassPopupButton(
                        label = if (result.kind == QrCodeKind.Text) "Copy" else "Open",
                        tintColor = Color(0xFF0055D4),
                        modifier = Modifier.weight(1f),
                        enabled = result.kind != QrCodeKind.PaymentWithoutAmount ||
                            parsedAmount != null
                    ) { openResult(result, index) }
                }
            }
        }
    }
}

private fun friendlyQrContent(result: QrCodeResult): String {
    return when (result.kind) {
        QrCodeKind.Wifi -> {
            val ssid = parseWifiFields(result.content)["S"].orEmpty()
            if (ssid.isBlank()) result.content else "Network: " + ssid
        }
        QrCodeKind.Phone -> result.content.removePrefix("tel:")
        QrCodeKind.Email -> result.content.removePrefix("mailto:")
        QrCodeKind.Contact -> vcardValue(result.content, "FN") ?: result.content
        else -> result.content
    }
}

private fun parseWifiFields(content: String): Map<String, String> {
    val body = content.removePrefix("WIFI:").removePrefix("wifi:")
    val fields = mutableMapOf<String, String>()
    var index = 0
    while (index < body.length) {
        val colon = body.indexOf(':', index)
        if (colon < 0) break
        val key = body.substring(index, colon)
        val value = StringBuilder()
        var cursor = colon + 1
        while (cursor < body.length) {
            val char = body[cursor]
            if (char == '\\' && cursor + 1 < body.length) {
                value.append(body[cursor + 1])
                cursor += 2
            } else if (char == ';') {
                break
            } else {
                value.append(char)
                cursor++
            }
        }
        if (key.length == 1) fields[key.uppercase()] = value.toString()
        index = cursor + 1
    }
    return fields
}

private fun vcardValue(content: String, key: String): String? {
    return content.lineSequence()
        .firstOrNull { line ->
            line.substringBefore(':').substringBefore(';')
                .equals(key, ignoreCase = true)
        }
        ?.substringAfter(':', "")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}
