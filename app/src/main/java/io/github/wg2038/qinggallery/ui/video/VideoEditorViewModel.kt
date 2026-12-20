package io.github.wg2038.qinggallery.ui.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size as Media3Size
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.Crop
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.media.ImageEditorRenderer
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterSpec
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import io.github.wg2038.qinggallery.domain.usecase.OpticalShader
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
class VideoEditorViewModel(
    private val initialMediaId: Long,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<VideoEditorUiState, VideoEditorIntent, VideoEditorEffect>(
    VideoEditorUiState(
        showMediaPicker = initialMediaId <= 0L,
        isLoading = initialMediaId > 0L,
    ),
) {
    private var exportJob: Job? = null
    private var thumbnailJob: Job? = null
    private var extractFrameJob: Job? = null
    private var pickerObserverJob: Job? = null
    private var thumbnailsLoadedForMediaId: Long = -1L
    private var activeTransformer: Transformer? = null
    private var activeExportToken: Long = 0L
    private var activeExtractToken: Long = 0L
    internal var frameExtractorOverride: (suspend (MediaItem) -> Uri?)? = null

    init {
        if (initialMediaId > 0L) {
            loadInitialVideoById(initialMediaId)
        } else {
            ensureAvailableVideosObserved()
        }
    }

    private fun loadInitialVideoById(mediaId: Long) {
        viewModelScope.launch {
            val found = mediaRepository.getMediaByIds(listOf(mediaId))
                .firstOrNull { !it.isTrashed && it.mediaType == MediaType.VIDEO }
            if (found != null) {
                selectVideo(found)
            } else {
                setState { copy(isLoading = false, showMediaPicker = true) }
                ensureAvailableVideosObserved()
            }
        }
    }

    private fun ensureAvailableVideosObserved() {
        if (pickerObserverJob != null) return
        pickerObserverJob = mediaRepository.observeMediaByType(MediaType.VIDEO)
            .flowOn(dispatchers.default)
            .onEach { videos ->
                setState { copy(availableVideos = videos) }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: VideoEditorIntent) {
        when (intent) {
            is VideoEditorIntent.PickVideo -> {
                setState { copy(showMediaPicker = false) }
                selectVideo(intent.media)
            }
            VideoEditorIntent.OpenMediaPicker -> {
                ensureAvailableVideosObserved()
                setState { copy(showMediaPicker = true) }
            }
            VideoEditorIntent.DismissMediaPicker -> setState { copy(showMediaPicker = false) }
            is VideoEditorIntent.UpdateVideoDimensions -> {
                if (intent.width > 0 && intent.height > 0 &&
                    (currentState.resolvedDisplayWidth != intent.width ||
                        currentState.resolvedDisplayHeight != intent.height)
                ) {
                    setState {
                        copy(
                            resolvedDisplayWidth = intent.width,
                            resolvedDisplayHeight = intent.height,
                        )
                    }
                }
            }
            is VideoEditorIntent.UpdateDurationIfUnknown -> {
                if (intent.durationMs > 0L && currentState.durationMs <= 0L) {
                    setState {
                        copy(
                            durationMs = intent.durationMs,
                            trimStartMs = 0L,
                            trimEndMs = intent.durationMs,
                        )
                    }
                    val media = currentState.selectedMedia
                    if (media != null && thumbnailsLoadedForMediaId != media.id) {
                        loadTimelineThumbnails(media, intent.durationMs)
                    }
                }
            }
            is VideoEditorIntent.UpdateTrimRange -> {
                val maxDur = currentState.durationMs.coerceAtLeast(1000L)
                val minSpan = 300L.coerceAtMost(maxDur)
                val start = intent.startMs.coerceIn(0L, (maxDur - minSpan).coerceAtLeast(0L))
                val end = intent.endMs.coerceIn(start + minSpan, maxDur)
                setState { copy(trimStartMs = start, trimEndMs = end) }
                if (currentState.currentPositionMs !in start..end) {
                    setState { copy(currentPositionMs = start) }
                    sendEffect(VideoEditorEffect.SeekPlayerTo(start))
                }
            }
            is VideoEditorIntent.UpdatePlaybackPosition -> {
                setState {
                    copy(
                        currentPositionMs = intent.positionMs,
                        isPlaying = intent.playing,
                    )
                }
            }
            is VideoEditorIntent.SetMuteAudio -> setState { copy(muteAudio = intent.mute) }
            VideoEditorIntent.CyclePlaybackSpeed -> {
                setState { copy(playbackSpeed = nextVideoPlaybackSpeed(playbackSpeed)) }
            }
            VideoEditorIntent.Rotate90Clockwise -> {
                setState { rotated90ClockwiseWithCrop() }
            }
            is VideoEditorIntent.SelectCropPreset -> {
                setState { withCropPreset(intent.preset) }
            }
            VideoEditorIntent.SwapCropAspect -> {
                setState { withSwappedCropAspect() }
            }
            is VideoEditorIntent.UpdateCropDrag -> {
                setState {
                    copy(
                        cropRect = cropRect.adjustedBy(
                            handle = intent.handle,
                            dxFraction = intent.dxFraction,
                            dyFraction = intent.dyFraction,
                            lockedAspect = cropAspect.resolveRatio(displayAspect),
                            imageAspect = displayAspect,
                        ),
                    )
                }
            }
            VideoEditorIntent.ToggleFlipHorizontal -> {
                setState { applyVideoFlipHorizontal(this) }
            }
            is VideoEditorIntent.SelectTab -> setState { copy(activeTab = intent.tab) }
            is VideoEditorIntent.SetComparingOriginal -> {
                setState { copy(isComparingOriginal = intent.active) }
            }
            is VideoEditorIntent.SelectFilterPreset -> {
                setState { copy(filterPreset = intent.preset) }
            }
            is VideoEditorIntent.SetFilterIntensity -> {
                setState { copy(filterIntensity = intent.intensity.coerceIn(0f, 1f)) }
            }
            is VideoEditorIntent.SelectAdjustKind -> {
                setState { copy(activeAdjustKind = intent.kind) }
            }
            is VideoEditorIntent.UpdateAdjustmentValue -> {
                val updated = withVideoAdjustmentValue(
                    currentState.adjustments,
                    intent.kind,
                    intent.value,
                )
                setState { copy(adjustments = updated) }
            }
            is VideoEditorIntent.SelectExportResolution -> {
                setState { copy(exportResolution = intent.resolution) }
            }
            VideoEditorIntent.ResetAllEdits -> {
                setState {
                    copy(
                        trimStartMs = 0L,
                        trimEndMs = durationMs,
                        currentPositionMs = 0L,
                        muteAudio = false,
                        playbackSpeed = 1f,
                        rotationQuarterTurns = 0,
                        cropRect = NormalizedCropRect(),
                        cropAspect = CropAspectPreset.FREE,
                        flipHorizontal = false,
                        filterPreset = EditorFilterPreset.ORIGINAL,
                        filterIntensity = 1f,
                        adjustments = EditorAdjustments(),
                        exportResolution = VideoExportResolution.ORIGINAL,
                        isComparingOriginal = false,
                    )
                }
                sendEffect(VideoEditorEffect.SeekPlayerTo(0L))
            }
            is VideoEditorIntent.SeekTo -> {
                val clamped = intent.positionMs.coerceIn(0L, currentState.durationMs.coerceAtLeast(0L))
                setState { copy(currentPositionMs = clamped) }
                sendEffect(VideoEditorEffect.SeekPlayerTo(clamped))
            }
            VideoEditorIntent.TogglePlayPause -> {
                sendEffect(VideoEditorEffect.SetPlayerPlaying(!currentState.isPlaying))
            }
            VideoEditorIntent.ExtractCurrentFrame -> extractCurrentFrame()
            VideoEditorIntent.ExportTrimmedVideo -> startTransformerExport()
            VideoEditorIntent.CancelExport -> {
                activeExportToken++
                exportJob?.cancel()
                try {
                    activeTransformer?.cancel()
                } catch (_: RuntimeException) {
                    // Transformer already stopped.
                }
                activeTransformer = null
                setState { copy(isExportingVideo = false, exportProgressPercent = 0) }
            }
        }
    }

    private fun selectVideo(media: MediaItem) {
        activeExportToken++
        exportJob?.cancel()
        exportJob = null
        try {
            activeTransformer?.cancel()
        } catch (_: RuntimeException) {
            // Transformer already stopped.
        }
        activeTransformer = null

        activeExtractToken++
        extractFrameJob?.cancel()
        extractFrameJob = null
        thumbnailJob?.cancel()
        thumbnailsLoadedForMediaId = -1L
        val dur = media.durationMillis.coerceAtLeast(0L)
        setState {
            copy(
                selectedMedia = media,
                durationMs = dur,
                currentPositionMs = 0L,
                trimStartMs = 0L,
                trimEndMs = dur,
                muteAudio = false,
                playbackSpeed = 1f,
                rotationQuarterTurns = 0,
                cropRect = NormalizedCropRect(),
                cropAspect = CropAspectPreset.FREE,
                flipHorizontal = false,
                filterPreset = EditorFilterPreset.ORIGINAL,
                filterIntensity = 1f,
                adjustments = EditorAdjustments(),
                exportResolution = VideoExportResolution.ORIGINAL,
                isComparingOriginal = false,
                activeTab = VideoEditorTab.TRIM,
                timelineThumbnails = emptyList(),
                resolvedDisplayWidth = 0,
                resolvedDisplayHeight = 0,
                isLoadingThumbnails = dur > 0L,
                isExtractingFrame = false,
                isExportingVideo = false,
                exportProgressPercent = 0,
                isLoading = false,
            )
        }
        // Previous thumbnails are only removed from state above, not recycled:
        // Compose may still be mid-frame with them when the switch happens.
        if (dur > 0L) {
            loadTimelineThumbnails(media, dur)
        }
    }

    private fun loadTimelineThumbnails(media: MediaItem, durationMs: Long) {
        thumbnailsLoadedForMediaId = media.id
        thumbnailJob?.cancel()
        setState { copy(isLoadingThumbnails = true) }

        thumbnailJob = viewModelScope.launch {
            // Frames publish one by one as the retriever produces them: the strip's first slot
            // fills almost immediately instead of the whole timeline sitting blank until the
            // slowest CLOSEST_SYNC extraction lands. `publishedCount` tracks how many collected
            // bitmaps state already owns, so cancellation only recycles frames never handed over
            // (published ones follow the drop-from-state-to-GC path, never a mid-draw recycle).
            val collected = mutableListOf<Bitmap>()
            var publishedCount = 0
            suspend fun publishCollected() {
                if (currentState.selectedMedia?.id == media.id) {
                    setState {
                        copy(
                            timelineThumbnails = collected.toList(),
                            isLoadingThumbnails = false,
                        )
                    }
                    publishedCount = collected.size
                }
            }
            try {
                withContext(dispatchers.io) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, media.contentUri.toUri())
                        val effectiveDuration = durationMs.takeIf { it > 0L }
                            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull()
                                ?.coerceAtLeast(1L)
                            ?: return@withContext

                        val frameCount = FILMSTRIP_FRAME_COUNT
                        for (idx in 0 until frameCount) {
                            if (!isActive) break
                            val timeUs = ((effectiveDuration * (idx + 0.5)) / frameCount).toLong() * 1000L
                            val scaled = retriever.getScaledFrameAtTime(
                                timeUs,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                160,
                                160,
                            ) ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                ?.let { raw ->
                                    val thumb = raw.scale(120, 120)
                                    if (thumb !== raw) raw.recycle()
                                    thumb
                                }
                            if (scaled != null) {
                                collected += scaled
                                withContext(dispatchers.main) { publishCollected() }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: IOException) {
                        // Keep whatever frames landed; the final publish below surfaces them.
                    } catch (_: RuntimeException) {
                        // A retriever failure mid-strip must not blank the frames already shown.
                    } finally {
                        try {
                            retriever.release()
                        } catch (_: RuntimeException) {
                            // Retriever already released or in an invalid native state.
                        }
                    }
                }
            } catch (ce: CancellationException) {
                collected.drop(publishedCount).forEach { if (!it.isRecycled) it.recycle() }
                throw ce
            }
            if (!isActive) {
                collected.drop(publishedCount).forEach { if (!it.isRecycled) it.recycle() }
                return@launch
            }
            if (currentState.selectedMedia?.id == media.id) {
                // The final publish also covers the zero-frame and mid-strip-failure cases, so
                // the loading flag always settles.
                publishCollected()
            } else {
                // A picker switch made this run stale: recycle every frame never handed to state.
                collected.drop(publishedCount).forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    private fun extractCurrentFrame() {
        val media = currentState.selectedMedia ?: return
        if (currentState.isExtractingFrame) return
        val myToken = ++activeExtractToken
        val positionUs = currentState.currentPositionMs.coerceAtLeast(0L) * 1000L
        val rotationDeg = currentState.rotationDegrees
        val flip = currentState.flipHorizontal
        val cropRect = currentState.cropRect
        // Snapshot the WYSIWYG colour state (filter + adjustments) up front so
        // the extracted frame matches the preview even if the user keeps
        // dragging sliders while the retriever runs.
        val colorMatrix = currentState.colorMatrix4x5.copyOf()
        val opticalSpec = ImageEditorMath.effectiveOpticalSpec(
            currentState.filterPreset,
            currentState.filterIntensity,
        )
        setState { copy(isExtractingFrame = true) }
        sendEffect(VideoEditorEffect.SetPlayerPlaying(false))

        extractFrameJob?.cancel()
        extractFrameJob = viewModelScope.launch {
            try {
                val override = frameExtractorOverride
                val saved = if (override != null) {
                    override(media)
                } else withContext(dispatchers.io) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, media.contentUri.toUri())
                        extractStillFrameWithOomFallback(
                            decodeAtMaxEdge = { maxEdgePx ->
                                retriever.getScaledFrameAtTime(
                                    positionUs,
                                    MediaMetadataRetriever.OPTION_CLOSEST,
                                    maxEdgePx,
                                    maxEdgePx,
                                ) ?: retriever.getScaledFrameAtTime(
                                    positionUs,
                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    maxEdgePx,
                                    maxEdgePx,
                                ) ?: if (maxEdgePx >= VIDEO_FRAME_EXTRACT_EDGE_STEPS.first()) {
                                    retriever.getFrameAtTime(
                                        positionUs,
                                        MediaMetadataRetriever.OPTION_CLOSEST,
                                    ) ?: retriever.getFrameAtTime(
                                        positionUs,
                                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    )
                                } else {
                                    null
                                }
                            },
                            processAndSave = { rawFrame ->
                                var working: Bitmap = rawFrame
                                fun swapWorking(next: Bitmap) {
                                    val prev = working
                                    working = next
                                    if (prev !== next && !prev.isRecycled) {
                                        prev.recycle()
                                    }
                                }
                                try {
                                    if (rotationDeg != 0 || flip) {
                                        val current = working
                                        val matrix = Matrix().apply {
                                            if (flip) postScale(-1f, 1f)
                                            if (rotationDeg != 0) postRotate(rotationDeg.toFloat())
                                        }
                                        val oriented = Bitmap.createBitmap(
                                            current,
                                            0,
                                            0,
                                            current.width,
                                            current.height,
                                            matrix,
                                            true,
                                        )
                                        swapWorking(oriented)
                                    }
                                    // Crop in display-oriented coordinates, after rotation/flip and before
                                    // the colour passes, so the saved still matches the preview framing.
                                    val preCrop = working
                                    if (!cropRect.isFullFrame && preCrop.width > 0 && preCrop.height > 0) {
                                        val cropX = (preCrop.width * cropRect.left).roundToInt()
                                            .coerceIn(0, preCrop.width - 1)
                                        val cropY = (preCrop.height * cropRect.top).roundToInt()
                                            .coerceIn(0, preCrop.height - 1)
                                        val cropW = (preCrop.width * cropRect.width).roundToInt()
                                            .coerceIn(1, preCrop.width - cropX)
                                        val cropH = (preCrop.height * cropRect.height).roundToInt()
                                            .coerceIn(1, preCrop.height - cropY)
                                        val cropped = Bitmap.createBitmap(preCrop, cropX, cropY, cropW, cropH)
                                        swapWorking(cropped)
                                    }
                                    // Optical order, mirroring the preview shaders: vignette
                                    // multiplies into RGB before the colour matrix, then tone
                                    // rolloff and grain run on the filtered frame.
                                    if (opticalSpec != null) {
                                        val current = working
                                        if (!current.isMutable) {
                                            val mutableCopy: Bitmap? = current.copy(Bitmap.Config.ARGB_8888, true)
                                            if (mutableCopy == null) {
                                                throw OutOfMemoryError("Failed to allocate mutable video frame copy")
                                            }
                                            swapWorking(mutableCopy)
                                        }
                                        ImageEditorRenderer.applyVignetteInPlace(working, opticalSpec)
                                    }
                                    if (!ImageEditorMath.isIdentityColorMatrix4x5(colorMatrix)) {
                                        val current = working
                                        val filtered = createBitmap(
                                            current.width,
                                            current.height,
                                            Bitmap.Config.ARGB_8888,
                                        )
                                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                            colorFilter = ColorMatrixColorFilter(ColorMatrix(colorMatrix))
                                        }
                                        Canvas(filtered).drawBitmap(current, 0f, 0f, paint)
                                        swapWorking(filtered)
                                    }
                                    if (opticalSpec != null) {
                                        ImageEditorRenderer.applyToneRolloffAndGrainInPlace(working, opticalSpec)
                                    }
                                    MediaStoreExportHelper.saveBitmapToPictures(
                                        context = appContext,
                                        bitmap = working,
                                        filePrefix = "QING_FRAME",
                                    )
                                } finally {
                                    if (!working.isRecycled) {
                                        working.recycle()
                                    }
                                }
                            },
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: IOException) {
                        null
                    } catch (_: RuntimeException) {
                        null
                    } catch (_: OutOfMemoryError) {
                        null
                    } finally {
                        try {
                            retriever.release()
                        } catch (_: RuntimeException) {
                            // Retriever already released or in an invalid native state.
                        }
                    }
                }
                if (activeExtractToken == myToken && currentState.selectedMedia?.id == media.id) {
                    if (saved != null) {
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                    } else {
                        sendEffect(VideoEditorEffect.ShowMessage(R.string.video_frame_failed))
                    }
                }
            } finally {
                if (activeExtractToken == myToken && currentState.selectedMedia?.id == media.id) {
                    setState { copy(isExtractingFrame = false) }
                }
            }
        }
    }

    private fun startTransformerExport() {
        val media = currentState.selectedMedia ?: return
        if (currentState.isExportingVideo) return
        val token = ++activeExportToken
        val durationMs = currentState.durationMs
        val startMs = currentState.trimStartMs
        val endMs = currentState.trimEndMs
        val mute = currentState.muteAudio
        val speed = currentState.playbackSpeed
        val rotationDeg = currentState.rotationDegrees
        val flip = currentState.flipHorizontal
        val cropRect = currentState.cropRect
        val colorMatrix = currentState.colorMatrix4x5.copyOf()
        val opticalSpec = ImageEditorMath.effectiveOpticalSpec(
            currentState.filterPreset,
            currentState.filterIntensity,
        )
        val hasVisualEdits = currentState.hasVisualEdits
        val trimOnly = currentState.isTrimOnlyExport
        val rotationQuarterTurns = currentState.rotationQuarterTurns
        val exportResolution = currentState.exportResolution
        setState { copy(isExportingVideo = true, exportProgressPercent = 0) }
        sendEffect(VideoEditorEffect.SetPlayerPlaying(false))

        exportJob = viewModelScope.launch(dispatchers.main) {
            var tempOut: File? = null
            var exitingAfterExport = false
            try {
                val sourceUri = media.contentUri.toUri()
                val (displayWidth, displayHeight) = withContext(dispatchers.io) {
                    probeDisplayedVideoSize(
                        sourceUri = sourceUri,
                        fallbackWidth = media.width,
                        fallbackHeight = media.height,
                    )
                }
                val exportSize = resolveVideoExportSize(
                    sourceWidth = displayWidth,
                    sourceHeight = displayHeight,
                    rotationQuarterTurns = rotationQuarterTurns,
                    resolution = exportResolution,
                    cropRect = cropRect,
                )
                val outputFile = withContext(dispatchers.io) {
                    val exportDir = File(appContext.cacheDir, "video_export").apply { mkdirs() }
                    File(exportDir, "trim_${System.currentTimeMillis()}.mp4").also { output ->
                        if (output.exists()) output.delete()
                    }
                }
                tempOut = outputFile
                val success = runTransformerAsync(
                    sourceUri = media.contentUri.toUri(),
                    outputFile = outputFile,
                    durationMs = durationMs,
                    startMs = startMs,
                    endMs = endMs,
                    muteAudio = mute,
                    playbackSpeed = speed,
                    rotationDegreesCw = rotationDeg,
                    flipHorizontal = flip,
                    colorMatrix4x5 = colorMatrix,
                    opticalSpec = opticalSpec,
                    exportSize = exportSize,
                    cropRect = cropRect,
                    trimOnly = trimOnly,
                    hasVisualEdits = hasVisualEdits,
                )
                if (!success) {
                    if (activeExportToken == token) {
                        sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_failed))
                    }
                    return@launch
                }
                val savedUri = withContext(dispatchers.io) {
                    MediaStoreExportHelper.saveVideoFileToMovies(
                        context = appContext,
                        sourceFile = outputFile,
                        filePrefix = "QING_TRIM",
                    )
                }
                if (savedUri != null) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    if (activeExportToken == token) {
                        exitingAfterExport = true
                        sendEffect(VideoEditorEffect.VideoExportedExit)
                    }
                } else if (activeExportToken == token) {
                    sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_failed))
                }
            } catch (ce: CancellationException) {
                // User cancelled: keep propagating cancellation after the finally cleanup.
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Video export failed", t)
                if (activeExportToken == token) {
                    sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_failed))
                }
            } finally {
                val staleOutput = tempOut
                if (staleOutput != null) {
                    withContext(NonCancellable + dispatchers.io) {
                        if (staleOutput.exists() && !staleOutput.delete()) {
                            staleOutput.deleteOnExit()
                        }
                    }
                }
                if (activeExportToken == token) {
                    activeTransformer = null
                    setState { resolveExportFinallyState(this, exitingAfterExport) }
                }
            }
        }
    }

    /**
     * Probes the video container for its encoded dimensions and rotation metadata
     * so portrait videos (e.g. 3840x2160 with 90°/270° rotation) always resize
     * against their display-oriented axes even when cached Room rows predate
     * orientation normalization.
     */
    private fun probeDisplayedVideoSize(
        sourceUri: Uri,
        fallbackWidth: Int,
        fallbackHeight: Int,
    ): Pair<Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, sourceUri)
            val rawW = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
            )?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
            )?.toIntOrNull() ?: 0
            if (rawW > 0 && rawH > 0) {
                val rotation = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
                )?.toIntOrNull() ?: 0
                resolveDisplayedVideoSize(rawW, rawH, rotation)
            } else {
                fallbackWidth to fallbackHeight
            }
        } catch (_: Exception) {
            fallbackWidth to fallbackHeight
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    @OptIn(ExperimentalApi::class)
    private suspend fun runTransformerAsync(
        sourceUri: Uri,
        outputFile: File,
        durationMs: Long,
        startMs: Long,
        endMs: Long,
        muteAudio: Boolean,
        playbackSpeed: Float,
        rotationDegreesCw: Int,
        flipHorizontal: Boolean,
        colorMatrix4x5: FloatArray,
        opticalSpec: EditorFilterSpec?,
        exportSize: Pair<Int, Int>?,
        cropRect: NormalizedCropRect = NormalizedCropRect(),
        trimOnly: Boolean,
        hasVisualEdits: Boolean,
    ): Boolean = suspendCancellableCoroutine { cont ->
        val progressHolder = ProgressHolder()
        var pollJob: Job? = null

        val transformer = Transformer.Builder(appContext)
            // Media3 1.3.0 name for the lossless MP4 edit-list trim path
            // (renamed experimentalSetMp4EditListTrimEnabled in later releases).
            // Only a pure trim may take it; any visual/speed/mute/resize change
            // forces a full re-encode below.
            .experimentalSetTrimOptimizationEnabled(trimOnly)
            .addListener(
                object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        pollJob?.cancel()
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        Log.e(TAG, "Transformer export error (code=${exportException.errorCode})", exportException)
                        pollJob?.cancel()
                        if (cont.isActive) cont.resume(false)
                    }
                },
            )
            .build()
        // Assign before starting so the poller below can never observe a null
        // transformer and exit (or read a stale one from a previous export).
        activeTransformer = transformer

        val mediaBuilder = Media3Item.Builder().setUri(sourceUri)
        val hasTrimRange = startMs > 0L || (durationMs > 0L && endMs in (startMs + 1L) until durationMs)
        if (hasTrimRange && endMs > startMs) {
            mediaBuilder.setClippingConfiguration(
                Media3Item.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build(),
            )
        }

        val videoEffects = mutableListOf<Effect>()
        val audioProcessors = mutableListOf<AudioProcessor>()

        // Mirror first, then rotate — the same order the preview applies via
        // graphicsLayer. Media3 rotation is CCW ( GL y-up ), hence conversion.
        val normalizedCw = ((rotationDegreesCw % 360) + 360) % 360
        if (normalizedCw != 0 || flipHorizontal) {
            val ccwDegrees = ((360 - normalizedCw) % 360).toFloat()
            videoEffects += ScaleAndRotateTransformation.Builder()
                .setScale(if (flipHorizontal) -1f else 1f, 1f)
                .setRotationDegrees(ccwDegrees)
                .build()
        }

        // Crop after scale/rotate so its coordinates live in the displayed frame the preview
        // shows, and before Presentation so the cropped frame is sized to the export target.
        if (!cropRect.isFullFrame) {
            val ndc = videoCropRectToNdc(cropRect)
            videoEffects += Crop(ndc.left, ndc.right, ndc.bottom, ndc.top)
        }

        exportSize?.let { (targetWidth, targetHeight) ->
            videoEffects += Presentation.createForWidthAndHeight(
                targetWidth,
                targetHeight,
                Presentation.LAYOUT_SCALE_TO_FIT,
            )
        }

        if (opticalSpec != null) {
            // The GLSL program applies vignette before its colour-matrix
            // uniform, so the plain RgbMatrix stage must not also run.
            videoEffects += OpticalFilterEffect(colorMatrix4x5, opticalSpec)
        } else if (!ImageEditorMath.isIdentityColorMatrix4x5(colorMatrix4x5)) {
            videoEffects += FixedColorMatrixEffect(colorMatrix4x5)
        }

        if (abs(playbackSpeed - 1f) > 0.01f) {
            videoEffects += SpeedChangeEffect(playbackSpeed)
            if (!muteAudio) {
                audioProcessors += SonicAudioProcessor().apply {
                    setSpeed(playbackSpeed)
                }
            }
        }

        val edited = EditedMediaItem.Builder(mediaBuilder.build())
            .setRemoveAudio(muteAudio)
            .setEffects(Effects(audioProcessors, videoEffects))
            .build()

        cont.invokeOnCancellation {
            pollJob?.cancel()
            try {
                transformer.cancel()
            } catch (_: RuntimeException) {
                // Transformer already stopped.
            }
        }
        val started = try {
            if (hasVisualEdits) {
                // Colour/geometry effects on (possibly HDR) input: tone-map
                // HDR to SDR through OpenGL so the matrix cannot blow out to
                // washed-out whites. SDR inputs are unaffected.
                val composition = Composition.Builder(EditedMediaItemSequence.Builder(edited).build())
                    .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                    .build()
                transformer.start(composition, outputFile.absolutePath)
            } else {
                transformer.start(edited, outputFile.absolutePath)
            }
            true
        } catch (e: RuntimeException) {
            Log.e(TAG, "Transformer failed to start", e)
            false
        }
        if (!started) {
            if (cont.isActive) cont.resume(false)
        } else {
            pollJob = viewModelScope.launch(dispatchers.main) {
                while (isActive && cont.isActive) {
                    val t = activeTransformer ?: break
                    val state = t.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        setState { copy(exportProgressPercent = progressHolder.progress.coerceIn(0, 99)) }
                    }
                    delay(150L)
                }
            }
        }
    }

    override fun onCleared() {
        activeExportToken++
        thumbnailJob?.cancel()
        extractFrameJob?.cancel()
        pickerObserverJob?.cancel()
        exportJob?.cancel()
        try {
            activeTransformer?.cancel()
        } catch (_: RuntimeException) {
            // Transformer already stopped.
        }
        setState { copy(timelineThumbnails = emptyList()) }
    }

    private companion object {
        const val TAG = "VideoEditorViewModel"
        const val FILMSTRIP_FRAME_COUNT = 8
    }
}

