package com.mochimate.maid

import android.content.Context
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Date

/**
 * データをまたいだ気づき。睡眠・帰った時間・歩数・お金・ごはん・調子を日ごとに並べて、
 * 「〇〇の日は△△になりやすい」をさがす。はっきり差がある時だけ出す(データが少ない・差が小さい時は出さない)。
 */
object Insights {

    data class Day(
        val date: LocalDate,
        val sleep: Int?,      // 分
        val back: Int?,       // 帰った時刻(分)
        val steps: Long?,
        val spend: Int,       // その日の支出(固定費はのぞく)
        val konbini: Int,
        val eatOut: Int,
        val kcal: Int?,
        val mood: Double?,    // 体調と気分の平均(1〜5)
        val game: Int? = null,  // ゲームの時間(分)。使用状況の許可がない時は null
        val video: Int? = null, // 動画の時間(分)
    )

    /** key: 同じ気づきかどうか。line: リリのセリフ。fact: AI に渡す事実。strength: 大きいほど目立つ差 */
    data class Insight(val key: String, val line: String, val fact: String, val strength: Double)

    private const val MIN_EACH = 3
    private val KONBINI = Regex("コンビニ|セブン|ファミマ|ファミリーマート|ローソン|ミニストップ|デイリーヤマザキ")

    private var cache: Pair<Long, List<Insight>>? = null

    /** 気づき(強い順)。30分はおなじ結果を使う */
    fun find(c: Context, name: String): List<Insight> {
        cache?.let { (at, list) -> if (System.currentTimeMillis() - at < 30 * 60_000L) return list }
        val list = runCatching { compute(days(c), name) }.getOrDefault(emptyList())
        cache = System.currentTimeMillis() to list
        return list
    }

    /** きのうまでの28日ぶん */
    fun days(c: Context, n: Int = 28): List<Day> {
        val prefs = Prefs(c)
        val z = ZoneId.systemDefault()
        val today = LocalDate.now()
        val rhythm = runCatching { Routine.history(c, n + 1) }.getOrDefault(emptyMap())
        val money = MoneyStore(c)
        val months = (0..2).map { YearMonth.from(today).minusMonths(it.toLong()) }
        val byDay = months.flatMap { money.entriesOf(it) }
            .filter { !it.income && it.autoFrom != MoneyStore.FIXED }
            .groupBy { Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() }
        val cal = CalorieStore(c)
        val cond = ConditionStore(c)
        return (1..n).map { i ->
            val d = today.minusDays(i.toLong())
            val r = rhythm[d]
            val m = byDay[d].orEmpty()
            val food = if (prefs.careCalorie) cal.entries(Date.from(d.atTime(12, 0).atZone(z).toInstant())) else emptyList()
            val cd = cond.get(d)
            val genres = if (ScreenTime.granted(c)) runCatching { ScreenTime.byGenre(c, ScreenTime.on(c, d)).toMap() }.getOrNull() else null
            Day(
                date = d,
                sleep = r?.sleepMinutes?.takeIf { it in 120..900 },
                back = r?.back,
                steps = StepCounter.on(c, d),
                spend = m.sumOf { it.amount },
                konbini = m.filter { KONBINI.containsMatchIn(it.memo) || KONBINI.containsMatchIn(it.autoFrom ?: "") }.sumOf { it.amount },
                eatOut = m.filter { MoneyStore.normalizeCat(it.category) == "外食" }.sumOf { it.amount },
                kcal = food.takeIf { it.isNotEmpty() }?.sumOf { it.kcal },
                mood = listOfNotNull(cd.body, cd.mood).takeIf { it.isNotEmpty() }?.average(),
                game = genres?.let { ((it["ゲーム"] ?: 0L) / 60_000L).toInt() },
                video = genres?.let { ((it["動画"] ?: 0L) / 60_000L).toInt() },
            )
        }
    }

    private fun yen(v: Double) = MoneyStore.yen(Math.round(v / 10.0).toInt() * 10)
    private fun times(r: Double) = "%.1f倍".format(r)

    /** お金を記録している日だけ(何も記録がない日は 0 円とはかぎらない) */
    private fun moneyDays(days: List<Day>): Set<LocalDate> {
        val any = days.filter { it.spend > 0 }
        return if (any.size >= 7) days.map { it.date }.toSet() else emptySet()
    }

