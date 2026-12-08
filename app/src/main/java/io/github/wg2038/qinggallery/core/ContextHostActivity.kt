package io.github.wg2038.qinggallery.core

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * Walks the context wrapper chain so Compose's themed context still resolves its Activity.
 */
fun Context.findHostActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
