package io.github.wg2038.qinggallery.ui.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.abs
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
    VideoEditorUiState(showMediaPicker = initialMediaId <= 0L),
) {
    private var exportJob: Job? = null
    private var thumbnailJob: Job? = null
    private var pickerObserverJob: Job? = null
    private var thumbnailsLoadedForMediaId: Long = -1L
    private var activeTransformer: Transformer? = null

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
                setState { copy(showMediaPicker = true) }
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
            is VideoEditorIntent.SetPlaybackSpeed -> {
                val matched = VIDEO_EDITOR_SPEED_OPTIONS.minByOrNull { abs(it - intent.speed) } ?: 1f
                setState { copy(playbackSpeed = matched) }
            }
            VideoEditorIntent.CyclePlaybackSpeed -> {
                setState { copy(playbackSpeed = nextVideoPlaybackSpeed(playbackSpeed)) }
            }
            VideoEditorIntent.Rotate90Clockwise -> {
                setState { copy(rotationQuarterTurns = rotationQuarterTurns + 1) }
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
                timelineThumbnails = emptyList(),
                isLoadingThumbnails = dur > 0L,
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
            val frames = withContext(dispatchers.io) {
                val retriever = MediaMetadataRetriever()
                val collected = mutableListOf<Bitmap>()
                try {
                    retriever.setDataSource(appContext, media.contentUri.toUri())
                    val effectiveDuration = durationMs.takeIf { it > 0L }
                        ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull()
                            ?.coerceAtLeast(1L)
                        ?: return@withContext emptyList<Bitmap>()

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
                        }
                    }
                    collected
                } catch (ce: CancellationException) {
                    collected.forEach { if (!it.isRecycled) it.recycle() }
                    throw ce
                } catch (_: IOException) {
                    collected
                } catch (_: RuntimeException) {
                    collected
                } finally {
                    try {
                        retriever.release()
                    } catch (_: RuntimeException) {
                        // Retriever already released or in an invalid native state.
                    }
                }
            }
            if (!isActive) {
                frames.forEach { if (!it.isRecycled) it.recycle() }
                return@launch
            }
            if (currentState.selectedMedia?.id == media.id) {
                setState {
                    copy(
                        timelineThumbnails = frames,
                        isLoadingThumbnails = false,
                    )
                }
            } else {
                // A picker switch made this run stale: recycle every frame instead of leaking it.
                frames.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    private fun extractCurrentFrame() {
        val media = currentState.selectedMedia ?: return
        if (currentState.isExtractingFrame) return
        val positionUs = currentState.currentPositionMs.coerceAtLeast(0L) * 1000L
        val rotationDeg = currentState.rotationDegrees
        setState { copy(isExtractingFrame = true) }

        viewModelScope.launch {
            val saved = withContext(dispatchers.io) {
                val retriever = MediaMetadataRetriever()
                var frameToRecycle: Bitmap? = null
                try {
                    retriever.setDataSource(appContext, media.contentUri.toUri())
                    val rawFrame = retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: return@withContext null
                    frameToRecycle = rawFrame
                    val orientedFrame = if (rotationDeg != 0) {
                        val matrix = Matrix().apply { postRotate(rotationDeg.toFloat()) }
                        Bitmap.createBitmap(
                            rawFrame,
                            0,
                            0,
                            rawFrame.width,
                            rawFrame.height,
                            matrix,
                            true,
                        ).also { rotated ->
                            if (rotated !== rawFrame) {
                                frameToRecycle = rotated
                                rawFrame.recycle()
                            }
                        }
                    } else {
                        rawFrame
                    }
                    frameToRecycle = orientedFrame
                    MediaStoreExportHelper.saveBitmapToPictures(
                        context = appContext,
                        bitmap = orientedFrame,
                        filePrefix = "QING_FRAME",
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                } finally {
                    frameToRecycle?.let { if (!it.isRecycled) it.recycle() }
                    try {
                        retriever.release()
                    } catch (_: RuntimeException) {
                        // Retriever already released or in an invalid native state.
                    }
                }
            }
            if (saved != null) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
            } else {
                sendEffect(VideoEditorEffect.ShowMessage(R.string.video_frame_failed))
            }
            setState { copy(isExtractingFrame = false) }
        }
    }

    private fun startTransformerExport() {
        val media = currentState.selectedMedia ?: return
        if (currentState.isExportingVideo) return
        val startMs = currentState.trimStartMs
        val endMs = currentState.trimEndMs
        val mute = currentState.muteAudio
        val speed = currentState.playbackSpeed
        val rotationDeg = currentState.rotationDegrees
        setState { copy(isExportingVideo = true, exportProgressPercent = 0) }
        sendEffect(VideoEditorEffect.SetPlayerPlaying(false))

        exportJob = viewModelScope.launch(dispatchers.main) {
            var tempOut: File? = null
            try {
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
                    startMs = startMs,
                    endMs = endMs,
                    muteAudio = mute,
                    playbackSpeed = speed,
                    rotationDegreesCw = rotationDeg,
                )
                if (!success) {
                    sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_failed))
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
                    sendEffect(VideoEditorEffect.VideoExportedExit)
                } else {
                    sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_failed))
                }
            } catch (ce: CancellationException) {
                // User cancelled: keep propagating cancellation after the finally cleanup.
                throw ce
            } finally {
                activeTransformer = null
                val staleOutput = tempOut
                if (staleOutput != null) {
                    withContext(NonCancellable + dispatchers.io) {
                        if (staleOutput.exists() && !staleOutput.delete()) {
                            staleOutput.deleteOnExit()
                        }
                    }
                }
                setState { copy(isExportingVideo = false, exportProgressPercent = 0) }
            }
        }
    }

    private suspend fun runTransformerAsync(
        sourceUri: Uri,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        muteAudio: Boolean,
        playbackSpeed: Float,
        rotationDegreesCw: Int,
    ): Boolean = suspendCancellableCoroutine { cont ->
        val progressHolder = ProgressHolder()
        var pollJob: Job? = null

        val transformer = Transformer.Builder(appContext)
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
        if (endMs > startMs) {
            mediaBuilder.setClippingConfiguration(
                Media3Item.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build(),
            )
        }

        val videoEffects = mutableListOf<Effect>()
        val audioProcessors = mutableListOf<AudioProcessor>()

        val normalizedCw = ((rotationDegreesCw % 360) + 360) % 360
        if (normalizedCw != 0) {
            val ccwDegrees = ((360 - normalizedCw) % 360).toFloat()
            videoEffects += ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(ccwDegrees)
                .build()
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
            transformer.start(edited, outputFile.absolutePath)
            true
        } catch (_: RuntimeException) {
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
        super.onCleared()
        thumbnailJob?.cancel()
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
        const val FILMSTRIP_FRAME_COUNT = 8
    }
}
