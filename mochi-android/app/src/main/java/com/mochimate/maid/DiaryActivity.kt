package com.mochimate.maid

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.time.YearMonth

/**
 * リリの日記のカレンダー。日付ごとにその日のリリの顔(まわりの色: ピンク=にこにこ・クリーム=ふつう・水色=心配)。
 * 日付を押すと、その日の日記のページ。記録タブの「リリの日記」と、ホームの日記の日付から開く。
 */
class DiaryActivity : MochiActivity() {

    private lateinit var col: LinearLayout
    private var month: YearMonth = YearMonth.now()
    private var day: LocalDate? = null
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()
    /** 日ごとの顔(重いので、裏で計算してためておく) */
    private val moods = HashMap<LocalDate, Diary.Mood?>()

    override fun onCreate(savedInstanceState: Bundle?) {
        title = "リリの日記"
        super.onCreate(savedInstanceState)
        day = intent?.getStringExtra(EXTRA_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        day?.let { month = YearMonth.from(it) }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), px(4), px(14), px(24)) }
        setContentView(ScrollView(this).apply { addView(col) })
        render()
    }

    override fun onBackPressed() {
        // ページを見ている時は、カレンダーにもどる
        if (day != null && intent?.getStringExtra(EXTRA_DATE) == null) { day = null; render() } else super.onBackPressed()
    }

    private fun render() {
        col.removeAllViews()
        val d0 = day
        if (d0 != null) showDay(d0) else showMonth()
    }

    // ---------- 1日のページ ----------

    private fun showDay(date: LocalDate) {
        val today = LocalDate.now()
        val page = runCatching { Diary.page(this, date) }.getOrNull() ?: return
        col.addView(DiaryUi.page(this, page, DiaryUi.Nav(
            canPrev = true, canNext = date < today,
            onPrev = { day = date.minusDays(1); render() },
            onNext = { day = date.plusDays(1); render() },
        )), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        col.addView(text("‹ カレンダーにもどる", 14f, getColor(R.color.accent), bold = true).apply {
            gravity = Gravity.CENTER; setPadding(0, px(18), 0, px(8))
            setOnClickListener { month = YearMonth.from(date); day = null; render() }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------- 月のカレンダー ----------

    private fun showMonth() {
        val today = LocalDate.now()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(0xFFFFFFFF.toInt(), 18)
            setPadding(px(10), px(10), px(10), px(12))
        }
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nav.addView(navBtn("‹", true) { month = month.minusMonths(1); render() })
        nav.addView(text("${month.year}年${month.monthValue}月", 19f, getColor(R.color.ink), bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        val canNext = month < YearMonth.now()
        nav.addView(navBtn("›", canNext) { month = month.plusMonths(1); render() })
        card.addView(nav)
        card.addView(text("その日のリリの顔が出ます。押すとその日の日記へ", 12f, getColor(R.color.ink_sub)).apply { gravity = Gravity.CENTER; setPadding(0, px(2), 0, px(8)) },
            LinearLayout.LayoutParams(-1, -2))

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        "日月火水木金土".forEach { head.addView(text(it.toString(), 11f, getColor(R.color.ink_sub), bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f)) }
        card.addView(head)

        val first = month.atDay(1)
        val lead = first.dayOfWeek.value % 7
        val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        val faces = HashMap<LocalDate, ImageView>()
        cells.chunked(7).forEach { week ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            week.forEach { date -> r.addView(cell(date, today, faces), LinearLayout.LayoutParams(0, px(64), 1f)) }
            repeat(7 - week.size) { r.addView(FrameLayout(this), LinearLayout.LayoutParams(0, px(64), 1f)) }
            card.addView(r)
        }
        // 顔は裏で計算して、できたものから入れる
        val todo = cells.filterNotNull().filter { !it.isAfter(today) && it !in moods }
        if (todo.isNotEmpty()) Thread {
            for (dt in todo) {
                val m = Diary.saved(this, dt)?.second ?: runCatching { Diary.page(this, dt) }.getOrNull()?.let { p ->
                    // 記録が何もない日は、顔を出さない
                    if (p.draft || p.stickers.isEmpty()) null else p.mood
                }
                runOnUiThread { moods[dt] = m; faces[dt]?.let { setFace(it, m) } }
            }
        }.start()
    }

    private fun cell(date: LocalDate?, today: LocalDate, faces: HashMap<LocalDate, ImageView>): LinearLayout {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, px(4), 0, 0) }
        if (date == null) return c
        val future = date.isAfter(today)
        c.addView(text(date.dayOfMonth.toString(), 11f, getColor(if (date == today) R.color.accent else R.color.ink_sub), bold = date == today))
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFF6F0F2.toInt()) }
        }
        c.addView(img, LinearLayout.LayoutParams(px(36), px(36)).apply { topMargin = px(2) })
        if (!future) {
            faces[date] = img
            if (date in moods) setFace(img, moods[date])
            c.setOnClickListener { day = date; render() }
        }
        return c
    }

    private fun setFace(img: ImageView, m: Diary.Mood?) {
        if (m == null) { img.setImageDrawable(null); return }
        img.setImageResource(Diary.moodFace(m))
        img.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Diary.moodColor(m)) }
    }

    private fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }

    private fun navBtn(t: String, enabled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 26f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.accent))
        setPadding(px(16), px(4), px(16), px(4)); alpha = if (enabled) 1f else 0.3f
        if (enabled) setOnClickListener { onClick() }
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) paint.isFakeBoldText = true
    }

    companion object {
        const val EXTRA_DATE = "date"
        /** date = null ならカレンダー、日付ならその日のページ */
        fun open(c: Context, date: LocalDate?) =
            c.startActivity(Intent(c, DiaryActivity::class.java).apply { date?.let { putExtra(EXTRA_DATE, it.toString()) } })
    }
}
