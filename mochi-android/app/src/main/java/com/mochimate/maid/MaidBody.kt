package com.mochimate.maid

/** ホーム画面に出るメイドさんの体(2Dの絵 / 3Dモデル)に共通の動き */
interface MaidBody {
    fun react()
    /** 動きを1つする(手をふる・のびをする…)。3D だけ */
    fun play(name: String) {}
    fun bump(horizontal: Boolean, strength: Float)
    var tilt: Float
    fun setSpeaking(on: Boolean) {}
    /** 歩く向き(-1 左 / 0 止まる / 1 右)。3D だけ */
    fun walk(dir: Int, speedDp: Float) {}
    /** 手前に歩いてくる / 背中を向けて戻っていく / すぐ元の立ち姿に戻る。3D だけ */
    fun approach() {}
    fun retreat() {}
    fun stand() {}
    /** 歩き回るタイプ(3D)なら true。2D はふわふわ漂う */
    val walks: Boolean get() = false

    /** 大きさを変える(1.0 がふつう) */
    fun setBodyScale(s: Float)

    // View の中で、からだが入っている範囲(0..1)。まわりは透明な余白
    val contentLeft: Float
    val contentRight: Float
    val contentTop: Float
    val contentBottom: Float
}
