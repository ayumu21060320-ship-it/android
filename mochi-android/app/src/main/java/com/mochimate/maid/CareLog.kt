package com.mochimate.maid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * リリの「今日のお仕事」の記録。リリがやったこと(記録した・声をかけた・お知らせした)を時刻つきで残す。
 * ホームで「部屋を空けたら片づいている」感じを見せるため。スマホの中だけ、3日分。
 */
object CareLog {

    data class Entry(val time: Long, val text: String) {
        val clock: String get() = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalTime().let { "%d:%02d".format(it.hour, it.minute) }
    }

    private fun sp(c: Context) = c.getSharedPreferences("mochi_carelog", Context.MODE_PRIVATE)

    @Synchronized
    fun add(c: Context, text: String, time: Long = System.currentTimeMillis()) {
        val keep = LocalDate.now().minusDays(2).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val arr = JSONArray()
        (all(c).filter { it.time >= keep } + Entry(time, text)).takeLast(80).forEach { arr.put(JSONObject().put("t", it.time).put("s", it.text)) }
        sp(c).edit().putString("log", arr.toString()).apply()
    }

    fun all(c: Context): List<Entry> {
        val arr = runCatching { JSONArray(sp(c).getString("log", "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Entry(o.getLong("t"), o.getString("s")) } }
    }

    fun today(c: Context): List<Entry> {
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return all(c).filter { it.time >= start }.sortedBy { it.time }
    }

    /** これからやること(今日のうちに) */
    fun upcoming(c: Context, now: LocalTime = LocalTime.now()): List<Pair<String, String>> {
        val p = Prefs(c)
        val out = ArrayList<Pair<String, String>>()
        if (p.careSchedule) ScheduleStore(c).on(LocalDate.now()).filter { it.time != null }.forEach { plan ->
            val at = plan.time!!.minusMinutes(plan.remindBefore.toLong())
            if (at > now) out += "%d:%02d".format(at.hour, at.minute) to "「${plan.title}」の前にお知らせします"
        }
        if (p.liliTalk && !DailyCare.done(c, "evening") && now.hour < 21) out += "21:00" to "今日のふり返りをします"
        if (p.liliTalk && now.hour < 22) out += "寝る前" to "アラームの時間を見て、声をかけます"
        return out.sortedBy { it.first }
    }
}
