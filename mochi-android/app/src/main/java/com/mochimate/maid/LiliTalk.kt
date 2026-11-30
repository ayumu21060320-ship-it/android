package com.mochimate.maid

import android.content.Context
import java.time.LocalDate
import java.time.LocalTime
import java.util.Calendar
import kotlin.random.Random

/**
 * リリから話しかける(受け身じゃない会話)。AI なしで動く。
 * ・あなたの記録の「その後」を聞く(予定どうでした？ お昼おいしかった？)
 * ・あなたのことを少しずつ聞いて、覚える(好きな食べ物・犬派猫派…)。覚えたことを、あとで話に出す
 * ・リリ自身の話もする
 * 返事はボタンで選ぶ。覚えたことはリリのノートにも書くので、AI とつないだ時にも使える。
 */
object LiliTalk {

    /** このチップを押すと「リリの気づき」画面を開く */
    const val NOTE_CHIP = "気づきノートを見る"

    data class Reply(val label: String, val answer: String, val remember: Pair<String, String>? = null)
    data class Talk(val id: String, val line: String, val replies: List<Reply>)

    // ---------- 覚えておく(スマホの中だけ) ----------
    private fun sp(c: Context) = c.getSharedPreferences("mochi_lili_memory", Context.MODE_PRIVATE)
    fun fact(c: Context, key: String): String? = sp(c).getString("f_$key", null)

    fun remember(c: Context, key: String, value: String, note: String) {
        sp(c).edit().putString("f_$key", value).apply()
        // AI 用のノートにも残す(同じ項目は書きかえる)
        val store = ChatStore(c)
        val lines = store.notebook.lines().filter { it.isNotBlank() && !it.startsWith("・$note：") }
        store.notebook = (lines + "・$note：$value").joinToString("\n")
    }

    private fun used(c: Context, id: String) = sp(c).contains("t_$id")
    private fun markUsed(c: Context, id: String) = sp(c).edit().putString("t_$id", LocalDate.now().toString()).apply()
    fun shownToday(c: Context, id: String) = used(c, id)
    private fun usedToday(c: Context, id: String) = sp(c).getString("t_$id", null) == LocalDate.now().toString()

    /** 今日リリから話しかけた回数 */
    fun countToday(c: Context): Int =
        if (sp(c).getString("count_date", "") == LocalDate.now().toString()) sp(c).getInt("count", 0) else 0

    fun lastAt(c: Context) = sp(c).getLong("last_at", 0L)

    fun markShown(c: Context, t: Talk) {
        markUsed(c, t.id)
        if (t.id.startsWith("care_insight_")) sp(c).edit().putString("insight_day", LocalDate.now().toString()).apply()
        val n = countToday(c) + 1
        sp(c).edit().putString("count_date", LocalDate.now().toString()).putInt("count", n).putLong("last_at", System.currentTimeMillis()).apply()
    }

    // ---------- 話題をえらぶ ----------
    fun next(c: Context, name: String): Talk? {
        cares(c, name).firstOrNull { !used(c, it.id) }?.let { return it }
        followUps(c).firstOrNull { !used(c, it.id) }?.let { return it }
        if (Random.nextInt(3) == 0) callbacks(c, name).firstOrNull { !usedToday(c, it.id) }?.let { return it }
        // あなたのことを聞くのは 1 日 2 つまで
        val askedToday = QUESTIONS.count { usedToday(c, it.id) }
        if (askedToday < 2) QUESTIONS.firstOrNull { !used(c, it.id) }?.let { return it }
        return LILI_STORIES.filter { !usedToday(c, it.id) }.randomOrNull()
    }

