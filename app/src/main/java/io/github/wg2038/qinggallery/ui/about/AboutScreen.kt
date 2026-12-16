@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.about

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.Badge
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.data.update.UpdateErrorReason
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import io.github.wg2038.qinggallery.ui.settings.SettingsSectionHeader
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedGroup
import io.github.wg2038.qinggallery.ui.settings.edgeToEdgeListPadding
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure M3E secondary About screen combining unframed fluid hero showcase, space-between developer
 * card (`wg2038`), and segmented version/open-source cards matching Settings styling.
 */
@Composable
fun AboutScreen(
    viewModel: AboutViewModel,
    onNavigateBack: () -> Unit,
    onOpenUpdateLog: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenLicenses: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        var hasSkippedInitialResume = false
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            if (!hasSkippedInitialResume) {
                // Adding the observer right after composition replays ON_RESUME; the view model
                // already ensured the avatar on init, so re-probing here would only queue work on
                // the frames the enter transition is animating.
                hasSkippedInitialResume = true
                return@LifecycleEventObserver
            }
            viewModel.onIntent(AboutIntent.EnsureAvatarLoaded)
            viewModel.onIntent(AboutIntent.ResumePendingInstallIfPermitted)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is AboutEffect.LaunchIntent -> runCatching { context.startActivity(effect.intent) }
                is AboutEffect.OpenUrl -> openUrlExternal(context, effect.url)
                is AboutEffect.ShowMessage -> {
                    val message = if (effect.formatArg != null) {
                        resources.getString(effect.messageRes, effect.formatArg)
                    } else {
                        resources.getString(effect.messageRes)
                    }
                    launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(message)
                    }
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    shape = QingShapeTokens.Pill,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    actionColor = MaterialTheme.colorScheme.primary,
                )
            }
        },
        topBar = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = QingIcons.Back,
                            contentDescription = stringResource(R.string.viewer_back),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.about_title),
                        style = QingTextStyles.mainScreenTitle(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            contentAlignment = Alignment.TopCenter,
        ) {
        LazyColumn(
            contentPadding = edgeToEdgeListPadding(innerPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize(),
        ) {
            item(key = "about_hero") {
                AboutHeroSection()
            }

            item(key = "about_author_spotlight") {
                SettingsSegmentedGroup {
                    item { shape ->
                        AboutAuthorSpotlightCard(
                            shape = shape,
                            avatarFile = state.authorAvatarFile,
                            avatarVersion = state.authorAvatarVersion,
                            onRefreshAvatar = { viewModel.onIntent(AboutIntent.RefreshAvatarClicked) },
                            onOpenProfile = { openUrlExternal(context, QingRepoConfig.AUTHOR_PROFILE_URL) },
                        )
                    }
                }
            }

            item(key = "section_delivery") {
                SettingsSectionHeader(stringResource(R.string.about_section_delivery))
            }

            item(key = "group_releases_open_source") {
                val isUpdating = state.installState is UpdateInstallState.Checking ||
                    state.installState is UpdateInstallState.Downloading
                val updateStatusText = resolveUpdateStatusTextSpec(state.installState)?.let { spec ->
                    if (spec.formatArgs.isEmpty()) {
                        stringResource(spec.resId)
                    } else {
                        stringResource(spec.resId, *spec.formatArgs.toTypedArray())
                    }
                }
                SettingsSegmentedGroup {
                    item { shape ->
                        val trailingState = when {
                            isUpdating -> UpdateRowTrailing.LOADING
                            state.hasUpdateBadge -> UpdateRowTrailing.BADGE
                            else -> UpdateRowTrailing.NONE
                        }
                        AboutSegmentedActionRow(
                            shape = shape,
                            icon = QingIcons.Update,
                            title = stringResource(R.string.about_check_updates),
                            subtitle = updateStatusText,
                            trailing = {
                                val motionScheme = MaterialTheme.motionScheme
                                AnimatedContent(
                                    targetState = trailingState,
                                    transitionSpec = {
                                        (
                                            scaleIn(motionScheme.fastSpatialSpec()) +
                                                fadeIn(motionScheme.fastEffectsSpec())
                                        ) togetherWith (
                                            scaleOut(motionScheme.fastSpatialSpec()) +
                                                fadeOut(motionScheme.fastEffectsSpec())
                                        ) using SizeTransform(clip = false)
                                    },
                                    label = "about_update_trailing",
                                ) { mode ->
                                    when (mode) {
                                        UpdateRowTrailing.LOADING -> QingMorphingIndicator(modifier = Modifier.size(22.dp))
                                        UpdateRowTrailing.BADGE -> Badge()
                                        UpdateRowTrailing.NONE -> Unit
                                    }
                                }
                            },
                            onClick = { viewModel.onIntent(AboutIntent.CheckUpdateClicked) },
                        )
                    }
                    item { shape ->
                        AboutSegmentedActionRow(
                            shape = shape,
                            icon = QingIcons.Commit,
                            title = stringResource(R.string.about_update_log_title),
                            onClick = onOpenUpdateLog,
                        )
                    }
                    item { shape ->
                        AboutSegmentedActionRow(
                            shape = shape,
                            icon = QingIcons.Code,
                            title = stringResource(R.string.about_licenses_title),
                            onClick = onOpenLicenses,
                        )
                    }
                }
            }

        }
        }
    }

    if (state.showUpdateDialog) {
        UpdateAvailableDialog(
            installState = state.installState,
            needsPermissionGuidance = state.needsInstallPermissionGuidance,
            onDownloadClick = { viewModel.onIntent(AboutIntent.DownloadUpdateClicked) },
            onInstallClick = { viewModel.onIntent(AboutIntent.InstallReadyApkClicked) },
            onOpenPermissionSettings = { viewModel.onIntent(AboutIntent.RequestInstallPermissionSettings) },
            onOpenReleasePage = { url -> openUrlExternal(context, url) },
            onDismiss = { viewModel.onIntent(AboutIntent.DismissUpdateDialog) },
        )
    }
}

