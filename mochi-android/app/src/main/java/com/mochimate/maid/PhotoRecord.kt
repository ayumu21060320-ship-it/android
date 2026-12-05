package com.mochimate.maid

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import java.util.concurrent.Executors

/**
 * ホームのカメラ: 写真を1枚わたすと、リリがレシートかごはんかを見分けて、家計簿か食事記録につける。
 */
object PhotoRecord {

    data class Result(val message: String, val undo: (() -> Unit)?)

    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val PROMPT = """
この写真を見て、次のどれかの JSON だけを出力してください（説明や ``` はつけない）。
1) レシートの時:
{"receipt": true, "store": "お店の名前（短く）", "date": "YYYY-MM-DD か null", "total": 合計金額（税込・整数）, "parts": [{"category": "分類", "amount": 金額}], "foods": [{"name": "すぐ食べる物の商品名（パン・おにぎり・弁当・お菓子・飲み物など。野菜や肉などの材料は入れない）", "brand": "メーカー名か null", "price": 値段（整数）}]}
  分類は 食費 / 外食 / 日用品 / 交通 / 趣味 / 服・美容 / 交際 / 固定費・サブスク / その他 のどれか。食べ物と日用品などを一緒に買っていたら分ける。parts の合計は total と同じ。
2) 料理・食べもの・飲みものの時:
{"food": true, "items": [{"name": "料理の名前（短く）", "kcal": だいたいのカロリー, "p": たんぱく質g, "f": 脂質g, "c": 炭水化物g, "product": "市販品ならメーカーと商品名（例：ヤマザキ イギリストースト）。手作りや店の料理なら null", "label_kcal": "栄養成分表示が写っていて読めればその kcal（1個・1食分）。なければ null", "homemade": 家で作った料理（自炊）なら true・お店の料理や市販品なら false, "yen": 自炊の時だけ、その1品の1人分の材料費のだいたいの円（日本のスーパーの値段で。お米や調味料も少しふくめる）。自炊でなければ 0}]}
  料理ごとに分ける。油や調味料も入れて、少なめに見積もらない。
3) どちらでもない時: {"other": true}
""".trimIndent()

    fun readAndSave(c: Context, uri: Uri, done: (Result) -> Unit) {
        val app = c.applicationContext
        if (Prefs(app).aiKey.isNullOrBlank()) { done(Result("写真を見るには、AIの設定がいるんです…設定の「会話と声」でキーを入れてくださいね。", null)); return }
        io.execute {
            val r: Result = runCatching {
                val jpeg = Receipt.loadJpeg(app, uri) ?: return@runCatching Result("写真がうまく開けませんでした…もう一回撮ってもらえますか？", null)
                val res = LiliBrain.ask(app, "あなたは写真から家計簿と食事の記録をつける係です。", null, listOf(true to PROMPT), 800L,
                    imageJpegB64 = Base64.encodeToString(jpeg, Base64.NO_WRAP))
                if (res.refused) return@runCatching Result("ごめんなさい、この写真は読めませんでした…", null)
                Receipt.parse(res.text)?.let { rec -> val s = Receipt.save(app, rec); return@runCatching Result(s.message, s.undo) }
                MealPhoto.parse(res.text)?.let { raw ->
                    // 市販品は公式の値に置きかえる。朝・昼・夜は、最近の会話から
                    val items = MealPhoto.officialize(app, raw)
                    val saved = MealPhoto.save(app, items)
                    val official = items.any { it.fromSite || it.fromLabel }
                    return@runCatching Result("${saved.first().meal.label}に、${saved.joinToString("と") { it.name }}（${if (official) "" else "約"}${saved.sumOf { it.kcal }}kcal）をつけておきました！" +
                        (if (official) "（パッケージ・公式の値です）" else "") + (HomeCook.line(app, saved)?.let { "\n$it" } ?: "")) {
                        val st = CalorieStore(app); saved.forEach { st.removeByTime(it.time) }
                    }
                }
                Result("うーん、レシートでもごはんでもないみたいです…もう一回撮ってみてください。", null)
            }.getOrElse { e ->
                Result(if (e is LiliBrain.AiError && e.kind == LiliBrain.AiError.Kind.NET) "電波が届いてないみたいです…あとでもう一回撮ってくださいね。" else "ごめんなさい、写真を読めませんでした…", null)
            }
            runCatching { PhotoProvider.file(app).delete() }
            main.post { done(r) }
        }
    }
}
