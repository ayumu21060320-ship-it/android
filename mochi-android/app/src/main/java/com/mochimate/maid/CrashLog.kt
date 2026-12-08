package com.mochimate.maid

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * アプリが落ちた時の記録。次に開いた時に「こんなエラーでした」と見せて、コピーできるようにする。
 * (記録はスマホの中だけ。どこにも送らない)
 */
object CrashLog {
    private fun file(c: Context) = File(c.filesDir, "last_crash.txt")

    fun install(c: Context) {
        val app = c.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val text = buildString {
                    val ver = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
                    append("version ").append(ver).append(" / Android ").append(Build.VERSION.RELEASE)
                    append(" / ").append(Build.MODEL).append('\n')
                    append("thread ").append(t.name).append('\n')
                    append(e.stackTraceToString().take(6000))
                }
                file(app).writeText(text)
                // 3D(WebView)まわりで落ちたなら、次からはリリの絵で出す
                if (text.contains("WebView", true) || text.contains("chromium", true) || text.contains("Maid3D")) {
                    Prefs(app).maid3dFailed = true
                    Maid3D.note(app, "アプリが落ちた(3Dまわり: ${e.javaClass.simpleName}) → 絵に切り替え")
                }
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** 前回落ちていたら、その記録を見せる(1回だけ) */
    fun showIfAny(a: Activity) {
        val f = file(a)
        if (!f.exists()) return
        val text = runCatching { f.readText() }.getOrDefault("")
        if (text.isBlank()) { f.delete(); return }
        val tv = TextView(a).apply {
            this.text = text
            textSize = 11f
            setTextIsSelectable(true)
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        AlertDialog.Builder(a)
            .setTitle("前回、アプリが止まってしまいました")
            .setView(ScrollView(a).apply { addView(tv) })
            .setOnDismissListener { f.delete() }
            .setPositiveButton("コピー") { _, _ ->
                a.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("crash", text))
                Toast.makeText(a, "コピーしました", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("閉じる", null)
            .show()
    }
}
