package com.mochimate.maid

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * はじめて開いた人だけが見る「であい」。
 * 夜の部屋のドアを開けると、光の中からリリが歩いてきて、あいさつ → 名前をカードに書いて教える → ホームへ。
 * お世話してほしいことは、はじめは 天気・お金・予定(あとで設定から変えられる)。
 * 許可のお願いは、ホームの上の帯から(Setup)。
 */
class MeetActivity : Activity() {

    companion object {
        private const val BIG = 1.6f
        private const val TOP = 0.3f
        /** 設定から「もう一度見る」で開いた時(名前やお世話の設定は書きかえない) */
        const val EXTRA_TRY = "try"
        private const val INTRO1 = 41
        private const val INTRO2 = 42
    }

    private val trial by lazy { intent.getBooleanExtra(EXTRA_TRY, false) }


    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private lateinit var root: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var maidBox: FrameLayout
    private var maid3d: Maid3DView? = null
    private var maid2d: MochiView? = null
    private lateinit var door: DoorView
    private lateinit var doorUi: LinearLayout
    private lateinit var bubble: TextView
    private lateinit var bottom: LinearLayout
    private lateinit var hint: TextView
    private lateinit var nameUi: LinearLayout
    private lateinit var nameInput: EditText

    private var step = 0  // 0=ドア 1=歩いてくる 2=あいさつ 3=名前 4=おわり
    private var ready3d = false
    private var opened = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF2A1F33.toInt()
        root = FrameLayout(this)
        setContentView(root)

