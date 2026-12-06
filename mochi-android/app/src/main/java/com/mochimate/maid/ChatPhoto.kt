package com.mochimate.maid

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import java.io.File

/** 会話に出す写真。小さくしてスマホの中だけに保存する(外には送らない・バックアップにも入れない) */
object ChatPhoto {

    private fun dir(c: Context) = File(c.noBackupFilesDir, "chat_photos")

    /** 写真(JPEG)を小さくして保存し、ファイル名を返す */
    fun save(c: Context, jpeg: ByteArray, at: Long): String? = runCatching {
        val src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)!!
        val scale = minOf(1f, 720f / maxOf(src.width, src.height))
        val bmp = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val name = "p$at.jpg"
        dir(c).mkdirs()
        File(dir(c), name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
        name
    }.getOrNull()

    /** 会話に残っていない写真を消す */
    fun cleanup(c: Context, keep: Set<String>) {
        runCatching { dir(c).listFiles()?.forEach { if (it.name !in keep) it.delete() } }
    }

    /** 吹き出しの代わりに出す写真(角を丸く)。ファイルがなければ null */
    fun view(c: Context, name: String, widthPx: Int): View? {
        val f = File(dir(c), name)
        if (!f.exists()) return null
        val bmp = runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() ?: return null
        val r = 18 * c.resources.displayMetrics.density
        return ImageView(c).apply {
            setImageBitmap(bmp)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            maxWidth = widthPx
            maxHeight = widthPx * 4 / 3
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, r)
            }
        }
    }
}
