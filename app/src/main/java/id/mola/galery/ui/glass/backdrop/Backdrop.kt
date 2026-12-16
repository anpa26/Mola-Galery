/*
 * Vendored from Kyant0/AndroidLiquidGlass (backdrop), Copyright 2025 Kyant0,
 * Apache License 2.0 — https://github.com/Kyant0/AndroidLiquidGlass
 * Package renamed; expect/actual merged to Android; see THIRD_PARTY_NOTICES.md.
 */
package id.mola.galery.ui.glass.backdrop

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density

interface Backdrop {

    val isCoordinatesDependent: Boolean

    fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)? = null
    )
}
