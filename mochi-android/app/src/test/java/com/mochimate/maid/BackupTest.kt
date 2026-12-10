package com.mochimate.maid

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    @Test fun roundTripWithoutKeys() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val p = Prefs(c)
        p.masterName = "あゆむ"
        p.anthropicKey = "sk-ant-secret"
        WeightStore(c).set(java.time.LocalDate.of(2026, 11, 1), 95.2)
        c.getSharedPreferences("mochi_smarthome", 0).edit().putString("token", "T").putString("role_light", "dev1").commit()
        c.getSharedPreferences("mochi_lili_memory", 0).edit().putStringSet("tags", setOf("a", "b")).putFloat("x", 1.5f).commit()

        val json = JSONObject(Backup.toJson(c).toString())
        val text = json.toString()
        assertFalse("APIキーが入っている", text.contains("sk-ant-secret"))
        assertFalse(text.contains("\"token\""))

        // べつのデータに変えてから戻す
        p.masterName = "ちがう人"
        WeightStore(c).remove(java.time.LocalDate.of(2026, 11, 1))
        p.anthropicKey = "sk-ant-new"
        Backup.read(c, json)

        assertEquals("あゆむ", Prefs(c).masterName)
        assertEquals(95.2, WeightStore(c).all().first().second, 0.001)
        assertEquals("sk-ant-new", Prefs(c).anthropicKey) // いまのキーは残す
        assertEquals("dev1", c.getSharedPreferences("mochi_smarthome", 0).getString("role_light", null))
        assertTrue(c.getSharedPreferences("mochi_lili_memory", 0).getStringSet("tags", null) == setOf("a", "b"))
        assertEquals(1.5f, c.getSharedPreferences("mochi_lili_memory", 0).getFloat("x", 0f), 0.001f)
    }
}

@RunWith(RobolectricTestRunner::class)
class ChatRecordTest {
    private val c get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun money() {
        val s = ChatRecord.detect(c, "コンビニで500円使った")!!
        val n = MoneyStore(c).monthEntries().size
        val d = s.save()
        assertEquals(500, MoneyStore(c).monthEntries().last().amount)
        d.undo()
        assertEquals(n, MoneyStore(c).monthEntries().size)
    }

    @Test fun notRecords() {
        for (t in listOf("らぶこめ", "明日ひま？", "今日は楽しかった", "100円ショップってどう思う？", "ラブコメ読んでる")) {
            assertEquals(t, null, ChatRecord.detect(c, t))
        }
    }

    @Test fun planAndTodoAndWeight() {
        assertTrue(ChatRecord.detect(c, "明日10時に歯医者")!!.ask.contains("歯医者"))
        assertEquals(null, ChatRecord.detect(c, "牛乳買わなきゃ")) // ToDoリストはなくした
        assertTrue(ChatRecord.detect(c, "体重62.4キロだった")!!.ask.contains("62.4"))
    }
}

@RunWith(RobolectricTestRunner::class)
class ChatRecordDupTest {
    @Test fun noDoubleWithPayPay() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        MoneyStore(c).add(MoneyEntry(780, "食費", "セブン", System.currentTimeMillis() - 600_000, "PayPay"))
        val n = MoneyStore(c).monthEntries().size
        val d = ChatRecord.detect(c, "コンビニで780円使った")!!.save()
        assertTrue(d.message, d.message.contains("PayPay"))
        assertEquals(n, MoneyStore(c).monthEntries().size)
    }
}

@RunWith(RobolectricTestRunner::class)
class DailyCareTest {
    @Test fun briefs() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).apply { masterName = "あゆむ"; careMoney = true; careSchedule = true }
        ScheduleStore(c).put(Plan(5L, "歯医者", java.time.LocalDate.now().plusDays(1), java.time.LocalTime.of(10, 0), 30))
        MoneyStore(c).add(MoneyEntry(800, "食費", "コンビニ", System.currentTimeMillis(), null))
        val m = DailyCare.morning(c)
        assertTrue(m.say, m.say.startsWith("おはようございます、あゆむ"))
        assertTrue(m.lines.toString(), m.lines.none { it.startsWith("ToDo") })
        val e = DailyCare.evening(c)
        println(e.say); println(e.lines)
        assertTrue(e.lines.toString(), e.lines.any { it.contains("800円") })
        assertTrue(e.lines.toString(), e.lines.any { it.contains("歯医者") })
    }
}

