package com.waqas.waterstore.data

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/** صنف مياه معدني كما يظهر في المتجر ويديره تطبيق التحكم. */
data class WaterProduct(
    val id: String = "",
    val name: String = "",
    val size: String = "",
    val description: String = "",
    val price: Double = 0.0,
    val available: Boolean = true,
    val imageUrl: String = "",
    val icon: String = "💧",
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

/** طلب عميل واحد من متجر المياه مع موقع التسليم وتتبع التوصيل. */
data class WaterOrder(
    val id: String = "",
    val ownerId: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val customerAddress: String = "",
    val notes: String = "",
    val itemsText: String = "",
    val total: Double = 0.0,
    val status: String = STATUS_NEW,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    // موقع تسليم العميل (0,0 تعني لم يُضف موقع)
    val customerLat: Double = 0.0,
    val customerLng: Double = 0.0,
    // موظف التوصيل المسند وإحداثياته الحية
    val deliveryUid: String = "",
    val deliveryName: String = "",
    val deliveryPhone: String = "",
    val deliveryLat: Double = 0.0,
    val deliveryLng: Double = 0.0,
    val deliveryLocationAt: Long = 0L,
    // بروتوكول التسليم
    val confirmationCode: String = "",
    val collectedAmount: Double = 0.0,
    val paymentMethod: String = "cash_on_delivery",
    val eventsText: String = ""
) {
    val hasCustomerLocation: Boolean get() = customerLat != 0.0 || customerLng != 0.0
    val hasDeliveryLocation: Boolean get() = deliveryLat != 0.0 || deliveryLng != 0.0

    companion object {
        const val STATUS_NEW = "new"
        const val STATUS_PREPARING = "preparing"
        const val STATUS_READY = "ready"
        const val STATUS_ASSIGNED = "assigned"
        const val STATUS_PICKED_UP = "picked_up"
        const val STATUS_ON_THE_WAY = "on_the_way"
        const val STATUS_ARRIVED = "arrived"
        const val STATUS_DELIVERED = "delivered"
        const val STATUS_CANCELLED = "cancelled"

        val ALL_STATUSES = listOf(
            STATUS_NEW, STATUS_PREPARING, STATUS_READY, STATUS_ASSIGNED,
            STATUS_PICKED_UP, STATUS_ON_THE_WAY, STATUS_ARRIVED,
            STATUS_DELIVERED, STATUS_CANCELLED
        )
    }
}

/** موظف توصيل مسجل ينتظر اعتماد التحكم أو معتمد. */
data class WaterDriver(
    val uid: String = "",
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val approved: Boolean = false,
    val available: Boolean = true,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val locationAt: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

/** سطر في سلة الشراء. */
data class CartLine(val product: WaterProduct, var quantity: Int)

/** دوال نقية قابلة للاختبار: التسميات والمجاميع والتنسيق والموقع. */
object WaterLogic {

    fun statusLabel(status: String): String = when (status) {
        WaterOrder.STATUS_NEW -> "جديد"
        WaterOrder.STATUS_PREPARING -> "قيد التجهيز"
        WaterOrder.STATUS_READY -> "جاهز للتوصيل"
        WaterOrder.STATUS_ASSIGNED -> "أُسند لموظف"
        WaterOrder.STATUS_PICKED_UP -> "تم الاستلام من المتجر"
        WaterOrder.STATUS_ON_THE_WAY -> "في الطريق إليك"
        WaterOrder.STATUS_ARRIVED -> "وصل موظف التوصيل"
        WaterOrder.STATUS_DELIVERED -> "تم التسليم"
        WaterOrder.STATUS_CANCELLED -> "ملغي"
        else -> status
    }

    fun cartTotal(lines: List<CartLine>): Double =
        lines.sumOf { it.product.price * it.quantity }

    fun cartCount(lines: List<CartLine>): Int = lines.sumOf { it.quantity }

    fun itemsText(lines: List<CartLine>): String =
        lines.joinToString("\n") { line ->
            "${line.product.name} (${line.product.size}) × ${line.quantity}" +
                " = ${formatPrice(line.product.price * line.quantity)}"
        }

    fun formatPrice(value: Double): String =
        if (value == value.toLong().toDouble()) "${value.toLong()} ر.س"
        else String.format(java.util.Locale.US, "%.2f ر.س", value)

    /** مسافة تقريبية بالكيلومتر بين إحداثيين (هافرساين). */
    fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) *
            kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
        return r * 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }

    fun formatDistance(km: Double): String =
        if (km < 1.0) "${(km * 1000).toInt()} متر تقريبًا"
        else String.format(java.util.Locale.US, "%.1f كم تقريبًا", km)

    /**
     * يستخرج إحداثيات من نص حر: "24.71, 46.67" أو رابط خرائط
     * يحوي @24.71,46.67 أو ?q=24.71,46.67 أو !3d..!4d...
     */
    fun parseCoordinates(text: String): Pair<Double, Double>? {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return null
        val patterns = listOf(
            Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)"""),
            Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)"""),
            Regex("""[?&]q=(-?\d+\.\d+),(-?\d+\.\d+)"""),
            Regex("""(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)""")
        )
        for (pattern in patterns) {
            val match = pattern.find(cleaned) ?: continue
            val lat = match.groupValues[1].toDoubleOrNull() ?: continue
            val lng = match.groupValues[2].toDoubleOrNull() ?: continue
            if (lat in -90.0..90.0 && lng in -180.0..180.0 &&
                (lat != 0.0 || lng != 0.0)
            ) return lat to lng
        }
        return null
    }

    /** يضيف حدثًا لسجل أحداث الطلب بسطر «وقت|نص». */
    fun appendEvent(eventsText: String, label: String, now: Long): String {
        val line = "$now|$label"
        return if (eventsText.isBlank()) line else "$eventsText\n$line"
    }

    /** رمز تأكيد تسليم من 4 أرقام يظهر للعميل ويطلبه الموظف. */
    fun newConfirmationCode(seed: Long): String =
        ((seed % 9000L) + 1000L).toString()

    // ---------- كشف تحديثات الطلب للتنبيه الصوتي والستارة ----------

    /** تنبيه تحديث طلب واحد جاهز للعرض على الستارة. */
    data class OrderUpdateNotice(
        val orderId: String,
        val title: String,
        val body: String
    )

    private const val SIGNATURE_SEPARATOR = "\u0001"

    /**
     * بصمة ما يستحق التنبيه في الطلب: الحالة وموظف التوصيل
     * وسجل الأحداث. إحداثيات الموقع ووقتها وupdatedAt خارج
     * البصمة عمدًا، فنبض التتبع الحي يتجدد بصمت في الخريطة
     * دون نغمة كل بضع ثوانٍ.
     */
    fun orderUpdateSignature(order: WaterOrder): String = listOf(
        order.status,
        order.deliveryUid,
        order.deliveryName,
        order.deliveryPhone,
        order.eventsText
    ).joinToString(SIGNATURE_SEPARATOR)

    private fun lastEventLabel(eventsText: String): String =
        eventsText.lines().lastOrNull { it.isNotBlank() }
            ?.substringAfter("|", "")?.trim() ?: ""

    private fun orderUpdateTitle(
        previous: List<String>, order: WaterOrder
    ): String {
        val previousStatus = previous.getOrElse(0) { "" }
        val previousDriverUid = previous.getOrElse(1) { "" }
        val previousDriverName = previous.getOrElse(2) { "" }
        val previousEvents = previous.getOrElse(4) { "" }
        return when {
            order.status != previousStatus -> when (order.status) {
                WaterOrder.STATUS_PREPARING -> "💧 طلبك قيد التجهيز"
                WaterOrder.STATUS_READY -> "💧 طلبك جاهز للتوصيل"
                WaterOrder.STATUS_ASSIGNED ->
                    "🚚 أُسند طلبك لموظف التوصيل"
                WaterOrder.STATUS_PICKED_UP ->
                    "🚚 استلم موظف التوصيل طلبك من المتجر"
                WaterOrder.STATUS_ON_THE_WAY ->
                    "🚚 طلبك في الطريق إليك"
                WaterOrder.STATUS_ARRIVED ->
                    "📍 وصل موظف التوصيل، استعد لاستلام طلبك"
                WaterOrder.STATUS_DELIVERED -> "✅ تم تسليم طلبك"
                WaterOrder.STATUS_CANCELLED -> "❌ أُلغي طلبك"
                else -> "💧 تحديث على طلبك: ${statusLabel(order.status)}"
            }
            order.deliveryUid != previousDriverUid ||
                order.deliveryName != previousDriverName ->
                if (order.deliveryUid.isBlank()) "🚚 تحديث على توصيل طلبك"
                else "🚚 موظف توصيل طلبك: ${order.deliveryName}"
            order.eventsText != previousEvents -> {
                val label = lastEventLabel(order.eventsText)
                if (label.isBlank()) "💧 تحديث على طلبك"
                else "💧 $label"
            }
            else -> "💧 تحديث على طلبك"
        }
    }

    private fun orderUpdateBody(order: WaterOrder): String {
        val parts = mutableListOf<String>()
        val firstItem = order.itemsText.lines()
            .firstOrNull { it.isNotBlank() }?.trim()
        if (!firstItem.isNullOrBlank()) parts += firstItem
        parts += "الإجمالي: ${formatPrice(order.total)}"
        parts += "الحالة: ${statusLabel(order.status)}"
        if (order.deliveryName.isNotBlank() &&
            order.status != WaterOrder.STATUS_DELIVERED &&
            order.status != WaterOrder.STATUS_CANCELLED
        ) {
            parts += "موظف التوصيل: ${order.deliveryName}" +
                if (order.deliveryPhone.isNotBlank())
                    " – ${order.deliveryPhone}" else ""
        }
        parts += "اضغط لعرض طلبك"
        return parts.joinToString("\n")
    }

    /**
     * يقارن بصمات آخر فحص بطلبات العميل الحالية ويعيد تنبيهًا
     * واحدًا لكل طلب تغيّرت بصمته فعلًا. طلب لم يُرصد من قبل
     * (قديم عند أول فحص، أو أنشأه العميل للتو) لا يُنبَّه عنه،
     * وتغيّر الإحداثيات وحده لا يغيّر البصمة فلا تنبيه له.
     * بعد التنبيه يحفظ المستدعي البصمات الجديدة، فلا يتكرر
     * التحديث نفسه.
     */
    fun detectOrderUpdates(
        previousSignatures: Map<String, String>,
        orders: List<WaterOrder>
    ): List<OrderUpdateNotice> = orders.mapNotNull { order ->
        val previous = previousSignatures[order.id] ?: return@mapNotNull null
        if (previous == orderUpdateSignature(order)) return@mapNotNull null
        OrderUpdateNotice(
            orderId = order.id,
            title = orderUpdateTitle(
                previous.split(SIGNATURE_SEPARATOR), order
            ),
            body = orderUpdateBody(order)
        )
    }

    // ---------- تنظيم الأصناف تلقائيًا ----------

    const val CATEGORY_SMALL_CARTONS = "كراتين صغيرة"
    const val CATEGORY_LARGE_CARTONS = "كراتين كبيرة"
    const val CATEGORY_BOTTLES = "قوارير"
    const val CATEGORY_GALLONS = "جالونات"
    const val CATEGORY_GLASS = "عبوات زجاجية"
    const val CATEGORY_OTHER = "أصناف أخرى"

    /** ترتيب الأقسام في المتجر من الأصغر إلى الأكبر. */
    val CATEGORY_ORDER = listOf(
        CATEGORY_SMALL_CARTONS, CATEGORY_LARGE_CARTONS, CATEGORY_GLASS,
        CATEGORY_BOTTLES, CATEGORY_GALLONS, CATEGORY_OTHER
    )

    private fun normalizeDigits(text: String): String = text.map { ch ->
        when (ch) {
            in '٠'..'٩' -> ('0' + (ch - '٠'))
            in '۰'..'۹' -> ('0' + (ch - '۰'))
            '٫' -> '.'
            else -> ch
        }
    }.joinToString("")

    /**
     * حجم العبوة الواحدة بالمليلتر مستنتجًا من اسم الصنف وحجمه:
     * «330 مل» = 330، و«1.5 لتر» = 1500، و«19 لتر» = 19000.
     * صفر يعني لم يُعرف الحجم.
     */
    fun volumeMl(product: WaterProduct): Double {
        val text = normalizeDigits("${product.name} ${product.size}").lowercase()
        val ml = Regex("""(\d+(?:\.\d+)?)\s*(?:مللي\s*لتر|مليلتر|مل|ml)""").find(text)
        if (ml != null) return ml.groupValues[1].toDoubleOrNull() ?: 0.0
        val liters = Regex("""(\d+(?:\.\d+)?)\s*(?:ليتر|لتر|liter|litre|l\b)""").find(text)
        if (liters != null) return (liters.groupValues[1].toDoubleOrNull() ?: 0.0) * 1000.0
        return 0.0
    }

    /** قسم الصنف مستنتجًا من بياناته دون حقل تصنيف إضافي. */
    fun categoryOf(product: WaterProduct): String {
        val text = normalizeDigits("${product.name} ${product.size} ${product.description}")
            .lowercase()
        val volume = volumeMl(product)
        return when {
            "زجاج" in text || "glass" in text -> CATEGORY_GLASS
            "جالون" in text || "قالون" in text || "برّادة" in text ||
                "برادة" in text || "gallon" in text ||
                volume >= 10_000.0 -> CATEGORY_GALLONS
            "كرتون" in text || "كرتونة" in text || "صندوق" in text ||
                "carton" in text || "box" in text ->
                if (volume in 1.0..600.0) CATEGORY_SMALL_CARTONS
                else CATEGORY_LARGE_CARTONS
            "قارورة" in text || "قاروره" in text || "عبوة" in text ||
                "عبوات" in text || "زجاجة" in text || "bottle" in text ||
                volume > 0.0 -> CATEGORY_BOTTLES
            // صنف مياه بلا حجم معروف يظهر في القوارير لا «أخرى»
            "مياه" in text || "ماء" in text || "water" in text ->
                CATEGORY_BOTTLES
            else -> CATEGORY_OTHER
        }
    }

    /**
     * ينظم الأصناف في أقسام مرتبة: المتوفر أولًا داخل كل قسم،
     * ثم الحجم تصاعديًا فالسعر فترتيب الأدمن فالاسم. غير المتوفر
     * يبقى ظاهرًا بعلامته لكنه يتأخر لآخر قسمه.
     */
    fun organizedProducts(
        products: List<WaterProduct>
    ): List<Pair<String, List<WaterProduct>>> {
        val grouped = products.groupBy { categoryOf(it) }
        return CATEGORY_ORDER.mapNotNull { category ->
            val items = grouped[category] ?: return@mapNotNull null
            category to items.sortedWith(
                compareByDescending<WaterProduct> { it.available }
                    .thenBy { if (volumeMl(it) > 0.0) volumeMl(it) else Double.MAX_VALUE }
                    .thenBy { it.price }
                    .thenBy { it.sortOrder }
                    .thenBy { it.name }
            )
        }
    }

    /**
     * سطور معلومات الصنف كما تظهر في بطاقته: الاسم والحجم والسعر
     * والتوفر. تُستخدم في البطاقة الاحتياطية وتُختبر بوحدة، فلا
     * يظهر صنف بلا معلومات أبدًا.
     */
    fun productSummaryLines(product: WaterProduct): List<String> = listOf(
        "${product.icon} ${product.name.ifBlank { "مياه معدنية" }}",
        product.size.ifBlank { "عبوة مياه معدنية" },
        formatPrice(product.price),
        if (product.available) "متوفر" else "غير متوفر حاليًا"
    )

    /** عدد أعمدة شبكة العرض: ثلاثة على الهاتف، وعمودان فقط إن ضاق جدًا. */
    fun columnsForWidth(widthDp: Int): Int = when {
        widthDp < 320 -> 2
        widthDp < 600 -> 3
        widthDp < 1200 -> 4
        else -> 5
    }

    /**
     * صفوف شبكة مستمرة واحدة: الأصناف مرتبة بالأقسام داخليًا
     * لكن بلا فواصل أقسام تكسر الصفوف، فصنفان من قسمين مختلفين
     * يجلسان متجاورين في الصف نفسه وتمتلئ الصفوف.
     */
    fun productRows(
        sections: List<Pair<String, List<WaterProduct>>>, columns: Int
    ): List<List<WaterProduct>> =
        sections.flatMap { it.second }.chunked(columns.coerceAtLeast(1))

    /**
     * أبعاد بطاقة المنتج الثابتة بالـdp: إطار صورة محدود الارتفاع
     * لا يتجاوز ثلث البطاقة مهما كانت أبعاد الصورة المرفوعة،
     * وبقية البطاقة نصوص وسعر وزر بارتفاعات ثابتة لا تُقص.
     * على هاتف 360dp: ثلاثة أعمدة، بطاقة 104dp، صورة 62dp،
     * وارتفاع البطاقة الكلي 184dp، فتظهر ست بطاقات تقريبًا
     * في الشاشة الواحدة دون نصف فارغ.
     */
    data class ProductGridMetrics(
        val columns: Int,
        val cardWidthDp: Int,
        val imageHeightDp: Int,
        val cardHeightDp: Int
    )

    // ارتفاع منطقة النص والسعر والزر والحشوات والمسافات داخل البطاقة
    const val CARD_BODY_HEIGHT_DP = 122

    fun productGridMetrics(screenWidthDp: Int): ProductGridMetrics {
        val columns = columnsForWidth(screenWidthDp)
        // حشوة المحتوى 16dp من كل جانب ومسافة 8dp بين الأعمدة
        val cardWidth = ((screenWidthDp - 32 - (columns - 1) * 8) / columns)
            .coerceAtLeast(88)
        // صورة صغيرة ثابتة نحو 60% من عرض البطاقة الصغيرة
        val imageHeight = (cardWidth * 60 / 100).coerceIn(52, 72)
        return ProductGridMetrics(
            columns = columns,
            cardWidthDp = cardWidth,
            imageHeightDp = imageHeight,
            cardHeightDp = imageHeight + CARD_BODY_HEIGHT_DP
        )
    }

    /** الأصناف الابتدائية التي يزرعها تطبيق التحكم عند التفعيل الأول. */
    fun seedProducts(now: Long): List<WaterProduct> = listOf(
        WaterProduct(
            id = "seed-330x40", name = "مياه معدنية طبيعية",
            size = "كرتون 330 مل × 40 عبوة",
            description = "عبوات صغيرة مناسبة للضيافة والمكاتب.",
            price = 18.0, icon = "💧", sortOrder = 1,
            createdAt = now, updatedAt = now
        ),
        WaterProduct(
            id = "seed-600x30", name = "مياه معدنية طبيعية",
            size = "كرتون 600 مل × 30 عبوة",
            description = "الحجم اليومي الأنسب للبيت والسيارة.",
            price = 20.0, icon = "🧴", sortOrder = 2,
            createdAt = now, updatedAt = now
        ),
        WaterProduct(
            id = "seed-1500x12", name = "مياه معدنية طبيعية",
            size = "كرتون 1.5 لتر × 12 عبوة",
            description = "عبوات عائلية للاستخدام اليومي في المنزل.",
            price = 22.0, icon = "💧", sortOrder = 3,
            createdAt = now, updatedAt = now
        ),
        WaterProduct(
            id = "seed-5l", name = "قارورة مياه معدنية",
            size = "5 لتر",
            description = "قارورة عملية للمطبخ والرحلات.",
            price = 8.0, icon = "🫙", sortOrder = 4,
            createdAt = now, updatedAt = now
        ),
        WaterProduct(
            id = "seed-19l", name = "جالون مياه معدنية",
            size = "19 لتر (قارورة برّادة)",
            description = "لبرّادات المياه؛ يُستبدل الجالون الفارغ عند التوصيل.",
            price = 25.0, icon = "🫙", sortOrder = 5,
            createdAt = now, updatedAt = now
        ),
        WaterProduct(
            id = "seed-glass330x24", name = "مياه معدنية زجاجية",
            size = "كرتون 330 مل × 24 عبوة زجاج",
            description = "عبوات زجاجية أنيقة للمناسبات والضيافة.",
            price = 45.0, icon = "🍶", sortOrder = 6,
            createdAt = now, updatedAt = now
        )
    )
}

