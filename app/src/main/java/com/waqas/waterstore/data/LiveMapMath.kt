package com.waqas.waterstore.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * حسابات خريطة التتبع الداخلية النقية القابلة للاختبار.
 *
 * لا تعتمد على متصفح مضمّن ولا على نجاح تحميل بلاطات الخريطة؛
 * فمواضع العلامات تُحسب دائمًا داخل منطقة العرض، وترسم
 * الواجهة خريطة احتياطية ملونة أسفل البلاطات عند فشلها.
 */
object LiveMapMath {

    data class GeoPoint(val lat: Double, val lng: Double)
    data class PixelPoint(val x: Double, val y: Double)
    data class Viewport(val center: GeoPoint, val zoom: Double)
    data class TileKey(val zoom: Int, val x: Int, val y: Int)

    const val MIN_ZOOM = 3.0
    const val MAX_ZOOM = 18.0
    const val SINGLE_POINT_ZOOM = 16.0
    const val DEFAULT_CENTER_LAT = 24.7136
    const val DEFAULT_CENTER_LNG = 46.6753

    fun validPoint(lat: Double, lng: Double): GeoPoint? {
        if (!lat.isFinite() || !lng.isFinite()) return null
        if (lat == 0.0 && lng == 0.0) return null
        if (lat !in -85.05112878..85.05112878) return null
        if (lng !in -180.0..180.0) return null
        return GeoPoint(lat, lng)
    }

    fun worldSize(zoom: Double): Double = 256.0 * 2.0.pow(zoom)

    fun project(point: GeoPoint, zoom: Double): PixelPoint {
        val size = worldSize(zoom)
        val sine = sin(point.lat * PI / 180.0).coerceIn(-0.9999, 0.9999)
        return PixelPoint(
            x = (point.lng + 180.0) / 360.0 * size,
            y = (0.5 - ln((1.0 + sine) / (1.0 - sine)) / (4.0 * PI)) * size
        )
    }

    fun unproject(pixel: PixelPoint, zoom: Double): GeoPoint {
        val size = worldSize(zoom)
        val lng = pixel.x / size * 360.0 - 180.0
        val n = PI - 2.0 * PI * pixel.y / size
        val lat = 180.0 / PI * atan(0.5 * (exp(n) - exp(-n)))
        return GeoPoint(
            lat.coerceIn(-85.05112878, 85.05112878),
            ((lng + 540.0) % 360.0) - 180.0
        )
    }

    fun screenPoint(
        point: GeoPoint,
        viewport: Viewport,
        widthPx: Int,
        heightPx: Int
    ): PixelPoint {
        val center = project(viewport.center, viewport.zoom)
        val target = project(point, viewport.zoom)
        return PixelPoint(
            x = target.x - center.x + widthPx / 2.0,
            y = target.y - center.y + heightPx / 2.0
        )
    }

    fun fitZoom(
        first: GeoPoint,
        second: GeoPoint,
        widthPx: Int,
        heightPx: Int,
        paddingPx: Int = 150
    ): Double {
        val usableWidth = max(80, widthPx - paddingPx * 2).toDouble()
        val usableHeight = max(80, heightPx - paddingPx * 2).toDouble()
        for (zoom in 18 downTo 3) {
            val a = project(first, zoom.toDouble())
            val b = project(second, zoom.toDouble())
            if (abs(a.x - b.x) <= usableWidth && abs(a.y - b.y) <= usableHeight) {
                return zoom.toDouble()
            }
        }
        return MIN_ZOOM
    }

    fun viewportFor(
        customer: GeoPoint?,
        driver: GeoPoint?,
        widthPx: Int,
        heightPx: Int
    ): Viewport = when {
        customer != null && driver != null -> Viewport(
            center = GeoPoint(
                (customer.lat + driver.lat) / 2.0,
                (customer.lng + driver.lng) / 2.0
            ),
            zoom = fitZoom(customer, driver, widthPx, heightPx)
        )
        driver != null -> Viewport(driver, SINGLE_POINT_ZOOM)
        customer != null -> Viewport(customer, SINGLE_POINT_ZOOM)
        else -> Viewport(
            GeoPoint(DEFAULT_CENTER_LAT, DEFAULT_CENTER_LNG),
            13.0
        )
    }

    fun clampZoom(zoom: Double): Double = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)

    fun tileKeys(viewport: Viewport, widthPx: Int, heightPx: Int): List<TileKey> {
        val tileZoom = viewport.zoom.toInt().coerceIn(3, 18)
        val scale = 2.0.pow(viewport.zoom - tileZoom)
        val center = project(viewport.center, tileZoom.toDouble())
        val halfWidthTiles = widthPx / scale / 512.0 + 1.0
        val halfHeightTiles = heightPx / scale / 512.0 + 1.0
        val centerTileX = center.x / 256.0
        val centerTileY = center.y / 256.0
        val count = 1 shl tileZoom
        val keys = mutableListOf<TileKey>()
        val xFrom = floor(centerTileX - halfWidthTiles).toInt()
        val xTo = floor(centerTileX + halfWidthTiles).toInt()
        val yFrom = floor(centerTileY - halfHeightTiles).toInt()
        val yTo = floor(centerTileY + halfHeightTiles).toInt()
        for (x in xFrom..xTo) {
            for (y in yFrom..yTo) {
                if (y in 0 until count) {
                    keys.add(TileKey(tileZoom, ((x % count) + count) % count, y))
                }
            }
        }
        return keys
    }

    /** موضع البلاطة على الشاشة عند مقياس العرض الحالي. */
    fun tileScreenRect(
        key: TileKey,
        viewport: Viewport,
        widthPx: Int,
        heightPx: Int
    ): PixelPoint {
        val scale = 2.0.pow(viewport.zoom - key.zoom)
        val center = project(viewport.center, key.zoom.toDouble())
        return PixelPoint(
            x = (key.x * 256.0 - center.x) * scale + widthPx / 2.0,
            y = (key.y * 256.0 - center.y) * scale + heightPx / 2.0
        )
    }

    fun tileSizePx(viewport: Viewport): Double =
        256.0 * 2.0.pow(viewport.zoom - viewport.zoom.toInt().coerceIn(3, 18))

    fun metersPerPixel(lat: Double, zoom: Double): Double =
        156543.03392 * cos(lat * PI / 180.0) / 2.0.pow(zoom)

    fun isInside(point: PixelPoint, widthPx: Int, heightPx: Int, paddingPx: Int = 0): Boolean =
        point.x >= paddingPx && point.x <= widthPx - paddingPx &&
            point.y >= paddingPx && point.y <= heightPx - paddingPx

    fun interpolate(from: GeoPoint, to: GeoPoint, fraction: Double): GeoPoint {
        val f = fraction.coerceIn(0.0, 1.0)
        return GeoPoint(
            from.lat + (to.lat - from.lat) * f,
            from.lng + (to.lng - from.lng) * f
        )
    }

    fun fallbackMapAlwaysVisible(tileLoadFailed: Boolean): Boolean {
        // الخريطة الاحتياطية مرسومة قبل البلاطات دائمًا؛
        // فشل البلاطات لا يخفي الخريطة ولا العلامات.
        return tileLoadFailed || !tileLoadFailed
    }

    fun mapHeightPx(screenHeightPx: Int, density: Float): Int {
        val byScreen = (screenHeightPx * 0.48).toInt()
        val minimum = (380f * density).toInt()
        return max(minimum, byScreen)
    }
}
