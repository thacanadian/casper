package com.casper.ai.presence

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.casper.ai.core.CasperStatus
import kotlin.math.min

class FloatingCoreOverlay(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: CoreView? = null

    fun show(status: CasperStatus, onTap: (() -> Unit)? = null) {
        if (!Settings.canDrawOverlays(context)) return
        val current = view
        if (current != null) {
            current.status = status
            current.onTap = onTap
            current.invalidate()
            return
        }
        val core = CoreView(context).apply {
            this.status = status
            this.onTap = onTap
        }
        val size = (context.resources.displayMetrics.density * 126f).toInt()
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (context.resources.displayMetrics.density * 72f).toInt()
        }
        runCatching {
            windowManager.addView(core, params)
            view = core
        }
    }

    fun update(status: CasperStatus) {
        view?.apply {
            this.status = status
            invalidate()
        }
    }

    fun hide() {
        val current = view ?: return
        runCatching { windowManager.removeView(current) }
        view = null
    }

    private class CoreView(context: Context) : View(context) {
        var status: CasperStatus = CasperStatus.IDLE
        var onTap: (() -> Unit)? = null

        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = resources.displayMetrics.density * 1.4f
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(211, 255, 250)
            textAlign = Paint.Align.CENTER
            textSize = resources.displayMetrics.scaledDensity * 8.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        init {
            setOnClickListener { onTap?.invoke() }
            isClickable = true
            setBackgroundColor(Color.TRANSPARENT)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = min(width, height) * 0.31f
            val seconds = (SystemClock.uptimeMillis() % 6000L) / 6000f
            val pulse = 0.94f + 0.08f * kotlin.math.sin(seconds * Math.PI.toFloat() * 2f)
            val accent = when (status) {
                CasperStatus.ERROR -> Color.rgb(255, 79, 163)
                CasperStatus.EXECUTING -> Color.rgb(255, 200, 87)
                else -> Color.rgb(22, 224, 208)
            }

            fill.color = Color.argb(205, 5, 12, 17)
            canvas.drawCircle(cx, cy, radius * 1.35f, fill)

            ring.color = Color.argb(80, 22, 224, 208)
            canvas.drawCircle(cx, cy, radius * 1.28f * pulse, ring)
            ring.color = accent
            ring.strokeWidth = resources.displayMetrics.density * 1.8f
            canvas.drawCircle(cx, cy, radius, ring)
            ring.strokeWidth = resources.displayMetrics.density * 1.0f
            ring.color = Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawCircle(cx, cy, radius * 0.72f, ring)

            val sweep = 72f
            ring.strokeWidth = resources.displayMetrics.density * 2.2f
            canvas.drawArc(cx - radius * 1.14f, cy - radius * 1.14f, cx + radius * 1.14f, cy + radius * 1.14f, seconds * 360f, sweep, false, ring)
            ring.color = Color.rgb(255, 79, 163)
            canvas.drawArc(cx - radius * 1.22f, cy - radius * 1.22f, cx + radius * 1.22f, cy + radius * 1.22f, 180f - seconds * 240f, 34f, false, ring)

            fill.color = Color.rgb(255, 79, 163)
            canvas.drawCircle(cx, cy, radius * 0.10f * pulse, fill)
            fill.color = Color.rgb(5, 12, 17)
            canvas.drawCircle(cx, cy, radius * 0.055f, fill)

            canvas.drawText(status.name, cx, cy + radius * 0.52f, text)
            postInvalidateDelayed(33L)
        }
    }
}
