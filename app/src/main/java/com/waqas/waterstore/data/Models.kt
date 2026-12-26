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

/** طلب عميل واحد من متجر المياه. */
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
    val updatedAt: Long = 0L
) {
    companion object {
        const val STATUS_NEW = "new"
        const val STATUS_PREPARING = "preparing"
        const val STATUS_ON_THE_WAY = "on_the_way"
        const val STATUS_DELIVERED = "delivered"
        const val STATUS_CANCELLED = "cancelled"

        val ALL_STATUSES = listOf(
            STATUS_NEW, STATUS_PREPARING, STATUS_ON_THE_WAY,
            STATUS_DELIVERED, STATUS_CANCELLED
        )
    }
}

/** سطر في سلة الشراء. */
data class CartLine(val product: WaterProduct, var quantity: Int)

/** دوال نقية قابلة للاختبار: التسميات والمجاميع والتنسيق. */
object WaterLogic {

    fun statusLabel(status: String): String = when (status) {
        WaterOrder.STATUS_NEW -> "جديد"
        WaterOrder.STATUS_PREPARING -> "قيد التجهيز"
        WaterOrder.STATUS_ON_THE_WAY -> "خرج للتوصيل"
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
