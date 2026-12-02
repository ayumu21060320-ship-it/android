package com.mochimate.maid

import android.content.Context
import android.os.BatteryManager
import java.time.LocalDate
import java.time.LocalTime

/**
 * 出かける時のお世話。入力はいらない(天気・電池・今日の予定・ゴミの日から)。
 * ・ふだん家を出る時間の少し前(家にいる時): 「そろそろ出る時間ですね」+ 忘れもの
 * ・家を出た時(Wi-Fi/場所): 「いってらっしゃい」+ 忘れもの(戻れるうちに)
 */
object GoingOut {

    private fun sp(c: Context) = c.getSharedPreferences("mochi_going_out", Context.MODE_PRIVATE)
    fun remindedToday(c: Context) = sp(c).getString("before", null) == LocalDate.now().toString()
    fun markReminded(c: Context) = sp(c).edit().putString("before", LocalDate.now().toString()).apply()

    private fun battery(c: Context): Pair<Int, Boolean>? {
        val bm = c.getSystemService(BatteryManager::class.java) ?: return null
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } ?: return null
        return pct to bm.isCharging
    }

    /** 忘れもの・気をつけること(なければ空) */
    fun reminders(c: Context, w: Weather? = WeatherRepository.cachedToday(Prefs(c)), now: LocalTime = LocalTime.now()): List<String> {
        val p = Prefs(c)
        val out = ArrayList<String>()
        if (w != null) when {
            w.isRainy || w.rainChance >= 50 -> out += "雨が降りそうなので、傘を忘れずに！"
            w.isSnowy -> out += "雪かもしれないので、足元に気をつけて！"
            w.max >= 30 -> out += "今日は${w.max.toInt()}℃まで上がるので、お水を持っていってくださいね。"
            w.min <= 5 -> out += "今日は${w.min.toInt()}℃まで下がるので、あったかくしてくださいね。"
        }
        battery(c)?.let { (pct, charging) ->
            if (!charging && pct <= 40) out += "電池が${pct}%です。モバイルバッテリー持ちました？"
        }
        if (p.careGarbage && now.hour < 12) GarbageStore(c).on(LocalDate.now()).takeIf { it.isNotEmpty() }?.let {
            out += "今日は${GarbageStore.names(it)}の日です。出すの忘れずに！"
        }
        return out
    }

    /** 今日これからの予定(ひとつ) */
    private fun nextPlan(c: Context, now: LocalTime): String? {
        if (!Prefs(c).careSchedule) return null
        return ScheduleStore(c).on(LocalDate.now()).filter { it.time != null && it.time >= now }.minByOrNull { it.time!! }
            ?.let { "${it.timeText()}から「${it.title}」ですね。" }
    }

    /** ふだん出る時間の少し前に言うこと(言うことがなければ null) */
    fun beforeLeaving(c: Context, now: LocalTime = LocalTime.now()): String? {
        val items = reminders(c, now = now)
        if (items.isEmpty()) return null
        val name = Prefs(c).masterName
        return "$name、そろそろ出る時間ですね。" + (nextPlan(c, now) ?: "") + "\n" + items.joinToString("\n")
    }

    /** 家を出た時のひと言 */
    fun goodbye(c: Context, w: Weather?, now: LocalTime = LocalTime.now()): String {
        val name = Prefs(c).masterName
        // 出る前にもう伝えていたら、短く
        val items = if (remindedToday(c)) emptyList() else reminders(c, w, now)
        val plan = nextPlan(c, now)
        return "いってらっしゃいませ、$name！" + (plan ?: "") + if (items.isEmpty()) "\n気をつけてくださいね♪" else "\n" + items.joinToString("\n")
    }
}
