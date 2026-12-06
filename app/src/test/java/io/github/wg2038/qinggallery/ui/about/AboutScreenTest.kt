package io.github.wg2038.qinggallery.ui.about

import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseAsset
import io.github.wg2038.qinggallery.domain.update.GitHubReleaseInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AboutScreenTest {

    @Test
    fun `idle update state hides status subtitle`() {
        assertNull(resolveUpdateStatusTextSpec(UpdateInstallState.Idle))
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
