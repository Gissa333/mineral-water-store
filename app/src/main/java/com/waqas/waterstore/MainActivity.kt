package com.waqas.waterstore

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.waqas.waterstore.data.CartLine
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.data.WaterProduct
import com.waqas.waterstore.net.FirebaseClient
import com.waqas.waterstore.net.FirebaseException
import com.waqas.waterstore.ui.LocationHelper
import com.waqas.waterstore.ui.Palette
import com.waqas.waterstore.ui.ProductImage
import com.waqas.waterstore.ui.addFull
import com.waqas.waterstore.ui.addWeighted
import com.waqas.waterstore.ui.card
import com.waqas.waterstore.ui.column
import com.waqas.waterstore.ui.dp
import com.waqas.waterstore.ui.input
import com.waqas.waterstore.ui.primaryButton
import com.waqas.waterstore.ui.row
import com.waqas.waterstore.ui.scrollOf
import com.waqas.waterstore.ui.softButton
import com.waqas.waterstore.ui.space
import com.waqas.waterstore.ui.text
import com.waqas.waterstore.ui.toast
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * تطبيق متجر مياه وقاص المعدنية للعملاء: أصناف وأسعار، سلة،
 * طلب، ومتابعة حالة الطلب بتحديث حي كل 10 ثوانٍ.
 */
class MainActivity : Activity() {

    private lateinit var client: FirebaseClient
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var tab = TAB_PRODUCTS
    private var products: List<WaterProduct> = emptyList()
    private var orders: List<WaterOrder> = emptyList()
    private var storeActivated = true
    private var loadError: String? = null
    private var loading = true
    private val cart = linkedMapOf<String, CartLine>()
    private var showSplash = true

    // حالة خانات النماذج محفوظة خارج شجرة العرض حتى لا يمسحها
    // أي تحديث دوري يعيد رسم الشاشة أثناء الكتابة.
    private var authRegistering = false
    private var authName = ""
    private var authPhone = ""
    private var authEmail = ""
    private var authPassword = ""
    private var checkoutName = ""
    private var checkoutPhone = ""
    private var checkoutAddress = ""
    private var checkoutNotes = ""
    private var checkoutLocationText = ""
    private var checkoutLat = 0.0
    private var checkoutLng = 0.0

    private val poller = object : Runnable {
        override fun run() {
            refresh(silent = true)
            handler.postDelayed(this, 5_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            tab = savedInstanceState.getInt("tab", TAB_PRODUCTS)
            authRegistering = savedInstanceState.getBoolean("authRegistering")
            authName = savedInstanceState.getString("authName") ?: ""
            authPhone = savedInstanceState.getString("authPhone") ?: ""
            authEmail = savedInstanceState.getString("authEmail") ?: ""
            authPassword = savedInstanceState.getString("authPassword") ?: ""
            checkoutName = savedInstanceState.getString("checkoutName") ?: ""
            checkoutPhone = savedInstanceState.getString("checkoutPhone") ?: ""
            checkoutAddress = savedInstanceState.getString("checkoutAddress") ?: ""
            checkoutNotes = savedInstanceState.getString("checkoutNotes") ?: ""
            checkoutLocationText = savedInstanceState.getString("checkoutLocationText") ?: ""
            checkoutLat = savedInstanceState.getDouble("checkoutLat", 0.0)
            checkoutLng = savedInstanceState.getDouble("checkoutLng", 0.0)
        }
        client = FirebaseClient(this)
        render()
        refresh(silent = false)
        handler.postDelayed({
            showSplash = false
            render()
        }, 1_800L)
        handler.postDelayed(poller, 5_000L)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 21) {
            if (LocationHelper.hasPermission(this)) captureLocation()
            else toast("لم يُسمح بالموقع؛ يمكنك لصق رابط موقعك من الخرائط بدلًا من ذلك.")
        }
    }

