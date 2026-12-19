package id.mola.galery.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import id.mola.galery.data.MolaIntruderPhoto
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
                    val verified = withContext(Dispatchers.Default) {
                        MolaCode.verifyCode(context, code)
                    }
                    if (!verified) {
                        MolaIntruderPhoto.onWrongCode(context)
                    } else {
                        MolaIntruderPhoto.onCorrectCode(context)
                    }
                    val ok = verified && withContext(Dispatchers.IO) {
                        when (actionMode) {
                            MolaCodeMode.Remove -> MolaCode.removeCode(context, code)
                            MolaCodeMode.DecryptAll ->
                                MolaVault.decryptAllToNormal(context)
                            MolaCodeMode.DecryptHidden ->
                                MolaVault.decryptKindToNormal(context, "hidden")
                            else ->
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
                        MolaIntruderPhoto.onWrongCode(context)
                        entered = ""
                        error = "Incorrect code. Try again."
                    } else if (mode == MolaCodeMode.CurrentForChange) {
                        MolaIntruderPhoto.onCorrectCode(context)
                        currentCode = code
                        entered = ""
                        error = null
                        mode = MolaCodeMode.NewForChange
                    } else {
                        MolaIntruderPhoto.onCorrectCode(context)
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
    var padMode by remember { mutableStateOf<MolaCodeMode?>(null) }
    val codeGeneration by MolaCode.codeGeneration.collectAsState()

    LaunchedEffect(codeGeneration) {
        hasCode = MolaCode.hasCode(context)
        if (hasCode) {
            appLock = prefs.getBoolean("mola_code_app", false)
            hiddenLock = prefs.getBoolean("mola_code_hidden", false)
            trashLock = prefs.getBoolean("mola_code_trash", false)
            encrypt = prefs.getBoolean("mola_code_encrypt", true)
        }
    }

    LaunchedEffect(hasCode) {
        if (!hasCode) {
            appLock = false
            hiddenLock = false
            trashLock = false
            encrypt = false
            prefs.edit()
                .putBoolean("mola_code_app", false)
                .putBoolean("mola_code_hidden", false)
                .putBoolean("mola_code_trash", false)
                .putBoolean("mola_code_encrypt", false)
                .putBoolean("mola_code_auto_lock_enabled", false)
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
    var hasCode by remember { mutableStateOf(MolaCode.hasCode(context)) }
    var autoLock by remember { mutableStateOf(MolaCode.autoLockEnabled(context)) }
    var autoLockSeconds by remember { mutableStateOf(MolaCode.autoLockSeconds(context)) }
    var autoLockPickerOpen by remember { mutableStateOf(false) }
    var intruder by remember { mutableStateOf(MolaIntruderPhoto.enabled(context)) }
    var frontAndBack by remember { mutableStateOf(MolaIntruderPhoto.frontAndBack(context)) }
    var wrongAttempts by remember { mutableStateOf(MolaIntruderPhoto.wrongAttempts(context)) }
    var cameraPickerOpen by remember { mutableStateOf(false) }
    var attemptsPickerOpen by remember { mutableStateOf(false) }
    var photosOpen by remember { mutableStateOf(false) }
    var photoCount by remember { mutableStateOf(MolaIntruderPhoto.photos(context).size) }
    var codePrompt by remember { mutableStateOf(0) }
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            intruder = true
            MolaIntruderPhoto.setEnabled(context, true)
        }
    }
    val codeGeneration by MolaCode.codeGeneration.collectAsState()

    LaunchedEffect(codeGeneration) {
        hasCode = MolaCode.hasCode(context)
        autoLock = MolaCode.autoLockEnabled(context)
        autoLockSeconds = MolaCode.autoLockSeconds(context)
        intruder = MolaIntruderPhoto.enabled(context)
        photoCount = MolaIntruderPhoto.photos(context).size
    }

    LaunchedEffect(codePrompt) {
        photoCount = MolaIntruderPhoto.photos(context).size
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        MolaAdvanceSecurity.setEnabled(context, value)
        var activityContext: android.content.Context? = context
        while (activityContext is ContextWrapper && activityContext !is Activity) {
            activityContext = activityContext.baseContext
        }
        MolaAdvanceSecurity.apply((activityContext as? Activity)?.window, value)
    }

    fun setIntruder(value: Boolean) {
        intruder = value
        MolaIntruderPhoto.setEnabled(context, value)
    }

    fun setAutoLock(value: Boolean) {
        autoLock = value
        MolaCode.setAutoLockEnabled(context, value)
        if (value && autoLockSeconds < 0) {
            autoLockSeconds = 0
            MolaCode.setAutoLockSeconds(context, 0)
        }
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
                    codePrompt = 1
                } else {
                    setEnabled(value)
                }
            }
        }
        WallpaperDivider()
        key(autoLock, hasCode, codePrompt) {
            MolaCodeSwitchRow(
                name = "Auto Lock",
                checked = autoLock,
                enabled = hasCode,
                description = "Lock Mola Code after leaving Mola. Set a Mola Code first to turn this on."
            ) { value ->
                if (value) {
                    setAutoLock(true)
                } else {
                    codePrompt = 2
                }
            }
        }
        WallpaperDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = autoLock
                ) {
                    autoLockPickerOpen = true
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lock After",
                    color = if (autoLock) AppTheme.text else GrayColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "How long after leaving Mola before the code locks again",
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
            Text(
                text = autoLockLabel(autoLockSeconds),
                color = GrayColor,
                fontSize = 15.sp
            )
            Text(text = " \u203a", color = GrayColor, fontSize = 24.sp)
        }
        WallpaperDivider()
        key(intruder, hasCode, codePrompt) {
            MolaCodeSwitchRow(
                name = "Intruder Photo",
                checked = intruder,
                enabled = hasCode,
                description = "Take a photo when the Mola Code is entered incorrectly. Set a Mola Code first to turn this on."
            ) { value ->
                if (!value) {
                    codePrompt = 3
                } else if (MolaIntruderPhoto.hasCameraPermission(context)) {
                    setIntruder(true)
                } else {
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }
            }
        }
        WallpaperDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = intruder
                ) {
                    cameraPickerOpen = true
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Camera",
                    color = if (intruder) AppTheme.text else GrayColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Which camera takes the intruder photo",
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
            Text(
                text = if (frontAndBack) "Front & Back" else "Front",
                color = GrayColor,
                fontSize = 15.sp
            )
            Text(text = " \u203a", color = GrayColor, fontSize = 24.sp)
        }
        WallpaperDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = intruder
                ) {
                    attemptsPickerOpen = true
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Wrong Attempts",
                    color = if (intruder) AppTheme.text else GrayColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Take the photo after this many wrong codes",
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
            Text(
                text = if (wrongAttempts == 1) "1 attempt" else "$wrongAttempts attempts",
                color = GrayColor,
                fontSize = 15.sp
            )
            Text(text = " \u203a", color = GrayColor, fontSize = 24.sp)
        }
        WallpaperDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = photoCount > 0
                ) {
                    photosOpen = true
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Intruder Photos",
                    color = if (photoCount > 0) AppTheme.text else GrayColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Photos taken after wrong Mola Code attempts",
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
            Text(
                text = photoCount.toString(),
                color = GrayColor,
                fontSize = 15.sp
            )
            Text(text = " \u203a", color = GrayColor, fontSize = 24.sp)
        }
    }
    Text(
        text = "Screenshots, screen recording, and recent-app previews are blocked in Mola Galery, Mola Viewer, and the media picker.",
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
                for (seconds in listOf(0, 5, 15, 30, 60, 300, 900)) {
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
                                text = "\u2713",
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
    if (cameraPickerOpen) {
        AdvancePickerDialog(
            title = "Camera",
            options = listOf("Front", "Front & Back"),
            selected = if (frontAndBack) 1 else 0,
            onDismiss = { cameraPickerOpen = false }
        ) { index ->
            frontAndBack = index == 1
            MolaIntruderPhoto.setFrontAndBack(context, frontAndBack)
            cameraPickerOpen = false
        }
    }
    if (attemptsPickerOpen) {
        AdvancePickerDialog(
            title = "Wrong Attempts",
            options = listOf("1 attempt", "2 attempts", "3 attempts"),
            selected = wrongAttempts - 1,
            onDismiss = { attemptsPickerOpen = false }
        ) { index ->
            wrongAttempts = index + 1
            MolaIntruderPhoto.setWrongAttempts(context, wrongAttempts)
            attemptsPickerOpen = false
        }
    }
    if (photosOpen) {
        Dialog(
            onDismissRequest = { photosOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            val photos = remember(photoCount) { MolaIntruderPhoto.photos(context) }
            Column(
                modifier = Modifier
                    .padding(horizontal = 28.dp, vertical = 40.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppTheme.card)
                    .padding(vertical = 10.dp)
            ) {
                Text(
                    text = "Intruder Photos",
                    color = AppTheme.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                ) {
                    for (photo in photos) {
                        val bitmap = remember(photo.absolutePath, photo.lastModified()) {
                            val options = android.graphics.BitmapFactory.Options().apply {
                                inSampleSize = 2
                            }
                            android.graphics.BitmapFactory.decodeFile(
                                photo.absolutePath,
                                options
                            )
                        }
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }
                        Text(
                            text = java.text.SimpleDateFormat(
                                "d MMMM yyyy, HH:mm",
                                java.util.Locale.US
                            ).format(java.util.Date(photo.lastModified())) +
                                if (photo.name.contains("_back")) " \u00b7 Back" else " \u00b7 Front",
                            color = GrayColor,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            MolaIntruderPhoto.deleteAll(context)
                            photoCount = 0
                            photosOpen = false
                        }
                        .padding(horizontal = 20.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Delete All",
                        color = Color(0xFFFF453A),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
    if (codePrompt != 0) {
        Dialog(
            onDismissRequest = {
                codePrompt = 0
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            MolaCodePad(
                initialMode = MolaCodeMode.Unlock,
                title = "Mola Code",
                message = when (codePrompt) {
                    1 -> "Enter your Mola Code to turn off Block Screenshots & Recording."
                    3 -> "Enter your Mola Code to turn off Intruder Photo."
                    else -> "Enter your Mola Code to turn off Auto Lock."
                },
                onDone = {
                    val action = codePrompt
                    codePrompt = 0
                    when (action) {
                        1 -> setEnabled(false)
                        3 -> setIntruder(false)
                        else -> setAutoLock(false)
                    }
                },
                onCancel = {
                    codePrompt = 0
                }
            )
        }
    }
}

@Composable
private fun AdvancePickerDialog(
    title: String,
    options: List<String>,
    selected: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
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
                text = title,
                color = AppTheme.text,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
            for ((index, option) in options.withIndex()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            onPick(index)
                        }
                        .padding(horizontal = 20.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = option,
                        color = AppTheme.text,
                        fontSize = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (index == selected) {
                        Text(
                            text = "\u2713",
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

@Composable
private fun MolaCodeSwitchRow(
    name: String,
    checked: Boolean,
    enabled: Boolean,
    description: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                color = AppTheme.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (description != null) {
                Text(
                    text = description,
                    color = GrayColor,
                    fontSize = 13.sp
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        LiquidSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
