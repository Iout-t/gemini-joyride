// Cursor flight, trail and frame adapted from OpenSky (MIT, (c) 2026 Abhishek and OpenSky contributors)
package com.example.geminijoyride

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.animation.LinearInterpolator
import android.widget.*
import kotlin.math.*

class Overlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val d = service.resources.displayMetrics.density
    private val sky = Color.parseColor("#5CA0FF")
    private var canvasView: CursorView? = null
    private var bar: LinearLayout? = null
    private var status: TextView? = null

    private fun params(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
    )

    fun show() = main.post {
        if (canvasView != null) return@post
        val view = CursorView(service)
        wm.addView(view, params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS })
        canvasView = view

        val statusText = TextView(service).apply {
            setTextColor(Color.WHITE)
            maxLines = 1
            text = "Connecting\u2026"
        }
        val stop = TextView(service).apply {
            setText("Stop")
            setTextColor(sky)
            setPadding((16 * d).toInt(), (8 * d).toInt(), 0, (8 * d).toInt())
            setOnClickListener { service.stopService(Intent(service, ScreenCaptureService::class.java)) }
        }
        val row = LinearLayout(service).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding((20 * d).toInt(), (6 * d).toInt(), (20 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F01C1C1E"))
                cornerRadius = 28 * d
                setStroke(d.toInt(), sky)
            }
            addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))
            addView(stop)
        }
        wm.addView(row, params((300 * d).toInt(), -2, 0).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (64 * d).toInt()
        })
        bar = row
        status = statusText
    }

    fun hide() = main.post {
        canvasView?.let { wm.removeView(it) }
        bar?.let { wm.removeView(it) }
        canvasView = null
        bar = null
    }

    private val restore = Runnable { barTouchable(true) }

    private fun barTouchable(on: Boolean) {
        val view = bar ?: return
        val p = view.layoutParams as WindowManager.LayoutParams
        p.flags = if (on) p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        wm.updateViewLayout(view, p)
    }

    // Lets one gesture through the bar, then runs it
    fun passThrough(gestureMs: Long, action: () -> Unit) = main.post {
        main.removeCallbacks(restore)
        barTouchable(false)
        main.postDelayed(action, 100)
        main.postDelayed(restore, gestureMs + 300)
    }

    fun status(value: String) = main.post { status?.text = value }
    fun caption(value: String) = main.post { canvasView?.caption(value) }
    fun flyTo(x: Float, y: Float) = main.post { canvasView?.flyTo(x, y) }
    fun drag(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) = main.post { canvasView?.drag(x1, y1, x2, y2, ms) }

    private inner class CursorView(context: Context) : View(context) {
        private var cx = -1f
        private var cy = -1f
        private var tilt = 0f
        private var label = ""
        private val trail = ArrayDeque<PointF>()
        private var anim: ValueAnimator? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val clearLabel = Runnable { label = ""; invalidate() }
        private val arrow = Path().apply {
            moveTo(0f, 0f); lineTo(0f, 26 * d); lineTo(7 * d, 20 * d)
            lineTo(12 * d, 31 * d); lineTo(17 * d, 29 * d); lineTo(12 * d, 18 * d)
            lineTo(21 * d, 18 * d); close()
        }

        fun caption(value: String) {
            label = value.takeLast(34)
            removeCallbacks(clearLabel)
            postDelayed(clearLabel, 4000)
            invalidate()
        }

        private fun run(ms: Long, step: (Float) -> Unit) {
            anim?.cancel()
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = ms
                interpolator = LinearInterpolator()
                addUpdateListener {
                    step(it.animatedValue as Float)
                    trail.addLast(PointF(cx, cy))
                    if (trail.size > 8 || it.animatedFraction == 1f) trail.removeFirst()
                    if (it.animatedFraction == 1f) { trail.clear(); tilt = 0f }
                    invalidate()
                }
                start()
            }
        }

        fun flyTo(x: Float, y: Float) {
            if (cx < 0) { cx = width / 2f; cy = height / 2f }
            val fx = cx
            val fy = cy
            val distance = hypot(x - fx, y - fy)
            val ox = (fx + x) / 2
            val oy = (fy + y) / 2 - min(distance * 0.16f, 110 * d) * 2
            val lean = ((x - fx) / d / 12).coerceIn(-22f, 22f)
            run((distance / d / 1.6f).toLong().coerceIn(160, 420)) { raw ->
                val t = 1 - (1 - raw).pow(3)
                cx = (1 - t).pow(2) * fx + 2 * (1 - t) * t * ox + t * t * x
                cy = (1 - t).pow(2) * fy + 2 * (1 - t) * t * oy + t * t * y
                tilt = lean * sin(PI.toFloat() * t)
            }
        }

        fun drag(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
            cx = x1
            cy = y1
            run(ms.coerceAtLeast(250)) { t ->
                cx = x1 + (x2 - x1) * t
                cy = y1 + (y2 - y1) * t
            }
        }

        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4 * d
            paint.color = sky
            paint.alpha = 150
            canvas.drawRoundRect(2 * d, 2 * d, width - 2 * d, height - 2 * d, 24 * d, 24 * d, paint)
            if (cx < 0) return
            paint.style = Paint.Style.FILL
            trail.forEachIndexed { i, p ->
                paint.alpha = 128 * (i + 1) / (trail.size + 1)
                canvas.drawCircle(p.x, p.y, 4.5f * d, paint)
            }
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(tilt)
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = Color.WHITE
            canvas.drawPath(arrow, paint.apply { strokeWidth = 4 * d })
            paint.style = Paint.Style.FILL
            paint.color = sky
            canvas.drawPath(arrow, paint)
            canvas.restore()
            if (label.isEmpty()) return
            paint.textSize = 14 * d
            val w = paint.measureText(label) + 20 * d
            val left = (if (cx + 26 * d + w > width) cx - w - 8 * d else cx + 26 * d).coerceAtLeast(0f)
            val top = (cy + 8 * d).coerceAtMost(height - 30 * d)
            canvas.drawRoundRect(left, top, left + w, top + 28 * d, 14 * d, 14 * d, paint)
            paint.color = Color.WHITE
            canvas.drawText(label, left + 10 * d, top + 19 * d, paint)
        }
    }
}
