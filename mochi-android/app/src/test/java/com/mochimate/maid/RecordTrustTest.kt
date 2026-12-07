package com.mochimate.maid

import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.Date

/**
 * 会話で記録する時の「日付」と「朝昼晩」のまちがい探し。
 * ひとつでもずれると「任せて大丈夫なメイド」でなくなるので、よくある言い方をまとめて確かめる。
 * AI の返事はここでは作れないので、「AI がまちがえた時」の返事を自分で渡して、アプリが正しく直すかを見る。
 */
@RunWith(RobolectricTestRunner::class)
class RecordTrustTest {

    private val c get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val today get() = LocalDate.now()
    private val z = ZoneId.systemDefault()
    private fun foods(d: LocalDate) = CalorieStore(c).entries(Date.from(d.atStartOfDay(z).toInstant()))
    private fun money(d: LocalDate) = (MoneyStore(c).entriesOf(YearMonth.from(d))).filter {
        java.time.Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() == d
    }
    /** 深夜(0〜4時)は「晩ごはん」が昨日の話になるので、その時間はそこだけ確かめない */
    private val lateNight get() = LocalTime.now().hour < 4

    // ---------- 言葉から朝昼晩・日付を読む ----------

    @Test fun cueTable() {
        val t = today
        val y = t.minusDays(1)
        val cases = listOf(
            "朝ごはんはパン" to (Meal.BREAKFAST to t),
            "今朝プロテイン飲んだ" to (Meal.BREAKFAST to t),
            "朝飯バナナ" to (Meal.BREAKFAST to t),
            "あさごはん食べた" to (Meal.BREAKFAST to t),
            "朝はヨーグルトだけ" to (Meal.BREAKFAST to t),
            "俺今日の朝飯の話をしてるんだけど" to (Meal.BREAKFAST to t),
            "昼ごはんラーメン" to (Meal.LUNCH to t),
            "お昼はコンビニのおにぎり" to (Meal.LUNCH to t),
            "ランチでパスタ" to (Meal.LUNCH to t),
            "昨日のお昼はそば" to (Meal.LUNCH to y),
            "昨日の晩飯はカレー" to (Meal.DINNER to y),
            "昨日の夜ごはんは鍋" to (Meal.DINNER to y),
            "ゆうべは焼肉" to (null to y),
            "おとといの昼ごはんはうどん" to (Meal.LUNCH to t.minusDays(2)),
            "一昨日の夜はピザ" to (Meal.DINNER to t.minusDays(2)),
            "おやつにアイス" to (Meal.SNACK to t),
            "昨日コンビニで500円" to (null to y),
            "さっきコンビニで500円" to (null to t),
            "プロテインとバナナとみかん" to (null to null),
            "コンビニで500円使った" to (null to null),
            // 2つの食事・2つの日が出てきたら決めない(AI と会話にまかせる)
            "昨日の夜ごはんはカレーで今朝はパン" to (null to null),
            "朝はパンで昼はラーメン" to (null to null),
        )
        for ((said, want) in cases) assertEquals(said, want, RecordAgent.cue(said))
        if (!lateNight) {
            assertEquals(Meal.DINNER to t, RecordAgent.cue("晩ごはんはカレー"))
            assertEquals(Meal.DINNER to t, RecordAgent.cue("夕飯は鍋"))
        }
    }

    // ---------- AI が会話の流れに引っぱられた時 ----------

    private fun food(date: LocalDate, meal: String, name: String) =
        JSONArray("""[{"op":"add_food","date":"$date","meal":"$meal","items":[{"name":"$name","kcal":200,"official":null}]}]""")

    @Test fun aiSaysYesterdayDinnerButNoCue() {
        // 朝「プロテインとバナナ」だけ言った。直前に昨日の話はしていない → 今日・今の時間の食事
        RecordAgent.execute(c, food(today.minusDays(1), "夜", "テストプロテインA"), "プロテインとバナナ", null to null)
        val e = foods(today).firstOrNull { it.name == "テストプロテインA" }
        assertNotNull("今日についていない", e)
        assertEquals(Meal.now(), e!!.meal)
        assertTrue(foods(today.minusDays(1)).none { it.name == "テストプロテインA" })
    }

    @Test fun aiSaysYesterdayAndTalkWasAboutYesterday() {
        // 直前に「昨日の晩飯は〜」と話していて、その続き → 昨日の夜でいい
        val y = today.minusDays(1)
        RecordAgent.execute(c, food(y, "夜", "テスト唐揚げB"), "あと唐揚げも", Meal.DINNER to y)
        assertTrue(foods(y).any { it.name == "テスト唐揚げB" && it.meal == Meal.DINNER })
    }

    @Test fun aiIgnoresMealWord() {
        // 「朝ごはんはパン」なのに AI が昨日の夜にした → 今日の朝
        RecordAgent.execute(c, food(today.minusDays(1), "夜", "テストパンC"), "朝ごはんはパン", null to null)
        assertTrue(foods(today).any { it.name == "テストパンC" && it.meal == Meal.BREAKFAST })
    }

    @Test fun aiIgnoresYesterdayForFood() {
        // 「昨日のお昼はそば」なのに AI が今日にした → 昨日のお昼
        val y = today.minusDays(1)
        RecordAgent.execute(c, food(today, "夜", "テストそばD"), "昨日のお昼はそば", null to null)
        assertTrue(foods(y).any { it.name == "テストそばD" && it.meal == Meal.LUNCH })
        assertTrue(foods(today).none { it.name == "テストそばD" })
    }

