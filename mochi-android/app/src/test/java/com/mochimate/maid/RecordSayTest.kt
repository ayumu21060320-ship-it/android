package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordSayTest {
    @Test fun estimateSaysDaitai() {
        assertEquals("カレー、おいしそう！だいたい520kcalで夜ごはんにつけておきました♪", RecordSay.meal(Meal.DINNER, listOf("カレー"), 520, false))
    }
    @Test fun officialSaysPackage() {
        assertEquals("イギリストースト、朝からえらいです！パッケージの表示どおり180kcalで朝ごはんにつけておきました♪", RecordSay.meal(Meal.BREAKFAST, listOf("イギリストースト（1枚）"), 180, true))
    }
    @Test fun yesterdayAndManyItems() {
        assertEquals("ラーメンと餃子など、おいしそう！だいたい1200kcalで昨日の昼ごはんにつけておきました♪", RecordSay.meal(Meal.LUNCH, listOf("ラーメン", "餃子", "ライス", "ビール"), 1200, false, "昨日の"))
    }
}
