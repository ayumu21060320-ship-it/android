package com.mochimate.maid

import kotlin.random.Random

/**
 * AI(API キー)がまだない時の、かんたんな返事。言葉のパターンで返すだけなので、自由な会話はできない。
 * 声で会話する流れ(聞く → 返す → しゃべる)を、AI なしでも試せるようにするためのもの。
 */
object LiliOffline {
    private fun pick(vararg s: String) = s[Random.nextInt(s.size)]

    fun reply(text: String, name: String): List<String> {
        val t = text
        return when {
            Regex("おはよ").containsMatchIn(t) -> listOf(pick("おはようございます、$name！今日もがんばりましょうね！", "おはようございます！よく眠れましたか？"))
            Regex("こんにちは|やっほ|ハロー").containsMatchIn(t) -> listOf("こんにちは、$name！呼んでくれてうれしいです♪")
            Regex("こんばんは").containsMatchIn(t) -> listOf("こんばんは！今日もおつかれさまでした♪")
            Regex("おやすみ|寝る").containsMatchIn(t) -> listOf("おやすみなさい、$name。いい夢を見てくださいね♪")
            Regex("ただいま").containsMatchIn(t) -> listOf("おかえりなさいませ！待ってましたよ〜！")
            Regex("いってきます|行ってきます").containsMatchIn(t) -> listOf("いってらっしゃいませ！気をつけてくださいね！")
            Regex("ありがと").containsMatchIn(t) -> listOf(pick("えへへ、どういたしまして！", "お役に立ててうれしいです♪"))
            Regex("疲れ|つかれ|しんど|だる").containsMatchIn(t) -> listOf("おつかれさまです…！", "今日はゆっくり休みましょうね。わたしが見守ってます！")
            Regex("お腹|おなか|腹減|はらへ|お腹すいた").containsMatchIn(t) -> listOf("ごはんにしましょう！なに食べるか決まってますか？")
            Regex("眠い|ねむい").containsMatchIn(t) -> listOf("ねむいですか？無理しないで、早めに寝ましょうね。")
            Regex("暇|ひま").containsMatchIn(t) -> listOf("ひまなんですか？じゃあ、わたしとお話ししましょ♪")
            Regex("かわいい|可愛い").containsMatchIn(t) -> listOf("えっ！？…て、照れます…えへへ")
            Regex("好き").containsMatchIn(t) -> listOf("わ、わたしも、$name のこと大事に思ってますよ♪")
            Regex("さみし|寂し").containsMatchIn(t) -> listOf("大丈夫です、わたしがいますよ。いつでも呼んでくださいね。")
            Regex("天気").containsMatchIn(t) -> listOf("天気は、ホームの天気のところで見られますよ！")
            Regex("[？?]$|なに|何|どう").containsMatchIn(t) -> listOf(pick("うーん…ごめんなさい、今のわたしにはむずかしいです…", "えっと…わたし、まだ勉強中なんです！"))
            else -> listOf(pick("うんうん！", "そうなんですね！", "なるほど〜！", "へぇ〜、そうなんですか！"),
                "（いまはまだ練習の返事です。APIキーを入れると、ちゃんと考えてお話しできるようになります）".takeIf { Random.nextInt(4) == 0 } ?: pick("もっと聞かせてください♪", "それでそれで？"))
        }
    }
}
