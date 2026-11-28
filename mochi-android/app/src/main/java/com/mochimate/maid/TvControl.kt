package com.mochimate.maid

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.net.URL
import kotlin.concurrent.thread

/**
 * 同じ Wi-Fi のテレビを探して動かす(SwitchBot なし)。
 * YouTube が入っているテレビは「DIAL」という仕組みで見つけられて、YouTube を開くことができる。
 * 多くのテレビは「UPnP」という仕組みで音量・消音も変えられる。
 * どれも家の Wi-Fi の中だけのやりとりで、インターネットには出ない。
 */
object TvControl {
    private val main by lazy { Handler(Looper.getMainLooper()) }

    data class Tv(
        val host: String,
        val name: String,
        val maker: String,
        val model: String,
        val location: String,
        /** DIAL(YouTube を開く)の入口。なければ null */
        val appUrl: String?,
        /** UPnP の音量操作の入口。なければ null */
        val renderingControl: String?,
    ) {
        val label get() = listOf(name, maker, model).filter { it.isNotBlank() }.distinct().joinToString(" / ")
    }

    // ---------- 選んだテレビ(スマホの中だけ) ----------
    private fun sp(c: Context) = c.getSharedPreferences("mochi_tv", Context.MODE_PRIVATE)
    fun saved(c: Context): Tv? {
        val s = sp(c)
        val loc = s.getString("location", null) ?: return null
        return Tv(s.getString("host", "")!!, s.getString("name", "")!!, s.getString("maker", "")!!, s.getString("model", "")!!,
            loc, s.getString("app", null), s.getString("rc", null))
    }
    fun save(c: Context, t: Tv?) {
        val e = sp(c).edit().clear()
        if (t != null) e.putString("host", t.host).putString("name", t.name).putString("maker", t.maker).putString("model", t.model)
            .putString("location", t.location).putString("app", t.appUrl).putString("rc", t.renderingControl)
        e.apply()
    }

    // ---------- さがす ----------
    private val TARGETS = listOf(
        "urn:dial-multiscreen-org:service:dial:1",
        "urn:schemas-upnp-org:device:MediaRenderer:1",
    )

    /** 4秒ほど Wi-Fi の中にたずねて、見つかったテレビを返す */
    fun discover(c: Context, done: (List<Tv>) -> Unit) {
        val wifi = c.applicationContext.getSystemService(WifiManager::class.java)
        thread {
            val lock = wifi?.createMulticastLock("mochi-tv")?.apply { setReferenceCounted(false); acquire() }
            val locations = LinkedHashSet<String>()
            runCatching {
                MulticastSocket().use { sock ->
                    sock.soTimeout = 800
                    val group = InetAddress.getByName("239.255.255.250")
                    repeat(2) {
                        for (st in TARGETS) {
                            val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"
                            val b = msg.toByteArray()
                            sock.send(DatagramPacket(b, b.size, group, 1900))
                        }
                    }
                    val end = System.currentTimeMillis() + 4000
                    val buf = ByteArray(4096)
                    while (System.currentTimeMillis() < end) {
                        val pk = DatagramPacket(buf, buf.size)
                        try { sock.receive(pk) } catch (e: SocketTimeoutException) { continue }
                        val text = String(pk.data, 0, pk.length)
                        header(text, "LOCATION")?.let { locations += it }
                    }
                }
            }
            lock?.release()
            val tvs = locations.mapNotNull { runCatching { describe(it) }.getOrNull() }
                .groupBy { it.host }
                .map { (_, same) ->
                    // 同じテレビが2回見つかったら、できることを合わせる
                    same.reduce { a, b -> a.copy(appUrl = a.appUrl ?: b.appUrl, renderingControl = a.renderingControl ?: b.renderingControl,
                        name = a.name.ifBlank { b.name }, maker = a.maker.ifBlank { b.maker }, model = a.model.ifBlank { b.model }) }
                }
            main.post { done(tvs) }
        }
    }

    private fun header(resp: String, name: String): String? =
        resp.lineSequence().firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim()

    private fun tag(xml: String, t: String) = Regex("<(?:\\w+:)?$t>([^<]*)</(?:\\w+:)?$t>").find(xml)?.groupValues?.get(1)?.trim() ?: ""

    /** 機器の説明(XML)を読んで、名前・メーカー・できることを調べる */
    private fun describe(location: String): Tv {
        val conn = URL(location).openConnection() as HttpURLConnection
        conn.connectTimeout = 3000; conn.readTimeout = 3000
        val xml = conn.inputStream.bufferedReader().use { it.readText() }
        val appUrl = conn.getHeaderField("Application-URL")
        conn.disconnect()
        val base = URL(location)
        val rc = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            .map { it.groupValues[1] }
            .firstOrNull { tag(it, "serviceType").contains("RenderingControl") }
            ?.let { URL(base, tag(it, "controlURL")).toString() }
        return Tv(base.host, unescape(tag(xml, "friendlyName")), unescape(tag(xml, "manufacturer")), unescape(tag(xml, "modelName")),
            location, appUrl?.trimEnd('/'), rc)
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")

    // ---------- 動かす ----------

    /** テレビで YouTube を開く(DIAL)。テレビが寝ていると起きることもある */
    fun openYouTube(c: Context, done: (Result<Unit>) -> Unit) {
        val tv = saved(c) ?: return done(Result.failure(IllegalStateException("テレビがまだ選ばれていません")))
        val url = tv.appUrl ?: return done(Result.failure(IllegalStateException("このテレビは YouTube を開く操作に対応していないみたいです")))
        thread {
            val r = runCatching {
                val conn = URL("$url/YouTube").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 4000; conn.readTimeout = 6000
                conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                conn.outputStream.use { it.write(ByteArray(0)) }
                val code = conn.responseCode
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("テレビが受けつけませんでした（$code）")
            }
            main.post { done(r) }
        }
    }

    private fun soap(url: String, action: String, args: String): String {
        val type = "urn:schemas-upnp-org:service:RenderingControl:1"
        val body = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$type"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"""
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 4000; conn.readTimeout = 4000
        conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
        conn.setRequestProperty("SOAPACTION", "\"$type#$action\"")
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("テレビが受けつけませんでした（$code）")
        return text
    }

    /** 音量を step だけ上げ下げする(UPnP) */
    fun volume(c: Context, step: Int, done: (Result<Int>) -> Unit) {
        val rc = saved(c)?.renderingControl ?: return done(Result.failure(IllegalStateException("このテレビは音量の操作に対応していないみたいです")))
        thread {
            val r = runCatching {
                val now = tag(soap(rc, "GetVolume", "<Channel>Master</Channel>"), "CurrentVolume").toInt()
                val v = (now + step).coerceIn(0, 100)
                soap(rc, "SetVolume", "<Channel>Master</Channel><DesiredVolume>$v</DesiredVolume>")
                v
            }
            main.post { done(r) }
        }
    }

    fun mute(c: Context, on: Boolean, done: (Result<Unit>) -> Unit) {
        val rc = saved(c)?.renderingControl ?: return done(Result.failure(IllegalStateException("このテレビは消音の操作に対応していないみたいです")))
        thread {
            val r = runCatching { soap(rc, "SetMute", "<Channel>Master</Channel><DesiredMute>${if (on) 1 else 0}</DesiredMute>"); Unit }
            main.post { done(r) }
        }
    }
}