// ---------- التقارير والحسابات وكشف العجز ----------

/** توريد مبلغ من موظف توصيل إلى الإدارة. */
data class WaterRemittance(
    val id: String = "",
    val driverUid: String = "",
    val driverName: String = "",
    val amount: Double = 0.0,
    val note: String = "",
    val createdAt: Long = 0L,
    val createdBy: String = ""
)

data class ItemSales(val name: String, val quantity: Int, val value: Double)

data class DriverAccount(
    val uid: String, val name: String, val delivered: Int,
    val collected: Double, val remitted: Double
) { val balance: Double get() = collected - remitted }

data class PeriodReport(
    val orders: List<WaterOrder>, val deliveredOrders: List<WaterOrder>,
    val sales: Double, val deliveredSales: Double, val collected: Double,
    val pendingCount: Int, val pendingAmount: Double,
    val cancelledCount: Int, val topItems: List<ItemSales>,
    val driverAccounts: List<DriverAccount>,
    val shortageOrders: List<WaterOrder>, val shortageAmount: Double,
    val remitted: Double
) {
    val unremitted: Double get() = collected - remitted
    val totalDeficit: Double get() = shortageAmount +
        driverAccounts.sumOf { if (it.balance > 0) it.balance else 0.0 }
}

/** حسابات فترة يومية/شهرية نقية قابلة للاختبار (توقيت الرياض). */
object ReportLogic {
    private val tz: java.util.TimeZone =
        java.util.TimeZone.getTimeZone("Asia/Riyadh")
    private val months = listOf("يناير","فبراير","مارس","أبريل","مايو","يونيو",
        "يوليو","أغسطس","سبتمبر","أكتوبر","نوفمبر","ديسمبر")

