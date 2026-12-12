package com.mochimate.maid

import android.content.Context

/**
 * リリの成長の段階。画面は最初から全部出ている。段階で変わるのは、リリが自分から話すこと(地球のことを聞く、など)。
 * 1 = 来たばかり / 2 = 慣れてきた / 4 = 全部(前から使っている人)。
 * 段階が進んだことや日数は、画面には出さない。
 */
object Growth {
    const val NEW = 1
    const val USED = 2
    const val ALL = 4

    private fun sp(c: Context) = c.getSharedPreferences("mochi_growth", Context.MODE_PRIVATE)

    /** 今の段階。はじめから使っている人(段階が決まる前に始めた人)は「全部」 */
    fun stage(c: Context): Int = sp(c).getInt("stage", if (Prefs(c).onboarded) ALL else NEW)

    fun setStage(c: Context, s: Int) {
        val e = sp(c).edit().putInt("stage", s)
        if (s == NEW) e.remove("noted").remove("notes").remove("hint_money").remove("hint_meal").remove("hint_weight").remove("hint_plan")
        e.apply()
        // ①に戻したら、来たばかりの声かけ(今日はもう言った、の印)もはじめから
        if (s == NEW) c.getSharedPreferences("mochi_first", Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** 話から記録した。来たばかりのうちは、はじめての時だけ「メモする決まり」のことを言う */
    fun noted(c: Context): String? {
        val s = sp(c)
        s.edit().putInt("notes", s.getInt("notes", 0) + 1).apply()
        if (stage(c) >= USED || s.getBoolean("noted", false)) return null
        s.edit().putBoolean("noted", true).apply()
        return "わたし、聞いたことはメモしておく決まりなんです。メイドの修行中なので♪"
    }

    /** 3日話して、メモが1つ以上あれば「慣れてきた」へ(画面は最初から全部出ている。変わるのはリリの話すこと) */
    fun maybeAdvance(c: Context) {
        if (stage(c) != NEW) return
        if (ChatStore(c).talkDays() < 3 || sp(c).getInt("notes", 0) < 1) return
        sp(c).edit().putInt("stage", USED).apply()
    }

    /** 記録の数(会話から記録する前とあとでくらべて、何がついたかを見る) */
    data class Counts(val money: Int, val meal: Int, val weight: Int, val plan: Int)

    fun counts(c: Context): Counts {
        val cal = CalorieStore(c)
        val yesterday = java.util.Date(System.currentTimeMillis() - 24 * 3_600_000L)
        return Counts(
            money = runCatching { MoneyStore(c).monthEntries().size }.getOrDefault(0),
            meal = runCatching { cal.entries().size + cal.entries(yesterday).size }.getOrDefault(0),
            weight = runCatching { WeightStore(c).all().size }.getOrDefault(0),
            plan = runCatching { ScheduleStore(c).all().size }.getOrDefault(0),
        )
    }

    /** はじめてその種類を会話から記録した時だけ、どこで見られるかを教える(前から使っている人には言わない) */
    fun whereToSee(c: Context, before: Counts): String? {
        if (stage(c) == ALL) return null
        val now = counts(c)
        val s = sp(c)
        val (key, line) = when {
            now.money > before.money && !s.getBoolean("hint_money", false) -> "hint_money" to "使ったお金は、下の「お金」のところでまとめて見られますよ♪"
            now.meal > before.meal && !s.getBoolean("hint_meal", false) -> "hint_meal" to "食べたものは、下の「ふりかえり」のところで見られますよ♪"
            now.weight > before.weight && !s.getBoolean("hint_weight", false) -> "hint_weight" to "体重は、下の「ふりかえり」から、変わり方もいっしょに見られますよ♪"
            now.plan > before.plan && !s.getBoolean("hint_plan", false) -> "hint_plan" to "予定は、下の「ふりかえり」の「予定表」で見られますよ♪"
            else -> return null
        }
        s.edit().putBoolean(key, true).apply()
        return line
    }
}
