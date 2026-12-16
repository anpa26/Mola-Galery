/*
 * Vendored from Kyant0/AndroidLiquidGlass (backdrop), Copyright 2025 Kyant0,
 * Apache License 2.0 — https://github.com/Kyant0/AndroidLiquidGlass
 * Package renamed; expect/actual merged to Android; see THIRD_PARTY_NOTICES.md.
 */
package id.mola.galery.ui.glass.backdrop.highlight

import androidx.annotation.FloatRange
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class Highlight(
    val width: Dp = 0.5f.dp,
    val blurRadius: Dp = width / 2f,
    @param:FloatRange(from = 0.0, to = 1.0) val alpha: Float = 1f,
    val style: HighlightStyle = HighlightStyle.Default
) {

    companion object {

        @Stable
        val Default: Highlight = Highlight()

        @Stable
        val Ambient: Highlight = Highlight(style = HighlightStyle.Ambient)

        @Stable
        val Plain: Highlight = Highlight(style = HighlightStyle.Plain)
    }
}
