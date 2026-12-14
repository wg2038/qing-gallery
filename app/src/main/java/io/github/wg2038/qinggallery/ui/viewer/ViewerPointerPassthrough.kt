package io.github.wg2038.qinggallery.ui.viewer

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.IntSize

/**
 * Participates in hit testing only to allow pointer input to continue to sibling layers underneath
 * the viewer overlay. Used while the viewer is closing so the hero-return animation stays mounted
 * but no longer blocks taps or scrolls on the gallery grid below.
 */
internal fun Modifier.sharePointerInputWithSiblings(
    onPointerDown: () -> Unit = {},
    onPointerUp: () -> Unit = {},
    onPointerCancel: () -> Unit = onPointerUp,
): Modifier = then(
    SharePointerInputElement(
        onPointerDown = onPointerDown,
        onPointerUp = onPointerUp,
        onPointerCancel = onPointerCancel,
    ),
)

private data class SharePointerInputElement(
    val onPointerDown: () -> Unit,
    val onPointerUp: () -> Unit,
    val onPointerCancel: () -> Unit,
) : ModifierNodeElement<SharePointerInputNode>() {
    override fun create(): SharePointerInputNode = SharePointerInputNode(
        onPointerDown = onPointerDown,
        onPointerUp = onPointerUp,
        onPointerCancel = onPointerCancel,
    )

    override fun update(node: SharePointerInputNode) {
        node.onPointerDown = onPointerDown
        node.onPointerUp = onPointerUp
        node.onPointerCancel = onPointerCancel
    }
}

private class SharePointerInputNode(
    var onPointerDown: () -> Unit,
    var onPointerUp: () -> Unit,
    var onPointerCancel: () -> Unit,
) : Modifier.Node(), PointerInputModifierNode {
    private var interactionActive = false

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        if (!interactionActive) {
            if (pointerEvent.changes.any { !it.previousPressed && it.pressed }) {
                interactionActive = true
                onPointerDown()
            }
        } else if (pointerEvent.changes.none { it.pressed }) {
            // Wait until the interrupting gesture finishes before removing the overlay: removing
            // it while a pointer is still down would cancel the grid's scroll/fling gesture.
            interactionActive = false
            onPointerUp()
        }
    }

    override fun onCancelPointerInput() {
        if (interactionActive) {
            interactionActive = false
            onPointerCancel()
        }
    }

    override fun sharePointerInputWithSiblings(): Boolean = true
}
