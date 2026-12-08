package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Lightweight tactile spring press feedback for bento cards and expressive tiles.
 *
 * The scale animation lives in a [Modifier.Node] driven by the same interaction source as the
 * standard Material ripple, so no ripple/state layer is stripped from the control. Pass a null
 * [indication] for controls whose silhouette is not the layout bounds (morphing swatches and
 * segmented tabs), where the default rectangular ripple would paint four sharp corners.
 */
@Composable
fun Modifier.qingSpringPress(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    role: Role? = null,
    indication: Indication? = LocalIndication.current,
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .then(SpringPressElement(interactionSource, pressedScale, enabled))
        .clickable(
            interactionSource = interactionSource,
            indication = indication,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}

private data class SpringPressElement(
    val interactionSource: MutableInteractionSource,
    val pressedScale: Float,
    val enabled: Boolean,
) : ModifierNodeElement<SpringPressNode>() {
    override fun create(): SpringPressNode = SpringPressNode(
        interactionSource = interactionSource,
        pressedScale = pressedScale,
        enabled = enabled,
    )

    override fun update(node: SpringPressNode) {
        node.update(interactionSource = interactionSource, pressedScale = pressedScale, enabled = enabled)
    }
}

private class SpringPressNode(
    private var interactionSource: MutableInteractionSource,
    private var pressedScale: Float,
    private var enabled: Boolean,
) : Modifier.Node(), DrawModifierNode {

    private val scale = Animatable(1f)
    private var observeJob: Job? = null

    override fun onAttach() {
        observeInteractions()
    }

    fun update(
        interactionSource: MutableInteractionSource,
        pressedScale: Float,
        enabled: Boolean,
    ) {
        if (this.interactionSource === interactionSource &&
            this.pressedScale == pressedScale &&
            this.enabled == enabled
        ) {
            return
        }
        this.interactionSource = interactionSource
        this.pressedScale = pressedScale
        this.enabled = enabled
        observeInteractions()
    }

    private fun observeInteractions() {
        observeJob?.cancel()
        observeJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                val target = when (interaction) {
                    is PressInteraction.Press -> if (enabled) pressedScale else 1f
                    is PressInteraction.Release, is PressInteraction.Cancel -> 1f
                    else -> null
                } ?: return@collect
                scale.animateTo(
                    targetValue = target,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessMedium,
                    ),
                )
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val content = this
        scale(scale = scale.value, pivot = center) {
            content.drawContent()
        }
    }

    override fun onDetach() {
        observeJob?.cancel()
        observeJob = null
    }
}