    fun range(monthly: Boolean, anchor: Long): Pair<Long, Long> {
        val c = java.util.Calendar.getInstance(tz)
        c.timeInMillis = anchor
        c.set(java.util.Calendar.HOUR_OF_DAY, 0)
        c.set(java.util.Calendar.MINUTE, 0)
        c.set(java.util.Calendar.SECOND, 0)
        c.set(java.util.Calendar.MILLISECOND, 0)
        if (monthly) c.set(java.util.Calendar.DAY_OF_MONTH, 1)
        val start = c.timeInMillis
        if (monthly) c.add(java.util.Calendar.MONTH, 1)
        else c.add(java.util.Calendar.DAY_OF_MONTH, 1)
        return start to c.timeInMillis
    }

    fun shift(monthly: Boolean, anchor: Long, delta: Int): Long {
        val c = java.util.Calendar.getInstance(tz)
        c.timeInMillis = anchor
        if (monthly) c.add(java.util.Calendar.MONTH, delta)
        else c.add(java.util.Calendar.DAY_OF_MONTH, delta)
        return c.timeInMillis
    }

    fun label(monthly: Boolean, anchor: Long): String {
        val c = java.util.Calendar.getInstance(tz)
        c.timeInMillis = anchor
        return if (monthly)
            months[c.get(java.util.Calendar.MONTH)] + " " +
                c.get(java.util.Calendar.YEAR)
        else c.get(java.util.Calendar.DAY_OF_MONTH).toString() + " " +
            months[c.get(java.util.Calendar.MONTH)] + " " +
            c.get(java.util.Calendar.YEAR)
    }

