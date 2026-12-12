package io.github.wg2038.qinggallery.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesPermissionChromeTest {

    @Test
    fun `without media location permission only the centered grant view shows`() {
        val chrome = placesPermissionChrome(hasMediaLocationPermission = false)
        assertFalse(chrome.showGeotaggedSummary)
        assertFalse(chrome.showRescanAction)
        assertTrue(chrome.showPermissionGrant)
    }

    @Test
    fun `with media location permission summary and rescan return and grant view hides`() {
        val chrome = placesPermissionChrome(hasMediaLocationPermission = true)
        assertTrue(chrome.showGeotaggedSummary)
        assertTrue(chrome.showRescanAction)
        assertFalse(chrome.showPermissionGrant)
    }

    @Test
    fun `content state separates first scan loading from a truly empty result`() {
        // No permission always wins, even mid-scan flags.
        assertEquals(
            PlacesContentState.GRANT,
            placesContentState(
                hasMediaLocationPermission = false,
                cityPlacesEmpty = true,
                isScanning = true,
            ),
        )
        assertEquals(
            PlacesContentState.GRANT,
            placesContentState(
                hasMediaLocationPermission = false,
                cityPlacesEmpty = false,
                isScanning = false,
            ),
        )
        // Empty but scanning (including the grant instant before Worker RUNNING): loading, not empty.
        assertEquals(
            PlacesContentState.SCANNING,
            placesContentState(
                hasMediaLocationPermission = true,
                cityPlacesEmpty = true,
                isScanning = true,
            ),
        )
        // Empty and the scan has finished: only now is the empty state truthful.
        assertEquals(
            PlacesContentState.EMPTY,
            placesContentState(
                hasMediaLocationPermission = true,
                cityPlacesEmpty = true,
                isScanning = false,
            ),
        )
        // Rows win over the scanning flag (rescan over existing data keeps the list).
        assertEquals(
            PlacesContentState.LIST,
            placesContentState(
                hasMediaLocationPermission = true,
                cityPlacesEmpty = false,
                isScanning = true,
            ),
        )
        assertEquals(
            PlacesContentState.LIST,
            placesContentState(
                hasMediaLocationPermission = true,
                cityPlacesEmpty = false,
                isScanning = false,
            ),
        )
    }
}
