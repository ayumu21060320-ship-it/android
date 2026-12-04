package com.mochimate.maid

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Date
import java.util.concurrent.Executors

/**
 * リリの手帳の「今月」の部分: 今月のまとめと、カレンダー(日付をタップでその日の中身)。
 * 記録ごとに中身を作る。スマホ時間・睡眠のように読むのに時間がかかるものもあるので、裏で読んでから出す。
 */
object NotebookMonth {

    const val MONEY = "money"; const val FOOD = "food"; const val WEIGHT = "weight"; const val MOOD = "mood"
    const val SLEEP = "sleep"; const val SCREEN = "screen"; const val GARBAGE = "garbage"; const val SCHEDULE = "schedule"; const val FOCUS = "focus"

    /** カレンダーの1マス */
    class Cell(val top: String = "", val bottom: String = "", val level: Float = 0f, val warn: Boolean = false) {
        val has get() = top.isNotBlank() || bottom.isNotBlank()
    }

    /** 1か月ぶんの中身(裏で作る。View は作らない) */
    class Data(
        val title: String,
        val big: String,
        val note: String? = null,
        val stats: List<Pair<String, String>> = emptyList(),
        /** グラフ(画面に出す時に作る) */
        val chart: ((Context) -> View)? = null,
        val chartHeightDp: Int = -2,
        val cells: Map<LocalDate, Cell> = emptyMap(),
        /** その日の中身(左・右) */
        val detail: Map<LocalDate, List<Pair<String, String>>> = emptyMap(),
        /** 先の日もタップできる(予定・ゴミ出し) */
        val future: Boolean = false,
        val hint: String = "日付をタップすると、その日の記録が見られます",
    )

    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** 状態(手帳を作り直しても、見ていた月と日をおぼえておく) */
    private val months = HashMap<String, YearMonth>()
    private val selected = HashMap<String, LocalDate>()

    fun build(a: Activity, parent: LinearLayout, kind: String, color: Int) {
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        parent.addView(box, LinearLayout.LayoutParams(-1, -2))
        render(a, box, kind, color)
    }