    /**
     * 気づかい: 寝不足・夜ふかし・スマホの見すぎ・帰りがおそい・調子が悪い・寒い/雨・お金・ごはん抜き…
     * アプリが知っていることから「あれ？」に気づいて、先に声をかける。どれも1日1回まで。
     */
    fun cares(c: Context, name: String): List<Talk> {
        val out = ArrayList<Talk>()
        val prefs = Prefs(c)
        val today = LocalDate.now()
        val now = LocalTime.now()
        val hour = now.hour
        val rhythm = runCatching { Routine.history(c, 2)[today] }.getOrNull()

        // 夜ふかし(0〜3時にさわっている)
        if (hour in 0..3) {
            out += Talk("care_late_$today", "${name}、まだ起きてたんですか…？眠れないですか？", listOf(
                Reply("眠れない", "そっか…じゃあ、眠くなるまでここにいますね。画面は暗くして、目をとじるだけでもちがいますよ。"),
                Reply("やることがある", "えらいけど…無理は禁物です！終わったらすぐ寝るって約束ですよ？"),
                Reply("もう寝る", "えへへ、おやすみなさい。あったかくして寝てくださいね♪"),
            ))
        }
        // 寝不足(ゆうべ5時間半より少ない)
        rhythm?.sleepMinutes?.let { m ->
            if (m in 60 until 330 && hour in 6..14) {
                val h = m / 60; val mm = m % 60
                out += Talk("care_sleep_$today", "${name}、ゆうべ${h}時間${if (mm > 0) "${mm}分" else ""}くらいしか寝てないみたいです…。眠くないですか？", listOf(
                    Reply("眠い", "ですよね…今日は早めに寝ましょう！お昼に少し目をとじるのもおすすめです。"),
                    Reply("大丈夫", "ならよかったです！でも、今夜はちゃんと寝てくださいね。見張ってますから！"),
                    Reply("忙しくて", "おつかれさまです…がんばりすぎないでくださいね。わたし、応援してます！"),
                ))
            }
        }
        // 帰りがおそい(20時半より後に帰ってきた)
        rhythm?.back?.let { b ->
            if (b >= 20 * 60 + 30 && hour >= 20 && now.hour * 60 + now.minute - b in 0..120) {
                out += Talk("care_back_$today", "おかえりなさい、${name}。今日おそかったですね…おつかれさまでした。", listOf(
                    Reply("つかれた", "よしよし…ごはん食べて、お風呂入って、今日はもう休みましょ。"),
                    Reply("まあまあ", "えらいです！ゆっくりしてくださいね♪"),
                    Reply("楽しかった", "それならよかったです！あとでお話聞かせてくださいね♪"),
                ))
            }
        }
        // 調子が悪いと教えてくれた日
        if (prefs.careCondition && hour >= 12) {
            val d = ConditionStore(c).get()
            val low = listOfNotNull(d.body, d.mood).minOrNull()
            if (low != null && low <= 2) out += Talk("care_cond_$today", "${name}、朝しんどいって言ってましたけど…今はどうですか？", listOf(
                Reply("少しよくなった", "よかったぁ…！でも、今日はやさしめにいきましょうね。"),
                Reply("まだしんどい", "そっか…無理しないで、できることだけで十分です。わたし、ここにいますからね。"),
                Reply("話を聞いて", "はいっ、なんでも聞きます！チャットで話しかけてくださいね。"),
            ))
        }
        // スマホを長く見ている(20時以降で5時間以上)
        if (hour >= 20) {
            val total = runCatching { ScreenTime.today(c).sumOf { it.second } }.getOrDefault(0L)
            if (total >= 5 * 3_600_000L) out += Talk("care_screen_$today", "今日スマホ${ScreenTime.hm(total)}も見てますよ…目、つかれてないですか？", listOf(
                Reply("つかれた", "ですよね…少し遠くを見て、目をとじて休ませてあげてください。"),
                Reply("大丈夫", "ほんとですか〜？寝る前は少し休ませてあげてくださいね。"),
            ))
        }
        // 寒い日・雨の日(朝)
        WeatherRepository.cachedToday(prefs)?.let { w ->
            if (hour in 6..10) {
                if (w.isRainy || w.rainChance >= 60) out += Talk("care_rain_$today", "今日は雨みたいです。傘、持ちました？ぬれないように気をつけてくださいね。", listOf(
                    Reply("持った", "えらいです！いってらっしゃい♪"),
                    Reply("忘れてた", "あぶなかった〜！言ってよかったです。"),
                ))
                else if (w.min <= 5) out += Talk("care_cold_$today", "今日は${w.min.toInt()}℃まで下がるみたいです…あったかくしてくださいね！", listOf(
                    Reply("ありがとう", "えへへ、かぜひかないでくださいね♪"),
                    Reply("寒いの苦手", "わかります…マフラーと手ぶくろ、忘れずに！"),
                ))
            }
        }
        // お金(予算の9割をこえた)
        if (prefs.careMoney) {
            val m = MoneyStore(c)
            val budget = m.monthlyBudget
            if (budget > 0 && m.monthTotal() >= budget * 9 / 10 && today.dayOfMonth < 25) {
                out += Talk("care_money_${today.year}_${today.monthValue}", "${name}、今月のお金、予算の9割くらいまで来ちゃってます…。あとちょっと、一緒に気をつけましょ！", listOf(
                    Reply("わかった", "はいっ！わたしも見守りますね。むだづかい見つけたら言いますよ？"),
                    Reply("必要だった", "そういう月もありますよね。責めてないですよ、えへへ。"),
                ))
            }
        }
        // ごはん(15時までにお昼の記録がない。ふだん記録している人だけ)
        if (prefs.careCalorie && hour in 15..17) {
            val cal = CalorieStore(c)
            if (cal.todayEntries().none { it.meal == Meal.LUNCH } && cal.todayEntries().isNotEmpty()) {
                out += Talk("care_lunch_$today", "${name}、お昼ごはん食べました？記録がないから気になっちゃって…", listOf(
                    Reply("食べた", "よかった！記録わすれですね、えへへ。"),
                    Reply("食べてない", "えーっ！少しでもいいから何か食べてください〜！"),
                    Reply("時間なかった", "いそがしかったんですね…夜はしっかり食べましょうね。"),
                ))
            }
        }
        // データをまたいだ気づき(1日1つまで。同じ気づきは2週間あける)
        if (hour in 12..21 && sp(c).getString("insight_day", "") != today.toString()) {
            val period = today.toEpochDay() / 14
            Insights.find(c, name).firstOrNull { !used(c, "care_insight_${it.key}_$period") }?.let { ins ->
                out += Talk("care_insight_${ins.key}_$period", ins.line, listOf(
                    Reply("たしかに", "でしょ？わたし、ちゃんと見てるんですから！えへへ"),
                    Reply("気をつける", "はいっ！わたしも一緒に気をつけますね。むりはしなくていいですよ♪"),
                    Reply("そうかな？", "あれ、ちがいました？まだデータが少ないのかも…また見ておきますね！"),
                    Reply(NOTE_CHIP, ""),
                ))
            }
        }
        // 1週間まとめ(日曜の夜)
        if (today.dayOfWeek == java.time.DayOfWeek.SUNDAY && hour in 18..22) {
            val w = Insights.week(c, name)
            if (w.hasData) out += Talk("care_week_$today", w.say, listOf(
                Reply(NOTE_CHIP, ""),
                Reply("ありがとう", "えへへ、来週も一緒にがんばりましょうね♪"),
            ))
        }
        // 金曜の夜・月曜の朝
        if (today.dayOfWeek == java.time.DayOfWeek.FRIDAY && hour >= 19) out += Talk("care_fri_$today", "${name}、今週もおつかれさまでした！がんばりましたね♪", listOf(
            Reply("ありがとう", "えへへ、週末はゆっくりしてくださいね！"),
            Reply("つかれた", "よしよし…今夜はなんにもしなくていいですからね。"),
        ))
        if (today.dayOfWeek == java.time.DayOfWeek.MONDAY && hour in 7..10) out += Talk("care_mon_$today", "月曜日ですね…ちょっとだるいですよね。むりしすぎず、いきましょう！", listOf(
            Reply("がんばる", "その意気です！わたしも応援してます、フレー！"),
            Reply("行きたくない", "わかります…でも、帰ってきたらいっぱいほめますから！"),
        ))
        return out
    }

