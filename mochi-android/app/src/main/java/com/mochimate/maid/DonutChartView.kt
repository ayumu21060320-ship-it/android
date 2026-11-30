package com.mochimate.maid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * 円グラフ(ドーナツ)。区切りに2pxのすき間、真ん中に合計。色は項目ごとに決まった色(順位では変えない)。
 * 名前と金額は、グラフの下の凡例(文字の色はふつうの文字色)で見せる。
 */
class DonutChartView(context: Context) : View(context) {

    data class Slice(val label: String, val value: Int, val color: Int)

    private var slices: List<Slice> = emptyList()
    private var centerTop = ""
    private var centerBig = ""
    private val d = resources.displayMetrics.density
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFF1E9EC.toInt() }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = context.getColor(R.color.ink_sub) }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = context.getColor(R.color.ink); typeface = Typeface.DEFAULT_BOLD }
    private val rect = RectF()

    fun set(slices: List<Slice>, centerTop: String, centerBig: String) {
        this.slices = slices.filter { it.value > 0 }
        this.centerTop = centerTop
        this.centerBig = centerBig
        contentDescription = "$centerTop $centerBig、" + this.slices.joinToString("、") { "${it.label} ${it.value}" }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val size = minOf(w, (220 * d).toInt())
        setMeasuredDimension(w, size)
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val stroke = size * 0.16f
        val r = size / 2 - stroke / 2 - d
        val cx = width / 2f
        val cy = height / 2f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        arc.strokeWidth = stroke
        track.strokeWidth = stroke
        canvas.drawOval(rect, track)
        val total = slices.sumOf { it.value }.toFloat()
        if (total > 0) {
            // 区切りのすき間(2px)を角度にする。1つだけの時はすき間なし
            val gap = if (slices.size > 1) Math.toDegrees((2 * d / r).toDouble()).toFloat() else 0f
            var start = -90f
            for (s in slices) {
                val sweep = 360f * s.value / total
                arc.color = s.color
                if (sweep - gap > 0.3f) canvas.drawArc(rect, start + gap / 2, sweep - gap, false, arc)
                start += sweep
            }
        }
        small.textSize = 13 * d
        big.textSize = (if (centerBig.length > 9) 20 else 24) * d
        canvas.drawText(centerTop, cx, cy - 6 * d, small)
        canvas.drawText(centerBig, cx, cy + 22 * d, big)
    }
}
