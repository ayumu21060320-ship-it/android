package com.mochimate.maid

import org.json.JSONArray
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** リリの決まったセリフに、ちゃんと声(ogg)がついているか */
class VoiceClipTest {
    @Test fun everyLineHasAClip() {
        val dir = File("src/main/assets/voice")
        val text = File(dir, "lines.json").readText()
        val n = text.trim().removePrefix("[").removeSuffix("]").split("\",\n\"").size
        for (i in 0 until n) assertTrue("missing %03d.ogg".format(i), File(dir, "%03d.ogg".format(i)).exists())
    }
}