    /** 記録の「その後」 */
    private fun followUps(c: Context): List<Talk> {
        val out = ArrayList<Talk>()
        val now = LocalTime.now()
        val today = LocalDate.now()
        // 予定: 今日の終わった予定、きのうの予定
        ScheduleStore(c).all().filter { p ->
            (p.date == today && p.time != null && p.time.plusMinutes(90) < now) || p.date == today.minusDays(1)
        }.forEach { p ->
            out += Talk("plan_${p.id}", "そういえば「${p.title}」、どうでした？", listOf(
                Reply("よかった", "よかったです！おつかれさまでした♪"),
                Reply("まあまあ", "まあまあ…でも、ちゃんとこなしてえらいです！"),
                Reply("いまいち", "そっか…よしよし。今日はゆっくりしましょうね。"),
            ))
        }
        // ごはん: お昼のあと(14時〜)にお昼の1品、夜は 21 時〜に夜ごはん
        val meals = CalorieStore(c).todayEntries()
        val hour = now.hour
        val pick = when {
            hour in 14..17 -> meals.lastOrNull { it.meal == Meal.LUNCH }
            hour >= 21 -> meals.lastOrNull { it.meal == Meal.DINNER }
            else -> null
        }
        pick?.let { e ->
            val food = e.name.substringBefore("（").take(12)
            out += Talk("meal_${today}_${e.meal}", "${e.meal.label}の${food}、おいしかったですか？", listOf(
                Reply("おいしかった", "いいなぁ…わたしも食べてみたいです♪", "good_food" to food),
                Reply("ふつう", "ふつうの日も大事ですよね。ちゃんと食べてえらいです！"),
                Reply("いまいち", "あらら…次はおいしいものにしましょうね！"),
            ))
        }
        // 歩数: たくさん歩いた日
        val steps = StepCounter.today(c)
        if (steps >= 8000 && hour >= 15) {
            out += Talk("steps_$today", "今日${"%,d".format(steps)}歩も歩いてますね！どこか行ってたんですか？", listOf(
                Reply("お出かけ", "いいですね〜！楽しかったですか？今度お話聞かせてくださいね♪"),
                Reply("仕事・学校", "おつかれさまでした！足、もみもみしましょうか？まかせてください！"),
                Reply("散歩", "お散歩、気持ちいいですよね。わたしもついていきたいです！"),
            ))
        }
        // お金: カフェ
        MoneyStore(c).monthEntries().lastOrNull {
            it.memo.contains(Regex("カフェ|スタバ|コーヒー|ドトール|タリーズ")) &&
                java.time.Instant.ofEpochMilli(it.time).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == today
        }?.let {
            out += Talk("cafe_$today", "今日カフェに行ったんですね♪ なに飲んだんですか？", listOf(
                Reply("コーヒー", "大人ですね…！わたし、苦いのはちょっと苦手です", "cafe" to "コーヒー"),
                Reply("甘いの", "わかります！甘いのって幸せになりますよね♪", "cafe" to "甘い飲み物"),
                Reply("お茶", "お茶もいいですよね。ほっとします。", "cafe" to "お茶"),
            ))
        }
        return out
    }