    private fun render(a: Activity, box: LinearLayout, kind: String, color: Int) {
        val month = months[kind] ?: YearMonth.now()
        val u = Ui(a)
        box.removeAllViews()
        box.addView(View(a).apply { setBackgroundColor(0x1A000000) }, LinearLayout.LayoutParams(-1, u.px(1)).apply { setMargins(0, u.px(16), 0, u.px(4)) })
        // 月の切り替え
        val nav = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val canNext = month < YearMonth.now().plusMonths(if (kind == SCHEDULE || kind == GARBAGE) 2 else 0)
        nav.addView(u.nav("‹") { months[kind] = month.minusMonths(1); render(a, box, kind, color) })
        nav.addView(u.text("${month.year}年${month.monthValue}月", 17f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        nav.addView(u.nav("›") { if (canNext) { months[kind] = month.plusMonths(1); render(a, box, kind, color) } }.apply { alpha = if (canNext) 1f else 0.3f })
        box.addView(nav)
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        box.addView(body)
        body.addView(u.text("読み込んでいます…", 13f, sub = true).apply { setPadding(0, u.px(8), 0, u.px(8)) })
        val ctx = a.applicationContext
        pool.execute {
            val data = runCatching { load(ctx, kind, month) }.getOrNull()
            main.post {
                if (a.isFinishing || box.parent == null || months[kind] ?: YearMonth.now() != month) return@post
                body.removeAllViews()
                if (data == null) { body.addView(u.text("読み込めませんでした", 13f, sub = true)); return@post }
                show(a, body, data, kind, month, color)
            }
        }
    }

    private fun show(a: Activity, body: LinearLayout, data: Data, kind: String, month: YearMonth, color: Int) {
        val u = Ui(a)
        // まとめ
        body.addView(u.text(data.title, 13f, sub = true).apply { setPadding(0, u.px(4), 0, 0) })
        body.addView(u.text(data.big, 26f, bold = true))
        data.note?.let { body.addView(u.text(it, 13f, bold = true, color = 0xFF857A8C.toInt())) }
        data.stats.chunked(3).forEach { row ->
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, u.px(8), 0, 0) }
            row.forEach { (k, v) ->
                r.addView(LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(u.text(k, 12f, sub = true))
                    addView(u.text(v, 15f, bold = true))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(3 - row.size) { r.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f)) }
            body.addView(r)
        }
        data.chart?.let { body.addView(it(a), LinearLayout.LayoutParams(-1, if (data.chartHeightDp > 0) u.px(data.chartHeightDp) else -2).apply { topMargin = u.px(10) }) }

        // カレンダー
        val today = LocalDate.now()
        var sel = selected[kind]?.takeIf { YearMonth.from(it) == month } ?: if (month == YearMonth.now()) today else null
        body.addView(u.text(data.hint, 12f, sub = true).apply { setPadding(0, u.px(14), 0, u.px(4)) })
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        "日月火水木金土".forEachIndexed { i, ch ->
            head.addView(u.text(ch.toString(), 12f, sub = true, color = when (i) { 0 -> 0xFFD85A30.toInt(); 6 -> 0xFF257DE0.toInt(); else -> null }).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        body.addView(head)
        val grid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        body.addView(grid)
        val detail = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        body.addView(detail)

        fun drawDetail() {
            detail.removeAllViews()
            val day = sel ?: return
            val lines = data.detail[day].orEmpty()
            val w = "日月火水木金土"[day.dayOfWeek.value % 7]
            detail.addView(u.text("${day.monthValue}月${day.dayOfMonth}日（$w）" + if (lines.isEmpty()) "　記録なし" else "", 15f, bold = true).apply { setPadding(0, u.px(12), 0, u.px(2)) })
            lines.forEach { (l, r) ->
                detail.addView(LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, u.px(6), 0, 0)
                    addView(u.text(l, 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(u.text(r, 14f, bold = true).apply { setPadding(u.px(8), 0, 0, 0) })
                })
            }
        }

        fun drawGrid() {
            grid.removeAllViews()
            val lead = month.atDay(1).dayOfWeek.value % 7
            val days = (0 until lead).map { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
            val twoLines = data.cells.values.any { it.bottom.isNotBlank() }
            days.chunked(7).forEach { week ->
                val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                for (i in 0 until 7) {
                    val day = week.getOrNull(i)
                    val cell = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, u.px(4), 0, u.px(4)) }
                    if (day != null) {
                        val future = day.isAfter(today)
                        val v = data.cells[day] ?: Cell()
                        val base = if (v.warn) 0xFFD85A30.toInt() else color
                        val alpha = if (v.has) (255 * (0.12f + 0.45f * v.level.coerceIn(0f, 1f))).toInt() else 0
                        cell.background = GradientDrawable().apply {
                            cornerRadius = u.px(10).toFloat()
                            setColor((alpha shl 24) or (base and 0xFFFFFF))
                            if (day == sel) setStroke(u.px(2), a.getColor(R.color.accent))
                        }
                        cell.addView(u.text("${day.dayOfMonth}", 13f, bold = day == today, color = if (future && !data.future) 0xFFC9C0C6.toInt() else null).apply { gravity = Gravity.CENTER })
                        cell.addView(u.text(v.top.ifBlank { " " }, 10f).apply { gravity = Gravity.CENTER; maxLines = 1 })
                        if (twoLines) cell.addView(u.text(v.bottom.ifBlank { " " }, 10f).apply { gravity = Gravity.CENTER; maxLines = 1 })
                        if (!future || data.future) cell.setOnClickListener { sel = day; selected[kind] = day; drawGrid(); drawDetail() }
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, u.px(if (twoLines) 62 else 52), 1f).apply { setMargins(u.px(2), u.px(2), u.px(2), u.px(2)) })
                }
                grid.addView(row)
            }
        }
        drawGrid()
        drawDetail()
    }

    // ---------- 記録ごとの中身 ----------

    private val z get() = ZoneId.systemDefault()
    private fun dateOf(t: Long) = Instant.ofEpochMilli(t).atZone(z).toLocalDate()
    private fun hhmm(t: Long) = Instant.ofEpochMilli(t).atZone(z).toLocalTime().let { "%d:%02d".format(it.hour, it.minute) }
    private fun shortYen(v: Int) = if (v >= 10000) "%.1f万".format(v / 10000.0).replace(".0万", "万") else "%,d".format(v)
    private fun sign(v: Double) = (if (v > 0) "+" else if (v < 0) "−" else "±") + "%.1f".format(kotlin.math.abs(v))
    private fun pastDays(m: YearMonth): List<LocalDate> = (1..m.lengthOfMonth()).map { m.atDay(it) }.filter { !it.isAfter(LocalDate.now()) }
    private fun hours(min: Int) = if (min >= 60) "%.1fh".format(min / 60.0) else "${min}m"

