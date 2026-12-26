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
    fun seedProductsOrganizeIntoSections() {
        val sections = WaterLogic.organizedProducts(WaterLogic.seedProducts(1000L))
        assertEquals(
            listOf(
                WaterLogic.CATEGORY_SMALL_CARTONS,
                WaterLogic.CATEGORY_LARGE_CARTONS,
                WaterLogic.CATEGORY_GLASS,
                WaterLogic.CATEGORY_BOTTLES,
                WaterLogic.CATEGORY_GALLONS
            ),
            sections.map { it.first }
        )
        // كراتين صغيرة: 330 قبل 600
        assertEquals(
            listOf("seed-330x40", "seed-600x30"),
            sections[0].second.map { it.id }
        )
        assertEquals(330.0, WaterLogic.volumeMl(sections[0].second[0]), 0.001)
        assertEquals(1500.0, WaterLogic.volumeMl(sections[1].second[0]), 0.001)
        assertEquals(19000.0, WaterLogic.volumeMl(sections[4].second[0]), 0.001)
    }

    @Test
    fun unavailableProductsGoLastInSection() {
        val items = listOf(
            WaterProduct(id = "off", name = "مياه", size = "كرتون 200 مل × 40",
                price = 10.0, available = false),
            WaterProduct(id = "on", name = "مياه", size = "كرتون 600 مل × 30",
                price = 20.0, available = true)
        )
        val section = WaterLogic.organizedProducts(items).single()
        assertEquals(listOf("on", "off"), section.second.map { it.id })
    }

    @Test
    fun columnsAdaptToScreenWidth() {
        assertEquals(2, WaterLogic.columnsForWidth(300))
        assertEquals(2, WaterLogic.columnsForWidth(360))
        assertEquals(2, WaterLogic.columnsForWidth(411))
        assertEquals(3, WaterLogic.columnsForWidth(600))
        assertEquals(4, WaterLogic.columnsForWidth(700))
        assertEquals(4, WaterLogic.columnsForWidth(1000))
        assertEquals(5, WaterLogic.columnsForWidth(1280))
    }

    @Test
    fun productGridMetricsAreCompactAndFixed() {
        // هاتف نموذجي 360dp: عمودان وبطاقة مضغوطة بصورة محدودة
        val phone = WaterLogic.productGridMetrics(360)
        assertEquals(2, phone.columns)
        assertEquals(159, phone.cardWidthDp)
        assertEquals(87, phone.imageHeightDp)
        assertEquals(261, phone.cardHeightDp)
        // الصورة لا تتجاوز ثلث البطاقة أبدًا على أي عرض
        listOf(300, 360, 411, 600, 700, 1000, 1280).forEach { width ->
            val metrics = WaterLogic.productGridMetrics(width)
            assertTrue(
                "image too tall at $width",
                metrics.imageHeightDp * 3 <= metrics.cardHeightDp + 3
            )
            assertTrue(metrics.imageHeightDp <= 88)
            assertEquals(
                metrics.imageHeightDp + WaterLogic.CARD_BODY_HEIGHT_DP,
                metrics.cardHeightDp
            )
        }
    }

    @Test
    fun productCardLinesAlwaysCarryInfo() {
        // صنف بصورة data URI وصنف بلا صورة: كلاهما بمعلومات كاملة
        val withImage = WaterProduct(
            id = "img", name = "مياه وقاص", size = "كرتونة 330 مللي لتر",
            price = 18.0, imageUrl = "data:image/jpeg;base64,/9j/4AAQ"
        )
        val noImage = WaterProduct(id = "plain", name = "", size = "", price = 8.0)
        listOf(withImage, noImage).forEach { product ->
            val lines = WaterLogic.productSummaryLines(product)
            assertEquals(4, lines.size)
            assertTrue(lines.all { it.isNotBlank() })
        }
        assertTrue(WaterLogic.productSummaryLines(withImage)[0].contains("مياه وقاص"))
        assertTrue(WaterLogic.productSummaryLines(withImage)[2].contains("18"))
        // استنتاج القسم من صيغ بديلة لا يرمي صنف الماء في «أخرى»
        assertEquals(
            WaterLogic.CATEGORY_SMALL_CARTONS, WaterLogic.categoryOf(withImage)
        )
        assertEquals(
            WaterLogic.CATEGORY_BOTTLES,
            WaterLogic.categoryOf(WaterProduct(name = "مياه معدنية", size = "عبوات"))
        )
        assertEquals(
            WaterLogic.CATEGORY_GALLONS,
            WaterLogic.categoryOf(WaterProduct(name = "قالون", size = "19 ليتر"))
        )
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
