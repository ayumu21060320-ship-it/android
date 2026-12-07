package com.mochimate.maid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

/**
 * 記録係(AI)。会話の流れと、今ある記録(今日・昨日・おととい)を見て、
 * 「何をつける・直す・消すか」を AI に決めてもらい、アプリがそのとおりに実行する。
 * 決まった言い方を探すのではなく、流れを読むので「あれ昼のやつね」「それおとといだわ」なども分かる。
 * AI がない時は null(ChatRecord の決まったルールで動く)。
 */
object RecordAgent {

    private val z: ZoneId get() = ZoneId.systemDefault()
    private fun dateOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(z).toLocalDate()
    private fun mealOf(s: String?): Meal? = when (s) { "朝" -> Meal.BREAKFAST; "昼" -> Meal.LUNCH; "夜" -> Meal.DINNER; "おやつ" -> Meal.SNACK; else -> null }
    private fun mealName(m: Meal) = when (m) { Meal.BREAKFAST -> "朝"; Meal.LUNCH -> "昼"; Meal.DINNER -> "夜"; else -> "おやつ" }
    private fun mealHour(m: Meal) = when (m) { Meal.BREAKFAST -> 8; Meal.LUNCH -> 12; Meal.DINNER -> 19; else -> 15 }
    private fun dayDate(d: LocalDate) = Date.from(d.atStartOfDay(z).toInstant())

    /** 発言にはっきり出ている朝昼晩と日付(1つに決まる時だけ)。AI が会話の流れに引っぱられても、これを優先する */
    fun cue(said: String): Pair<Meal?, LocalDate?> {
        val t = VoiceParser.normalize(said)
        val meals = listOf(
            Meal.BREAKFAST to Regex("今朝|朝(ごはん|ご飯|飯|めし|食|に|は|も)|あさごはん|モーニング"),
            Meal.LUNCH to Regex("昼(ごはん|ご飯|飯|めし|食|に|は|も)|お昼|ランチ|ひるごはん"),
            Meal.DINNER to Regex("(夜|晩|夕)(ごはん|ご飯|飯|めし|食|に|は|も)|晩酌|夕方|ディナー|ばんごはん|よるごはん"),
            Meal.SNACK to Regex("おやつ|間食|デザート"),
        ).filter { it.second.containsMatchIn(t) }.map { it.first }
        val meal = meals.singleOrNull()
        val today = LocalDate.now()
        val days = listOfNotNull(
            if (Regex("一昨日|おととい").containsMatchIn(t)) today.minusDays(2) else null,
            if (Regex("(?<!一)昨日|きのう|昨晩|昨夜|ゆうべ").containsMatchIn(t)) today.minusDays(1) else null,
            if (Regex("今日|今朝|さっき").containsMatchIn(t)) today else null,
        ).distinct()
        val day = days.singleOrNull()
            ?: if (days.isEmpty() && meal != null)
                (if (meal == Meal.DINNER && LocalTime.now().hour < 4) today.minusDays(1) else today) else null
        return meal to (if (days.size > 1 || meals.size > 1) null else day)
    }

    /** さっきつけた食事(「今日の朝の話だよ」で直せるように) */
    private class Batch(val entries: List<FoodEntry>, val date: LocalDate, val at: Long)
    @Volatile private var last: Batch? = null
    @Volatile private var foodTouched = false
    @Volatile private var moneyTouched = false
    /** さっきつけたお金(「やっぱ600円」「それ昨日の」で直せるように) */
    private class MoneyBatch(val entry: MoneyEntry, val at: Long)
    @Volatile private var lastMoney: MoneyBatch? = null

    /** 最近(1時間以内)のご主人様の発言のうち、いちばん新しい手がかり(朝昼晩・日付は同じ発言から) */
    fun talkCue(c: Context, skip: String? = null): Pair<Meal?, LocalDate?> {
        val now = System.currentTimeMillis()
        val said = ChatStore(c).messages().filter { it.fromUser && now - it.time < 3_600_000L }.map { it.text }
            .let { if (skip != null && it.lastOrNull()?.trim() == skip.trim()) it.dropLast(1) else it }.takeLast(4)
        return said.asReversed().map { cue(it) }.firstOrNull { it.first != null || it.second != null } ?: (null to null)
    }

