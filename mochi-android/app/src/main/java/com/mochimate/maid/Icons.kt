package com.mochimate.maid

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * 文字の頭の絵文字(☀️ 天気 など)を整理する。見やすさ優先:
 * - 見出し(太字)…項目ごとの色の丸に、塗りつぶしのアイコン(Material Symbols Rounded, Apache-2.0)
 * - 下のタブ(絵文字+改行)…塗りつぶしのアイコン(文字と同じ色)
 * - それ以外の文…絵文字を消して文字だけにする(小さいアイコンはごちゃつくので出さない)
 * リリのセリフの途中の絵文字はそのまま。
 */
object Icons {
    private val NAMES: Map<String, String> = mapOf(
        "👟" to "directions_walk",
        "🎙️" to "mic", "🎙" to "mic",
        "💰" to "account_balance_wallet",
        "☀️" to "sunny",
        "☀" to "sunny",
        "✅" to "task_alt",
        "🏠" to "home",
        "🔔" to "notifications",
        "🍙" to "restaurant",
        "🗑️" to "delete",
        "🗑" to "delete",
        "⚖️" to "monitor_weight",
        "⚖" to "monitor_weight",
        "📅" to "calendar_month",
        "⏱️" to "timer",
        "⏱" to "timer",
        "⚠️" to "warning",
        "⚠" to "warning",
        "📱" to "mobile",
        "😊" to "sentiment_satisfied",
        "🚪" to "door_open",
        "💬" to "chat",
        "🌙" to "bedtime",
        "⚙️" to "settings",
        "⚙" to "settings",
        "📍" to "location_on",
        "☂️" to "umbrella",
        "☂" to "umbrella",
        "🔕" to "notifications_off",
        "📝" to "edit_note",
        "📶" to "wifi",
        "🕰️" to "schedule",
        "🕰" to "schedule",
        "💡" to "lightbulb",
        "📊" to "bar_chart",
        "🩺" to "ecg_heart",
        "📏" to "straighten",
        "🔍" to "search",
        "⭐" to "star",
        "🧹" to "cleaning_services",
        "🎉" to "celebration",
        "🔒" to "lock",
        "🎈" to "directions_walk",
        "📒" to "menu_book",
        "🌅" to "wb_twilight",
        "🍪" to "cookie",
        "⏰" to "alarm",
        "✏️" to "edit",
        "✏" to "edit",
        "🕘" to "history",
        "🪟" to "open_in_new",
        "🔋" to "battery_alert",
        "📜" to "receipt_long",
        "🔄" to "refresh",
        "🎀" to "volunteer_activism",
        "🎬" to "fullscreen",
        "✨" to "stars",
        "🔊" to "volume_up",
        "🎧" to "headphones",
        "🔗" to "link",
        "👎" to "thumb_down",
        "🛎️" to "notifications_active",
        "🛎" to "notifications_active",
        "📈" to "bar_chart"
    )
    /** アイコン名 → (アイコンの色, 丸の色) */
    private val COLORS: Map<String, Pair<Int, Int>> = mapOf(
        "directions_walk" to (0xFF1E9C8C.toInt() to 0xFFD3F0EB.toInt()),
        "sunny" to (0xFFF08C2A.toInt() to 0xFFFFEBD3.toInt()),
        "restaurant" to (0xFFEF6C57.toInt() to 0xFFFDE2DC.toInt()),
        "monitor_weight" to (0xFF3F86D4.toInt() to 0xFFDCEAFA.toInt()),
        "sentiment_satisfied" to (0xFFE0A800.toInt() to 0xFFFFF2C7.toInt()),
        "account_balance_wallet" to (0xFF2E9E6A.toInt() to 0xFFD9F2E5.toInt()),
        "calendar_month" to (0xFF22978F.toInt() to 0xFFD5F1EE.toInt()),
        "task_alt" to (0xFF7D61D1.toInt() to 0xFFEAE3FA.toInt()),
        "delete" to (0xFF5B8F63.toInt() to 0xFFE0EFE2.toInt()),
        "timer" to (0xFFE35F80.toInt() to 0xFFFBDDE5.toInt()),
        "mobile" to (0xFF4F70B0.toInt() to 0xFFE0E7F5.toInt()),
        "schedule" to (0xFF2F4A7A.toInt() to 0xFFDDE3EF.toInt()),
        "edit_note" to (0xFFE35F80.toInt() to 0xFFFBDDE5.toInt()),
        "notifications" to (0xFFE35F80.toInt() to 0xFFFBDDE5.toInt()),
        "settings" to (0xFF6E6375.toInt() to 0xFFECE8EE.toInt()),
        "link" to (0xFF4F70B0.toInt() to 0xFFE0E7F5.toInt()),
        "search" to (0xFF6E6375.toInt() to 0xFFECE8EE.toInt()),
        "volunteer_activism" to (0xFFE35F80.toInt() to 0xFFFBDDE5.toInt()),
        "home" to (0xFFE35F80.toInt() to 0xFFFBDDE5.toInt()),
        "ecg_heart" to (0xFFEF6C57.toInt() to 0xFFFDE2DC.toInt())
    )
    private val DEFAULT = 0xFFE35F80.toInt() to 0xFFFBDDE5.toInt()
    private val KEYS = NAMES.keys.sortedByDescending { it.length }
    private const val TAG = 0x6d6f6368

