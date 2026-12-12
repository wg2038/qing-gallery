@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.onboarding

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.core.permission.MediaPermissionEvaluator
import kotlinx.coroutines.delay

/**
 * Material 3 Expressive welcome and permission screen.
 *
 * Centered, quiet skeleton: one morphing organic badge, the wordmark, one subtitle line pair,
 * and a single shape-morphing action, with a staggered spring reveal for each block.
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Weighted and nudged up so the block reads as optically centered above the action,
            // not as a mathematically centered group that looks bottom heavy.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .offset(y = (-12).dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    StaggeredReveal(index = 0) { WelcomeHeroBadge() }

                    Spacer(modifier = Modifier.height(30.dp))

                    StaggeredReveal(index = 1) {
                        Text(
                            text = stringResource(R.string.brand_name_en),
                            style = MaterialTheme.typography.displaySmall
                                .emphasized()
                                .copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.5).sp,
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    StaggeredReveal(index = 2) {
                        Text(
                            text = stringResource(R.string.welcome_subtitle),
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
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

                StaggeredReveal(index = 3, riseDistanceDp = 24) {
                    GrantAccessButton(
                        text = if (state.showSettingsFallback) {
                            stringResource(R.string.onboarding_open_settings_cta)
                        } else {
                            stringResource(R.string.onboarding_grant_cta)
                        },
                        onClick = {
                            viewModel.onIntent(PermissionOnboardingIntent.GrantAccessClicked)
                        },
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

/**
 * Spring reveal used by every block of the screen; the small overshoot of the low-damping spring
 * gives the entrance its Expressive character without a visible bounce.
 */
@Composable
private fun StaggeredReveal(
    index: Int,
    modifier: Modifier = Modifier,
    riseDistanceDp: Int = 18,
    content: @Composable () -> Unit,
) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index * 60L)
        started = true
    }
    val translationProgress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "welcome_reveal_translation_$index",
    )
    val alphaProgress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "welcome_reveal_alpha_$index",
    )
    Box(
        modifier = modifier.graphicsLayer {
            alpha = alphaProgress.coerceIn(0f, 1f)
            translationY = (1f - translationProgress) * riseDistanceDp.dp.toPx()
        },
    ) {
        content()
    }
}

/**
 * Brand badge: a continuously rotating MaterialShapes silhouette that walks the official
 * seven-shape M3E loading sequence. The shared indicator has no loading-indicator hold between
 * morph segments, so the brand mark rotates and deforms without ever pausing.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WelcomeHeroBadge(modifier: Modifier = Modifier) {
    val appName = stringResource(R.string.app_name)
    Box(
        modifier = modifier.size(200.dp),
        contentAlignment = Alignment.Center,
    ) {
        QingMorphingIndicator(
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics { contentDescription = appName },
            color = MaterialTheme.colorScheme.primaryContainer,
            rotationDurationMillis = 6500,
            morphDurationMillis = 750,
        )

        Icon(
            painter = QingIcons.brandMarkPainter(),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(68.dp),
        )
    }
}

/**
 * Primary action with M3E shape morphing: a full pill at rest that contracts into a large rounded
 * rectangle while the finger is down, driven by a spring instead of a fixed tween.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GrantAccessButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        contentPadding = PaddingValues(horizontal = 22.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium.emphasized(),
            maxLines = 1,
        )
    }
}
