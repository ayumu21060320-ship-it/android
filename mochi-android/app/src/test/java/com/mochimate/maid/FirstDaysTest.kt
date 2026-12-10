package com.mochimate.maid

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FirstDaysTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun onlyWhileNew() {
        Prefs(c).apply { onboarded = true; masterName = "あゆむ" }
        Growth.setStage(c, Growth.ALL)
        assertNull(FirstDays.maybeTalk(c, LocalDateTime.of(2026, 12, 10, 8, 0)))
    }

    @Test fun morningOncePerDay() {
        Prefs(c).apply { onboarded = true; masterName = "あゆむ" }
        Growth.setStage(c, Growth.NEW)
        // 声かけの司令塔は今の時刻で夜中(1〜6時)を控えるので、その時間に走らせた時は見ない
        org.junit.Assume.assumeTrue(LocalDateTime.now().hour !in 1..6)
        val t = LocalDateTime.now().withHour(8)
        val line = FirstDays.maybeTalk(c, t)
        assertNotNull(line)
        assertTrue(line!!.startsWith("おはようございます"))
        assertNull(FirstDays.maybeTalk(c, t.plusMinutes(30)))
        assertEquals(line, ChatStore(c).messages().last().text)
    }
}