    private val CORRECT = Regex("話|こと|だって|だよ|じゃなくて|じゃない|間違|まちがい|なんだけど|なんだ|です$|でした")

    /** AI が直さなかった時: さっきつけたお金の金額・日付を直す(「やっぱ600円」「それ昨日の」) */
    internal fun fixLastMoney(c: Context, said: String): Result? {
        val b = lastMoney ?: return null
        if (System.currentTimeMillis() - b.at > 3 * 3_600_000L) return null
        val t = VoiceParser.normalize(said)
        if (Regex("買った|使った|払った|買いました|使いました|払いました").containsMatchIn(t)) return null // 新しい買い物の話
        if (!Regex("やっぱ|じゃなくて|じゃない|間違|まちがい|だった|でした|だよ|だって|の話|のこと|の分").containsMatchIn(t)) return null
        val e = b.entry
        val money = MoneyStore(c)
        if (money.monthEntries().none { it.time == e.time } && money.entriesOf(java.time.YearMonth.now().minusMonths(1)).none { it.time == e.time }) return null
        val amt = Regex("([0-9][0-9,]*)\\s*円").find(t)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()?.takeIf { it in 1..10_000_000 }
        val day = cue(said).second
        // 金額を直すのは、はっきり直す言い方か、その品物の名前を言った時だけ(別の品物の値段の話とまちがえないように)
        val explicit = Regex("やっぱ|じゃなくて|間違|まちがい|正しくは|に直して|になおして").containsMatchIn(t) ||
            e.memo.removeSuffix("（目安）").let { m -> m.length >= 2 && t.contains(m.take(6)) }
        val na = amt?.takeIf { explicit } ?: e.amount
        val nd = day?.takeIf { it != dateOf(e.time) }
        if (na == e.amount && nd == null) return null
        val nt = nd?.let { (if (it == LocalDate.now()) System.currentTimeMillis() else it.atTime(12, 0).atZone(z).toInstant().toEpochMilli()) + e.time % 1000 } ?: e.time
        val ne = e.copy(amount = na, time = nt, memo = if (na != e.amount) e.memo.removeSuffix("（目安）") else e.memo)
        money.removeByTime(e.time); money.add(ne)
        if (na != e.amount && e.memo.length >= 2) PriceLookup.teach(c, e.memo.removeSuffix("（目安）"), na)
        lastMoney = MoneyBatch(ne, System.currentTimeMillis())
        val what = listOfNotNull(if (na != e.amount) MoneyStore.yen(na) else null,
            nd?.let { when (it) { LocalDate.now() -> "今日の分"; LocalDate.now().minusDays(1) -> "昨日の分"; else -> "${it.monthValue}/${it.dayOfMonth}の分" } })
        return Result(listOf("家計簿の「${e.memo.ifBlank { e.category }} ${MoneyStore.yen(e.amount)}」を、${what.joinToString("・")}に直しておきました！")) {
            money.removeByTime(ne.time); money.add(e); lastMoney = b
        }
    }

