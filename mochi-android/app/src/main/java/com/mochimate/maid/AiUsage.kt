package com.mochimate.maid

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/**
 * AI(Claude)をどれくらい使ったかの記録。API の返事についてくる「使ったトークン数」から、だいたいの金額を出す。
 * 金額は目安(Claude Haiku 5.5 の料金・1ドル=[YEN_PER_USD]円で計算)。正確な金額は Claude Platform の Usage で確認。
 */
object AiUsage {
    // Claude Haiku 5.5 の料金(1Mトークンあたりのドル)。キャッシュは目安
    private const val IN = 0.10
    private const val OUT = 0.50
    private const val CACHE_READ = 0.01
    private const val CACHE_WRITE = 0.125
    const val YEN_PER_USD = 150.0

    data class Day(val calls: Int, val input: Long, val output: Long, val cacheRead: Long, val cacheWrite: Long, val geminiUsd: Double = 0.0) {
        val usd get() = (input * IN + output * OUT + cacheRead * CACHE_READ + cacheWrite * CACHE_WRITE) / 1_000_000.0 + geminiUsd
        val yen get() = usd * YEN_PER_USD
        operator fun plus(o: Day) = Day(calls + o.calls, input + o.input, output + o.output, cacheRead + o.cacheRead, cacheWrite + o.cacheWrite, geminiUsd + o.geminiUsd)
    }

    private val ZERO = Day(0, 0, 0, 0, 0)
    private fun sp(c: Context) = c.getSharedPreferences("mochi_ai_usage", Context.MODE_PRIVATE)

    private fun load(c: Context, date: String): Day {
        val o = runCatching { JSONObject(sp(c).getString("d_$date", null) ?: return ZERO) }.getOrNull() ?: return ZERO
        return Day(o.optInt("c"), o.optLong("i"), o.optLong("o"), o.optLong("cr"), o.optLong("cw"), o.optDouble("g", 0.0))
    }

    /** API の返事 1 回ぶんを記録する */
    @Synchronized
    fun record(c: Context, input: Long, output: Long, cacheRead: Long, cacheWrite: Long) = add(c, Day(1, input, output, cacheRead, cacheWrite))

    /** Gemini 1 回ぶん(有料の料金で計算した目安。無料枠の中なら実際は0円) */
    @Synchronized
    fun recordGemini(c: Context, input: Long, output: Long) =
        add(c, Day(1, 0, 0, 0, 0, (input * Gemini.IN + output * Gemini.OUT) / 1_000_000.0))

    @Synchronized
    private fun add(c: Context, x: Day) {
        val date = LocalDate.now().toString()
        val d = load(c, date) + x
        sp(c).edit().putString("d_$date", JSONObject().put("c", d.calls).put("i", d.input).put("o", d.output)
            .put("cr", d.cacheRead).put("cw", d.cacheWrite).put("g", d.geminiUsd).toString()).apply()
    }

    fun record(c: Context, usage: com.anthropic.models.messages.Usage) = runCatching {
        record(c, usage.inputTokens(), usage.outputTokens(), usage.cacheReadInputTokens().orElse(0L), usage.cacheCreationInputTokens().orElse(0L))
    }

    fun today(c: Context): Day = load(c, LocalDate.now().toString())

    fun thisMonth(c: Context): Day {
        val now = LocalDate.now()
        return (1..now.dayOfMonth).map { load(c, now.withDayOfMonth(it).toString()) }.fold(ZERO) { a, b -> a + b }
    }

    fun summary(c: Context): String {
        val t = today(c)
        val m = thisMonth(c)
        fun yen(d: Day) = if (d.yen < 1) "1円未満" else "約%.0f円".format(d.yen)
        return "AIの使用量（目安）\n今日：${t.calls}回・${yen(t)}\n今月：${m.calls}回・${yen(m)}（$%.2f）".format(m.usd) +
            (if (Prefs(c).useGemini) "\n※ Gemini は有料の料金で計算した目安です。無料枠の中なら0円です" else "\n※ 正確な金額は Claude Platform の Usage で確認できます")
    }
}