    /** 覚えたことを話に出す */
    private fun callbacks(c: Context, name: String): List<Talk> {
        val out = ArrayList<Talk>()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        fact(c, "food")?.let { f ->
            if (hour in 11..12 || hour in 17..19) out += Talk("cb_food", "${name}、ごはんどうします？好きって言ってた${f}とか…♪", listOf(
                Reply("それいい", "やった！じゃあ今日は${f}の日ですね♪"),
                Reply("今日はちがう", "そっかぁ。なに食べたか、あとで教えてくださいね！"),
            ))
        }
        fact(c, "pet")?.let { p ->
            if (p != "どっちも") out += Talk("cb_pet", "さっき${p}の動画を見て、${name}のこと思い出しました。${p}派でしたよね？", listOf(
                Reply("そう！", "えへへ、ちゃんと覚えてますよ♪"),
                Reply("最近は変わった", "えっ、そうなんですか！？…覚えなおしますね。"),
            ))
        }
        fact(c, "chrono")?.let { t ->
            if (t == "夜型" && hour >= 23) out += Talk("cb_night", "夜型の${name}でも、今日はそろそろ寝ませんか…？わたし、ちょっと眠いです…", listOf(
                Reply("もう寝る", "えへへ、おやすみなさい。いい夢を♪"),
                Reply("もうちょっと", "もう…じゃあ、あと少しだけですよ？"),
            ))
        }
        fact(c, "stress")?.let { s ->
            out += Talk("cb_stress", "最近つかれてないですか？${s}でリフレッシュするって言ってましたよね。", listOf(
                Reply("大丈夫", "よかった！でも無理はしないでくださいね。"),
                Reply("ちょっとつかれた", "よしよし…今日は${s}の時間にしましょ。わたしが見守ってます！"),
            ))
        }
        return out.shuffled()
    }

