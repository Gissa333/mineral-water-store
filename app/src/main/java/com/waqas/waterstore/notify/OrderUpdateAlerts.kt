package com.waqas.waterstore.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.waqas.waterstore.MainActivity
import com.waqas.waterstore.R
import com.waqas.waterstore.data.WaterLogic

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * إشعارات تحديثات طلب العميل: قناة عالية الأهمية بنغمة مميزة
 * مدمجة (res/raw/order_alert) واهتزاز خفيف وإشعار على شريط
 * الحالة وستارة الإشعارات يفتح التطبيق على طلباتي عند الضغط.
 */
object OrderUpdateAlerts {

    const val UPDATES_CHANNEL_ID = "water_order_updates"
    const val SERVICE_CHANNEL_ID = "water_order_follow"
    const val EXTRA_OPEN_ORDERS = "open_orders"
    const val EXTRA_ORDER_ID = "order_id"

    private val vibrationPattern = longArrayOf(0, 250, 120, 250)

    fun updateSoundUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.order_alert}")

    private fun notificationAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    fun notificationsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val updates = NotificationChannel(
            UPDATES_CHANNEL_ID,
            "تحديثات طلبات المياه",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "نغمة وإشعار عند أي تحديث على طلبك: تجهيز، " +
                "إسناد موظف توصيل، في الطريق، وصول، تسليم أو إلغاء"
            setSound(updateSoundUri(context), notificationAttributes())
            // الاهتزاز يُطلق يدويًا مرة واحدة حتى لا يتضاعف
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(updates)
        val service = NotificationChannel(
            SERVICE_CHANNEL_ID,
            "متابعة الطلبات",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "إشعار ثابت خفيف أثناء عمل خدمة متابعة طلباتك"
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(service)
    }

    private fun openOrdersIntent(context: Context, orderId: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_ORDERS, true)
            putExtra(EXTRA_ORDER_ID, orderId)
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags = flags or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getActivity(
            context, orderId.hashCode(), intent, flags
        )
    }

    /** إشعار خدمة المتابعة الثابت الخفيف. */
    fun serviceNotification(context: Context): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, SERVICE_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(context)
        }
        return builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("متابعة طلباتك تعمل")
            .setContentText("مياه وقاص: ننبّهك صوتيًا وعلى الستارة عند أي تحديث لطلبك")
            .setContentIntent(openOrdersIntent(context, ""))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    /**
     * تنبيه تحديث طلب واحد: إشعار منبثق عالي الأولوية بنغمة
     * القناة واهتزاز خفيف. إن لم يُسمح بالإشعارات تُشغّل النغمة
     * والاهتزاز مباشرة حتى لا يفوت العميل التحديث صوتيًا.
     */
    fun notifyOrderUpdate(
        context: Context, notice: WaterLogic.OrderUpdateNotice
    ) {
        createChannels(context)
        vibrateLight(context)
        if (!notificationsAllowed(context)) {
            playTone(context)
            return
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, UPDATES_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(notice.title)
            .setContentText(notice.body)
            .setStyle(Notification.BigTextStyle().bigText(notice.body))
            .setContentIntent(openOrdersIntent(context, notice.orderId))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .apply {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    @Suppress("DEPRECATION")
                    setPriority(Notification.PRIORITY_HIGH)
                    setSound(updateSoundUri(context))
                }
            }
            .build()
        // معرّف ثابت لكل طلب: التحديث الأحدث يحل محل سابقه في الستارة
        context.getSystemService(NotificationManager::class.java)
            .notify(notice.orderId.hashCode(), notification)
    }

    private fun playTone(context: Context) {
        try {
            val player = MediaPlayer()
            player.setAudioAttributes(notificationAttributes())
            player.setDataSource(context, updateSoundUri(context))
            player.setVolume(1f, 1f)
            player.setOnCompletionListener { it.release() }
            player.setOnErrorListener { mp, _, _ -> mp.release(); true }
            player.prepare()
            player.start()
        } catch (e: Exception) {
            // يبقى الاهتزاز عند تعذر تشغيل الصوت
        }
    }

    private fun vibrateLight(context: Context) {
        try {
            val vibrator: Vibrator? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(VibratorManager::class.java)
                        ?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(
                    VibrationEffect.createWaveform(vibrationPattern, -1)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(vibrationPattern, -1)
            }
        } catch (e: Exception) {
            // الاهتزاز اختياري إن لم يدعمه الجهاز
        }
    }
}
