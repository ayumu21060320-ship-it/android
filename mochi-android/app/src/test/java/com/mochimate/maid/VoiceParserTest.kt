package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class VoiceParserTest {
    private val today = LocalDate.of(2026, 11, 28) // 土曜日
    private fun p(s: String) = VoiceParser.parse(s, today, LocalTime.of(12, 30))

    @Test fun money() {
        val r = p("コンビニで500円") as VoiceParser.Result.Money
        assertEquals(500, r.amount); assertEquals("食費", r.category); assertEquals("コンビニ", r.memo)
        assertEquals(1200, (p("電車 1,200円") as VoiceParser.Result.Money).amount)
        assertEquals("交通", (p("電車 1,200円") as VoiceParser.Result.Money).category)
        assertEquals(2000, (p("本に2千円使った") as VoiceParser.Result.Money).amount)
        assertEquals(15000, (p("1万5千円") as VoiceParser.Result.Money).amount)
    }

    @Test fun weight() {
        assertEquals(62.4, (p("体重62.4") as VoiceParser.Result.Weight).kg, 0.001)
        assertEquals(58.0, (p("58キロだった") as VoiceParser.Result.Weight).kg, 0.001)
    }

    @Test fun plan() {
        val r = p("明日10時に歯医者") as VoiceParser.Result.Plan
        assertEquals(today.plusDays(1), r.date); assertEquals(LocalTime.of(10, 0), r.time); assertEquals("歯医者", r.title)
        val r2 = p("月曜日の午後3時半から会議") as VoiceParser.Result.Plan
        assertEquals(LocalDate.of(2026, 11, 30), r2.date); assertEquals(LocalTime.of(15, 30), r2.time); assertEquals("会議", r2.title)
        val r3 = p("12月5日に美容院の予定") as VoiceParser.Result.Plan
        assertEquals(LocalDate.of(2026, 12, 5), r3.date); assertEquals("美容院", r3.title)
    }

    @Test fun food() {
        val r = p("お昼にラーメンと餃子食べた") as VoiceParser.Result.Food
        assertEquals(Meal.LUNCH, r.meal); assertEquals(listOf("ラーメン", "餃子"), r.items)
        val r2 = p("朝ごはんはトーストとコーヒー飲んだ") as VoiceParser.Result.Food
        assertEquals(Meal.BREAKFAST, r2.meal); assertTrue(r2.items.contains("トースト"))
    }

    @Test fun todo() {
        assertEquals("牛乳を買う", (p("牛乳買わなきゃ") as VoiceParser.Result.Todo).text)
        assertEquals("洗濯", (p("洗濯しなきゃ") as VoiceParser.Result.Todo).text)
    }

    @Test fun unknown() {
        assertTrue(p("こんにちは") is VoiceParser.Result.Unknown)
    }
}
