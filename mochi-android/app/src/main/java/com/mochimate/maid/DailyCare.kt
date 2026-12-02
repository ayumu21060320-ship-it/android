package com.mochimate.maid

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * 朝と夜のお世話。リリが1日の段取りを伝えて、夜にふり返って明日の準備をする。
 * say = リリのひと言(AI で言い直すこともある)、lines = 下に並べる今日のこと(短く)
 */
object DailyCare {

    data class Brief(val say: String, val lines: List<String>)

    private fun sp(c: Context) = c.getSharedPreferences("mochi_daily", Context.MODE_PRIVATE)
    fun done(c: Context, key: String) = sp(c).getString(key, null) == LocalDate.now().toString()
    fun mark(c: Context, key: String) = sp(c).edit().putString(key, LocalDate.now().toString()).apply()

    // ---------- 朝 ----------

    fun morning(c: Context): Brief {
        val p = Prefs(c)
        val name = p.masterName
        val today = LocalDate.now()
        val lines = ArrayList<String>()
        var tip: String? = null

        if (p.careWeather) WeatherRepository.cachedToday(p)?.let { w ->
            val rain = w.isRainy || w.rainChance >= 50
            lines += "天気　${w.label} ${w.max.roundToInt()}℃" + if (rain) "（傘を）" else ""
            if (rain) tip = "雨みたいなので、傘を忘れないでくださいね！"
        }
        if (p.careSchedule) ScheduleStore(c).on(today).sortedBy { it.time }.takeIf { it.isNotEmpty() }?.let { ps ->
            lines += "予定　${ps.first().timeText()} ${ps.first().title}" + if (ps.size > 1) " ほか${ps.size - 1}件" else ""
            if (tip == null && ps.first().time != null) tip = "${ps.first().timeText()}から「${ps.first().title}」ですよ。"
        }
        if (p.careGarbage) GarbageStore(c).on(today).takeIf { it.isNotEmpty() }?.let {
            lines += "ゴミ出し　${GarbageStore.names(it)}"
            if (tip == null) tip = "今日は${GarbageStore.names(it)}の日です！出し忘れないように〜"
        }
        if (p.careTodo) TodoStore(c).today().filter { !it.done }.takeIf { it.isNotEmpty() }?.let { left ->
            lines += "ToDo　${left.size}つ（${left.first().text}" + if (left.size > 1) " など）" else "）"
        }
        val sleep = runCatching { Routine.history(c, 2)[today]?.sleepMinutes }.getOrNull()
        if (sleep != null) {
            lines += "ゆうべの睡眠　${sleep / 60}時間${sleep % 60}分"
            if (sleep < 330) tip = "ゆうべは${sleep / 60}時間ちょっとしか寝てないですね…今日は無理しないでくださいね。" + (tip?.let { "\n$it" } ?: "")
        }
        val head = "おはようございます、$name！"
        val say = when {
            tip != null -> "$head\n$tip"
            lines.isEmpty() -> "$head 今日もいっしょにがんばりましょうね♪"
            else -> "$head 今日の段取りです♪"
        }
        return Brief(say, lines)
    }

    // ---------- 夜 ----------

    fun evening(c: Context): Brief {
        val p = Prefs(c)
        val name = p.masterName
        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        val z = ZoneId.systemDefault()
        val lines = ArrayList<String>()
        val praise = ArrayList<String>()

        if (p.careTodo) {
            val all = TodoStore(c).today()
            val doneN = all.count { it.done }
            val left = all.count { !it.done }
            if (all.isNotEmpty()) {
                lines += when {
                    left == 0 -> "ToDo　全部終わり！"
                    doneN == 0 -> "ToDo　残り${left}つ（明日にまわしておきます）"
                    else -> "ToDo　${doneN}つ終わり（残り${left}つは明日にまわしておきます）"
                }
                if (left == 0) praise += "ToDo、全部終わらせてえらいです！" else if (doneN > 0) praise += "ToDoも${doneN}つ片づきましたね。"
            }
        }
        if (p.careMoney) {
            val m = MoneyStore(c)
            val spent = m.monthEntries().filter { !it.income && it.autoFrom != MoneyStore.FIXED &&
                Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() == today }.sumOf { it.amount }
            lines += "今日使ったお金　${MoneyStore.yen(spent)}"
            val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
            val perDay = (m.monthlyBudget - m.monthTotal() + spent) / daysLeft
            if (spent in 1..perDay) praise += "お金も予算の中でした♪"
        }
        if (p.careCalorie) {
            val cal = CalorieStore(c)
            val k = cal.total().kcal
            if (k > 0) lines += "食事　${"%,d".format(k)} / ${"%,d".format(cal.goal)}kcal"
        }
        if (p.careSteps && StepCounter.granted(c)) {
            val s = StepCounter.today(c)
            if (s > 0) lines += "歩数　${"%,d".format(s)}歩"
            if (s >= 8000) praise += "${"%,d".format(s)}歩も歩いたんですね！"
        }
        val next = ArrayList<String>()
        if (p.careSchedule) ScheduleStore(c).on(tomorrow).sortedBy { it.time }.firstOrNull()?.let { next += "${it.timeText()} ${it.title}" }
        if (p.careGarbage) GarbageStore(c).on(tomorrow).takeIf { it.isNotEmpty() }?.let { next += "${GarbageStore.names(it)}の日" }
        if (next.isNotEmpty()) lines += "明日　" + next.joinToString("・")

        val head = "今日もおつかれさまでした、$name！"
        val say = buildString {
            append(head)
            if (praise.isNotEmpty()) append("\n" + praise.take(2).joinToString(""))
            if (next.isNotEmpty()) append("\n明日は${next.first()}です。忘れないように声をかけますね。")
        }
        return Brief(say, lines)
    }
}
