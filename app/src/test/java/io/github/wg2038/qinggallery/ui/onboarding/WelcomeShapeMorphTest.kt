package io.github.wg2038.qinggallery.ui.onboarding

import androidx.graphics.shapes.Morph
import io.github.wg2038.qinggallery.core.designsystem.theme.M3ExpressiveShapes
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the welcome badge morph sequence.
 *
 * The step rotation is carried by the morph progress, so a broken pair would surface as a jump on
 * a cold start where nobody is watching a crash log; every consecutive pair is exercised instead.
 */
class WelcomeShapeMorphTest {

    private val sequence = M3ExpressiveShapes.sequence

    @Test
    fun `sequence keeps the seven expressive silhouettes`() {
        assertTrue("expected the full Material shape family", sequence.size == 7)
    }

    @Test
    fun `every consecutive pair morphs through the full progress range`() {
        val steps = M3ExpressiveShapes.buildMorphSequence()
        assertTrue(steps.size == sequence.size)
        steps.forEachIndexed { index, step ->
            listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { progress ->
                assertTrue(
                    "step $index at $progress should produce geometry",
                    step.morph.asCubics(progress).isNotEmpty(),
                )
                step.centerAt(progress)
            }
        }
    }

    @Test
    fun `shared scale factor stays inside the viewport`() {
        val factor = M3ExpressiveShapes.calculateScaleFactor(sequence)
        assertTrue("factor must be positive and never overflow", factor > 0f && factor <= 1f)
    }

    @Test
    fun `pairwise morphs stay constructible`() {
        sequence.indices.forEach { i ->
            Morph(sequence[i], sequence[(i + 1) % sequence.size])
        }
    }
}
