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

    /** 吹き出しに並べる1行: アイコン・色・見出し・中身 */
    data class Item(val icon: Int, val color: Int, val label: String, val value: String)
    data class Brief(val say: String, val items: List<Item>) {
        val lines get() = items.map { "${it.label}　${it.value}" }
    }

    /** 吹き出しの中に出す、アイコンつきの小さな一覧(表のようにしない) */
    fun itemsView(c: Context, items: List<Item>): android.view.View {
        val d = c.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val box = android.widget.LinearLayout(c).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFFFFF4F1.toInt()); cornerRadius = px(16).toFloat() }
            setPadding(px(12), px(6), px(12), px(8))
        }
        for (it in items) {
            val row = android.widget.LinearLayout(c).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0, px(6), 0, 0) }
            row.addView(android.widget.FrameLayout(c).apply {
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor((it.color and 0x00FFFFFF) or 0x2E000000) }
                addView(android.widget.ImageView(c).apply { setImageResource(it.icon); setColorFilter(it.color) },
                    android.widget.FrameLayout.LayoutParams(px(16), px(16), android.view.Gravity.CENTER))
            }, android.widget.LinearLayout.LayoutParams(px(28), px(28)).apply { marginEnd = px(10) })
            val t = android.widget.LinearLayout(c).apply { orientation = android.widget.LinearLayout.VERTICAL }
            t.addView(android.widget.TextView(c).apply { text = it.label; textSize = 11f; setTextColor(c.getColor(R.color.ink_sub)) })
            t.addView(android.widget.TextView(c).apply { text = it.value; textSize = 14f; setTextColor(c.getColor(R.color.ink)); paint.isFakeBoldText = true })
            row.addView(t, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(row)
        }
        return box
    }

    private fun sp(c: Context) = c.getSharedPreferences("mochi_daily", Context.MODE_PRIVATE)
    fun done(c: Context, key: String) = sp(c).getString(key, null) == LocalDate.now().toString()
    fun mark(c: Context, key: String) = sp(c).edit().putString(key, LocalDate.now().toString()).apply()

    // ---------- 朝 ----------

    fun morning(c: Context): Brief {
        val p = Prefs(c)
        val name = p.masterName
        val today = LocalDate.now()
        val lines = ArrayList<Item>()
        var tip: String? = null

        if (p.careWeather) WeatherRepository.cachedToday(p)?.let { w ->
            val rain = w.isRainy || w.rainChance >= 50
            lines += Item(if (rain) R.drawable.ic_ms_umbrella_fill else R.drawable.ic_ms_sunny_fill, if (rain) 0xFF257DE0.toInt() else 0xFFF2A600.toInt(), "天気", "${w.label} ${w.max.roundToInt()}℃" + if (rain) "・傘を" else "")
            if (rain) tip = "雨みたいなので、傘を忘れないでくださいね！"
        }
        if (p.careSchedule) ScheduleStore(c).on(today).sortedBy { it.time }.takeIf { it.isNotEmpty() }?.let { ps ->
            lines += Item(R.drawable.ic_ms_calendar_month_fill, 0xFF00B894.toInt(), "予定", "${ps.first().timeText()} ${ps.first().title}" + if (ps.size > 1) " ほか${ps.size - 1}件" else "")
            if (tip == null && ps.first().time != null) tip = "${ps.first().timeText()}から「${ps.first().title}」ですよ。"
        }
        if (p.careGarbage) GarbageStore(c).on(today).takeIf { it.isNotEmpty() }?.let {
            lines += Item(R.drawable.ic_ms_delete_fill, 0xFF8A8A8A.toInt(), "ゴミ出し", GarbageStore.names(it))
            if (tip == null) tip = "今日は${GarbageStore.names(it)}の日です！出し忘れないように〜"
        }
        if (p.careTodo) TodoStore(c).today().filter { !it.done }.takeIf { it.isNotEmpty() }?.let { left ->
            lines += Item(R.drawable.ic_ms_task_alt_fill, 0xFF6A4CE2.toInt(), "ToDo", "${left.size}つ（${left.first().text}" + if (left.size > 1) " など）" else "）")
        }
        val sleep = runCatching { Routine.history(c, 2)[today]?.sleepMinutes }.getOrNull()
        if (sleep != null) {
            lines += Item(R.drawable.ic_ms_bedtime_fill, 0xFF2F4A7A.toInt(), "ゆうべの睡眠", "${sleep / 60}時間${sleep % 60}分")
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
        val lines = ArrayList<Item>()
        val praise = ArrayList<String>()

        if (p.careTodo) {
            val all = TodoStore(c).today()
            val doneN = all.count { it.done }
            val left = all.count { !it.done }
            if (all.isNotEmpty()) {
                lines += Item(R.drawable.ic_ms_task_alt_fill, 0xFF6A4CE2.toInt(), "ToDo", when {
                    left == 0 -> "全部終わり！"
                    doneN == 0 -> "残り${left}つは明日にまわします"
                    else -> "${doneN}つ終わり・残り${left}つは明日に"
                })
                if (left == 0) praise += "ToDo、全部終わらせてえらいです！" else if (doneN > 0) praise += "ToDoも${doneN}つ片づきましたね。"
            }
        }
        if (p.careMoney) {
            val m = MoneyStore(c)
            val spent = m.monthEntries().filter { !it.income && it.autoFrom != MoneyStore.FIXED &&
                Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() == today }.sumOf { it.amount }
            lines += Item(R.drawable.ic_ms_account_balance_wallet_fill, 0xFF257DE0.toInt(), "今日使ったお金", MoneyStore.yen(spent))
            val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
            val perDay = (m.monthlyBudget - m.monthTotal() + spent) / daysLeft
            if (spent in 1..perDay) praise += "お金も予算の中でした♪"
        }
        if (p.careCalorie) {
            val cal = CalorieStore(c)
            val k = cal.total().kcal
            if (k > 0) lines += Item(R.drawable.ic_ms_rice_bowl_fill, 0xFFF47230.toInt(), "食事", "${"%,d".format(k)} / ${"%,d".format(cal.goal)}kcal")
        }
        if (p.careSteps && StepCounter.granted(c)) {
            val s = StepCounter.today(c)
            if (s > 0) lines += Item(R.drawable.ic_ms_directions_walk_fill, 0xFF008A17.toInt(), "歩数", "${"%,d".format(s)}歩")
            if (s >= 8000) praise += "${"%,d".format(s)}歩も歩いたんですね！"
        }
        val next = ArrayList<String>()
        if (p.careSchedule) ScheduleStore(c).on(tomorrow).sortedBy { it.time }.firstOrNull()?.let { next += "${it.timeText()} ${it.title}" }
        if (p.careGarbage) GarbageStore(c).on(tomorrow).takeIf { it.isNotEmpty() }?.let { next += "${GarbageStore.names(it)}の日" }
        if (next.isNotEmpty()) lines += Item(R.drawable.ic_ms_event_upcoming_fill, 0xFFEE7FAC.toInt(), "明日", next.joinToString("・"))

        val head = "今日もおつかれさまでした、$name！"
        val say = buildString {
            append(head)
            if (praise.isNotEmpty()) append("\n" + praise.take(2).joinToString(""))
            if (next.isNotEmpty()) append("\n明日のことは、わたしが覚えておきますね。")
        }
        return Brief(say, lines)
    }
}
