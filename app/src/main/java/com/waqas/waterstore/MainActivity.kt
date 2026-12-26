package com.waqas.waterstore

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import com.waqas.waterstore.data.CartLine
import com.waqas.waterstore.data.ReportLogic
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.data.WaterProduct
import com.waqas.waterstore.net.FirebaseClient
import com.waqas.waterstore.net.FirebaseException
import com.waqas.waterstore.notify.OrderUpdateAlerts
import com.waqas.waterstore.notify.OrderWatchService
import com.waqas.waterstore.ui.LocationHelper
import com.waqas.waterstore.ui.Palette
import com.waqas.waterstore.ui.ProductImage
import com.waqas.waterstore.ui.ZoomImageView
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
    private var productSearch = ""
    private var productSearchFocused = false
    private var selectedCategory = ""
    private var reportMonthly = false
    private var reportAnchor = System.currentTimeMillis()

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
            productSearch = savedInstanceState.getString("productSearch") ?: ""
            selectedCategory = savedInstanceState.getString("selectedCategory") ?: ""
        }
        client = FirebaseClient(this)
        OrderUpdateAlerts.createChannels(this)
        if (intent?.getBooleanExtra(
                OrderUpdateAlerts.EXTRA_OPEN_ORDERS, false
            ) == true
        ) {
            tab = TAB_ORDERS
        }
        maybeStartOrderWatch()
        render()
        refresh(silent = false)
        handler.postDelayed({
            showSplash = false
            render()
        }, 1_800L)
        handler.postDelayed(poller, 5_000L)
        // شرح إذن الإشعارات بعد شاشة البداية عند أول فتح فقط
        handler.postDelayed({ askNotificationPermissionOnce() }, 2_200L)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getBooleanExtra(
                OrderUpdateAlerts.EXTRA_OPEN_ORDERS, false
            ) == true
        ) {
            // الضغط على إشعار تحديث يفتح طلباتي مباشرة؛ خانات
            // النماذج محفوظة الحالة فلا يضيع ما كتبه العميل.
            showSplash = false
            tab = TAB_ORDERS
            render()
            refresh(silent = true)
        }
    }

    /** يبدأ خدمة متابعة الطلبات إن كان العميل مسجلًا والمفتاح يعمل. */
    private fun maybeStartOrderWatch() {
        if (client.isSignedIn && OrderWatchService.isEnabled(this)) {
            OrderWatchService.start(this)
        }
    }

    private fun notificationsAllowed(): Boolean =
        OrderUpdateAlerts.notificationsAllowed(this)

    private fun openNotificationSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        } catch (e: Exception) {
            toast("افتح إعدادات الهاتف ثم التطبيقات واسمح بإشعارات متجر المياه.")
        }
    }

    /**
     * عند أول فتح في أندرويد 13 فأحدث: شرح عربي قصير ثم طلب
     * إذن الإشعارات، حتى يصل العميل تنبيه صوتي وإشعار على
     * الستارة عند أي تحديث لطلبه.
     */
    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33 || notificationsAllowed()) return
        val prefs = getSharedPreferences("water_store_ui", MODE_PRIVATE)
        if (prefs.getBoolean("notification_permission_asked", false)) return
        prefs.edit().putBoolean("notification_permission_asked", true).apply()
        AlertDialog.Builder(this)
            .setTitle("🔔 إشعارات تحديثات طلبك")
            .setMessage(
                "اسمح بالإشعارات ليصلك تنبيه صوتي وإشعار على " +
                    "شريط الحالة عند أي تحديث لطلبك: التجهيز، " +
                    "إسناد موظف التوصيل، خروجه إليك، وصوله، " +
                    "والتسليم. يمكنك إيقافها لاحقًا من تبويب حسابي."
            )
            .setPositiveButton("السماح") { _, _ ->
                requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS), 33
                )
            }
            .setNegativeButton("لاحقًا", null)
            .show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 21) {
            if (LocationHelper.hasPermission(this)) captureLocation()
            else toast("لم يُسمح بالموقع؛ يمكنك لصق رابط موقعك من الخرائط بدلًا من ذلك.")
        }
        if (requestCode == 33) {
            if (notificationsAllowed()) {
                toast("ستصلك إشعارات تحديثات طلبك صوتيًا وعلى الستارة.")
                maybeStartOrderWatch()
            } else {
                toast(
                    "لن تظهر إشعارات الستارة؛ فعّلها من إعدادات " +
                        "الإشعارات في تبويب حسابي متى شئت."
                )
            }
            if (tab == TAB_ACCOUNT && client.isSignedIn) render()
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
        outState.putString("productSearch", productSearch)
        outState.putString("selectedCategory", selectedCategory)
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
    private fun formVisible(): Boolean = tab == TAB_ACCOUNT || tab == TAB_CART ||
        (tab == TAB_PRODUCTS && productSearchFocused)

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
                ViewGroup.LayoutParams.MATCH_PARENT, dp(72)
            )
        }
        root.addView(banner)

        val titleBar = row().apply {
            setBackgroundColor(Palette.DEEP)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        val title = text(
            "وقاص – مياه معدنية طبيعية", 17f,
            android.graphics.Color.WHITE, bold = true
        )
        titleBar.addWeighted(title)
        val accountLabel = if (client.isSignedIn) client.email else "تسجيل الدخول"
        titleBar.addView(softButton(accountLabel) { tab = TAB_ACCOUNT; render() }.apply {
            minimumHeight = dp(36)
            minHeight = dp(36)
            maxWidth = dp(150)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(10), 0, dp(10), 0)
        })
        root.addView(titleBar)

        // شريط التبويبات
        val tabs = row().apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val cartCount = WaterLogic.cartCount(cart.values.toList())
        listOf(
            TAB_PRODUCTS to "الأصناف",
            TAB_CART to "السلة ($cartCount)",
            TAB_ORDERS to "طلباتي",
            TAB_REPORTS to "تقاريري",
            TAB_ACCOUNT to "حسابي"
        ).forEach { (id, label) ->
            val button = (if (tab == id) primaryButton(label) { tab = id; render() }
            else softButton(label) { tab = id; render() }).apply {
                minimumHeight = dp(40)
                minHeight = dp(40)
                textSize = 14f
                isSingleLine = true
                setPadding(dp(4), 0, dp(4), 0)
            }
            tabs.addWeighted(button)
        }
        root.addView(tabs)

        val content = column()
        when (tab) {
            TAB_PRODUCTS -> renderProducts(content)
            TAB_CART -> renderCart(content)
            TAB_ORDERS -> renderOrders(content)
            TAB_REPORTS -> renderReports(content)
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
            else -> renderOrganizedProducts(content)
        }
    }

    /**
     * عرض منظم تلقائيًا: بحث وتصفية بالأقسام، ثم أقسام مرتبة
     * (كراتين صغيرة، كبيرة، زجاجي، قوارير، جالونات) في شبكة
     * تتأقلم أعمدتها وبطاقاتها مع عرض الشاشة واتجاهها.
     */
    private fun renderOrganizedProducts(content: LinearLayout) {
        val searchInput = bindInput(
            input("ابحث عن صنف أو حجم…"), productSearch
        ) { productSearch = it }
        searchInput.setOnFocusChangeListener { _, hasFocus ->
            productSearchFocused = hasFocus
        }
        // البحث يصفّي عند كل حرف دون إعادة رسم تمس الخانة نفسها:
        // نعيد الرسم فقط بعد توقف قصير وإن لم تعد الخانة مركزة.
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                handler.postDelayed({
                    if (!productSearchFocused && tab == TAB_PRODUCTS) render()
                }, 600L)
            }
        })
        searchInput.minimumHeight = dp(46)
        searchInput.minHeight = dp(46)
        searchInput.setPadding(dp(14), 0, dp(14), 0)
        content.addFull(searchInput)
        searchInput.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(46)
        )
        content.addFull(space(6))

        val sections = WaterLogic.organizedProducts(products)
        // شريط أقسام للتصفية السريعة
        val chips = row()
        fun compactChip(button: android.widget.Button) = button.apply {
            minimumHeight = dp(38)
            minHeight = dp(38)
            textSize = 13f
            isSingleLine = true
            setPadding(dp(12), 0, dp(12), 0)
        }
        val allChip = compactChip(
            if (selectedCategory.isEmpty())
                primaryButton("الكل (${products.size})") { selectedCategory = ""; render() }
            else softButton("الكل (${products.size})") { selectedCategory = ""; render() }
        )
        chips.addView(allChip)
        sections.forEach { (category, items) ->
            chips.addView(space(8).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(1))
            })
            val chip = compactChip(
                if (selectedCategory == category)
                    primaryButton("$category (${items.size})") { render() }
                else softButton("$category (${items.size})") {
                    selectedCategory = category; render()
                }
            )
            chips.addView(chip)
        }
        content.addFull(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })
        content.addFull(space(4))

        val query = productSearch.trim()
        val visibleSections = sections
            .filter { (category, _) ->
                selectedCategory.isEmpty() || category == selectedCategory
            }
            .map { (category, items) ->
                category to items.filter { product ->
                    query.isEmpty() || query in product.name || query in product.size ||
                        query in product.description || query in category
                }
            }
            .filter { it.second.isNotEmpty() }

        if (visibleSections.isEmpty()) {
            content.addFull(
                text(
                    "لا أصناف مطابقة لبحثك. جرّب كلمة أخرى أو قسمًا آخر.",
                    16f, Palette.MUTED, gravity = Gravity.CENTER
                )
            )
            return
        }

        val metrics = WaterLogic.productGridMetrics(
            resources.configuration.screenWidthDp
        )
        val columns = metrics.columns

        visibleSections.forEach { (category, items) ->
            val header = row().apply { setPadding(0, dp(8), 0, dp(4)) }
            header.addWeighted(text(category, 16f, Palette.DEEP, bold = true))
            header.addView(text("${items.size} صنف", 13f, Palette.MUTED))
            content.addFull(header)
            items.chunked(columns).forEach { chunk ->
                val gridRow = row().apply {
                    gravity = Gravity.TOP
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(10) }
                }
                chunk.forEachIndexed { index, product ->
                    if (index > 0) gridRow.addView(space(10).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(10), dp(1))
                    })
                    // بطاقة متساوية الارتفاع الثابت لكل المنتجات
                    val cardView = try {
                        productCard(product, metrics.imageHeightDp)
                    } catch (e: Exception) {
                        simpleProductCard(product)
                    }
                    cardView.layoutParams = LinearLayout.LayoutParams(
                        0, dp(metrics.cardHeightDp), 1f
                    )
                    gridRow.addView(cardView)
                }
                // فراغات تكمل الصف حتى تتساوى عروض البطاقات
                repeat(columns - chunk.size) {
                    gridRow.addView(space(10).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(10), dp(1))
                    })
                    gridRow.addView(space(1).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            0, dp(metrics.cardHeightDp), 1f
                        )
                    })
                }
                content.addView(gridRow)
            }
        }
    }

    /**
     * بطاقة منتج مضغوطة كمتجر منظم: إطار صورة ثابت الارتفاع
     * تُقص الصورة داخله مركزيًا مهما طالت، ثم اسم وحجم ووصف
     * وسعر وزر بارتفاعات ثابتة كلها ظاهرة دون قص. لا يُستخدم
     * addFull هنا لأنه يستبدل ارتفاع الصورة الثابت بارتفاعها
     * الأصلي، وهو سبب البطاقة الضخمة في النسخة السابقة.
     */
    private fun productCard(product: WaterProduct, imageHeightDp: Int): View {
        val card = card().apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        fun addFixed(view: View, heightDp: Int, topMarginDp: Int = 0) {
            view.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
            ).apply { topMargin = dp(topMarginDp) }
            card.addView(view)
        }
        val productImage = ImageView(this).apply {
            adjustViewBounds = false
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Palette.PALE)
            setImageResource(R.drawable.design)
            if (!product.available) alpha = 0.55f
            contentDescription = "صورة ${product.name}"
            setOnClickListener { showProductImage(product) }
        }
        ProductImage.loadInto(product.imageUrl, productImage)
        addFixed(productImage, imageHeightDp)
        addFixed(
            text("${product.icon} ${product.name}", 15f, Palette.INK, bold = true)
                .apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.TOP or Gravity.START
                    includeFontPadding = false
                    setLineSpacing(0f, 1.1f)
                },
            38, 6
        )
        addFixed(
            text(product.size, 13f, Palette.BLUE, bold = true).apply {
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                includeFontPadding = false
            },
            18, 2
        )
        addFixed(
            text(
                product.description.ifBlank { " " }, 12f, Palette.MUTED
            ).apply {
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                includeFontPadding = false
            },
            16, 2
        )
        addFixed(
            text(WaterLogic.formatPrice(product.price), 17f, Palette.DEEP, bold = true)
                .apply {
                    isSingleLine = true
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    includeFontPadding = false
                },
            24, 4
        )
        if (product.available) {
            val qty = cart[product.id]?.quantity ?: 0
            if (qty == 0) {
                addFixed(
                    primaryButton("أضف إلى السلة") {
                        cart[product.id] = CartLine(product, 1)
                        toast("أُضيف إلى السلة")
                        render()
                    }.apply {
                        minimumHeight = dp(42)
                        minHeight = dp(42)
                        textSize = 15f
                        isSingleLine = true
                        setPadding(dp(8), 0, dp(8), 0)
                    },
                    42, 6
                )
            } else {
                val qtyRow = row().apply { gravity = Gravity.CENTER }
                fun qtyButton(label: String, action: () -> Unit) =
                    softButton(label, onClick = action).apply {
                        minimumHeight = dp(42)
                        minHeight = dp(42)
                        minimumWidth = dp(48)
                        minWidth = dp(48)
                        textSize = 18f
                        setPadding(0, 0, 0, 0)
                    }
                qtyRow.addView(qtyButton("−") {
                    if (qty <= 1) cart.remove(product.id)
                    else cart[product.id] = CartLine(product, qty - 1)
                    render()
                })
                qtyRow.addView(
                    text("  $qty  ", 17f, Palette.INK, bold = true,
                        gravity = Gravity.CENTER)
                )
                qtyRow.addView(qtyButton("+") {
                    cart[product.id] = CartLine(product, qty + 1)
                    render()
                })
                addFixed(qtyRow, 42, 6)
            }
        } else {
            addFixed(
                text("غير متوفر حاليًا", 14f, Palette.RED, bold = true,
                    gravity = Gravity.CENTER),
                42, 6
            )
        }
        return card
    }

    /**
     * بطاقة نصية بسيطة احتياطية: إن فشل رسم البطاقة الكاملة لأي
     * سبب يظهر الصنف بمعلوماته وزر الإضافة، لا فراغًا صامتًا.
     */
    private fun simpleProductCard(product: WaterProduct): View {
        val card = card().apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        WaterLogic.productSummaryLines(product).forEachIndexed { index, line ->
            card.addFull(
                text(
                    line, if (index == 0) 15f else 13f,
                    if (index == 0) Palette.INK else Palette.MUTED,
                    bold = index == 0
                ).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, if (index == 0) 0 else 4
            )
        }
        if (product.available) {
            val addButton = primaryButton("أضف إلى السلة") {
                val qty = cart[product.id]?.quantity ?: 0
                cart[product.id] = CartLine(product, qty + 1)
                toast("أُضيف إلى السلة")
                render()
            }.apply {
                minimumHeight = dp(42)
                minHeight = dp(42)
                textSize = 15f
                setPadding(dp(8), 0, dp(8), 0)
            }
            card.addFull(addButton, 8)
            addButton.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
            ).apply { topMargin = dp(8) }
        }
        return card
    }

    /** صورة المنتج مكبّرة بملء الشاشة مع تقريب بالأصابع وإغلاق واضح. */
    private fun showProductImage(product: WaterProduct) {
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val zoom = ZoomImageView(this).apply {
            setImageResource(R.drawable.design)
            contentDescription = "صورة ${product.name} مكبرة"
        }
        ProductImage.loadInto(product.imageUrl, zoom)
        frame.addView(
            zoom, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val caption = text(
            "${product.name} – ${product.size} – ${WaterLogic.formatPrice(product.price)}",
            16f, Color.WHITE, bold = true, gravity = Gravity.CENTER
        ).apply {
            setBackgroundColor(0x99000000.toInt())
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        frame.addView(
            caption, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        val close = softButton("✕ إغلاق", Color.WHITE) { dialog.dismiss() }.apply {
            setBackgroundColor(0x99000000.toInt())
        }
        frame.addView(
            close, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) }
        )
        dialog.setContentView(frame)
        dialog.show()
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
                setOnClickListener { showProductImage(line.product) }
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
                val orderId = client.createOrder(order)
                // بصمة الطلب الجديد تُحفظ حتى لا يُنبَّه العميل عن
                // إنشائه بنفسه، ويُرصد أول تحديث لاحق من المتجر.
                OrderWatchService.rememberOrder(
                    this@MainActivity, order.copy(id = orderId)
                )
                "تم استلام طلبك، وسنتواصل معك للتوصيل."
            }, onSuccess = {
                maybeStartOrderWatch()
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
        if (!OrderWatchService.isEnabled(this)) {
            content.addFull(
                text(
                    "إشعارات تحديثات الطلب متوقفة؛ لن يصلك تنبيه " +
                        "صوتي أو على الستارة عند تحديث طلبك. " +
                        "شغّلها من تبويب حسابي.",
                    15f, Palette.RED, gravity = Gravity.CENTER
                )
            )
        } else if (!notificationsAllowed()) {
            content.addFull(
                text(
                    "إذن الإشعارات غير مفعّل؛ قد لا تظهر تحديثات " +
                        "طلبك على الستارة. فعّله من تبويب حسابي.",
                    15f, Palette.RED, gravity = Gravity.CENTER
                )
            )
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
                card.addFull(primaryButton("🗺️ تتبع المندوب LIVE داخل التطبيق") {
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
                                val events = WaterLogic.appendEvent(
                                    order.eventsText, "ألغى العميل الطلب",
                                    System.currentTimeMillis()
                                )
                                client.patchOrder(
                                    order.id,
                                    mapOf(
                                        "status" to WaterOrder.STATUS_CANCELLED,
                                        "eventsText" to events
                                    )
                                )
                                // إلغاء العميل بنفسه لا يستحق تنبيهًا له
                                OrderWatchService.rememberOrder(
                                    this@MainActivity,
                                    order.copy(
                                        status = WaterOrder.STATUS_CANCELLED,
                                        eventsText = events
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


    // ---------- تقاريري وحساباتي ----------

    private fun renderReports(content: LinearLayout) {
        content.addFull(text("تقاريري وحساباتي", 20f, Palette.DEEP, bold = true))
        if (!client.isSignedIn) {
            content.addFull(text(
                "سجّل دخولك لترى مشترياتك وحساباتك اليومية والشهرية.",
                16f, Palette.MUTED, gravity = Gravity.CENTER), 12)
            content.addFull(primaryButton("تسجيل الدخول") {
                tab = TAB_ACCOUNT; render()
            }, 12)
            return
        }
        val report = ReportLogic.compute(
            orders, emptyList(), reportMonthly, reportAnchor)
        val periodLabel = ReportLogic.label(reportMonthly, reportAnchor)
        val toggle = row()
        toggle.addWeighted(
            if (!reportMonthly) primaryButton("يومي") {
                reportMonthly = false; render()
            } else softButton("يومي") { reportMonthly = false; render() })
        toggle.addWeighted(
            if (reportMonthly) primaryButton("شهري") {
                reportMonthly = true; render()
            } else softButton("شهري") { reportMonthly = true; render() })
        content.addFull(toggle, 10)
        val nav = row()
        nav.addWeighted(softButton("◀ السابق") {
            reportAnchor = ReportLogic.shift(reportMonthly, reportAnchor, -1)
            render()
        })
        nav.addWeighted(text(periodLabel, 16f, Palette.INK, bold = true,
            gravity = Gravity.CENTER))
        nav.addWeighted(softButton("التالي ▶") {
            reportAnchor = ReportLogic.shift(reportMonthly, reportAnchor, 1)
            render()
        })
        content.addFull(nav, 8)
        content.addFull(softButton("اليوم / الشهر الحالي") {
            reportAnchor = System.currentTimeMillis(); render()
        }, 6)
        val summary = card()
        summary.addFull(text("مشترياتي في $periodLabel", 17f,
            Palette.DEEP, bold = true))
        summary.addFull(text(
            "طلباتي: ${report.orders.size} • استلمت: " +
                "${report.deliveredOrders.size} • ملغية: " +
                "${report.cancelledCount}", 15f, Palette.INK), 6)
        summary.addFull(text(
            "إجمالي مشترياتي: " + WaterLogic.formatPrice(report.sales),
            15f, Palette.INK), 4)
        summary.addFull(text(
            "ما دفعته عند التسليم: " +
                WaterLogic.formatPrice(report.collected),
            15f, Palette.GREEN, bold = true), 4)
        summary.addFull(text(
            "معلّق على طلبات لم تُسلّم بعد: ${report.pendingCount} " +
                "طلبًا – " + WaterLogic.formatPrice(report.pendingAmount),
            15f, Palette.ORANGE, bold = true), 4)
        content.addView(summary)
        if (report.topItems.isNotEmpty()) {
            val itemsCard = card()
            itemsCard.addFull(text("أكثر ما اشتريته", 17f,
                Palette.DEEP, bold = true))
            report.topItems.forEach { item ->
                itemsCard.addFull(text(
                    "• ${item.name} × ${item.quantity} = " +
                        WaterLogic.formatPrice(item.value),
                    15f, Palette.INK), 4)
            }
            content.addView(itemsCard)
        }
        content.addFull(primaryButton("عرض طلباتي") {
            tab = TAB_ORDERS; render()
        }, 8)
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
            val watchSwitch = Switch(this).apply {
                text = "إشعارات تحديثات الطلب صوتيًا وعلى الستارة"
                textSize = 16f
                isChecked = OrderWatchService.isEnabled(this@MainActivity)
                setOnCheckedChangeListener { _, checked ->
                    OrderWatchService.setEnabled(this@MainActivity, checked)
                    toast(
                        if (checked)
                            "تعمل متابعة طلباتك؛ سننبّهك عند أي تحديث."
                        else "توقفت إشعارات تحديثات الطلب."
                    )
                    render()
                }
            }
            content.addFull(watchSwitch, 16)
            content.addFull(
                text(
                    "تصلك نغمة وإشعار عند تجهيز طلبك وإسناد موظف " +
                        "التوصيل وخروجه إليك ووصوله والتسليم أو " +
                        "الإلغاء، حتى والتطبيق في الخلفية. إن أُغلق " +
                        "التطبيق قسرًا من إعدادات الهاتف تتوقف " +
                        "المتابعة حتى تفتحه من جديد.",
                    14f, Palette.MUTED
                ), 6
            )
            if (!notificationsAllowed()) {
                content.addFull(
                    text(
                        "إذن الإشعارات غير مفعّل على هاتفك، فلن " +
                            "تظهر تحديثات طلبك على الستارة.",
                        15f, Palette.RED
                    ), 10
                )
                content.addFull(primaryButton("فتح إعدادات الإشعارات") {
                    openNotificationSettings()
                }, 8)
            }
            content.addFull(softButton("تسجيل الخروج", Palette.RED) {
                OrderWatchService.onSignOut(this@MainActivity)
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
                    maybeStartOrderWatch()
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
        private const val TAB_REPORTS = 4
    }
}
