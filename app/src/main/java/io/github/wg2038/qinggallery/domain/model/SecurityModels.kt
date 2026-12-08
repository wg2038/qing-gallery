package io.github.wg2038.qinggallery.domain.model

enum class AppLockTimeout(val millis: Long) {
    IMMEDIATE(0L),
    SECONDS_20(20_000L),
    MINUTE_1(60_000L),
    MINUTES_5(300_000L),
    ;

    companion object {
        fun fromStorage(raw: String?): AppLockTimeout =
            entries.firstOrNull { it.name == raw } ?: SECONDS_20
    }
}

/**
 * Local privacy & lock configuration stored separately from exportable UI preferences.
 */
data class PrivacySettings(
    val hasPin: Boolean = false,
    val biometricEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val appLockTimeout: AppLockTimeout = AppLockTimeout.SECONDS_20,
)
