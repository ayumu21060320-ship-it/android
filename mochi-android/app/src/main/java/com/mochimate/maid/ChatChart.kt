package com.mochimate.maid

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate

/**
 * 「今月いくら使った？」「体重どう？」のように記録をたずねられた時、リリの返事の下に小さいグラフのカードを出す。
 * タップするとくわしい画面へ。今は言葉で見分けている(会話パターンができたら、そちらで判断する)。
 */
object ChatChart {

    private val ask = Regex("いくら|どれ|どの|どう|何|なに|教えて|見せて|知りたい|？|\\?|推移|最近|今月|先月|今週")
    private val recordLike = Regex("[0-9０-９][0-9０-９,，.]*\\s*(円|kg|キロ|kcal|cal|カロリー)")
    /** 「1200カロリーってまじ？」のような、数字が合っているかの確認。記録をたずねているのではない */
    private val checking = Regex("まじ|マジ|ほんと|本当|合って|あって(る|ます)|正しい")

    /** たずねている記録の種類。記録をつける話(「500円使った」など)や、数字の確認なら null */
    fun kindOf(text: String): String? {
        if (!ask.containsMatchIn(text) || recordLike.containsMatchIn(text) || checking.containsMatchIn(text)) return null
        return when {
            Regex("お金|使った|出費|支出|家計簿|いくら使").containsMatchIn(text) -> "money"
            Regex("体重|何キロ|太った|やせた|痩せた").containsMatchIn(text) -> "weight"
            Regex("カロリー|kcal|食べた量|何食べ|なに食べ|食事").containsMatchIn(text) -> "food"
            Regex("睡眠|寝た|眠れ|寝てる").containsMatchIn(text) -> "sleep"
            Regex("スマホ|画面|使いすぎ").containsMatchIn(text) -> "screen"
            else -> null
        }
    }

    /**
     * 会話がどの日の話か。新しい発言から順に「昨日」「おととい」「3日前」「12/3」などを探す。
     * 見つからなければ今日。
     */
    fun dateOf(texts: List<String>, today: LocalDate = LocalDate.now()): LocalDate {
        for (t in texts) {
            Regex("([0-9０-９]{1,2})\\s*(?:月|/|／)\\s*([0-9０-９]{1,2})日?").find(t)?.let { m ->
                val mo = num(m.groupValues[1]); val d = num(m.groupValues[2])
                runCatching { LocalDate.of(today.year, mo, d) }.getOrNull()?.let { return if (it.isAfter(today)) it.minusYears(1) else it }
            }
            Regex("([0-9０-９]{1,2})\\s*日前").find(t)?.let { return today.minusDays(num(it.groupValues[1]).toLong()) }
            when {
                Regex("おととい|一昨日").containsMatchIn(t) -> return today.minusDays(2)
                Regex("昨日|きのう|昨晩|昨夜|ゆうべ").containsMatchIn(t) -> return today.minusDays(1)
                Regex("今日|きょう|今朝|けさ").containsMatchIn(t) -> return today
            }
        }
        return today
    }

    private fun num(s: String) = s.map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("").toInt()

    /** カードの見出しにつける日付 */
    fun dayName(date: LocalDate, today: LocalDate = LocalDate.now()) = when (java.time.temporal.ChronoUnit.DAYS.between(date, today)) {
        0L -> "今日"
        1L -> "昨日"
        2L -> "おととい"
        else -> "${date.monthValue}/${date.dayOfMonth}"
    }

