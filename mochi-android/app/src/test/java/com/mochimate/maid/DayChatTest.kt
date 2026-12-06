package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Test

class DayChatTest {
    @Test fun splitsDiaryIntoShortBubbles() {
        val out = DaySummary.chatLines(listOf(
            "ごはんの記録がまだです。食べたら教えてくださいね",
            "お金は使わなかったみたい。えらい！",
            "ゆうべは3時間58分しか寝てなくて、ちょっと心配です",
            "今夜はゆっくり休んでくださいね"))
        assertEquals(listOf(
            "今日の日記、書きました♪",
            "ごはんの記録がまだです。食べたら教えてくださいね。",
            "ゆうべは3時間58分しか寝てなくて、ちょっと心配です。",
            "ほかのことは日記に書いておきました！",
            "今夜はゆっくり休んでくださいね。"), out)
    }

    @Test fun dropsKcalNumbers() {
        assertEquals("いちばん食べたのはカレー。", DaySummary.chatLines(listOf("いちばん食べたのはカレー（820kcal）", "おつかれさまでした"))[1])
    }

    @Test fun lateDiarySaysYesterday() {
        assertEquals("昨日の日記、書きました♪", DaySummary.chatLines(listOf("いい一日でした"), late = true)[0])
    }
}
