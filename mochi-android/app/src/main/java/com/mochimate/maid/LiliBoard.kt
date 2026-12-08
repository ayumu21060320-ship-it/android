package com.mochimate.maid

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate

/** カード1枚: 名前・ひと言の数字・リリのおすすめ度と、そのセリフ */
class BoardItem(
    val key: String, val icon: Int, val color: Int, val label: String, val value: String?,
    val score: Int = 0, val pitch: String? = null, val reason: String? = null,
    val week: List<Float?>? = null, val talk: String? = null, val unit: String = "",
    val go: (() -> Unit)? = null, val direct: (() -> Unit)? = null,
    /** リリのひと言の感想(「ぐっすり」など)と、その時の顔(1 = にこにこ、-1 = 心配) */
    val feel: String? = null, val face: Int = 0,
    /** 「この話をリリとする」で、ホームでリリが話しはじめるひと言 */
    val opener: String? = null,
    /** 小さいグラフを出さない(体重など、棒にしても意味がないもの) */
    val noBars: Boolean = false,
) {
    /** 記録がまだない(カードにしない) */
    val empty get() = direct == null && value == null
}

/**
 * リリが左上にいて、カードの中から「どれから見ますか？」とすすめてくれる画面の土台(ふりかえり・お金)。
 * 3D のリリはホームの1人を連れてきて、上半身だけ見せる。
 */
abstract class LiliBoard(a: Activity, private val lend: () -> Maid3DView?) : TabUi(a) {

    protected val root = FrameLayout(a).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFFFFE3EA.toInt(), 0xFFFFF1E6.toInt(), 0xFFFFF7F2.toInt()))
    }

    /** 3D のリリの枠(作り直さない。外すと一瞬消えるので) */
    private val clip = FrameLayout(a).apply { clipChildren = true }

    /** リリの枠以外を外す(作り直す前に) */
    protected fun clear() {
        for (i in root.childCount - 1 downTo 0) if (root.getChildAt(i) !== clip) root.removeViewAt(i)
    }

    /** 左上のリリ。3D が使えない時は、今までどおりの絵 */
    protected fun addLili(face: Int, topDp: Int) {
        val m = runCatching { lend() }.getOrNull()
        if (m == null) {
            root.removeView(clip)
            root.addView(liliView(face), FrameLayout.LayoutParams(px(200), px(330)).apply { marginStart = -px(40); topMargin = -px(6) })
            return
        }
        m.translationY = 0f
        // 3D は下の120dpぶん余分に描くので、その上の 316dp に髪から太ももまでが入る(顔は上 5%〜41%)。胸のあたりでカードが始まる
        val lp = FrameLayout.LayoutParams(px(230), px(436)).apply { marginStart = -px(48); topMargin = -px(16) }
        if (m.parent !== clip) { (m.parent as? ViewGroup)?.removeView(m); clip.addView(m, lp) } else m.layoutParams = lp
        m.setOnClickListener { m.react() }
        val clp = FrameLayout.LayoutParams(-1, px(topDp))
        if (clip.parent !== root) root.addView(clip, 0, clp) else clip.layoutParams = clp
        if (face != 0) m.post { m.react() }
    }

    private fun liliView(face: Int) = object : ImageView(a) {
        // 上半身が見えるように、横幅に合わせて上から
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val dr = drawable ?: return
            val sc = w * 1.0f / dr.intrinsicWidth
            imageMatrix = android.graphics.Matrix().apply { setScale(sc, sc) }
        }
    }.apply {
        setImageResource(when (face) { 1 -> R.drawable.lili_still_happy; -1 -> R.drawable.lili_still_surprised; else -> R.drawable.lili_still })
        scaleType = ImageView.ScaleType.MATRIX
    }

    /** 右上の吹き出し */
    protected fun say(line: String) {
        root.addView(TextView(a).apply {
            text = line; textSize = 14.5f; setTextColor(ink)
            runCatching { typeface = a.resources.getFont(R.font.klee_one) }
            setLineSpacing(0f, 1.3f)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                val b = px(18).toFloat(); val s = px(4).toFloat()
                cornerRadii = floatArrayOf(b, b, b, b, s, s, b, b)
            }
            elevation = px(2).toFloat()
            setPadding(px(14), px(11), px(14), px(11))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { marginStart = px(140); marginEnd = px(14); topMargin = px(30) })
    }

    protected fun box(stroke: Int, width: Int) = GradientDrawable().apply {
        setColor(0xF7FFFFFF.toInt()); cornerRadius = px(16).toFloat(); setStroke(px(width), stroke)
    }

    /** カードを押したら、すぐくわしい画面へ(リリのひと言と「この話をリリとする」もいっしょに持っていく) */
    protected fun open(it: BoardItem) {
        it.direct?.let { f -> f(); return }
        it.go?.let { g ->
            MochiActivity.pending = MochiActivity.ReviewNote(it.talk ?: "${it.label}の記録ですよ。", it.opener, it.face)
            g(); return
        }
        onPick(it)
    }

    /** 行き先のないカードを押した時 */
    protected open fun onPick(it: BoardItem) {}

    /** おすすめの大きいカード(小さいグラフつき)。おすすめの印は、本当に理由がある時だけ */
    protected fun bigCard(it: BoardItem) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = box(if (it.score > 0) a.getColor(R.color.accent) else 0xFFF3D3DB.toInt(), 2)
        elevation = px(3).toFloat()
        setPadding(px(14), px(12), px(14), px(12))
        setOnClickListener { _ -> open(it) }
        addView(icon(it, 26), LinearLayout.LayoutParams(px(30), px(30)))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(10), 0, 0, 0) }
        t.addView(text(it.label, 16f, ink, bold = true))
        it.feel?.let { f -> t.addView(text(f, 14f, a.getColor(R.color.accent), bold = true).apply { maxLines = 1 }) }
        it.value?.let { v -> t.addView(text(v, 13f, ink).apply { maxLines = 1 }) }
        addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        it.week?.takeIf { w -> !it.noBars && w.any { v -> v != null } }?.let { w ->
            addView(WeekBars(a, w, it.color, labels = false), LinearLayout.LayoutParams(px(70), px(36)).apply { marginEnd = px(10) })
        }
        if (it.score > 0) addView(text("おすすめ", 11f, Color.WHITE, bold = true).apply {
            background = GradientDrawable().apply { setColor(a.getColor(R.color.accent)); cornerRadius = px(12).toFloat() }
            setPadding(px(9), px(3), px(9), px(3)); maxLines = 1
        })
    }

    protected fun smallCard(it: BoardItem) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = box(0xFFF3D3DB.toInt(), 2)
        elevation = px(1).toFloat()
        setPadding(px(12), px(9), px(10), px(9))
        setOnClickListener { _ -> open(it) }
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(icon(it, 18), LinearLayout.LayoutParams(px(20), px(20)))
        r.addView(text(it.label, 14f, ink, bold = true).apply { setPadding(px(6), 0, 0, 0); maxLines = 1 })
        addView(r)
        it.feel?.let { f -> addView(text(f, 13f, a.getColor(R.color.accent), bold = true).apply { maxLines = 1; setPadding(0, px(3), 0, 0) }) }
        addView(text(it.value ?: " ", 12.5f, if (it.feel != null) ink else sub).apply { maxLines = 1; setPadding(0, px(1), 0, 0) })
    }

    /** 小さいカードを2列で並べる */
    protected fun grid(col: LinearLayout, items: List<BoardItem>) {
        items.chunked(2).forEach { pair ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, it -> row.addView(smallCard(it), LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) marginEnd = px(5) else marginStart = px(5) }) }
            if (pair.size == 1) row.addView(android.view.View(a), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = px(5) })
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        }
    }

    protected fun icon(it: BoardItem, size: Int) = ImageView(a).apply {
        setImageResource(it.icon); setColorFilter(it.color)
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    protected fun pill(label: String, hint: String?, main: Boolean, go: () -> Unit) = TextView(a).apply {
        val acc = a.getColor(R.color.accent)
        val s = android.text.SpannableStringBuilder(label)
        hint?.let { h ->
            val st = s.length
            s.append("  ").append(h)
            s.setSpan(android.text.style.RelativeSizeSpan(0.78f), st, s.length, 0)
        }
        text = s; textSize = 14f; paint.isFakeBoldText = true
        setTextColor(if (main) Color.WHITE else ink)
        background = GradientDrawable().apply {
            cornerRadius = px(24).toFloat()
            if (main) setColor(acc) else { setColor(0xF7FFFFFF.toInt()); setStroke(px(2), 0xFFF3B9C7.toInt()) }
        }
        elevation = px(2).toFloat()
        setPadding(px(18), px(10), px(18), px(10))
        setOnClickListener { go() }
    }
}

