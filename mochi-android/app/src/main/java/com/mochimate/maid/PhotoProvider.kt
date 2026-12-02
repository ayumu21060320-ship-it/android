package com.mochimate.maid

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * カメラアプリに「ここに写真を保存してね」と渡すための、小さな入れもの(アプリの中の一時フォルダだけ)。
 * レシートの写真を読み取ったら消す。
 */
class PhotoProvider : ContentProvider() {
    companion object {
        fun authority(c: Context) = "${c.packageName}.photo"
        fun file(c: Context) = File(File(c.cacheDir, "photos").apply { mkdirs() }, "receipt.jpg")
        fun uri(c: Context): Uri = Uri.parse("content://${authority(c)}/receipt.jpg")
    }

    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = file(context!!)
        if (mode.contains("w")) f.delete()
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode).let {
            if (mode.contains("w")) it or ParcelFileDescriptor.MODE_CREATE else it
        })
    }
    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
