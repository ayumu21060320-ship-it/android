package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PayCheckTest {
    private val apps = setOf("jp.ne.paypay.android.app")
    private fun r(t: Long) = PayCheck.Ev("jp.ne.paypay.android.app", true, t)
    private fun p(t: Long) = PayCheck.Ev("jp.ne.paypay.android.app", false, t)

    @Test fun shortGapsAreOneSession() {
        val s = PayCheck.lastSession(listOf(r(0), p(5_000), r(8_000), p(40_000)), apps)!!
        assertEquals(0L, s.start); assertEquals(40_000L, s.end)
    }

    @Test fun stillOpenIsNull() {
        assertNull(PayCheck.lastSession(listOf(r(0), p(5_000), r(8_000)), apps))
    }

    @Test fun otherAppsIgnored() {
        assertNull(PayCheck.lastSession(listOf(PayCheck.Ev("x", true, 0), PayCheck.Ev("x", false, 9)), apps))
    }

    @Test fun timing() {
        val s = PayCheck.Session("a", 0, 30_000)
        assertTrue(PayCheck.shouldAsk(s, 60_000, 0))
        assertFalse(PayCheck.shouldAsk(s, 40_000, 0))        // 閉じてすぐ
        assertFalse(PayCheck.shouldAsk(s, 30_000 + 6 * 60_000, 0)) // 時間がたちすぎ
        assertFalse(PayCheck.shouldAsk(s, 60_000, 30_000))   // 聞いたあと
        assertFalse(PayCheck.shouldAsk(PayCheck.Session("a", 0, 5_000), 40_000, 0)) // 見ただけ
    }

    @Test fun transfer() {
        val t = PaymentParser.parseTransfer("PayPay", "田中さんに1,500円送りました")
        assertNotNull(t); assertEquals(1500, t!!.amount); assertEquals("田中", t.to)
        assertNull(PaymentParser.parseTransfer("PayPay", "田中さんから1,500円送られました"))
        assertNull(PaymentParser.parseTransfer("PayPay", "1,500円を受け取りました"))
        assertNull(PaymentParser.parse("PayPay", "田中さんに1,500円送りました"))
    }
}
