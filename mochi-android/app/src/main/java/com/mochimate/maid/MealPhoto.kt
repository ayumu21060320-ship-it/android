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

    data class Item(val name: String, val kcal: Int, val p: Double, val f: Double, val c: Double, val fromSite: Boolean = false,
                    /** 市販品なら「メーカー 商品名」 */ val product: String? = null, /** 写真に栄養成分の表示が写っていて読めたか */ val fromLabel: Boolean = false,
                    /** 自炊なら、1人分の材料費の目安(円) */ val yen: Int = 0)

    /** メーカーやコンビニの名前(市販品として公式の値を調べる目印) */
    val BRANDS = Regex("セブン|ファミマ|ファミリーマート|ローソン|ミニストップ|ヤマザキ|山崎|パスコ|Pasco|フジパン|明治|森永|カルビー|ロッテ|日清|グリコ|ブルボン|不二家|湖池屋|東ハト|サントリー|伊藤園|キリン|アサヒ|コカ・コーラ|ポッカ|雪印|メグミルク|プリマ|日本ハム|マルちゃん|ハーゲンダッツ|井村屋|ガーナ|ポテトチップス|カップヌードル|ペヤング|イギリストースト")

    /** 最近の会話(1時間以内のご主人様の発言)に「昨日」があれば、その日 */
    fun dayFromTalk(c: Context): java.time.LocalDate {
        val now = System.currentTimeMillis()
        val said = ChatStore(c).messages().filter { it.fromUser && now - it.time < 60 * 60_000L }.takeLast(3).joinToString(" ") { it.text }
        return ChatRecord.dayOf(said)
    }

    /** 最近の会話(1時間以内のご主人様の発言)から、朝・昼・夜・おやつのどれの話か */
    /** お菓子・アイス・飲み物っぽい名前(ごはんの時間でも、話に出ていなければ間食にする) */
    private val SNACKY = Regex("アイス|ジャイアントコーン|ソフトクリーム|パピコ|ガリガリ|ハーゲンダッツ|チョコ|ポテチ|ポテトチップ|スナック|クッキー|ビスケット|グミ|ガム|キャンディ|飴|プリン|ゼリー|ヨーグルト|ケーキ|シュークリーム|エクレア|ドーナツ|団子|大福|せんべい|おかき|和菓子|お菓子|ジュース|コーヒー|ラテ|カフェオレ|お茶|紅茶|炭酸|コーラ|サイダー|スムージー|\\d+ ?ml", RegexOption.IGNORE_CASE)

    /** 何のごはんにつけるか: 話に出ていればそれ。なければ、全部お菓子・飲み物なら間食、ちがえば今の時間 */
    fun mealFor(c: Context, names: List<String>): Meal =
        mealFromTalk(c) ?: if (names.isNotEmpty() && names.all { SNACKY.containsMatchIn(it) }) Meal.SNACK else Meal.now()

    fun mealFromTalk(c: Context): Meal? {
        val now = System.currentTimeMillis()
        val said = ChatStore(c).messages().filter { it.fromUser && now - it.time < 60 * 60_000L }.takeLast(4).asReversed()
        for (m in said) {
            val t = m.text
            when {
                Regex("朝(ごはん|ご飯|食)|あさごはん|朝に").containsMatchIn(t) -> return Meal.BREAKFAST
                Regex("昼(ごはん|ご飯|食)|お昼|ランチ|ひるごはん").containsMatchIn(t) -> return Meal.LUNCH
                Regex("夜(ごはん|ご飯)|晩(ごはん|ご飯)|夕(ごはん|ご飯|飯|食)|ディナー").containsMatchIn(t) -> return Meal.DINNER
                Regex("おやつ|間食|デザート").containsMatchIn(t) -> return Meal.SNACK
            }
        }
        return null
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val PROMPT = """
この写真は食べもの・飲みものですか？そうなら、写っている料理を読み取って、次の形の JSON だけを出力してください（説明や ``` はつけない）。
{"food": true, "items": [{"name": "料理の名前（日本語で短く）", "kcal": だいたいのカロリー（整数）, "p": たんぱく質g, "f": 脂質g, "c": 炭水化物g, "product": "市販品ならメーカーと商品名（例：ヤマザキ イギリストースト）。手作りや店の料理なら null", "label_kcal": "栄養成分表示が写っていて読めればその kcal（1個・1食分）。なければ null", "homemade": 家で作った料理（自炊）なら true・お店の料理や市販品なら false, "yen": 自炊の時だけ、その1品の1人分の材料費のだいたいの円（日本のスーパーの値段で。お米や調味料も少しふくめる）。自炊でなければ 0}]}
- 料理ごとに分ける（例：ラーメンと餃子なら2つ）。
- 量は写真の見た目から考える。油・調味料・ソースのカロリーも入れて、少なめに見積もらないようにする。
- 食べものではない写真の時は {"food": false} だけを出力。
""".trimIndent()

    /**
     * 「大戸屋でチキンかあさん煮定食」のような文から、AI にだいたいのカロリーを見積もってもらう(写真なし)。
     * お店の公式の栄養成分を AI が覚えていれば、その値に近づける。AI がない時・失敗した時は null。
     */
    fun estimateText(c: Context, said: String): List<Item>? {
        if (Prefs(c).aiKey.isNullOrBlank()) return null
        taught(c, said)?.let { return listOf(it) }
        // 外食チェーンのメニューは、お店の公式サイトをネットで調べる(一度調べたメニューは覚えておく)
        AutoMeal.chainIn(said)?.let { (store, _) -> lookupMenu(c, store, said)?.let { return it } }
        // 市販の商品(コンビニ・パン・お菓子など)も、メーカーの公式の値を調べる
        BRANDS.find(said)?.let { m -> lookupMenu(c, m.value, said)?.let { return it } }
        return runCatching {
            val prompt = "次の文で食べたものの、だいたいのカロリーを見積もって、次の形の JSON だけを出力してください（説明や ``` はつけない）。\n" +
                "{\"food\": true, \"items\": [{\"name\": \"料理の名前（お店の名前があれば先につける・短く）\", \"kcal\": 整数, \"p\": たんぱく質g, \"f\": 脂質g, \"c\": 炭水化物g}]}\n" +
                "- 外食チェーンのメニューなら、そのお店が公開している栄養成分の値を知っていれば、その値を使う。\n" +
                "- 食べものが書かれていない時は {\"food\": false}。\n\n文：$said"
            val r = LiliBrain.ask(c, "あなたは食事のカロリーを見積もる係です。", null, listOf(true to prompt), 400L)
            if (r.refused) null else parse(r.text)
        }.getOrNull()
    }

    private fun cacheSp(c: Context) = c.getSharedPreferences("mochi_menu_cache", Context.MODE_PRIVATE)
    private fun menuKey(said: String) = said.replace(Regex("\\s|食べた|たべた|食べました|でした|だった|に|を|で|、|。"), "").take(40)

    /** お店の公式の栄養成分をネットで調べる。見つかったら覚えておいて、次からは調べない */
    fun lookupMenu(c: Context, store: String, said: String): List<Item>? {
        val key = menuKey(said)
        cacheSp(c).getString(key, null)?.let { cached -> parse(cached)?.let { l -> return l.map { it.copy(fromSite = true) } } }
        // ご主人様が教えてくれた正しい値があれば、それを使う
        taught(c, said)?.let { return listOf(it) }
        return runCatching {
            val site = AutoMeal.siteOf(store + said)
            val prompt = "「$said」の栄養成分（1食・1個あたり）を、$store の公式サイト" + (site?.let { "（$it の中の栄養成分・アレルギー情報のページ）" } ?: "（なければ信頼できるサイト）") +
                "で調べてください。市販の商品なら、パッケージに書かれている公式の値を使ってください。ごはんの量（並・大盛）や単品・定食で値がちがう時は、定食・並の値にしてください。\n" +
                "調べたあと、次の形の JSON だけを最後に出力してください（説明や ``` はつけない）。\n" +
                "{\"food\": true, \"found\": 公式の値がページに書いてあるのを見つけたら true、見つからず推測なら false, \"items\": [{\"name\": \"$store メニュー名\", \"kcal\": 整数, \"p\": たんぱく質g, \"f\": 脂質g, \"c\": 炭水化物g}]}\n" +
                "大事：ページで数字を見つけていないのに found を true にしない。数字はページに書いてある値をそのまま写す。"
            var r = LiliBrain.ask(c, "あなたは外食メニューのカロリーを調べる係です。", null, listOf(true to prompt), 1200L, webSearch = true, searchDomain = site)
            // 公式サイトだけで見つからなかったら、ほかのサイトも探す
            if (site != null && !Regex("\"found\"\\s*:\\s*true").containsMatchIn(r.text))
                r = LiliBrain.ask(c, "あなたは外食メニューのカロリーを調べる係です。", null, listOf(true to prompt.replace("（$site の中の栄養成分・アレルギー情報のページ）", "（なければ信頼できるサイト）")), 1200L, webSearch = true)
            if (r.refused) return@runCatching null
            val found = Regex("\"found\"\\s*:\\s*true").containsMatchIn(r.text)
            val items = parse(r.text)?.map { it.copy(fromSite = found) } ?: return@runCatching null
            // 見つからなかった(推測の)値は覚えない。次にまた調べる
            if (!found) return@runCatching items
            cacheSp(c).edit().putString(key, r.text.substring(r.text.indexOf('{'), r.text.lastIndexOf('}') + 1)).apply()
            items
        }.getOrNull()
    }

    /** ご主人様が「〇〇は394kcalだよ」と教えてくれた値を覚える(次から調べずにこの値を使う) */
    fun teach(c: Context, name: String, kcal: Int) {
        val k = name.substringBefore("（").replace(Regex("\\s"), "")
        if (k.length >= 2) cacheSp(c).edit().putInt("taught_$k", kcal).apply()
    }

    fun taught(c: Context, said: String): Item? {
        val all = cacheSp(c).all.filterKeys { it.startsWith("taught_") }
        val hit = all.entries.filter { said.replace(Regex("\\s"), "").contains(it.key.removePrefix("taught_")) }.maxByOrNull { it.key.length } ?: return null
        return Item(hit.key.removePrefix("taught_"), hit.value as Int, 0.0, 0.0, 0.0, fromSite = true)
    }

    fun parse(text: String): List<Item>? = runCatching {
        val o = JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))
        if (!o.optBoolean("food", false)) return null
        val arr = o.optJSONArray("items") ?: return null
        (0 until arr.length()).mapNotNull { i ->
            val x = arr.getJSONObject(i)
            val name = x.optString("name").take(20).ifBlank { return@mapNotNull null }
            val label = x.optInt("label_kcal", 0).takeIf { it in 1..5000 }
            val kcal = label ?: x.optInt("kcal", 0).takeIf { it in 1..5000 } ?: return@mapNotNull null
            Item(name, kcal, x.optDouble("p", 0.0), x.optDouble("f", 0.0), x.optDouble("c", 0.0),
                product = x.optString("product").takeIf { it.isNotBlank() && it != "null" }, fromLabel = label != null,
                yen = if (x.optBoolean("homemade", false)) x.optInt("yen", 0).coerceIn(0, 3000) else 0)
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** 写真で読んだもののうち、市販品で栄養表示が読めなかったものは、公式の値を調べて置きかえる */
    fun officialize(c: Context, items: List<Item>): List<Item> = items.map { it ->
        taught(c, it.name)?.let { t -> return@map it.copy(kcal = t.kcal, fromSite = true) }
        val p = it.product ?: return@map it
        if (it.fromLabel) return@map it
        val brand = BRANDS.find(p)?.value ?: p.substringBefore(" ").ifBlank { p }
        lookupMenu(c, brand, p)?.firstOrNull()?.let { o -> o.copy(name = it.name, fromSite = true, product = p) } ?: it
    }

    /** つけて、つけた記録(時刻で直せる)を返す */
    fun save(c: Context, items: List<Item>, meal: Meal = mealFor(c, items.map { it.name })): List<FoodEntry> {
        val store = CalorieStore(c)
        val day = dayFromTalk(c)
        val base = if (day == java.time.LocalDate.now()) System.currentTimeMillis()
            else day.atTime(when (meal) { Meal.BREAKFAST -> 8; Meal.LUNCH -> 12; Meal.DINNER -> 19; else -> 15 }, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val saved = items.mapIndexed { i, it -> FoodEntry(it.name, it.kcal, base + i, meal, 0.0, it.p, it.f, it.c, yen = it.yen) }
        if (day == java.time.LocalDate.now()) saved.forEach { store.add(it) } else saved.forEach { store.addOn(it, day) }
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
                val items = if (res.refused) null else parse(res.text)?.let { officialize(app, it) }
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