@RunWith(RobolectricTestRunner::class)
class BedtimeTest {
    @Test fun nudgeWithAlarm() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).masterName = "あゆむ"
        val am = c.getSystemService(android.app.AlarmManager::class.java)
        val now = java.time.LocalDateTime.of(2026, 12, 2, 23, 40)
        val wake = now.plusHours(7).plusMinutes(20)
        val pi = android.app.PendingIntent.getActivity(c, 0, android.content.Intent(), android.app.PendingIntent.FLAG_IMMUTABLE)
        am.setAlarmClock(android.app.AlarmManager.AlarmClockInfo(wake.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), pi), pi)
        val n = Bedtime.check(c, now)
        println(n?.say)
        assertTrue(n?.say ?: "null", n != null && n.say.startsWith("あゆむ、"))
        // 夕方は声をかけない
        assertEquals(null, Bedtime.check(c, java.time.LocalDateTime.of(2026, 12, 2, 18, 0)))
    }
}

@RunWith(RobolectricTestRunner::class)
class GoingOutTest {
    @Test fun goodbyeAndBefore() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).apply { masterName = "あゆむ"; careSchedule = true }
        ScheduleStore(c).put(Plan(9L, "ゼミ", java.time.LocalDate.now(), java.time.LocalTime.of(23, 50), 30))
        val rain = Weather(61, 12.0, 14.0, 9.0, 80)
        val bye = GoingOut.goodbye(c, rain, java.time.LocalTime.of(9, 0))
        println(bye)
        assertTrue(bye, bye.contains("ゼミ") && bye.contains("傘"))
        assertTrue(GoingOut.reminders(c, null).isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
class ReceiptTest {
    @Test fun parseAndSave() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val r = Receipt.parse("""```json
{"receipt": true, "store": "スギ薬局", "date": null, "total": 1280, "parts": [{"category": "日用品", "amount": 800}, {"category": "食費", "amount": 470}]}
```""")!!
        assertEquals(1280, r.parts.sumOf { it.second }) // 合計に合わせる
        val n = MoneyStore(c).monthEntries().size
        val s = Receipt.save(c, r)
        println(s.message)
        assertEquals(n + 2, MoneyStore(c).monthEntries().size)
        s.undo()
        assertEquals(n, MoneyStore(c).monthEntries().size)
        assertEquals(null, Receipt.parse("""{"receipt": false}"""))
    }
}

@RunWith(RobolectricTestRunner::class)
class CategoryFixTest {
    @Test fun fixAndLearn() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val t = System.currentTimeMillis() - 60_000
        MoneyStore(c).add(MoneyEntry(780, "食費", "セブン", t, "PayPay"))
        val d = ChatRecord.detect(c, "さっきのセブン、日用品だった")!!.save()
        println(d.message)
        assertEquals("日用品", MoneyStore(c).monthEntries().first { it.time == t }.category)
        assertEquals("日用品", MoneyStore(c).guess("セブン"))
        d.undo()
        assertEquals("食費", MoneyStore(c).monthEntries().first { it.time == t }.category)
        // ふつうの話は直さない
        assertEquals(null, ChatRecord.detect(c, "日用品って高いよね"))
    }
}

@RunWith(RobolectricTestRunner::class)
class MealPhotoTest {
    @Test fun parseSaveFix() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val items = MealPhoto.parse("""{"food": true, "items": [{"name": "ラーメン", "kcal": 600, "p": 25, "f": 20, "c": 80}, {"name": "餃子", "kcal": 250}]}""")!!
        val saved = MealPhoto.save(c, items)
        assertEquals(850, CalorieStore(c).todayTotal())
        CalorieStore(c).replace(saved[0].time, saved[0].copy(name = "うどん", kcal = 400))
        assertEquals(650, CalorieStore(c).todayTotal())
        assertEquals(null, MealPhoto.parse("""{"food": false}"""))
    }
}

@RunWith(RobolectricTestRunner::class)
class AutoCareTest {
    private val c get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun conditionFromChat() {
        val s = ChatRecord.condition(c, "今日めっちゃ疲れた")!!
        val d = s.save()
        println(d.message)
        assertEquals(2, ConditionStore(c).get().body)
        d.undo()
        assertEquals(null, ConditionStore(c).get().body)
        assertEquals(null, ChatRecord.condition(c, "全然疲れてないよ"))
        assertEquals(null, ChatRecord.condition(c, "疲れた？"))
        assertEquals(4, ChatRecord.condition(c, "発表うまくいった！")!!.save().let { ConditionStore(c).get().mood })
    }

