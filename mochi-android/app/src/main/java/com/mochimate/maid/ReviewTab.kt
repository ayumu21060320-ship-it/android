package com.mochimate.maid

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ふりかえり: 「リリに今週どうだったか聞く時間」。
 * ひらくと、リリが左上で今週の中から見てほしいものをすすめてくれて(大きいカード)、その下に全部のカード。
 * カードを選ぶと、リリがグラフを見せながら話してくれて、次のおすすめも出してくれる。
 * 数字はリリが言うことも含めて、本当の記録だけから作る(ない記録のことは言わない)。
 */
class HealthTab(a: Activity, private val lend: () -> Maid3DView? = { null }) : TabUi(a) {

    private val root = FrameLayout(a).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFFFFE3EA.toInt(), 0xFFFFF1E6.toInt(), 0xFFFFF7F2.toInt()))
    }
    val view: View = root

    /** 今見ているもの(null は、ひらいた時の画面) */
    private var showing: String? = null

    /** 1つの項目: 名前・ひと言の数字・リリのおすすめ度と、そのセリフ */
    private class Item(
        val key: String, val icon: Int, val color: Int, val label: String, val value: String?,
        val score: Int = 0, val pitch: String? = null, val reason: String? = null,
        val week: List<Float?>? = null, val talk: String? = null, val unit: String = "",
        val go: (() -> Unit)? = null, val direct: (() -> Unit)? = null,
        /** リリのひと言の感想(「ぐっすり」など)と、その時の顔(1 = にこにこ、-1 = 心配) */
        val feel: String? = null, val face: Int = 0,
        /** 「この話をリリとする」で、ホームでリリが話しはじめるひと言 */
        val opener: String? = null,
    ) {
        /** 記録がまだない(カードにしない) */
        val empty get() = direct == null && value == null
    }

    fun refresh() = draw()

    /** 戻るボタン: グラフを見ている時は、ひらいた時の画面へ */
    fun back(): Boolean {
        if (showing == null) return false
        showing = null; draw(); return true
    }

    /** 3D のリリの枠(作り直さない。外すと一瞬消えるので) */
    private val clip = FrameLayout(a).apply { clipChildren = true }

    private fun draw() {
        for (i in root.childCount - 1 downTo 0) if (root.getChildAt(i) !== clip) root.removeViewAt(i)
        val items = runCatching { items() }.getOrDefault(emptyList())
        val ranked = items.filter { it.score > 0 }.sortedByDescending { it.score }
        val cur = items.firstOrNull { it.key == showing }
        if (cur == null) showing = null

        val data = items.filter { it.direct == null && !it.empty }
        val rec = if (cur == null) ranked.firstOrNull { !it.empty } ?: data.firstOrNull() else null
        // 左上のリリ(上半身)。ほめる時はにこにこ、心配な時はおどろいた顔
        val face = (cur ?: rec?.takeIf { it.score > 0 })?.face ?: 0
        addLili(face, if (cur == null) 172 else 206)

        if (cur == null) {
            // おすすめのセリフは、本当におすすめする理由がある時だけ
            say(rec?.takeIf { it.score > 0 }?.pitch?.let { "$it\nどれから見ますか？" } ?: "今週のこと、どれから見ますか？")
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), 0, px(14), px(96)) }
            root.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = px(172) })
            rec?.let { col.addView(bigCard(it)) }
            val rest = items.filter { it !== rec && !it.empty }
            rest.chunked(2).forEach { pair ->
                val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEachIndexed { i, it -> row.addView(smallCard(it), LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) marginEnd = px(5) else marginStart = px(5) }) }
                if (pair.size == 1) row.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = px(5) })
                col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            }
            // まだ記録がないものは、カードにしないで1行で(さみしく並べない)
            items.filter { it.empty }.takeIf { it.isNotEmpty() }?.let { none ->
                col.addView(TextView(a).apply {
                    text = none.joinToString("・") { it.label } + "は、まだ今週の記録がありません。\nたまったら、ここでお話ししますね。"
                    textSize = 12.5f; setTextColor(sub); setLineSpacing(0f, 1.25f)
                    runCatching { typeface = a.resources.getFont(R.font.klee_one) }
                    setPadding(px(6), px(14), px(6), 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
        } else {
            say(cur.talk ?: "${cur.label}の記録ですよ。")
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), 0, px(14), px(96)); gravity = Gravity.END }
            root.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = px(206) })
            col.addView(chartCard(cur), LinearLayout.LayoutParams(-1, -2))
            cur.opener?.let { line ->
                col.addView(pill("💬 この話をリリとする", null, true) { (a as? MainActivity)?.talkAbout(line) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(18) })
            }
            ranked.firstOrNull { it.key != cur.key && it.direct == null }?.let { nx ->
                col.addView(pill("${nx.label}も見る", nx.reason, false) { showing = nx.key; draw() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(10) })
            }
            col.addView(pill("ほかのを見る", null, false) { showing = null; draw() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(10) })
        }
    }

    // ---------- 部品 ----------

    /** 左上のリリ。ホームの3Dのリリを連れてきて、上半身だけ見せる(下はカードの上で切る)。
     *  3D が使えない時は、今までどおりの絵 */
    private fun addLili(face: Int, topDp: Int) {
        val m = runCatching { lend() }.getOrNull()
        if (m == null) {
            root.removeView(clip)
            root.addView(liliView(face), FrameLayout.LayoutParams(px(200), px(330)).apply { marginStart = -px(40); topMargin = -px(6) })
            return
        }
        m.translationY = 0f
        // 3D は下の120dpぶん余分に描くので、その上の 316dp に髪から太ももまでが入る(顔は上 5%〜41%)。胸のあたりでカードが始まる
        val lp = FrameLayout.LayoutParams(px(230), px(436)).apply { marginStart = -px(48); topMargin = -px(16) }
        if (m.parent !== clip) { (m.parent as? ViewGroup)?.removeView(m); clip.addView(m, lp) } else m.layoutParams = lp
        m.setOnClickListener { m.react() }
        val clp = FrameLayout.LayoutParams(-1, px(topDp))
        if (clip.parent !== root) root.addView(clip, 0, clp) else clip.layoutParams = clp
        if (face != 0) m.post { m.react() }
    }

    private fun liliView(face: Int) = object : ImageView(a) {
        // 上半身が見えるように、横幅に合わせて上から
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val dr = drawable ?: return
            val sc = w * 1.0f / dr.intrinsicWidth
            imageMatrix = android.graphics.Matrix().apply { setScale(sc, sc) }
        }
    }.apply {
        setImageResource(when (face) { 1 -> R.drawable.lili_still_happy; -1 -> R.drawable.lili_still_surprised; else -> R.drawable.lili_still })
        scaleType = ImageView.ScaleType.MATRIX
    }

    private fun say(line: String) {
        root.addView(TextView(a).apply {
            text = line; textSize = 14.5f; setTextColor(ink)
            runCatching { typeface = a.resources.getFont(R.font.klee_one) }
            setLineSpacing(0f, 1.3f)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                val b = px(18).toFloat(); val s = px(4).toFloat()
                cornerRadii = floatArrayOf(b, b, b, b, s, s, b, b)
            }
            elevation = px(2).toFloat()
            setPadding(px(14), px(11), px(14), px(11))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { marginStart = px(140); marginEnd = px(14); topMargin = px(30) })
    }

    private fun box(stroke: Int, width: Int) = GradientDrawable().apply {
        setColor(0xF7FFFFFF.toInt()); cornerRadius = px(16).toFloat(); setStroke(px(width), stroke)
    }

    /** カードを押したら、すぐくわしい画面へ(リリのひと言と「この話をリリとする」もいっしょに持っていく) */
    private fun open(it: Item) {
        it.direct?.let { f -> f(); return }
        it.go?.let { g ->
            MochiActivity.pending = MochiActivity.ReviewNote(it.talk ?: "${it.label}の記録ですよ。", it.opener, it.face)
            g(); return
        }
        showing = it.key; draw()
    }

    /** おすすめの大きいカード(小さいグラフつき) */
    private fun bigCard(it: Item) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = box(a.getColor(R.color.accent), 2)
        elevation = px(3).toFloat()
        setPadding(px(14), px(12), px(14), px(12))
        setOnClickListener { _ -> open(it) }
        addView(icon(it, 26), LinearLayout.LayoutParams(px(30), px(30)))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(px(10), 0, 0, 0) }
        t.addView(text(it.label, 16f, ink, bold = true))
        it.feel?.let { f -> t.addView(text(f, 14f, a.getColor(R.color.accent), bold = true).apply { maxLines = 1 }) }
        it.value?.let { v -> t.addView(text(v, 13f, ink).apply { maxLines = 1 }) }
        addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        it.week?.takeIf { w -> it.key != "weight" && w.any { v -> v != null } }?.let { w ->
            addView(Bars(a, w, it.color, labels = false), LinearLayout.LayoutParams(px(70), px(36)).apply { marginEnd = px(10) })
        }
        if (it.score > 0) addView(text("おすすめ", 11f, Color.WHITE, bold = true).apply {
            background = GradientDrawable().apply { setColor(a.getColor(R.color.accent)); cornerRadius = px(12).toFloat() }
            setPadding(px(9), px(3), px(9), px(3)); maxLines = 1
        })
    }

    private fun smallCard(it: Item) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = box(0xFFF3D3DB.toInt(), 2)
        elevation = px(1).toFloat()
        setPadding(px(12), px(9), px(10), px(9))
        setOnClickListener { _ -> open(it) }
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(icon(it, 18), LinearLayout.LayoutParams(px(20), px(20)))
        r.addView(text(it.label, 14f, ink, bold = true).apply { setPadding(px(6), 0, 0, 0); maxLines = 1 })
        addView(r)
        it.feel?.let { f -> addView(text(f, 13f, a.getColor(R.color.accent), bold = true).apply { maxLines = 1; setPadding(0, px(3), 0, 0) }) }
        addView(text(it.value ?: " ", 12.5f, if (it.feel != null) ink else sub).apply { maxLines = 1; setPadding(0, px(1), 0, 0) })
    }

    private fun icon(it: Item, size: Int) = ImageView(a).apply {
        setImageResource(it.icon); setColorFilter(it.color)
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    /** えらんだ後: 今週のグラフ(日記は顔) */
    private fun chartCard(it: Item) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = px(18).toFloat() }
        elevation = px(3).toFloat()
        setPadding(px(14), px(12), px(14), px(12))
        val h = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        h.addView(icon(it, 20), LinearLayout.LayoutParams(px(22), px(22)))
        h.addView(text("今週の${it.label}", 15f, ink, bold = true).apply { setPadding(px(6), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        it.value?.let { v -> h.addView(text(v, 12f, sub).apply { maxLines = 1 }) }
        addView(h)
        if (it.key == "diary") addView(diaryFaces(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        else if (it.key == "weight" && it.week != null && it.week.count { v -> v != null } >= 2) addView(SparkView(a).apply { set(it.week.filterNotNull().map { v -> v.toDouble() }) }, LinearLayout.LayoutParams(-1, px(110)).apply { topMargin = px(10) })
        else if (it.week != null && it.week.any { v -> v != null }) addView(Bars(a, it.week, it.color, labels = true), LinearLayout.LayoutParams(-1, px(130)).apply { topMargin = px(10) })
        else addView(text("今週はまだ記録がありません", 13f, sub).apply { setPadding(0, px(14), 0, px(10)) })
        it.go?.let { g ->
            addView(text("くわしく見る ›", 13f, a.getColor(R.color.accent), bold = true).apply {
                gravity = Gravity.END; setPadding(0, px(8), 0, 0); setOnClickListener { g() }
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun pill(label: String, hint: String?, main: Boolean, go: () -> Unit) = TextView(a).apply {
        val acc = a.getColor(R.color.accent)
        val s = android.text.SpannableStringBuilder(label)
        hint?.let { h ->
            val st = s.length
            s.append("  ").append(h)
            s.setSpan(android.text.style.RelativeSizeSpan(0.78f), st, s.length, 0)
        }
        text = s; textSize = 14f; paint.isFakeBoldText = true
        setTextColor(if (main) Color.WHITE else ink)
        background = GradientDrawable().apply {
            cornerRadius = px(24).toFloat()
            if (main) setColor(acc) else { setColor(0xF7FFFFFF.toInt()); setStroke(px(2), 0xFFF3B9C7.toInt()) }
        }
        elevation = px(2).toFloat()
        setPadding(px(18), px(10), px(18), px(10))
        setOnClickListener { go() }
    }

    /** 今週の日記の顔(押すとその日の日記) */
    private fun diaryFaces(): View {
        val today = LocalDate.now()
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        val imgs = ArrayList<Pair<LocalDate, ImageView>>()
        for (i in 6 downTo 0) {
            val dt = today.minusDays(i.toLong())
            val cell = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            cell.addView(text("月火水木金土日"[dt.dayOfWeek.value - 1].toString(), 11f, if (dt == today) a.getColor(R.color.accent) else sub, bold = dt == today))
            val img = ImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFF6F0F2.toInt()) }
                clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
            cell.addView(img, LinearLayout.LayoutParams(px(36), px(36)).apply { topMargin = px(3) })
            imgs += dt to img
            cell.setOnClickListener { DiaryActivity.open(a, dt) }
            row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
        Thread {
            for ((dt, img) in imgs) {
                val m = Diary.saved(a, dt)?.second ?: runCatching { Diary.page(a, dt) }.getOrNull()?.let { p -> if (p.draft || p.stickers.isEmpty()) null else p.mood }
                if (m != null) a.runOnUiThread {
                    img.setImageResource(Diary.moodFace(m))
                    img.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Diary.moodColor(m)) }
                }
            }
        }.start()
        return row
    }

    // ---------- 中身(本当の記録から) ----------

    private fun items(): List<Item> {
        val prefs = Prefs(a)
        val today = LocalDate.now()
        val days = (6 downTo 0).map { today.minusDays(it.toLong()) } // 古い順に7日
        val out = ArrayList<Item>()
        fun dayName(d: LocalDate) = "月火水木金土日"[d.dayOfWeek.value - 1] + "曜"

        // 日記
        val diaries = days.count { runCatching { Diary.saved(a, it) }.getOrNull() != null }
        out += Item("diary", R.drawable.ic_ms_menu_book_fill, a.getColor(R.color.accent), "日記",
            if (diaries > 0) "今週 ${diaries}日分" else null,
            score = if (diaries > 0) 2 else 0, pitch = "今週の日記、いっしょに読みませんか？", reason = "今週 ${diaries}日分",
            talk = if (diaries > 0) "今週は${diaries}日分書きました。顔を押すと、その日の日記が読めますよ。" else "今週の日記はまだです。夜になったら書いておきますね。",
            feel = if (diaries > 0) "書けてます" else null, face = 1,
            opener = "今週の日記で、いちばん楽しかった日はいつでしたか？",
            go = { DiaryActivity.open(a, null) })

        // ねむり
        if (prefs.careRoutine) {
            val h = runCatching { Routine.history(a, 15) }.getOrDefault(emptyMap())
            val mins = days.map { h[it]?.sleepMinutes }
            val got = mins.filterNotNull()
            val avg = got.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
            val prev = (7..13).mapNotNull { h[today.minusDays(it.toLong())]?.sleepMinutes }.takeIf { it.size >= 3 }?.average()?.roundToInt()
            val best = days.zip(mins).filter { it.second != null }.maxByOrNull { it.second!! }
            val (score, pitch) = when {
                avg == null -> 0 to null
                avg < 6 * 60 -> 8 to "今週はちょっと寝不足ぎみかも…"
                prev != null && avg - prev >= 30 -> 6 to "先週より${FocusStore.hm(avg - prev)}長く眠れてたんですよ！"
                avg >= 7 * 60 -> 5 to "今週はよく眠れてたんですよ！"
                else -> 1 to null
            }
            out += Item("sleep", R.drawable.ic_ms_bedtime_fill, 0xFF2F4A7A.toInt(), "ねむり", avg?.let { "平均 " + FocusStore.hm(it) },
                score, pitch, reason = pitch?.let { if (avg != null && avg < 6 * 60) "寝不足ぎみかも" else "よく眠れてたので" },
                week = mins.map { it?.toFloat() },
                talk = if (avg == null) null else buildString {
                    append("今週は平均${FocusStore.hm(avg)}でした。")
                    best?.let { (d, m) -> append("\nいちばん長かったのは${dayName(d)}の${FocusStore.hm(m!!)}です。") }
                    if (avg < 6 * 60) append("\n今夜は少し早めに休みましょうね。")
                },
                feel = avg?.let { if (it < 6 * 60) "少なめかも" else if (it >= 7 * 60) "ぐっすり" else "まずまず" },
                face = avg?.let { if (it < 6 * 60) -1 else if (it >= 7 * 60) 1 else 0 } ?: 0,
                opener = avg?.let { if (it < 6 * 60) "最近ちょっと寝不足ぎみですよね。なにかあったんですか？" else if (it >= 7 * 60) "今週はよく眠れてましたね！なにかいいことありました？" else "最近、眠りはどうですか？" },
                go = { open(RoutineActivity::class.java) })
        }

        // ごはん
        if (prefs.careCalorie) {
            val st = CalorieStore(a)
            val z = java.time.ZoneId.systemDefault()
            val kcal = days.map { dt -> st.entries(java.util.Date.from(dt.atStartOfDay(z).toInstant())).sumOf { it.kcal }.takeIf { it > 0 } }
            val got = kcal.filterNotNull()
            val avg = got.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
            val low = avg != null && got.size >= 3 && avg < st.goal * 0.7
            out += Item("food", R.drawable.ic_ms_cookie_fill, 0xFFF47230.toInt(), "ごはん", avg?.let { "%,dkcal/日".format(it) },
                score = if (low) 6 else if (got.size >= 5) 2 else 0,
                pitch = if (low) "今週はごはんが少なめだったかも…" else "今週もごはんの記録がんばりましたね！",
                reason = if (low) "少なめだったので" else null,
                week = kcal.map { it?.toFloat() },
                talk = if (avg == null) null else "記録した${got.size}日の平均は${"%,d".format(avg)}kcalでした。目標の${(avg * 100.0 / st.goal).roundToInt()}%くらいです。" +
                    if (low) "\nもう少し食べても大丈夫ですよ。" else "",
                feel = avg?.let { val q = it.toDouble() / st.goal; if (low) "少なめかも" else if (q <= 1.15) "いい感じ" else "しっかりめ" },
                face = if (avg == null) 0 else if (low) -1 else if (avg <= st.goal * 1.15) 1 else 0,
                opener = if (low) "今週ごはんが少なめでしたけど、食欲ないですか？" else "今週食べたものの中で、おいしかったものありました？",
                go = { MonthLogActivity.open(a, MonthLogActivity.FOOD) })
        }

        // きもち
        if (prefs.careCondition) {
            val cs = ConditionStore(a)
            val v = days.map { cs.get(it).let { d -> d.mood ?: d.body } }
            val got = v.filterNotNull()
            val lowDays = days.zip(v).filter { it.second != null && it.second!! <= 2 }.map { it.first }
            out += Item("mood", R.drawable.ic_ms_favorite_fill, 0xFFF2B84B.toInt(), "きもち", if (got.isEmpty()) null else "今週 ${got.size}日",
                score = when { lowDays.size >= 2 -> 9; got.size >= 3 && got.average() >= 4 -> 4; else -> 0 },
                pitch = if (lowDays.size >= 2) "気分が低めの日がありましたね…" else "今週は元気な日が多かったですね！",
                reason = if (lowDays.size >= 2) "低い日があったので" else null,
                week = v.map { it?.toFloat() },
                talk = if (got.isEmpty()) null else "今週は${got.size}日記録してくれました。" +
                    if (lowDays.isNotEmpty()) "\n${lowDays.joinToString("・") { dayName(it) }}は低めでしたね。むりしないでくださいね。" else "\n低い日はありませんでした。よかったです♪",
                feel = if (got.isEmpty()) null else if (lowDays.size >= 2) "低い日も" else if (got.average() >= 4) "元気" else "おだやか",
                face = if (got.isEmpty()) 0 else if (lowDays.size >= 2) -1 else if (got.average() >= 4) 1 else 0,
                opener = if (lowDays.isNotEmpty()) "気分が低かった日のこと、よかったら話してくれませんか？" else "今週いちばんうれしかったこと、なんですか？",
                go = { MonthLogActivity.open(a, MonthLogActivity.MOOD) })
        }

        // 体重
        if (prefs.careWeight) {
            val ws = WeightStore(a)
            val all = ws.all()
            val last = all.lastOrNull()
            val wk = days.map { d -> all.lastOrNull { it.first == d }?.second?.toFloat() }
            val first = all.firstOrNull { !it.first.isBefore(days.first()) }
            val diff = if (last != null && first != null && first !== last) last.second - first.second else null
            out += Item("weight", R.drawable.ic_ms_monitor_weight_fill, 0xFF5B9BD5.toInt(), "体重", last?.let { "${it.second}kg" },
                week = wk, unit = "kg",
                talk = if (last == null) null else "いまは${last.second}kgです。" + when {
                    diff == null -> ""
                    abs(diff) < 0.3 -> "\n今週はほとんど変わりませんでした。"
                    diff < 0 -> "\n今週は${"%.1f".format(-diff)}kg減りました。"
                    else -> "\n今週は${"%.1f".format(diff)}kg増えました。"
                },
                feel = when { last == null -> null; diff == null -> "記録あり"; abs(diff) < 0.3 -> "かわらず"; diff < 0 -> "減ってます"; else -> "増えてます" },
                opener = "体重のこと、なにか気になってます？",
                go = { open(WeightActivity::class.java) })
        }

        // スマホ
        if (prefs.careScreenTime) {
            val ok = ScreenTime.granted(a)
            val m = if (!ok) days.map { null } else days.map { d -> runCatching { ScreenTime.on(a, d).sumOf { it.second } }.getOrDefault(0L).takeIf { it > 0 }?.let { (it / 60_000).toInt() } }
            val got = m.filterNotNull()
            val avg = got.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
            out += Item("screen", R.drawable.ic_ms_mobile_fill, 0xFFEC4647.toInt(), "スマホ", avg?.let { "平均 " + FocusStore.hm(it) },
                score = if (avg != null && avg >= 5 * 60) 3 else 0, pitch = "スマホの時間、ちょっと長めだったかも", reason = "長めだったので",
                week = m.map { it?.toFloat() },
                talk = avg?.let { "1日の平均は${FocusStore.hm(it)}でした。" },
                feel = avg?.let { if (it >= 5 * 60) "長めかも" else "ほどほど" },
                face = avg?.let { if (it >= 5 * 60) -1 else 1 } ?: 0,
                opener = "スマホでよく見てるもの、なんですか？",
                go = { open(ScreenTimeActivity::class.java) })
        }

        // 集中
        if (prefs.careFocus) {
            val fs = FocusStore(a)
            val m = days.map { fs.minutesOn(it).takeIf { v -> v > 0 } }
            val total = m.filterNotNull().sum()
            out += Item("focus", R.drawable.ic_ms_timer_fill, 0xFF008A17.toInt(), "集中", if (total > 0) "今週 " + FocusStore.hm(total) else null,
                score = if (total >= 120) 3 else 0, pitch = "今週は${FocusStore.hm(total)}も集中できましたね！", reason = "がんばってたので",
                week = m.map { it?.toFloat() },
                talk = if (total > 0) "今週は合わせて${FocusStore.hm(total)}集中しました。" else "今週はまだ集中タイマーを使っていません。",
                feel = if (total >= 120) "がんばった" else if (total > 0) "ちょっとずつ" else null,
                face = if (total >= 120) 1 else 0,
                opener = "集中してたのは、なんの作業ですか？",
                go = { open(FocusActivity::class.java) })
        }

        // 予定・設定(押すとそのまま開く)
        if (prefs.careSchedule) out += Item("schedule", R.drawable.ic_ms_calendar_month_fill, 0xFF00B894.toInt(), "予定表", null, direct = { open(ScheduleActivity::class.java) })
        if (prefs.careGarbage) out += Item("garbage", R.drawable.ic_ms_delete_fill, 0xFF8A8A8A.toInt(), "ゴミ出し日", null, direct = { open(GarbageActivity::class.java) })
        out += Item("body", R.drawable.ic_ms_edit_fill, 0xFF8A8A8A.toInt(), "からだの設定", "目標など", direct = { open(BodySettingsActivity::class.java) })
        return out
    }

    /** 7日分の棒グラフ(いちばん大きい日を濃く)。記録のない日は棒なし */
    private class Bars(c: Context, val v: List<Float?>, val color: Int, val labels: Boolean) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dn = c.resources.displayMetrics.density
        private val today = LocalDate.now()
        override fun onDraw(cv: Canvas) {
            val lh = if (labels) 16 * dn else 0f
            val n = v.size
            val gap = (if (labels) 9 else 3) * dn
            val w = (width - gap * (n - 1)) / n
            val mx = v.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1f
            val best = v.indices.filter { v[it] != null }.maxByOrNull { v[it]!! }
            val hh = height - lh
            v.forEachIndexed { i, x ->
                val left = i * (w + gap)
                if (x != null) {
                    val bh = (hh * (x / mx)).coerceAtLeast(3 * dn)
                    p.color = if (i == best) color else (color and 0xFFFFFF) or 0x66000000
                    cv.drawRoundRect(left, hh - bh, left + w, hh, 5 * dn, 5 * dn, p)
                } else {
                    p.color = 0xFFF1E9EC.toInt()
                    cv.drawRoundRect(left, hh - 3 * dn, left + w, hh, 2 * dn, 2 * dn, p)
                }
                if (labels) {
                    val d = today.minusDays((n - 1 - i).toLong())
                    p.color = 0xFF8A7F88.toInt(); p.textSize = 11 * dn; p.textAlign = Paint.Align.CENTER
                    cv.drawText("月火水木金土日"[d.dayOfWeek.value - 1].toString(), left + w / 2, height - 3 * dn, p)
                }
            }
        }
    }
}