    private fun captureLocation() {
        toast("جارٍ التقاط موقعك الحالي…")
        LocationHelper.currentLocation(this,
            onResult = { lat, lng ->
                checkoutLat = lat; checkoutLng = lng
                checkoutLocationText = "$lat, $lng"
                toast("أُضيف موقعك الحالي إلى الطلب.")
                render()
            },
            onError = { message -> toast(message) }
        )
    }

    override fun onDestroy() {
        handler.removeCallbacks(poller)
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
        outState.putBoolean("authRegistering", authRegistering)
        outState.putString("authName", authName)
        outState.putString("authPhone", authPhone)
        outState.putString("authEmail", authEmail)
        outState.putString("authPassword", authPassword)
        outState.putString("checkoutName", checkoutName)
        outState.putString("checkoutPhone", checkoutPhone)
        outState.putString("checkoutAddress", checkoutAddress)
        outState.putString("checkoutNotes", checkoutNotes)
        outState.putString("checkoutLocationText", checkoutLocationText)
        outState.putDouble("checkoutLat", checkoutLat)
        outState.putDouble("checkoutLng", checkoutLng)
    }

    /** يربط خانة إدخال بحالة ثابتة: كل حرف يُحفظ فورًا، وأي
     * إعادة رسم تستعيد النص كما هو بدل خانة فارغة. */
    private fun bindInput(field: EditText, value: String, save: (String) -> Unit): EditText {
        field.setText(value)
        field.setSelection(field.text.length)
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { save(s?.toString() ?: "") }
        })
        return field
    }

    /** شاشات النماذج لا تُعاد رسمها عند التحديث الصامت حتى لا
     * يضيع التركيز أو تُغلق لوحة المفاتيح أثناء الكتابة. */
    private fun formVisible(): Boolean = tab == TAB_ACCOUNT || tab == TAB_CART

    // ---------- البيانات ----------

    private fun refresh(silent: Boolean) {
        executor.execute {
            try {
                val adminUid = client.fetchAdminUid()
                val fetchedProducts = client.fetchProducts()
                val fetchedOrders =
                    if (client.isSignedIn) client.fetchMyOrders() else emptyList()
                runOnUiThread {
                    storeActivated = adminUid.isNotBlank()
                    products = fetchedProducts
                    orders = fetchedOrders
                    loadError = null
                    loading = false
                    // تحديث أسعار السلة بما وصل من التحكم
                    val byId = fetchedProducts.associateBy { it.id }
                    cart.values.toList().forEach { line ->
                        byId[line.product.id]?.let { fresh ->
                            cart[line.product.id] = CartLine(fresh, line.quantity)
                        }
                    }
                    if (!silent || !formVisible()) render()
                }
            } catch (e: FirebaseException) {
                runOnUiThread {
                    loading = false
                    if (!silent || products.isEmpty()) loadError = e.message
                    if (!silent || !formVisible()) render()
                }
            }
        }
    }

    private fun runTask(
        action: () -> String, onSuccess: () -> Unit = { refresh(silent = false) }
    ) {
        executor.execute {
            try {
                val message = action()
                runOnUiThread {
                    toast(message)
                    onSuccess()
                }
            } catch (e: FirebaseException) {
                runOnUiThread { toast(e.message ?: "تعذر إتمام العملية.") }
            }
        }
    }

    // ---------- الرسم ----------

    private fun render() {
        if (showSplash) {
            val frame = FrameLayout(this)
            val image = ImageView(this).apply {
                setImageResource(R.drawable.design)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            frame.addView(
                image, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            setContentView(frame)
            return
        }

        val root = column(0)
        root.setBackgroundColor(Palette.BG)

        // ترويسة بصورة تصميم وقاص
        val banner = ImageView(this).apply {
            setImageResource(R.drawable.design)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(210)
            )
        }
        root.addView(banner)

        val titleBar = row().apply {
            setBackgroundColor(Palette.DEEP)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val title = text(
            "وقاص – مياه معدنية طبيعية", 19f,
            android.graphics.Color.WHITE, bold = true
        )
        titleBar.addWeighted(title)
        val accountLabel = if (client.isSignedIn) client.email else "تسجيل الدخول"
        titleBar.addView(softButton(accountLabel) { tab = TAB_ACCOUNT; render() })
        root.addView(titleBar)

        // شريط التبويبات
        val tabs = row().apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val cartCount = WaterLogic.cartCount(cart.values.toList())
        listOf(
            TAB_PRODUCTS to "الأصناف",
            TAB_CART to "السلة ($cartCount)",
            TAB_ORDERS to "طلباتي",
            TAB_ACCOUNT to "حسابي"
        ).forEach { (id, label) ->
            val button = if (tab == id) primaryButton(label) { tab = id; render() }
            else softButton(label) { tab = id; render() }
            tabs.addWeighted(button)
        }
        root.addView(tabs)

        val content = column()
        when (tab) {
            TAB_PRODUCTS -> renderProducts(content)
            TAB_CART -> renderCart(content)
            TAB_ORDERS -> renderOrders(content)
            else -> renderAccount(content)
        }
        root.addView(
            scrollOf(content), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        setContentView(root)
    }

    private fun renderProducts(content: LinearLayout) {
        content.addFull(
            text("نقاء.. صحة.. حياة", 20f, Palette.DEEP, bold = true, gravity = Gravity.CENTER)
        )
        content.addFull(space(8))
        when {
            loading -> content.addFull(
                text("جارٍ تحميل الأصناف…", 16f, Palette.MUTED, gravity = Gravity.CENTER)
            )
            loadError != null -> {
                content.addFull(text(loadError!!, 16f, Palette.RED, gravity = Gravity.CENTER))
                content.addFull(primaryButton("إعادة المحاولة") { refresh(silent = false) }, 12)
            }
            !storeActivated || products.isEmpty() -> content.addFull(
                text(
                    "المتجر يُجهَّز الآن، وستظهر الأصناف والأسعار هنا قريبًا.",
                    16f, Palette.MUTED, gravity = Gravity.CENTER
                )
            )
            else -> products.forEach { product -> content.addView(productCard(product)) }
        }
    }

    private fun productCard(product: WaterProduct): View {
        val card = card()
        // صورة الصنف المرفوعة من الأدمن بعرض البطاقة، وبديلها
        // تصميم هوية وقاص عند غياب الصورة.
        val productImage = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190)
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.design)
        }
        ProductImage.loadInto(product.imageUrl, productImage)
        card.addFull(productImage)
        val top = row()
        val titles = column(0).apply { setPadding(dp(12), 0, dp(12), 0) }
        titles.addFull(text("${product.icon} ${product.name}", 18f, Palette.INK, bold = true))
        titles.addFull(text(product.size, 15f, Palette.BLUE, bold = true))
        top.addWeighted(titles)
        card.addView(top)
        if (product.description.isNotBlank()) {
            card.addFull(text(product.description, 14f, Palette.MUTED), 8)
        }
        val bottom = row()
        bottom.addWeighted(
            text(WaterLogic.formatPrice(product.price), 19f, Palette.DEEP, bold = true)
        )
        if (product.available) {
            val qty = cart[product.id]?.quantity ?: 0
            if (qty == 0) {
                bottom.addView(primaryButton("أضف إلى السلة") {
                    cart[product.id] = CartLine(product, 1)
                    toast("أُضيف إلى السلة")
                    render()
                })
            } else {
                bottom.addView(softButton("−") {
                    if (qty <= 1) cart.remove(product.id)
                    else cart[product.id] = CartLine(product, qty - 1)
                    render()
                })
                bottom.addView(
                    text("  $qty  ", 18f, Palette.INK, bold = true, gravity = Gravity.CENTER)
                )
                bottom.addView(softButton("+") {
                    cart[product.id] = CartLine(product, qty + 1)
                    render()
                })
            }
        } else {
            bottom.addView(text("غير متوفر حاليًا", 15f, Palette.RED, bold = true))
        }
        card.addFull(bottom, 10)
        return card
    }

    private fun renderCart(content: LinearLayout) {
        val lines = cart.values.toList()
        if (lines.isEmpty()) {
            content.addFull(
                text(
                    "سلتك فارغة. اختر صنفًا من قائمة الأصناف.",
                    16f, Palette.MUTED, gravity = Gravity.CENTER
                )
            )
            content.addFull(primaryButton("تصفح الأصناف") { tab = TAB_PRODUCTS; render() }, 12)
            return
        }
        lines.forEach { line ->
            val card = card()
            val cartTop = row()
            val cartImage = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(R.drawable.design)
            }
            ProductImage.loadInto(line.product.imageUrl, cartImage)
            cartTop.addView(cartImage)
            val cartTitle = text(
                "${line.product.name} – ${line.product.size}",
                16f, Palette.INK, bold = true
            ).apply { setPadding(dp(12), 0, dp(12), 0) }
            cartTop.addWeighted(cartTitle)
            card.addFull(cartTop)
            val row = row()
            row.addWeighted(
                text(
                    "${WaterLogic.formatPrice(line.product.price)} × ${line.quantity} = " +
                        WaterLogic.formatPrice(line.product.price * line.quantity),
                    15f, Palette.BLUE
                )
            )
            row.addView(softButton("−") {
                if (line.quantity <= 1) cart.remove(line.product.id)
                else cart[line.product.id] = CartLine(line.product, line.quantity - 1)
                render()
            })
            row.addView(softButton("+") {
                cart[line.product.id] = CartLine(line.product, line.quantity + 1)
                render()
            })
            row.addView(softButton("حذف", Palette.RED) {
                cart.remove(line.product.id); render()
            })
            card.addFull(row, 8)
            content.addView(card)
        }
        content.addFull(
            text(
                "الإجمالي: ${WaterLogic.formatPrice(WaterLogic.cartTotal(lines))}",
                20f, Palette.DEEP, bold = true
            )
        )
        content.addFull(space(12))
        content.addFull(text("بيانات التوصيل", 17f, Palette.INK, bold = true))
        val nameInput = bindInput(input("الاسم الكامل"), checkoutName) { checkoutName = it }
        val phoneInput = bindInput(
            input("رقم الجوال", numeric = true), checkoutPhone
        ) { checkoutPhone = it }
        val addressInput = bindInput(
            input("العنوان بالتفصيل", multiline = true), checkoutAddress
        ) { checkoutAddress = it }
        val notesInput = bindInput(
            input("ملاحظات (اختياري)", multiline = true), checkoutNotes
        ) { checkoutNotes = it }
        content.addFull(nameInput, 8)
        content.addFull(phoneInput, 8)
        content.addFull(addressInput, 8)
        content.addFull(notesInput, 8)
        content.addFull(space(12))
        content.addFull(text("موقع التسليم على الخريطة", 17f, Palette.INK, bold = true))
        content.addFull(
            text(
                "أضف موقعك حتى يصلك موظف التوصيل بدقة وتتابعه مباشرة.",
                14f, Palette.MUTED
            ), 4
        )
        val locationInput = bindInput(
            input("رابط موقعك من الخرائط أو إحداثياته (اختياري)"),
            checkoutLocationText
        ) { checkoutLocationText = it }
        content.addFull(locationInput, 8)
        if (checkoutLat != 0.0 || checkoutLng != 0.0) {
            content.addFull(
                text(
                    "📍 موقعك المضاف: $checkoutLat, $checkoutLng",
                    15f, Palette.GREEN, bold = true
                ), 6
            )
        }
        val locationRow = row()
        locationRow.addWeighted(primaryButton("📍 استخدام موقعي الحالي") {
            if (LocationHelper.hasPermission(this)) captureLocation()
            else LocationHelper.requestPermission(this)
        })
        if (checkoutLat != 0.0 || checkoutLng != 0.0) {
            locationRow.addWeighted(softButton("حذف الموقع", Palette.RED) {
                checkoutLat = 0.0; checkoutLng = 0.0; checkoutLocationText = ""
                render()
            })
        }
        content.addFull(locationRow, 8)
        content.addFull(primaryButton("تأكيد الطلب") {
            if (!client.isSignedIn) {
                toast("سجّل الدخول أو أنشئ حسابًا أولًا لإتمام الطلب.")
                tab = TAB_ACCOUNT; render(); return@primaryButton
            }
            val name = nameInput.text.toString().trim()
            val phone = phoneInput.text.toString().trim()
            val address = addressInput.text.toString().trim()
            if (name.isBlank() || phone.isBlank() || address.isBlank()) {
                toast("أكمل الاسم ورقم الجوال والعنوان.")
                return@primaryButton
            }
            val parsed = WaterLogic.parseCoordinates(
                locationInput.text.toString()
            )
            val lat = parsed?.first ?: checkoutLat
            val lng = parsed?.second ?: checkoutLng
            val now = System.currentTimeMillis()
            val order = WaterOrder(
                customerName = name, customerPhone = phone,
                customerAddress = address,
                notes = notesInput.text.toString().trim(),
                itemsText = WaterLogic.itemsText(lines),
                total = WaterLogic.cartTotal(lines),
                createdAt = now, updatedAt = now,
                customerLat = lat, customerLng = lng,
                confirmationCode = WaterLogic.newConfirmationCode(now),
                eventsText = WaterLogic.appendEvent("", "أُنشئ الطلب", now)
            )
            runTask(action = {
                client.createOrder(order)
                "تم استلام طلبك، وسنتواصل معك للتوصيل."
            }, onSuccess = {
                cart.clear()
                checkoutAddress = ""
                checkoutNotes = ""
                checkoutLocationText = ""
                checkoutLat = 0.0; checkoutLng = 0.0
                tab = TAB_ORDERS
                refresh(silent = false)
            })
        }, 14)
    }

    private fun renderOrders(content: LinearLayout) {
        if (!client.isSignedIn) {
            content.addFull(
                text(
                    "سجّل الدخول لمتابعة طلباتك وحالاتها.",
                    16f, Palette.MUTED, gravity = Gravity.CENTER
                )
            )
            content.addFull(primaryButton("تسجيل الدخول") { tab = TAB_ACCOUNT; render() }, 12)
            return
        }
        if (orders.isEmpty()) {
            content.addFull(
                text("لا توجد طلبات بعد.", 16f, Palette.MUTED, gravity = Gravity.CENTER)
            )
            return
        }
        orders.forEach { order ->
            val card = card()
            val top = row()
            top.addWeighted(
                text(
                    "طلب ${formatDate(order.createdAt)}",
                    15f, Palette.MUTED
                )
            )
            top.addView(
                text(
                    WaterLogic.statusLabel(order.status), 16f,
                    statusColor(order.status), bold = true
                )
            )
            card.addView(top)
            card.addFull(text(order.itemsText, 15f, Palette.INK), 8)
            card.addFull(
                text(
                    "الإجمالي: ${WaterLogic.formatPrice(order.total)}",
                    16f, Palette.DEEP, bold = true
                ), 6
            )
            card.addFull(text("العنوان: ${order.customerAddress}", 14f, Palette.MUTED), 4)
            if (order.hasCustomerLocation) {
                card.addFull(
                    text(
                        "📍 موقع التسليم: ${order.customerLat}, ${order.customerLng}",
                        14f, Palette.BLUE
                    ), 4
                )
            }
            if (order.deliveryName.isNotBlank()) {
                card.addFull(
                    text(
                        "🚚 موظف التوصيل: ${order.deliveryName} – ${order.deliveryPhone}",
                        15f, Palette.INK, bold = true
                    ), 6
                )
            }
            if (order.deliveryUid.isNotBlank() &&
                order.status != WaterOrder.STATUS_DELIVERED &&
                order.status != WaterOrder.STATUS_CANCELLED
            ) {
                if (order.hasDeliveryLocation) {
                    val distanceText = if (order.hasCustomerLocation) {
                        val km = WaterLogic.distanceKm(
                            order.deliveryLat, order.deliveryLng,
                            order.customerLat, order.customerLng
                        )
                        " • المسافة إليك: ${WaterLogic.formatDistance(km)}"
                    } else ""
                    card.addFull(
                        text(
                            "📍 موقع موظف التوصيل الآن: " +
                                "${order.deliveryLat}, ${order.deliveryLng}" +
                                distanceText +
                                if (order.deliveryLocationAt > 0L)
                                    " • آخر تحديث ${formatDate(order.deliveryLocationAt)}"
                                else "",
                            14f, Palette.BLUE
                        ), 4
                    )
                } else {
                    card.addFull(
                        text(
                            "📍 بانتظار بدء مشاركة موقع موظف التوصيل؛ " +
                                "سيظهر هنا تلقائيًا فور وصول أول إحداثيات.",
                            14f, Palette.BLUE
                        ), 4
                    )
                }
            }
            if (order.confirmationCode.isNotBlank() &&
                order.status != WaterOrder.STATUS_DELIVERED &&
                order.status != WaterOrder.STATUS_CANCELLED
            ) {
                card.addFull(
                    text(
                        "رمز تأكيد التسليم: ${order.confirmationCode} " +
                            "(أعطه موظف التوصيل عند استلام طلبك فقط)",
                        16f, Palette.DEEP, bold = true
                    ), 8
                )
            }
            if (order.eventsText.isNotBlank()) {
                card.addFull(text(formatEvents(order.eventsText), 13f, Palette.MUTED), 6)
            }
            if (order.deliveryUid.isNotBlank() &&
                order.status != WaterOrder.STATUS_DELIVERED &&
                order.status != WaterOrder.STATUS_CANCELLED
            ) {
                card.addFull(primaryButton("🗺️ تتبع موظف التوصيل مباشرة") {
                    startActivity(
                        Intent(this, TrackingActivity::class.java)
                            .putExtra(TrackingActivity.EXTRA_ORDER_ID, order.id)
                    )
                }, 8)
            }
            if (order.status == WaterOrder.STATUS_NEW) {
                card.addFull(softButton("إلغاء الطلب", Palette.RED) {
                    AlertDialog.Builder(this)
                        .setTitle("إلغاء الطلب")
                        .setMessage("هل تريد إلغاء هذا الطلب؟")
                        .setPositiveButton("نعم، إلغاء") { _, _ ->
                            runTask(action = {
                                client.patchOrder(
                                    order.id,
                                    mapOf(
                                        "status" to WaterOrder.STATUS_CANCELLED,
                                        "eventsText" to WaterLogic.appendEvent(
                                            order.eventsText, "ألغى العميل الطلب",
                                            System.currentTimeMillis()
                                        )
                                    )
                                )
                                "أُلغي الطلب."
                            })
                        }
                        .setNegativeButton("تراجع", null)
                        .show()
                }, 8)
            }
            content.addView(card)
        }
    }

    private fun renderAccount(content: LinearLayout) {
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(150)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        content.addView(logo)
        content.addFull(space(10))
        if (client.isSignedIn) {
            content.addFull(
                text("مرحبًا بك", 20f, Palette.DEEP, bold = true, gravity = Gravity.CENTER)
            )
            content.addFull(
                text(client.email, 16f, Palette.MUTED, gravity = Gravity.CENTER)
            )
            content.addFull(primaryButton("طلباتي") { tab = TAB_ORDERS; render() }, 16)
            content.addFull(softButton("تسجيل الخروج", Palette.RED) {
                client.signOut()
                orders = emptyList()
                toast("تم تسجيل الخروج.")
                render()
            }, 10)
            return
        }
        val form = column(0)
        fun drawForm() {
            form.removeAllViews()
            form.addFull(
                text(
                    if (authRegistering) "إنشاء حساب جديد" else "تسجيل الدخول",
                    20f, Palette.DEEP, bold = true, gravity = Gravity.CENTER
                )
            )
            val nameInput = bindInput(input("الاسم الكامل"), authName) { authName = it }
            val phoneInput = bindInput(
                input("رقم الجوال", numeric = true), authPhone
            ) { authPhone = it }
            val emailInput = bindInput(
                input("البريد الإلكتروني"), authEmail
            ) { authEmail = it }
            val passwordInput = bindInput(
                input("كلمة المرور", password = true), authPassword
            ) { authPassword = it }
            if (authRegistering) {
                form.addFull(nameInput, 12)
                form.addFull(phoneInput, 8)
            }
            form.addFull(emailInput, 8)
            form.addFull(passwordInput, 8)
            form.addFull(primaryButton(if (authRegistering) "إنشاء الحساب" else "دخول") {
                val email = emailInput.text.toString().trim()
                val password = passwordInput.text.toString()
                if (email.isBlank() || password.isBlank()) {
                    toast("أدخل البريد وكلمة المرور.")
                    return@primaryButton
                }
                runTask(action = {
                    if (authRegistering) {
                        client.signUp(email, password)
                        client.saveCustomerProfile(
                            nameInput.text.toString().trim(),
                            phoneInput.text.toString().trim()
                        )
                        "أُنشئ حسابك بنجاح، أهلًا بك."
                    } else {
                        client.signIn(email, password)
                        "مرحبًا بعودتك."
                    }
                }, onSuccess = {
                    authPassword = ""
                    tab = TAB_PRODUCTS
                    refresh(silent = false)
                })
            }, 14)
            form.addFull(softButton(
                if (authRegistering) "لدي حساب، تسجيل الدخول" else "ليس لدي حساب، إنشاء حساب"
            ) {
                authRegistering = !authRegistering
                drawForm()
            }, 10)
        }
        drawForm()
        content.addView(form)
    }

    // ---------- مساعدات ----------

    private fun statusColor(status: String): Int = when (status) {
        WaterOrder.STATUS_NEW -> Palette.ORANGE
        WaterOrder.STATUS_PREPARING -> Palette.BLUE
        WaterOrder.STATUS_READY -> Palette.ORANGE
        WaterOrder.STATUS_ASSIGNED -> Palette.BLUE
        WaterOrder.STATUS_PICKED_UP -> Palette.SKY
        WaterOrder.STATUS_ON_THE_WAY -> Palette.SKY
        WaterOrder.STATUS_ARRIVED -> Palette.GREEN
        WaterOrder.STATUS_DELIVERED -> Palette.GREEN
        else -> Palette.RED
    }

    private fun formatEvents(eventsText: String): String =
        eventsText.lines().filter { it.isNotBlank() }.joinToString("\n") { line ->
            val time = line.substringBefore("|").toLongOrNull() ?: 0L
            val label = line.substringAfter("|", line)
            "• $label" + if (time > 0L) " – ${formatDate(time)}" else ""
        }

    private fun formatDate(millis: Long): String =
        if (millis <= 0L) "" else SimpleDateFormat("d/M/yyyy – h:mm a", Locale("ar"))
            .format(Date(millis))

    private fun loadRemoteImage(url: String, target: ImageView) {
        executor.execute {
            try {
                val bitmap = URL(url).openStream().use { BitmapFactory.decodeStream(it) }
                if (bitmap != null) runOnUiThread { target.setImageBitmap(bitmap) }
            } catch (e: Exception) {
                // تبقى أيقونة الشعار بديلًا عند تعذر تحميل صورة الصنف
            }
        }
    }

    companion object {
        private const val TAB_PRODUCTS = 0
        private const val TAB_CART = 1
        private const val TAB_ORDERS = 2
        private const val TAB_ACCOUNT = 3
    }
}