    /** AI が直さなかった時: さっきつけた食事を、発言の朝昼晩・日付に移す */
    internal fun fixLast(c: Context, said: String): Result? {
        val b = last ?: return null
        if (System.currentTimeMillis() - b.at > 3 * 3_600_000L) return null
        if (!CORRECT.containsMatchIn(VoiceParser.normalize(said))) return null
        val (m, d) = cue(said)
        if (m == null && d == null) return null
        val cal = CalorieStore(c)
        val today = LocalDate.now()
        val nd = d ?: b.date
        val moved = ArrayList<FoodEntry>()
        for (e in b.entries) {
            val nm = m ?: e.meal
            if (nm == e.meal && nd == b.date) continue
            val ne = e.copy(meal = nm, time = nd.atTime(mealHour(nm), 0).atZone(z).toInstant().toEpochMilli() + e.time % 1000)
            cal.removeOn(e.time, b.date)
            if (nd == today) cal.add(ne) else cal.addOn(ne, nd)
            moved += ne
        }
        if (moved.isEmpty()) return null
        val old = b
        last = Batch(moved, nd, System.currentTimeMillis())
        val dn = when (nd) { today -> "今日の"; today.minusDays(1) -> "昨日の"; today.minusDays(2) -> "おとといの"; else -> "${nd.monthValue}/${nd.dayOfMonth}の" }
        return Result(listOf("${moved.joinToString("・") { it.name.substringBefore("（") }}を、${dn}${moved.first().meal.label}に直しておきました！")) {
            moved.forEach { cal.removeOn(it.time, nd) }
            old.entries.forEach { if (old.date == today) cal.add(it) else cal.addOn(it, old.date) }
            last = old
        }
    }

    private val RULES = """
あなたは、メイドアプリの「記録係」です。ご主人様の最新の発言を、それまでの会話の流れと今ある記録と合わせて読み、
家計簿・食事・体重・予定・体調の記録を「つける・直す・消す」必要があるかを判断して、JSON だけを出力します（説明や ``` はつけない）。

出力の形: {"ops": [ … ]}   何もしなくていい時は {"ops": []}
使える op:
- {"op":"add_food","date":"YYYY-MM-DD","meal":"朝|昼|夜|おやつ","items":[{"name":"料理名","kcal":整数かnull,"official":"お店やメーカーの名前（市販品・チェーン店の時）かnull"}]}
- {"op":"add_money","date":"YYYY-MM-DD","amount":整数,"category":"食費|外食|日用品|交通|趣味|服・美容|交際|固定費・サブスク|その他","memo":"お店や中身（短く）"}
- {"op":"edit_food","id":記録のid,"date":"YYYY-MM-DD か省略","meal":"朝|昼|夜|おやつ か省略","kcal":整数か省略,"name":"か省略"}
- {"op":"edit_money","id":記録のid,"date":"か省略","amount":整数か省略,"category":"か省略","memo":"か省略"}
- {"op":"delete_food","id":記録のid}   {"op":"delete_money","id":記録のid}
- {"op":"weight","kg":数}
- {"op":"plan","date":"YYYY-MM-DD","time":"HH:MM かnull","title":"予定"}
- {"op":"remind","minutes":今からの分,"text":"知らせること"}
- {"op":"condition","body":1〜5かnull,"mood":1〜5かnull}   （1=つらい 5=元気）
- {"op":"add_money_guess","date":"YYYY-MM-DD","item":"商品名（メーカー名もあれば）","store":"買ったお店かnull","category":"分類"}   （金額を言っていない市販品。アプリが値段の目安を調べて「目安」でつける）
- {"op":"ask","text":"ご主人様に聞くひと言"}   （記録に足りないことを聞く時だけ）

大事なルール:
- ご主人様がはっきり言った事実だけを記録する。質問・予定の相談・「〜したい」・たとえ話は記録しない。迷ったら何もしない。
- 日付と朝昼晩: この発言に「朝ごはん・朝飯・今朝・昼・晩飯・夜ごはん・昨日・今日」などの手がかりがあれば、必ずそれに従う。
  手がかりに「昨日」「おととい」がなければ今日のこと（いまの時刻も見る。朝に「朝ごはん」と言ったら今日の朝）。
  会話の流れから決めるのは、この発言に手がかりが何もない時だけ（前の発言で「昨日の昼」の話をしていて、その続きの時）。
  時間がたっていたり、話題が変わっていたら、前の日の話は引き継がない。迷ったら今日・いまの時間の区分。
- 「今日の朝の話なんだけど」「朝飯だって」のように、さっきつけた食事の日付や朝昼晩がちがうと言われたら、edit_food でその記録の date と meal を直す。
- 「ちがう」「やっぱり」「それ昼の話」「おとといだった」など、前の記録の訂正なら add ではなく edit / delete を使う。id は下の一覧から選ぶ。
- すでに同じ記録がある時（支払い通知で自動でついた分など）は、二重につけない。
- kcal は、ご主人様が数字を言った時だけ入れる。言っていなければ null（アプリが調べる）。市販品・チェーン店なら official にお店やメーカーの名前を入れる。
- 金額は、ご主人様が言った数字だけを使う。作らない。
- お金がかかったはずの話（買った物・買ってきて食べた物・外食・カフェ・映画やライブ・美容院・電車やタクシー・ジム・本やゲームなど）で、金額を言っていれば add_money。言っていなくて、その支払いが家計簿にない（最近の記録にも、通知で自動でついた分にも見当たらない）時は、市販品（パン・お菓子・飲み物・お弁当など）なら add_money_guess、それ以外（外食・美容院・映画など値段が決まらないもの）なら {"op":"ask","text":"〇〇、いくらでしたか？家計簿にもつけておきますね"} を入れる（食べ物なら食事もつけたうえで）。
- 家で作ったもの・家にあったもの・もらったもの・おごってもらったもの・タダのものなら聞かない。同じものの値段をもう聞いていて、ご主人様が答えなかったら、もう聞かない。
- 前にリリが値段を聞いていて、ご主人様が金額だけ答えた時（「180円」など）は、その品物の add_money にする（memo は品物の名前）。
""".trimIndent()