    fun compute(days: List<Day>, name: String): List<Insight> {
        val out = ArrayList<Insight>()
        val mDays = moneyDays(days)
        fun <T> split(f: (Day) -> T?, a: (T) -> Boolean, b: (T) -> Boolean): Pair<List<Day>, List<Day>> {
            val has = days.mapNotNull { d -> f(d)?.let { d to it } }
            return has.filter { a(it.second) }.map { it.first } to has.filter { b(it.second) }.map { it.first }
        }
        fun avgMoney(ds: List<Day>, g: (Day) -> Int): Double? =
            ds.filter { it.date in mDays }.takeIf { it.size >= MIN_EACH }?.map { g(it) }?.average()
        fun avgOf(ds: List<Day>, g: (Day) -> Double?): Double? =
            ds.mapNotNull(g).takeIf { it.size >= MIN_EACH }?.average()

        // ---- 睡眠 ----
        val (short, good) = split({ it.sleep }, { it < 360 }, { it >= 420 })
        run {
            val a = avgMoney(short) { it.konbini } ?: return@run
            val b = avgMoney(good) { it.konbini } ?: return@run
            if (a >= 300 && a - b >= 200 && (b == 0.0 || a / b >= 1.5)) {
                val how = if (b < 50) "ふだんよりずっと多い" else "ふだんの${times(a / b)}"
                out += Insight("sleep_konbini",
                    "${name}、気づいちゃいました…寝不足の日って、コンビニで使うお金が${how}なんです。眠いとつい買っちゃいます？",
                    "寝不足(6時間未満)の日のコンビニ代は平均${yen(a)}、よく寝た日は${yen(b)}", (a - b) / 300.0)
            }
        }
        run {
            val a = avgMoney(short) { it.spend } ?: return@run
            val b = avgMoney(good) { it.spend } ?: return@run
            if (b > 0 && a / b >= 1.4 && a - b >= 800) out += Insight("sleep_spend",
                "寝不足の日は、使うお金がふだんの${times(a / b)}くらいになってるみたいです…。つかれてると、ついお財布がゆるみますよね。",
                "寝不足の日の支出は平均${yen(a)}、よく寝た日は${yen(b)}", (a - b) / 1000.0)
        }
        run {
            val a = avgOf(short) { it.mood } ?: return@run
            val b = avgOf(good) { it.mood } ?: return@run
            if (b - a >= 0.7) out += Insight("sleep_mood",
                "よく寝た日のほうが、調子の記録がいいんですよ！やっぱり睡眠って大事ですね♪",
                "よく寝た日の調子は平均${"%.1f".format(b)}/5、寝不足の日は${"%.1f".format(a)}/5", (b - a) * 1.5)
        }
        run {
            val a = avgOf(short) { it.kcal?.toDouble() } ?: return@run
            val b = avgOf(good) { it.kcal?.toDouble() } ?: return@run
            if (a - b >= 250) out += Insight("sleep_kcal",
                "寝不足の日って、食べる量がふだんより${Math.round((a - b) / 10) * 10}kcalくらい多いみたいです。眠いとおなかすきますよね…",
                "寝不足の日の摂取カロリーは平均${a.toInt()}kcal、よく寝た日は${b.toInt()}kcal", (a - b) / 300.0)
        }

        // ---- 帰りの時間 ----
        val (late, early) = split({ it.back }, { it >= 20 * 60 + 30 }, { it < 19 * 60 + 30 })
        run {
            val a = avgMoney(late) { it.eatOut } ?: return@run
            val b = avgMoney(early) { it.eatOut } ?: return@run
            if (a >= 400 && a - b >= 300 && (b == 0.0 || a / b >= 1.5)) out += Insight("late_eatout",
                "帰りがおそい日は、外食が増えてるみたいです。おそい日用に、なにかストックしておきます？",
                "帰りが20時半より後の日の外食代は平均${yen(a)}、早い日は${yen(b)}", (a - b) / 400.0)
        }
        run {
            val a = avgOf(late) { it.sleep?.toDouble() } ?: return@run
            val b = avgOf(early) { it.sleep?.toDouble() } ?: return@run
            // その日の夜の睡眠は次の日に入っているので、ここでは「帰りがおそい日の前の夜」ではなく、ゆるく比べる
            if (b - a >= 60) out += Insight("late_sleep",
                "帰りがおそい日は、睡眠が${((b - a) / 60).toInt()}時間くらい短くなってるみたいです…。おそい日こそ、早めに休みましょうね。",
                "帰りがおそい日の睡眠は平均${(a / 60).toInt()}時間${(a % 60).toInt()}分、早い日は${(b / 60).toInt()}時間${(b % 60).toInt()}分", (b - a) / 60.0)
        }

        // ---- 歩数 ----
        val (walk, still) = split({ it.steps }, { it >= 7000 }, { it in 1 until 3000 })
        run {
            val a = avgOf(walk) { it.mood } ?: return@run
            val b = avgOf(still) { it.mood } ?: return@run
            if (a - b >= 0.7) out += Insight("steps_mood",
                "たくさん歩いた日は、調子がいい日が多いんです！体を動かすって大事ですね。わたしも一緒に歩きたいです♪",
                "7000歩以上の日の調子は平均${"%.1f".format(a)}/5、3000歩未満の日は${"%.1f".format(b)}/5", (a - b) * 1.5)
        }

        // ---- ゲーム・動画 × その夜の睡眠 ----
        // Day.sleep は「その日の朝に起きた睡眠」なので、その日の夜の睡眠は次の日の sleep
        val nextSleep = days.associate { it.date to it.sleep }
        fun sleepAfter(x: Day) = nextSleep[x.date.plusDays(1)]
        for ((key, label, get) in listOf(
            Triple("game_sleep", "ゲーム", { x: Day -> x.game }),
            Triple("video_sleep", "動画", { x: Day -> x.video }),
        )) run {
            val (lot, little) = split(get, { it >= 90 }, { it < 30 })
            val a = avgOf(lot) { sleepAfter(it)?.toDouble() } ?: return@run
            val b = avgOf(little) { sleepAfter(it)?.toDouble() } ?: return@run
            if (b - a >= 40) out += Insight(key,
                "${label}をたくさんした日の夜は、睡眠が${Math.round((b - a) / 10) * 10}分くらい短くなってるみたいです…。楽しいのはわかりますけど、ほどほどに〜！",
                "${label}を1時間半以上した日の夜の睡眠は平均${hm(a)}、30分未満の日は${hm(b)}", (b - a) / 60.0)
        }
        run {
            val (lot, little) = split({ it.game }, { it >= 90 }, { it < 30 })
            val a = avgOf(lot) { it.mood } ?: return@run
            val b = avgOf(little) { it.mood } ?: return@run
            if (b - a >= 0.7) out += Insight("game_mood",
                "ゲームを長くした日って、調子の記録がちょっと低めなんです。つかれちゃってるのかも…？",
                "ゲームを1時間半以上した日の調子は平均${"%.1f".format(a)}/5、30分未満の日は${"%.1f".format(b)}/5", (b - a) * 1.2)
        }

        // ---- 曜日 ----
        val (we, wd) = days.partition { it.date.dayOfWeek == DayOfWeek.SATURDAY || it.date.dayOfWeek == DayOfWeek.SUNDAY }
        run {
            val a = avgMoney(we) { it.spend } ?: return@run
            val b = avgMoney(wd) { it.spend } ?: return@run
            if (b > 0 && a / b >= 1.8 && a - b >= 1500) out += Insight("weekend_spend",
                "週末は、平日の${times(a / b)}くらいお金を使ってます。楽しんでる証拠ですけどね！えへへ",
                "週末の支出は1日平均${yen(a)}、平日は${yen(b)}", (a - b) / 2000.0)
        }
        return out.sortedByDescending { it.strength }
    }

