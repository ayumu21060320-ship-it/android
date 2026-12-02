package com.mochimate.maid

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.NumberFormat
import java.util.Locale

/**
 * 家計簿をさっとつける(下から出る小さい画面)。金額を打って、分類を押すだけ。
 * つけたらリリがひと言返して、少ししたら自分で閉じる。メモや日付を変えたい時は家計簿の画面で。
 */
class QuickMoneyActivity : Activity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()
    private var digits = ""
    private lateinit var amount: TextView
    private lateinit var say: TextView
    private lateinit var maid: MochiView

    private fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setOnClickListener { finish() } }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(getColor(R.color.bg))
                cornerRadii = floatArrayOf(px(26).toFloat(), px(26).toFloat(), px(26).toFloat(), px(26).toFloat(), 0f, 0f, 0f, 0f)
            }
            setPadding(px(16), px(14), px(16), px(20))
            isClickable = true // 中をタップしても閉じない
        }
        root.addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // リリとひと言
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        maid = MochiView(this)
        head.addView(maid, LinearLayout.LayoutParams(px(54), px(68)))
        say = TextView(this).apply {
            text = "いくら使いました？"
            textSize = 15f; setTextColor(getColor(R.color.ink))
            background = round(Color.WHITE, 16)
            setPadding(px(12), px(9), px(12), px(9))
        }
        head.addView(say, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(8) })
        sheet.addView(head)

        // 金額
        amount = TextView(this).apply { textSize = 40f; gravity = Gravity.END; paint.isFakeBoldText = true; setPadding(0, px(6), px(6), 0) }
        sheet.addView(amount)

        // テンキー(やわらかいまるい形)
        for (row in listOf(listOf("7", "8", "9"), listOf("4", "5", "6"), listOf("1", "2", "3"), listOf("00", "0", "⌫"))) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in row) r.addView(TextView(this).apply {
                text = k; textSize = 22f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.ink))
                background = round(Color.WHITE, 14)
                setOnClickListener { key(k) }
                if (k == "⌫") setOnLongClickListener { digits = ""; render(); true }
            }, LinearLayout.LayoutParams(0, px(50), 1f).apply { setMargins(px(4), px(4), px(4), px(4)) })
            sheet.addView(r)
        }

        // 分類(押すとつける)
        sheet.addView(TextView(this).apply {
            text = "分類を押すと、リリがつけておきます"
            textSize = 12f; setTextColor(getColor(R.color.ink_sub)); setPadding(px(4), px(10), 0, px(2))
        })
        MoneyStore.EXPENSE_CATS.chunked(5).forEach { row ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { c ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, px(6), 0, px(4))
                    setOnClickListener { save(c) }
                }
                cell.addView(FrameLayout(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor((c.color and 0x00FFFFFF) or 0x2E000000) }
                    addView(ImageView(this@QuickMoneyActivity).apply { setImageResource(c.icon); setColorFilter(c.color) },
                        FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER))
                }, LinearLayout.LayoutParams(px(42), px(42)))
                cell.addView(TextView(this).apply {
                    text = if (c.name.length > 5) c.name.replace("・", "・\n") else c.name; textSize = 11f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.ink)); maxLines = 2
                    setPadding(0, px(4), 0, 0)
                })
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(5 - row.size) { r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            sheet.addView(r)
        }
        setContentView(root)
        render()
    }

    private fun key(k: String) {
        digits = if (k == "⌫") digits.dropLast(1) else (digits + k).trimStart('0').take(7)
        render()
    }

    private fun render() {
        val v = digits.toIntOrNull() ?: 0
        amount.text = "¥" + NumberFormat.getNumberInstance(Locale.JAPAN).format(v)
        amount.setTextColor(if (v == 0) getColor(R.color.ink_sub) else getColor(R.color.ink))
    }

    private fun save(c: MoneyCat) {
        val v = digits.toIntOrNull() ?: 0
        if (v <= 0) { say.text = "先に金額を打ってくださいね！"; maid.react(); return }
        val store = MoneyStore(this)
        store.add(MoneyEntry(v, c.name, "", System.currentTimeMillis(), null))
        CareLog.add(this, "${MoneyStore.yen(v)}（${c.name}）を家計簿につけました")
        val today = java.time.LocalDate.now()
        val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
        val left = store.monthlyBudget - store.monthTotal()
        say.text = "つけておきました！ ${MoneyStore.yen(v)}・${c.name}\n" +
            if (left >= 0) "今月はあと1日${MoneyStore.yen(left / daysLeft)}までですよ♪" else "今月はちょっと予算オーバーです…いっしょに気をつけましょ！"
        maid.react()
        digits = ""; render()
        say.postDelayed({ if (!isFinishing) finish() }, 2200)
    }
}