/**
 * Applies a screen-space horizontal flip to [state]. Because preview and export
 * evaluate scale-then-rotate (`R_theta * F_x`), flipping horizontally after an
 * odd quarter-turn (90° or 270°) requires `F_x * R_90 = R_270 * F_x` — i.e.,
 * adding 2 quarter-turns keeps `rotationQuarterTurns` non-negative and coherent
 * with `animatedRotation` and `% 4` semantics.
 */
internal val VIDEO_FRAME_EXTRACT_EDGE_STEPS = intArrayOf(4096, 2048)

internal inline fun extractStillFrameWithOomFallback(
    edgeSteps: IntArray = VIDEO_FRAME_EXTRACT_EDGE_STEPS,
    decodeAtMaxEdge: (maxEdgePx: Int) -> Bitmap?,
    processAndSave: (Bitmap) -> Uri?,
): Uri? {
    for (maxEdge in edgeSteps) {
        var decoded: Bitmap? = null
        try {
            decoded = decodeAtMaxEdge(maxEdge) ?: return null
            return processAndSave(decoded)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: OutOfMemoryError) {
            // Step down to the next max-edge budget and retry.
        } finally {
            decoded?.let { if (!it.isRecycled) it.recycle() }
        }
    }
    return null
}

internal fun resolveExportFinallyState(
    state: VideoEditorUiState,
    exitingAfterExport: Boolean,
): VideoEditorUiState =
    if (exitingAfterExport) {
        state.copy(exportProgressPercent = 100)
    } else {
        state.copy(isExportingVideo = false, exportProgressPercent = 0)
    }

