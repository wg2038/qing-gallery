package io.github.wg2038.qinggallery.data.exif

import android.content.Context
import android.location.Address
import android.location.Geocoder
import io.github.wg2038.qinggallery.domain.usecase.LocationLabelScript
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared Android 13+ async [Geocoder] helper that formats place labels and retries once with a
 * Chinese locale when a provider transliterates a Chinese location on a Chinese device.
 */
internal object AsyncReverseGeocoder {

    suspend fun reverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double,
        timeoutMillis: Long,
        normalizeScript: Boolean,
    ): String? {
        if (!Geocoder.isPresent()) return null
        val appLocale = context.resources.configuration.locales
            .let { if (it.isEmpty) Locale.getDefault() else it[0] }
        val label = queryGeocoder(context, latitude, longitude, appLocale, timeoutMillis, normalizeScript)
        if (label != null &&
            LocationLabelScript.isChinese(appLocale) &&
            !LocationNormalizer.hasHanCharacters(label)
        ) {
            val chineseLocale = LocationLabelScript.chineseGeocoderLocale(appLocale)
            return queryGeocoder(context, latitude, longitude, chineseLocale, timeoutMillis, normalizeScript) ?: label
        }
        return label
    }

    private suspend fun queryGeocoder(
        context: Context,
        latitude: Double,
        longitude: Double,
        locale: Locale,
        timeoutMillis: Long,
        normalizeScript: Boolean,
    ): String? = withTimeoutOrNull(timeoutMillis) {
        suspendCancellableCoroutine { cont ->
            try {
                val geocoder = Geocoder(context, locale)
                geocoder.getFromLocation(
                    latitude,
                    longitude,
                    1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            val label = formatAddress(context, addresses.firstOrNull(), normalizeScript)
                            if (cont.isActive) cont.resume(label)
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun formatAddress(
        context: Context,
        address: Address?,
        normalizeScript: Boolean,
    ): String? {
        if (address == null) return null
        val label = LocationNormalizer.formatComponents(
            locality = address.locality,
            subLocality = address.subLocality,
            adminArea = address.adminArea,
            countryName = address.countryName,
        ) ?: return null
        if (!normalizeScript) return label
        val appLocale = context.resources.configuration.locales
            .let { if (it.isEmpty) Locale.getDefault() else it[0] }
        return LocationLabelScript.normalize(label, appLocale)
    }
}