    /** وقت التسليم الفعلي من سجل الأحداث، وإلا آخر تحديث. */
    fun deliveredAt(order: WaterOrder): Long {
        if (order.status != WaterOrder.STATUS_DELIVERED) return 0L
        var found = 0L
        order.eventsText.lines().forEach { line ->
            val time = line.substringBefore("|").toLongOrNull() ?: 0L
            val text = line.substringAfter("|", "")
            if (time > 0L && (text.startsWith("سُلّم") ||
                    text.contains("تم التسليم"))) found = time
        }
        return if (found > 0L) found else order.updatedAt
    }

    fun compute(
        allOrders: List<WaterOrder>, remittances: List<WaterRemittance>,
        monthly: Boolean, anchor: Long
    ): PeriodReport {
        val (start, end) = range(monthly, anchor)
        fun inRange(t: Long) = t in start until end
        val period = allOrders.filter { inRange(it.createdAt) }
        val active = period.filter {
            it.status != WaterOrder.STATUS_CANCELLED }
        val delivered = allOrders.filter { inRange(deliveredAt(it)) }
        val pending = active.filter {
            it.status != WaterOrder.STATUS_DELIVERED }
        val periodRemittances = remittances.filter { inRange(it.createdAt) }

        // أفضل الأصناف من نص أصناف الطلبات غير الملغية
        val itemMap = linkedMapOf<String, ItemSales>()
        val lineRegex = Regex("""^(.+?) × (\d+) = ([\d.]+)""")
        active.forEach { order ->
            order.itemsText.lines().forEach { line ->
                val m = lineRegex.find(line.trim()) ?: return@forEach
                val name = m.groupValues[1].trim()
                val qty = m.groupValues[2].toIntOrNull() ?: 0
                val value = m.groupValues[3].toDoubleOrNull() ?: 0.0
                val old = itemMap[name]
                itemMap[name] = ItemSales(name,
                    (old?.quantity ?: 0) + qty, (old?.value ?: 0.0) + value)
            }
        }

        // حسابات المناديب: تحصيل الفترة ناقص توريد الفترة
        val uids = (delivered.map { it.deliveryUid } +
            periodRemittances.map { it.driverUid })
            .filter { it.isNotBlank() }.distinct()
        val accounts = uids.map { uid ->
            val mine = delivered.filter { it.deliveryUid == uid }
            DriverAccount(
                uid = uid,
                name = mine.firstOrNull()?.deliveryName?.ifBlank { null }
                    ?: periodRemittances.firstOrNull {
                        it.driverUid == uid }?.driverName ?: "موظف توصيل",
                delivered = mine.size,
                collected = mine.sumOf { it.collectedAmount },
                remitted = periodRemittances
                    .filter { it.driverUid == uid }.sumOf { it.amount }
            )
        }.sortedByDescending { it.balance }

        val shortage = delivered.filter {
            it.collectedAmount < it.total - 0.001 }
        return PeriodReport(
            orders = period, deliveredOrders = delivered,
            sales = active.sumOf { it.total },
            deliveredSales = delivered.sumOf { it.total },
            collected = delivered.sumOf { it.collectedAmount },
            pendingCount = pending.size,
            pendingAmount = pending.sumOf { it.total },
            cancelledCount = period.count {
                it.status == WaterOrder.STATUS_CANCELLED },
            topItems = itemMap.values.sortedWith(
                compareByDescending<ItemSales> { it.quantity }
                    .thenByDescending { it.value }).take(10),
            driverAccounts = accounts,
            shortageOrders = shortage,
            shortageAmount = shortage.sumOf {
                it.total - it.collectedAmount },
            remitted = periodRemittances.sumOf { it.amount }
        )
    }

