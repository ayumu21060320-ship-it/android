package com.mochimate.maid

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * リリの日記: その日の記録から、リリが短い日記を書く。下に貼る小さなグラフ(シール)も選ぶ。
 * 今日の日記は夜(DaySummary.HOUR)に書く。それまでの今日のページは draft(シールは今日ここまでの分)。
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

    /** draft = 今日の、まだ日記を書く前(23時まで)。ホームでは「まだ書く時間じゃない」と出す */
    data class Page(val date: LocalDate, val text: String, val mood: Mood, val stickers: List<Sticker>, val draft: Boolean = false, val lines: List<String> = emptyList(), val timeline: Timeline? = null)

    /**
     * その日のタイムスケジュール(0時からの分)。リリがつけた記録だけから作る。
     * sleptFrom = 前の夜に寝た時間(0時より前なら null で、0時からねていたことにする)
     * sleepAt = その夜に寝た時間(24時より前の時だけ)
     */
    data class Timeline(val sleptFrom: Int?, val wake: Int?, val leave: Int?, val back: Int?, val sleepAt: Int?, val meals: List<Pair<Meal, Int>>,
                        /** 予定表の予定(時間つき)。allDay = 時間のない予定の名前 */
                        val plans: List<Pair<String, Int>> = emptyList(), val allDay: List<String> = emptyList()) {
        val empty get() = wake == null && leave == null && back == null && sleepAt == null && meals.isEmpty() && plans.isEmpty() && allDay.isEmpty()
    }

    fun timeline(c: Context, date: LocalDate): Timeline? = runCatching {
        val p = Prefs(c)
        var r: DayRhythm? = null; var prev: DayRhythm? = null
        if (p.careRoutine) {
            val back = java.time.temporal.ChronoUnit.DAYS.between(date, LocalDate.now()).toInt() + 2
            if (back <= 30) { val h = Routine.history(c, back); r = h[date]; prev = h[date.minusDays(1)] }
        }
        val wake = r?.wake
        // 前の夜に寝たのが0時をすぎてから(起きる前)なら、その時間から
        val sleptFrom = prev?.sleep?.takeIf { wake != null && it < wake }
        // その夜に寝たのが24時より前(夕方から)なら帯の右はしに
        val sleepAt = r?.sleep?.takeIf { it >= 12 * 60 }
        val meals = if (p.careCalorie) CalorieStore(c).entries(Date.from(date.atStartOfDay(z).toInstant()))
            .groupBy { it.meal }.map { (m, l) -> m to l.minOf { e -> Instant.ofEpochMilli(e.time).atZone(z).toLocalTime().let { it.hour * 60 + it.minute } } }
            .sortedBy { it.second } else emptyList()
        val plans = if (p.careSchedule) runCatching { ScheduleStore(c).on(date) }.getOrDefault(emptyList()) else emptyList()
        Timeline(sleptFrom, wake, r?.leave, r?.back?.takeIf { b -> r.leave == null || b > r.leave!! }, sleepAt, meals,
            plans.mapNotNull { pl -> pl.time?.let { clean(pl.title) to it.hour * 60 + it.minute } }.sortedBy { it.second },
            plans.filter { it.time == null }.map { clean(it.title) }).takeIf { !it.empty }
    }.getOrNull()

    /** ページのすみのリリの顔 */
    enum class Mood { HAPPY, NORMAL, WORRIED }

    private val z get() = ZoneId.systemDefault()
    /** 記録の名前のかっこ書き(「(1個)」「(目安)」など)は、日記では外す */
    private fun clean(t: String) = t.replace(Regex("[（(][^）)]*[）)]"), "").trim().ifEmpty { t }
    private fun hm(min: Int) = FocusStore.hm(min)

    /** 顔のまわりの色(カレンダーで、ひと目でわかるように) */
    fun moodColor(m: Mood) = when (m) { Mood.HAPPY -> 0xFFFDE2EA.toInt(); Mood.WORRIED -> 0xFFDDEBFA.toInt(); else -> 0xFFFFF1CF.toInt() }

    fun moodFace(m: Mood) = when (m) { Mood.HAPPY -> R.drawable.diary_face_happy; Mood.WORRIED -> R.drawable.diary_face_worried; else -> R.drawable.diary_face_normal }

    // ---------- 書いた日記は、その夜のまま残す ----------
    private fun store(c: Context) = c.getSharedPreferences("mochi_diary", Context.MODE_PRIVATE)

    /** 夜に書いた日記を保存する(あとで記録や書き方が変わっても、その夜の文章のまま) */
    fun save(c: Context, p: Page) {
        if (p.draft) return
        store(c).edit().putString(p.date.toString(), org.json.JSONObject().put("t", p.text).put("m", p.mood.name).toString()).apply()
    }

    /** 保存してある日記(文章と顔)。なければ null */
    fun saved(c: Context, date: LocalDate): Pair<String, Mood>? = runCatching {
        val o = org.json.JSONObject(store(c).getString(date.toString(), null) ?: return null)
        o.getString("t") to Mood.valueOf(o.getString("m"))
    }.getOrNull()

    /** useSaved = false の時は、保存してある文章を使わず、今の記録から書き直す(夜に日記を書く時) */
    fun page(c: Context, date: LocalDate, useSaved: Boolean = true): Page {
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
                lines += if (today) "今日はなにを食べたんですか？あとで教えてくださいね♪" else "ごはんの記録はありませんでした"
                // 今日のメモには、まだ食べていなくても 0kcal で出す(お金の 0円 と同じ)
                if (today) stickers += Sticker.Bar("food", "食べた量", "0kcal", "目標 ${"%,d".format(st.goal)}", 0f, 0xFFF47230.toInt())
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

        // その日の流れ(予定・帰った時間)は、タイムスケジュールの表ではなくリリの言葉で
        runCatching {
            val tl = timeline(c, date)
            val titles = (tl?.plans?.map { it.first }.orEmpty() + tl?.allDay.orEmpty()).distinct()
            if (titles.isNotEmpty()) lines.add(0, (if (today) "今日は" else "この日は") + titles.take(2).joinToString("と") { "「$it」" } + "がありましたね")
            tl?.back?.takeIf { it >= 17 * 60 }?.let { b -> lines.add(if (titles.isNotEmpty()) 1 else 0, "帰ってきたのは${b / 60}時すぎでした") }
        }

        // 明日のこと(今日のページだけ)
        if (today) {
            val tomorrow = date.plusDays(1)
            if (p.careGarbage) runCatching { GarbageStore(c).on(tomorrow).takeIf { it.isNotEmpty() }?.let { lines += "明日は${GarbageStore.names(it)}の日ですよ" } }
            if (p.careSchedule) runCatching { ScheduleStore(c).on(tomorrow).firstOrNull()?.let { lines += "明日は「${it.title}」があります" } }
        }

        val draft = today && !DaySummary.written(c)
        // しめのひと言(今日の日記を書く前は書かない)
        if (!draft) lines += when {
            !today -> if (worry > good) "明日はもっといい日になりますように" else "いい一日でした"
            worry >= 2 -> "今夜はゆっくり休んでくださいね"
            worry == 1 -> "むりしないでくださいね"
            else -> "今日もおつかれさまでした"
        }
        // シールは4枚まで(大事な順)
        val order = listOf("money", "food", "sleep", "weight", "mood", "focus", "screen")
        val picked = stickers.sortedBy { order.indexOf(it.key) }.take(4)
        val text = lines.take(6).joinToString("") { if (it.last() in "。！？♪") it else "$it。" }
        val mood = when { worry >= 2 -> Mood.WORRIED; good >= worry -> Mood.HAPPY; else -> Mood.NORMAL }
        // 夜に書いて保存した日記があれば、その文章と顔のまま(グラフの付箋は記録から)
        if (useSaved) saved(c, date)?.let { (t, m) -> if (!draft) return Page(date, t, m, picked, false, timeline = timeline(c, date)) }
        return Page(date, text, mood, picked, draft, lines.take(6), timeline(c, date))
    }
}
