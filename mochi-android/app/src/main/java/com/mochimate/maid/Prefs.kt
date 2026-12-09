package com.mochimate.maid

import android.content.Context

/** アプリの設定(呼び方・お世話の種類・もちもちの位置)をスマホに保存する。 */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("mochi_prefs", Context.MODE_PRIVATE)

    var masterName: String
        get() = sp.getString("master_name", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_NAME
        set(value) = sp.edit().putString("master_name", value.trim()).apply()

    var careWeather: Boolean
        get() = sp.getBoolean("care_weather", true)
        set(value) = sp.edit().putBoolean("care_weather", value).apply()

    var careCalorie: Boolean
        get() = sp.getBoolean("care_calorie", false)
        set(value) = sp.edit().putBoolean("care_calorie", value).apply()

    /** 体重のお世話(ホームに体重のカード、メイドさんが体重の話をする) */
    var careWeight: Boolean
        get() = sp.getBoolean("care_weight", true)
        set(value) = sp.edit().putBoolean("care_weight", value).apply()

    /** きょうの調子のお世話(朝に調子を聞く、ホームにカード) */
    var careCondition: Boolean
        get() = sp.getBoolean("care_condition", true)
        set(value) = sp.edit().putBoolean("care_condition", value).apply()

    /** 最後に朝の調子を聞いた日(yyyy-MM-dd) */
    var lastConditionAsk: String?
        get() = sp.getString("condition_ask", null)
        set(value) = sp.edit().putString("condition_ask", value).apply()

    /** ゴミの日のお世話 */
    var careGarbage: Boolean
        get() = sp.getBoolean("care_garbage", true)
        set(value) = sp.edit().putBoolean("care_garbage", value).apply()

    /** 集中タイマー(ホームにカード) */
    var careFocus: Boolean
        get() = sp.getBoolean("care_focus", true)
        set(value) = sp.edit().putBoolean("care_focus", value).apply()

    /** 予定 */
    var careSchedule: Boolean
        get() = sp.getBoolean("care_schedule", true)
        set(value) = sp.edit().putBoolean("care_schedule", value).apply()

    /** スマホの使いすぎチェック */
    var careScreenTime: Boolean
        get() = sp.getBoolean("care_screen", true)
        set(value) = sp.edit().putBoolean("care_screen", value).apply()

    /** 生活リズム(朝のあいさつ・寝る時間の声かけ・ホームの円グラフ) */
    var careRoutine: Boolean
        get() = sp.getBoolean("care_routine", true)
        set(value) = sp.edit().putBoolean("care_routine", value).apply()

    var careMoney: Boolean
        get() = sp.getBoolean("care_money", false)
        set(value) = sp.edit().putBoolean("care_money", value).apply()

    /** 通知を教えてもらうアプリ(パッケージ名) */
    var announceApps: Set<String>
        get() = sp.getStringSet("announce_apps", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("announce_apps", v).apply()

    /** 通知の本文まで読み上げるか(オフなら「誰から」だけ) */
    /** LINE・メールなどのメッセージを、だれから・中身まで伝える(自分でオンにした時だけ) */
    var messagePreview: Boolean
        get() = sp.getBoolean("msg_preview", false)
        set(v) = sp.edit().putBoolean("msg_preview", v).apply()

    /** 長いメッセージは AI で要約する(Claude の時だけ。中身は保存しない) */
    var messageSummary: Boolean
        get() = sp.getBoolean("msg_summary", false)
        set(v) = sp.edit().putBoolean("msg_summary", v).apply()

    var announceBody: Boolean
        get() = sp.getBoolean("announce_body", false)
        set(v) = sp.edit().putBoolean("announce_body", v).apply()

    /** 支払い通知を家計簿に自動記録するアプリ */
    var paymentApps: Set<String>
        get() = sp.getStringSet("payment_apps", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("payment_apps", v).apply()

    /** 支払いアプリを使ったあと「払った？送った？」と聞いてもらう */
    var askAfterPay: Boolean
        get() = sp.getBoolean("ask_after_pay", true)
        set(v) = sp.edit().putBoolean("ask_after_pay", v).apply()

    /** メイドさんが知らせたら、元のアプリの通知は通知バーから消すか */
    var takeOver: Boolean
        get() = sp.getBoolean("take_over", true)
        set(v) = sp.edit().putBoolean("take_over", v).apply()

    /** お知らせを、吹き出しではなく画面の上のカードで出すか */
    var cardAtTop: Boolean
        get() = sp.getBoolean("card_at_top", false)
        set(v) = sp.edit().putBoolean("card_at_top", v).apply()

    /** 電池が少なくなったら教えてもらうか */
    var batteryTalk: Boolean
        get() = sp.getBoolean("battery_talk", true)
        set(v) = sp.edit().putBoolean("battery_talk", v).apply()

    // ---------- おうち ----------

    /** おかえり・いってらっしゃいを使うか */
    var homeEnabled: Boolean
        get() = sp.getBoolean("home_enabled", false)
        set(v) = sp.edit().putBoolean("home_enabled", v).apply()

    val homeLat: Double? get() = sp.getString("home_lat", null)?.toDoubleOrNull()
    val homeLon: Double? get() = sp.getString("home_lon", null)?.toDoubleOrNull()

    fun setHome(lat: Double, lon: Double) {
        sp.edit().putString("home_lat", lat.toString()).putString("home_lon", lon.toString()).apply()
    }

    /** おうちとみなす範囲(メートル) */
    var homeRadius: Int
        get() = sp.getInt("home_radius", 150)
        set(v) = sp.edit().putInt("home_radius", v).apply()

    /** 出かける時に「いってらっしゃい」も言うか */
    var homeSayGoodbye: Boolean
        get() = sp.getBoolean("home_goodbye", true)
        set(v) = sp.edit().putBoolean("home_goodbye", v).apply()

    var lastHomeEntered: Boolean
        get() = sp.getBoolean("home_last_in", true)
        set(v) = sp.edit().putBoolean("home_last_in", v).apply()

    /** 家の Wi-Fi の名前(未設定なら null) */
    var homeWifi: String?
        get() = sp.getString("home_wifi", null)
        set(v) = sp.edit().putString("home_wifi", v).apply()

    var lastHomeSource: String
        get() = sp.getString("home_last_src", "gps")!!
        set(v) = sp.edit().putString("home_last_src", v).apply()

    var lastHomeEventAt: Long
        get() = sp.getLong("home_last_at", 0L)
        set(v) = sp.edit().putLong("home_last_at", v).apply()

    /** 最後に夜のごはんのふり返りをした日(yyyy-MM-dd) */
    var lastDietReview: String?
        get() = sp.getString("diet_review", null)
        set(v) = sp.edit().putString("diet_review", v).apply()

    /** 歩数センサーの前回の値(スマホを起動してからの合計) */
    var stepsSensorLast: Float
        get() = sp.getFloat("steps_sensor_last", -1f)
        set(value) = sp.edit().putFloat("steps_sensor_last", value).apply()

    var stepsToday: Long
        get() = sp.getLong("steps_today", 0L)
        set(value) = sp.edit().putLong("steps_today", value).apply()

    var stepsDate: String?
        get() = sp.getString("steps_date", null)
        set(value) = sp.edit().putString("steps_date", value).apply()

    /** 1日の歩数の目標 */
    var stepsGoal: Int
        get() = sp.getInt("steps_goal", 8000)
        set(value) = sp.edit().putInt("steps_goal", value).apply()

    /** 歩数のお世話(ホームのカード) */
    var careSteps: Boolean
        get() = sp.getBoolean("care_steps", true)
        set(value) = sp.edit().putBoolean("care_steps", value).apply()

    /** ホーム画面のメイドさんの大きさ(1.0 がふつう、0.6〜1.8) */
    var maidScale: Float
        get() = sp.getFloat("maid_scale", 1f).coerceIn(MIN_SCALE, MAX_SCALE)
        set(value) = sp.edit().putFloat("maid_scale", value.coerceIn(MIN_SCALE, MAX_SCALE)).apply()

    /** 3D を読み込み中に落ちた回数(2回で 3D をお休み) */
    var maid3dStrikes: Int
        get() = sp.getInt("maid_3d_strikes", 0)
        set(value) = sp.edit().putInt("maid_3d_strikes", value).apply()

    /** 3D を読み込み中(読み終わる前にアプリが落ちたら、次の起動で分かる) */
    var maid3dLoading: Boolean
        get() = sp.getBoolean("maid_3d_loading", false)
        set(value) = sp.edit().putBoolean("maid_3d_loading", value).commit().let { }

    /** ホーム画面のメイドさんが起動した時刻(短い間に何度も起動し直す=落ち続けている、を見分ける) */
    var overlayStarts: String
        get() = sp.getString("overlay_starts", "") ?: ""
        set(value) = sp.edit().putString("overlay_starts", value).commit().let { }

    /** 3D をやめた・作り直した理由の記録(新しい順に5件)。設定に小さく出す */
    var maid3dLog: String
        get() = sp.getString("maid_3d_log", "") ?: ""
        set(value) = sp.edit().putString("maid_3d_log", value).commit().let { }

    /** 3D が表示できなかった(このスマホでは 2D にしておく) */
    var maid3dFailed: Boolean
        get() = sp.getBoolean("maid_3d_failed", false)
        set(value) = sp.edit().putBoolean("maid_3d_failed", value).apply()

    /** しばらくさわらないと、呼び鈴を残して画面の外でお休みする */
    var autoAway: Boolean
        get() = sp.getBoolean("auto_away", true)
        set(value) = sp.edit().putBoolean("auto_away", value).apply()

    /** 何分さわらないとお休みするか */
    var awayMinutes: Int
        get() = sp.getInt("away_minutes", 10)
        set(value) = sp.edit().putInt("away_minutes", value).apply()

    /**
     * AI(お金がかかる)をどこで使うか。
     * 0 = 使わない(無料・決まった返事) / 1 = チャットだけ / 2 = ぜんぶ(ホーム画面の吹き出しも)
     */
    var aiMode: Int
        get() = sp.getInt("ai_mode", AI_CHAT)
        set(value) = sp.edit().putInt("ai_mode", value).apply()

    /** チャットで AI を使うか(キーがあって、モードが「使わない」でない) */
    val aiChat: Boolean get() = !aiKey.isNullOrBlank() && aiMode >= AI_CHAT

    /** ホーム画面の吹き出しも AI で言い直すか */
    val aiHomeTalk: Boolean get() = !aiKey.isNullOrBlank() && aiMode >= AI_ALL

    /** リリから話しかける(話題をふる・あなたのことを聞いて覚える) */
    var liliTalk: Boolean
        get() = sp.getBoolean("lili_talk", true)
        set(value) = sp.edit().putBoolean("lili_talk", value).apply()

    /** メイドさんがしゃべるか */
    var voiceEnabled: Boolean
        get() = sp.getBoolean("voice_on", true)
        set(value) = sp.edit().putBoolean("voice_on", value).apply()

    /** イヤホンをしている時だけしゃべる */
    var voiceOnlyHeadphones: Boolean
        get() = sp.getBoolean("voice_phones", false)
        set(value) = sp.edit().putBoolean("voice_phones", value).apply()

    /** ロック画面を見た時にもメイドさんが出てくるか */
    var lockScreenMaid: Boolean
        get() = sp.getBoolean("lock_maid", true)
        set(value) = sp.edit().putBoolean("lock_maid", value).apply()

    /** リリと話すための Anthropic の API キー(スマホの中だけに保存) */
    var anthropicKey: String?
        get() = sp.getString("anthropic_key", null)
        set(v) {
            val changed = v?.trim() != sp.getString("anthropic_key", null)
            val e = sp.edit().putString("anthropic_key", v?.trim())
            // キーを入れた時刻。それより前(AI なしの練習の返事)の会話は、AI に読ませない
            if (changed) e.putLong("anthropic_key_at", System.currentTimeMillis())
            e.apply()
        }

    val anthropicKeyAt: Long get() = sp.getLong("anthropic_key_at", 0L)

    /** しばらく話さない時のすね具合(Absence.NONE / LITTLE / LOT)。はじめは「すねない」(来にくくならないように) */
    var sulkLevel: Int
        get() = sp.getInt("sulk_level", Absence.NONE)
        set(v) = sp.edit().putInt("sulk_level", v).apply()

    /** どのAIで話すか: "claude" / "gemini" */
    var aiProvider: String
        get() = sp.getString("ai_provider", "claude") ?: "claude"
        set(v) = sp.edit().putString("ai_provider", v).apply()

    /** Gemini の API キー(スマホの中だけに保存) */
    var geminiKey: String?
        get() = sp.getString("gemini_key", null)
        set(v) {
            val changed = v?.trim() != sp.getString("gemini_key", null)
            val e = sp.edit().putString("gemini_key", v?.trim())
            if (changed) e.putLong("gemini_key_at", System.currentTimeMillis())
            e.apply()
        }

    val useGemini: Boolean get() = aiProvider == "gemini"
    /** いま使うAIのキー */
    val aiKey: String? get() = if (useGemini) geminiKey else anthropicKey
    val aiKeyAt: Long get() = if (useGemini) sp.getLong("gemini_key_at", 0L) else anthropicKeyAt

    /** ほかのアプリが全画面の時は隠れるか */
    var hideInFullscreen: Boolean
        get() = sp.getBoolean("hide_fullscreen", true)
        set(value) = sp.edit().putBoolean("hide_fullscreen", value).apply()

    /** であい(はじめての画面)をした日(エポック日)。-1 はまだ・わからない */
    var meetDay: Long
        get() = sp.getLong("meet_day", -1L)
        set(value) = sp.edit().putLong("meet_day", value).apply()

    /** 次にホームを開いた時に、ホームの案内をする */
    var homeTourPending: Boolean
        get() = sp.getBoolean("home_tour_pending", false)
        set(value) = sp.edit().putBoolean("home_tour_pending", value).apply()

    /** はじめての会話(お世話の提案)を済ませたか */
    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(value) = sp.edit().putBoolean("onboarded", value).apply()

    /** 勝手にふわふわ動き回るか */
    var driftEnabled: Boolean
        get() = sp.getBoolean("drift", true)
        set(value) = sp.edit().putBoolean("drift", value).apply()

    /** 天気を調べる街。未設定なら null。 */
    val cityName: String? get() = sp.getString("city_name", null)
    val cityLat: Double? get() = sp.getString("city_lat", null)?.toDoubleOrNull()
    val cityLon: Double? get() = sp.getString("city_lon", null)?.toDoubleOrNull()

    fun setCity(city: City) {
        sp.edit()
            .putString("city_name", city.name)
            .putString("city_lat", city.lat.toString())
            .putString("city_lon", city.lon.toString())
            .remove("weather_json")
            .apply()
    }

    /** 最後に取った天気(保存した時刻, JSON) */
    var weatherCache: Pair<Long, String>?
        get() {
            val json = sp.getString("weather_json", null) ?: return null
            return sp.getLong("weather_at", 0L) to json
        }
        set(value) {
            if (value == null) sp.edit().remove("weather_json").apply()
            else sp.edit().putLong("weather_at", value.first).putString("weather_json", value.second).apply()
        }

    /** ホーム画面上の位置。UNSET は「まだ決まっていない」(画面の端では負の値にもなる)。 */
    var overlayX: Int
        get() = sp.getInt("overlay_x", UNSET)
        set(value) = sp.edit().putInt("overlay_x", value).apply()

    var overlayY: Int
        get() = sp.getInt("overlay_y", UNSET)
        set(value) = sp.edit().putInt("overlay_y", value).apply()

    companion object {
        const val DEFAULT_NAME = "ご主人様"
        const val UNSET = Int.MIN_VALUE
        const val AI_OFF = 0
        const val AI_CHAT = 1
        const val AI_ALL = 2
        const val MIN_SCALE = 0.6f
        const val MAX_SCALE = 1.8f
    }
}
