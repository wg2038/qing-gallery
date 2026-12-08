package io.github.wg2038.qinggallery.data.repository

import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class PaletteDefaultMigrationTest {

    private val defaultPalette = QingThemeConfig().palette

    @Test
    fun `untouched install lands on the current default`() {
        assertEquals(defaultPalette, PaletteDefaultMigration.resolve(null, alreadyMigrated = false))
        assertEquals(defaultPalette, PaletteDefaultMigration.resolve(null, alreadyMigrated = true))
    }

    @Test
    fun `legacy default is reinterpreted exactly once`() {
        assertEquals(
            defaultPalette,
            PaletteDefaultMigration.resolve("TealLagoon", alreadyMigrated = false),
        )
        assertEquals(
            QingSeedPalette.TealLagoon,
            PaletteDefaultMigration.resolve("TealLagoon", alreadyMigrated = true),
        )
    }

    @Test
    fun `explicit choices are never overridden`() {
        assertEquals(
            QingSeedPalette.MatchaMoss,
            PaletteDefaultMigration.resolve("MatchaMoss", alreadyMigrated = false),
        )
        assertEquals(
            QingSeedPalette.WarmSun,
            PaletteDefaultMigration.resolve("WarmSun", alreadyMigrated = true),
        )
    }

    @Test
    fun `unknown or stale names fall back to the default`() {
        assertEquals(defaultPalette, PaletteDefaultMigration.resolve("Removed", alreadyMigrated = true))
    }
}