    /** رصيد مندوب التراكمي الكلي: كل ما حصّله ناقص كل ما ورّده. */
    fun driverBalance(
        orders: List<WaterOrder>, remittances: List<WaterRemittance>,
        driverUid: String
    ): Double = orders.filter {
            it.deliveryUid == driverUid &&
                it.status == WaterOrder.STATUS_DELIVERED
        }.sumOf { it.collectedAmount } -
        remittances.filter { it.driverUid == driverUid }
            .sumOf { it.amount }

    fun textReport(report: PeriodReport, periodLabel: String): String {
        val b = StringBuilder()
        b.append("تقرير مياه وقاص – ").append(periodLabel).append("\n")
        b.append("الطلبات: ").append(report.orders.size)
            .append(" | المسلّمة: ").append(report.deliveredOrders.size)
            .append(" | الملغية: ").append(report.cancelledCount).append("\n")
        b.append("إجمالي المبيعات: ")
            .append(WaterLogic.formatPrice(report.sales)).append("\n")
        b.append("المحصّل عند التسليم: ")
            .append(WaterLogic.formatPrice(report.collected)).append("\n")
        b.append("المعلّق غير المسلّم: ").append(report.pendingCount)
            .append(" طلبًا – ")
            .append(WaterLogic.formatPrice(report.pendingAmount)).append("\n")
        b.append("المورّد من المناديب: ")
            .append(WaterLogic.formatPrice(report.remitted))
            .append(" | غير المورّد: ")
            .append(WaterLogic.formatPrice(report.unremitted)).append("\n")
        b.append("عجز التحصيل: ")
            .append(WaterLogic.formatPrice(report.shortageAmount))
            .append(" | إجمالي العجز: ")
            .append(WaterLogic.formatPrice(report.totalDeficit)).append("\n")
        if (report.topItems.isNotEmpty()) {
            b.append("أفضل الأصناف:\n")
            report.topItems.forEach {
                b.append("- ").append(it.name).append(" × ")
                    .append(it.quantity).append(" = ")
                    .append(WaterLogic.formatPrice(it.value)).append("\n")
            }
        }
        if (report.driverAccounts.isNotEmpty()) {
            b.append("حسابات المناديب:\n")
            report.driverAccounts.forEach {
                b.append("- ").append(it.name).append(": سلّم ")
                    .append(it.delivered).append("، حصّل ")
                    .append(WaterLogic.formatPrice(it.collected))
                    .append("، ورّد ")
                    .append(WaterLogic.formatPrice(it.remitted))
                    .append("، الرصيد/العجز ")
                    .append(WaterLogic.formatPrice(it.balance)).append("\n")
            }
        }
        return b.toString()
    }

