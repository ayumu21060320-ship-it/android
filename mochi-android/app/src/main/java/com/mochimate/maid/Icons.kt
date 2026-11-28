package com.mochimate.maid

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * 見出しやボタンの頭についている絵文字(🔔 など)を、線のアイコン(Material Symbols)に置きかえる。
 * 画面ができたあとに decorate(ルートのView) を呼ぶと、中の文字をぜんぶ見て置きかえる。
 * アイコンの色は文字の色と同じになる。
 * (リリのセリフの中の絵文字はそのまま。行の頭の絵文字だけ)
 */
object Icons {
    private val MAP: Map<String, Int> = mapOf(
        "💰" to R.drawable.ic_ms_account_balance_wallet,
        "☀️" to R.drawable.ic_ms_sunny, "☀" to R.drawable.ic_ms_sunny,
        "✅" to R.drawable.ic_ms_task_alt,
        "🏠" to R.drawable.ic_ms_home,
        "🔔" to R.drawable.ic_ms_notifications,
        "🍙" to R.drawable.ic_ms_restaurant,
        "🗑️" to R.drawable.ic_ms_delete, "🗑" to R.drawable.ic_ms_delete,
        "⚖️" to R.drawable.ic_ms_monitor_weight, "⚖" to R.drawable.ic_ms_monitor_weight,
        "📅" to R.drawable.ic_ms_calendar_month,
        "⏱️" to R.drawable.ic_ms_timer, "⏱" to R.drawable.ic_ms_timer,
        "⚠️" to R.drawable.ic_ms_warning, "⚠" to R.drawable.ic_ms_warning,
        "📱" to R.drawable.ic_ms_mobile,
        "😊" to R.drawable.ic_ms_sentiment_satisfied,
        "🚪" to R.drawable.ic_ms_door_open,
        "💬" to R.drawable.ic_ms_chat,
        "🌙" to R.drawable.ic_ms_bedtime,
        "⚙️" to R.drawable.ic_ms_settings, "⚙" to R.drawable.ic_ms_settings,
        "📍" to R.drawable.ic_ms_location_on,
        "☂️" to R.drawable.ic_ms_umbrella, "☂" to R.drawable.ic_ms_umbrella,
        "🔕" to R.drawable.ic_ms_notifications_off,
        "📝" to R.drawable.ic_ms_edit_note,
        "📶" to R.drawable.ic_ms_wifi,
        "🕰️" to R.drawable.ic_ms_schedule, "🕰" to R.drawable.ic_ms_schedule,
        "🩺" to R.drawable.ic_ms_ecg_heart,
        "📏" to R.drawable.ic_ms_straighten,
        "🔍" to R.drawable.ic_ms_search,
        "⭐" to R.drawable.ic_ms_star,
        "🧹" to R.drawable.ic_ms_cleaning_services,
        "🎉" to R.drawable.ic_ms_celebration,
        "🔒" to R.drawable.ic_ms_lock,
        "🎈" to R.drawable.ic_ms_directions_walk,
        "📒" to R.drawable.ic_ms_menu_book,
        "🌅" to R.drawable.ic_ms_wb_twilight,
        "🍪" to R.drawable.ic_ms_cookie,
        "⏰" to R.drawable.ic_ms_alarm,
        "✏️" to R.drawable.ic_ms_edit, "✏" to R.drawable.ic_ms_edit,
        "🕘" to R.drawable.ic_ms_history,
        "🪟" to R.drawable.ic_ms_open_in_new,
        "🔋" to R.drawable.ic_ms_battery_alert,
        "📜" to R.drawable.ic_ms_receipt_long,
        "🔄" to R.drawable.ic_ms_refresh,
        "🎀" to R.drawable.ic_ms_volunteer_activism,
        "🎬" to R.drawable.ic_ms_fullscreen,
        "✨" to R.drawable.ic_ms_stars,
        "🔊" to R.drawable.ic_ms_volume_up,
        "🎧" to R.drawable.ic_ms_headphones,
        "🔗" to R.drawable.ic_ms_link,
        "👎" to R.drawable.ic_ms_thumb_down,
        "🛎️" to R.drawable.ic_ms_notifications_active, "🛎" to R.drawable.ic_ms_notifications_active,
        "📈" to R.drawable.ic_ms_bar_chart,
    )
    // 長いものから先に見る(「🗑️」を「🗑」より先に)
    private val KEYS = MAP.keys.sortedByDescending { it.length }

    private const val TAG = 0x6d6f6368 // "moch"

    fun iconFor(emoji: String): Int? = MAP[emoji]

    /** 文字の頭の絵文字を取り出す。(絵文字, 残りの文字, 改行で区切られていたか) */
    fun split(text: CharSequence): Triple<String, String, Boolean>? {
        val s = text.toString()
        val k = KEYS.firstOrNull { s.startsWith(it) } ?: return null
        var rest = s.substring(k.length).removePrefix("️")
        val newline = rest.startsWith("\n")
        rest = rest.trimStart(' ', '　', '\n')
        return Triple(k, rest, newline)
    }

    fun decorate(root: View) {
        if (root is ViewGroup) for (i in 0 until root.childCount) decorate(root.getChildAt(i))
        if (root is TextView) decorateText(root)
    }

    private fun decorateText(tv: TextView) {
        val done = tv.getTag(TAG) as? String
        val text = tv.text ?: return
        if (done != null) {
            if (text.toString() == done) {
                // 選ばれたタブなどで文字の色が変わった時も、アイコンを同じ色に
                tint(tv)
                return
            }
            // 文字が変わった(新しく絵文字つきで入れ直された、など)
            tv.setCompoundDrawablesRelative(null, null, null, null)
            tv.setTag(TAG, null)
        }
        val (emoji, rest, top) = split(text) ?: return
        val res = MAP[emoji] ?: return
        val d: Drawable = tv.context.getDrawable(res)?.mutate() ?: return
        val size = (tv.textSize * if (top) 1.7f else 1.2f).toInt()
        d.setBounds(0, 0, size, size)
        tv.text = rest
        tv.setTag(TAG, rest)
        tv.compoundDrawablePadding = (tv.textSize * 0.35f).toInt()
        if (top) tv.setCompoundDrawablesRelative(null, d, null, null)
        else tv.setCompoundDrawablesRelative(d, null, null, null)
        tint(tv)
    }

    private fun tint(tv: TextView) {
        val c = tv.currentTextColor
        for (d in tv.compoundDrawablesRelative) d?.setTint(c)
    }

    /** ずっと見張る: 画面の中身が変わるたびに置きかえる */
    fun watch(root: View) {
        decorate(root)
        root.viewTreeObserver.addOnGlobalLayoutListener { decorate(root) }
    }
}
