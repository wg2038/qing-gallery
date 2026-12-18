package io.github.wg2038.qinggallery.data.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverseGeocodeWorkerTest {

    @Test
    fun `missing ACCESS_MEDIA_LOCATION treats non-found extraction as Unavailable instead of NoGps`() {
        assertEquals(
            CoordinateExtractionResult.Unavailable,
            ReverseGeocodeWorker.finalizeCoordinateExtractionResult(
                result = CoordinateExtractionResult.NoGps,
                hasMediaLocation = false,
            ),
        )
        assertEquals(
            CoordinateExtractionResult.Unavailable,
            ReverseGeocodeWorker.finalizeCoordinateExtractionResult(
                result = CoordinateExtractionResult.Unavailable,
                hasMediaLocation = false,
            ),
        )
        val found = CoordinateExtractionResult.Found(31.2304, 121.4737)
        assertEquals(
            found,
            ReverseGeocodeWorker.finalizeCoordinateExtractionResult(
                result = found,
                hasMediaLocation = false,
            ),
        )
    }

    @Test
    fun `granted ACCESS_MEDIA_LOCATION distinguishes definite NoGps from transient Unavailable`() {
        assertEquals(
            CoordinateExtractionResult.NoGps,
            ReverseGeocodeWorker.finalizeCoordinateExtractionResult(
                result = CoordinateExtractionResult.NoGps,
                hasMediaLocation = true,
            ),
        )
        assertEquals(
            CoordinateExtractionResult.Unavailable,
            ReverseGeocodeWorker.finalizeCoordinateExtractionResult(
                result = CoordinateExtractionResult.Unavailable,
                hasMediaLocation = true,
            ),
        )
    }

    @Test
    fun `fallback extraction preserves Unavailable when original URI failed transiently`() {
        assertEquals(
            CoordinateExtractionResult.Unavailable,
            ReverseGeocodeWorker.resolveFallbackExtractionResult(
                primary = CoordinateExtractionResult.Unavailable,
                fallback = CoordinateExtractionResult.NoGps,
            ),
        )
        assertEquals(
            CoordinateExtractionResult.NoGps,
            ReverseGeocodeWorker.resolveFallbackExtractionResult(
                primary = CoordinateExtractionResult.NoGps,
                fallback = CoordinateExtractionResult.NoGps,
            ),
        )
        val found = CoordinateExtractionResult.Found(22.5431, 114.0579)
        assertEquals(
            found,
            ReverseGeocodeWorker.resolveFallbackExtractionResult(
                primary = CoordinateExtractionResult.Unavailable,
                fallback = found,
            ),
        )
    }

    @Test
    fun `connected retry input data sets KEY_IS_CONTINUATION to true alongside retry attempt`() {
        val data = ReverseGeocodeWorker.buildConnectedRetryInputData(attempt = 2)
        assertEquals(2, data.getInt(ReverseGeocodeWorker.KEY_RETRY_ATTEMPT, -1))
        assertTrue(data.getBoolean(ReverseGeocodeWorker.KEY_IS_CONTINUATION, false))
    }
}
