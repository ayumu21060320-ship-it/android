package com.mochimate.maid

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import com.anthropic.models.messages.ThinkingConfigDisabled
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * リリの「頭」。Claude(Haiku)に、リリの性格・ご主人様ノート・今日の様子・最近の会話を渡して返事を作ってもらう。
 * 会話の記録とノートはスマホの中に保存し、返事を作る時に必要な分だけ送る。
 */
object LiliBrain {

    const val MODEL = "claude-haiku-5-5"

    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var client: AnthropicClient? = null
    private var clientKey: String? = null

    private fun client(key: String): AnthropicClient {
        if (client == null || clientKey != key) {
            client = AnthropicOkHttpClient.builder()
                .apiKey(key)
                .timeout(Duration.ofSeconds(40))
                .maxRetries(2)
                .build()
            clientKey = key
        }
        return client!!
    }

    /** AI がうまく返事できなかった時の理由 */
    class AiError(val kind: Kind, cause: Throwable? = null) : Exception(kind.name, cause) { enum class Kind { AUTH, RATE, CREDIT, NET, OTHER } }

    data class AiRes(val text: String, val cut: Boolean, val refused: Boolean)

    /**
     * 設定で選んだ AI(Claude か Gemini)に聞く。
     * @param persona 毎回同じ部分(Claude では使い回して安くする) @param extra 毎回変わる部分
     * @param turns 会話(true = ご主人様)。最後はご主人様の発言
     */
    internal fun ask(context: Context, persona: String, extra: String?, turns: List<Pair<Boolean, String>>, maxTokens: Long, imageJpegB64: String? = null, webSearch: Boolean = false, searchDomain: String? = null): AiRes {
        val prefs = Prefs(context)
        val key = prefs.aiKey ?: throw AiError(AiError.Kind.AUTH)
        if (prefs.useGemini) {
            val r = Gemini.generate(key, persona + (extra?.let { "\n\n$it" } ?: ""), turns, maxTokens.toInt(), imageJpegB64 = imageJpegB64, webSearch = webSearch)
            AiUsage.recordGemini(context, r.inTokens, r.outTokens)
            return AiRes(r.text, r.cut, r.refused)
        }
        try {
            val params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(maxTokens)
                .thinking(ThinkingConfigDisabled.builder().build())
                // お店の公式サイトなどを調べる時だけ、ネット検索を使えるようにする(1回あたり少し料金がかかる)
                .apply {
                    if (webSearch) addTool(com.anthropic.models.messages.WebSearchTool20250305.builder().maxUses(3L)
                        .apply { searchDomain?.let { allowedDomains(listOf(it)) } }.build())
                }
                .systemOfTextBlockParams(
                    listOfNotNull(
                        TextBlockParam.builder().text(persona).cacheControl(CacheControlEphemeral.builder().build()).build(),
                        extra?.let { TextBlockParam.builder().text(it).build() },
                    ),
                )
                .apply {
                    turns.forEachIndexed { i, (u, t) ->
                        if (u && imageJpegB64 != null && i == turns.lastIndex) {
                            addUserMessage(com.anthropic.models.messages.MessageContentParam.ofContentBlockParams(listOf(
                                com.anthropic.models.messages.ContentBlockParam.ofImage(
                                    com.anthropic.models.messages.Base64ImageSource.builder()
                                        .mediaType(com.anthropic.models.messages.Base64ImageSource.MediaType.IMAGE_JPEG).data(imageJpegB64).build()),
                                com.anthropic.models.messages.ContentBlockParam.ofText(t),
                            )))
                        } else if (u) addUserMessage(t) else addAssistantMessage(t)
                    }
                }
                .build()
            val res = client(key).messages().create(params)
            AiUsage.record(context, res.usage())
            val stop = res.stopReason().orElse(null)
            val text = res.content().mapNotNull { b -> b.text().orElse(null)?.text() }.joinToString("\n")
            return AiRes(text, stop == StopReason.MAX_TOKENS || stop == StopReason.PAUSE_TURN, stop == StopReason.REFUSAL)
        } catch (e: UnauthorizedException) { throw AiError(AiError.Kind.AUTH)
        } catch (e: PermissionDeniedException) { throw AiError(AiError.Kind.AUTH)
        } catch (e: RateLimitException) { throw AiError(AiError.Kind.RATE)
        } catch (e: AnthropicServiceException) {
            throw AiError(if (e.statusCode() == 400 && e.message.orEmpty().contains("credit", ignoreCase = true)) AiError.Kind.CREDIT else AiError.Kind.OTHER, e)
        } catch (e: AnthropicIoException) { throw AiError(AiError.Kind.NET) }
    }

