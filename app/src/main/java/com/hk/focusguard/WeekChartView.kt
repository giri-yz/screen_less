package com.hk.focusguard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Simple 7-day bar chart of total screen time; the last bar is today. */
class WeekChartView(ctx: Context) : View(ctx) {
    var values: LongArray = LongArray(7)
        set(v) {
            field = v
            invalidate()
        }

    private val density = ctx.resources.displayMetrics.density
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11 * ctx.resources.displayMetrics.scaledDensity
    }
    private val rect = RectF()
    private val dayFmt = SimpleDateFormat("EEE", Locale.getDefault())

    private fun px(v: Int): Float = v * density

    private fun short(ms: Long): String {
        val m = ms / 60_000L
        return if (m < 60) "${m}m" else String.format(Locale.US, "%.1fh", m / 60.0)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val n = values.size
        if (n == 0) return
        val max = (values.maxOrNull() ?: 0L).coerceAtLeast(60_000L)
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = px(20)
        val topPad = px(18)
        val usable = h - labelH - topPad
        val slot = w / n
        val barW = slot * 0.5f
        for (i in 0 until n) {
            val daysAgo = n - 1 - i
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
            val label = if (daysAgo == 0) "Today" else dayFmt.format(cal.time)
            val cx = slot * i + slot / 2
            val bh = (values[i].toFloat() / max) * usable
            rect.set(cx - barW / 2, h - labelH - bh, cx + barW / 2, h - labelH)
            barPaint.color = if (daysAgo == 0) ACCENT else BAR
            canvas.drawRoundRect(rect, px(4), px(4), barPaint)
            textPaint.color = MUTED
            canvas.drawText(label, cx, h - px(4), textPaint)
            if (values[i] > 0) {
                textPaint.color = Color.WHITE
                canvas.drawText(short(values[i]), cx, h - labelH - bh - px(4), textPaint)
            }
        }
    }
}
