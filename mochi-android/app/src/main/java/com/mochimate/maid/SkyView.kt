package com.mochimate.maid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import java.time.LocalTime
import kotlin.random.Random

/**
 * ホームのリリのうしろの景色。時間(朝・昼・夕方・夜)と天気(晴れ・くもり・雨・雪)で変わる。
 * 数字は出さずに、見ただけで「今日は雨か」「もう夜か」が分かるように。
 */
class SkyView(context: Context) : View(context) {

    enum class Time { MORNING, DAY, EVENING, NIGHT }
    enum class Sky { CLEAR, CLOUDY, RAIN, SNOW }

    var time = timeOf(LocalTime.now()); private set
    var sky = Sky.CLEAR; private set

    fun set(time: Time, sky: Sky) {
        if (time == this.time && sky == this.sky) return
        this.time = time; this.sky = sky
        bg = null
        invalidate()
    }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bg: Shader? = null
    private var glow: Shader? = null

    // 雨つぶ・雪・星(画面の大きさに対する割合で持つ)
    private class Bit(var x: Float, var y: Float, val size: Float, val speed: Float, val alpha: Int)
    private val rnd = Random(7)
    private val drops = List(70) { Bit(rnd.nextFloat(), rnd.nextFloat(), 14f + rnd.nextFloat() * 14f, 0.55f + rnd.nextFloat() * 0.5f, 90 + rnd.nextInt(110)) }
    private val flakes = List(55) { Bit(rnd.nextFloat(), rnd.nextFloat(), 1.5f + rnd.nextFloat() * 2.5f, 0.05f + rnd.nextFloat() * 0.07f, 150 + rnd.nextInt(105)) }
    private val stars = List(45) { Bit(rnd.nextFloat(), rnd.nextFloat() * 0.55f, 0.8f + rnd.nextFloat() * 1.3f, rnd.nextFloat() * 6.28f, 100 + rnd.nextInt(155)) }
    private var last = 0L

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { bg = null }

    private fun colors(): IntArray {
        val base = when (time) {
            Time.MORNING -> intArrayOf(0xFFFFFBEA.toInt(), 0xFFFFF1F0.toInt(), 0xFFFFF7F2.toInt())
            Time.DAY -> intArrayOf(0xFFFFE3EA.toInt(), 0xFFFFF1E6.toInt(), 0xFFFFF7F2.toInt())
            Time.EVENING -> intArrayOf(0xFFFFD9C7.toInt(), 0xFFFFE6DA.toInt(), 0xFFFFF3EC.toInt())
            Time.NIGHT -> intArrayOf(0xFF2C2F55.toInt(), 0xFF4A4070.toInt(), 0xFF6E5A80.toInt())
        }
        // 雨・雪・くもりは、少し青っぽく(夜はそのまま)
        val cool = when (sky) { Sky.RAIN -> 0.45f; Sky.SNOW -> 0.4f; Sky.CLOUDY -> 0.25f; Sky.CLEAR -> 0f }
        if (time == Time.NIGHT || cool == 0f) return base
        val to = intArrayOf(0xFFDCE3F0.toInt(), 0xFFEDEBF2.toInt(), 0xFFF5F3F6.toInt())
        return IntArray(3) { mix(base[it], to[it], cool) }
    }

    private fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (bg == null) {
            bg = LinearGradient(0f, 0f, 0f, h, colors(), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            glow = when {
                sky != Sky.CLEAR && sky != Sky.CLOUDY -> null
                time == Time.MORNING -> RadialGradient(w * 0.05f, h * 0.02f, w * 0.75f, intArrayOf(0xFFFFFFFF.toInt(), 0x88FFF6D8.toInt(), 0x00FFF0C0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                time == Time.DAY && sky == Sky.CLEAR -> RadialGradient(w * 1.02f, h * 0.02f, w * 0.8f, intArrayOf(0xFFFFF3C4.toInt(), 0x88FFE08A.toInt(), 0x00FFD36E), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
                time == Time.EVENING -> RadialGradient(w * 1.05f, h * 0.45f, w * 0.85f, intArrayOf(0xFFFFB38A.toInt(), 0x66FF9E7E, 0x00FF8F70), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                else -> null
            }
        }
        paint.shader = bg
        c.drawRect(0f, 0f, w, h, paint)
        glow?.let { paint.shader = it; c.drawRect(0f, 0f, w, h, paint) }
        paint.shader = null

        val now = System.nanoTime()
        val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
        last = now
        var moving = false

        if (time == Time.NIGHT && sky != Sky.RAIN && sky != Sky.SNOW) {
            // 星(ゆっくりまたたく)と月
            val t = now / 1e9f
            for (s in stars) {
                paint.color = Color.WHITE
                paint.alpha = (s.alpha * (0.6f + 0.4f * kotlin.math.sin(t * 1.3f + s.speed))).toInt().coerceIn(0, 255)
                c.drawCircle(s.x * w, s.y * h, s.size * d, paint)
            }
            paint.alpha = 255
            paint.color = 0xFFFFF4C8.toInt()
            val mx = w * 0.13f; val my = h * 0.2f; val r = 18 * d
            c.drawCircle(mx, my, r, paint)
            paint.color = colors()[0]
            c.drawCircle(mx + r * 0.5f, my - r * 0.3f, r * 0.95f, paint)
            moving = true
        }
        if (sky == Sky.RAIN) {
            paint.strokeWidth = 2 * d
            paint.strokeCap = Paint.Cap.ROUND
            val col = if (time == Time.NIGHT) 0xFFB8C6E8.toInt() else 0xFF7FA7D8.toInt()
            for (b in drops) {
                b.y += b.speed * dt
                b.x += b.speed * dt * 0.2f
                if (b.y > 1.05f) { b.y = -0.05f; b.x = rnd.nextFloat() }
                if (b.x > 1.02f) b.x -= 1.04f
                paint.color = col; paint.alpha = b.alpha
                val x = b.x * w; val y = b.y * h; val len = b.size * d
                c.drawLine(x, y, x - len * 0.2f, y - len, paint)
            }
            moving = true
        }
        if (sky == Sky.SNOW) {
            val t = now / 1e9f
            for (b in flakes) {
                b.y += b.speed * dt
                if (b.y > 1.03f) { b.y = -0.03f; b.x = rnd.nextFloat() }
                paint.color = Color.WHITE; paint.alpha = b.alpha
                c.drawCircle(b.x * w + kotlin.math.sin(t + b.size * 3) * 6 * d, b.y * h, b.size * d, paint)
            }
            moving = true
        }
        paint.alpha = 255
        if (moving && isShown) postInvalidateOnAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        last = 0L
        if (visibility == VISIBLE) invalidate()
    }

    companion object {
        fun timeOf(t: LocalTime): Time = when (t.hour) {
            in 5..9 -> Time.MORNING
            in 10..15 -> Time.DAY
            in 16..18 -> Time.EVENING
            else -> Time.NIGHT
        }

        fun skyOf(w: Weather?): Sky = when {
            w == null -> Sky.CLEAR
            w.isSnowy -> Sky.SNOW
            w.isRainy -> Sky.RAIN
            w.code == 3 || w.code == 45 || w.code == 48 -> Sky.CLOUDY
            else -> Sky.CLEAR
        }
    }
}
