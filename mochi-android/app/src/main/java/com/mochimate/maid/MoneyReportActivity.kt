package com.mochimate.maid

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.YearMonth

/** 家計簿の月のレポート(支出・収入・分類・払い方・先月とくらべて・大きかった支払い) */
class MoneyReportActivity : MochiActivity() {

    private lateinit var col: LinearLayout
    private var month: YearMonth = YearMonth.now()
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.getStringExtra(EXTRA_MONTH)?.let { runCatching { month = YearMonth.parse(it) } }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(4), px(16), px(24)) }
        setContentView(ScrollView(this).apply { addView(col) })
        render()
    }

    private fun render() {
        col.removeAllViews()
        val store = MoneyStore(this)
        val r = store.report(month)
        val prev = store.report(month.minusMonths(1))

        // 月の切り替え
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nav.addView(navBtn("‹") { month = month.minusMonths(1); render() })
        nav.addView(text("${month.year}年${month.monthValue}月", 20f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        nav.addView(navBtn("›") { if (month < YearMonth.now()) { month = month.plusMonths(1); render() } }.apply { alpha = if (month < YearMonth.now()) 1f else 0.3f })
        col.addView(nav)

        // 合計
        val sum = card()
        sum.addView(text("使ったお金", 13f, sub = true))
        sum.addView(text(MoneyStore.yen(r.expense), 34f, bold = true))
        val diff = r.expense - prev.expense
        if (prev.expense > 0) sum.addView(text(
            if (diff > 0) "先月より ${MoneyStore.yen(diff)} 多い（先月 ${MoneyStore.yen(prev.expense)}）" else "先月より ${MoneyStore.yen(-diff)} 少ない（先月 ${MoneyStore.yen(prev.expense)}）",
            13f, color = if (diff > 0) 0xFFD85A30.toInt() else 0xFF1D9E75.toInt(), bold = true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10), 0, 0) }
        row.addView(stat("収入", "+" + MoneyStore.yen(r.income), 0xFF1D9E75.toInt()), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(stat("差引", (if (r.balance >= 0) "+" else "−") + MoneyStore.yen(kotlin.math.abs(r.balance)), getColor(R.color.ink)), LinearLayout.LayoutParams(0, -2, 1f))
        val days = if (month == YearMonth.now()) java.time.LocalDate.now().dayOfMonth else month.lengthOfMonth()
        row.addView(stat("1日あたり", MoneyStore.yen(if (days > 0) r.expense / days else 0), getColor(R.color.ink)), LinearLayout.LayoutParams(0, -2, 1f))
        sum.addView(row)
        if (month == YearMonth.now()) {
            val budget = store.monthlyBudget
            sum.addView(text("予算 ${MoneyStore.yen(budget)}・" + if (budget >= r.expense) "残り ${MoneyStore.yen(budget - r.expense)}" else "${MoneyStore.yen(r.expense - budget)} オーバー", 13f, sub = true).apply { setPadding(0, px(8), 0, 0) })
        }

        // 日ごとのカレンダー(記録がなくても出す)
        calendar(store)

        if (r.count == 0) {
            card().addView(text("この月の記録はまだありません", 14f, sub = true))
            return
        }

        // 分類ごと(円グラフ)
        val cats = card()
        cats.addView(text("分類ごと", 17f, bold = true))
        val catSlices = r.byCategory.map { (name, v) -> DonutChartView.Slice(name, v, MoneyStore.cat(name).color) }
        cats.addView(DonutChartView(this).apply { set(catSlices, "使ったお金", MoneyStore.yen(r.expense)) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        r.byCategory.forEach { (name, v) -> val c = MoneyStore.cat(name); cats.addView(legendRow(c.icon, c.color, name, v, r.expense)) }

        // 払い方ごと(円グラフ)
        val src = card()
        src.addView(text("払い方ごと", 17f, bold = true))
        src.addView(text("PayPay などの通知から自動で記録したものは、そのアプリの名前で出ます", 12f, sub = true).apply { setPadding(0, px(2), 0, px(4)) })
        val srcSlices = r.bySource.map { (name, v) -> DonutChartView.Slice(name, v, MoneyStore.sourceColor(name)) }
        src.addView(DonutChartView(this).apply { set(srcSlices, "使ったお金", MoneyStore.yen(r.expense)) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        r.bySource.forEach { (name, v) ->
            val icon = when (name) { "手入力" -> R.drawable.ic_ms_edit_fill; MoneyStore.FIXED -> R.drawable.ic_ms_home_fill; else -> R.drawable.ic_ms_account_balance_wallet_fill }
            src.addView(legendRow(icon, MoneyStore.sourceColor(name), name, v, r.expense))
        }

        // 大きかった支払い
        val top = card()
        top.addView(text("大きかった支払い", 17f, bold = true))
        r.top.forEachIndexed { i, e ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(8), 0, 0); gravity = Gravity.CENTER_VERTICAL }
            line.addView(text("${i + 1}", 15f, bold = true, color = getColor(R.color.accent)), LinearLayout.LayoutParams(px(24), -2))
            val dt = java.time.Instant.ofEpochMilli(e.time).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            line.addView(text("${dt.monthValue}/${dt.dayOfMonth}　${MoneyStore.normalizeCat(e.category)}" + (if (e.memo.isNotBlank()) "・${e.memo}" else ""), 14f).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) })
            line.addView(text(MoneyStore.yen(e.amount), 15f, bold = true))
            top.addView(line)
        }
    }

    // ---------- 日ごとのカレンダー ----------

    private var selected: java.time.LocalDate? = null

    /** 1万円以上は「1.2万」のように短く */
    private fun short(v: Int) = if (v >= 10000) "%.1f万".format(v / 10000.0).replace(".0万", "万") else "%,d".format(v)

    private fun calendar(store: MoneyStore) {
        val z = java.time.ZoneId.systemDefault()
        val entries = store.entriesOf(month)
        val byDay = entries.groupBy { java.time.Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() }
        val spent = byDay.mapValues { (_, v) -> v.filter { !it.income }.sumOf { it.amount } }
        val income = byDay.mapValues { (_, v) -> v.filter { it.income }.sumOf { it.amount } }
        val max = spent.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val today = java.time.LocalDate.now()
        if (selected == null || java.time.YearMonth.from(selected) != month) selected = if (month == java.time.YearMonth.now()) today else null

        val c = card()
        c.addView(text("カレンダー", 17f, bold = true))
        c.addView(text("日付をタップすると、その日の明細が見られます", 12f, sub = true).apply { setPadding(0, px(2), 0, px(6)) })
        // 曜日
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        "日月火水木金土".forEachIndexed { i, ch ->
            head.addView(text(ch.toString(), 12f, sub = true, color = when (i) { 0 -> 0xFFD85A30.toInt(); 6 -> 0xFF257DE0.toInt(); else -> null }).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        c.addView(head)
        // 日付のマス(使った金額が多い日ほど、こい青)
        val first = month.atDay(1)
        val lead = first.dayOfWeek.value % 7
        val cells = (0 until lead).map { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until 7) {
                val day = week.getOrNull(i)
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, px(5), 0, px(5))
                }
                if (day != null) {
                    val v = spent[day] ?: 0
                    val inc = income[day] ?: 0
                    val level = if (v > 0) 0.15f + 0.6f * v / max else 0f
                    cell.background = GradientDrawable().apply {
                        cornerRadius = px(10).toFloat()
                        setColor(if (v > 0) (((level * 255).toInt().coerceIn(0, 255)) shl 24) or 0x257DE0 else android.graphics.Color.TRANSPARENT)
                        if (day == selected) setStroke(px(2), getColor(R.color.accent))
                    }
                    val dark = level > 0.5f
                    cell.addView(text("${day.dayOfMonth}", 13f, bold = day == today,
                        color = if (dark) android.graphics.Color.WHITE else if (day.isAfter(today)) 0xFFC9C0C6.toInt() else null).apply { gravity = Gravity.CENTER })
                    cell.addView(text(if (v > 0) short(v) else " ", 10f, color = if (dark) android.graphics.Color.WHITE else getColor(R.color.ink)).apply { gravity = Gravity.CENTER; maxLines = 1 })
                    if (inc > 0) cell.addView(text("+" + short(inc), 9f, color = if (dark) android.graphics.Color.WHITE else 0xFF1D9E75.toInt()).apply { gravity = Gravity.CENTER; maxLines = 1 })
                    cell.setOnClickListener { selected = day; render() }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, px(54), 1f).apply { setMargins(px(2), px(2), px(2), px(2)) })
            }
            c.addView(row)
        }
        // えらんだ日の明細
        selected?.let { day ->
            val list = byDay[day].orEmpty().sortedBy { it.time }
            val title = "${day.monthValue}月${day.dayOfMonth}日（${"日月火水木金土"[day.dayOfWeek.value % 7]}）"
            c.addView(text(title + if (list.isEmpty()) "　記録なし" else "　${MoneyStore.yen(spent[day] ?: 0)}", 15f, bold = true).apply { setPadding(0, px(12), 0, px(2)) })
            list.forEach { e ->
                val cat = MoneyStore.cat(MoneyStore.normalizeCat(e.category), e.income)
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(6), 0, 0) }
                line.addView(android.widget.ImageView(this).apply { setImageResource(cat.icon); setColorFilter(cat.color) }, LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(8) })
                line.addView(text(cat.name + if (e.memo.isNotBlank()) "・${e.memo}" else "", 14f).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) })
                line.addView(text((if (e.income) "+" else "") + MoneyStore.yen(e.amount), 14f, bold = true, color = if (e.income) 0xFF1D9E75.toInt() else null))
                c.addView(line)
            }
        }
    }

    /** 凡例の1行: 色の丸 + アイコン + 名前 + 金額(割合)。文字はふつうの文字色 */
    private fun legendRow(icon: Int, color: Int, name: String, v: Int, total: Int): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(9), 0, 0) }
        row.addView(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) } },
            LinearLayout.LayoutParams(px(12), px(12)).apply { marginEnd = px(8) })
        row.addView(android.widget.ImageView(this).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(8) })
        row.addView(text(name, 15f), LinearLayout.LayoutParams(0, -2, 1f))
        val pct = if (total > 0) Math.round(v * 100f / total) else 0
        row.addView(text(MoneyStore.yen(v), 15f, bold = true))
        row.addView(text("$pct%", 13f, sub = true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(44), -2))
        return row
    }

    private fun barRow(icon: Int, color: Int, name: String, v: Int, ratio: Float, total: Int): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(10), 0, 0) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(android.widget.ImageView(this).apply { setImageResource(icon); setColorFilter(color) }, LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(8) })
        head.addView(text(name, 15f), LinearLayout.LayoutParams(0, -2, 1f))
        val pct = if (total > 0) v * 100 / total else 0
        head.addView(text("${MoneyStore.yen(v)}（$pct%）", 14f, bold = true))
        box.addView(head)
        val track = LinearLayout(this).apply {
            background = GradientDrawable().apply { setColor(0xFFF1E9EC.toInt()); cornerRadius = px(4).toFloat() }
        }
        track.addView(View(this).apply { background = GradientDrawable().apply { setColor(color); cornerRadius = px(4).toFloat() } },
            LinearLayout.LayoutParams(0, px(8), ratio.coerceIn(0.02f, 1f)))
        track.addView(View(this), LinearLayout.LayoutParams(0, px(8), (1f - ratio).coerceAtLeast(0f)))
        box.addView(track, LinearLayout.LayoutParams(-1, px(8)).apply { topMargin = px(4) })
        return box
    }

    private fun stat(label: String, value: String, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(label, 12f, sub = true))
        addView(text(value, 16f, bold = true, color = color))
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding(px(16), px(14), px(16), px(16))
        }
        col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
        return c
    }

    private fun navBtn(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 26f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.accent))
        setPadding(px(16), px(4), px(16), px(4))
        setOnClickListener { onClick() }
    }

    private fun text(t: String, size: Float, bold: Boolean = false, sub: Boolean = false, color: Int? = null) = TextView(this).apply {
        text = t; textSize = size
        setTextColor(color ?: getColor(if (sub) R.color.ink_sub else R.color.ink))
        if (bold) paint.isFakeBoldText = true
    }

    companion object {
        const val EXTRA_MONTH = "month"
    }
}
