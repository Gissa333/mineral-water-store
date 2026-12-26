package com.waqas.waterstore.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import kotlin.math.max
import kotlin.math.min

// © 2026 وقاص عباس جاويش التوم — جميع الحقوق محفوظة.

/**
 * صورة مكبّرة بملء الشاشة: تبدأ ملائمة للشاشة دون تشويه،
 * وتُقرّب وتُصغّر بالأصابع، وتُسحب عند التقريب، والنقر
 * المزدوج يبدّل بين الحجم الملائم والتقريب.
 */
class ZoomImageView(context: Context) : ImageView(context) {

    private val matrix = Matrix()
    private var scale = 1f
    private var baseScale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val target = (scale * detector.scaleFactor).coerceIn(1f, 5f)
                val factor = target / scale
                scale = target
                matrix.postScale(factor, factor, detector.focusX, detector.focusY)
                clampTranslation()
                imageMatrix = matrix
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (scale > 1.05f) resetZoom() else {
                    val factor = 2.5f / scale
                    scale = 2.5f
                    matrix.postScale(factor, factor, e.x, e.y)
                    clampTranslation()
                    imageMatrix = matrix
                }
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
        setBackgroundColor(0xFF000000.toInt())
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        post { resetZoom() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetZoom()
    }

    /** يلائم الصورة للشاشة كاملة بنسبة أبعادها الأصلية دون تمديد. */
    fun resetZoom() {
        val d = drawable ?: return
        if (width == 0 || height == 0 || d.intrinsicWidth <= 0) return
        baseScale = min(
            width.toFloat() / d.intrinsicWidth,
            height.toFloat() / d.intrinsicHeight
        )
        scale = 1f
        val dx = (width - d.intrinsicWidth * baseScale) / 2f
        val dy = (height - d.intrinsicHeight * baseScale) / 2f
        matrix.reset()
        matrix.postScale(baseScale, baseScale)
        matrix.postTranslate(dx, dy)
        imageMatrix = matrix
    }

    private fun clampTranslation() {
        val d = drawable ?: return
        val values = FloatArray(9)
        matrix.getValues(values)
        val scaledW = d.intrinsicWidth * values[Matrix.MSCALE_X]
        val scaledH = d.intrinsicHeight * values[Matrix.MSCALE_Y]
        var dx = 0f
        var dy = 0f
        val tx = values[Matrix.MTRANS_X]
        val ty = values[Matrix.MTRANS_Y]
        dx = when {
            scaledW <= width -> (width - scaledW) / 2f - tx
            tx > 0f -> -tx
            tx < width - scaledW -> (width - scaledW) - tx
            else -> 0f
        }
        dy = when {
            scaledH <= height -> (height - scaledH) / 2f - ty
            ty > 0f -> -ty
            ty < height - scaledH -> (height - scaledH) - ty
            else -> 0f
        }
        if (dx != 0f || dy != 0f) matrix.postTranslate(dx, dy)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x; lastY = event.y; dragging = scale > 1.05f
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging && event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    matrix.postTranslate(event.x - lastX, event.y - lastY)
                    clampTranslation()
                    imageMatrix = matrix
                }
                lastX = event.x; lastY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        parent?.requestDisallowInterceptTouchEvent(scale > 1.05f)
        return true
    }
}
