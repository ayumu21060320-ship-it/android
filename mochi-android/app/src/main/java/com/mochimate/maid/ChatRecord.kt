package com.mochimate.maid

import android.content.Context
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * チャットで言ったことから「記録できること」を見つける(お金・ごはん・体重・予定・やること)。
 * メイドなので、聞かずにつけておく。まちがっていた時のために「取り消す」を用意する。
 */
object ChatRecord {

    /** 記録したあとのリリのひと言と、取り消す方法 */
    data class Done(val message: String, val undo: () -> Unit)
    /** save を呼ぶと記録する */
    data class Suggestion(val ask: String, val save: () -> Done)

    /**
     * 分類の直し:「さっきのセブン、日用品だった」「今のは交通にして」など。
     * いちばん最近(24時間以内)の支出か、お店の名前が出てきた支出を直して、そのお店の分類として覚える。
     */
    private fun correction(c: Context, text: String): Suggestion? {
        val cats = MoneyStore.EXPENSE_CATS.map { it.name } + listOf("固定費", "サブスク")
        val cat = cats.filter { text.contains(it) }.maxByOrNull { it.length } ?: return null
        if (!Regex("だった|に直して|になおして|に変えて|にかえて|にして|じゃなくて|じゃない|です$|だよ$|の間違い|のまちがい").containsMatchIn(text)) return null
        val store = MoneyStore(c)
        val now = System.currentTimeMillis()
        val recent = store.monthEntries().filter { !it.income && it.autoFrom != MoneyStore.FIXED && now - it.time < 24 * 3_600_000L }.sortedByDescending { it.time }
        val target = recent.firstOrNull { it.memo.length >= 2 && text.contains(it.memo.take(6)) }
            ?: if (Regex("さっき|今の|いまの|それ|あれ|最後|前の|直前").containsMatchIn(text)) recent.firstOrNull() else null
        target ?: return null
        val newCat = MoneyStore.normalizeCat(cat)
        if (target.category == newCat) return null
        return Suggestion("") {
            val oldLearned = store.learned(target.memo)
            store.setCategory(target.time, newCat)
            val name = target.memo.ifBlank { target.autoFrom ?: "さっきの支払い" }
            Done("${name}の${MoneyStore.yen(target.amount)}、${newCat}に直しておきました！" + if (target.memo.length >= 2) "次から${target.memo}は${newCat}でつけますね" else "") {
                store.setCategory(target.time, target.category, learn = false)
                store.learn(target.memo, oldLearned)
            }
        }
    }

    /**
     * 会話から今日の体調・気分をつける(「疲れた」「今日は元気！」「うれしい」など)。
     * 打ち消し(「疲れてない」)や質問はつけない。記録とは別に呼ぶ。
     */
    fun condition(c: Context, raw: String): Suggestion? {
        val t = raw.trim()
        if (t.endsWith("？") || t.endsWith("?") || t.length > 80) return null
        fun hit(re: String) = Regex(re).find(t)?.let { m -> !Regex("^[^。、！!]{0,6}(ない|なかった|じゃない)").containsMatchIn(t.substring(m.range.last + 1)) } == true
        var body: Int? = null
        var mood: Int? = null
        when {
            hit("熱|風邪|かぜ引|体調(が)?悪") -> body = 1
            hit("疲れ|つかれ|だる|しんど|眠い|ねむい|頭痛|頭(が)?いた") -> body = 2
            hit("絶好調") -> { body = 5; mood = 5 }
            hit("元気|体調(が)?いい|調子(が)?いい") -> body = 4
        }
        when {
            hit("最悪") -> mood = 1
            hit("落ち込|悲しい|かなしい|つらい|辛い|イライラ|いらいら|へこ|凹ん") -> mood = 2
            hit("最高") -> mood = 5
            hit("うれしい|嬉しい|楽しい|たのしい|よかった|やった！|うまくいった") -> mood = 4
        }
        if (body == null && mood == null) return null
        val store = ConditionStore(c)
        val before = store.get()
        val nb = body ?: before.body
        val nm = mood ?: before.mood
        if (nb == before.body && nm == before.mood) return null
        val prefs = Prefs(c)
        return Suggestion("") {
            store.set(nb, nm)
            if (!prefs.careCondition) prefs.careCondition = true
            val words = listOfNotNull(
                body?.let { "体調" + when (it) { 1 -> "わるい"; 2 -> "つかれ気味"; 4 -> "いい"; else -> "絶好調" } },
                mood?.let { "気分" + when (it) { 1 -> "最悪"; 2 -> "しずみ気味"; 4 -> "いい"; else -> "最高" } },
            )
            CareLog.add(c, "会話から今日の調子をつけました（${words.joinToString("・")}）")
            Done("今日の調子、${words.joinToString("・")}でつけておきますね") { store.set(before.body, before.mood) }
        }
    }

