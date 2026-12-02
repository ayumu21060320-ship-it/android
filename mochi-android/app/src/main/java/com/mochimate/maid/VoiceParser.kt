package com.mochimate.maid

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * 声で言ったこと(文字になったもの)から、何を記録したいのかを読み取る。
 * 例: 「コンビニで500円」→ お金 / 「お昼にラーメン食べた」→ ごはん / 「明日10時に歯医者」→ 予定
 *     「体重62.4キロ」→ 体重 / 「牛乳買わなきゃ」→ やること
 * AI は使わず、言い方のパターンで読む(無料・スマホの中だけ)。
 */
object VoiceParser {

    sealed class Result {
        data class Money(val amount: Int, val category: String, val memo: String) : Result()
        data class Food(val meal: Meal, val items: List<String>) : Result()
        data class Weight(val kg: Double) : Result()
        data class Plan(val date: LocalDate, val time: LocalTime?, val title: String) : Result()
        data class Todo(val text: String) : Result()
        data class Unknown(val text: String) : Result()
        /** 家電: device = "aircon" / "light"。mode は冷房・暖房の指定があれば */
        data class Home(val device: String, val on: Boolean, val mode: String?, val temp: Int?) : Result()
    }

    fun parse(raw: String, today: LocalDate = LocalDate.now(), now: LocalTime = LocalTime.now()): Result {
        val t = normalize(raw)
        home(t)?.let { return it }
        weight(t)?.let { return it }
        money(t)?.let { return it }
        plan(t, today)?.let { return it }
        food(t, now)?.let { return it }
        todo(t)?.let { return it }
        return Result.Unknown(t)
    }

    /** 全角数字→半角、漢数字の「千・万」をふつうの数に、空白をとる */
    fun normalize(s: String): String {
        var t = buildString {
            for (ch in s) append(if (ch in '０'..'９') ch - '０' + '0'.code else if (ch == '．') '.' else if (ch == '，') ',' else ch)
        }.replace(Regex("\\s+"), "")
        // 「1,200」→「1200」
        t = t.replace(Regex("(\\d),(\\d{3})"), "$1$2")
        // 「2千」「1万5千」「千」
        t = t.replace(Regex("(\\d*)万(\\d*)千?")) { m ->
            val man = m.groupValues[1].ifEmpty { "1" }.toInt() * 10000
            val rest = m.groupValues[2]
            val sen = if (m.value.endsWith("千")) rest.ifEmpty { "1" }.toInt() * 1000 else rest.ifEmpty { "0" }.toInt()
            (man + sen).toString()
        }
        t = t.replace(Regex("(\\d*)千(\\d*)")) { m ->
            (m.groupValues[1].ifEmpty { "1" }.toInt() * 1000 + m.groupValues[2].ifEmpty { "0" }.toInt()).toString()
        }
        return t
    }

    // ---------- 家電 ----------
    private fun home(t: String): Result? {
        if (t.contains("テレビ")) {
            val act = when {
                Regex("YouTube|ユーチューブ|ようつべ", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "youtube"
                Regex("消音|ミュート").containsMatchIn(t) && Regex("やめ|解除|戻").containsMatchIn(t) -> "unmute"
                Regex("消音|ミュート").containsMatchIn(t) -> "mute"
                t.contains("音量") && Regex("上げ|あげ|大きく").containsMatchIn(t) -> "volup"
                t.contains("音量") && Regex("下げ|さげ|小さく").containsMatchIn(t) -> "voldown"
                else -> null
            }
            if (act != null) return Result.Home("tv", true, act, null)
        }
        val dev = when {
            Regex("エアコン|クーラー|冷房|暖房|だんぼう|れいぼう").containsMatchIn(t) -> "aircon"
            Regex("電気|でんき|照明|ライト|明かり|あかり").containsMatchIn(t) -> "light"
            else -> return null
        }
        val on = when {
            Regex("消して|けして|消す|オフ|止めて|とめて|切って|きって").containsMatchIn(t) -> false
            Regex("つけて|付けて|点けて|入れて|いれて|オン|つける|ON", RegexOption.IGNORE_CASE).containsMatchIn(t) -> true
            else -> return null
        }
        val mode = when {
            t.contains("冷房") || t.contains("れいぼう") || t.contains("クーラー") -> "cool"
            t.contains("暖房") || t.contains("だんぼう") -> "heat"
            t.contains("除湿") -> "dry"
            else -> null
        }
        val temp = Regex("(\\d{2})度").find(t)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 16..31 }
        return Result.Home(dev, on, mode, temp)
    }

