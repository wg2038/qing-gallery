package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeToEdgeListPaddingTest {

    @Test
    fun `bottom and horizontal scaffold insets fold into content padding without duplicating top`() {
        val scaffoldPadding = PaddingValues.Absolute(
            left = 12.dp,
            top = 64.dp,
            right = 48.dp,
            bottom = 24.dp,
        )

        val ltrPadding = computeEdgeToEdgeListPadding(
            scaffoldPadding = scaffoldPadding,
            layoutDirection = LayoutDirection.Ltr,
        )
        assertEquals(28.dp, ltrPadding.calculateStartPadding(LayoutDirection.Ltr))
        assertEquals(8.dp, ltrPadding.calculateTopPadding())
        assertEquals(64.dp, ltrPadding.calculateEndPadding(LayoutDirection.Ltr))
        assertEquals(48.dp, ltrPadding.calculateBottomPadding())

        val rtlPadding = computeEdgeToEdgeListPadding(
            scaffoldPadding = scaffoldPadding,
            layoutDirection = LayoutDirection.Rtl,
        )
        assertEquals(64.dp, rtlPadding.calculateStartPadding(LayoutDirection.Rtl))
        assertEquals(28.dp, rtlPadding.calculateEndPadding(LayoutDirection.Rtl))
        assertEquals(48.dp, rtlPadding.calculateBottomPadding())
    }
}
