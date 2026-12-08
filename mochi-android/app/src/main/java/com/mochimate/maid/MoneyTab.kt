package com.mochimate.maid

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * お金: ふりかえりと同じく、リリが左上で「どれから見ますか？」とすすめてくれる。
 * いちばん上は今月使ったお金(いつも出す)。その下に、リリのおすすめ(本当に理由がある時だけ)と、ほかのカード。
 * 数字はリリが言うことも含めて、本当の記録だけから作る。
 */
class MoneyTab(a: Activity, lend: () -> Maid3DView? = { null }) : LiliBoard(a, lend) {

    val view: View = root
    private val z = ZoneId.systemDefault()
    private fun dateOf(t: Long) = Instant.ofEpochMilli(t).atZone(z).toLocalDate()
    private fun yen(v: Int) = MoneyStore.yen(v)

    fun refresh() {
        clear()
        MoneyStore(a).applyFixed()
        val s = runCatching { stats() }.getOrNull()
        val items = s?.let { runCatching { items(it) }.getOrNull() } ?: emptyList()
        val ranked = items.filter { it.score > 0 && !it.empty }.sortedByDescending { it.score }
        val rec = ranked.firstOrNull() ?: items.firstOrNull { it.key == "cats" && !it.empty }
        addLili(rec?.takeIf { it.score > 0 }?.face ?: if (s?.good == true) 1 else 0, 172)
        say(when {
            rec != null && rec.score > 0 -> "${rec.pitch}\nどれから見ますか？"
            s?.good == true -> "今月はいい調子ですよ♪\nどれから見ますか？"
            s != null && s.total == 0 -> "今月はまだお金を使っていませんね。\n使ったら、わたしがつけますよ♪"
            else -> "今月のお金、どれから見ますか？"
        })
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), 0, px(14), px(110)) }
        val sv = android.widget.ScrollView(a).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(col) }
        root.addView(sv, FrameLayout.LayoutParams(-1, -1).apply { topMargin = px(172) })
        s?.let { col.addView(summary(it)) }
        rec?.let { col.addView(bigCard(it), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) }) }
        grid(col, items.filter { it !== rec && !it.empty })
    }

    /** 今月の数字(カードとリリのセリフのもと) */
    private class Stats(
        val month: Int, val day: Int, val daysLeft: Int,
        val total: Int, val budget: Int, val today: Int,
        /** 先月の同じ日までに使った額(先月の記録がなければ null) */
        val prevSame: Int?,
        val exp: List<MoneyEntry>, val prevExp: List<MoneyEntry>,
    ) {
        val left get() = budget - total
        val perDay get() = if (left > 0) left / daysLeft.coerceAtLeast(1) else 0
        /** 予算どおりなら、今日までにこれくらい */
        val expected get() = (budget.toLong() * day / YearMonth.now().lengthOfMonth()).toInt()
        /** 予算のペースより少ない */
        val good get() = budget > 0 && total > 0 && day >= 3 && total <= expected
    }

    private fun stats(): Stats {
        val m = MoneyStore(a)
        val ym = YearMonth.now()
        val today = LocalDate.now()
        val exp = m.monthExpenses()
        val prevExp = m.entriesOf(ym.minusMonths(1)).filter { !it.income }
        val prevSame = if (prevExp.isEmpty()) null else prevExp.filter { dateOf(it.time).dayOfMonth <= today.dayOfMonth }.sumOf { it.amount }
        return Stats(ym.monthValue, today.dayOfMonth, ym.lengthOfMonth() - today.dayOfMonth + 1,
            exp.sumOf { it.amount }, m.monthlyBudget, m.todayTotal(), prevSame, exp, prevExp)
    }

    /** いちばん上: 今月使ったお金・予算・残り(1日いくらまで) */
    private fun summary(s: Stats) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = px(16).toFloat() }
        elevation = px(2).toFloat()
        setPadding(px(14), px(11), px(14), px(12))
        addView(text("${s.month}月に使ったお金", 12.5f, sub))
        addView(big("%,d".format(s.total), "円"))
        if (s.budget > 0) {
            addView(bar(s.total.toDouble() / s.budget, if (s.left >= 0) "#5B9BD5" else "#EC4647"), LinearLayout.LayoutParams(-1, px(8)).apply { topMargin = px(6) })
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(6), 0, 0) }
            r.addView(text("予算 ${yen(s.budget)}", 12.5f, sub), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(text(if (s.left >= 0) "残り ${yen(s.left)}（1日 ${yen(s.perDay)}まで）" else "${yen(-s.left)} オーバー", 12.5f, if (s.left >= 0) sub else 0xFFEC4647.toInt()))
            addView(r)
        }
        setOnClickListener {
            MochiActivity.pending = MochiActivity.ReviewNote(
                "今月は${s.day}日までで${yen(s.total)}使いました。" + when {
                    s.budget <= 0 -> ""
                    s.left >= 0 -> "\n予算の残りは${yen(s.left)}なので、1日${yen(s.perDay)}までなら大丈夫ですよ。"
                    else -> "\n予算を${yen(-s.left)}こえちゃってます…"
                },
                "今月のお金のこと、なにか気になってます？", if (s.left < 0) -1 else 0)
            open(MoneyActivity::class.java)
        }
    }

    private fun daily(list: List<MoneyEntry>): List<Float?> {
        val today = LocalDate.now()
        return (6 downTo 0).map { i -> val d = today.minusDays(i.toLong()); list.filter { dateOf(it.time) == d }.sumOf { it.amount }.takeIf { it > 0 }?.toFloat() }
    }

    private fun items(s: Stats): List<BoardItem> {
        val out = ArrayList<BoardItem>()
        val today = LocalDate.now()
        val recent = s.exp + s.prevExp.filter { !dateOf(it.time).isBefore(today.minusDays(6)) }
        fun dayName(d: LocalDate) = when (d) { today -> "今日"; today.minusDays(1) -> "昨日"; else -> "${d.monthValue}/${d.dayOfMonth}" }
        val report = { open(MoneyReportActivity::class.java) }
        val book = { open(MoneyActivity::class.java) }

        // 予算のペース(速すぎる時だけ)
        if (s.budget > 0 && s.day >= 5) {
            val over = s.total - s.expected
            if (over >= maxOf(1000, s.budget / 10)) out += BoardItem("pace", R.drawable.ic_ms_savings_fill, 0xFFEC4647.toInt(), "予算のペース",
                "予定より${yen(over)}多め", score = 8, pitch = "今月はちょっとペースが早いかも…",
                week = daily(recent),
                talk = "${s.day}日までで${yen(s.total)}使いました。予算どおりなら${yen(s.expected)}くらいなので、${yen(over)}多めです。" +
                    if (s.left > 0) "\n残りを1日${yen(s.perDay)}までにすれば、予算内でいけますよ。" else "\n予算を${yen(-s.left)}こえちゃってます…",
                feel = "早めかも", face = -1, opener = "今月、なにか大きい出費がありました？", go = book)
        }

        // 外食(先月の同じ日までとくらべる)
        val eat = s.exp.filter { MoneyStore.normalizeCat(it.category) == "外食" }
        if (eat.isNotEmpty()) {
            val cur = eat.sumOf { it.amount }
            val prev = if (s.prevSame == null) null else s.prevExp.filter { MoneyStore.normalizeCat(it.category) == "外食" && dateOf(it.time).dayOfMonth <= s.day }.sumOf { it.amount }
            val diff = prev?.let { cur - it }
            val more = diff != null && diff >= 1000 && cur >= prev * 1.2
            out += BoardItem("eat", R.drawable.ic_ms_restaurant_fill, 0xFFF47230.toInt(), "外食", "今月 ${yen(cur)}（${eat.size}回）",
                score = if (more) 7 else 0, pitch = diff?.let { "今月は外食が、先月より${yen(it)}多めかも…" },
                week = daily(recent.filter { MoneyStore.normalizeCat(it.category) == "外食" }),
                talk = "今月の外食は${eat.size}回で${yen(cur)}です。" + when {
                    prev == null -> ""
                    diff!! > 0 -> "\n先月の同じころは${yen(prev)}だったので、${yen(diff)}多めです。"
                    diff < 0 -> "\n先月の同じころより${yen(-diff)}少ないですよ。"
                    else -> "\n先月の同じころと同じです。"
                },
                feel = when { diff == null -> "${eat.size}回"; more -> "先月より多め"; diff <= -1000 -> "先月より少なめ"; else -> "いつもどおり" },
                face = if (more) -1 else 0,
                opener = if (more) "最近、外で食べることが多いですか？" else "最近行ったお店で、おいしかったところあります？", go = report)
        }

        // 大きい買い物(この1週間で 5,000円以上。固定費はのぞく)
        recent.filter { it.autoFrom != MoneyStore.FIXED && it.amount >= 5000 && !dateOf(it.time).isBefore(today.minusDays(6)) }
            .maxByOrNull { it.amount }?.let { e ->
                val what = e.memo.removeSuffix("（目安）").ifBlank { MoneyStore.normalizeCat(e.category) }
                out += BoardItem("big", R.drawable.ic_ms_shopping_basket_fill, 0xFF257DE0.toInt(), "大きい買い物", "${yen(e.amount)}（${dayName(dateOf(e.time))}）",
                    score = 5, pitch = "${dayName(dateOf(e.time))}は${what}で${yen(e.amount)}使いましたね",
                    talk = "この1週間でいちばん大きかったのは、${dayName(dateOf(e.time))}の${what}（${yen(e.amount)}）です。",
                    feel = what, opener = "${what}、なにを買ったんですか？", go = book)
            }

        // 分類ごと
        val cats = s.exp.groupBy { MoneyStore.normalizeCat(it.category) }.map { (k, v) -> k to v.sumOf { it.amount } }.sortedByDescending { it.second }
        cats.firstOrNull()?.let { (top, v) ->
            out += BoardItem("cats", R.drawable.ic_ms_bar_chart_fill, MoneyStore.cat(top).color, "分類ごと", "いちばん多い ${yen(v)}",
                talk = "今月いちばん多いのは${top}で${yen(v)}です。" + if (cats.size > 1) "\n次は${cats[1].first}の${yen(cats[1].second)}ですよ。" else "",
                feel = top, opener = "${top}のお金、どんなことに使ってます？", go = report)
        }

        // カレンダー(今日の分)
        if (s.total > 0 || s.today > 0) {
            val fixed = s.exp.filter { it.autoFrom == MoneyStore.FIXED }.sumOf { it.amount }
            val avg = ((s.total - fixed).toDouble() / s.day).roundToInt()
            out += BoardItem("cal", R.drawable.ic_ms_calendar_month_fill, 0xFF5B9BD5.toInt(), "カレンダー", "今日 ${yen(s.today)}",
                week = daily(recent),
                talk = "今日は${yen(s.today)}使いました。今月の1日あたりは${yen(avg)}くらいです（固定費はのぞいて）。",
                feel = when { s.today == 0 -> "今日は0円"; s.today > avg * 1.5 -> "今日は多め"; s.today <= avg -> "今日は少なめ"; else -> "いつもくらい" },
                opener = "今日はなにに使いました？", go = report)
        }

        // 先月とくらべ(先月の同じ日まで)
        s.prevSame?.let { prev ->
            val diff = s.total - prev
            val near = prev > 0 && kotlin.math.abs(diff) <= prev * 0.1
            out += BoardItem("compare", R.drawable.ic_ms_receipt_long_fill, 0xFF9B7BD8.toInt(), "先月とくらべ", "先月の今ごろ ${yen(prev)}",
                talk = "先月の${s.day}日までは${yen(prev)}でした。今月は${yen(s.total)}なので、" +
                    (if (diff > 0) "${yen(diff)}多めです。" else if (diff < 0) "${yen(-diff)}少ないですよ。" else "同じです。"),
                feel = if (near) "ほぼ同じ" else if (diff < 0) "少なめ" else "多め",
                face = if (diff < 0) 1 else 0, opener = "先月とくらべて、なにか変わったことあります？", go = report)
        }

        // 固定費・サブスク(押すと家計簿の固定費のところ)
        val fixedList = MoneyStore(a).fixedList()
        out += BoardItem("fixed", R.drawable.ic_ms_subscriptions_fill, 0xFFEC4647.toInt(), "固定費・サブスク",
            if (fixedList.isEmpty()) "まだありません" else "${yen(fixedList.sumOf { it.amount })} / 月",
            feel = if (fixedList.isEmpty()) null else "毎月 ${fixedList.size}件", direct = book)

        // 支払いの自動記録
        val auto = MochiNotificationListener.isGranted(a) && Prefs(a).paymentApps.isNotEmpty()
        out += BoardItem("auto", R.drawable.ic_ms_notifications_active_fill, 0xFF00B894.toInt(), "支払いの自動記録",
            if (auto) "通知から自動で" else "設定する", feel = if (auto) "オン" else "オフ",
            direct = { open(IntegrationActivity::class.java) })
        return out
    }
}
