package com.mochimate.maid

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * チャットの中のボイスメッセージの吹き出し。「▶」を押すとリリの声が流れる。
 * 聞いたあとは、下に小さく文字でも出す(あとから読み返せるように)。
 */
object VoiceBubble {

    fun view(c: Context, m: ChatMessage, textSize: Float = 15f): LinearLayout {
        val d = c.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val ink = c.getColor(R.color.ink)
        val sub = c.getColor(R.color.ink_sub)
        val accent = c.getColor(R.color.accent)
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val play = TextView(c).apply {
            text = "▶"
            setTextColor(Color.WHITE)
            this.textSize = 14f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
        }
        row.addView(play, LinearLayout.LayoutParams(px(34), px(34)))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(px(10), 0, px(4), 0) }
        col.addView(TextView(c).apply { text = "ボイスメッセージ"; this.textSize = textSize; setTextColor(ink); paint.isFakeBoldText = true })
        val hint = TextView(c).apply { this.textSize = 12f; setTextColor(if (m.voice == 1) accent else sub) }
        col.addView(hint)
        row.addView(col)
        box.addView(row)
        val said = TextView(c).apply {
            text = m.text; this.textSize = 13f; setTextColor(sub); setLineSpacing(0f, 1.15f)
            setPadding(0, px(6), 0, 0)
        }
        fun show(heard: Boolean) {
            hint.text = if (heard) "もう一度聞く" else "タップして聞く"
            hint.setTextColor(if (heard) sub else accent)
            if (heard && said.parent == null) box.addView(said)
        }
        show(m.voice == 2)
        box.setOnClickListener {
            MaidVoice.speak(c, m.text, force = true)
            if (m.voice == 1) runCatching { ChatStore(c).markHeard(m.time) }
            show(true)
        }
        return box
    }
}