    /** ご主人様のメッセージに返事をする。返事は1〜3個の短いメッセージ(行ごと)に分かれて返る */
    fun reply(context: Context, userText: String, appDid: String? = null, callback: (List<String>) -> Unit) {
        val prefs = Prefs(context)
        val store = ChatStore(context)
        val key = prefs.aiKey
        store.add(ChatMessage(true, userText, System.currentTimeMillis()))
        // ボイスメッセージのあとで、すねている時(あやまる・やさしい言葉・何回か話すと直る)
        val sulkLevel = Absence.sulking(context)
        val forgive = Absence.answer(context, userText)
        if (key.isNullOrBlank() || !prefs.aiChat) {
            // AI がない時・「AI を使わない」にしている時は、かんたんな決まった返事(お金はかからない)
            FollowUp.fromRules(context, userText)
            finish(store, if (forgive != null) Absence.offline(forgive, sulkLevel) else LiliOffline.reply(userText, prefs.masterName), callback)
            return
        }
        val mood = forgive?.let { Absence.moodNote(context, it, sulkLevel) } ?: ""
        if (store.todayCount() > ChatStore.DAILY_LIMIT) {
            finish(store, listOf("えへへ、今日はいっぱいお話ししてちょっと疲れちゃいました…", "また明日たくさんお話ししましょうね♪"), callback)
            return
        }
        io.execute {
            val lines = try {
                val did = "\n【いまアプリがやったこと】" + (appDid ?: "なし（記録・直し・取り消しは何もしていない）") +
                    (if (appDid != null) "\nこの記録の報告は、アプリが別にご主人様へ出している。あなたは同じ報告をくり返さず、短いひと言1つだけ返す（例：「了解です♪」「おいしそうですね！」）。" else "") +
                    "\n記録をつける・直す・消すのはアプリがやる。あなたはこれに書かれていないことを「つけました」「直しておきます」「取り消しておきます」と言わない。「言い直しますね」「調べますね」「あとで〇〇しますね」のように、これからやると約束だけして終わらない。やるなら、この返事の中で今やる。うまく直せていない時は「ごめんなさい、うまく直せませんでした…」と正直に言う。"
                // うまくいかなかった時は、少し待って1回だけやり直す
                val r = try { ask(context, LiliPersona.SYSTEM, situation(context, store) + did + mood, history(store, prefs.aiKeyAt), 200L) }
                    catch (e: Exception) {
                        if (e is AiError && e.kind != AiError.Kind.OTHER && e.kind != AiError.Kind.NET) throw e
                        noteError(context, e); Thread.sleep(1500)
                        ask(context, LiliPersona.SYSTEM, situation(context, store) + did + mood, history(store, prefs.aiKeyAt), 200L)
                    }
                if (r.refused) {
                    listOf("うーん…その話は、わたしからはちょっとやめておきますね。", "ほかのお話ししましょ？")
                } else {
                    var text = r.text
                    // 長すぎて途中で切れた時は、最後の「。！？」までにする
                    if (r.cut) {
                        val cut = text.indexOfLast { it in "。！？!?♪…" }
                        if (cut > 0) text = text.substring(0, cut + 1)
                    }
                    // 「＠あとで」の行は覚えておいて、表示からは消す
                    split(FollowUp.extract(context, text.lines()).joinToString("\n"))
                }
            } catch (e: Exception) {
                noteError(context, e)
                val kind = (e as? AiError)?.kind ?: AiError.Kind.OTHER
                when {
                    // 記録はもうできて、その報告も出ている時は、関係ないおわびを足さない
                    appDid != null && kind != AiError.Kind.AUTH && kind != AiError.Kind.CREDIT -> emptyList()
                    else -> when (kind) {
                    AiError.Kind.AUTH -> listOf("あれ…API キーがちがうみたいです。", "設定でもう一度確かめてもらえますか？")
                    AiError.Kind.RATE -> listOf("ちょっと待ってください、今いっぱいいっぱいで…", "少ししてからもう一回話しかけてくださいね。")
                    AiError.Kind.CREDIT -> listOf("あっ…お話しするためのクレジットがなくなっちゃったみたいです。", "Anthropic のサイトで補充してもらえますか？")
                    AiError.Kind.NET -> listOf("あれ、電波が届いてないみたいです…", "Wi-Fi のあるところでまたお話ししましょ！")
                    AiError.Kind.OTHER -> listOf("ごめんなさい、ちょっと聞きのがしちゃいました…もう一回お願いできますか？")
                    }
                }
            }
            main.post { finish(store, lines, callback) }
            maybeUpdateNotebook(context, store)
        }
    }

