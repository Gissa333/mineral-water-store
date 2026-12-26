package com.waqas.waterstore.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.max

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * صورة الصنف: تُضغط في الأدمن إلى JPEG بعرض أقصاه 800px وحجم
 * Base64 لا يتجاوز نحو 180 ألف حرف، وتُحفظ data URI في حقل
 * imageUrl القائم نفسه، فلا حاجة لتغيير قواعد Firestore.
 * المتجر يفكها أو يحمّل رابطًا قديمًا، مع ذاكرة مؤقتة حتى لا
 * تُعاد قراءة الصورة مع كل تحديث دوري للقائمة.
 */
object ProductImage {
    private const val MAX_DIMENSION = 800
    private const val MAX_BASE64_CHARS = 180_000
    private val executor = Executors.newFixedThreadPool(2)
    private val cache = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
            size > 32
    }

    fun isDataImage(value: String): Boolean =
        value.startsWith("data:image/", ignoreCase = true)

    fun encodeBitmap(source: Bitmap): String {
        var bitmap = scaleDown(source)
        var quality = 78
        while (true) {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            val encoded = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
            if (encoded.length <= MAX_BASE64_CHARS) {
                return "data:image/jpeg;base64,$encoded"
            }
            if (quality > 42) {
                quality -= 12
            } else {
                val smaller = Bitmap.createScaledBitmap(
                    bitmap,
                    max(160, (bitmap.width * 0.75f).toInt()),
                    max(160, (bitmap.height * 0.75f).toInt()),
                    true
                )
                if (smaller === bitmap) return "data:image/jpeg;base64,$encoded"
                bitmap = smaller
                quality = 68
            }
        }
    }

    fun encodeUri(context: Context, uri: Uri): String? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_DIMENSION * 2) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null
            encodeBitmap(bitmap)
        } catch (e: Exception) {
            null
        }
    }

    private fun scaleDown(source: Bitmap): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= MAX_DIMENSION) return source
        val ratio = MAX_DIMENSION.toFloat() / longest
        return Bitmap.createScaledBitmap(
            source,
            max(1, (source.width * ratio).toInt()),
            max(1, (source.height * ratio).toInt()),
            true
        )
    }

    /** فك ترميز مخفّض الحجم: صورة كبيرة لا تستنزف الذاكرة ولا تحجب البطاقة. */
    private fun decodeDownsampled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_DIMENSION) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    fun decode(value: String): Bitmap? {
        if (value.isBlank()) return null
        synchronized(cache) { cache[value]?.let { return it } }
        val bitmap = try {
            when {
                isDataImage(value) -> {
                    val base64 = value.substringAfter(",", "")
                    if (base64.isBlank()) null
                    else decodeDownsampled(Base64.decode(base64, Base64.DEFAULT))
                }
                value.startsWith("http://") || value.startsWith("https://") ->
                    URL(value).openStream().use { decodeDownsampled(it.readBytes()) }
                else -> null
            }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
        if (bitmap != null) synchronized(cache) { cache[value] = bitmap }
        return bitmap
    }

    /**
     * يعرض الصورة دون حجب الواجهة، ويضبط مقاسها على حجم العرض:
     * صورة كبيرة تُصغّر بقص مركزي يملأ البطاقة دون تشويه، وصورة
     * أصغر من البطاقة تُعرض بحجمها الطبيعي دون تمديد مشوّه.
     * عند الفشل تبقى الصورة الافتراضية.
     */
    fun loadInto(value: String, target: ImageView) {
        if (value.isBlank()) return
        synchronized(cache) { cache[value] }?.let {
            applyAdaptive(target, it)
            return
        }
        target.tag = value
        executor.execute {
            val bitmap = decode(value) ?: return@execute
            target.post {
                if (target.tag == value) applyAdaptive(target, bitmap)
            }
        }
    }

    private fun applyAdaptive(target: ImageView, bitmap: Bitmap) {
        val apply = {
            val viewW = target.width
            val viewH = target.height
            target.scaleType =
                if (viewW > 0 && viewH > 0 &&
                    bitmap.width < viewW && bitmap.height < viewH
                ) ImageView.ScaleType.CENTER_INSIDE
                else ImageView.ScaleType.CENTER_CROP
            target.setImageBitmap(bitmap)
        }
        if (target.width > 0 && target.height > 0) apply()
        else target.post { apply() }
    }
}
