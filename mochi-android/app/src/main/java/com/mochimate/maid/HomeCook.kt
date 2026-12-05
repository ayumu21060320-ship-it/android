package com.mochimate.maid

import android.content.Context
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt

/**
 * 自炊のお金。
 * - 写真から: AI が見積もった「1人分の材料費」をその場でひと言(目安)
 * - 本当の数字: 家計簿の食費(スーパー代など) ÷ 家で食べた回数
 * 家計簿には足さない(買った時にもうついているので、2回数えないように)
 */
object HomeCook {

    data class Month(val foodYen: Int, val homeMeals: Int, val eatOutCount: Int, val eatOutYen: Int) {
        /** 自炊1食あたり(5食以上たまってから) */
        val perMeal: Int? get() = if (homeMeals >= 5 && foodYen > 0) (foodYen.toDouble() / homeMeals).roundToInt() else null
        /** 外食1回あたり */
        val eatOutAvg: Int? get() = if (eatOutCount >= 2) (eatOutYen.toDouble() / eatOutCount).roundToInt() else null
    }

    fun month(c: Context, ym: YearMonth = YearMonth.now(), today: LocalDate = LocalDate.now()): Month {
        val money = MoneyStore(c).entriesOf(ym).filter { !it.income }
        val food = money.filter { it.category == "食費" }.sumOf { it.amount }
        val out = money.filter { it.category == "外食" }
        val cal = CalorieStore(c)
        val z = ZoneId.systemDefault()
        var meals = 0
        for (d in 1..ym.lengthOfMonth()) {
            val day = ym.atDay(d)
            if (day.isAfter(today)) break
            meals += cal.entries(Date.from(day.atStartOfDay(z).toInstant())).map { it.meal }.filter { it != Meal.SNACK }.distinct().size
        }
        return Month(food, (meals - out.size).coerceAtLeast(0), out.size, out.sumOf { it.amount })
    }

    /** 写真でつけたごはんが自炊なら、材料費のひと言。言わなくていい時は null */
    fun line(c: Context, saved: List<FoodEntry>): String? {
        val yen = saved.sumOf { it.yen }
        if (yen <= 0) return null
        val m = runCatching { month(c) }.getOrNull()
        return line(yen, saved.first().meal, m?.perMeal, m?.eatOutAvg)
    }

    /** 晩ごはんの時か、いつもより安い・高い時だけ言う(毎回だとうるさいので) */
    fun line(yen: Int, meal: Meal, usual: Int?, eatOut: Int?): String? {
        val cheap = usual != null && yen < usual * 0.7
        val rich = usual != null && yen > usual * 1.3
        if (meal != Meal.DINNER && !cheap && !rich) return null
        val y = "%,d".format((yen / 10.0).roundToInt() * 10)
        val head = "材料費は、だいたい${y}円くらいかな？"
        return head + when {
            cheap -> "いつもの自炊（1食${"%,d".format(usual)}円くらい）より安上がりです！やりくり上手ですね♪"
            rich -> "今日はちょっとぜいたくですね。たまにはいいと思います♪"
            eatOut != null && eatOut >= yen + 200 -> "外で食べるといつも${"%,d".format(eatOut)}円くらいだから、だいぶお得ですね♪"
            else -> "自炊、えらいです♪"
        }
    }
}
