package com.mochimate.maid

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/**
 * おうちの家電(SwitchBot)。メイドさんがエアコンや照明をつけたり消したりする。
 * SwitchBot の公式の仕組み(API v1.1)を使う。トークンとシークレットはこのスマホの中だけに保存する。
 * https://github.com/OpenWonderLabs/SwitchBotAPI
 */
object SmartHome {
    private const val BASE = "https://api.switch-bot.com/v1.1"
    private val main by lazy { Handler(Looper.getMainLooper()) }

    data class Device(val id: String, val name: String, val type: String, val infrared: Boolean) {
        val isAircon get() = type == "Air Conditioner"
        val isLight get() = type == "Light" || type.contains("Light") || type.contains("Bulb")
    }

    // ---------- 設定(スマホの中だけ) ----------
    private fun sp(c: Context) = c.getSharedPreferences("mochi_smarthome", Context.MODE_PRIVATE)
    fun token(c: Context) = sp(c).getString("token", "") ?: ""
    fun secret(c: Context) = sp(c).getString("secret", "") ?: ""
    fun setKeys(c: Context, token: String, secret: String) = sp(c).edit().putString("token", token.trim()).putString("secret", secret.trim()).apply()
    fun linked(c: Context) = token(c).isNotEmpty() && secret(c).isNotEmpty()
    fun forget(c: Context) = sp(c).edit().clear().apply()

    /** 役わり: "aircon" / "light" → 家電の ID と名前 */
    fun role(c: Context, role: String): Pair<String, String>? {
        val id = sp(c).getString("role_$role", null) ?: return null
        return id to (sp(c).getString("role_${role}_name", "") ?: "")
    }
    fun setRole(c: Context, role: String, d: Device?) {
        val e = sp(c).edit()
        if (d == null) e.remove("role_$role").remove("role_${role}_name") else e.putString("role_$role", d.id).putString("role_${role}_name", d.name)
        e.apply()
    }

