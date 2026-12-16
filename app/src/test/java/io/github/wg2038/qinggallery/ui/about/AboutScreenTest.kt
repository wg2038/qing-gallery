package io.github.wg2038.qinggallery.ui.about

import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.data.update.UpdateErrorReason
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseAsset
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AboutScreenTest {

    @Test
    fun `idle update state hides status subtitle`() {
        assertNull(resolveUpdateStatusTextSpec(UpdateInstallState.Idle))
    }

    @Test
    fun `license attributions match real gradle dependencies and omit unused osmdroid`() {
        val names = LicenseAttributions.all.map { it.name }
        assertFalse(names.any { it.contains("osmdroid", ignoreCase = true) })

        assertEquals(listOf("Qing Gallery"), LicenseAttributions.application.map { it.name })
        assertEquals("MIT", LicenseAttributions.application.first().licenseSpdx)

        assertEquals(
            listOf("Google Sans Flex", "Outfit"),
            LicenseAttributions.fonts.map { it.name },
        )
        assertTrue(LicenseAttributions.fonts.all { it.licenseSpdx == "SIL OFL 1.1" })

        val expectedLibraries = listOf(
            "Jetpack Compose & Material 3" to "Apache-2.0",
            "AndroidX Navigation" to "Apache-2.0",
            "AndroidX Room" to "Apache-2.0",
            "AndroidX DataStore" to "Apache-2.0",
            "AndroidX WorkManager" to "Apache-2.0",
            "AndroidX Biometric" to "Apache-2.0",
            "AndroidX ExifInterface" to "Apache-2.0",
            "AndroidX Graphics Shapes" to "Apache-2.0",
            "AndroidX ProfileInstaller" to "Apache-2.0",
            "Kotlinx Coroutines" to "Apache-2.0",
            "AndroidX Media3" to "Apache-2.0",
            "Coil 3" to "Apache-2.0",
            "C2PA Trust List" to "CC-BY-4.0",
            "MaterialKolor" to "MIT",
        )
        assertEquals(
            expectedLibraries,
            LicenseAttributions.libraries.map { it.name to it.licenseSpdx },
        )
    }

    @Test
    fun `active update states expose single-line status specs`() {
        assertEquals(
            UpdateStatusTextSpec(R.string.about_update_status_checking),
            resolveUpdateStatusTextSpec(UpdateInstallState.Checking),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.about_update_status_latest, listOf("v.1.0.0")),
            resolveUpdateStatusTextSpec(UpdateInstallState.UpToDate("1.0.0")),
        )
        val asset = GitHubReleaseAsset(
            name = "app.apk",
            downloadUrl = "",
            sizeBytes = 100L,
        )
        val release = GitHubReleaseInfo(
            tagName = "v1.1.0",
            name = "v1.1.0",
            body = "",
            htmlUrl = "",
            publishedAtIso = "",
            prerelease = false,
            assets = listOf(asset),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.about_update_status_available, listOf("v.1.1.0")),
            resolveUpdateStatusTextSpec(UpdateInstallState.UpdateAvailable(release, asset)),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.about_update_status_downloading, listOf(42)),
            resolveUpdateStatusTextSpec(
                UpdateInstallState.Downloading(
                    release = release,
                    asset = asset,
                    bytesDownloaded = 42L,
                    totalBytes = 100L,
                ),
            ),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.about_update_status_ready, listOf("v.1.1.0")),
            resolveUpdateStatusTextSpec(UpdateInstallState.ReadyToInstall(release, File("app.apk"))),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.about_update_status_error, listOf("timeout")),
            resolveUpdateStatusTextSpec(UpdateInstallState.Error("timeout")),
        )
    }

    @Test
    fun `software version labels normalize to a v dot prefix`() {
        assertEquals("v.1.0.3", formatSoftwareVersionLabel("1.0.3"))
        assertEquals("v.1.0.3", formatSoftwareVersionLabel("v1.0.3"))
        assertEquals("v.1.0.3", formatSoftwareVersionLabel("v.1.0.3"))
        assertEquals("v.1.0.3-debug", formatSoftwareVersionLabel("1.0.3-debug"))
        assertEquals("nightly", formatSoftwareVersionLabel("nightly"))
        assertEquals("", formatSoftwareVersionLabel(""))
    }

    @Test
    fun `isAllowedExternalUrl accepts HTTPS GitHub links and rejects unsafe schemes or hosts`() {
        assertTrue(isAllowedExternalUrl(QingRepoConfig.AUTHOR_PROFILE_URL))
        assertTrue(isAllowedExternalUrl(QingRepoConfig.LICENSE_URL))
        assertTrue(isAllowedExternalUrl("https://github.com/wg2038/qing-gallery/releases/tag/v1.0.0"))
        assertTrue(isAllowedExternalUrl("https://github.com/wg2038/qing-gallery/commit/abcdef1"))
        assertTrue(isAllowedExternalUrl("https://raw.githubusercontent.com/wg2038/qing-gallery/main/README.md"))

        assertFalse(isAllowedExternalUrl(""))
        assertFalse(isAllowedExternalUrl("   "))
        assertFalse(isAllowedExternalUrl("http://github.com/wg2038/qing-gallery"))
        assertFalse(isAllowedExternalUrl("javascript:alert(1)"))
        assertFalse(isAllowedExternalUrl("file:///etc/passwd"))
        assertFalse(isAllowedExternalUrl("content://io.github.wg2038.qinggallery/secret"))
        assertFalse(isAllowedExternalUrl("intent://github.com/#Intent;scheme=https;end"))
        assertFalse(isAllowedExternalUrl("https://evil.example.com/wg2038/qing-gallery"))
        assertFalse(isAllowedExternalUrl("https://github.com.evil.example.com/release"))
        assertFalse(isAllowedExternalUrl("https://evilgithubusercontent.com/asset"))
        assertFalse(isAllowedExternalUrl("https://.githubusercontent.com/asset"))
        assertFalse(isAllowedExternalUrl("https://github.com@evil.example.com/release"))
        assertFalse(isAllowedExternalUrl("https://github.com\\@evil.example.com/release"))
        assertFalse(isAllowedExternalUrl("https://github.com:8443/wg2038/qing-gallery"))
    }

    @Test
    fun `hasUpdateBadge is true only when update is available or ready to install`() {
        val asset = GitHubReleaseAsset(name = "app.apk", downloadUrl = "", sizeBytes = 100L)
        val release = GitHubReleaseInfo(
            tagName = "v1.1.0",
            name = "v1.1.0",
            body = "",
            htmlUrl = "",
            publishedAtIso = "",
            prerelease = false,
            assets = listOf(asset),
        )
        assertFalse(AboutUiState(installState = UpdateInstallState.Idle).hasUpdateBadge)
        assertFalse(AboutUiState(installState = UpdateInstallState.Checking).hasUpdateBadge)
        assertFalse(AboutUiState(installState = UpdateInstallState.UpToDate("1.0.0")).hasUpdateBadge)
        assertFalse(AboutUiState(installState = UpdateInstallState.NoReleases).hasUpdateBadge)
        assertFalse(AboutUiState(installState = UpdateInstallState.CheckFailed).hasUpdateBadge)
        assertTrue(AboutUiState(installState = UpdateInstallState.UpdateAvailable(release, asset)).hasUpdateBadge)
        assertTrue(AboutUiState(installState = UpdateInstallState.ReadyToInstall(release, File("app.apk"))).hasUpdateBadge)
    }

    @Test
    fun `structured update error reasons map to localized string resources`() {
        assertEquals(
            UpdateStatusTextSpec(R.string.update_error_invalid_apk),
            resolveUpdateErrorTextSpec(
                UpdateInstallState.Error(
                    message = "Invalid APK archive header",
                    reason = UpdateErrorReason.INVALID_APK_HEADER,
                ),
            ),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.update_error_signature_mismatch),
            resolveUpdateErrorTextSpec(
                UpdateInstallState.Error(
                    message = "APK signature does not match the installed app",
                    reason = UpdateErrorReason.SIGNATURE_MISMATCH,
                ),
            ),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.update_error_sha256_mismatch),
            resolveUpdateErrorTextSpec(
                UpdateInstallState.Error(
                    message = "APK SHA-256 verification failed",
                    reason = UpdateErrorReason.SHA256_MISMATCH,
                ),
            ),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.update_error_http_fmt, listOf("HTTP 503")),
            resolveUpdateErrorTextSpec(
                UpdateInstallState.Error(
                    message = "HTTP 503",
                    reason = UpdateErrorReason.HTTP_ERROR,
                    detail = "HTTP 503",
                ),
            ),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.update_error_download_failed),
            resolveUpdateErrorTextSpec(
                UpdateInstallState.Error(
                    message = "Download failed",
                    reason = UpdateErrorReason.DOWNLOAD_FAILED,
                    detail = "SocketTimeoutException",
                ),
            ),
        )
    }
}
