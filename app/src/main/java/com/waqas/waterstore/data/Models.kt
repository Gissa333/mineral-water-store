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
