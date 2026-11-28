package com.mochimate.maid

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 家計簿の画面 */
class MoneyActivity : MochiActivity() {

    private lateinit var store: MoneyStore
    private lateinit var prefs: Prefs
    private lateinit var mochi: MochiView
    private lateinit var say: TextView
    private var category = MoneyStore.CATEGORIES.first()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_money)
        store = MoneyStore(this)
        prefs = Prefs(this)
        mochi = findViewById(R.id.mochi)
        say = findViewById(R.id.say)
        mochi.setOnClickListener { mochi.react(); say.text = store.line(prefs.masterName) }

        renderCategories()

        val amount = findViewById<EditText>(R.id.amount)
        val memo = findViewById<EditText>(R.id.memo)
        findViewById<Button>(R.id.add).setOnClickListener {
            val a = amount.text.toString().toIntOrNull()
            if (a == null || a <= 0) {
                say.text = "金額を入れてくださいね！"
                amount.requestFocus()
                return@setOnClickListener
            }
            val m = memo.text.toString().trim()
            store.add(MoneyEntry(a, category, m, System.currentTimeMillis(), null))
            amount.setText(""); memo.setText("")
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(amount.windowToken, 0)
            mochi.react()
            refresh()
            say.text = "${category}で${MoneyStore.yen(a)}、記録しました！\n" + store.line(prefs.masterName)
        }

        findViewById<EditText>(R.id.budget).apply {
            setText(store.monthlyBudget.toString())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    s?.toString()?.toIntOrNull()?.takeIf { it > 0 }?.let { store.monthlyBudget = it; refreshSummary() }
                }
            })
        }

        refresh()
        say.text = store.line(prefs.masterName)
    }

    override fun onResume() {
        super.onResume()
        store.applyFixed()
        renderFixed()
        refresh() // 通知から自動で記録されたものを反映
    }

    private fun renderCategories() {
        val box = findViewById<FlowLayout>(R.id.categories)
        box.removeAllViews()
        val d = resources.displayMetrics.density
        for (c in MoneyStore.CATEGORIES) {
            box.addView(TextView(this).apply {
                text = c
                textSize = 14f
                setTextColor(getColor(R.color.ink))
                setBackgroundResource(if (c == category) R.drawable.chip_custom_bg else R.drawable.chip_bg)
                setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
                setOnClickListener { category = c; renderCategories() }
            })
        }
    }

    private fun refresh() {
        refreshSummary()
        renderEntries()
    }

    private fun refreshSummary() {
        val total = store.monthTotal()
        val budget = store.monthlyBudget
        val month = Calendar.getInstance().get(Calendar.MONTH) + 1
        findViewById<TextView>(R.id.monthLabel).text = "${month}月に使ったお金（今日 ${MoneyStore.yen(store.todayTotal())}）"
        findViewById<TextView>(R.id.total).text = "${MoneyStore.yen(total)} / ${MoneyStore.yen(budget)}"
        findViewById<ProgressBar>(R.id.progress).progress = if (budget > 0) (total.toLong() * 1000 / budget).toInt().coerceIn(0, 1000) else 0
        val left = budget - total
        findViewById<TextView>(R.id.left).text = if (left >= 0) "残り ${MoneyStore.yen(left)}" else "${MoneyStore.yen(-left)} オーバー"
        findViewById<TextView>(R.id.breakdown).text =
            store.byCategory().joinToString("\n") { (c, v) -> "・$c  ${MoneyStore.yen(v)}" }
    }

    private fun renderEntries() {
        val box = findViewById<LinearLayout>(R.id.entries)
        box.removeAllViews()
        val d = resources.displayMetrics.density
        val entries = store.monthEntries()
        if (entries.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "まだ何も記録されていません"
                setTextColor(getColor(R.color.ink_sub))
                textSize = 14f
                setPadding(0, (8 * d).toInt(), 0, 0)
            })
            return
        }
        val fmt = SimpleDateFormat("M/d H:mm", Locale.JAPAN)
        // 新しいものを上に
        entries.withIndex().reversed().forEach { (i, e) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
            }
            row.addView(TextView(this).apply {
                text = fmt.format(Date(e.time))
                setTextColor(getColor(R.color.ink_sub))
                textSize = 12f
                minWidth = (70 * d).toInt()
            })
            row.addView(TextView(this).apply {
                text = e.category + (if (e.memo.isNotBlank()) "・${e.memo}" else "") + (when (e.autoFrom) { null -> ""; MoneyStore.FIXED -> "（毎月）"; else -> "（自動）" })
                setTextColor(getColor(R.color.ink))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = MoneyStore.yen(e.amount)
                setTextColor(getColor(R.color.ink))
                textSize = 15f
            })
            row.addView(TextView(this).apply {
                text = "✕"
                setTextColor(getColor(R.color.ink_sub))
                textSize = 16f
                setPadding((14 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
                contentDescription = "この記録を消す"
                setOnClickListener {
                    store.remove(i)
                    say.text = "${MoneyStore.yen(e.amount)}の記録を消しました。"
                    refresh()
                }
            })
            box.addView(row)
        }
    }

    // ---------- 毎月の固定費 ----------

    private fun renderFixed() {
        val box = findViewById<LinearLayout>(R.id.fixedCard)
        box.removeAllViews()
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        box.addView(TextView(this).apply {
            text = "毎月の固定費"; textSize = 16f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true
        })
        box.addView(TextView(this).apply {
            text = "家賃・スマホ代・サブスクなど。その日になったら自動で家計簿に入ります（長押しで削除）"
            textSize = 13f; setTextColor(getColor(R.color.ink_sub)); setPadding(0, px(2), 0, px(6))
        })
        val list = store.fixedList()
        list.forEach { f ->
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, px(8), 0, px(8))
                addView(TextView(this@MoneyActivity).apply {
                    text = "毎月${f.day}日"; textSize = 14f; setTextColor(getColor(R.color.ink_sub))
                }, LinearLayout.LayoutParams(px(76), -2))
                addView(TextView(this@MoneyActivity).apply {
                    text = f.name; textSize = 15f; setTextColor(getColor(R.color.ink))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(this@MoneyActivity).apply {
                    text = MoneyStore.yen(f.amount); textSize = 16f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true
                })
                setOnClickListener { editFixed(f) }
                setOnLongClickListener {
                    android.app.AlertDialog.Builder(this@MoneyActivity)
                        .setMessage("「${f.name}」を固定費から外しますか？（今までの記録は残ります）")
                        .setPositiveButton("外す") { _, _ -> store.removeFixed(f.id); renderFixed() }
                        .setNegativeButton("やめる", null).show()
                    true
                }
            })
        }
        if (list.isNotEmpty()) box.addView(TextView(this).apply {
            text = "合計 ${MoneyStore.yen(list.sumOf { it.amount })} / 月"
            textSize = 14f; setTextColor(getColor(R.color.ink)); gravity = android.view.Gravity.END; setPadding(0, px(4), 0, 0)
        })
        box.addView(Button(this).apply {
            text = "＋ 固定費を追加"
            setTextColor(getColor(R.color.accent))
            setBackgroundResource(R.drawable.button_sub_bg)
            setOnClickListener { editFixed(null) }
        }, LinearLayout.LayoutParams(-1, px(46)).apply { topMargin = px(10) })
    }

    private fun editFixed(old: MoneyStore.Fixed?) {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(8), px(20), 0) }
        val name = EditText(this).apply { hint = "名前（例: 家賃、スマホ代）"; setText(old?.name ?: "") }
        val amount = EditText(this).apply { hint = "金額（円）"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(old?.amount?.toString() ?: "") }
        val day = EditText(this).apply { hint = "毎月何日？（1〜31）"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(old?.day?.toString() ?: "") }
        col.addView(name)
        col.addView(amount, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        col.addView(day, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        android.app.AlertDialog.Builder(this)
            .setTitle(if (old == null) "固定費を追加" else "固定費を直す")
            .setView(col)
            .setPositiveButton("保存") { _, _ ->
                val n = name.text.toString().trim()
                val a = amount.text.toString().toIntOrNull()
                val dd = day.text.toString().toIntOrNull()
                if (n.isEmpty() || a == null || a <= 0 || dd == null || dd !in 1..31) {
                    say.text = "名前・金額・日にち(1〜31)を入れてくださいね！"
                    return@setPositiveButton
                }
                store.putFixed(MoneyStore.Fixed(old?.id ?: System.currentTimeMillis(), n, a, dd, "固定費"))
                renderFixed()
                refresh()
                say.text = "「$n」は毎月${dd}日に${MoneyStore.yen(a)}、自動で記録しますね！"
            }
            .setNegativeButton("やめる", null)
            .show()
    }

}
