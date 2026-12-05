package com.mochimate.maid

import com.mochimate.maid.TalkDirector.Pri
import com.mochimate.maid.TalkDirector.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkDirectorTest {
    private val min = 60_000L
    private fun st(since: Long = 60 * min, n: Int = 0, low: Int = 0, ig: Int = 0, kindToday: Boolean = false) = State(since, n, low, ig, kindToday)

    @Test fun urgentAlways() {
        assertTrue(TalkDirector.decide(Pri.URGENT, 3, true, st(since = 0)))
    }

    @Test fun spacing() {
        assertFalse(TalkDirector.decide(Pri.NORMAL, 14, false, st(since = 5 * min)))   // さっき話したばかり
        assertTrue(TalkDirector.decide(Pri.HIGH, 14, false, st(since = 5 * min)))      // 大事なものは先に
        assertTrue(TalkDirector.decide(Pri.NORMAL, 14, false, st(since = 20 * min)))
        assertFalse(TalkDirector.decide(Pri.LOW, 14, false, st(since = 20 * min)))
    }

    @Test fun quietTimes() {
        assertFalse(TalkDirector.decide(Pri.NORMAL, 3, false, st()))   // 夜中
        assertTrue(TalkDirector.decide(Pri.HIGH, 1, false, st()))      // 寝る前のお世話は夜中でも
        assertFalse(TalkDirector.decide(Pri.HIGH, 14, true, st()))     // 集中タイマー中
    }

    @Test fun dailyAmount() {
        assertFalse(TalkDirector.decide(Pri.NORMAL, 14, false, st(n = TalkDirector.DAILY)))
        assertFalse(TalkDirector.decide(Pri.LOW, 14, false, st(n = 3, low = TalkDirector.DAILY_LOW)))
        assertTrue(TalkDirector.decide(Pri.HIGH, 14, false, st(n = 99)))
    }

    @Test fun learnsFromIgnored() {
        assertEquals(Pri.NORMAL, TalkDirector.effective(Pri.HIGH, 3))
        assertEquals(Pri.LOW, TalkDirector.effective(Pri.LOW, 9))
        // 3回断られた支払いの確認は、NORMAL あつかい(15分の間が必要)
        assertFalse(TalkDirector.decide(Pri.HIGH, 14, false, st(since = 5 * min, ig = 3)))
        // 何度も断られた雑談は、1日1回まで
        assertFalse(TalkDirector.decide(Pri.LOW, 14, false, st(ig = 3, kindToday = true)))
    }
}
