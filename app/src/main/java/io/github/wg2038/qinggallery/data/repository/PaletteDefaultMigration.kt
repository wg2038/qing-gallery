package io.github.wg2038.qinggallery.data.repository

import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig

/**
 * Resolves the curated palette out of persisted preferences.
 *
 * [LEGACY_DEFAULT_NAME] was the implicit default before the list was reordered; it is reinterpreted
 * as the current default exactly once, so an untouched install follows the new ordering while an
 * explicit choice made afterwards is never overridden.
 */
internal object PaletteDefaultMigration {

    const val LEGACY_DEFAULT_NAME = "TealLagoon"

    fun resolve(storedName: String?, alreadyMigrated: Boolean): QingSeedPalette {
        val stored = storedName?.let { name ->
            QingSeedPalette.entries.firstOrNull { it.name == name }
        }
        val fallback = QingThemeConfig().palette
        if (stored == null) return fallback
        if (!alreadyMigrated && stored == QingSeedPalette.TealLagoon) return fallback
        return stored
    }
}
