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
        // リリ → 今日のこと(数字だけ) → お願い → 気づき → お世話メニュー
        hero()
        todayStrip()
        requests()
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

    // ---------- 今日のこと(横にスクロール。数字を大きく、説明は短く) ----------

    private data class Stat(val icon: Int, val color: Int, val value: String, val label: String, val onClick: () -> Unit)

    private fun stats(): List<Stat> = buildList {
        if (prefs.careWeather) {
            val w = WeatherRepository.cachedToday(prefs)
            when {
                prefs.cityName == null -> add(Stat(R.drawable.ic_ms_sunny_fill, 0xFFF2A600.toInt(), "街を選ぶ", "天気", { Setup.cityDialog(a) { refresh() } }))
                w == null -> { WeatherRepository.today(prefs) { if (it != null) refresh() } }
                else -> {
                    val rain = w.isRainy || w.rainChance >= 50
                    add(Stat(if (rain) R.drawable.ic_ms_umbrella_fill else if (w.code <= 2) R.drawable.ic_ms_sunny_fill else R.drawable.ic_ms_cloud_fill,
                        if (rain) 0xFF257DE0.toInt() else 0xFFF2A600.toInt(), "${w.temp.roundToInt()}℃", if (rain) "雨 ${w.rainChance}%" else w.label, { goSettings() }))
                }
            }
        }
        if (prefs.careSchedule) {
            val next = ScheduleStore(a).upcoming().firstOrNull { it.date == LocalDate.now() }
            add(Stat(R.drawable.ic_ms_calendar_month_fill, 0xFF00B894.toInt(), next?.timeText() ?: "なし", next?.title ?: "今日の予定", { open(ScheduleActivity::class.java) }))
        }
        if (prefs.careTodo) {
            val left = TodoStore(a).today().count { !it.done }
            add(Stat(R.drawable.ic_ms_task_alt_fill, 0xFF6A4CE2.toInt(), if (left == 0) "なし" else "${left}つ", "ToDo 残り", { open(TodoActivity::class.java) }))
        }
        if (prefs.careMoney) {
            val m = MoneyStore(a)
            val cal = Calendar.getInstance()
            val daysLeft = cal.getActualMaximum(Calendar.DAY_OF_MONTH) - cal.get(Calendar.DAY_OF_MONTH) + 1
            val left = m.monthlyBudget - m.monthTotal()
            add(Stat(R.drawable.ic_ms_account_balance_wallet_fill, 0xFF257DE0.toInt(),
                if (left >= 0) MoneyStore.yen(left / daysLeft) else "オーバー", if (left >= 0) "今日つかえる" else "今月の予算", { open(MoneyActivity::class.java) }))
        }
        if (prefs.careCalorie) {
            val cal = CalorieStore(a)
            add(Stat(R.drawable.ic_ms_rice_bowl_fill, 0xFFF47230.toInt(), "%,d".format(cal.total().kcal), "kcal / ${"%,d".format(cal.goal)}", { open(CalorieActivity::class.java) }))
        }
        if (prefs.careSteps && StepCounter.hasSensor(a) && StepCounter.granted(a))
            add(Stat(R.drawable.ic_ms_directions_walk_fill, 0xFF008A17.toInt(), "%,d".format(StepCounter.today(a)), "歩", { open(InsightsActivity::class.java) }))
        if (prefs.careGarbage) GarbageStore(a).on(LocalDate.now()).firstOrNull()?.let { g ->
            add(Stat(R.drawable.ic_ms_delete_fill, 0xFF9C9C9C.toInt(), g.name, "今日のゴミ", { open(GarbageActivity::class.java) }))
        }
        if (prefs.careWeight) WeightStore(a).latest()?.let { (_, kg) ->
            add(Stat(R.drawable.ic_ms_monitor_weight_fill, 0xFFEE7FAC.toInt(), "$kg", "kg", { open(WeightActivity::class.java) }))
        }
    }

    private fun todayStrip() {
        val items = stats()
        if (items.isEmpty()) return
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(4), px(4), px(10)) }
        items.forEach { s ->
            val c = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = round(Color.WHITE, 22)
                elevation = px(2).toFloat()
                setPadding(px(14), px(12), px(14), px(12))
                setOnClickListener { s.onClick() }
                pressable()
            }
            c.addView(iconCircle(s.icon, s.color, 34, 20))
            c.addView(text(s.value, 20f, ink, bold = true).apply { setPadding(0, px(8), 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            c.addView(text(s.label, 12f, sub).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            row.addView(c, LinearLayout.LayoutParams(px(112), -2).apply { marginEnd = px(10) })
        }
        col.addView(android.widget.HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(row)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
    }

    // ---------- リリの気づき(ひとつだけ大きく) ----------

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

    // ---------- お世話メニュー(丸いアイコンを4列で) ----------

    private data class Menu(val icon: Int, val color: Int, val label: String, val onClick: () -> Unit)

    private fun menu() {
        val items = buildList {
            add(Menu(R.drawable.ic_ms_chat_fill, 0xFFE8738C.toInt(), "リリと話す") { open(ChatActivity::class.java) })
            if (prefs.careSchedule) add(Menu(R.drawable.ic_ms_calendar_month_fill, 0xFF00B894.toInt(), "予定表") { open(ScheduleActivity::class.java) })
            if (prefs.careTodo) add(Menu(R.drawable.ic_ms_task_alt_fill, 0xFF6A4CE2.toInt(), "ToDoリスト") { open(TodoActivity::class.java) })
            if (prefs.careMoney) add(Menu(R.drawable.ic_ms_account_balance_wallet_fill, 0xFF257DE0.toInt(), "家計簿") { open(MoneyActivity::class.java) })
            if (prefs.careCalorie) add(Menu(R.drawable.ic_ms_rice_bowl_fill, 0xFFF47230.toInt(), "食事記録") { open(CalorieActivity::class.java) })
            if (prefs.careWeight) add(Menu(R.drawable.ic_ms_monitor_weight_fill, 0xFFEE7FAC.toInt(), "体重記録") { open(WeightActivity::class.java) })
            if (prefs.careCondition) add(Menu(R.drawable.ic_ms_sentiment_satisfied_fill, 0xFFF2A600.toInt(), "体調・気分") { ConditionStore.dialog(a) { refresh() } })
            if (prefs.careRoutine) add(Menu(R.drawable.ic_ms_bedtime_fill, 0xFF2F4A7A.toInt(), "睡眠リズム") { open(RoutineActivity::class.java) })
            if (prefs.careScreenTime) add(Menu(R.drawable.ic_ms_mobile_fill, 0xFFEC4647.toInt(), "スマホ時間") { open(ScreenTimeActivity::class.java) })
            if (prefs.careGarbage) add(Menu(R.drawable.ic_ms_delete_fill, 0xFF8A8A8A.toInt(), "ゴミ出し日") { open(GarbageActivity::class.java) })
            if (prefs.careFocus) add(Menu(R.drawable.ic_ms_timer_fill, 0xFF008A17.toInt(), "集中タイマー") { open(FocusActivity::class.java) })
            add(Menu(R.drawable.ic_ms_lightbulb_fill, 0xFFE59A00.toInt(), "リリの気づき") { open(InsightsActivity::class.java) })
        }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(Color.WHITE, 24)
            setPadding(px(8), px(14), px(8), px(6))
        }
        items.chunked(4).forEach { rowItems ->
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { m ->
                val cell = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, px(4), 0, px(10))
                    setOnClickListener { m.onClick() }
                    pressable()
                }
                cell.addView(iconCircle(m.icon, m.color, 52, 26))
                cell.addView(text(m.label, 12f, ink).apply { gravity = Gravity.CENTER; setPadding(px(2), px(6), px(2), 0); maxLines = 2 })
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(4 - rowItems.size) { r.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(r)
        }
        col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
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
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val maid = heroMaid()
        (maid.parent as? ViewGroup)?.removeView(maid)
        row.addView(maid, LinearLayout.LayoutParams(px(124), px(170)))
        val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val bubble = text(heroLine(), 15f).apply {
            background = round(Color.WHITE, 18)
            elevation = px(2).toFloat()
            setPadding(px(14), px(12), px(14), px(12))
            setLineSpacing(0f, 1.2f)
        }
        right.addView(bubble)
        val buttons = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        buttons.addView(text("話す", 14f, Color.WHITE, bold = true).apply {
            background = round(a.getColor(R.color.accent), 20)
            setPadding(px(18), px(8), px(18), px(8))
            setOnClickListener { open(ChatActivity::class.java) }
            pressable()
        })
        val running = OverlayService.isRunning
        buttons.addView(text(if (running) "ホーム画面にいます" else "ホーム画面に呼ぶ", 12f, if (running) Color.parseColor("#2E8B57") else sub, bold = !running).apply {
            setPadding(px(12), px(8), px(4), px(8))
            setOnClickListener { toggleOverlay() }
        })
        right.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(10) })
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

    /** リリのひと言: あいさつ + 今日いちばん大事なこと(1つ) */
    private fun heroLine(): String {
        val name = prefs.masterName
        val today = LocalDate.now()
        val w = if (prefs.careWeather) WeatherRepository.cachedToday(prefs) else null
        val plan = if (prefs.careSchedule) ScheduleStore(a).upcoming().firstOrNull { it.date == today } else null
        val garbage = if (prefs.careGarbage) GarbageStore(a).on(today).firstOrNull() else null
        val todo = if (prefs.careTodo) TodoStore(a).today().count { !it.done } else 0
        val tip = when {
            w != null && (w.isRainy || w.rainChance >= 50) -> "今日は雨みたいです。傘、忘れないでくださいね！"
            plan != null && plan.time != null -> "${plan.timeText()}から「${plan.title}」ですよ！"
            garbage != null -> "今日は${garbage.name}の日です！"
            todo > 0 -> "やることが${todo}つ残ってます。いっしょにがんばりましょ！"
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
            Triple("ToDoリスト", prefs.careTodo) { prefs.careTodo = !prefs.careTodo; refresh() },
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
