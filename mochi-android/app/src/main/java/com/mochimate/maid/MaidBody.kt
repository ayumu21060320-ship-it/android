package com.mochimate.maid

/** ホーム画面に出るメイドさんの体(2Dの絵 / 3Dモデル)に共通の動き */
interface MaidBody {
    fun react()
    fun bump(horizontal: Boolean, strength: Float)
    var tilt: Float
    fun setSpeaking(on: Boolean) {}
    /** 大きさを変える(1.0 がふつう) */
    fun setBodyScale(s: Float)

    // View の中で、からだが入っている範囲(0..1)。まわりは透明な余白
    val contentLeft: Float
    val contentRight: Float
    val contentTop: Float
    val contentBottom: Float
}
