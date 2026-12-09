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
    private lateinit var maid: LiliFace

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

        // リリとひと言
        // リリはふりかえりと同じ大きさ(胸から上)で、パネルの上からのぞく。吹き出しはその右
        val head = FrameLayout(this)
        maid = LiliFace(this, chinAt = null)
        head.addView(maid, FrameLayout.LayoutParams(px(LiliFace.SIZE_W), px(LiliFace.SIZE_H), Gravity.BOTTOM or Gravity.START))
        say = TextView(this).apply {
            text = "いくら使いました？"
            textSize = 15f; setTextColor(getColor(R.color.ink))
            background = round(Color.WHITE, 16)
            setPadding(px(12), px(9), px(12), px(9))
        }
        head.addView(say, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { marginStart = px(142); marginEnd = px(14); bottomMargin = px(30) })
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(head, LinearLayout.LayoutParams(-1, px(LiliFace.SIZE_H)))
        // パネルは、リリの胸のあたりに少しかぶせる
        stack.addView(sheet, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -px(16) })
        root.addView(stack, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        undo = TextView(this).apply {
            text = "取り消す"; textSize = 13f; setTextColor(getColor(R.color.ink_sub)); gravity = Gravity.END
            setPadding(0, px(4), px(6), 0); visibility = View.GONE
        }
        sheet.addView(undo, LinearLayout.LayoutParams(-1, -2))

        // 現金で払った時: レシートを撮ると、リリが読んでつける
        val photoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10), 0, 0) }
        fun photoBtn(icon: Int, label: String, onClick: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = round(0xFFFDE8EE.toInt(), 18)
            setPadding(px(10), px(9), px(10), px(9))
            addView(ImageView(this@QuickMoneyActivity).apply { setImageResource(icon); setColorFilter(getColor(R.color.accent)) }, LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(6) })
            addView(TextView(this@QuickMoneyActivity).apply { text = label; textSize = 14f; setTextColor(getColor(R.color.accent)); paint.isFakeBoldText = true })
            setOnClickListener { onClick() }
        }
        photoRow.addView(photoBtn(R.drawable.ic_ms_photo_camera_fill, "レシートを撮る") { takePhoto() }, LinearLayout.LayoutParams(0, -2, 1f))
        photoRow.addView(photoBtn(R.drawable.ic_ms_photo_library_fill, "写真から") { pickPhoto() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(8) })
        sheet.addView(photoRow)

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

    // ---------- レシート ----------
    private val reqCamera = 7501
    private val reqPick = 7502

    private fun takePhoto() {
        val uri = PhotoProvider.uri(this)
        val i = android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            .addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri("", uri)
        runCatching { @Suppress("DEPRECATION") startActivityForResult(i, reqCamera) }
            .onFailure { say.text = "カメラが開けませんでした…「写真から」選んでもらえますか？" }
    }

    private fun pickPhoto() {
        @Suppress("DEPRECATION")
        startActivityForResult(android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(android.content.Intent.CATEGORY_OPENABLE), reqPick)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = when (requestCode) { reqCamera -> PhotoProvider.uri(this); reqPick -> data?.data; else -> null } ?: return
        say.text = "レシート、読んでますね…"
        maid.react()
        Receipt.readAndSave(this, uri) { saved, error ->
            if (isFinishing) return@readAndSave
            if (saved == null) { say.text = error; return@readAndSave }
            say.text = saved.message
            maid.react()
            // まちがっていた時のために、少しのあいだ「取り消す」を出す
            undo.visibility = View.VISIBLE
            undo.setOnClickListener {
                saved.undo(); say.text = "取り消しました！"; undo.visibility = View.GONE
            }
            say.postDelayed({ if (!isFinishing && undo.visibility == View.VISIBLE) finish() }, 6000)
        }
    }

    private lateinit var undo: TextView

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
