package com.mochimate.maid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 会話から「あとで自分から声をかけること」を覚えておいて、時間になったらリリから話しかける。
 * 「何分後に教えて」と言われなくても、洗濯・お風呂・面接・体調などに気づいて、その後を気にかける。
 * AI があれば返事といっしょに AI が考える。なければ、よくあるパターンで気づく。
 */
object FollowUp {

    data class Item(val at: Long, val line: String)

    private fun sp(c: Context) = c.getSharedPreferences("mochi_followup", Context.MODE_PRIVATE)

    fun all(c: Context): List<Item> {
        val arr = runCatching { JSONArray(sp(c).getString("list", "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Item(o.getLong("at"), o.getString("s")) } }
    }

    private fun save(c: Context, list: List<Item>) {
        val arr = JSONArray()
        list.sortedBy { it.at }.takeLast(8).forEach { arr.put(JSONObject().put("at", it.at).put("s", it.line)) }
        sp(c).edit().putString("list", arr.toString()).apply()
    }

    /** 覚える(同じような話は1つにまとめる) */
    fun add(c: Context, minutes: Long, line: String) {
        if (minutes !in 5..(3 * 24 * 60) || line.isBlank()) return
        val at = System.currentTimeMillis() + minutes * 60_000L
        val key = line.take(8)
        save(c, all(c).filter { !it.line.startsWith(key) } + Item(at, line.take(80)))
        CareLog.add(c, "あとで声をかけることを覚えました")
    }

    /** 時間になったもの(取り出して消す) */
    fun takeDue(c: Context, now: Long = System.currentTimeMillis()): List<Item> {
        val list = all(c)
        val due = list.filter { it.at <= now && now - it.at < 12 * 3_600_000L }
        if (due.isNotEmpty() || list.any { now - it.at >= 12 * 3_600_000L }) save(c, list.filter { it.at > now })
        return due
    }

    // ---------- AI の返事の中の「あとで」 ----------
    /** AI の返事の最後の「＠あとで 40 | 一言」を取り出して覚え、表示する行からは消す */
    fun extract(c: Context, lines: List<String>): List<String> {
        val re = Regex("^[＠@]あとで\\s*(\\d+)\\s*[|｜]\\s*(.+)$")
        lines.forEach { l -> re.find(l.trim())?.let { m -> add(c, m.groupValues[1].toLong(), m.groupValues[2].trim()) } }
        return lines.filter { !re.containsMatchIn(it.trim()) }
    }

    // ---------- AI がない時: よくあるパターン ----------
    private fun minutesUntil(hour: Int, dayOffset: Long): Long {
        val target = LocalDate.now().plusDays(dayOffset).atTime(hour, 0)
        return java.time.Duration.between(LocalDateTime.now(), target).toMinutes()
    }

    fun fromRules(c: Context, text: String) {
        val t = text
        val tomorrow = t.contains("明日") || t.contains("あした")
        when {
            Regex("洗濯(機)?(を)?(回す|回した|まわす|する|始め)").containsMatchIn(t) -> add(c, 50, "洗濯、終わったころじゃないですか？干すの、がんばってくださいね♪")
            Regex("お風呂(を)?(わかす|沸かす|ためる|入れる)").containsMatchIn(t) -> add(c, 20, "お風呂、わいたころですよ〜！ゆっくりあったまってくださいね")
            Regex("面接|試験|テスト|発表|プレゼン|試合|検査").find(t) != null && (tomorrow || t.contains("今日")) -> {
                val what = Regex("面接|試験|テスト|発表|プレゼン|試合|検査").find(t)!!.value
                add(c, if (tomorrow) minutesUntil(19, 1) else 240, "${what}、どうでした？おつかれさまでした！")
            }
            Regex("頭(が)?(痛|いた)|お腹(が)?(痛|いた)|気持ち悪|熱(が)?ある|風邪").containsMatchIn(t) -> add(c, 180, "体調、少しはよくなりました？無理しないでくださいね")
            Regex("(今日中|今夜)に?.*(出さ|提出|終わらせ|やら)なきゃ").containsMatchIn(t) -> add(c, maxOf(30, minutesUntil(21, 0)), "そういえば、ちゃんと間に合いました？")
        }
    }

    /** AI に頼む時の説明(返事のルールに足す) */
    const val INSTRUCTION = "【あとで声をかけること】ご主人様の話から、あとで自分から声をかけるといいこと（洗濯が終わるころ・お風呂がわくころ・面接や試験のあと・体調が悪いと言った少しあと・締め切りの前など）があれば、返事の一番最後の行に「＠あとで 分数 | 声をかける一言」を1つだけ書く（例：＠あとで 50 | 洗濯、終わったころですね！）。分数は今からの分。なければ何も書かない。この行はご主人様には見えない。"
}
