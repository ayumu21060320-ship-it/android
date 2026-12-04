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
        assertNull(ChatChart.kindOf("食パン5枚で1200カロリーってまじ？"))
        assertNull(ChatChart.kindOf("このカロリーあってる？"))
    }

    @Test fun whichDay() {
        val today = java.time.LocalDate.of(2026, 12, 5)
        assertEquals(today, ChatChart.dateOf(listOf("今日のカロリー教えて"), today))
        assertEquals(today.minusDays(1), ChatChart.dateOf(listOf("カロリーどれくらい？", "昨日食べたご飯追加して"), today))
        assertEquals(today.minusDays(2), ChatChart.dateOf(listOf("一昨日いくら使った？"), today))
        assertEquals(today.minusDays(3), ChatChart.dateOf(listOf("3日前の睡眠は？"), today))
        assertEquals(java.time.LocalDate.of(2026, 12, 1), ChatChart.dateOf(listOf("12/1の体重は？"), today))
        assertEquals(java.time.LocalDate.of(2025, 12, 20), ChatChart.dateOf(listOf("12月20日は何食べた？"), today))
        assertEquals(today, ChatChart.dateOf(listOf("体重どう？"), today))
        assertEquals("昨日", ChatChart.dayName(today.minusDays(1), today))
    }
}
