package com.mochimate.maid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * レシートの写真を AI(Claude か Gemini)に読んでもらって、家計簿につける(現金で払った時用)。
 * お店・日付・合計と、分類ごとの金額(食べ物と日用品を一緒に買った時は分ける)を読む。
 */
object Receipt {

    data class Read(val store: String, val date: LocalDate?, val total: Int, val parts: List<Pair<String, Int>>)
    data class Saved(val message: String, val undo: () -> Unit)

    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val PROMPT = """
この写真はレシートですか？レシートなら、内容を読み取って、次の形の JSON だけを出力してください（説明や ``` はつけない）。
{"receipt": true, "store": "お店の名前（短く）", "date": "YYYY-MM-DD か null", "total": 合計金額（税込・整数）, "parts": [{"category": "分類", "amount": 金額（整数）}]}
- 分類は次のどれか：食費 / 外食 / 日用品 / 交通 / 趣味 / 服・美容 / 交際 / 固定費・サブスク / その他
- スーパーやコンビニの食べ物・飲み物は「食費」、お店で食べたものは「外食」。
- 食べ物と日用品などを一緒に買っていたら、分類ごとに分ける。parts の合計は total と同じにする（値引き・税は、それぞれの分類にふりわける）。
- 読めない時や、レシートではない時は {"receipt": false} だけを出力。
""".trimIndent()

    /** 写真を読める大きさにして JPEG にする(長い辺 1568px まで・向きも直す) */
    fun loadJpeg(c: Context, uri: Uri): ByteArray? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / (sample * 2) >= 1568) sample *= 2
        var bmp = c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }!!
        val rot = runCatching {
            c.contentResolver.openInputStream(uri)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrDefault(1).let { when (it) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f } }
        val scale = minOf(1f, 1568f / maxOf(bmp.width, bmp.height))
        if (rot != 0f || scale < 1f) {
            val m = Matrix().apply { postRotate(rot); postScale(scale, scale) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        ByteArrayOutputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 85, out); out.toByteArray() }
    }.getOrNull()

    /** AI の返事(JSON)を読む。レシートでなければ null */
    fun parse(text: String): Read? = runCatching {
        val json = text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)
        val o = JSONObject(json)
        if (!o.optBoolean("receipt", false)) return null
        val total = o.optInt("total", 0).takeIf { it > 0 } ?: return null
        val arr = o.optJSONArray("parts")
        var parts = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val p = arr!!.getJSONObject(i)
            val cat = MoneyStore.cat(p.optString("category")).name
            p.optInt("amount", 0).takeIf { it > 0 }?.let { cat to it }
        }.groupBy { it.first }.map { (k, v) -> k to v.sumOf { it.second } }
        // 分けた合計が合わない時は、いちばん大きい分類にまとめて合わせる
        if (parts.isEmpty()) parts = listOf("その他" to total)
        val diff = total - parts.sumOf { it.second }
        if (diff != 0) parts = parts.sortedByDescending { it.second }.let { l -> listOf(l.first().first to (l.first().second + diff).coerceAtLeast(1)) + l.drop(1) }
        val date = o.optString("date").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeIf { !it.isAfter(LocalDate.now()) && it.isAfter(LocalDate.now().minusDays(60)) }
        Read(o.optString("store").take(20).ifBlank { "レシート" }, date, total, parts)
    }.getOrNull()

    /** 家計簿につける。電子決済の通知でもうついている同じ金額(3時間以内)なら、つけない */
    fun save(c: Context, r: Read): Saved {
        val store = MoneyStore(c)
        val now = System.currentTimeMillis()
        store.monthEntries().lastOrNull { it.autoFrom != null && it.autoFrom != MoneyStore.FIXED && it.amount == r.total && now - it.time < 3 * 3_600_000L }
            ?.let { return Saved("このレシート、${it.autoFrom}の通知でもうつけてありますよ！ ${MoneyStore.yen(r.total)}") {} }
        val day = r.date ?: LocalDate.now()
        val base = if (day == LocalDate.now()) now else day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val times = r.parts.mapIndexed { i, (cat, amount) -> (base + i).also { store.add(MoneyEntry(amount, cat, r.store, it, null)) } }
        if (!Prefs(c).careMoney) Prefs(c).careMoney = true
        val whenText = if (day == LocalDate.now()) "" else "（${day.monthValue}/${day.dayOfMonth}）"
        val msg = if (r.parts.size == 1) "${r.store}の${MoneyStore.yen(r.total)}${whenText}、${r.parts[0].first}でつけておきました！"
            else "${r.store}の${MoneyStore.yen(r.total)}${whenText}を、" + r.parts.joinToString("・") { "${it.first}${MoneyStore.yen(it.second)}" } + "に分けてつけておきました！"
        CareLog.add(c, "レシートを読んで${MoneyStore.yen(r.total)}を家計簿につけました")
        return Saved(msg) { times.forEach { store.removeByTime(it) } }
    }

    /** 写真を読んでつける。結果はメインスレッドで返す(失敗した時はリリのひと言) */
    fun readAndSave(c: Context, uri: Uri, done: (Saved?, String?) -> Unit) {
        val app = c.applicationContext
        if (Prefs(app).aiKey.isNullOrBlank()) { done(null, "レシートを読むには、AIの設定がいるんです…設定の「会話と声」でキーを入れてくださいね。"); return }
        io.execute {
            val jpeg = loadJpeg(app, uri)
            val result: Pair<Saved?, String?> = if (jpeg == null) null to "写真がうまく開けませんでした…もう一回撮ってもらえますか？" else try {
                val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
                val res = LiliBrain.ask(app, "あなたはレシートを正確に読み取る係です。", null, listOf(true to PROMPT), 700L, imageJpegB64 = b64)
                val r = if (res.refused) null else parse(res.text)
                if (r == null) null to "うーん、レシートがうまく読めませんでした…明るいところで、まっすぐ撮ってみてください。"
                else save(app, r) to null
            } catch (e: LiliBrain.AiError) {
                null to when (e.kind) {
                    LiliBrain.AiError.Kind.NET -> "電波が届いてないみたいです…あとでもう一回撮ってくださいね。"
                    LiliBrain.AiError.Kind.RATE -> "今ちょっといっぱいで…少ししてからもう一回お願いします。"
                    else -> "ごめんなさい、レシートを読めませんでした…"
                }
            } catch (e: Exception) { null to "ごめんなさい、レシートを読めませんでした…" }
            runCatching { PhotoProvider.file(app).delete() }
            main.post { done(result.first, result.second) }
        }
    }
}
