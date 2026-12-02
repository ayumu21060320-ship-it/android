package com.mochimate.maid

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.widget.Toast
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

/**
 * 声で記録する。スマホの音声入力(無料)で文字にして、VoiceParser で読み取り、
 * 「これを記録しますか？」と確かめてから保存する。
 */
class VoiceRecord(private val a: Activity, private val onSaved: () -> Unit) {

    private val prefs = Prefs(a)
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "なにを記録しますか？\n例）コンビニで500円 / お昼にラーメン食べた / 明日10時に歯医者")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            a.startActivityForResult(i, REQUEST)
        } catch (e: ActivityNotFoundException) {
            toast("このスマホでは音声入力が使えないみたいです…（Google アプリが必要です）")
        }
    }

    /** Activity.onActivityResult から呼ぶ。自分の結果なら true */
    fun onResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQUEST) return false
        if (resultCode != Activity.RESULT_OK) return true
        val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (text.isNullOrEmpty()) { toast("うまく聞き取れませんでした…もう一度お願いします"); return true }
        handle(VoiceParser.parse(text), text)
        return true
    }

    private fun handle(r: VoiceParser.Result, heard: String) {
        when (r) {
            is VoiceParser.Result.Money -> money(r)
            is VoiceParser.Result.Food -> food(r)
            is VoiceParser.Result.Weight -> confirm("体重を記録しますか？", "%.1f kg".format(r.kg)) {
                WeightStore(a).set(LocalDate.now(), r.kg)
                done("体重 %.1f kg、記録しました！".format(r.kg))
            }
            is VoiceParser.Result.Plan -> {
                val d = r.date.format(DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN))
                val time = r.time?.let { "%d:%02d".format(it.hour, it.minute) } ?: "終日"
                confirm("予定を入れますか？", "$d $time\n${r.title}\n（30分前にお知らせします）") {
                    ScheduleStore(a).put(Plan(System.currentTimeMillis(), r.title, r.date, r.time, 30))
                    ScheduleAlarm.schedule(a)
                    done("$d の「${r.title}」、覚えておきますね！")
                }
            }
            is VoiceParser.Result.Todo -> confirm("ToDoリストに入れますか？", r.text) {
                TodoStore(a).add(r.text)
                done("「${r.text}」、ToDoリストに入れました！")
            }
            is VoiceParser.Result.Unknown -> unknown(heard)
            is VoiceParser.Result.Home -> home(r)
        }
    }

    private fun money(r: VoiceParser.Result.Money) {
        val cats = MoneyStore.CATEGORIES
        var cat = cats.indexOf(r.category).coerceAtLeast(0)
        AlertDialog.Builder(a)
            .setTitle("${"%,d".format(r.amount)}円（${r.memo.ifEmpty { "メモなし" }}）を記録しますか？")
            .setSingleChoiceItems(cats.toTypedArray(), cat) { _, w -> cat = w }
            .setPositiveButton("記録する") { _, _ ->
                MoneyStore(a).add(MoneyEntry(r.amount, cats[cat], r.memo, System.currentTimeMillis(), null))
                done("${"%,d".format(r.amount)}円、${cats[cat]}で記録しました！")
            }
            .setNeutralButton("話しなおす") { _, _ -> start() }
            .setNegativeButton("やめる", null)
            .show()
    }

    private data class Picked(val said: String, val entry: FoodEntry?)

    private fun food(r: VoiceParser.Result.Food) {
        thread {
            val picked = r.items.map { word ->
                val hit = FoodDb.search(a, word, 5).firstOrNull()
                if (hit == null) Picked(word, null) else {
                    val grams = hit.alias?.grams?.toDouble() ?: 100.0
                    val n = FoodDb.scaled(hit.food, grams)
                    val label = word + (hit.alias?.unit?.let { "（$it）" } ?: "（100g）")
                    Picked(word, FoodEntry(label, n.kcal, System.currentTimeMillis(), r.meal, grams, n.p, n.f, n.c, hit.food.id))
                }
            }
            main.post { confirmFood(r.meal, picked) }
        }
    }

    private fun confirmFood(meal: Meal, picked: List<Picked>) {
        val found = picked.filter { it.entry != null }
        val missing = picked.filter { it.entry == null }.map { it.said }
        if (found.isEmpty()) {
            AlertDialog.Builder(a)
                .setTitle("見つかりませんでした…")
                .setMessage("「${missing.joinToString("、")}」が食品の一覧にありませんでした。検索して選びますか？")
                .setPositiveButton("検索する") { _, _ -> a.startActivity(Intent(a, FoodSearchActivity::class.java)) }
                .setNegativeButton("やめる", null).show()
            return
        }
        val labels = found.map { "${it.entry!!.name}  約${it.entry.kcal}kcal" }.toTypedArray()
        val checked = BooleanArray(found.size) { true }
        AlertDialog.Builder(a)
            .setTitle("${meal.label}に記録しますか？" + if (missing.isNotEmpty()) "\n（「${missing.joinToString("、")}」は見つかりませんでした）" else "")
            .setMultiChoiceItems(labels, checked) { _, w, on -> checked[w] = on }
            .setPositiveButton("記録する") { _, _ ->
                val store = CalorieStore(a)
                var total = 0
                found.forEachIndexed { i, p -> if (checked[i]) { store.add(p.entry!!); total += p.entry.kcal } }
                done("${meal.label}、約${total}kcal 記録しました！量がちがう時は「ごはん」の画面で直せます")
            }
            .setNeutralButton("話しなおす") { _, _ -> start() }
            .setNegativeButton("やめる", null)
            .show()
    }

    private fun home(r: VoiceParser.Result.Home) {
        if (r.device == "tv") {
            val say: (Result<*>) -> Unit = { res -> res.onSuccess { toast("テレビ、操作しました！") }.onFailure { toast(it.message ?: "うまくいきませんでした…") } }
            if (TvControl.saved(a) == null) {
                AlertDialog.Builder(a).setMessage("テレビがまだ選ばれていません。「おうちの家電」でテレビをさがしてくださいね。")
                    .setPositiveButton("さがす") { _, _ -> a.startActivity(Intent(a, SmartHomeActivity::class.java)) }
                    .setNegativeButton("やめる", null).show()
                return
            }
            when (r.mode) {
                "youtube" -> TvControl.openYouTube(a, say)
                "volup" -> TvControl.volume(a, 5, say)
                "voldown" -> TvControl.volume(a, -5, say)
                "mute" -> TvControl.mute(a, true, say)
                "unmute" -> TvControl.mute(a, false, say)
            }
            return
        }
        if (!SmartHome.linked(a)) {
            AlertDialog.Builder(a).setMessage("家電はまだつながっていません。SwitchBot とつなぐと、声で動かせますよ。")
                .setPositiveButton("つなぐ") { _, _ -> a.startActivity(Intent(a, SmartHomeActivity::class.java)) }
                .setNegativeButton("やめる", null).show()
            return
        }
        val report: (Result<Unit>) -> Unit = { res ->
            res.onSuccess { toast(if (r.device == "aircon") (if (r.on) "エアコン、つけました！" else "エアコン、消しました！") else (if (r.on) "電気、つけました！" else "電気、消しました！")) }
                .onFailure { toast(it.message ?: "うまくいきませんでした…") }
        }
        if (r.device == "light") { SmartHome.light(a, r.on, report); return }
        if (!r.on) { SmartHome.aircon(a, false, done = report); return }
        val auto = SmartHome.comfortFor(a)
        val mode = when (r.mode) {
            "cool" -> SmartHome.AcMode.COOL
            "heat" -> SmartHome.AcMode.HEAT
            "dry" -> SmartHome.AcMode.DRY
            else -> auto?.first ?: SmartHome.AcMode.AUTO
        }
        val temp = r.temp ?: when (mode) { SmartHome.AcMode.COOL -> 26; SmartHome.AcMode.HEAT -> 22; else -> auto?.second ?: 25 }
        SmartHome.aircon(a, true, mode, temp, report)
    }

    private fun unknown(heard: String) {
        AlertDialog.Builder(a)
            .setTitle("「$heard」")
            .setMessage("ごめんなさい、なにの記録かわかりませんでした…\n\n例）\n・コンビニで500円\n・お昼にラーメン食べた\n・明日10時に歯医者\n・体重62.4キロ\n・牛乳買わなきゃ")
            .setPositiveButton("ToDoリストに入れる") { _, _ -> TodoStore(a).add(heard.take(40)); done("ToDoリストに入れておきました！") }
            .setNeutralButton("話しなおす") { _, _ -> start() }
            .setNegativeButton("やめる", null)
            .show()
    }

    private fun confirm(title: String, body: String, save: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(title)
            .setMessage(body)
            .setPositiveButton("記録する") { _, _ -> save() }
            .setNeutralButton("話しなおす") { _, _ -> start() }
            .setNegativeButton("やめる", null)
            .show()
    }

    private fun done(msg: String) {
        toast(msg)
        onSaved()
    }

    private fun toast(s: String) = Toast.makeText(a, s, Toast.LENGTH_LONG).show()

    companion object {
        const val REQUEST = 7301
    }
}