    // ---------- 体重 ----------
    private fun weight(t: String): Result? {
        val m = Regex("(\\d{2,3}(?:\\.\\d+)?)(?:kg|キロ|㎏)").find(t)
            ?: if (t.contains("体重")) Regex("(\\d{2,3}(?:\\.\\d+)?)").find(t) else null
        m ?: return null
        if (!t.contains("体重") && !Regex("(\\d)(kg|キロ|㎏)").containsMatchIn(t)) return null
        val kg = m.groupValues[1].toDoubleOrNull() ?: return null
        return if (kg in 20.0..250.0) Result.Weight(kg) else null
    }

    // ---------- お金 ----------
    private val CATEGORY_WORDS = listOf(
        "交通" to listOf("電車", "バス", "タクシー", "ガソリン", "切符", "suica", "スイカ", "定期", "駐車"),
        "日用品" to listOf("ドラッグ", "薬局", "薬", "ティッシュ", "洗剤", "日用品", "100均", "百均", "ダイソー", "シャンプー", "トイレットペーパー"),
        "交際" to listOf("飲み会", "プレゼント", "お祝い", "おごり", "奢", "誕生日"),
        "趣味" to listOf("本", "ゲーム", "映画", "漫画", "マンガ", "服", "ガチャ", "課金", "ライブ", "グッズ"),
        "食費" to listOf("コンビニ", "ランチ", "昼", "ごはん", "ご飯", "カフェ", "スタバ", "マック", "スーパー", "弁当", "飲み物", "ジュース", "コーヒー", "夕飯", "晩ご飯", "朝ご飯", "御飯", "晩御飯", "夕食", "朝食", "昼食", "晩ごはん", "夜ごはん", "パン", "ラーメン", "牛丼", "外食"),
    )

    private fun money(t: String): Result? {
        val m = Regex("(\\d+)円").find(t) ?: return null
        val amount = m.groupValues[1].toIntOrNull()?.takeIf { it in 1..10_000_000 } ?: return null
        val lower = t.lowercase()
        val cat = CATEGORY_WORDS.firstOrNull { (_, ws) -> ws.any { lower.contains(it.lowercase()) } }?.first ?: "その他"
        val memo = t.replace(m.value, "")
            .replace(Regex("(を)?(使った|使いました|払った|払いました|買った|買いました|かかった|でした|だった|しました|した)$"), "")
            .replace(Regex("^(で|に|を)|(で|に|を|の)$"), "")
            .replace(Regex("(で|に)$"), "")
            .take(30)
        return Result.Money(amount, cat, memo)
    }

    // ---------- 予定 ----------
    private val WEEKDAYS = mapOf('月' to DayOfWeek.MONDAY, '火' to DayOfWeek.TUESDAY, '水' to DayOfWeek.WEDNESDAY,
        '木' to DayOfWeek.THURSDAY, '金' to DayOfWeek.FRIDAY, '土' to DayOfWeek.SATURDAY, '日' to DayOfWeek.SUNDAY)

