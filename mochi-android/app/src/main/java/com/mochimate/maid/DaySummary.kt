package com.mochimate.maid

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 1日の終わり(23時)に、リリが「今日のまとめ」を届ける。食べた量・使ったお金・ひと言。
 * スマホに通知で届けて、会話にも残す(アプリを開くとホームに出る)。ホーム画面のリリが見えていれば、吹き出しでも。
 */
object DaySummary {

    const val HOUR = 23
    private const val CHANNEL = "lili_day_summary"

    data class Summary(val title: String, val kcalLine: String?, val moneyLine: String?, val comment: String) {
        val text get() = listOfNotNull(kcalLine, moneyLine).joinToString("\n") + "\n" + comment
    }

    /** 今日のまとめを作る */
    fun build(c: Context, day: LocalDate = LocalDate.now()): Summary {
        val p = Prefs(c)
        val z = ZoneId.systemDefault()
        var kcalLine: String? = null
        var moneyLine: String? = null
        val comments = ArrayList<String>()
        if (p.careCalorie) {
            val cal = CalorieStore(c)
            val all = cal.entries(java.util.Date.from(day.atStartOfDay(z).toInstant()))
            val k = all.sumOf { it.kcal }
            val meals = Meal.values().filter { m -> all.any { it.meal == m } }.joinToString("・") { it.label.removeSuffix("ごはん") }
            kcalLine = "食べた量　${"%,d".format(k)} / ${"%,d".format(cal.goal)}kcal" + if (meals.isNotEmpty()) "（$meals）" else ""
            comments += when {
                all.isEmpty() -> "ごはんの記録がなかったです。食べたら教えてくださいね"
                k > cal.goal + 300 -> "ちょっと食べすぎちゃいましたね。明日は少しひかえめに"
                k < cal.goal / 2 -> "今日は少なめでした。ちゃんと食べてくださいね"
                else -> "ごはんはちょうどいい感じでした♪"
            }
        }
        if (p.careMoney) {
            val m = MoneyStore(c)
            val list = m.monthEntries(day.atTime(12, 0).atZone(z).toInstant().toEpochMilli())
                .filter { !it.income && it.autoFrom != MoneyStore.FIXED && Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() == day }
            val spent = list.sumOf { it.amount }
            val cats = list.groupBy { MoneyStore.normalizeCat(it.category) }.entries.sortedByDescending { e -> e.value.sumOf { it.amount } }.take(3).joinToString("・") { it.key }
            moneyLine = "使ったお金　${MoneyStore.yen(spent)}" + if (cats.isNotEmpty()) "（$cats）" else ""
            val daysLeft = day.lengthOfMonth() - day.dayOfMonth + 1
            val perDay = (m.monthlyBudget - m.monthTotal() + spent) / daysLeft
            comments += when {
                list.isEmpty() -> "お金は使わなかったみたいです。えらいです！"
                spent <= perDay -> "お金は目安（${MoneyStore.yen(perDay)}）の中でした♪"
                else -> "お金は目安（${MoneyStore.yen(perDay)}）を少しこえちゃいました"
            }
        }
        // ひと言をつなぐ(「♪」「！」で終わる文には「。」をつけない)
        val comment = (comments + "今日もおつかれさまでした、${p.masterName}！")
            .joinToString("") { if (it.last() in "。♪！？") it else "$it。" }
        return Summary("リリから今日のまとめ", kcalLine, moneyLine, comment)
    }

    /** 23時のお知らせを予約し直す */
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(c)
        am.cancel(pi)
        if (!Prefs(c).careCalorie && !Prefs(c).careMoney) return
        var at = LocalDateTime.now().withHour(HOUR).withMinute(0).withSecond(0).withNano(0)
        if (!at.isAfter(LocalDateTime.now())) at = at.plusDays(1)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    private fun pending(c: Context) = PendingIntent.getBroadcast(c, 60, Intent(c, DaySummaryReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** 23時になった: 通知を出して、会話に残し、リリが見えていれば吹き出しでも */
    fun fire(c: Context) {
        schedule(c) // 次の日の分
        // スマホが眠っていてお知らせが0時をすぎて届いた時は、その前の日(書くはずだった日)の日記にする
        val now = LocalDateTime.now()
        val day = if (now.hour < 4) now.toLocalDate().minusDays(1) else now.toLocalDate()
        // (前は 0時すぎに届いた時に、まちがった日付で「書いた」と残っていたので、別の名前で覚える)
        if (sp(c).getString("sent_day", "") == day.toString()) return
        sp(c).edit().putString("sent_day", day.toString()).apply()
        val s = build(c, day)
        val late = day != now.toLocalDate()
        // 今日のまとめは、リリの日記として届ける
        val page = runCatching { Diary.page(c, day, useSaved = false).also { Diary.save(c, it) } }.getOrNull()
        val diary = page?.text ?: s.text
        // 会話には、日記を1つの長い文で貼らずに、短い吹き出しに分けて話しかける
        val at = System.currentTimeMillis()
        chatLines(page?.lines.orEmpty().ifEmpty { diary.split(Regex("(?<=[。！？♪])")) }, late = late).forEachIndexed { i, l -> ChatStore(c).add(ChatMessage(false, l, at + i)) }
        CareLog.add(c, "今日の日記を書きました")
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "リリの今日のまとめ", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 61, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching {
            nm.notify(60, Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (late) "リリが昨日の日記を書きました" else "リリが今日の日記を書きました").setContentText(diary)
                .setStyle(Notification.BigTextStyle().bigText(diary))
                .setContentIntent(open).setAutoCancel(true).build())
        }
        OverlayService.say(if (late) "昨日の日記、書いておきました♪" else "今日の日記、書いておきました♪ おやすみ前に読んでくださいね")
    }

    /**
     * 日記を会話で伝える時の吹き出し(説明文にしない)。
     * 「書きました」→ 気になったこと2つまで → しめのひと言。ほかは日記を見てもらう
     */
    fun chatLines(lines: List<String>, late: Boolean = false): List<String> {
        val head = if (late) "昨日の日記、書きました♪" else "今日の日記、書きました♪"
        val ls = lines.map { it.replace(Regex("（[0-9,]+kcal）"), "").trim() }.filter { it.isNotEmpty() }
            .map { if (it.last() in "。！？♪…") it else "$it。" }
        if (ls.isEmpty()) return listOf(head)
        if (ls.size == 1) return listOf(head, ls[0])
        val body = ls.dropLast(1)
        return buildList {
            add(head)
            // 心配なことを先に(寝不足・食べすぎなど)。ほめることはそのあと
            val worry = Regex("心配|ぬき|食べすぎ|少なめ|こえ|まだ|元気がない")
            addAll(body.sortedBy { if (worry.containsMatchIn(it)) 0 else 1 }.take(2))
            if (body.size > 2) add("ほかのことは日記に書いておきました！")
            add(ls.last())
        }
    }

    private fun sp(c: Context) = c.getSharedPreferences("mochi_day_summary", Context.MODE_PRIVATE)

    /** 今日の日記をもう書いたか(23時を過ぎた。お知らせがおくれて0時すぎに届いても、それは前の日の日記) */
    fun written(c: Context, now: LocalDateTime = LocalDateTime.now()): Boolean =
        now.hour >= HOUR

    /** ホームにまとめを出す時間か(23時台だけ。0時を過ぎたら消す) */
    fun showing(now: LocalDateTime = LocalDateTime.now()) = now.hour == HOUR
}

class DaySummaryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = DaySummary.fire(context)
}
