package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Test

class MaidVoiceTest {
    @Test fun dropsEmojiAndSymbols() {
        assertEquals("おかえりなさい。今日は雨です", MaidVoice.clean("🏠おかえりなさい♪\n今日は☔雨です"))
    }
    @Test fun ellipsisBecomesPause() {
        assertEquals("そろそろ寝ませんか、", MaidVoice.clean("そろそろ寝ませんか…"))
    }
}
