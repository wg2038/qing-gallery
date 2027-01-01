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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceContainerLow,
                        MaterialTheme.colorScheme.surfaceContainerLowest,
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
            ),
    ) {
        OnboardingAmbientBackdrop(modifier = Modifier.fillMaxSize())
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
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
            StaggeredReveal(index = 0) {
                Text(
                    text = stringResource(R.string.onboarding_welcome_label),
                    style = MaterialTheme.typography.displaySmall
                        .emphasized()
                        .copy(
                            fontSize = 40.sp,
                            lineHeight = 44.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.8).sp,
                        ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }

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
                    StaggeredReveal(index = 1) { WelcomeHeroBadge() }

                    Spacer(modifier = Modifier.height(30.dp))

                    StaggeredReveal(index = 2) {
                        Text(
                            text = stringResource(R.string.brand_name_en),
                            style = MaterialTheme.typography.headlineMedium
                                .emphasized()
                                .copy(
                                    fontSize = 32.sp,
                                    lineHeight = 38.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    StaggeredReveal(index = 3) {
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = MaterialShapes.Cookie9Sided.toShape(),
                                color = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = QingIcons.Warning,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.onboarding_denied_hint),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                StaggeredReveal(index = 4, riseDistanceDp = 24) {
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
                        Icon(
                            imageVector = QingIcons.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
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
 * Quiet ambient MaterialShapes backdrop: three large low-contrast organic silhouettes in tonal
 * color roles, with slow opposing motion and a tertiary accent so the otherwise clean onboarding
 * scaffold gains M3E expressiveness without adding any copy.
 */
@Composable
private fun OnboardingAmbientBackdrop(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val cookieShape = MaterialShapes.Cookie9Sided.toShape()
    val sunnyShape = MaterialShapes.Sunny.toShape()
    val cookieSixShape = MaterialShapes.Cookie6Sided.toShape()
    Box(modifier = modifier) {
        AmbientShape(
            shape = cookieShape,
            color = colors.primaryContainer.copy(alpha = 0.16f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 72.dp, y = (-56).dp)
                .size(250.dp),
            rotationRange = 15f,
            scaleRange = 0.06f,
            durationMillis = 18_000,
        )
        AmbientShape(
            shape = sunnyShape,
            color = colors.tertiaryContainer.copy(alpha = 0.15f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-96).dp, y = 88.dp)
                .size(280.dp),
            rotationRange = -18f,
            scaleRange = 0.05f,
            durationMillis = 21_000,
        )
        AmbientShape(
            shape = cookieSixShape,
            color = colors.secondaryContainer.copy(alpha = 0.12f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = (-44).dp, y = 112.dp)
                .size(132.dp),
            rotationRange = 24f,
            scaleRange = 0.08f,
            durationMillis = 15_000,
        )
    }
}

@Composable
private fun AmbientShape(
    shape: androidx.compose.ui.graphics.Shape,
    color: Color,
    modifier: Modifier = Modifier,
    rotationRange: Float,
    scaleRange: Float,
    durationMillis: Int,
) {
    val transition = rememberInfiniteTransition(label = "onboarding_ambient_shape")
    val rotation by transition.animateFloat(
        initialValue = -rotationRange,
        targetValue = rotationRange,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "onboarding_ambient_rotation",
    )
    val scale by transition.animateFloat(
        initialValue = 1f - scaleRange,
        targetValue = 1f + scaleRange,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis * 3 / 2, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "onboarding_ambient_scale",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                rotationZ = rotation
                scaleX = scale
                scaleY = scale
            }
            .background(color = color, shape = shape),
    )
}

/**
 * Layered M3E hero: a soft tonal halo, a slowly breathing tertiary MaterialShapes accent, the
 * official shared morphing loading indicator, and the brand mark centered directly on it. The
 * official loading cadence stays untouched while the surrounding layers add depth.
 */
@Composable
private fun WelcomeHeroBadge(modifier: Modifier = Modifier) {
    val appName = stringResource(R.string.app_name)
    val colors = MaterialTheme.colorScheme
    val haloTransition = rememberInfiniteTransition(label = "welcome_hero_halo")
    val accentRotation by haloTransition.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "welcome_hero_accent_rotation",
    )
    val accentScale by haloTransition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "welcome_hero_accent_scale",
    )
    val accentShape = MaterialShapes.Cookie4Sided.toShape()
    Box(
        modifier = modifier.size(236.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.primaryContainer.copy(alpha = 0.30f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = size.minDimension / 2f,
                        ),
                    )
                },
        )
        Box(
            modifier = Modifier
                .size(214.dp)
                .graphicsLayer {
                    rotationZ = accentRotation
                    scaleX = accentScale
                    scaleY = accentScale
                }
                .background(
                    color = colors.tertiaryContainer.copy(alpha = 0.26f),
                    shape = accentShape,
                ),
        )
        QingMorphingIndicator(
            modifier = Modifier
                .size(200.dp)
                .clearAndSetSemantics { contentDescription = appName },
            color = colors.primaryContainer,
        )
        Icon(
            painter = QingIcons.brandMarkPainter(),
            contentDescription = null,
            tint = colors.onPrimaryContainer,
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
