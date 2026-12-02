package com.mochimate.maid

import android.content.Context
import java.time.Instant
import java.time.ZoneId

/**
 * 外食の支払いから、食事記録もつける(手入力なし)。
 * よく知られたお店は、だいたいのカロリーで。知らないお店は、払った金額からざっくり見積もる(目安)。
 */
object AutoMeal {

    // お店の名前 → だいたいのカロリー(1食ぶんの目安)
    private val CHAINS = listOf(
        "マクドナルド|マック" to 750, "モスバーガー|モス" to 650, "ケンタッキー|KFC" to 700, "バーガーキング" to 850,
        "すき家|吉野家|松屋|なか卯" to 700, "サイゼリヤ" to 800, "ガスト|バーミヤン|ジョナサン" to 850, "デニーズ|ロイヤルホスト" to 850,
        "ココイチ|CoCo壱|カレーハウス" to 950, "丸亀製麺|はなまる" to 650, "日高屋|幸楽苑|一蘭|天下一品|ラーメン" to 850,
        "大戸屋|やよい軒" to 800, "スシロー|くら寿司|はま寿司|かっぱ寿司" to 750, "大阪王将|餃子の王将" to 900,
        "スターバックス|スタバ|ドトール|タリーズ|コメダ" to 350, "ミスタードーナツ|ミスド" to 400, "サブウェイ" to 500,
    )

    data class Added(val meal: Meal, val kcal: Int, val time: Long)

    /** お店の公式サイト(栄養成分を調べる時は、まずここだけを探す) */
    private val SITES = listOf(
        "大戸屋" to "ootoya.com", "マクドナルド|マック" to "mcdonalds.co.jp", "すき家" to "sukiya.jp", "吉野家" to "yoshinoya.com",
        "松屋" to "matsuyafoods.co.jp", "サイゼリヤ" to "saizeriya.co.jp", "ガスト|バーミヤン|ジョナサン" to "skylark.co.jp",
        "ココイチ|CoCo壱|カレーハウス" to "ichibanya.co.jp", "モスバーガー|モス" to "mos.jp", "ケンタッキー|KFC" to "kfc.co.jp",
        "スターバックス|スタバ" to "starbucks.co.jp",
    )

    fun siteOf(text: String): String? = SITES.firstOrNull { (re, _) -> Regex(re, RegexOption.IGNORE_CASE).containsMatchIn(text) }?.second

    /** 文の中によく知られたお店があれば、その名前と1食のだいたいのカロリー */
    fun chainIn(text: String): Pair<String, Int>? = CHAINS.firstNotNullOfOrNull { (re, kcal) ->
        Regex(re, RegexOption.IGNORE_CASE).find(text)?.let { it.value to kcal }
    }

    /** 外食の支払いなら食事もつけて、何をつけたかを返す(つけなかったら null) */
    fun fromPayment(c: Context, store: String?, amount: Int, category: String, paidAt: Long): Added? {
        val p = Prefs(c)
        if (!p.careCalorie) return null
        val name = store?.trim().orEmpty()
        val chain = CHAINS.firstOrNull { (re, _) -> Regex(re, RegexOption.IGNORE_CASE).containsMatchIn(name) }
        if (MoneyStore.normalizeCat(category) != "外食" && chain == null) return null
        val hour = Instant.ofEpochMilli(paidAt).atZone(ZoneId.systemDefault()).hour
        val meal = when (hour) { in 5..10 -> Meal.BREAKFAST; in 11..15 -> Meal.LUNCH; in 17..22 -> Meal.DINNER; else -> Meal.SNACK }
        // カフェは食事でない時もあるので、おやつ扱い
        val cafe = chain?.first?.contains("スタバ") == true || chain?.first?.contains("ミスド") == true
        val kcal = chain?.second ?: (amount * 0.7).toInt().coerceIn(350, 1100)
        val m = if (cafe) Meal.SNACK else meal
        val time = paidAt + 7 // お金の記録とずらす
        CalorieStore(c).add(FoodEntry("${name.ifBlank { "外食" }}（だいたい）", kcal, time, m))
        CareLog.add(c, "${name.ifBlank { "外食" }}の支払いから${m.label}をつけました（約${kcal}kcal）")
        return Added(m, kcal, time)
    }
}