    // ---------- ホーム画面の吹き出しを、リリの言葉で言い直す ----------

    private const val PHRASE_DAILY_LIMIT = 60
    private const val OPENER_DAILY_LIMIT = 8

    /**
     * 決まった文(天気・あいさつ・予定など)を、リリらしい一言に言い直す。
     * API キーがない時・回数の上限・うまくいかない時は、もとの文のまま返す。必ず1回だけ done を呼ぶ。
     */
    fun phrase(context: Context, content: String, done: (String) -> Unit) {
        val prefs = Prefs(context)
        val key = prefs.aiKey
        val sp = context.getSharedPreferences("mochi_phrase", Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now().toString()
        val count = if (sp.getString("date", "") == today) sp.getInt("n", 0) else 0
        if (key.isNullOrBlank() || !prefs.aiHomeTalk || count >= PHRASE_DAILY_LIMIT) { done(content); return }
        sp.edit().putString("date", today).putInt("n", count + 1).apply()
        var finished = false
        fun once(s: String) = main.post { if (!finished) { finished = true; done(s) } }
        // 6秒で返ってこなければ、もとの文で話す
        main.postDelayed({ once(content) }, if (prefs.useGemini) 9000 else 6000)
        val store = ChatStore(context)
        io.execute {
            val out = runCatching {
                val r = ask(context, LiliPersona.SYSTEM, situation(context, store), listOf(true to (
                        "【ホーム画面の吹き出し】あなた(リリ)が、ホーム画面からご主人様に自分から話しかける一言を書いてください。\n" +
                            "伝えたい内容は下のとおりです。\n" +
                            "- 友達に話しかけるみたいに、リリの口調で。天気予報やアナウンスみたいに数字を全部並べない。大事なことを1つか2つだけ。\n" +
                            "- 数字・日時・予定の名前などの事実は、変えたり作ったりしない。\n" +
                            "- 1〜2文、60文字くらいまで。吹き出し1つ分だけを出力（かぎかっこや説明はつけない）。\n\n" +
                            "伝えたい内容：\n$content"
                )), 200L)
                if (r.refused) null
                else r.text.lines().filter { !it.trim().startsWith("＠") && !it.trim().startsWith("@") }.joinToString("\n").trim()
                    .removePrefix("「").removeSuffix("」").takeIf { it.isNotBlank() && it.length <= 160 && !r.cut }
            }.getOrNull()
            once(out ?: content)
        }
    }

    /**
     * リリのほうから話しかける一言を AI に考えてもらう(前の会話の続き・今日の様子・ノート・リリの出来事から1つ)。
     * AI を使わない設定・1日の上限・失敗した時は null。done は必ず1回、メインスレッドで呼ぶ。
     */
    fun opener(context: Context, where: String, done: (String?) -> Unit) {
        val prefs = Prefs(context)
        val key = prefs.aiKey
        val sp = context.getSharedPreferences("mochi_opener", Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now().toString()
        val count = if (sp.getString("date", "") == today) sp.getInt("n", 0) else 0
        if (key.isNullOrBlank() || !prefs.aiChat || count >= OPENER_DAILY_LIMIT) { done(null); return }
        sp.edit().putString("date", today).putInt("n", count + 1).apply()
        val store = ChatStore(context)
        val recentOpeners = sp.getString("recent", "").orEmpty()
        io.execute {
            val out = runCatching {
                val ask = "（これはアプリからの合図で、ご主人様の言葉ではありません）$where\n" +
                    "あなた(リリ)のほうから、友達に話しかけるみたいに自然に話しかけてください。話題は次のどれか1つ：\n" +
                    "- 前の会話の続き（その後どうなったか、聞きそびれたこと）\n- 今日の様子（時間・天気・記録・気づいたクセ）\n- ノートに書いてあるご主人様のこと\n- リリ自身のちょっとした出来事\n" +
                    "あいさつだけで終わらせず、相手が返しやすい一言にする。1行、40文字くらいまで。吹き出し1つ分だけを出力。\n" +
                    (if (recentOpeners.isNotBlank()) "最近こう話しかけたので、同じ話題はさける：$recentOpeners" else "")
                val hist = history(store, prefs.aiKeyAt, endWithUser = false).toMutableList()
                if (hist.isNotEmpty() && hist.last().first) hist[hist.size - 1] = true to (hist.last().second + "\n\n" + ask) else hist += true to ask
                val r = ask(context, LiliPersona.SYSTEM, situation(context, store), hist, 150L)
                if (r.refused || r.cut) null
                else r.text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }
                    ?.removePrefix("リリ：")?.removePrefix("「")?.removeSuffix("」")?.takeIf { it.length <= 120 }
            }.getOrNull()
            out?.let { sp.edit().putString("recent", (listOf(it) + recentOpeners.split(" / ").filter { s -> s.isNotBlank() }).take(3).joinToString(" / ")).apply() }
            main.post { done(out) }
        }
    }

    /** 最後のエラーを覚えておく(原因を調べる用。キーは入れない) */
    private fun noteError(context: Context, e: Exception) {
        val what = ((e as? AiError)?.kind?.name ?: e.javaClass.simpleName) + " " + (e.cause?.message ?: e.message ?: "")
            .replace(Regex("key=[^&\\s]+"), "key=…").replace(Regex("(AIza|sk-ant-)\\S+"), "…").take(160)
        context.getSharedPreferences("mochi_ai_error", Context.MODE_PRIVATE).edit()
            .putString("last", java.time.LocalDateTime.now().toString().take(16) + " " + what).apply()
    }

    private fun finish(store: ChatStore, lines: List<String>, callback: (List<String>) -> Unit) {
        val now = System.currentTimeMillis()
        lines.forEachIndexed { i, l -> store.add(ChatMessage(false, l, now + i)) }
        callback(lines)
    }

    /** 返事を、チャットの吹き出し1つずつに分ける */
    fun split(text: String): List<String> {
        val ls = text.lines().map { it.trim().removePrefix("リリ：").removePrefix("リリ:").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("＠あとで") && !it.startsWith("@あとで") }
        if (ls.isEmpty()) return listOf("…えへへ")
        // 吹き出しは2つまで(ラリーにする)。3行目からは2つ目にまとめる。
        // 捨てると「言い直しますね」だけ出て中身が消えるため
        return if (ls.size <= 2) ls else listOf(ls[0], ls.drop(1).joinToString(""))
    }

    /** 最近の会話(最大24件)。ご主人様から始まり、交互になるようにまとめる */
    internal fun history(store: ChatStore, since: Long = 0L, endWithUser: Boolean = true): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        // AI とつなぐ前(練習の返事・「API キーを入れて」)の会話は読ませない。リリが「まだ話せない」と勘違いするため
        val offline = Regex("API ?キー|お話しする準備|練習の返事")
        val msgs = store.messages().filter { it.time >= since && !(!it.fromUser && offline.containsMatchIn(it.text)) }.takeLast(24)
        val fmt = SimpleDateFormat("M/d H:mm", Locale.JAPAN)
        var prev = 0L
        for (m in msgs) {
            // 時間があいた所には日時をつける(昨日の話と今の話を取りちがえないように)
            val text = if (m.time - prev > 3 * 3_600_000L) "（${fmt.format(Date(m.time))}）" + m.text else m.text
            prev = m.time
            if (out.isNotEmpty() && out.last().first == m.fromUser) {
                out[out.size - 1] = m.fromUser to (out.last().second + "\n" + text)
            } else out += m.fromUser to text
        }
        while (out.isNotEmpty() && !out.first().first) out.removeAt(0)
        // 最後はご主人様の言葉で終わるようにする(記録の報告が後ろについていると、返事がうまく作れないため。
        // 記録したことは【いまアプリがやったこと】で伝えている)
        if (endWithUser) while (out.isNotEmpty() && !out.last().first) out.removeAt(out.size - 1)
        return out
    }