    fun load(c: Context, kind: String, m: YearMonth): Data = when (kind) {
        MONEY -> money(c, m)
        FOOD -> food(c, m)
        WEIGHT -> weight(c, m)
        MOOD -> mood(c, m)
        SLEEP -> sleep(c, m)
        SCREEN -> screen(c, m)
        GARBAGE -> garbage(c, m)
        SCHEDULE -> schedule(c, m)
        else -> focus(c, m)
    }

    private fun money(c: Context, m: YearMonth): Data {
        val st = MoneyStore(c)
        val r = st.report(m)
        val prev = st.report(m.minusMonths(1))
        val entries = st.entriesOf(m)
        val byDay = entries.groupBy { dateOf(it.time) }
        val spent = byDay.mapValues { (_, v) -> v.filter { !it.income }.sumOf { it.amount } }
        val max = spent.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val days = if (m == YearMonth.now()) LocalDate.now().dayOfMonth else m.lengthOfMonth()
        val cats = r.byCategory
        return Data(
            "${m.monthValue}月に使ったお金", MoneyStore.yen(r.expense),
            note = prev.expense.takeIf { it > 0 }?.let { val d = r.expense - it; if (d > 0) "先月より ${MoneyStore.yen(d)} 多い" else "先月より ${MoneyStore.yen(-d)} 少ない" },
            stats = listOf("収入" to "+" + MoneyStore.yen(r.income), "1日あたり" to MoneyStore.yen(if (days > 0) r.expense / days else 0)) +
                (if (m == YearMonth.now()) listOf("予算の残り" to st.monthlyBudget.let { b -> if (b >= r.expense) MoneyStore.yen(b - r.expense) else "−" + MoneyStore.yen(r.expense - b) }) else emptyList()),
            chart = if (cats.isEmpty()) null else { ctx ->
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(DonutChartView(ctx).apply { set(cats.map { (n, v) -> DonutChartView.Slice(n, v, MoneyStore.cat(n).color) }, "使ったお金", MoneyStore.yen(r.expense)) })
                    val u = Ui(ctx)
                    cats.forEach { (n, v) ->
                        addView(LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, u.px(6), 0, 0)
                            addView(View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MoneyStore.cat(n).color) } },
                                LinearLayout.LayoutParams(u.px(12), u.px(12)).apply { marginEnd = u.px(10) })
                            addView(u.text(n, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                            addView(u.text(MoneyStore.yen(v), 14f, bold = true))
                        })
                    }
                }
            },
            cells = spent.filter { it.value > 0 }.mapValues { (_, v) -> Cell(shortYen(v), level = v.toFloat() / max) },
            detail = byDay.mapValues { (_, l) -> l.sortedBy { it.time }.map { "${hhmm(it.time)}　${it.memo.ifBlank { it.category }}" to (if (it.income) "+" else "") + MoneyStore.yen(it.amount) } },
            hint = "日付をタップすると、その日の明細が見られます（色がこい日ほど多く使った日）",
        )
    }

    private fun food(c: Context, m: YearMonth): Data {
        val st = CalorieStore(c)
        val byDay = pastDays(m).associateWith { st.entries(Date.from(it.atStartOfDay(z).toInstant())) }.filter { it.value.isNotEmpty() }
        val kcal = byDay.mapValues { it.value.sumOf { e -> e.kcal } }
        val goal = st.goal
        return Data(
            "${m.monthValue}月の1日平均", if (kcal.isEmpty()) "−" else "${"%,d".format(kcal.values.sum() / kcal.size)}kcal",
            stats = listOf("目標" to "${"%,d".format(goal)}kcal", "記録した日" to "${kcal.size}日", "目標をこえた日" to "${kcal.count { it.value > goal }}日"),
            cells = kcal.mapValues { (_, k) -> Cell(if (k >= 1000) "%.1fk".format(k / 1000.0) else "$k", level = k.toFloat() / goal, warn = k > goal) },
            detail = byDay.mapValues { (_, l) -> l.map { "${it.meal.emoji} ${it.name}" to "${it.kcal}kcal" } },
            hint = "日付をタップすると、その日に食べたものが見られます（オレンジは目標をこえた日）",
        )
    }

    private fun weight(c: Context, m: YearMonth): Data {
        val st = WeightStore(c)
        val all = st.all()
        val inMonth = all.filter { YearMonth.from(it.first) == m }
        val last = inMonth.lastOrNull()
        val base = all.lastOrNull { it.first < m.atDay(1) } ?: inMonth.firstOrNull()
        val target = st.target
        return Data(
            "${m.monthValue}月の最後の記録", last?.let { "%.1fkg".format(it.second) } ?: "−",
            note = if (last != null && base != null && base != last) "${if (base.first < m.atDay(1)) "先月の終わり" else "月のはじめ"}より ${sign(last.second - base.second)}kg" else null,
            stats = listOf("いちばん軽い" to (inMonth.minOfOrNull { it.second }?.let { "%.1fkg".format(it) } ?: "−"),
                "いちばん重い" to (inMonth.maxOfOrNull { it.second }?.let { "%.1fkg".format(it) } ?: "−"), "はかった日" to "${inMonth.size}日"),
            chart = if (inMonth.isEmpty()) null else { ctx -> WeightChartView(ctx).apply { set(inMonth, target, null, m.lengthOfMonth()) } },
            chartHeightDp = 200,
            cells = inMonth.associate { it.first to Cell("%.1f".format(it.second), level = 0.4f) },
            detail = inMonth.associate { (d, v) ->
                d to listOfNotNull("体重" to "%.1fkg".format(v), all.lastOrNull { it.first < d }?.let { p -> "前の記録（${p.first.monthValue}/${p.first.dayOfMonth}）より" to "${sign(v - p.second)}kg" })
            },
        )
    }

    private fun mood(c: Context, m: YearMonth): Data {
        val st = ConditionStore(c)
        val byDay = pastDays(m).associateWith { st.get(it) }.filter { it.value.body != null || it.value.mood != null }
        val bodies = byDay.values.mapNotNull { it.body }
        val moods = byDay.values.mapNotNull { it.mood }
        fun avg(v: List<Int>) = if (v.isEmpty()) "−" else ConditionStore.face(Math.round(v.average()).toInt())
        return Data(
            "${m.monthValue}月の平均", "体 ${avg(bodies)}　気分 ${avg(moods)}",
            stats = listOf("つけた日" to "${byDay.size}日", "体の調子が悪い日" to "${bodies.count { it <= 2 }}日", "気分が落ちた日" to "${moods.count { it <= 2 }}日"),
            cells = byDay.mapValues { (_, v) -> Cell(ConditionStore.face(v.body), ConditionStore.face(v.mood), level = 0.3f) },
            detail = byDay.mapValues { (_, v) -> listOf("体の調子" to ConditionStore.face(v.body), "気分" to ConditionStore.face(v.mood)) },
            hint = "上が体の調子、下が気分。日付をタップすると見られます",
        )
    }

    private fun sleep(c: Context, m: YearMonth): Data {
        val back = java.time.temporal.ChronoUnit.DAYS.between(m.atDay(1).minusDays(1), LocalDate.now()).toInt() + 1
        val h = if (back in 1..62) Routine.history(c, back) else emptyMap()
        val byDay = pastDays(m).associateWith { d ->
            val t = h[d]
            val slept = h[d.minusDays(1)]?.sleep
            val mins = if (t?.wake != null && slept != null) ((t.wake - slept) + 1440) % 1440 else null
            Triple(slept, t, mins)
        }.filter { it.value.second != null || it.value.first != null }
        val mins = byDay.values.mapNotNull { it.third }
        return Data(
            "${m.monthValue}月の平均睡眠", if (mins.isEmpty()) "−" else FocusStore.hm(mins.average().toInt()),
            stats = listOf("いちばん長い" to (mins.maxOrNull()?.let { FocusStore.hm(it) } ?: "−"), "いちばん短い" to (mins.minOrNull()?.let { FocusStore.hm(it) } ?: "−"),
                "6時間未満の日" to "${mins.count { it < 360 }}日"),
            cells = byDay.mapValues { (_, v) -> v.third?.let { Cell(hours(it), level = it / 600f, warn = it < 360) } ?: Cell() },
            detail = byDay.mapValues { (_, v) ->
                listOf("🌙 前の夜に寝た" to Routine.hhmm(v.first), "☀️ 起きた" to Routine.hhmm(v.second?.wake), "🚪 家を出た" to Routine.hhmm(v.second?.leave),
                    "🏠 帰ってきた" to Routine.hhmm(v.second?.back)) + listOfNotNull(v.third?.let { "睡眠" to FocusStore.hm(it) })
            },
            hint = "日付をタップすると、その日の流れが見られます（オレンジは6時間未満）",
        )
    }

    private fun screen(c: Context, m: YearMonth): Data {
        if (!ScreenTime.granted(c)) return Data("スマホ時間", "許可がまだです", hint = "「使用状況へのアクセス」を許可すると、日ごとに見られます")
        val byDay = pastDays(m).associateWith { ScreenTime.on(c, it) }.filter { it.value.isNotEmpty() }
        val total = byDay.mapValues { it.value.sumOf { p -> p.second } }
        val max = total.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        return Data(
            "${m.monthValue}月の1日平均", if (total.isEmpty()) "−" else ScreenTime.hm(total.values.sum() / total.size),
            stats = listOf("いちばん長い日" to (total.values.maxOrNull()?.let { ScreenTime.hm(it) } ?: "−"), "合計" to ScreenTime.hm(total.values.sum())),
            cells = total.mapValues { (_, ms) -> Cell(hours((ms / 60_000L).toInt()), level = ms.toFloat() / max) },
            detail = byDay.mapValues { (_, l) -> l.take(5).map { ScreenTime.label(c, it.first) to ScreenTime.hm(it.second) } },
            hint = "日付をタップすると、その日よく使ったアプリが見られます",
        )
    }

    private fun garbage(c: Context, m: YearMonth): Data {
        val g = GarbageStore(c)
        val all = (1..m.lengthOfMonth()).map { m.atDay(it) }.associateWith { g.on(it) }.filter { it.value.isNotEmpty() }
        return Data(
            "${m.monthValue}月のゴミの日", "${all.size}日",
            stats = all.values.flatten().groupBy { it.name }.map { (n, l) -> n to "${l.size}回" }.take(6),
            cells = all.mapValues { (_, r) -> Cell(r.joinToString("") { it.emoji }, level = 0.3f) },
            detail = all.mapValues { (_, r) -> r.map { "${it.emoji} ${it.name}" to "" } },
            future = true,
            hint = "日付をタップすると、その日に出すゴミが見られます",
        )
    }

    private fun schedule(c: Context, m: YearMonth): Data {
        val plans = ScheduleStore(c).all().filter { YearMonth.from(it.date) == m }
        val byDay = plans.groupBy { it.date }
        return Data(
            "${m.monthValue}月の予定", "${plans.size}件",
            stats = listOf("これから" to "${plans.count { !it.date.isBefore(LocalDate.now()) }}件"),
            cells = byDay.mapValues { (_, l) -> Cell(if (l.size == 1) "●" else "●${l.size}", level = 0.3f + 0.15f * l.size) },
            detail = byDay.mapValues { (_, l) -> l.sortedBy { it.time ?: java.time.LocalTime.MIN }.map { it.title to it.timeText() } },
            future = true,
            hint = "日付をタップすると、その日の予定が見られます",
        )
    }

    private fun focus(c: Context, m: YearMonth): Data {
        val st = FocusStore(c)
        val list = st.all().filter { YearMonth.from(it.date) == m }
        val byDay = list.groupBy { it.date }
        val mins = byDay.mapValues { (_, l) -> l.sumOf { it.minutes } }
        val max = mins.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        return Data(
            "${m.monthValue}月に集中した時間", FocusStore.hm(mins.values.sum()),
            stats = listOf("使った日" to "${mins.size}日", "1日平均" to (if (mins.isEmpty()) "−" else FocusStore.hm(mins.values.sum() / mins.size)), "回数" to "${list.size}回"),
            cells = mins.mapValues { (_, v) -> Cell(hours(v), level = v.toFloat() / max) },
            detail = byDay.mapValues { (_, l) -> l.sortedBy { it.end }.map { "${hhmm(it.end)}　${it.label.ifBlank { "集中" }}" to FocusStore.hm(it.minutes) } },
        )
    }

    // ---------- 部品 ----------

    private class Ui(val c: Context) {
        val d = c.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        fun text(t: String, size: Float, bold: Boolean = false, sub: Boolean = false, color: Int? = null) = TextView(c).apply {
            text = t; textSize = size
            setTextColor(color ?: c.getColor(if (sub) R.color.ink_sub else R.color.ink))
            if (bold) paint.isFakeBoldText = true
        }
        fun nav(t: String, onClick: () -> Unit) = TextView(c).apply {
            text = t; textSize = 24f; gravity = Gravity.CENTER; setTextColor(c.getColor(R.color.accent))
            setPadding(px(16), 0, px(16), 0)
            setOnClickListener { onClick() }
        }
    }

}
