package com.mochimate.maid

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * メイドさんの声。いまはスマホに入っている読み上げ機能を使う(無料・どんな文でも読める)。
 * あとで VOICEVOX や声優さんの音声ファイルに差し替えるときも、呼ぶ側はこのままでいい。
 */
object MaidVoice {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    /** しゃべり始め/終わり(口パク用)。どのスレッドから呼ばれるかは決まっていない */
    var onSpeaking: ((Boolean) -> Unit)? = null

    private fun ensure(c: Context) {
        if (tts != null) return
        tts = TextToSpeech(c.applicationContext) { status ->
            val t = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            t.setLanguage(Locale.JAPAN)
            t.setPitch(1.5f)      // 高めの声でメイドさんっぽく
            t.setSpeechRate(1.1f)
            t.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(id: String?) { onSpeaking?.invoke(true) }
                override fun onDone(id: String?) { onSpeaking?.invoke(false); fireDone() }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { onSpeaking?.invoke(false); fireDone() }
                override fun onStop(id: String?, interrupted: Boolean) { onSpeaking?.invoke(false) }
            })
            ready = true
            pending?.let { pending = null; t.speak(it, TextToSpeech.QUEUE_FLUSH, null, "maid") }
        }
    }

    /** 声を出してよい状況か(設定・マナーモード・イヤホン) */
    fun allowed(c: Context): Boolean {
        val p = Prefs(c)
        if (!p.voiceEnabled) return false
        val am = c.getSystemService(AudioManager::class.java) ?: return false
        val phones = headphones(am)
        if (p.voiceOnlyHeadphones && !phones) return false
        // マナーモード・サイレントの時は、イヤホンをしている時だけ
        return phones || am.ringerMode == AudioManager.RINGER_MODE_NORMAL
    }

    private fun headphones(am: AudioManager) = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type in setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        )
    }

    // しゃべり終わった時に一度だけ呼ぶ(声で会話する時に、次の聞き取りを始めるため)
    private var doneCb: (() -> Unit)? = null
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private fun fireDone() {
        val cb = doneCb ?: return
        doneCb = null
        mainHandler.post(cb)
    }

    /** しゃべって、終わったら onDone を呼ぶ(しゃべれない時はすぐ呼ぶ) */
    fun speakThen(c: Context, text: String, onDone: () -> Unit) {
        doneCb = null
        if (clean(text).isBlank()) { onDone(); return }
        doneCb = onDone
        speak(c, text, force = true)
    }

    fun speak(c: Context, text: String, force: Boolean = false) {
        if (!force && !allowed(c)) return
        // 決まったセリフは、VOICEVOX(春日部つむぎ)で作った声で
        clipFor(c, text)?.let { playClip(c, it); return }
        val line = clean(text)
        if (line.isBlank()) return
        stopClip()
        ensure(c)
        val t = tts
        if (ready && t != null) {
            tone(t, text)
            t.speak(line, TextToSpeech.QUEUE_FLUSH, null, "maid")
        } else pending = line
    }

    /** セリフの気分で声を変える: うれしい→高め・速め、しょんぼり→低め・ゆっくり、びっくり→高め */
    fun mood(text: String): Pair<Float, Float> = when {
        Regex("ごめん|そっか|うぅ|つかれ|しょんぼり|残念|…{2,}|眠").containsMatchIn(text) -> 1.35f to 0.95f
        Regex("[！!]{1}.*[？?]|えっ|わっ|ほんと").containsMatchIn(text) -> 1.7f to 1.15f
        Regex("♪|えへへ|やった|うれし|いいですね|すごい|！").containsMatchIn(text) -> 1.6f to 1.12f
        else -> 1.5f to 1.05f
    }

    private fun tone(t: TextToSpeech, text: String) {
        val (pitch, rate) = mood(text)
        t.setPitch(pitch)
        t.setSpeechRate(rate)
    }

    // ---------- VOICEVOX の声(assets/voice/NNN.ogg と lines.json) ----------
    // 音声: VOICEVOX:春日部つむぎ

    @Volatile private var clips: Map<String, Int>? = null
    private var player: android.media.MediaPlayer? = null

    /** くらべやすくする: 記号・絵文字・空白をとる */
    fun key(s: String): String = clean(s).replace(Regex("[\\s、。！？!?…ー〜・「」]"), "")

    /** このセリフの声(VOICEVOX)が入っているか */
    fun hasClip(c: Context, text: String) = clipFor(c, text) != null

    private fun clipFor(c: Context, text: String): Int? {
        val map = clips ?: runCatching {
            val arr = org.json.JSONArray(c.assets.open("voice/lines.json").bufferedReader().use { it.readText() })
            (0 until arr.length()).associate { key(arr.getString(it)) to it }
        }.getOrDefault(emptyMap()).also { clips = it }
        return map[key(text)]
    }

    private fun playClip(c: Context, index: Int) {
        tts?.stop()
        stopClip()
        runCatching {
            val afd = c.assets.openFd("voice/%03d.ogg".format(index))
            player = android.media.MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setOnCompletionListener { onSpeaking?.invoke(false); it.release(); if (player === it) player = null; fireDone() }
                setOnErrorListener { mp, _, _ -> onSpeaking?.invoke(false); mp.release(); if (player === mp) player = null; fireDone(); true }
                prepare()
                start()
            }
            onSpeaking?.invoke(true)
        }.onFailure { android.util.Log.w("MaidVoice", "clip $index failed", it) }
    }

    private fun stopClip() {
        player?.let { runCatching { it.stop(); it.release() } }
        if (player != null) onSpeaking?.invoke(false)
        player = null
    }

    fun stop() {
        stopClip()
        tts?.stop()
    }

    /** 絵文字や記号は読まない。長すぎるセリフは最初の2文くらいまで */
    fun clean(text: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val skip = Character.charCount(cp) > 1 ||        // 絵文字(サロゲートペア)
                cp in 0x2190..0x2BFF || cp in 0xFE00..0xFE0F || cp == 0x200D || cp == 0x20E3 || cp == '♪'.code
            if (!skip) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        var s = sb.toString().replace("…", "、").replace("\n", "。").replace(Regex("[〜~]+"), "ー").replace(Regex("\\s+"), " ").trim()
        if (s.length > 80) {
            val cut = s.indexOfAny(charArrayOf('。', '！', '？', '!', '?'), 30)
            s = if (cut in 30..100) s.substring(0, cut + 1) else s.take(80)
        }
        return s
    }
}