    /** あなたのことを聞く(1つずつ、1日2つまで) */
    private val QUESTIONS = listOf(
        Talk("q_food", "ねえねえ、聞いてもいいですか？好きな食べものってなんですか？", listOf(
            Reply("ラーメン", "ラーメン！あったかくておいしいですよね♪ 覚えておきます！", "food" to "ラーメン"),
            Reply("お寿司", "お寿司いいですね〜！わたしはたまごが好きです。", "food" to "お寿司"),
            Reply("お肉", "お肉！元気が出ますよね。覚えました！", "food" to "お肉"),
            Reply("甘いもの", "わかりますっ！甘いものは正義です♪", "food" to "甘いもの"),
        )),
        Talk("q_pet", "突然ですけど…犬派ですか？猫派ですか？", listOf(
            Reply("犬", "犬派なんですね！しっぽふりふり、かわいいですよね♪", "pet" to "犬"),
            Reply("猫", "猫派！わたしも猫、大好きです。気まぐれなところが…えへへ", "pet" to "猫"),
            Reply("どっちも", "欲ばりさんですね♪ でも、わかります！", "pet" to "どっちも"),
        )),
        Talk("q_holiday", "お休みの日って、なにしてることが多いですか？", listOf(
            Reply("家でゆっくり", "おうち時間、いいですよね。わたしもお茶いれますね♪", "holiday" to "家でゆっくり"),
            Reply("出かける", "アクティブですね！どこに行ったか、また教えてください！", "holiday" to "出かける"),
            Reply("ゲーム", "ゲーム！今度わたしにも見せてくださいね。", "holiday" to "ゲーム"),
            Reply("寝てる", "寝るのも大事です！…わたしもお昼寝したいです。", "holiday" to "寝てる"),
        )),
        Talk("q_chrono", "朝型ですか？夜型ですか？", listOf(
            Reply("朝型", "朝型さん！かっこいいです。朝のあいさつ、がんばりますね♪", "chrono" to "朝型"),
            Reply("夜型", "夜型さんですね…ちゃんと寝てくださいね？見張ってますからね！", "chrono" to "夜型"),
            Reply("どっちでもない", "その日しだい、ってことですね。覚えておきます！", "chrono" to "どっちでもない"),
        )),
        Talk("q_drink", "いつもよく飲むものってなんですか？", listOf(
            Reply("コーヒー", "コーヒー派なんですね。飲みすぎには気をつけてくださいね♪", "drink" to "コーヒー"),
            Reply("お茶", "お茶、いいですよね。わたしも好きです！", "drink" to "お茶"),
            Reply("ジュース", "ジュース！甘いのおいしいですよね〜", "drink" to "ジュース"),
            Reply("水", "お水！からだにいちばんやさしいですね。えらいです♪", "drink" to "水"),
        )),
        Talk("q_stress", "つかれた時って、どうやってリフレッシュしてます？", listOf(
            Reply("寝る", "寝るのがいちばんですよね。おやすみの時間、守りましょ！", "stress" to "寝る"),
            Reply("食べる", "おいしいもの食べると元気出ますよね♪", "stress" to "おいしいものを食べる"),
            Reply("動画", "動画、いいですね。おすすめあったら教えてください！", "stress" to "動画を見る"),
            Reply("体を動かす", "かっこいい…！わたしも一緒にストレッチします！", "stress" to "体を動かす"),
        )),
        Talk("q_season", "好きな季節ってありますか？", listOf(
            Reply("春", "春！ぽかぽかで、お花見もいいですよね♪", "season" to "春"),
            Reply("夏", "夏！アイスがおいしい季節ですね〜", "season" to "夏"),
            Reply("秋", "秋！ごはんがおいしい季節です。じゅるり…", "season" to "秋"),
            Reply("冬", "冬！こたつでぬくぬく、いいですよね♪", "season" to "冬"),
        )),
    )

