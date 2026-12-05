package com.mochimate.maid

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 声かけの司令塔。リリが自分から話しかける前に「今これを言っていいか」をまとめて決める。
 * (AI は使わない。スマホの中だけで、時間・さっき話してからの間・今日の回数・相手の反応から判断する)
 *
 * - 大事さ: URGENT(アラーム・予定・頼まれたお知らせ) > HIGH(出かける前・寝る前・支払いの確認・決めた使いすぎ)
 *           > NORMAL(その後の声かけ・調子・ふり返り・ボイスメッセージ) > LOW(雑談・気づき)
 * - URGENT はいつでも言う。ほかは、集中タイマー中・夜中(1〜6時)は控える(夜中は HIGH だけ)
 * - 前に話しかけてから少し間をあける(HIGH 1分・NORMAL 15分・LOW 30分)。重なったら大事なほうが先になる
 * - 1日の量: NORMAL+LOW あわせて10回まで、LOW は4回まで
 * - 反応から学ぶ: 「あとで」「なにもしてない」が続いたり、返事がない(無視)が3回続いた種類は、ひとつ下の大事さにする。
 *   ふつうに答えてもらえたら元に戻る
 */
object TalkDirector {

    enum class Pri { URGENT, HIGH, NORMAL, LOW }

    /** 判断に使う、いまの様子 */
    data class State(
        val sinceLast: Long,      // 前に話しかけてからの時間(ミリ秒)
        val normalToday: Int,     // 今日の NORMAL+LOW の回数
        val lowToday: Int,        // 今日の LOW の回数
        val ignored: Int,         // この種類が続けて断られた・無視された回数
        val kindToday: Boolean,   // この種類を今日もう言ったか
    )

    private const val MIN = 60_000L
    const val DAILY = 10
    const val DAILY_LOW = 4

    /** 反応で下げた、この種類の大事さ */
    fun effective(pri: Pri, ignored: Int): Pri {
        if (pri == Pri.URGENT) return pri
        val down = ignored / 3
        return Pri.values()[(pri.ordinal + down).coerceAtMost(Pri.LOW.ordinal)]
    }

    /** 言っていいか(ここは計算だけ。テストしやすいように) */
    fun decide(pri: Pri, hour: Int, focusing: Boolean, s: State): Boolean {
        if (pri == Pri.URGENT) return true
        if (focusing) return false
        val p = effective(pri, s.ignored)
        if (hour in 1..6 && p != Pri.HIGH) return false
        val gap = when (p) { Pri.HIGH -> 1 * MIN; Pri.NORMAL -> 15 * MIN; else -> 30 * MIN }
        if (s.sinceLast < gap) return false
        if (p == Pri.HIGH) return true
        if (s.normalToday >= DAILY) return false
        if (p == Pri.LOW) {
            if (s.lowToday >= DAILY_LOW) return false
            // 何度も断られている種類は、1日1回まで
            if (s.ignored >= 3 && s.kindToday) return false
        }
        return true
    }

    private fun sp(c: Context) = c.getSharedPreferences("mochi_director", Context.MODE_PRIVATE)

    private fun today() = LocalDate.now().toString()

    private fun count(c: Context, key: String) = if (sp(c).getString("day", "") == today()) sp(c).getInt(key, 0) else 0

    /** リリが自分から話しかけてもいいか */
    fun mayTalk(c: Context, kind: String, pri: Pri, now: Long = System.currentTimeMillis()): Boolean {
        settleIgnored(c, now)
        val s = sp(c)
        val state = State(
            // ほかのお知らせ(LINE の読み上げなど)のあとは、短め(3分くらい)の間でいい
            sinceLast = minOf(now - s.getLong("last", 0L), now - s.getLong("other", 0L) + 12 * MIN),
            normalToday = count(c, "n"),
            lowToday = count(c, "low"),
            ignored = s.getInt("ig_$kind", 0),
            kindToday = s.getString("day_$kind", "") == today(),
        )
        return decide(pri, LocalDateTime.now().hour, FocusService.running, state)
    }

    /**
     * 話しかけた(mayTalk で OK が出て、実際に言った)。
     * waitReply = ボタンで答えてもらう声かけ。答えがないまま次の判断が来たら「無視された」と数える
     */
    fun spoke(c: Context, kind: String, pri: Pri, waitReply: Boolean = false, now: Long = System.currentTimeMillis()) {
        val s = sp(c)
        val fresh = s.getString("day", "") != today()
        val e = s.edit().putLong("last", now).putString("day", today()).putString("day_$kind", today())
        if (fresh) e.putInt("n", 0).putInt("low", 0)
        val p = effective(pri, s.getInt("ig_$kind", 0))
        if (p == Pri.NORMAL || p == Pri.LOW) e.putInt("n", (if (fresh) 0 else s.getInt("n", 0)) + 1)
        if (p == Pri.LOW) e.putInt("low", (if (fresh) 0 else s.getInt("low", 0)) + 1)
        if (waitReply) e.putString("wait", kind).putLong("wait_at", now) else e.remove("wait")
        e.apply()
    }

    /** ほかのお知らせ(通知の読み上げ・アラームなど)を出した: 次の声かけまで少し間をあける */
    fun noteTalk(c: Context, now: Long = System.currentTimeMillis()) = sp(c).edit().putLong("other", now).apply()

    /** 声かけに答えてもらった。good = ふつうに答えた / false = 「あとで」「なにもしてない」など */
    fun answered(c: Context, kind: String, good: Boolean) {
        val s = sp(c)
        val e = s.edit()
        if (s.getString("wait", null) == kind) e.remove("wait")
        e.putInt("ig_$kind", if (good) 0 else s.getInt("ig_$kind", 0) + 1).apply()
    }

    /** 答えを待っていた声かけに、2分たっても答えがなければ「無視された」 */
    private fun settleIgnored(c: Context, now: Long) {
        val s = sp(c)
        val kind = s.getString("wait", null) ?: return
        if (now - s.getLong("wait_at", now) < 2 * MIN) return
        s.edit().remove("wait").putInt("ig_$kind", s.getInt("ig_$kind", 0) + 1).apply()
    }

    private val negative = Regex("あとで|なにもしてない|あと少し|あと15分|もうちょっと|いらない|今はいい")

    /** カードのボタンに、反応を覚えるしかけをつける(断るボタンかどうかは名前で見分ける) */
    fun track(c: Context, kind: String, actions: List<Pair<String, () -> Unit>>): List<Pair<String, () -> Unit>> =
        actions.map { (label, run) -> label to { answered(c, kind, !negative.containsMatchIn(label)); run() } }
}