    /** 自動でやること */
    fun autoOffOnLeave(c: Context) = sp(c).getBoolean("auto_off_leave", true)
    fun setAutoOffOnLeave(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto_off_leave", v).apply()
    fun autoOnOnArrive(c: Context) = sp(c).getBoolean("auto_on_arrive", false)
    fun setAutoOnOnArrive(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto_on_arrive", v).apply()

    // ---------- 通信 ----------

    /** SwitchBot の決まり: HMAC-SHA256(secret, token + t + nonce) を base64 にして大文字に */
    fun sign(token: String, secret: String, t: String, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val raw = mac.doFinal((token + t + nonce).toByteArray(Charsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(raw).uppercase()
    }

    private fun call(c: Context, method: String, path: String, body: JSONObject? = null): JSONObject {
        val token = token(c)
        val secret = secret(c)
        val t = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString()
        val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Authorization", token)
            setRequestProperty("sign", sign(token, secret, t, nonce))
            setRequestProperty("t", t)
            setRequestProperty("nonce", nonce)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf8")
            }
        }
        try {
            body?.let { b -> conn.outputStream.use { it.write(b.toString().toByteArray(Charsets.UTF_8)) } }
            val code = conn.responseCode
            if (code == 401) throw IllegalStateException("トークンかシークレットがちがうみたいです")
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
            val json = JSONObject(text)
            val status = json.optInt("statusCode")
            if (status != 100) throw IllegalStateException(errorText(status, json.optString("message")))
            return json
        } finally {
            conn.disconnect()
        }
    }

    private fun errorText(status: Int, msg: String) = when (status) {
        151, 160 -> "この家電はその操作ができないみたいです"
        152 -> "家電が見つかりませんでした"
        161 -> "家電がオフラインです"
        171 -> "ハブがオフラインです（電源やWi-Fiを確かめてください）"
        else -> "うまくいきませんでした（$status $msg）"
    }

    /** 家電の一覧(赤外線リモコンに登録したものも) */
    fun devices(c: Context, done: (Result<List<Device>>) -> Unit) {
        val app = c.applicationContext
        thread {
            val r = runCatching {
                val body = call(app, "GET", "/devices").getJSONObject("body")
                val list = ArrayList<Device>()
                body.optJSONArray("deviceList")?.let { a ->
                    for (i in 0 until a.length()) a.getJSONObject(i).let { list += Device(it.getString("deviceId"), it.optString("deviceName"), it.optString("deviceType"), false) }
                }
                body.optJSONArray("infraredRemoteList")?.let { a ->
                    for (i in 0 until a.length()) a.getJSONObject(i).let { list += Device(it.getString("deviceId"), it.optString("deviceName"), it.optString("remoteType"), true) }
                }
                list.toList()
            }
            main.post { done(r) }
        }
    }

    /** コマンドを送る(turnOn / turnOff / setAll など) */
    fun send(c: Context, deviceId: String, command: String, parameter: String = "default", done: (Result<Unit>) -> Unit = {}) {
        val app = c.applicationContext
        thread {
            val r = runCatching {
                call(app, "POST", "/devices/$deviceId/commands",
                    JSONObject().put("command", command).put("parameter", parameter).put("commandType", "command"))
                Unit
            }
            main.post { done(r) }
        }
    }

    // ---------- エアコン ----------
    enum class AcMode(val code: Int, val label: String) { AUTO(1, "自動"), COOL(2, "冷房"), DRY(3, "除湿"), FAN(4, "送風"), HEAT(5, "暖房") }

    /** 赤外線エアコン: 温度・モード・風量(1=自動)・電源 をまとめて送る */
    fun aircon(c: Context, on: Boolean, mode: AcMode = AcMode.AUTO, temp: Int = 26, done: (Result<Unit>) -> Unit = {}) {
        val (id, _) = role(c, "aircon") ?: return done(Result.failure(IllegalStateException("エアコンがまだ選ばれていません")))
        if (!on) send(c, id, "turnOff", done = done)
        else send(c, id, "setAll", "$temp,${mode.code},1,on", done)
    }

    /** 今の気温から、ちょうどいいモードと温度を選ぶ */
    fun comfortFor(c: Context): Pair<AcMode, Int>? {
        val w = WeatherRepository.cachedToday(Prefs(c)) ?: return null
        return when {
            w.max >= 27 -> AcMode.COOL to 26
            w.max <= 14 -> AcMode.HEAT to 22
            else -> null // ちょうどいい日はつけない
        }
    }

    fun light(c: Context, on: Boolean, done: (Result<Unit>) -> Unit = {}) {
        val (id, _) = role(c, "light") ?: return done(Result.failure(IllegalStateException("照明がまだ選ばれていません")))
        send(c, id, if (on) "turnOn" else "turnOff", done = done)
    }

    // ---------- 生活リズム・場所に合わせて、言われる前に動かす ----------
    private fun flag(c: Context, k: String, def: Boolean) = sp(c).getBoolean(k, def)
    private fun setFlag(c: Context, k: String, v: Boolean) = sp(c).edit().putBoolean(k, v).apply()
    /** 家の 1.5km 手前まで来たらエアコンをつける(暑い日・寒い日だけ) */
    fun acOnNear(c: Context) = flag(c, "ac_near", true)
    fun setAcOnNear(c: Context, v: Boolean) = setFlag(c, "ac_near", v)
    /** 暗い時間(17時〜6時)に帰ったら照明をつける */
    fun lightOnDarkArrive(c: Context) = flag(c, "light_arrive", true)
    fun setLightOnDarkArrive(c: Context, v: Boolean) = setFlag(c, "light_arrive", v)
    /** いつも起きる時間に照明をつける */
    fun lightOnWake(c: Context) = flag(c, "light_wake", false)
    fun setLightOnWake(c: Context, v: Boolean) = setFlag(c, "light_wake", v)
    /** 寝落ちしたら(いつも寝る時間から30分すぎて画面が消えていたら)照明を消す */
    fun lightOffAsleep(c: Context) = flag(c, "light_sleep", true)
    fun setLightOffAsleep(c: Context, v: Boolean) = setFlag(c, "light_sleep", v)

    private fun doneToday(c: Context, k: String) = sp(c).getString("done_$k", "") == java.time.LocalDate.now().toString()
    private fun markDone(c: Context, k: String) = sp(c).edit().putString("done_$k", java.time.LocalDate.now().toString()).apply()

    /** 家の近く(1.5km)まで帰ってきた */
    fun onNear(c: Context) {
        if (!linked(c) || !acOnNear(c) || role(c, "aircon") == null) return
        if (Prefs(c).lastHomeEntered) return // もう家にいる(GPS のぶれ)
        val (mode, temp) = comfortFor(c) ?: return
        aircon(c, true, mode, temp) { r ->
            if (r.isSuccess) { markDone(c, "ac_arrive"); OverlayService.say("もうすぐおうちですね！お部屋を${mode.label}${temp}℃にしておきますね♪") }
        }
    }

    /** 10分ごとに(ホーム画面のメイドさんから)。いつもの時間に合わせて照明を動かす */
    fun routineTick(c: Context, screenOn: Boolean) {
        if (!linked(c) || role(c, "light") == null) return
        val p = Prefs(c)
        val atHome = !p.homeEnabled || p.lastHomeEntered
        if (!atHome) return
        val now = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        val r = Routine.today(c)
        r.wake?.let { w ->
            if (lightOnWake(c) && !doneToday(c, "wake") && now - w in 0..20) {
                markDone(c, "wake")
                light(c, true) { res -> if (res.isSuccess) OverlayService.say("おはようございます、${p.masterName}！電気つけますね。") }
            }
        }
        r.sleep?.let { s ->
            val since = (now - s + 1440) % 1440
            if (lightOffAsleep(c) && !screenOn && since in 30..240 && !doneToday(c, "sleep")) {
                markDone(c, "sleep")
                light(c, false)
            }
        }
    }

    // ---------- 家を出た・帰った時(HomeGeofence から) ----------
    fun onHome(c: Context, entered: Boolean) {
        if (!linked(c)) return
        val name = Prefs(c).masterName
        val hour = java.time.LocalTime.now().hour
        if (entered && lightOnDarkArrive(c) && role(c, "light") != null && (hour >= 17 || hour < 6)) {
            light(c, true)
        }
        if (!entered && autoOffOnLeave(c) && role(c, "aircon") != null) {
            aircon(c, false) { r -> if (r.isSuccess) OverlayService.say("${name}がお出かけしたので、エアコンを消しておきました！") }
        }
        if (entered && autoOnOnArrive(c) && role(c, "aircon") != null && !doneToday(c, "ac_arrive")) {
            val (mode, temp) = comfortFor(c) ?: return
            aircon(c, true, mode, temp) { r -> if (r.isSuccess) OverlayService.say("おかえりなさい！エアコン、${mode.label}${temp}℃でつけておきました。") }
        }
    }
}
