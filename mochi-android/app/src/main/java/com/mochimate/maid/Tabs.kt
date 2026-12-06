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

    // ---------- リリのメモ(今の数字のシール) と リリの日記(夜11時に書く。‹ › で前の日へ) ----------

    private var diaryDate: java.time.LocalDate? = null // null = おまかせ(日中は昨日、日記を書いたら今日)

    private fun menu() {
        // 今日の日記を書いたら、同じカードが日記に貼ってあるので、リリのメモは出さない
        if (!DaySummary.written(a)) todayStickers()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12); marginStart = -px(6); marginEnd = -px(6) })
        diary(box)
    }

    /** リリのメモ: 今日ここまでの記録を、小さなグラフのシールで(タップでくわしく) */
    private fun todayStickers() {
        val page = runCatching { Diary.page(a, java.time.LocalDate.now()) }.getOrNull() ?: return
        val outer = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(0xFFFFF7F9.toInt(), 22)
            elevation = px(1).toFloat()
            setPadding(px(12), px(12), px(12), px(2))
        }
        col.addView(outer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12); marginStart = -px(6); marginEnd = -px(6) })
        outer.addView(text("リリのメモ", 12f, a.getColor(R.color.accent), bold = true).apply { setPadding(px(6), 0, 0, px(8)) })
        if (page.stickers.isEmpty()) {
            outer.addView(text("まだ記録がありません。リリに話しかけてみてくださいね", 13f, sub).apply { setPadding(px(6), 0, px(6), px(12)) })
            return
        }
        DiaryUi.stickers(a, outer, page.stickers)
    }

    private fun diary(box: LinearLayout) {
        box.removeAllViews()
        val today = java.time.LocalDate.now()
        // 日中は昨日の日記を開いておく(朝に読めるように)。夜11時に今日の日記を書いたら今日へ
        val date = (diaryDate ?: if (DaySummary.written(a)) today else today.minusDays(1)).let { if (it.isAfter(today)) today else it }
        val page = runCatching { Diary.page(a, date) }.getOrNull() ?: return
        box.addView(DiaryUi.page(a, page, DiaryUi.Nav(
            canPrev = date > today.minusDays(60), canNext = date < today,
            onPrev = { diaryDate = date.minusDays(1); diary(box) },
            onNext = { diaryDate = date.plusDays(1); diary(box) },
            // 日付を押すと、日記のカレンダー(見た目はそのまま)
            onTitle = { DiaryActivity.open(a, null) },
        )), LinearLayout.LayoutParams(-1, -2))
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
            if (m.image.isNotEmpty()) ChatPhoto.view(a, m.image, px(180))?.let { v ->
                c.addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6); gravity = if (m.fromUser) Gravity.END else Gravity.START })
                return@forEach
            }
            if (m.voice > 0 && !m.fromUser) {
                c.addView(VoiceBubble.view(a, m).apply { background = round(Color.WHITE, 18); setPadding(px(12), px(10), px(16), px(10)) },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6); gravity = Gravity.START; marginEnd = px(56) })
                return@forEach
            }
            c.addView(text(m.text, 15f, ink).apply {
                background = round(if (m.fromUser) 0xFFFFD9E2.toInt() else Color.WHITE, 18)
                setPadding(px(14), px(10), px(14), px(10))
                setLineSpacing(0f, 1.15f)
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

    // 記録タブは「これまでを見返す場所」(今日のことはホームの「リリのメモ」)
    fun refresh() {
        col.removeAllViews()
        col.addView(text("これまでを見返す場所", 12f, sub).apply { gravity = Gravity.CENTER; setPadding(0, px(4), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        diaryWeek()
        val prefs = Prefs(a)
        if (prefs.careCalorie || prefs.careWeight || prefs.careCondition) section("からだ")
        if (prefs.careCalorie) food()
        if (prefs.careWeight) weight()
        if (prefs.careCondition) conditionMonth()
        life()
        plans()
    }

    private fun section(t: String) = col.addView(text(t, 13f, a.getColor(R.color.accent), bold = true).apply { setPadding(px(6), px(16), 0, 0) })

    private fun iconDot(ic: Int, color: Int) = android.widget.FrameLayout(a).apply {
        background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor((color and 0xFFFFFF) or 0x26000000) }
        addView(android.widget.ImageView(a).apply { setImageResource(ic); setColorFilter(color) }, android.widget.FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER))
    }

    /** 見出し: 丸いアイコン + 名前 + 右に「○○ ›」 */
    private fun head(c: LinearLayout, ic: Int, color: Int, title: String, link: String) {
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(iconDot(ic, color), LinearLayout.LayoutParams(px(34), px(34)))
        r.addView(text(title, 16f, ink, bold = true).apply { setPadding(px(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(text(link, 13f, a.getColor(R.color.accent), bold = true))
        c.addView(r)
    }

    /** リリの日記: 今週のリリの顔。カレンダーへ */
    private fun diaryWeek() {
        val c = card(col, { DiaryActivity.open(a, null) }, top = 8)
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(android.widget.ImageView(a).apply {
            setImageResource(R.drawable.diary_face_happy); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xFFFDE2EA.toInt()) }
            clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }, LinearLayout.LayoutParams(px(34), px(34)))
        r.addView(text("リリの日記", 16f, ink, bold = true).apply { setPadding(px(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(text("カレンダー ›", 13f, a.getColor(R.color.accent), bold = true))
        c.addView(r)
        val today = LocalDate.now()
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10), 0, 0) }
        val imgs = ArrayList<Pair<LocalDate, android.widget.ImageView>>()
        for (i in 0..6) {
            val dt = monday.plusDays(i.toLong())
            val cell = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            cell.addView(text("月火水木金土日"[i].toString(), 11f, if (dt == today) a.getColor(R.color.accent) else sub, bold = dt == today))
            val img = android.widget.ImageView(a).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xFFF6F0F2.toInt()) }
                clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
            cell.addView(img, LinearLayout.LayoutParams(px(36), px(36)).apply { topMargin = px(3) })
            if (!dt.isAfter(today)) { imgs += dt to img; cell.setOnClickListener { DiaryActivity.open(a, dt) } }
            row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
        c.addView(row)
        // 顔は裏で(日記を作るのが少し重いので)
        Thread {
            for ((dt, img) in imgs) {
                val m = Diary.saved(a, dt)?.second ?: runCatching { Diary.page(a, dt) }.getOrNull()?.let { p -> if (p.draft || p.stickers.isEmpty()) null else p.mood }
                if (m != null) a.runOnUiThread {
                    img.setImageResource(Diary.moodFace(m))
                    img.background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Diary.moodColor(m)) }
                }
            }
        }.start()
    }

    /** ごはん: 今月の1日平均と、日ごとの量(色の濃さ) */
    private fun food() {
        val st = CalorieStore(a)
        val z = java.time.ZoneId.systemDefault()
        val today = LocalDate.now()
        val month = java.time.YearMonth.from(today)
        val kcal = (1..month.lengthOfMonth()).map { month.atDay(it) }.map { dt ->
            if (dt.isAfter(today)) null else st.entries(java.util.Date.from(dt.atStartOfDay(z).toInstant())).sumOf { it.kcal }
        }
        val logged = kcal.filterNotNull().filter { it > 0 }
        val c = card(col, { MonthLogActivity.open(a, MonthLogActivity.FOOD) }, top = 8)
        head(c, R.drawable.ic_ms_cookie_fill, 0xFFF47230.toInt(), "ごはん", "カレンダー ›")
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(8), 0, 0) }
        val left = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        left.addView(text("今月の平均", 11f, sub))
        left.addView(if (logged.isEmpty()) text("まだ記録なし", 15f, sub, bold = true) else big("%,d".format(logged.average().roundToInt()), "kcal/日"))
        r.addView(left, LinearLayout.LayoutParams(-2, -2))
        // 日ごとの量: 目標に近いほど濃いオレンジ(記録なしは うす灰)
        val dots = object : View(a) {
            val pp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(cv: android.graphics.Canvas) {
                val cols = 16; val gap = px(3).toFloat()
                val w = (width - gap * (cols - 1)) / cols
                kcal.forEachIndexed { i, k ->
                    val x = (i % cols) * (w + gap); val y = (i / cols) * (w + gap)
                    pp.color = when {
                        k == null || k == 0 -> 0xFFF3ECE9.toInt()
                        k < st.goal * 0.5 -> 0xFFFAD2BF.toInt()
                        k < st.goal * 0.9 -> 0xFFF6A47E.toInt()
                        k <= st.goal * 1.15 -> 0xFFF47230.toInt()
                        else -> 0xFFC2410C.toInt()
                    }
                    cv.drawRoundRect(x, y, x + w, y + w, px(3).toFloat(), px(3).toFloat(), pp)
                }
            }
        }
        r.addView(dots, LinearLayout.LayoutParams(0, px(34), 1f).apply { marginStart = px(14) })
        c.addView(r)
        // 自炊1食あたり(家計簿の食費 ÷ 家で食べた回数。写真の目安ではなく本当に払ったお金から)
        runCatching { HomeCook.month(a) }.getOrNull()?.let { m ->
            m.perMeal?.let { per ->
                c.addView(text("自炊 1食あたり 約${"%,d".format(per)}円（食費 ${"%,d".format(m.foodYen)}円 ÷ ${m.homeMeals}食）", 12f, sub).apply { setPadding(0, px(8), 0, 0) })
            }
        }
    }

    /** 体調・気分: 今月の様子をひと言で */
    private fun conditionMonth() {
        val store = ConditionStore(a)
        val today = LocalDate.now()
        val days = (1..today.dayOfMonth).map { today.withDayOfMonth(it) }.map { it to store.get(it) }.filter { it.second.body != null || it.second.mood != null }
        val c = card(col, { MonthLogActivity.open(a, MonthLogActivity.MOOD) }, top = 8)
        head(c, R.drawable.ic_ms_favorite_fill, 0xFFF2B84B.toInt(), "体調・気分", "今月 ›")
        val line = if (days.isEmpty()) "まだ今月の記録がありません" else {
            val avg = days.mapNotNull { it.second.mood ?: it.second.body }.average()
            val word = when { avg >= 4 -> "元気な日が多め"; avg >= 3 -> "「ふつう」が多め"; else -> "ちょっと元気がない日が多め" }
            val low = days.filter { (it.second.body ?: 5) <= 2 || (it.second.mood ?: 5) <= 2 }.map { it.first.dayOfMonth }
            "今月は$word（${days.size}日記録）" + if (low.isNotEmpty()) "。${low.takeLast(3).joinToString("・") { "${it}日" }}は低めでした" else ""
        }
        c.addView(text(line, 13f, sub).apply { setPadding(0, px(8), 0, 0) })
    }

    /** くらし: 睡眠・スマホ・集中を、今週の平均で */
    private fun life() {
        val prefs = Prefs(a)
        val today = LocalDate.now()
        val week = (0..6).map { today.minusDays(it.toLong()) }
        val items = buildList {
            if (prefs.careRoutine) add(Triple(R.drawable.ic_ms_bedtime_fill to 0xFF2F4A7A.toInt(), "睡眠リズム", RoutineActivity::class.java) to {
                val h = runCatching { Routine.history(a, 8) }.getOrDefault(emptyMap())
                week.mapNotNull { h[it]?.sleepMinutes }.takeIf { it.isNotEmpty() }?.let { "今週 平均${FocusStore.hm(it.average().roundToInt())}" }
            })
            if (prefs.careScreenTime) add(Triple(R.drawable.ic_ms_mobile_fill to 0xFFEC4647.toInt(), "スマホ時間", ScreenTimeActivity::class.java) to {
                if (!ScreenTime.granted(a)) null else week.map { d -> runCatching { ScreenTime.on(a, d).sumOf { it.second } }.getOrDefault(0L) }
                    .filter { it > 0 }.takeIf { it.isNotEmpty() }?.let { "今週 平均${FocusStore.hm((it.average() / 60_000).roundToInt())}" }
            })
            if (prefs.careFocus) add(Triple(R.drawable.ic_ms_timer_fill to 0xFF008A17.toInt(), "集中タイマー", FocusActivity::class.java) to {
                val fs = FocusStore(a)
                week.sumOf { fs.minutesOn(it) }.takeIf { it > 0 }?.let { "今週 ${FocusStore.hm(it)}" }
            })
        }
        if (items.isEmpty()) return
        section("くらし")
        list(items.map { (t, v) -> t to runCatching { v() }.getOrNull() })
    }

    /** 予定・設定 */
    private fun plans() {
        val prefs = Prefs(a)
        val items = buildList {
            if (prefs.careSchedule) add(Triple(R.drawable.ic_ms_calendar_month_fill to 0xFF00B894.toInt(), "予定表", ScheduleActivity::class.java) to null)
            if (prefs.careGarbage) add(Triple(R.drawable.ic_ms_delete_fill to 0xFF8A8A8A.toInt(), "ゴミ出し日", GarbageActivity::class.java) to null)
            add(Triple(R.drawable.ic_ms_edit_fill to 0xFF8A8A8A.toInt(), "からだの設定", BodySettingsActivity::class.java) to "目標 1日 ${CalorieStore(a).goal}kcal")
        }
        section("予定・設定")
        list(items)
    }

    private fun list(items: List<Pair<Triple<Pair<Int, Int>, String, Class<*>>, String?>>) {
        val c = card(col, top = 8)
        items.forEachIndexed { i, (t, value) ->
            val (ic, label, cls) = t
            val r = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, if (i == 0) px(2) else px(10), 0, px(6))
                setOnClickListener { open(cls) }
            }
            r.addView(iconDot(ic.first, ic.second), LinearLayout.LayoutParams(px(36), px(36)))
            r.addView(text(label, 15f, ink, bold = true).apply { setPadding(px(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            value?.let { r.addView(text(it, 12f, sub).apply { setPadding(0, 0, px(6), 0) }) }
            r.addView(text("›", 18f, sub))
            c.addView(r)
        }
    }

    private fun weight() {
        val ws = WeightStore(a)
        val c = card(col, { open(WeightActivity::class.java) }, top = 8)
        head(c, R.drawable.ic_ms_monitor_weight_fill, 0xFF5B9BD5.toInt(), "体重", "グラフ ›")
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
