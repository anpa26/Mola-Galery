package id.mola.galery.data

import android.content.Context
import android.view.Window
import android.view.WindowManager

object MolaAdvanceSecurity {
    private const val PREF_ENABLED = "mola_advance_security"

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .getBoolean(PREF_ENABLED, false)

    fun setEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_ENABLED, value)
            .apply()
    }

    fun apply(window: Window?, enabled: Boolean) {
        if (window == null) return
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    fun apply(context: Context, window: Window?) {
        apply(window, enabled(context))
    }
}
