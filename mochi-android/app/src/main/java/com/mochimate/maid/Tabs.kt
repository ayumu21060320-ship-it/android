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

    // ---------- リリの今日のようす(今の数字のシール) と リリの日記(夜11時に書く。‹ › で前の日へ) ----------

    private var diaryDate: java.time.LocalDate? = null // null = おまかせ(日中は昨日、日記を書いたら今日)
    private val hand by lazy { runCatching { a.resources.getFont(R.font.klee_one) }.getOrNull() }

    private fun menu() {
        todayStickers()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12); marginStart = -px(6); marginEnd = -px(6) })
        diary(box)
    }

    /** リリの今日のようす: 今日ここまでの記録を、小さなグラフのシールで(タップでくわしく) */
    private fun todayStickers() {
        val page = runCatching { Diary.page(a, java.time.LocalDate.now()) }.getOrNull() ?: return
        val outer = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(0xFFFFF7F9.toInt(), 22)
            elevation = px(1).toFloat()
            setPadding(px(12), px(12), px(12), px(2))
        }
        col.addView(outer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12); marginStart = -px(6); marginEnd = -px(6) })
        outer.addView(text("リリの今日のようす", 12f, a.getColor(R.color.accent), bold = true).apply { setPadding(px(6), 0, 0, px(8)) })
        if (page.stickers.isEmpty()) {
            outer.addView(text("まだ記録がありません。リリに話しかけてみてくださいね", 13f, sub).apply { setPadding(px(6), 0, px(6), px(12)) })
            return
        }
        stickerGrid(outer, page.stickers)
    }

    /** グラフのシールを2列で並べる(タップでくわしく) */
    private fun stickerGrid(outer: LinearLayout, stickers: List<Diary.Sticker>) {
        stickers.chunked(2).forEach { pair ->
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, s ->
                val card = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    background = round(Color.WHITE, 14)
                    elevation = px(1).toFloat()
                    setPadding(px(10), px(8), px(10), px(10))
                    setOnClickListener { openSticker(s.key) }
                    pressable()
                }
                card.addView(text(s.label, 11f, sub))
                if (s is Diary.Sticker.Donut) {
                    val line = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    val tx = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                    tx.addView(text(s.value, 17f, ink, bold = true).apply { maxLines = 1 })
                    s.sub?.let { tx.addView(text(it, 11f, sub).apply { maxLines = 1 }) }
                    line.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
                    line.addView(StickerChart(a, s), LinearLayout.LayoutParams(px(46), px(46)))
                    card.addView(line)
                } else {
                    card.addView(text(s.value, 17f, ink, bold = true).apply { maxLines = 1 })
                    s.sub?.let { card.addView(text(it, 11f, sub).apply { maxLines = 1 }) }
                    if (s !is Diary.Sticker.Faces) card.addView(StickerChart(a, s), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
                }
                r.addView(card, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i == 0) marginEnd = px(5) else marginStart = px(5) })
            }
            if (pair.size == 1) r.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = px(5) })
            outer.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10) })
        }
    }

    private fun diary(box: LinearLayout) {
        box.removeAllViews()
        val today = java.time.LocalDate.now()
        // 日中は昨日の日記を開いておく(朝に読めるように)。夜11時に今日の日記を書いたら今日へ
        val date = (diaryDate ?: if (DaySummary.written(a)) today else today.minusDays(1)).let { if (it.isAfter(today)) today else it }
        val page = runCatching { Diary.page(a, date) }.getOrNull() ?: return
        val outer = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(0xFFFFF7F9.toInt(), 22)
            elevation = px(1).toFloat()
        }
        box.addView(outer, LinearLayout.LayoutParams(-1, -2))

        val lineH = px(30)
        val paper = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(14), px(18), px(16))
        }
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val w = "日月火水木金土"[date.dayOfWeek.value % 7]
        val title = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        title.addView(text("リリの日記", 12f, a.getColor(R.color.accent), bold = true))
        val tag = when (date) { today -> "　今日"; today.minusDays(1) -> "　昨日"; else -> "" }
        title.addView(text("${date.monthValue}月${date.dayOfMonth}日（$w）$tag", 18f, ink, bold = true))
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        fun arrow(t: String, enabled: Boolean, go: () -> Unit) = text(t, 26f, a.getColor(R.color.accent), bold = true).apply {
            gravity = Gravity.CENTER; alpha = if (enabled) 1f else 0.25f
            setPadding(px(12), 0, px(12), px(2))
            if (enabled) setOnClickListener { go(); diary(box) }
        }
        head.addView(arrow("‹", date > today.minusDays(60)) { diaryDate = date.minusDays(1) })
        head.addView(arrow("›", date < today) { diaryDate = date.plusDays(1) })
        paper.addView(head)
        val face = android.widget.ImageView(a).apply {
            setImageResource(when {
                page.draft -> R.drawable.diary_face_normal
                page.mood == Diary.Mood.HAPPY -> R.drawable.diary_face_happy
                page.mood == Diary.Mood.WORRIED -> R.drawable.diary_face_worried
                else -> R.drawable.diary_face_normal
            })
            background = circle(0xFFFBEAEE.toInt())
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        }
        val night = if (DaySummary.HOUR > 12) DaySummary.HOUR - 12 else DaySummary.HOUR
        val body = TextView(a).apply {
            // 今日の日記は夜に書く。それまでは、まだ書く時間じゃないことだけ
            text = if (page.draft) "まだ日記をつける時間じゃないです。夜${night}時に、今日のことを書きますね♪" else page.text
            textSize = 16.5f
            setTextColor(if (page.draft) sub else 0xFF3A3046.toInt())
            hand?.let { typeface = it }
            // 1行の高さを罫線にそろえる
            val fm = paint.getFontMetricsInt(null)
            setLineSpacing((lineH - fm).toFloat().coerceAtLeast(0f), 1f)
            includeFontPadding = false
        }
        val textRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        textRow.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
        textRow.addView(face, LinearLayout.LayoutParams(px(48), px(48)).apply { marginStart = px(8); topMargin = px(4) })
        paper.addView(textRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        paper.background = PaperDrawable(d, (px(14) + px(56)).toFloat(), lineH.toFloat(), px(22).toFloat())
        // 罫線を文字の行にぴったり合わせる(並べ終わってから位置を測る)
        paper.post { paper.background = PaperDrawable(d, (textRow.top - px(3)).toFloat(), lineH.toFloat(), px(22).toFloat()) }
        outer.addView(paper)

        // その日のグラフの付箋(今日の日記を書く前は、上の「今日のようす」にあるので貼らない)
        if (page.draft || page.stickers.isEmpty()) return
        outer.addView(object : View(a) {
            val pp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: android.graphics.Canvas) {
                val step = px(22).toFloat(); var x = step
                while (x < width - step / 2) {
                    pp.color = 0xFFD9CCD3.toInt(); c.drawRoundRect(x - px(3), 0f, x + px(3), height.toFloat(), px(3).toFloat(), px(3).toFloat(), pp)
                    x += step
                }
            }
        }, LinearLayout.LayoutParams(-1, px(14)))
        val grid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), px(10), px(12), px(2)) }
        stickerGrid(grid, page.stickers)
        outer.addView(grid)
    }

    private fun openSticker(key: String) = when (key) {
        "money" -> open(MoneyReportActivity::class.java)
        "food" -> MonthLogActivity.open(a, MonthLogActivity.FOOD)
        "weight" -> MonthLogActivity.open(a, MonthLogActivity.WEIGHT)
        "mood" -> MonthLogActivity.open(a, MonthLogActivity.MOOD)
        "sleep" -> open(RoutineActivity::class.java)
        "screen" -> open(ScreenTimeActivity::class.java)
        else -> open(FocusActivity::class.java)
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
            if (m.voice > 0 && !m.fromUser) {
                c.addView(VoiceBubble.view(a, m).apply { background = round(Color.WHITE, 18); setPadding(px(12), px(10), px(16), px(10)) },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6); gravity = Gravity.START; marginEnd = px(56) })
                return@forEach
            }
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
        if (!waiting && latest != null && latest.voice > 0) right.addView(VoiceBubble.view(a, latest, 16f).apply {
            background = round(Color.WHITE, 18)
            elevation = px(2).toFloat()
            setPadding(px(12), px(12), px(14), px(12))
        }) else right.addView(bubble)
        // 記録をたずねられた時は、返事の下にグラフのカード
        val asked = if (latest != null && !waiting) talk.lastOrNull { it.fromUser && it.time <= latest.time } else null
        asked?.let { ChatChart.kindOf(it.text) }?.let { kind ->
            // 「昨日の〜」のように、ここ最近の会話で話していた日の分を出す
            val recent = talk.filter { it.fromUser && it.time <= asked.time && asked.time - it.time < 30 * 60_000L }.takeLast(4).reversed().map { it.text }
            runCatching { ChatChart.card(a, kind, ChatChart.dateOf(recent)) }.getOrNull()?.let { right.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }) }
        }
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
        others()
        card(col, { open(BodySettingsActivity::class.java) }).apply {
            header(this, "⚙️ からだの設定", "›")
            addView(text("年齢・身長・ふだんの動き・目標（1日 ${CalorieStore(a).goal} kcal）", 13f, sub).apply { setPadding(0, px(4), 0, 0) })
        }
    }

    /** そのほかの記録(睡眠・スマホ・集中・予定・ゴミ出し) */
    private fun others() {
        val prefs = Prefs(a)
        val items = buildList {
            if (prefs.careRoutine) add(Triple(R.drawable.ic_ms_bedtime_fill to 0xFF2F4A7A.toInt(), "睡眠リズム", RoutineActivity::class.java))
            if (prefs.careScreenTime) add(Triple(R.drawable.ic_ms_mobile_fill to 0xFFEC4647.toInt(), "スマホ時間", ScreenTimeActivity::class.java))
            if (prefs.careFocus) add(Triple(R.drawable.ic_ms_timer_fill to 0xFF008A17.toInt(), "集中タイマー", FocusActivity::class.java))
            if (prefs.careSchedule) add(Triple(R.drawable.ic_ms_calendar_month_fill to 0xFF00B894.toInt(), "予定表", ScheduleActivity::class.java))
            if (prefs.careGarbage) add(Triple(R.drawable.ic_ms_delete_fill to 0xFF8A8A8A.toInt(), "ゴミ出し日", GarbageActivity::class.java))
        }
        if (items.isEmpty()) return
        val c = card(col)
        header(c, "そのほかの記録")
        items.forEach { (ic, label, cls) ->
            val r = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(10), 0, px(6))
                setOnClickListener { open(cls) }
            }
            r.addView(android.widget.FrameLayout(a).apply {
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor((ic.second and 0xFFFFFF) or 0x26000000) }
                addView(android.widget.ImageView(a).apply { setImageResource(ic.first); setColorFilter(ic.second) }, android.widget.FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER))
            }, LinearLayout.LayoutParams(px(36), px(36)))
            r.addView(text(label, 15f, ink, bold = true).apply { setPadding(px(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(text("›", 18f, sub))
            c.addView(r)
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
