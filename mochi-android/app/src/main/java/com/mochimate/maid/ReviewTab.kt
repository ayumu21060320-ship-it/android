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
class HealthTab(a: Activity, lend: () -> Maid3DView? = { null }) : LiliBoard(a, lend) {

    val view: View = root

    /** 今見ているもの(null は、ひらいた時の画面) */
    private var showing: String? = null

    fun refresh() = draw()

    /** 戻るボタン: グラフを見ている時は、ひらいた時の画面へ */
    fun back(): Boolean {
        if (showing == null) return false
        showing = null; draw(); return true
    }

    private fun draw() {
        clear()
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
            grid(col, rest)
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

    override fun onPick(it: BoardItem) { showing = it.key; draw() }

    /** えらんだ後: 今週のグラフ(日記は顔) */
    private fun chartCard(it: BoardItem) = LinearLayout(a).apply {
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
        else if (it.week != null && it.week.any { v -> v != null }) addView(WeekBars(a, it.week, it.color, labels = true), LinearLayout.LayoutParams(-1, px(130)).apply { topMargin = px(10) })
        else addView(text("今週はまだ記録がありません", 13f, sub).apply { setPadding(0, px(14), 0, px(10)) })
        it.go?.let { g ->
            addView(text("くわしく見る ›", 13f, a.getColor(R.color.accent), bold = true).apply {
                gravity = Gravity.END; setPadding(0, px(8), 0, 0); setOnClickListener { g() }
            }, LinearLayout.LayoutParams(-1, -2))
        }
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

    private fun items(): List<BoardItem> {
        val prefs = Prefs(a)
        val today = LocalDate.now()
        val days = (6 downTo 0).map { today.minusDays(it.toLong()) } // 古い順に7日
        val out = ArrayList<BoardItem>()
        fun dayName(d: LocalDate) = "月火水木金土日"[d.dayOfWeek.value - 1] + "曜"

        // 日記
        val diaries = days.count { runCatching { Diary.saved(a, it) }.getOrNull() != null }
        out += BoardItem("diary", R.drawable.ic_ms_menu_book_fill, a.getColor(R.color.accent), "日記",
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
            out += BoardItem("sleep", R.drawable.ic_ms_bedtime_fill, 0xFF2F4A7A.toInt(), "ねむり", avg?.let { "平均 " + FocusStore.hm(it) },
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
            out += BoardItem("food", R.drawable.ic_ms_cookie_fill, 0xFFF47230.toInt(), "ごはん", avg?.let { "%,dkcal/日".format(it) },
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
            out += BoardItem("mood", R.drawable.ic_ms_favorite_fill, 0xFFF2B84B.toInt(), "きもち", if (got.isEmpty()) null else "今週 ${got.size}日",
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
            out += BoardItem("weight", R.drawable.ic_ms_monitor_weight_fill, 0xFF5B9BD5.toInt(), "体重", last?.let { "${it.second}kg" },
                week = wk, unit = "kg", noBars = true,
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
            out += BoardItem("screen", R.drawable.ic_ms_mobile_fill, 0xFFEC4647.toInt(), "スマホ", avg?.let { "平均 " + FocusStore.hm(it) },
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
            out += BoardItem("focus", R.drawable.ic_ms_timer_fill, 0xFF008A17.toInt(), "集中", if (total > 0) "今週 " + FocusStore.hm(total) else null,
                score = if (total >= 120) 3 else 0, pitch = "今週は${FocusStore.hm(total)}も集中できましたね！", reason = "がんばってたので",
                week = m.map { it?.toFloat() },
                talk = if (total > 0) "今週は合わせて${FocusStore.hm(total)}集中しました。" else "今週はまだ集中タイマーを使っていません。",
                feel = if (total >= 120) "がんばった" else if (total > 0) "ちょっとずつ" else null,
                face = if (total >= 120) 1 else 0,
                opener = "集中してたのは、なんの作業ですか？",
                go = { open(FocusActivity::class.java) })
        }

        // 予定・設定(押すとそのまま開く)
        if (prefs.careSchedule) out += BoardItem("schedule", R.drawable.ic_ms_calendar_month_fill, 0xFF00B894.toInt(), "予定表", null, direct = { open(ScheduleActivity::class.java) })
        if (prefs.careGarbage) out += BoardItem("garbage", R.drawable.ic_ms_delete_fill, 0xFF8A8A8A.toInt(), "ゴミ出し日", null, direct = { open(GarbageActivity::class.java) })
        out += BoardItem("body", R.drawable.ic_ms_edit_fill, 0xFF8A8A8A.toInt(), "からだの設定", "目標など", direct = { open(BodySettingsActivity::class.java) })
        return out
    }
}
