package com.waqas.waterstore

import com.waqas.waterstore.data.LiveMapMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/** خريطة التتبع الداخلية: العلامات داخل المنطقة دائمًا. */
class LiveMapMathTest {

    @Test
    fun closeDriverAndCustomerBothInsideMap() {
        val customer = LiveMapMath.GeoPoint(24.6195, 46.7370)
        val driver = LiveMapMath.GeoPoint(24.6205, 46.7380)
        val viewport = LiveMapMath.viewportFor(customer, driver, 1080, 1100)
        val customerPx = LiveMapMath.screenPoint(customer, viewport, 1080, 1100)
        val driverPx = LiveMapMath.screenPoint(driver, viewport, 1080, 1100)
        assertTrue(LiveMapMath.isInside(customerPx, 1080, 1100, 40))
        assertTrue(LiveMapMath.isInside(driverPx, 1080, 1100, 40))
    }

    @Test
    fun sameLocationMarkersAtMapCenter() {
        val point = LiveMapMath.GeoPoint(24.6195, 46.7370)
        val viewport = LiveMapMath.viewportFor(point, point, 1080, 1100)
        val px = LiveMapMath.screenPoint(point, viewport, 1080, 1100)
        assertEquals(540.0, px.x, 1.0)
        assertEquals(550.0, px.y, 1.0)
    }

    @Test
    fun farPointsFitByZoomingOut() {
        val customer = LiveMapMath.GeoPoint(24.7136, 46.6753)
        val driver = LiveMapMath.GeoPoint(21.4858, 39.1925)
        val viewport = LiveMapMath.viewportFor(customer, driver, 1080, 1100)
        assertTrue(
            LiveMapMath.isInside(
                LiveMapMath.screenPoint(customer, viewport, 1080, 1100),
                1080, 1100, 20
            )
        )
        assertTrue(
            LiveMapMath.isInside(
                LiveMapMath.screenPoint(driver, viewport, 1080, 1100),
                1080, 1100, 20
            )
        )
    }

    @Test
    fun tileFailureNeverHidesFallbackMap() {
        assertTrue(LiveMapMath.fallbackMapAlwaysVisible(tileLoadFailed = true))
        assertTrue(LiveMapMath.fallbackMapAlwaysVisible(tileLoadFailed = false))
        val viewport = LiveMapMath.viewportFor(
            LiveMapMath.GeoPoint(24.6195, 46.7370),
            LiveMapMath.GeoPoint(24.6205, 46.7380),
            1080, 1100
        )
        assertTrue(LiveMapMath.tileKeys(viewport, 1080, 1100).isNotEmpty())
    }

    @Test
    fun mapHeightIsExplicitAndLarge() {
        // شاشة هاتف نموذجية: الخريطة 48% على الأقل ولا تقل عن 380dp
        assertTrue(LiveMapMath.mapHeightPx(2400, 3f) >= 1152)
        assertTrue(LiveMapMath.mapHeightPx(1600, 3f) >= 1140)
        assertTrue(LiveMapMath.mapHeightPx(800, 2f) >= 760)
    }

    @Test
    fun invalidAndZeroCoordinatesRejected() {
        assertEquals(null, LiveMapMath.validPoint(0.0, 0.0))
        assertEquals(null, LiveMapMath.validPoint(91.0, 46.0))
        assertTrue(LiveMapMath.validPoint(24.6195, 46.7370) != null)
    }
}
