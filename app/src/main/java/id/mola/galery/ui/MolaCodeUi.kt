package id.mola.galery.ui

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.fingerprint.FingerprintManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import id.mola.galery.data.MolaAdvanceSecurity
import id.mola.galery.data.MolaCode
import id.mola.galery.data.MolaCodeSession
import id.mola.galery.data.MolaIntruderPhoto
import id.mola.galery.data.MolaVault
import id.mola.galery.data.encryptExistingHiddenAndTrash
import id.mola.galery.data.plainHiddenAndTrashItems
import id.mola.galery.data.removeHiddenPreferenceUris
import id.mola.galery.data.specificMediaStoreUris
import id.mola.galery.ui.glass.LocalGlassBackdrop
import id.mola.galery.ui.glass.LiquidSwitch
import id.mola.galery.ui.glass.glassSource
import id.mola.galery.ui.glass.MolaGlass
import id.mola.galery.ui.glass.liquidGlass
import id.mola.galery.ui.glass.rememberGlassBackdrop
import id.mola.galery.ui.glass.rememberSolidGlassBackdrop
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
    DecryptTrash,
    EncryptExisting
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
    val solidBackdrop = rememberSolidGlassBackdrop(backgroundColor)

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
        MolaCodeMode.DecryptTrash,
        MolaCodeMode.EncryptExisting -> "Enter Mola Code"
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
        MolaCodeMode.EncryptExisting ->
            "Existing Hidden and Recently Deleted files will be encrypted."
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
                        error = if (verified) {
                            val stage = MolaVault.lastDecryptFailureStage
                            if (stage.isNullOrBlank()) {
                                "Decryption failed. Encrypted files were kept. Try again."
                            } else {
                                "Decryption failed: $stage. Encrypted files were kept."
                            }
                        } else {
                            "Incorrect code. Try again."
                        }
                    }
                }
            }
            MolaCodeMode.Unlock, MolaCodeMode.CurrentForChange, MolaCodeMode.EncryptExisting -> {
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
    ) {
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
                                        .liquidGlass(CircleShape, light = !darkAppearance, tintAlpha = 0.55f, blurDp = 2f, pressEffect = true, backdropOverride = solidBackdrop)
                                        .border(MolaGlass.borderWidth, overlayColor.copy(alpha = 0.20f), CircleShape)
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
}

private fun autoLockLabel(seconds: Int): String = when {
    seconds < 0 -> "Never"
    seconds == 0 -> "Immediately"
    seconds < 60 -> "$seconds seconds"
    seconds == 60 -> "1 minute"
    else -> "${seconds / 60} minutes"
}

