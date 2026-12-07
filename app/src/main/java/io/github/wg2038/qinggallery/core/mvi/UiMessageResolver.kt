package io.github.wg2038.qinggallery.core.mvi

import android.content.res.Resources

/**
 * Resolves snackbar copy that may either be a plain string resource or a count-dependent plurals
 * resource. Both are `Int` ids, so effect payloads carry the id plus [isPlural] and the UI layer
 * renders "1 item" / "3 items" correctly without branching on the concrete message.
 */
fun Resources.resolveUiMessage(
    resId: Int,
    arg: Int? = null,
    isPlural: Boolean = false,
): String = when {
    isPlural -> getQuantityString(resId, arg ?: 0, arg ?: 0)
    arg != null -> getString(resId, arg)
    else -> getString(resId)
}