internal fun applyVideoFlipHorizontal(state: VideoEditorUiState): VideoEditorUiState {
    val adjustedTurns = if ((state.rotationQuarterTurns % 2) != 0) {
        state.rotationQuarterTurns + 2
    } else {
        state.rotationQuarterTurns
    }
    val mirroredCrop = if (state.cropRect.isFullFrame) {
        state.cropRect
    } else {
        NormalizedCropRect(
            left = (1f - state.cropRect.right).coerceIn(0f, 1f),
            top = state.cropRect.top,
            right = (1f - state.cropRect.left).coerceIn(0f, 1f),
            bottom = state.cropRect.bottom,
        )
    }
    return state.copy(
        flipHorizontal = !state.flipHorizontal,
        rotationQuarterTurns = adjustedTurns,
        cropRect = mirroredCrop,
    )
}

/**
 * Media3 `RgbMatrix` backed by the shared 4x5 editor matrix. The default
 * `toGlShaderProgram` in `RgbMatrix` uploads [glMatrix] (column-major,
 * translations normalized to 0..1) as the shader's colour transform.
 */
@OptIn(UnstableApi::class)
private class FixedColorMatrixEffect(colorMatrix4x5: FloatArray) : RgbMatrix {
    private val matrix4x5: FloatArray = colorMatrix4x5.copyOf()
    private val glMatrix: FloatArray =
        ImageEditorMath.colorMatrix4x5ToGlColumnMajor4x4(colorMatrix4x5)

    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray =
        glMatrix.copyOf()

