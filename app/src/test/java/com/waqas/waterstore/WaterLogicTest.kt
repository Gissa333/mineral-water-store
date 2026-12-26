package com.waqas.waterstore

import com.waqas.waterstore.data.CartLine
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.data.WaterProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/** اختبارات نموذج البيانات: سلة وحالات وموقع وتتبع. */
class WaterLogicTest {

    @Test
    fun cartTotalAndCount() {
        val lines = listOf(
            CartLine(WaterProduct(id = "a", name = "كرتون", size = "330", price = 18.0), 2),
            CartLine(WaterProduct(id = "b", name = "جالون", size = "19", price = 25.0), 1)
        )
        assertEquals(61.0, WaterLogic.cartTotal(lines), 0.001)
        assertEquals(3, WaterLogic.cartCount(lines))
        assertTrue(WaterLogic.itemsText(lines).contains("× 2"))
    }

    @Test
    fun statusLabelsCoverAllStates() {
        assertEquals("جديد", WaterLogic.statusLabel(WaterOrder.STATUS_NEW))
        assertEquals("جاهز للتوصيل", WaterLogic.statusLabel(WaterOrder.STATUS_READY))
        assertEquals("أُسند لموظف", WaterLogic.statusLabel(WaterOrder.STATUS_ASSIGNED))
        assertEquals("تم الاستلام من المتجر", WaterLogic.statusLabel(WaterOrder.STATUS_PICKED_UP))
        assertEquals("في الطريق إليك", WaterLogic.statusLabel(WaterOrder.STATUS_ON_THE_WAY))
        assertEquals("وصل موظف التوصيل", WaterLogic.statusLabel(WaterOrder.STATUS_ARRIVED))
        assertEquals("تم التسليم", WaterLogic.statusLabel(WaterOrder.STATUS_DELIVERED))
        assertEquals(9, WaterOrder.ALL_STATUSES.size)
    }

    @Test
    fun seedProductsAreCompleteAndPriced() {
        val seed = WaterLogic.seedProducts(1000L)
        assertEquals(6, seed.size)
        assertTrue(seed.all { it.name.isNotBlank() && it.size.isNotBlank() })
        assertTrue(seed.all { it.price > 0 && it.available })
    }

    @Test
    fun priceFormatting() {
        assertEquals("18 ر.س", WaterLogic.formatPrice(18.0))
        assertEquals("18.50 ر.س", WaterLogic.formatPrice(18.5))
    }

    @Test
    fun parseCoordinatesFromTextAndMapsLinks() {
        val plain = WaterLogic.parseCoordinates("24.7136, 46.6753")
        assertNotNull(plain)
        assertEquals(24.7136, plain!!.first, 0.0001)
        val link = WaterLogic.parseCoordinates(
            "https://maps.google.com/?q=21.4858,39.1925"
        )
        assertNotNull(link)
        assertEquals(39.1925, link!!.second, 0.0001)
        val at = WaterLogic.parseCoordinates(
            "https://www.google.com/maps/@24.7136,46.6753,17z"
        )
        assertNotNull(at)
        assertNull(WaterLogic.parseCoordinates("حي النرجس"))
        assertNull(WaterLogic.parseCoordinates(""))
    }

    @Test
    fun distanceAndEventsAndCode() {
        val km = WaterLogic.distanceKm(24.7136, 46.6753, 21.4858, 39.1925)
        assertTrue(km in 800.0..900.0)
        assertEquals(0.0, WaterLogic.distanceKm(24.0, 46.0, 24.0, 46.0), 0.001)
        val events = WaterLogic.appendEvent("", "أُنشئ الطلب", 1000L)
        val more = WaterLogic.appendEvent(events, "خرج للتوصيل", 2000L)
        assertEquals(2, more.lines().size)
        assertEquals(4, WaterLogic.newConfirmationCode(123456789L).length)
    }
}
