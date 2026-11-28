package com.mochimate.maid

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * YouTube アプリの「共有」→「もちもちメイド」で、その動画をテレビで再生する。
 * 画面は出さずに、送ったら閉じる。
 */
class ShareToTvActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val id = TvControl.videoIdFrom(text)
        when {
            id == null -> { toast("YouTube の動画が見つかりませんでした…"); finish() }
            TvControl.saved(this) == null -> {
                toast("テレビがまだ選ばれていません。「おうちの家電」でテレビをさがしてくださいね")
                startActivity(Intent(this, SmartHomeActivity::class.java)); finish()
            }
            else -> {
                toast("テレビで再生しますね！")
                TvControl.playVideo(this, id) { r ->
                    r.onFailure { toast(it.message ?: "うまくいきませんでした…") }
                    finish()
                }
            }
        }
    }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_LONG).show()
}