@Composable
fun MolaCodeSettings(onMediaChanged: () -> Unit = {}) {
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
    val settingsScope = remember { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main) }
    var encryptBusy by remember { mutableStateOf(false) }
    var encryptProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var encryptMessage by remember { mutableStateOf<String?>(null) }
    var encryptMessageFailed by remember { mutableStateOf(false) }
    var pendingEncryptTotal by remember { mutableStateOf(0) }
    var pendingEncryptIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingEncryptUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingEncryptDone by remember { mutableStateOf(0) }
    var pendingEncryptFailed by remember { mutableStateOf(0) }
    val codeGeneration by MolaCode.codeGeneration.collectAsState()

    fun finishEncryptMessage(total: Int, encrypted: Int, failed: Int) {
        encryptBusy = false
        encryptProgress = null
        encryptMessageFailed = failed > 0
        encryptMessage = when {
            total == 0 -> null
            failed == 0 && encrypted == 1 -> "1 existing file was encrypted."
            failed == 0 -> "$encrypted existing files were encrypted."
            encrypted == 0 && failed == 1 ->
                "1 existing file could not be encrypted and was kept as it was. Encryption stays on for new files."
            encrypted == 0 ->
                "$failed existing files could not be encrypted and were kept as they were. Encryption stays on for new files."
            failed == 1 ->
                "$encrypted existing files were encrypted. 1 file could not be encrypted and was kept as it was. Encryption stays on for new files."
            else ->
                "$encrypted existing files were encrypted. $failed files could not be encrypted and were kept as they were. Encryption stays on for new files."
        }
        onMediaChanged()
    }

    val encryptDeleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val ids = pendingEncryptIds
        val uris = pendingEncryptUris
        val total = pendingEncryptTotal
        val doneBefore = pendingEncryptDone
        val failedBefore = pendingEncryptFailed
        pendingEncryptIds = emptyList()
        pendingEncryptUris = emptyList()
        settingsScope.launch {
            val approved = result.resultCode == Activity.RESULT_OK
            withContext(Dispatchers.IO) {
                if (approved) {
                    MolaVault.activatePending(context, ids)
                    removeHiddenPreferenceUris(context, uris)
                } else {
                    MolaVault.rollbackPending(context, ids)
                }
            }
            finishEncryptMessage(
                total = total,
                encrypted = doneBefore + if (approved) uris.size else 0,
                failed = failedBefore + if (approved) 0 else uris.size
            )
        }
    }

    fun startEncryptExisting(total: Int) {
        encryptBusy = true
        encryptMessage = null
        encryptMessageFailed = false
        encryptProgress = 0 to total
        settingsScope.launch {
            val result = withContext(Dispatchers.IO) {
                encryptExistingHiddenAndTrash(context) { done, count ->
                    encryptProgress = done to count
                }
            }
            if (result == null) {
                finishEncryptMessage(total, 0, total)
                return@launch
            }
            if (result.pendingUris.isEmpty()) {
                finishEncryptMessage(result.total, result.encrypted, result.failed)
                return@launch
            }
            val specific = specificMediaStoreUris(result.pendingUris)
            val request = if (Build.VERSION.SDK_INT >= 30 && specific.isNotEmpty()) {
                runCatching {
                    MediaStore.createDeleteRequest(context.contentResolver, specific)
                }.getOrNull()
            } else {
                null
            }
            if (request == null) {
                withContext(Dispatchers.IO) {
                    MolaVault.rollbackPending(context, result.pendingIds)
                }
                finishEncryptMessage(
                    result.total,
                    result.encrypted,
                    result.failed + result.pendingUris.size
                )
                return@launch
            }
            pendingEncryptTotal = result.total
            pendingEncryptIds = result.pendingIds
            pendingEncryptUris = result.pendingUris
            pendingEncryptDone = result.encrypted
            pendingEncryptFailed = result.failed
            encryptProgress = result.total to result.total
            encryptDeleteLauncher.launch(
                IntentSenderRequest.Builder(request.intentSender).build()
            )
        }
    }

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
        prefs.edit().putBoolean(key, value).commit()
    }

    fun toggle(key: String, value: Boolean) {
        if (!hasCode || encryptBusy) return
        if (key == "mola_code_encrypt" && value) {
            encryptBusy = true
            encryptMessage = null
            encryptMessageFailed = false
            settingsScope.launch {
                val total = withContext(Dispatchers.IO) {
                    plainHiddenAndTrashItems(context)?.size
                }
                when {
                    total == null -> {
                        encryptBusy = false
                        encryptMessageFailed = true
                        encryptMessage =
                            "Hidden and Recently Deleted could not be checked, so encryption was not turned on."
                    }
                    total == 0 -> {
                        encryptBusy = false
                        setSwitch(key, true)
                    }
                    MolaCodeSession.unlocked -> {
                        setSwitch(key, true)
                        startEncryptExisting(total)
                    }
                    else -> {
                        encryptBusy = false
                        pendingEncryptTotal = total
                        padMode = MolaCodeMode.EncryptExisting
                    }
                }
            }
            return
        }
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
                    indication = null,
                    enabled = !encryptBusy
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
        if (hasCode) {
            WallpaperDivider()
            MolaCodeSwitchRow("Require Code at App Start", appLock, hasCode && !encryptBusy) {
                toggle("mola_code_app", it)
            }
            WallpaperDivider()
            MolaCodeSwitchRow("Require Code for Hidden", hiddenLock, hasCode && !encryptBusy) {
                toggle("mola_code_hidden", it)
            }
            WallpaperDivider()
            MolaCodeSwitchRow("Require Code for Recently Deleted", trashLock, hasCode && !encryptBusy) {
                toggle("mola_code_trash", it)
            }
            WallpaperDivider()
            key(encrypt, padMode) {
                MolaCodeSwitchRow("Encrypt Hidden & Deleted", encrypt, hasCode && !encryptBusy) {
                    toggle("mola_code_encrypt", it)
                }
            }
        }
        if (hasCode) {
            WallpaperDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !encryptBusy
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
    val progress = encryptProgress
    if (encryptBusy && progress != null) {
        Text(
            text = "Encrypting existing files... ${progress.first} of ${progress.second}",
            color = GrayColor,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
        )
    } else if (encryptBusy) {
        Text(
            text = "Checking Hidden and Recently Deleted...",
            color = GrayColor,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
        )
    }
    if (encryptMessage != null) {
        Text(
            text = encryptMessage.orEmpty(),
            color = if (encryptMessageFailed) Color(0xFFFF453A) else GrayColor,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
        )
    }

    if (encryptBusy) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 36.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppTheme.card)
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Encrypting Existing Files",
                    color = AppTheme.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (progress != null) {
                        "${progress.first} of ${progress.second} files. Keep Mola open until this finishes."
                    } else {
                        "Checking Hidden and Recently Deleted..."
                    },
                    color = GrayColor,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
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
                        MolaCodeMode.EncryptExisting -> setSwitch("mola_code_encrypt", true)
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
                    if (activePad == MolaCodeMode.EncryptExisting) {
                        startEncryptExisting(pendingEncryptTotal)
                    } else {
                        onMediaChanged()
                    }
                },
                onCancel = {
                    padMode = null
                }
            )
        }
    }
}

