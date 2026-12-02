package com.mochimate.maid

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * ごはんの写真を AI に見てもらって、食事記録につける。カロリーは「だいたいの目安」。
 * まちがえた時はご主人様が直せるように、つけたものの一覧を返す。
 */
object MealPhoto {

    data class Item(val name: String, val kcal: Int, val p: Double, val f: Double, val c: Double)

    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val PROMPT = """
この写真は食べもの・飲みものですか？そうなら、写っている料理を読み取って、次の形の JSON だけを出力してください（説明や ``` はつけない）。
{"food": true, "items": [{"name": "料理の名前（日本語で短く）", "kcal": だいたいのカロリー（整数）, "p": たんぱく質g, "f": 脂質g, "c": 炭水化物g}]}
- 料理ごとに分ける（例：ラーメンと餃子なら2つ）。
- 量は写真の見た目から考える。油・調味料・ソースのカロリーも入れて、少なめに見積もらないようにする。
- 食べものではない写真の時は {"food": false} だけを出力。
""".trimIndent()

    fun parse(text: String): List<Item>? = runCatching {
        val o = JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))
        if (!o.optBoolean("food", false)) return null
        val arr = o.optJSONArray("items") ?: return null
        (0 until arr.length()).mapNotNull { i ->
            val x = arr.getJSONObject(i)
            val name = x.optString("name").take(20).ifBlank { return@mapNotNull null }
            val kcal = x.optInt("kcal", 0).takeIf { it in 1..5000 } ?: return@mapNotNull null
            Item(name, kcal, x.optDouble("p", 0.0), x.optDouble("f", 0.0), x.optDouble("c", 0.0))
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** つけて、つけた記録(時刻で直せる)を返す */
    fun save(c: Context, items: List<Item>, meal: Meal = Meal.now()): List<FoodEntry> {
        val store = CalorieStore(c)
        val base = System.currentTimeMillis()
        val saved = items.mapIndexed { i, it -> FoodEntry(it.name, it.kcal, base + i, meal, 0.0, it.p, it.f, it.c) }
        saved.forEach { store.add(it) }
        if (!Prefs(c).careCalorie) Prefs(c).careCalorie = true
        CareLog.add(c, "ごはんの写真から${meal.label}をつけました（約${saved.sumOf { it.kcal }}kcal）")
        return saved
    }

    /** 写真を読んでつける。結果はメインスレッドで(失敗した時はリリのひと言) */
    fun readAndSave(c: Context, uri: Uri, done: (List<FoodEntry>?, String?) -> Unit) {
        val app = c.applicationContext
        if (Prefs(app).aiKey.isNullOrBlank()) { done(null, "写真を見るには、AIの設定がいるんです…設定の「会話と声」でキーを入れてくださいね。"); return }
        io.execute {
            val jpeg = Receipt.loadJpeg(app, uri)
            val result: Pair<List<FoodEntry>?, String?> = if (jpeg == null) null to "写真がうまく開けませんでした…もう一回撮ってもらえますか？" else try {
                val res = LiliBrain.ask(app, "あなたは料理の写真からカロリーを見積もる係です。", null, listOf(true to PROMPT), 700L,
                    imageJpegB64 = Base64.encodeToString(jpeg, Base64.NO_WRAP))
                val items = if (res.refused) null else parse(res.text)
                if (items == null) null to "うーん、なんの料理かわかりませんでした…もう少し近くから撮ってみてください。"
                else save(app, items) to null
            } catch (e: LiliBrain.AiError) {
                null to if (e.kind == LiliBrain.AiError.Kind.NET) "電波が届いてないみたいです…あとでもう一回撮ってくださいね。" else "ごめんなさい、写真を読めませんでした…"
            } catch (e: Exception) { null to "ごめんなさい、写真を読めませんでした…" }
            runCatching { PhotoProvider.file(app).delete() }
            main.post { done(result.first, result.second) }
        }
    }
}
