package com.mochimate.maid

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** リリとのチャット画面 */
class ChatActivity : Activity() {

    private lateinit var store: ChatStore
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var send: TextView
    private lateinit var typing: TextView
    private lateinit var maid: LiliFace
    private var waiting = false

    // ---- 声で会話 ----
    private lateinit var mic: android.widget.ImageView
    private lateinit var convBtn: TextView
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    /** 会話モード: リリがしゃべり終わったら、また自動で聞く */
    private var conversation = false
    private var misses = 0
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ChatStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            fitsSystemWindows = true
        }
        setContentView(root)

        // 上: リリ(ふりかえりと同じ大きさ・胸から上)と名前、ボタン
        val top = android.widget.FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFFDE3EA.toInt(), getColor(R.color.bg)),
            )
        }
        maid = LiliFace(this, chinAt = null)
        top.addView(maid, android.widget.FrameLayout.LayoutParams(px(LiliFace.SIZE_W), px(LiliFace.SIZE_H), Gravity.BOTTOM or Gravity.START))
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(14), px(12), px(10))
        }
        side.addView(TextView(this@ChatActivity).apply {
            text = "リリ"; textSize = 20f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true
        })
        typing = TextView(this@ChatActivity).apply { textSize = 12f; setTextColor(getColor(R.color.ink_sub)) }
        side.addView(typing)
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10), 0, 0) }
        convBtn = TextView(this).apply {
            text = "会話モード"
            textSize = 14f
            setTextColor(getColor(R.color.accent))
            paint.isFakeBoldText = true
            setBackgroundResource(R.drawable.button_sub_bg)
            setPadding(px(12), px(6), px(12), px(6))
            setOnClickListener { if (conversation) stopConversation(true) else startConversation() }
        }
        btns.addView(convBtn, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(6) })
        btns.addView(TextView(this).apply {
            text = "📒 ノート"
            textSize = 14f
            setTextColor(getColor(R.color.accent))
            paint.isFakeBoldText = true
            setBackgroundResource(R.drawable.button_sub_bg)
            setPadding(px(12), px(6), px(12), px(6))
            setOnClickListener { showNotebook() }
        })
        side.addView(btns)
        top.addView(side, android.widget.FrameLayout.LayoutParams(-1, -2).apply { marginStart = px(LiliFace.SIZE_W - 6) })
        root.addView(top, LinearLayout.LayoutParams(-1, px(LiliFace.SIZE_H)))
        // キーボードが出ている間は、上を低くして会話を広く見せる(リリは顔まで見える)
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val small = root.height in 1 until (resources.displayMetrics.heightPixels * 0.62f).toInt()
            val h = px(if (small) 104 else LiliFace.SIZE_H)
            val lp = top.layoutParams
            if (lp.height != h) { lp.height = h; top.layoutParams = lp }
        }

        // まんなか: 会話
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(4), px(12), px(12))
        }
        scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // 下: 入力
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(getColor(R.color.card))
            setPadding(px(10), px(8), px(10), px(8))
        }
        mic = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_ms_mic_fill)
            setColorFilter(getColor(R.color.accent))
            setBackgroundResource(R.drawable.button_sub_bg)
            val p = px(9); setPadding(p, p, p, p)
            contentDescription = "声で話しかける"
            setOnClickListener { if (listening) stopListening() else listen() }
        }
        bar.addView(mic, LinearLayout.LayoutParams(px(44), px(44)).apply { marginEnd = px(8) })
        input = EditText(this).apply {
            hint = "リリに話しかける…（マイクで声でもOK）"
            textSize = 16f
            setTextColor(getColor(R.color.ink))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
        }
        bar.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        send = TextView(this).apply {
            text = "送る"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            paint.isFakeBoldText = true
            setBackgroundResource(R.drawable.button_bg)
            gravity = Gravity.CENTER
            setPadding(px(16), px(10), px(16), px(10))
            setOnClickListener { sendMessage() }
        }
        bar.addView(send, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
        root.addView(bar)

        render()
        if (store.messages().isEmpty()) {
            addBubble(ChatMessage(false, "あっ、話しかけてくれるんですか？えへへ、うれしいです！", System.currentTimeMillis()), save = true)
        }
        typing.text = statusText()
        if (intent?.getBooleanExtra(EXTRA_VOICE, false) == true) list.post { startConversation() }
        // ホームの入力欄から来た時: その文をそのまま送る(リリのひと言があれば先に残す)
        val fromHome = intent?.getStringExtra(EXTRA_SEND) != null
        intent?.getStringExtra(EXTRA_SEND)?.let { text ->
            intent.removeExtra(EXTRA_SEND)
            intent.getStringExtra(EXTRA_OPENER)?.let { o ->
                intent.removeExtra(EXTRA_OPENER)
                if (store.messages().lastOrNull()?.text != o) addBubble(ChatMessage(false, o, System.currentTimeMillis()), save = true)
            }
            list.post { sendText(text) }
        }
        // ホーム画面でリリが話しかけて「話す」で来た時: その一言から会話を始める
        val opener = intent?.getStringExtra(EXTRA_OPENER)
        if (opener != null) {
            intent.removeExtra(EXTRA_OPENER)
            addBubble(ChatMessage(false, opener, System.currentTimeMillis()), save = true)
            scrollDown()
        } else if (!fromHome && intent?.getStringExtra(EXTRA_CARE) == null && intent?.getBooleanExtra(EXTRA_VOICE, false) != true) {
            // しばらく(2時間)話していなければ、リリのほうから話しかける
            val last = store.messages().lastOrNull()?.time ?: 0L
            if (System.currentTimeMillis() - last > 2 * 3_600_000L && Prefs(this).aiChat && !waiting) {
                waiting = true
                typing.text = "入力中…"
                LiliBrain.opener(this, "ご主人様が、いまチャットの画面を開きました。") { line ->
                    waiting = false
                    typing.text = statusText()
                    if (line != null && !isFinishing) {
                        addBubble(ChatMessage(false, line, System.currentTimeMillis()), save = true)
                        maid.react()
                        scrollDown()
                        speakReply(listOf(line))
                    }
                }
            }
        }
        // ホーム画面の気づかいから「話を聞いて」で来た時: リリの声かけを会話に残して、続きを AI が話す
        intent?.getStringExtra(EXTRA_CARE)?.let { care ->
            intent.removeExtra(EXTRA_CARE)
            addBubble(ChatMessage(false, care, System.currentTimeMillis()), save = true)
            list.post { sendText(intent.getStringExtra(EXTRA_CARE_ANSWER) ?: "ちょっと話を聞いてほしい") }
        }
    }

    override fun onPause() {
        super.onPause()
        stopConversation(false)
        stopListening()
        MaidVoice.stop()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    // ---------- 声で会話 ----------

    private fun hasMic() = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC && hasMic()) { if (pendingConversation) startConversation() else listen() }
        else if (requestCode == REQ_MIC) typing.text = "マイクの許可がないと、声で話せません…"
    }

    private var pendingConversation = false

    private fun startConversation() {
        if (!hasMic()) { pendingConversation = true; requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MIC); return }
        pendingConversation = false
        conversation = true
        misses = 0
        convBtn.text = "会話をやめる"
        listen()
    }

    private fun stopConversation(say: Boolean) {
        if (!conversation) return
        conversation = false
        convBtn.text = "会話モード"
        stopListening()
        if (say) typing.text = "会話モードをやめました"
    }

    private fun listen() {
        if (waiting) return
        if (!hasMic()) { pendingConversation = false; requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MIC); return }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { typing.text = "このスマホでは音声入力が使えないみたいです…"; stopConversation(false); return }
        MaidVoice.stop()
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { typing.text = "🎙 聞いてます…どうぞ！" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                val k = 1f + (rmsdB.coerceIn(0f, 10f) / 10f) * 0.25f
                mic.scaleX = k; mic.scaleY = k
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { typing.text = "考えてます…" }
            override fun onError(error: Int) {
                setListening(false)
                val noSpeech = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (conversation && noSpeech && ++misses < 2) { listen(); return }
                if (conversation) {
                    stopConversation(false)
                    if (noSpeech) {
                        val bye = "聞こえなかったので、いったんおしまいにしますね。また話しかけてください！"
                        addBubble(ChatMessage(false, bye, System.currentTimeMillis()), save = false); scrollDown()
                        MaidVoice.speak(this@ChatActivity, bye, force = true)
                    }
                }
                typing.text = if (noSpeech) "聞き取れませんでした…" else "音声入力でエラーがありました（$error）"
            }
            override fun onResults(results: Bundle?) {
                setListening(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (text.isEmpty()) { onError(SpeechRecognizer.ERROR_NO_MATCH); return }
                misses = 0
                input.setText(text)
                sendMessage()
            }
            override fun onPartialResults(partial: Bundle?) {
                partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { input.setText(it) }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        setListening(true)
        r.startListening(i)
    }

    private fun stopListening() {
        if (!listening) return
        recognizer?.cancel()
        setListening(false)
    }

    private fun setListening(on: Boolean) {
        listening = on
        mic.setColorFilter(if (on) 0xFFFFFFFF.toInt() else getColor(R.color.accent))
        mic.setBackgroundResource(if (on) R.drawable.button_bg else R.drawable.button_sub_bg)
        if (!on) { mic.scaleX = 1f; mic.scaleY = 1f }
    }

    /** リリの返事を声で言う。会話モードなら、言い終わったらまた聞く */
    private fun speakReply(lines: List<String>) {
        val text = lines.joinToString("\n")
        var next = false
        val goOn = {
            if (!next) {
                next = true
                if (conversation && !isFinishing) list.postDelayed({ if (conversation) listen() }, 400)
            }
        }
        MaidVoice.speakThen(this, text, goOn)
        // 読み上げがうまく動かなかった時のための保険
        list.postDelayed({ goOn() }, 6000L + text.length * 250L)
    }

    private fun render() {
        list.removeAllViews()
        store.messages().forEach { addBubble(it, save = false) }
        scrollDown()
    }

    private fun addBubble(m: ChatMessage, save: Boolean) {
        if (save) store.add(m)
        val tv = TextView(this).apply {
            text = m.text
            textSize = 15f
            setTextColor(getColor(R.color.ink))
            setLineSpacing(0f, 1.15f)
            setPadding(px(12), px(8), px(12), px(8))
            setBackgroundResource(if (m.fromUser) R.drawable.chip_custom_bg else R.drawable.bubble_card_bg)
            maxWidth = px(280)
            if (m.feedback < 0) alpha = 0.55f
            if (!m.fromUser) setOnLongClickListener {
                // 長押しで「いまいち」(リリっぽくない返事を集めて、あとで調整に使う)
                val next = if (m.feedback < 0) 0 else -1
                store.setFeedback(m.time, next)
                alpha = if (next < 0) 0.55f else 1f
                typing.text = if (next < 0) "👎 いまいちな返事として記録しました" else "記録を取り消しました"
                true
            }
        }
        val row = LinearLayout(this).apply {
            gravity = if (m.fromUser) Gravity.END else Gravity.START
            setPadding(0, px(4), 0, px(4))
            val photo = if (m.image.isNotEmpty()) ChatPhoto.view(this@ChatActivity, m.image, px(220)) else null
            if (photo != null) addView(photo)
            else if (m.voice > 0 && !m.fromUser) addView(VoiceBubble.view(this@ChatActivity, m).apply {
                setBackgroundResource(R.drawable.bubble_card_bg)
                setPadding(px(10), px(8), px(14), px(8))
                minimumWidth = px(200)
            }) else addView(tv)
        }
        list.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    /** 記録したよの吹き出し: リリがつけておいたことと、小さく「取り消す」 */
    private fun addRecordCard(s: ChatRecord.Suggestion): String? {
        val done = runCatching { s.save() }.getOrNull() ?: return null
        CareLog.add(this, "話してくれたことを記録しました（" + done.message.substringAfter("！").trim().take(24) + "）")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bubble_card_bg)
            setPadding(px(12), px(8), px(12), px(8))
        }
        val msg = TextView(this).apply { text = done.message; textSize = 15f; setTextColor(getColor(R.color.ink)); maxWidth = px(220) }
        box.addView(msg)
        val undo = TextView(this).apply {
            text = "取り消す"; textSize = 13f; setTextColor(getColor(R.color.ink_sub))
            setPadding(px(12), px(4), 0, px(4))
            setOnClickListener {
                runCatching { done.undo() }
                msg.text = "取り消しました！"
                store.add(ChatMessage(false, "（さっきの記録は取り消しました）", System.currentTimeMillis()))
                visibility = View.GONE
            }
        }
        box.addView(undo)
        list.addView(LinearLayout(this).apply { gravity = Gravity.START; setPadding(0, px(4), 0, px(4)); addView(box) }, LinearLayout.LayoutParams(-1, -2))
        maid.react()
        scrollDown()
        return done.message
    }

    private fun scrollDown() = scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty() || waiting) return
        input.setText("")
        sendText(text)
    }

    private fun sendText(text: String) {
        Absence.touch(this)
        // 自分の吹き出しは保存せずに表示だけ(保存は LiliBrain がする)
        addBubble(ChatMessage(true, text, System.currentTimeMillis()), save = false)
        scrollDown()
        // 記録できそうなこと(お金・ごはん・体重・予定・やること)なら、リリが「つけておきますか？」と聞く
        Thread {
            // 記録係: 会話の流れから、つける・直す・消すを判断(体調・気分も)
            val sugs = runCatching { ChatRecord.detectAll(applicationContext, text) }.getOrDefault(emptyList())
            list.post {
                if (isFinishing) return@post
                val did = sugs.mapNotNull { sg -> addRecordCard(sg) }
                // 記録したことをリリに伝えてから、返事をもらう
                LiliBrain.reply(this, text, did.joinToString("／").ifEmpty { null }) { lines -> showLines(lines) }
                // 会話の記録の順番: ご主人様の発言 → 記録のお知らせ → リリの返事
                did.forEach { m -> store.add(ChatMessage(false, m, System.currentTimeMillis())) }
            }
        }.start()
        waiting = true
        send.isEnabled = false
        typing.text = "入力中…"
    }

    /** 人がチャットするみたいに、少し間をあけて1行ずつ出す */
    private fun showLines(lines: List<String>) {
        speakReply(lines)
        var delay = 300L
        val now = System.currentTimeMillis()
        lines.forEachIndexed { i, line ->
            list.postDelayed({
                if (isFinishing) return@postDelayed
                addBubble(ChatMessage(false, line, now + i), save = false)
                maid.react()
                scrollDown()
                if (i == lines.lastIndex) {
                    waiting = false
                    send.isEnabled = true
                    typing.text = if (conversation) "🔊 リリが話しています…" else statusText()
                }
            }, delay)
            delay += 500L + line.length * 35L
        }
    }

    private fun showNotebook() {
        val edit = EditText(this).apply {
            setText(store.notebook)
            hint = "まだ何も書いていません。リリと話すと、少しずつ覚えていきます"
            textSize = 14f
            minLines = 6
            gravity = Gravity.TOP
        }
        val box = LinearLayout(this).apply { setPadding(px(20), px(8), px(20), 0); addView(edit, LinearLayout.LayoutParams(-1, -2)) }
        AlertDialog.Builder(this)
            .setTitle("📒 ご主人様ノート")
            .setMessage("リリが覚えていることです。まちがいは直したり消したりできます。")
            .setView(box)
            .setPositiveButton("保存") { _, _ -> store.notebook = edit.text.toString() }
            .setNeutralButton("会話の記録を消す") { _, _ ->
                AlertDialog.Builder(this).setMessage("これまでの会話の記録を消しますか？（ノートは残ります）")
                    .setPositiveButton("消す") { _, _ -> store.clear(); render() }
                    .setNegativeButton("やめる", null).show()
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun statusText(): String {
        val p = Prefs(this)
        return when {
            p.aiKey.isNullOrBlank() -> "AIなし（決まった返事）・APIキーは設定タブで"
            !p.aiChat -> "AIオフ（決まった返事・0円）"
            else -> "オンライン（AI）"
        }
    }

    companion object {
        /** true なら、開いたらすぐ声で会話を始める */
        const val EXTRA_VOICE = "voice"
        const val EXTRA_CARE = "care"
        const val EXTRA_OPENER = "opener"
        /** ホームの入力欄から来た時: この文を送る */
        const val EXTRA_SEND = "send"
        const val EXTRA_CARE_ANSWER = "care_answer"
        private const val REQ_MIC = 7304
    }

}
