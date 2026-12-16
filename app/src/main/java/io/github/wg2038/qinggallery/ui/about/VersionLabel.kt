package io.github.wg2038.qinggallery.ui.about

/**
 * Normalizes software version labels for display as `v.MAJOR.MINOR[.PATCH]`, tolerating raw
 * version names, existing `v1.2.3` tags, and already-formatted `v.1.2.3` labels.
 */
internal fun formatSoftwareVersionLabel(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return ""
    val core = when {
        clean.startsWith("v.", ignoreCase = true) -> clean.substring(2)
        clean.startsWith("v", ignoreCase = true) && clean.getOrNull(1)?.isDigit() == true -> clean.substring(1)
        else -> clean
    }
    return if (core.firstOrNull()?.isDigit() == true) "v.$core" else clean
}
