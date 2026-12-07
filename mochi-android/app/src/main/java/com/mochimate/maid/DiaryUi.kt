package com.mochimate.maid

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate

/**
 * 日記の1ページ(上に手書きの紙、リングをはさんで下にその日のグラフの付箋)。ホームと日記のカレンダーで同じものを使う。
 */
object DiaryUi {

    /** ‹ › と日付のタップ */
    class Nav(val canPrev: Boolean, val canNext: Boolean, val onPrev: () -> Unit, val onNext: () -> Unit, val onTitle: (() -> Unit)? = null)

    private fun Activity.px(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(a: Activity, color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = a.px(r).toFloat() }
    private fun circle(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    private fun text(a: Activity, t: String, size: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
        text = t; textSize = size; setTextColor(color); if (bold) paint.isFakeBoldText = true
    }

    fun hand(a: Activity) = runCatching { a.resources.getFont(R.font.klee_one) }.getOrNull()

    /** 日記のページを組み立てる */
    fun page(a: Activity, page: Diary.Page, nav: Nav?): LinearLayout {
        val ink = a.getColor(R.color.ink); val sub = a.getColor(R.color.ink_sub); val accent = a.getColor(R.color.accent)
        val today = LocalDate.now()
        val date = page.date
        val outer = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(a, 0xFFFFF7F9.toInt(), 22)
            elevation = a.px(1).toFloat()
        }
        val lineH = a.px(30)
        val paper = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(18), a.px(14), a.px(18), a.px(16)) }
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val w = "日月火水木金土"[date.dayOfWeek.value % 7]
        val title = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        title.addView(text(a, "リリの日記", 12f, accent, bold = true))
        val tag = when (date) { today -> "　今日"; today.minusDays(1) -> "　昨日"; else -> "" }
        title.addView(text(a, "${date.monthValue}月${date.dayOfMonth}日（$w）$tag", 18f, ink, bold = true))
        nav?.onTitle?.let { f -> title.setOnClickListener { f() } }
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        if (nav != null) {
            fun arrow(t: String, enabled: Boolean, go: () -> Unit) = text(a, t, 26f, accent, bold = true).apply {
                gravity = Gravity.CENTER; alpha = if (enabled) 1f else 0.25f
                setPadding(a.px(12), 0, a.px(12), a.px(2))
                if (enabled) setOnClickListener { go() }
            }
            head.addView(arrow("‹", nav.canPrev, nav.onPrev))
            head.addView(arrow("›", nav.canNext, nav.onNext))
        }
        paper.addView(head)
        val face = ImageView(a).apply {
            setImageResource(if (page.draft) R.drawable.diary_face_normal else Diary.moodFace(page.mood))
            background = circle(if (page.draft) 0xFFFBEAEE.toInt() else Diary.moodColor(page.mood))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val night = if (DaySummary.HOUR > 12) DaySummary.HOUR - 12 else DaySummary.HOUR
        val body = TextView(a).apply {
            // 今日の日記は夜に書く。それまでは、まだ書く時間じゃないことだけ
            text = if (page.draft) "まだ日記をつける時間じゃないです。夜${night}時に、今日のことを書きますね♪" else page.text
            textSize = 16.5f
            setTextColor(if (page.draft) sub else 0xFF3A3046.toInt())
            hand(a)?.let { typeface = it }
            // 1行の高さを罫線にそろえる
            val fm = paint.getFontMetricsInt(null)
            setLineSpacing((lineH - fm).toFloat().coerceAtLeast(0f), 1f)
            includeFontPadding = false
        }
        val textRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        textRow.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
        textRow.addView(face, LinearLayout.LayoutParams(a.px(48), a.px(48)).apply { marginStart = a.px(8); topMargin = a.px(4) })
        paper.addView(textRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = a.px(10) })
        val d = a.resources.displayMetrics.density
        paper.background = PaperDrawable(d, (a.px(14) + a.px(56)).toFloat(), lineH.toFloat(), a.px(22).toFloat())
        // 罫線を文字の行にぴったり合わせる(並べ終わってから位置を測る)
        paper.post { paper.background = PaperDrawable(d, (textRow.top - a.px(3)).toFloat(), lineH.toFloat(), a.px(22).toFloat()) }
        outer.addView(paper)

