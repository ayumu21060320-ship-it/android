package com.mochimate.maid

/**
 * 記録をつけた時のリリのひと言。記録係の報告ではなく、メイドの言葉で。
 * 数字は見せる(ちゃんと見ているメイドなので)。目安の数字は「だいたい」、パッケージの値はそう言う。
 */
object RecordSay {

    /** 食べた物の名前(多い時は「〇〇など」) */
    private fun names(list: List<String>): String {
        val n = list.map { it.substringBefore("（").trim() }.filter { it.isNotEmpty() }.distinct()
        return if (n.size > 3) n.take(2).joinToString("と") + "など" else n.joinToString("と")
    }

    /** 例: 「カレー、おいしそう！だいたい520kcalで夜ごはんにつけておきました♪」 day = 「昨日の」など(今日なら "") */
    fun meal(meal: Meal, items: List<String>, kcal: Int, official: Boolean, day: String = ""): String {
        val react = when (meal) {
            Meal.SNACK -> "おやつですね♪"
            Meal.BREAKFAST -> if (day.isEmpty()) "朝からえらいです！" else "おいしそう！"
            else -> "おいしそう！"
        }
        val num = if (official) "パッケージの表示どおり${kcal}kcal" else "だいたい${kcal}kcal"
        return "${names(items)}、$react${num}で${day}${meal.label}につけておきました♪"
    }

    /** 例: 「780円、食費で家計簿につけておきました♪」 day = 「昨日の分として」など */
    fun money(yen: Int, cat: String, day: String = ""): String =
        "${MoneyStore.yen(yen)}、${cat}で${day}家計簿につけておきました♪"
}
