package com.mochimate.maid

import android.content.Context
import org.json.JSONObject

/**
 * 市販品の値段の目安を調べる(家計簿に「目安」でつけるため)。
 * ご主人様が教えてくれた値段(いつも買う値段)があれば、それを先に使う。調べた値段は覚えておく。
 */
object PriceLookup {

    data class Price(val yen: Int, val taught: Boolean)

    private fun sp(c: Context) = c.getSharedPreferences("mochi_price", Context.MODE_PRIVATE)
    private fun key(item: String) = item.replace(Regex("\\s|（.*?）|\\(.*?\\)"), "").take(24)

    /** ご主人様が教えてくれた値段を覚える */
    fun teach(c: Context, item: String, yen: Int) {
        val k = key(item)
        if (k.length >= 2 && yen > 0) sp(c).edit().putInt("taught_$k", yen).apply()
    }

    fun find(c: Context, item: String, store: String?): Price? {
        val k = key(item)
        if (k.length < 2) return null
        sp(c).all.entries.filter { it.key.startsWith("taught_") && k.contains(it.key.removePrefix("taught_")) }
            .maxByOrNull { it.key.length }?.let { return Price(it.value as Int, true) }
        sp(c).getInt("found_$k", 0).takeIf { it > 0 }?.let { return Price(it, false) }
        if (Prefs(c).aiKey.isNullOrBlank()) return null
        return runCatching {
            val prompt = "「$item」" + (store?.let { "（$it で買ったもの）" } ?: "") + "の、ふつうのお店での値段の目安（税込・1個あたり）をネットで調べてください。\n" +
                "調べたあと、次の形の JSON だけを最後に出力してください（説明や ``` はつけない）。\n" +
                "{\"found\": 値段がページに書いてあるのを見つけたら true, \"yen\": 整数}\n" +
                "見つからない時は {\"found\": false}。値段を作らない。"
            val r = LiliBrain.ask(c, "あなたは商品の値段を調べる係です。", null, listOf(true to prompt), 800L, webSearch = true)
            val o = JSONObject(r.text.substring(r.text.indexOf('{'), r.text.lastIndexOf('}') + 1))
            if (!o.optBoolean("found", false)) return@runCatching null
            val yen = o.optInt("yen", 0).takeIf { it in 1..100_000 } ?: return@runCatching null
            sp(c).edit().putInt("found_$k", yen).apply()
            Price(yen, false)
        }.getOrNull()
    }
}
