package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.AppLockTimeout

/**
 * Pure policy engine determining when App Lock must engage upon app foreground resume.
 */
object AppLockPolicy {

    fun shouldLockOnResume(
        appLockEnabled: Boolean,
        hasCredential: Boolean,
        currentlyLocked: Boolean,
        backgroundedAtElapsedMs: Long?,
        resumedAtElapsedMs: Long,
        timeout: AppLockTimeout,
    ): Boolean {
        if (!appLockEnabled || !hasCredential) return false
        if (currentlyLocked) return true
        val bgAt = backgroundedAtElapsedMs ?: return false
        val elapsed = (resumedAtElapsedMs - bgAt).coerceAtLeast(0L)
        return elapsed >= timeout.millis
    }
}
