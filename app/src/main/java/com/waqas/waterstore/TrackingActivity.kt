package com.waqas.waterstore

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.net.FirebaseClient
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
 * تتبع LIVE داخل تطبيق العميل نفسه: خريطة داخلية كاملة لا تغادر
 * التطبيق ولا تفتح أي خرائط خارجية. تُجلب إحداثيات المندوب من
 * الخادم كل 3 ثوانٍ وتُدفع إلى الخريطة الداخلية، فتتحرك علامته
 * بسلاسة نحو موقعه الجديد أمام العميل، مع موقع العميل وخط
 * المسافة ووقت آخر تحديث. قبل وصول أول إحداثيات تظهر الخريطة
 * الداخلية بموقع العميل ورسالة انتظار، وتظهر علامة المندوب
 * تلقائيًا عند وصولها.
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
        root.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        root.setBackgroundColor(Palette.BG)
        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Palette.DEEP)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
        }
        val title = text(
            "🔴 تتبع المندوب LIVE", 19f,
            Color.WHITE, bold = true
        )
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        titleBar.addView(title)
        titleBar.addView(softButton("رجوع") { finish() })
        root.addView(titleBar)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                // الخريطة داخلية بالكامل: أي محاولة تنقّل خارج
                // صفحة الخريطة الداخلية تُحجب ولا تفتح تطبيقًا آخر.
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean = true

                @Deprecated("deprecated")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true

                override fun onPageFinished(view: WebView?, url: String?) {
                    mapReady = true
                    lastOrder?.let { pushToMap(it) }
                }
            }
            // ارتفاع صريح مضمون: الخريطة الداخلية ظاهرة دائمًا
            // في أعلى الشاشة ولا تنهار إلى صفر أبدًا.
            minimumHeight = dp(380)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(webView)
        val bottom = column()
        infoView = text("جارٍ جلب موقع المندوب…", 16f, Palette.INK)
        bottom.addFull(infoView)
        bottom.addFull(primaryButton("🎯 إعادة تمركز الخريطة على المندوب") {
            if (mapReady) {
                try {
                    webView.evaluateJavascript(
                        "if(window.recenterLive){recenterLive();'ok'}else{'wait'}", null
                    )
                } catch (e: Exception) {}
            }
        }, 10)
        bottom.addFull(space(4))
        root.addView(bottom)
        setContentView(root)
        webView.loadDataWithBaseURL(
            "https://tile.openstreetmap.org/", MAP_HTML, "text/html", "UTF-8", null
        )
        fetch()
        handler.postDelayed(poller, 3_000L)
    }

    override fun onDestroy() {
        handler.removeCallbacks(poller)
        executor.shutdownNow()
        try { webView.destroy() } catch (e: Exception) {}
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
        lines.add("🔴 مباشر داخل التطبيق • الحالة: ${WaterLogic.statusLabel(order.status)}")
        if (order.deliveryName.isNotBlank()) {
            lines.add("المندوب: ${order.deliveryName} – ${order.deliveryPhone}")
        }
        if (order.hasDeliveryLocation) {
            lines.add(
                "إحداثيات المندوب: ${order.deliveryLat}, ${order.deliveryLng}"
            )
            if (order.deliveryLocationAt > 0L) {
                lines.add("آخر تحديث لموقع المندوب: ${formatTime(order.deliveryLocationAt)}")
            }
            if (order.hasCustomerLocation) {
                val km = WaterLogic.distanceKm(
                    order.deliveryLat, order.deliveryLng,
                    order.customerLat, order.customerLng
                )
                lines.add("المسافة إلى موقعك: ${WaterLogic.formatDistance(km)}")
            }
        } else {
            lines.add("بانتظار بدء مشاركة موقع المندوب؛ ستظهر علامته على الخريطة الداخلية تلقائيًا فور وصول أول إحداثيات.")
        }
        if (order.hasCustomerLocation) {
            lines.add("موقع التسليم: ${order.customerLat}, ${order.customerLng}")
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
                    handler.postDelayed({ lastOrder?.let { pushToMap(it) } }, 1_000L)
                }
            }
        } catch (e: Exception) {}
    }

    private fun formatTime(millis: Long): String =
        SimpleDateFormat("h:mm:ss a", Locale("ar")).format(Date(millis))

    companion object {
        const val EXTRA_ORDER_ID = "order_id"

        // خريطة داخلية ذاتية بلا مكتبة خارجية: بلاطات OpenStreetMap
        // تُرسم على Canvas داخل التطبيق، وعلامة المندوب تنزلق
        // بسلاسة نحو كل إحداثيات جديدة، مع سحب وتقريب بالأصابع
        // ومتابعة تلقائية. لا روابط ولا تنقّل خارج التطبيق.
        private const val MAP_HTML = """<!DOCTYPE html><html dir="rtl"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<style>
html,body{height:100%;margin:0;padding:0;overflow:hidden;background:#e8f2f8;font-family:sans-serif}
#map{position:absolute;inset:0;touch-action:none}
#wait{position:absolute;top:14px;right:14px;left:14px;background:rgba(1,87,155,.92);color:#fff;
 border-radius:14px;padding:12px 14px;font-size:16px;line-height:1.5;text-align:center;z-index:5}
#live{position:absolute;top:14px;right:14px;background:#c62828;color:#fff;border-radius:999px;
 padding:6px 14px;font-size:15px;font-weight:bold;z-index:6;display:none}
#attr{position:absolute;bottom:6px;left:8px;background:rgba(255,255,255,.75);color:#455a64;
 font-size:11px;padding:2px 6px;border-radius:6px;z-index:5}
.ctl{position:absolute;left:14px;width:48px;height:48px;border-radius:50%;border:0;background:#fff;
 color:#01579b;font-size:26px;font-weight:bold;box-shadow:0 2px 8px rgba(0,0,0,.3);z-index:6}
#zin{bottom:118px}#zout{bottom:60px}
</style></head>
<body>
<canvas id="map"></canvas>
<div id="wait">بانتظار بدء مشاركة موقع المندوب…<br>ستظهر علامته هنا تلقائيًا فور وصول أول إحداثيات</div>
<div id="live">🔴 LIVE</div>
<button class="ctl" id="zin">+</button>
<button class="ctl" id="zout">−</button>
<div id="attr">© OpenStreetMap</div>
<script>
var canvas=document.getElementById('map'),ctx=canvas.getContext('2d');
var W=0,H=0,DPR=window.devicePixelRatio||1;
var center={lat:24.7136,lng:46.6753},zoom=13,targetZoom=13;
var customer=null,driver=null,shown=null,follow=true,hasData=false;
var tiles={};
function resize(){W=window.innerWidth;H=window.innerHeight;
 canvas.width=W*DPR;canvas.height=H*DPR;canvas.style.width=W+'px';canvas.style.height=H+'px';}
window.addEventListener('resize',resize);resize();
function worldSize(z){return 256*Math.pow(2,z);}
function project(lat,lng,z){var ws=worldSize(z);
 var s=Math.sin(lat*Math.PI/180);s=Math.max(-0.9999,Math.min(0.9999,s));
 return {x:(lng+180)/360*ws,y:(0.5-Math.log((1+s)/(1-s))/(4*Math.PI))*ws};}
function unproject(x,y,z){var ws=worldSize(z);
 var lng=x/ws*360-180;var n=Math.PI-2*Math.PI*y/ws;
 var lat=180/Math.PI*Math.atan(0.5*(Math.exp(n)-Math.exp(-n)));
 return {lat:lat,lng:lng};}
function toScreen(lat,lng){var c=project(center.lat,center.lng,zoom),p=project(lat,lng,zoom);
 return {x:p.x-c.x+W/2,y:p.y-c.y+H/2};}
function tileImg(z,x,y){var n=Math.pow(2,z);x=((x%n)+n)%n;
 if(y<0||y>=n)return null;var k=z+'/'+x+'/'+y;
 if(!tiles[k]){var img=new Image();img.crossOrigin='anonymous';
  img.src='https://tile.openstreetmap.org/'+k+'.png';tiles[k]=img;}
 return tiles[k];}
function drawTiles(){var tz=Math.round(zoom),scale=Math.pow(2,zoom-tz),size=256*scale;
 var c=project(center.lat,center.lng,tz);
 var x0=Math.floor((c.x-W/2/scale)/256),x1=Math.floor((c.x+W/2/scale)/256);
 var y0=Math.floor((c.y-H/2/scale)/256),y1=Math.floor((c.y+H/2/scale)/256);
 ctx.fillStyle='#e8f2f8';ctx.fillRect(0,0,W,H);
 for(var tx=x0;tx<=x1;tx++)for(var ty=y0;ty<=y1;ty++){
  var img=tileImg(tz,tx,ty);if(!img)continue;
  var sx=(tx*256-c.x)*scale+W/2,sy=(ty*256-c.y)*scale+H/2;
  if(img.complete&&img.naturalWidth>0)ctx.drawImage(img,sx,sy,size+1,size+1);
  else{ctx.strokeStyle='#cfd8dc';ctx.strokeRect(sx,sy,size,size);}}}
function label(x,y,text,color){ctx.font='bold 15px sans-serif';
 var w=ctx.measureText(text).width+18;
 ctx.fillStyle=color;ctx.beginPath();
 if(ctx.roundRect)ctx.roundRect(x-w/2,y-46,w,26,13);else ctx.rect(x-w/2,y-46,w,26);
 ctx.fill();ctx.fillStyle='#fff';ctx.textAlign='center';ctx.textBaseline='middle';
 ctx.fillText(text,x,y-32);}
function draw(){ctx.setTransform(DPR,0,0,DPR,0,0);drawTiles();
 var cp=customer?toScreen(customer.lat,customer.lng):null;
 var dp=shown?toScreen(shown.lat,shown.lng):null;
 if(cp&&dp){ctx.strokeStyle='#0277bd';ctx.lineWidth=5;ctx.setLineDash([12,9]);
  ctx.beginPath();ctx.moveTo(dp.x,dp.y);ctx.lineTo(cp.x,cp.y);ctx.stroke();ctx.setLineDash([]);}
 if(cp){ctx.fillStyle='#2e7d32';ctx.beginPath();ctx.arc(cp.x,cp.y,13,0,7);ctx.fill();
  ctx.lineWidth=4;ctx.strokeStyle='#fff';ctx.stroke();
  ctx.font='17px sans-serif';ctx.textAlign='center';ctx.textBaseline='middle';
  ctx.fillText('🏠',cp.x,cp.y+1);label(cp.x,cp.y,'موقع التسليم','#2e7d32');}
 if(dp){var pulse=18+5*Math.sin(Date.now()/280);
  ctx.fillStyle='rgba(41,182,246,.35)';ctx.beginPath();ctx.arc(dp.x,dp.y,pulse,0,7);ctx.fill();
  ctx.fillStyle='#01579b';ctx.beginPath();ctx.arc(dp.x,dp.y,17,0,7);ctx.fill();
  ctx.lineWidth=4;ctx.strokeStyle='#fff';ctx.stroke();
  ctx.font='19px sans-serif';ctx.textAlign='center';ctx.textBaseline='middle';
  ctx.fillText('🚚',dp.x,dp.y+1);label(dp.x,dp.y,'المندوب','#01579b');}}
function fitZoom(){if(customer&&driver){
  for(var z=17;z>=11;z--){var a=project(customer.lat,customer.lng,z);
   var b=project(driver.lat,driver.lng,z);
   if(Math.abs(a.x-b.x)<W-110&&Math.abs(a.y-b.y)<H-190)return z;}
  return 11;}
 return 16;}
function frame(){requestAnimationFrame(frame);
 if(driver){if(!shown)shown={lat:driver.lat,lng:driver.lng};
  shown.lat+=(driver.lat-shown.lat)*0.045;
  shown.lng+=(driver.lng-shown.lng)*0.045;}
 if(follow&&hasData){var t=null;
  if(customer&&shown)t={lat:(customer.lat+shown.lat)/2,lng:(customer.lng+shown.lng)/2};
  else if(shown)t=shown;else if(customer)t=customer;
  if(t){center.lat+=(t.lat-center.lat)*0.06;center.lng+=(t.lng-center.lng)*0.06;}
  targetZoom=fitZoom();}
 zoom+=(targetZoom-zoom)*0.06;draw();}
requestAnimationFrame(frame);
function updateMarkers(clat,clng,dlat,dlng){
 customer=(clat!==0||clng!==0)?{lat:clat,lng:clng}:null;
 var hadDriver=!!driver;
 driver=(dlat!==0||dlng!==0)?{lat:dlat,lng:dlng}:null;
 if(driver&&!shown)shown={lat:dlat,lng:dlng};
 if(!hasData){hasData=true;
  if(customer&&driver)center={lat:(clat+dlat)/2,lng:(clng+dlng)/2};
  else if(driver)center={lat:dlat,lng:dlng};
  else if(customer)center={lat:clat,lng:clng};
  zoom=targetZoom=fitZoom();}
 if(driver&&!hadDriver)follow=true;
 document.getElementById('wait').style.display=driver?'none':'block';
 document.getElementById('live').style.display=driver?'block':'none';
 return true;}
function recenterLive(){follow=true;
 if(driver&&customer)center={lat:(driver.lat+customer.lat)/2,lng:(driver.lng+customer.lng)/2};
 else if(driver)center={lat:driver.lat,lng:driver.lng};
 else if(customer)center={lat:customer.lat,lng:customer.lng};
 targetZoom=fitZoom();return true;}
document.getElementById('zin').onclick=function(){follow=false;targetZoom=Math.min(18,targetZoom+1);};
document.getElementById('zout').onclick=function(){follow=false;targetZoom=Math.max(10,targetZoom-1);};
var pointers={},lastPinch=0;
canvas.addEventListener('pointerdown',function(e){pointers[e.pointerId]={x:e.clientX,y:e.clientY};
 canvas.setPointerCapture(e.pointerId);});
canvas.addEventListener('pointermove',function(e){var p=pointers[e.pointerId];if(!p)return;
 var ids=Object.keys(pointers);
 if(ids.length===1){var dx=e.clientX-p.x,dy=e.clientY-p.y;
  if(Math.abs(dx)+Math.abs(dy)>2)follow=false;
  var c=project(center.lat,center.lng,zoom);
  center=unproject(c.x-dx,c.y-dy,zoom);}
 pointers[e.pointerId]={x:e.clientX,y:e.clientY};
 if(ids.length===2){var a=pointers[ids[0]],b=pointers[ids[1]];
  var d=Math.hypot(a.x-b.x,a.y-b.y);
  if(lastPinch>0){follow=false;
   targetZoom=Math.max(10,Math.min(18,targetZoom+(d-lastPinch)/90));}
  lastPinch=d;}});
function endPointer(e){delete pointers[e.pointerId];lastPinch=0;}
canvas.addEventListener('pointerup',endPointer);
canvas.addEventListener('pointercancel',endPointer);
</script></body></html>"""
    }
}
