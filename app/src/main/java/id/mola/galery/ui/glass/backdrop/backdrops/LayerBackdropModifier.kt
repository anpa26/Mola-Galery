/*
 * Vendored from Kyant0/AndroidLiquidGlass (backdrop), Copyright 2025 Kyant0,
 * Apache License 2.0 — https://github.com/Kyant0/AndroidLiquidGlass
 * Package renamed; expect/actual merged to Android; see THIRD_PARTY_NOTICES.md.
 */
package id.mola.galery.ui.glass.backdrop.backdrops

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.InspectorInfo
import id.mola.galery.ui.glass.backdrop.internal.recordLayer

fun Modifier.layerBackdrop(backdrop: LayerBackdrop): Modifier =
    this then LayerBackdropElement(backdrop)

private class LayerBackdropElement(
    val backdrop: LayerBackdrop
) : ModifierNodeElement<LayerBackdropNode>() {

    override fun create(): LayerBackdropNode {
        return LayerBackdropNode(backdrop)
    }

    override fun update(node: LayerBackdropNode) {
        if (node.backdrop != backdrop) {
            node.backdrop.layerCoordinates = null
            node.backdrop = backdrop
        }
        node.observeCaptureScale()
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "layerBackdrop"
        properties["backdrop"] = backdrop
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LayerBackdropElement) return false

        if (backdrop != other.backdrop) return false

        return true
    }

    override fun hashCode(): Int {
        return backdrop.hashCode()
    }
}

private class LayerBackdropNode(
    var backdrop: LayerBackdrop
) : DrawModifierNode, GlobalPositionAwareModifierNode, ObserverModifierNode, Modifier.Node() {

    override fun ContentDrawScope.draw() {
        drawContent()
        val captureScale = backdrop.captureScale
        if (captureScale <= 0f) return
        val captureSize = IntSize(
            (size.width * captureScale).toInt().coerceAtLeast(1),
            (size.height * captureScale).toInt().coerceAtLeast(1)
        )
        recordLayer(requireDensity(), backdrop.graphicsLayer, captureSize) {
            this@draw.withTransform({ scale(captureScale, captureScale, Offset.Zero) }) {
                backdrop.onDraw(this@draw)
            }
        }
    }

    override fun onAttach() {
        observeCaptureScale()
    }

    fun observeCaptureScale() {
        observeReads { backdrop.captureScale }
    }

    override fun onObservedReadsChanged() {
        invalidateDraw()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) {
            backdrop.layerCoordinates = coordinates
        }
    }

    override fun onDetach() {
        backdrop.layerCoordinates = null
    }
}
