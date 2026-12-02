package com.mochimate.maid

import android.content.Context
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * チャットで言ったことから「記録できること」を見つける(お金・ごはん・体重・予定・やること)。
 * メイドなので、聞かずにつけておく。まちがっていた時のために「取り消す」を用意する。
 */
object ChatRecord {

    /** 記録したあとのリリのひと言と、取り消す方法 */
    data class Done(val message: String, val undo: () -> Unit)
    /** save を呼ぶと記録する */
    data class Suggestion(val ask: String, val save: () -> Done)

    /** 時間がかかることがある(食品をさがす)ので、メインスレッドでは呼ばない */
    fun detect(c: Context, raw: String): Suggestion? {
        val text = raw.trim()
        // 質問やお願い(「〜かな？」「〜して」)は記録しない
        if (text.endsWith("？") || text.endsWith("?") || text.length > 80) return null
        val prefs = Prefs(c)
        return when (val r = VoiceParser.parse(text)) {
            is VoiceParser.Result.Money -> {
                if (!Regex("使った|払った|買った|かかった|払いました|使いました|買いました|でした|だった|円$").containsMatchIn(VoiceParser.normalize(text))) return null
                val cat = MoneyStore.cat(r.category).name
                val memo = r.memo
                Suggestion("${"%,d".format(r.amount)}円（${memo.ifEmpty { cat }}）、家計簿につけておきますか？") {
                    val t = System.currentTimeMillis()
                    // PayPay などの通知で、もう自動でつけてあれば二重にしない(3時間以内・同じ金額)
                    MoneyStore(c).monthEntries().lastOrNull {
                        it.autoFrom != null && it.autoFrom != MoneyStore.FIXED && it.amount == r.amount && t - it.time < 3 * 3_600_000L
                    }?.let { auto -> return@Suggestion Done("${auto.autoFrom}の通知で、もうつけてありますよ！ ${"%,d".format(r.amount)}円") {} }
                    MoneyStore(c).add(MoneyEntry(r.amount, cat, memo, t, null))
                    if (!prefs.careMoney) prefs.careMoney = true
                    Done("家計簿につけておきました！ ${"%,d".format(r.amount)}円・${cat}") { MoneyStore(c).removeByTime(t) }
                }
            }
            is VoiceParser.Result.Food -> {
                val base = System.currentTimeMillis()
                val found = r.items.mapIndexedNotNull { i, word ->
                    val hit = FoodDb.search(c, word, 5).firstOrNull() ?: return@mapIndexedNotNull null
                    val grams = hit.alias?.grams?.toDouble() ?: 100.0
                    val n = FoodDb.scaled(hit.food, grams)
                    FoodEntry(word + (hit.alias?.unit?.let { "（$it）" } ?: "（100g）"), n.kcal, base + i, r.meal, grams, n.p, n.f, n.c, hit.food.id)
                }
                if (found.isEmpty()) return null
                val kcal = found.sumOf { it.kcal }
                Suggestion("${r.meal.label}に「${found.joinToString("・") { it.name.substringBefore("（") }}」（約${kcal}kcal）、つけておきますか？") {
                    val s = CalorieStore(c)
                    found.forEach { s.add(it) }
                    if (!prefs.careCalorie) prefs.careCalorie = true
                    Done("${r.meal.label}につけておきました！ 約${kcal}kcal") { val st = CalorieStore(c); found.forEach { st.removeByTime(it.time) } }
                }
            }
            is VoiceParser.Result.Weight -> Suggestion("体重 %.1fkg、記録しておきますか？".format(r.kg)) {
                val ws = WeightStore(c)
                val before = ws.all().firstOrNull { it.first == LocalDate.now() }?.second
                ws.set(LocalDate.now(), r.kg)
                if (!prefs.careWeight) prefs.careWeight = true
                Done("体重を記録しておきました！ %.1fkg".format(r.kg)) { if (before != null) ws.set(LocalDate.now(), before) else ws.remove(LocalDate.now()) }
            }
            is VoiceParser.Result.Plan -> {
                // 「明日ひま」のような話は予定にしない。時刻があるか「予定」と言った時だけ
                if (r.time == null && !Regex("予定|約束").containsMatchIn(text)) return null
                val d = r.date.format(DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN))
                val time = r.time?.let { "%d:%02d".format(it.hour, it.minute) } ?: "終日"
                Suggestion("$d $time「${r.title}」、予定に入れておきますか？") {
                    val id = System.currentTimeMillis()
                    ScheduleStore(c).put(Plan(id, r.title, r.date, r.time, 30))
                    ScheduleAlarm.schedule(c)
                    if (!prefs.careSchedule) prefs.careSchedule = true
                    Done("予定に入れておきました！ $d $time「${r.title}」") { ScheduleStore(c).remove(id); ScheduleAlarm.schedule(c) }
                }
            }
            is VoiceParser.Result.Todo -> Suggestion("「${r.text}」、ToDoリストに入れておきますか？") {
                val ts = TodoStore(c)
                ts.add(r.text)
                val id = ts.all().filter { it.text == r.text.trim() }.maxOfOrNull { it.id }
                if (!prefs.careTodo) prefs.careTodo = true
                Done("ToDoリストに入れておきました！「${r.text}」") { id?.let { ts.remove(it) } }
            }
            else -> null
        }
    }
}