    /** 食品の一覧にない食事: AI で見積もる。AI がなければ、知っているお店の1食の目安 */
    /** 「昨日」「おととい」の話なら、その日の日付(なければ今日) */
    fun dayOf(text: String): LocalDate = when {
        Regex("一昨日|おととい").containsMatchIn(text) -> LocalDate.now().minusDays(2)
        Regex("昨日|きのう|昨晩|昨夜|ゆうべ|前日").containsMatchIn(text) -> LocalDate.now().minusDays(1)
        else -> LocalDate.now()
    }

    /** つける時刻: 今日なら今、ほかの日ならその食事の時間 */
    private fun baseOf(day: LocalDate, meal: Meal): Long = if (day == LocalDate.now()) System.currentTimeMillis()
        else day.atTime(mealHour(meal), 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 食事の時間帯の時刻(昨日の分をつける時に使う) */
    private fun mealHour(m: Meal) = when (m) { Meal.BREAKFAST -> 8; Meal.LUNCH -> 12; Meal.DINNER -> 19; else -> 15 }

    /**
     * 「昨日の話だよ」「前日のこと」: さっき(3時間以内に)今日の分としてつけた食事とお金を、その日につけ直す。
     */
    fun dateCorrection(c: Context, raw: String): Suggestion? {
        if (!Regex("(昨日|きのう|前日|一昨日|おととい)(の話|のこと|の分|のやつ|だった|だよ|です|でした|だって|なんだ|の)").containsMatchIn(raw)) return null
        if (Regex("\\d+円|食べた|たべた|飲んだ").containsMatchIn(raw)) return null // 新しい記録の話は detect の方で
        val day = dayOf(raw)
        if (day == LocalDate.now()) return null
        val now = System.currentTimeMillis()
        val cal = CalorieStore(c)
        val foods = cal.todayEntries().filter { now - it.time < 3 * 3_600_000L }
        val money = MoneyStore(c)
        val pays = money.monthEntries().filter { it.autoFrom == null && !it.income && now - it.time < 3 * 3_600_000L }
        if (foods.isEmpty() && pays.isEmpty()) return null
        return Suggestion("") {
            val z = java.time.ZoneId.systemDefault()
            val movedFood = foods.map { e ->
                cal.removeByTime(e.time)
                val t = day.atTime(mealHour(e.meal), 0).atZone(z).toInstant().toEpochMilli() + (e.time % 1000)
                e.copy(time = t).also { cal.addOn(it, day) }
            }
            val movedPay = pays.map { e ->
                money.removeByTime(e.time)
                val t = day.atTime(12, 0).atZone(z).toInstant().toEpochMilli() + (e.time % 1000)
                e.copy(time = t).also { money.add(it) }
            }
            val what = (movedFood.map { it.name.substringBefore("（") } + movedPay.map { MoneyStore.yen(it.amount) }).joinToString("・")
            val dayName = if (day == LocalDate.now().minusDays(1)) "昨日" else "${day.monthValue}/${day.dayOfMonth}"
            Done("${dayName}のことだったんですね！${dayName}の分につけ直しておきました（$what）") {
                movedFood.forEach { m -> cal.removeOn(m.time, day); cal.add(foods.first { it.time % 1000 == m.time % 1000 }) }
                movedPay.forEach { m -> money.removeByTime(m.time); money.add(pays.first { it.time % 1000 == m.time % 1000 }) }
            }
        }
    }

    /**
     * 食事の直し:「昼ごはんだって」「夜じゃなくて昼」→ さっきつけた食事を昼ごはんに。「400kcalだった」→ カロリーを直す。
     * 直すのは、いちばん最近(3時間以内)につけたひとまとまり。
     */
    fun mealCorrection(c: Context, raw: String): Suggestion? {
        val t = VoiceParser.normalize(raw)
        val store = CalorieStore(c)
        val now = System.currentTimeMillis()
        // 料理の名前が出てきたら、今日の記録からその料理を(時間がたっていても)。なければ、いちばん最近のひとまとまり
        val allToday = store.todayEntries()
        val named = allToday.filter { e -> e.name.substringBefore("（").let { n -> n.length >= 2 && t.contains(n.take(6)) } }
        val today = allToday.filter { now - it.time < 3 * 3_600_000L }
        if (named.isEmpty() && today.isEmpty()) return null
        val batch = named.ifEmpty { val lastTime = today.maxOf { it.time }; today.filter { lastTime - it.time < 60_000L } }
        // カロリーの直し
        Regex("(\\d{2,4})\\s*(kcal|キロカロリー|カロリー)").find(t)?.let { m ->
            if (!Regex("だった|だよ|です|でした|だって|に直して|になおして|じゃない|の間違い|が正しい").containsMatchIn(t)) return@let
            val k = m.groupValues[1].toInt().takeIf { it in 1..5000 } ?: return null
            val target = batch.firstOrNull { e -> t.contains(e.name.substringBefore("（").take(4)) } ?: batch.maxByOrNull { it.kcal }!!
            return Suggestion("") {
                val ratio = if (target.kcal > 0) k.toDouble() / target.kcal else 1.0
                store.replace(target.time, target.copy(kcal = k, p = target.p * ratio, f = target.f * ratio, c = target.c * ratio))
                MealPhoto.teach(c, target.name, k) // 次からこの値を使う
                Done("「${target.name.substringBefore("（")}」を${k}kcalに直しておきました！次からこの数字でつけますね") { store.replace(target.time, target) }
            }
        }
        // 朝・昼・夜の直し
        val meal = when {
            Regex("朝(ごはん|ご飯|食)?").containsMatchIn(t) -> Meal.BREAKFAST
            Regex("昼(ごはん|ご飯|食)?|お昼|ランチ").containsMatchIn(t) -> Meal.LUNCH
            Regex("夜(ごはん|ご飯)?|晩(ごはん|ご飯)?|夕(ごはん|ご飯|飯|食)").containsMatchIn(t) -> Meal.DINNER
            Regex("おやつ|間食").containsMatchIn(t) -> Meal.SNACK
            else -> return null
        }
        if (!Regex("だって|だよ$|です$|でした|の間違い|のまちがい|にして|に直して|になおして|じゃなくて|じゃない|だった$").containsMatchIn(t)) return null
        val wrong = batch.filter { it.meal != meal }.ifEmpty { return null }
        return Suggestion("") {
            wrong.forEach { store.replace(it.time, it.copy(meal = meal)) }
            Done("${wrong.joinToString("・") { it.name.substringBefore("（") }}を、${meal.label}に直しておきました！") {
                wrong.forEach { store.replace(it.time, it) }
            }
        }
    }

    /**
     * 「30分後に洗濯物を取りこむって教えて」「1時間後に起こして」: 時間がたったら、リリから知らせに来る。
     */
    fun reminder(c: Context, raw: String): Suggestion? {
        val t = VoiceParser.normalize(raw)
        val m = Regex("(\\d+)(分|時間)(半)?(後|ご)").find(t) ?: return null
        if (!Regex("教えて|知らせて|起こして|声(を)?かけて|リマインド|思い出させて|言って|呼んで").containsMatchIn(t)) return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        var mins = if (m.groupValues[2] == "時間") n * 60 else n
        if (m.groupValues[3] == "半") mins += 30
        if (mins !in 1..(24 * 60)) return null
        val title = t.replace(m.value, "")
            .replace(Regex("(って|と)?(教えて|知らせて|起こして|声(を)?かけて|リマインドして|リマインド|思い出させて|言って|呼んで)(ね|ください|くれる|ほしい|ちょうだい)?[!！。]*$"), "")
            .replace(Regex("^[にのでは、]+|[にのでは、]+$"), "").trim().ifEmpty { if (t.contains("起こして")) "起きる" else "お知らせ" }.take(30)
        val at = java.time.LocalDateTime.now().plusMinutes(mins.toLong())
        return Suggestion("") {
            val id = System.currentTimeMillis()
            ScheduleStore(c).put(Plan(id, title, at.toLocalDate(), at.toLocalTime().withSecond(0).withNano(0), 0))
            ScheduleAlarm.schedule(c)
            val when_ = if (mins >= 60) "${mins / 60}時間" + (if (mins % 60 > 0) "${mins % 60}分" else "") else "${mins}分"
            Done("わかりました！${when_}後（${"%d:%02d".format(at.hour, at.minute)}）に「$title」って声をかけますね") { ScheduleStore(c).remove(id); ScheduleAlarm.schedule(c) }
        }
    }

    private val MENU_WORDS = Regex("定食|丼|セット|ランチ|ラーメン|そば|うどん|カレー|バーガー|寿司|ご飯|ごはん|食べ")

    /** 食事をつけた時のリリのひと言。お店のサイトで調べた時は、そう伝える */
    private fun mealLine(c: Context, meal: Meal, items: List<FoodEntry>, kcal: Int, site: Boolean, day: LocalDate = LocalDate.now()): String {
        val names = items.joinToString("・") { it.name.substringBefore("（") }
        val store = AutoMeal.chainIn(names)?.first
        val dn = when (day) { LocalDate.now() -> ""; LocalDate.now().minusDays(1) -> "昨日の"; LocalDate.now().minusDays(2) -> "おとといの"; else -> "${day.monthValue}/${day.dayOfMonth}の" }
        return if (site) "${store ?: "お店"}のサイトで見てみたら、${names}は約${kcal}kcalでした。${dn}${meal.label}につけておきました♪"
        else RecordSay.meal(meal, items.map { it.name }, kcal, false, dn)
    }

    /** 公式サイトで調べた値かどうか(リリのひと言を変える) */
    private var lastFromSite = false

    private fun estimate(c: Context, text: String, meal: Meal, base: Long): List<FoodEntry>? {
        lastFromSite = false
        MealPhoto.estimateText(c, text)?.let { items ->
            lastFromSite = items.any { it.fromSite }
            return items.mapIndexed { i, it -> FoodEntry(it.name, it.kcal, base + i, meal, 0.0, it.p, it.f, it.c) }
        }
        val chain = AutoMeal.chainIn(text) ?: return null
        return listOf(FoodEntry("${chain.first}の食事（だいたい）", chain.second, base, meal))
    }

    /**
     * 記録のいちばんの入口。AI があれば記録係(RecordAgent)が会話の流れから判断して実行する。
     * なければ、決まった言い方のルールで動く。メインスレッドでは呼ばない。
     * AI が判断した時は、体調も含めて全部やるので condition() は呼ばなくていい(usedAgent が true)。
     */
    @Volatile var usedAgent = false
        private set

    fun detectAll(c: Context, raw: String): List<Suggestion> {
        usedAgent = false
        RecordAgent.run(c, raw.trim())?.let { r ->
            usedAgent = true
            if (r.messages.isEmpty()) return emptyList()
            // 実行はもう済んでいるので、save はその結果を返すだけ
            return listOf(Suggestion("") { Done(r.messages.joinToString("\n"), r.undo) })
        }
        return listOfNotNull(detect(c, raw), condition(c, raw))
    }

    /** 時間がかかることがある(食品をさがす)ので、メインスレッドでは呼ばない */
    fun detect(c: Context, raw: String): Suggestion? {
        val text = raw.trim()
        // 質問やお願い(「〜かな？」「〜して」)は記録しない
        if (text.endsWith("？") || text.endsWith("?") || text.length > 80) return null
        val prefs = Prefs(c)
        correction(c, text)?.let { return it }
        dateCorrection(c, text)?.let { return it }
        mealCorrection(c, text)?.let { return it }
        reminder(c, text)?.let { return it }
        // 「大戸屋でチキンかあさん煮定食」のように、食べたと言わなくても外食のメニューなら食事としてつける
        val parsed = VoiceParser.parse(text)
        if (parsed is VoiceParser.Result.Unknown && AutoMeal.chainIn(text) != null && Regex("定食|丼|セット|ランチ|ラーメン|そば|うどん|カレー|バーガー|寿司|ご飯|ごはん").containsMatchIn(text)) {
            // 「昨日の夜」「お昼」などがあればその日・その食事に
            val (cm, cd) = RecordAgent.cue(text)
            val meal = cm ?: Meal.now()
            val day = cd ?: LocalDate.now()
            val items = estimate(c, text, meal, baseOf(day, meal)) ?: return null
            val kcal = items.sumOf { it.kcal }
            val site = lastFromSite
            return Suggestion("") {
                val s = CalorieStore(c); items.forEach { if (day == LocalDate.now()) s.add(it) else s.addOn(it, day) }
                if (!prefs.careCalorie) prefs.careCalorie = true
                Done(mealLine(c, meal, items, kcal, site, day)) { val st = CalorieStore(c); items.forEach { st.removeOn(it.time, day) } }
            }
        }
        return when (val r = parsed) {
            is VoiceParser.Result.Money -> {
                if (!Regex("使った|払った|買った|かかった|払いました|使いました|買いました|でした|だった|円$").containsMatchIn(VoiceParser.normalize(text))) return null
                // よく知られた外食のお店なら「外食」に
                val cat = if (AutoMeal.chainIn(text) != null && r.category == "その他") "外食" else MoneyStore.cat(r.category).name
                val memo = r.memo
                // メニュー名まで言っていたら、ここで(裏で)お店のサイトを調べておく。保存は押した時
                val dining = cat == "外食" || AutoMeal.chainIn(text) != null
                val day = dayOf(text)
                val mealNow = RecordAgent.cue(text).first ?: Meal.now()
                val looked = if (dining && MENU_WORDS.containsMatchIn(text)) estimate(c, text, mealNow, baseOf(day, mealNow) + 7) else null
                val lookedSite = lastFromSite
                Suggestion("${"%,d".format(r.amount)}円（${memo.ifEmpty { cat }}）、家計簿につけておきますか？") {
                    // 「昨日」の話なら昨日の日付で
                    val t = if (day == LocalDate.now()) System.currentTimeMillis()
                        else day.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() + System.currentTimeMillis() % 1000
                    // PayPay などの通知で、もう自動でつけてあれば二重にしない(3時間以内・同じ金額)
                    MoneyStore(c).monthEntries().lastOrNull {
                        it.autoFrom != null && it.autoFrom != MoneyStore.FIXED && it.amount == r.amount && t - it.time < 3 * 3_600_000L
                    }?.let { auto -> return@Suggestion Done("${auto.autoFrom}の通知で、もうつけてありますよ！ ${"%,d".format(r.amount)}円") {} }
                    MoneyStore(c).add(MoneyEntry(r.amount, cat, memo, t, null))
                    if (!prefs.careMoney) prefs.careMoney = true
                    // 外食なら、食事もつけておく(「大戸屋で1200円」→ 食事記録にも)
                    // メニュー名まで言っていたら、お店のサイトで調べてつける。言っていなければ1食の目安
                    var mealText = ""
                    var mealTimes = emptyList<Long>()
                    if (dining) {
                        if (!prefs.careCalorie) prefs.careCalorie = true
                        if (looked != null) {
                            val st = CalorieStore(c); looked.forEach { if (day == LocalDate.now()) st.add(it) else st.addOn(it, day) }
                            mealTimes = looked.map { it.time }
                            mealText = "\n" + mealLine(c, mealNow, looked, looked.sumOf { it.kcal }, lookedSite, day)
                        } else runCatching { AutoMeal.fromPayment(c, AutoMeal.chainIn(text)?.first ?: memo, r.amount, "外食", t) }.getOrNull()?.let {
                            mealTimes = listOf(it.time)
                            mealText = "\n${it.meal.label}も、だいたい${it.kcal}kcalでつけておきますね"
                        }
                    }
                    val dayName = if (day == LocalDate.now()) "" else if (day == LocalDate.now().minusDays(1)) "昨日の分として" else "${day.monthValue}/${day.dayOfMonth}の分として"
                    Done(RecordSay.money(r.amount, cat, dayName) + mealText) {
                        MoneyStore(c).removeByTime(t); val st = CalorieStore(c); mealTimes.forEach { st.removeOn(it, day) }
                    }
                }
            }
            is VoiceParser.Result.Food -> {
                val base = System.currentTimeMillis()
                val found = r.items.mapIndexedNotNull { i, word ->
                    val hit = FoodDb.search(c, word, 5).firstOrNull() ?: return@mapIndexedNotNull null
                    val grams = hit.alias?.grams?.toDouble() ?: 100.0
                    val n = FoodDb.scaled(hit.food, grams)
                    FoodEntry(word + (hit.alias?.unit?.let { "（$it）" } ?: "（100g）"), n.kcal, base + i, r.meal, grams, n.p, n.f, n.c, hit.food.id)
                }
                // 食品の一覧にない(外食のメニューなど)時は、AI に見積もってもらう。AI がなければ、お店の1食の目安
                val all = found.ifEmpty { estimate(c, text, r.meal, base) ?: return null }
                val kcal = all.sumOf { it.kcal }
                val site = found.isEmpty() && lastFromSite
                val day = dayOf(text)
                Suggestion("${r.meal.label}に「${all.joinToString("・") { it.name.substringBefore("（") }}」（約${kcal}kcal）、つけておきますか？") {
                    val s = CalorieStore(c)
                    if (day != LocalDate.now()) {
                        // 昨日の分としてつける
                        val z = java.time.ZoneId.systemDefault()
                        val moved = all.mapIndexed { i, e -> e.copy(time = day.atTime(mealHour(r.meal), 0).atZone(z).toInstant().toEpochMilli() + i) }
                        moved.forEach { s.addOn(it, day) }
                        if (!prefs.careCalorie) prefs.careCalorie = true
                        val dn = if (day == LocalDate.now().minusDays(1)) "昨日" else "${day.monthValue}/${day.dayOfMonth}"
                        return@Suggestion Done(RecordSay.meal(r.meal, moved.map { it.name }, kcal, false, "${dn}の")) {
                            moved.forEach { s.removeOn(it.time, day) }
                        }
                    }
                    all.forEach { s.add(it) }
                    if (!prefs.careCalorie) prefs.careCalorie = true
                    Done(mealLine(c, r.meal, all, kcal, site)) { val st = CalorieStore(c); all.forEach { st.removeByTime(it.time) } }
                }
            }
            is VoiceParser.Result.Weight -> Suggestion("体重 %.1fkg、記録しておきますか？".format(r.kg)) {
                val ws = WeightStore(c)
                val before = ws.all().firstOrNull { it.first == LocalDate.now() }?.second
                ws.set(LocalDate.now(), r.kg)
                if (!prefs.careWeight) prefs.careWeight = true
                Done("体重を記録しておきました！ %.1fkg".format(r.kg)) { if (before != null) ws.set(LocalDate.now(), before) else ws.remove(LocalDate.now()) }
            }
            is VoiceParser.Result.Plan -> {
                // 「明日ひま」のような話は予定にしない。時刻があるか「予定」と言った時だけ
                if (r.time == null && !Regex("予定|約束").containsMatchIn(text)) return null
                val d = r.date.format(DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN))
                val time = r.time?.let { "%d:%02d".format(it.hour, it.minute) } ?: "終日"
                Suggestion("$d $time「${r.title}」、予定に入れておきますか？") {
                    val id = System.currentTimeMillis()
                    ScheduleStore(c).put(Plan(id, r.title, r.date, r.time, 30))
                    ScheduleAlarm.schedule(c)
                    if (!prefs.careSchedule) prefs.careSchedule = true
                    Done("予定に入れておきました！ $d $time「${r.title}」") { ScheduleStore(c).remove(id); ScheduleAlarm.schedule(c) }
                }
            }
            else -> null
        }
    }
}
