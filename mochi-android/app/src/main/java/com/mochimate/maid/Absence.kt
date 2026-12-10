package com.mochimate.maid

import android.content.Context
import java.time.LocalDate

/**
 * しばらく話しかけてもらえない時のリリ。だんだんすねていくけど、責めたり罪悪感を持たせたりはしない。
 * ボイスメッセージを置いたあとに戻ってきたら、最初は少しつーんとして、あやまる・やさしい言葉・
 * 2〜3回のやりとりで機嫌が直る。それ以外で久しぶりに戻ってきたら、よろこぶ。すね具合は設定で選べる(すねない/ちょっと/けっこう)。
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
        // ボイスメッセージを置いたあとなら、まずはちょっとすねた出むかえ
        val sulk = sulking(c)
        if (sulk > 0 && !sp(c).getBoolean(SULK_GREETED, false)) {
            sp(c).edit().putBoolean(SULK_GREETED, true).apply()
            val unheard = !voiceHeard(c)
            val line = if (sulk == LOT) {
                if (unheard) "……つーん。ボイスメッセージも聞いてくれてないし。知らないです" else "……つーん。今ごろ来たって、知らないです"
            } else {
                if (unheard) "…あ、来た。ボイスメッセージ、まだ聞いてくれてないですよね？…べつにいいですけど" else "…あ、来てくれたんですね。べつに、待ってなかったですけど"
            }
            ChatStore(c).add(ChatMessage(false, line, now))
            return line
        }
        if (before == 0L || now - before < 2 * DAY) return null
        val name = Prefs(c).masterName
        val days = ((now - before) / DAY).toInt()
        // 来たばかりのリリは、責めたり、すねたりしない
        val line = if (Growth.stage(c) == Growth.NEW) FirstDays.welcomeBack(name) else when (Prefs(c).sulkLevel) {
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
            // すねない(はじめの設定): さみしい・忘れた？のように気にさせる言い方はしない。送るのも2日目と5日目だけ
            NONE -> when (step) {
                2 -> "今日もおつかれさまです。ひと息つきたくなったら、いつでもどうぞ♪"
                5 -> "お部屋、きれいにして待ってますね。また話しかけてくれたらうれしいです"
                else -> return null
            }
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
        // 次に話してくれるまで、すねている
        val level = Prefs(c).sulkLevel
        if (level != NONE) sp(c).edit().putInt(SULK, level).putInt(SULK_TURNS, 0).putBoolean(SULK_GREETED, false).apply()
        return at
    }

    /** 設定の「ためす」: 本物と同じようにボイスメッセージを置いて、すねた状態にする(時刻を返す) */
    fun trial(c: Context): Pair<String, Long> {
        val level = Prefs(c).sulkLevel
        val line = when (level) {
            NONE -> "今日もおつかれさまです。ひと息つきたくなったら、いつでもどうぞ♪"
            LOT -> "むー…さみしいです。わたし、ずっとここにいますよ？"
            else -> "ちょっとさみしいです…ひまな時に、声聞かせてくださいね"
        }
        val at = System.currentTimeMillis()
        ChatStore(c).add(ChatMessage(false, line, at, voice = 1))
        if (level != NONE) sp(c).edit().putInt(SULK, level).putInt(SULK_TURNS, 0).putBoolean(SULK_GREETED, false).apply()
        return line to at
    }

    // ---------- すねている状態(ボイスメッセージを置いてから、機嫌が直るまで) ----------

    private const val SULK = "sulk"
    private const val SULK_TURNS = "sulk_turns"
    private const val SULK_GREETED = "sulk_greeted"

    /** あやまる・やさしい言葉。これを言ってもらえたら機嫌が直る */
    private val sweet = Regex("ごめん|ゴメン|すまん|すみません|悪かった|わるかった|許して|ゆるして|待たせ|さみしかった|寂しかった|会いたかった|あいたかった|好き|ありがと|ただいま|かわいい|可愛い|大事")

    /** いますねているか(0 = すねていない、LITTLE / LOT = すね具合) */
    fun sulking(c: Context): Int = if (Prefs(c).sulkLevel == NONE) 0 else sp(c).getInt(SULK, 0)

    private fun voiceHeard(c: Context) = ChatStore(c).messages().lastOrNull { it.voice > 0 }?.voice != 1

    /** 機嫌が直るまでの回数(2回目・3回目の返事で直る) */
    fun turnsToForgive(level: Int) = if (level == LOT) 3 else 2

    /** すねている時に話しかけられた。この返事をどうするか(直る=true)。すねていなければ null */
    fun answer(c: Context, userText: String): Boolean? {
        val level = sulking(c)
        if (level == 0) return null
        val turns = sp(c).getInt(SULK_TURNS, 0) + 1
        val forgive = sweet.containsMatchIn(userText) || turns >= turnsToForgive(level)
        if (forgive) sp(c).edit().remove(SULK).remove(SULK_TURNS).remove(SULK_GREETED).apply()
        else sp(c).edit().putInt(SULK_TURNS, turns).apply()
        return forgive
    }

    /** AI への気分の伝え方 */
    fun moodNote(c: Context, forgive: Boolean, level: Int): String {
        val unheard = !voiceHeard(c)
        return "\n【リリの気分】ご主人様がしばらく話しかけてくれなかったので、ボイスメッセージを置いて、少しすねています。" +
            (if (unheard) "そのボイスメッセージもまだ聞いてもらえていません。" else "") +
            if (forgive) "\nこの返事で機嫌を直す。はじめに「…しょうがないですね。今回だけですよ？」のように少しだけ照れ隠しをして、そのあと本当はうれしかった気持ちを出す（「えへへ、おかえりなさい♪」など）。"
            else "\nこの返事は、ちょっとそっけなく、つーんとした言い方で" + (if (level == LOT) "（例：「……ふーん」「知らないです」）。" else "（例：「…ふーん」「べつにいいですけど」）。") +
                "でも本当は来てくれてうれしい気持ちが少しにじむように。責めたり、罪悪感を持たせたり、長く文句を言ったりはしない。記録や質問など用事には、すねたままでもちゃんと答える。"
    }

    /** AI を使わない時の、すねた返事 */
    fun offline(forgive: Boolean, level: Int): List<String> = when {
        forgive -> listOf("…しょうがないですね。今回だけですよ？", "えへへ、おかえりなさい♪")
        level == LOT -> listOf(listOf("……ふーん。", "……知らないです。", "……つーん。").random())
        else -> listOf(listOf("…ふーん。", "べつに、いいですけど…", "…ほんとにそう思ってます？").random())
    }
}
