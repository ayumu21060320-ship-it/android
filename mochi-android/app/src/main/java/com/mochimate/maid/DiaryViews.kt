package com.mochimate.maid

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View

/** 日記の紙: 角の丸い紙に、文字の行にそろえた罫線を引く */
class PaperDrawable(private val d: Float, private val top: Float, private val line: Float, private val radius: Float) : Drawable() {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFDF8.toInt() }
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF1E6DD.toInt(); strokeWidth = d }
    private val r = RectF()
    override fun draw(canvas: Canvas) {
        val b = bounds
        r.set(b)
        canvas.drawRoundRect(r, radius, radius, bg)
        var y = top + line
        while (y < b.bottom - 6 * d) { canvas.drawLine(b.left + 14 * d, y, b.right - 14 * d, y, rule); y += line }
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** シールの小さいグラフ(ドーナツ・横棒・折れ線) */
class StickerChart(context: Context, private val sticker: Diary.Sticker) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onMeasure(w: Int, h: Int) {
        val height = when (sticker) { is Diary.Sticker.Donut -> 46; is Diary.Sticker.Line -> 34; else -> 12 }
        setMeasuredDimension(MeasureSpec.getSize(w), (height * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        when (val s = sticker) {
            is Diary.Sticker.Donut -> {
                val size = height.toFloat()
                val sw = 7 * d
                r.set(sw / 2, sw / 2, size - sw / 2, size - sw / 2)
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                val total = s.slices.sumOf { it.second }.toFloat()
                if (total <= 0f) { p.color = 0xFFEDE6EA.toInt(); c.drawArc(r, 0f, 360f, false, p); return }
                var a = -90f
                s.slices.forEach { (col, v) ->
                    val sweep = 360f * v / total
                    p.color = col; c.drawArc(r, a, (sweep - 2f).coerceAtLeast(1f), false, p); a += sweep
                }
            }
            is Diary.Sticker.Bar -> {
                p.style = Paint.Style.FILL
                val h = height.toFloat()
                r.set(0f, 0f, width.toFloat(), h); p.color = (s.color and 0xFFFFFF) or 0x22000000
                c.drawRoundRect(r, h / 2, h / 2, p)
                r.set(0f, 0f, width * s.ratio.coerceIn(0.04f, 1f), h); p.color = s.color
                c.drawRoundRect(r, h / 2, h / 2, p)
            }
            is Diary.Sticker.Line -> {
                val pts = s.points
                if (pts.isEmpty()) return
                val lo = pts.min(); val hi = pts.max()
                val span = (hi - lo).takeIf { it > 0.01 } ?: 1.0
                val pad = 4 * d
                fun x(i: Int) = if (pts.size == 1) width / 2f else pad + (width - 2 * pad) * i / (pts.size - 1)
                fun y(v: Double) = (pad + (height - 2 * pad) * (1 - (v - lo) / span)).toFloat()
                p.color = 0xFFEE7FAC.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.strokeCap = Paint.Cap.ROUND
                for (i in 1 until pts.size) c.drawLine(x(i - 1), y(pts[i - 1]), x(i), y(pts[i]), p)
                p.style = Paint.Style.FILL
                c.drawCircle(x(pts.size - 1), y(pts.last()), 3.5f * d, p)
            }
            is Diary.Sticker.Faces -> {}
        }
    }
}

/** 日記のタイムスケジュールの帯: 色だけ(ねてた=紺・おでかけ=オレンジ・予定=ピンクの丸)と目盛り */
class TimelineView(context: Context, private val t: Diary.Timeline) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val sleepC = 0xFF2F4A7A.toInt(); private val outC = 0xFFF6A47E.toInt(); private val planC = 0xFFE8708A.toInt()

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (40 * d).toInt())

    override fun onDraw(c: Canvas) {
        val left = 0f; val right = width.toFloat(); val w = right - left
        fun x(min: Int) = left + w * (min.coerceIn(0, 1440) / 1440f)
        val top = 2 * d; val barH = 16 * d
        p.style = Paint.Style.FILL
        p.color = 0xFFF3ECE9.toInt(); r.set(left, top, right, top + barH); c.drawRoundRect(r, barH / 2, barH / 2, p)
        c.save(); c.clipPath(android.graphics.Path().apply { addRoundRect(r, barH / 2, barH / 2, android.graphics.Path.Direction.CW) })
        t.wake?.let { p.color = sleepC; c.drawRect(x(t.sleptFrom ?: 0), top, x(it), top + barH, p) }
        if (t.leave != null && t.back != null) { p.color = outC; c.drawRect(x(t.leave), top, x(t.back), top + barH, p) }
        t.sleepAt?.let { p.color = sleepC; c.drawRect(x(it), top, right, top + barH, p) }
        c.restore()
        t.plans.forEach { (_, m) ->
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(x(m).coerceIn(left + 6 * d, right - 6 * d), top + barH / 2, 5.5f * d, p)
            p.color = planC; c.drawCircle(x(m).coerceIn(left + 6 * d, right - 6 * d), top + barH / 2, 4f * d, p)
        }
        p.textSize = 12 * d; p.color = 0xFF7D7280.toInt()
        listOf(0 to "0時", 360 to "6時", 720 to "12時", 1080 to "18時", 1440 to "24時").forEach { (m, s) ->
            p.textAlign = when (m) { 0 -> Paint.Align.LEFT; 1440 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
            c.drawText(s, x(m), top + barH + 16 * d, p)
        }
        p.textAlign = Paint.Align.LEFT
    }
}
