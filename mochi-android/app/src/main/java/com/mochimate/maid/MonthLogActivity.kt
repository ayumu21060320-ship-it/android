package com.mochimate.maid

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Date

/**
 * 食事・体重・体調の「くわしく見る」。今月のまとめと、カレンダーで日ごとの記録。
 * 記録をつける・直すのは、右上のボタンから今までの画面で。
 */
class MonthLogActivity : MochiActivity() {

    private lateinit var col: LinearLayout
    private var kind = FOOD
    private var month: YearMonth = YearMonth.now()
    private var selected: LocalDate? = null
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        kind = intent?.getStringExtra(EXTRA_KIND) ?: FOOD
        title = when (kind) { WEIGHT -> "⚖️ 体重の記録"; MOOD -> "🙂 体調・気分の記録"; else -> "🍚 食事の記録" }
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(4), px(16), px(24)) }
        setContentView(ScrollView(this).apply { addView(col) })
        topAction(if (kind == MOOD) "つける" else "記録する") {
            when (kind) {
                WEIGHT -> startActivity(Intent(this, WeightActivity::class.java))
                MOOD -> ConditionStore.dialog(this) { render() }
                else -> startActivity(Intent(this, CalorieActivity::class.java))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    /** 1日ぶんの見せ方 */
    private class Day(val cell: String, val cell2: String = "", val level: Float = 0f, val warn: Boolean = false, val has: Boolean = false)

    private fun render() {
        col.removeAllViews()
        val today = LocalDate.now()
        if (selected == null || YearMonth.from(selected) != month) selected = if (month == YearMonth.now()) today else null

        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nav.addView(navBtn("‹") { month = month.minusMonths(1); render() })
        nav.addView(text("${month.year}年${month.monthValue}月", 20f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        val canNext = month < YearMonth.now()
        nav.addView(navBtn("›") { if (canNext) { month = month.plusMonths(1); render() } }.apply { alpha = if (canNext) 1f else 0.3f })
        col.addView(nav)

        val days = (1..month.lengthOfMonth()).map { month.atDay(it) }.filter { !it.isAfter(today) }
        when (kind) {
            WEIGHT -> weight(days)
            MOOD -> mood(days)
            else -> food(days)
        }
    }

    // ---------- 食事 ----------

    private fun food(days: List<LocalDate>) {
        val st = CalorieStore(this)
        val z = ZoneId.systemDefault()
        val byDay = days.associateWith { st.entries(Date.from(it.atStartOfDay(z).toInstant())) }
        val kcal = byDay.mapValues { it.value.sumOf { e -> e.kcal } }
        val logged = kcal.filter { it.value > 0 }
        val goal = st.goal

        val sum = card()
        sum.addView(text("1日平均", 13f, sub = true))
        sum.addView(text(if (logged.isEmpty()) "−" else "${"%,d".format(logged.values.sum() / logged.size)}kcal", 32f, bold = true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10), 0, 0) }
        row.addView(stat("目標", "${"%,d".format(goal)}kcal"), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(stat("記録した日", "${logged.size}日"), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(stat("目標をこえた日", "${logged.count { it.value > goal }}日"), LinearLayout.LayoutParams(0, -2, 1f))
        sum.addView(row)

        calendar("日付をタップすると、その日に食べたものが見られます", 0xFFF47230.toInt()) { day ->
            val k = kcal[day] ?: 0
            if (k <= 0) Day(" ") else Day(short(k), level = (k.toFloat() / goal).coerceIn(0f, 1f), warn = k > goal, has = true)
        }.let { c ->
            selected?.let { day ->
                val list = byDay[day].orEmpty()
                c.addView(text(dayTitle(day) + if (list.isEmpty()) "　記録なし" else "　${"%,d".format(kcal[day] ?: 0)}kcal", 15f, bold = true).apply { setPadding(0, px(12), 0, px(2)) })
                list.forEach { e -> c.addView(line("${e.meal.emoji} ${e.name}", "${e.kcal}kcal")) }
            }
        }
    }

    // ---------- 体重 ----------

    private fun weight(days: List<LocalDate>) {
        val st = WeightStore(this)
        val all = st.all()
        val inMonth = all.filter { YearMonth.from(it.first) == month }
        val byDay = inMonth.toMap()

        val sum = card()
        val last = inMonth.lastOrNull()
        sum.addView(text("この月の最後の記録", 13f, sub = true))
        sum.addView(text(last?.let { "%.1fkg".format(it.second) } ?: "−", 32f, bold = true))
        // 先月の最後の記録(なければこの月の最初)とくらべる
        val base = all.lastOrNull { it.first < month.atDay(1) } ?: inMonth.firstOrNull()
        if (last != null && base != null && base != last) {
            val diff = last.second - base.second
            sum.addView(text("${if (base.first < month.atDay(1)) "先月の終わり" else "月のはじめ"}より ${sign(diff)}kg", 13f, bold = true,
                color = if (diff > 0) 0xFFD85A30.toInt() else 0xFF1D9E75.toInt()))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10), 0, 0) }
        row.addView(stat("いちばん軽い", inMonth.minOfOrNull { it.second }?.let { "%.1fkg".format(it) } ?: "−"), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(stat("いちばん重い", inMonth.maxOfOrNull { it.second }?.let { "%.1fkg".format(it) } ?: "−"), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(stat("はかった日", "${inMonth.size}日"), LinearLayout.LayoutParams(0, -2, 1f))
        sum.addView(row)
        if (inMonth.size >= 2) {
            sum.addView(WeightChartView(this).apply { set(inMonth, st.target, null, month.lengthOfMonth()) },
                LinearLayout.LayoutParams(-1, px(200)).apply { topMargin = px(10) })
        }

        calendar("日付をタップすると、その日の体重が見られます", 0xFFEE7FAC.toInt()) { day ->
            byDay[day]?.let { Day("%.1f".format(it), level = 0.35f, has = true) } ?: Day(" ")
        }.let { c ->
            selected?.let { day ->
                val v = byDay[day]
                c.addView(text(dayTitle(day) + if (v == null) "　記録なし" else "　%.1fkg".format(v), 15f, bold = true).apply { setPadding(0, px(12), 0, px(2)) })
                if (v != null) all.lastOrNull { it.first < day }?.let { prev ->
                    c.addView(line("前の記録（${prev.first.monthValue}/${prev.first.dayOfMonth}）より", "${sign(v - prev.second)}kg"))
                }
            }
        }
    }

    // ---------- 体調・気分 ----------

    private fun mood(days: List<LocalDate>) {
        val st = ConditionStore(this)
        val byDay = days.associateWith { st.get(it) }.filter { it.value.body != null || it.value.mood != null }

        val sum = card()
        sum.addView(text("この月の平均", 13f, sub = true))
        val bodies = byDay.values.mapNotNull { it.body }
        val moods = byDay.values.mapNotNull { it.mood }
        fun avgFace(v: List<Int>) = if (v.isEmpty()) "−" else ConditionStore.face(Math.round(v.average()).toInt())
        sum.addView(text("体 ${avgFace(bodies)}　気分 ${avgFace(moods)}", 26f, bold = true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10), 0, 0) }
        row.addView(stat("つけた日", "${byDay.size}日"), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(stat("体の調子が悪い日", "${bodies.count { it <= 2 }}日"), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(stat("気分が落ちた日", "${moods.count { it <= 2 }}日"), LinearLayout.LayoutParams(0, -2, 1f))
        sum.addView(row)

        calendar("上が体の調子、下が気分です。日付をタップすると見られます", 0xFFF2A600.toInt()) { day ->
            byDay[day]?.let { Day(ConditionStore.face(it.body), ConditionStore.face(it.mood), has = true) } ?: Day(" ")
        }.let { c ->
            selected?.let { day ->
                val v = byDay[day]
                c.addView(text(dayTitle(day) + if (v == null) "　記録なし" else "", 15f, bold = true).apply { setPadding(0, px(12), 0, px(2)) })
                if (v != null) { c.addView(line("体の調子", ConditionStore.face(v.body))); c.addView(line("気分", ConditionStore.face(v.mood))) }
            }
        }
    }

    // ---------- カレンダー(共通) ----------

    private fun calendar(hint: String, color: Int, dayOf: (LocalDate) -> Day): LinearLayout {
        val today = LocalDate.now()
        val c = card()
        c.addView(text("カレンダー", 17f, bold = true))
        c.addView(text(hint, 12f, sub = true).apply { setPadding(0, px(2), 0, px(6)) })
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        "日月火水木金土".forEachIndexed { i, ch ->
            head.addView(text(ch.toString(), 12f, sub = true, color = when (i) { 0 -> 0xFFD85A30.toInt(); 6 -> 0xFF257DE0.toInt(); else -> null }).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        c.addView(head)
        val lead = month.atDay(1).dayOfWeek.value % 7
        val cells = (0 until lead).map { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until 7) {
                val day = week.getOrNull(i)
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, px(4), 0, px(4))
                }
                if (day != null) {
                    val future = day.isAfter(today)
                    val v = if (future) Day(" ") else dayOf(day)
                    val base = if (v.warn) 0xFFD85A30.toInt() else color
                    val alpha = if (v.has) (255 * (0.12f + 0.4f * v.level)).toInt().coerceIn(0, 255) else 0
                    cell.background = GradientDrawable().apply {
                        cornerRadius = px(10).toFloat()
                        setColor((alpha shl 24) or (base and 0xFFFFFF))
                        if (day == selected) setStroke(px(2), getColor(R.color.accent))
                    }
                    cell.addView(text("${day.dayOfMonth}", 13f, bold = day == today,
                        color = if (future) 0xFFC9C0C6.toInt() else null).apply { gravity = Gravity.CENTER })
                    cell.addView(text(v.cell, 10f).apply { gravity = Gravity.CENTER; maxLines = 1 })
                    if (v.cell2.isNotEmpty()) cell.addView(text(v.cell2, 10f).apply { gravity = Gravity.CENTER; maxLines = 1 })
                    if (!future) cell.setOnClickListener { selected = day; render() }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, px(if (kind == MOOD) 62 else 54), 1f).apply { setMargins(px(2), px(2), px(2), px(2)) })
            }
            c.addView(row)
        }
        return c
    }

    // ---------- 部品 ----------

    private fun dayTitle(day: LocalDate) = "${day.monthValue}月${day.dayOfMonth}日（${"日月火水木金土"[day.dayOfWeek.value % 7]}）"
    private fun sign(v: Double) = (if (v > 0) "+" else if (v < 0) "−" else "±") + "%.1f".format(kotlin.math.abs(v))
    private fun short(v: Int) = if (v >= 1000) "%.1fk".format(v / 1000.0) else "$v"

    private fun line(left: String, right: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(6), 0, 0)
        addView(text(left, 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(text(right, 14f, bold = true))
    }

    private fun stat(label: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(label, 12f, sub = true))
        addView(text(value, 16f, bold = true))
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding(px(16), px(14), px(16), px(16))
        }
        col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
        return c
    }

    private fun navBtn(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 26f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.accent))
        setPadding(px(16), px(4), px(16), px(4))
        setOnClickListener { onClick() }
    }

    private fun text(t: String, size: Float, bold: Boolean = false, sub: Boolean = false, color: Int? = null) = TextView(this).apply {
        text = t; textSize = size
        setTextColor(color ?: getColor(if (sub) R.color.ink_sub else R.color.ink))
        if (bold) paint.isFakeBoldText = true
    }

    companion object {
        const val EXTRA_KIND = "kind"
        const val FOOD = "food"
        const val WEIGHT = "weight"
        const val MOOD = "mood"

        fun open(c: Context, kind: String) =
            c.startActivity(Intent(c, MonthLogActivity::class.java).putExtra(EXTRA_KIND, kind))
    }
}
