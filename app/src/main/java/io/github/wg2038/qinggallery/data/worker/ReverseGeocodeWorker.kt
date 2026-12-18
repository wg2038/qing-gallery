package io.github.wg2038.qinggallery.data.worker

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.wg2038.qinggallery.QingGalleryApp
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaLocationUpdate
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.Iso6709LocationParser
import io.github.wg2038.qinggallery.domain.usecase.LocationLabelScript
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Background worker extracting EXIF / ISO-6709 coordinates and resolving city/country labels
 * using Android 13+ async Geocoder so timeline search FTS and Places Footprint work seamlessly.
 */
internal sealed interface CoordinateExtractionResult {
    data class Found(val latitude: Double, val longitude: Double) : CoordinateExtractionResult
    data object NoGps : CoordinateExtractionResult
    data object Unavailable : CoordinateExtractionResult
}

class ReverseGeocodeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = workMutex.withLock {
        if (isStopped) return@withLock Result.success()
        val snapshot = MediaPermissionChecker.readSnapshot(applicationContext)
        if (!snapshot.canBrowseLibrary) return@withLock Result.success()

        val app = applicationContext as? QingGalleryApp ?: return@withLock Result.failure()
        val mediaRepo = app.container.mediaRepository

        val appLocale = applicationContext.resources.configuration.locales
            .let { if (it.isEmpty) Locale.getDefault() else it[0] }
        val appLocaleTag = LocationNormalizer.localeTag(appLocale)

        if (inputData.getBoolean(KEY_RESET_MISSING_GPS, false)) {
            mediaRepo.resetMissingLocationFlags()
            mediaRepo.markLocationLabelsStale()
        } else if (!inputData.getBoolean(KEY_IS_CONTINUATION, false)) {
            // If system or app locale changed outside Settings, re-queue stale labels automatically
            // on the initial run only (never on continuations, which would loop infinitely offline).
            mediaRepo.markLocationLabelsStaleForLocale(appLocaleTag)
        }

        val hasMediaLocation = MediaPermissionChecker.hasMediaLocationPermission(applicationContext)
        val batch = mediaRepo.getMediaNeedingLocationScan(limit = BATCH_SIZE)
        if (batch.isEmpty()) return@withLock Result.success()

        val geocodeCache = HashMap<String, String?>()
        val geocoderAvailable = Geocoder.isPresent()
        var processedUnchecked = 0
        var resolvedInBatch = 0
        var stillNeedsReverse = false
        val pendingWrites = ArrayList<MediaLocationUpdate>(LOCATION_WRITE_BATCH_SIZE)

        suspend fun flushLocationWrites() {
            if (pendingWrites.isEmpty()) return
            val chunk = pendingWrites.toList()
            pendingWrites.clear()
            mediaRepo.updateLocationScanResults(chunk)
        }

        fun queueLocationWrite(
            id: Long,
            latitude: Double?,
            longitude: Double?,
            locationLabel: String?,
            geocodeStatus: Int,
            locationLocale: String? = null,
        ) {
            pendingWrites += MediaLocationUpdate(
                id = id,
                latitude = latitude,
                longitude = longitude,
                locationLabel = locationLabel,
                geocodeStatus = geocodeStatus,
                locationLocale = locationLocale,
            )
        }

        for (item in batch) {
            if (isStopped) break
            val wasUnchecked = item.geocodeStatus == MediaItem.GEOCODE_UNCHECKED

            val coordResult = extractCoordinates(item, hasMediaLocation)
            if (coordResult is CoordinateExtractionResult.Unavailable) {
                // Missing ACCESS_MEDIA_LOCATION or transient I/O failure: keep GEOCODE_UNCHECKED
                // and preserve any existing locationLabel instead of permanently marking NO_GPS.
                continue
            }
            if (coordResult is CoordinateExtractionResult.NoGps) {
                if (wasUnchecked) processedUnchecked++
                queueLocationWrite(
                    id = item.id,
                    latitude = null,
                    longitude = null,
                    locationLabel = null,
                    geocodeStatus = MediaItem.GEOCODE_NO_GPS,
                    locationLocale = null,
                )
                if (pendingWrites.size >= LOCATION_WRITE_BATCH_SIZE) flushLocationWrites()
                continue
            }

            val found = coordResult as CoordinateExtractionResult.Found
            val lat = found.latitude
            val lon = found.longitude
            val existingLabel = item.locationLabel?.takeIf { it.isNotBlank() }
            val existingMatchesLanguage = existingLabel != null &&
                LocationNormalizer.matchesLanguage(existingLabel, appLocale, item.locationLocale)
            if (existingLabel != null && existingMatchesLanguage) {
                queueLocationWrite(
                    id = item.id,
                    latitude = lat,
                    longitude = lon,
                    locationLabel = existingLabel,
                    geocodeStatus = MediaItem.GEOCODE_RESOLVED,
                    locationLocale = item.locationLocale ?: appLocaleTag,
                )
                resolvedInBatch++
                if (pendingWrites.size >= LOCATION_WRITE_BATCH_SIZE) flushLocationWrites()
                continue
            }

            val bucketKey = LocationNormalizer.coordinateBucketKey(lat, lon)
            val cachedHit = geocodeCache.containsKey(bucketKey)
            val resolvedLabel = if (cachedHit) {
                geocodeCache[bucketKey]
            } else if (geocoderAvailable) {
                reverseGeocodeAsync(lat, lon).also { geocodeCache[bucketKey] = it }
            } else {
                null
            }

            val localizedLabel = resolvedLabel?.let { LocationLabelScript.normalize(it, appLocale) }
            if (!localizedLabel.isNullOrBlank()) {
                queueLocationWrite(
                    id = item.id,
                    latitude = lat,
                    longitude = lon,
                    locationLabel = localizedLabel,
                    geocodeStatus = MediaItem.GEOCODE_RESOLVED,
                    locationLocale = appLocaleTag,
                )
                resolvedInBatch++
            } else if (existingLabel != null) {
                // Refresh attempt produced nothing (offline or an untranslatable name):
                // keep what we had rather than removing the only place name we know.
                queueLocationWrite(
                    id = item.id,
                    latitude = lat,
                    longitude = lon,
                    locationLabel = existingLabel,
                    geocodeStatus = MediaItem.GEOCODE_RESOLVED,
                    locationLocale = item.locationLocale,
                )
            } else {
                if (wasUnchecked) processedUnchecked++
                stillNeedsReverse = true
                queueLocationWrite(
                    id = item.id,
                    latitude = lat,
                    longitude = lon,
                    locationLabel = null,
                    geocodeStatus = MediaItem.GEOCODE_NEEDS_REVERSE,
                    locationLocale = null,
                )
            }
            if (pendingWrites.size >= LOCATION_WRITE_BATCH_SIZE) flushLocationWrites()
        }

