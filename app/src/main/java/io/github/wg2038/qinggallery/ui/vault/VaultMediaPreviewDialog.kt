package io.github.wg2038.qinggallery.ui.vault

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import io.github.wg2038.qinggallery.ui.security.findHostActivity
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.qingPredictiveBackCard
import io.github.wg2038.qinggallery.core.designsystem.component.rememberQingPredictiveBackState
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.data.security.KeystoreVaultKeyProvider
import io.github.wg2038.qinggallery.data.vault.VaultVideoDataSource
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

/**
 * Fullscreen zero-disk-trace preview overlay for Locked Folder items:
 * decrypts images strictly into memory and streams encrypted videos via [VaultVideoDataSource].
 */
@OptIn(UnstableApi::class)
@Composable
fun VaultMediaPreviewDialog(
    item: VaultMediaItem,
    vaultRepository: LockedVaultRepository,
    keyProvider: KeystoreVaultKeyProvider,
    onRestoreClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isPreviewActive: Boolean = true,
) {
    val view = LocalView.current
    val backState = rememberQingPredictiveBackState(
        enabled = isPreviewActive,
        onBackCompleted = onDismiss,
    )

    if (!view.isInEditMode && isPreviewActive) {
        DisposableEffect(Unit) {
            val window = view.context.findHostActivity()?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            val prevStatusLight = controller?.isAppearanceLightStatusBars ?: false
            val prevNavLight = controller?.isAppearanceLightNavigationBars ?: false
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
            onDispose {
                controller?.isAppearanceLightStatusBars = prevStatusLight
                controller?.isAppearanceLightNavigationBars = prevNavLight
            }
        }
    }

    LaunchedEffect(isPreviewActive) {
        if (isPreviewActive) {
            backState.snapReset()
        } else if (backState.progress > 0f) {
            backState.animateToComplete()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backState.backdropAlpha(baseAlpha = 1f)))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .qingPredictiveBackCard(backState)
                .background(Color.Black),
        ) {
            if (item.mediaType == MediaType.VIDEO) {
                VaultEncryptedVideoPlayer(
                    item = item,
                    isActive = isPreviewActive,
                    vaultRepository = vaultRepository,
                    keyProvider = keyProvider,
                )
            } else {
                VaultMemoryImagePreview(
                    item = item,
                    vaultRepository = vaultRepository,
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = QingIcons.Back,
                        contentDescription = stringResource(R.string.viewer_back),
                        tint = Color.White,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = onRestoreClick,
                    shape = QingShapeTokens.Pill,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(QingIcons.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.vault_restore_action))
                }
                Button(
                    onClick = onDeleteClick,
                    shape = QingShapeTokens.Pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(QingIcons.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.trash_delete_forever_action))
                }
            }
        }
    }
}

@Composable
private fun VaultMemoryImagePreview(
    item: VaultMediaItem,
    vaultRepository: LockedVaultRepository,
) {
    var decodedBitmap by remember(item.id) { mutableStateOf<ImageBitmap?>(null) }
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
    var offsetY by remember(item.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(item.id) {
        val imageBmp = withContext(Dispatchers.IO) {
            val bytes = vaultRepository.decryptMediaBytes(item.id) ?: return@withContext null
            val rot = runCatching {
                ExifInterface(ByteArrayInputStream(bytes)).rotationDegrees
            }.getOrDefault(0)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val longestEdge = maxOf(bounds.outWidth, bounds.outHeight)
            while (longestEdge / sample > 2048) {
                sample *= 2
            }
            val raw = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return@withContext null
            val oriented = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                val rotated = android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                if (rotated !== raw) raw.recycle()
                rotated
            } else {
                raw
            }
            oriented.asImageBitmap()
        }
        decodedBitmap = imageBmp
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = nextScale
                    if (nextScale > 1.02f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = decodedBitmap
        if (bmp == null) {
            QingExpressiveLoadingIndicator(modifier = Modifier.size(40.dp))
        } else {
            Image(
                bitmap = bmp,
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    },
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VaultEncryptedVideoPlayer(
    item: VaultMediaItem,
    isActive: Boolean,
    vaultRepository: LockedVaultRepository,
    keyProvider: KeystoreVaultKeyProvider,
) {
    val context = LocalContext.current
    val exoPlayer = remember(item.id) {
        val factory = VaultVideoDataSource.Factory(vaultRepository, keyProvider)
        val mediaSource = ProgressiveMediaSource.Factory(factory)
            .createMediaSource(Media3Item.fromUri("qingvault://blob/${item.id}".toUri()))
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaSource(mediaSource)
            prepare()
            playWhenReady = true
        }
    }

    LaunchedEffect(exoPlayer, isActive) {
        exoPlayer.playWhenReady = isActive
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
