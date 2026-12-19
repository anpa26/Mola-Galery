package id.mola.galery.ui

import android.app.Activity
import android.content.ContextWrapper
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import id.mola.galery.data.MolaAdvanceSecurity
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.data.MolaVault
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.LiquidSwitch
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberGlassBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val GrayColor: Color get() = AppTheme.secondary

private enum class MolaCodeMode {
    Unlock,
    Create,
    ConfirmCreate,
    CurrentForChange,
    NewForChange,
    ConfirmChange,
    Remove,
    DecryptAll,
    DecryptHidden,
    DecryptTrash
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
    val view = LocalView.current
    SideEffect {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        if (dialogWindow != null) {
            MolaAdvanceSecurity.apply(context, dialogWindow)
        }
    }
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(initialMode) }
    var entered by remember { mutableStateOf("") }
    var firstCode by remember { mutableStateOf("") }
    var currentCode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val backdrop = rememberGlassBackdrop()
    val darkAppearance = AppTheme.appearanceDark
    val backgroundColor = if (darkAppearance) Color.Black else Color(0xFFF2F2F7)
    val textColor = if (darkAppearance) Color.White else Color(0xFF111114)
    val secondaryColor = if (darkAppearance) Color(0xFFC7C7CC) else Color(0xFF5A5A60)
    val overlayColor = if (darkAppearance) Color.White else Color.Black

    DisposableEffect(darkAppearance) {
        var activityContext: android.content.Context? = context
        while (activityContext is ContextWrapper && activityContext !is Activity) {
            activityContext = activityContext.baseContext
        }
        val window = (activityContext as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.isAppearanceLightStatusBars = !darkAppearance
        controller?.isAppearanceLightNavigationBars = !darkAppearance
        onDispose {
            controller?.isAppearanceLightStatusBars = !AppTheme.dark
            controller?.isAppearanceLightNavigationBars = !AppTheme.dark
        }
    }

    fun heading(): String = when (mode) {
        MolaCodeMode.Unlock -> title
        MolaCodeMode.Create -> "Create Mola Code"
        MolaCodeMode.ConfirmCreate -> "Confirm Mola Code"
        MolaCodeMode.CurrentForChange -> "Enter Current Code"
        MolaCodeMode.NewForChange -> "Enter New Code"
        MolaCodeMode.ConfirmChange -> "Confirm New Code"
        MolaCodeMode.Remove -> "Remove Mola Code"
        MolaCodeMode.DecryptAll,
        MolaCodeMode.DecryptHidden,
        MolaCodeMode.DecryptTrash -> "Enter Mola Code"
    }

    fun detail(): String = when (mode) {
        MolaCodeMode.Unlock -> message
        MolaCodeMode.Create, MolaCodeMode.NewForChange ->
            "Your Mola Code is required\nto use some features."
        MolaCodeMode.ConfirmCreate, MolaCodeMode.ConfirmChange ->
            "Enter the same code again."
        MolaCodeMode.CurrentForChange -> "Enter your current Mola Code."
        MolaCodeMode.Remove ->
            "Enter your Mola Code to remove it.\nEncrypted files will be decrypted."
        MolaCodeMode.DecryptAll,
        MolaCodeMode.DecryptHidden,
        MolaCodeMode.DecryptTrash ->
            "Enter your Mola Code.\nEncrypted files will be decrypted."
    }

    fun submit() {
        val complete = when (mode) {
            MolaCodeMode.Create,
            MolaCodeMode.ConfirmCreate,
            MolaCodeMode.NewForChange,
            MolaCodeMode.ConfirmChange -> entered.length == 6
            else -> entered.length in 4..6
        }
        if (busy || !complete) return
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
            MolaCodeMode.Remove,
            MolaCodeMode.DecryptAll,
            MolaCodeMode.DecryptHidden,
            MolaCodeMode.DecryptTrash -> {
                val actionMode = mode
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        when (actionMode) {
                            MolaCodeMode.Remove -> MolaCode.removeCode(context, code)
                            MolaCodeMode.DecryptAll ->
                                MolaCode.verifyCode(context, code) &&
                                    MolaVault.decryptAllToNormal(context)
                            MolaCodeMode.DecryptHidden ->
                                MolaCode.verifyCode(context, code) &&
                                    MolaVault.decryptKindToNormal(context, "hidden")
                            else ->
                                MolaCode.verifyCode(context, code) &&
                                    MolaVault.decryptKindToNormal(context, "trash")
                        }
                    }
                    busy = false
                    if (ok) {
                        onDone()
                    } else {
                        entered = ""
                        error = "Incorrect code or decryption failed. Try again."
                    }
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

    LaunchedEffect(entered, mode, busy) {
        if (!busy &&
            mode !in listOf(
                MolaCodeMode.Create,
                MolaCodeMode.ConfirmCreate,
                MolaCodeMode.NewForChange,
                MolaCodeMode.ConfirmChange
            ) &&
            entered.length in 4..5
        ) {
            delay(900)
            submit()
        }
    }

    BackHandler(enabled = onCancel != null) { onCancel?.invoke() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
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
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = heading(),
                    color = textColor,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = error ?: detail(),
                    color = if (error != null) Color(0xFFFF453A) else secondaryColor,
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
                                    if (index < entered.length) textColor
                                    else overlayColor.copy(alpha = 0.22f)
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
                                    .liquidGlass(CircleShape, light = !darkAppearance, tintAlpha = 0.16f, blurDp = 2f)
                                    .border(0.5.dp, overlayColor.copy(alpha = 0.20f), CircleShape)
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
                                        secondaryColor.copy(alpha = 0.35f)
                                    } else {
                                        textColor
                                    },
                                    fontSize = if (isAction) 14.sp else 28.sp,
                                    fontWeight = if (isAction) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }
    }
}

