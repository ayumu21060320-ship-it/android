package com.mochimate.maid

import android.content.Context

/**
 * リリの成長の段階。最初は記録の画面を見せず、話しているうちに少しずつ出てくる。
 * 1 = 来たばかり / 2 = 慣れてきた(記録の画面が出る) / 4 = 全部(前から使っている人)。
 * 段階が進んだことや日数は、画面には出さない。
 */
object Growth {
    const val NEW = 1
    const val USED = 2
    const val ALL = 4

    /** 見せる・見せないを分ける画面 */
    const val MONEY = "money"     // 下の「お金」
    const val HEALTH = "health"   // 下の「ふりかえり」
    const val RECORD = "record"   // 「記録する」「今日のメモ」「気づき」と呼び鈴

    private fun sp(c: Context) = c.getSharedPreferences("mochi_growth", Context.MODE_PRIVATE)

    /** 今の段階。はじめから使っている人(段階が決まる前に始めた人)は全部見せる */
    fun stage(c: Context): Int = sp(c).getInt("stage", if (Prefs(c).onboarded) ALL else NEW)

    fun setStage(c: Context, s: Int) {
        val e = sp(c).edit().putInt("stage", s)
        if (s == NEW) e.remove("unlocked").remove("noted").remove("notes")
        e.apply()
        // ①に戻したら、来たばかりの声かけ(今日はもう言った、の印)もはじめから
        if (s == NEW) c.getSharedPreferences("mochi_first", Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun unlocked(c: Context): Set<String> = sp(c).getStringSet("unlocked", emptySet()) ?: emptySet()

    fun shows(c: Context, what: String) = stage(c) >= USED || what in unlocked(c)

    private fun unlock(c: Context, what: Collection<String>) {
        sp(c).edit().putStringSet("unlocked", unlocked(c) + what).apply()
    }

    private val ASKING = Regex("[?？]|ある|あります|できる|できます|見たい|見せて|どこ|使いたい|つけたい")
    private val MONEY_WORD = Regex("家計簿|お金の記録|支出")
    private val HEALTH_WORD = Regex("カロリー|食事記録|ごはんの記録|ご飯の記録|体重の記録|ふりかえり")

    /** 「家計簿ある？」のように、まだ見せていない画面のことを聞かれた。出して、リリの返事を返す */
    fun ask(c: Context, text: String): String? {
        if (stage(c) >= USED || !ASKING.containsMatchIn(text)) return null
        val name = Prefs(c).masterName
        return when {
            MONEY_WORD.containsMatchIn(text) && !shows(c, MONEY) -> {
                unlock(c, listOf(MONEY, RECORD))
                "ありますよ！下の「お金」から見られます。お金のことを話してくれたら、わたしがメモしておきますね、${name}♪"
            }
            HEALTH_WORD.containsMatchIn(text) && !shows(c, HEALTH) -> {
                unlock(c, listOf(HEALTH, RECORD))
                "ありますよ！下の「ふりかえり」から見られます。食べたものや体のことを話してくれたら、わたしがメモしておきますね、${name}♪"
            }
            else -> null
        }
    }

    /** 話から記録した。来たばかりのうちは、はじめての時だけ「メモする決まり」のことを言う */
    fun noted(c: Context): String? {
        val s = sp(c)
        s.edit().putInt("notes", s.getInt("notes", 0) + 1).apply()
        if (stage(c) >= USED || s.getBoolean("noted", false)) return null
        s.edit().putBoolean("noted", true).apply()
        return "わたし、聞いたことはメモしておく決まりなんです。メイドの修行中なので♪"
    }

    /** 3日話して、メモが1つ以上あれば「慣れてきた」へ。進んだ時だけリリのひと言を返す */
    fun maybeAdvance(c: Context): String? {
        if (stage(c) != NEW) return null
        if (ChatStore(c).talkDays() < 3 || sp(c).getInt("notes", 0) < 1) return null
        sp(c).edit().putInt("stage", USED).apply()
        return "${Prefs(c).masterName}、今までのメモを、わたしなりにまとめてみました！下の「お金」と「ふりかえり」から見られますよ♪"
    }

    /** AI に伝える: まだ見せていない画面の話は、自分からしない */
    fun note(c: Context): String =
        if (stage(c) >= USED) "" else
            "【まだ見せていない画面】家計簿・ごはんの記録などの画面は、まだご主人様に見せていません。自分から画面や機能の話はしないでください（話してくれたことをメモした、と話すのはかまいません）。\n"
}
