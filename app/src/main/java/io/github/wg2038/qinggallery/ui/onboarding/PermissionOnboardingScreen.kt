package io.github.wg2038.qinggallery.ui.onboarding

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveInfoCard
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressivePill
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.core.permission.MediaPermissionEvaluator

/**
 * Pure Material 3 Expressive permission onboarding screen for Android 13+/14+.
 */
@Composable
fun PermissionOnboardingScreen(
    viewModel: PermissionOnboardingViewModel,
    onNavigateToGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val snapshot = MediaPermissionEvaluator.fromGrantResults(
            results = results,
            sdkInt = Build.VERSION.SDK_INT,
        )
        val activity = context as? Activity
        val canRequestAgain = activity != null && MediaPermissionChecker.requiredPermissions().any { perm ->
            ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
        }
        viewModel.onIntent(
            PermissionOnboardingIntent.PermissionResultReceived(
                snapshot = snapshot,
                canRequestAgain = canRequestAgain,
            ),
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val refreshed = MediaPermissionChecker.readSnapshot(context)
                viewModel.onIntent(
                    PermissionOnboardingIntent.LifecyclePermissionRefreshed(refreshed),
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                PermissionOnboardingEffect.LaunchSystemPermissionPrompt -> {
                    permissionLauncher.launch(MediaPermissionChecker.requiredPermissions())
                }

                PermissionOnboardingEffect.OpenAppSettings -> {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    )
                    context.startActivity(intent)
                }

                PermissionOnboardingEffect.NavigateToMainGallery -> {
                    onNavigateToGallery()
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Spacer(modifier = Modifier.height(12.dp))
                OnboardingHeroArtwork()
                Spacer(modifier = Modifier.height(20.dp))

                QingExpressivePill(
                    text = stringResource(R.string.onboarding_badge),
                    leadingIcon = QingIcons.Verified,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(R.string.onboarding_title),
                    style = MaterialTheme.typography.displaySmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.onboarding_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(24.dp))

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    QingExpressiveInfoCard(
                        icon = QingIcons.PhotosLibrary,
                        title = stringResource(R.string.onboarding_feature_local_title),
                        description = stringResource(R.string.onboarding_feature_local_desc),
                        badgeShape = QingExpressiveShapes.cloverEmblem(),
                        badgeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    QingExpressiveInfoCard(
                        icon = QingIcons.Shield,
                        title = stringResource(R.string.onboarding_feature_safe_title),
                        description = stringResource(R.string.onboarding_feature_safe_desc),
                        badgeShape = QingExpressiveShapes.gem(),
                        badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    QingExpressiveInfoCard(
                        icon = QingIcons.AddPhoto,
                        title = stringResource(R.string.onboarding_feature_partial_title),
                        description = stringResource(R.string.onboarding_feature_partial_desc),
                        badgeShape = QingExpressiveShapes.cookieNine(),
                        badgeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnimatedVisibility(
                    visible = state.showSettingsFallback,
                    enter = fadeIn() + expandVertically(),
                ) {
                    Surface(
                        shape = QingShapeTokens.AlbumCard,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_denied_hint),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }

                Button(
                    onClick = {
                        viewModel.onIntent(PermissionOnboardingIntent.GrantAccessClicked)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = QingShapeTokens.Pill,
                    contentPadding = ButtonDefaults.ContentPadding,
                ) {
                    Text(
                        text = if (state.showSettingsFallback) {
                            stringResource(R.string.onboarding_open_settings_cta)
                        } else {
                            stringResource(R.string.onboarding_grant_cta)
                        },
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                    )
                }

                if (!state.showSettingsFallback && state.requestAttemptCount > 0) {
                    FilledTonalButton(
                        onClick = {
                            viewModel.onIntent(PermissionOnboardingIntent.OpenSettingsClicked)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = QingShapeTokens.Pill,
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_open_settings_cta),
                            style = MaterialTheme.typography.labelLarge.emphasized(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeroArtwork(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(88.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(84.dp),
            shape = QingExpressiveShapes.sunnyBadge(),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {}
        Surface(
            modifier = Modifier.size(62.dp),
            shape = QingShapeTokens.AlbumCard,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = QingIcons.brandMarkPainter(),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}
