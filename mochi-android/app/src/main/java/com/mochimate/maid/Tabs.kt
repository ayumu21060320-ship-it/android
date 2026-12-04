package com.mochimate.maid

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

/** タブの画面づくりで使う小さな部品 */
open class TabUi(protected val a: Activity) {
    protected val d = a.resources.displayMetrics.density
    protected fun px(v: Int) = (v * d).toInt()
    protected val ink get() = a.getColor(R.color.ink)
    protected val sub get() = a.getColor(R.color.ink_sub)

    /** スクロールする縦並び(下は呼び鈴とかぶらないように余白) */
    protected fun page(): Pair<ScrollView, LinearLayout> {
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(2), px(16), px(104))
        }
        val sv = ScrollView(a).apply { addView(col); isFillViewport = true }
        return sv to col
    }

    protected fun card(parent: LinearLayout, onClick: (() -> Unit)? = null, bg: Int = R.drawable.card_bg, top: Int = 12): LinearLayout {
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(bg)
            setPadding(px(16), px(14), px(16), px(14))
            onClick?.let { f -> setOnClickListener { f() } }
        }
        parent.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(top) })
        return c
    }

    /** カードの見出し(左にタイトル、右に「○○ ›」) */
    protected fun header(parent: LinearLayout, title: String, link: String? = null): LinearLayout {
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(text(title, 16f, ink, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        link?.let { r.addView(text(it, 18f, a.getColor(R.color.accent), bold = true)) }
        parent.addView(r)
        return r
    }

    protected fun text(t: String, size: Float, color: Int = ink, bold: Boolean = false) = TextView(a).apply {
        text = t; textSize = size; setTextColor(color); if (bold) paint.isFakeBoldText = true
    }

    /** 「62.4 kg」のように、数字を大きく単位を小さく */
    protected fun big(value: String, unit: String, color: Int = ink) = TextView(a).apply {
        val s = android.text.SpannableString("$value $unit")
        s.setSpan(android.text.style.RelativeSizeSpan(0.5f), value.length, s.length, 0)
        text = s; textSize = 30f; setTextColor(color); paint.isFakeBoldText = true
    }

    protected fun bar(ratio: Double, color: String) = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progress = (ratio * 1000).toInt().coerceIn(0, 1000)
        progressDrawable = a.getDrawable(R.drawable.progress_kcal)?.mutate()
        progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(color))
    }

    protected fun open(cls: Class<*>) = a.startActivity(Intent(a, cls))
}

// ======================== 🏠 ホーム ========================

class HomeTab(a: Activity, private val goSettings: () -> Unit) : TabUi(a) {
    val view: View
    private val col: LinearLayout
    private val prefs = Prefs(a)

    init {
        val (sv, c) = page()
        view = sv
        col = c
    }