    @Test fun mealFromPayment() {
        Prefs(c).careCalorie = true
        val noon = java.time.LocalDate.now().atTime(12, 30).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val a = AutoMeal.fromPayment(c, "マクドナルド 渋谷店", 690, "外食", noon)!!
        assertEquals(Meal.LUNCH, a.meal)
        assertEquals(null, AutoMeal.fromPayment(c, "セブンイレブン", 500, "食費", noon))
    }
}

@RunWith(RobolectricTestRunner::class)
class AbsenceTest {
    @Test fun sulkAndReturn() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).masterName = "あゆむ"
        Prefs(c).sulkLevel = Absence.LITTLE // すねる設定にした人
        val day = 24 * 3_600_000L
        val start = System.currentTimeMillis()
        c.getSharedPreferences("mochi_absence", 0).edit().putLong("last", start - 3 * day - 1000).commit()
        val (step, line) = Absence.due(c)!!
        println(line)
        assertEquals(3, step)
        Absence.markSent(c, step, line)
        assertEquals(null, Absence.due(c)) // 同じ日には2回言わない
        val back = Absence.touch(c)
        println(back)
        // ボイスメッセージを置いたあとは、まずちょっとすねた出むかえ(聞いていないことにもふれる)
        assertTrue(back!!.contains("ボイスメッセージ"))
        assertEquals(null, Absence.due(c))
    }

    /** はじめの設定(すねない): 気にさせる言い方をしない・送るのは2日目と5日目だけ・あたたかく迎える */
    @Test fun warmByDefault() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).masterName = "あゆむ"
        assertEquals(Absence.NONE, Prefs(c).sulkLevel)
        val day = 24 * 3_600_000L
        val sp = c.getSharedPreferences("mochi_absence", 0)
        sp.edit().putLong("last", System.currentTimeMillis() - 1 * day - 1000).commit()
        assertEquals(null, Absence.due(c))
        sp.edit().putLong("last", System.currentTimeMillis() - 2 * day - 1000).commit()
        val (step, line) = Absence.due(c)!!
        assertEquals(2, step)
        assertFalse(line, Regex("さみしい|忘れ|知らない|つーん").containsMatchIn(line))
        Absence.markSent(c, step, line)
        // 前から使っている人(段階が全部)のおかえり。来たばかりのリリは別のひと言(FirstDays)
        Growth.setStage(c, Growth.ALL)
        val back = Absence.touch(c)!!
        assertTrue(back, back.contains("おかえりなさい"))
        assertFalse(back, Regex("べつに|待ってなかった|つーん").containsMatchIn(back))
        // 来たばかりのリリも、責めたりすねたりしない
        Growth.setStage(c, Growth.NEW)
        sp.edit().putLong("last", System.currentTimeMillis() - 3 * day).commit()
        val first = Absence.touch(c)!!
        assertFalse(first, Regex("べつに|待ってなかった|つーん|すね|ぶり").containsMatchIn(first))
    }
}

@RunWith(RobolectricTestRunner::class)
class DiningTest {
    @Test fun ootoyaWithoutAi() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val before = CalorieStore(c).todayTotal()
        val d = ChatRecord.detect(c, "大戸屋でチキンかあさん煮定食食べた")!!.save()
        println(d.message)
        assertTrue(CalorieStore(c).todayTotal() > before)
        val d2 = ChatRecord.detect(c, "大戸屋で1200円使った")!!.save()
        println(d2.message)
        assertTrue(d2.message, d2.message.contains("kcal"))
    }
}

@RunWith(RobolectricTestRunner::class)
class ReminderTest {
    @Test fun relative() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val d = ChatRecord.detect(c, "30分後に洗濯物を取りこむって教えて")!!.save()
        println(d.message)
        assertTrue(d.message, d.message.contains("洗濯物を取りこむ"))
        assertTrue(ChatRecord.detect(c, "1時間後に起こして")!!.save().message.contains("1時間後"))
        assertEquals(null, ChatRecord.reminder(c, "30分後に駅に着く"))
    }
}

