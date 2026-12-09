package com.mochimate.maid

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout

/**
 * 「使う時にお願いする」準備。はじめの設定では最低限(ホーム画面に出る・通知)だけ聞いて、
 * ほかの許可や設定は、ホームの「リリからのお願い」から、理由をリリが説明してからお願いする。
 */
object Setup {

    data class Item(val key: String, val title: String, val why: String, val action: (Activity) -> Unit)

    private fun sp(c: Context) = c.getSharedPreferences("mochi_setup", Context.MODE_PRIVATE)
    fun dismiss(c: Context, key: String) = sp(c).edit().putBoolean("no_$key", true).apply()
    private fun dismissed(c: Context, key: String) = sp(c).getBoolean("no_$key", false)
    var Context.homePending: Boolean
        get() = sp(this).getBoolean("home_pending", false)
        set(v) { sp(this).edit().putBoolean("home_pending", v).apply() }

    /** まだ終わっていない準備(いらないと言われたものはのぞく) */
    fun pending(a: Activity, goSettings: () -> Unit): List<Item> {
        val p = Prefs(a)
        val out = ArrayList<Item>()
        if (!Settings.canDrawOverlays(a)) out += Item("overlay", "ホーム画面に出られるようにする",
            "わたし、ホーム画面にいるために「ほかのアプリの上に表示」の許可がいるんです。設定で「もちもちメイド」をオンにしてくださいね。") {
            it.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${it.packageName}")))
        }
        if (p.careWeather && p.cityName == null) out += Item("city", "天気を見る街を教える",
            "毎朝お天気を伝えたいので、住んでいる街を教えてください！") { cityDialog(it) }
        if (!ScreenTime.granted(a)) out += Item("usage", "睡眠と生活リズムを自動で記録する",
            "画面がついていた時間から、寝た時間・起きた時間を自動で記録できます。「寝不足ですか？」って気づけるようになりますよ。設定で「使用状況へのアクセス」をオンにしてください。") {
            it.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        if (p.careMoney && !MochiNotificationListener.isGranted(a)) out += Item("pay", "PayPay などの支払いを自動で家計簿に",
            "支払いの通知を見て、家計簿に自動でつけられます。手で入れなくてよくなりますよ！") {
            it.startActivity(Intent(it, IntegrationActivity::class.java))
        }
        if (p.careSteps && StepCounter.hasSensor(a) && !StepCounter.granted(a)) out += Item("steps", "歩数を数える",
            "歩いた歩数を数えて、たくさん歩いた日はほめちゃいます♪「身体活動」の許可をお願いします。") { StepCounter.request(it) }
        if (a.homePending && !p.homeEnabled) out += Item("home", "「おかえり」を言えるようにする",
            "おうちのWi-Fiと場所を覚えると、帰ってきた時に「おかえりなさい！」って言えます。場所はこのスマホの中だけで使います。") { goSettings() }
        return out.filter { !dismissed(a, it.key) }
    }

    /**
     * 今日、リリが会話の中でお願いすること(ホームの上に宿題みたいに出し続けないで、ときどき話の中で頼む)。
     * 1日1つまで、同じお願いは3日あける。返したら「頼んだ」と覚えておく
     */
    fun askToday(a: Activity, goSettings: () -> Unit): Item? {
        val today = java.time.LocalDate.now()
        if (sp(a).getString("ask_day", "") == today.toString()) return null
        val item = pending(a, goSettings).firstOrNull {
            val last = sp(a).getString("asked_${it.key}", "") ?: ""
            last.isEmpty() || !java.time.LocalDate.parse(last).plusDays(3).isAfter(today)
        } ?: return null
        sp(a).edit().putString("ask_day", today.toString()).putString("asked_${item.key}", today.toString()).putString("ask_key", item.key).apply()
        return item
    }

    /** お願いを言った時の会話の時刻(その返事の下に「設定する」を出す) */
    var Context.askTime: Long
        get() = sp(this).getLong("ask_time", 0L)
        set(v) { sp(this).edit().putLong("ask_time", v).apply() }

    /** いまお願いしていること(もう済んだ・いらないと言われたら null) */
    fun asking(a: Activity, goSettings: () -> Unit): Item? {
        val key = sp(a).getString("ask_key", null) ?: return null
        return pending(a, goSettings).firstOrNull { it.key == key }
    }

    /** 街をさがして選ぶ */
    fun cityDialog(a: Activity, done: () -> Unit = {}) {
        val d = a.resources.displayMetrics.density
        val input = EditText(a).apply { hint = "街の名前（例：横浜、仙台）"; setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH }
        val box = LinearLayout(a).apply { setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0); addView(input, LinearLayout.LayoutParams(-1, -2)) }
        AlertDialog.Builder(a).setTitle("住んでいる街").setView(box)
            .setPositiveButton("さがす") { _, _ ->
                val q = input.text.toString().trim()
                if (q.isEmpty()) return@setPositiveButton
                WeatherRepository.searchCity(q) { cities ->
                    if (a.isFinishing) return@searchCity
                    if (cities.isEmpty()) {
                        AlertDialog.Builder(a).setMessage("見つかりませんでした…別の書き方でためしてね").setPositiveButton("OK", null).show()
                        return@searchCity
                    }
                    val list = cities.take(6)
                    AlertDialog.Builder(a).setTitle("どれですか？")
                        .setItems(list.map { "${it.name}（${it.detail}）" }.toTypedArray()) { _, i ->
                            Prefs(a).setCity(list[i]); done()
                        }.setNegativeButton("ちがう", null).show()
                }
            }
            .setNegativeButton("あとで", null).show()
    }
}