    /** リリ自身の話 */
    private val LILI_STORIES = listOf(
        Talk("s_cat", "聞いてください！さっき窓の外に猫がいたんです。目が合ったら逃げられちゃいました…", listOf(
            Reply("かわいい", "ですよね！今度は仲良くなれるようにがんばります♪"),
            Reply("ドンマイ", "うぅ…なぐさめてくれてありがとうございます。"),
        )),
        Talk("s_cook", "わたし、料理の練習してるんです。今日はたまご焼きに挑戦しました！…ちょっとこげました。", listOf(
            Reply("食べたい", "えへへ、上手になったら作ってあげますね♪"),
            Reply("がんばれ", "はいっ、がんばります！"),
        )),
        Talk("s_sleep", "ふぁ…ちょっと眠くなってきちゃいました。メイドなのに、いけませんね。", listOf(
            Reply("休んでいいよ", "やさしい…！じゃあ、ちょっとだけ…えへへ"),
            Reply("がんばれ", "はっ！起きました！がんばります！"),
        )),
        Talk("s_run", "よーし！今日は朝からストレッチしました！体がぽかぽかです♪", listOf(
            Reply("えらい", "えへへ、ほめられちゃいました！一緒にやりましょうよ〜！"),
            Reply("元気だね", "はいっ！元気だけは負けません！"),
        )),
        Talk("s_help", "なにか手伝えることないですか？なんでも言ってください、まかせてください！", listOf(
            Reply("じゃあ応援して", "はいっ！フレー、フレー！ぜったいできます！"),
            Reply("今は大丈夫", "了解です！いつでも呼んでくださいね、すぐ飛んできますから！"),
        )),
        Talk("s_clean", "今日はお部屋のおそうじをしてました。すみっこのほこり、ぜんぶやっつけました！", listOf(
            Reply("えらい", "えへへ、ほめられちゃいました♪"),
            Reply("うちもやって", "まかせてください！…って、画面の中からだと届かないですね。"),
        )),
        Talk("s_song", "ふんふふ〜ん♪ …あっ、聞こえてました！？はずかしいです…", listOf(
            Reply("もっと聞きたい", "も、もう…またこんどです！"),
            Reply("上手", "ほんとですか！？えへへ、うれしいです♪"),
        )),
        Talk("s_stars", "夜になったら、星を見るのが好きなんです。今日は見えるかなぁ。", listOf(
            Reply("一緒に見よう", "ほんとですか！？約束ですよ♪"),
            Reply("曇りかも", "そっかぁ…じゃあ、明日に期待です！"),
        )),
    )
}
