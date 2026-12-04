package io.github.wg2038.qinggallery.ui.video

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

@OptIn(UnstableApi::class)
class VideoEditorViewModel(
    private val initialMediaId: Long,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<VideoEditorUiState, VideoEditorIntent, VideoEditorEffect>(
    VideoEditorUiState(showMediaPicker = initialMediaId <= 0L),
) {
    private var initialLoaded = false
    private var exportJob: Job? = null
    private var activeTransformer: Transformer? = null

    init {
        mediaRepository.observeAllIndexedMedia()
            .onEach { allMedia ->
                val videos = allMedia.filter { !it.isTrashed && it.mediaType == MediaType.VIDEO }
                setState { copy(availableVideos = videos) }
                if (!initialLoaded && initialMediaId > 0L) {
                    val found = videos.firstOrNull { it.id == initialMediaId }
                    if (found != null) {
                        initialLoaded = true
                        selectVideo(found)
                    } else if (videos.isNotEmpty()) {
                        initialLoaded = true
                        setState { copy(showMediaPicker = true) }
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: VideoEditorIntent) {
        when (intent) {
            is VideoEditorIntent.PickVideo -> {
                setState { copy(showMediaPicker = false) }
                selectVideo(intent.media)
            }
            VideoEditorIntent.OpenMediaPicker -> setState { copy(showMediaPicker = true) }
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
                }
            }
            is VideoEditorIntent.UpdateTrimRange -> {
                val maxDur = currentState.durationMs.coerceAtLeast(1000L)
                val start = intent.startMs.coerceIn(0L, maxDur - 300L)
                val end = intent.endMs.coerceIn(start + 300L, maxDur)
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
                activeTransformer?.cancel()
                activeTransformer = null
                setState { copy(isExportingVideo = false, exportProgressPercent = 0) }
            }
        }
    }

    private fun selectVideo(media: MediaItem) {
        val dur = media.durationMillis.coerceAtLeast(0L)
        setState {
            copy(
                selectedMedia = media,
                durationMs = dur,
                currentPositionMs = 0L,
                trimStartMs = 0L,
                trimEndMs = dur,
                muteAudio = false,
            )
        }
    }

    private fun extractCurrentFrame() {
        val media = currentState.selectedMedia ?: return
        if (currentState.isExtractingFrame) return
        val positionUs = currentState.currentPositionMs.coerceAtLeast(0L) * 1000L
        setState { copy(isExtractingFrame = true) }

        viewModelScope.launch {
            val saved = withContext(dispatchers.io) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(appContext, media.contentUri.toUri())
                    val frame = retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: return@withContext null
                    val inserted = MediaStoreExportHelper.saveBitmapToPictures(
                        context = appContext,
                        bitmap = frame,
                        filePrefix = "QING_FRAME",
                    )
                    frame.recycle()
                    inserted
                } catch (_: Throwable) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
            if (saved != null) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                sendEffect(VideoEditorEffect.ShowMessage(R.string.video_frame_saved))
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
        setState { copy(isExportingVideo = true, exportProgressPercent = 0) }
        sendEffect(VideoEditorEffect.SetPlayerPlaying(false))

        exportJob = viewModelScope.launch(Dispatchers.Main) {
            val exportDir = File(appContext.cacheDir, "video_export").apply { mkdirs() }
            val tempOut = File(exportDir, "trim_${System.currentTimeMillis()}.mp4")
            try {
                val success = runTransformerAsync(
                    sourceUri = media.contentUri.toUri(),
                    outputFile = tempOut,
                    startMs = startMs,
                    endMs = endMs,
                    muteAudio = mute,
                )
                if (!success) {
                    sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_failed))
                    return@launch
                }
                val savedUri = MediaStoreExportHelper.saveVideoFileToMovies(
                    context = appContext,
                    sourceFile = tempOut,
                    filePrefix = "QING_TRIM",
                )
                if (savedUri != null) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_saved))
                    sendEffect(VideoEditorEffect.VideoExportedExit)
                } else {
                    sendEffect(VideoEditorEffect.ShowMessage(R.string.video_export_failed))
                }
            } catch (_: CancellationException) {
                // Cancelled cleanly by user
            } finally {
                activeTransformer = null
                runCatching { tempOut.delete() }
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
    ): Boolean = suspendCancellableCoroutine { cont ->
        val progressHolder = ProgressHolder()
        val pollJob = viewModelScope.launch(Dispatchers.Main) {
            while (isActive) {
                val t = activeTransformer ?: break
                val state = t.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    setState { copy(exportProgressPercent = progressHolder.progress.coerceIn(0, 99)) }
                }
                delay(150L)
            }
        }

        val transformer = Transformer.Builder(appContext)
            .addListener(
                object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        pollJob.cancel()
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        pollJob.cancel()
                        if (cont.isActive) cont.resume(false)
                    }
                },
            )
            .build()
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
        val edited = EditedMediaItem.Builder(mediaBuilder.build())
            .setRemoveAudio(muteAudio)
            .build()

        cont.invokeOnCancellation {
            pollJob.cancel()
            runCatching { transformer.cancel() }
        }
        runCatching {
            transformer.start(edited, outputFile.absolutePath)
        }.onFailure {
            pollJob.cancel()
            if (cont.isActive) cont.resume(false)
        }
    }

    override fun onCleared() {
        super.onCleared()
        exportJob?.cancel()
        activeTransformer?.cancel()
    }
}