        // Commits the tail of the batch even when the worker was stopped mid-way.
        flushLocationWrites()

        if (!isStopped) {
            val madeProgressOnNewItems = processedUnchecked > 0
            val madeReverseProgress = resolvedInBatch > 0
            if (batch.size >= BATCH_SIZE && (madeProgressOnNewItems || madeReverseProgress)) {
                enqueueContinuation(applicationContext)
            } else if (stillNeedsReverse) {
                // A batch made entirely of items whose reverse lookup failed must not schedule
                // itself forever; the connected retry is bounded so a permanently failing geocoder
                // (or a network that claims to be connected) cannot spin the worker in a loop.
                enqueueConnectedRetry(
                    context = applicationContext,
                    attempt = inputData.getInt(KEY_RETRY_ATTEMPT, 0) + 1,
                )
            }
        }
        Result.success()
    }

    internal fun extractCoordinates(
        item: MediaItem,
        hasMediaLocation: Boolean,
    ): CoordinateExtractionResult {
        if (LocationNormalizer.isValidCoordinate(item.latitude, item.longitude)) {
            return CoordinateExtractionResult.Found(item.latitude!!, item.longitude!!)
        }
        val uri = try {
            item.contentUri.toUri()
        } catch (_: IllegalArgumentException) {
            return CoordinateExtractionResult.NoGps
        }
        val targetUri = if (hasMediaLocation) {
            try {
                MediaStore.setRequireOriginal(uri)
            } catch (_: RuntimeException) {
                uri
            }
        } else {
            uri
        }

        val primary = when (item.mediaType) {
            MediaType.IMAGE -> extractImageExifLatLong(targetUri)
            MediaType.VIDEO -> extractVideoIso6709(targetUri)
        }
        val resolved = if (primary !is CoordinateExtractionResult.Found && targetUri != uri) {
            val fallback = when (item.mediaType) {
                MediaType.IMAGE -> extractImageExifLatLong(uri)
                MediaType.VIDEO -> extractVideoIso6709(uri)
            }
            resolveFallbackExtractionResult(primary, fallback)
        } else {
            primary
        }
        return finalizeCoordinateExtractionResult(resolved, hasMediaLocation)
    }

    private fun extractImageExifLatLong(uri: Uri): CoordinateExtractionResult {
        return try {
            val stream = applicationContext.contentResolver.openInputStream(uri)
                ?: return CoordinateExtractionResult.Unavailable
            stream.use { input ->
                val latLong = ExifInterface(input).latLong
                    ?: return CoordinateExtractionResult.NoGps
                val lat = latLong.getOrNull(0)
                val lon = latLong.getOrNull(1)
                if (LocationNormalizer.isValidCoordinate(lat, lon)) {
                    CoordinateExtractionResult.Found(lat!!, lon!!)
                } else {
                    CoordinateExtractionResult.NoGps
                }
            }
        } catch (_: IOException) {
            CoordinateExtractionResult.Unavailable
        } catch (_: SecurityException) {
            CoordinateExtractionResult.Unavailable
        } catch (_: RuntimeException) {
            CoordinateExtractionResult.Unavailable
        }
    }

    private fun extractVideoIso6709(uri: Uri): CoordinateExtractionResult {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(applicationContext, uri)
            val rawLocation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
            val parsed = Iso6709LocationParser.parse(rawLocation)
            if (parsed != null) {
                CoordinateExtractionResult.Found(parsed.first, parsed.second)
            } else {
                CoordinateExtractionResult.NoGps
            }
        } catch (_: IOException) {
            CoordinateExtractionResult.Unavailable
        } catch (_: SecurityException) {
            CoordinateExtractionResult.Unavailable
        } catch (_: RuntimeException) {
            CoordinateExtractionResult.Unavailable
        } finally {
            try {
                retriever.release()
            } catch (_: RuntimeException) {
                // Retriever already released or in an invalid native state.
            }
        }
    }

    private suspend fun reverseGeocodeAsync(lat: Double, lon: Double): String? {
        val appLocale = applicationContext.resources.configuration.locales
            .let { if (it.isEmpty) Locale.getDefault() else it[0] }
        val label = queryGeocoder(lat, lon, appLocale)
        // Providers that transliterate Chinese places ("Dong Guan Shi") still answer in Chinese
        // when asked, so retry before persisting a romanized label nobody wants to read.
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
        return withTimeoutOrNull(2500L) {
            suspendCancellableCoroutine { cont ->
                try {
                    val geocoder = Geocoder(applicationContext, locale)
                    geocoder.getFromLocation(
                        lat,
                        lon,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                val first = addresses.firstOrNull()
                                val label = first?.let {
                                    LocationNormalizer.formatComponents(
                                        locality = it.locality,
                                        subLocality = it.subLocality,
                                        adminArea = it.adminArea,
                                        countryName = it.countryName,
                                    )
                                }
                                if (cont.isActive) cont.resume(label)
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                    )
                } catch (_: RuntimeException) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "qing_reverse_geocode_indexer"
        private const val UNIQUE_CONNECTED_RETRY_NAME = "qing_reverse_geocode_connected_retry"
        private const val KEY_RESET_MISSING_GPS = "reset_missing_gps"
        internal const val KEY_RETRY_ATTEMPT = "retry_attempt"
        internal const val KEY_IS_CONTINUATION = "is_continuation"

        /** Upper bound for consecutive network-gated re-runs without any resolved label. */
        private const val MAX_CONNECTED_RETRIES = 3
        private const val BATCH_SIZE = 120

        /** Chunk size for transactional location writes (one Flow invalidation per chunk). */
        private const val LOCATION_WRITE_BATCH_SIZE = 16

        // Serializes overlapping runs across the incremental and connected-retry queues.
        private val workMutex = Mutex()

        fun enqueueIncremental(context: Context, resetMissingGps: Boolean = false) {
            if (!WorkManager.isInitialized()) return
            val workManager = WorkManager.getInstance(context)
            if (resetMissingGps) {
                workManager.cancelUniqueWork(UNIQUE_CONNECTED_RETRY_NAME)
            }
            val request = OneTimeWorkRequestBuilder<ReverseGeocodeWorker>()
                .setInputData(workDataOf(KEY_RESET_MISSING_GPS to resetMissingGps))
                .build()
            val policy = if (resetMissingGps) {
                ExistingWorkPolicy.REPLACE
            } else {
                ExistingWorkPolicy.KEEP
            }
            workManager.enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                policy,
                request,
            )
        }

        private fun enqueueContinuation(context: Context) {
            if (!WorkManager.isInitialized()) return
            val request = OneTimeWorkRequestBuilder<ReverseGeocodeWorker>()
                .setInputData(workDataOf(KEY_IS_CONTINUATION to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        internal fun resolveFallbackExtractionResult(
            primary: CoordinateExtractionResult,
            fallback: CoordinateExtractionResult,
        ): CoordinateExtractionResult = when {
            fallback is CoordinateExtractionResult.Found -> fallback
            primary is CoordinateExtractionResult.NoGps && fallback is CoordinateExtractionResult.NoGps ->
                CoordinateExtractionResult.NoGps
            else -> CoordinateExtractionResult.Unavailable
        }

        internal fun finalizeCoordinateExtractionResult(
            result: CoordinateExtractionResult,
            hasMediaLocation: Boolean,
        ): CoordinateExtractionResult = when {
            result is CoordinateExtractionResult.Found -> result
            !hasMediaLocation -> CoordinateExtractionResult.Unavailable
            else -> result
        }

        internal fun buildConnectedRetryInputData(attempt: Int) = workDataOf(
            KEY_RETRY_ATTEMPT to attempt,
            KEY_IS_CONTINUATION to true,
        )

        private fun enqueueConnectedRetry(context: Context, attempt: Int) {
            if (!WorkManager.isInitialized()) return
            if (attempt > MAX_CONNECTED_RETRIES) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<ReverseGeocodeWorker>()
                .setConstraints(constraints)
                .setInputData(buildConnectedRetryInputData(attempt))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_CONNECTED_RETRY_NAME,
                // KEEP silently dropped attempt 2 while attempt 1 was still RUNNING; APPEND_OR_REPLACE
                // cancels/joins the active chain so bounded retries actually advance.
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }
    }
}