    /** 文字の頭の絵文字を取り出す。(絵文字, 残りの文字, 改行で区切られていたか) */
    fun split(text: CharSequence): Triple<String, String, Boolean>? {
        val s = text.toString()
        val k = KEYS.firstOrNull { s.startsWith(it) } ?: return null
        var rest = s.substring(k.length).removePrefix("\uFE0F")
        val newline = rest.startsWith("\n")
        rest = rest.trimStart(' ', '\u3000', '\n')
        return Triple(k, rest, newline)
    }

    private fun icon(tv: TextView, name: String): Drawable? {
        val c = tv.context
        val id = c.resources.getIdentifier("ic_ms_${name}_fill", "drawable", c.packageName)
            .takeIf { it != 0 } ?: c.resources.getIdentifier("ic_ms_$name", "drawable", c.packageName)
        return if (id == 0) null else c.getDrawable(id)?.mutate()
    }

    fun decorate(root: View) {
        if (root is ViewGroup) for (i in 0 until root.childCount) decorate(root.getChildAt(i))
        if (root is TextView) decorateText(root)
    }

    private fun isBold(tv: TextView) = tv.paint.isFakeBoldText || tv.typeface?.isBold == true

    private fun decorateText(tv: TextView) {
        val done = tv.getTag(TAG) as? String
        val text = tv.text ?: return
        if (done != null) {
            if (text.toString() == done) { tintNav(tv); return }
            tv.setCompoundDrawablesRelative(null, null, null, null)
            tv.setTag(TAG, null)
        }
        val (emoji, rest, top) = split(text) ?: return
        val name = NAMES[emoji] ?: return
        // 絵文字だけの印(✓の列の見出しなど)や、説明の中で絵文字を使い分けている文はそのまま
        if (rest.isBlank()) return
        if (!top && !isBold(tv) && KEYS.any { rest.contains(it) }) return
        tv.text = rest
        tv.setTag(TAG, rest)
        when {
            top -> {
                val d = icon(tv, name) ?: return
                val size = (tv.textSize * 1.9f).toInt()
                d.setBounds(0, 0, size, size)
                tv.compoundDrawablePadding = (tv.textSize * 0.15f).toInt()
                tv.setCompoundDrawablesRelative(null, d, null, null)
                tintNav(tv)
            }
            isBold(tv) -> {
                val d = icon(tv, name) ?: return
                val (fg, bg) = COLORS[name] ?: DEFAULT
                d.setTint(fg)
                val size = (tv.textSize * 1.75f).toInt()
                val circle = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
                val pad = (size * 0.2f).toInt()
                val layered = LayerDrawable(arrayOf(circle, InsetDrawable(d, pad)))
                layered.setBounds(0, 0, size, size)
                tv.compoundDrawablePadding = (tv.textSize * 0.45f).toInt()
                tv.setCompoundDrawablesRelative(layered, null, null, null)
            }
            else -> Unit // 絵文字を消すだけ
        }
    }

    private fun tintNav(tv: TextView) {
        val top = tv.compoundDrawablesRelative[1] ?: return
        top.setTint(tv.currentTextColor)
    }

    /** ずっと見張る: 画面の中身が変わるたびに整理する */
    fun watch(root: View) {
        decorate(root)
        root.viewTreeObserver.addOnGlobalLayoutListener { decorate(root) }
    }
}
