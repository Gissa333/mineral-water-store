package com.waqas.waterstore

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.net.FirebaseClient
import com.waqas.waterstore.ui.LocationHelper
import com.waqas.waterstore.ui.Palette
import com.waqas.waterstore.ui.addFull
import com.waqas.waterstore.ui.column
import com.waqas.waterstore.ui.dp
import com.waqas.waterstore.ui.primaryButton
import com.waqas.waterstore.ui.softButton
import com.waqas.waterstore.ui.space
import com.waqas.waterstore.ui.text
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * خريطة تتبع حية لطلب واحد: موقع العميل وإحداثيات موظف التوصيل
 * على خريطة OpenStreetMap داخل التطبيق، تحديث كل 5 ثوانٍ دون
 * إعادة تحميل الخريطة، مع آخر تحديث والمسافة التقريبية.
 */
class TrackingActivity : Activity() {

    private lateinit var client: FirebaseClient
    private lateinit var webView: WebView
    private lateinit var infoView: android.widget.TextView
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var orderId: String = ""
    private var mapReady = false
    private var lastOrder: WaterOrder? = null
    private var fetching = false
    private var lastFetchAt = 0L
    private var lastFetchError: String? = null

    private val poller = object : Runnable {
        override fun run() {
            fetch()
            handler.postDelayed(this, 3_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orderId = intent?.getStringExtra(EXTRA_ORDER_ID) ?: ""
        client = FirebaseClient(this)
        val root = column(0)
        root.setBackgroundColor(Palette.BG)
        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Palette.DEEP)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
        }
        val title = text(
            "تتبع التوصيل مباشرة", 19f,
            android.graphics.Color.WHITE, bold = true
        )
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        titleBar.addView(title)
        titleBar.addView(softButton("رجوع") { finish() })
        root.addView(titleBar)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    // لا نعتمد على مؤقّت ثابت: العلامة تُدفع فقط بعد
                    // انتهاء تحميل صفحة الخريطة فعليًا، وكل تحديث
                    // لاحق يعيد الدفع إن لم تكن الدالة جاهزة بعد.
                    mapReady = true
                    lastOrder?.let { pushToMap(it) }
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(webView)
        val bottom = column()
        infoView = text("جارٍ جلب موقع موظف التوصيل…", 16f, Palette.INK)
        bottom.addFull(infoView)
        bottom.addFull(primaryButton("فتح موقع موظف التوصيل في خرائط الهاتف") {
            val order = lastOrder
            if (order != null && order.hasDeliveryLocation) {
                LocationHelper.openMaps(
                    this, order.deliveryLat, order.deliveryLng, "موظف التوصيل"
                )
            }
        }, 10)
        bottom.addFull(space(4))
        root.addView(bottom)
        setContentView(root)
        webView.loadDataWithBaseURL(
            "https://www.openstreetmap.org/", MAP_HTML, "text/html", "UTF-8", null
        )
        fetch()
        handler.postDelayed(poller, 3_000L)
    }

