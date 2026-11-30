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
        hero()
        requests()
        grid()
        // お世話の切りかえは設定タブへ
        col.addView(text("お世話することを変える ›", 14f, a.getColor(R.color.accent), bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(18), 0, px(8))
            setOnClickListener { goSettings() }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    /** リリからのお願い: まだの準備を、理由つきで1つずつ(使う時にお願いする) */
    private fun requests() {
        val items = Setup.pending(a, goSettings)
        if (items.isEmpty()) return
        val c = card(col)
        header(c, "💬 リリからのお願い")
        items.take(2).forEach { it ->
            c.addView(text(it.title, 15f, a.getColor(R.color.ink), bold = true).apply { setPadding(0, px(10), 0, 0) })
            c.addView(text(it.why, 13f, sub).apply { setPadding(0, px(2), 0, 0) })
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(8), 0, 0) }
            row.addView(TextView(a).apply {
                text = "設定する"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.WHITE)
                paint.isFakeBoldText = true; setBackgroundResource(R.drawable.button_bg)
                setOnClickListener { _ -> it.action(a) }
            }, LinearLayout.LayoutParams(0, px(40), 1f))
            row.addView(TextView(a).apply {
                text = "いらない"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(a.getColor(R.color.ink))
                setBackgroundResource(R.drawable.chip_bg)
                setOnClickListener { _ -> Setup.dismiss(a, it.key); refresh() }
            }, LinearLayout.LayoutParams(0, px(40), 1f).apply { marginStart = px(8) })
            c.addView(row)
        }
        if (items.size > 2) c.addView(text("ほかに ${items.size - 2} 件あります", 12f, sub).apply { setPadding(0, px(10), 0, 0) })
    }

    private fun hero() {
        val c = card(col, bg = R.drawable.hero_bg, top = 4)
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val maid = heroMaid()
        (maid.parent as? ViewGroup)?.removeView(maid)
        row.addView(maid, LinearLayout.LayoutParams(px(112), px(150)))
        val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val bubble = text(heroLine(), 14f).apply {
            setBackgroundResource(R.drawable.bubble_card_bg)
            setPadding(px(12), px(10), px(12), px(10))
            setLineSpacing(0f, 1.15f)
        }
        right.addView(bubble)
        val running = OverlayService.isRunning
        right.addView(text(if (running) "● ホーム画面にいます ｜ おやすみさせる" else "○ おやすみ中 ｜ ホーム画面に呼ぶ", 12f,
            Color.parseColor(if (running) "#2E8B57" else "#857A8C"), bold = true).apply {
            setBackgroundResource(if (running) R.drawable.pill_on_bg else R.drawable.pill_off_bg)
            setPadding(px(10), px(6), px(10), px(6))
            setOnClickListener { toggleOverlay() }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8) })
        right.addView(text("💬 リリと話す ›", 13f, a.getColor(R.color.accent), bold = true).apply {
            setBackgroundResource(R.drawable.button_sub_bg)
            setPadding(px(12), px(6), px(12), px(6))
            setOnClickListener { open(ChatActivity::class.java) }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6) })
        row.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(4) })
        c.addView(row)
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

    private fun heroLine(): String {
        val name = prefs.masterName
        val w = if (prefs.careWeather) WeatherRepository.cachedToday(prefs) else null
        val weather = w?.let { "\n今日は${it.label} ${it.temp.roundToInt()}℃です。" + if (it.isRainy || it.rainChance >= 50) "傘を持っていってくださいね☂️" else "" } ?: ""
        return MochiLines.greeting(name) + weather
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

    /** おまかせされている項目だけ、2列のカードで並べる */
    private fun grid() {
        val tiles = buildList<(LinearLayout) -> Unit> {
            // 毎日見るもの → 記録 → ときどき見るもの、の順
            if (prefs.careWeather) add(::weatherTile)
            add(::insightTile)
            if (prefs.careSchedule) add(::scheduleTile)
            if (prefs.careTodo) add(::todoTile)
            if (prefs.careMoney) add(::moneyTile)
            if (prefs.careCalorie) { add(::calorieTile); add(::scoreTile) }
            if (prefs.careWeight) add(::weightTile)
            if (prefs.careSteps && StepCounter.hasSensor(a)) add(::stepsTile)
            if (prefs.careCondition) add(::conditionTile)
            if (prefs.careRoutine) add(::routineTile)
            if (prefs.careScreenTime) add(::screenTile)
            if (prefs.careGarbage) add(::garbageTile)
            if (prefs.careFocus) add(::focusTile)
        }
        if (tiles.isEmpty()) {
            card(col).apply {
                addView(text("下の「おまかせする項目」から、メイドさんにお世話してほしいものを選んでね。選んだものがここに並びます。", 13f, sub))
            }
            return
        }
        tiles.chunked(2).forEach { pair ->
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            col.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            pair.forEachIndexed { i, build ->
                val c = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.card_bg)
                    setPadding(px(12), px(12), px(12), px(12))
                    minimumHeight = px(150)
                }
                r.addView(c, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i == 1) marginStart = px(10) })
                build(c)
            }
            if (pair.size == 1) r.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = px(10) })
        }
    }

    private fun weatherTile(c: LinearLayout) {
        c.setOnClickListener { if (prefs.cityName == null) Setup.cityDialog(a) { refresh() } else goSettings() }
        header(c, "☀️ 天気", "›")
        val w = WeatherRepository.cachedToday(prefs)
        if (w == null) {
            c.addView(text(if (prefs.cityName == null) "タップして街を選んでね" else "お天気を調べています…", 13f, sub).apply { setPadding(0, px(6), 0, 0) })
            if (prefs.cityName != null) WeatherRepository.today(prefs) { if (it != null) refresh() }
            return
        }
        c.addView(big(w.temp.roundToInt().toString(), "℃"))
        c.addView(text(w.label, 14f, bold = true))
        c.addView(text("最高${w.max.roundToInt()}℃・最低${w.min.roundToInt()}℃", 12f, sub))
        c.addView(text("降水 ${w.rainChance}%", 12f, sub))
    }

    private fun calorieTile(c: LinearLayout) {
        val cal = CalorieStore(a)
        val t = cal.total()
        c.setOnClickListener { open(CalorieActivity::class.java) }
        header(c, "🍙 カロリー", "›")
        c.addView(RingView(a).apply { compact = true; set(t.kcal, cal.goal) },
            LinearLayout.LayoutParams(px(88), px(88)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(4) })
        val left = cal.goal - t.kcal
        c.addView(text(if (left >= 0) "あと $left kcal" else "${-left} kcal オーバー", 12f, sub).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2))
    }

    private fun scoreTile(c: LinearLayout) {
        val cal = CalorieStore(a)
        val score = DietScore.of(cal)
        c.setOnClickListener { open(CalorieActivity::class.java) }
        header(c, "📝 今日の点数", "›")
        c.addView(if (score != null) big(score.total.toString(), "点") else text("－", 22f, sub, bold = true))
        c.addView(text(score?.rank ?: "ごはんを記録すると点数が出ます", 12f, sub))
        cal.pfcAdvice()?.let { c.addView(text(it, 12f, sub).apply { setPadding(0, px(6), 0, 0) }) }
    }

    private fun weightTile(c: LinearLayout) {
        val ws = WeightStore(a)
        c.setOnClickListener { open(WeightActivity::class.java) }
        header(c, "⚖️ 体重", "›")
        val last = ws.latest()
        c.addView(if (last != null) big(last.second.toString(), "kg") else text("未記録", 18f, sub, bold = true))
        val diff = ws.diffFromPrevious()
        c.addView(text(when {
            diff == null -> "毎日はかろう"
            diff <= 0 -> "▼${"%.1f".format(-diff)}kg 前回より"
            else -> "▲${"%.1f".format(diff)}kg 前回より"
        }, 12f, if (diff != null && diff <= 0) Color.parseColor("#2EA36B") else sub, bold = diff != null))
        c.addView(SparkView(a).apply { set(ws.all().takeLast(7).map { it.second }) }, LinearLayout.LayoutParams(-1, px(40)).apply { topMargin = px(6) })
    }

    private fun stepsTile(c: LinearLayout) {
        header(c, "👟 歩数", "›")
        if (!StepCounter.granted(a)) {
            c.setOnClickListener { StepCounter.request(a) }
            c.addView(text("リリが歩いた歩数を数えます", 13f, sub).apply { setPadding(0, px(6), 0, 0) })
            c.addView(text("数えはじめる ›", 13f, a.getColor(R.color.accent), bold = true).apply { setPadding(0, px(8), 0, 0) })
            return
        }
        c.setOnClickListener { refresh() }
        val goal = prefs.stepsGoal
        val n = StepCounter.today(a)
        c.addView(big("%,d".format(n), "歩"))
        c.addView(bar(n.toDouble() / goal, "#1E9C8C"), LinearLayout.LayoutParams(-1, px(8)).apply { topMargin = px(6) })
        c.addView(text(if (n >= goal) "目標 ${"%,d".format(goal)}歩 達成！" else "目標まであと ${"%,d".format(goal - n)}歩", 12f,
            if (n >= goal) Color.parseColor("#2EA36B") else sub, bold = n >= goal).apply { setPadding(0, px(6), 0, 0) })
    }

    private fun conditionTile(c: LinearLayout) {
        val s = ConditionStore(a)
        val t = s.get()
        c.setOnClickListener { ConditionStore.dialog(a) { refresh() } }
        header(c, "😊 調子", "›")
        if (t.body == null && t.mood == null) {
            c.addView(text("まだ記録していません", 13f, sub).apply { setPadding(0, px(6), 0, 0) })
            c.addView(text("タップして記録 ›", 13f, a.getColor(R.color.accent), bold = true).apply { setPadding(0, px(8), 0, 0) })
            return
        }
        c.addView(text("体調 ${ConditionStore.face(t.body)}", 22f).apply { setPadding(0, px(6), 0, 0) })
        c.addView(text("気分 ${ConditionStore.face(t.mood)}", 22f))
    }

    private fun insightTile(c: LinearLayout) {
        c.setOnClickListener { open(InsightsActivity::class.java) }
        header(c, "💡 リリの気づき", "›")
        val found = Insights.find(a, prefs.masterName)
        if (found.isNotEmpty()) {
            c.addView(text("${found.size}つ", 26f, a.getColor(R.color.ink), bold = true).apply { setPadding(0, px(6), 0, 0) })
            c.addView(text(found.first().fact, 12f, sub).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
        } else {
            val best = Insights.progress(a).maxByOrNull { it.days }
            c.addView(text("まだ観察中…", 15f, a.getColor(R.color.ink), bold = true).apply { setPadding(0, px(6), 0, 0) })
            best?.let { c.addView(text("${it.label.substringBefore("（")}：${it.days}日 / ${Insights.ENOUGH_DAYS}日", 13f, sub).apply { setPadding(0, px(4), 0, 0) }) }
            c.addView(text("1週間のまとめも見られます ›", 13f, a.getColor(R.color.accent), bold = true).apply { setPadding(0, px(8), 0, 0) })
        }
    }

    private fun routineTile(c: LinearLayout) {
        c.setOnClickListener { open(RoutineActivity::class.java) }
        header(c, "🕰️ 生活リズム", "›")
        val r = Routine.today(a)
        c.addView(RoutineClockView(a).apply { set(r, if (Routine.isWeekend(LocalDate.now())) "休日" else "平日") },
            LinearLayout.LayoutParams(-1, px(130)).apply { topMargin = px(4) })
    }

    private fun scheduleTile(c: LinearLayout) {
        val s = ScheduleStore(a)
        c.setOnClickListener { open(ScheduleActivity::class.java) }
        header(c, "📅 予定", "›")
        val up = s.upcoming().take(3)
        if (up.isEmpty()) {
            c.addView(text("これからの予定はありません", 13f, sub).apply { setPadding(0, px(6), 0, 0) })
            c.addView(text("＋ 追加", 13f, a.getColor(R.color.accent), bold = true).apply { setPadding(0, px(8), 0, 0) })
            return
        }
        up.forEach { p ->
            val day = when (p.date) {
                LocalDate.now() -> "今日"
                LocalDate.now().plusDays(1) -> "明日"
                else -> "${p.date.monthValue}/${p.date.dayOfMonth}"
            }
            c.addView(text("$day ${p.timeText()}", 11f, sub).apply { setPadding(0, px(6), 0, 0) })
            c.addView(text(p.title, 14f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        }
    }

    private fun todoTile(c: LinearLayout) {
        val items = TodoStore(a).today()
        c.setOnClickListener { open(TodoActivity::class.java) }
        val left = items.count { !it.done }
        header(c, "✅ やること", "›")
        if (items.isEmpty()) {
            c.addView(text("今日のやることを書いておこう", 13f, sub).apply { setPadding(0, px(6), 0, 0) })
            return
        }
        c.addView(big(left.toString(), "つ残り"))
        items.filter { !it.done }.take(3).forEach {
            c.addView(text("・${it.text}", 13f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        }
        if (left == 0) c.addView(text("全部おわり！🎉", 13f, a.getColor(R.color.accent), bold = true))
    }

    private fun screenTile(c: LinearLayout) {
        c.setOnClickListener { open(ScreenTimeActivity::class.java) }
        header(c, "📱 スマホ時間", "›")
        if (!ScreenTime.granted(a)) {
            c.addView(text("タップして「使用状況へのアクセス」を許可してね", 13f, sub).apply { setPadding(0, px(6), 0, 0) })
            return
        }
        val usage = ScreenTime.today(a)
        val total = usage.sumOf { it.second }
        c.addView(text("今日", 12f, sub).apply { setPadding(0, px(6), 0, 0) })
        c.addView(text(ScreenTime.hm(total), 22f, bold = true))
        usage.take(2).forEach { (pkg, ms) ->
            c.addView(text("${ScreenTime.label(a, pkg)} ${ScreenTime.hm(ms)}", 12f, sub).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        }
    }

    private fun garbageTile(c: LinearLayout) {
        val g = GarbageStore(a)
        c.setOnClickListener { open(GarbageActivity::class.java) }
        header(c, "🗑️ ゴミの日", "›")
        if (g.rules().isEmpty()) {
            c.addView(text("タップして、ゴミの種類と曜日を登録してね", 13f, sub).apply { setPadding(0, px(6), 0, 0) })
            return
        }
        val today = g.on(LocalDate.now())
        val tomorrow = g.on(LocalDate.now().plusDays(1))
        c.addView(text("今日", 12f, sub).apply { setPadding(0, px(6), 0, 0) })
        c.addView(text(if (today.isEmpty()) "なし" else today.joinToString("\n") { "${it.emoji} ${it.name}" }, 15f, bold = today.isNotEmpty()))
        c.addView(text("明日", 12f, sub).apply { setPadding(0, px(6), 0, 0) })
        c.addView(text(if (tomorrow.isEmpty()) "なし" else tomorrow.joinToString("\n") { "${it.emoji} ${it.name}" }, 15f, bold = tomorrow.isNotEmpty()))
    }

    private fun focusTile(c: LinearLayout) {
        val f = FocusStore(a)
        c.setOnClickListener { open(FocusActivity::class.java) }
        header(c, "⏱️ 集中", "›")
        if (FocusService.running) {
            val m = FocusService.remainingMs() / 60_000L + 1
            c.addView(text("集中中", 12f, a.getColor(R.color.accent), bold = true).apply { setPadding(0, px(6), 0, 0) })
            c.addView(big(m.toString(), "分のこり"))
            return
        }
        val today = f.minutesOn(LocalDate.now())
        c.addView(text("今日", 12f, sub).apply { setPadding(0, px(6), 0, 0) })
        c.addView(big(today.toString(), "分"))
        c.addView(text("この1週間 ${FocusStore.hm(f.lastWeek().sumOf { it.second })}", 12f, sub))
        c.addView(text("▶ はじめる", 13f, a.getColor(R.color.accent), bold = true).apply { setPadding(0, px(8), 0, 0) })
    }

    private fun moneyTile(c: LinearLayout) {
        val money = MoneyStore(a)
        c.setOnClickListener { open(MoneyActivity::class.java) }
        header(c, "💰 今月のお金", "›")
        val total = money.monthTotal()
        c.addView(big("%,d".format(total), "円"))
        c.addView(text("予算 ${MoneyStore.yen(money.monthlyBudget)}", 12f, sub))
        c.addView(bar(total.toDouble() / money.monthlyBudget.coerceAtLeast(1), "#5B9BD5"), LinearLayout.LayoutParams(-1, px(8)).apply { topMargin = px(8) })
        val cal = Calendar.getInstance()
        val daysLeft = cal.getActualMaximum(Calendar.DAY_OF_MONTH) - cal.get(Calendar.DAY_OF_MONTH) + 1
        val left = money.monthlyBudget - total
        c.addView(text(if (left >= 0) "1日 ${MoneyStore.yen(left / daysLeft)}までOK" else "予算オーバー中", 12f, sub).apply { setPadding(0, px(6), 0, 0) })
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
            Triple("カロリー", prefs.careCalorie) { prefs.careCalorie = !prefs.careCalorie; refresh() },
            Triple("体重", prefs.careWeight) { prefs.careWeight = !prefs.careWeight; refresh() },
            Triple("歩数", prefs.careSteps) { prefs.careSteps = !prefs.careSteps; refresh() },
            Triple("調子", prefs.careCondition) { prefs.careCondition = !prefs.careCondition; refresh() },
            Triple("お金", prefs.careMoney) { prefs.careMoney = !prefs.careMoney; refresh() },
            Triple("ゴミの日", prefs.careGarbage) { prefs.careGarbage = !prefs.careGarbage; GarbageAlarm.schedule(a); refresh() },
            Triple("集中", prefs.careFocus) { prefs.careFocus = !prefs.careFocus; refresh() },
            Triple("予定", prefs.careSchedule) { prefs.careSchedule = !prefs.careSchedule; refresh() },
            Triple("やること", prefs.careTodo) { prefs.careTodo = !prefs.careTodo; refresh() },
            Triple("スマホ時間", prefs.careScreenTime) { prefs.careScreenTime = !prefs.careScreenTime; refresh() },
            Triple("生活リズム", prefs.careRoutine) { prefs.careRoutine = !prefs.careRoutine; refresh() },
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

        val cats = m.byCategory()
        if (cats.isNotEmpty()) {
            val b = card(col)
            header(b, "分類ごと")
            for ((name, v) in cats) {
                val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(6), 0, 0) }
                r.addView(text(name, 14f), LinearLayout.LayoutParams(px(70), -2))
                r.addView(bar(v.toDouble() / total.coerceAtLeast(1), "#E8738C"), LinearLayout.LayoutParams(0, px(8), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
                r.addView(text(MoneyStore.yen(v), 13f, sub).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(90), -2))
                b.addView(r)
            }
        }
        card(col, { open(IntegrationActivity::class.java) }).apply {
            header(this, "🔔 支払いの自動記録", "設定 ›")
            addView(text("PayPay などの支払い通知を、メイドさんが家計簿につけてくれます", 12f, sub).apply { setPadding(0, px(4), 0, 0) })
        }
    }
}
