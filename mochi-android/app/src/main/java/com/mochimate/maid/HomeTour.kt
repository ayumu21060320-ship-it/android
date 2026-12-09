package com.mochimate.maid

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * はじめてホームに来た時の案内。まわりを少し暗くして、説明する場所だけ明るくし、リリが吹き出しで話す。
 * どこを押しても次へ。最後まで行くか「とばす」で終わり。
 */
object HomeTour {

    class Step(val target: View, val text: String, val round: Boolean = false)

    fun show(a: Activity, steps: List<Step>, onStep: () -> Unit = {}) {
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        val layer = Layer(a, steps, onStep)
        content.addView(layer, FrameLayout.LayoutParams(-1, -1))
        layer.post { layer.go(0) }
    }

    private class Layer(c: Context, val steps: List<Step>, val onStep: () -> Unit) : FrameLayout(c) {
        private val d = resources.displayMetrics.density
        private fun px(v: Int) = (v * d).toInt()
        private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73281923 }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 3 * d }
        private val hole = RectF()
        private var holeR = 0f
        private val path = Path()
        private var i = 0
        private val bubble: LinearLayout
        private val say: TextView
        private val count: TextView
        private val next: TextView

        init {
            setWillNotDraw(false)
            isClickable = true
            setOnClickListener { go(i + 1) }
            bubble = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(14), px(12), px(14), px(10))
                background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(0xFFFFFFFF.toInt()); setStroke(px(2), c.getColor(R.color.accent)) }
                elevation = 6 * d
                alpha = 0f
            }
            say = TextView(c).apply { textSize = 14.5f; setTextColor(c.getColor(R.color.ink)); setLineSpacing(0f, 1.2f) }
            bubble.addView(say)
            val nav = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(8), 0, 0) }
            count = TextView(c).apply { textSize = 12f; setTextColor(0xFFAA9999.toInt()) }
            nav.addView(count, LinearLayout.LayoutParams(0, -2, 1f))
            nav.addView(TextView(c).apply {
                text = "とばす"; textSize = 12f; setTextColor(0xFFAA9999.toInt()); setPadding(px(8), px(4), px(12), px(4))
                setOnClickListener { finish() }
            })
            next = TextView(c).apply { textSize = 13f; setTextColor(c.getColor(R.color.accent)); paint.isFakeBoldText = true; setPadding(px(8), px(4), 0, px(4)) }
            nav.addView(next)
            bubble.addView(nav)
            addView(bubble, LayoutParams(-1, -2))
        }

        fun go(n: Int) {
            if (n >= steps.size) { finish(); return }
            i = n
            val s = steps[n]
            // 明るくする場所(この重ねた画面の中の位置)
            val me = IntArray(2); getLocationInWindow(me)
            val t = IntArray(2); s.target.getLocationInWindow(t)
            val pad = px(6).toFloat()
            hole.set(t[0] - me[0] - pad, t[1] - me[1] - pad, t[0] - me[0] + s.target.width + pad, t[1] - me[1] + s.target.height + pad)
            holeR = if (s.round) hole.width() / 2 else px(18).toFloat()
            invalidate()
            say.text = s.text
            count.text = "${n + 1} / ${steps.size}"
            next.text = if (n == steps.size - 1) "おわり" else "つぎへ ›"
            // 吹き出しは、明るい場所が下半分なら上に、上半分なら下に(左はリリの顔のためにあける)
            val lp = bubble.layoutParams as LayoutParams
            lp.marginStart = px(110); lp.marginEnd = px(12)
            bubble.measure(MeasureSpec.makeMeasureSpec(width - px(122), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val below = hole.centerY() < height / 2f
            lp.gravity = Gravity.TOP or Gravity.START
            lp.topMargin = if (below) (hole.bottom + px(12)).toInt() else (hole.top - px(12) - bubble.measuredHeight).toInt().coerceAtLeast(px(8))
            bubble.layoutParams = lp
            bubble.alpha = 0f
            bubble.animate().alpha(1f).setDuration(250).start()
            onStep()
        }

        private fun finish() {
            animate().alpha(0f).setDuration(250).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
        }

        override fun onDraw(canvas: Canvas) {
            path.reset()
            path.fillType = Path.FillType.EVEN_ODD
            path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            path.addRoundRect(hole, holeR, holeR, Path.Direction.CW)
            canvas.drawPath(path, dim)
            canvas.drawRoundRect(hole, holeR, holeR, ring)
        }
    }
}