        // その日のグラフの付箋(今日の日記を書く前は、ホームの「今日のようす」にあるので貼らない)
        if (page.draft || (page.stickers.isEmpty() && page.timeline == null)) return outer
        outer.addView(object : View(a) {
            val pp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: android.graphics.Canvas) {
                val step = a.px(22).toFloat(); var x = step
                while (x < width - step / 2) {
                    pp.color = 0xFFD9CCD3.toInt(); c.drawRoundRect(x - a.px(3), 0f, x + a.px(3), height.toFloat(), a.px(3).toFloat(), a.px(3).toFloat(), pp)
                    x += step
                }
            }
        }, LinearLayout.LayoutParams(-1, a.px(14)))
        val grid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), a.px(10), a.px(12), a.px(2)) }
        stickers(a, grid, page.stickers)
        // その日のタイムスケジュール: くわしく見たい時だけ、押して開く
        page.timeline?.let { t ->
            val sub = a.getColor(R.color.ink_sub)
            val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val toggle = text(a, "この日のタイムスケジュールを見る ›", 13f, sub).apply {
                gravity = Gravity.CENTER; setPadding(0, a.px(4), 0, a.px(10))
            }
            toggle.setOnClickListener {
                val open = box.visibility != View.VISIBLE
                if (open && box.childCount == 0) timeline(a, box, t)
                box.visibility = if (open) View.VISIBLE else View.GONE
                toggle.text = if (open) "タイムスケジュールを閉じる" else "この日のタイムスケジュールを見る ›"
            }
            grid.addView(toggle, LinearLayout.LayoutParams(-1, -2))
            grid.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = a.px(10) })
        }
        outer.addView(grid)
        return outer
    }

    /** タイムスケジュール: 色だけの帯と、時間の順のリスト */
    private fun timeline(a: Activity, parent: LinearLayout, t: Diary.Timeline) {
        val ink = a.getColor(R.color.ink)
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = round(a, Color.WHITE, 14)
            elevation = a.px(1).toFloat()
            setPadding(a.px(14), a.px(12), a.px(14), a.px(8))
        }
        card.addView(TimelineView(a, t), LinearLayout.LayoutParams(-1, -2))
        fun hm(m: Int) = "%d:%02d".format(m / 60, m % 60)
        val sleepC = 0xFF2F4A7A.toInt(); val outC = 0xFFF6A47E.toInt(); val foodC = 0xFFF47230.toInt(); val planC = 0xFFE8708A.toInt()
        val rows = buildList {
            t.wake?.let { w -> add(Triple(w, sleepC, "起きた" + (t.sleptFrom?.let { "（${FocusStore.hm(w - it)}ねた）" } ?: ""))) }
            t.leave?.let { add(Triple(it, outC, "出かけた")) }
            t.back?.let { add(Triple(it, outC, "帰ってきた")) }
            t.meals.forEach { (m, at) -> add(Triple(at, foodC, m.label)) }
            t.plans.forEach { (title, at) -> add(Triple(at, planC, "★$title")) }
            t.sleepAt?.let { add(Triple(it, sleepC, "寝た")) }
        }.sortedBy { it.first }
        rows.forEach { (at, color, label) ->
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, a.px(6), 0, a.px(6)) }
            r.addView(text(a, hm(at), 15f, ink, bold = true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(a.px(48), -2))
            r.addView(View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) } },
                LinearLayout.LayoutParams(a.px(10), a.px(10)).apply { marginStart = a.px(10); marginEnd = a.px(10) })
            val plan = label.startsWith("★")
            r.addView(text(a, label.removePrefix("★"), 15f, ink, bold = plan))
            card.addView(r)
        }
        if (t.allDay.isNotEmpty()) card.addView(text(a, "終日：" + t.allDay.joinToString("・"), 14f, ink, bold = true).apply { setPadding(a.px(68), a.px(6), 0, a.px(6)) })
        card.addView(text(a, "生活リズムをくわしく見る ›", 12f, a.getColor(R.color.ink_sub)).apply {
            gravity = Gravity.END; setPadding(0, a.px(6), 0, a.px(4))
            setOnClickListener { open(a, "sleep") }
        })
        parent.addView(card)
    }

    /** グラフの付箋を2列で並べる(タップでくわしく) */
    fun stickers(a: Activity, parent: LinearLayout, list: List<Diary.Sticker>) {
        val ink = a.getColor(R.color.ink); val sub = a.getColor(R.color.ink_sub)
        list.chunked(2).forEach { pair ->
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, s ->
                val card = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    background = round(a, Color.WHITE, 14)
                    elevation = a.px(1).toFloat()
                    setPadding(a.px(10), a.px(8), a.px(10), a.px(10))
                    setOnClickListener { open(a, s.key) }
                }
                card.addView(text(a, s.label, 11f, sub))
                if (s is Diary.Sticker.Donut) {
                    val line = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    val tx = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                    tx.addView(text(a, s.value, 17f, ink, bold = true).apply { maxLines = 1 })
                    s.sub?.let { tx.addView(text(a, it, 11f, sub).apply { maxLines = 1 }) }
                    line.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
                    line.addView(StickerChart(a, s), LinearLayout.LayoutParams(a.px(46), a.px(46)))
                    card.addView(line)
                } else {
                    card.addView(text(a, s.value, 17f, ink, bold = true).apply { maxLines = 1 })
                    s.sub?.let { card.addView(text(a, it, 11f, sub).apply { maxLines = 1 }) }
                    if (s !is Diary.Sticker.Faces) card.addView(StickerChart(a, s), LinearLayout.LayoutParams(-1, -2).apply { topMargin = a.px(6) })
                }
                r.addView(card, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i == 0) marginEnd = a.px(5) else marginStart = a.px(5) })
            }
            if (pair.size == 1) r.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = a.px(5) })
            parent.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = a.px(10) })
        }
    }

    fun open(a: Activity, key: String) {
        when (key) {
            "money" -> a.startActivity(Intent(a, MoneyReportActivity::class.java))
            "food" -> MonthLogActivity.open(a, MonthLogActivity.FOOD)
            "weight" -> MonthLogActivity.open(a, MonthLogActivity.WEIGHT)
            "mood" -> MonthLogActivity.open(a, MonthLogActivity.MOOD)
            "sleep" -> a.startActivity(Intent(a, RoutineActivity::class.java))
            "screen" -> a.startActivity(Intent(a, ScreenTimeActivity::class.java))
            else -> a.startActivity(Intent(a, FocusActivity::class.java))
        }
    }
}
