package com.mochimate.maid

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * リリの日記: その日の記録から、リリが短い日記を書く。下に貼る小さなグラフ(シール)も選ぶ。
 * 今日のページは、夜(DaySummary.HOUR)に日記を書くまでは「書きかけのメモ」(箇条書き・しめのひと言なし)。
 * 文章は今は決まった型で作っている。会話パターンができたら、ここを差しかえる。
 */
object Diary {

    /** 日記の下に貼るシール(グラフつき) */
    sealed class Sticker(val key: String, val label: String, val value: String, val sub: String?) {
        class Donut(label: String, value: String, sub: String?, val slices: List<Pair<Int, Int>>) : Sticker("money", label, value, sub)
        class Bar(key: String, label: String, value: String, sub: String?, val ratio: Float, val color: Int) : Sticker(key, label, value, sub)
        class Line(label: String, value: String, sub: String?, val points: List<Double>) : Sticker("weight", label, value, sub)
        class Faces(label: String, value: String, sub: String?) : Sticker("mood", label, value, sub)
    }

    /** draft = 今日の、まだ日記にする前(23時まで)の書きかけメモ。text は「・」の箇条書きになる */
    data class Page(val date: LocalDate, val text: String, val mood: Mood, val stickers: List<Sticker>, val draft: Boolean = false)

    /** ページのすみのリリの顔 */
    enum class Mood { HAPPY, NORMAL, WORRIED }

    private val z get() = ZoneId.systemDefault()
    /** 記録の名前のかっこ書き(「(1個)」「(目安)」など)は、日記では外す */
    private fun clean(t: String) = t.replace(Regex("[（(][^）)]*[）)]"), "").trim().ifEmpty { t }
    private fun hm(min: Int) = FocusStore.hm(min)

