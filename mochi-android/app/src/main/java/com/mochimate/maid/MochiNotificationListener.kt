package com.mochimate.maid

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.graphics.drawable.Drawable
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * スマホに届いた通知を見て、
 *  - 「教えてもらう」にしたアプリの通知 → メイドさんが吹き出しで教える
 *  - 「家計簿に自動記録」にしたアプリの支払い通知 → 金額を読み取って家計簿に記録
 * をする。通知の中身はどこにも送らず、スマホの中だけで処理する。
 */
class MochiNotificationListener : NotificationListenerService() {

    private lateinit var prefs: Prefs
    private val lastAnnounce = HashMap<String, Long>()
    /** もう教えた通知(更新されても2回目は教えない) */
    private val seenKeys = HashSet<String>()
    /** メイドさんが代わりに知らせて、自分で消した通知 */
    private val selfCancelled = HashSet<String>()

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
    }

    override fun onListenerConnected() {
        connected = true
    }

    override fun onListenerDisconnected() {
        connected = false
        // 切れたら、つなぎ直してもらうようにお願いする
        runCatching { requestRebind(ComponentName(this, MochiNotificationListener::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification
        // 自分のアプリの通知は無視。ただし「テストの支払い通知」だけは本物の支払いアプリとして扱う
        val isTest = sbn.packageName == packageName && n.extras.getBoolean(EXTRA_TEST)
        if (sbn.packageName == packageName && !isTest) return
        val pkg = sbn.packageName
        // まとめ通知は中身がないので無視
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // 同じ通知の更新(タイマーのカウントダウンなど)は、最初の1回だけ扱う
        val firstTime = seenKeys.add(sbn.key)

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        val label = if (isTest) "テスト支払い" else appLabel(pkg)

        if (!sbn.isOngoing && (isTest || pkg in prefs.paymentApps)) {
            val pay = PaymentParser.parse(title, text)
            if (pay != null) {
                val money = MoneyStore(this)
                if (isTest || !money.isDuplicate(pay.amount, label)) {
                    val time = System.currentTimeMillis()
                    val category = money.guess(pay.store)
                    money.add(MoneyEntry(pay.amount, category, pay.store ?: label, time, label))
                    CareLog.add(this, "${label}の${MoneyStore.yen(pay.amount)}を家計簿につけました")
                    // 外食なら、食事記録もつけておく
                    val meal = runCatching { AutoMeal.fromPayment(this, pay.store, pay.amount, category, time) }.getOrNull()
                    val shown = OverlayService.showCard(
                        CardSpec(
                            icon = appIcon(pkg),
                            appLabel = label,
                            header = "${label}で払いましたね！家計簿につけておきました。" +
                                (meal?.let { "\n${it.meal.label}も、だいたい${it.kcal}kcalでつけておきますね。" } ?: ""),
                            title = MoneyStore.yen(pay.amount),
                            body = pay.store,
                            chips = MoneyStore.CATEGORIES,
                            selectedChip = category,
                            onChip = { c -> MoneyStore(this).setCategory(time, c) },
                            onUndo = {
                                MoneyStore(this).removeByTime(time)
                                meal?.let { CalorieStore(this).removeByTime(it.time) }
                                OverlayService.say("取り消しておきました！")
                            },
                        ),
                    )
                    history(pkg, label, "pay", "${MoneyStore.yen(pay.amount)}${pay.store?.let { "・$it" } ?: ""}")
                    if (shown) takeOver(sbn)
                }
                return
            }
            val send = PaymentParser.parseTransfer(title, text)
            if (send != null && firstTime) {
                val money = MoneyStore(this)
                if (!money.isDuplicate(send.amount, label)) {
                    val time = System.currentTimeMillis()
                    val memo = send.to?.let { "${it}さんへ送金" } ?: "${label}で送金"
                    money.add(MoneyEntry(send.amount, "交際", memo, time, label))
                    CareLog.add(this, "${label}の送金${MoneyStore.yen(send.amount)}を家計簿につけました")
                    val shown = OverlayService.showCard(
                        CardSpec(
                            icon = appIcon(pkg),
                            appLabel = label,
                            header = (send.to?.let { "${it}さんに" } ?: "") + "お金を送りましたね！家計簿につけておきました。",
                            title = MoneyStore.yen(send.amount),
                            body = memo,
                            chips = MoneyStore.CATEGORIES,
                            selectedChip = "交際",
                            onChip = { c -> MoneyStore(this).setCategory(time, c, learn = false) },
                            onUndo = {
                                MoneyStore(this).removeByTime(time)
                                OverlayService.say("取り消しておきました！")
                            },
                        ),
                    )
                    history(pkg, label, "pay", "送金 ${MoneyStore.yen(send.amount)}")
                    if (shown) takeOver(sbn)
                }
                return
            }
        }

        if (pkg !in prefs.announceApps || !firstTime) return

        // アラーム: 鳴っている間ずっと吹き出しを出して、「止める」「スヌーズ」を押せるようにする
        // 時計アプリによっては「アラーム」の印がないので、全画面で出る時計アプリの通知もアラームとみなす
        val isAlarm = n.category == Notification.CATEGORY_ALARM ||
            (pkg.contains("clock", ignoreCase = true) && n.fullScreenIntent != null)
        if (isAlarm) {
            val actions = n.actions.orEmpty().mapNotNull { a ->
                val t = a.title?.toString() ?: return@mapNotNull null
                when {
                    STOP.containsMatchIn(t) -> "止める" to { sendIntent(a.actionIntent) }
                    SNOOZE.containsMatchIn(t) -> "スヌーズ" to { sendIntent(a.actionIntent) }
                    else -> null
                }
            }.distinctBy { it.first }
            history(pkg, label, "alarm", title?.takeIf { it.isNotBlank() } ?: "アラーム")
            OverlayService.showCard(
                CardSpec(
                    icon = appIcon(pkg),
                    appLabel = label,
                    header = "${prefs.masterName}、アラームの時間ですよ〜！起きてください！",
                    title = title?.takeIf { it.isNotBlank() } ?: "アラーム",
                    body = text,
                    actions = actions,
                    onOpen = if (actions.isEmpty()) n.contentIntent?.let { pi -> { sendIntent(pi) } } else null,
                    tag = sbn.key,
                    sticky = true,
                ),
            )
            return
        }

        // 同じアプリから立て続けに来た時は、少し間をあける
        val now = System.currentTimeMillis()
        if (now - (lastAnnounce[pkg] ?: 0L) < 8_000) return
        lastAnnounce[pkg] = now
        // メッセージ・メール・SNS: ふだんはアプリ名だけ。オンにした時だけ、だれから・中身を伝える(長いものは要約)
        if (isPrivateApp(pkg) && prefs.messagePreview) {
            announceMessage(pkg, label, title, n, sbn)
            return
        }
        val private = isPrivateApp(pkg)
        val who = if (private) null else title?.takeIf { it.isNotBlank() }
        val body = if (private || !prefs.announceBody) null
        else text?.replace('\n', ' ')?.let { if (it.length > 60) it.take(60) + "…" else it }
        val shown = OverlayService.showCard(
            CardSpec(
                icon = appIcon(pkg),
                appLabel = label,
                header = if (private) "${label}が来ましたよ！" else "${label}から通知が来ましたよ！",
                title = who ?: "",
                body = body,
                onOpen = n.contentIntent?.let { pi -> { sendIntent(pi) } },
                tag = sbn.key,
            ),
        )
        history(pkg, label, "notify", who)
        if (shown) takeOver(sbn)
    }

    /** メイドさんが知らせたので、元の通知は通知バーから消す(設定でオンの時だけ) */
    private fun takeOver(sbn: StatusBarNotification) {
        if (!prefs.takeOver || !sbn.isClearable) return
        if (sbn.packageName == packageName) return
        selfCancelled.add(sbn.key)
        runCatching { cancelNotification(sbn.key) }
    }

    private fun history(pkg: String, label: String, kind: String, title: String?) {
        NotifyHistory(this).add(HistoryItem(System.currentTimeMillis(), pkg, label, kind, title))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        seenKeys.remove(sbn.key)
        // メイドさんが自分で消した時は、吹き出しはそのまま残す
        if (selfCancelled.remove(sbn.key)) return
        OverlayService.dismissTag(sbn.key)
    }

    /** 通知をタップした時と同じように、そのアプリを開く */
    private fun sendIntent(pi: PendingIntent) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(this, 0, null, null, null, null, opts.toBundle())
            } else {
                pi.send()
            }
        }
    }

    companion object {
        const val EXTRA_TEST = "com.mochimate.maid.TEST_PAYMENT"

        /** いま通知を受け取れる状態か(アプリの更新後などは、許可がオンでも切れていることがある) */
        @Volatile
        var connected = false
            private set

        fun isGranted(context: android.content.Context): Boolean =
            android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?.contains(context.packageName) == true

        /** 許可されているのに切れていたら、つなぎ直す */
        fun ensureConnected(context: android.content.Context) {
            if (!isGranted(context) || connected) return
            runCatching {
                requestRebind(ComponentName(context, MochiNotificationListener::class.java))
            }
        }
        private val STOP = Regex("解除|停止|止める|オフ|閉じる|dismiss|stop|turn off", RegexOption.IGNORE_CASE)
        private val SNOOZE = Regex("スヌーズ|snooze|後で", RegexOption.IGNORE_CASE)

        /** メッセージ・メール・SNS など、他人の個人情報が入りやすいアプリ */
        private val PRIVATE = Regex(
            "jp\\.naver\\.line|com\\.linecorp|messag|messenger|\\.orca|whatsapp|telegram|discord|slack|kakao|" +
                "instagram|twitter|com\\.x\\.|facebook|threads|tiktok|snapchat|mail|\\.gm$|outlook|skype|teams|zoom|chatwork|signal",
            RegexOption.IGNORE_CASE,
        )

        fun isPrivateApp(pkg: String) = PRIVATE.containsMatchIn(pkg)
        private const val TEST_CHANNEL = "mochi_test"

        /** 支払いアプリのふりをした通知を出す(サブ機で連携を確かめる用) */
        fun postTestPayment(context: android.content.Context) {
            val nm = context.getSystemService(android.app.NotificationManager::class.java)
            nm.createNotificationChannel(
                android.app.NotificationChannel(TEST_CHANNEL, "テスト用の通知", android.app.NotificationManager.IMPORTANCE_DEFAULT),
            )
            val n = Notification.Builder(context, TEST_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("お支払い完了（テスト）")
                .setContentText("セブン-イレブン 青葉通店で1,280円のお支払いが完了しました")
                .setAutoCancel(true)
                .addExtras(android.os.Bundle().apply { putBoolean(EXTRA_TEST, true) })
                .build()
            nm.notify(9999, n)
        }
    }

    /** メッセージを伝える。短いものはそのまま、長いもの(や何件もたまったもの)は要約。中身はどこにも保存しない */
    private fun announceMessage(pkg: String, label: String, title: String?, n: Notification, sbn: StatusBarNotification) {
        val extras = n.extras
        // 会話の形の通知なら、最近のいくつかをまとめて読む
        @Suppress("DEPRECATION")
        val msgs = extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.mapNotNull { (it as? android.os.Bundle)?.getCharSequence("text")?.toString() }.orEmpty()
        val text = (if (msgs.size >= 2) msgs.takeLast(8).joinToString("\n") else
            (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()).orEmpty().trim()
        val who = title?.takeIf { it.isNotBlank() }
        val head = (who?.let { "${it}から" } ?: "") + "${label}が来ましたよ！"
        fun show(body: String?) {
            val shown = OverlayService.showCard(CardSpec(
                icon = appIcon(pkg), appLabel = label, header = head, title = "", body = body,
                onOpen = n.contentIntent?.let { pi -> { sendIntent(pi) } }, tag = sbn.key, bodyLines = 4,
            ))
            history(pkg, label, "notify", null) // だれから・中身は残さない
            if (shown) takeOver(sbn)
        }
        if (text.isEmpty()) { show(null); return }
        val long = text.length > 60 || msgs.size >= 3
        val canSummarize = prefs.messageSummary && !prefs.useGemini && !prefs.aiKey.isNullOrBlank()
        if (!long) { show("「$text」"); return }
        if (!canSummarize) { show("「" + text.replace('\n', ' ').take(60) + "…」"); return }
        val app = applicationContext
        Thread {
            val sum = runCatching {
                LiliBrain.ask(app, "あなたはメッセージを短くまとめる係です。まとめだけを出力し、ほかのことは書かない。", null,
                    listOf(true to "次のメッセージを、受け取った人が要点をつかめるように、日本語1文（40文字くらいまで）で要約してください。\n\n$text"), 120L)
                    .takeIf { !it.refused }?.text?.trim()?.lines()?.firstOrNull { it.isNotBlank() }
            }.getOrNull()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                show(sum?.let { "要約：$it" } ?: ("「" + text.replace('\n', ' ').take(60) + "…」"))
            }
        }.start()
    }

    private fun appIcon(pkg: String): Drawable? = runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()

    private fun appLabel(pkg: String): String = runCatching {
        val pm = packageManager
        @Suppress("DEPRECATION")
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
