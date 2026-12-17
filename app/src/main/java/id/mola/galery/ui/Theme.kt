package id.mola.galery.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

object AppTheme {
    var mode by mutableStateOf(0)
    var fontId by mutableStateOf("system")
    var systemDark by mutableStateOf(true)
    private var forceDarkCount by mutableStateOf(0)
    var forceDark: Boolean
        get() = forceDarkCount > 0
        set(value) {
            forceDarkCount = if (value) forceDarkCount + 1 else maxOf(0, forceDarkCount - 1)
        }
    val appearanceDark: Boolean get() = mode == 1 || (mode == 2 && systemDark)
    val dark: Boolean get() = forceDark || appearanceDark
    val bg: Color get() = if (dark) Color.Black else Color(0xFFF2F2F7)
    val card: Color get() = if (dark) Color(0xFF1C1C1E) else Color.White
    val card2: Color get() = if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
    val text: Color get() = if (dark) Color.White else Color(0xFF111114)
    val secondary: Color get() = if (dark) Color(0xFFC7C7CC) else Color(0xFF5A5A60)
    val overlay: Color get() = if (dark) Color.White else Color.Black
}
