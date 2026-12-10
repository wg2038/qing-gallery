package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.LocationLabelScript
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Extracts local EXIF parameters using `androidx.exifinterface` and resolves local
 * geographic place names via Android 13+ async [Geocoder].
 */
class LocalExifResolver(
    private val context: Context,
    private val dispatchers: DispatcherProvider,
) {
    suspend fun resolve(item: MediaItem): ExifMetadata = withContext(dispatchers.io) {
        var make: String? = null
        var model: String? = null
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

        if (item.mediaType == MediaType.IMAGE) {
            runCatching {
                val sourceUri = item.contentUri.toUri()
                // Without requireOriginal, MediaStore redacts GPS EXIF from the
                // stream unless ACCESS_MEDIA_LOCATION was granted for this read.
                val targetUri = try {
                    MediaStore.setRequireOriginal(sourceUri)
                } catch (_: SecurityException) {
                    sourceUri
                } catch (_: UnsupportedOperationException) {
                    sourceUri
                } catch (_: IllegalArgumentException) {
                    sourceUri
                }
                context.contentResolver.openInputStream(targetUri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    make = exif.getAttribute(ExifInterface.TAG_MAKE)
                    model = exif.getAttribute(ExifInterface.TAG_MODEL)
                    aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                        .takeIf { it > 0.0 }
                    exposure = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                        .takeIf { it > 0.0 }
                    @Suppress("DEPRECATION")
                    iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                        ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
                    focalMm = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, -1.0)
                        .takeIf { it > 0.0 }
                        ?: exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                            .takeIf { it > 0.0 }
                    xmpData = exif.getAttribute(ExifInterface.TAG_XMP)

                    if (exifWidth <= 0 || exifHeight <= 0) {
                        val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                        val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                        if (w > 0 && h > 0) {
                            exifWidth = w
                            exifHeight = h
                        }
                    }

                    exif.latLong?.let { coords ->
                        if (coords.size >= 2) {
                            lat = coords[0]
                            lon = coords[1]
                        }
                    }
                }
            }

            if (!item.isAnimatedOrGif && !isRaw) {
                var probeBitmap: Bitmap? = null
                var decodedSuccessfully = false
                try {
                    val source = ImageDecoder.createSource(context.contentResolver, item.contentUri.toUri())
                    probeBitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        colorSpaceLabel = ExifFormatter.formatColorSpaceLabel(info.colorSpace?.name)
                        decoder.setTargetSize(64, 64)
                    }
                    decodedSuccessfully = true
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        isUltraHdr = probeBitmap.hasGainmap()
                    }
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
            }
        }

        val safeLat = lat
        val safeLon = lon
        val resolvedLocation = when {
            !item.locationLabel.isNullOrBlank() -> item.locationLabel
            safeLat != null && safeLon != null -> reverseGeocode(safeLat, safeLon)
            else -> null
        }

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

        ExifMetadata(
            mediaId = item.id,
            displayName = item.displayName,
            mimeType = item.mimeType,
            dateTimeFormatted = ExifFormatter.formatDateTime(item.effectiveDateMillis),
            resolutionText = resolutionText,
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
        )
    }

    private suspend fun reverseGeocode(lat: Double, lon: Double): String? {
        if (!Geocoder.isPresent()) return null
        val appLocale = context.resources.configuration.locales
            .let { if (it.isEmpty) Locale.getDefault() else it[0] }
        val label = queryGeocoder(lat, lon, appLocale)
        // Some providers transliterate Chinese places ("Dong Guan Shi") even for a zh device.
        // Ask once more in Chinese and keep the native name when the provider has one.
        if (label != null &&
            LocationLabelScript.isChinese(appLocale) &&
            !LocationNormalizer.hasHanCharacters(label)
        ) {
            val chineseLocale = LocationLabelScript.chineseGeocoderLocale(appLocale)
            return queryGeocoder(lat, lon, chineseLocale) ?: label
        }
        return label
    }

    private suspend fun queryGeocoder(lat: Double, lon: Double, locale: Locale): String? {
        return withTimeoutOrNull(2200L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    val geocoder = Geocoder(context, locale)
                    geocoder.getFromLocation(
                        lat,
                        lon,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                val first = addresses.firstOrNull()
                                val label = formatAddress(first)
                                if (cont.isActive) cont.resume(label)
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                    )
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private fun formatAddress(address: Address?): String? {
        if (address == null) return null
        val label = LocationNormalizer.formatComponents(
            locality = address.locality,
            subLocality = address.subLocality,
            adminArea = address.adminArea,
            countryName = address.countryName,
        ) ?: return null
        val appLocale = context.resources.configuration.locales
            .let { if (it.isEmpty) Locale.getDefault() else it[0] }
        return LocationLabelScript.normalize(label, appLocale)
    }
}
