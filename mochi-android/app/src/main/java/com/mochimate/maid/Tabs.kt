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
    /** ホームは1画面(スクロールしない): 大きいリリ・上に吹き出し・右に丸いボタン・下に入力欄。ボタンを押すと下から半分のパネル */
    private val root = object : android.widget.FrameLayout(a) {
        // 高さが決まる(キーボードの動きで1コマずつ変わる)たびに、その同じコマの中でリリと会話の位置を合わせる。
        // あとから直すと1コマ遅れて、ガクッと見えるので
        override fun onMeasure(w: Int, h: Int) {
            onHeight(MeasureSpec.getSize(h))
            super.onMeasure(w, h)
        }
    }.apply {
        // ひらいた時に入力欄が勝手にフォーカスしてキーボードが出ないように
        isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }
    val view: View = root
    private val prefs = Prefs(a)

    // ---------- キーボードを出してもリリの大きさを変えない ----------
    /** キーボードを閉じている時の、いちばん高いホームの高さ */
    private var fullH = 0
    private var kbOpen = false
    /** キーボードで今どれだけ持ち上げているか(0〜1)。キーボードの動きに合わせて少しずつ変わる */
    private var liftT = 0f
    /** キーボードを開ききった時に、ホームがどれだけ低くなるか(分からない時は 0) */
    var kbDrop = 0
    private var side: View? = null

    /** リリはキーボードを閉じた時の大きさのまま(キーボードを出すと、下のほうが入力欄にかくれるだけ) */
    private val screenW get() = if (root.width > 0) root.width else a.resources.displayMetrics.widthPixels

    /** リリは画面いっぱいに大きく、少し左寄り(顔は左に、体の右側に会話がかかる)。
     *  3D は入力欄のうしろ(下の MAID_BOTTOM ぶん)まで描いて、ドレスの下のほうをうすく見せる */
    private fun maidParams(): android.widget.FrameLayout.LayoutParams {
        val bottom = if (heroView is Maid3DView) 0 else px(MAID_BOTTOM)
        return android.widget.FrameLayout.LayoutParams((screenW * 1.1f).toInt(), if (fullH > 0) fullH - px(MAID_TOP) - bottom else -1, Gravity.TOP or Gravity.START).apply {
            topMargin = px(MAID_TOP); if (fullH <= 0) bottomMargin = bottom; marginStart = -(screenW * 0.27f).toInt()
        }
    }
    private val MAID_TOP = 64
    private val MAID_BOTTOM = 120
    /** 会話の欄の下の余白(入力欄の上まで) */
    private fun chatBottom() = px(88)
    private var chatBox: View? = null
    private val sky by lazy { SkyView(a) }

    /** 会話の欄: リリのあごのあたり(高さの 36%)から入力欄の上まで。
     *  キーボードの間は LINE みたいに全体を持ち上げる(リリは顔が上に来るところまで、会話はそのあごの下から) */
    private fun chatParams() = android.widget.FrameLayout.LayoutParams(-1, -1, Gravity.TOP).apply {
        val h = if (fullH > 0) fullH else if (root.height > 0) root.height else a.resources.displayMetrics.heightPixels - px(120)
        val closed = h * 0.36f
        val open = (h * chinAt() - h * hairAt()).coerceAtLeast(px(8).toFloat())
        topMargin = (closed + (open - closed) * liftT).toInt()
        bottomMargin = chatBottom()
    }
    /** リリの髪のてっぺん・あごが、ホームの高さのどのへんにあるか(3D と静止画で少しちがう) */
    private fun hairAt() = if (heroView is Maid3DView) 0.12f else 0.19f
    private fun chinAt() = if (heroView is Maid3DView) 0.40f else 0.41f
    /** キーボードの間、リリを持ち上げる量。キーボードといっしょに上がって、顔が上に来たところで止まる */
    private fun maidLift(): Float = if (fullH <= 0) 0f else fullH * hairAt() * liftT

    private fun onHeight(h: Int) {
        if (h <= 0) return
        val open = fullH > 0 && h < fullH * 0.85f
        if (!open && !kbOpen && h > fullH) {
            fullH = h
            heroView?.let { if (it.parent === root) it.layoutParams = maidParams() }
        }
        kbOpen = open
        // キーボードが上がったぶんだけ(最大で顔が上に来るまで)、リリと会話をいっしょに持ち上げる
        // キーボードと同じ割合で動かす(キーボードが半分まで来たら、リリも半分まで)
        val whole = if (kbDrop > 0) kbDrop.toFloat() else fullH * hairAt()
        val t = if (fullH <= 0) 0f else ((fullH - h) / whole).coerceIn(0f, 1f)
        liftT = t
        heroView?.translationY = -maidLift()
        side?.let { it.alpha = 1f - t; it.visibility = if (t >= 0.95f) View.GONE else View.VISIBLE }
        (chatBox?.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let { lp ->
            val n = chatParams()
            lp.topMargin = n.topMargin; lp.bottomMargin = n.bottomMargin
        }
    }

    fun refresh() {
        MoneyStore(a).applyFixed() // 固定費の日が来ていたら家計簿に入れておく
        // 入力欄だけは作り直さずに残す(キーボードを出したまま続けて話せるように。打ちかけの文字も消えない)
        for (i in root.childCount - 1 downTo 0) if (root.getChildAt(i) !== inputBox) root.removeViewAt(i)
        fun under(v: View, lp: ViewGroup.LayoutParams) = inputBox?.takeIf { it.parent === root }?.let { root.addView(v, root.indexOfChild(it), lp) } ?: root.addView(v, lp)
        sheetViews = null
        // うしろの景色: 時間(朝・昼・夕方・夜)と天気(晴れ・くもり・雨・雪)で変わる。押すとリリが天気を教えてくれる
        val weather = if (prefs.careWeather) WeatherRepository.cachedToday(prefs) else null
        sky.set(SkyView.timeOf(java.time.LocalTime.now()), SkyView.skyOf(weather))
        sky.setOnClickListener {
            if (!prefs.careWeather || waiting) return@setOnClickListener
            ChatStore(a).add(ChatMessage(false, WeatherRepository.line(WeatherRepository.cachedToday(prefs), prefs), System.currentTimeMillis()))
            refresh()
        }
        under(sky, android.widget.FrameLayout.LayoutParams(-1, -1))
        // 左に大きいリリ
        val maid = heroMaid()
        (maid.parent as? ViewGroup)?.removeView(maid)
        under(maid, maidParams())
        maid.translationY = -maidLift()
        // 上: お願い(横いっぱい) → 右上にボタン
        val top = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), px(6), px(12), 0) }
        under(top, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        requests(top)
        // 右上: 今日のメモ・リリの日記・気づき・記録する(横に並べる)
        side = sideButtons().also { it.alpha = 1f - liftT; it.visibility = if (liftT >= 0.95f) View.GONE else View.VISIBLE }
        top.addView(side, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END; topMargin = px(2) })
        // 会話は右に縦1列(上から古い順、いちばん下が最新)。上下にスクロールすると前の会話も見られる。
        // 見えるのはリリのあごの高さから下だけ(顔にかからないように)
        val chatCol = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding((screenW * 0.34f).toInt(), 0, px(12), 0) }
        under(chatCol, chatParams())
        chatBox = chatCol
        val older = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM; setPadding(0, 0, 0, px(4)) }
        val scroll = object : ScrollView(a) {
            // うすく消すのは上のはしだけ
            override fun getBottomFadingEdgeStrength() = 0f
            // いちばん下を見ている間は、高さが変わってもいちばん下のまま(同じコマの中で合わせる)
            private var atBottom = true
            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                val stick = atBottom
                super.onLayout(changed, l, t, r, b)
                if (stick) getChildAt(0)?.let { scrollTo(0, (it.height - height).coerceAtLeast(0)) }
                atBottom = stick
            }
            override fun onScrollChanged(x: Int, y: Int, ox: Int, oy: Int) {
                super.onScrollChanged(x, y, ox, oy)
                val c = getChildAt(0) ?: return
                atBottom = y + height >= c.height - px(8)
            }
        }.apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            // 上のはしは、うすく消えていく
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(px(70))
            addView(older, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        chatCol.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        // いちばん新しい会話が見えるように、下までスクロールしておく
        older.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (b - t != ob - ot) scroll.post { scroll.scrollTo(0, older.height) } }
        val now = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        chatCol.addView(now, LinearLayout.LayoutParams(-1, -2))
        val bubble = talk(older, now)
        maid.setOnClickListener {
            (maid as MaidBody).react()
            bubble?.text = MochiLines.random(prefs.masterName)
        }
                // 下: 入力欄
        val box = inputArea()
        if (box.parent !== root) root.addView(box, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        openSheet?.let { showSheet(it, animate = false) }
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

    // ---------- 右の会話(その日の会話。上下にスクロール、押すとチャット画面) ----------

    /** 最近の会話を、上から古い順に3つ。リリを押した時に言葉を変えられるよう、いちばん新しいリリの吹き出しを返す */
    private fun talk(older: LinearLayout, now: LinearLayout): TextView? {
        val talk = recentTalk()
        val latest = talk.lastOrNull { !it.fromUser }
        val shown = talk
        val openChat = View.OnClickListener { open(ChatActivity::class.java) }
        var plain: TextView? = null
        shown.forEach { m ->
            val newest = m === latest
            val col = older
            // 吹き出しは少し透けさせて、うしろのリリが見えるように
            val bgA = if (newest) 0xF2 else 0xDE
            val lp = LinearLayout.LayoutParams(-2, -2).apply {
                topMargin = px(6); gravity = if (m.fromUser) Gravity.END else Gravity.START
                if (m.fromUser) marginStart = px(20)
            }
            val v: View = when {
                m.image.isNotEmpty() -> ChatPhoto.view(a, m.image, px(120)) ?: return@forEach
                m.voice > 0 && !m.fromUser && m.text != TYPING -> VoiceBubble.view(a, m, if (newest) 15f else 14f).apply {
                    background = round(tint(Color.WHITE, bgA), 18); setPadding(px(12), px(10), px(14), px(10))
                }
                else -> text(if (m.text == TYPING) "…" else m.text, if (newest) 15f else 14f, ink).apply {
                    background = round(tint(if (m.fromUser) 0xFFFFD9E2.toInt() else Color.WHITE, bgA), 18)
                    setPadding(px(13), px(9), px(13), px(9))
                    setLineSpacing(0f, 1.15f)
                    if (newest && m.text != TYPING) plain = this
                }
            }
            if (newest) v.elevation = px(2).toFloat()
            v.setOnClickListener(openChat)
            col.addView(v, lp)
        }
        // 記録をたずねられた時は、返事の下にグラフのカード
        val asked = if (latest != null && !waiting) talk.lastOrNull { it.fromUser && it.time <= latest.time } else null
        asked?.let { ChatChart.kindOf(it.text) }?.let { kind ->
            val recent = talk.filter { it.fromUser && it.time <= asked.time && asked.time - it.time < 30 * 60_000L }.takeLast(4).reversed().map { it.text }
            runCatching { ChatChart.card(a, kind, ChatChart.dateOf(recent)) }.getOrNull()?.let {
                older.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            }
        }
        // 下の小さな文字: さっきの記録を取り消す / 前の会話を見る
        val links = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL or Gravity.END; setPadding(0, px(4), px(4), 0) }
        val undo = lastUndo
        if (undo != null && latest != null && latest.time == lastUndoAt && !waiting) links.addView(text("取り消す", 13f, sub, bold = true).apply {
            setPadding(0, px(4), px(16), px(4))
            setOnClickListener {
                runCatching { undo() }
                lastUndo = null
                ChatStore(a).add(ChatMessage(false, "取り消しました！", System.currentTimeMillis()))
                refresh()
            }
        })
        links.addView(text("前の会話を見る ›", 12f, sub).apply { background = round(tint(Color.WHITE, 0xB3), 10); setPadding(px(8), px(2), px(8), px(2)); setOnClickListener(openChat) })
        now.addView(links, LinearLayout.LayoutParams(-1, -2))
        return plain
    }

    // ---------- 丸いボタン(右上に横並び) ----------

    private fun sideButtons(): View {
        val c = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        fun button(icon: Int, color: Int, label: String, dot: Boolean = false, long: (() -> Unit)? = null, onClick: () -> Unit) {
            val b = android.widget.FrameLayout(a)
            b.addView(android.widget.ImageView(a).apply {
                setImageResource(icon); setColorFilter(Color.WHITE)
                background = circle(color); elevation = px(4).toFloat()
                setPadding(px(14), px(14), px(14), px(14))
                contentDescription = label
            }, android.widget.FrameLayout.LayoutParams(px(56), px(56)))
            if (dot) b.addView(View(a).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xFFE53950.toInt()); setStroke(px(2), Color.WHITE)
                }
                elevation = px(5).toFloat()
            }, android.widget.FrameLayout.LayoutParams(px(16), px(16), Gravity.END or Gravity.TOP))
            val item = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(2), px(4), px(2), px(4))
                addView(b, LinearLayout.LayoutParams(px(60), px(60)))
                // リリに重なっても読めるように、文字に白い下地
                addView(text(label, 11f, ink, bold = true).apply { gravity = Gravity.CENTER; background = round(tint(Color.WHITE, 0xD9), 8); setPadding(px(5), px(1), px(5), px(1)); maxLines = 1 },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(2) })
                setOnClickListener { onClick() }
                long?.let { f -> setOnLongClickListener { f(); true } }
                pressable()
            }
            c.addView(item, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(4) })
        }
        button(R.drawable.ic_ms_edit_note_fill, 0xFFF47230.toInt(), "今日のメモ") { showSheet("memo") }
        button(R.drawable.ic_ms_menu_book_fill, a.getColor(R.color.accent), "リリの日記", dot = diaryNew()) { showSheet("diary") }
        // 気づきが見つかるまでは出さない(「観察中です」のような途中経過は出さない)
        if (runCatching { Insights.find(a, prefs.masterName) }.getOrDefault(emptyList()).isNotEmpty())
            button(R.drawable.ic_ms_lightbulb_fill, 0xFFE59A00.toInt(), "気づき") { showSheet("insight") }
        button(R.drawable.ic_ms_room_service, a.getColor(R.color.navy), "記録する", long = { (a as? MainActivity)?.startVoice() }) {
            (a as? MainActivity)?.openRecordMenu()
        }
        return c
    }

    // ---------- 下の入力欄(ここに打てば、リリがその場で記録して返事する) ----------

    private var inputBox: View? = null
    private var overlayLabel: TextView? = null

    private fun inputArea(): View {
        val running = OverlayService.isRunning
        overlayLabel?.let { l ->
            l.text = if (running) "ホーム画面にいます" else "ホーム画面に呼ぶ"
            l.setTextColor(if (running) Color.parseColor("#2E8B57") else sub)
            l.setTypeface(null, if (running) android.graphics.Typeface.NORMAL else android.graphics.Typeface.BOLD)
        }
        inputBox?.let { return it }
        val c = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), 0, px(12), px(10)) }
        c.addView(text(if (running) "ホーム画面にいます" else "ホーム画面に呼ぶ", 12f, if (running) Color.parseColor("#2E8B57") else sub, bold = !running).apply {
            background = round(tint(Color.WHITE, 0xD9), 10)
            setPadding(px(8), px(2), px(8), px(2))
            setOnClickListener { toggleOverlay() }
            overlayLabel = this
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = px(6); marginStart = px(2) })
        val inputRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        inputRow.addView(android.widget.ImageView(a).apply {
            setImageResource(R.drawable.ic_ms_photo_camera_fill); setColorFilter(a.getColor(R.color.accent))
            background = circle(Color.WHITE); elevation = px(1).toFloat(); setPadding(px(12), px(12), px(12), px(12))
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
            elevation = px(1).toFloat()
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
            // キーボードは閉じない(LINE みたいに、閉じたい時に自分で閉じる)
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
        inputBox = c
        return c
    }

    // ---------- 下から半分だけ出てくるパネル(下にスワイプか、外を押すと閉じる) ----------

    private var openSheet: String? = null
    private var sheetViews: Pair<View, View>? = null

    /** 今日の日記が書けていて、まだ開いていない(日記のボタンに赤い点) */
    private fun diaryNew(): Boolean {
        if (!DaySummary.written(a)) return false
        return a.getSharedPreferences("mochi_home", 0).getString("diary_seen", "") != LocalDate.now().toString()
    }

    private fun showSheet(kind: String, animate: Boolean = true) {
        sheetViews?.let { (d, s) -> root.removeView(d); root.removeView(s) }
        openSheet = kind
        if (kind == "diary" && DaySummary.written(a)) a.getSharedPreferences("mochi_home", 0).edit().putString("diary_seen", LocalDate.now().toString()).apply()
        val dim = View(a).apply { setBackgroundColor(0x59281E2D); setOnClickListener { closeSheet() } }
        val h = if (root.height > 0) (root.height * 0.66f).toInt() else px(470)
        val sheet = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE)
                val r = px(24).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            elevation = px(16).toFloat()
            isClickable = true
        }
        // つまみ + 見出し(ここを下にスワイプで閉じる)
        val head = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(18), px(10), px(18), px(4)) }
        head.addView(View(a).apply { background = round(0xFFDDD3D6.toInt(), 2) }, LinearLayout.LayoutParams(px(40), px(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val title = when (kind) { "memo" -> "今日のメモ"; "diary" -> "リリの日記"; else -> "リリの気づき" }
        head.addView(text(title, 16f, a.getColor(R.color.accent), bold = true).apply { setPadding(0, px(12), 0, 0) })
        sheet.addView(head)
        var startY = 0f
        head.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> startY = e.rawY
                android.view.MotionEvent.ACTION_MOVE -> sheet.translationY = (e.rawY - startY).coerceAtLeast(0f)
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    if (e.rawY - startY > px(70)) closeSheet() else sheet.animate().translationY(0f).setDuration(150).start()
            }
            true
        }
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), px(4), px(12), px(20)) }
        sheet.addView(ScrollView(a).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        when (kind) {
            "memo" -> todayStickers(body)
            "diary" -> diary(body)
            else -> insights(body)
        }
        root.addView(dim, android.widget.FrameLayout.LayoutParams(-1, -1))
        root.addView(sheet, android.widget.FrameLayout.LayoutParams(-1, h, Gravity.BOTTOM))
        sheetViews = dim to sheet
        if (animate) {
            sheet.translationY = h.toFloat()
            sheet.animate().translationY(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            dim.alpha = 0f
            dim.animate().alpha(1f).setDuration(220).start()
        }
    }

    /** パネルを閉じる(開いていなければ false) */
    fun closeSheet(): Boolean {
        val (dim, sheet) = sheetViews ?: return false
        openSheet = null
        sheetViews = null
        dim.animate().alpha(0f).setDuration(180).start()
        sheet.animate().translationY(sheet.height.toFloat().coerceAtLeast(px(400).toFloat())).setDuration(180).withEndAction {
            root.removeView(dim); root.removeView(sheet)
            refresh() // 日記の赤い点を消す
        }.start()
        return true
    }

    // ---------- パネルの中身 ----------

    private var diaryDate: java.time.LocalDate? = null // null = おまかせ(日中は昨日、日記を書いたら今日)

    /** 今日のメモ: 今日ここまでの記録を、小さなグラフのシールで(タップでくわしく) */
    private fun todayStickers(box: LinearLayout) {
        val page = runCatching { Diary.page(a, java.time.LocalDate.now()) }.getOrNull()
        if (page == null || page.stickers.isEmpty()) {
            box.addView(text("まだ記録がありません。リリに話しかけてみてくださいね", 14f, sub).apply { setPadding(px(6), px(8), px(6), px(12)) })
            return
        }
        DiaryUi.stickers(a, box, page.stickers)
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

    private fun insights(box: LinearLayout) {
        val found = runCatching { Insights.find(a, prefs.masterName) }.getOrDefault(emptyList()).take(3)
        for (f in found) {
            val c = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = round(0xFFFFF1D6.toInt(), 20)
                setPadding(px(14), px(12), px(14), px(12))
                setOnClickListener { open(InsightsActivity::class.java) }
            }
            c.addView(iconCircle(R.drawable.ic_ms_lightbulb_fill, 0xFFE59A00.toInt(), 36, 20))
            c.addView(text(f.line, 14f, ink).apply { setPadding(px(12), 0, 0, 0); setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        }
        box.addView(text("気づきをもっと見る ›", 13f, a.getColor(R.color.accent), bold = true).apply {
            gravity = Gravity.END; setPadding(0, px(12), px(6), 0)
            setOnClickListener { open(InsightsActivity::class.java) }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    /** リリからのお願い: まだの準備を、1つずつ小さく(タップで理由を見て設定) */
    private fun requests(parent: LinearLayout) {
        val items = Setup.pending(a, goSettings)
        if (items.isEmpty()) return
        val it = items.first()
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(Color.WHITE, 22)
            setPadding(px(14), px(10), px(8), px(10))
            setOnClickListener { _ ->
                android.app.AlertDialog.Builder(a).setTitle(it.title).setMessage(it.why)
                    .setPositiveButton("設定する") { _, _ -> it.action(a) }
                    .setNegativeButton("あとで", null)
                    .setNeutralButton("いらない") { _, _ -> Setup.dismiss(a, it.key); refresh() }
                    .show()
            }
            pressable()
        }
        c.addView(iconCircle(R.drawable.ic_ms_chat_fill, a.getColor(R.color.accent), 32, 18))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(10), 0, px(8), 0) }
        t.addView(text("リリからのお願い" + if (items.size > 1) "（あと${items.size - 1}つ）" else "", 11f, sub, bold = true))
        t.addView(text(it.title, 14f, ink, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        c.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(text("設定", 13f, Color.WHITE, bold = true).apply {
            background = round(a.getColor(R.color.accent), 16)
            setPadding(px(14), px(7), px(14), px(7))
            setOnClickListener { _ -> it.action(a) }
        })
        parent.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
    }

    // ホームのリリは 1 つだけ作って使い回す(更新のたびに 3D を読み込み直さない)
    private var heroView: View? = null

    private fun heroMaid(): View {
        heroView?.let { return it }
        val v: View = if (!Maid3D.allowed(a)) MochiView(a) else Maid3DView(a, card = true, belowDp = MAID_BOTTOM) {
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

    /** ホームに出す会話: その日(朝4時から)の会話。6時間リリが話していなければ今日のひと言 */
    private fun recentTalk(): List<ChatMessage> {
        val now = System.currentTimeMillis()
        // その日の会話(朝4時で区切る)を全部。スクロールで前のほうも見られる
        val dayStart = java.time.LocalDateTime.now().minusHours(4).toLocalDate().atTime(4, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val recent = ChatStore(a).messages().filter { it.time >= dayStart && !it.text.startsWith("（さっきの記録") }.takeLast(60)
        if (waiting) return recent + listOfNotNull(pendingUser?.let { ChatMessage(true, it, now) }) + ChatMessage(false, TYPING, now)
        // 6時間リリが話していなければ、今日のひと言を最後に
        if (recent.none { !it.fromUser && now - it.time < 6 * 3_600_000L }) return recent + ChatMessage(false, heroLine(), now)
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
