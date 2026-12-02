package com.mochimate.maid

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Google の Gemini API(generateContent)を、ライブラリを使わずに呼ぶ */
object Gemini {

    const val MODEL = "gemini-4-hydrogen"
    // 料金の目安(1Mトークンあたりのドル。無料枠の中なら0円)
    const val IN = 1.50
    const val OUT = 7.50

    data class Res(val text: String, val cut: Boolean, val refused: Boolean, val inTokens: Long, val outTokens: Long)

    /**
     * @param turns 会話(true = ご主人様)。最後はご主人様の発言で終わること
     * @throws LiliBrain.AiError
     */
    fun generate(key: String, system: String, turns: List<Pair<Boolean, String>>, maxTokens: Int, thinking: Boolean = true, imageJpegB64: String? = null, webSearch: Boolean = false): Res {
        val contents = JSONArray()
        turns.forEachIndexed { i, (user, text) ->
            val parts = JSONArray()
            // 写真は最後のご主人様の発言につける
            if (imageJpegB64 != null && i == turns.lastIndex) parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", imageJpegB64)))
            parts.put(JSONObject().put("text", text))
            contents.put(JSONObject().put("role", if (user) "user" else "model").put("parts", parts))
        }
        val gen = JSONObject().put("maxOutputTokens", maxTokens + if (thinking) 1024 else 0)
        // 考える量は「少なめ」(会話は速さが大事)。受けつけないモデルなら、なしでやり直す
        if (thinking) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", gen)
            .apply { if (webSearch) put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject()))) }

        val conn = try {
            (URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 40_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", key)
                outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        } catch (e: IOException) { throw LiliBrain.AiError(LiliBrain.AiError.Kind.NET) }

        val code = try { conn.responseCode } catch (e: IOException) { throw LiliBrain.AiError(LiliBrain.AiError.Kind.NET) }
        val raw = runCatching { (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull().orEmpty()
        conn.disconnect()
        if (code !in 200..299) {
            if (code == 400 && thinking && raw.contains("thinking", ignoreCase = true)) return generate(key, system, turns, maxTokens, thinking = false, imageJpegB64 = imageJpegB64, webSearch = webSearch)
            throw LiliBrain.AiError(when {
                code == 401 || code == 403 || (code == 400 && raw.contains("API key", ignoreCase = true)) -> LiliBrain.AiError.Kind.AUTH
                code == 429 -> LiliBrain.AiError.Kind.RATE
                else -> LiliBrain.AiError.Kind.OTHER
            })
        }
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: throw LiliBrain.AiError(LiliBrain.AiError.Kind.OTHER)
        val usage = o.optJSONObject("usageMetadata")
        val inTok = usage?.optLong("promptTokenCount") ?: 0L
        val outTok = (usage?.optLong("candidatesTokenCount") ?: 0L) + (usage?.optLong("thoughtsTokenCount") ?: 0L)
        if (o.optJSONObject("promptFeedback")?.has("blockReason") == true) return Res("", false, true, inTok, outTok)
        val cand = o.optJSONArray("candidates")?.optJSONObject(0) ?: return Res("", false, true, inTok, outTok)
        val finish = cand.optString("finishReason")
        val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val text = (0 until parts.length()).map { parts.getJSONObject(it) }
            .filter { !it.optBoolean("thought", false) }
            .joinToString("") { it.optString("text") }.trim()
        val refused = finish in setOf("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII") || (text.isEmpty() && finish != "MAX_TOKENS")
        return Res(text, finish == "MAX_TOKENS", refused, inTok, outTok)
    }
}