@Composable
fun MolaAdvanceSecuritySettings(
    intruderPhotosRefresh: Int = 0,
    onIntruderPhotosOpen: () -> Unit = {}
) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(MolaAdvanceSecurity.enabled(context)) }
    var hasCode by remember { mutableStateOf(MolaCode.hasCode(context)) }
    var autoLock by remember { mutableStateOf(MolaCode.autoLockEnabled(context)) }
    var autoLockSeconds by remember { mutableStateOf(MolaCode.autoLockSeconds(context)) }
    var intruder by remember { mutableStateOf(MolaIntruderPhoto.enabled(context)) }
    var frontAndBack by remember { mutableStateOf(MolaIntruderPhoto.frontAndBack(context)) }
    var wrongAttempts by remember { mutableStateOf(MolaIntruderPhoto.wrongAttempts(context)) }
    var shareWithoutLocation by remember {
        mutableStateOf(MolaAdvanceSecurity.shareWithoutLocationEnabled(context))
    }
    var shareWithoutMetadata by remember {
        mutableStateOf(MolaAdvanceSecurity.shareWithoutMetadataEnabled(context))
    }
    var photosAccessError by remember { mutableStateOf<String?>(null) }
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
    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            photosAccessError = null
            onIntruderPhotosOpen()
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

    LaunchedEffect(codePrompt, intruderPhotosRefresh) {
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

    fun setShareWithoutLocation(value: Boolean) {
        shareWithoutLocation = value
        MolaAdvanceSecurity.setShareWithoutLocationEnabled(context, value)
    }

    fun setShareWithoutMetadata(value: Boolean) {
        shareWithoutMetadata = value
        MolaAdvanceSecurity.setShareWithoutMetadataEnabled(context, value)
    }

    fun openIntruderPhotos() {
        authenticateIntruderAccess(
            context = context,
            onSuccess = {
                photosAccessError = null
                onIntruderPhotosOpen()
            },
            onDeviceCredential = { intent ->
                deviceCredentialLauncher.launch(intent)
            },
            onError = { message ->
                photosAccessError = message
            }
        )
    }

    Text(
        text = "Mola Advance Security",
        color = GrayColor,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
    )
    AdvanceSecurityCard {
        key(enabled, codePrompt) {
            MolaCodeSwitchRow("Block Screenshots & Recording", enabled, true) { value ->
                if (!value && MolaCode.hasCode(context)) {
                    codePrompt = 1
                } else {
                    setEnabled(value)
                }
            }
        }
    }
    AdvanceSecurityDescription(
        "Screenshots, screen recording, and recent-app previews are blocked in Mola Galery, Mola Viewer, and the media picker. Turning this off asks for your Mola Code."
    )
    Spacer(modifier = Modifier.height(14.dp))
    AdvanceSecurityCard {
        key(autoLock, hasCode, codePrompt) {
            MolaCodeSwitchRow(
                name = "Auto Lock",
                checked = autoLock,
                enabled = hasCode
            ) { value ->
                if (value) {
                    setAutoLock(true)
                } else {
                    codePrompt = 2
                }
            }
        }
        if (autoLock) {
            WallpaperDivider()
            AdvanceChoiceRow(
                title = "Lock After",
                value = autoLockLabel(autoLockSeconds),
                enabled = true,
                options = listOf(0, 5, 15, 30, 60, 300, 900).map { autoLockLabel(it) },
                selected = listOf(0, 5, 15, 30, 60, 300, 900).indexOf(autoLockSeconds).coerceAtLeast(0)
            ) { index ->
                val seconds = listOf(0, 5, 15, 30, 60, 300, 900)[index]
                autoLockSeconds = seconds
                MolaCode.setAutoLockSeconds(context, seconds)
            }
        }
    }
    AdvanceSecurityDescription(
        "Locks your Mola Code after you leave Mola. Set a Mola Code first to turn this on. Turning this off asks for your Mola Code."
    )
    Spacer(modifier = Modifier.height(14.dp))
    AdvanceSecurityCard {
        key(intruder, hasCode, codePrompt) {
            MolaCodeSwitchRow(
                name = "Intruder Photo",
                checked = intruder,
                enabled = hasCode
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
        if (intruder) {
            WallpaperDivider()
            AdvanceChoiceRow(
                title = "Camera",
                value = if (frontAndBack) "Front & Back" else "Front",
                enabled = true,
                options = listOf("Front", "Front & Back"),
                selected = if (frontAndBack) 1 else 0
            ) { index ->
                frontAndBack = index == 1
                MolaIntruderPhoto.setFrontAndBack(context, frontAndBack)
            }
            WallpaperDivider()
            AdvanceChoiceRow(
                title = "Wrong Attempts",
                value = if (wrongAttempts == 1) "1 attempt" else "$wrongAttempts attempts",
                enabled = true,
                options = listOf("1 attempt", "2 attempts", "3 attempts"),
                selected = wrongAttempts - 1
            ) { index ->
                wrongAttempts = index + 1
                MolaIntruderPhoto.setWrongAttempts(context, wrongAttempts)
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
                        if (MolaCode.hasCode(context)) {
                            photosAccessError = null
                            codePrompt = 4
                        } else {
                            photosAccessError = "Set a Mola Code first to view intruder photos."
                        }
                    }
                    .padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Intruder Photos",
                    color = if (photoCount > 0) AppTheme.text else GrayColor,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = photoCount.toString(),
                    color = GrayColor,
                    fontSize = 15.sp
                )
                Text(text = " \u203a", color = GrayColor, fontSize = 24.sp)
            }
        }
    }
    AdvanceSecurityDescription(
        "Takes a hidden photo when your Mola Code is entered incorrectly. Set a Mola Code and allow camera access first. Photos stay hidden inside Mola and can only be opened here with your Mola Code plus face unlock, fingerprint, or your screen lock. Turning this off asks for your Mola Code."
    )
    if (photosAccessError != null) {
        Text(
            text = photosAccessError.orEmpty(),
            color = Color(0xFFFF453A),
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
        )
    }
    Spacer(modifier = Modifier.height(14.dp))
    AdvanceSecurityCard {
        key(shareWithoutLocation, codePrompt) {
            MolaCodeSwitchRow(
                name = "Share Without Location",
                checked = shareWithoutLocation,
                enabled = true
            ) { value ->
                if (!value && MolaCode.hasCode(context)) {
                    codePrompt = 5
                } else {
                    setShareWithoutLocation(value)
                }
            }
        }
    }
    AdvanceSecurityDescription(
        "When you share from Mola, a copy is sent with photo GPS and video location removed. Other photo metadata stays, and your original file does not change. Turning this off asks for your Mola Code."
    )
    Spacer(modifier = Modifier.height(14.dp))
    AdvanceSecurityCard {
        key(shareWithoutMetadata, codePrompt) {
            MolaCodeSwitchRow(
                name = "Share Without Metadata",
                checked = shareWithoutMetadata,
                enabled = true
            ) { value ->
                if (!value && MolaCode.hasCode(context)) {
                    codePrompt = 6
                } else {
                    setShareWithoutMetadata(value)
                }
            }
        }
    }
    AdvanceSecurityDescription(
        "When you share from Mola, a clean copy is sent without EXIF, location, camera, date, and other file metadata. Your original file does not change. If both share options are on, this stronger option is used. Turning this off asks for your Mola Code."
    )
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
                    4 -> "Enter your Mola Code to view intruder photos."
                    5 -> "Enter your Mola Code to turn off Share Without Location."
                    6 -> "Enter your Mola Code to turn off Share Without Metadata."
                    else -> "Enter your Mola Code to turn off Auto Lock."
                },
                onDone = {
                    val action = codePrompt
                    codePrompt = 0
                    when (action) {
                        1 -> setEnabled(false)
                        3 -> setIntruder(false)
                        4 -> openIntruderPhotos()
                        5 -> setShareWithoutLocation(false)
                        6 -> setShareWithoutMetadata(false)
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
fun IntruderPhotosPage(onClose: () -> Unit) {
    val context = LocalContext.current
    var photos by remember { mutableStateOf(MolaIntruderPhoto.photos(context)) }
    var openedPath by remember { mutableStateOf<String?>(null) }
    val opened = photos.firstOrNull { it.absolutePath == openedPath }
    val pageBackdrop = rememberGlassBackdrop()
    BackHandler {
        if (opened != null) openedPath = null else onClose()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (opened != null) Color.Black else AppTheme.bg)
    ) {
        if (opened != null) {
            val bitmap = remember(opened.absolutePath, opened.lastModified()) {
                val options = android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = 2
                }
                android.graphics.BitmapFactory.decodeFile(opened.absolutePath, options)
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = java.text.SimpleDateFormat(
                        "d MMMM yyyy, HH:mm",
                        java.util.Locale.US
                    ).format(java.util.Date(opened.lastModified())) +
                        if (opened.name.contains("_back")) " \u00b7 Back" else " \u00b7 Front",
                    color = Color.White,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Delete",
                    color = Color(0xFFFF453A),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            opened.delete()
                            photos = MolaIntruderPhoto.photos(context)
                            openedPath = null
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            CompositionLocalProvider(LocalGlassBackdrop provides pageBackdrop) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 16.dp, top = 10.dp)
                        .size(44.dp)
                        .liquidGlass(CircleShape, pressEffect = true)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { openedPath = null },
                    contentAlignment = Alignment.Center
                ) { BackIcon(Color.White, Modifier.size(21.dp)) }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .glassSource(pageBackdrop)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.size(44.dp))
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(text = "Intruder Photos", color = AppTheme.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (photos.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(34.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "No Items",
                            color = AppTheme.text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Photos taken after wrong Mola Code attempts will appear here.",
                            color = GrayColor,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        items(photos, key = { it.absolutePath }) { photo ->
                            val bitmap = remember(photo.absolutePath, photo.lastModified()) {
                                val options = android.graphics.BitmapFactory.Options().apply {
                                    inSampleSize = 4
                                }
                                android.graphics.BitmapFactory.decodeFile(
                                    photo.absolutePath,
                                    options
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .background(AppTheme.card)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { openedPath = photo.absolutePath }
                            ) {
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }
            CompositionLocalProvider(LocalGlassBackdrop provides pageBackdrop) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 16.dp, top = 10.dp)
                        .size(44.dp)
                        .liquidGlass(CircleShape, pressEffect = true)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onClose() },
                    contentAlignment = Alignment.Center
                ) { BackIcon(AppTheme.text, Modifier.size(21.dp)) }
            }
        }
    }
}

