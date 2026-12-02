package com.mochimate.maid

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 朝と夜のお世話の吹き出しを画像にする(-Pshots の時だけ) */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class DailyShot {
    @Test fun shots() {
        assumeTrue(System.getProperty("mochi.shots") == "1")
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).apply { masterName = "あゆむ"; careTodo = true; careMoney = true; careSchedule = true; careGarbage = true }
        TodoStore(c).add("洗濯する"); TodoStore(c).add("レポートを出す")
        TodoStore(c).today().first().let { TodoStore(c).toggle(it.id) }
        ScheduleStore(c).put(Plan(5L, "歯医者", java.time.LocalDate.now().plusDays(1), java.time.LocalTime.of(10, 0), 30))
        ScheduleStore(c).put(Plan(6L, "ゼミ", java.time.LocalDate.now(), java.time.LocalTime.of(13, 0), 30))
        MoneyStore(c).add(MoneyEntry(800, "食費", "コンビニ", System.currentTimeMillis(), null))
        for ((name, b, ev) in listOf(Triple("daily_morning", DailyCare.morning(c), false), Triple("daily_evening", DailyCare.evening(c), true))) {
            val spec = CardSpec(icon = null, appLabel = "", title = "", body = null, header = b.say,
                visual = { ctx -> DailyCare.itemsView(ctx, b.items) },
                actions = listOf("リリと話す" to {}, (if (ev) "おやすみ" else "ありがとう") to {}))
            val v = CardContent.build(c, spec, {}, {}).apply { setBackgroundResource(R.drawable.notify_card_bg); setPadding(40, 36, 40, 36) }
            val frame = FrameLayout(c).apply { setBackgroundColor(0xFFCFD8E3.toInt()); setPadding(40, 60, 40, 60); addView(v) }
            frame.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            frame.layout(0, 0, 1080, frame.measuredHeight)
            val bmp = Bitmap.createBitmap(1080, frame.measuredHeight, Bitmap.Config.ARGB_8888)
            frame.draw(Canvas(bmp))
            File("build/shots").apply { mkdirs() }.let { File(it, "$name.png").outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) } }
        }
    }
}