    // ---------- 1週間まとめ ----------

    data class Week(val lines: List<String>, val say: String, val hasData: Boolean)

    private fun avgI(xs: List<Int?>) = xs.filterNotNull().takeIf { it.size >= 3 }?.average()
    private fun hm(m: Double) = if (m < 60) "${m.toInt()}分" else "${(m / 60).toInt()}時間${(m % 60).toInt()}分"
    private fun clock(m: Double) = "%d:%02d".format((m / 60).toInt() % 24, (m % 60).toInt())

    /** きのうまでの7日と、その前の7日をくらべる */
    fun week(c: Context, name: String): Week {
        val all = runCatching { days(c, 14) }.getOrDefault(emptyList())
        val now = all.take(7); val before = all.drop(7)
        val lines = ArrayList<String>()
        val good = ArrayList<String>(); val care = ArrayList<String>()
        avgI(now.map { it.sleep })?.let { s ->
            val p = avgI(before.map { it.sleep })
            lines += "睡眠　1日 ${hm(s)}" + (p?.let { "（先週より${if (s >= p) "+" else "−"}${Math.abs(Math.round(s - p))}分）" } ?: "")
            if (p != null && s - p >= 20) good += "先週よりよく寝られてました"
            if (s < 360) care += "睡眠がちょっと少なめでした"
        }
        avgI(now.map { it.back })?.let { lines += "帰った時間　だいたい ${clock(it)}" }
        now.mapNotNull { it.steps }.takeIf { it.size >= 3 }?.average()?.let { st ->
            val p = before.mapNotNull { it.steps }.takeIf { it.size >= 3 }?.average()
            lines += "歩数　1日 ${"%,d".format(st.toLong())}歩" + (p?.let { "（先週 ${"%,d".format(it.toLong())}歩）" } ?: "")
            if (p != null && st - p >= 1000) good += "先週よりたくさん歩いてました"
        }
        if (now.count { it.spend > 0 } >= 3) {
            val t = now.sumOf { it.spend }
            val p = before.takeIf { b -> b.count { it.spend > 0 } >= 3 }?.sumOf { it.spend }
            lines += "使ったお金　${MoneyStore.yen(t)}" + (p?.let { "（先週 ${MoneyStore.yen(it)}）" } ?: "")
            if (p != null && p - t >= 1000) good += "お金も先週より${MoneyStore.yen(p - t)}少なかったです"
            if (p != null && t - p >= 5000) care += "お金は先週より少し多めでした"
        }
        now.mapNotNull { it.game }.takeIf { it.size >= 3 && it.any { g -> g > 0 } }?.average()?.let { g ->
            val p = before.mapNotNull { it.game }.takeIf { it.size >= 3 }?.average()
            lines += "ゲーム　1日 ${hm(g)}" + (p?.let { "（先週 ${hm(it)}）" } ?: "")
            if (p != null && p - g >= 30) good += "ゲームの時間が先週より減ってました"
        }
        now.mapNotNull { it.video }.takeIf { it.size >= 3 && it.any { v -> v > 0 } }?.average()?.let { v ->
            lines += "動画　1日 ${hm(v)}"
        }
        now.mapNotNull { it.mood }.takeIf { it.size >= 3 }?.average()?.let { m ->
            lines += "調子　平均 ${"%.1f".format(m)} / 5"
            if (m >= 4) good += "調子のいい日が多かったです" else if (m < 2.5) care += "しんどい日が多かったみたいです"
        }
        val say = when {
            lines.isEmpty() -> "${name}、1週間おつかれさまでした！記録がたまったら、まとめもお伝えしますね♪"
            good.isNotEmpty() -> "${name}、1週間のまとめです！${good.take(2).joinToString("し、")}。えらいです♪" +
                (care.firstOrNull()?.let { " でも、$it。来週はそこだけ一緒に気をつけましょ！" } ?: "")
            care.isNotEmpty() -> "${name}、1週間おつかれさまでした。${care.first()}…来週は、ちょっとだけ自分にやさしくしましょうね。"
            else -> "${name}、1週間おつかれさまでした！先週とだいたい同じペースでしたよ。安定してるのもえらいです♪"
        }
        return Week(lines, say, lines.isNotEmpty())
    }

    // ---------- データのたまり具合 ----------

    data class Progress(val label: String, val days: Int)

    /** 28日のうち、それぞれの記録がある日数 */
    fun progress(c: Context): List<Progress> {
        val ds = runCatching { days(c) }.getOrDefault(emptyList())
        val p = Prefs(c)
        return buildList {
            add(Progress("睡眠（自動）", ds.count { it.sleep != null }))
            if (p.homeEnabled) add(Progress("帰った時間（自動）", ds.count { it.back != null }))
            add(Progress("歩数（自動）", ds.count { it.steps != null }))
            if (p.careMoney) add(Progress("お金", ds.count { it.spend > 0 }))
            if (p.careCondition) add(Progress("調子", ds.count { it.mood != null }))
            if (p.careCalorie) add(Progress("ごはん", ds.count { it.kcal != null }))
        }
    }

    /** 気づきやすくなる目安の日数 */
    const val ENOUGH_DAYS = 14

    /** AI に渡す用(上から3つ) */
    fun facts(c: Context, name: String): String? =
        find(c, name).take(3).takeIf { it.isNotEmpty() }?.joinToString("\n") { "・${it.fact}" }
}
