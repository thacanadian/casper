package com.casper.ai.presence

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.casper.ai.core.CasperStatus
import kotlin.math.sin

class FloatingCoreOverlay(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: CoreView? = null

    fun show(status: CasperStatus, onTap: (() -> Unit)? = null) = show(status, "", onTap)

    fun show(status: CasperStatus, message: String, onTap: (() -> Unit)? = null) {
        if (!Settings.canDrawOverlays(context)) return
        val current = view
        if (current != null) {
            current.status = status
            current.message = message
            current.onTap = onTap
            current.invalidate()
            return
        }
        val core = CoreView(context).apply {
            this.status = status
            this.message = message
            this.onTap = onTap
        }
        val density = context.resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            (density * 348f).toInt(),
            (density * 146f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (density * 54f).toInt()
        }
        runCatching {
            windowManager.addView(core, params)
            view = core
        }
    }

    fun update(status: CasperStatus) = update(status, view?.message.orEmpty())

    fun update(status: CasperStatus, message: String) {
        view?.apply {
            this.status = status
            this.message = message
            invalidate()
        }
    }

    fun setTapAction(onTap: (() -> Unit)?) { view?.onTap = onTap }

    fun hide() {
        val current = view ?: return
        runCatching { windowManager.removeView(current) }
        view = null
    }

    private class CoreView(context: Context) : View(context) {
        var status: CasperStatus = CasperStatus.IDLE
        var message: String = ""
        var onTap: (() -> Unit)? = null

        private val density = resources.displayMetrics.density
        @Suppress("DEPRECATION")
        private val scaled = resources.displayMetrics.scaledDensity
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density * 1.4f
            strokeCap = Paint.Cap.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(241, 236, 255)
            textAlign = Paint.Align.LEFT
            textSize = scaled * 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(184, 199, 211)
            textAlign = Paint.Align.LEFT
            textSize = scaled * 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        private val tiny = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(156, 111, 255)
            textAlign = Paint.Align.LEFT
            textSize = scaled * 7.2f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        init {
            setOnClickListener { onTap?.invoke() }
            isClickable = true
            setBackgroundColor(Color.TRANSPARENT)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val h = height.toFloat()
            val coreX = h * 0.50f
            val cy = h * 0.50f
            val radius = h * 0.235f
            val textX = h * 0.93f
            val uptime = SystemClock.uptimeMillis()
            val cycleMs = when (status) {
                CasperStatus.EXECUTING -> 1150L
                CasperStatus.THINKING -> 1700L
                CasperStatus.LISTENING -> 2200L
                CasperStatus.SPEAKING -> 1900L
                CasperStatus.ERROR -> 900L
                CasperStatus.IDLE -> 5200L
            }
            val phase = (uptime % cycleMs) / cycleMs.toFloat()
            val wave = sin(phase * Math.PI.toFloat() * 2f)
            val pulse = when (status) {
                CasperStatus.LISTENING -> 0.94f + 0.10f * wave
                CasperStatus.THINKING -> 0.97f + 0.04f * wave
                CasperStatus.EXECUTING -> 0.93f + 0.13f * wave
                CasperStatus.SPEAKING -> 0.95f + 0.08f * wave
                CasperStatus.ERROR -> 0.91f + 0.14f * wave
                CasperStatus.IDLE -> 0.98f + 0.03f * wave
            }
            val accent = accentFor(status)

            // Dark glass capsule.
            fill.color = Color.argb(238, 4, 9, 16)
            canvas.drawRoundRect(density * 3f, density * 4f, width - density * 3f, height - density * 4f, density * 24f, density * 24f, fill)
            ring.color = Color.argb(80, 156, 111, 255)
            ring.strokeWidth = density
            canvas.drawRoundRect(density * 3f, density * 4f, width - density * 3f, height - density * 4f, density * 24f, density * 24f, ring)

            // Status telemetry. Thinking/executing orbit; listening/speaking breathe.
            val outerAlpha = when (status) {
                CasperStatus.IDLE -> 45
                CasperStatus.ERROR -> 135
                else -> 90
            }
            ring.color = Color.argb(outerAlpha, Color.red(accent), Color.green(accent), Color.blue(accent))
            ring.strokeWidth = density * 1.2f
            canvas.drawCircle(coreX, cy, radius * 1.36f * pulse, ring)
            ring.color = accent
            ring.strokeWidth = density * 1.9f
            canvas.drawCircle(coreX, cy, radius * pulse, ring)

            val rotation = phase * 360f
            ring.strokeWidth = density * 2.4f
            val sweep = when (status) {
                CasperStatus.THINKING -> 82f
                CasperStatus.EXECUTING -> 118f
                CasperStatus.ERROR -> 44f
                else -> 64f
            }
            canvas.drawArc(coreX - radius * 1.18f, cy - radius * 1.18f, coreX + radius * 1.18f, cy + radius * 1.18f, rotation, sweep, false, ring)
            ring.color = Color.rgb(156, 111, 255)
            canvas.drawArc(coreX - radius * 1.27f, cy - radius * 1.27f, coreX + radius * 1.27f, cy + radius * 1.27f, 195f - rotation * 0.72f, 34f, false, ring)

            if (status == CasperStatus.LISTENING || status == CasperStatus.SPEAKING) {
                drawVoiceTelemetry(canvas, coreX, cy, radius, phase, accent, status == CasperStatus.LISTENING)
            }

            // THE COMMANDER: purple open-C + clarity star. The star changes state color while the
            // C remains CASPER purple, so identity never disappears during execution.
            ring.color = Color.argb((60 + 18 * wave).toInt().coerceIn(35, 90), 156, 111, 255)
            ring.strokeWidth = radius * 0.36f
            canvas.drawArc(coreX - radius * 0.62f, cy - radius * 0.62f, coreX + radius * 0.62f, cy + radius * 0.62f, 43f, 274f, false, ring)
            ring.color = Color.rgb(241, 236, 255)
            ring.strokeWidth = radius * 0.18f
            canvas.drawArc(coreX - radius * 0.62f, cy - radius * 0.62f, coreX + radius * 0.62f, cy + radius * 0.62f, 43f, 274f, false, ring)

            val sx = coreX + radius * 0.21f
            val sy = cy
            val starPulse = when (status) {
                CasperStatus.EXECUTING, CasperStatus.ERROR -> 1.0f + 0.16f * wave
                else -> 1.0f + 0.08f * wave
            }
            val long = radius * 0.20f * starPulse
            val short = radius * 0.075f * starPulse
            val star = Path().apply {
                moveTo(sx, sy - long)
                lineTo(sx + short, sy - short)
                lineTo(sx + long, sy)
                lineTo(sx + short, sy + short)
                lineTo(sx, sy + long)
                lineTo(sx - short, sy + short)
                lineTo(sx - long, sy)
                lineTo(sx - short, sy - short)
                close()
            }
            fill.color = accent
            canvas.drawPath(star, fill)
            fill.color = Color.rgb(241, 236, 255)
            canvas.drawCircle(sx, sy, radius * 0.025f, fill)

            canvas.drawText("CASPER // ${status.name}", textX, h * 0.31f, title)
            val lines = wrap(message.ifBlank { defaultMessage(status) }, body, width - textX - density * 16f, maxLines = 3)
            lines.forEachIndexed { index, line -> canvas.drawText(line, textX, h * 0.49f + index * scaled * 13.5f, body) }
            tiny.color = accent
            val action = when (status) {
                CasperStatus.SPEAKING -> "TAP // INTERRUPT"
                CasperStatus.LISTENING -> "LIVE MIC // TAP TO OPEN"
                CasperStatus.THINKING -> "REASONING // CONTEXT ACTIVE"
                CasperStatus.EXECUTING -> "ACTION CHAIN // RUNNING"
                CasperStatus.ERROR -> "ATTENTION // TAP TO OPEN"
                CasperStatus.IDLE -> "PRESENCE // ONLINE"
            }
            canvas.drawText(action, textX, h * 0.84f, tiny)
            postInvalidateDelayed(33L)
        }

        private fun drawVoiceTelemetry(canvas: Canvas, cx: Float, cy: Float, radius: Float, phase: Float, accent: Int, listening: Boolean) {
            ring.color = Color.argb(if (listening) 190 else 125, Color.red(accent), Color.green(accent), Color.blue(accent))
            ring.strokeWidth = density * 1.25f
            val baseY = cy + radius * 1.53f
            val barSpacing = radius * 0.13f
            for (i in -4..4) {
                val local = sin((phase * 2f + i * 0.11f) * Math.PI.toFloat() * 2f)
                val magnitude = radius * (0.07f + 0.09f * kotlin.math.abs(local))
                val x = cx + i * barSpacing
                canvas.drawLine(x, baseY - magnitude, x, baseY + magnitude, ring)
            }
        }

        private fun accentFor(status: CasperStatus): Int = when (status) {
            CasperStatus.ERROR -> Color.rgb(255, 79, 163)
            CasperStatus.EXECUTING -> Color.rgb(255, 200, 87)
            CasperStatus.LISTENING -> Color.rgb(22, 224, 208)
            CasperStatus.THINKING -> Color.rgb(156, 111, 255)
            CasperStatus.SPEAKING -> Color.rgb(124, 160, 255)
            CasperStatus.IDLE -> Color.rgb(156, 111, 255)
        }

        private fun defaultMessage(status: CasperStatus): String = when (status) {
            CasperStatus.LISTENING -> "I'm listening."
            CasperStatus.THINKING -> "Reading the situation…"
            CasperStatus.EXECUTING -> "Handling it…"
            CasperStatus.SPEAKING -> "Responding…"
            CasperStatus.ERROR -> "Something needs attention."
            CasperStatus.IDLE -> "Presence online."
        }

        private fun wrap(value: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
            val clean = value.replace(Regex("\\s+"), " ").trim()
            if (clean.isBlank()) return emptyList()
            val words = clean.split(' ')
            val lines = mutableListOf<String>()
            var current = ""
            for (word in words) {
                val candidate = if (current.isBlank()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) current = candidate
                else {
                    if (current.isNotBlank()) lines += current
                    current = word
                    if (lines.size >= maxLines - 1) break
                }
            }
            if (current.isNotBlank() && lines.size < maxLines) lines += current
            if (lines.size == maxLines && words.size > lines.joinToString(" ").split(' ').size) {
                lines[lines.lastIndex] = lines.last().take(48).trimEnd() + "…"
            }
            return lines
        }
    }
}
