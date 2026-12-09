package com.mochimate.maid

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * ごはんをさっとつける(下から出る小さい画面)。写真を撮るとリリがつけて、まちがっていたらその場で直せる。
 * 写真を撮らない時は「料理をさがして入れる」から、今までの検索で入れる。
 */
class QuickMealActivity : Activity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()
    private fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }
    private lateinit var say: TextView
    private lateinit var maid: LiliFace
    private lateinit var list: LinearLayout
    private var saved: List<FoodEntry> = emptyList()
    private val reqCamera = 7601
    private val reqPick = 7602

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            text = "なにを食べました？写真を撮ってくれれば、わたしがつけますね♪"
            textSize = 15f; setTextColor(getColor(R.color.ink)); background = round(Color.WHITE, 16)
            setPadding(px(12), px(9), px(12), px(9))
        }
        head.addView(say, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { marginStart = px(142); marginEnd = px(14); bottomMargin = px(30) })
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(head, LinearLayout.LayoutParams(-1, px(LiliFace.SIZE_H)))
        // パネルは、リリの胸のあたりに少しかぶせる
        stack.addView(sheet, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -px(16) })
        root.addView(stack, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(12), 0, 0) }
        fun btn(icon: Int, label: String, onClick: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = round(0xFFFDE8EE.toInt(), 18)
            setPadding(px(10), px(11), px(10), px(11))
            addView(ImageView(this@QuickMealActivity).apply { setImageResource(icon); setColorFilter(getColor(R.color.accent)) }, LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(6) })
            addView(TextView(this@QuickMealActivity).apply { text = label; textSize = 14f; setTextColor(getColor(R.color.accent)); paint.isFakeBoldText = true })
            setOnClickListener { onClick() }
        }
        row.addView(btn(R.drawable.ic_ms_photo_camera_fill, "写真を撮る") { takePhoto() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn(R.drawable.ic_ms_photo_library_fill, "写真から") { pickPhoto() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(8) })
        sheet.addView(row)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sheet.addView(list)

        sheet.addView(TextView(this).apply {
            text = "料理をさがして入れる ›"
            textSize = 14f; setTextColor(getColor(R.color.accent)); paint.isFakeBoldText = true; gravity = Gravity.CENTER
            setPadding(0, px(16), 0, px(4))
            setOnClickListener { startActivity(Intent(this@QuickMealActivity, FoodSearchActivity::class.java)); finish() }
        })
        setContentView(root)
    }

    private fun takePhoto() {
        val uri = PhotoProvider.uri(this)
        val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("", uri)
        runCatching { @Suppress("DEPRECATION") startActivityForResult(i, reqCamera) }
            .onFailure { say.text = "カメラが開けませんでした…「写真から」選んでもらえますか？" }
    }

    private fun pickPhoto() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), reqPick)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = when (requestCode) { reqCamera -> PhotoProvider.uri(this); reqPick -> data?.data; else -> null } ?: return
        say.text = "どれどれ…見てますね"
        maid.react()
        MealPhoto.readAndSave(this, uri) { entries, error ->
            if (isFinishing) return@readAndSave
            if (entries == null) { say.text = error; return@readAndSave }
            saved = saved + entries
            say.text = RecordSay.meal(entries.first().meal, entries.map { it.name }, entries.sumOf { it.kcal }, false) +
                (HomeCook.line(this, entries)?.let { "\n$it" } ?: "") + "\nちがったら、タップして直してくださいね"
            maid.react()
            renderList()
        }
    }

    /** つけたものの一覧。タップで名前とカロリーを直す、✕で消す */
    private fun renderList() {
        list.removeAllViews()
        if (saved.isEmpty()) return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = round(Color.WHITE, 16)
            setPadding(px(14), px(4), px(8), px(8))
        }
        saved.forEach { e ->
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, 0)
                setOnClickListener { edit(e) }
            }
            r.addView(TextView(this).apply { text = e.name; textSize = 15f; setTextColor(getColor(R.color.ink)) }, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(TextView(this).apply { text = "約${e.kcal}kcal"; textSize = 15f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true })
            r.addView(TextView(this).apply { text = "直す"; textSize = 13f; setTextColor(getColor(R.color.accent)); setPadding(px(12), px(4), px(6), px(4)) })
            r.addView(TextView(this).apply {
                text = "✕"; textSize = 14f; setTextColor(0xFFB9AEB5.toInt()); setPadding(px(6), px(4), px(6), px(4))
                setOnClickListener {
                    CalorieStore(this@QuickMealActivity).removeByTime(e.time)
                    saved = saved.filter { it.time != e.time }
                    say.text = "「${e.name}」は消しておきました！"
                    renderList()
                }
            })
            box.addView(r)
        }
        list.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
    }

    private fun edit(e: FoodEntry) {
        val name = EditText(this).apply { setText(e.name); hint = "料理の名前"; setSingleLine() }
        val kcal = EditText(this).apply { setText(e.kcal.toString()); hint = "カロリー"; inputType = InputType.TYPE_CLASS_NUMBER }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(20), px(8), px(20), 0)
            addView(name); addView(kcal)
            addView(TextView(this@QuickMealActivity).apply { text = "kcal（わからなければそのままでOK）"; textSize = 12f; setTextColor(getColor(R.color.ink_sub)) })
        }
        AlertDialog.Builder(this).setTitle("直す").setView(box)
            .setPositiveButton("直す") { _, _ ->
                val n = name.text.toString().trim().ifEmpty { e.name }
                val k = kcal.text.toString().toIntOrNull()?.takeIf { it in 0..5000 } ?: e.kcal
                // 名前を変えたら、栄養のくわしい数字はカロリーの比で合わせる
                val ratio = if (e.kcal > 0) k.toDouble() / e.kcal else 1.0
                val fixed = e.copy(name = n, kcal = k, p = e.p * ratio, f = e.f * ratio, c = e.c * ratio)
                CalorieStore(this).replace(e.time, fixed)
                saved = saved.map { if (it.time == e.time) fixed else it }
                say.text = "「$n」約${k}kcalに直しておきました！"
                maid.react()
                renderList()
            }
            .setNegativeButton("やめる", null).show()
    }
}