    /** 今ある記録の一覧(AI に見せる。id は記録の時刻) */
    private fun records(c: Context): String {
        val today = LocalDate.now()
        val cal = CalorieStore(c)
        val b = StringBuilder("【食事の記録】\n")
        for (d in listOf(today, today.minusDays(1), today.minusDays(2))) {
            cal.entries(dayDate(d)).forEach { e -> b.append("id=${e.time} ${d} ${mealName(e.meal)} ${e.name} ${e.kcal}kcal\n") }
        }
        b.append("【家計簿の記録（最近3日）】\n")
        val since = today.minusDays(2)
        val money = MoneyStore(c)
        (money.entriesOf(java.time.YearMonth.from(since)) + if (java.time.YearMonth.from(since) != java.time.YearMonth.now()) money.monthEntries() else emptyList())
            .distinctBy { it.time }.filter { !dateOf(it.time).isBefore(since) }.forEach { e ->
                b.append("id=${e.time} ${dateOf(e.time)} ${if (e.income) "収入" else "支出"} ${e.amount}円 ${e.category} ${e.memo}" + (e.autoFrom?.let { " （$it から自動）" } ?: "") + "\n")
            }
        return b.toString()
    }

    data class Result(val messages: List<String>, val undo: () -> Unit)

    /** 記録係に聞いて、実行する。AI がない・失敗した時は null */
    fun run(c: Context, said: String): Result? {
        val p = Prefs(c)
        if (p.aiKey.isNullOrBlank() || !p.aiChat) return null
        val now = LocalDateTime.now()
        val talk = ChatStore(c).messages().filter { System.currentTimeMillis() - it.time < 12 * 3_600_000L }.takeLast(8)
            .joinToString("\n") { (if (it.fromUser) "ご主人様: " else "リリ: ") + it.text }
        val prompt = "いまは ${now.toLocalDate()}（${"日月火水木金土"[now.dayOfWeek.value % 7]}）${"%d:%02d".format(now.hour, now.minute)}。\n\n" +
            records(c) + "\n【最近の会話】\n" + talk.ifBlank { "（なし）" } + "\n\n【ご主人様の最新の発言】\n" + said
        val r = runCatching { LiliBrain.ask(c, RULES, null, listOf(true to prompt), 600L) }.getOrNull() ?: return null
        if (r.refused) return null
        val ops = runCatching { JSONObject(r.text.substring(r.text.indexOf('{'), r.text.lastIndexOf('}') + 1)).getJSONArray("ops") }.getOrNull() ?: return null
        // 直前(1時間以内)のご主人様の発言に「昨日の夜」などがあった時だけ、その続きとして前の日につけてよい
        val res = execute(c, ops, said, talkCue(c, skip = said))
        return withFixes(c, said, res)
    }

