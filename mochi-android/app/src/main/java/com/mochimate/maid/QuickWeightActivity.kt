package com.mochimate.maid

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate

/**
 * 体重をリリに伝える(下から出る小さい画面)。前回の体重から ± を押すだけ。
 * ちがう数字なら「数字で入れる」から。
 */
class QuickWeightActivity : Activity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()
    private fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }
    private var kg = 60.0
    private lateinit var value: TextView
    private lateinit var say: TextView
    private lateinit var maid: LiliFace

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = WeightStore(this)
        kg = store.latest()?.second ?: 60.0
        val root = FrameLayout(this).apply { setOnClickListener { finish() } }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(getColor(R.color.bg))
                cornerRadii = floatArrayOf(px(26).toFloat(), px(26).toFloat(), px(26).toFloat(), px(26).toFloat(), 0f, 0f, 0f, 0f)
            }
            setPadding(px(16), px(14), px(16), px(22))
            isClickable = true
        }

        // リリはふりかえりと同じ大きさ(胸から上)で、パネルの上からのぞく。吹き出しはその右
        val head = FrameLayout(this)
        maid = LiliFace(this, chinAt = null)
        head.addView(maid, FrameLayout.LayoutParams(px(LiliFace.SIZE_W), px(LiliFace.SIZE_H), Gravity.BOTTOM or Gravity.START))
        say = TextView(this).apply {
            text = if (store.latest() != null) "今日の体重は何キロでした？前回からちょっと動かすだけでいいですよ♪" else "今日の体重は何キロでした？"
            textSize = 15f; setTextColor(getColor(R.color.ink)); background = round(Color.WHITE, 16)
            setPadding(px(12), px(9), px(12), px(9))
        }
        head.addView(say, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { marginStart = px(142); marginEnd = px(14); bottomMargin = px(30) })
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(head, LinearLayout.LayoutParams(-1, px(LiliFace.SIZE_H)))
        // パネルは、リリの胸のあたりに少しかぶせる
        stack.addView(sheet, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -px(16) })
        root.addView(stack, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        value = TextView(this).apply { textSize = 44f; gravity = Gravity.CENTER; paint.isFakeBoldText = true; setTextColor(getColor(R.color.ink)); setPadding(0, px(12), 0, px(4)) }
        sheet.addView(value)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, delta) in listOf("−1" to -1.0, "−0.1" to -0.1, "+0.1" to 0.1, "+1" to 1.0)) {
            row.addView(TextView(this).apply {
                text = label; textSize = 20f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.ink)); background = round(Color.WHITE, 14)
                setOnClickListener { kg = (Math.round((kg + delta) * 10) / 10.0).coerceIn(20.0, 300.0); render() }
            }, LinearLayout.LayoutParams(0, px(54), 1f).apply { setMargins(px(4), px(4), px(4), px(4)) })
        }
        sheet.addView(row)

        sheet.addView(TextView(this).apply {
            text = "これでつけて"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); paint.isFakeBoldText = true
            background = round(getColor(R.color.accent), 24)
            setOnClickListener { save() }
        }, LinearLayout.LayoutParams(-1, px(52)).apply { topMargin = px(12) })
        sheet.addView(TextView(this).apply {
            text = "数字で入れる ›"; textSize = 14f; setTextColor(getColor(R.color.accent)); gravity = Gravity.CENTER
            setPadding(0, px(14), 0, 0)
            setOnClickListener { WeightDialogs.record(this@QuickWeightActivity) { done(WeightStore(this@QuickWeightActivity).latest()?.second ?: kg) } }
        })
        setContentView(root)
        render()
    }

    private fun render() { value.text = "%.1f kg".format(kg) }

    private fun save() {
        WeightStore(this).set(LocalDate.now(), kg)
        done(kg)
    }

    private fun done(v: Double) {
        if (!Prefs(this).careWeight) Prefs(this).careWeight = true
        CareLog.add(this, "体重 %.1fkg をつけました".format(v))
        say.text = "体重 %.1fkg、つけておきました！\n".format(v) + WeightStore(this).line(Prefs(this).masterName).lines().first()
        maid.react()
        say.postDelayed({ if (!isFinishing) finish() }, 2200)
    }
}
