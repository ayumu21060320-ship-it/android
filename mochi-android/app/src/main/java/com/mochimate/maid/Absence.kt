package com.mochimate.maid

import android.content.Context
import java.time.LocalDate

/**
 * しばらく話しかけてもらえない時のリリ。だんだんすねていくけど、責めたり罪悪感を持たせたりはしない。
 * 戻ってきたら、責めずによろこぶ。すね具合は設定で選べる(すねない/ちょっと/けっこう)。
 * 置いていったひと言は会話に残るので、アプリを開くとホームに見える(留守電のような形)。
 */
object Absence {

    const val NONE = 0
    const val LITTLE = 1
    const val LOT = 2

    private fun sp(c: Context) = c.getSharedPreferences("mochi_absence", Context.MODE_PRIVATE)

    fun lastAt(c: Context): Long = sp(c).getLong("last", 0L).takeIf { it > 0 } ?: System.currentTimeMillis().also { touch(c) }

    /**
     * リリとやりとりした(話しかけた・アプリを開いた・リリをさわった)。
     * 2日以上あいだがあいていたら、おかえりのひと言を返す(会話にも残す)。
     */
    fun touch(c: Context): String? {
        val now = System.currentTimeMillis()
        val before = sp(c).getLong("last", 0L)
        sp(c).edit().putLong("last", now).remove("level_sent").apply()
        if (before == 0L || now - before < 2 * DAY) return null
        val name = Prefs(c).masterName
        val days = ((now - before) / DAY).toInt()
        val line = when (Prefs(c).sulkLevel) {
            LOT -> "あっ！！${name}！おかえりなさい！${days}日ぶりですよ〜！…すねてたの、もうやめます。会いたかったです♪"
            NONE -> "おかえりなさい、${name}！また会えてうれしいです♪"
            else -> "あっ！おかえりなさい、${name}！待ってたんですよ〜！"
        }
        ChatStore(c).add(ChatMessage(false, line, now))
        return line
    }

    private const val DAY = 24 * 3_600_000L

    /** いま置いていくひと言(なければ null)。1日目・2日目・3日目・5日目・7日目、そのあとは1週間ごと */
    fun due(c: Context, now: Long = System.currentTimeMillis()): Pair<Int, String>? {
        val level = Prefs(c).sulkLevel
        val days = ((now - lastAt(c)) / DAY).toInt()
        val step = when {
            days >= 7 -> 7 + (days - 7) / 7 * 7
            days >= 5 -> 5
            days >= 3 -> 3
            days >= 2 -> 2
            days >= 1 -> 1
            else -> return null
        }
        if (sp(c).getInt("level_sent", 0) >= step) return null
        if (sp(c).getString("sent_day", "") == LocalDate.now().toString()) return null // 1日1回まで
        // 名前を入れないセリフにして、VOICEVOX の声(voice/lines.txt)で流せるようにする
        val line = when (level) {
            NONE -> if (step == 2 || step >= 7) "元気にしてますか？いつでも話しかけてくださいね♪" else return null
            LOT -> when (step) {
                1 -> "あれ、今日はお話ししてくれないんですか？"
                2 -> "むー…さみしいです。わたし、ずっとここにいますよ？"
                3 -> "つーん。……ちらっ。まだですか？"
                5 -> "…もう知らないです。……うそです。待ってます"
                else -> "ずっと待ってますからね。いつでも「おかえりなさい」って言いますから"
            }
            else -> when (step) {
                1 -> "今日はいそがしかったですか？おつかれさまです♪"
                2 -> "ちょっとさみしいです…ひまな時に、声聞かせてくださいね"
                3 -> "むぅ…わたしのこと忘れてません？"
                5 -> "…べつにいいですけど。帰ってきたら、いっぱいお話聞かせてくださいね"
                else -> "ずっと待ってますからね。ゆっくりでいいので、また話しかけてください♪"
            }
        }
        return step to line
    }

    /** 置いていった(会話にもボイスメッセージとして残す。返り値はその時刻) */
    fun markSent(c: Context, step: Int, line: String): Long {
        sp(c).edit().putInt("level_sent", step).putString("sent_day", LocalDate.now().toString()).apply()
        val at = System.currentTimeMillis()
        ChatStore(c).add(ChatMessage(false, line, at, voice = 1))
        return at
    }
}
