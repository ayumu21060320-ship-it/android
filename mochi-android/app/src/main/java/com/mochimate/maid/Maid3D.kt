package com.mochimate.maid

import android.content.Context

/**
 * 3D のリリを出してよいかの見張り。
 * 3D(WebView)がメモリ不足などで落ちると、アプリごと落ちて何度も起動し直すことがある。
 * それを見つけたら 3D をお休みして、リリの絵で出す(設定からもう一度ためせる)。
 */
object Maid3D {
    private var checkedThisProcess = false

    fun allowed(c: Context): Boolean {
        val p = Prefs(c)
        if (!checkedThisProcess) {
            checkedThisProcess = true
            // 前のプロセスが 3D を読み込み中のまま終わっていた
            if (p.maid3dLoading) {
                p.maid3dLoading = false
                p.maid3dStrikes = p.maid3dStrikes + 1
                if (p.maid3dStrikes >= 2) p.maid3dFailed = true
                note(c, "読み込み中にアプリが終わった(${p.maid3dStrikes}回目)" + if (p.maid3dFailed) " → 絵に切り替え" else "")
            }
        }
        return !p.maid3dFailed
    }

    /** 3D をやめた・作り直した理由を残す(設定の「もう一度ためす」の下に出る) */
    fun note(c: Context, what: String) {
        val p = Prefs(c)
        val t = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("M/d H:mm"))
        p.maid3dLog = (listOf("$t $what(3D ${Maid3DView.alive}人)") + p.maid3dLog.lines().filter { it.isNotBlank() }).take(5).joinToString("\n")
    }

    /** 一度も描けないまま止められた回数(続けて)。描けたら 0 に戻す */
    var noReadyRun = 0

    private val kills = HashMap<String, ArrayList<Long>>()

    /** 作ってすぐ止められた。1分に3回までは作り直してよい(true)。which: "app" / "overlay" */
    fun killedOnce(which: String): Boolean {
        val now = System.currentTimeMillis()
        val l = kills.getOrPut(which) { ArrayList() }
        l.removeAll { now - it > 60_000 }
        l += now
        return l.size <= 3
    }

    fun loadingStarted(c: Context) { Prefs(c).maid3dLoading = true }

    fun loaded(c: Context) {
        val p = Prefs(c)
        p.maid3dLoading = false
        p.maid3dStrikes = 0
    }

    /** ホーム画面のメイドさんが起動するたびに呼ぶ。2分のうちに3回以上なら落ち続けているとみなす */
    fun overlayStarted(c: Context) {
        val p = Prefs(c)
        val now = System.currentTimeMillis()
        val recent = p.overlayStarts.split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < 120_000 } + now
        p.overlayStarts = recent.takeLast(5).joinToString(",")
        // 更新や入れ直しでも起動し直すので、それだけでは 3D をやめない。
        // 3D の読み込み中に何度も落ちている時(読み込み中の印が残っている)だけ、お休みにする
        if (recent.size >= 4 && p.maid3dLoading && !p.maid3dFailed) {
            p.maid3dFailed = true
            note(c, "ホーム画面のリリが読み込み中に何度も落ちた → 絵に切り替え")
        }
    }

    /** 設定の「もう一度ためす」 */
    fun retry(c: Context) {
        if (Prefs(c).maid3dFailed) note(c, "3Dをもう一度ためす(リセット)")
        val p = Prefs(c)
        p.maid3dFailed = false
        p.maid3dStrikes = 0
        p.maid3dLoading = false
        p.overlayStarts = ""
    }
}