    fun page(c: Context, date: LocalDate): Page {
        val p = Prefs(c)
        val name = p.masterName
        val today = date == LocalDate.now()
        val lines = ArrayList<String>()
        val stickers = ArrayList<Sticker>()
        var worry = 0
        var good = 0

        // ごはん
        if (p.careCalorie) runCatching {
            val st = CalorieStore(c)
            val list = st.entries(Date.from(date.atStartOfDay(z).toInstant()))
            val k = list.sumOf { it.kcal }
            if (list.isEmpty()) {
                lines += if (today) "ごはんの記録がまだです。食べたら教えてくださいね" else "ごはんの記録はありませんでした"
            } else {
                val has = list.map { it.meal }.toSet()
                val big = list.maxByOrNull { it.kcal }
                if (Meal.BREAKFAST !in has && (Meal.LUNCH in has || Meal.DINNER in has)) { lines += "${name}は朝ごはんぬきでした"; worry++ }
                big?.let { lines += "いちばん食べたのは${clean(it.name)}（${it.kcal}kcal）" }
                when {
                    k > st.goal + 300 -> { lines += "ちょっと食べすぎちゃったかも"; worry++ }
                    k < st.goal / 2 && !today -> { lines += "量は少なめでした"; worry++ }
                    else -> good++
                }
                stickers += Sticker.Bar("food", "食べた量", "${"%,d".format(k)}kcal", "目標 ${"%,d".format(st.goal)}", k.toFloat() / st.goal, 0xFFF47230.toInt())
            }
        }

        // お金
        if (p.careMoney) runCatching {
            val m = MoneyStore(c)
            val month = m.monthEntries(date.atTime(12, 0).atZone(z).toInstant().toEpochMilli()).filter { !it.income }
            val day = month.filter { Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() == date && it.autoFrom != MoneyStore.FIXED }
            val spent = day.sumOf { it.amount }
            if (day.isEmpty()) { lines += "お金は使わなかったみたい。えらい！"; good++ }
            else {
                val big = day.maxByOrNull { it.amount }!!
                lines += "${clean(big.memo.ifBlank { big.category })}に${MoneyStore.yen(big.amount)}" + if (day.size > 1) "、ぜんぶで${MoneyStore.yen(spent)}使いました" else "使いました"
            }
            val upTo = month.filter { !Instant.ofEpochMilli(it.time).atZone(z).toLocalDate().isAfter(date) }
            val cats = upTo.groupBy { MoneyStore.normalizeCat(it.category) }.map { (k, v) -> MoneyStore.cat(k).color to v.sumOf { it.amount } }.sortedByDescending { it.second }
            stickers += Sticker.Donut("使ったお金", MoneyStore.yen(spent), "今月 ${MoneyStore.yen(upTo.sumOf { it.amount })}", cats)
        }

        // 睡眠(前の夜に寝た〜その日起きた)
        if (p.careRoutine) runCatching {
            val back = java.time.temporal.ChronoUnit.DAYS.between(date, LocalDate.now()).toInt() + 2
            if (back <= 30) {
                val h = Routine.history(c, back)
                val wake = h[date]?.wake
                val slept = h[date.minusDays(1)]?.sleep
                if (wake != null && slept != null) {
                    val min = ((wake - slept) + 1440) % 1440
                    when {
                        min < 360 -> { lines += "ゆうべは${hm(min)}しか寝てなくて、ちょっと心配です"; worry++ }
                        min >= 420 -> { lines += "よく眠れたみたいでよかった"; good++ }
                    }
                    stickers += Sticker.Bar("sleep", "睡眠", hm(min), "${Routine.hhmm(slept)}〜${Routine.hhmm(wake)}", min / 480f, 0xFF2F4A7A.toInt())
                }
            }
        }

        // 体重(その日はかった時だけ)
        if (p.careWeight) runCatching {
            val all = WeightStore(c).all()
            all.firstOrNull { it.first == date }?.let { (_, kg) ->
                val prev = all.lastOrNull { it.first < date }
                val diff = prev?.let { kg - it.second }
                lines += "体重は%.1fkg".format(kg) + (diff?.let { if (it < -0.05) "。前より%.1fkg減りました！".format(-it) else if (it > 0.05) "。前より%.1fkg増えてました".format(it) else "。前と同じくらい" } ?: "")
                stickers += Sticker.Line("体重", "%.1fkg".format(kg), diff?.let { (if (it > 0) "+" else if (it < 0) "−" else "±") + "%.1f".format(kotlin.math.abs(it)) }, all.filter { !it.first.isAfter(date) }.takeLast(14).map { it.second })
            }
        }

        // 体調・気分
        if (p.careCondition) runCatching {
            val v = ConditionStore(c).get(date)
            if (v.body != null || v.mood != null) {
                if ((v.body ?: 5) <= 2) { lines += "体調がよくないみたい。無理しないでくださいね"; worry++ }
                else if ((v.mood ?: 5) <= 2) { lines += "ちょっと元気がなさそうでした"; worry++ }
                stickers += Sticker.Faces("体調・気分", "体 ${ConditionStore.face(v.body)}  気分 ${ConditionStore.face(v.mood)}", null)
            }
        }

        // 集中
        if (p.careFocus) runCatching {
            val min = FocusStore(c).minutesOn(date)
            if (min > 0) { lines += "${hm(min)}も集中してがんばってました"; good++; stickers += Sticker.Bar("focus", "集中", hm(min), null, min / 120f, 0xFF008A17.toInt()) }
        }

        // スマホ時間(長かった日だけ)
        if (p.careScreenTime && ScreenTime.granted(c)) runCatching {
            val ms = ScreenTime.on(c, date).sumOf { it.second }
            val min = (ms / 60_000L).toInt()
            if (min >= 300) { lines += "スマホは${hm(min)}。ちょっと長めでした"; worry++ }
            if (min > 0) stickers += Sticker.Bar("screen", "スマホ", hm(min), null, min / 480f, 0xFFEC4647.toInt())
        }

        // 明日のこと(今日のページだけ)
        if (today) {
            val tomorrow = date.plusDays(1)
            if (p.careGarbage) runCatching { GarbageStore(c).on(tomorrow).takeIf { it.isNotEmpty() }?.let { lines += "明日は${GarbageStore.names(it)}の日ですよ" } }
            if (p.careSchedule) runCatching { ScheduleStore(c).on(tomorrow).firstOrNull()?.let { lines += "明日は「${it.title}」があります" } }
        }

        val draft = today && !DaySummary.written(c)
        // しめのひと言(書きかけのメモには書かない)
        if (!draft) lines += when {
            !today -> if (worry > good) "明日はもっといい日になりますように" else "いい一日でした"
            worry >= 2 -> "今夜はゆっくり休んでくださいね"
            worry == 1 -> "むりしないでくださいね"
            else -> "今日もおつかれさまでした"
        }
        // シールは4枚まで(大事な順)
        val order = listOf("money", "food", "sleep", "weight", "mood", "focus", "screen")
        val picked = stickers.sortedBy { order.indexOf(it.key) }.take(4)
        val text = if (draft) lines.ifEmpty { listOf("まだメモすることがないです。なにかあったら教えてくださいね") }.take(6).joinToString("\n") { "・" + it.trimEnd('。') }
            else lines.take(6).joinToString("") { if (it.last() in "。！？♪") it else "$it。" }
        val mood = when { worry >= 2 -> Mood.WORRIED; good >= worry -> Mood.HAPPY; else -> Mood.NORMAL }
        return Page(date, text, mood, picked, draft)
    }
}
