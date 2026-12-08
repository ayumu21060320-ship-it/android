package com.mochimate.maid

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.BatteryManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.Choreographer
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.random.Random

/**
 * ホーム画面の上にもちもちを浮かべるサービス。
 * 通知を出しながら動く「フォアグラウンドサービス」なので、アプリを閉じても消されにくい。
 *
 * もちもち本体と吹き出しは別々の小さなウィンドウにしている。
 * 吹き出しはタッチを素通りさせるので、下にあるアプリのアイコンの邪魔をしない。
 */
class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private var mochi: View? = null
    private val body get() = mochi as? MaidBody
    private val cL get() = body?.contentLeft ?: MochiView.CONTENT_LEFT
    private val cR get() = body?.contentRight ?: MochiView.CONTENT_RIGHT
    private val cT get() = body?.contentTop ?: MochiView.CONTENT_TOP
    private val cB get() = body?.contentBottom ?: MochiView.CONTENT_BOTTOM
    private lateinit var mochiParams: WindowManager.LayoutParams
    private var bubble: BubbleView? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private var bubbleShown = false
    private var talkCount = 0

    private val hideBubble = Runnable { setBubbleVisible(false) }
    private var card: NotifyCard? = null
    private var homeWifi: HomeWifiWatcher? = null

    // ボタンやチップ付きの吹き出し(支払い・アラーム・通知)
    private var rich: BubbleFrame? = null
    private var richSpec: CardSpec? = null
    private val richParams by lazy { baseParams(touchable = true) }
    private val richDismiss = Runnable { dismissRich() }
    private val alarmNudge = object : Runnable {
        override fun run() {
            if (rich == null) return
            body?.react()
            handler.postDelayed(this, 2500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)
        Maid3D.overlayStarted(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        goForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (mochi == null) showMochi()
        MochiNotificationListener.ensureConnected(this)
        isRunning = true
        instance = this
        startFullscreenProbe()
        applyHidden()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        if (instance === this) instance = null
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(unlockReceiver) }
        stopFullscreenProbe()
        MaidVoice.stop()
        MaidVoice.onSpeaking = null
        homeWifi?.stop()
        StepCounter.stop(this)
        card?.dismiss()
        dismissRich(resume = false)
        stopFling(save = true)
        handler.removeCallbacksAndMessages(null)
        bubble?.let { if (bubbleShown) runCatching { wm.removeView(it) } }
        mochi?.let { runCatching { wm.removeView(it) }; (it as? Maid3DView)?.release() }
        bell?.let { runCatching { wm.removeView(it) } }
        moveAnim?.cancel()
        bubble = null
        mochi = null
        super.onDestroy()
    }

    // ---------- 通知 ----------

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "もちもち常駐中", NotificationManager.IMPORTANCE_MIN).apply {
                description = "もちもちがホーム画面にいる間に表示されます"
                setShowBadge(false)
            },
        )
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val food = PendingIntent.getActivity(
            this, 2, Intent(this, CalorieActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("もちもちがおそばにいます")
            .setContentText("タップで設定を開きます")
            .setContentIntent(openApp)
            .apply {
                if (prefs.careCalorie) addAction(Notification.Action.Builder(null, "ごはんを記録", food).build())
            }
            .addAction(Notification.Action.Builder(null, "おやすみさせる", stop).build())
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ---------- もちもち本体 ----------

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun baseParams(touchable: Boolean) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    @SuppressLint("ClickableViewAccessibility")
    private fun showMochi() {
        // ホーム画面のメイドさんは 3D のリリ。3D が出せないスマホだけ、リリの絵(MochiView)で代わりに出す
        // アプリを開いている間は 3D を片付けておく(アプリの中のリリとふたり分でメモリが足りなくならないように)
        val use3d = !(hidden && appVisible) && Maid3D.allowed(this) && System.currentTimeMillis() >= stillUntil
        val view: View = if (use3d) Maid3DView(this) { fallbackTo2D() } else LiliStillView(this)
        (view as MaidBody).setBodyScale(prefs.maidScale)
        val (sw, sh) = screenSize()
        view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val size = view.measuredWidth
        val sizeH = view.measuredHeight
        val body = view as MaidBody

        mochiParams = baseParams(touchable = true).apply {
            x = if (prefs.overlayX != Prefs.UNSET) prefs.overlayX else sw - size - (16 * resources.displayMetrics.density).toInt()
            y = if (prefs.overlayY != Prefs.UNSET) prefs.overlayY else (sh * 0.55f).toInt()
            x = x.coerceIn(-(size * body.contentLeft).toInt(), sw - (size * body.contentRight).toInt())
            y = y.coerceIn(-(sizeH * body.contentTop).toInt(), sh - (sizeH * body.contentBottom).toInt())
        }
        view.setOnTouchListener(DragTouchListener())
        wm.addView(view, mochiParams)
        mochi = view
        MaidVoice.onSpeaking = { on -> handler.post { this.body?.setSpeaking(on) } }
        if (bubble != null) return  // 2D/3D の入れ替えの時は、ここから先(登録・あいさつ)は済んでいる

        bubble = BubbleView(this)
        bubbleParams = baseParams(touchable = false)

        if (prefs.driftEnabled) handler.postDelayed({ if (mochi != null) startFling(0f, 0f) }, 1500)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
        }
        registerReceiver(batteryReceiver, filter)
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        homeWifi = HomeWifiWatcher(this).also { it.start() }
        StepCounter.start(this)
        handler.postDelayed(dietReview, 60_000)
        handler.postDelayed(awayCheck, 30_000)

        // 登場のあいさつ。天気のお世話を選んでいれば、続けて今日の天気も伝える。
        handler.postDelayed({ talkLili(MochiLines.greeting(prefs.masterName)) }, 400)
        if (prefs.careWeather) {
            talkCount = 2 // あいさつと天気は済んだので、次のタップはその続きから
            handler.postDelayed({ if (mochi != null) talkWeather() }, 4500)
        }
    }

    private inner class DragTouchListener : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@OverlayService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var longPressed = false
        private var tracker: VelocityTracker? = null
        private val longPress = Runnable {
            longPressed = true
            openSettings()
        }

        /** ウィンドウ自体が動くので、画面全体の座標(raw)で速さを測る */
        private fun track(e: MotionEvent) {
            val copy = MotionEvent.obtain(e)
            copy.setLocation(e.rawX, e.rawY)
            tracker?.addMovement(copy)
            copy.recycle()
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchAt = System.currentTimeMillis()
                    Absence.touch(this@OverlayService)?.let { line -> handler.postDelayed({ talk(line) }, 300) }
                    cancelApproach()
                    stopFling(save = false) // 飛んでいる途中ならキャッチ
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain()
                    track(e)
                    downX = e.rawX; downY = e.rawY
                    startX = mochiParams.x; startY = mochiParams.y
                    dragging = false; longPressed = false
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong() + 200)
                }
                MotionEvent.ACTION_MOVE -> {
                    track(e)
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        handler.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        val b = bounds()
                        mochiParams.x = (startX + dx).toInt().coerceIn(b.minX, b.maxX)
                        mochiParams.y = (startY + dy).toInt().coerceIn(b.minY, b.maxY)
                        wm.updateViewLayout(v, mochiParams)
                        if (bubbleShown) positionBubble()
                        positionRich()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) {
                        val t = tracker
                        track(e)
                        t?.computeCurrentVelocity(1000)
                        val vx = t?.xVelocity ?: 0f
                        val vy = t?.yVelocity ?: 0f
                        val d = resources.displayMetrics.density
                        prefs.overlayX = mochiParams.x
                        prefs.overlayY = mochiParams.y
                        if (hypot(vx, vy) > 400 * d) startFling(vx, vy)
                    } else if (!longPressed) {
                        onTapped()
                    }
                    // 手をはなしたら、また勝手にふわふわし始める
                    if (!moving && prefs.driftEnabled) startFling(0f, 0f)
                    tracker?.recycle(); tracker = null
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (prefs.driftEnabled) startFling(0f, 0f)
                    tracker?.recycle(); tracker = null
                }
            }
            return true
        }
    }

    /** 3D が出せなかった時は、2D の絵のメイドさんに入れ替える */
    /** 何度も止められた時、この時刻までは絵で出す */
    private var stillUntil = 0L

    private fun fallbackTo2D() {
        val m3 = mochi as? Maid3DView ?: return
        // 裏側が止められただけなら、3D のまま作り直す
        if (m3.killed) {
            // 裏側が止められただけなら、「絵にする」とは覚えない。少し待って 3D で作り直す(何度も続く時は、しばらく絵で)
            val again = Maid3D.killedOnce("overlay")
            Maid3D.note(this, "ホーム画面: ${m3.why}" + if (again) " → 少し待って作り直し" else " → しばらく絵で")
            if (!again) { stillUntil = System.currentTimeMillis() + 5 * 60_000; swapBody(); return }
            handler.postDelayed({ if (mochi === m3) swapBody() }, 1500)
            return
        }
        Maid3D.note(this, "ホーム画面: ${m3.why.ifBlank { "理由不明" }} → 絵に切り替え")
        android.util.Log.w("MochiOverlay", "3D maid failed; falling back to 2D")
        prefs.maid3dFailed = true
        swapBody()
        handler.postDelayed({ talk("ごめんなさい、このスマホだと3Dのわたしがうまく動かせなかったみたいです…いまは絵で出ていますね。") }, 1200)
    }

    /** 設定で 2D/3D を切り替えた時など、からだだけ作り直す(位置はそのまま) */
    private fun swapBody() {
        val old = mochi ?: return
        cancelApproach()
        walkDirSent = 0
        stopFling(save = true)
        runCatching { wm.removeView(old) }
        (old as? Maid3DView)?.release()
        mochi = null
        showMochi()
        applyHiddenNow()
    }

    private fun resize() {
        val m = mochi ?: return
        cancelApproach()
        val wasMoving = moving
        if (wasMoving) stopFling(save = true)
        (m as MaidBody).setBodyScale(prefs.maidScale)
        m.post {
            // 大きくなって画面からはみ出したら、中に戻す
            val b = bounds()
            mochiParams.x = mochiParams.x.coerceIn(b.minX, maxOf(b.minX, b.maxX))
            mochiParams.y = mochiParams.y.coerceIn(b.minY, maxOf(b.minY, b.maxY))
            runCatching { wm.updateViewLayout(m, mochiParams) }
            if (wasMoving && !hidden) startFling(0f, 0f)
        }
    }

    private fun applyHiddenNow() {
        if (hidden || away) mochi?.visibility = View.GONE
        else if (prefs.driftEnabled) handler.postDelayed({ if (mochi != null && !hidden) startFling(0f, 0f) }, 800)
    }

    // ---------- ぶん投げ & 壁でバウンド ----------

    private data class Bounds(val minX: Int, val maxX: Int, val minY: Int, val maxY: Int)

    /**
     * もちもちが動ける範囲。Viewのまわりには透明な余白があるので、
     * からだそのものが画面の端にぴったり当たるように、少しはみ出すのを許す。
     */
    private fun bounds(): Bounds {
        val (sw, sh) = screenSize()
        val m = mochi
        val w = m?.width?.takeIf { it > 0 } ?: m?.measuredWidth ?: 0
        val h = m?.height?.takeIf { it > 0 } ?: m?.measuredHeight ?: 0
        return Bounds(
            minX = -(w * cL).toInt(),
            maxX = sw - (w * cR).toInt(),
            minY = -(h * cT).toInt(),
            maxY = sh - (h * cB).toInt(),
        )
    }

    private var vx = 0f
    private var vy = 0f
    private var px = 0f
    private var py = 0f
    private var targetVX = 0f   // ふわふわ漂う時に目指す速さ
    private var targetVY = 0f
    private var resting = true  // true の間はその場でプカプカ休憩
    private var nextMoodAt = 0L // 次に「漂う/休む」を切り替える時刻
    private var lastFrameNanos = 0L
    private var moving = false
    private var lastOuchAt = 0L
    private var tilt = 0f

    private val dp get() = resources.displayMetrics.density

    private val motionFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val m = mochi ?: return
            if (!moving) return
            val dt = if (lastFrameNanos == 0L) 1f / 60f
            else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0.001f, 0.05f)
            lastFrameNanos = frameTimeNanos

            val drift = prefs.driftEnabled
            if (drift) updateMood()
            else { targetVX = 0f; targetVY = 0f }

            // 速さを目指す速さに少しずつ近づける。
            // 投げられて速い時は空気でじわっと減速、ふだんはふんわり向きを変える。
            val walker = (m as? MaidBody)?.walks == true
            if (walker && approachAnim != null) { Choreographer.getInstance().postFrameCallback(this); return }
            val speed = hypot(vx, vy)
            val rate = if (speed > 120 * dp) FRICTION else if (walker) 4f else 0.7f
            val k = 1f - exp(-rate * dt)
            vx += (targetVX - vx) * k
            vy += (targetVY - vy) * k

            px += vx * dt
            py += vy * dt

            // 壁にぶつかったら跳ね返る。漂っている時は、目指す向きも壁の反対にする。
            val b = bounds()
            var hitH = 0f
            var hitV = 0f
            if (px < b.minX) { px = b.minX.toFloat(); hitH = abs(vx); vx = abs(vx) * RESTITUTION; targetVX = abs(targetVX) }
            if (px > b.maxX) { px = b.maxX.toFloat(); hitH = abs(vx); vx = -abs(vx) * RESTITUTION; targetVX = -abs(targetVX) }
            if (py < b.minY) { py = b.minY.toFloat(); hitV = abs(vy); vy = abs(vy) * RESTITUTION; targetVY = abs(targetVY) }
            if (py > b.maxY) { py = b.maxY.toFloat(); hitV = abs(vy); vy = -abs(vy) * RESTITUTION; targetVY = -abs(targetVY) }
            val hit = maxOf(hitH, hitV)
            if (hit > 150 * dp) {
                val strength = hit / (2500 * dp)
                (m as? MaidBody)?.bump(horizontal = hitH >= hitV, strength = strength)
                val now = System.currentTimeMillis()
                if (strength > 0.6f && now - lastOuchAt > 2500 && Random.nextInt(3) == 0) {
                    lastOuchAt = now
                    talk(MochiLines.ouch(prefs.masterName))
                }
            } else if (hit > 10 * dp) {
                (m as? MaidBody)?.bump(horizontal = hitH >= hitV, strength = 0.12f) // ふわっと当たった時も少しだけむにっ
            }

            // 進む向きに少し傾く
            val wantTilt = if (walker && speed < 120 * dp) 0f else (vx / (60 * dp) * 6f).coerceIn(-14f, 14f)
            tilt += (wantTilt - tilt) * (1f - exp(-5f * dt))
            (m as? MaidBody)?.tilt = tilt
            if (walker) syncWalk()

            val nx = px.toInt()
            val ny = py.toInt()
            if (nx != mochiParams.x || ny != mochiParams.y) {
                mochiParams.x = nx
                mochiParams.y = ny
                wm.updateViewLayout(m, mochiParams)
                if (bubbleShown) positionBubble()
                        positionRich()
            }

            // 勝手に動かない設定で、投げた勢いもなくなったら止める
            if (!drift && hypot(vx, vy) < 30 * dp) stopFling(save = true)
            else Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** ときどき「ふわふわ漂う」と「その場で休む」を切り替える */
    private fun updateMood() {
        val now = System.currentTimeMillis()
        if (FocusService.running) { resting = true; targetVX = 0f; targetVY = 0f; return }
        if (now < nextMoodAt) return
        if (body?.walks == true) { walkerMood(now); return }
        resting = if (resting) false else Random.nextInt(3) == 0
        if (resting) {
            targetVX = 0f; targetVY = 0f
            nextMoodAt = now + 4000 + Random.nextLong(6000)
            prefs.overlayX = mochiParams.x
            prefs.overlayY = mochiParams.y
        } else {
            // ゆっくり、好きな方向へ。上下より左右に流れやすくして、風船っぽく。
            val angle = Random.nextDouble(0.0, 2 * Math.PI)
            val sp = (18 + Random.nextInt(28)) * dp
            targetVX = (kotlin.math.cos(angle) * sp).toFloat()
            targetVY = (kotlin.math.sin(angle) * sp * 0.6f).toFloat()
            nextMoodAt = now + 3000 + Random.nextLong(5000)
        }
    }

    // ---------- リリから話しかける ----------

    /** 話題をふって、返事のボタンを出す。選ばれたら答えて、覚えておく */
    private fun startLiliTalk(t: LiliTalk.Talk) {
        LiliTalk.markShown(this, t)
        if (t.id.startsWith("care_insight")) CareLog.add(this, "気づいたクセをお伝えしました")
        else if (t.id.startsWith("care_week")) CareLog.add(this, "1週間のまとめをお伝えしました")
        else if (t.id.startsWith("care_")) CareLog.add(this, "気になったので声をかけました")
        val care = t.id.startsWith("care_")
        // 気づかいは、AI がつながっていれば今日の様子やノートをふまえて言いかえる
        if (care) LiliBrain.phrase(this, t.line) { said -> showLiliTalk(t, said, care) } else showLiliTalk(t, t.line, care)
    }

    /** AI が考えた話しかけ。「話す」でチャットを開いて続きを話す */
    private fun startAiTalk(line: String) {
        if (rich != null || hidden || away || bubbleShown) return
        LiliTalk.markShown(this, LiliTalk.Talk("ai_open_${System.currentTimeMillis()}", line, emptyList()))
        showRich(CardSpec(
            icon = null, appLabel = "", title = "", body = null,
            header = line,
            chips = listOf("話す", "あとで"),
            onChip = { label ->
                TalkDirector.answered(this, "lili_talk", label != "あとで")
                handler.post {
                    dismissRich()
                    if (label == "話す") {
                        startActivity(Intent(this, ChatActivity::class.java)
                            .putExtra(ChatActivity.EXTRA_OPENER, line)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } else {
                        body?.react()
                        talk("はーい、またあとで話しましょうね♪")
                    }
                }
            },
            timeoutMs = 25_000,
            tag = "lili_talk",
        ))
    }

    private fun showLiliTalk(t: LiliTalk.Talk, line: String, care: Boolean) {
        if (rich != null || hidden) return
        val talkChip = "話を聞いて"
        showRich(CardSpec(
            icon = null, appLabel = "", title = "", body = null,
            header = line,
            chips = t.replies.map { it.label } + (if (care && t.replies.none { it.label == talkChip || it.label == LiliTalk.NOTE_CHIP }) listOf(talkChip) else emptyList()),
            onChip = { label ->
                TalkDirector.answered(this, "lili_talk", label != "あとで")
                val r = t.replies.firstOrNull { it.label == label }
                handler.post {
                    dismissRich()
                    if (label == LiliTalk.NOTE_CHIP) {
                        startActivity(Intent(this, InsightsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } else if (care && (label == talkChip || r?.label == talkChip)) {
                        // チャットで続きを話す(AI につながっていれば自由に会話)
                        startActivity(Intent(this, ChatActivity::class.java)
                            .putExtra(ChatActivity.EXTRA_CARE, line)
                            .putExtra(ChatActivity.EXTRA_CARE_ANSWER, "ちょっと話を聞いてほしいな")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } else if (r != null) {
                        r.remember?.let { (k, v) -> LiliTalk.remember(this, k, v, NOTE_LABELS[k] ?: k) }
                        body?.react()
                        talk(r.answer)
                    }
                }
            },
            timeoutMs = 25_000,
            tag = "lili_talk",
        ))
    }

    /** 毎月1日の朝〜夜に1回、先月の家計簿のまとめを伝える */
    private fun maybeMonthReport(hour: Int) {
        if (!prefs.careMoney || hidden || rich != null || hour !in 8..21) return
        val today = java.time.LocalDate.now()
        if (today.dayOfMonth > 3) return
        val last = java.time.YearMonth.from(today).minusMonths(1)
        val sp = getSharedPreferences("mochi_money", MODE_PRIVATE)
        if (sp.getString("report_done", "") == last.toString()) return
        sp.edit().putString("report_done", last.toString()).apply()
        TalkDirector.spoke(this, "month_report", TalkDirector.Pri.NORMAL)
        val store = MoneyStore(this)
        val line = store.reportLine(prefs.masterName, store.report(last), store.report(last.minusMonths(1)))
        val open = {
            startActivity(Intent(this, MoneyReportActivity::class.java)
                .putExtra(MoneyReportActivity.EXTRA_MONTH, last.toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        LiliBrain.phrase(this, line) { said ->
            showRich(CardSpec(
                icon = null, appLabel = "", title = "", body = null,
                header = said,
                actions = listOf("レポートを見る" to { open() }),
                timeoutMs = 30_000,
                tag = "money_report",
            ))
        }
    }

    /** 10分ごとの見回りから: そっとしておくべき時以外は、ときどき自分から話しかける */
    private fun maybeLiliTalk(hour: Int) {
        if (!prefs.liliTalk || hidden || away || rich != null || bubbleShown || FocusService.running) return
        // 夜中は、夜ふかしの気づかいだけ
        val night = hour !in 8..22
        if (night && hour !in 0..3) return
        if (LiliTalk.countToday(this) >= 6) return
        val now = System.currentTimeMillis()
        if (now - LiliTalk.lastAt(this) < 60 * 60_000L) return
        if (now - lastTouchAt < 2 * 60_000L) return // 今さわっている最中は話しかけない
        if (getSystemService(android.os.PowerManager::class.java)?.isInteractive != true) return
        if (night) { LiliTalk.cares(this, prefs.masterName).firstOrNull { it.id.startsWith("care_late") }?.let { if (!LiliTalk.shownToday(this, it.id)) run { TalkDirector.spoke(this, "lili_talk", TalkDirector.Pri.LOW, waitReply = true); startLiliTalk(it) } }; return }
        if (Random.nextInt(2) == 0) return
        // AI をホーム画面でも使う設定なら、ときどき(3回に1回)リリが自分で話題を考えて話しかける
        if (prefs.aiHomeTalk && Random.nextInt(3) == 0) {
            LiliBrain.opener(this, "ご主人様はいまスマホのホーム画面を見ています。ホーム画面の吹き出しで話しかけます。") { line ->
                if (line != null) { TalkDirector.spoke(this, "lili_talk", TalkDirector.Pri.LOW, waitReply = true); startAiTalk(line) } else LiliTalk.next(this, prefs.masterName)?.let { run { TalkDirector.spoke(this, "lili_talk", TalkDirector.Pri.LOW, waitReply = true); startLiliTalk(it) } }
            }
            return
        }
        LiliTalk.next(this, prefs.masterName)?.let { run { TalkDirector.spoke(this, "lili_talk", TalkDirector.Pri.LOW, waitReply = true); startLiliTalk(it) } }
    }

    // ---------- お休み(しばらくさわらないと画面の外へ。呼び鈴で呼ぶと出てくる) ----------

    private var away = false
    private var bell: View? = null
    private var bellParams: WindowManager.LayoutParams? = null
    private var awaySideLeft = false
    private var moveAnim: android.animation.ValueAnimator? = null

    private val awayCheck = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 30_000)
            runCatching { PayCheck.tick(this@OverlayService) }
            if (!prefs.autoAway || away || hidden || mochi == null) return
            if (rich != null || bubbleShown || FocusService.running || approachAnim != null) return
            if (System.currentTimeMillis() - lastTouchAt < prefs.awayMinutes * 60_000L) return
            goAway()
        }
    }

    /** 近いほうの画面の端まで歩いていって、外へ出る。あとに呼び鈴を残す */
    private fun goAway() {
        val m = mochi ?: return
        val b = body
        cancelApproach()
        stopFling(save = true)
        val (sw, sh) = screenSize()
        val w = m.width.takeIf { it > 0 } ?: m.measuredWidth
        awaySideLeft = mochiParams.x + w / 2 < sw / 2
        val target = if (awaySideLeft) -w else sw
        b?.walk(if (awaySideLeft) -1 else 1, 60f)
        away = true
        slideTo(target, 1600) {
            m.visibility = View.GONE
            b?.walk(0, 0f)
            showBell(sw, sh)
        }
    }

    private fun slideTo(x: Int, ms: Long, end: () -> Unit) {
        val m = mochi ?: return
        moveAnim?.cancel()
        moveAnim = android.animation.ValueAnimator.ofInt(mochiParams.x, x).apply {
            duration = ms
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener {
                mochiParams.x = it.animatedValue as Int
                runCatching { wm.updateViewLayout(m, mochiParams) }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { end() }
            })
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBell(sw: Int, sh: Int) {
        val size = (44 * dp).toInt()
        val v = bell ?: android.widget.ImageView(this).apply {
            setBackgroundResource(R.drawable.bell_bg)
            setImageResource(R.drawable.ic_ms_room_service)
            setColorFilter(0xFFF6CF6E.toInt())
            val p = (10 * dp).toInt(); setPadding(p, p, p, p)
            alpha = 0.85f
            contentDescription = "リリを呼ぶ"
            setOnClickListener { comeBack(greet = true) }
        }.also { bell = it }
        val p = bellParams ?: baseParams(touchable = true).apply { width = size; height = size }.also { bellParams = it }
        val h = mochi?.height?.takeIf { it > 0 } ?: size
        p.x = if (awaySideLeft) (4 * dp).toInt() else sw - size - (4 * dp).toInt()
        p.y = (mochiParams.y + h / 2 - size / 2).coerceIn((60 * dp).toInt(), sh - size - (80 * dp).toInt())
        if (v.parent == null) runCatching { wm.addView(v, p) } else runCatching { wm.updateViewLayout(v, p) }
        v.visibility = if (hidden) View.GONE else View.VISIBLE
    }

    /** 呼び鈴で呼ばれた / 伝えることがある時: 端からひょっこりのぞいて、出てくる */
    private fun comeBack(greet: Boolean, then: (() -> Unit)? = null) {
        val m = mochi ?: return
        if (!away) { then?.invoke(); return }
        away = false
        lastTouchAt = System.currentTimeMillis()
        bell?.let { runCatching { wm.removeView(it) } }
        bell = null
        val (sw, _) = screenSize()
        val w = m.width.takeIf { it > 0 } ?: m.measuredWidth
        val b = bounds()
        mochiParams.x = if (awaySideLeft) -w else sw
        runCatching { wm.updateViewLayout(m, mochiParams) }
        m.visibility = View.VISIBLE
        // まず半分だけのぞく → ちょっと止まって → 出てくる
        val peek = if (awaySideLeft) -(w * 0.55f).toInt() else sw - (w * 0.45f).toInt()
        val inside = if (awaySideLeft) b.minX + (16 * dp).toInt() else b.maxX - (16 * dp).toInt()
        slideTo(peek, 500) {
            body?.react()
            handler.postDelayed({
                body?.walk(if (awaySideLeft) 1 else -1, 60f)
                slideTo(inside, 700) {
                    body?.walk(0, 0f)
                    px = mochiParams.x.toFloat(); py = mochiParams.y.toFloat()
                    if (greet) talkLili(MochiLines.called(prefs.masterName))
                    then?.invoke()
                    if (prefs.driftEnabled) handler.postDelayed({ if (!away) startFling(0f, 0f) }, 4000)
                }
            }, 600)
        }
    }

    // ---------- 3D: ホーム画面を歩き回る ----------

    private var walkDirSent = 0
    private var approachAnim: android.animation.ValueAnimator? = null
    private var lastTouchAt = System.currentTimeMillis()

    /** 歩く / 立ち止まる / たまに手前まで来る、を切り替える */
    private fun walkerMood(now: Long) {
        if (approachAnim != null) return
        // さわったり話したりしてから3分は、その場で待機モーションだけ。放置されたら歩き回る
        if (now - lastTouchAt < IDLE_BEFORE_WALK_MS) {
            resting = true; targetVX = 0f; targetVY = 0f
            nextMoodAt = lastTouchAt + IDLE_BEFORE_WALK_MS
            return
        }
        resting = !resting
        if (resting) {
            targetVX = 0f; targetVY = 0f
            nextMoodAt = now + 8000 + Random.nextLong(10000)
            prefs.overlayX = mochiParams.x
            prefs.overlayY = mochiParams.y
            // ときどき、手前まで歩いてきて顔を見せてくれる
            if (Random.nextInt(4) == 0 && !bubbleShown && rich == null && !hidden) {
                nextMoodAt = now + 9500
                startApproach()
            }
        } else {
            // 左右に歩く。上下は少しだけ(奥・手前に歩いている感じ)
            val dir = if (Random.nextBoolean()) 1 else -1
            val sp = (30 + Random.nextInt(12)) * dp * prefs.maidScale
            targetVX = dir * sp
            targetVY = (Random.nextFloat() - 0.5f) * sp * 0.2f
            nextMoodAt = now + 3000 + Random.nextLong(3000)
        }
    }

    /** 立ち止まっている時に、手前へ歩いてくる(=大きくなる)→ 少しして戻っていく */
    private fun startApproach() {
        val m = mochi ?: return
        val b = body ?: return
        val base = prefs.maidScale
        val w0 = m.width.takeIf { it > 0 } ?: return
        val h0 = m.height.takeIf { it > 0 } ?: return
        // 足もとの位置を固定して大きくする
        val footX = mochiParams.x + w0 / 2f
        val footY = mochiParams.y + h0 * b.contentBottom
        b.approach()
        fun animate(from: Float, to: Float, delay: Long, end: () -> Unit) =
            android.animation.ValueAnimator.ofFloat(from, to).apply {
                duration = 1600
                startDelay = delay
                addUpdateListener {
                    val s = it.animatedValue as Float
                    val k = s / base
                    b.setBodyScale(s)
                    mochiParams.x = (footX - w0 * k / 2f).toInt()
                    mochiParams.y = (footY - h0 * k * b.contentBottom).toInt()
                    runCatching { wm.updateViewLayout(m, mochiParams) }
                    if (bubbleShown) positionBubble()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) { end() }
                })
                start()
            }
        approachAnim = animate(base, base * 1.45f, 0) {
            if (approachAnim == null) return@animate
            approachAnim = animate(base * 1.45f, base, 4500) {
                approachAnim = null
                px = mochiParams.x.toFloat(); py = mochiParams.y.toFloat()
            }
            handler.postDelayed({ if (approachAnim != null) body?.retreat() }, 4500)
        }
    }

    /** 手前に来ている途中でつかまれた時などは、すぐ元の大きさ・立ち姿に戻す */
    private fun cancelApproach() {
        val a = approachAnim ?: return
        approachAnim = null
        a.cancel()
        body?.setBodyScale(prefs.maidScale)
        body?.stand()
        px = mochiParams.x.toFloat(); py = mochiParams.y.toFloat()
    }

    /** 歩く向きが変わったら 3D に伝える */
    private fun syncWalk() {
        val b = body ?: return
        if (!b.walks) return
        val dir = if (!resting && abs(targetVX) > 1f && approachAnim == null) (if (targetVX > 0) 1 else -1) else 0
        if (dir != walkDirSent) { walkDirSent = dir; b.walk(dir, abs(targetVX) / dp) }
    }

    /** 動きのループを始める(投げた時はその勢いから) */
    private fun startFling(vx0: Float, vy0: Float) {
        if (away) return
        val max = 7000 * dp
        val speed = hypot(vx0, vy0)
        val k = if (speed > max) max / speed else 1f
        vx = vx0 * k
        vy = vy0 * k
        px = mochiParams.x.toFloat()
        py = mochiParams.y.toFloat()
        // 投げられた直後は少しのあいだ漂い続ける
        resting = true
        nextMoodAt = System.currentTimeMillis() + if (speed > 0f) 1500 else 2500
        lastFrameNanos = 0L
        if (!moving) {
            moving = true
            Choreographer.getInstance().postFrameCallback(motionFrame)
        }
    }

    /** 動きのループを止める(つかんだ時・おやすみの時) */
    private fun stopFling(save: Boolean) {
        if (!moving) return
        moving = false
        Choreographer.getInstance().removeFrameCallback(motionFrame)
        if (walkDirSent != 0) { walkDirSent = 0; body?.walk(0, 0f) }
        if (save) {
            prefs.overlayX = mochiParams.x
            prefs.overlayY = mochiParams.y
        }
    }

    private fun onTapped() {
        // お知らせの吹き出しが出ている時は、タップで閉じる
        if (rich != null) { dismissRich(); return }
        body?.react()
        val name = prefs.masterName
        if (FocusService.running) {
            val m = (FocusService.remainingMs() / 60_000L + 1)
            talk(if (FocusService.isBreak) "休憩中ですね。あと${m}分、ゆっくりしてください♪" else MochiLines.focusing(name, m.toInt()))
            return
        }
        talkCount++
        // 3回に1回くらいは、リリから話題をふる
        if (prefs.liliTalk && talkCount % 3 == 0) {
            LiliTalk.next(this, name)?.let { startLiliTalk(it); return }
        }
        // あいさつ → (天気) → (カロリー) → ふつうのおしゃべり、の順にくり返す
        // おまかせされている項目だけを話題にする。カロリー・体重・お金は吹き出しに小さなグラフをつける
        val topics = buildList<() -> Unit> {
            add { talkLili(MochiLines.greeting(name)) }
            if (prefs.careWeather) add { talkWeather() }
            if (prefs.careGarbage) {
                val today = GarbageStore(this@OverlayService).on(java.time.LocalDate.now())
                val tomorrow = GarbageStore(this@OverlayService).on(java.time.LocalDate.now().plusDays(1))
                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                if (today.isNotEmpty() && hour < 12) add { talkLili("今日は${GarbageStore.names(today)}の日ですよ！出しましたか？") }
                else if (tomorrow.isNotEmpty() && hour >= 17) add { talkLili("明日は${GarbageStore.names(tomorrow)}の日です。忘れないでくださいね！") }
            }
            if (prefs.careCalorie) add { talkWithLili(CalorieStore(this@OverlayService).line(name), BubbleVisuals::calorie) }
            if (prefs.careWeight) add { talkWithLili(WeightStore(this@OverlayService).line(name), BubbleVisuals::weight) }
            if (prefs.careCondition) add { talkCondition() }
            if (prefs.careMoney) add { talkWithLili(MoneyStore(this@OverlayService).line(name), BubbleVisuals::money) }
            if (prefs.careSchedule) {
                val next = ScheduleStore(this@OverlayService).upcoming().firstOrNull { it.date == java.time.LocalDate.now() }
                if (next != null) add { talkLili("今日は${next.timeText()}から「${next.title}」がありますよ！") }
            }
        }
        val i = (talkCount - 1) % (topics.size + 1)
        when {
            i < topics.size -> topics[i]()
            else -> talkLili(MochiLines.random(name))
        }
    }

    /** セリフと一緒に、吹き出しの中へ小さなグラフを出す */
    private fun talkWith(line: String, visual: (Context) -> View) {
        showRich(
            CardSpec(icon = null, appLabel = "", title = "", body = null, header = line, visual = visual, timeoutMs = 9_000),
        )
    }

    /** 今日の調子をまだ聞いていなければ顔を選んでもらう。記録済みなら昨日との比べっこを見せる */
    private fun talkCondition() {
        val store = ConditionStore(this)
        val today = store.get()
        if (today.body == null) askCondition() else {
            talkWith(ConditionStore.reply(prefs.masterName, today.body, today.mood), BubbleVisuals::condition)
        }
    }

    private fun askCondition() {
        val store = ConditionStore(this)
        val faces = ConditionStore.FACES.mapIndexed { i, f ->
            f to {
                val now = store.get()
                store.set(i + 1, now.mood)
                handler.postDelayed({ talk(ConditionStore.reply(prefs.masterName, i + 1, now.mood)) }, 200)
                Unit
            }
        }
        showRich(
            CardSpec(
                icon = null, appLabel = "", title = "", body = null,
                header = "${prefs.masterName}、今日の体調はどうですか？",
                actions = TalkDirector.track(this, "condition", faces), timeoutMs = 30_000,
            ),
        )
    }

    private fun talkWeather() {
        talk("お天気を調べてきますね…")
        WeatherRepository.today(prefs) { w ->
            if (mochi != null) talkLili(WeatherRepository.line(w, prefs))
        }
    }

    /** 長押し: リリとのチャットを開く */
    private fun openSettings() {
        body?.react()
        startActivity(
            Intent(this, ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    // ---------- ロック画面 ----------

    /** 画面がついた時、ロックがかかっていたらロック画面にもメイドさんを出す */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val km = getSystemService(KeyguardManager::class.java)
            LockDiag.log(this@OverlayService, "画面ON ロック=${km?.isKeyguardLocked} 設定=${prefs.lockScreenMaid} 表示中=${LockMaidActivity.isShowing}")
            if (!prefs.lockScreenMaid || LockMaidActivity.isShowing) return
            if (km?.isKeyguardLocked != true) return
            // 方法1: そのまま画面を開く
            val r = runCatching {
                startActivity(
                    Intent(this@OverlayService, LockMaidActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
            LockDiag.log(this@OverlayService, "方法1 " + (r.exceptionOrNull()?.let { "失敗: ${it.javaClass.simpleName}" } ?: "依頼しました"))
            // 方法2: 開かなかったら、目覚ましアプリと同じ「全画面通知」で開く
            handler.postDelayed({
                if (!LockMaidActivity.isShowing && km.isKeyguardLocked) {
                    LockDiag.log(this@OverlayService, "方法1では開かなかったので、方法2(全画面通知)を試します")
                    postLockFullScreen()
                }
            }, 700)
        }
    }

    private fun postLockFullScreen() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !nm.canUseFullScreenIntent()) {
            LockDiag.log(this, "方法2: 全画面通知が許可されていません")
            return
        }
        nm.createNotificationChannel(
            NotificationChannel(LOCK_CHANNEL, "ロック画面のメイドさん", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        val pi = PendingIntent.getActivity(
            this, 3, Intent(this, LockMaidActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, LOCK_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("メイドさん")
            .setContentText("ロック画面にいます")
            .setCategory(Notification.CATEGORY_REMINDER)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .setTimeoutAfter(15_000)
            .build()
        runCatching { nm.notify(LOCK_NOTIFICATION_ID, n) }
            .onFailure { LockDiag.log(this, "方法2 失敗: ${it.javaClass.simpleName}") }
            .onSuccess { LockDiag.log(this, "方法2 依頼しました") }
    }

    // ---------- 夜のごはんのふり返り ----------

    /** 夜9時をすぎたら、1日1回だけ今日の食事をふり返る */
    private val dietReview = object : Runnable {
        override fun run() {
            val now = java.util.Calendar.getInstance()
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(now.time)
            val hour = now.get(java.util.Calendar.HOUR_OF_DAY)
            if (FocusService.running) { handler.postDelayed(this, 10 * 60_000); return }
            val pm = getSystemService(android.os.PowerManager::class.java)
            val me = this@OverlayService
            // 声かけは司令塔(TalkDirector)に聞いてから。大事なものから順に見ていく(言えば間があくので、重ならない)
            fun may(kind: String, pri: TalkDirector.Pri) = TalkDirector.mayTalk(me, kind, pri)
            // 出かける前のお世話: 家にいて、ふだん家を出る時間の15分前〜5分後に、忘れもの(傘・電池・ゴミ)があれば1回
            val leave = if (prefs.homeEnabled && prefs.lastHomeEntered) Routine.today(me).leave else null
            if (leave != null && prefs.liliTalk && pm?.isInteractive == true && rich == null && !hidden && !GoingOut.remindedToday(me)) {
                val nowMin = hour * 60 + now.get(java.util.Calendar.MINUTE)
                if (nowMin - leave in -15..5 && may("going_out", TalkDirector.Pri.HIGH)) GoingOut.beforeLeaving(me)?.let { line ->
                    GoingOut.markReminded(me)
                    TalkDirector.spoke(me, "going_out", TalkDirector.Pri.HIGH)
                    CareLog.add(me, "出かける前に忘れものをお知らせしました")
                    body?.react()
                    talkLili(line)
                }
            }
            // 寝る前のお世話(アラームの時刻・電池・照明)。スマホを使っている時だけ、ひと晩に2回まで
            if (prefs.liliTalk && pm?.isInteractive == true && rich == null && !hidden && may("bedtime", TalkDirector.Pri.HIGH)) {
                Bedtime.check(me)?.let { TalkDirector.spoke(me, "bedtime", TalkDirector.Pri.HIGH, waitReply = true); showBedtime(it) }
            }
            // 決めた時間をこえたスマホの使いすぎ(メイドさんが隠れている時は、通知で知らせる)
            if (may("screen_time", TalkDirector.Pri.HIGH)) ScreenTime.check(me)
            // 会話から覚えておいた「あとで声をかけること」(洗濯が終わるころ・面接のあと など)
            if (prefs.liliTalk && rich == null && may("follow_up", TalkDirector.Pri.NORMAL)) FollowUp.takeDue(me).firstOrNull()?.let { f ->
                TalkDirector.spoke(me, "follow_up", TalkDirector.Pri.NORMAL)
                ChatStore(me).add(ChatMessage(false, f.line, System.currentTimeMillis()))
                if (pm?.isInteractive == true && !hidden && !away) { body?.react(); talkLili(f.line) }
                else HomeGeofence.notify(me, "リリから", f.line)
            }
            // 朝(6〜11時)に1回、今日の調子を聞く
            if (prefs.careCondition && hour in 6..11 && prefs.lastConditionAsk != today && rich == null &&
                ConditionStore(me).get().body == null && may("condition", TalkDirector.Pri.NORMAL)
            ) {
                prefs.lastConditionAsk = today
                TalkDirector.spoke(me, "condition", TalkDirector.Pri.NORMAL, waitReply = true)
                askCondition()
            }
            // 夜(21時〜)に1回、今日のごはんのふり返り
            if (prefs.careCalorie && hour >= 21 && prefs.lastDietReview != today && rich == null && may("diet_review", TalkDirector.Pri.NORMAL)) {
                prefs.lastDietReview = today
                TalkDirector.spoke(me, "diet_review", TalkDirector.Pri.NORMAL)
                body?.react()
                talkWithLili(DietScore.review(CalorieStore(me), prefs.masterName), BubbleVisuals::calorie)
            }
            // しばらく話しかけてもらえない時: リリがボイスメッセージを置いていく(12〜21時・1日1回)
            if (prefs.liliTalk && hour in 12..21 && pm?.isInteractive == true && rich == null && may("absence", TalkDirector.Pri.NORMAL)) {
                Absence.due(me)?.let { (step, line) -> TalkDirector.spoke(me, "absence", TalkDirector.Pri.NORMAL, waitReply = !hidden && !away); showAbsence(step, line) }
            }
            // 月がかわったら、先月の家計簿のまとめ
            if (may("month_report", TalkDirector.Pri.NORMAL)) maybeMonthReport(hour)
            // リリから話しかける(雑談・気づき)
            if (may("lili_talk", TalkDirector.Pri.LOW)) maybeLiliTalk(hour)
            handler.postDelayed(this, 10 * 60_000)
        }
    }

    // ---------- 生活リズム ----------

    /** その日はじめてロックを外した時(朝4時〜12時)に、朝のあいさつと今日のまとめ */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val hour = java.time.LocalTime.now().hour
            if (!prefs.liliTalk || hour !in 4..11 || Routine.greetedToday(this@OverlayService)) return
            Routine.markGreeted(this@OverlayService)
            TalkDirector.spoke(this@OverlayService, "morning", TalkDirector.Pri.HIGH)
            handler.postDelayed({ showDaily(DailyCare.morning(this@OverlayService), evening = false) }, 1500)
        }
    }

    /** すねたひと言を、ボイスメッセージとして置いていく。「聞く」で声が流れる */
    private fun showAbsence(step: Int, line: String) {
        val at = Absence.markSent(this, step, line)
        CareLog.add(this, "しばらく話せていないので、ボイスメッセージを置きました")
        if (hidden || away) {
            // リリが見えていない時は、スマホの通知で。「▶ 聞く」でその場で声が流れる
            VoiceNotify.post(this, line, at)
            return
        }
        body?.react()
        showRich(CardSpec(icon = null, appLabel = "", title = "", body = null,
            header = "リリからボイスメッセージが届いています",
            actions = TalkDirector.track(this, "absence", listOf(
                "あとで" to {},
                "聞く" to { handler.post { talk(line); MaidVoice.speak(this, line, force = true); ChatStore(this).markHeard(at) } },
            )), timeoutMs = 60_000, tag = "absence"))
    }

    private fun showBedtime(n: Bedtime.Nudge) {
        Bedtime.mark(this)
        CareLog.add(this, "寝る前に声をかけました")
        body?.react()
        LiliBrain.phrase(this, n.say) { said ->
            val actions = ArrayList<Pair<String, () -> Unit>>()
            actions += "もう寝る" to {
                Bedtime.sleeping(this)
                handler.post { talk("えへへ、おやすみなさい、${prefs.masterName}。いい夢を♪") }
            }
            actions += "あと少し" to { handler.post { talk("もう…あと少しだけですよ？") } }
            showRich(CardSpec(icon = null, appLabel = "", title = "", body = null, header = said,
                actions = TalkDirector.track(this, "bedtime", actions), timeoutMs = 40_000, tag = "bedtime"))
        }
    }

    /** 朝の段取り・夜のふり返りを、リリの吹き出しで出す */
    private fun showDaily(b: DailyCare.Brief, evening: Boolean) {
        if (rich != null || hidden) return
        CareLog.add(this, if (evening) "今日のふり返りをしました" else "朝の段取りをお伝えしました")
        body?.react()
        LiliBrain.phrase(this, b.say) { said ->
            showRich(CardSpec(
                icon = null, appLabel = "", title = "",
                body = null,
                header = said,
                visual = if (b.items.isEmpty()) null else { ctx -> DailyCare.itemsView(ctx, b.items) },
                actions = listOf(
                    "リリと話す" to {
                        startActivity(Intent(this, ChatActivity::class.java).putExtra(ChatActivity.EXTRA_OPENER, said.lines().last())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    (if (evening) "おやすみ" else "ありがとう") to {
                        handler.post { talk(if (evening) "おやすみなさい、${prefs.masterName}。いい夢を♪" else "えへへ、いってらっしゃい！今日もそばにいますからね♪") }
                    },
                ),
                timeoutMs = 45_000,
                tag = "daily",
            ))
        }
    }

    // ---------- 電池 ----------

    private var lastBatteryWarn = 101

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!prefs.batteryTalk) return
            if (intent.action == Intent.ACTION_POWER_CONNECTED) {
                if (lastBatteryWarn <= 20) talk("充電ありがとうございます、${prefs.masterName}！")
                lastBatteryWarn = 101
                return
            }
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            if (level < 0 || charging) return
            val pct = level * 100 / scale
            // 20% と 10% と 5% を下回った時に1回ずつ
            val step = listOf(20, 10, 5).firstOrNull { pct <= it && lastBatteryWarn > it } ?: return
            lastBatteryWarn = step
            talk(
                when (step) {
                    20 -> "${prefs.masterName}、電池が残り${pct}%です。そろそろ充電しましょう！"
                    10 -> "電池が${pct}%しかありません…！充電器はどこですか〜？"
                    else -> "もう${pct}%です！このままだとわたし、消えちゃいます…！"
                },
            )
        }
    }

    // ---------- 吹き出し ----------

    /** リリの言葉で言い直してから話す(AI がない時はそのまま) */
    private fun talkLili(text: String) {
        if (hidden) return
        body?.react()
        LiliBrain.phrase(this, text) { talk(it) }
    }

    private fun talkWithLili(text: String, visual: (Context) -> View) {
        LiliBrain.phrase(this, text) { talkWith(it, visual) }
    }

    private fun talk(text: String) {
        if (hidden) return
        // お休み中なら、まず出てきてから話す
        if (away) { comeBack(greet = false) { talk(text) }; return }
        lastTouchAt = System.currentTimeMillis()
        if (rich != null) dismissRich()
        val b = bubble ?: return
        b.text = text
        setBubbleVisible(true)
        MaidVoice.speak(this, text)
        handler.removeCallbacks(hideBubble)
        // 長いセリフほど長く出しておく(6〜15秒)
        handler.postDelayed(hideBubble, (3000L + text.length * 110L).coerceIn(6000L, 15000L))
    }

    private fun setBubbleVisible(visible: Boolean) {
        val b = bubble ?: return
        if (visible) {
            positionBubble()
            if (bubbleShown) wm.updateViewLayout(b, bubbleParams)
            else { wm.addView(b, bubbleParams); bubbleShown = true }
        } else if (bubbleShown) {
            runCatching { wm.removeView(b) }
            bubbleShown = false
        }
    }

    /** もちもちの頭の上(入りきらなければ足元)に吹き出しを置く */
    private fun positionBubble() {
        val b = bubble ?: return
        val m = mochi ?: return
        val (sw, sh) = screenSize()
        val mochiW = m.width.takeIf { it > 0 } ?: m.measuredWidth
        val mochiH = m.height.takeIf { it > 0 } ?: m.measuredHeight

        b.tailOnTop = false
        b.measure(
            View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val bw = b.measuredWidth
        val bh = b.measuredHeight

        var y = mochiParams.y - bh + (mochiH * (cT - 0.02f)).toInt()
        if (y < 0) {
            b.tailOnTop = true
            y = mochiParams.y + mochiH - (mochiH * 0.05f).toInt()
        }
        bubbleParams.x = (mochiParams.x + mochiW / 2 - bw / 2).coerceIn(0, (sw - bw).coerceAtLeast(0))
        bubbleParams.y = y.coerceIn(0, (sh - bh).coerceAtLeast(0))
        b.tailX = (mochiParams.x + mochiW / 2 - bubbleParams.x).toFloat()
        if (bubbleShown) wm.updateViewLayout(b, bubbleParams)
    }

    // ---------- アプリを開いている間は隠れる ----------

    private var hidden = false

    // ---------- ほかのアプリが全画面の時も隠れる ----------

    /** 画面の高さいっぱいの、見えない・さわれない細い窓。ステータスバーが消えたら「全画面」と判断する */
    private var fullscreenProbe: View? = null

    private fun startFullscreenProbe() {
        if (fullscreenProbe != null) return
        val probe = View(this)
        val lp = WindowManager.LayoutParams(
            1, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSPARENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        probe.setOnApplyWindowInsetsListener { v, insets ->
            val statusShown = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.isVisible(android.view.WindowInsets.Type.statusBars())
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop > 0
            }
            val fs = !statusShown
            if (fs != otherFullscreen) {
                otherFullscreen = fs
                // 全画面の切り替えは一瞬ぶれることがあるので、少し待ってから反映
                handler.removeCallbacks(applyHiddenLater)
                handler.postDelayed(applyHiddenLater, if (fs) 400 else 250)
            }
            v.onApplyWindowInsets(insets)
        }
        runCatching { wm.addView(probe, lp) }.onSuccess { fullscreenProbe = probe }
    }

    private fun stopFullscreenProbe() {
        fullscreenProbe?.let { runCatching { wm.removeView(it) } }
        fullscreenProbe = null
        otherFullscreen = false
    }

    private val applyHiddenLater = Runnable { applyHidden() }

    private fun applyHidden() {
        val m = mochi ?: return
        val hide = appVisible || (otherFullscreen && prefs.hideInFullscreen)
        if (hide == hidden) return
        hidden = hide
        if (hide) {
            cancelApproach()
            stopFling(save = true)
            setBubbleVisible(false)
            handler.removeCallbacks(hideBubble)
            dismissRich(resume = false)
            card?.dismiss()
            m.visibility = View.GONE
            bell?.visibility = View.GONE
            if (appVisible && m is Maid3DView) swapBody()
        } else {
            // お休み中は、呼び鈴だけ出す
            if (away) { bell?.visibility = View.VISIBLE; if (m !is Maid3DView && Maid3D.allowed(this)) swapBody(); return }
            m.visibility = View.VISIBLE
            if (m !is Maid3DView && Maid3D.allowed(this)) swapBody()
            if (prefs.driftEnabled) startFling(0f, 0f)
        }
    }

    // ---------- お知らせの吹き出し ----------

    private fun showRich(spec: CardSpec) {
        if (mochi == null || hidden) return
        if (away) { comeBack(greet = false) { showRich(spec) }; return }
        lastTouchAt = System.currentTimeMillis()
        dismissRich(resume = false)
        setBubbleVisible(false)
        handler.removeCallbacks(hideBubble)
        // お知らせしている間は、その場で止まって待っている
        stopFling(save = true)
        MaidVoice.speak(this, spec.header ?: spec.title)

        val (sw, _) = screenSize()
        val d = resources.displayMetrics.density
        val frame = BubbleFrame(this)
        frame.addView(CardContent.build(this, spec, onClose = { dismissRich() }, onTouched = { keepRich() }))
        richParams.width = (280 * d).toInt().coerceAtMost(sw - (16 * d).toInt())
        rich = frame
        richSpec = spec
        positionRich()
        wm.addView(frame, richParams)
        body?.react()
        keepRich()
        if (spec.sticky) handler.postDelayed(alarmNudge, 2500)
    }

    private fun keepRich() {
        handler.removeCallbacks(richDismiss)
        val spec = richSpec ?: return
        if (!spec.sticky) handler.postDelayed(richDismiss, spec.timeoutMs)
    }

    private fun dismissRich(resume: Boolean = true) {
        handler.removeCallbacks(richDismiss)
        handler.removeCallbacks(alarmNudge)
        val f = rich ?: return
        runCatching { wm.removeView(f) }
        rich = null
        richSpec = null
        if (resume && prefs.driftEnabled && mochi != null) startFling(0f, 0f)
    }

    /** お知らせの吹き出しを、メイドさんの頭の上(入りきらなければ足元)に置く */
    private fun positionRich() {
        val f = rich ?: return
        val m = mochi ?: return
        val (sw, sh) = screenSize()
        val mochiW = m.width.takeIf { it > 0 } ?: m.measuredWidth
        val mochiH = m.height.takeIf { it > 0 } ?: m.measuredHeight
        f.tailOnTop = false
        f.measure(
            View.MeasureSpec.makeMeasureSpec(richParams.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val bw = f.measuredWidth
        val bh = f.measuredHeight
        var y = mochiParams.y - bh + (mochiH * (cT - 0.02f)).toInt()
        if (y < 0) {
            f.tailOnTop = true
            y = mochiParams.y + mochiH - (mochiH * 0.05f).toInt()
        }
        richParams.x = (mochiParams.x + mochiW / 2 - bw / 2).coerceIn(0, (sw - bw).coerceAtLeast(0))
        richParams.y = y.coerceIn(0, (sh - bh).coerceAtLeast(0))
        f.tailX = (mochiParams.x + mochiW / 2 - richParams.x).toFloat()
        if (f.isAttachedToWindow) wm.updateViewLayout(f, richParams)
    }

    private val NOTE_LABELS = mapOf(
        "food" to "好きな食べもの", "pet" to "犬派か猫派か", "holiday" to "休みの日", "chrono" to "朝型か夜型か",
        "drink" to "よく飲むもの", "stress" to "リフレッシュ方法", "season" to "好きな季節",
        "good_food" to "最近おいしかったもの", "cafe" to "カフェで飲むもの",
    )

    companion object {
        /** 放置されてから歩き出すまで */
        private const val IDLE_BEFORE_WALK_MS = 180_000L
        private const val CHANNEL_ID = "mochi_overlay"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "com.mochimate.maid.STOP"
        private const val LOCK_CHANNEL = "mochi_lock"
        const val LOCK_NOTIFICATION_ID = 7
        private const val RESTITUTION = 0.72f // 跳ね返りの強さ(1で減らない)
        private const val FRICTION = 1.3f     // 空気の抵抗(大きいほど早く止まる)

        @Volatile
        var isRunning = false
            private set

        @Volatile
        private var instance: OverlayService? = null

        /** ホーム画面に小さなカードを出して、メイドさんにもひと言しゃべってもらう */
        /** お知らせを出す。ふだんはメイドさんの吹き出しで、設定によっては画面の上のカードで。 */
        fun showCard(spec: CardSpec): Boolean {
            val s = instance ?: return false
            // アプリを開いている間はメイドさんが隠れているので、元の通知は消さずに残す
            if (appVisible || (otherFullscreen && s.prefs.hideInFullscreen)) return false
            TalkDirector.noteTalk(s)
            s.handler.post {
                if (s.prefs.cardAtTop) {
                    val c = s.card ?: NotifyCard(s, s.wm).also { s.card = it }
                    c.show(spec.copy(header = null))
                    spec.header?.let { s.body?.react(); s.talk(it) }
                } else {
                    s.showRich(spec)
                }
            }
            return true
        }

        /** 元の通知が消えた時(アラームを止めた時など)に、お知らせも消す */
        fun dismissTag(tag: String) {
            val s = instance ?: return
            s.handler.post {
                if (s.richSpec?.tag == tag) s.dismissRich()
                if (s.card?.tag == tag) s.card?.dismiss()
            }
        }

        /** 集中タイマーが始まった・終わった(集中中は動かず静かにする) */
        /** リリが動きを1つする(手をふる など) */
        fun play(name: String) {
            val s = instance ?: return
            s.handler.post { s.body?.play(name) }
        }

        fun focusChanged() {
            val s = instance ?: return
            s.handler.post {
                if (FocusService.running) {
                    s.stopFling(save = true)
                    s.setBubbleVisible(false)
                } else if (s.prefs.driftEnabled && !s.hidden) {
                    s.startFling(0f, 0f)
                }
            }
        }

        /** メイドさんのアプリの画面が開いているか(開いている間はホーム画面のメイドさんを隠す) */
        @Volatile
        private var appVisible = false

        /** ほかのアプリが全画面(動画・ゲームなど)で表示中か */
        @Volatile
        private var otherFullscreen = false

        /** 設定で大きさを変えた */
        fun sizeChanged() {
            val s = instance ?: return
            s.handler.post { s.resize() }
        }

        /** 歩数を数える許可がもらえた */
        fun startSteps() {
            val s = instance ?: return
            s.handler.post { StepCounter.start(s) }
        }

        /** 設定で 2D/3D を切り替えた */
        fun bodyChanged() {
            val s = instance ?: return
            s.handler.post { s.swapBody() }
        }

        fun setAppVisible(visible: Boolean) {
            appVisible = visible
            val s = instance ?: return
            s.handler.post { s.applyHidden() }
        }

        /** 家の Wi-Fi の設定が変わった時に、見張りをやり直す */
        fun restartHomeWifi() {
            val s = instance ?: return
            s.handler.post {
                s.homeWifi?.stop()
                s.homeWifi = HomeWifiWatcher(s).also { it.start() }
            }
        }

        /** ほかの場所(通知の読み取りなど)から、メイドさんにしゃべってもらう */
        fun say(text: String) {
            val s = instance ?: return
            s.handler.post { s.talkLili(text) }
        }

        fun start(context: Context) {
            context.startForegroundService(Intent(context, OverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }
}
