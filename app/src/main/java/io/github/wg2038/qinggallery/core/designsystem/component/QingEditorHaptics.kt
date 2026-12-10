package io.github.wg2038.qinggallery.core.designsystem.component

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Shared editor touch feedback, graded through [View.performHapticFeedback].
 *
 * Segment constants require API 34; on API 33 they fall back to the closest
 * legacy constants so the same call sites feel right on both.
 */
object QingEditorHaptics {

    /** Discrete step crossed while dragging a slider or a trim handle. */
    fun tick(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    /** Border hit (start/end/min-span) while dragging; fires once per entry. */
    fun border(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }

    /** Zero snap, straighten magnet lock, tool/segment switch confirmations. */
    fun confirm(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }
}
