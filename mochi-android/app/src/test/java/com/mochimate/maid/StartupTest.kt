package com.mochimate.maid

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** アプリを開いただけで落ちないか(画面の部品のIDのまちがいなど)。各タブも開いてみる */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StartupTest {
    @Test fun opens() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(c).apply { onboarded = true; maid3dFailed = true }
        ChatStore(c).add(ChatMessage(false, "むー…さみしいです", System.currentTimeMillis(), voice = 1))
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val show = MainActivity::class.java.getDeclaredMethod("showTab", Int::class.java).apply { isAccessible = true }
        for (tab in 0..3) show.invoke(a, tab)
    }

    /** 日記カレンダーと、その日の日記 */
    @Test fun diaryCalendar() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        Robolectric.buildActivity(DiaryActivity::class.java).setup().get()
        val day = android.content.Intent(c, DiaryActivity::class.java).putExtra(DiaryActivity.EXTRA_DATE, java.time.LocalDate.now().minusDays(1).toString())
        Robolectric.buildActivity(DiaryActivity::class.java, day).setup().get()
    }
}
