package com.mochimate.maid

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * 3D のリリ(VRM)。assets/maid3d の中の three.js + three-vrm で描いている。
 * 読み込めなかった時や WebGL が使えない時は onFailed を呼ぶ(→ 2D に戻す)。
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class Maid3DView(
    context: Context,
    /** アプリの中のカード用(ふとももから上・歩かない・大きさはレイアウトに従う) */
    private val card: Boolean = false,
    /** カード用: 下に余分に描く高さ(dp)。大きさはそのままで、ドレスの下のほうがうすく見える */
    private val belowDp: Int = 0,
    private val onFailed: () -> Unit,
) : FrameLayout(context), MaidBody {

    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var failed = false
    /** 描く裏側がスマホに止められた(このスマホで3Dが動かないのではない)。作り直せばまた出せる */
    var killed = false
        private set
    /** 一度でも 3D が描けた */
    var everReady = false
        private set
    /** 作った時刻(作ってすぐ止められるのが続くかを見る) */
    val createdAt = System.currentTimeMillis()
    /** release() 済み(もう使えない) */
    var released = false
        private set
    /** やめた理由(記録用) */
    var why = ""
        private set
    /** 3D が描けるようになった時に一度だけ */
    var onReady: (() -> Unit)? = null
    private lateinit var web: WebView
    private var snaps: List<android.graphics.Bitmap> = emptyList()
    private var cover: android.widget.ImageView? = null

    init {
        alive++
        Maid3D.loadingStarted(context)
        if (card) {
            // ホームのリリ: 前に撮っておいた写真を、すぐに出しておく(開いてすぐリリがいるように)。
            // 3D の部品(WebView)を作るのは重くて画面が止まるので、写真が1回映ってから作る
            snapFiles(context).firstOrNull()?.let { f ->
                runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull()?.let { b ->
                    snaps = listOf(b)
                    cover = android.widget.ImageView(context).apply {
                        scaleType = android.widget.ImageView.ScaleType.FIT_XY
                        setImageBitmap(b)
                    }
                    addView(cover, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                }
            }
        } else setupWeb()
        // 45秒たっても表示できなければあきらめて 2D に
        main.postDelayed({ if (!ready) { why = "45秒たっても表示できなかった"; fail() } }, 45_000)
    }

    private fun setupWeb() {
        if (::web.isInitialized || released) return
        web = WebView(context)
        web.setBackgroundColor(Color.TRANSPARENT)
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        // アプリが裏にいる間も、描く裏側をアプリと同じくらい大事に扱ってもらう(止められにくく)
        runCatching { web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false) }
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.webViewClient = object : WebViewClient() {
            // 3D を描く裏のプロセスがメモリ不足などで落ちた時。何もしないとアプリごと落ちるので、
            // ここで受け止めて、リリの絵に切り替える
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                android.util.Log.w("Maid3D", "render process gone (crash=${detail.didCrash()})")
                (view.parent as? android.view.ViewGroup)?.removeView(view)
                runCatching { view.destroy() }
                ready = false
                killed = !detail.didCrash()
                why = if (killed) "描く裏側がスマホに止められた" else "描く裏側が落ちた"
                main.post { fail() }
                return true
            }

            // assets をアプリの中だけのアドレス(https://mochi.local/)で配る。ネットには出ない
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val u = req.url
                if (u.host != HOST) return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null)
                val path = u.path?.trimStart('/') ?: return null
                if (!path.startsWith("maid3d/") || path.contains("..")) return null
                val mime = when {
                    path.endsWith(".html") -> "text/html"
                    path.endsWith(".js") -> "text/javascript"
                    path.endsWith(".vrm") -> "application/octet-stream"
                    else -> "application/octet-stream"
                }
                return runCatching { WebResourceResponse(mime, "utf-8", context.assets.open(path)) }.getOrNull()
            }
        }
        addView(web, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        web.loadUrl("https://$HOST/maid3d/index.html" + if (card) "?frame=card&below=$belowDp" else "")
    }

    // ---- 開いてすぐ出す写真 ----
    /** 写真が今の大きさと同じ形の時だけ、3D の上にかぶせる(形が違うと位置がずれるので出さない) */
    private fun applyCover() {
        val c = cover ?: return
        val b = snaps.firstOrNull() ?: return
        if (width == 0 || height == 0) return
        // 写真は細かさを抑えて描いた大きさ(画面の点の数と違う)なので、縦横の比が同じなら引きのばして重ねる(3D と同じ)。
        // 形が違う(ちがう場所で撮った写真)と位置がずれるので出さない
        if (kotlin.math.abs(b.width.toFloat() / b.height - width.toFloat() / height) >= 0.004f) { removeView(c); cover = null; snaps = emptyList() }
    }

    /** 3D が描けたら、写真をふわっと消す */
    private fun dropCover() {
        snaps = emptyList()
        val c = cover ?: return
        cover = null
        c.animate().alpha(0f).setStartDelay(250).setDuration(300).withEndAction { removeView(c) }.start()
    }

    /** 3D 側から届いた写真を保存する(大きさごとに1枚、新しい3枚まで) */
    private fun saveSnap(dataUrl: String) {
        val w = width; val h = height
        if (w == 0 || h == 0) return
        Thread {
            runCatching {
                val bytes = android.util.Base64.decode(dataUrl.substringAfter(","), android.util.Base64.DEFAULT)
                val dir = context.noBackupFilesDir
                java.io.File(dir, "lili_snap_${w}x$h.webp").writeBytes(bytes)
                snapFiles(context).drop(3).forEach { it.delete() }
            }
        }.start()
    }

    // 画面の上でどれくらいの速さで動いているかを 3D 側に伝える(髪・スカートのなびき用)
    private val loc = IntArray(2)
    private var lastX = Int.MIN_VALUE
    private var lastY = 0
    private var sentVX = 0f
    private var sentVY = 0f
    private val tracker = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || visibility != View.VISIBLE) return
            getLocationOnScreen(loc)
            val d = resources.displayMetrics.density
            var vx = 0f
            var vy = 0f
            if (lastX != Int.MIN_VALUE) {
                vx = (loc[0] - lastX) / d / 1000f / (TRACK_MS / 1000f)
                vy = (loc[1] - lastY) / d / 1000f / (TRACK_MS / 1000f)
            }
            lastX = loc[0]; lastY = loc[1]
            if (kotlin.math.abs(vx - sentVX) > 0.05f || kotlin.math.abs(vy - sentVY) > 0.05f) {
                sentVX = vx; sentVY = vy
                js("mochi.move($vx, $vy)")
            }
            main.postDelayed(this, TRACK_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 写真が1回画面に映ってから、3D の部品を作る
        if (!::web.isInitialized) postOnAnimation { main.post { setupWeb() } }
        if (!card) main.post(tracker)
        js("mochi.pause(false)")
    }

    private inner class Bridge {
        @JavascriptInterface fun ready() { main.post { ready = true; everReady = true; Maid3D.noReadyRun = 0; Maid3D.loaded(context); dropCover(); onReady?.invoke(); onReady = null } }
        @JavascriptInterface fun snapshot(dataUrl: String) { if (card && dataUrl.length < 8_000_000) main.post { saveSnap(dataUrl) } }
        @JavascriptInterface fun failed(msg: String?) { main.post { why = "読み込みに失敗: ${msg?.take(60)}"; fail() } }
    }

    private fun fail() {
        if (failed) return
        failed = true
        onFailed()
    }

    // 触られた時はぜんぶ自分(ドラッグ・タップ)で受け取る。WebView には渡さない
    override fun onInterceptTouchEvent(ev: MotionEvent?) = true

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (card) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        val d = resources.displayMetrics.density * scale
        setMeasuredDimension((WIDTH_DP * d).toInt(), (HEIGHT_DP * d).toInt())
        val w = MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY)
        val h = MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY)
        measureChildren(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 画面を移って大きさが変わった時、3D 側にも描き直す大きさを確かめさせる
        main.post { js("mochi.fit && mochi.fit()") }
        applyCover()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        // 自分か親(タブなど)が隠れたら描くのを止める
        val shown = isShown
        js("mochi.pause(${!shown})")
        main.removeCallbacks(tracker)
        if (shown && isAttachedToWindow && !card) { lastX = Int.MIN_VALUE; main.post(tracker) }
    }

    override fun onDetachedFromWindow() {
        // 付け直して使うこともあるので、ここでは止めるだけ。捨てる時は release()
        main.removeCallbacks(tracker)
        js("mochi.pause(true)")
        super.onDetachedFromWindow()
    }

    /** もう使わない時に呼ぶ(WebView を片付ける) */
    fun release() {
        if (!released) { released = true; alive-- }
        main.removeCallbacksAndMessages(null)
        ready = false
        failed = true
        if (::web.isInitialized) runCatching { web.destroy() }
    }

    private fun js(code: String) {
        if (!ready || !::web.isInitialized) return
        web.evaluateJavascript("window.mochi && $code", null)
    }

    override fun react() = js("mochi.react()")
    override fun play(name: String) = js("mochi.play('$name')")
    override fun bump(horizontal: Boolean, strength: Float) = js("mochi.bump($horizontal, $strength)")
    override var tilt: Float = 0f
        set(value) {
            if (kotlin.math.abs(value - field) < 0.5f) return
            field = value
            js("mochi.tilt($value)")
        }
    override fun setSpeaking(on: Boolean) = js("mochi.speak($on)")
    override fun walk(dir: Int, speedDp: Float) = js("mochi.walk($dir, $speedDp)")
    override fun approach() = js("mochi.approach()")
    override fun retreat() = js("mochi.retreat()")
    override fun stand() = js("mochi.stand()")
    override val walks get() = true

    private var scale = 1f
    override fun setBodyScale(s: Float) {
        scale = s
        requestLayout()
    }

    override val contentLeft = 0.22f
    override val contentRight = 0.78f
    override val contentTop = 0.04f
    override val contentBottom = 0.97f

    companion object {
        /** 保存してある写真(新しい順) */
        fun snapFiles(c: Context) = (c.noBackupFilesDir.listFiles { f -> f.name.startsWith("lili_snap_") } ?: emptyArray())
            .sortedByDescending { it.lastModified() }

        /** いま作られている 3D のリリの数(片付け忘れがないかの確認用) */
        var alive = 0
            private set
        const val HOST = "mochi.local"
        const val TRACK_MS = 66L
        const val WIDTH_DP = 110
        const val HEIGHT_DP = 190
    }
}