    /** 今日の様子(アプリのデータ)とノート。毎回変わる部分 */
    private fun situation(context: Context, store: ChatStore): String {
        val prefs = Prefs(context)
        val now = SimpleDateFormat("yyyy年M月d日(E) H時m分", Locale.JAPAN).format(Date())
        val b = StringBuilder()
        b.append("【いま】$now\n")
        b.append("【あなたの状態】AI とつながっていて、ふつうに考えて話せる状態です。API キーや設定の話はしないでください。\n")
        b.append("【呼び方の初期値】${prefs.masterName}（ノートに呼び方があればそちらを優先）\n")
        b.append("【これまでに話した日数】${store.talkDays()}日\n")
        b.append(Growth.note(context))
        if (prefs.careCalorie) {
            val cal = CalorieStore(context)
            val t = cal.total()
            b.append("【今日のごはん】${t.kcal}kcal / 目標${cal.goal}kcal、たんぱく質${t.p.roundToInt()}g\n")
            // 何を食べたか(聞かれた時に作り話をしないように)
            runCatching { cal.entries(Date()) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { es ->
                b.append("【今日食べた物（記録）】" + es.groupBy { it.meal }.entries.joinToString("／") { (m, l) ->
                    m.label + "：" + l.joinToString("・") { "${it.name}${it.kcal}kcal" } } + "\n")
            }
        }
        if (prefs.careWeight) WeightStore(context).latest()?.let { b.append("【体重】${it.second}kg（${it.first}）\n") }
        if (prefs.careCondition) {
            val c = ConditionStore(context).get()
            if (c.body != null || c.mood != null) b.append("【今日の調子】体調${c.body ?: "?"}/5・気分${c.mood ?: "?"}/5\n")
        }
        if (prefs.careMoney) {
            val m = MoneyStore(context)
            b.append("【今月使ったお金】${MoneyStore.yen(m.monthTotal())} / 予算${MoneyStore.yen(m.monthlyBudget)}\n")
            val today = java.time.LocalDate.now()
            runCatching { m.monthEntries().filter { !it.income && it.autoFrom != MoneyStore.FIXED &&
                java.time.Instant.ofEpochMilli(it.time).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == today } }.getOrNull()
                ?.takeIf { it.isNotEmpty() }?.let { es ->
                    b.append("【今日使ったお金（記録）】" + es.takeLast(8).joinToString("・") { "${it.memo.ifBlank { it.category }}${MoneyStore.yen(it.amount)}" } + "\n")
                }
        }
        runCatching { Routine.history(context, 2)[java.time.LocalDate.now()] }.getOrNull()?.let { r ->
            r.sleepMinutes?.let { b.append("【ゆうべの睡眠】${it / 60}時間${it % 60}分くらい（画面が消えていた時間から）\n") }
            r.back?.let { b.append("【今日帰ってきた時間】${Routine.hhmm(it)}\n") }
        }
        runCatching { ScreenTime.today(context).sumOf { it.second } }.getOrNull()?.takeIf { it > 0 }?.let {
            b.append("【今日スマホを見た時間】${ScreenTime.hm(it)}\n")
        }
        Insights.facts(context, prefs.masterName)?.let {
            b.append("【記録から見えたクセ（話の流れが合う時だけ使う。責めない）】\n$it\n")
        }
        CareLog.today(context).takeLast(5).takeIf { it.isNotEmpty() }?.let { log ->
            b.append("【今日あなたがやったお世話（聞かれたり話の流れが合う時だけ触れる）】\n" + log.joinToString("\n") { "${it.clock} ${it.text}" } + "\n")
        }
        WeatherRepository.cachedToday(prefs)?.let { b.append("【今日の天気】${it.label} ${it.temp.roundToInt()}℃\n") }
        if (prefs.homeEnabled) b.append("【いまおうちにいる？】${if (prefs.lastHomeEntered) "たぶんいる" else "たぶん外"}\n")
        // すねたまま(まだ話しかけてもらっていない)の時は、自分から話しかける時もちょっとそっけなく
        if (Absence.sulking(context) > 0) b.append("【リリの気分】しばらく話しかけてもらえなくて、少しすねている（責めたりはしない）\n")
        b.append("\n" + FollowUp.INSTRUCTION + "\n")
        val note = store.notebook
        b.append("\n【ご主人様ノート（あなたが覚えていること）】\n")
        b.append(if (note.isBlank()) "（まだ何も書いていない。会話の中で少しずつ聞いていく）" else note)
        return b.toString()
    }

    // ---------- ノートを書き直す(何回か話すごとに) ----------

    private fun maybeUpdateNotebook(context: Context, store: ChatStore) {
        if (store.sinceNote < 6) return
        store.sinceNote = 0
        runCatching {
            val convo = store.messages().takeLast(16).joinToString("\n") { (if (it.fromUser) "ご主人様: " else "リリ: ") + it.text }
            val r = ask(context, LiliPersona.NOTE_SYSTEM, null, listOf(true to "今日は${java.time.LocalDate.now()}です。\n\n【今のノート】\n${store.notebook.ifBlank { "（空）" }}\n\n【最近の会話】\n$convo\n\n新しいノートを書いてください。"), 900L)
            val text = r.text.trim()
            if (text.isNotBlank() && !r.refused && !r.cut) store.notebook = text
        }
    }
}