/** 7日分の棒グラフ(いちばん大きい日を濃く)。記録のない日は棒なし */
class WeekBars(c: Context, val v: List<Float?>, val color: Int, val labels: Boolean) : android.view.View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dn = c.resources.displayMetrics.density
    private val today = LocalDate.now()
    override fun onDraw(cv: Canvas) {
        val lh = if (labels) 16 * dn else 0f
        val n = v.size
        val gap = (if (labels) 9 else 3) * dn
        val w = (width - gap * (n - 1)) / n
        val mx = v.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1f
        val best = v.indices.filter { v[it] != null }.maxByOrNull { v[it]!! }
        val hh = height - lh
        v.forEachIndexed { i, x ->
            val left = i * (w + gap)
            if (x != null) {
                val bh = (hh * (x / mx)).coerceAtLeast(3 * dn)
                p.color = if (i == best) color else (color and 0xFFFFFF) or 0x66000000
                cv.drawRoundRect(left, hh - bh, left + w, hh, 5 * dn, 5 * dn, p)
            } else {
                p.color = 0xFFF1E9EC.toInt()
                cv.drawRoundRect(left, hh - 3 * dn, left + w, hh, 2 * dn, 2 * dn, p)
            }
            if (labels) {
                val d = today.minusDays((n - 1 - i).toLong())
                p.color = 0xFF8A7F88.toInt(); p.textSize = 11 * dn; p.textAlign = Paint.Align.CENTER
                cv.drawText("月火水木金土日"[d.dayOfWeek.value - 1].toString(), left + w / 2, height - 3 * dn, p)
            }
        }
    }
}
