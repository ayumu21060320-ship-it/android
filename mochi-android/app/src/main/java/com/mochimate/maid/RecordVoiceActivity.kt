package com.mochimate.maid

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * リリの声の AI を作るための録音画面。
 * 文が1つずつ出るので「録音 → 聞く → 次へ」をくり返すだけ。
 * 録音は 24kHz・モノラルの WAV で、アプリの中に保存する。最後に zip にまとめて「ダウンロード」へ。
 */
class RecordVoiceActivity : MochiActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun px(v: Int) = (v * d).toInt()
    private lateinit var lines: List<String>
    private var index = 0
    private val dir by lazy { File(getExternalFilesDir(null), "voice_rec").apply { mkdirs() } }
    private val sp by lazy { getSharedPreferences("mochi_voice_rec", MODE_PRIVATE) }

    private lateinit var progress: TextView
    private lateinit var sentence: TextView
    private lateinit var status: TextView
    private lateinit var recBtn: TextView
    private lateinit var level: android.widget.ProgressBar

    private var recorder: AudioRecord? = null
    @Volatile private var recording = false
    private var player: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lines = assets.open("voice_corpus.txt").bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }
        index = sp.getInt("index", 0).coerceIn(0, lines.size - 1)

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(4), px(16), px(24)) }
        setContentView(ScrollView(this).apply { addView(col) })

        col.addView(text("静かな部屋で、スマホから口まで20cmくらいはなして、毎回同じ調子で読んでね。元気なリリをイメージして、少し明るめに。\n録音はこのスマホの中だけに保存されます。", 13f, sub = true))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding(px(18), px(16), px(18), px(18))
        }
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })
        progress = text("", 13f, sub = true)
        card.addView(progress)
        sentence = text("", 24f, bold = true).apply { setLineSpacing(0f, 1.25f); setPadding(0, px(10), 0, px(10)) }
        card.addView(sentence)
        level = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        card.addView(level, LinearLayout.LayoutParams(-1, px(8)))
        status = text("", 13f, sub = true).apply { setPadding(0, px(6), 0, 0) }
        card.addView(status)

        recBtn = button("● 録音する", filled = true) { if (recording) stopRecording() else startRecording() }
        card.addView(recBtn, LinearLayout.LayoutParams(-1, px(56)).apply { topMargin = px(12) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("‹ 前へ") { move(-1) }, LinearLayout.LayoutParams(0, px(46), 1f))
        row.addView(button("▶ 聞く") { play() }, LinearLayout.LayoutParams(0, px(46), 1f).apply { marginStart = px(8) })
        row.addView(button("次へ ›") { move(1) }, LinearLayout.LayoutParams(0, px(46), 1f).apply { marginStart = px(8) })
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })

        col.addView(button("まとめて保存（zip を「ダウンロード」へ）") { export() }, LinearLayout.LayoutParams(-1, px(50)).apply { topMargin = px(16) })
        col.addView(text("※ 全部そろっていなくても保存できます。目安は150文以上。録り直したい文は、その文で「録音する」を押せば上書きされます。", 12f, sub = true).apply { setPadding(0, px(6), 0, 0) })
        render()
    }

    override fun onPause() {
        super.onPause()
        if (recording) stopRecording()
        player?.release(); player = null
    }

    private fun file(i: Int) = File(dir, "%04d.wav".format(i + 1))

    private fun render() {
        val done = lines.indices.count { file(it).exists() }
        progress.text = "${index + 1} / ${lines.size}　（録音ずみ ${done}文）"
        sentence.text = lines[index]
        status.text = if (file(index).exists()) "✓ 録音ずみ（「▶ 聞く」で確認できます）" else "まだ録音していません"
        sp.edit().putInt("index", index).apply()
    }

    private fun move(step: Int) {
        if (recording) return
        index = (index + step).coerceIn(0, lines.size - 1)
        render()
    }

    // ---------- 録音 ----------
    private val rate = 24000

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7305); return
        }
        player?.release(); player = null
        MaidVoice.stop()
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            @Suppress("MissingPermission")
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4)
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { status.text = "マイクが使えませんでした…"; return }
        recorder = rec
        recording = true
        recBtn.text = "■ 止める（読み終わったら押してね）"
        status.text = "🎙 録音中…"
        val out = file(index)
        val tmp = File(dir, "tmp.pcm")
        rec.startRecording()
        thread {
            var peak = 0
            val buf = ShortArray(min)
            tmp.outputStream().buffered().use { os ->
                while (recording) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var p = 0
                    val bytes = ByteArray(n * 2)
                    for (i in 0 until n) {
                        val v = buf[i].toInt()
                        p = maxOf(p, abs(v))
                        bytes[i * 2] = (v and 0xff).toByte(); bytes[i * 2 + 1] = (v shr 8 and 0xff).toByte()
                    }
                    os.write(bytes)
                    peak = maxOf(peak, p)
                    val lv = (p * 100 / 32767)
                    runOnUiThread { level.progress = lv }
                }
            }
            rec.stop(); rec.release()
            writeWav(tmp, out)
            tmp.delete()
            val finalPeak = peak
            runOnUiThread {
                level.progress = 0
                status.text = when {
                    finalPeak > 32000 -> "⚠ 音が大きすぎて割れているかも。少しはなれて、もう一度録ってね"
                    finalPeak < 3000 -> "⚠ 声が小さいかも。もう少し近づいて、もう一度録ってね"
                    else -> "✓ 録音できました！「▶ 聞く」で確認して、よければ「次へ」"
                }
                render()
                if (finalPeak in 3000..32000) status.text = "✓ 録音できました！「▶ 聞く」で確認して、よければ「次へ」"
            }
        }
    }

    private fun stopRecording() {
        recording = false
        recorder = null
        recBtn.text = "● 録音する"
    }

    /** 生の音を WAV(24kHz・16bit・モノラル)にする。前後の無音は少し残して切る */
    private fun writeWav(pcm: File, wav: File) {
        val data = pcm.readBytes()
        val samples = data.size / 2
        fun s(i: Int) = (data[i * 2].toInt() and 0xff) or (data[i * 2 + 1].toInt() shl 8)
        val th = 1200
        var a = 0
        while (a < samples && abs(s(a).toShort().toInt()) < th) a++
        var b = samples - 1
        while (b > a && abs(s(b).toShort().toInt()) < th) b--
        val pad = rate / 5 // 0.2秒
        a = (a - pad).coerceAtLeast(0); b = (b + pad).coerceAtMost(samples - 1)
        val len = ((b - a + 1).coerceAtLeast(0)) * 2
        RandomAccessFile(wav, "rw").use { f ->
            f.setLength(0)
            fun i32(v: Int) { f.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())) }
            fun i16(v: Int) { f.write(byteArrayOf(v.toByte(), (v shr 8).toByte())) }
            f.write("RIFF".toByteArray()); i32(36 + len); f.write("WAVE".toByteArray())
            f.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16)
            f.write("data".toByteArray()); i32(len)
            f.write(data, a * 2, len)
        }
    }

    private fun play() {
        val f = file(index)
        if (!f.exists() || recording) return
        player?.release()
        player = MediaPlayer().apply { setDataSource(f.path); prepare(); start() }
    }

    // ---------- まとめて保存 ----------
    private fun export() {
        val done = lines.indices.filter { file(it).exists() }
        if (done.isEmpty()) { toast("まだ録音がありません"); return }
        status.text = "まとめています…"
        thread {
            val r = runCatching {
                val name = "lili_voice_${System.currentTimeMillis() / 1000}.zip"
                val os = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val v = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
                    contentResolver.openOutputStream(uri)!!
                } else {
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name).outputStream()
                }
                ZipOutputStream(os.buffered()).use { z ->
                    val list = StringBuilder()
                    for (i in done) {
                        val f = file(i)
                        z.putNextEntry(ZipEntry("wavs/${f.name}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
                        list.append(f.name).append('|').append(lines[i]).append('\n')
                    }
                    z.putNextEntry(ZipEntry("transcript.txt")); z.write(list.toString().toByteArray()); z.closeEntry()
                }
                name to done.size
            }
            runOnUiThread {
                r.onSuccess { (n, c) -> status.text = "✓ ${c}文を「ダウンロード」に保存しました（$n）"; toast("保存しました！") }
                    .onFailure { status.text = "保存できませんでした：${it.message}" }
            }
        }
    }

    // ---------- 部品 ----------
    private fun text(t: String, size: Float, bold: Boolean = false, sub: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(getColor(if (sub) R.color.ink_sub else R.color.ink)); if (bold) paint.isFakeBoldText = true
    }

    private fun button(t: String, filled: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 15f; gravity = Gravity.CENTER; paint.isFakeBoldText = true
        setTextColor(if (filled) 0xFFFFFFFF.toInt() else getColor(R.color.accent))
        setBackgroundResource(if (filled) R.drawable.button_bg else R.drawable.button_sub_bg)
        setOnClickListener { onClick() }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
