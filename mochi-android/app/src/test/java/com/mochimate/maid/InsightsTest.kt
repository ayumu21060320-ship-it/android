package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InsightsTest {
    private fun day(i: Int, sleep: Int?, konbini: Int = 0, spend: Int = 1000, mood: Double? = null, back: Int? = null, eatOut: Int = 0) =
        Insights.Day(LocalDate.of(2026, 11, 1).plusDays(i.toLong()), sleep, back, null, spend + konbini + eatOut, konbini, eatOut, null, mood)

    @Test fun sleepAndKonbini() {
        val days = (0 until 14).map { i -> if (i % 2 == 0) day(i, 300, konbini = 700, mood = 2.0) else day(i, 450, konbini = 200, mood = 4.0) }
        val keys = Insights.compute(days, "ご主人様").map { it.key }
        assertTrue(keys.toString(), "sleep_konbini" in keys)
        assertTrue(keys.toString(), "sleep_mood" in keys)
    }

    @Test fun noInsightWhenSame() {
        val days = (0 until 14).map { i -> day(i, if (i % 2 == 0) 300 else 450, konbini = 300, mood = 3.0) }
        assertEquals(emptyList<String>(), Insights.compute(days, "ご主人様").map { it.key })
    }

    @Test fun tooFewDays() {
        val days = listOf(day(0, 300, konbini = 900), day(1, 300, konbini = 900), day(2, 450), day(3, 450))
        assertTrue(Insights.compute(days, "ご主人様").isEmpty())
    }

    @Test fun lateEatOut() {
        val days = (0 until 14).map { i -> if (i % 2 == 0) day(i, null, back = 21 * 60, eatOut = 1200) else day(i, null, back = 18 * 60) }
        assertTrue("late_eatout" in Insights.compute(days, "ご主人様").map { it.key })
    }
}

class InsightsGameTest {
    @Test fun gameShortensSleep() {
        // 偶数日はゲーム120分 → 次の日の朝の睡眠が短い
        val days = (0 until 20).map { i ->
            val game = if (i % 2 == 0) 120 else 10
            val sleepThisMorning = if ((i - 1) % 2 == 0) 330 else 450
            Insights.Day(java.time.LocalDate.of(2026, 11, 1).plusDays(i.toLong()), sleepThisMorning, null, null, 0, 0, 0, null, null, game, 0)
        }
        assertTrue("game_sleep" in Insights.compute(days, "あゆむ").map { it.key })
    }
}
