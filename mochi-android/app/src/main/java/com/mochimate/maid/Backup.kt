package com.mochimate.maid

import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * データのバックアップ(ファイルに書き出す/読み込む)。サーバーは使わない。
 * API キーや家電のキーは入れない(ファイルが人に渡っても困らないように)。機種ごとの値(歩数センサー・3Dの不具合記録など)も入れない。
 */
object Backup {

    const val REQ_EXPORT = 7401
    const val REQ_IMPORT = 7402

    /** バックアップするデータ(スマホの中の保存場所の名前) */
    private val STORES = listOf(
        "mochi_prefs", "mochi_money", "mochi_weight", "mochi_calorie", "mochi_condition", "mochi_chat", "mochi_lili_memory",
        "mochi_routine", "mochi_schedule", "mochi_todo", "mochi_garbage", "mochi_focus", "mochi_history", "mochi_screen",
        "mochi_steps_hist", "mochi_setup", "mochi_smarthome", "mochi_tv", "mochi_ai_usage", "mochi_onboarding",
    )

    /** 入れない項目 */
    private val SKIP = mapOf(
        "mochi_prefs" to setOf("anthropic_key", "anthropic_key_at", "gemini_key", "gemini_key_at", "steps_sensor_last", "maid_3d_strikes", "maid_3d_loading", "maid_3d_failed"),
        "mochi_smarthome" to setOf("token", "secret"),
    )

    private fun sp(c: Context) = c.getSharedPreferences("mochi_backup", Context.MODE_PRIVATE)
    fun lastAt(c: Context): Long = sp(c).getLong("last", 0L)

    fun fileName() = "mochi-maid-backup-${LocalDate.now()}.json"

    fun startExport(a: Activity) {
        @Suppress("DEPRECATION")
        a.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, fileName()), REQ_EXPORT)
    }

    fun startImport(a: Activity) {
        @Suppress("DEPRECATION")
        a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*"), REQ_IMPORT)
    }

    /** onActivityResult から呼ぶ。処理したら true */
    fun onResult(a: Activity, requestCode: Int, resultCode: Int, data: Intent?, onDone: () -> Unit): Boolean {
        if (requestCode != REQ_EXPORT && requestCode != REQ_IMPORT) return false
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) return true
        if (requestCode == REQ_EXPORT) {
            val ok = runCatching { write(a, uri) }.isSuccess
            if (ok) sp(a).edit().putLong("last", System.currentTimeMillis()).apply()
            AlertDialog.Builder(a).setMessage(
                if (ok) "保存しました！\n新しいスマホでは、設定の「バックアップから戻す」でこのファイルを選んでくださいね。\n\n※ AIのキーと家電のキーは入っていないので、戻したあとにもう一度入れてください。"
                else "保存できませんでした…別の場所でためしてください。",
            ).setPositiveButton("OK", null).show()
            onDone()
        } else {
            val json = runCatching { a.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            val obj = json?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (obj == null || obj.optString("app") != "mochi-maid") {
                AlertDialog.Builder(a).setMessage("このファイルは、もちもちメイドのバックアップではないみたいです。").setPositiveButton("OK", null).show()
                return true
            }
            val at = obj.optString("exported").take(10)
            AlertDialog.Builder(a).setTitle("バックアップから戻す")
                .setMessage("${at}に保存したデータに戻します。\n今このスマホにあるデータは、バックアップの内容に置きかわります。よろしいですか？")
                .setPositiveButton("戻す") { _, _ ->
                    val ok = runCatching { read(a, obj) }.isSuccess
                    if (!ok) {
                        AlertDialog.Builder(a).setMessage("戻せませんでした…ファイルがこわれているかもしれません。").setPositiveButton("OK", null).show()
                        return@setPositiveButton
                    }
                    AlertDialog.Builder(a).setMessage("戻しました！アプリを開き直しますね。\n\n※ AIのキーと家電のキーは、設定からもう一度入れてください。")
                        .setCancelable(false)
                        .setPositiveButton("OK") { _, _ -> restart(a) }.show()
                }
                .setNegativeButton("やめる", null).show()
        }
        return true
    }

    /** いまのデータを JSON にする */
    fun toJson(c: Context): JSONObject {
        val stores = JSONObject()
        for (name in STORES) {
            val skip = SKIP[name].orEmpty()
            val o = JSONObject()
            for ((k, v) in c.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                if (k in skip || v == null) continue
                val e = JSONObject()
                when (v) {
                    is String -> e.put("t", "s").put("v", v)
                    is Int -> e.put("t", "i").put("v", v)
                    is Long -> e.put("t", "l").put("v", v)
                    is Float -> e.put("t", "f").put("v", v.toDouble())
                    is Boolean -> e.put("t", "b").put("v", v)
                    is Set<*> -> e.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                    else -> continue
                }
                o.put(k, e)
            }
            stores.put(name, o)
        }
        return JSONObject().put("app", "mochi-maid").put("version", 1)
            .put("exported", java.time.LocalDateTime.now().toString()).put("stores", stores)
    }

    private fun write(c: Context, uri: Uri) {
        c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(toJson(c).toString().toByteArray(Charsets.UTF_8)) }
    }

    /** JSON からデータを戻す。キー類はいまのスマホのものを残す */
    fun read(c: Context, obj: JSONObject) {
        val stores = obj.getJSONObject("stores")
        for (name in STORES) {
            val o = stores.optJSONObject(name) ?: continue
            val sp = c.getSharedPreferences(name, Context.MODE_PRIVATE)
            val keep = SKIP[name].orEmpty().mapNotNull { k -> sp.all[k]?.let { k to it } }
            val e = sp.edit().clear()
            for (k in o.keys()) {
                if (k in SKIP[name].orEmpty()) continue
                val x = o.getJSONObject(k)
                when (x.getString("t")) {
                    "s" -> e.putString(k, x.getString("v"))
                    "i" -> e.putInt(k, x.getInt("v"))
                    "l" -> e.putLong(k, x.getLong("v"))
                    "f" -> e.putFloat(k, x.getDouble("v").toFloat())
                    "b" -> e.putBoolean(k, x.getBoolean("v"))
                    "ss" -> e.putStringSet(k, x.getJSONArray("v").let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() })
                }
            }
            for ((k, v) in keep) when (v) {
                is String -> e.putString(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v); is Boolean -> e.putBoolean(k, v)
            }
            e.commit()
        }
    }

    /** 戻したデータで読み直すため、アプリを開き直す */
    private fun restart(a: Activity) {
        val i = Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val pi = PendingIntent.getActivity(a, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
        a.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, System.currentTimeMillis() + 400, pi)
        OverlayService.stop(a)
        a.finishAffinity()
        Runtime.getRuntime().exit(0)
    }
}