    private fun pay(date: LocalDate, amount: Int, memo: String) =
        JSONArray("""[{"op":"add_money","date":"$date","amount":$amount,"category":"食費","memo":"$memo"}]""")

    @Test fun aiIgnoresYesterdayForMoney() {
        val y = today.minusDays(1)
        RecordAgent.execute(c, pay(today, 512, "テストコンビニE"), "昨日コンビニで512円", null to null)
        assertTrue(money(y).any { it.memo == "テストコンビニE" })
        assertTrue(money(today).none { it.memo == "テストコンビニE" })
    }

    @Test fun aiSaysYesterdayForMoneyWithoutCue() {
        RecordAgent.execute(c, pay(today.minusDays(1), 513, "テストコンビニF"), "コンビニで513円使った", null to null)
        assertTrue(money(today).any { it.memo == "テストコンビニF" })
    }

    // ---------- AI が直さなかった訂正を、アプリが直す ----------

    @Test fun correctFoodToTodayBreakfast() {
        // 今朝の分が昨日の夜についてしまった(流れで AI が決めた) → 「今日の朝飯の話なんだけど」で今日の朝に
        val y = today.minusDays(1)
        RecordAgent.execute(c, food(y, "夜", "テストみかんG"), "みかん", Meal.DINNER to y)
        assertTrue(foods(y).any { it.name == "テストみかんG" })
        val r = RecordAgent.fixLast(c, "俺今日の朝飯の話をしてるんだけど")
        assertNotNull(r)
        println(r!!.messages)
        assertTrue(foods(today).any { it.name == "テストみかんG" && it.meal == Meal.BREAKFAST })
        assertTrue(foods(y).none { it.name == "テストみかんG" })
        r.undo()
        assertTrue(foods(y).any { it.name == "テストみかんG" && it.meal == Meal.DINNER })
        assertTrue(foods(today).none { it.name == "テストみかんG" })
    }

    @Test fun notACorrection() {
        RecordAgent.execute(c, food(today, "昼", "テストおにぎりH"), "おにぎり", null to null)
        // ただの感想は直しにしない
        assertNull(RecordAgent.fixLast(c, "おいしかった"))
        assertNull(RecordAgent.fixLast(c, "明日の朝ごはんどうしよう"))
    }

    @Test fun correctMoneyAmountAndDay() {
        RecordAgent.execute(c, pay(today, 500, "テストランチI"), "ランチで500円", null to null)
        val r = RecordAgent.fixLastMoney(c, "やっぱ600円")
        assertNotNull(r); println(r!!.messages)
        assertTrue(money(today).any { it.memo == "テストランチI" && it.amount == 600 })
        val r2 = RecordAgent.fixLastMoney(c, "それ昨日の話")
        assertNotNull(r2); println(r2!!.messages)
        assertTrue(money(today.minusDays(1)).any { it.memo == "テストランチI" && it.amount == 600 })
        r2.undo(); r.undo()
        assertTrue(money(today).any { it.memo == "テストランチI" && it.amount == 500 })
    }

    @Test fun otherItemPriceIsNotACorrection() {
        RecordAgent.execute(c, pay(today, 1200, "テスト定食J"), "定食で1200円", null to null)
        // 別の品物の値段の話で、さっきの定食を書きかえない
        assertNull(RecordAgent.fixLastMoney(c, "コーヒーは300円だった"))
        assertTrue(money(today).any { it.memo == "テスト定食J" && it.amount == 1200 })
        // 品物の名前を言えば直す
        assertNotNull(RecordAgent.fixLastMoney(c, "テスト定食Jは1100円だった"))
    }

    // ---------- 写真: 朝昼晩と日付は同じ発言から ----------

    @Test fun photoUsesLatestCue() {
        val s = ChatStore(c)
        val now = System.currentTimeMillis()
        s.add(ChatMessage(true, "昨日の夜はラーメンだった", now - 30 * 60_000L))
        s.add(ChatMessage(true, "お昼の写真送るね", now - 60_000L))
        assertEquals(Meal.LUNCH, MealPhoto.mealFromTalk(c))
        assertEquals(today, MealPhoto.dayFromTalk(c))
        s.add(ChatMessage(true, "これ昨日の晩ごはんの写真", now))
        assertEquals(Meal.DINNER, MealPhoto.mealFromTalk(c))
        assertEquals(today.minusDays(1), MealPhoto.dayFromTalk(c))
    }

    // ---------- AI がない時(決まった言い方のルール) ----------

    @Test fun ruleMoneyYesterday() {
        val r = ChatRecord.detect(c, "昨日スーパーで777円使った")
        assertNotNull(r)
        r!!.save()
        assertTrue(money(today.minusDays(1)).any { it.amount == 777 })
        assertTrue(money(today).none { it.amount == 777 })
    }

    @Test fun ruleFoodYesterdayDinner() {
        val r = ChatRecord.detect(c, "昨日の夜ご飯にカレー食べた") ?: return // 食品の一覧が読めない環境ではとばす
        r.save()
        val y = today.minusDays(1)
        assertTrue(foods(y).any { it.name.startsWith("カレー") && it.meal == Meal.DINNER })
    }
}
