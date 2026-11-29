package com.mochimate.maid

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 3D が出せないスマホ用の、ホーム画面のリリ(全身の絵)。
 * 3D と同じ大きさ・同じ位置関係にしてあるので、入れかえても動きが変わらない。
 * まばたき・にっこり・ぴょん・ふわふわ・むにっ、をする。
 */
class LiliStillView(context: Context) : View(context), MaidBody {

    private val normal: Drawable = context.getDrawable(R.drawable.lili_full)!!
    private val blink: Drawable = context.getDrawable(R.drawable.lili_full_blink)!!
    private val happyImg: Drawable = context.getDrawable(R.drawable.lili_full_happy)!!
    private val surprised: Drawable = context.getDrawable(R.drawable.lili_full_surprised)!!
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private var phase = 0f
    private var hop = 0f
    private var eyesClosed = false
    private var happy = false
    private var dizzy = false
    private var wobble = 0f
    private var scale = 1f

    override var tilt: Float = 0f
        set(value) { field = value; invalidate() }

    private val floatAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2800; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    private val hopAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 450; interpolator = LinearInterpolator()
        addUpdateListener { hop = sin(PI * (it.animatedValue as Float)).toFloat(); invalidate() }
    }
    private val blinker = object : Runnable {
        override fun run() {
            eyesClosed = true; invalidate()
            postDelayed({ eyesClosed = false; invalidate() }, 140)
            postDelayed(this, 2500L + Random.nextLong(3000))
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        floatAnim.start()
        postDelayed(blinker, 2000)
    }

    override fun onDetachedFromWindow() {
        floatAnim.cancel(); hopAnim.cancel()
        removeCallbacks(blinker)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density * scale
        setMeasuredDimension((Maid3DView.WIDTH_DP * d).toInt(), (Maid3DView.HEIGHT_DP * d).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val img = when {
            dizzy -> surprised
            happy -> happyImg
            eyesClosed -> blink
            else -> normal
        }
        val w = width.toFloat(); val h = height.toFloat()
        val lift = (sin(2 * PI * phase).toFloat() * 0.006f + hop * 0.05f) * h
        canvas.save()
        canvas.translate(0f, -lift)
        canvas.rotate(-tilt, w / 2, h * 0.9f)
        val sx = 1f - wobble * 0.12f; val sy = 1f + wobble * 0.06f
        canvas.scale(sx, sy, w / 2, h)
        img.setBounds(0, 0, w.toInt(), h.toInt())
        img.draw(canvas)
        canvas.restore()
    }

    override fun react() {
        happy = true; invalidate()
        removeCallbacks(endHappy); postDelayed(endHappy, 1600)
        hopAnim.cancel(); hopAnim.start()
    }
    private val endHappy = Runnable { happy = false; invalidate() }

    override fun bump(horizontal: Boolean, strength: Float) {
        wobble = strength.coerceIn(0f, 1f); invalidate()
        if (strength > 0.45f) { dizzy = true; postDelayed({ dizzy = false; invalidate() }, 700) }
        postDelayed({ wobble = 0f; invalidate() }, 250)
    }

    override fun setBodyScale(s: Float) { scale = s; requestLayout() }

    // 3D と同じ位置関係
    override val contentLeft = 0.22f
    override val contentRight = 0.78f
    override val contentTop = 0.04f
    override val contentBottom = 0.97f
}
