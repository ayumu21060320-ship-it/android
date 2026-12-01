package com.mochimate.maid

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    @Test fun roundTripWithoutKeys() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val p = Prefs(c)
        p.masterName = "あゆむ"
        p.anthropicKey = "sk-ant-secret"
        WeightStore(c).set(java.time.LocalDate.of(2026, 11, 1), 95.2)
        c.getSharedPreferences("mochi_smarthome", 0).edit().putString("token", "T").putString("role_light", "dev1").commit()
        c.getSharedPreferences("mochi_lili_memory", 0).edit().putStringSet("tags", setOf("a", "b")).putFloat("x", 1.5f).commit()

        val json = JSONObject(Backup.toJson(c).toString())
        val text = json.toString()
        assertFalse("APIキーが入っている", text.contains("sk-ant-secret"))
        assertFalse(text.contains("\"token\""))

        // べつのデータに変えてから戻す
        p.masterName = "ちがう人"
        WeightStore(c).remove(java.time.LocalDate.of(2026, 11, 1))
        p.anthropicKey = "sk-ant-new"
        Backup.read(c, json)

        assertEquals("あゆむ", Prefs(c).masterName)
        assertEquals(95.2, WeightStore(c).all().first().second, 0.001)
        assertEquals("sk-ant-new", Prefs(c).anthropicKey) // いまのキーは残す
        assertEquals("dev1", c.getSharedPreferences("mochi_smarthome", 0).getString("role_light", null))
        assertTrue(c.getSharedPreferences("mochi_lili_memory", 0).getStringSet("tags", null) == setOf("a", "b"))
        assertEquals(1.5f, c.getSharedPreferences("mochi_lili_memory", 0).getFloat("x", 0f), 0.001f)
    }
}
