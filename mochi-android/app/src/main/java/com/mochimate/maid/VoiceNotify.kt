package com.mochimate.maid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon

/**
 * リリからのボイスメッセージを、スマホの通知で届ける(LINEのメッセージ通知のような形)。
 * 通知の「▶ 聞く」を押すと、アプリを開かずにその場で声が流れる。
 * 通知には中身の文は出さない(聞くまでのおたのしみ・人に見られても大丈夫なように)。
 */
object VoiceNotify {
    private const val CHANNEL = "lili_voice"
    private const val ID = 14 // 13 はスマホの使いすぎの通知
    const val EXTRA_LINE = "line"
    const val EXTRA_AT = "at"

    fun post(c: Context, line: String, at: Long, heard: Boolean = false) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "リリからのボイスメッセージ", NotificationManager.IMPORTANCE_HIGH))
        val face = runCatching { Icon.createWithBitmap(BitmapFactory.decodeResource(c.resources, R.drawable.diary_face_normal)) }.getOrNull()
        val lili = Person.Builder().setName("リリ").apply { face?.let { setIcon(it) } }.build()
        val me = Person.Builder().setName(Prefs(c).masterName).build()
        val style = Notification.MessagingStyle(me)
            .addMessage(if (heard) "🎤 ボイスメッセージ（聞きました）" else "🎤 ボイスメッセージ", at, lili)
        val open = PendingIntent.getActivity(c, 6, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val play = PendingIntent.getBroadcast(
            c, 7,
            Intent(c, VoicePlayReceiver::class.java).putExtra(EXTRA_LINE, line).putExtra(EXTRA_AT, at),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching {
            nm.notify(ID, Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setStyle(style)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setWhen(at)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, if (heard) "▶ もう一度聞く" else "▶ 聞く", play).build())
                .build())
        }
    }
}

/** 通知の「▶ 聞く」: アプリを開かずに声を流す */
class VoicePlayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = context.applicationContext
        val line = intent.getStringExtra(VoiceNotify.EXTRA_LINE) ?: return
        val at = intent.getLongExtra(VoiceNotify.EXTRA_AT, 0L)
        val result = goAsync()
        var finished = false
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        fun finish() { if (!finished) { finished = true; runCatching { result.finish() } } }
        runCatching { ChatStore(c).markHeard(at) }
        VoiceNotify.post(c, line, at, heard = true)
        MaidVoice.speakThen(c, line) { finish() }
        // 読み上げがうまく動かなかった時のための保険
        handler.postDelayed({ finish() }, 25_000L)
    }
}
