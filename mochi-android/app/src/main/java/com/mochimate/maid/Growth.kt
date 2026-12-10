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
        if (s == NEW) e.remove("noted").remove("notes")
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
}