private enum class UpdateRowTrailing {
    NONE,
    BADGE,
    LOADING,
}

internal data class UpdateStatusTextSpec(
    @param:StringRes val resId: Int,
    val formatArgs: List<Any> = emptyList(),
)

internal fun resolveUpdateStatusTextSpec(state: UpdateInstallState): UpdateStatusTextSpec? = when (state) {
    UpdateInstallState.Idle -> null
    UpdateInstallState.Checking -> UpdateStatusTextSpec(R.string.about_update_status_checking)
    is UpdateInstallState.UpToDate -> UpdateStatusTextSpec(
        resId = R.string.about_update_status_latest,
        formatArgs = listOf(state.currentVersion),
    )
    is UpdateInstallState.UpdateAvailable -> UpdateStatusTextSpec(
        resId = R.string.about_update_status_available,
        formatArgs = listOf(state.release.tagName),
    )
    is UpdateInstallState.Downloading -> UpdateStatusTextSpec(
        resId = R.string.about_update_status_downloading,
        formatArgs = listOf((state.progress * 100f).roundToInt().coerceIn(0, 100)),
    )
    is UpdateInstallState.ReadyToInstall -> UpdateStatusTextSpec(
        resId = R.string.about_update_status_ready,
        formatArgs = listOf(state.release.tagName),
    )
    is UpdateInstallState.Error -> resolveUpdateErrorTextSpec(state)
    UpdateInstallState.NoReleases -> UpdateStatusTextSpec(R.string.about_update_none_available)
    UpdateInstallState.CheckFailed -> UpdateStatusTextSpec(R.string.about_update_check_failed)
}

internal fun resolveUpdateErrorTextSpec(error: UpdateInstallState.Error): UpdateStatusTextSpec =
    when (error.reason) {
        UpdateErrorReason.INVALID_APK_HEADER -> UpdateStatusTextSpec(R.string.update_error_invalid_apk)
        UpdateErrorReason.SIGNATURE_MISMATCH -> UpdateStatusTextSpec(R.string.update_error_signature_mismatch)
        UpdateErrorReason.SHA256_MISMATCH -> UpdateStatusTextSpec(R.string.update_error_sha256_mismatch)
        UpdateErrorReason.HTTP_ERROR -> UpdateStatusTextSpec(
            resId = R.string.update_error_http_fmt,
            formatArgs = listOf(error.detail ?: error.message),
        )
        UpdateErrorReason.DOWNLOAD_FAILED -> {
            if (error.detail == null && error.message.isNotBlank() && error.message != "Download failed") {
                UpdateStatusTextSpec(
                    resId = R.string.about_update_status_error,
                    formatArgs = listOf(error.message),
                )
            } else {
                UpdateStatusTextSpec(R.string.update_error_download_failed)
            }
        }
    }

internal val DEFAULT_ALLOWED_EXTERNAL_HOSTS = setOf("github.com")
internal val DEFAULT_ALLOWED_EXTERNAL_HOST_SUFFIXES = setOf(".githubusercontent.com")

/**
 * Validates that [url] is an HTTPS URL without userinfo or backslash ambiguity whose host matches
 * the allowlist (GitHub and GitHub-owned user content hosts by default).
 */
internal fun isAllowedExternalUrl(
    url: String,
    allowedHosts: Set<String> = DEFAULT_ALLOWED_EXTERNAL_HOSTS,
    allowedHostSuffixes: Set<String> = DEFAULT_ALLOWED_EXTERNAL_HOST_SUFFIXES,
): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty() || trimmed.contains('\\')) return false
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    if (uri.rawUserInfo != null) return false
    if (uri.port != -1 && uri.port != 443) return false
    val host = uri.host?.lowercase(Locale.ROOT) ?: return false
    if (host.isEmpty()) return false
    return host in allowedHosts ||
        allowedHostSuffixes.any { suffix ->
            host.endsWith(suffix) && host.length > suffix.length
        }
}

internal fun openUrlExternal(
    context: Context,
    url: String,
    allowedHosts: Set<String> = DEFAULT_ALLOWED_EXTERNAL_HOSTS,
    allowedHostSuffixes: Set<String> = DEFAULT_ALLOWED_EXTERNAL_HOST_SUFFIXES,
) {
    val trimmed = url.trim()
    if (!isAllowedExternalUrl(trimmed, allowedHosts, allowedHostSuffixes)) return
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, trimmed.toUri()).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
