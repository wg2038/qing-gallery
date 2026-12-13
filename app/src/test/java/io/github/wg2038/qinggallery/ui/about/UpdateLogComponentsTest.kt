package io.github.wg2038.qinggallery.ui.about

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.buildColorScheme
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateLogComponentsTest {

    @Test
    fun `unselected tab buttons use 22dp outer and 8dp inner corners`() {
        assertEquals(
            UpdateLogTabCorners(
                topStart = 22.dp,
                topEnd = 8.dp,
                bottomStart = 22.dp,
                bottomEnd = 8.dp,
            ),
            resolveUpdateLogTabTargetCorners(index = 0, count = 2, selected = false),
        )
        assertEquals(
            UpdateLogTabCorners(
                topStart = 8.dp,
                topEnd = 22.dp,
                bottomStart = 8.dp,
                bottomEnd = 22.dp,
            ),
            resolveUpdateLogTabTargetCorners(index = 1, count = 2, selected = false),
        )
    }

    @Test
    fun `selected tab button morphs inner corners to 22dp full capsule`() {
        val fullCapsule = UpdateLogTabCorners(
            topStart = 22.dp,
            topEnd = 22.dp,
            bottomStart = 22.dp,
            bottomEnd = 22.dp,
        )
        assertEquals(fullCapsule, resolveUpdateLogTabTargetCorners(index = 0, count = 2, selected = true))
        assertEquals(fullCapsule, resolveUpdateLogTabTargetCorners(index = 1, count = 2, selected = true))
    }

    @Test
    fun `header gradient preserves hue shift while softening dark-mode highlight across all palettes`() {
        for (palette in QingSeedPalette.entries) {
            for (isDark in listOf(false, true)) {
                val scheme = palette.buildColorScheme(isDark = isDark)
                val colors = resolveUpdateLogHeaderGradientColors(scheme)
                assertEquals(3, colors.size)
                assertEquals(scheme.primaryContainer, colors.first())
                assertNotEquals(
                    "Gradient should stay visible for $palette (dark=$isDark)",
                    colors.first(),
                    colors.last(),
                )
                if (isDark && scheme.tertiaryContainer.luminance() > scheme.primaryContainer.luminance() + 0.1f) {
                    val softenedCeiling = scheme.primaryContainer.luminance() +
                        (scheme.tertiaryContainer.luminance() - scheme.primaryContainer.luminance()) * 0.40f
                    assertTrue(
                        "Dark-mode right stop should be softer than raw tertiaryContainer for $palette",
                        colors.last().luminance() < softenedCeiling,
                    )
                }
            }
        }
    }
}
