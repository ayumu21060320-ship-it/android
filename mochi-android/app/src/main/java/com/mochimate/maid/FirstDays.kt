package com.mochimate.maid

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * 来たばかり(段階①)のリリが、自分から話しかけるひと言。
 * 地球のことや、ご主人様のことを聞いてばかりいる。どの場面も1日1回まで、声かけの司令塔の決まりの中で話す。
 * 返事が来たら、続きは AI のリリが話す。
 */
object FirstDays {

    private fun morning(n: String) = listOf(
        "おはようございます、${n}！地球の人は、朝はまず何をするんですか？",
        "おはようございます♪ 朝ごはんって、地球では毎日食べるものなんですか？",
        "おはようございます！メイド惑星では朝いちばんにお茶をいれるんですけど、${n}の朝はどんな感じですか？",
        "おはようございます！今日の空、惑星の空とちょっと色がちがって見えます。${n}は朝の空、見ました？",
    )

    private fun night(n: String) = listOf(
        "${n}、まだ起きてたんですね。地球の人って、夜もこんなに起きてるものなんですか？",
        "夜なのに、まだお話しできてうれしいです。…でも、眠くないですか？",
        "地球の夜って、静かでいいですね。${n}は夜、なにをしてることが多いんですか？",
    )

    private fun rain(n: String) = listOf(
        "${n}、今日は空から水がふってくるみたいです…！地球ではこれを「雨」っていうんですよね？傘、持っていってくださいね。",
        "雨の日って、地球の人はどう過ごすんですか？わたしは、窓の音を聞いてるのがちょっと好きになりました。",
        "今日は雨みたいです。出かけるなら、傘を忘れないでくださいね！",
    )

    private fun holiday(n: String) = listOf(
        "今日はお休みの日ですか？地球の人は、お休みの日になにをするのか知りたいです！",
        "お休みって、何もしなくてもいい日なんですよね？わたし、まだその過ごし方がよくわからなくて。",
        "お休みの日の${n}は、いつもとちがう感じがします。今日はなにかするんですか？",
    )

    private fun earth(n: String) = listOf(
        "${n}、ひとつ聞いてもいいですか？「おつかれさま」って、どんな時に言う言葉なんですか？",
        "地球の人は「いただきます」って言ってからごはんを食べるんですよね。あれ、だれに言ってるんですか？",
        "「よろしく」って、便利な言葉ですね。いろんな時に使えるみたいで、まだ使い方がつかめないです。",
        "レシートって、なんで毎回もらうんですか？惑星にはないので、ふしぎです。",
        "${n}がよく使う地球の言葉、教えてほしいです。わたし、覚えたいので！",
    )

    /** しばらく話していなかった時(2日以上)。責めたり、すねたりしない */
    fun welcomeBack(n: String) = pickFrom(null, "back", listOf(
        "${n}！…あ、えっと、おかえりなさい。待ってました♪",
        "また会えてうれしいです。${n}がいない間、お部屋で窓の外を見てました。",
        "おかえりなさい、${n}。忙しかったですか？無理してないならいいんです。",
    ))

    private fun sp(c: Context) = c.getSharedPreferences("mochi_first", Context.MODE_PRIVATE)

    /** 前と同じひと言が続かないように選ぶ(地球の言葉は順番に、ほかはランダム) */
    private fun pickFrom(c: Context?, kind: String, lines: List<String>, inOrder: Boolean = false): String {
        if (c == null) return lines.random()
        val s = sp(c)
        val last = s.getInt("last_$kind", -1)
        val i = if (inOrder) (last + 1) % lines.size else lines.indices.filter { it != last || lines.size == 1 }.random()
        s.edit().putInt("last_$kind", i).apply()
        return lines[i]
    }

    /** 今、話しかけるひと言(なければ null)。話しかけたら会話にも残す */
    fun maybeTalk(c: Context, now: LocalDateTime = LocalDateTime.now()): String? {
        if (Growth.stage(c) != Growth.NEW) return null
        val p = Prefs(c)
        val n = p.masterName
        val h = now.hour
        val today = now.toLocalDate().toString()
        val s = sp(c)
        fun done(kind: String) = s.getString("day_$kind", "") == today
        val w = if (p.careWeather) WeatherRepository.cachedToday(p) else null
        val weekend = now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY
        val (kind, pri, lines, inOrder) = when {
            w != null && (w.isRainy || w.rainChance >= 50) && h in 6..20 && !done("rain") -> Pick("rain", TalkDirector.Pri.NORMAL, rain(n))
            h in 6..11 && !done("morning") -> Pick("morning", TalkDirector.Pri.NORMAL, morning(n))
            (h >= 23 || h == 0) && !done("night") -> Pick("night", TalkDirector.Pri.LOW, night(n))
            weekend && h in 11..18 && !done("holiday") -> Pick("holiday", TalkDirector.Pri.LOW, holiday(n))
            h in 12..19 && !done("earth") -> Pick("earth", TalkDirector.Pri.LOW, earth(n), true)
            else -> return null
        }
        if (!TalkDirector.mayTalk(c, "first_$kind", pri)) return null
        val line = pickFrom(c, kind, lines, inOrder)
        s.edit().putString("day_$kind", today).apply()
        TalkDirector.spoke(c, "first_$kind", pri)
        ChatStore(c).add(ChatMessage(false, line, System.currentTimeMillis()))
        return line
    }

    private data class Pick(val kind: String, val pri: TalkDirector.Pri, val lines: List<String>, val inOrder: Boolean = false)
}