    fun refresh() {
        MoneyStore(a).applyFixed() // 固定費の日が来ていたら家計簿に入れておく
        col.removeAllViews()
        // リリと会話 → お願い → 気づき → リリの手帳(道具はここにしまう)
        hero()
        requests()
        todaySummary()
        highlight()
        menu()
        col.addView(text("お世話することを変える", 13f, sub).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(18), 0, px(8))
            setOnClickListener { goSettings() }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------- やわらかい部品 ----------

    /** 押すと、ふにっとへこむ */
    private fun View.pressable(): View {
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
        return this
    }

    private fun round(color: Int, radiusDp: Int) = android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius = px(radiusDp).toFloat() }
    private fun circle(color: Int) = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(color) }
    /** 色を薄くする(アイコンの丸の背景) */
    private fun tint(color: Int, alpha: Int = 0x26) = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun iconCircle(icon: Int, color: Int, sizeDp: Int, iconDp: Int): View =
        android.widget.FrameLayout(a).apply {
            background = circle(tint(color))
            addView(android.widget.ImageView(a).apply { setImageResource(icon); setColorFilter(color) },
                android.widget.FrameLayout.LayoutParams(px(iconDp), px(iconDp), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(px(sizeDp), px(sizeDp))
        }

    // ---------- リリの気づき(ひとつだけ大きく) ----------

    /** リリの今日のまとめ: 1日の終わり(23時〜朝)だけ出す。食べた量と使ったお金を大きく、リリのひと言 */
    private fun todaySummary() {
        if (!prefs.careCalorie && !prefs.careMoney) return
        if (!DaySummary.showing()) return
        val s = DaySummary.build(a)
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(Color.WHITE, 22)
            setPadding(px(16), px(14), px(16), px(14))
        }
        c.addView(text("リリの今日のまとめ", 13f, sub, bold = true))
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(8), 0, 0) }
        fun tile(icon: Int, color: Int, label: String, line: String, onClick: () -> Unit) = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(tint(color, 0x1A), 18)
            setPadding(px(12), px(10), px(12), px(12))
            setOnClickListener { onClick() }
            pressable()
            val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(android.widget.ImageView(a).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(px(18), px(18)).apply { marginEnd = px(6) })
            head.addView(text(label, 12f, sub, bold = true))
            addView(head)
            val body = line.substringAfter("　")
            addView(text(body.substringBefore("（").substringBefore(" / "), 22f, ink, bold = true).apply { setPadding(0, px(6), 0, 0); maxLines = 1 })
            addView(text(body.substringAfter(" / ", "").let { if (it.isNotEmpty()) "目標 $it" else body.substringAfter("（", "").removeSuffix("）") }, 12f, sub).apply { maxLines = 2 })
        }
        s.kcalLine?.let { row.addView(tile(R.drawable.ic_ms_rice_bowl_fill, 0xFFF47230.toInt(), "食べた量", it) { open(CalorieActivity::class.java) }, LinearLayout.LayoutParams(0, -2, 1f)) }
        s.moneyLine?.let { row.addView(tile(R.drawable.ic_ms_account_balance_wallet_fill, 0xFF257DE0.toInt(), "使ったお金", it) { open(MoneyActivity::class.java) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { if (s.kcalLine != null) marginStart = px(10) }) }
        c.addView(row)
        c.addView(text(s.comment, 14f, ink).apply { setPadding(px(2), px(10), 0, 0); setLineSpacing(0f, 1.15f) })
        col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
    }

    private fun highlight() {
        val found = Insights.find(a, prefs.masterName).firstOrNull()
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(0xFFFFF1D6.toInt(), 22)
            setPadding(px(16), px(14), px(16), px(14))
            setOnClickListener { open(InsightsActivity::class.java) }
            pressable()
        }
        c.addView(iconCircle(R.drawable.ic_ms_lightbulb_fill, 0xFFE59A00.toInt(), 40, 22))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), 0, 0, 0) }
        if (found != null) {
            t.addView(text("リリの気づき", 12f, sub, bold = true))
            t.addView(text(found.line, 14f, ink).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, px(2), 0, 0) })
        } else {
            val best = Insights.progress(a).maxByOrNull { it.days }?.days ?: 0
            t.addView(text("リリの気づき", 12f, sub, bold = true))
            t.addView(text(if (best >= Insights.ENOUGH_DAYS) "${prefs.masterName}のクセ、さがしてます…" else "${prefs.masterName}の毎日を観察中です（あと${Insights.ENOUGH_DAYS - best}日くらい）", 14f, ink).apply { setPadding(0, px(2), 0, 0) })
        }
        c.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
    }

    // ---------- リリの手帳(アイコンを横に並べて、えらんだ記録の中身を下にそのまま出す) ----------

    private data class Menu(val icon: Int, val color: Int, val label: String, val onOpen: () -> Unit, val build: (LinearLayout) -> Unit)

    private fun dayText(d: java.time.LocalDate): String {
        val today = java.time.LocalDate.now()
        return when (d) {
            today -> "今日"; today.plusDays(1) -> "明日"; today.minusDays(1) -> "きのう"
            else -> "${d.monthValue}/${d.dayOfMonth}(${d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.JAPAN)})"
        }
    }

    /** 手帳の中の1行(左に名前、右に値) */
    private fun nbRow(p: LinearLayout, left: String, right: String, big: Boolean = false, dot: Int? = null) {
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(if (big) 9 else 6), 0, px(if (big) 3 else 0)) }
        dot?.let { c -> r.addView(View(a).apply { background = circle(c) }, LinearLayout.LayoutParams(px(12), px(12)).apply { marginEnd = px(10) }) }
        r.addView(text(left, if (big) 16f else 14f, ink).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(text(right, if (big) 20f else 14f, ink, bold = true).apply { setPadding(px(8), 0, 0, 0) })
        p.addView(r)
    }
    private fun nbLabel(p: LinearLayout, t: String) = p.addView(text(t, 13f, sub).apply { setPadding(0, px(14), 0, px(2)) })
    private fun nbEmpty(p: LinearLayout, t: String) = p.addView(text(t, 14f, sub).apply { setPadding(0, px(6), 0, px(6)) })
    private fun nbLegend(p: LinearLayout, items: List<Pair<Int, String>>) {
        val l = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        items.forEach { (c, n) ->
            l.addView(View(a).apply { background = circle(c) }, LinearLayout.LayoutParams(px(12), px(12)).apply { marginStart = if (l.childCount > 0) px(14) else 0; marginEnd = px(5) })
            l.addView(text(n, 13f, ink))
        }
        p.addView(l, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
    }

    private fun menu() {
        val c = a
        val today = java.time.LocalDate.now()
        val zone = java.time.ZoneId.systemDefault()
        fun hhmmOf(t: Long) = java.time.Instant.ofEpochMilli(t).atZone(zone).toLocalTime().let { "%d:%02d".format(it.hour, it.minute) }
        // 手帳では「今日のこと」だけ。今月・カレンダー・日ごとは「くわしく見る」で
        val items = buildList {
            if (prefs.careSchedule) add(Menu(R.drawable.ic_ms_calendar_month_fill, 0xFF00B894.toInt(), "予定表", { open(ScheduleActivity::class.java) }) { p ->
                val st = ScheduleStore(c)
                val todays = st.on(today).sortedBy { it.time ?: java.time.LocalTime.MIN }
                nbLabel(p, "今日の予定")
                if (todays.isEmpty()) nbEmpty(p, "今日の予定はありません")
                todays.forEach { nbRow(p, it.title, it.timeText(), big = true) }
                st.upcoming().filter { it.date > today }.minWithOrNull(compareBy({ it.date }, { it.time ?: java.time.LocalTime.MIN }))?.let {
                    nbLabel(p, "次の予定"); nbRow(p, "${dayText(it.date)}　${it.title}", it.timeText())
                }
            })
            if (prefs.careMoney) add(Menu(R.drawable.ic_ms_account_balance_wallet_fill, 0xFF257DE0.toInt(), "家計簿", { open(MoneyReportActivity::class.java) }) { p ->
                val m = MoneyStore(c)
                val list = m.monthExpenses().filter { java.time.Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() == today }.sortedBy { it.time }
                val total = list.sumOf { it.amount }
                nbRow(p, "今日使ったお金", MoneyStore.yen(total), big = true)
                // 円グラフは今月の分類(今日が0円でも出す)
                val month = m.monthExpenses()
                val mcats = month.groupBy { MoneyStore.normalizeCat(it.category) }.map { (k, l) -> k to l.sumOf { it.amount } }.sortedByDescending { it.second }
                if (mcats.isNotEmpty()) {
                    nbLabel(p, "今月の分類")
                    p.addView(DonutChartView(a).apply { set(mcats.map { (n, v) -> DonutChartView.Slice(n, v, MoneyStore.cat(n).color) }, "今月使ったお金", MoneyStore.yen(month.sumOf { it.amount })) },
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
                    mcats.forEach { (n, v) -> nbRow(p, n, MoneyStore.yen(v), dot = MoneyStore.cat(n).color) }
                }
                nbLabel(p, "今日の記録")
                if (list.isEmpty()) { nbEmpty(p, "今日はまだ使っていません"); return@Menu }
                list.forEach { nbRow(p, "${hhmmOf(it.time)}　${it.memo.ifBlank { it.category }}", MoneyStore.yen(it.amount), dot = MoneyStore.cat(MoneyStore.normalizeCat(it.category)).color) }
            })
            if (prefs.careCalorie) add(Menu(R.drawable.ic_ms_rice_bowl_fill, 0xFFF47230.toInt(), "食事記録", { MonthLogActivity.open(a, MonthLogActivity.FOOD) }) { p ->
                val st = CalorieStore(c)
                val list = st.todayEntries()
                val k = list.sumOf { it.kcal }
                val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                top.addView(RingView(a).apply { set(k, st.goal) }, LinearLayout.LayoutParams(px(130), px(130)))
                val tt = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), 0, 0, 0) }
                tt.addView(text("今日食べた量", 13f, sub))
                tt.addView(text("${"%,d".format(k)}kcal", 24f, ink, bold = true))
                tt.addView(text("目標 ${"%,d".format(st.goal)}kcal", 13f, sub))
                top.addView(tt, LinearLayout.LayoutParams(0, -2, 1f))
                p.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
                nbLabel(p, "今日食べたもの")
                if (list.isEmpty()) nbEmpty(p, "まだ記録がありません")
                list.forEach { nbRow(p, "${it.meal.emoji} ${it.name}", "${it.kcal}kcal") }
            })
            if (prefs.careWeight) add(Menu(R.drawable.ic_ms_monitor_weight_fill, 0xFFEE7FAC.toInt(), "体重記録", { MonthLogActivity.open(a, MonthLogActivity.WEIGHT) }) { p ->
                val w = WeightStore(c)
                val all = w.all()
                val todayW = all.lastOrNull { it.first == today }
                if (todayW == null) {
                    nbRow(p, "今日の体重", "まだ", big = true)
                    all.lastOrNull()?.let { nbRow(p, "前の記録（${dayText(it.first)}）", "%.1fkg".format(it.second)) }
                } else {
                    nbRow(p, "今日の体重", "%.1fkg".format(todayW.second), big = true)
                    all.lastOrNull { it.first < today }?.let { prev ->
                        val d = todayW.second - prev.second
                        nbRow(p, "前の記録（${dayText(prev.first)}）より", "${if (d > 0) "+" else if (d < 0) "−" else "±"}${"%.1f".format(kotlin.math.abs(d))}kg")
                    }
                }
                w.target?.let { nbRow(p, "目標", "%.1fkg".format(it)) }
                if (all.isNotEmpty()) {
                    nbLabel(p, "最近30日")
                    p.addView(WeightChartView(a).apply { set(all, w.target, w.prediction(), 30) }, LinearLayout.LayoutParams(-1, px(200)).apply { topMargin = px(4) })
                }
            })
            if (prefs.careCondition) add(Menu(R.drawable.ic_ms_sentiment_satisfied_fill, 0xFFF2A600.toInt(), "体調・気分", { MonthLogActivity.open(a, MonthLogActivity.MOOD) }) { p ->
                val v = ConditionStore(c).get()
                if (v.body == null && v.mood == null) { nbEmpty(p, "今日はまだつけていません。「くわしく見る」の右上からつけられます"); return@Menu }
                nbRow(p, "体の調子", ConditionStore.face(v.body), big = true)
                nbRow(p, "気分", ConditionStore.face(v.mood), big = true)
            })
            if (prefs.careRoutine) add(Menu(R.drawable.ic_ms_bedtime_fill, 0xFF2F4A7A.toInt(), "睡眠リズム", { open(RoutineActivity::class.java) }) { p ->
                val h = runCatching { Routine.history(c, 2) }.getOrDefault(emptyMap())
                val t = h[today]
                val lastNight = h[today.minusDays(1)]?.sleep
                val r = DayRhythm(t?.wake, t?.leave, t?.back, lastNight)
                p.addView(RoutineClockView(a).apply { set(r, "今日") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
                nbLegend(p, listOf(0xFF2F4A7A.toInt() to "寝ている", 0xFFF8C9D4.toInt() to "家にいる", 0xFF8FD3A8.toInt() to "外にいる"))
                nbLabel(p, "今日の記録")
                nbRow(p, "🌙 ゆうべ寝た", Routine.hhmm(lastNight), big = true)
                nbRow(p, "☀️ 起きた", Routine.hhmm(t?.wake), big = true)
                nbRow(p, "🚪 家を出た", Routine.hhmm(t?.leave), big = true)
                nbRow(p, "🏠 帰ってきた", Routine.hhmm(t?.back), big = true)
            })
            if (prefs.careScreenTime) add(Menu(R.drawable.ic_ms_mobile_fill, 0xFFEC4647.toInt(), "スマホ時間", { open(ScreenTimeActivity::class.java) }) { p ->
                if (!ScreenTime.granted(c)) { nbEmpty(p, "「使用状況へのアクセス」の許可がまだです。「くわしく見る」から設定できます"); return@Menu }
                val usage = ScreenTime.today(c)
                val total = usage.sumOf { it.second }
                val genres = ScreenTime.byGenre(c, usage)
                if (genres.isNotEmpty()) {
                    p.addView(DonutChartView(a).apply { set(genres.map { (n, ms) -> DonutChartView.Slice(n, (ms / 60_000L).toInt().coerceAtLeast(1), ScreenTime.genreColor(n)) }, "今日", ScreenTime.hm(total)) },
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
                    genres.forEach { (n, ms) -> nbRow(p, n, ScreenTime.hm(ms), dot = ScreenTime.genreColor(n)) }
                } else nbRow(p, "今日", ScreenTime.hm(total), big = true)
                if (usage.isNotEmpty()) {
                    nbLabel(p, "今日よく使ったアプリ")
                    usage.take(5).forEach { nbRow(p, ScreenTime.label(c, it.first), ScreenTime.hm(it.second)) }
                }
            })
            if (prefs.careGarbage) add(Menu(R.drawable.ic_ms_delete_fill, 0xFF8A8A8A.toInt(), "ゴミ出し日", { open(GarbageActivity::class.java) }) { p ->
                val g = GarbageStore(c)
                if (g.rules().isEmpty()) { nbEmpty(p, "まだゴミの日が登録されていません"); return@Menu }
                val r = g.on(today)
                if (r.isEmpty()) nbRow(p, "今日", "ゴミの日ではありません", big = true)
                else nbRow(p, "今日", r.joinToString("・") { "${it.emoji}${it.name}" }, big = true)
                (1..13).map { today.plusDays(it.toLong()) }.firstOrNull { g.on(it).isNotEmpty() }?.let { d ->
                    nbRow(p, "次（${dayText(d)}）", g.on(d).joinToString("・") { "${it.emoji}${it.name}" })
                }
            })
            if (prefs.careFocus) add(Menu(R.drawable.ic_ms_timer_fill, 0xFF008A17.toInt(), "集中タイマー", { open(FocusActivity::class.java) }) { p ->
                val st = FocusStore(c)
                val list = st.all().filter { it.date == today }.sortedBy { it.end }
                nbRow(p, "今日集中した時間", FocusStore.hm(list.sumOf { it.minutes }), big = true)
                if (list.isEmpty()) nbEmpty(p, "今日はまだ使っていません")
                else { nbLabel(p, "今日の記録"); list.forEach { nbRow(p, "${hhmmOf(it.end)}　${it.label.ifBlank { "集中" }}", FocusStore.hm(it.minutes)) } }
            })
        }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(Color.WHITE, 24)
            setPadding(px(6), px(14), px(6), px(12))
        }
        // 見出し: リリの手帳(タップで開く・とじる)
        val sp = a.getSharedPreferences("mochi_home", android.content.Context.MODE_PRIVATE)
        val opened = sp.getBoolean("notebook_open", false)
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10), 0, px(10), px(if (opened) 12 else 4))
            setOnClickListener { sp.edit().putBoolean("notebook_open", !opened).apply(); refresh() }
        }
        head.addView(iconCircle(R.drawable.ic_ms_edit_note_fill, 0xFFB07A4A.toInt(), 36, 20))
        val ht = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(10), 0, 0, 0) }
        ht.addView(text("リリの手帳", 16f, ink, bold = true))
        ht.addView(text("家計簿・食事・体重・予定など、リリがつけている記録", 12f, sub))
        head.addView(ht, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(text(if (opened) "とじる" else "ひらく", 13f, a.getColor(R.color.accent), bold = true))
        box.addView(head)
        if (opened && items.isNotEmpty()) {
            // アイコンの列(入りきらない時は横にスクロール)。タップすると下の中身が切りかわる
            val tabs = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(2), px(2), px(2), px(2)) }
            val scroller = android.widget.HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }
            box.addView(scroller, LinearLayout.LayoutParams(-1, -2))
            val panel = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            box.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            val cells = ArrayList<LinearLayout>()
            fun show(i: Int) {
                val m = items[i]
                sp.edit().putString("notebook_tab", m.label).apply()
                cells.forEachIndexed { j, cell ->
                    val it = items[j]
                    val ic = cell.getChildAt(0) as android.widget.FrameLayout
                    ic.background = circle(if (j == i) it.color else tint(it.color))
                    (ic.getChildAt(0) as android.widget.ImageView).setColorFilter(if (j == i) Color.WHITE else it.color)
                    (cell.getChildAt(1) as android.widget.TextView).apply { setTextColor(if (j == i) it.color else sub); paint.isFakeBoldText = j == i; invalidate() }
                }
                scroller.post { cells[i].let { scroller.smoothScrollTo((it.left - (scroller.width - it.width) / 2).coerceAtLeast(0), 0) } }
                panel.removeAllViews()
                val card = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    background = round(tint(m.color, 0x10), 20)
                    setPadding(px(14), px(12), px(14), px(14))
                }
                val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                top.addView(text(m.label, 17f, ink, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                top.addView(text("くわしく見る ›", 13f, a.getColor(R.color.accent), bold = true).apply {
                    setPadding(px(10), px(6), px(4), px(6)); setOnClickListener { m.onOpen() }
                })
                card.addView(top)
                runCatching { m.build(card) }.onFailure { nbEmpty(card, "読み込めませんでした") }
                panel.addView(card)
            }
            items.forEachIndexed { i, m ->
                val cell = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(px(2), px(2), px(2), px(4))
                    setOnClickListener { show(i) }
                }
                cell.addView(iconCircle(m.icon, m.color, 46, 24))
                cell.addView(text(m.label, 10f, sub).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(0, px(4), 0, 0) })
                cells += cell
                tabs.addView(cell, LinearLayout.LayoutParams(px(62), -2))
            }
            val saved = sp.getString("notebook_tab", null)
            show(items.indexOfFirst { it.label == saved }.takeIf { it >= 0 } ?: 0)
        }
        // 手帳は横いっぱいに広く(ページの左右の余白の分だけはみ出す)
        col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12); marginStart = -px(8); marginEnd = -px(8) })
    }

    /** リリからのお願い: まだの準備を、1つずつ小さく(タップで理由を見て設定) */
    private fun requests() {
        val items = Setup.pending(a, goSettings)
        if (items.isEmpty()) return
        val it = items.first()
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(Color.WHITE, 22)
            setPadding(px(14), px(12), px(8), px(12))
            setOnClickListener { _ ->
                android.app.AlertDialog.Builder(a).setTitle(it.title).setMessage(it.why)
                    .setPositiveButton("設定する") { _, _ -> it.action(a) }
                    .setNegativeButton("あとで", null)
                    .setNeutralButton("いらない") { _, _ -> Setup.dismiss(a, it.key); refresh() }
                    .show()
            }
            pressable()
        }
        c.addView(iconCircle(R.drawable.ic_ms_chat_fill, a.getColor(R.color.accent), 36, 20))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), 0, px(8), 0) }
        t.addView(text("リリからのお願い" + if (items.size > 1) "（あと${items.size - 1}つ）" else "", 12f, sub, bold = true))
        t.addView(text(it.title, 15f, ink, bold = true).apply { maxLines = 2 })
        c.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(text("設定", 13f, Color.WHITE, bold = true).apply {
            background = round(a.getColor(R.color.accent), 16)
            setPadding(px(14), px(7), px(14), px(7))
            setOnClickListener { _ -> it.action(a) }
        })
        col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(2) })
    }

    private fun hero() {
        // 枠のカードにしない。うすいグラデーションの上に、大きめのリリと吹き出し
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.hero_bg)
            setPadding(px(10), px(12), px(14), px(14))
        }
        col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        // 会話: 前のやりとりは上に横いっぱいで、いちばん新しいリリのひと言は大きいリリのとなりに(上から古い順)
        val talk = recentTalk()
        val latest = talk.lastOrNull { !it.fromUser }
        talk.takeWhile { it !== latest }.forEach { m ->
            if (m.text == TYPING) return@forEach
            c.addView(text(m.text, 15f, ink).apply {
                background = round(if (m.fromUser) 0xFFFFD9E2.toInt() else Color.WHITE, 18)
                setPadding(px(14), px(10), px(14), px(10))
                setLineSpacing(0f, 1.15f)
                maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-2, -2).apply {
                topMargin = px(6); gravity = if (m.fromUser) Gravity.END else Gravity.START
                if (m.fromUser) marginStart = px(56) else marginEnd = px(56)
            })
        }
        val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val maid = heroMaid()
        (maid.parent as? ViewGroup)?.removeView(maid)
        top.addView(maid, LinearLayout.LayoutParams(px(132), px(180)))
        val bubble = text(if (waiting) "…" else latest?.text ?: heroLine(), 16f, ink).apply {
            background = round(Color.WHITE, 18)
            elevation = px(2).toFloat()
            setPadding(px(14), px(12), px(14), px(12))
            setLineSpacing(0f, 1.2f)
        }
        val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        right.addView(bubble)
        // さっきつけた記録を取り消す
        val undo = lastUndo
        if (undo != null && latest != null && latest.time == lastUndoAt && !waiting) right.addView(text("取り消す", 13f, sub).apply {
            gravity = Gravity.END; setPadding(0, px(6), px(6), 0)
            setOnClickListener {
                runCatching { undo() }
                lastUndo = null
                ChatStore(a).add(ChatMessage(false, "取り消しました！", System.currentTimeMillis()))
                refresh()
            }
        }, LinearLayout.LayoutParams(-1, -2))
        top.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(2) })
        c.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        val running = OverlayService.isRunning
        c.addView(text(if (running) "ホーム画面にいます" else "ホーム画面に呼ぶ", 12f, if (running) Color.parseColor("#2E8B57") else sub, bold = !running).apply {
            setPadding(px(8), px(2), px(4), px(2))
            setOnClickListener { toggleOverlay() }
        })
        // ホームの会話の入力欄: ここに打てば、リリがその場で記録して返事する(チャット画面に移らない)
        val inputRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(4), px(8), 0, 0) }
        inputRow.addView(android.widget.ImageView(a).apply {
            setImageResource(R.drawable.ic_ms_photo_camera_fill); setColorFilter(a.getColor(R.color.accent))
            background = circle(Color.WHITE); setPadding(px(12), px(12), px(12), px(12))
            contentDescription = "写真をリリにわたす"
            setOnClickListener { (a as? MainActivity)?.takeHomePhoto() }
        }, LinearLayout.LayoutParams(px(48), px(48)).apply { marginEnd = px(8) })
        val input = android.widget.EditText(a).apply {
            hint = "話しかける…"
            textSize = 16f
            minHeight = px(50)
            setTextColor(ink)
            setHintTextColor(sub)
            background = round(Color.WHITE, 22)
            setPadding(px(16), px(10), px(16), px(10))
            maxLines = 3
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            setSingleLine(false)
        }
        homeInput = input
        fun send() {
            val t = input.text.toString().trim()
            if (t.isEmpty() || waiting) return
            input.setText("")
            a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
            sendHome(t)
        }
        input.setOnEditorActionListener { _, _, _ -> send(); true }
        inputRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        inputRow.addView(text("送る", 15f, Color.WHITE, bold = true).apply {
            background = round(a.getColor(R.color.accent), 22)
            setPadding(px(18), px(13), px(18), px(13))
            setOnClickListener { send() }
            pressable()
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
        c.addView(inputRow)
        c.addView(text("チャット画面でゆっくり話す ›", 12f, sub).apply {
            gravity = Gravity.END; setPadding(0, px(8), px(6), 0)
            setOnClickListener { open(ChatActivity::class.java) }
        }, LinearLayout.LayoutParams(-1, -2))
        maid.setOnClickListener {
            (maid as MaidBody).react()
            bubble.text = MochiLines.random(prefs.masterName)
        }
    }

    // ホームのリリは 1 つだけ作って使い回す(更新のたびに 3D を読み込み直さない)
    private var heroView: View? = null

    private fun heroMaid(): View {
        heroView?.let { return it }
        val v: View = if (!Maid3D.allowed(a)) MochiView(a) else Maid3DView(a, card = true) {
            // 3D が出せない時は、リリの絵に差し替える
            Prefs(a).maid3dFailed = true
            val old = heroView as? Maid3DView ?: return@Maid3DView
            heroView = null
            val parent = old.parent as? ViewGroup
            val i = parent?.indexOfChild(old) ?: -1
            val lp = old.layoutParams
            parent?.removeView(old)
            old.release()
            val still = heroMaid()
            if (parent != null && i >= 0) parent.addView(still, i, lp)
        }
        heroView = v
        return v
    }

    fun release() {
        (heroView as? Maid3DView)?.release()
        heroView = null
    }

    // ---------- ホームの会話(ここに打てば、リリが記録して返事する) ----------
    private var waiting = false
    /** 送ったけれど、まだ会話に残っていない発言(記録を調べている間) */
    private var pendingUser: String? = null
    private var lastUndo: (() -> Unit)? = null
    private var lastUndoAt = 0L
    private var homeInput: android.widget.EditText? = null
    private val TYPING = "\u0000typing"

    /** 入力欄にカーソルを置いてキーボードを出す(手帳の画面の「リリに伝える」から) */
    fun focusInput() {
        val i = homeInput ?: return
        i.requestFocus()
        i.post { a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(i, 0) }
    }

    /** ホームで話しかけた: 会話として残し、記録できることはつけて、返事をもらう */
    private fun sendHome(t: String) {
        waiting = true
        pendingUser = t
        refresh()
        // 先に記録できることをつけて、それをリリ(AI)に伝えてから返事をもらう(やっていないことを「やった」と言わないように)
        Thread {
            val sugs = runCatching { ChatRecord.detectAll(a.applicationContext, t) }.getOrDefault(emptyList())
            a.runOnUiThread {
                val done = sugs.mapNotNull { s -> runCatching { s.save() }.getOrNull() }
                pendingUser = null
                LiliBrain.reply(a, t, done.joinToString("／") { it.message }.ifEmpty { null }) { _ -> waiting = false; refresh() }
                for (d in done) {
                    val at = System.currentTimeMillis()
                    ChatStore(a).add(ChatMessage(false, d.message, at))
                    CareLog.add(a, "話してくれたことを記録しました（" + d.message.substringAfter("！").trim().take(24) + "）")
                    lastUndo = d.undo; lastUndoAt = at
                }
                refresh()
            }
        }.start()
    }

    /** 写真を読んだ結果を、ホームの会話に出す */
    fun photoResult(r: PhotoRecord.Result) {
        val at = System.currentTimeMillis()
        ChatStore(a).add(ChatMessage(false, r.message, at))
        lastUndo = r.undo; lastUndoAt = if (r.undo != null) at else 0L
        waiting = false
        refresh()
    }

    fun photoReading() { waiting = true; refresh() }

    /** ホームに出す会話: 6時間以内の会話の最後の4つ(リリの発言で終わるように)。なければ今日のひと言 */
    private fun recentTalk(): List<ChatMessage> {
        val now = System.currentTimeMillis()
        val recent = ChatStore(a).messages().filter { now - it.time < 6 * 3_600_000L && !it.text.startsWith("（さっきの記録") }.takeLast(5)
        if (waiting) return recent + listOfNotNull(pendingUser?.let { ChatMessage(true, it, now) }) + ChatMessage(false, TYPING, now)
        if (recent.isEmpty() || recent.none { !it.fromUser }) return recent + ChatMessage(false, heroLine(), now)
        // リリの返事で終わるように(最後がご主人様なら、その前までのリリの発言をとなりに出す)
        return recent
    }

    /** リリのひと言: あいさつ + 今日いちばん大事なこと(1つ) */
    private fun heroLine(): String {
        val name = prefs.masterName
        val today = LocalDate.now()
        val w = if (prefs.careWeather) WeatherRepository.cachedToday(prefs) else null
        val plan = if (prefs.careSchedule) ScheduleStore(a).upcoming().firstOrNull { it.date == today } else null
        val garbage = if (prefs.careGarbage) GarbageStore(a).on(today).firstOrNull() else null
        val tip = when {
            w != null && (w.isRainy || w.rainChance >= 50) -> "今日は雨みたいです。傘、忘れないでくださいね！"
            plan != null && plan.time != null -> "${plan.timeText()}から「${plan.title}」ですよ！"
            garbage != null -> "今日は${garbage.name}の日です！"
            w != null -> "今日は${w.label}、${w.temp.roundToInt()}℃です♪"
            else -> null
        }
        return MochiLines.greeting(name) + (tip?.let { "\n$it" } ?: "")
    }

    private fun toggleOverlay() {
        if (OverlayService.isRunning) {
            OverlayService.stop(a)
            refresh()
        } else if (!Settings.canDrawOverlays(a)) {
            goSettings()
        } else {
            OverlayService.start(a)
            a.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** お世話してほしいこと(設定タブに出す)。切りかえたら onChange */
    fun careChips(c: LinearLayout, onHome: () -> Unit = goSettings, onChange: () -> Unit) {
        fun refresh() = onChange()
        fun group(title: String, note: String, items: List<Triple<String, Boolean, () -> Unit>>) {
            c.addView(text(title, 14f, sub, bold = true).apply { setPadding(0, px(if (c.childCount > 0) 14 else 10), 0, 0) })
            val flow = FlowLayout(a).apply { setPadding(0, px(8), 0, 0) }
            for ((label, on, onClick) in items) {
                flow.addView(text(label, 13f, if (on) Color.WHITE else ink, bold = on).apply {
                    setBackgroundResource(if (on) R.drawable.chip_on_bg else R.drawable.chip_bg)
                    setPadding(px(12), px(7), px(12), px(7))
                    setOnClickListener { onClick() }
                })
            }
            c.addView(flow)
            c.addView(text(note, 11f, sub).apply { setPadding(0, px(6), 0, 0) })
        }
        group("記録とお知らせ", "タップでオン／オフ", listOf(
            Triple("天気", prefs.careWeather) { prefs.careWeather = !prefs.careWeather; refresh() },
            Triple("食事記録", prefs.careCalorie) { prefs.careCalorie = !prefs.careCalorie; refresh() },
            Triple("体重記録", prefs.careWeight) { prefs.careWeight = !prefs.careWeight; refresh() },
            Triple("歩数", prefs.careSteps) { prefs.careSteps = !prefs.careSteps; refresh() },
            Triple("体調・気分", prefs.careCondition) { prefs.careCondition = !prefs.careCondition; refresh() },
            Triple("家計簿", prefs.careMoney) { prefs.careMoney = !prefs.careMoney; refresh() },
            Triple("ゴミ出し日", prefs.careGarbage) { prefs.careGarbage = !prefs.careGarbage; GarbageAlarm.schedule(a); refresh() },
            Triple("集中タイマー", prefs.careFocus) { prefs.careFocus = !prefs.careFocus; refresh() },
            Triple("予定表", prefs.careSchedule) { prefs.careSchedule = !prefs.careSchedule; refresh() },
            Triple("スマホ時間", prefs.careScreenTime) { prefs.careScreenTime = !prefs.careScreenTime; refresh() },
            Triple("睡眠リズム", prefs.careRoutine) { prefs.careRoutine = !prefs.careRoutine; refresh() },
        ))
        group("リリのお仕事", "おかえり・通知は、くわしい設定が開きます", listOf(
            Triple("おかえり", prefs.homeEnabled) { onHome() },
            Triple("通知", prefs.announceApps.isNotEmpty() || prefs.paymentApps.isNotEmpty()) { open(IntegrationActivity::class.java) },
            Triple("ロック画面", prefs.lockScreenMaid) { prefs.lockScreenMaid = !prefs.lockScreenMaid; refresh() },
            Triple("ふわふわ", prefs.driftEnabled) { prefs.driftEnabled = !prefs.driftEnabled; refresh() },
        ))
        c.addView(text("💬 リリと話して、お世話を見直す ›", 14f, a.getColor(R.color.accent), bold = true).apply {
            setBackgroundResource(R.drawable.button_sub_bg)
            setPadding(px(14), px(8), px(14), px(8))
            setOnClickListener { a.startActivity(Intent(a, OnboardingActivity::class.java).putExtra(OnboardingActivity.EXTRA_REVIEW, true)) }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(14) })
    }
}

// ======================== 🩺 健康 ========================

class HealthTab(a: Activity) : TabUi(a) {
    val view: View
    private val col: LinearLayout

    init {
        val (sv, c) = page()
        view = sv
        col = c
    }

    fun refresh() {
        col.removeAllViews()
        calorie()
        weight()
        score()
        condition()
        card(col, { open(BodySettingsActivity::class.java) }).apply {
            header(this, "⚙️ からだの設定", "›")
            addView(text("年齢・身長・ふだんの動き・目標（1日 ${CalorieStore(a).goal} kcal）", 13f, sub).apply { setPadding(0, px(4), 0, 0) })
        }
    }

    private fun calorie() {
        val cal = CalorieStore(a)
        val t = cal.total()
        val c = card(col, { open(CalorieActivity::class.java) }, top = 4)
        header(c, "🍙 今日のカロリー", "食事を記録 ›")
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(RingView(a).apply { set(t.kcal, cal.goal) }, LinearLayout.LayoutParams(px(120), px(120)))
        val pfc = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        fun line(label: String, v: Double, goal: Double, color: String) {
            val l = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(6), 0, 0) }
            l.addView(text(label, 12f), LinearLayout.LayoutParams(0, -2, 1f))
            l.addView(text("${v.roundToInt()}/${goal.roundToInt()}g", 12f, sub))
            pfc.addView(l)
            pfc.addView(bar(v / goal, color), LinearLayout.LayoutParams(-1, px(8)).apply { topMargin = px(3) })
        }
        line("たんぱく質", t.p, cal.goalP, "#E0566E")
        line("脂質", t.f, cal.goalF, "#F2B84B")
        line("炭水化物", t.c, cal.goalC, "#5B9BD5")
        row.addView(pfc, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(14) })
        c.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
    }

    private fun weight() {
        val ws = WeightStore(a)
        val c = card(col, { open(WeightActivity::class.java) })
        header(c, "⚖️ 体重", "グラフ ›")
        val last = ws.latest()
        val target = ws.target
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        val left = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        when {
            last == null -> left.addView(text("まだ記録がありません", 15f, sub, bold = true))
            target != null -> {
                left.addView(text("目標 ${target}kg まであと", 12f, sub))
                left.addView(big("%.1f".format(abs(last.second - target)), "kg"))
                left.addView(text("いま ${last.second}kg", 12f, sub))
            }
            else -> {
                left.addView(text("いまの体重", 12f, sub))
                left.addView(big(last.second.toString(), "kg"))
                left.addView(text("目標を決めると予測が出ます", 12f, sub))
            }
        }
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(SparkView(a).apply { set(ws.all().takeLast(14).map { it.second }) }, LinearLayout.LayoutParams(px(160), px(64)))
        c.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        ws.prediction()?.let { p ->
            c.addView(text("このペースだと ${p.monthValue}月${p.dayOfMonth}日ごろ目標に届きそう", 12f, sub).apply {
                gravity = Gravity.END; setPadding(0, px(6), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun score() {
        val cal = CalorieStore(a)
        val s = DietScore.of(cal)
        val c = card(col, { open(CalorieActivity::class.java) })
        val h = header(c, "📝 今日の点数")
        h.addView(if (s != null) big(s.total.toString(), "点", a.getColor(R.color.accent)) else text("－", 22f, sub, bold = true))
        c.addView(text(
            if (s == null) "ごはんを記録すると、カロリーと栄養バランスから点数をつけます"
            else "${s.rank}　カロリー ${s.kcal}/40・たんぱく質 ${s.p}/20・脂質 ${s.f}/20・炭水化物 ${s.c}/20",
            12f, sub,
        ).apply { setPadding(0, px(4), 0, 0) })
    }

    private fun condition() {
        val store = ConditionStore(a)
        val today = store.get()
        val yesterday = store.get(LocalDate.now().minusDays(1))
        val c = card(col, { ConditionStore.dialog(a) { refresh() } })
        header(c, "😊 きょうの調子", "記録 ›")
        fun row(label: String, y: Int?, t: Int?) {
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(8), 0, 0) }
            r.addView(text(label, 15f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            fun face(f: String, l: String) = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(text(f, 26f))
                addView(text(l, 10f, sub))
            }
            r.addView(face(ConditionStore.face(y), "昨日"))
            r.addView(text(" › ", 16f, sub))
            r.addView(face(ConditionStore.face(t), "今日"))
            c.addView(r)
        }
        row("体調", yesterday.body, today.body)
        row("気分", yesterday.mood, today.mood)
    }
}

// ======================== 💰 お金 ========================

class MoneyTab(a: Activity) : TabUi(a) {
    val view: View
    private val col: LinearLayout

    init {
        val (sv, c) = page()
        view = sv
        col = c
    }

    fun refresh() {
        col.removeAllViews()
        val m = MoneyStore(a)
        val total = m.monthTotal()
        val month = Calendar.getInstance().get(Calendar.MONTH) + 1
        val c = card(col, { open(MoneyActivity::class.java) }, top = 4)
        header(c, "💰 ${month}月に使ったお金", "家計簿 ›")
        c.addView(big("%,d".format(total), "円"))
        c.addView(text("予算 ${MoneyStore.yen(m.monthlyBudget)}　今日 ${MoneyStore.yen(m.todayTotal())}", 12f, sub))
        c.addView(bar(total.toDouble() / m.monthlyBudget.coerceAtLeast(1), "#5B9BD5"), LinearLayout.LayoutParams(-1, px(10)).apply { topMargin = px(8) })
        val left = m.monthlyBudget - total
        c.addView(text(if (left >= 0) "残り ${MoneyStore.yen(left)}" else "${MoneyStore.yen(-left)} オーバー", 13f, sub).apply { setPadding(0, px(6), 0, 0) })

        // 日ごとのカレンダーと月のレポート
        card(col, { open(MoneyReportActivity::class.java) }).apply {
            header(this, "📅 カレンダーと月のレポート", "›")
            addView(text("日ごとに使ったお金・分類の円グラフ・先月とのくらべ", 12f, sub).apply { setPadding(0, px(4), 0, 0) })
        }

        val cats = m.byCategory().map { (n, v) -> MoneyStore.normalizeCat(n) to v }.groupBy { it.first }.map { (k, l) -> k to l.sumOf { it.second } }.sortedByDescending { it.second }
        if (cats.isNotEmpty()) {
            val b = card(col)
            header(b, "分類ごと")
            b.addView(DonutChartView(a).apply {
                set(cats.map { (n, v) -> DonutChartView.Slice(n, v, MoneyStore.cat(n).color) }, "使ったお金", MoneyStore.yen(total))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
            for ((name, v) in cats) {
                val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(8), 0, 0) }
                r.addView(View(a).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(MoneyStore.cat(name).color) } },
                    LinearLayout.LayoutParams(px(12), px(12)).apply { marginEnd = px(10) })
                r.addView(text(name, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                r.addView(text(MoneyStore.yen(v), 14f, ink, bold = true))
                b.addView(r)
            }
        }
        card(col, { open(IntegrationActivity::class.java) }).apply {
            header(this, "🔔 支払いの自動記録", "設定 ›")
            addView(text("PayPay などの支払い通知を、メイドさんが家計簿につけてくれます", 12f, sub).apply { setPadding(0, px(4), 0, 0) })
        }
    }
}