    override fun isNoOp(width: Int, height: Int): Boolean =
        ImageEditorMath.isIdentityColorMatrix4x5(matrix4x5)
}

/**
 * Master-optic export effect: one GLSL pass mirroring the AGSL preview
 * (vignette, colour matrix, tone rolloff, animated grain) so export matches
 * what the TextureView preview showed.
 */
@OptIn(UnstableApi::class)
private class OpticalFilterEffect(
    colorMatrix4x5: FloatArray,
    private val spec: EditorFilterSpec,
) : GlEffect {
    private val glMatrix: FloatArray =
        ImageEditorMath.colorMatrix4x5ToGlColumnMajor4x4(colorMatrix4x5)

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        OpticalShaderProgram(context, useHdr, glMatrix, spec)
}

/**
 * Minimal Media3 shader program following the AlphaScaleShaderProgram
 * pattern: BaseGlShaderProgram owns the output texture pool/FBO, this class
 * only compiles the program, uploads uniforms, and draws the quad. It runs
 * after the matrix/presentation stage, so its input is an internal texture
 * and the identity texture-transform uniforms are correct.
 */
@OptIn(UnstableApi::class)
private class OpticalShaderProgram(
    context: Context,
    useHdr: Boolean,
    glMatrix: FloatArray,
    spec: EditorFilterSpec,
) : BaseGlShaderProgram(useHdr, 1) {
    private val glProgram: GlProgram = try {
        GlProgram(OpticalShader.GLSL_VERTEX_SHADER, OpticalShader.GLSL_FRAGMENT_SHADER)
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    init {
        glProgram.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            4,
        )
        val identity = GlUtil.create4x4IdentityMatrix()
        glProgram.setFloatsUniform("uTransformationMatrix", identity)
        glProgram.setFloatsUniform("uTexTransformationMatrix", identity)
        glProgram.setFloatsUniform("uColorMatrix", glMatrix)
        glProgram.setFloatUniform("uVigStrength", spec.vigStrength)
        glProgram.setFloatUniform("uVigMidpoint", spec.vigMidpoint)
        glProgram.setFloatUniform("uHlRolloff", spec.hlRolloff)
        glProgram.setFloatUniform("uShLift", spec.shLift)
        glProgram.setFloatsUniform(
            "uShTint",
            floatArrayOf(spec.tintR, spec.tintG, spec.tintB),
        )
        glProgram.setFloatUniform("uGrainIntensity", spec.grainIntensity)
        glProgram.setFloatUniform("uGrainSize", spec.grainSizePx.coerceAtLeast(0.001f))
        glProgram.setFloatUniform("uGrainChroma", spec.grainChroma)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Media3Size {
        glProgram.setFloatsUniform(
            "uInputSize",
            floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()),
        )
        return Media3Size(inputWidth, inputHeight)
    }

    override fun drawFrame(texId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setFloatUniform("uTime", presentationTimeUs / 1_000_000f)
            glProgram.setSamplerTexIdUniform("uTexSampler", texId, 0)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }
}