@RunWith(RobolectricTestRunner::class)
class FollowUpTest {
    @Test fun rulesAndExtract() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        FollowUp.fromRules(c, "今から洗濯回す")
        assertTrue(FollowUp.all(c).any { it.line.startsWith("洗濯") })
        val shown = FollowUp.extract(c, listOf("面接がんばってください！", "＠あとで 120 | 面接、どうでした？"))
        assertEquals(listOf("面接がんばってください！"), shown)
        assertTrue(FollowUp.all(c).any { it.line.contains("面接") })
        assertTrue(FollowUp.takeDue(c, System.currentTimeMillis() + 3 * 3_600_000L).size >= 2)
    }
}

@RunWith(RobolectricTestRunner::class)
class MealFixTest {
    @Test fun moveToLunchAndFixKcal() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val t = System.currentTimeMillis()
        CalorieStore(c).add(FoodEntry("イギリストースト", 467, t, Meal.DINNER))
        val d = ChatRecord.detect(c, "昼ごはんだって")!!.save()
        println(d.message)
        assertEquals(Meal.LUNCH, CalorieStore(c).todayEntries().first { it.time == t }.meal)
        val k = ChatRecord.detect(c, "イギリストーストは394kcalだよ")!!.save()
        println(k.message)
        assertEquals(394, CalorieStore(c).todayEntries().first { it.time == t }.kcal)
        // 会話から朝昼夜を決める
        ChatStore(c).add(ChatMessage(true, "お昼ごはんの写真送るね", System.currentTimeMillis()))
        assertEquals(Meal.LUNCH, MealPhoto.mealFromTalk(c))
    }
}

@RunWith(RobolectricTestRunner::class)
class YesterdayTest {
    @Test fun yesterdayRecords() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val y = java.time.LocalDate.now().minusDays(1)
        val d = ChatRecord.detect(c, "昨日パン屋で300円使った")!!.save()
        println(d.message)
        val z = java.time.ZoneId.systemDefault()
        assertTrue(MoneyStore(c).entriesOf(java.time.YearMonth.from(y)).any { it.amount == 300 && java.time.Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() == y })
        // 今日の分としてつけたあとで「昨日の話だよ」→ 昨日につけ直す
        MoneyStore(c).add(MoneyEntry(450, "食費", "パン", System.currentTimeMillis(), null))
        CalorieStore(c).add(FoodEntry("イギリストースト", 394, System.currentTimeMillis(), Meal.LUNCH))
        val m = ChatRecord.detect(c, "それ昨日の話だよ")!!.save()
        println(m.message)
        assertTrue(CalorieStore(c).todayEntries().none { it.name == "イギリストースト" })
        assertTrue(CalorieStore(c).entries(java.util.Date.from(y.atStartOfDay(z).toInstant())).any { it.name == "イギリストースト" })
        assertEquals("食費", MoneyStore.guessCategory("晩御飯食べた").let { if (it == "その他") VoiceParser.parse("晩御飯食べた1000円").let { r -> (r as VoiceParser.Result.Money).category } else it })
    }
}

@RunWith(RobolectricTestRunner::class)
class NameFixTest {
    @Test fun fixByNameAndTeach() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val old = System.currentTimeMillis() - 6 * 3_600_000L // 6時間前の記録でも
        CalorieStore(c).add(FoodEntry("イギリストースト", 467, old, Meal.DINNER))
        ChatRecord.detect(c, "イギリストーストは昼ごはんだよ")!!.save()
        assertEquals(Meal.LUNCH, CalorieStore(c).todayEntries().first { it.time == old }.meal)
        ChatRecord.detect(c, "イギリストーストは394kcalだよ")!!.save()
        assertEquals(394, MealPhoto.taught(c, "ヤマザキのイギリストースト")!!.kcal)
    }
}

@RunWith(RobolectricTestRunner::class)
class RecordAgentTest {
    @Test fun mealCueFromWords() {
        val t = java.time.LocalDate.now()
        assertEquals(Meal.BREAKFAST to t, RecordAgent.cue("俺今日の朝飯の話をしてるんだけど"))
        assertEquals(Meal.DINNER to t.minusDays(1), RecordAgent.cue("昨日の晩飯はカレー"))
        assertEquals(null to null, RecordAgent.cue("プロテインとバナナとみかん"))
        assertEquals(Meal.LUNCH to t.minusDays(2), RecordAgent.cue("おとといの昼ごはんはそば"))
        // 2つの食事が出てきたら決めない
        assertEquals(null to null, RecordAgent.cue("昨日の夜ごはんはカレーで今朝はパン"))
    }

