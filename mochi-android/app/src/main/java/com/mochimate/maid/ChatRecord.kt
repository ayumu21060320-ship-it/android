package com.mochimate.maid

import android.content.Context
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * チャットで言ったことから「記録できそうなこと」を見つける(お金・ごはん・体重・予定・やること)。
 * 勝手には保存しない。リリが「つけておきますか？」と聞いて、ご主人様がボタンを押したら保存する。
 */
object ChatRecord {

    /** @param ask リリのひと言  @param save 保存して、保存したあとのひと言を返す */
    data class Suggestion(val ask: String, val save: () -> String)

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
                    MoneyStore(c).add(MoneyEntry(r.amount, cat, memo, System.currentTimeMillis(), null))
                    if (!prefs.careMoney) prefs.careMoney = true
                    "${"%,d".format(r.amount)}円、${cat}でつけておきました！"
                }
            }
            is VoiceParser.Result.Food -> {
                val found = r.items.mapNotNull { word ->
                    val hit = FoodDb.search(c, word, 5).firstOrNull() ?: return@mapNotNull null
                    val grams = hit.alias?.grams?.toDouble() ?: 100.0
                    val n = FoodDb.scaled(hit.food, grams)
                    FoodEntry(word + (hit.alias?.unit?.let { "（$it）" } ?: "（100g）"), n.kcal, System.currentTimeMillis(), r.meal, grams, n.p, n.f, n.c, hit.food.id)
                }
                if (found.isEmpty()) return null
                val kcal = found.sumOf { it.kcal }
                Suggestion("${r.meal.label}に「${found.joinToString("・") { it.name.substringBefore("（") }}」（約${kcal}kcal）、つけておきますか？") {
                    val s = CalorieStore(c)
                    found.forEach { s.add(it) }
                    if (!prefs.careCalorie) prefs.careCalorie = true
                    "${r.meal.label}、約${kcal}kcalでつけておきました！量がちがう時は「ごはん」の画面で直せます"
                }
            }
            is VoiceParser.Result.Weight -> Suggestion("体重 %.1fkg、記録しておきますか？".format(r.kg)) {
                WeightStore(c).set(LocalDate.now(), r.kg)
                if (!prefs.careWeight) prefs.careWeight = true
                "体重 %.1fkg、記録しました！".format(r.kg)
            }
            is VoiceParser.Result.Plan -> {
                // 「明日ひま」のような話は予定にしない。時刻があるか「予定」と言った時だけ
                if (r.time == null && !Regex("予定|約束").containsMatchIn(text)) return null
                val d = r.date.format(DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN))
                val time = r.time?.let { "%d:%02d".format(it.hour, it.minute) } ?: "終日"
                Suggestion("$d $time「${r.title}」、予定に入れておきますか？") {
                    ScheduleStore(c).put(Plan(System.currentTimeMillis(), r.title, r.date, r.time, 30))
                    ScheduleAlarm.schedule(c)
                    if (!prefs.careSchedule) prefs.careSchedule = true
                    "$d の「${r.title}」、覚えておきますね！30分前に声をかけます"
                }
            }
            is VoiceParser.Result.Todo -> Suggestion("「${r.text}」、やることに入れておきますか？") {
                TodoStore(c).add(r.text)
                if (!prefs.careTodo) prefs.careTodo = true
                "「${r.text}」、やることに入れました！"
            }
            else -> null
        }
    }
}
