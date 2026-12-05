package com.mochimate.maid

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DiaryDraftTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun writtenAtNight() {
        val day = LocalDate.of(2026, 12, 5)
        assertFalse(DaySummary.written(c, day.atTime(11, 40)))
        assertTrue(DaySummary.written(c, day.atTime(23, 5)))
    }

    @Test fun pastPagesAreFinished() {
        val p = Diary.page(c, LocalDate.now().minusDays(1))
        assertFalse(p.draft)
        assertFalse(p.text.startsWith("・"))
    }

    @Test fun todayDraftHasNoGoodbye() {
        val p = Diary.page(c, LocalDate.now())
        assertEquals(!DaySummary.written(c), p.draft)
        if (p.draft) {
            assertTrue(p.text.startsWith("・"))
            assertFalse(p.text.contains("おつかれさま"))
        }
    }
}
