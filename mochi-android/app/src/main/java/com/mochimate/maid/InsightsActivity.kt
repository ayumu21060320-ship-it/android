package com.mochimate.maid

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** リリの気づきノート: 1週間まとめ・見つけたクセ・データのたまり具合 */
class InsightsActivity : MochiActivity() {

    private lateinit var col: LinearLayout
    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(4), px(16), px(24)) }
        setContentView(ScrollView(this).apply { addView(col) })
        render()
    }

    private fun render() {
        col.removeAllViews()
        val name = Prefs(this).masterName

        // リリのひと言
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(MochiView(this), LinearLayout.LayoutParams(px(72), px(72)))
        val found = Insights.find(this, name)
        head.addView(text(
            if (found.isEmpty()) "${name}の毎日を見て、クセを見つけたらここに書いておきますね！"
            else "${name}のこと、${found.size}つ気づいちゃいました♪", 15f, bold = true).apply { setPadding(px(10), 0, 0, 0) },
            LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(head)

        // 1週間まとめ
        val w = Insights.week(this, name)
        card().apply {
            addView(text("📅 この1週間", 17f, bold = true))
            if (!w.hasData) addView(text("まだ記録が少ないので、まとめは来週からです。", 14f, sub = true).apply { setPadding(0, px(6), 0, 0) })
            w.lines.forEach { addView(text(it, 15f).apply { setPadding(0, px(8), 0, 0) }) }
            if (w.hasData) addView(text(w.say, 14f, sub = true).apply { setPadding(0, px(12), 0, 0) })
        }

        // 見つけたクセ
        card().apply {
            addView(text("💡 見つけたクセ", 17f, bold = true))
            if (found.isEmpty()) {
                addView(text("まだはっきりしたクセは見つかっていません。記録がたまると、「寝不足の日はコンビニ代が増える」のような気づきがここに出ます。", 14f, sub = true).apply { setPadding(0, px(6), 0, 0) })
            }
            found.forEach { ins ->
                addView(text(ins.line, 15f).apply { setPadding(0, px(12), 0, 0) })
                addView(text(ins.fact, 12f, sub = true).apply { setPadding(0, px(2), 0, 0) })
            }
        }

        // データのたまり具合
        card().apply {
            addView(text("📊 データのたまり具合", 17f, bold = true))
            addView(text("ここ4週間で、記録がある日数です。${Insights.ENOUGH_DAYS}日ぶんたまると、気づきやすくなります。「自動」は何もしなくてもたまります。", 12f, sub = true).apply { setPadding(0, px(2), 0, px(4)) })
            Insights.progress(this@InsightsActivity).forEach { p ->
                val row = LinearLayout(this@InsightsActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, 0) }
                row.addView(text(p.label, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                val left = Insights.ENOUGH_DAYS - p.days
                row.addView(text(if (left <= 0) "${p.days}日 ✓" else "${p.days}日（あと${left}日）", 14f, bold = true,
                    color = if (left <= 0) 0xFF1D9E75.toInt() else null))
                addView(row)
                addView(ProgressBarView(p.days.toFloat() / Insights.ENOUGH_DAYS), LinearLayout.LayoutParams(-1, px(8)).apply { topMargin = px(6) })
            }
        }
    }

    /** 細い横棒 */
    private inner class ProgressBarView(private val ratio: Float) : android.view.View(this@InsightsActivity) {
        private val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF1E9EC.toInt() }
        private val fg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF257DE0.toInt() }
        override fun onDraw(c: android.graphics.Canvas) {
            val r = height / 2f
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, bg)
            val w = width * ratio.coerceIn(0f, 1f)
            if (w > 0) c.drawRoundRect(0f, 0f, maxOf(w, height.toFloat()), height.toFloat(), r, r, fg)
        }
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

    private fun text(t: String, size: Float, bold: Boolean = false, sub: Boolean = false, color: Int? = null) = TextView(this).apply {
        text = t; textSize = size
        setTextColor(color ?: getColor(if (sub) R.color.ink_sub else R.color.ink))
        if (bold) paint.isFakeBoldText = true
    }
}
