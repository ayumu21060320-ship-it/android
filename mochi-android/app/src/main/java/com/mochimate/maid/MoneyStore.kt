package com.mochimate.maid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 家計簿の1件 */
data class MoneyEntry(
    val amount: Int,
    val category: String,
    val memo: String,
    val time: Long,
    /** 通知から自動で記録したなら、そのアプリの名前 */
    val autoFrom: String?,
    /** 収入なら true(給料・お小遣いなど)。ふつうは支出 */
    val income: Boolean = false,
)

/** 分類(名前・アイコン・色)。支出と収入で別の一覧 */
data class MoneyCat(val name: String, val icon: Int, val color: Int, val income: Boolean = false)

/** 家計簿のデータ置き場。月ごとに記録して、スマホの中だけに保存する。 */
class MoneyStore(context: Context) {

    private val sp = context.getSharedPreferences("mochi_money", Context.MODE_PRIVATE)

    var monthlyBudget: Int
        get() = sp.getInt("budget", 50000)
        set(v) = sp.edit().putInt("budget", v).apply()

    private fun monthKey(time: Long = System.currentTimeMillis()) =
        SimpleDateFormat("yyyy-MM", Locale.US).format(Date(time))

    /** その月(time がふくまれる月)の記録。支出も収入もふくむ */
    fun monthEntries(time: Long = System.currentTimeMillis()): List<MoneyEntry> {
        val arr = runCatching { JSONArray(sp.getString("m_" + monthKey(time), "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            MoneyEntry(
                o.getInt("amount"), o.optString("cat", "その他"), o.optString("memo"),
                o.optLong("time"), o.optString("auto").ifEmpty { null }, o.optBoolean("inc", false),
            )
        }
    }

    /** ある月の記録(年・月で指定) */
    fun entriesOf(month: java.time.YearMonth): List<MoneyEntry> =
        monthEntries(month.atDay(1).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())

    /** 月のまとめ */
    data class MonthReport(
        val month: java.time.YearMonth,
        val expense: Int,
        val income: Int,
        val byCategory: List<Pair<String, Int>>,
        /** 払い方ごと: 通知のアプリ名 / 手入力 / 毎月の固定費 */
        val bySource: List<Pair<String, Int>>,
        val top: List<MoneyEntry>,
        val count: Int,
    ) {
        val balance get() = income - expense
    }

    fun report(month: java.time.YearMonth): MonthReport {
        val all = entriesOf(month)
        val ex = all.filter { !it.income }
        return MonthReport(
            month,
            ex.sumOf { it.amount },
            all.filter { it.income }.sumOf { it.amount },
            ex.groupBy { normalizeCat(it.category) }.map { (k, v) -> k to v.sumOf { it.amount } }.sortedByDescending { it.second },
            ex.groupBy { when (it.autoFrom) { null -> "手入力"; FIXED -> "毎月の固定費"; else -> it.autoFrom } }
                .map { (k, v) -> k to v.sumOf { it.amount } }.sortedByDescending { it.second },
            ex.sortedByDescending { it.amount }.take(5),
            ex.size,
        )
    }

    /** 今月の支出だけ */
    fun monthExpenses() = monthEntries().filter { !it.income }

    private fun save(list: List<MoneyEntry>, time: Long = System.currentTimeMillis()) {
        val arr = JSONArray()
        list.sortedBy { it.time }.forEach {
            arr.put(
                JSONObject().put("amount", it.amount).put("cat", it.category).put("memo", it.memo)
                    .put("time", it.time).put("auto", it.autoFrom ?: "").put("inc", it.income),
            )
        }
        sp.edit().putString("m_" + monthKey(time), arr.toString()).apply()
    }

    /** 記録する(過去の日付なら、その月に入る) */
    fun add(entry: MoneyEntry) = save(monthEntries(entry.time) + entry, entry.time)

    // ---------- 毎月の固定費 ----------

    /** 毎月の固定費(家賃・スマホ代・サブスクなど)。day 日になったら自動で家計簿に入る */
    data class Fixed(val id: Long, val name: String, val amount: Int, val day: Int, val category: String)

    fun fixedList(): List<Fixed> {
        val arr = runCatching { JSONArray(sp.getString("fixed", "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Fixed(o.getLong("id"), o.getString("name"), o.getInt("amount"), o.getInt("day"), o.optString("cat", "その他"))
        }.sortedBy { it.day }
    }

    private fun saveFixed(list: List<Fixed>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("amount", it.amount).put("day", it.day).put("cat", it.category)) }
        sp.edit().putString("fixed", arr.toString()).apply()
    }

    fun putFixed(f: Fixed) { saveFixed(fixedList().filter { it.id != f.id } + f); applyFixed() }
    fun removeFixed(id: Long) = saveFixed(fixedList().filter { it.id != id })

    /** 今月、もう日にちが来た固定費をまだ入れていなければ入れる。入れた件数を返す */
    fun applyFixed(today: java.time.LocalDate = java.time.LocalDate.now()): Int {
        val key = "fixed_done_" + monthKey()
        val done = sp.getStringSet(key, emptySet())!!.toMutableSet()
        var added = 0
        for (f in fixedList()) {
            if (f.id.toString() in done) continue
            val day = f.day.coerceAtMost(today.lengthOfMonth())
            if (today.dayOfMonth < day) continue
            val time = today.withDayOfMonth(day).atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            add(MoneyEntry(f.amount, normalizeCat(f.category), f.name, time, FIXED))
            done += f.id.toString()
            added++
        }
        if (added > 0) sp.edit().putStringSet(key, done).apply()
        return added
    }

    fun remove(index: Int) {
        val list = monthEntries().sortedBy { it.time }.toMutableList()
        if (index in list.indices) { list.removeAt(index); save(list) }
    }

    /** 記録した時刻で1件を探して、分類を変える(通知カード・チャットから)。そのお店の分類として覚える */
    fun setCategory(time: Long, category: String, learn: Boolean = true) {
        val list = monthEntries(time)
        list.firstOrNull { it.time == time }?.let { e -> if (learn && !e.income) learn(e.memo, category) }
        save(list.map { if (it.time == time) it.copy(category = category) else it }, time)
    }

    // ---------- お店ごとの分類を覚える(一度直したら、次からその分類でつける) ----------
    private fun storeKey(store: String?) = store?.replace(Regex("\\s"), "")?.take(16)?.takeIf { it.length >= 2 }
    fun learned(store: String?): String? = storeKey(store)?.let { sp.getString("learn_$it", null) }
    fun learn(store: String?, category: String?) {
        val k = storeKey(store) ?: return
        if (category == null) sp.edit().remove("learn_$k").apply() else sp.edit().putString("learn_$k", category).apply()
    }
    /** 覚えた分類があればそれ、なければお店の名前から推測 */
    fun guess(store: String?): String = learned(store) ?: guessCategory(store).let { g ->
        if (g == "その他" && store != null && AutoMeal.chainIn(store) != null) "外食" else g
    }

    /** 記録した時刻で1件を消す(通知カードの「取り消し」) */
    fun removeByTime(time: Long) {
        save(monthEntries(time).filter { it.time != time }, time)
    }

    /** 今月使ったお金(支出だけ) */
    fun monthTotal() = monthExpenses().sumOf { it.amount }

    /** 今月の収入 */
    fun monthIncome() = monthEntries().filter { it.income }.sumOf { it.amount }

    fun todayTotal(): Int {
        val c = Calendar.getInstance()
        val today = c.get(Calendar.DAY_OF_YEAR)
        return monthExpenses().filter {
            c.timeInMillis = it.time; c.get(Calendar.DAY_OF_YEAR) == today
        }.sumOf { it.amount }
    }

    fun byCategory(): List<Pair<String, Int>> =
        monthExpenses().groupBy { it.category }.map { (k, v) -> k to v.sumOf { it.amount } }.sortedByDescending { it.second }

    /** 同じ支払いの通知が2回来た時に、二重に記録しないためのチェック */
    fun isDuplicate(amount: Int, autoFrom: String, withinMs: Long = 3 * 60_000L): Boolean {
        val now = System.currentTimeMillis()
        return monthEntries().any { it.autoFrom == autoFrom && it.amount == amount && now - it.time < withinMs }
    }

    /** 月のまとめのひとこと(月はじめにリリが言う) */
    fun reportLine(name: String, r: MonthReport, prev: MonthReport?): String {
        if (r.count == 0) return "${r.month.monthValue}月は、家計簿の記録がありませんでした。今月はいっしょにつけてみましょう！"
        val top = r.byCategory.firstOrNull()
        val cmp = prev?.takeIf { it.expense > 0 }?.let {
            val d = r.expense - it.expense
            if (d > 0) "前の月より${yen(d)}多めでした。" else "前の月より${yen(-d)}少なくできました！"
        } ?: ""
        return "${name}、${r.month.monthValue}月のまとめです！使ったお金は${yen(r.expense)}。" +
            (top?.let { "いちばん多かったのは${it.first}（${yen(it.second)}）でした。" } ?: "") + cmp
    }

    fun line(name: String): String {
        val total = monthTotal()
        val left = monthlyBudget - total
        val c = Calendar.getInstance()
        val daysLeft = c.getActualMaximum(Calendar.DAY_OF_MONTH) - c.get(Calendar.DAY_OF_MONTH) + 1
        return when {
            total == 0 -> "今月はまだお金を使っていませんね。予算は${yen(monthlyBudget)}です、${name}！"
            left < 0 -> "今月は${yen(total)}で、予算を${yen(-left)}オーバーしてます…しばらく節約しましょうね。"
            left < monthlyBudget / 10 -> "今月は${yen(total)}使いました。残り${yen(left)}なので、ちょっと気をつけましょう！"
            else -> "今月は${yen(total)}使いました。あと${yen(left)}、1日${yen(left / daysLeft)}くらいなら大丈夫ですよ。"
        }
    }

    companion object {
        /** 支出の分類(入力画面のボタンの順) */
        // 色は「色覚のちがう人にも見分けやすい」8色から、分類ごとに決めた色(並び順で変えない)。
        // 9色目は作らない(見分けにくくなる)ので、サブスクと固定費はひとつにまとめている
        val EXPENSE_CATS = listOf(
            MoneyCat("食費", R.drawable.ic_ms_rice_bowl_fill, 0xFF00B894.toInt()),
            MoneyCat("外食", R.drawable.ic_ms_restaurant_fill, 0xFFF47230.toInt()),
            MoneyCat("日用品", R.drawable.ic_ms_shopping_basket_fill, 0xFF257DE0.toInt()),
            MoneyCat("交通", R.drawable.ic_ms_train_fill, 0xFF6A4CE2.toInt()),
            MoneyCat("趣味", R.drawable.ic_ms_sports_esports_fill, 0xFFEE7FAC.toInt()),
            MoneyCat("服・美容", R.drawable.ic_ms_checkroom_fill, 0xFFF2A600.toInt()),
            MoneyCat("交際", R.drawable.ic_ms_group_fill, 0xFF008A17.toInt()),
            MoneyCat("固定費・サブスク", R.drawable.ic_ms_subscriptions_fill, 0xFFEC4647.toInt()),
            MoneyCat("その他", R.drawable.ic_ms_more_horiz_fill, 0xFF9C9C9C.toInt()),
        )

        /** 収入の分類 */
        val INCOME_CATS = listOf(
            MoneyCat("給料", R.drawable.ic_ms_work_fill, 0xFF00B894.toInt(), true),
            MoneyCat("お小遣い", R.drawable.ic_ms_redeem_fill, 0xFFEE7FAC.toInt(), true),
            MoneyCat("臨時", R.drawable.ic_ms_savings_fill, 0xFFF2A600.toInt(), true),
            MoneyCat("副業", R.drawable.ic_ms_laptop_mac_fill, 0xFF257DE0.toInt(), true),
            MoneyCat("その他", R.drawable.ic_ms_more_horiz_fill, 0xFF9C9C9C.toInt(), true),
        )

        /** 前の分類名(固定費・サブスク)を、今の名前にそろえる */
        fun normalizeCat(name: String) = when (name) { "固定費", "サブスク" -> "固定費・サブスク"; else -> name }

        /** 払い方ごとの色(手入力・固定費は決まった色、アプリは名前から決める) */
        fun sourceColor(name: String): Int = when (name) {
            "手入力" -> 0xFF257DE0.toInt()
            FIXED -> 0xFFEC4647.toInt()
            else -> listOf(0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2)[Math.floorMod(name.hashCode(), 6)].toInt()
        }

        /** 支出の分類の名前(通知カードのチップなど) */
        val CATEGORIES = EXPENSE_CATS.map { it.name }

        fun cat(name: String, income: Boolean = false): MoneyCat =
            (if (income) INCOME_CATS else EXPENSE_CATS).firstOrNull { it.name == normalizeCat(name) }
                ?: MoneyCat(name, R.drawable.ic_ms_more_horiz_fill, 0xFF888780.toInt(), income)
        /** 固定費から自動で入れた記録の印(autoFrom) */
        const val FIXED = "毎月の固定費"

        fun yen(v: Int): String = NumberFormat.getNumberInstance(Locale.JAPAN).format(v) + "円"

        /** お店の名前から、だいたいの分類を当てる */
        fun guessCategory(store: String?): String {
            val s = store ?: return "その他"
            return when {
                Regex("マクド|モス|すき家|吉野家|松屋|スタバ|スターバックス|ドトール|タリーズ|ガスト|サイゼ|コメダ|ケンタ|KFC|丸亀|くら寿司|スシロー|はま寿司|ココイチ|餃子の王将").containsMatchIn(s) -> "外食"
                Regex("セブン|ファミ|ローソン|ミニストップ|デイリー|スーパー|イオン|西友|ライフ|まいばすけっと|業務|食").containsMatchIn(s) -> "食費"
                Regex("JR|駅|Suica|PASMO|ICOCA|メトロ|バス|タクシー|GO|ENEOS|出光|コスモ|ガソリン|交通").containsMatchIn(s) -> "交通"
                Regex("ドラッグ|マツキヨ|ウエルシア|スギ|ツルハ|サンドラッグ|ダイソー|セリア|キャンドゥ|ニトリ|無印|カインズ|コーナン|ホームセンター").containsMatchIn(s) -> "日用品"
                Regex("Netflix|ネットフリックス|Spotify|Amazon Prime|プライム|YouTube Premium|Disney|ディズニープラス|U-NEXT|Apple Music|サブスク").containsMatchIn(s) -> "固定費・サブスク"
                Regex("Steam|Nintendo|任天堂|PlayStation|Google Play|App Store|アニメイト|ゲーム|映画|TOHO|カラオケ|ブック|書店|タワレコ").containsMatchIn(s) -> "趣味"
                Regex("ユニクロ|GU|しまむら|ZARA|美容|ヘア|サロン|コスメ").containsMatchIn(s) -> "服・美容"
                else -> "その他"
            }
        }
    }
}
