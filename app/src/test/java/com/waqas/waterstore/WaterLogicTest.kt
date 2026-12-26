package com.waqas.waterstore

import com.waqas.waterstore.data.CartLine
import com.waqas.waterstore.data.ReportLogic
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterRemittance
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
        assertEquals(3, WaterLogic.columnsForWidth(360))
        assertEquals(3, WaterLogic.columnsForWidth(411))
        assertEquals(4, WaterLogic.columnsForWidth(600))
        assertEquals(4, WaterLogic.columnsForWidth(700))
        assertEquals(4, WaterLogic.columnsForWidth(1000))
        assertEquals(5, WaterLogic.columnsForWidth(1280))
    }

    @Test
    fun productGridMetricsAreCompactAndFixed() {
        // هاتف نموذجي 360dp: ثلاثة أعمدة وبطاقة صغيرة مضغوطة
        val phone = WaterLogic.productGridMetrics(360)
        assertEquals(3, phone.columns)
        assertEquals(104, phone.cardWidthDp)
        assertEquals(62, phone.imageHeightDp)
        assertEquals(184, phone.cardHeightDp)
        // الصورة صغيرة محدودة على أي عرض
        listOf(300, 360, 411, 600, 700, 1000, 1280).forEach { width ->
            val metrics = WaterLogic.productGridMetrics(width)
            assertTrue(
                "image too tall at $width",
                metrics.imageHeightDp * 2 <= metrics.cardHeightDp
            )
            assertTrue(metrics.imageHeightDp <= 72)
            assertEquals(
                metrics.imageHeightDp + WaterLogic.CARD_BODY_HEIGHT_DP,
                metrics.cardHeightDp
            )
        }
    }

    @Test
    fun productRowsFillAcrossSections() {
        // صنفان من قسمين مختلفين يجلسان في صف واحد متجاورين،
        // فلا يقف كل صنف وحيدًا تحت عنوان قسمه ونصف الشاشة فارغ
        val items = listOf(
            WaterProduct(id = "carton", name = "مياه", size = "كرتون 600 مل × 50",
                price = 70.0),
            WaterProduct(id = "single", name = "مونتانا", size = "حبة",
                price = 0.5)
        )
        val sections = WaterLogic.organizedProducts(items)
        assertEquals(2, sections.size)
        val rows = WaterLogic.productRows(sections, 3)
        assertEquals(1, rows.size)
        assertEquals(listOf("carton", "single"), rows[0].map { it.id })
        // سبعة أصناف في ثلاثة أعمدة: صفان ممتلئان وصف أخير
        val many = (1..7).map {
            WaterProduct(id = "p$it", name = "مياه $it", size = "حبة", price = 1.0)
        }
        val manyRows = WaterLogic.productRows(
            WaterLogic.organizedProducts(many), 3
        )
        assertEquals(listOf(3, 3, 1), manyRows.map { it.size })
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
    fun parseCoordinatesFromTextAndLinks() {
        val plain = WaterLogic.parseCoordinates("24.7136, 46.6753")
        assertNotNull(plain)
        assertEquals(24.7136, plain!!.first, 0.0001)
        val link = WaterLogic.parseCoordinates(
            "https://example.com/location?q=21.4858,39.1925"
        )
        assertNotNull(link)
        assertEquals(39.1925, link!!.second, 0.0001)
        val at = WaterLogic.parseCoordinates(
            "https://example.com/location/@24.7136,46.6753,17z"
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

    @Test
    fun orderUpdateDetectionNotifiesOncePerRealChange() {
        val base = WaterOrder(
            id = "o1", itemsText = "كرتون 330 مل × 1 = 18 ر.س",
            total = 18.0, status = WaterOrder.STATUS_NEW,
            eventsText = WaterLogic.appendEvent("", "أُنشئ الطلب", 1000L)
        )
        val signatures = mapOf(
            base.id to WaterLogic.orderUpdateSignature(base)
        )
        // لا تغيير: لا تنبيه
        assertTrue(WaterLogic.detectOrderUpdates(signatures, listOf(base)).isEmpty())
        // نبض إحداثيات الموقع وحده: لا تنبيه صوتي
        val moved = base.copy(
            deliveryLat = 24.71, deliveryLng = 46.67,
            deliveryLocationAt = 9999L, updatedAt = 9999L
        )
        assertTrue(WaterLogic.detectOrderUpdates(signatures, listOf(moved)).isEmpty())
        // تغير الحالة: تنبيه واحد بعنوان واضح
        val preparing = base.copy(status = WaterOrder.STATUS_PREPARING)
        val notices = WaterLogic.detectOrderUpdates(signatures, listOf(preparing))
        assertEquals(1, notices.size)
        assertTrue(notices[0].title.contains("قيد التجهيز"))
        assertTrue(notices[0].body.contains("18 ر.س"))
        // بعد حفظ البصمة الجديدة لا يتكرر التنبيه نفسه
        val updated = mapOf(
            base.id to WaterLogic.orderUpdateSignature(preparing)
        )
        assertTrue(
            WaterLogic.detectOrderUpdates(updated, listOf(preparing)).isEmpty()
        )
        // طلب لم يُرصد من قبل (قديم عند أول فحص): لا تنبيه
        assertTrue(
            WaterLogic.detectOrderUpdates(emptyMap(), listOf(preparing)).isEmpty()
        )
    }

    @Test
    fun orderUpdateDetectionCoversDriverAndEvents() {
        val assigned = WaterOrder(
            id = "o2", total = 20.0, status = WaterOrder.STATUS_ASSIGNED,
            deliveryUid = "d1", deliveryName = "سائق أول",
            deliveryPhone = "0500000000",
            eventsText = WaterLogic.appendEvent("", "أُسند الطلب", 1000L)
        )
        val signatures = mapOf(
            assigned.id to WaterLogic.orderUpdateSignature(assigned)
        )
        // تغيير موظف التوصيل دون تغير الحالة
        val newDriver = assigned.copy(
            deliveryUid = "d2", deliveryName = "سائق ثانٍ"
        )
        val driverNotices =
            WaterLogic.detectOrderUpdates(signatures, listOf(newDriver))
        assertEquals(1, driverNotices.size)
        assertTrue(driverNotices[0].title.contains("سائق ثانٍ"))
        // حدث جديد في السجل دون تغير الحالة أو الموظف
        val withEvent = assigned.copy(
            eventsText = WaterLogic.appendEvent(
                assigned.eventsText, "وصل موظف التوصيل", 2000L
            )
        )
        val eventNotices =
            WaterLogic.detectOrderUpdates(signatures, listOf(withEvent))
        assertEquals(1, eventNotices.size)
        assertTrue(eventNotices[0].title.contains("وصل موظف التوصيل"))
        // التسليم والإلغاء عناوينهما واضحة
        val delivered = assigned.copy(status = WaterOrder.STATUS_DELIVERED)
        assertTrue(
            WaterLogic.detectOrderUpdates(signatures, listOf(delivered))[0]
                .title.contains("تم تسليم")
        )
        val cancelled = assigned.copy(status = WaterOrder.STATUS_CANCELLED)
        assertTrue(
            WaterLogic.detectOrderUpdates(signatures, listOf(cancelled))[0]
                .title.contains("أُلغي")
        )
    }

    @Test
    fun periodReportDeficitAndRemittance() {
        val anchor = System.currentTimeMillis()
        val (start, _) = ReportLogic.range(false, anchor)
        val h = 3_600_000L
        fun order(id: String, status: String, total: Double,
                  collected: Double, at: Long, items: String = "") =
            WaterOrder(id = id, status = status, total = total,
                collectedAmount = collected, createdAt = at,
                updatedAt = at + h, deliveryUid = "d1",
                deliveryName = "مندوب", itemsText = items,
                eventsText = if (status == WaterOrder.STATUS_DELIVERED)
                    "${at + h}|سُلّم الطلب وحُصّل" else "")
        val orders = listOf(
            order("1", WaterOrder.STATUS_DELIVERED, 100.0, 90.0, start + h,
                "مياه (كرتون) × 2 = 36 ر.س\nجالون (19 لتر) × 1 = 64 ر.س"),
            order("2", WaterOrder.STATUS_DELIVERED, 50.0, 50.0, start + 2 * h),
            order("3", WaterOrder.STATUS_NEW, 30.0, 0.0, start + 3 * h),
            order("4", WaterOrder.STATUS_CANCELLED, 20.0, 0.0, start + 4 * h)
        )
        val remittances = listOf(WaterRemittance(
            id = "r1", driverUid = "d1", driverName = "مندوب",
            amount = 100.0, createdAt = start + 5 * h))
        val r = ReportLogic.compute(orders, remittances, false, anchor)
        assertEquals(4, r.orders.size)
        assertEquals(180.0, r.sales, 0.001)
        assertEquals(2, r.deliveredOrders.size)
        assertEquals(140.0, r.collected, 0.001)
        assertEquals(1, r.pendingCount)
        assertEquals(30.0, r.pendingAmount, 0.001)
        assertEquals(1, r.cancelledCount)
        assertEquals(2, r.topItems[0].quantity)
        assertEquals(36.0, r.topItems[0].value, 0.001)
        assertEquals(40.0, r.driverAccounts[0].balance, 0.001)
        assertEquals(10.0, r.shortageAmount, 0.001)
        assertEquals(50.0, r.totalDeficit, 0.001)
        assertEquals(40.0, r.unremitted, 0.001)
        val monthly = ReportLogic.compute(orders, remittances, true, anchor)
        assertEquals(180.0, monthly.sales, 0.001)
        assertEquals(40.0,
            ReportLogic.driverBalance(orders, remittances, "d1"), 0.001)
        val settled = remittances + WaterRemittance(
            id = "r2", driverUid = "d1", amount = 40.0,
            createdAt = start + 6 * h)
        assertEquals(0.0,
            ReportLogic.driverBalance(orders, settled, "d1"), 0.001)
        assertTrue(ReportLogic.csvReport(r, "اليوم").contains("إجمالي العجز,50.0"))
        assertTrue(ReportLogic.textReport(r, "اليوم").contains("مندوب"))
    }
}
