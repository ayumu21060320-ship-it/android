package com.mochimate.maid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 体重のグラフ。折れ線(下を薄く塗る)・目標のライン・このペースで進んだ時の予測(点線)。
 * 記録が少ない時は、最初の記録から左につめて表示。期間より長くたまったら、左右にスワイプして過去を見られる(最初は最新)。
 */
class WeightChartView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * d; color = Color.parseColor("#E0566E"); strokeJoin = Paint.Join.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E0566E") }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EFE3E7"); strokeWidth = 1f * d }
    private val goal = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F2B84B"); strokeWidth = 2f * d }
    private val pred = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; color = Color.parseColor("#E0566E")
        pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#857A8C"); textSize = 11 * d }
    private val labelC = Paint(label).apply { textAlign = Paint.Align.CENTER }
    private val today = Paint(labelC).apply { color = Color.parseColor("#E0566E"); isFakeBoldText = true }
    private val hint = Paint(label).apply { textAlign = Paint.Align.RIGHT; textSize = 11 * d }
    private val goalLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D9982C"); textSize = 11 * d; isFakeBoldText = true
    }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#857A8C"); textSize = 14 * d; textAlign = Paint.Align.CENTER
    }

    private var points: List<Pair<LocalDate, Double>> = emptyList()
    private var target: Double? = null
    private var predictDate: LocalDate? = null
    private var days = 30

    // 横の位置(日。epochDay)。viewStart から window 日ぶんを見せる
    private var dataStart = 0f
    private var dataEnd = 0f
    private var window = 30f
    private var viewStart = 0f
    // 縦の範囲(スワイプで急に変わらないよう、なめらかに近づける)
    private var curLo = Double.NaN
    private var curHi = Double.NaN
    private val scrollable get() = dataEnd - dataStart > window

    /** @param days 1画面に何日分を見せるか(0 なら全部を1画面に) */
    fun set(points: List<Pair<LocalDate, Double>>, target: Double?, predictDate: LocalDate?, days: Int) {
        this.points = points
        this.target = target
        this.predictDate = predictDate
        this.days = days
        val now = LocalDate.now().toEpochDay().toFloat()
        dataStart = points.firstOrNull()?.first?.toEpochDay()?.toFloat() ?: now
        dataEnd = max(now, points.lastOrNull()?.first?.toEpochDay()?.toFloat() ?: now)
        // 予測の日が近ければ、そこまで見られるようにする
        predictDate?.toEpochDay()?.toFloat()?.let { p -> if (p > dataEnd && p - dataEnd <= max(days, 30)) dataEnd = p }
        window = if (days > 0) (days - 1).toFloat() else max(6f, dataEnd - dataStart)
        if (window < 6f) window = 6f
        // 最初は最新が見えるように(短い時は最初の記録から左づめ)
        viewStart = if (scrollable) dataEnd - window else dataStart
        scroller.forceFinished(true)
        curLo = Double.NaN; curHi = Double.NaN
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize((300 * d).toInt(), widthMeasureSpec),
            resolveSize((200 * d).toInt(), heightMeasureSpec),
        )
    }

    // ---------- スワイプ ----------
    private val plotLeft get() = 34 * d
    private val plotRight get() = width - 10 * d
    private val pad get() = 10 * d // 点が端で切れないように
    private fun pxPerDay() = (plotRight - plotLeft - 2 * pad) / window

    private val scroller = OverScroller(context)
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { scroller.forceFinished(true); return scrollable }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (abs(dx) > abs(dy)) parent?.requestDisallowInterceptTouchEvent(true)
            moveTo(viewStart + dx / pxPerDay())
            return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (abs(vx) < abs(vy)) return false
            val k = 100f // 1日 = 100 単位
            scroller.fling((viewStart * k).toInt(), 0, (-vx / pxPerDay() * k).toInt(), 0,
                (dataStart * k).toInt(), ((dataEnd - window) * k).toInt(), 0, 0)
            postInvalidateOnAnimation()
            return true
        }
    })

    private fun moveTo(v: Float) {
        viewStart = v.coerceIn(dataStart, max(dataStart, dataEnd - window))
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!scrollable) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
            parent?.requestDisallowInterceptTouchEvent(false)
        return gestures.onTouchEvent(event) || super.onTouchEvent(event)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) { moveTo(scroller.currX / 100f); postInvalidateOnAnimation() }
    }

    // ---------- 描く ----------
    override fun onDraw(canvas: Canvas) {
        val left = plotLeft
        val right = plotRight
        val top = 12 * d
        val bottom = height - 22 * d

        if (points.isEmpty()) {
            canvas.drawText("体重を記録すると、ここにグラフが出ます", width / 2f, height / 2f, empty)
            return
        }
        val viewEnd = viewStart + window
        fun x(day: Float) = left + pad + (day - viewStart) * pxPerDay()
        fun x(date: LocalDate) = x(date.toEpochDay().toFloat())

        // 縦の範囲: 見えている記録(と目標)が入るように、少し余白をとる
        val visible = points.filter { it.first.toEpochDay() in (viewStart - 1).toLong()..(viewEnd + 1).toLong() }.ifEmpty { points }
        var lo = visible.minOf { it.second }
        var hi = visible.maxOf { it.second }
        target?.let { lo = min(lo, it); hi = max(hi, it) }
        lo = floor(lo - 0.5); hi = ceil(hi + 0.5)
        if (hi - lo < 2) { hi += 1; lo -= 1 }
        if (curLo.isNaN()) { curLo = lo; curHi = hi } else {
            curLo += (lo - curLo) * 0.2; curHi += (hi - curHi) * 0.2
            if (abs(curLo - lo) < 0.01 && abs(curHi - hi) < 0.01) { curLo = lo; curHi = hi } else postInvalidateOnAnimation()
        }
        lo = curLo; hi = curHi
        fun y(kg: Double) = bottom - ((kg - lo) / (hi - lo)).toFloat() * (bottom - top)

        // 横の目盛り(kg)
        // 数字どうしが 32dp 以上はなれるように、きりのいい間隔(1・2・5・10…kg)をえらぶ
        val rows = ((bottom - top) / (32 * d)).coerceAtLeast(2f)
        val step = listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0).firstOrNull { (hi - lo) / it <= rows } ?: 100.0
        var v = ceil(lo / step) * step
        while (v <= hi + 1e-6) {
            val yy = y(v)
            canvas.drawLine(left, yy, right, yy, grid)
            canvas.drawText(if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(v), 2 * d, yy + 4 * d, label)
            v += step
        }

        // 日付の目盛り(期間に合わせた間隔)
        canvas.save()
        canvas.clipRect(left, 0f, right, height.toFloat())
        val now = LocalDate.now()
        var t = LocalDate.ofEpochDay(floor(viewStart).toLong() - 1)
        val endDay = LocalDate.ofEpochDay(ceil(viewEnd).toLong() + 1)
        while (t <= endDay) {
            val tick = when {
                window <= 8 -> true
                window <= 31 -> t.dayOfWeek == java.time.DayOfWeek.MONDAY
                window <= 92 -> t.dayOfMonth == 1 || t.dayOfMonth == 15
                else -> t.dayOfMonth == 1 && (window <= 200 || t.monthValue % 2 == 1)
            }
            if (tick) {
                val xx = x(t)
                canvas.drawLine(xx, top, xx, bottom, grid)
                val txt = when {
                    t == now -> "今日"
                    window > 92 -> if (t.monthValue == 1) "${t.year % 100}年1月" else "${t.monthValue}月"
                    else -> "${t.monthValue}/${t.dayOfMonth}"
                }
                canvas.drawText(txt, xx, height - 6 * d, if (t == now) today else labelC)
            }
            t = t.plusDays(1)
        }

        // 目標
        target?.let {
            val yy = y(it)
            canvas.drawLine(left, yy, right, yy, goal)
        }

        // 折れ線と、その下の塗り
        val path = Path()
        points.forEachIndexed { i, (date, kg) -> if (i == 0) path.moveTo(x(date), y(kg)) else path.lineTo(x(date), y(kg)) }
        val area = Path(path).apply {
            lineTo(x(points.last().first), bottom)
            lineTo(x(points.first().first), bottom)
            close()
        }
        fill.shader = LinearGradient(0f, top, 0f, bottom, Color.parseColor("#66F49AAE"), Color.parseColor("#05F49AAE"), Shader.TileMode.CLAMP)
        canvas.drawPath(area, fill)
        canvas.drawPath(path, line)
        val shownCount = points.count { it.first.toEpochDay() >= viewStart - 1 && it.first.toEpochDay() <= viewEnd + 1 }
        if (shownCount <= 60) points.forEach { (date, kg) -> canvas.drawCircle(x(date), y(kg), 3 * d, dot) }

        // 予測の点線: 最後の記録 → 目標に届く日
        val tg = target
        val p = predictDate
        if (p != null && tg != null && p > points.last().first && p.toEpochDay() <= dataEnd) {
            canvas.drawLine(x(points.last().first), y(points.last().second), x(p), y(tg), pred)
            canvas.drawCircle(x(p), y(tg), 5 * d, goal)
        }
        canvas.restore()

        target?.let { canvas.drawText("目標 ${it}kg", left + 4 * d, y(it) - 4 * d, goalLabel) }
        // スワイプできることを伝える
        if (scrollable) {
            val atEnd = viewStart >= dataEnd - window - 0.5f
            canvas.drawText(if (atEnd) "‹ スワイプで過去へ" else "‹ スワイプで移動 ›", right - 2 * d, top + 10 * d, hint)
        }
    }
}