    override fun onDestroy() {
        handler.removeCallbacks(poller)
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun fetch() {
        if (orderId.isBlank() || fetching) return
        fetching = true
        executor.execute {
            try {
                val order = client.fetchOrder(orderId)
                runOnUiThread {
                    fetching = false
                    lastFetchAt = System.currentTimeMillis()
                    lastFetchError = if (order == null) "لم يصل الطلب من الخادم بعد" else null
                    if (order != null) {
                        lastOrder = order
                        updateInfo(order)
                        if (mapReady) pushToMap(order)
                    } else {
                        lastOrder?.let { updateInfo(it) }
                            ?: run { infoView.text = "بانتظار وصول بيانات الطلب…\nآخر فحص: ${formatTime(lastFetchAt)}" }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    fetching = false
                    lastFetchAt = System.currentTimeMillis()
                    lastFetchError = "تعذر تحديث الموقع الآن، يعاد الفحص تلقائيًا"
                    lastOrder?.let { updateInfo(it) }
                        ?: run { infoView.text = "تعذر الاتصال بالخادم، يعاد الفحص تلقائيًا كل 3 ثوانٍ…" }
                }
            }
        }
    }

    private fun updateInfo(order: WaterOrder) {
        val lines = mutableListOf<String>()
        lines.add("الحالة: ${WaterLogic.statusLabel(order.status)}")
        if (order.deliveryName.isNotBlank()) {
            lines.add("موظف التوصيل: ${order.deliveryName} – ${order.deliveryPhone}")
        }
        if (order.hasDeliveryLocation) {
            lines.add(
                "إحداثيات الموظف: ${order.deliveryLat}, ${order.deliveryLng}"
            )
            if (order.deliveryLocationAt > 0L) {
                lines.add("آخر تحديث: ${formatTime(order.deliveryLocationAt)}")
            }
            if (order.hasCustomerLocation) {
                val km = WaterLogic.distanceKm(
                    order.deliveryLat, order.deliveryLng,
                    order.customerLat, order.customerLng
                )
                lines.add("المسافة إلى العميل: ${WaterLogic.formatDistance(km)}")
            }
        } else {
            lines.add("بانتظار بدء مشاركة موقع موظف التوصيل؛ سيظهر هنا تلقائيًا فور وصول أول إحداثيات.")
        }
        if (order.hasCustomerLocation) {
            lines.add("موقع العميل: ${order.customerLat}, ${order.customerLng}")
        }
        if (lastFetchAt > 0L) {
            lines.add("آخر فحص من الخادم: ${formatTime(lastFetchAt)} (يتجدد كل 3 ثوانٍ)")
        }
        lastFetchError?.let { lines.add(it) }
        infoView.text = lines.joinToString("\n")
    }

    private fun pushToMap(order: WaterOrder) {
        val js = "if(window.updateMarkers){updateMarkers(${order.customerLat},${order.customerLng}," +
            "${order.deliveryLat},${order.deliveryLng});'ok'}else{'wait'}"
        try {
            webView.evaluateJavascript(js) { result ->
                if (result == null || !result.contains("ok")) {
                    // مكتبة Leaflet لم تجهز بعد؛ أعد الدفع قريبًا
                    // بدل فقدان هذا التحديث بصمت.
                    handler.postDelayed({ lastOrder?.let { pushToMap(it) } }, 1_000L)
                }
            }
        } catch (e: Exception) {}
    }

    private fun formatTime(millis: Long): String =
        SimpleDateFormat("h:mm:ss a", Locale("ar")).format(Date(millis))

    companion object {
        const val EXTRA_ORDER_ID = "order_id"
        private const val MAP_HTML = """<!DOCTYPE html><html><head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<style>html,body,#map{height:100%;margin:0;padding:0}</style></head>
<body><div id="map"></div><script>
var map=L.map('map').setView([24.7136,46.6753],12);
L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',
 {maxZoom:19,attribution:'© OpenStreetMap'}).addTo(map);
var cust=null,drv=null,line=null,fitted=false;
function updateMarkers(clat,clng,dlat,dlng){
 var pts=[];
 if(clat!==0||clng!==0){ if(!cust){cust=L.marker([clat,clng]).addTo(map).bindPopup('موقع العميل');}
   else cust.setLatLng([clat,clng]); pts.push([clat,clng]); }
 if(dlat!==0||dlng!==0){ if(!drv){drv=L.circleMarker([dlat,dlng],
   {radius:12,color:'#01579B',fillColor:'#29B6F6',fillOpacity:0.9}).addTo(map).bindPopup('موظف التوصيل');}
   else drv.setLatLng([dlat,dlng]); pts.push([dlat,dlng]); }
 if(pts.length===2){ if(line)map.removeLayer(line);
   line=L.polyline(pts,{color:'#0277BD',weight:4,dashArray:'8,8'}).addTo(map);
   if(!fitted){map.fitBounds(pts,{padding:[40,40]});fitted=true;}
   else if(drv){map.panTo(drv.getLatLng());} }
 else if(pts.length===1){ if(!fitted){map.setView(pts[0],15);fitted=true;}
   else if(drv){map.panTo(drv.getLatLng());} }
}
</script></body></html>"""
    }
}
