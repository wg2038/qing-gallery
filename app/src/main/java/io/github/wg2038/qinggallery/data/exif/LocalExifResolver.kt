package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.ImageHistogram
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaProvenance
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Extracts local EXIF parameters using `androidx.exifinterface` and resolves local
 * geographic place names via Android 13+ async [Geocoder].
 */
open class LocalExifResolver(
    private val context: Context,
    private val dispatchers: DispatcherProvider,
) {
    data class ExifBasicResolution(
        val metadata: ExifMetadata,
        val sourceXmp: String?,
        val isRaw: Boolean,
        val isAnimatedOrGif: Boolean,
    )

    open suspend fun resolve(
        item: MediaItem,
        includeReverseGeocode: Boolean = true,
    ): ExifMetadata = withContext(dispatchers.io) {
        val basic = resolveBasic(item)
        val enriched = enrichMetadata(item, basic)
        val safeLat = enriched.latitude
        val safeLon = enriched.longitude
        if (includeReverseGeocode &&
            enriched.resolvedLocation.isNullOrBlank() &&
            safeLat != null &&
            safeLon != null
        ) {
            val location = reverseGeocodeLocation(safeLat, safeLon)
            if (location != null) enriched.copy(resolvedLocation = location) else enriched
        } else {
            enriched
        }
    }

    /**
     * Reads fast container/EXIF headers without full pixel decode, container provenance scanning,
     * or reverse geocoding so the details sheet can populate immediately even while Coil decodes
     * the viewer image.
     */
    open suspend fun resolveBasic(item: MediaItem): ExifBasicResolution = withContext(dispatchers.io) {
        var make: String? = null
        var model: String? = null
        var lensName: String? = null
        var capturedDateMillis: Long? = null
        var aperture: Double? = null
        var exposure: Double? = null
        var iso: String? = null
        var focalMm: Double? = null
        var exifWidth = item.width
        var exifHeight = item.height
        var lat = item.latitude
        var lon = item.longitude
        var xmpData: String? = null
        val isRaw = item.isRaw || ExifFormatter.isRawFormat(item.mimeType, item.displayName)
        var isUltraHdr = false
        var colorSpaceLabel: String? = null
        var software: String? = null
        var exposureBias: Double? = null
        var flashFired: Boolean? = null
        var whiteBalanceManual: Boolean? = null
        var altitudeMeters: Double? = null
        var ultraHdrGainFormatted: String? = null
        var histogram: ImageHistogram? = null
        var videoDurationMs = item.durationMillis.takeIf { it > 0L } ?: 0L
        var videoCodecLabel: String? = null
        var videoFrameRateValue: Double? = null
        var videoBitrateValue: Long? = null
        var videoHdrLabel: String? = null
        var audioSpecFormatted: String? = null
        var provenance: MediaProvenance? = null

        if (item.mediaType == MediaType.IMAGE) {
            val sourceUri = item.contentUri.toUri()
            try {
                // Without requireOriginal, MediaStore redacts GPS EXIF from the
                // stream unless ACCESS_MEDIA_LOCATION was granted for this read.
                val targetUri = if (MediaPermissionChecker.hasMediaLocationPermission(context)) {
                    try {
                        MediaStore.setRequireOriginal(sourceUri)
                    } catch (_: SecurityException) {
                        sourceUri
                    } catch (_: UnsupportedOperationException) {
                        sourceUri
                    } catch (_: IllegalArgumentException) {
                        sourceUri
                    }
                } else {
                    sourceUri
                }
                val inputStream = try {
                    context.contentResolver.openInputStream(targetUri)
                } catch (_: SecurityException) {
                    if (targetUri != sourceUri) {
                        context.contentResolver.openInputStream(sourceUri)
                    } else {
                        null
                    }
                } catch (_: UnsupportedOperationException) {
                    if (targetUri != sourceUri) {
                        context.contentResolver.openInputStream(sourceUri)
                    } else {
                        null
                    }
                }
                inputStream?.use { stream ->
                    val exif = ExifInterface(stream)
                    capturedDateMillis = CapturedDateResolver.resolveFromExif(exif)
                    val lensMake = exif.getAttribute(ExifInterface.TAG_LENS_MAKE)
                    val lensModel = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)
                    val lensSpecification = exif.getAttribute(ExifInterface.TAG_LENS_SPECIFICATION)
                    lensName = ExifFormatter.formatLensName(
                        lensMake = lensMake,
                        lensModel = lensModel,
                        lensSpecification = lensSpecification,
                    )
                    make = exif.getAttribute(ExifInterface.TAG_MAKE)
                    model = exif.getAttribute(ExifInterface.TAG_MODEL)
                    aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                        .takeIf { it > 0.0 }
                    exposure = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                        .takeIf { it > 0.0 }
                    @Suppress("DEPRECATION")
                    iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                        ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
                    software = exif.getAttribute(ExifInterface.TAG_SOFTWARE)
                        ?.trim()?.takeIf { it.isNotEmpty() }
                    exposureBias = exif.getAttributeDouble(
                        ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
                        Double.NaN,
                    ).takeIf { it.isFinite() }
                    // Bit 0 is the flashed flag; higher bits describe the mode.
                    val flashAttr = exif.getAttributeInt(ExifInterface.TAG_FLASH, -1)
                    flashFired = if (flashAttr >= 0) (flashAttr and 1) != 0 else null
                    val wbAttr = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)
                    whiteBalanceManual = when (wbAttr.toShort()) {
                        ExifInterface.WHITE_BALANCE_MANUAL -> true
                        ExifInterface.WHITE_BALANCE_AUTO -> false
                        else -> null
                    }
                    if (exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE) != null) {
                        val alt = exif.getAltitude(Double.NaN)
                        if (alt.isFinite()) altitudeMeters = alt
                    }
                    focalMm = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, -1.0)
                        .takeIf { it > 0.0 }
                        ?: exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                            .takeIf { it > 0.0 }
                    xmpData = exif.getAttribute(ExifInterface.TAG_XMP)
                    if (lensName == null) {
                        lensName = ExifFormatter.extractLensFromXmp(xmpData)
                    }
                    val cameraName = ExifFormatter.formatCameraName(make, model)
                    if (ExifFormatter.isRedundantLensName(lensName, cameraName, make)) {
                        lensName = null
                    }

                    if (exifWidth <= 0 || exifHeight <= 0) {
                        val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                        val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                        if (w > 0 && h > 0) {
                            exifWidth = w
                            exifHeight = h
                        }
                    }

                    exif.latLong?.let { coords ->
                        if (coords.size >= 2 &&
                            LocationNormalizer.isValidCoordinate(coords[0], coords[1])
                        ) {
                            lat = coords[0]
                            lon = coords[1]
                        }
                    }
                }
            } catch (_: Throwable) {
            }

            software = formatSoftwareForDisplay(sanitizeSoftwareForProvenance(software), make, model)
            isUltraHdr = ExifFormatter.hasUltraHdrXmp(xmpData)
        } else if (item.mediaType == MediaType.VIDEO) {
            val sourceUri = item.contentUri.toUri()
            val targetUri = if (MediaPermissionChecker.hasMediaLocationPermission(context)) {
                try {
                    MediaStore.setRequireOriginal(sourceUri)
                } catch (_: RuntimeException) {
                    sourceUri
                }
            } else {
                sourceUri
            }
            val retriever = MediaMetadataRetriever()
            try {
                val retrieverReady = runCatching {
                    retriever.setDataSource(context, targetUri)
                }.isSuccess || (targetUri != sourceUri && runCatching {
                    retriever.setDataSource(context, sourceUri)
                }.isSuccess)
                if (retrieverReady) {
                    if (capturedDateMillis == null) {
                        capturedDateMillis = CapturedDateResolver.resolveFromVideoMetadata(retriever)
                    }
                    if (videoDurationMs <= 0L) {
                        videoDurationMs = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_DURATION,
                        )?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
                    }
                    videoBitrateValue = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_BITRATE,
                    )?.toLongOrNull()?.takeIf { it > 0L }
                    videoFrameRateValue = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE,
                    )?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                    if (videoFrameRateValue == null && videoDurationMs > 0L) {
                        val frameCount = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT,
                        )?.toDoubleOrNull()
                        if (frameCount != null && frameCount > 0.0) {
                            videoFrameRateValue = frameCount / (videoDurationMs / 1000.0)
                        }
                    }
                    ExifFormatter.parseIso6709Location(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION),
                    )?.let { (metaLat, metaLon, metaAltitude) ->
                        if (lat == null && lon == null) {
                            lat = metaLat
                            lon = metaLon
                        }
                        if (altitudeMeters == null && metaAltitude != null && metaAltitude.isFinite()) {
                            altitudeMeters = metaAltitude
                        }
                    }
                    if (exifWidth <= 0 || exifHeight <= 0) {
                        val metaWidth = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
                        )?.toIntOrNull() ?: 0
                        val metaHeight = retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
                        )?.toIntOrNull() ?: 0
                        if (metaWidth > 0 && metaHeight > 0) {
                            val rotation = retriever.extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
                            )?.toIntOrNull() ?: 0
                            if (rotation == 90 || rotation == 270) {
                                exifWidth = metaHeight
                                exifHeight = metaWidth
                            } else {
                                exifWidth = metaWidth
                                exifHeight = metaHeight
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Metadata extraction is best effort; indexed values still apply.
            } finally {
                try {
                    retriever.release()
                } catch (_: Throwable) {
                }
            }

            val extractor = MediaExtractor()
            try {
                val extractorReady = runCatching {
                    extractor.setDataSource(context, item.contentUri.toUri(), null)
                }.isSuccess
                if (extractorReady) {
                    var videoTrackHandled = false
                    var audioTrackHandled = false
                    for (index in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(index)
                        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                        when {
                            !videoTrackHandled && mime.startsWith("video/") -> {
                                videoTrackHandled = true
                                videoCodecLabel = ExifFormatter.formatVideoCodec(mime)
                                if (videoFrameRateValue == null &&
                                    format.containsKey(MediaFormat.KEY_FRAME_RATE)
                                ) {
                                    videoFrameRateValue = format.getNumber(MediaFormat.KEY_FRAME_RATE)
                                        ?.toDouble()
                                        ?.takeIf { it.isFinite() && it > 0.0 }
                                }
                                val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                                    format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                                } else {
                                    -1
                                }
                                videoHdrLabel = when {
                                    mime.equals("video/dolby-vision", ignoreCase = true) -> "Dolby Vision"
                                    transfer == MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10"
                                    transfer == MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
                                    else -> null
                                }
                                if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) {
                                    colorSpaceLabel = when (
                                        format.getInteger(MediaFormat.KEY_COLOR_STANDARD)
                                    ) {
                                        MediaFormat.COLOR_STANDARD_BT2020 -> "BT.2020"
                                        MediaFormat.COLOR_STANDARD_BT709 -> "BT.709"
                                        else -> colorSpaceLabel
                                    }
                                }
                            }
                            !audioTrackHandled && mime.startsWith("audio/") -> {
                                audioTrackHandled = true
                                val channelCount = if (
                                    format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                                ) {
                                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                } else {
                                    null
                                }
                                val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                } else {
                                    null
                                }
                                audioSpecFormatted = ExifFormatter.formatAudioSpec(
                                    mime,
                                    channelCount,
                                    sampleRate,
                                )
                            }
                            else -> Unit
                        }
                        if (videoTrackHandled && audioTrackHandled) break
                    }
                }
            } catch (_: Exception) {
                // Track probing is best effort; indexed values still apply.
            } finally {
                try {
                    extractor.release()
                } catch (_: Throwable) {
                }
            }

            // Video provenance scanning is deferred to enrichMetadata() so header specs appear first.
        }

        val safeLat = lat
        val safeLon = lon
        val resolvedLocation = item.locationLabel?.takeIf { it.isNotBlank() }

        val resolutionText = if (exifWidth > 0 && exifHeight > 0) {
            "$exifWidth × $exifHeight"
        } else {
            "—"
        }

        val storagePath = buildString {
            if (item.relativePath.isNotBlank()) {
                append(item.relativePath.trimEnd('/'))
                append('/')
            }
            append(item.displayName)
        }

        ExifBasicResolution(
            metadata = ExifMetadata(
                mediaId = item.id,
                displayName = item.displayName,
                mimeType = item.mimeType,
                dateTimeFormatted = ExifFormatter.formatDateTime(
                    capturedDateMillis ?: item.effectiveDateMillis,
                ),
                resolutionText = resolutionText,
                aspectRatioText = ExifFormatter.formatAspectRatio(exifWidth, exifHeight),
                megapixelsText = ExifFormatter.formatMegapixels(exifWidth, exifHeight),
                fileSizeFormatted = ExifFormatter.formatFileSize(item.sizeBytes),
                cameraName = ExifFormatter.formatCameraName(make, model),
                apertureFormatted = ExifFormatter.formatAperture(aperture),
                shutterSpeedFormatted = ExifFormatter.formatExposureTime(exposure),
                isoFormatted = ExifFormatter.formatIso(iso),
                focalLengthFormatted = ExifFormatter.formatFocalLength(focalMm),
                latitude = safeLat,
                longitude = safeLon,
                coordinatesFormatted = if (safeLat != null && safeLon != null) {
                    ExifFormatter.formatCoordinates(safeLat, safeLon)
                } else {
                    null
                },
                resolvedLocation = resolvedLocation,
                storagePathText = storagePath,
                isUltraHdr = isUltraHdr,
                isRaw = isRaw,
                colorSpaceLabel = colorSpaceLabel,
                isVideo = item.mediaType == MediaType.VIDEO,
                software = software,
                exposureBiasFormatted = ExifFormatter.formatExposureBias(exposureBias),
                flashFired = flashFired,
                whiteBalanceManual = whiteBalanceManual,
                altitudeFormatted = ExifFormatter.formatAltitude(altitudeMeters),
                ultraHdrGainFormatted = ultraHdrGainFormatted,
                histogram = histogram,
                durationFormatted = if (item.mediaType == MediaType.VIDEO) {
                    ExifFormatter.formatDuration(videoDurationMs)
                } else {
                    null
                },
                videoCodecLabel = videoCodecLabel,
                videoFrameRateFormatted = ExifFormatter.formatFrameRate(videoFrameRateValue),
                videoBitrateFormatted = ExifFormatter.formatBitrate(videoBitrateValue),
                videoHdrLabel = videoHdrLabel,
                audioSpecFormatted = audioSpecFormatted,
                provenance = provenance,
                lensName = lensName,
            ),
            sourceXmp = xmpData,
            isRaw = isRaw,
            isAnimatedOrGif = item.isAnimatedOrGif,
        )
    }

    /**
     * Completes slower metadata probes (container provenance scan plus 64x64 software decode for
     * color space, Ultra HDR gainmap, and histogram) concurrently off the initial sheet frame.
     */
    open suspend fun enrichMetadata(
        item: MediaItem,
        basic: ExifBasicResolution,
    ): ExifMetadata = withContext(dispatchers.io) {
        val sourceUri = item.contentUri.toUri()
        if (item.mediaType == MediaType.IMAGE) {
            val (resolvedProvenance, imageProbe) = coroutineScope {
                val provenanceDeferred = async(dispatchers.io) {
                    LocalProvenanceResolver.resolve(
                        context = context,
                        contentUri = sourceUri,
                        externalXmp = basic.sourceXmp,
                    )
                }
                val probeDeferred = if (!basic.isAnimatedOrGif && !basic.isRaw) {
                    async(dispatchers.io) {
                        probeImageVisualMetadata(sourceUri, basic.sourceXmp)
                    }
                } else {
                    null
                }
                provenanceDeferred.await() to probeDeferred?.await()
            }
            if (imageProbe != null) {
                basic.metadata.copy(
                    provenance = resolvedProvenance,
                    colorSpaceLabel = imageProbe.colorSpaceLabel ?: basic.metadata.colorSpaceLabel,
                    isUltraHdr = imageProbe.isUltraHdr,
                    ultraHdrGainFormatted = imageProbe.ultraHdrGainFormatted,
                    histogram = imageProbe.histogram,
                )
            } else {
                basic.metadata.copy(provenance = resolvedProvenance)
            }
        } else if (item.mediaType == MediaType.VIDEO) {
            // Videos carry C2PA / XMP inside ISOBMFF boxes too (Sora, Veo, Kling, phones).
            val resolvedProvenance = LocalProvenanceResolver.resolve(
                context = context,
                contentUri = sourceUri,
            )
            basic.metadata.copy(provenance = resolvedProvenance)
        } else {
            basic.metadata
        }
    }

    open suspend fun reverseGeocodeLocation(latitude: Double, longitude: Double): String? =
        withContext(dispatchers.io) {
            AsyncReverseGeocoder.reverseGeocode(
                context = context,
                latitude = latitude,
                longitude = longitude,
                timeoutMillis = 2200L,
                normalizeScript = true,
            )
        }

    internal companion object {
        internal fun sanitizeSoftwareForProvenance(software: String?): String? {
            val clean = software?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (clean.equals("Picasa", ignoreCase = true)) return null
            if (clean.equals("Android", ignoreCase = true) ||
                clean.startsWith("Android ", ignoreCase = true)
            ) {
                return null
            }
            return clean
        }

        private val BareVersionPattern = Regex("""^\d+(?:\.\d+)+$""")

        /**
         * Prefixes bare iOS version tags (and Apple-device software fields that start with a
         * version number) with "iOS", e.g. "15.3.1" -> "iOS 15.3.1".
         */
        internal fun formatSoftwareForDisplay(
            software: String?,
            make: String? = null,
            model: String? = null,
        ): String? {
            val clean = software?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (clean.startsWith("HDR+", ignoreCase = true)) return "Pixel Camera"
            if (clean.startsWith("iOS", ignoreCase = true) ||
                clean.startsWith("iPadOS", ignoreCase = true)
            ) {
                return clean
            }
            val isIPad = model?.contains("iPad", ignoreCase = true) == true ||
                make?.contains("iPad", ignoreCase = true) == true
            val isAppleDevice = make?.contains("apple", ignoreCase = true) == true ||
                model?.contains("apple", ignoreCase = true) == true ||
                model?.startsWith("iPhone", ignoreCase = true) == true ||
                isIPad
            val isBareVersion = BareVersionPattern.matches(clean)
            val isAppleVersion = isAppleDevice && clean.firstOrNull()?.isDigit() == true
            val prefix = if (isIPad) "iPadOS" else "iOS"
            return if (isBareVersion || isAppleVersion) "$prefix $clean" else clean
        }
    }

    private data class ImageProbeResult(
        val colorSpaceLabel: String? = null,
        val isUltraHdr: Boolean = false,
        val ultraHdrGainFormatted: String? = null,
        val histogram: ImageHistogram? = null,
    )

    private fun probeImageVisualMetadata(
        uri: android.net.Uri,
        xmpData: String?,
    ): ImageProbeResult {
        var colorSpaceLabel: String? = null
        var isUltraHdr = false
        var ultraHdrGainFormatted: String? = null
        var histogram: ImageHistogram? = null
        var probeBitmap: Bitmap? = null
        var decodedSuccessfully = false
        try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            probeBitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                colorSpaceLabel = ExifFormatter.formatColorSpaceLabel(info.colorSpace?.name)
                decoder.setTargetSize(64, 64)
            }
            decodedSuccessfully = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                isUltraHdr = probeBitmap.hasGainmap()
                if (isUltraHdr) {
                    val ratioMax = probeBitmap.gainmap?.ratioMax?.maxOrNull()
                    ultraHdrGainFormatted = ExifFormatter.formatUltraHdrGainStops(ratioMax)
                }
            }
            histogram = computeHistogram(probeBitmap, bins = 64)
        } catch (_: Throwable) {
            decodedSuccessfully = false
        } finally {
            probeBitmap?.recycle()
        }

        if (!isUltraHdr &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !decodedSuccessfully)
        ) {
            isUltraHdr = ExifFormatter.hasUltraHdrXmp(xmpData)
        }
        return ImageProbeResult(
            colorSpaceLabel = colorSpaceLabel,
            isUltraHdr = isUltraHdr,
            ultraHdrGainFormatted = ultraHdrGainFormatted,
            histogram = histogram,
        )
    }

    private fun computeHistogram(bitmap: Bitmap, bins: Int = 64): ImageHistogram {
        val width = bitmap.width
        val height = bitmap.height
        val colors = IntArray(width * height)
        bitmap.getPixels(colors, 0, width, 0, 0, width, height)
        val lumaCounts = IntArray(bins)
        val redCounts = IntArray(bins)
        val greenCounts = IntArray(bins)
        val blueCounts = IntArray(bins)
        for (color in colors) {
            val red = Color.red(color)
            val green = Color.green(color)
            val blue = Color.blue(color)
            redCounts[(red * bins) / 256]++
            greenCounts[(green * bins) / 256]++
            blueCounts[(blue * bins) / 256]++
            val luma = (0.2126f * red + 0.7152f * green + 0.0722f * blue)
                .roundToInt().coerceIn(0, 255)
            lumaCounts[(luma * bins) / 256]++
        }
        fun smoothedCounts(counts: IntArray): FloatArray {
            if (counts.isEmpty()) return FloatArray(0)
            if (counts.size == 1) return floatArrayOf(counts[0].toFloat())
            return FloatArray(counts.size) { index ->
                when (index) {
                    0 -> (0.5f * counts[0] + 0.25f * counts[1]) / 0.75f
                    counts.lastIndex ->
                        (0.25f * counts[counts.lastIndex - 1] + 0.5f * counts[counts.lastIndex]) / 0.75f
                    else -> 0.25f * counts[index - 1] + 0.5f * counts[index] + 0.25f * counts[index + 1]
                }
            }
        }
        fun innerPeak(values: FloatArray): Float =
            if (values.size > 2) {
                (1 until values.lastIndex).maxOf { values[it] }
            } else {
                values.maxOrNull() ?: 0f
            }
        fun normalized(values: FloatArray, peak: Float): List<Float> =
            if (peak <= 0f) {
                List(bins) { 0f }
            } else {
                values.map { (it / peak).coerceIn(0f, 1f) }
            }
        val smoothedLuma = smoothedCounts(lumaCounts)
        val smoothedRed = smoothedCounts(redCounts)
        val smoothedGreen = smoothedCounts(greenCounts)
        val smoothedBlue = smoothedCounts(blueCounts)
        // R/G/B share one peak so cast information survives; the outermost bins
        // are excluded so a clipped pure-black/pure-white spike cannot flatten
        // the rest of the waveform.
        val rgbPeak = maxOf(
            innerPeak(smoothedRed),
            innerPeak(smoothedGreen),
            innerPeak(smoothedBlue),
        ).takeIf { it > 0f } ?: maxOf(
            smoothedRed.maxOrNull() ?: 0f,
            smoothedGreen.maxOrNull() ?: 0f,
            smoothedBlue.maxOrNull() ?: 0f,
        )
        val lumaPeak = innerPeak(smoothedLuma)
            .takeIf { it > 0f } ?: (smoothedLuma.maxOrNull() ?: 0f)
        return ImageHistogram(
            luma = normalized(smoothedLuma, lumaPeak),
            red = normalized(smoothedRed, rgbPeak),
            green = normalized(smoothedGreen, rgbPeak),
            blue = normalized(smoothedBlue, rgbPeak),
        )
    }
}
