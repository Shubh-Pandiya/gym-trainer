package com.shubhpandiya.gymtrainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.annotation.SuppressLint
import android.view.View
import java.time.LocalDate

@SuppressLint("ViewConstructor") // Built in code only, never inflated from XML.
/** Training calendar: one column per week (oldest left), Monday at the top. */
class HeatmapView(context: Context, private val sets: Map<LocalDate, Int>, private val today: LocalDate,
    private val weeks: Int, private val empty: Int, private val accent: Int, private val outline: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val start = today.minusDays((today.dayOfWeek.value - 1).toLong()).minusWeeks((weeks - 1).toLong())

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width * 7 / weeks)
    }

    override fun onDraw(canvas: Canvas) {
        val cell = width.toFloat() / weeks
        val gap = cell * .14f
        for (week in 0 until weeks) for (day in 0 until 7) {
            val date = start.plusWeeks(week.toLong()).plusDays(day.toLong())
            if (date.isAfter(today)) continue
            val count = sets[date] ?: 0
            paint.style = Paint.Style.FILL
            paint.color = if (count == 0) empty else accent
            paint.alpha = when { count == 0 -> 255; count < 6 -> 110; count < 16 -> 180; else -> 255 }
            rect.set(week * cell + gap / 2, day * cell + gap / 2, (week + 1) * cell - gap / 2, (day + 1) * cell - gap / 2)
            canvas.drawRoundRect(rect, gap, gap, paint)
            if (date == today) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = gap / 2; paint.color = outline; paint.alpha = 255
                canvas.drawRoundRect(rect, gap, gap, paint)
            }
        }
    }
}

@SuppressLint("ViewConstructor") // Built in code only, never inflated from XML.
/** A simple line chart for body-log values over time. */
class LineChartView(context: Context, private val points: List<Pair<LocalDate, Double>>,
    private val line: Int, private val grid: Int, private val ink: Int) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, (width * .42f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (points.size < 2) return
        val density = resources.displayMetrics.density
        text.textSize = 11 * density * resources.configuration.fontScale.coerceAtMost(1.3f); text.color = ink
        val pad = text.textSize * 1.6f
        val left = pad * 1.9f
        val first = points.first().first.toEpochDay()
        val span = (points.last().first.toEpochDay() - first).coerceAtLeast(1)
        val min = points.minOf { it.second }
        val max = points.maxOf { it.second }
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        fun x(date: LocalDate) = left + (width - left - pad / 2) * (date.toEpochDay() - first).toFloat() / span
        fun y(value: Double) = pad / 2 + (height - pad * 1.5f) * (1 - ((value - min) / range).toFloat())
        stroke.color = grid; stroke.strokeWidth = density
        listOf(min, max).forEach { v ->
            canvas.drawLine(left, y(v), width.toFloat(), y(v), stroke)
            canvas.drawText(format(v), 0f, y(v) + text.textSize / 3, text)
        }
        path.reset()
        points.forEachIndexed { i, (d, v) -> if (i == 0) path.moveTo(x(d), y(v)) else path.lineTo(x(d), y(v)) }
        stroke.color = line; stroke.strokeWidth = 3 * density
        canvas.drawPath(path, stroke)
        fill.color = line
        points.forEach { (d, v) -> canvas.drawCircle(x(d), y(v), 3.5f * density, fill) }
        canvas.drawText(day(points.first().first), left, height - text.textSize / 3, text)
        val end = day(points.last().first)
        canvas.drawText(end, width - text.measureText(end), height - text.textSize / 3, text)
    }

    private val locale get() = resources.configuration.locales[0]
    private fun format(v: Double) = java.text.NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1; isGroupingUsed = false }.format(v)
    private fun day(d: LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", locale))
}
