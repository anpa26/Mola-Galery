package id.mola.galery.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

object AppTheme {
    var mode by mutableStateOf(0)
    var fontId by mutableStateOf("system")
    var systemDark by mutableStateOf(true)
    private var resumedActivity by mutableStateOf<Any?>(null)
    private var forceDarkOwners by mutableStateOf<Map<Any, Any?>>(emptyMap())
    val forceDark: Boolean
        get() = forceDarkOwners.values.any { it == null || it === resumedActivity }
    val appearanceDark: Boolean get() = mode == 1 || (mode == 2 && systemDark)
    val dark: Boolean get() = forceDark || appearanceDark
    val bg: Color get() = if (dark) Color.Black else Color(0xFFF2F2F7)
    val card: Color get() = if (dark) Color(0xFF1C1C1E) else Color.White
    val card2: Color get() = if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
    val text: Color get() = if (dark) Color.White else Color(0xFF111114)
    val secondary: Color get() = if (dark) Color(0xFFC7C7CC) else Color(0xFF5A5A60)
    val overlay: Color get() = if (dark) Color.White else Color.Black

    fun applyWindowAppearance(activity: Activity, forceBlack: Boolean = false) {
        val prefs = activity.getSharedPreferences("mola", Context.MODE_PRIVATE)
        mode = prefs.getInt("theme_mode", 0)
        fontId = prefs.getString("font_id", "system") ?: "system"
        systemDark = (activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        resumedActivity = activity
        val background = if (forceBlack || appearanceDark) {
            android.graphics.Color.BLACK
        } else {
            0xFFF2F2F7.toInt()
        }
        activity.window.setBackgroundDrawable(ColorDrawable(background))
        activity.window.decorView.setBackgroundColor(background)
    }

    fun acquireForceDark(owner: Any, activity: Any?) {
        if (owner !in forceDarkOwners) {
            forceDarkOwners = forceDarkOwners + (owner to activity)
        }
    }

    fun releaseForceDark(owner: Any) {
        if (owner in forceDarkOwners) {
            forceDarkOwners = forceDarkOwners - owner
        }
    }
}

@Composable
fun ForceDarkEffect() {
    val context = LocalContext.current
    val owner = remember { Any() }
    DisposableEffect(owner) {
        var activityContext: Context? = context
        while (activityContext is ContextWrapper && activityContext !is Activity) {
            activityContext = activityContext.baseContext
        }
        AppTheme.acquireForceDark(owner, activityContext as? Activity)
        onDispose { AppTheme.releaseForceDark(owner) }
    }
}
