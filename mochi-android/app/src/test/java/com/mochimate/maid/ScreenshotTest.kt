package com.mochimate.maid

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 画面の見た目を確認するためのスクショ(ふだんのテストでは動かない)。
 *   ./gradlew testDebugUnitTest -Pshots --tests com.mochimate.maid.ScreenshotTest
 * → app/build/shots に PNG が出る
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {

    private val out = File("build/shots").apply { mkdirs() }

    private fun shoot(name: String, cls: Class<out Activity>, prep: (Activity) -> Unit = {}) {
        val ctrl = runCatching { Robolectric.buildActivity(cls).setup() }.getOrElse {
            File(out, "$name.error.txt").writeText(it.stackTraceToString()); return
        }
        val a = ctrl.get()
        runCatching { prep(a) }
        val root = a.window.decorView
        val w = 1080
        // 縦に長い画面は、スクロールの中身ぶんだけ高くして撮る
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, 2340)
        val bmp = Bitmap.createBitmap(w, 2340, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        runCatching { ctrl.pause().stop().destroy() }
    }

    @Test fun screens() {
        assumeTrue(System.getProperty("mochi.shots") == "1")
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).apply { onboarded = true; masterName = "あゆむ"; maid3dFailed = true }
        // 家計簿の見本データ
        MoneyStore(c).apply {
            val now = System.currentTimeMillis()
            add(MoneyEntry(580, "外食", "スタバ", now - 3_600_000, "PayPay"))
            add(MoneyEntry(1280, "食費", "スーパー", now - 86_400_000, null))
            add(MoneyEntry(8800, "固定費", "スマホ代", now - 5 * 86_400_000, MoneyStore.FIXED))
            add(MoneyEntry(3200, "服・美容", "ユニクロ", now - 2 * 86_400_000, "PayPay"))
            add(MoneyEntry(450, "交通", "電車", now - 7_200_000, null))
            add(MoneyEntry(200000, "給料", "", now - 3 * 86_400_000, null, true))
        }
        // 体重の見本(4日ぶん → 左づめになるか)
        WeightStore(c).apply {
            val t = java.time.LocalDate.now()
            set(t.minusDays(3), 95.2); set(t.minusDays(2), 94.9); set(t.minusDays(1), 95.0); set(t, 94.6)
        }
        Prefs(c).apply { careMoney = true; careSchedule = true; careCalorie = true; careWeight = true; careCondition = true }
        run {
            val d0 = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            CareLog.add(c, "朝の段取りをお伝えしました", d0 + (7 * 60 + 10) * 60_000L)
            CareLog.add(c, "出かける前に忘れものをお知らせしました", d0 + (8 * 60 + 20) * 60_000L)
            CareLog.add(c, "PayPayの780円を家計簿につけました", d0 + (12 * 60 + 30) * 60_000L)
            CareLog.add(c, "話してくれたことを記録しました（お昼・約500kcal）", d0 + (12 * 60 + 40) * 60_000L)
        }
        ScheduleStore(c).put(Plan(1L, "歯医者", java.time.LocalDate.now(), java.time.LocalTime.of(23, 30), 30))
        val screens = listOf(
            "home" to MainActivity::class.java,
            "calorie" to CalorieActivity::class.java,
            "weight" to WeightActivity::class.java,
            "money" to MoneyActivity::class.java,
            "moneyreport" to MoneyReportActivity::class.java,
            "insights" to InsightsActivity::class.java,
            "schedule" to ScheduleActivity::class.java,
            "focus" to FocusActivity::class.java,
            "garbage" to GarbageActivity::class.java,
            "screentime" to ScreenTimeActivity::class.java,
            "routine" to RoutineActivity::class.java,
            "history" to HistoryActivity::class.java,
            "body" to BodySettingsActivity::class.java,
            "foodsearch" to FoodSearchActivity::class.java,
            "chat" to ChatActivity::class.java,
            "integration" to IntegrationActivity::class.java,
            "quickmoney" to QuickMoneyActivity::class.java,
            "quickweight" to QuickWeightActivity::class.java,
        )
        val only = System.getProperty("mochi.only")?.split(',')?.toSet()
        for ((n, cls) in screens) if (only == null || n in only) shoot(n, cls)
        // チャットで記録のおさそいが出たところ
        if (only == null || "chat_record" in only) shoot("chat_record", ChatActivity::class.java) { a ->
            val add = ChatActivity::class.java.getDeclaredMethod("addBubble", ChatMessage::class.java, Boolean::class.java).apply { isAccessible = true }
            val card = ChatActivity::class.java.getDeclaredMethod("addRecordCard", ChatRecord.Suggestion::class.java).apply { isAccessible = true }
            add.invoke(a, ChatMessage(true, "コンビニで500円使った", System.currentTimeMillis()), false)
            card.invoke(a, ChatRecord.Suggestion("") { ChatRecord.Done("家計簿につけておきました！ 500円・食費") {} })
            add.invoke(a, ChatMessage(false, "コンビニ！なに買ったんですか？", System.currentTimeMillis()), false)
            add.invoke(a, ChatMessage(true, "明日10時に歯医者", System.currentTimeMillis()), false)
            card.invoke(a, ChatRecord.Suggestion("") { ChatRecord.Done("予定に入れておきました！ 12月3日(木) 10:00「歯医者」") {} })
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        // ごはんの写真を読んだあと
        if (only == null || "quickmeal" in only) shoot("quickmeal", QuickMealActivity::class.java) { a ->
            val cls = QuickMealActivity::class.java
            val t = System.currentTimeMillis()
            cls.getDeclaredField("saved").apply { isAccessible = true }.set(a, listOf(
                FoodEntry("ラーメン", 620, t, Meal.LUNCH), FoodEntry("餃子（6個）", 260, t + 1, Meal.LUNCH)))
            (cls.getDeclaredField("say").apply { isAccessible = true }.get(a) as android.widget.TextView).text =
                "お昼に、ラーメンと餃子（6個）（約880kcal）をつけておきました！\nちがったら、タップして直してくださいね"
            cls.getDeclaredMethod("renderList").apply { isAccessible = true }.invoke(a)
        }
        c.getSharedPreferences("mochi_home", 0).edit().putBoolean("notebook_open", true).commit()
        CalorieStore(c).add(FoodEntry("イギリストースト", 394, System.currentTimeMillis() - 3_600_000, Meal.LUNCH))
        ChatStore(c).apply {
            val t = System.currentTimeMillis() - 600_000
            add(ChatMessage(false, "おかえりなさい！今日はゼミでしたよね。どうでした？", t))
            add(ChatMessage(true, "発表うまくいった！", t + 60_000))
            add(ChatMessage(false, "えーっ、すごいじゃないですか！準備がんばってましたもんね♪", t + 90_000))
            add(ChatMessage(true, "ランチ1200円", t + 300_000))
            add(ChatMessage(false, "家計簿につけておきました！ 1,200円・外食", t + 301_000))
            add(ChatMessage(false, "お祝いランチですね♪ なに食べたんですか？", t + 305_000))
        }
        // タブの中身を、スクロールの下まで全部撮る
        for ((n, tab) in listOf("tab_home" to 0, "tab_health" to 1, "tab_money" to 2, "tab_settings" to 3)) {
            if (only != null && n !in only) continue
            runCatching {
                val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup()
                val a = ctrl.get()
                MainActivity::class.java.getDeclaredMethod("showTab", Int::class.java).apply { isAccessible = true }.invoke(a, tab)
                val root = a.window.decorView
                root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, 1080, 2340)
                fun find(v: View): android.widget.ScrollView? {
                    if (v is android.widget.ScrollView && v.isShown) return v
                    if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
                    return null
                }
                val child = find(root)!!.getChildAt(0)
                child.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                child.layout(0, 0, 1080, child.measuredHeight)
                val bmp = Bitmap.createBitmap(1080, child.measuredHeight.coerceAtMost(12000), Bitmap.Config.ARGB_8888)
                Canvas(bmp).apply { drawColor(android.graphics.Color.parseColor("#FFF7F2")); child.draw(this) }
                File(out, "$n.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }.onFailure { File(out, "$n.error.txt").writeText(it.stackTraceToString()) }
        }
    }
}
