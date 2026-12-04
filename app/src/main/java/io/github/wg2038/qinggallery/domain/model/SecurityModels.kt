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
    val blockScreenshots: Boolean = false,
)

/**
 * Metadata for an encrypted item isolated inside the app-private Locked Folder.
 */
data class VaultMediaItem(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val mediaType: MediaType,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMillis: Long,
    val originalDateMillis: Long,
    val lockedAtMillis: Long,
)
