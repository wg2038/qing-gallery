package io.github.wg2038.qinggallery.ui.about

import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseAsset
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo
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
            listOf("Google Sans Flex", "Outfit", "Plus Jakarta Sans"),
            LicenseAttributions.fonts.map { it.name },
        )
        assertTrue(LicenseAttributions.fonts.all { it.licenseSpdx == "SIL OFL 1.1" })

        val expectedLibraries = listOf(
            "Jetpack Compose & Material 3" to "Apache-2.0",
            "AndroidX Navigation" to "Apache-2.0",
            "AndroidX Room" to "Apache-2.0",
            "AndroidX Paging 3" to "Apache-2.0",
            "AndroidX DataStore" to "Apache-2.0",
            "AndroidX WorkManager" to "Apache-2.0",
            "AndroidX Biometric" to "Apache-2.0",
            "AndroidX ExifInterface" to "Apache-2.0",
            "AndroidX Graphics Shapes" to "Apache-2.0",
            "AndroidX ProfileInstaller" to "Apache-2.0",
            "Kotlinx Coroutines" to "Apache-2.0",
            "AndroidX Media3" to "Apache-2.0",
            "Coil 3" to "Apache-2.0",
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
            UpdateStatusTextSpec(R.string.about_update_status_latest, listOf("1.0.0")),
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
            UpdateStatusTextSpec(R.string.about_update_status_available, listOf("v1.1.0")),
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
            UpdateStatusTextSpec(R.string.about_update_status_ready, listOf("v1.1.0")),
            resolveUpdateStatusTextSpec(UpdateInstallState.ReadyToInstall(release, File("app.apk"))),
        )
        assertEquals(
            UpdateStatusTextSpec(R.string.about_update_status_error, listOf("timeout")),
            resolveUpdateStatusTextSpec(UpdateInstallState.Error("timeout")),
        )
    }
}