    /** AI が直さなかった訂正を、アプリが直す(食事の朝昼晩・日付、お金の金額・日付) */
    internal fun withFixes(c: Context, said: String, res: Result?): Result? {
        val fixes = listOfNotNull(
            if (!foodTouched) fixLast(c, said) else null,
            if (!moneyTouched) fixLastMoney(c, said) else null,
        )
        if (fixes.isEmpty()) return res
        val all = listOfNotNull(res?.takeIf { it.messages.isNotEmpty() }) + fixes
        return Result(all.flatMap { it.messages }) { all.asReversed().forEach { it.undo() } }
    }

    private fun parseDate(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?.takeIf { !it.isAfter(LocalDate.now().plusDays(365)) && it.isAfter(LocalDate.now().minusDays(60)) }

    /** AI が決めた op を実行して、リリのひと言と取り消し方を返す */
    fun execute(c: Context, ops: JSONArray, said: String, flow: Pair<Meal?, LocalDate?>? = null): Result? {
        foodTouched = false; moneyTouched = false
        val p = Prefs(c)
        val cal = CalorieStore(c)
        val money = MoneyStore(c)
        val msgs = ArrayList<String>()
        val undos = ArrayList<() -> Unit>()
        val today = LocalDate.now()
        fun dn(d: LocalDate) = when (d) { today -> ""; today.minusDays(1) -> "昨日の"; today.minusDays(2) -> "おとといの"; else -> "${d.monthValue}/${d.dayOfMonth}の" }
        fun findFood(id: Long): Pair<FoodEntry, LocalDate>? {
            for (d in listOf(today, today.minusDays(1), today.minusDays(2))) cal.entries(dayDate(d)).firstOrNull { it.time == id }?.let { return it to d }
            return null
        }
        // 発言にはっきり「昨日」などがあればそれ。なければ AI の日付を、今日か直前の話の日の時だけ認める(flow が null なら確かめない)
        val (cm, cd) = cue(said)
        fun pickDay(ai: LocalDate?): LocalDate = cd ?: ai?.takeIf { flow == null || it == today || it == flow.second } ?: today
        fun findMoney(id: Long): MoneyEntry? = (money.monthEntries() + money.entriesOf(java.time.YearMonth.now().minusMonths(1))).firstOrNull { it.time == id }

        for (i in 0 until ops.length()) {
            val o = ops.optJSONObject(i) ?: continue
            runCatching {
                when (o.optString("op")) {
                    "add_food" -> {
                        // 発言にはっきり「朝」「昨日」などがあれば、そちらを優先(会話の流れに引っぱられないように)
                        // 手がかりがない時、AI が前の日にしたら、直前の話がその日の話だった時だけ認める
                        val ai = parseDate(o.optString("date")) ?: today
                        val d = pickDay(ai)
                        val meal = cm ?: (if (cd == null && ai != d) null else mealOf(o.optString("meal"))) ?: Meal.now()
                        val items = o.optJSONArray("items") ?: return@runCatching
                        val base = if (d == today) System.currentTimeMillis() else d.atTime(mealHour(meal), 0).atZone(z).toInstant().toEpochMilli()
                        val added = ArrayList<FoodEntry>()
                        var official = false
                        fun one(j: Int): FoodEntry? {
                            val it = items.getJSONObject(j)
                            val name = it.optString("name").take(30).ifBlank { return null }
                            var kcal = it.optInt("kcal", 0).takeIf { k -> k in 1..5000 }
                            // ご主人様が言った数字はそのまま使って、覚えておく
                            if (kcal != null) { official = true; MealPhoto.teach(c, name, kcal!!) }
                            var pfc = Triple(0.0, 0.0, 0.0)
                            if (kcal == null) {
                                // 調べる: 教えてもらった値 → 公式(市販品・チェーン店) → AI の見積もり
                                val brand = it.optString("official").takeIf { s -> s.isNotBlank() && s != "null" }
                                val found = MealPhoto.taught(c, name)?.let { t -> listOf(t) }
                                    ?: brand?.let { b -> MealPhoto.lookupMenu(c, b, "$b $name") }
                                    ?: MealPhoto.estimateText(c, name)
                                found?.firstOrNull()?.let { f -> kcal = found.sumOf { x -> x.kcal }; pfc = Triple(f.p, f.f, f.c); official = official || f.fromSite }
                            }
                            return FoodEntry(name, kcal ?: return null, base + j, meal, 0.0, pfc.first, pfc.second, pfc.third)
                        }
                        for (j in 0 until items.length()) {
                            val e = one(j) ?: continue
                            if (d == today) cal.add(e) else cal.addOn(e, d)
                            added += e
                        }
                        if (added.isEmpty()) return@runCatching
                        foodTouched = true
                        last = Batch(added.toList(), d, System.currentTimeMillis())
                        if (!p.careCalorie) p.careCalorie = true
                        msgs += RecordSay.meal(meal, added.map { it.name }, added.sumOf { it.kcal }, official, dn(d))
                        undos += { added.forEach { e -> cal.removeOn(e.time, d) } }
                    }
                    "add_money" -> {
                        val amount = o.optInt("amount", 0).takeIf { it in 1..10_000_000 } ?: return@runCatching
                        val d = pickDay(parseDate(o.optString("date")))
                        val t = if (d == today) System.currentTimeMillis() else d.atTime(12, 0).atZone(z).toInstant().toEpochMilli() + System.currentTimeMillis() % 1000
                        // 通知で自動でついた同じ金額(3時間以内)があれば二重にしない
                        money.monthEntries().firstOrNull { it.autoFrom != null && it.autoFrom != MoneyStore.FIXED && it.amount == amount && kotlin.math.abs(t - it.time) < 3 * 3_600_000L }
                            ?.let { msgs += "${it.autoFrom}の通知で、もうつけてありますよ！ ${MoneyStore.yen(amount)}"; return@runCatching }
                        val cat = MoneyStore.cat(o.optString("category")).name
                        val e = MoneyEntry(amount, cat, o.optString("memo").take(30), t, null)
                        money.add(e)
                        moneyTouched = true
                        lastMoney = MoneyBatch(e, System.currentTimeMillis())
                        // 品物の値段として覚えておく(次に同じものを食べた時、この値段でつける)
                        if (cat in setOf("食費", "日用品") && e.memo.length >= 2) PriceLookup.teach(c, e.memo, amount)
                        if (!p.careMoney) p.careMoney = true
                        msgs += RecordSay.money(amount, cat, if (d == today) "" else dn(d).removeSuffix("の") + "の分として")
                        undos += { money.removeByTime(t) }
                    }
                    "edit_food" -> {
                        val (e, d) = findFood(o.optLong("id")) ?: return@runCatching
                        val nd = parseDate(o.optString("date")) ?: d
                        val nm = mealOf(o.optString("meal")) ?: e.meal
                        val nk = o.optInt("kcal", 0).takeIf { it in 1..5000 } ?: e.kcal
                        val nn = o.optString("name").takeIf { it.isNotBlank() && it != "null" } ?: e.name
                        val ratio = if (e.kcal > 0) nk.toDouble() / e.kcal else 1.0
                        val t2 = if (nd == d && nm == e.meal) e.time else nd.atTime(mealHour(nm), 0).atZone(z).toInstant().toEpochMilli() + e.time % 1000
                        val ne = e.copy(name = nn, kcal = nk, meal = nm, time = t2, p = e.p * ratio, f = e.f * ratio, c = e.c * ratio)
                        cal.removeOn(e.time, d)
                        if (nd == today) cal.add(ne) else cal.addOn(ne, nd)
                        if (nk != e.kcal) MealPhoto.teach(c, nn, nk)
                        val what = listOfNotNull(
                            if (nd != d) (if (nd == today) "今日" else dn(nd).removeSuffix("の")) + "の分" else null,
                            if (nm != e.meal) nm.label else null,
                            if (nk != e.kcal) "${nk}kcal" else null,
                            if (nn != e.name) "「$nn」" else null,
                        )
                        if (what.isEmpty()) return@runCatching
                        foodTouched = true
                        last = Batch(listOf(ne), nd, System.currentTimeMillis())
                        msgs += "「${e.name}」を${what.joinToString("・")}に直しておきました！"
                        undos += { cal.removeOn(ne.time, nd); if (d == today) cal.add(e) else cal.addOn(e, d) }
                    }
                    "edit_money" -> {
                        val e = findMoney(o.optLong("id")) ?: return@runCatching
                        val nd = parseDate(o.optString("date"))
                        val na = o.optInt("amount", 0).takeIf { it in 1..10_000_000 } ?: e.amount
                        val nc = o.optString("category").takeIf { it.isNotBlank() && it != "null" }?.let { MoneyStore.cat(it).name } ?: e.category
                        val nmemo = o.optString("memo").takeIf { it.isNotBlank() && it != "null" } ?: e.memo
                        val nt = if (nd != null && nd != dateOf(e.time)) nd.atTime(12, 0).atZone(z).toInstant().toEpochMilli() + e.time % 1000 else e.time
                        val ne = e.copy(amount = na, category = nc, memo = if (na != e.amount) nmemo.removeSuffix("（目安）") else nmemo, time = nt)
                        money.removeByTime(e.time); money.add(ne)
                        moneyTouched = true
                        lastMoney = MoneyBatch(ne, System.currentTimeMillis())
                        if (nc != e.category) money.learn(e.memo, nc)
                        if (na != e.amount) PriceLookup.teach(c, e.memo.removeSuffix("（目安）"), na)
                        msgs += "家計簿の「${e.memo.ifBlank { e.category }} ${MoneyStore.yen(e.amount)}」を直しておきました！（${MoneyStore.yen(na)}・$nc" + (nd?.let { "・${dn(it).removeSuffix("の").ifBlank { "今日" }}" } ?: "") + "）"
                        undos += { money.removeByTime(ne.time); money.add(e) }
                    }
                    "delete_food" -> {
                        val (e, d) = findFood(o.optLong("id")) ?: return@runCatching
                        cal.removeOn(e.time, d)
                        foodTouched = true
                        msgs += "食事の「${e.name}」を消しておきました！"
                        undos += { if (d == today) cal.add(e) else cal.addOn(e, d) }
                    }
                    "delete_money" -> {
                        val e = findMoney(o.optLong("id")) ?: return@runCatching
                        money.removeByTime(e.time)
                        moneyTouched = true
                        msgs += "家計簿の「${e.memo.ifBlank { e.category }} ${MoneyStore.yen(e.amount)}」を消しておきました！"
                        undos += { money.add(e) }
                    }
                    "weight" -> {
                        val kg = o.optDouble("kg", 0.0).takeIf { it in 20.0..300.0 } ?: return@runCatching
                        val ws = WeightStore(c)
                        val before = ws.all().firstOrNull { it.first == today }?.second
                        ws.set(today, Math.round(kg * 10) / 10.0)
                        if (!p.careWeight) p.careWeight = true
                        msgs += "体重を記録しておきました！ %.1fkg".format(kg)
                        undos += { if (before != null) ws.set(today, before) else ws.remove(today) }
                    }
                    "plan" -> {
                        val d = parseDate(o.optString("date")) ?: return@runCatching
                        val time = o.optString("time").takeIf { it.matches(Regex("\\d{1,2}:\\d{2}")) }?.let { LocalTime.parse(it.padStart(5, '0')) }
                        val title = o.optString("title").take(30).ifBlank { return@runCatching }
                        val id = System.currentTimeMillis() + i
                        ScheduleStore(c).put(Plan(id, title, d, time, 30)); ScheduleAlarm.schedule(c)
                        if (!p.careSchedule) p.careSchedule = true
                        msgs += "予定に入れておきました！ ${d.monthValue}/${d.dayOfMonth} ${time?.let { "%d:%02d".format(it.hour, it.minute) } ?: "終日"}「$title」"
                        undos += { ScheduleStore(c).remove(id); ScheduleAlarm.schedule(c) }
                    }
                    "remind" -> {
                        val mins = o.optInt("minutes", 0).takeIf { it in 1..(24 * 60) } ?: return@runCatching
                        val text = o.optString("text").take(30).ifBlank { "お知らせ" }
                        val at = LocalDateTime.now().plusMinutes(mins.toLong())
                        val id = System.currentTimeMillis() + i
                        ScheduleStore(c).put(Plan(id, text, at.toLocalDate(), at.toLocalTime().withSecond(0).withNano(0), 0)); ScheduleAlarm.schedule(c)
                        msgs += "わかりました！${"%d:%02d".format(at.hour, at.minute)}に「$text」って声をかけますね"
                        undos += { ScheduleStore(c).remove(id); ScheduleAlarm.schedule(c) }
                    }
                    "add_money_guess" -> {
                        // 市販品の値段の目安を調べて(教えてもらった値段があればそれを)、家計簿につける
                        val item = o.optString("item").take(30).ifBlank { return@runCatching }
                        val store = o.optString("store").takeIf { it.isNotBlank() && it != "null" }
                        val price = PriceLookup.find(c, item, store)
                        if (price == null) { msgs += "${item}、いくらでしたか？家計簿にもつけておきますね"; return@runCatching }
                        val d = pickDay(parseDate(o.optString("date")))
                        val t = if (d == today) System.currentTimeMillis() else d.atTime(12, 0).atZone(z).toInstant().toEpochMilli() + System.currentTimeMillis() % 1000
                        money.monthEntries().firstOrNull { it.autoFrom != null && it.autoFrom != MoneyStore.FIXED && kotlin.math.abs(t - it.time) < 3 * 3_600_000L && it.amount in (price.yen / 2)..(price.yen * 2) }
                            ?.let { msgs += "${it.autoFrom}の通知で、もうつけてありますよ！ ${MoneyStore.yen(it.amount)}"; return@runCatching }
                        val cat = MoneyStore.cat(o.optString("category").ifBlank { "食費" }).name
                        val e = MoneyEntry(price.yen, cat, item + if (price.taught) "" else "（目安）", t, null)
                        money.add(e)
                        moneyTouched = true
                        lastMoney = MoneyBatch(e, System.currentTimeMillis())
                        if (!p.careMoney) p.careMoney = true
                        msgs += if (price.taught) "${dn(d)}家計簿につけておきました！ ${item} ${MoneyStore.yen(price.yen)}（いつもの値段で）"
                            else "${item}はだいたい${MoneyStore.yen(price.yen)}くらいなので、${dn(d)}家計簿に目安でつけておきました。ちがったら教えてくださいね"
                        undos += { money.removeByTime(t) }
                    }
                    "ask" -> {
                        // 記録に足りないこと(値段など)をリリが聞く。次の返事を、会話の流れから記録する
                        o.optString("text").take(60).takeIf { it.isNotBlank() }?.let { msgs += it }
                    }
                    "condition" -> {
                        val body = o.optInt("body", 0).takeIf { it in 1..5 }
                        val mood = o.optInt("mood", 0).takeIf { it in 1..5 }
                        if (body == null && mood == null) return@runCatching
                        val cs = ConditionStore(c)
                        val before = cs.get()
                        cs.set(body ?: before.body, mood ?: before.mood)
                        if (!p.careCondition) p.careCondition = true
                        msgs += "今日の調子、つけておきますね（" + listOfNotNull(body?.let { "体調${ConditionStore.face(it)}" }, mood?.let { "気分${ConditionStore.face(it)}" }).joinToString("・") + "）"
                        undos += { cs.set(before.body, before.mood) }
                    }
                }
            }
        }
        if (msgs.isEmpty()) return Result(emptyList()) {}
        CareLog.add(c, "話してくれたことから記録しました（" + msgs.first().take(24) + "）")
        return Result(msgs) { undos.asReversed().forEach { u -> runCatching { u() } } }
    }
}
