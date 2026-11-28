package com.mochimate.maid

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** おうちの家電(SwitchBot)をつなぐ・動かす画面 */
class SmartHomeActivity : MochiActivity() {

    private lateinit var col: LinearLayout
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()
    private var devices: List<SmartHome.Device> = emptyList()
    private var loadError: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(4), px(16), px(24)) }
        setContentView(ScrollView(this).apply { addView(col) })
        render()
        if (SmartHome.linked(this)) load()
    }

    private fun load() {
        SmartHome.devices(this) { r ->
            r.onSuccess { devices = it; loadError = null }.onFailure { loadError = it.message }
            render()
        }
    }

    private var tvs: List<TvControl.Tv>? = null
    private var searching = false

    private fun renderTv() {
        val c = card()
        c.addView(title("テレビ（同じWi-Fi）"))
        val tv = TvControl.saved(this)
        if (tv != null) {
            c.addView(sub("つながっているテレビ：${tv.label}"))
            c.addView(row(
                "YouTubeを開く" to { TvControl.openYouTube(this) { r -> result(r); render() } },
                "音量−" to { TvControl.volume(this, -3) { r -> r.onSuccess { toast("音量 $it") }.onFailure { toast(it.message ?: "") } } },
                "音量＋" to { TvControl.volume(this, 3) { r -> r.onSuccess { toast("音量 $it") }.onFailure { toast(it.message ?: "") } } },
            ).apply { setPadding(0, px(8), 0, 0) })
            // 動画の URL を貼って再生
            val url = EditText(this).apply { hint = "YouTube の URL を貼る"; inputType = InputType.TYPE_TEXT_VARIATION_URI; setSingleLine() }
            c.addView(url, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            c.addView(button("この動画をテレビで再生") {
                val id = TvControl.videoIdFrom(url.text.toString())
                if (id == null) { toast("YouTube の URL を貼ってね"); return@button }
                TvControl.playVideo(this, id) { r -> result(r); render() }
            }, LinearLayout.LayoutParams(-1, px(44)).apply { topMargin = px(6) })
            c.addView(sub("YouTube アプリで動画の「共有」→「もちもちメイド」でも、テレビで再生できます。"))
            c.addView(row(
                "消音" to { TvControl.mute(this, true, ::result) },
                "消音をやめる" to { TvControl.mute(this, false, ::result) },
            ).apply { setPadding(0, px(6), 0, 0) })
            c.addView(sub(listOfNotNull(
                if (tv.appUrl == null) "・このテレビは YouTube を開く操作に対応していないみたいです" else null,
                if (tv.renderingControl == null) "・このテレビは音量の操作に対応していないみたいです" else null,
                "・電源のオン/オフは、メーカーごとのつなぎ方を調べて追加します",
            ).joinToString("\n")))
        } else {
            c.addView(sub("スマホと同じWi-Fiにつながっているテレビを探します。テレビの電源を入れてから押してね。"))
        }
        c.addView(button(if (searching) "さがしています…" else "テレビをさがす") {
            if (searching) return@button
            searching = true; render()
            TvControl.discover(this) { found -> searching = false; tvs = found; render() }
        }, LinearLayout.LayoutParams(-1, px(44)).apply { topMargin = px(10) })
        tvs?.let { found ->
            if (found.isEmpty()) {
                c.addView(sub("見つかりませんでした。\n・テレビの電源が入っているか\n・スマホと同じWi-Fiか（「ゲスト用」のWi-Fiだと見つかりません）\n・ルーターの「プライバシーセパレーター」がオフか\nを確かめてね。\n\nテレビの設定の「ネットワーク」に出ている IP アドレス（例: 192.168.1.23）を入れて、直接さがすこともできます。"))
                val ip = EditText(this).apply { hint = "テレビの IP アドレス"; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine() }
                c.addView(ip, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
                c.addView(button("この IP をさがす") {
                    val v = ip.text.toString().trim()
                    if (!Regex("\\d+\\.\\d+\\.\\d+\\.\\d+").matches(v)) { toast("IP アドレスの形で入れてね"); return@button }
                    searching = true; render()
                    TvControl.probe(this, v) { t -> searching = false; tvs = listOfNotNull(t); render() }
                }, LinearLayout.LayoutParams(-1, px(44)).apply { topMargin = px(8) })
            }

            found.forEach { t ->
                c.addView(TextView(this).apply {
                    text = "📺 ${t.label}\n" + listOfNotNull(if (t.appUrl != null) "YouTube○" else null, if (t.renderingControl != null) "音量○" else null).joinToString(" ") + "　→ タップでこのテレビにする"
                    textSize = 14f; setTextColor(getColor(R.color.ink))
                    setBackgroundResource(R.drawable.option_bg)
                    setPadding(px(12), px(10), px(12), px(10))
                    setOnClickListener { TvControl.save(this@SmartHomeActivity, t); tvs = null; render(); toast("このテレビにしました！") }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            }
        }
    }

    private fun render() {
        col.removeAllViews()
        renderTv()
        if (TvControl.lastLog.isNotEmpty()) (col.getChildAt(0) as? LinearLayout)?.addView(sub("しらべた記録：\n" + TvControl.lastLog).apply { textSize = 11f })
        if (!SmartHome.linked(this)) { renderConnect(); return }

        // すぐ動かす
        val quick = card()
        quick.addView(title("すぐ動かす"))
        val ac = SmartHome.role(this, "aircon")
        val li = SmartHome.role(this, "light")
        if (ac == null && li == null) quick.addView(sub("下の一覧で「エアコン」「照明」を選ぶと、ここから動かせます。声でも「エアコンつけて」で動きます。"))
        ac?.let { (_, name) ->
            quick.addView(sub("エアコン（$name）").apply { setPadding(0, px(8), 0, px(4)) })
            quick.addView(row(
                "冷房 26℃" to { SmartHome.aircon(this, true, SmartHome.AcMode.COOL, 26, ::result) },
                "暖房 22℃" to { SmartHome.aircon(this, true, SmartHome.AcMode.HEAT, 22, ::result) },
                "消す" to { SmartHome.aircon(this, false, done = ::result) },
            ))
        }
        li?.let { (_, name) ->
            quick.addView(sub("照明（$name）").apply { setPadding(0, px(10), 0, px(4)) })
            quick.addView(row(
                "つける" to { SmartHome.light(this, true, ::result) },
                "消す" to { SmartHome.light(this, false, ::result) },
            ))
        }

        // おまかせ
        val auto = card()
        auto.addView(title("リリにおまかせ"))
        auto.addView(sub("場所と、いつもの生活リズムに合わせて、言われる前に動かします。暑い日・寒い日かどうかは、天気で判断します。"))
        auto.addView(sub("エアコン").apply { setPadding(0, px(10), 0, 0); paint.isFakeBoldText = true })
        auto.addView(check("帰り道、家の1.5km手前でつけておく", SmartHome.acOnNear(this)) { SmartHome.setAcOnNear(this, it) })
        auto.addView(check("家に着いた時につける（まだついていなければ）", SmartHome.autoOnOnArrive(this)) { SmartHome.setAutoOnOnArrive(this, it) })
        auto.addView(check("家を出たら消す", SmartHome.autoOffOnLeave(this)) { SmartHome.setAutoOffOnLeave(this, it) })
        auto.addView(sub("照明").apply { setPadding(0, px(10), 0, 0); paint.isFakeBoldText = true })
        auto.addView(check("暗い時間（17時〜6時）に帰ったらつける", SmartHome.lightOnDarkArrive(this)) { SmartHome.setLightOnDarkArrive(this, it) })
        auto.addView(check("いつも起きる時間につける", SmartHome.lightOnWake(this)) { SmartHome.setLightOnWake(this, it) })
        auto.addView(check("寝落ちしたら消す（いつも寝る時間から30分すぎて、スマホを触っていない時）", SmartHome.lightOffAsleep(this)) { SmartHome.setLightOffAsleep(this, it) })
        auto.addView(sub("※ 場所で動くものは、設定の「おうち」で家の場所を登録しておくと動きます。時間で動くものは「生活リズム」の時刻を使います。"))

        // 家電の一覧
        val list = card()
        list.addView(title("家電の一覧"))
        when {
            loadError != null -> list.addView(sub("読みこめませんでした：$loadError"))
            devices.isEmpty() -> list.addView(sub("読みこみ中…（SwitchBot アプリに登録した家電が出ます）"))
        }
        devices.forEach { dev ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(10), 0, px(6)) }
            r.addView(TextView(this).apply { text = dev.name; textSize = 16f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true })
            r.addView(sub(dev.type + if (dev.infrared) "（リモコン）" else ""))
            val roleNow = when (dev.id) { ac?.first -> "aircon"; li?.first -> "light"; else -> null }
            r.addView(row(
                (if (roleNow == "aircon") "✓ エアコン" else "エアコンにする") to { SmartHome.setRole(this, "aircon", if (roleNow == "aircon") null else dev); render() },
                (if (roleNow == "light") "✓ 照明" else "照明にする") to { SmartHome.setRole(this, "light", if (roleNow == "light") null else dev); render() },
                "ためす" to { SmartHome.send(this, dev.id, "turnOn", done = ::result) },
            ))
            list.addView(r)
        }
        list.addView(button("一覧を読みなおす") { load() }, LinearLayout.LayoutParams(-1, px(44)).apply { topMargin = px(10) })
        list.addView(button("SwitchBot との接続を外す") {
            SmartHome.forget(this); devices = emptyList(); render()
        }, LinearLayout.LayoutParams(-1, px(44)).apply { topMargin = px(8) })
    }

    private fun renderConnect() {
        val c = card()
        c.addView(title("エアコン・照明（SwitchBot）"))
        c.addView(sub("SwitchBot のハブ（スマートリモコン）を使うと、リリがエアコンや照明を動かせます。\n\n" +
            "① SwitchBot アプリで、エアコンや照明を登録する\n" +
            "② SwitchBot アプリの「プロフィール」→「設定」→「アプリについて」→「アプリバージョン」を10回タップ\n" +
            "③ 出てきた「開発者向けオプション」で、トークンとシークレットをコピー\n" +
            "④ 下に貼りつけて「つなぐ」\n\n" +
            "トークンとシークレットはこのスマホの中だけに保存します。人には教えないでくださいね。"))
        val token = EditText(this).apply { hint = "トークン"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setSingleLine() }
        val secret = EditText(this).apply { hint = "シークレット"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setSingleLine() }
        c.addView(token, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        c.addView(secret, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        val status = sub("")
        c.addView(button("つなぐ") {
            val t = token.text.toString().trim()
            val s = secret.text.toString().trim()
            if (t.isEmpty() || s.isEmpty()) { status.text = "トークンとシークレットの両方を入れてくださいね"; return@button }
            SmartHome.setKeys(this, t, s)
            status.text = "確かめています…"
            SmartHome.devices(this) { r ->
                r.onSuccess { devices = it; loadError = null; render(); toast("つながりました！家電が${it.size}こ見つかりました") }
                    .onFailure { SmartHome.forget(this); status.text = "つなげませんでした：${it.message}" }
            }
        }, LinearLayout.LayoutParams(-1, px(46)).apply { topMargin = px(12) })
        c.addView(status)
    }

    private fun result(r: Result<Unit>) {
        r.onSuccess { toast("送りました！") }.onFailure { toast(it.message ?: "うまくいきませんでした") }
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding(px(16), px(14), px(16), px(14))
        }
        col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
        return c
    }

    private fun title(t: String) = TextView(this).apply { text = t; textSize = 17f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true }
    private fun sub(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(getColor(R.color.ink_sub)); setPadding(0, px(4), 0, 0); setLineSpacing(0f, 1.15f) }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t; setTextColor(getColor(R.color.accent)); setBackgroundResource(R.drawable.button_sub_bg); paint.isFakeBoldText = true
        setOnClickListener { onClick() }
    }

    private fun row(vararg items: Pair<String, () -> Unit>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        items.forEachIndexed { i, (label, f) ->
            addView(TextView(this@SmartHomeActivity).apply {
                text = label; textSize = 14f; gravity = Gravity.CENTER
                setTextColor(getColor(R.color.accent)); paint.isFakeBoldText = true
                setBackgroundResource(R.drawable.button_sub_bg)
                setOnClickListener { f() }
            }, LinearLayout.LayoutParams(0, px(42), 1f).apply { if (i > 0) marginStart = px(6) })
        }
    }

    private fun check(t: String, initial: Boolean, onChange: (Boolean) -> Unit) = CheckBox(this).apply {
        text = t; textSize = 15f; setTextColor(getColor(R.color.ink)); isChecked = initial
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
