package com.mochimate.maid

import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * 3D のリリは1人だけ(ホームで作る)。ほかの画面では、その1人を連れてきて使う。
 * 画面をまたいで連れていけるように、3D の中身は「付け替えられる Context」で作っておく。
 */
object SharedMaid {
    private var wrapper: MutableContextWrapper? = null
    var view: Maid3DView? = null
        private set

    /** ホームが 3D のリリを作る時の Context */
    fun wrap(a: Activity): Context = MutableContextWrapper(a).also { wrapper = it }

    fun register(v: Maid3DView?) { view = v }

    /** 今いる画面の子にする前に呼ぶ */
    fun rebase(a: Activity) { wrapper?.let { if (it.baseContext !== a) it.baseContext = a } }

    /** この画面の外にいる(ほかの画面に連れて行かれている) */
    fun away(a: Activity): Boolean {
        val v = view ?: return false
        return !v.isAttachedToWindow || v.rootView !== a.window.decorView
    }
}

/**
 * ほかの画面のリリ。ホームの3Dのリリがいれば連れてきて、いなければ絵のリリ。
 * chinAt: あごを、この枠の高さのどのへんに置くか(顔〜胸のアップ)。
 * null の時はふりかえりタブと同じ大きさ(枠は SIZE_W × SIZE_H dp で置く)
 */
class LiliFace(context: Context, private val chinAt: Float? = 0.62f) : FrameLayout(context) {
    companion object { const val SIZE_W = 150; const val SIZE_H = 172 }

    private var fallback: MochiView? = null
    private val dp = resources.displayMetrics.density

    init { clipChildren = true }

    private val maid: Maid3DView? get() = SharedMaid.view?.takeIf { it.parent === this }

    fun react() { maid?.react() ?: fallback?.react() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        claim()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // 上にかぶさった画面から戻ってきた時に、リリを取り戻す
        if (hasWindowFocus) claim()
    }

    private fun claim() {
        val act = context as? Activity
        val m = SharedMaid.view
        if (act == null || m == null || !Maid3D.allowed(context)) { showFallback(); return }
        if (m.parent === this) return
        SharedMaid.rebase(act)
        (m.parent as? ViewGroup)?.removeView(m)
        m.translationY = 0f
        m.setOnClickListener(null); m.isClickable = false
        fallback?.let { removeView(it); fallback = null }
        addView(m, frame(width, height))
        m.post { m.react() }
    }

    /** 3D が使えなくなった時(この枠の中で落ちた時も) */
    fun showFallback() {
        SharedMaid.view?.takeIf { it.parent === this }?.let { removeView(it) }
        if (fallback == null) addView(MochiView(context).also { fallback = it }, LayoutParams(-1, -1))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        maid?.let { m -> post { m.layoutParams = frame(w, h) } }
    }

    /** 3D は下に 120dp 余分に描き、その上の高さ h0 に髪(5%)〜あご(41.5%)が入る。顔は横のまん中 */
    private fun frame(w: Int, h: Int): LayoutParams {
        if (w <= 0 || h <= 0) return LayoutParams(-1, -1)
        val c = chinAt ?: return review(w)
        val h0 = (c - 0.05f) * h / 0.365f
        val ih = (h0 + 120 * dp).toInt()
        val iw = maxOf(w, (h0 * 0.8f).toInt())
        return LayoutParams(iw, ih).apply {
            leftMargin = (w - iw) / 2
            topMargin = (0.05f * h - 0.05f * h0).toInt()
        }
    }

    /** ふりかえりタブと同じ大きさ(230×436dp で描いて、上半身だけ見せる) */
    private fun review(w: Int): LayoutParams {
        return LayoutParams((230 * dp).toInt(), (436 * dp).toInt()).apply {
            leftMargin = w / 2 - (115 * dp).toInt()
            topMargin = -(16 * dp).toInt()
        }
    }

    override fun onDetachedFromWindow() {
        // 画面を閉じる時はリリを手放す(ホームに戻ると連れ戻される)
        maid?.let { m -> android.os.Handler(android.os.Looper.getMainLooper()).post { if (m.parent === this) removeView(m) } }
        super.onDetachedFromWindow()
    }
}
