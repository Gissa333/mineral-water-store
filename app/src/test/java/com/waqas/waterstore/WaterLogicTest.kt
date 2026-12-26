package com.waqas.waterstore

import com.waqas.waterstore.data.CartLine
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.data.WaterProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/** اختبارات نموذج البيانات: سلة وحالات وأصناف ابتدائية. */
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
        assertEquals("قيد التجهيز", WaterLogic.statusLabel(WaterOrder.STATUS_PREPARING))
        assertEquals("خرج للتوصيل", WaterLogic.statusLabel(WaterOrder.STATUS_ON_THE_WAY))
        assertEquals("تم التسليم", WaterLogic.statusLabel(WaterOrder.STATUS_DELIVERED))
        assertEquals("ملغي", WaterLogic.statusLabel(WaterOrder.STATUS_CANCELLED))
        assertEquals(5, WaterOrder.ALL_STATUSES.size)
    }

    @Test
    fun seedProductsAreCompleteAndPriced() {
        val seed = WaterLogic.seedProducts(1000L)
        assertEquals(6, seed.size)
        assertTrue(seed.all { it.name.isNotBlank() && it.size.isNotBlank() })
        assertTrue(seed.all { it.price > 0 && it.available })
        assertEquals(seed.size, seed.map { it.id }.toSet().size)
    }

    @Test
    fun priceFormatting() {
        assertEquals("18 ر.س", WaterLogic.formatPrice(18.0))
        assertEquals("18.50 ر.س", WaterLogic.formatPrice(18.5))
    }
}