    @Test fun executeOps() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val y = java.time.LocalDate.now().minusDays(1)
        val r = RecordAgent.execute(c, org.json.JSONArray("""[
            {"op":"add_food","date":"$y","meal":"昼","items":[{"name":"イギリストースト","kcal":394,"official":"ヤマザキ"}]},
            {"op":"add_money","date":"$y","amount":180,"category":"食費","memo":"イギリストースト"}
        ]"""), "")!!
        println(r.messages)
        val z = java.time.ZoneId.systemDefault()
        val food = CalorieStore(c).entries(java.util.Date.from(y.atStartOfDay(z).toInstant())).first { it.name == "イギリストースト" }
        assertEquals(Meal.LUNCH, food.meal)
        // 「それ今日の昼だった」→ edit_food で今日に
        val r2 = RecordAgent.execute(c, org.json.JSONArray("""[{"op":"edit_food","id":${food.time},"date":"${java.time.LocalDate.now()}"}]"""), "")!!
        println(r2.messages)
        assertTrue(CalorieStore(c).todayEntries().any { it.name == "イギリストースト" })
        r2.undo()
        assertTrue(CalorieStore(c).todayEntries().none { it.name == "イギリストースト" })
        r.undo()
        assertTrue(CalorieStore(c).entries(java.util.Date.from(y.atStartOfDay(z).toInstant())).none { it.name == "イギリストースト" })
    }
}

@RunWith(RobolectricTestRunner::class)
class PriceGuessTest {
    @Test fun taughtPriceAndFix() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        PriceLookup.teach(c, "イギリストースト", 180)
        val r = RecordAgent.execute(c, org.json.JSONArray("""[{"op":"add_money_guess","date":"${java.time.LocalDate.now()}","item":"ヤマザキ イギリストースト","store":null,"category":"食費"}]"""), "")!!
        println(r.messages)
        val e = MoneyStore(c).monthEntries().last()
        assertEquals(180, e.amount)
        // AI なし・覚えていない商品は聞く
        val r2 = RecordAgent.execute(c, org.json.JSONArray("""[{"op":"add_money_guess","item":"ふしぎなパン","category":"食費"}]"""), "")!!
        println(r2.messages)
        assertTrue(r2.messages.first().contains("いくらでしたか"))
    }
}

@RunWith(RobolectricTestRunner::class)
class ReceiptFoodTest {
    @Test fun foodsFromReceipt() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        MealPhoto.teach(c, "イギリストースト", 394)
        val r = Receipt.parse("""{"receipt": true, "store": "セブンイレブン", "date": null, "total": 330, "parts": [{"category":"食費","amount":330}], "foods": [{"name":"イギリストースト","brand":"ヤマザキ","price":180},{"name":"キャベツ","brand":null,"price":150}]}""")!!
        val before = CalorieStore(c).todayTotal()
        val s = Receipt.save(c, r)
        println(s.message)
        assertTrue(CalorieStore(c).todayTotal() >= before + 394)
        assertEquals(180, PriceLookup.find(c, "イギリストースト", null)!!.yen)
    }
}

@RunWith(RobolectricTestRunner::class)
class ChatHistoryTest {
    private val c get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun historyEndsWithUserEvenAfterRecordReport() {
        val s = ChatStore(c)
        val now = System.currentTimeMillis()
        s.add(ChatMessage(true, "ジャイアントコーンは間食で", now))
        s.add(ChatMessage(false, "間食に直しておきました！", now + 5))
        val h = LiliBrain.history(s)
        org.junit.Assert.assertTrue(h.isNotEmpty())
        org.junit.Assert.assertTrue(h.last().first)
    }

    @Test fun oldMessagesGetTimeMark() {
        val s = ChatStore(c)
        val now = System.currentTimeMillis()
        s.add(ChatMessage(true, "パン食べた", now - 20 * 3_600_000L))
        s.add(ChatMessage(false, "いいですね！", now - 20 * 3_600_000L + 1000))
        s.add(ChatMessage(true, "おはよう", now))
        val h = LiliBrain.history(s)
        org.junit.Assert.assertTrue(h.first().second.startsWith("（"))
        org.junit.Assert.assertTrue(h.last().second.startsWith("（"))
    }
}
