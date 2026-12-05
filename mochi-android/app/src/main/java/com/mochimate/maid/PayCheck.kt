package com.mochimate.maid

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import java.time.LocalDate

/**
 * 支払いアプリ(PayPayなど)を使い終わったあと、家計簿に何もついていなければ
 * 「払ったり送ったりしました？」と聞く。送金は通知が来ないことが多いので、その取りこぼし対策。
 * 「使用状況へのアクセス」が許可されている時だけ動く。
 */
object PayCheck {

    /** アプリが前に出た(resumed=true)・下がった(false) */
    data class Ev(val pkg: String, val resumed: Boolean, val time: Long)

    /** 使っていた時間(はじめ・おわり) */
    data class Session(val pkg: String, val start: Long, val end: Long)

    private const val GAP = 10_000L          // これより短い中断は、同じ使い方とみなす
    private const val MIN_USE = 15_000L      // これより短いのは、残高を見ただけなどとみなす
    private const val WAIT_MIN = 20_000L     // 閉じてからこのくらい待って聞く(通知が来るかもしれないので)
    private const val WAIT_MAX = 5 * 60_000L // これより前のは、もう聞かない
    private const val PER_DAY = 3

    /** 最後に使い終わった支払いアプリの使い方。まだ使っている最中なら null */
    fun lastSession(events: List<Ev>, apps: Set<String>): Session? {
        var best: Session? = null
        for (pkg in apps) {
            var start: Long? = null
            var end: Long? = null
            for (e in events.filter { it.pkg == pkg }.sortedBy { it.time }) {
                if (e.resumed) {
                    if (start == null || (end != null && e.time - end > GAP)) start = e.time
                    end = null
                } else if (start != null) {
                    end = e.time
                }
            }
            if (start == null || end == null) continue
            val s = Session(pkg, start, end)
            if (best == null || s.end > best.end) best = s
        }
        return best
    }

    /** 今聞くべきか(時間の条件だけ) */
    fun shouldAsk(s: Session, now: Long, handledUntil: Long): Boolean =
        s.end > handledUntil && s.end - s.start >= MIN_USE && now - s.end in WAIT_MIN..WAIT_MAX

    fun tick(c: Context) {
        val prefs = Prefs(c)
        if (!prefs.askAfterPay) return
        val apps = prefs.paymentApps
        if (apps.isEmpty() || !ScreenTime.granted(c)) return
        val now = System.currentTimeMillis()
        val events = read(c, now - 15 * 60_000L, now, apps)
        val s = lastSession(events, apps) ?: return
        val sp = c.getSharedPreferences("mochi_paycheck", Context.MODE_PRIVATE)
        if (!shouldAsk(s, now, sp.getLong("handled", 0L))) return
        sp.edit().putLong("handled", s.end).apply()

        // そのあいだに家計簿へ何かついていれば(通知で自動・自分で入力)、聞かない
        val label = ScreenTime.label(c, s.pkg)
        val recorded = MoneyStore(c).monthEntries(s.end).any { it.time in (s.start - 60_000L)..(now) }
        if (recorded) return

        val today = LocalDate.now().toString()
        val count = if (sp.getString("day", "") == today) sp.getInt("count", 0) else 0
        if (count >= PER_DAY) return
        if (!TalkDirector.mayTalk(c, "pay_check", TalkDirector.Pri.HIGH)) return

        val shown = OverlayService.showCard(
            CardSpec(
                icon = runCatching { c.packageManager.getApplicationIcon(s.pkg) }.getOrNull(),
                appLabel = label,
                header = "${label}、使ってましたね。お金を払ったり、だれかに送ったりしました？",
                title = "家計簿につけておきましょうか？",
                body = null,
                actions = TalkDirector.track(c, "pay_check", listOf(
                    "家計簿につける" to {
                        c.startActivity(Intent(c, QuickMoneyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    "なにもしてない" to { OverlayService.say("はーい、わかりました！") },
                )),
                timeoutMs = 30_000,
            ),
        )
        if (shown) {
            sp.edit().putString("day", today).putInt("count", count + 1).apply()
            TalkDirector.spoke(c, "pay_check", TalkDirector.Pri.HIGH, waitReply = true)
        }
    }

    private fun read(c: Context, from: Long, to: Long, apps: Set<String>): List<Ev> {
        val usm = c.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val out = ArrayList<Ev>()
        val ev = usm.queryEvents(from, to)
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.packageName !in apps) continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> out += Ev(e.packageName, true, e.timeStamp)
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> out += Ev(e.packageName, false, e.timeStamp)
            }
        }
        return out
    }
}
