package io.github.wg2038.qinggallery.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize

/**
 * Lets pointer hit testing continue into the siblings drawn behind this node.
 *
 * Compose stops hit testing at the first sibling that owns a pointer input node, so a floating
 * control bar layered above a scrolling/paging surface swallows any drag that starts on top of
 * one of its buttons. Marking the bar with this modifier lets the surface underneath join the
 * same gesture: taps still land on the controls because a tap detector consumes the down first,
 * while drags that exceed touch slop reach the container behind and cancel the press.
 */
fun Modifier.sharePointerInputWithSiblings(): Modifier = this then SharePointerInputElement

private object SharePointerInputElement : ModifierNodeElement<SharePointerInputNode>() {
    override fun create(): SharePointerInputNode = SharePointerInputNode()

    override fun update(node: SharePointerInputNode) = Unit

    // Stateless singleton modifier: nothing to surface and nothing to read reflectively.
    override fun InspectorInfo.inspectableProperties() = Unit

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = System.identityHashCode(this)
}

private class SharePointerInputNode : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) = Unit

    override fun onCancelPointerInput() = Unit

    override fun sharePointerInputWithSiblings(): Boolean = true

    override fun interceptOutOfBoundsChildEvents(): Boolean = false
}
