package com.waqas.waterstore.notify

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.waqas.waterstore.data.WaterLogic
import com.waqas.waterstore.data.WaterOrder
import com.waqas.waterstore.net.FirebaseClient
import org.json.JSONObject
import java.util.concurrent.Executors

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * خدمة متابعة طلبات العميل في الخلفية: خدمة أمامية بإشعار ثابت
 * خفيف «متابعة طلباتك تعمل» تستطلع طلبات العميل في Firestore كل
 * 10 ثوانٍ، وتطلق نغمة وإشعار ستارة عند أي تحديث حقيقي (حالة،
 * موظف توصيل، حدث جديد).
 *
 * آخر بصمة معروفة لكل طلب محفوظة في التفضيلات، فكل تحديث
 * يُنبَّه مرة واحدة فقط، ولا تنبيه عند نبض إحداثيات الموقع،
 * ولا تنبيهات للطلبات القديمة عند أول فحص بعد التثبيت أو
 * تسجيل الدخول أو تبديل الحساب. إن حدث تحديث أثناء إيقاف
 * الخدمة ثم شُغّلت من جديد يُنبَّه عنه مرة واحدة لأنه لم يُرصد.
 */
class OrderWatchService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var polling = false

    private val poller = object : Runnable {
        override fun run() {
            pollOnce()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        OrderUpdateAlerts.createChannels(this)
        val notification = OrderUpdateAlerts.serviceNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                SERVICE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(SERVICE_NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!polling) {
            polling = true
            handler.post(poller)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        polling = false
        handler.removeCallbacks(poller)
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun pollOnce() {
        executor.execute {
            try {
                val client = FirebaseClient(this)
                if (!client.isSignedIn) {
                    stopSelf()
                    return@execute
                }
                val orders = client.fetchMyOrders()
                val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val baselineUid = prefs.getString(KEY_BASELINE_UID, "") ?: ""
                if (baselineUid != client.uid) {
                    // أول فحص لهذا الحساب: الطلبات الموجودة قديمة،
                    // تُحفظ بصماتها دون أي تنبيه.
                    saveSignatures(
                        this,
                        orders.associate {
                            it.id to WaterLogic.orderUpdateSignature(it)
                        }
                    )
                    prefs.edit().putString(KEY_BASELINE_UID, client.uid).apply()
                    return@execute
                }
                val previous = loadSignatures(this)
                val notices = WaterLogic.detectOrderUpdates(previous, orders)
                // تُحفظ البصمات الجديدة قبل التنبيه حتى لا يتكرر
                // التحديث نفسه لو توقفت الخدمة أثناء التنبيه.
                saveSignatures(
                    this,
                    orders.associate {
                        it.id to WaterLogic.orderUpdateSignature(it)
                    }
                )
                notices.forEach { OrderUpdateAlerts.notifyOrderUpdate(this, it) }
            } catch (e: Exception) {
                // تعذر مؤقت في الشبكة: المحاولة التالية بعد 10 ثوانٍ
            }
        }
    }

    companion object {
        const val ACTION_STOP = "com.waqas.waterstore.STOP_ORDER_WATCH"
        private const val SERVICE_NOTIFICATION_ID = 2001
        private const val POLL_INTERVAL_MS = 10_000L
        private const val PREFS = "water_order_updates"
        private const val KEY_SIGNATURES = "order_signatures"
        private const val KEY_BASELINE_UID = "baseline_uid"
        const val KEY_WATCH_ENABLED = "watch_enabled"

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_WATCH_ENABLED, true)

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_WATCH_ENABLED, enabled).apply()
            if (enabled) start(context) else stop(context)
        }

        fun start(context: Context) {
            val intent = Intent(context, OrderWatchService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // قد يرفض النظام بدء خدمة أمامية من الخلفية في بعض
                // الحالات؛ يعاد المحاولة عند فتح التطبيق.
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, OrderWatchService::class.java))
            } catch (e: Exception) {
                // الخدمة متوقفة أصلًا
            }
        }

        /** عند تسجيل الخروج: إيقاف الخدمة ومسح البصمات حتى لا
         * تُنبَّه طلبات الحساب التالي القديمة. */
        fun onSignOut(context: Context) {
            stop(context)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_SIGNATURES)
                .remove(KEY_BASELINE_UID)
                .apply()
        }

        /**
         * يحفظ بصمة طلب أنشأه العميل أو عدّله بنفسه (إنشاء،
         * إلغاء) حتى لا يُنبَّه عن فعل قام به هو، وحتى يُرصد
         * أول تحديث لاحق من المتجر أو موظف التوصيل.
         */
        fun rememberOrder(context: Context, order: WaterOrder) {
            if (order.id.isBlank()) return
            val signatures = loadSignatures(context).toMutableMap()
            signatures[order.id] = WaterLogic.orderUpdateSignature(order)
            saveSignatures(context, signatures)
            val client = FirebaseClient(context)
            if (client.isSignedIn) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_BASELINE_UID, client.uid).apply()
            }
        }

        private fun loadSignatures(context: Context): Map<String, String> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_SIGNATURES, "") ?: ""
            if (raw.isBlank()) return emptyMap()
            return try {
                val json = JSONObject(raw)
                json.keys().asSequence().associateWith { json.optString(it) }
            } catch (e: Exception) {
                emptyMap()
            }
        }

        private fun saveSignatures(
            context: Context, signatures: Map<String, String>
        ) {
            val json = JSONObject()
            signatures.forEach { (id, signature) -> json.put(id, signature) }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_SIGNATURES, json.toString()).apply()
        }
    }
}
