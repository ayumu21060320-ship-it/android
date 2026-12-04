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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SulkTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun apologyForgives() {
        Prefs(c).sulkLevel = Absence.LITTLE
        Absence.trial(c)
        val hello = Absence.touch(c)
        assertNotNull(hello)
        assertTrue(hello!!.contains("聞いてくれてない"))
        assertNull(Absence.touch(c)) // 出むかえは1回だけ
        assertEquals(false, Absence.answer(c, "いや忙しくてさ"))
        assertEquals(true, Absence.answer(c, "ごめんって"))
        assertNull(Absence.answer(c, "なにしてた？"))
    }

    @Test fun forgivesByItself() {
        Prefs(c).sulkLevel = Absence.LOT
        Absence.trial(c)
        assertEquals(false, Absence.answer(c, "やあ"))
        assertEquals(false, Absence.answer(c, "元気？"))
        assertEquals(true, Absence.answer(c, "今日さ"))
        assertEquals(0, Absence.sulking(c))
    }

    @Test fun noSulkSetting() {
        Prefs(c).sulkLevel = Absence.NONE
        Absence.trial(c)
        assertNull(Absence.answer(c, "やあ"))
    }
}