    fun card(a: Activity, kind: String, date: LocalDate = LocalDate.now()): LinearLayout? {
        val d = a.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val z = java.time.ZoneId.systemDefault()
        val day = dayName(date)
        val page = runCatching { Diary.page(a, date) }.getOrNull()
        // その日の日記のシールがあればそれを使い、なければその場で作る
        val sticker: Diary.Sticker = page?.stickers?.firstOrNull { it.key == kind } ?: when (kind) {
            "money" -> {
                val month = MoneyStore(a).monthEntries(date.atTime(12, 0).atZone(z).toInstant().toEpochMilli()).filter { !it.income }
                val upTo = month.filter { !java.time.Instant.ofEpochMilli(it.time).atZone(z).toLocalDate().isAfter(date) }
                val spent = upTo.filter { java.time.Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() == date && it.autoFrom != MoneyStore.FIXED }.sumOf { it.amount }
                val cats = upTo.groupBy { MoneyStore.normalizeCat(it.category) }.map { (k, v) -> MoneyStore.cat(k).color to v.sumOf { it.amount } }.sortedByDescending { it.second }
                Diary.Sticker.Donut("使ったお金", MoneyStore.yen(spent), "今月 ${MoneyStore.yen(upTo.sumOf { it.amount })}", cats)
            }
            "weight" -> {
                val all = WeightStore(a).all().filter { !it.first.isAfter(date) }
                val last = all.lastOrNull() ?: return null
                Diary.Sticker.Line("体重", "%.1fkg".format(last.second), null, all.takeLast(14).map { it.second })
            }
            "food" -> {
                val st = CalorieStore(a)
                val k = st.entries(java.util.Date.from(date.atStartOfDay(z).toInstant())).sumOf { it.kcal }
                Diary.Sticker.Bar("food", "食べた量", "${"%,d".format(k)}kcal", "目標 ${"%,d".format(st.goal)}", k.toFloat() / st.goal, 0xFFF47230.toInt())
            }
            "screen" -> {
                if (!ScreenTime.granted(a)) return null
                val min = (ScreenTime.on(a, date).sumOf { it.second } / 60_000L).toInt()
                Diary.Sticker.Bar("screen", "スマホ", FocusStore.hm(min), null, min / 480f, 0xFFEC4647.toInt())
            }
            else -> return null
        }
        // 見出しに「どの日の分か」をつける(体重は、はかった日)
        val label = if (sticker is Diary.Sticker.Line) {
            val w = WeightStore(a).all().lastOrNull { !it.first.isAfter(date) }?.first ?: date
            "${sticker.label}（${dayName(w)}）"
        } else "${sticker.label}（$day）"
        val c = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = px(16).toFloat(); setStroke(px(1), 0xFFF1E3E8.toInt()) }
            setPadding(px(12), px(10), px(12), px(10))
            setOnClickListener { open(a, kind) }
        }
        fun tv(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
            text = t; textSize = size; setTextColor(color); if (bold) paint.isFakeBoldText = true; maxLines = 1
        }
        val ink = a.getColor(R.color.ink); val sub = a.getColor(R.color.ink_sub)
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val left = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        left.addView(tv(label, 11f, sub))
        left.addView(tv(sticker.value, 18f, ink, bold = true))
        sticker.sub?.let { left.addView(tv(it, 11f, sub)) }
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        when (sticker) {
            is Diary.Sticker.Donut -> row.addView(StickerChart(a, sticker), LinearLayout.LayoutParams(px(46), px(46)))
            is Diary.Sticker.Line -> row.addView(StickerChart(a, sticker), LinearLayout.LayoutParams(px(110), px(34)))
            else -> {}
        }
        c.addView(row)
        if (sticker is Diary.Sticker.Bar) c.addView(StickerChart(a, sticker), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
        c.addView(tv("くわしく見る ›", 12f, a.getColor(R.color.accent), bold = true).apply { gravity = Gravity.END; setPadding(0, px(6), 0, 0) },
            LinearLayout.LayoutParams(-1, -2))
        return c
    }

    fun open(a: Activity, kind: String) = when (kind) {
        "money" -> a.startActivity(Intent(a, MoneyReportActivity::class.java))
        "weight" -> MonthLogActivity.open(a, MonthLogActivity.WEIGHT)
        "food" -> MonthLogActivity.open(a, MonthLogActivity.FOOD)
        "sleep" -> a.startActivity(Intent(a, RoutineActivity::class.java))
        else -> a.startActivity(Intent(a, ScreenTimeActivity::class.java))
    }
}
