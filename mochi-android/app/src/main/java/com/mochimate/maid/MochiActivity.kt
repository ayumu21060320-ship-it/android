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
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        super.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        Icons.watch(root)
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
