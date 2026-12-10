package com.mochimate.maid

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import kotlin.math.roundToInt

/** 設定画面: 呼び方・お世話の種類を選んで、もちもちをホーム画面に呼ぶ。 */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val voice by lazy { VoiceRecord(this) { refreshTab() } }
    private lateinit var hello: TextView
    private lateinit var permissionCard: View
    private lateinit var toggle: Button
    private lateinit var home: HomeSettings

    // タブ: 0=ホーム 1=健康 2=お金 3=設定
    private lateinit var homeTab: HomeTab
    private lateinit var healthTab: HealthTab
    private lateinit var moneyTab: MoneyTab
    private lateinit var settingsView: View
    private var current = 0
    private val navItems = ArrayList<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // はじめての時は、ホームより先に「であい」(リリが来て名前を聞く)。終わるとホームに戻ってくる
        if (!Prefs(this).onboarded) {
            startActivity(Intent(this, MeetActivity::class.java))
            finish()
            return
        }
        CrashLog.showIfAny(this)
        setContentView(R.layout.activity_shell)
        smoothKeyboard()
        prefs = Prefs(this)
        setupShell()
        Icons.watch(window.decorView)

        hello = findViewById(R.id.hello)
        permissionCard = findViewById(R.id.permissionCard)
        toggle = findViewById(R.id.toggle)

        val preview = findViewById<MochiView>(R.id.preview)
        preview.setOnClickListener {
            preview.react()
            hello.text = MochiLines.random(prefs.masterName)
        }

        val name = findViewById<EditText>(R.id.name)
        if (prefs.masterName != Prefs.DEFAULT_NAME) name.setText(prefs.masterName)
        name.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.masterName = s?.toString().orEmpty()
                hello.text = MochiLines.greeting(prefs.masterName)
            }
        })

        setupCitySearch()
        findViewById<Button>(R.id.backupExport).setOnClickListener { Backup.startExport(this) }
        findViewById<Button>(R.id.backupImport).setOnClickListener { Backup.startImport(this) }
        showBackupStatus()
        bindCheck(R.id.drift, prefs.driftEnabled) { prefs.driftEnabled = it }
        bindCheck(R.id.hideFullscreen, prefs.hideInFullscreen) { prefs.hideInFullscreen = it }
        home = HomeSettings(this, findViewById(R.id.homeCard)).also { it.build() }
        bindCheck(R.id.lockMaid, prefs.lockScreenMaid) { prefs.lockScreenMaid = it }
        setupSizeSlider()
        // 3D のリリをやめた・作り直した理由(あれば小さく出す)
        findViewById<Button>(R.id.maid3dRetry).let { b ->
            val g = b.parent as android.view.ViewGroup
            maid3dLogView = TextView(this).apply {
                textSize = 11f
                setTextColor(getColor(R.color.ink_sub))
                setPadding(0, (6 * resources.displayMetrics.density).toInt(), 0, 0)
            }
            g.addView(maid3dLogView, g.indexOfChild(b) + 1)
            showMaid3dLog()
        }
        findViewById<Button>(R.id.maid3dRetry).setOnClickListener {
            Maid3D.retry(this)
            showMaid3dLog()
            OverlayService.bodyChanged()
            android.widget.Toast.makeText(this, "3Dのリリをもう一度読み込みます", android.widget.Toast.LENGTH_SHORT).show()
        }
        bindCheck(R.id.liliTalk, prefs.liliTalk) { prefs.liliTalk = it }
        findViewById<android.widget.RadioGroup>(R.id.sulk).apply {
            check(when (prefs.sulkLevel) { Absence.NONE -> R.id.sulkNone; Absence.LOT -> R.id.sulkLot; else -> R.id.sulkLittle })
            setOnCheckedChangeListener { _, id -> prefs.sulkLevel = when (id) { R.id.sulkNone -> Absence.NONE; R.id.sulkLot -> Absence.LOT; else -> Absence.LITTLE } }
        }
        findViewById<android.widget.TextView>(R.id.voiceMsgTest).setOnClickListener {
            // 本物と同じ流れ: ボイスメッセージを置いて、すねた状態に(アプリを閉じて通知から聞く → 開いて話すと、すねている)
            val (line, at) = Absence.trial(this)
            VoiceNotify.post(this, line, at)
            android.widget.Toast.makeText(this, "通知を送りました。アプリを閉じて、通知の「▶ 聞く」を押してみてください", android.widget.Toast.LENGTH_LONG).show()
        }
        findViewById<android.widget.RadioGroup>(R.id.aiMode).apply {
            check(when (prefs.aiMode) { Prefs.AI_OFF -> R.id.aiOff; Prefs.AI_ALL -> R.id.aiAll; else -> R.id.aiChatOnly })
            setOnCheckedChangeListener { _, id ->
                prefs.aiMode = when (id) { R.id.aiOff -> Prefs.AI_OFF; R.id.aiAll -> Prefs.AI_ALL; else -> Prefs.AI_CHAT }
            }
        }
        bindCheck(R.id.autoAway, prefs.autoAway) { prefs.autoAway = it; setupAwaySlider() }
        setupAwaySlider()
        bindCheck(R.id.voiceOn, prefs.voiceEnabled) { prefs.voiceEnabled = it }
        bindCheck(R.id.voicePhones, prefs.voiceOnlyHeadphones) { prefs.voiceOnlyHeadphones = it }
        findViewById<Button>(R.id.voiceTest).setOnClickListener {
            MaidVoice.speak(this, "なにか手伝えることないですか？なんでも言ってください、まかせてください！", force = true)
        }
        findViewById<Button>(R.id.lockDiag).setOnClickListener {
            val needFsi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                !getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
            val b = android.app.AlertDialog.Builder(this)
                .setTitle("ロック画面の記録")
                .setMessage(
                    (if (needFsi) "⚠️「全画面通知」が許可されていません。下のボタンから許可すると、ロック画面に出やすくなります。\n\n" else "") +
                        LockDiag.read(this),
                )
                .setPositiveButton("閉じる", null)
            if (needFsi) {
                b.setNeutralButton("全画面通知を許可") { _, _ ->
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")),
                    )
                }
            }
            b.show()
        }
        val keyStatus = findViewById<TextView>(R.id.apiKeyStatus)
        val keyInput = findViewById<EditText>(R.id.apiKey)
        val keyNote = findViewById<TextView>(R.id.aiKeyNote)
        fun showKeyStatus() {
            val g = prefs.useGemini
            keyNote.text = if (g) "Google AI Studio（aistudio.google.com）で作った API キー（AIza で始まる文字）を入れてください。無料枠の中なら0円です（使える回数に制限があります）。無料枠では、送った内容がGoogleのサービス改善に使われることがあります。"
                else "console.anthropic.com で作った API キー（sk-ant- で始まる文字）を入れてください。話すたびに少し料金がかかります。"
            keyInput.hint = if (g) "AIza..." else "sk-ant-..."
            val k = prefs.aiKey
            keyStatus.text = if (k.isNullOrBlank()) "未設定（キーはこのスマホの中だけに保存されます）" else "✅ 設定済み（…${k.takeLast(4)}）\n\n" + AiUsage.summary(this) + (getSharedPreferences("mochi_ai_error", MODE_PRIVATE).getString("last", null)?.let { "\n\n最近のエラー（調べる用）：$it" } ?: "")
        }
        showKeyStatus()
        var quiet = false
        val providerGroup = findViewById<android.widget.RadioGroup>(R.id.aiProvider).apply {
            check(if (prefs.useGemini) R.id.providerGemini else R.id.providerClaude)
            setOnCheckedChangeListener { _, id ->
                prefs.aiProvider = if (id == R.id.providerGemini) "gemini" else "claude"
                if (!quiet) keyInput.setText("")
                showKeyStatus()
            }
        }
        keyInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val v = s?.toString()?.trim().orEmpty()
                // キーの形から、どちらのAIのキーか決める(選んでいるAIもそちらに合わせる)
                val gemini = when {
                    v.startsWith("sk-ant-") && v.length > 30 -> { prefs.anthropicKey = v; false }
                    v.startsWith("AIza") && v.length > 30 -> { prefs.geminiKey = v; true }
                    else -> return
                }
                quiet = true
                providerGroup.check(if (gemini) R.id.providerGemini else R.id.providerClaude)
                quiet = false
                prefs.aiProvider = if (gemini) "gemini" else "claude"
                showKeyStatus()
            }
        })
        findViewById<Button>(R.id.openChat).setOnClickListener { startActivity(Intent(this, ChatActivity::class.java)) }
        findViewById<Button>(R.id.openRecordVoice).setOnClickListener { startActivity(Intent(this, RecordVoiceActivity::class.java)) }
        findViewById<Button>(R.id.openIntegration).setOnClickListener {
            startActivity(Intent(this, IntegrationActivity::class.java))
        }

        findViewById<Button>(R.id.grant).setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            )
        }

        toggle.setOnClickListener {
            if (OverlayService.isRunning) {
                OverlayService.stop(this)
            } else {
                OverlayService.start(this)
                // ホーム画面に戻って、もちもちが出てくるところを見てもらう
                startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            toggle.postDelayed({ refresh(); refreshTab() }, 300)
        }

        hello.text = MochiLines.greeting(prefs.masterName)

        // 常駐中の通知を出すための許可(Android 13以降)。断られてももちもちは動く。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == StepCounter.REQUEST) {
            if (StepCounter.granted(this)) OverlayService.startSteps()
            refreshTab()
            return
        }
        home.onPermissionResult(requestCode)
    }

    private fun showBackupStatus() {
        val at = Backup.lastAt(this)
        findViewById<TextView>(R.id.backupStatus)?.text =
            "家計簿・体重・ごはん・リリのノートなどを、1つのファイルに保存します。機種変更の時は、新しいスマホでこのファイルから戻せます。" +
                if (at > 0) "\n前回の保存：" + java.text.SimpleDateFormat("M月d日 H:mm", java.util.Locale.JAPAN).format(java.util.Date(at)) else "\nまだ保存したことはありません。"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (voice.onResult(requestCode, resultCode, data)) return
        if (Backup.onResult(this, requestCode, resultCode, data) { showBackupStatus() }) return
        if (requestCode == REQ_HOME_PHOTO || requestCode == REQ_HOME_PICK) {
            if (resultCode != RESULT_OK) return
            val uri = if (requestCode == REQ_HOME_PHOTO) PhotoProvider.uri(this) else data?.data ?: return
            showTab(0)
            homeTab.photoReading()
            PhotoRecord.readAndSave(this, uri, shown = { if (!isFinishing) homeTab.photoReading() }) { r -> if (!isFinishing) homeTab.photoResult(r) }
            return
        }
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
    }

    private var maid3dLogView: TextView? = null
    private fun showMaid3dLog() {
        val log = Prefs(this).maid3dLog
        maid3dLogView?.apply {
            text = "3Dのリリの記録(いま3D ${Maid3DView.alive}人)" + if (log.isBlank()) "" else "\n$log"
        }
    }

    override fun onDestroy() {
        if (::homeTab.isInitialized) homeTab.release()
        super.onDestroy()
    }

    /** 設定の API キー欄の下: 設定済みか、AI の使用量(目安) */
    private fun refreshAiUsage() {
        val k = prefs.aiKey
        findViewById<TextView>(R.id.apiKeyStatus)?.text =
            if (k.isNullOrBlank()) "未設定" else "✅ 設定済み（…${k.takeLast(4)}）\n\n" + AiUsage.summary(this) + (getSharedPreferences("mochi_ai_error", MODE_PRIVATE).getString("last", null)?.let { "\n\n最近のエラー（調べる用）：$it" } ?: "")
    }

    /** ホームのカメラ: 撮るか、アルバムから選ぶ */
    fun takeHomePhoto() {
        android.app.AlertDialog.Builder(this)
            .setItems(arrayOf("写真を撮る", "アルバムから選ぶ")) { _, w ->
                if (w == 0) {
                    val uri = PhotoProvider.uri(this)
                    val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    i.clipData = android.content.ClipData.newRawUri("", uri)
                    @Suppress("DEPRECATION") runCatching { startActivityForResult(i, REQ_HOME_PHOTO) }
                } else {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_HOME_PICK)
                }
            }.show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTalkIntent()
    }

    /** 手帳の画面の「リリに伝える」から来た時: ホームの入力欄を開く */
    private fun handleTalkIntent() {
        if (!::homeTab.isInitialized) return
        intent?.getStringExtra(EXTRA_TALK_LINE)?.let { line ->
            intent.removeExtra(EXTRA_TALK_LINE)
            talkAbout(line); return
        }
        if (intent?.getBooleanExtra(EXTRA_TALK, false) != true) return
        intent.removeExtra(EXTRA_TALK)
        showTab(0)
        homeTab.focusInput()
    }

    /** 画面の前に出ている(onResume〜onPause) */
    var isOn = false
        private set

    override fun onPause() {
        isOn = false
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        handleTalkIntent()
        // ほかの画面に連れて行った3Dのリリを、ホーム(ふりかえり)に連れ戻す
        isOn = true
        if (::homeTab.isInitialized && current in 0..2 && (SharedMaid.away(this) || homeTab.maidLost())) refreshTab()
        // はじめてホームに来た時(であいのあと)は、ホームの使い方を案内する
        // 話しているうちに慣れてきたら、記録の画面を出す(リリがひと言そえて)
        if (::homeTab.isInitialized) Growth.maybeAdvance(this)?.let {
            ChatStore(this).add(ChatMessage(false, it, System.currentTimeMillis()))
            applyGrowth()
        }
        if (::homeTab.isInitialized && prefs.homeTourPending) {
            prefs.homeTourPending = false
            if (current != 0) showTab(0)
            window.decorView.postDelayed({ if (!isFinishing && current == 0) homeTab.startTour() }, 900)
        }
        // お天気を取っておく(30分以内に取ったものがあれば取りに行かない)。景色とリリのお話に使う
        if (::prefs.isInitialized && prefs.careWeather && prefs.cityName != null) WeatherRepository.today(prefs) { w ->
            if (w != null && ::homeTab.isInitialized && !isDestroyed) homeTab.weatherArrived()
        }
        // 開いてくれた: しばらくぶりなら、リリがよろこぶ(ホームの会話に出る)
        // 来たばかりのリリは、地球のことやご主人様のことを自分から聞いてくる(おかえりを言った時は控える)
        if (Absence.touch(this) == null && ::homeTab.isInitialized) FirstDays.maybeTalk(this)
        if (::prefs.isInitialized) refreshAiUsage()
        if (::home.isInitialized) {
            home.refresh()
            HomeGeofence.register(this) // 「常に許可」にして戻ってきた時に見守りを始める
        }
        MochiNotificationListener.ensureConnected(this)
        GarbageAlarm.schedule(this)
        DaySummary.schedule(this)
        ScheduleAlarm.schedule(this)
        refresh()
        refreshTab()
    }

    override fun onBackPressed() {
        when {
            findViewById<View>(R.id.recordSheet).visibility == View.VISIBLE -> closeRecordMenu()
            current == 0 && homeTab.closeSheet() -> {}
            current == 1 && healthTab.back() -> {}
            current != 0 -> showTab(0)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // ---------- 外枠: タブ・呼び鈴・記録メニュー ----------

    private fun setupShell() {
        val content = findViewById<android.widget.FrameLayout>(R.id.tabContent)
        homeTab = HomeTab(this) { showTab(3) }
        healthTab = HealthTab(this) { homeTab.lendMaid() }
        moneyTab = MoneyTab(this) { homeTab.lendMaid() }
        settingsView = layoutInflater.inflate(R.layout.activity_main, content, false)
        for (v in listOf(homeTab.view, healthTab.view, moneyTab.view, settingsView)) {
            content.addView(v, android.widget.FrameLayout.LayoutParams(-1, -1))
        }

        val nav = findViewById<LinearLayout>(R.id.bottomNav)
        val labels = listOf("🏠" to "ホーム", "🩺" to "ふりかえり", "💰" to "お金", "⚙️" to "設定")
        labels.forEachIndexed { i, (icon, label) ->
            val item = TextView(this).apply {
                text = "$icon\n$label"
                textSize = 12f
                gravity = android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.TOP
                setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
                setLineSpacing(0f, 1.1f)
                setOnClickListener { showTab(i) }
            }
            navItems += item
            nav.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        // 右の呼び鈴とかぶらないよう、タブを少し左に寄せる
        navSpacer = View(this)
        nav.addView(navSpacer, LinearLayout.LayoutParams((84 * resources.displayMetrics.density).toInt(), -1))

        // 呼び鈴を長押し → すぐ声で記録
        findViewById<View>(R.id.bell).setOnLongClickListener { closeRecordMenu(); voice.start(); true }
        findViewById<View>(R.id.bell).setOnClickListener {
            if (findViewById<View>(R.id.recordSheet).visibility == View.VISIBLE) closeRecordMenu() else openRecordMenu()
        }
        findViewById<View>(R.id.dim).setOnClickListener { closeRecordMenu() }
        buildRecordMenu()
        growthNav()
        showTab(0)
    }

    /** まだ見せていない画面のタブは隠す */
    private fun growthNav() {
        if (navItems.size < 3) return
        navItems[1].visibility = if (Growth.shows(this, Growth.HEALTH)) View.VISIBLE else View.GONE
        navItems[2].visibility = if (Growth.shows(this, Growth.MONEY)) View.VISIBLE else View.GONE
    }

    /** リリの段階が変わった(画面が出てきた)ので、タブとホームを作り直す */
    fun applyGrowth() {
        if (!::homeTab.isInitialized) return
        growthNav()
        showTab(if ((current == 1 && !Growth.shows(this, Growth.HEALTH)) || (current == 2 && !Growth.shows(this, Growth.MONEY))) 0 else current)
    }

    private var navSpacer: View? = null

    /** ホームでキーボードを出している間は、下のタブをしまう */
    /** キーボードの出し入れに1コマずつ合わせて画面を縮める(LINE みたいに、なめらかに押し上がる)。
     *  下のタブはキーボードのうしろにかくれるように、その高さぶんだけ下げておく */
    private fun smoothKeyboard() {
        if (Build.VERSION.SDK_INT < 30) return
        val shell = findViewById<View>(R.id.shell)
        val navH = findViewById<View>(R.id.bottomNav).layoutParams.height
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION")
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        shell.fitsSystemWindows = false
        fun apply(ins: android.view.WindowInsets) {
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            val ime = ins.getInsets(android.view.WindowInsets.Type.ime()).bottom
            shell.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime - navH))
        }
        var moving = false
        var last: android.view.WindowInsets? = null
        shell.setOnApplyWindowInsetsListener { _, ins ->
            last = ins
            // キーボードを開ききった時に画面がどれだけ縮むか(ホームのリリをキーボードと同じ割合で動かすのに使う)
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars()).bottom
            val drop = ins.getInsets(android.view.WindowInsets.Type.ime()).bottom - navH - bars
            if (drop > 0 && ::homeTab.isInitialized) homeTab.kbDrop = drop
            if (!moving) apply(ins)
            android.view.WindowInsets.CONSUMED
        }
        shell.setWindowInsetsAnimationCallback(object : android.view.WindowInsetsAnimation.Callback(android.view.WindowInsetsAnimation.Callback.DISPATCH_MODE_STOP) {
            override fun onPrepare(anim: android.view.WindowInsetsAnimation) {
                if (anim.typeMask and android.view.WindowInsets.Type.ime() != 0) moving = true
            }
            override fun onProgress(ins: android.view.WindowInsets, list: MutableList<android.view.WindowInsetsAnimation>): android.view.WindowInsets {
                if (moving) apply(ins)
                return ins
            }
            override fun onEnd(anim: android.view.WindowInsetsAnimation) {
                if (anim.typeMask and android.view.WindowInsets.Type.ime() != 0) { moving = false; last?.let { apply(it) } }
            }
        })
    }

    /** ふりかえりの「この話をリリとする」: ホームに戻って、リリがその話を始める */
    fun talkAbout(line: String) {
        ChatStore(this).add(ChatMessage(false, line, System.currentTimeMillis()))
        showTab(0)
        homeTab.focusInput()
    }

    fun showNav(show: Boolean) {
        findViewById<View>(R.id.bottomNav).visibility = if (show || current != 0) View.VISIBLE else View.GONE
    }

    private fun showTab(i: Int) {
        current = i
        showNav(true)
        // ホームは右の「記録する」ボタンがあるので、右下の呼び鈴は出さない
        // 記録の画面をまだ見せていない時も出さない
        val bell = if (i == 0 || !Growth.shows(this, Growth.RECORD)) View.GONE else View.VISIBLE
        findViewById<View>(R.id.bellBox).visibility = bell
        navSpacer?.visibility = View.GONE // 呼び鈴はタブの上に浮いているので、右をあけておかない(タブは均等に)
        listOf(homeTab.view, healthTab.view, moneyTab.view, settingsView).forEachIndexed { j, v ->
            v.visibility = if (j == i) View.VISIBLE else View.GONE
        }
        navItems.forEachIndexed { j, t ->
            val on = j == i
            t.setTextColor(getColor(if (on) R.color.accent else R.color.ink_sub))
            t.paint.isFakeBoldText = on
            t.invalidate()
        }
        findViewById<TextView>(R.id.tabTitle).text = when (i) {
            1 -> "ふりかえり"
            2 -> "お金"
            3 -> "設定"
            else -> "もちもちメイド"
        }
        refreshTab()
        Icons.decorate(findViewById(R.id.bottomNav))
    }

    /** 3D のリリを作り直す時(止められた後) */
    fun maidBack() { if (isOn && current in 0..2) refreshTab() }

    private fun refreshTab() {
        if (!::homeTab.isInitialized) return
        when (current) {
            0 -> homeTab.refresh()
            1 -> healthTab.refresh()
            2 -> moneyTab.refresh()
            3 -> syncSettings()
        }
    }

    /** ホームのチップで切り替えた内容を、設定タブのチェックにも反映する */
    private fun syncSettings() {
        showMaid3dLog()
        // お世話してほしいこと(チップ)と、天気の街
        val chips = findViewById<LinearLayout>(R.id.careChips)
        chips.removeAllViews()
        homeTab.careChips(chips, onHome = {
            // 「おうち」の設定までスクロール
            val card = findViewById<View>(R.id.homeCard)
            (settingsView as? android.widget.ScrollView)?.smoothScrollTo(0, card.top - (16 * resources.displayMetrics.density).toInt())
        }) { syncSettings() }
        val w = if (prefs.careWeather) View.VISIBLE else View.GONE
        findViewById<View>(R.id.weatherBox).visibility = w
        findViewById<View>(R.id.weatherTitle).visibility = w
        Icons.decorate(chips)
        findViewById<CheckBox>(R.id.drift).isChecked = prefs.driftEnabled
        findViewById<CheckBox>(R.id.lockMaid).isChecked = prefs.lockScreenMaid
    }

    private fun buildRecordMenu() {
        val sheet = findViewById<LinearLayout>(R.id.recordSheet)
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        sheet.removeAllViews()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val maid = MochiView(this)
        head.addView(maid, LinearLayout.LayoutParams(px(68), px(86)))
        head.addView(TextView(this).apply {
            text = "はい、${prefs.masterName}！\nなにを記録しますか？"
            textSize = 15f
            setTextColor(getColor(R.color.ink))
            setBackgroundResource(R.drawable.bubble_card_bg)
            setPadding(px(12), px(10), px(12), px(10))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(6) })
        sheet.addView(head)

        // いちばん上に「声で記録」(しゃべるだけで、お金・ごはん・予定・体重・やることを記録)
        sheet.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.button_bg)
            setPadding(px(16), px(12), px(16), px(12))
            setOnClickListener { closeRecordMenu(); voice.start() }
            addView(android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_ms_mic_fill)
                setColorFilter(android.graphics.Color.WHITE)
            }, LinearLayout.LayoutParams(px(30), px(30)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(10), 0, 0, 0)
                addView(TextView(this@MainActivity).apply {
                    text = "声で記録"; textSize = 17f; setTextColor(android.graphics.Color.WHITE); paint.isFakeBoldText = true
                })
                addView(TextView(this@MainActivity).apply {
                    text = "「コンビニで500円」「お昼にラーメン食べた」"; textSize = 12f; setTextColor(0xEEFFFFFF.toInt())
                })
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) })

        val options = listOf(
            Triple("🍙", "食事記録", "写真でもOK") to { startActivity(Intent(this, QuickMealActivity::class.java)) },
            Triple("⚖️", "体重記録", "今日の体重") to { startActivity(Intent(this, QuickWeightActivity::class.java)) },
            Triple("💰", "家計簿", "使ったお金") to { startActivity(Intent(this, QuickMoneyActivity::class.java)) },
            Triple("😊", "体調・気分", "今日の調子") to { ConditionStore.dialog(this) { msg -> refreshTab(); toast(msg) } },
            Triple("📅", "予定表", "予定を入れる") to { startActivity(Intent(this, ScheduleActivity::class.java)) },
            Triple("💬", "リリと話す", "声でおしゃべり") to { startActivity(Intent(this, ChatActivity::class.java).putExtra(ChatActivity.EXTRA_VOICE, true)) },
        )
        var row: LinearLayout? = null
        options.forEachIndexed { i, (labels, action) ->
            if (i % 2 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                sheet.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            }
            val (icon, title, sub) = labels
            val opt = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.option_bg)
                setPadding(px(12), px(12), px(12), px(12))
                setOnClickListener { closeRecordMenu(); action() }
                addView(TextView(this@MainActivity).apply { text = icon; textSize = 22f })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(8), 0, 0, 0)
                    addView(TextView(this@MainActivity).apply {
                        text = title; textSize = 15f; setTextColor(getColor(R.color.ink)); paint.isFakeBoldText = true
                    })
                    addView(TextView(this@MainActivity).apply { text = sub; textSize = 11f; setTextColor(getColor(R.color.ink_sub)) })
                })
            }
            row!!.addView(opt, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i % 2 == 1) marginStart = px(8) })
        }
    }

    /** ホームの「記録する」ボタンを長押し → すぐ声で記録 */
    fun startVoice() = voice.start()

    fun openRecordMenu() {
        buildRecordMenu() // 呼び方が変わっていても反映されるように
        findViewById<View>(R.id.dim).visibility = View.VISIBLE
        findViewById<View>(R.id.recordSheet).visibility = View.VISIBLE
        findViewById<android.widget.ImageView>(R.id.bell).apply { setImageResource(R.drawable.ic_ms_close); isSelected = true }
        findViewById<TextView>(R.id.bellLabel).setTextColor(getColor(R.color.accent))
    }

    private fun closeRecordMenu() {
        findViewById<View>(R.id.dim).visibility = View.GONE
        findViewById<View>(R.id.recordSheet).visibility = View.GONE
        findViewById<android.widget.ImageView>(R.id.bell).apply { setImageResource(R.drawable.ic_ms_room_service); isSelected = false }
        findViewById<TextView>(R.id.bellLabel).setTextColor(getColor(R.color.navy))
    }

    private fun toast(msg: String) = android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()

    private fun refresh() {
        val canOverlay = Settings.canDrawOverlays(this)
        permissionCard.visibility = if (canOverlay) View.GONE else View.VISIBLE
        toggle.isEnabled = canOverlay
        toggle.text = when {
            !canOverlay -> "先に許可してね"
            OverlayService.isRunning -> "おやすみさせる"
            else -> "ホーム画面に呼ぶ"
        }
    }

    // ---------- 天気の街えらび ----------

    private fun setupCitySearch() {
        val current = findViewById<TextView>(R.id.currentCity)
        val query = findViewById<EditText>(R.id.cityQuery)
        val results = findViewById<LinearLayout>(R.id.cityResults)
        val search = findViewById<Button>(R.id.citySearch)

        fun showCurrent() {
            current.text = prefs.cityName?.let { "いまの街: $it" } ?: "街がまだ選ばれていません"
        }
        showCurrent()

        fun doSearch() {
            val q = query.text.toString().trim()
            if (q.isEmpty()) return
            hideKeyboard(query)
            results.removeAllViews()
            results.addView(resultRow("さがしています…", null))
            WeatherRepository.searchCity(q) { cities ->
                results.removeAllViews()
                if (cities.isEmpty()) {
                    results.addView(resultRow("見つかりませんでした。別の書き方でためしてね", null))
                }
                for (city in cities) {
                    results.addView(
                        resultRow("${city.name}（${city.detail}）") {
                            prefs.setCity(city)
                            results.removeAllViews()
                            query.setText("")
                            showCurrent()
                            hello.text = "${city.name}のお天気を見ておきますね！"
                            WeatherRepository.today(prefs, force = true) { w ->
                                hello.text = WeatherRepository.line(w, prefs)
                            }
                        },
                    )
                }
            }
        }

        search.setOnClickListener { doSearch() }
        query.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { doSearch(); true } else false
        }
    }

    private fun resultRow(text: String, onClick: (() -> Unit)?): TextView {
        val pad = (10 * resources.displayMetrics.density).toInt()
        return TextView(this).apply {
            this.text = if (onClick != null) "📍 $text" else text
            textSize = 15f
            setTextColor(getColor(if (onClick != null) R.color.ink else R.color.ink_sub))
            setPadding(pad / 2, pad, pad / 2, pad)
            if (onClick != null) setOnClickListener { onClick() }
        }
    }

    private fun hideKeyboard(v: View) {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    /** お休みするまでの時間(1分〜60分) */
    private fun setupAwaySlider() {
        val steps = listOf(1, 2, 3, 5, 10, 15, 20, 30, 45, 60)
        val label = findViewById<TextView>(R.id.awayLabel)
        val bar = findViewById<android.widget.SeekBar>(R.id.awayMinutes)
        fun show(m: Int) { label.text = "お休みするまで：${m}分さわらなかったら" }
        bar.max = steps.size - 1
        bar.progress = steps.indexOfFirst { it >= prefs.awayMinutes }.let { if (it < 0) steps.size - 1 else it }
        show(prefs.awayMinutes)
        val on = prefs.autoAway
        label.alpha = if (on) 1f else 0.4f
        bar.isEnabled = on
        bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                prefs.awayMinutes = steps[p]
                show(steps[p])
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar) {}
        })
    }

    /** メイドさんの大きさ(60%〜180%、10%きざみ) */
    private fun setupSizeSlider() {
        val label = findViewById<TextView>(R.id.maidSizeLabel)
        val bar = findViewById<android.widget.SeekBar>(R.id.maidSize)
        fun show(v: Float) { label.text = "📏 メイドさんの大きさ：${(v * 100).roundToInt()}%" }
        bar.max = ((Prefs.MAX_SCALE - Prefs.MIN_SCALE) * 10).roundToInt()
        bar.progress = ((prefs.maidScale - Prefs.MIN_SCALE) * 10).roundToInt()
        show(prefs.maidScale)
        bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                prefs.maidScale = Prefs.MIN_SCALE + p / 10f
                show(prefs.maidScale)
                OverlayService.sizeChanged()
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar) {}
        })
    }

    private fun bindCheck(id: Int, initial: Boolean, onChange: (Boolean) -> Unit) {
        findViewById<CheckBox>(id).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
    }

    companion object {
        const val EXTRA_TALK = "talk"
        /** この一言からリリと話しはじめる(ふりかえりの「この話をリリとする」) */
        const val EXTRA_TALK_LINE = "talk_line"
        private const val REQ_HOME_PHOTO = 7701
        private const val REQ_HOME_PICK = 7702

        /** ホームの会話に打ちこむために、ホームを開く */
        fun openTalk(c: android.content.Context) = c.startActivity(Intent(c, MainActivity::class.java).putExtra(EXTRA_TALK, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
}
