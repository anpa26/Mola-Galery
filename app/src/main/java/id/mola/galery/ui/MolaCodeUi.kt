package id.mola.galery.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.LiquidSwitch
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberGlassBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val GrayColor: Color get() = AppTheme.secondary
private val BlueColor = Color(0xFF409CFF)

private enum class MolaCodeMode {
    Unlock,
    Create,
    ConfirmCreate,
    CurrentForChange,
    NewForChange,
    ConfirmChange
}

@Composable
fun MolaCodeLockScreen(
    title: String,
    message: String,
    onUnlocked: () -> Unit,
    onCancel: (() -> Unit)? = null
) {
    MolaCodePad(
        initialMode = MolaCodeMode.Unlock,
        title = title,
        message = message,
        onDone = onUnlocked,
        onCancel = onCancel
    )
}

@Composable
private fun MolaCodePad(
    initialMode: MolaCodeMode,
    title: String,
    message: String,
    onDone: () -> Unit,
    onCancel: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(initialMode) }
    var entered by remember { mutableStateOf("") }
    var firstCode by remember { mutableStateOf("") }
    var currentCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val backdrop = rememberGlassBackdrop()

    fun heading(): String = when (mode) {
        MolaCodeMode.Unlock -> title
        MolaCodeMode.Create -> "Create Mola Code"
        MolaCodeMode.ConfirmCreate -> "Confirm Mola Code"
        MolaCodeMode.CurrentForChange -> "Enter Current Code"
        MolaCodeMode.NewForChange -> "Enter New Code"
        MolaCodeMode.ConfirmChange -> "Confirm New Code"
    }

    fun detail(): String = when (mode) {
        MolaCodeMode.Unlock -> message
        MolaCodeMode.Create, MolaCodeMode.NewForChange ->
            "Choose a 4 to 6 digit code. Tap Done when finished."
        MolaCodeMode.ConfirmCreate, MolaCodeMode.ConfirmChange ->
            "Enter the same code again."
        MolaCodeMode.CurrentForChange -> "Enter your current Mola Code."
    }

    fun submit() {
        if (busy || entered.length !in 4..6) return
        val code = entered
        when (mode) {
            MolaCodeMode.Create -> {
                firstCode = code
                entered = ""
                error = null
                mode = MolaCodeMode.ConfirmCreate
            }
            MolaCodeMode.NewForChange -> {
                firstCode = code
                entered = ""
                error = null
                mode = MolaCodeMode.ConfirmChange
            }
            MolaCodeMode.ConfirmCreate -> {
                if (code != firstCode) {
                    entered = ""
                    error = "Codes do not match. Try again."
                    return
                }
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        MolaCode.createCode(context, code)
                    }
                    busy = false
                    if (ok) onDone() else error = "Could not create Mola Code."
                }
            }
            MolaCodeMode.ConfirmChange -> {
                if (code != firstCode) {
                    entered = ""
                    error = "Codes do not match. Try again."
                    return
                }
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        MolaCode.changeCode(context, currentCode, code)
                    }
                    busy = false
                    if (ok) onDone() else error = "Could not change Mola Code."
                }
            }
            MolaCodeMode.Unlock, MolaCodeMode.CurrentForChange -> {
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        MolaCode.verifyCode(context, code)
                    }
                    busy = false
                    if (!ok) {
                        entered = ""
                        error = "Incorrect code. Try again."
                    } else if (mode == MolaCodeMode.CurrentForChange) {
                        currentCode = code
                        entered = ""
                        error = null
                        mode = MolaCodeMode.NewForChange
                    } else {
                        onDone()
                    }
                }
            }
        }
    }

    fun pressDigit(digit: String) {
        if (busy || entered.length >= 6) return
        error = null
        entered += digit
        if (entered.length == 6) submit()
    }

    BackHandler(enabled = onCancel != null) { onCancel?.invoke() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppTheme.bg)
            .glassSource(backdrop)
    )
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(32.dp))
                    .liquidGlass(RoundedCornerShape(32.dp), useLens = false, tintAlpha = 0.42f, blurDp = 18f)
                    .border(0.5.dp, AppTheme.overlay.copy(alpha = 0.22f), RoundedCornerShape(32.dp))
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = heading(),
                    color = AppTheme.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = error ?: detail(),
                    color = if (error != null) Color(0xFFFF453A) else GrayColor,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(6) { index ->
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(
                                    if (index < entered.length) AppTheme.text
                                    else AppTheme.overlay.copy(alpha = 0.22f)
                                )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("Cancel", "0", "Delete")
                )
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        row.forEach { label ->
                            val isAction = label.length > 1
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .liquidGlass(CircleShape, tintAlpha = 0.16f, blurDp = 2f)
                                    .border(0.5.dp, AppTheme.overlay.copy(alpha = 0.20f), CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        enabled = !busy && (label != "Cancel" || onCancel != null)
                                    ) {
                                        when (label) {
                                            "Cancel" -> onCancel?.invoke()
                                            "Delete" -> {
                                                error = null
                                                entered = entered.dropLast(1)
                                            }
                                            else -> pressDigit(label)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when (label) {
                                        "Delete" -> "⌫"
                                        else -> label
                                    },
                                    color = if (label == "Cancel" && onCancel == null) {
                                        GrayColor.copy(alpha = 0.35f)
                                    } else {
                                        AppTheme.text
                                    },
                                    fontSize = if (isAction) 14.sp else 28.sp,
                                    fontWeight = if (isAction) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(50))
                        .liquidGlass(
                            RoundedCornerShape(50),
                            tintAlpha = if (entered.length in 4..6 && !busy) 0.72f else 0.20f,
                            tintColor = BlueColor,
                            blurDp = 2f
                        )
                        .border(0.5.dp, AppTheme.overlay.copy(alpha = 0.25f), RoundedCornerShape(50))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = entered.length in 4..6 && !busy
                        ) { submit() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (busy) "Checking..." else "Done",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun MolaCodeSettings() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE)
    }
    var hasCode by remember { mutableStateOf(MolaCode.hasCode(context)) }
    var appLock by remember { mutableStateOf(prefs.getBoolean("mola_code_app", false)) }
    var hiddenLock by remember { mutableStateOf(prefs.getBoolean("mola_code_hidden", false)) }
    var trashLock by remember { mutableStateOf(prefs.getBoolean("mola_code_trash", false)) }
    var encrypt by remember { mutableStateOf(prefs.getBoolean("mola_code_encrypt", true)) }
    var padMode by remember { mutableStateOf<MolaCodeMode?>(null) }
    var pendingSwitch by remember { mutableStateOf<String?>(null) }

    fun setSwitch(key: String, value: Boolean) {
        when (key) {
            "mola_code_app" -> appLock = value
            "mola_code_hidden" -> hiddenLock = value
            "mola_code_trash" -> trashLock = value
            "mola_code_encrypt" -> encrypt = value
        }
        prefs.edit().putBoolean(key, value).apply()
    }

    fun toggle(key: String, value: Boolean) {
        if (value && !hasCode) {
            pendingSwitch = key
            padMode = MolaCodeMode.Create
        } else {
            setSwitch(key, value)
        }
    }

    Text(
        text = "Mola Code",
        color = GrayColor,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AppTheme.card)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    padMode = if (hasCode) {
                        MolaCodeMode.CurrentForChange
                    } else {
                        MolaCodeMode.Create
                    }
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (hasCode) "Change Mola Code" else "Create Mola Code",
                    color = AppTheme.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (hasCode) "Code is set on this device" else "No code is set yet",
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
            Text(text = "›", color = GrayColor, fontSize = 24.sp)
        }
        WallpaperDivider()
        MolaCodeSwitchRow("Require Code at App Start", appLock) {
            toggle("mola_code_app", it)
        }
        WallpaperDivider()
        MolaCodeSwitchRow("Require Code for Hidden", hiddenLock) {
            toggle("mola_code_hidden", it)
        }
        WallpaperDivider()
        MolaCodeSwitchRow("Require Code for Recently Deleted", trashLock) {
            toggle("mola_code_trash", it)
        }
        WallpaperDivider()
        MolaCodeSwitchRow("Encrypt Hidden & Deleted", encrypt) {
            toggle("mola_code_encrypt", it)
        }
    }
    Text(
        text = "Newly hidden or deleted files are encrypted with AES-256-GCM using a random vault key wrapped by your Mola Code. Only someone with the code can open, restore, or unhide them. Files hidden or deleted before this was turned on are not changed. If you forget the code, encrypted files cannot be recovered.",
        color = GrayColor,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
    )

    val activePad = padMode
    if (activePad != null) {
        Dialog(
            onDismissRequest = {
                pendingSwitch = null
                padMode = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            MolaCodePad(
                initialMode = activePad,
                title = "Mola Code",
                message = "Enter your Mola Code.",
                onDone = {
                    hasCode = MolaCode.hasCode(context)
                    pendingSwitch?.let { setSwitch(it, true) }
                    pendingSwitch = null
                    padMode = null
                },
                onCancel = {
                    pendingSwitch = null
                    padMode = null
                }
            )
        }
    }
}

@Composable
private fun MolaCodeSwitchRow(
    name: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            color = AppTheme.text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        LiquidSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
