package com.waqas.waterstore.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/** مساعدات الموقع: إذن، التقاط الموقع الحالي، وفتح الملاحة. */
object LocationHelper {

    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 23 ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun requestPermission(activity: Activity, requestCode: Int = 21) {
        if (Build.VERSION.SDK_INT >= 23) {
            activity.requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ), requestCode
            )
        }
    }

    /**
     * يلتقط موقع الهاتف الحالي: آخر موقع معروف فورًا إن وجد،
     * وإلا تحديث واحد من GPS/الشبكة بمهلة 15 ثانية.
     */
    fun currentLocation(
        context: Context,
        onResult: (Double, Double) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!hasPermission(context)) {
            onError("اسمح بإذن الموقع أولًا حتى نلتقط موقعك.")
            return
        }
        val manager = context.getSystemService(Context.LOCATION_SERVICE)
            as? LocationManager
        if (manager == null) {
            onError("خدمة الموقع غير متاحة في هذا الهاتف.")
            return
        }
        try {
            val providers = listOf(
                LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER
            ).filter { manager.isProviderEnabled(it) }
            if (providers.isEmpty()) {
                onError("فعّل خدمة الموقع GPS في الهاتف ثم حاول مرة أخرى.")
                return
            }
            var best: Location? = null
            providers.forEach { provider ->
                @Suppress("MissingPermission")
                val last = manager.getLastKnownLocation(provider)
                if (last != null && (best == null ||
                        last.time > (best?.time ?: 0L))
                ) best = last
            }
            val fresh = best
            if (fresh != null &&
                System.currentTimeMillis() - fresh.time < 120_000L
            ) {
                onResult(fresh.latitude, fresh.longitude)
                return
            }
            var done = false
            val handler = Handler(Looper.getMainLooper())
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (done) return
                    done = true
                    try { manager.removeUpdates(this) } catch (e: Exception) {}
                    onResult(location.latitude, location.longitude)
                }
                @Deprecated("deprecated")
                override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) {}
            }
            providers.forEach { provider ->
                @Suppress("MissingPermission")
                manager.requestLocationUpdates(provider, 0L, 0f, listener)
            }
            handler.postDelayed({
                if (!done) {
                    done = true
                    try { manager.removeUpdates(listener) } catch (e: Exception) {}
                    val fallback = best
                    if (fallback != null) {
                        onResult(fallback.latitude, fallback.longitude)
                    } else {
                        onError("تعذر التقاط الموقع الآن، جرّب في مكان مفتوح أو الصق رابط موقعك من الخرائط.")
                    }
                }
            }, 15_000L)
        } catch (e: SecurityException) {
            onError("اسمح بإذن الموقع أولًا حتى نلتقط موقعك.")
        } catch (e: Exception) {
            onError("تعذر التقاط الموقع الآن، حاول مرة أخرى.")
        }
    }

    /** يفتح ملاحة خرائط الهاتف إلى إحداثيات. */
    fun openNavigation(context: Context, lat: Double, lng: Double, label: String) {
        val uri = Uri.parse(
            "google.navigation:q=$lat,$lng"
        )
        val intent = Intent(Intent.ACTION_VIEW, uri)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            openMaps(context, lat, lng, label)
        }
    }

    /** يفتح الإحداثيات في تطبيق خرائط الهاتف. */
    fun openMaps(context: Context, lat: Double, lng: Double, label: String) {
        val uri = Uri.parse(
            "geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})"
        )
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            val web = Uri.parse(
                "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=17/$lat/$lng"
            )
            context.startActivity(Intent(Intent.ACTION_VIEW, web))
        }
    }
}
