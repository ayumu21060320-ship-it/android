package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatChartTest {
    @Test fun asks() {
        assertEquals("money", ChatChart.kindOf("今月いくら使った？"))
        assertEquals("money", ChatChart.kindOf("お金どれくらい使ってる"))
        assertEquals("weight", ChatChart.kindOf("最近の体重どう？"))
        assertEquals("food", ChatChart.kindOf("今日のカロリー教えて"))
        assertEquals("sleep", ChatChart.kindOf("昨日何時間寝た？"))
    }

    @Test fun recordsAreNotQuestions() {
        assertNull(ChatChart.kindOf("コンビニで500円使った"))
        assertNull(ChatChart.kindOf("体重52.3kgだった"))
        assertNull(ChatChart.kindOf("ラーメン食べた"))
    }
}