private fun autoLockLabel(seconds: Int): String = when {
    seconds < 0 -> "Never"
    seconds == 0 -> "Immediately"
    seconds < 60 -> "$seconds seconds"
    seconds == 60 -> "1 minute"
    else -> "${seconds / 60} minutes"
}

@Composable
fun MolaCodeSettings() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("mola", android.content.Context.MODE_PRIVATE)
    }
    var hasCode by remember { mutableStateOf(MolaCode.hasCode(context)) }
    var appLock by remember {
        mutableStateOf(hasCode && prefs.getBoolean("mola_code_app", false))
    }
    var hiddenLock by remember {
        mutableStateOf(hasCode && prefs.getBoolean("mola_code_hidden", false))
    }
    var trashLock by remember {
        mutableStateOf(hasCode && prefs.getBoolean("mola_code_trash", false))
    }
    var encrypt by remember {
        mutableStateOf(hasCode && prefs.getBoolean("mola_code_encrypt", true))
    }
    var autoLockSeconds by remember {
        mutableStateOf(MolaCode.autoLockSeconds(context))
    }
    var autoLockPickerOpen by remember { mutableStateOf(false) }
    var padMode by remember { mutableStateOf<MolaCodeMode?>(null) }

    LaunchedEffect(hasCode) {
        if (!hasCode) {
            appLock = false
            hiddenLock = false
            trashLock = false
            encrypt = false
            autoLockSeconds = 0
            prefs.edit()
                .putBoolean("mola_code_app", false)
                .putBoolean("mola_code_hidden", false)
                .putBoolean("mola_code_trash", false)
                .putBoolean("mola_code_encrypt", false)
                .putInt("mola_code_auto_lock_seconds", 0)
                .apply()
        }
    }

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
        if (!hasCode) return
        if (!value && MolaVault.hasEncryptedEntries(context)) {
            padMode = when (key) {
                "mola_code_encrypt" -> MolaCodeMode.DecryptAll
                "mola_code_hidden" -> MolaCodeMode.DecryptHidden
                "mola_code_trash" -> MolaCodeMode.DecryptTrash
                else -> null
            }
            if (padMode != null) return
        }
        setSwitch(key, value)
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
        MolaCodeSwitchRow("Require Code at App Start", appLock, hasCode) {
            toggle("mola_code_app", it)
        }
        WallpaperDivider()
        MolaCodeSwitchRow("Require Code for Hidden", hiddenLock, hasCode) {
            toggle("mola_code_hidden", it)
        }
        WallpaperDivider()
        MolaCodeSwitchRow("Require Code for Recently Deleted", trashLock, hasCode) {
            toggle("mola_code_trash", it)
        }
        WallpaperDivider()
        MolaCodeSwitchRow("Encrypt Hidden & Deleted", encrypt, hasCode) {
            toggle("mola_code_encrypt", it)
        }
        WallpaperDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = hasCode
                ) {
                    autoLockPickerOpen = true
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto Lock",
                    color = AppTheme.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Lock Mola Code after leaving Mola",
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
            Text(
                text = autoLockLabel(autoLockSeconds),
                color = GrayColor,
                fontSize = 15.sp
            )
            Text(text = " ›", color = GrayColor, fontSize = 24.sp)
        }
        if (hasCode) {
            WallpaperDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        padMode = MolaCodeMode.Remove
                    }
                    .padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Remove Mola Code",
                    color = Color(0xFFFF453A),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(text = "›", color = GrayColor, fontSize = 24.sp)
            }
        }
    }
    Text(
        text = "Only someone who knows the Mola Code can access encrypted files.",
        color = GrayColor,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
    )

    if (autoLockPickerOpen) {
        Dialog(
            onDismissRequest = { autoLockPickerOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 28.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppTheme.card)
                    .padding(vertical = 10.dp)
            ) {
                Text(
                    text = "Auto Lock",
                    color = AppTheme.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
                for (seconds in listOf(0, 5, 15, 30, 60, 300, 900, -1)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                autoLockSeconds = seconds
                                MolaCode.setAutoLockSeconds(context, seconds)
                                autoLockPickerOpen = false
                            }
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = autoLockLabel(seconds),
                            color = AppTheme.text,
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (seconds == autoLockSeconds) {
                            Text(
                                text = "✓",
                                color = Color(0xFF409CFF),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    val activePad = padMode
    if (activePad != null) {
        Dialog(
            onDismissRequest = {
                padMode = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            MolaCodePad(
                initialMode = activePad,
                title = "Mola Code",
                message = "Enter your Mola Code.",
                onDone = {
                    when (activePad) {
                        MolaCodeMode.DecryptAll -> setSwitch("mola_code_encrypt", false)
                        MolaCodeMode.DecryptHidden -> setSwitch("mola_code_hidden", false)
                        MolaCodeMode.DecryptTrash -> setSwitch("mola_code_trash", false)
                        else -> Unit
                    }
                    hasCode = MolaCode.hasCode(context)
                    if (hasCode) {
                        appLock = prefs.getBoolean("mola_code_app", false)
                        hiddenLock = prefs.getBoolean("mola_code_hidden", false)
                        trashLock = prefs.getBoolean("mola_code_trash", false)
                        encrypt = prefs.getBoolean("mola_code_encrypt", true)
                    }
                    padMode = null
                },
                onCancel = {
                    padMode = null
                }
            )
        }
    }
}

@Composable
fun MolaAdvanceSecuritySettings() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(MolaAdvanceSecurity.enabled(context)) }
    var codePrompt by remember { mutableStateOf(false) }
    fun setEnabled(value: Boolean) {
        enabled = value
        MolaAdvanceSecurity.setEnabled(context, value)
        var activityContext: android.content.Context? = context
        while (activityContext is ContextWrapper && activityContext !is Activity) {
            activityContext = activityContext.baseContext
        }
        MolaAdvanceSecurity.apply((activityContext as? Activity)?.window, value)
    }
    Text(
        text = "Mola Advance Security",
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
        key(enabled, codePrompt) {
            MolaCodeSwitchRow("Block Screenshots & Recording", enabled, true) { value ->
                if (!value && MolaCode.hasCode(context)) {
                    codePrompt = true
                } else {
                    setEnabled(value)
                }
            }
        }
    }
    Text(
        text = "Screenshots, screen recording, and recent-app previews are blocked in Mola Galery, Mola Viewer, and the media picker.",
        color = GrayColor,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
    )
    if (codePrompt) {
        Dialog(
            onDismissRequest = {
                codePrompt = false
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            MolaCodePad(
                initialMode = MolaCodeMode.Unlock,
                title = "Mola Code",
                message = "Enter your Mola Code to turn off Block Screenshots & Recording.",
                onDone = {
                    codePrompt = false
                    setEnabled(false)
                },
                onCancel = {
                    codePrompt = false
                }
            )
        }
    }
}

@Composable
private fun MolaCodeSwitchRow(
    name: String,
    checked: Boolean,
    enabled: Boolean,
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
        LiquidSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
