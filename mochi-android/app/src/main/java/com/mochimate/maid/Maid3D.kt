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
            }
        }
        return !p.maid3dFailed
    }

    private val kills = ArrayList<Long>()

    /** 3D を描く裏側がスマホに止められた(アプリを閉じた時など)。10分に3回までは作り直してよい(true) */
    fun killedOnce(): Boolean {
        val now = System.currentTimeMillis()
        kills.removeAll { now - it > 600_000 }
        kills += now
        return kills.size <= 3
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
        if (recent.size >= 4 && p.maid3dLoading) p.maid3dFailed = true
    }

    /** 設定の「もう一度ためす」 */
    fun retry(c: Context) {
        val p = Prefs(c)
        p.maid3dFailed = false
        p.maid3dStrikes = 0
        p.maid3dLoading = false
        p.overlayStarts = ""
    }
}