        // ---- 奥: 光の部屋とリリ ----
        stage = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(0xFFFFF7E8.toInt(), 0xFFFDE3EA.toInt(), 0xFFE9C4D2.toInt())
                gradientRadius = resources.displayMetrics.heightPixels * 0.62f
                setGradientCenter(0.5f, 0.33f)
            }
        }
        root.addView(stage, FrameLayout.LayoutParams(-1, -1))
        stage.addView(Sparkles(this), FrameLayout.LayoutParams(-1, -1))
        maidBox = FrameLayout(this).apply { clipChildren = false }
        stage.addView(maidBox, FrameLayout.LayoutParams(-1, -1))
        putMaid()

        // あいさつの吹き出しと「タップしてつづける」
        bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        bubble = TextView(this).apply {
            textSize = 16f
            setTextColor(getColor(R.color.ink))
            setLineSpacing(0f, 1.2f)
            setPadding(px(18), px(14), px(18), px(14))
            background = GradientDrawable().apply { cornerRadius = 18 * d; setColor(0xF5FFFFFF.toInt()); setStroke(px(2), getColor(R.color.accent)) }
            alpha = 0f
        }
        bottom.addView(bubble, LinearLayout.LayoutParams(-1, -2))
        hint = TextView(this).apply { text = "タップしてつづける"; textSize = 12f; setTextColor(0xFFAA7788.toInt()); gravity = Gravity.CENTER; alpha = 0f; setPadding(0, px(12), 0, 0) }
        bottom.addView(hint)
        stage.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(px(24), 0, px(24), px(48)) })

        // 名前を教えるカード
        nameUi = buildNameUi()
        stage.addView(nameUi, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(px(28), 0, px(28), px(40)) })

        stage.setOnClickListener {
            when (step) {
                2 -> askName()
                INTRO1 -> intro2()
                INTRO2 -> { hint.animate().alpha(0f).setDuration(200).start(); showCares() }
            }
        }

        // ---- 手前: 夜の部屋のドア ----
        door = DoorView(this)
        root.addView(door, FrameLayout.LayoutParams(-1, -1))
        doorUi = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        doorUi.addView(TextView(this).apply {
            text = "今日から、あなたの部屋に\nメイドがやってきます"
            textSize = 16f
            letterSpacing = 0.12f
            setLineSpacing(0f, 1.5f)
            gravity = Gravity.CENTER
            setTextColor(0xFFFFE3EA.toInt())
        })
        doorUi.addView(pill("ドアを開ける") { openDoor() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(40) })
        root.addView(doorUi, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = px(64) })
    }

    // ---------- リリ ----------

    private fun putMaid() {
        if (Maid3D.allowed(this)) {
            // ホームと同じ、ふとももから上の大きいリリ
            val v = Maid3DView(this, card = true, belowDp = 120) { main.post { use2d() } }
            v.onReady = { ready3d = true; if (opened && step == 1) appear() }
            maid3d = v
            maidBox.addView(v, maidParams())
        } else use2d()
        maidBox.pivotX = resources.displayMetrics.widthPixels / 2f
        maidBox.pivotY = maidBoxHeight() * 0.6f
        maidBox.scaleX = 0.92f; maidBox.scaleY = 0.92f
        maidBox.alpha = 0f
    }

    private fun maidBoxHeight() = resources.displayMetrics.heightPixels * 0.7f

    /** ホームのリリより大きく(顔が画面の上のほうに来るように)。真ん中に置く */
    private fun maidParams(): FrameLayout.LayoutParams {
        val w = resources.displayMetrics.widthPixels
        val h0 = resources.displayMetrics.heightPixels
        // 高さは決めておく(キーボードが出ても小さくならないように。下のほうが隠れるだけ)
        return FrameLayout.LayoutParams((w * BIG).toInt(), (h0 * BIG).toInt(), Gravity.TOP or Gravity.START).apply {
            topMargin = -(h0 * TOP).toInt(); marginStart = -(w * (BIG - 1f) / 2f).toInt()
        }
    }

    private fun use2d() {
        maid3d?.let { maidBox.removeView(it); it.release() }
        maid3d = null
        ready3d = false
        if (maid2d == null) {
            val m = MochiView(this)
            maid2d = m
            maidBox.addView(m, maidParams())
        }
        if (opened && step == 1) appear()
    }

    private fun react() { maid3d?.react() ?: maid2d?.react() }

    // ---------- 流れ ----------

    private fun openDoor() {
        if (opened) return
        opened = true
        doorUi.animate().alpha(0f).setDuration(300).start()
        door.open {
            door.animate().alpha(0f).setDuration(700).withEndAction { door.visibility = View.GONE }.start()
            step = 1
            // 3D がまだ用意できていなければ、少しだけ待つ(だめなら絵のリリ)
            if (maid3d == null || ready3d) appear()
            else main.postDelayed({ if (step == 1 && !shown) use2d() }, 6000)
        }
    }

    private var shown = false

    /** 光の中から、ふわっとリリがあらわれる */
    private fun appear() {
        if (shown) return
        shown = true
        maidBox.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(1100).setInterpolator(DecelerateInterpolator()).start()
        main.postDelayed({ arrive() }, 1000)
    }

    private fun arrive() {
        step = 2
        maid3d?.play("wave") ?: maid2d?.react()
        val hello = "はじめまして！今日からお世話係をさせてもらう、メイドのリリです。"
        say(hello)
        if (MaidVoice.allowed(this) && MaidVoice.hasClip(this, hello)) MaidVoice.speak(this, hello)
        main.postDelayed({ if (step == 2) hint.animate().alpha(1f).setDuration(500).start() }, 1600)
    }

    private fun askName() {
        step = 3
        hint.animate().alpha(0f).setDuration(200).start()
        say("なんて呼んだらいいですか？", -px(250).toFloat())
        nameUi.visibility = View.VISIBLE
        nameUi.alpha = 0f
        nameUi.animate().alpha(1f).setDuration(500).setStartDelay(300).start()
    }

    private var name = ""

    private fun decide() {
        if (step != 3) return
        name = nameInput.text.toString().trim().ifEmpty { "ご主人様" }
        step = 4
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(nameInput.windowToken, 0)
        nameUi.animate().alpha(0f).setDuration(300).withEndAction { nameUi.visibility = View.GONE }.start()
        if (!trial) Prefs(this).masterName = name
        react()
        say("${name}ですね！よろしくお願いします、${name}♪", 0f)
        main.postDelayed({ intro1() }, 2600)
    }

    // ---------- 自己紹介(名前を聞いたあと、できることを選ぶ前に) ----------

    private fun intro1() {
        step = INTRO1
        say("わたしは、${name}の身の回りのお世話をするメイドです。お金や予定のこと、ごはんの記録なんかを、いっしょにやっていきますね。")
        showHint(INTRO1)
    }

    private fun intro2() {
        step = INTRO2
        hint.animate().alpha(0f).setDuration(150).start()
        react()
        say("それに、ただお話ししたい時も、いつでも話しかけてくださいね。同じお部屋で、のんびり過ごしましょう♪")
        showHint(INTRO2)
    }

    /** 少ししたら「タップしてつづける」を出す */
    private fun showHint(at: Int) {
        main.postDelayed({ if (step == at) hint.animate().alpha(1f).setDuration(500).start() }, 1600)
    }

    // ---------- わたしにできること ----------

    private data class Care(val key: String, val label: String, val what: String)

    // what: ボタンを押した時にリリが話す説明(実際にしていることだけ)
    private val cares = listOf(
        Care("weather", "☀️ 天気", "ホーム画面に出てきた時や朝のあいさつで、今日のお天気と気温をお伝えします。雨の日は「傘を忘れずに」って言いますね。"),
        Care("money", "💰 お金", "使ったお金を、話しかけるかレシートを撮るだけで家計簿につけます。PayPay などの支払いは自動でつけることもできて、夜には今日使った金額をお知らせします。"),
        Care("schedule", "📅 予定", "予定を教えてくれたら覚えておいて、時間の前にお知らせします。朝は今日の予定、夜は明日の予定もお伝えしますね。"),
        Care("calorie", "🍙 カロリー", "食べたものを話すか写真を撮ってくれたら、カロリーを計算してつけます。夜には、今日のごはんをいっしょにふり返りますね。"),
        Care("weight", "⚖️ 体重", "体重をつけてくれたら記録しておいて、前からどれくらい変わったかをお伝えします。"),
        Care("condition", "😊 調子", "朝に「今日の調子はどうですか？」って聞いて、記録しておきます。調子に合わせて、声のかけ方も変えますね。"),
        Care("garbage", "🗑️ ゴミの日", "ゴミの日を登録しておくと、前の日の夜と当日の朝にお知らせします。"),
        Care("focus", "⏱️ 集中", "集中タイマーを動かしている間は、静かに見守ります。集中した時間も記録しておきますね。"),
        Care("screen", "📱 スマホ時間", "スマホを使った時間を見て、使いすぎの時はお知らせします。画面がついていた時間から、寝た時間・起きた時間も記録しますね。"),
        Care("home", "🏠 おかえり", "おうちの Wi-Fi と場所を覚えて、帰ってきた時に「おかえりなさい」って言います。帰った時間も記録しますね。"),
    )
    // はじめは何も選ばない(押すと説明を聞きながら選べる)
    private val picked = linkedSetOf<String>()
    private lateinit var careUi: LinearLayout

    private fun showCares() {
        step = 5
        careUi = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; alpha = 0f }
        val flow = FlowLayout(this)
        fun draw() {
            flow.removeAllViews()
            cares.forEach { c ->
                val on = c.key in picked
                flow.addView(chip((if (on) "✓ " else "") + c.label, on) {
                    if (!picked.remove(c.key)) picked.add(c.key)
                    draw()
                    if (c.key in picked) { react(); say(c.what) } else say("${c.label.substringAfter(" ")}は、なしにしておきますね。")
                })
            }
        }
        draw()
        careUi.addView(flow, LinearLayout.LayoutParams(-2, -2))
        careUi.addView(pill("これでお願い！") { confirmCares() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(14) })
        stage.addView(careUi, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(px(14), 0, px(14), px(24)) })
        say("わたし、こんなお世話ができるんです！ボタンを押すと、なにをするか説明しますね。してほしいことを、えらんでください♪")
        careUi.post { bottom.translationY = -(careUi.height + px(24) + px(10) - px(48)).toFloat(); careUi.animate().alpha(1f).setDuration(400).start() }
    }

    private fun confirmCares() {
        if (step != 5) return
        step = 6
        careUi.animate().alpha(0f).setDuration(300).withEndAction { stage.removeView(careUi) }.start()
        if (!trial) finishSetup()
        react()
        say(if (picked.isEmpty()) "わかりました！してほしいことができたら、設定タブからいつでもえらべますよ。" else "まかせてください！", 0f)
        main.postDelayed({ askOverlay() }, 1600)
    }

    // ---------- ホーム画面に出る許可 ----------

    private var pickUi: LinearLayout? = null
    private var onReturn: (() -> Unit)? = null

    private fun choose(options: List<String>, onPick: (String) -> Unit) {
        pickUi?.let { stage.removeView(it) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; alpha = 0f }
        options.forEachIndexed { i, o ->
            val v = if (i == 0) pill(o) { pick(o, onPick) } else chip(o, false) { pick(o, onPick) }.apply { textSize = 16f; setPadding(px(28), px(13), px(28), px(13)) }
            row.addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = px(10) })
        }
        pickUi = row
        stage.addView(row, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = px(40) })
        row.post { bottom.translationY = -(row.height + px(40) + px(14) - px(48)).toFloat(); row.animate().alpha(1f).setDuration(300).start() }
    }

    private fun pick(o: String, onPick: (String) -> Unit) {
        pickUi?.let { stage.removeView(it) }
        pickUi = null
        onPick(o)
    }

    private fun askOverlay() {
        if (android.provider.Settings.canDrawOverlays(this)) { wrapUp(); return }
        say("ひとつお願いがあって…わたし、ホーム画面にいるために「ほかのアプリの上に重ねて表示」の許可が必要なんです。設定が開くので、「もちもちメイド」をオンにして戻ってきてくださいね。")
        choose(listOf("許可しにいく", "あとで")) { a ->
            if (a == "あとで") { say("わかりました。設定タブからいつでもできますよ！", 0f); main.postDelayed({ wrapUp() }, 2200); return@choose }
            onReturn = {
                val ok = android.provider.Settings.canDrawOverlays(this)
                say(if (ok) "ありがとうございます！これでホーム画面に行けます♪" else "あれ、まだみたいです…あとで設定タブからでも大丈夫ですよ。", 0f)
                main.postDelayed({ wrapUp() }, 2200)
            }
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
        }
    }

    override fun onResume() {
        super.onResume()
        onReturn?.let { onReturn = null; main.postDelayed({ it() }, 400) }
    }

    private fun wrapUp() {
        step = 7
        react()
        say("準備できました！これからよろしくお願いしますね、$name♪")
        choose(listOf("ホームへ")) { goHome() }
    }

    /** はじめの設定をすませる(これまでのはじめての会話と同じ内容) */
    private fun finishSetup() {
        val p = Prefs(this)
        p.masterName = name
        p.careWeather = "weather" in picked
        p.careCalorie = "calorie" in picked
        p.careWeight = "weight" in picked
        p.careCondition = "condition" in picked
        p.careMoney = "money" in picked
        p.careSchedule = "schedule" in picked
        p.careGarbage = "garbage" in picked
        p.careFocus = "focus" in picked
        p.careScreenTime = "screen" in picked
        if ("home" !in picked) p.homeEnabled = false
        with(Setup) { this@MeetActivity.homePending = "home" in picked }
        val store = ChatStore(this)
        val list = cares.filter { it.key in picked }.joinToString("・") { it.label.substringAfter(" ") }
        val lines = "呼び方：$name\nお世話していること：$list"
        store.notebook = if (store.notebook.isBlank()) lines else store.notebook + "\n（はじめの会話より）\n" + lines
        // 記録の画面は、話しているうちに少しずつ出てくる(最初は見せない)
        Growth.setStage(this, Growth.NEW)
        p.onboarded = true
        p.meetDay = java.time.LocalDate.now().toEpochDay()
        GarbageAlarm.schedule(this)
        ScheduleAlarm.schedule(this)
    }

    private fun say(text: String, y: Float = bottom.translationY) {
        bubble.animate().cancel()
        bubble.alpha = 0f
        bubble.text = text
        bottom.translationY = y
        bubble.animate().alpha(1f).setDuration(350).start()
    }

    private fun goHome() {
        if (isFinishing) return
        // ホームに着いたら、ホームの使い方を案内する(もう一度見る時も)
        Prefs(this).homeTourPending = true
        if (trial) { finish(); return }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        maid3d?.release()
        maid3d = null
        super.onDestroy()
    }

    // ---------- 部品 ----------

    private fun buildNameUi(): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(20), px(20), px(20), px(16))
            background = GradientDrawable().apply { cornerRadius = 12 * d; setColor(0xFFFFFDF8.toInt()); setStroke(px(1), 0xFFF0D6DC.toInt()) }
            elevation = 8 * d
        }
        card.addView(TextView(this).apply { text = "✿ リリに教える ✿"; textSize = 12f; letterSpacing = 0.15f; setTextColor(0xFFC85A70.toInt()) })
        nameInput = EditText(this).apply {
            hint = "ご主人様"
            textSize = 22f
            gravity = Gravity.CENTER
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(16))
            imeOptions = EditorInfo.IME_ACTION_DONE
            setTextColor(getColor(R.color.ink))
            setHintTextColor(0xFFCCBBBB.toInt())
            background = GradientDrawable().apply { setColor(0) }
            setPadding(0, px(10), 0, px(6))
            setOnEditorActionListener { _, _, _ -> decide(); true }
        }
        card.addView(nameInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        card.addView(View(this).apply { setBackgroundColor(0xFFE8A0AE.toInt()) }, LinearLayout.LayoutParams(-1, px(2)).apply { setMargins(px(10), 0, px(10), 0) })
        card.addView(TextView(this).apply { text = "あとから変えられます"; textSize = 11f; setTextColor(0xFFAA9999.toInt()); setPadding(0, px(8), 0, 0) })
        box.addView(card, LinearLayout.LayoutParams(-1, -2))
        box.addView(pill("これでよろしくね") { decide() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(24) })
        return box
    }

    private fun chip(t: String, on: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(if (on) 0xFFFFFFFF.toInt() else getColor(R.color.ink))
        paint.isFakeBoldText = on
        setPadding(px(13), px(8), px(13), px(8))
        background = GradientDrawable().apply {
            cornerRadius = 20 * d
            setColor(if (on) getColor(R.color.accent) else 0xF2FFFFFF.toInt())
            setStroke(px(1), if (on) getColor(R.color.accent) else 0xFFE8A0AE.toInt())
        }
        setOnClickListener { onClick() }
    }

    private fun pill(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t
        textSize = 16f
        paint.isFakeBoldText = true
        setTextColor(0xFFFFFFFF.toInt())
        gravity = Gravity.CENTER
        setPadding(px(36), px(14), px(36), px(14))
        background = GradientDrawable().apply { cornerRadius = 30 * d; setColor(getColor(R.color.accent)) }
        elevation = 6 * d
        setOnClickListener { onClick() }
    }

    /** 夜の部屋と、光がもれるドア。open() で扉がひらいて、光が広がる */
    private class DoorView(c: Context) : View(c) {
        private val dp = c.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var openAmt = 0.18f   // 0=閉じている 1=全開
        private var glowAmt = 0f      // 光が画面に広がる
        private val arch = Path()

        fun open(then: () -> Unit) {
            ValueAnimator.ofFloat(openAmt, 1f).apply {
                duration = 900
                interpolator = DecelerateInterpolator()
                addUpdateListener { openAmt = it.animatedValue as Float; invalidate() }
                start()
            }
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 700
                startDelay = 600
                addUpdateListener { glowAmt = it.animatedValue as Float; invalidate() }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { then() }
                })
                start()
            }
        }

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            // 夜の部屋
            p.shader = RadialGradient(w / 2, h * 0.42f, h * 0.7f, 0xFF5A4060.toInt(), 0xFF2A1F33.toInt(), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w, h, p)
            // ドアの形(上が丸いアーチ)
            val dw = 170 * dp; val dh = 300 * dp
            val l = (w - dw) / 2; val t = h * 0.36f - dh / 2
            arch.reset()
            arch.moveTo(l, t + dh)
            arch.lineTo(l, t + dw / 2)
            arch.arcTo(RectF(l, t, l + dw, t + dw), 180f, 180f)
            arch.lineTo(l + dw, t + dh)
            arch.close()
            // もれる光
            val glowR = (dh * 0.9f) + glowAmt * h
            p.shader = RadialGradient(w / 2, t + dh * 0.55f, glowR, intArrayOf(0x88FFD9B0.toInt(), 0x00FFD9B0), null, Shader.TileMode.CLAMP)
            cv.drawCircle(w / 2, t + dh * 0.55f, glowR, p)
            // ドアの向こう(光)
            p.shader = LinearGradient(0f, t, 0f, t + dh, 0xFFFFE9C4.toInt(), 0xFFFFC9D6.toInt(), Shader.TileMode.CLAMP)
            cv.drawPath(arch, p)
            p.shader = null
            // 扉(左の蝶番で手前にひらく → 見える幅がせまくなる)
            val leaf = dw * (1f - openAmt)
            if (leaf > 1f) {
                cv.save()
                cv.clipPath(arch)
                p.color = 0xFF7A5468.toInt()
                cv.drawRect(l, t, l + leaf, t + dh, p)
                p.color = 0xFFE8C27A.toInt()
                cv.drawCircle(l + leaf - 18 * dp, t + dh * 0.58f, 5 * dp, p)
                cv.restore()
            }
            // 最後は光が画面いっぱいに
            if (glowAmt > 0f) {
                p.color = ((glowAmt * glowAmt * 255).toInt() shl 24) or 0xFFF3EA
                cv.drawRect(0f, 0f, w, h, p)
            }
        }
    }

    /** ゆっくり舞うキラキラ */
    private class Sparkles(c: Context) : View(c) {
        private val dp = c.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER }
        private val seeds = List(9) { floatArrayOf(Math.random().toFloat(), Math.random().toFloat(), Math.random().toFloat()) }
        private val start = System.currentTimeMillis()
        override fun onDraw(cv: Canvas) {
            val t = (System.currentTimeMillis() - start) / 1000f
            for ((i, s) in seeds.withIndex()) {
                val y = ((s[1] - t * (0.02f + s[2] * 0.03f)) % 1f + 1f) % 1f
                val x = s[0] + 0.02f * kotlin.math.sin(t * 0.8f + i)
                val a = (0.35f + 0.45f * kotlin.math.sin(t * 1.5f + i * 1.7f)).coerceIn(0f, 1f)
                p.alpha = (a * 255).toInt()
                p.textSize = (12 + s[2] * 12) * dp
                p.setShadowLayer(6 * dp, 0f, 0f, 0xFFFFB3C6.toInt())
                cv.drawText(if (i % 2 == 0) "✦" else "✧", x * width, y * height * 0.75f, p)
            }
            postInvalidateOnAnimation()
        }
    }
}
