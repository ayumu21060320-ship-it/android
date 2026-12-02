package com.mochimate.maid

import android.app.AlarmManager
import android.content.Context
import android.os.BatteryManager
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 寝る前のお世話。入力はいらない:
 * スマホの目覚まし(アラーム)の時刻・ふだん寝る時間・電池の残り・家電(あれば)から、リリが声をかける。
 */
object Bedtime {

    data class Nudge(val say: String, val lightButton: Boolean)

    private fun sp(c: Context) = c.getSharedPreferences("mochi_bedtime", Context.MODE_PRIVATE)

    /** 夜の区切り(朝5時まではきのうの夜) */
    fun nightKey(now: LocalDateTime = LocalDateTime.now()): String =
        (if (now.hour < 5) now.toLocalDate().minusDays(1) else now.toLocalDate()).toString()

    fun count(c: Context) = if (sp(c).getString("night", "") == nightKey()) sp(c).getInt("n", 0) else 0
    fun lastAt(c: Context) = sp(c).getLong("at", 0L)
    fun mark(c: Context) = sp(c).edit().putString("night", nightKey()).putInt("n", count(c) + 1).putLong("at", System.currentTimeMillis()).apply()
    /** 「もう寝る」と言った夜は、もう声をかけない */
    fun sleeping(c: Context) = sp(c).edit().putString("night", nightKey()).putInt("n", 99).apply()

    /** 次のアラームの時刻(8〜14時間以内のものだけ。スマホの時計アプリで設定したもの) */
    fun nextAlarm(c: Context, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        val t = c.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime ?: return null
        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(t), ZoneId.systemDefault())
        val h = ChronoUnit.MINUTES.between(now, at) / 60.0
        return if (h in 0.5..14.0) at else null
    }

    private fun battery(c: Context): Pair<Int, Boolean>? {
        val bm = c.getSystemService(BatteryManager::class.java) ?: return null
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } ?: return null
        return pct to bm.isCharging
    }

    /**
     * いま声をかけるなら、その中身。かけない時は null。
     * 1回目: ふだん寝る時間(わからなければ23時半)をすぎた時。2回目: それから1時間たってもまだ使っている時。
     */
    fun check(c: Context, now: LocalDateTime = LocalDateTime.now()): Nudge? {
        val n = count(c)
        if (n >= 2) return null
        if (n == 1 && System.currentTimeMillis() - lastAt(c) < 60 * 60_000L) return null
        val usualSleep = Routine.today(c).sleep ?: (23 * 60 + 30)
        val mins = now.hour * 60 + now.minute
        val since = (mins - usualSleep + 1440) % 1440
        // ふだん寝る時間から4時間以内(それより前は、まだ起きている時間)
        if (since > 240) return null
        val p = Prefs(c)
        val name = p.masterName
        val alarm = nextAlarm(c, now)
        val parts = ArrayList<String>()
        if (alarm != null) {
            val left = ChronoUnit.MINUTES.between(now, alarm)
            val h = left / 60; val m = left % 60
            val at = "%d:%02d".format(alarm.hour, alarm.minute)
            parts += if (left < 6 * 60) "${at}のアラームまで、もう${h}時間${if (m > 0) "${m}分" else ""}しかないです…"
                else "${at}のアラームなら、今寝ると${h}時間${if (m >= 30) "半" else ""}寝られますよ。"
        } else parts += if (n == 0) "そろそろ寝る時間ですよ。" else "まだ起きてたんですね…"
        battery(c)?.let { (pct, charging) -> if (!charging && pct <= 50) parts += "電池が${pct}%なので、充電してから寝ましょうね。" }
        val head = if (n == 0) "$name、" else "$name、もう${now.hour % 24}時ですよ…"
        val tail = if (n == 0) "そろそろおやすみの準備しませんか？" else "目をとじるだけでも休まりますから、ね？"
        val light = SmartHome.linked(c) && SmartHome.role(c, "light") != null
        return Nudge(head + parts.joinToString("") + "\n" + tail, light)
    }
}