@Composable
private fun AdvanceSecurityCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AppTheme.card)
    ) {
        content()
    }
}

@Composable
private fun AdvanceSecurityDescription(text: String) {
    Text(
        text = text,
        color = GrayColor,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
    )
}

private object AdvanceChoicePopupPosition : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val margin = 24
        val x = (anchorBounds.right - popupContentSize.width)
            .coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
        val y = anchorBounds.top
            .coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin))
        return IntOffset(x, y)
    }
}

@Composable
private fun AdvanceChoiceRow(
    title: String,
    value: String,
    enabled: Boolean,
    options: List<String>,
    selected: Int,
    onPick: (Int) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled
                ) {
                    open = true
                }
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = if (enabled) AppTheme.text else GrayColor,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value,
                color = GrayColor,
                fontSize = 15.sp
            )
            Text(text = " \u203a", color = GrayColor, fontSize = 24.sp)
        }
        if (open) {
            Popup(
                popupPositionProvider = AdvanceChoicePopupPosition,
                onDismissRequest = { open = false },
                properties = PopupProperties(
                    focusable = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true
                )
            ) {
                Column(
                    modifier = Modifier
                        .width(262.dp)
                        .liquidGlass(RoundedCornerShape(28.dp), useLens = false)
                        .border(
                            0.5.dp,
                            AppTheme.overlay.copy(alpha = 0.22f),
                            RoundedCornerShape(28.dp)
                        )
                        .padding(10.dp)
                ) {
                    Text(
                        text = title,
                        color = GrayColor,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                    for ((index, option) in options.withIndex()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(47.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    onPick(index)
                                    open = false
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.width(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (index == selected) {
                                    Text(
                                        text = "\u2713",
                                        color = AppTheme.text,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = option,
                                color = AppTheme.text,
                                fontSize = 16.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class IntruderUnlockKind {
    Face,
    Fingerprint,
    Biometric
}

private fun authenticateIntruderAccess(
    context: android.content.Context,
    onSuccess: () -> Unit,
    onDeviceCredential: (Intent) -> Unit,
    onError: (String?) -> Unit
) {
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    val executor = ContextCompat.getMainExecutor(context)

    fun deviceCredentialStage() {
        if (keyguard?.isDeviceSecure != true) {
            onError("Set face unlock, fingerprint, or a screen lock to view intruder photos.")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val prompt = BiometricPrompt.Builder(context)
                .setTitle("Intruder Photos")
                .setSubtitle("Use your screen lock")
                .setDescription("Confirm it is you to view hidden intruder photos.")
                .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build()
            prompt.authenticate(
                CancellationSignal(),
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult
                    ) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        ) {
                            onError(null)
                        } else {
                            onError(errString.toString())
                        }
                    }
                }
            )
        } else {
            val intent = keyguard.createConfirmDeviceCredentialIntent(
                "Intruder Photos",
                "Use your screen lock to view hidden intruder photos."
            )
            if (intent == null) {
                onError("Set face unlock, fingerprint, or a screen lock to view intruder photos.")
            } else {
                onDeviceCredential(intent)
            }
        }
    }

    val biometricManager = context.getSystemService(BiometricManager::class.java)
    val canBiometric = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        biometricManager?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    } else {
        biometricManager?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
    }
    val faceHardware = context.packageManager.hasSystemFeature(PackageManager.FEATURE_FACE)
    val fingerprintEnrolled = runCatching {
        context.getSystemService(FingerprintManager::class.java)?.let { manager ->
            manager.isHardwareDetected && manager.hasEnrolledFingerprints()
        } == true
    }.getOrDefault(false)
    val kind = when {
        !canBiometric -> null
        faceHardware && !fingerprintEnrolled -> IntruderUnlockKind.Face
        fingerprintEnrolled && !faceHardware -> IntruderUnlockKind.Fingerprint
        else -> IntruderUnlockKind.Biometric
    }
    if (kind == null) {
        deviceCredentialStage()
        return
    }
    val subtitle = when (kind) {
        IntruderUnlockKind.Face -> "Use face unlock"
        IntruderUnlockKind.Fingerprint -> "Use fingerprint"
        IntruderUnlockKind.Biometric -> "Use face or fingerprint unlock"
    }
    val builder = BiometricPrompt.Builder(context)
        .setTitle("Intruder Photos")
        .setSubtitle(subtitle)
        .setDescription("Confirm it is you to view hidden intruder photos.")
        .setConfirmationRequired(false)
        .setNegativeButton("Cancel", executor) { _, _ -> onError(null) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
    }
    builder.build().authenticate(
        CancellationSignal(),
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(
                result: BiometricPrompt.AuthenticationResult
            ) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                    13 -> onError(null)
                    BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
                    BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT,
                    BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE,
                    BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
                    BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS,
                    BiometricPrompt.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED,
                    BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT -> deviceCredentialStage()
                    else -> onError(errString.toString())
                }
            }
        }
    )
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