    fun csvReport(report: PeriodReport, periodLabel: String): String {
        fun esc(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val b = StringBuilder()
        b.append("تقرير مياه وقاص,").append(esc(periodLabel)).append("\n")
        b.append("البند,القيمة\n")
        b.append("عدد الطلبات,").append(report.orders.size).append("\n")
        b.append("الطلبات المسلّمة,")
            .append(report.deliveredOrders.size).append("\n")
        b.append("الطلبات الملغية,").append(report.cancelledCount).append("\n")
        b.append("إجمالي المبيعات,").append(report.sales).append("\n")
        b.append("المحصّل عند التسليم,").append(report.collected).append("\n")
        b.append("المبالغ المعلقة,").append(report.pendingAmount).append("\n")
        b.append("المورّد من المناديب,").append(report.remitted).append("\n")
        b.append("غير المورّد,").append(report.unremitted).append("\n")
        b.append("عجز التحصيل,").append(report.shortageAmount).append("\n")
        b.append("إجمالي العجز,").append(report.totalDeficit).append("\n")
        b.append("\nالصنف,الكمية,القيمة\n")
        report.topItems.forEach {
            b.append(esc(it.name)).append(",").append(it.quantity)
                .append(",").append(it.value).append("\n")
        }
        b.append("\nالمندوب,مسلّمة,محصّل,مورّد,الرصيد/العجز\n")
        report.driverAccounts.forEach {
            b.append(esc(it.name)).append(",").append(it.delivered)
                .append(",").append(it.collected).append(",")
                .append(it.remitted).append(",").append(it.balance)
                .append("\n")
        }
        return b.toString()
    }
}
