package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartHomeTest {
    @Test fun signMatchesSwitchBotRule() {
        assertEquals("EBPDDMWP/0YZP+EOJF/QVSF/QYKSSSTGBLOA51/DHZU=", SmartHome.sign("tok", "sec", "1700000000000", "abc"))
    }

    @Test fun voiceAppliance() {
        val a = VoiceParser.parse("エアコンつけて") as VoiceParser.Result.Home
        assertEquals("aircon", a.device); assertTrue(a.on)
        val b = VoiceParser.parse("冷房25度でつけて") as VoiceParser.Result.Home
        assertEquals("cool", b.mode); assertEquals(25, b.temp)
        val c = VoiceParser.parse("電気消して") as VoiceParser.Result.Home
        assertEquals("light", c.device); assertEquals(false, c.on)
    }

    @Test fun voiceTv() {
        assertEquals("youtube", (VoiceParser.parse("テレビでYouTube開いて") as VoiceParser.Result.Home).mode)
        assertEquals("voldown", (VoiceParser.parse("テレビの音量下げて") as VoiceParser.Result.Home).mode)
    }
}