    private fun plan(t: String, today: LocalDate): Result? {
        var rest = t
        var date: LocalDate? = null
        fun take(r: Regex, f: (MatchResult) -> LocalDate?) {
            if (date != null) return
            r.find(rest)?.let { m -> f(m)?.let { date = it; rest = rest.replace(m.value, " ") } }
        }
        take(Regex("明後日|あさって")) { today.plusDays(2) }
        take(Regex("明日|あした|あす")) { today.plusDays(1) }
        take(Regex("今日|きょう")) { today }
        take(Regex("(来週)?の?([月火水木金土日])曜日?")) { m ->
            val dow = WEEKDAYS[m.groupValues[2][0]]!!
            val next = today.with(TemporalAdjusters.next(dow))
            if (m.groupValues[1].isNotEmpty() && next.isBefore(today.plusDays(7))) next.plusWeeks(1) else next
        }
        take(Regex("(\\d{1,2})月(\\d{1,2})日")) { m ->
            runCatching {
                var d = LocalDate.of(today.year, m.groupValues[1].toInt(), m.groupValues[2].toInt())
                if (d.isBefore(today)) d = d.plusYears(1)
                d
            }.getOrNull()
        }
        take(Regex("(\\d{1,2})日")) { m ->
            runCatching {
                var d = today.withDayOfMonth(m.groupValues[1].toInt())
                if (d.isBefore(today)) d = d.plusMonths(1)
                d
            }.getOrNull()
        }
        // 時刻
        var time: LocalTime? = null
        Regex("(午前|午後|朝|昼|夕方|夜)?(\\d{1,2})時(半|(\\d{1,2})分)?").find(rest)?.let { m ->
            var h = m.groupValues[2].toInt()
            val min = if (m.groupValues[3] == "半") 30 else m.groupValues[4].toIntOrNull() ?: 0
            when (m.groupValues[1]) {
                "午後", "夕方", "夜" -> if (h < 12) h += 12
                "昼" -> if (h < 6) h += 12
            }
            if (h in 0..23 && min in 0..59) { time = LocalTime.of(h, min); rest = rest.replace(m.value, " ") }
        }
        val wantsPlan = t.contains("予定") || t.contains("約束")
        if (date == null && !(wantsPlan && time != null)) return null
        if (date == null && time == null) return null
        val title = rest.replace(Regex("(の予定|予定|がある|があります|に行く|へ行く|行く)"), " ")
            .replace(Regex("^[ にのからはで]+|[ にのからはで]+$"), "")
            .replace(Regex("\\s+"), "")
            .trim().ifEmpty { "予定" }
        return Result.Plan(date ?: today, time, title.take(30))
    }

    // ---------- ごはん ----------
    private fun food(t: String, now: LocalTime): Result? {
        val ate = Regex("食べた|たべた|食べました|飲んだ|のんだ|飲みました|食った")
        val mealWord = Regex("朝ごはん|朝ご飯|朝食|朝|昼ごはん|昼ご飯|お昼|昼食|昼|ランチ|夜ごはん|夜ご飯|晩ごはん|晩ご飯|夕飯|夕食|晩|夜|おやつ|間食|デザート")
        if (!ate.containsMatchIn(t)) return null
        val mw = mealWord.find(t)?.value
        val meal = when {
            mw == null -> Meal.now()
            mw.startsWith("朝") -> Meal.BREAKFAST
            mw.contains("昼") || mw == "ランチ" -> Meal.LUNCH
            mw.contains("夜") || mw.contains("晩") || mw.contains("夕") -> Meal.DINNER
            else -> Meal.SNACK
        }
        val body = t.replace(ate, " ").replace(mealWord, " ")
            .replace(Regex("(今日の?|さっき|に|は|を|で)(?=\\s|$)"), " ")
        val items = body.split(Regex("と|、|,|\\s|それから|あと"))
            .map { it.replace(Regex("^(を|は|に|で)|(を|は|に|で)$"), "").trim() }
            .filter { it.length >= 1 && it !in setOf("を", "は", "に", "で", "の", "も") }
        if (items.isEmpty()) return null
        return Result.Food(meal, items)
    }

    // ---------- やること ----------
    private fun todo(t: String): Result? {
        val r = Regex("(を)?(やること|しなきゃ|しないと|しなくちゃ|忘れずに|わすれずに|買わなきゃ|買わないと|買う|やらなきゃ|リマインド|メモ)")
        if (!r.containsMatchIn(t)) return null
        val text = when {
            t.contains("買わなきゃ") || t.contains("買わないと") || t.endsWith("買う") ->
                t.replace(Regex("(を)?(買わなきゃ|買わないと|買う)"), "") + "を買う"
            else -> t.replace(r, "").replace(Regex("^(に|を|は)|(に|を|は)$"), "")
        }.trim()
        return if (text.isEmpty() || text == "を買う") null else Result.Todo(text.take(40))
    }
}
