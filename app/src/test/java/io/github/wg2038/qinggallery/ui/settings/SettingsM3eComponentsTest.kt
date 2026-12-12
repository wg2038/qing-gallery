package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.theme.MorphPolygonShape
import io.github.wg2038.qinggallery.core.designsystem.theme.QingAmoledPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsM3eComponentsTest {

    @Test
    fun `segmented position and corner radii match M3E 24dp outer and 4dp inner spec`() {
        assertEquals(SegmentedItemPosition.SINGLE, resolveSegmentedPosition(0, 1))
        assertEquals(SegmentedItemPosition.FIRST, resolveSegmentedPosition(0, 3))
        assertEquals(SegmentedItemPosition.MIDDLE, resolveSegmentedPosition(1, 3))
        assertEquals(SegmentedItemPosition.LAST, resolveSegmentedPosition(2, 3))

        assertEquals(RoundedCornerShape(24.dp), segmentedItemShape(SegmentedItemPosition.SINGLE))
        assertEquals(
            RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
            segmentedItemShape(SegmentedItemPosition.FIRST),
        )
        assertEquals(RoundedCornerShape(4.dp), segmentedItemShape(SegmentedItemPosition.MIDDLE))
        assertEquals(
            RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 24.dp, bottomEnd = 24.dp),
            segmentedItemShape(SegmentedItemPosition.LAST),
        )
    }

    @Test
    fun `appearance group positions derive from the registered item list`() {
        assertEquals(6, AppearanceGroupKeys.size)
        assertEquals(0, appearancePosition(AppearanceGroupKeys.first()))
        assertEquals(5, appearancePosition(AppearanceGroupKeys.last()))
        assertEquals(SegmentedItemPosition.FIRST, resolveSegmentedPosition(appearancePosition("appearance_dynamic_color"), AppearanceGroupKeys.size))
        assertEquals(SegmentedItemPosition.LAST, resolveSegmentedPosition(appearancePosition("appearance_language"), AppearanceGroupKeys.size))
    }

    @Test
    fun `appearance group hides amoled row in light mode and preserves segmented corners`() {
        val lightKeys = appearanceGroupKeys(showAmoled = false)
        assertEquals(5, lightKeys.size)
        assertTrue("appearance_amoled" !in lightKeys)
        assertEquals(
            SegmentedItemPosition.FIRST,
            resolveSegmentedPosition(appearancePosition("appearance_dynamic_color", lightKeys), lightKeys.size),
        )
        assertEquals(
            SegmentedItemPosition.LAST,
            resolveSegmentedPosition(appearancePosition("appearance_language", lightKeys), lightKeys.size),
        )
        assertEquals(AppearanceGroupKeys, appearanceGroupKeys(showAmoled = true))
    }

    @Test
    fun `trash retention options normalize legacy values into 15, 30, or 60 days`() {
        assertEquals(15, normalizeTrashRetentionOption(7))
        assertEquals(15, normalizeTrashRetentionOption(15))
        assertEquals(30, normalizeTrashRetentionOption(0))
        assertEquals(30, normalizeTrashRetentionOption(30))
        assertEquals(60, normalizeTrashRetentionOption(60))
    }

    @Test
    fun `palette swatch color cache computes once per mode and normalizes amoled in light mode`() {
        PaletteSwatchColorCache.clearForTest()

        val first = PaletteSwatchColorCache.get(
            palette = QingSeedPalette.TealLagoon,
            isDark = false,
            amoled = false,
        )
        val second = PaletteSwatchColorCache.get(
            palette = QingSeedPalette.TealLagoon,
            isDark = false,
            amoled = false,
        )
        assertSame(first, second)
        assertEquals(1, PaletteSwatchColorCache.size())

        // Light mode with amoled = true must reuse the same effective non-AMOLED light key.
        val lightWithAmoledFlag = PaletteSwatchColorCache.get(
            palette = QingSeedPalette.TealLagoon,
            isDark = false,
            amoled = true,
        )
        assertSame(first, lightWithAmoledFlag)
        assertEquals(1, PaletteSwatchColorCache.size())

        val darkAmoled = PaletteSwatchColorCache.get(
            palette = QingSeedPalette.TealLagoon,
            isDark = true,
            amoled = true,
        )
        assertEquals(2, PaletteSwatchColorCache.size())
        assertEquals(QingAmoledPalette.ContainerHighest, darkAmoled.surfaceContainerHighest)
    }

    @Test
    fun `palette swatch shape uses circle and cached cookie nine fast paths at resting endpoints`() {
        assertSame(CircleShape, resolvePaletteSwatchShape(0f))
        assertSame(CircleShape, resolvePaletteSwatchShape(0.001f))
        assertTrue(resolvePaletteSwatchShape(0.999f) is MorphPolygonShape)
        assertTrue(resolvePaletteSwatchShape(1f) is MorphPolygonShape)
        assertTrue(resolvePaletteSwatchShape(0.5f) is MorphPolygonShape)
    }

    @Test
    fun `segmented list height tokens enforce 64dp one-line, 72dp two-line, and 88dp compound baselines`() {
        assertEquals(64.dp, M3eListOneLineMinHeight)
        assertEquals(72.dp, M3eListTwoLineMinHeight)
        assertEquals(88.dp, M3eListCompoundMinHeight)

        assertEquals(64.dp, resolveSettingsListItemMinHeight(null))
        assertEquals(64.dp, resolveSettingsListItemMinHeight(""))
        assertEquals(64.dp, resolveSettingsListItemMinHeight("   "))
        assertEquals(72.dp, resolveSettingsListItemMinHeight("Subtitle"))
    }
}
