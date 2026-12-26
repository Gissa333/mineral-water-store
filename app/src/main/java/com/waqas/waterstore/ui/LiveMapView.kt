package com.waqas.waterstore.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.waqas.waterstore.data.LiveMapMath
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * خريطة تتبع أصلية مرسومة داخل التطبيق نفسه على Canvas.
 *
 * لا متصفح مضمّن ولا خرائط خارجية: تُرسم أولًا خريطة احتياطية
 * ملونة بشبكة شوارع ومسار وعلامتين نابضتين، ثم تُرسم فوقها
 * بلاطات OpenStreetMap إن وصلت. إن فشل تحميل البلاطات لأي
 * سبب تبقى الخريطة الاحتياطية والعلامتان ظاهرتين، فلا تكون
 * منطقة الخريطة بيضاء فارغة أبدًا.
 */
class LiveMapView(context: Context) : View(context) {

    private var customer: LiveMapMath.GeoPoint? = null
    private var driver: LiveMapMath.GeoPoint? = null
    private var shownDriver: LiveMapMath.GeoPoint? = null
    private var viewport = LiveMapMath.Viewport(
        LiveMapMath.GeoPoint(
            LiveMapMath.DEFAULT_CENTER_LAT,
            LiveMapMath.DEFAULT_CENTER_LNG
        ),
        13.0
    )
    private var initialized = false
    private var follow = true
    private var destinationLabel = "موقع التسليم"

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tileExecutor = Executors.newFixedThreadPool(3)
    private val tileCache = object : LinkedHashMap<LiveMapMath.TileKey, Bitmap>(
        96, 0.75f, true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<LiveMapMath.TileKey, Bitmap>?
        ): Boolean = size > 96
    }
    private val pendingTiles = mutableSetOf<LiveMapMath.TileKey>()
    private val failedTiles = mutableMapOf<LiveMapMath.TileKey, Long>()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var dragging = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                follow = false
                val factor = detector.scaleFactor.toDouble()
                if (factor > 0.0) {
                    viewport = viewport.copy(
                        zoom = LiveMapMath.clampZoom(
                            viewport.zoom + kotlin.math.ln(factor) / kotlin.math.ln(2.0)
                        )
                    )
                    invalidate()
                }
                return true
            }
        }
    )

    init {
        contentDescription = "خريطة تتبع المندوب الحية داخل التطبيق"
        setBackgroundColor(Color.rgb(220, 239, 247))
        isClickable = true
    }

    fun setDestinationLabel(label: String) {
        if (label.isNotBlank()) destinationLabel = label
        invalidate()
    }

    fun updateMarkers(
        customerLat: Double,
        customerLng: Double,
        driverLat: Double,
        driverLng: Double
    ) {
        customer = LiveMapMath.validPoint(customerLat, customerLng)
        val newDriver = LiveMapMath.validPoint(driverLat, driverLng)
        val hadDriver = driver != null
        driver = newDriver
        if (newDriver != null && shownDriver == null) shownDriver = newDriver
        if (width > 0 && height > 0 && (!initialized || follow)) {
            viewport = LiveMapMath.viewportFor(customer, driver, width, height)
            initialized = true
        }
        if (newDriver != null && !hadDriver) follow = true
        invalidate()
    }

    fun recenter() {
        follow = true
        if (width > 0 && height > 0) {
            viewport = LiveMapMath.viewportFor(customer, driver, width, height)
            initialized = true
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val minimum = LiveMapMath.mapHeightPx(
            resources.displayMetrics.heightPixels,
            density
        )
        val desired = max(minimum, suggestedMinimumHeight)
        val height = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> min(desired, MeasureSpec.getSize(heightMeasureSpec))
            else -> desired
        }
        setMeasuredDimension(width, max(height, (380f * density).toInt()))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (follow || !initialized)) {
            viewport = LiveMapMath.viewportFor(customer, driver, w, h)
            initialized = true
        }
    }

    override fun onDetachedFromWindow() {
        tileExecutor.shutdownNow()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                dragging = false
                // أزرار التقريب المرسومة أسفل يسار الخريطة
                val button = 52f * density
                if (event.x < button + 18f * density) {
                    val zoomInTop = height - 132f * density
                    val zoomOutTop = height - 72f * density
                    when {
                        event.y in zoomInTop..(zoomInTop + button) -> {
                            follow = false
                            viewport = viewport.copy(
                                zoom = LiveMapMath.clampZoom(viewport.zoom + 1.0)
                            )
                            invalidate()
                            return true
                        }
                        event.y in zoomOutTop..(zoomOutTop + button) -> {
                            follow = false
                            viewport = viewport.copy(
                                zoom = LiveMapMath.clampZoom(viewport.zoom - 1.0)
                            )
                            invalidate()
                            return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (abs(dx) + abs(dy) > 3f) {
                        dragging = true
                        follow = false
                        val centerPixel = LiveMapMath.project(viewport.center, viewport.zoom)
                        viewport = viewport.copy(
                            center = LiveMapMath.unproject(
                                LiveMapMath.PixelPoint(
                                    centerPixel.x - dx,
                                    centerPixel.y - dy
                                ),
                                viewport.zoom
                            )
                        )
                        invalidate()
                    }
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) performClick()
                dragging = false
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        // تنعيم حركة علامة المندوب نحو آخر إحداثيات وصلت
        val target = driver
        val shown = shownDriver
        if (target != null && shown != null) {
            shownDriver = LiveMapMath.interpolate(shown, target, 0.18)
        }

        drawFallbackMap(canvas)
        drawTiles(canvas)
        drawRouteAndMarkers(canvas)
        drawChrome(canvas)

        // نبض العلامة وحركة المندوب يحتاجان إعادة رسم متصلة
        if (isAttachedToWindow) postInvalidateDelayed(60L)
    }

    /** خريطة مرسومة داخليًا تظهر دائمًا حتى لو فشلت كل البلاطات. */
    private fun drawFallbackMap(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(220, 239, 247)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

        val centerPixel = LiveMapMath.project(viewport.center, viewport.zoom)
        val minor = 42f * density
        val major = 168f * density
        val offsetX = (-(centerPixel.x % major)).toFloat()
        val offsetY = (-(centerPixel.y % major)).toFloat()

        // مساحات خضراء ومائية متناثرة كخريطة مدينة
        paint.color = Color.rgb(198, 231, 199)
        var gx = offsetX - major
        while (gx < width + major) {
            var gy = offsetY - major
            while (gy < height + major) {
                canvas.drawRoundRect(
                    RectF(gx + major * 0.58f, gy + major * 0.08f,
                        gx + major * 0.96f, gy + major * 0.42f),
                    18f * density, 18f * density, paint
                )
                gy += major
            }
            gx += major
        }
        paint.color = Color.rgb(174, 214, 241)
        val river = Path().apply {
            moveTo(-40f, height * 0.82f)
            cubicTo(
                width * 0.28f, height * 0.62f,
                width * 0.58f, height * 0.98f,
                width + 40f, height * 0.72f
            )
            lineTo(width + 40f, height + 40f)
            lineTo(-40f, height + 40f)
            close()
        }
        canvas.drawPath(river, paint)

        // شوارع فرعية
        paint.color = Color.argb(150, 255, 255, 255)
        paint.strokeWidth = 5f * density
        paint.style = Paint.Style.STROKE
        var x = offsetX - major
        while (x < width + major) {
            canvas.drawLine(x, 0f, x, height.toFloat(), paint)
            x += minor
        }
        var y = offsetY - major
        while (y < height + major) {
            canvas.drawLine(0f, y, width.toFloat(), y, paint)
            y += minor
        }

        // طرق رئيسية بحدود رمادية وقلب أبيض/أصفر
        fun roadVertical(rx: Float) {
            paint.color = Color.rgb(176, 190, 197)
            paint.strokeWidth = 17f * density
            canvas.drawLine(rx, 0f, rx, height.toFloat(), paint)
            paint.color = Color.rgb(255, 241, 188)
            paint.strokeWidth = 12f * density
            canvas.drawLine(rx, 0f, rx, height.toFloat(), paint)
        }
        fun roadHorizontal(ry: Float) {
            paint.color = Color.rgb(176, 190, 197)
            paint.strokeWidth = 17f * density
            canvas.drawLine(0f, ry, width.toFloat(), ry, paint)
            paint.color = Color.WHITE
            paint.strokeWidth = 12f * density
            canvas.drawLine(0f, ry, width.toFloat(), ry, paint)
        }
        x = offsetX - major
        while (x < width + major) { roadVertical(x); x += major }
        y = offsetY - major
        while (y < height + major) { roadHorizontal(y); y += major }

        // طريق قطري
        paint.color = Color.rgb(255, 224, 130)
        paint.strokeWidth = 10f * density
        canvas.drawLine(
            -40f, height * 0.92f,
            width + 40f, height * 0.12f,
            paint
        )
        paint.pathEffect = null
    }

    private fun drawTiles(canvas: Canvas) {
        val keys = LiveMapMath.tileKeys(viewport, width, height)
        val size = LiveMapMath.tileSizePx(viewport).toFloat()
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        for (key in keys) {
            val bitmap = synchronized(tileCache) { tileCache[key] }
            if (bitmap != null && !bitmap.isRecycled) {
                val pos = LiveMapMath.tileScreenRect(key, viewport, width, height)
                canvas.drawBitmap(
                    bitmap,
                    null,
                    RectF(
                        pos.x.toFloat(), pos.y.toFloat(),
                        pos.x.toFloat() + size + 1f,
                        pos.y.toFloat() + size + 1f
                    ),
                    paint
                )
            } else {
                requestTile(key)
            }
        }
        paint.alpha = 255
    }

    private fun requestTile(key: LiveMapMath.TileKey) {
        val now = System.currentTimeMillis()
        synchronized(pendingTiles) {
            if (key in pendingTiles) return
            val failedAt = failedTiles[key] ?: 0L
            if (now - failedAt < 30_000L) return
            pendingTiles.add(key)
        }
        if (tileExecutor.isShutdown) {
            tileExecutor = Executors.newFixedThreadPool(3)
        }
        tileExecutor.execute {
            var bitmap: Bitmap? = null
            try {
                bitmap = loadTileFromDisk(key) ?: downloadTile(key)?.also {
                    saveTileToDisk(key, it)
                }
            } catch (_: Exception) {
                bitmap = null
            }
            synchronized(pendingTiles) { pendingTiles.remove(key) }
            if (bitmap != null) {
                synchronized(tileCache) { tileCache[key] = bitmap }
                failedTiles.remove(key)
            } else {
                failedTiles[key] = System.currentTimeMillis()
            }
            mainHandler.post { if (isAttachedToWindow) invalidate() }
        }
    }

    private fun tileFile(key: LiveMapMath.TileKey): File {
        val dir = File(context.cacheDir, "osm-tiles")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${key.zoom}_${key.x}_${key.y}.png")
    }

    private fun loadTileFromDisk(key: LiveMapMath.TileKey): Bitmap? {
        val file = tileFile(key)
        if (!file.exists() || file.length() == 0L) return null
        if (System.currentTimeMillis() - file.lastModified() > 7L * 24 * 3600 * 1000) {
            return null
        }
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    private fun saveTileToDisk(key: LiveMapMath.TileKey, bitmap: Bitmap) {
        try {
            tileFile(key).outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } catch (_: Exception) {
        }
    }

    private fun downloadTile(key: LiveMapMath.TileKey): Bitmap? {
        val url = URL(
            "https://tile.openstreetmap.org/${key.zoom}/${key.x}/${key.y}.png"
        )
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 4_000
            requestMethod = "GET"
            setRequestProperty(
                "User-Agent",
                "WaqasMineralWater/1.0 (Android live tracking; " +
                    "OpenStreetMap attribution shown in app)"
            )
            setRequestProperty("Accept", "image/png")
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                null
            } else {
                connection.inputStream.use { BitmapFactory.decodeStream(it) }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun drawRouteAndMarkers(canvas: Canvas) {
        val customerPoint = customer?.let {
            LiveMapMath.screenPoint(it, viewport, width, height)
        }
        val driverPoint = shownDriver?.let {
            LiveMapMath.screenPoint(it, viewport, width, height)
        }

        if (customerPoint != null && driverPoint != null) {
            paint.style = Paint.Style.STROKE
            paint.color = Color.rgb(2, 119, 189)
            paint.strokeWidth = 5f * density
            paint.pathEffect = DashPathEffect(
                floatArrayOf(14f * density, 10f * density), 0f
            )
            canvas.drawLine(
                driverPoint.x.toFloat(), driverPoint.y.toFloat(),
                customerPoint.x.toFloat(), customerPoint.y.toFloat(),
                paint
            )
            paint.pathEffect = null
        }

        if (customerPoint != null) {
            drawMarker(
                canvas,
                customerPoint.x.toFloat(),
                customerPoint.y.toFloat(),
                Color.rgb(46, 125, 50),
                "🏠",
                destinationLabel,
                pulsing = false
            )
        }
        if (driverPoint != null) {
            drawMarker(
                canvas,
                driverPoint.x.toFloat(),
                driverPoint.y.toFloat(),
                Color.rgb(1, 87, 155),
                "🚚",
                "المندوب",
                pulsing = true
            )
        }
    }

    private fun drawMarker(
        canvas: Canvas,
        x: Float,
        y: Float,
        color: Int,
        glyph: String,
        label: String,
        pulsing: Boolean
    ) {
        if (pulsing) {
            val pulse = (20f + 5f * sin(System.currentTimeMillis() / 280.0)).toFloat() *
                density
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(90, 41, 182, 246)
            canvas.drawCircle(x, y, pulse, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(x, y, 18f * density, paint)
        paint.style = Paint.Style.STROKE
        paint.color = Color.WHITE
        paint.strokeWidth = 4f * density
        canvas.drawCircle(x, y, 18f * density, paint)

        textPaint.textSize = 18f * density
        textPaint.color = Color.WHITE
        canvas.drawText(
            glyph, x,
            y - (textPaint.descent() + textPaint.ascent()) / 2f,
            textPaint
        )

        textPaint.textSize = 14f * density
        textPaint.isFakeBoldText = true
        val labelWidth = textPaint.measureText(label) + 20f * density
        val labelHeight = 27f * density
        val left = (x - labelWidth / 2f).coerceIn(
            6f * density,
            max(6f * density, width - labelWidth - 6f * density)
        )
        val top = max(6f * density, y - 58f * density)
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawRoundRect(
            RectF(left, top, left + labelWidth, top + labelHeight),
            13f * density, 13f * density, paint
        )
        textPaint.color = Color.WHITE
        canvas.drawText(
            label,
            left + labelWidth / 2f,
            top + labelHeight / 2f -
                (textPaint.descent() + textPaint.ascent()) / 2f,
            textPaint
        )
        textPaint.isFakeBoldText = false
    }

    private fun drawChrome(canvas: Canvas) {
        // شارة LIVE أو رسالة الانتظار فوق الخريطة نفسها
        val hasDriver = driver != null
        val badgeText = if (hasDriver) {
            "🔴 LIVE"
        } else {
            "بانتظار بدء مشاركة موقع المندوب…"
        }
        textPaint.textSize = 15f * density
        textPaint.isFakeBoldText = true
        val badgeWidth = min(
            width - 24f * density,
            textPaint.measureText(badgeText) + 28f * density
        )
        val badgeHeight = 38f * density
        val badgeLeft = width - badgeWidth - 12f * density
        paint.style = Paint.Style.FILL
        paint.color = if (hasDriver) {
            Color.rgb(198, 40, 40)
        } else {
            Color.argb(235, 1, 87, 155)
        }
        canvas.drawRoundRect(
            RectF(
                badgeLeft, 12f * density,
                badgeLeft + badgeWidth, 12f * density + badgeHeight
            ),
            19f * density, 19f * density, paint
        )
        textPaint.color = Color.WHITE
        canvas.drawText(
            badgeText,
            badgeLeft + badgeWidth / 2f,
            12f * density + badgeHeight / 2f -
                (textPaint.descent() + textPaint.ascent()) / 2f,
            textPaint
        )
        textPaint.isFakeBoldText = false

        // زرا التقريب
        drawZoomButton(canvas, "+", height - 132f * density)
        drawZoomButton(canvas, "−", height - 72f * density)

        // نسبة الخريطة
        val attr = "© OpenStreetMap"
        textPaint.textSize = 11f * density
        val attrWidth = textPaint.measureText(attr) + 14f * density
        paint.color = Color.argb(190, 255, 255, 255)
        canvas.drawRoundRect(
            RectF(
                width - attrWidth - 8f * density,
                height - 30f * density,
                width - 8f * density,
                height - 6f * density
            ),
            6f * density, 6f * density, paint
        )
        textPaint.color = Color.rgb(69, 90, 100)
        canvas.drawText(
            attr,
            width - attrWidth / 2f - 8f * density,
            height - 18f * density -
                (textPaint.descent() + textPaint.ascent()) / 2f,
            textPaint
        )
    }

    private fun drawZoomButton(canvas: Canvas, label: String, top: Float) {
        val size = 52f * density
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(
            14f * density + size / 2f,
            top + size / 2f,
            size / 2f,
            paint
        )
        textPaint.textSize = 26f * density
        textPaint.isFakeBoldText = true
        textPaint.color = Color.rgb(1, 87, 155)
        canvas.drawText(
            label,
            14f * density + size / 2f,
            top + size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f,
            textPaint
        )
        textPaint.isFakeBoldText = false
    }
}
