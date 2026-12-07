package com.mochimate.maid

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 細かい画面(ごはん・体重・予定…)の共通の土台。
 * 上に「‹ 戻る + 画面の名前」のバーを付けて、どの画面も同じ見た目・同じ戻り方にする。
 * 画面の名前は AndroidManifest の label。右上にボタンを置きたい時は topAction()。
 */
open class MochiActivity : Activity() {

    private var bar: LinearLayout? = null
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    override fun setContentView(layoutResID: Int) {
        setContentView(layoutInflater.inflate(layoutResID, null, false))
    }

    override fun setContentView(view: View) {
        setContentView(view, ViewGroup.LayoutParams(-1, -1))
    }

    override fun setContentView(view: View, params: ViewGroup.LayoutParams) {
        view.fitsSystemWindows = false
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(getColor(R.color.bg))
        }
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4), 0, px(12), 0)
        }
        b.addView(TextView(this).apply {
            text = "‹"
            textSize = 30f
            setTextColor(getColor(R.color.ink))
            gravity = Gravity.CENTER
            contentDescription = "戻る"
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(px(48), px(48)))
        b.addView(TextView(this).apply {
            text = title
            textSize = 19f
            setTextColor(getColor(R.color.ink))
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bar = b
        root.addView(b, LinearLayout.LayoutParams(-1, px(56)))
        takeNote()?.let { root.addView(noteStrip(it), LinearLayout.LayoutParams(-1, -2)) }
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        super.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        Icons.watch(root)
    }

    /** ふりかえりのカードから来た時: リリのひと言と「この話をリリとする」を上に出す */
    class ReviewNote(val talk: String, val opener: String?, val face: Int, val at: Long = android.os.SystemClock.elapsedRealtime())

    companion object {
        /** 次にひらく画面に持っていくひと言(ひらいたら消す) */
        @JvmStatic var pending: ReviewNote? = null
    }

    private fun takeNote(): ReviewNote? {
        val n = pending ?: return null
        pending = null
        return n.takeIf { android.os.SystemClock.elapsedRealtime() - it.at < 5000 }
    }

    private fun noteStrip(n: ReviewNote): View {
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFFFE3EA.toInt(), 0xFFFFF1E6.toInt()))
            setPadding(0, 0, px(12), px(10))
        }
        // リリの顔(上半身の絵の上のほう)
        val face = object : android.widget.ImageView(this) {
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                val dr = drawable ?: return
                val sc = w * 1.35f / dr.intrinsicWidth
                imageMatrix = android.graphics.Matrix().apply { setScale(sc, sc); postTranslate(-w * 0.2f, -px(2).toFloat()) }
            }
        }.apply {
            setImageResource(when (n.face) { 1 -> R.drawable.lili_still_happy; -1 -> R.drawable.lili_still_surprised; else -> R.drawable.lili_still })
            scaleType = android.widget.ImageView.ScaleType.MATRIX
        }
        strip.addView(face, LinearLayout.LayoutParams(px(96), px(118)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        col.addView(TextView(this).apply {
            text = n.talk; textSize = 14f; setTextColor(getColor(R.color.ink)); setLineSpacing(0f, 1.25f)
            runCatching { typeface = resources.getFont(R.font.klee_one) }
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                val b = px(16).toFloat(); val s = px(4).toFloat()
                cornerRadii = floatArrayOf(b, b, b, b, b, b, s, s)
            }
            setPadding(px(12), px(9), px(12), px(9))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        n.opener?.let { line ->
            col.addView(TextView(this).apply {
                text = "💬 この話をリリとする"; textSize = 13f; setTextColor(android.graphics.Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = px(20).toFloat(); setColor(getColor(R.color.accent)) }
                setPadding(px(14), px(7), px(14), px(7))
                setOnClickListener {
                    startActivity(android.content.Intent(this@MochiActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_TALK_LINE, line)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    finish()
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8) })
        }
        strip.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        return strip
    }

    /** バーの右に小さなボタンを置く */
    protected fun topAction(label: String, onClick: () -> Unit) {
        bar?.addView(TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(getColor(R.color.accent))
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(R.drawable.button_sub_bg)
            setPadding(px(12), px(6), px(12), px(6))
            setOnClickListener { onClick() }
        })
    }
}
