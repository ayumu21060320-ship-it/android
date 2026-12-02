package com.mochimate.maid

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_money)
        store = MoneyStore(this)
        prefs = Prefs(this)
        mochi = findViewById(R.id.mochi)
        say = findViewById(R.id.say)
        mochi.setOnClickListener { mochi.react(); say.text = store.line(prefs.masterName) }

        buildAskLili()
        // 月のレポートへ
        (findViewById<TextView>(R.id.breakdown).parent as? LinearLayout)?.addView(TextView(this).apply {
            text = "カレンダーと月のレポートを見る ›"; textSize = 15f; paint.isFakeBoldText = true
            setTextColor(getColor(R.color.accent)); gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.button_sub_bg)
            setOnClickListener { startActivity(android.content.Intent(this@MoneyActivity, MoneyReportActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, px(44)).apply { topMargin = px(12) })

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
        entries.sortedBy { it.time }.reversed().forEach { e ->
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
                text = (if (e.income) "【収入】" else "") + e.category + (if (e.memo.isNotBlank()) "・${e.memo}" else "") + (when (e.autoFrom) { null -> ""; MoneyStore.FIXED -> "（毎月）"; else -> "（自動）" })
                setTextColor(getColor(R.color.ink))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = (if (e.income) "+" else "") + MoneyStore.yen(e.amount)
                setTextColor(if (e.income) 0xFF1D9E75.toInt() else getColor(R.color.ink))
                textSize = 15f
            })
            row.addView(TextView(this).apply {
                text = "✕"
                setTextColor(getColor(R.color.ink_sub))
                textSize = 16f
                setPadding((14 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
                contentDescription = "この記録を消す"
                setOnClickListener {
                    store.removeByTime(e.time)
                    say.text = "${MoneyStore.yen(e.amount)}の記録を消しました。"
                    refresh()
                }
            })
            box.addView(row)
        }
    }

    // ---------- テンキーでかんたん入力 ----------
    // 金額を打って、分類ボタンを押したら記録(分類ボタン＝記録ボタン)。支出/収入・日付・メモも選べる

    private var digits = ""
    private var income = false
    private var dayOffset = 0 // 0=今日 1=昨日 …
    private var pickedDate: java.time.LocalDate? = null
    private lateinit var amountView: TextView
    private lateinit var memoView: EditText
    private lateinit var dateChip: TextView
    private lateinit var kindRow: LinearLayout
    private lateinit var catGrid: LinearLayout
    private var lastSaved: MoneyEntry? = null

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** 入力はリリに頼む: さっとつける画面(金額・分類・レシート)を開くボタンだけ */
    private fun buildAskLili() {
        val box = findViewById<LinearLayout>(R.id.quickEntry)
        box.removeAllViews()
        box.addView(TextView(this).apply {
            text = "リリにつけてもらう"
            textSize = 16f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.WHITE); paint.isFakeBoldText = true
            background = android.graphics.drawable.GradientDrawable().apply { setColor(getColor(R.color.accent)); cornerRadius = px(24).toFloat() }
            setOnClickListener { startActivity(android.content.Intent(this@MoneyActivity, QuickMoneyActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, px(52)))
        box.addView(TextView(this).apply {
            text = "金額とボタンだけでも、レシートの写真でもOK。チャットで「ランチ1200円」と送っても、つけておきます。"
            textSize = 12f; setTextColor(getColor(R.color.ink_sub)); setPadding(px(4), px(8), px(4), 0)
        })
    }

    private fun buildQuickEntry() {
        val box = findViewById<LinearLayout>(R.id.quickEntry)
        box.removeAllViews()

        // 上: 支出/収入 と 日付
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        kindRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(kindRow, LinearLayout.LayoutParams(0, -2, 1f))
        dateChip = TextView(this).apply {
            textSize = 14f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true
            setBackgroundResource(R.drawable.chip_bg); setPadding(px(12), px(6), px(12), px(6))
            setOnClickListener { pickDate() }
        }
        top.addView(dateChip)
        box.addView(top)

        // 金額の表示
        amountView = TextView(this).apply {
            textSize = 38f; gravity = Gravity.END; paint.isFakeBoldText = true
            setPadding(0, px(6), px(4), 0)
        }
        box.addView(amountView, LinearLayout.LayoutParams(-1, -2))
        memoView = EditText(this).apply { hint = "メモ（なくてもOK・例: ランチ）"; textSize = 14f; setSingleLine() }
        box.addView(memoView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })

        // テンキー
        val pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val keys = listOf(listOf("7", "8", "9"), listOf("4", "5", "6"), listOf("1", "2", "3"), listOf("00", "0", "⌫"))
        for (row in keys) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in row) {
                r.addView(TextView(this).apply {
                    text = k; textSize = 24f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.ink))
                    setBackgroundResource(R.drawable.option_bg)
                    setOnClickListener { key(k) }
                    if (k == "⌫") setOnLongClickListener { digits = ""; renderAmount(); true }
                }, LinearLayout.LayoutParams(0, px(48), 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            }
            pad.addView(r)
        }
        box.addView(pad, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })

        // 分類ボタン(押すと記録)
        box.addView(TextView(this).apply {
            text = "金額を打って、分類を押すと記録します"; textSize = 12f; setTextColor(getColor(R.color.ink_sub)); setPadding(0, px(8), 0, px(4))
        })
        catGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(catGrid)

        renderKind(); renderDate(); renderAmount(); renderCats()
        // メモ欄に最初からキーボードが出ないように
        box.isFocusableInTouchMode = true
        box.requestFocus()
    }

    private fun key(k: String) {
        digits = when (k) {
            "⌫" -> digits.dropLast(1)
            else -> (digits + k).trimStart('0').take(7)
        }
        renderAmount()
    }

    private fun renderAmount() {
        val v = digits.toIntOrNull() ?: 0
        amountView.text = (if (income) "+ " else "") + "¥" + java.text.NumberFormat.getNumberInstance(Locale.JAPAN).format(v)
        amountView.setTextColor(if (v == 0) getColor(R.color.ink_sub) else if (income) 0xFF1D9E75.toInt() else getColor(R.color.ink))
    }

    private fun renderKind() {
        kindRow.removeAllViews()
        for ((label, inc) in listOf("支出" to false, "収入" to true)) {
            kindRow.addView(TextView(this).apply {
                text = label; textSize = 14f; paint.isFakeBoldText = inc == income
                setTextColor(getColor(R.color.ink))
                setBackgroundResource(if (inc == income) R.drawable.chip_custom_bg else R.drawable.chip_bg)
                setPadding(px(16), px(6), px(16), px(6))
                setOnClickListener { income = inc; renderKind(); renderAmount(); renderCats() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(6) })
        }
    }

    private fun entryDate(): java.time.LocalDate = pickedDate ?: java.time.LocalDate.now().minusDays(dayOffset.toLong())

    private fun renderDate() {
        val d = entryDate()
        val today = java.time.LocalDate.now()
        dateChip.text = when (d) {
            today -> "今日 ▾"
            today.minusDays(1) -> "昨日 ▾"
            else -> "${d.monthValue}/${d.dayOfMonth}（${"日月火水木金土"[d.dayOfWeek.value % 7]}）▾"
        }
    }

    private fun pickDate() {
        val d = entryDate()
        android.app.DatePickerDialog(this, { _, y, m, day ->
            val picked = java.time.LocalDate.of(y, m + 1, day)
            pickedDate = if (picked.isAfter(java.time.LocalDate.now())) java.time.LocalDate.now() else picked
            dayOffset = 0
            renderDate()
        }, d.year, d.monthValue - 1, d.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
    }

    private fun renderCats() {
        catGrid.removeAllViews()
        val cats = if (income) MoneyStore.INCOME_CATS else MoneyStore.EXPENSE_CATS
        cats.chunked(5).forEach { row ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { c ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    setPadding(0, px(6), 0, px(6))
                    setBackgroundResource(R.drawable.option_bg)
                    setOnClickListener { save(c) }
                }
                cell.addView(android.widget.ImageView(this).apply {
                    setImageResource(c.icon); setColorFilter(c.color)
                }, LinearLayout.LayoutParams(px(26), px(26)))
                cell.addView(TextView(this).apply {
                    text = c.name; textSize = 11f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.ink)); maxLines = 1
                })
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            }
            repeat(5 - row.size) { r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            catGrid.addView(r)
        }
    }

    private fun save(c: MoneyCat) {
        val amount = digits.toIntOrNull() ?: 0
        if (amount <= 0) { say.text = "先に金額を入れてくださいね！"; mochi.react(); return }
        val d = entryDate()
        // 今日なら今の時刻、過去の日なら昼12時で記録
        val time = if (d == java.time.LocalDate.now()) System.currentTimeMillis()
        else d.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val e = MoneyEntry(amount, c.name, memoView.text.toString().trim(), time, null, income)
        store.add(e)
        lastSaved = e
        digits = ""; memoView.setText(""); pickedDate = null; dayOffset = 0
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(memoView.windowToken, 0)
        renderAmount(); renderDate()
        mochi.react()
        refresh()
        say.text = if (income) "${c.name}で${MoneyStore.yen(amount)}の収入、記録しました！やったー！"
        else "${c.name}で${MoneyStore.yen(amount)}、記録しました！\n" + store.line(prefs.masterName)
        // 取り消しもできるように
        android.widget.Toast.makeText(this, "記録しました（まちがえたら下の一覧の ✕ で消せます）", android.widget.Toast.LENGTH_SHORT).show()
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
                store.putFixed(MoneyStore.Fixed(old?.id ?: System.currentTimeMillis(), n, a, dd, "固定費・サブスク"))
                renderFixed()
                refresh()
                say.text = "「$n」は毎月${dd}日に${MoneyStore.yen(a)}、自動で記録しますね！"
            }
            .setNegativeButton("やめる", null)
            .show()
    }

}
