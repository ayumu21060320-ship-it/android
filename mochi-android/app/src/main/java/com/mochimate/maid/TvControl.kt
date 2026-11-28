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
        val deviceType: String = "",
    ) {
        /** テレビっぽいか(ルーターやプリンターをのぞく) */
        val looksLikeTv get() = appUrl != null || renderingControl != null || deviceType.contains("MediaRenderer") ||
            Regex("TV|テレビ|BRAVIA|AQUOS|REGZA|VIERA|Bravia|Aquos|Regza|Viera|webOS|Tizen|Android", RegexOption.IGNORE_CASE).containsMatchIn("$name $model $maker")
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

    /** 最後にさがした時の記録(見つからない時の原因さがし用) */
    var lastLog: String = ""
        private set

    /** 家の Wi-Fi(と、そのつなぎ口の名前) */
    private fun wifiNetwork(c: Context): Pair<android.net.Network, android.net.LinkProperties>? {
        val cm = c.getSystemService(android.net.ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            return n to lp
        }
        return null
    }

    /**
     * Wi-Fi の中のテレビをさがす。2つの方法でたずねる:
     * ・SSDP(YouTube を映す仕組み DIAL と、UPnP)
     * ・mDNS(Chromecast 内蔵・Google TV・Android TV・AirPlay 対応のテレビ)
     */
    fun discover(c: Context, done: (List<Tv>) -> Unit) {
        val app = c.applicationContext
        val wifi = app.getSystemService(WifiManager::class.java)
        thread {
            val log = StringBuilder()
            val net = wifiNetwork(app)
            if (net == null) {
                lastLog = "Wi-Fi につながっていないみたいです"
                main.post { done(emptyList()) }
                return@thread
            }
            val (network, lp) = net
            val myIp = lp.linkAddresses.firstOrNull { it.address is java.net.Inet4Address }?.address?.hostAddress
            log.append("スマホ: ").append(myIp ?: "?").append(" (").append(lp.interfaceName).append(")\n")
            val lock = wifi?.createMulticastLock("mochi-tv")?.apply { setReferenceCounted(false); acquire() }
            val found = LinkedHashMap<String, Tv>()
            fun merge(t: Tv) = synchronized(found) {
                val old = found[t.host]
                found[t.host] = if (old == null) t else old.copy(
                    appUrl = old.appUrl ?: t.appUrl, renderingControl = old.renderingControl ?: t.renderingControl,
                    name = old.name.ifBlank { t.name }, maker = old.maker.ifBlank { t.maker }, model = old.model.ifBlank { t.model },
                    location = old.location.ifBlank { t.location },
                )
            }
            // mDNS は裏で同時に
            val nsdThread = thread { runCatching { nsd(app) { merge(it) } }.onFailure { log.append("mDNS: エラー ${it.message}\n") } }
            // SSDP
            val locations = runCatching { ssdp(network, lp.interfaceName, InetAddress.getByName("239.255.255.250"), 4000) }
                .onFailure { log.append("SSDP: エラー ${it.message}\n") }.getOrDefault(emptySet())
            var others = 0
            for (loc in locations) {
                val t = runCatching { describe(network, loc) }.getOrNull() ?: continue
                if (t.looksLikeTv) merge(t) else others++
            }
            nsdThread.join(7000)
            lock?.release()
            log.append("SSDPの返事: ${locations.size}件（テレビ以外 ${others}件）\n")
            log.append("見つかったテレビ: ${found.size}台")
            lastLog = log.toString()
            val list = synchronized(found) { found.values.toList() }
            main.post { done(list) }
        }
    }

    /** IP アドレスを直接たずねる(ルーターが「みんなへの呼びかけ」を止めている時用) */
    fun probe(c: Context, ip: String, done: (Tv?) -> Unit) {
        val app = c.applicationContext
        thread {
            val net = wifiNetwork(app)
            var tv: Tv? = null
            val log = StringBuilder("たずね先: $ip\n")
            if (net != null) {
                val (network, lp) = net
                val locs = runCatching { ssdp(network, lp.interfaceName, InetAddress.getByName(ip), 2500) }
                    .onFailure { log.append("SSDP: エラー ${it.message}\n") }.getOrDefault(emptySet())
                log.append("SSDPの返事: ${locs.size}件\n")
                for (l in locs) runCatching { describe(network, l) }.getOrNull()?.let { t ->
                    tv = tv?.let { o -> o.copy(appUrl = o.appUrl ?: t.appUrl, renderingControl = o.renderingControl ?: t.renderingControl) } ?: t
                }
                // Chromecast 内蔵のテレビ
                if (tv == null) runCatching { describe(network, "http://$ip:8008/ssdp/device-desc.xml") }.getOrNull()?.let {
                    tv = it.copy(appUrl = it.appUrl ?: "http://$ip:8008/apps"); log.append("Chromecast: あり\n")
                }
            }
            lastLog = log.append(if (tv == null) "返事がありませんでした" else "見つかりました").toString()
            main.post { done(tv) }
        }
    }

    private fun ssdp(network: android.net.Network, ifName: String?, target: InetAddress, waitMs: Long): Set<String> {
        val locations = LinkedHashSet<String>()
        MulticastSocket().use { sock ->
            network.bindSocket(sock)
            ifName?.let { n -> runCatching { sock.networkInterface = java.net.NetworkInterface.getByName(n) } }
            sock.timeToLive = 4
            sock.soTimeout = 700
            val sts = TARGETS + listOf("upnp:rootdevice", "ssdp:all")
            repeat(2) {
                for (st in sts) {
                    val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"
                    val b = msg.toByteArray()
                    sock.send(DatagramPacket(b, b.size, target, 1900))
                }
                Thread.sleep(150)
            }
            val end = System.currentTimeMillis() + waitMs
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < end) {
                val pk = DatagramPacket(buf, buf.size)
                try { sock.receive(pk) } catch (e: SocketTimeoutException) { continue }
                header(String(pk.data, 0, pk.length), "LOCATION")?.let { locations += it }
            }
        }
        return locations
    }

    /** mDNS で Chromecast 内蔵・Google TV・AirPlay のテレビをさがす */
    private fun nsd(c: Context, onFound: (Tv) -> Unit) {
        val nsd = c.getSystemService(android.net.nsd.NsdManager::class.java) ?: return
        val types = listOf("_googlecast._tcp.", "_androidtvremote2._tcp.", "_airplay._tcp.")
        val pending = java.util.concurrent.LinkedBlockingQueue<android.net.nsd.NsdServiceInfo>()
        val listeners = types.map { type ->
            object : android.net.nsd.NsdManager.DiscoveryListener {
                override fun onServiceFound(info: android.net.nsd.NsdServiceInfo) { pending += info }
                override fun onServiceLost(info: android.net.nsd.NsdServiceInfo) {}
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onStartDiscoveryFailed(t: String, e: Int) {}
                override fun onStopDiscoveryFailed(t: String, e: Int) {}
            }.also { runCatching { nsd.discoverServices(type, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, it) } }
        }
        val end = System.currentTimeMillis() + 5000
        val seen = HashSet<String>()
        while (System.currentTimeMillis() < end) {
            val info = pending.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
            if (!seen.add(info.serviceType + info.serviceName)) continue
            // 1つずつ調べる(同時に調べると失敗するスマホがある)
            val latch = java.util.concurrent.CountDownLatch(1)
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : android.net.nsd.NsdManager.ResolveListener {
                override fun onResolveFailed(i: android.net.nsd.NsdServiceInfo, e: Int) { latch.countDown() }
                override fun onServiceResolved(i: android.net.nsd.NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val host = i.host?.hostAddress
                    if (host != null && i.host is java.net.Inet4Address) {
                        val attr = i.attributes
                        fun a(k: String) = attr[k]?.let { String(it) } ?: ""
                        val cast = i.serviceType.contains("googlecast")
                        onFound(Tv(host, a("fn").ifBlank { i.serviceName }, if (cast) "Chromecast 内蔵" else "", a("md").ifBlank { a("model") },
                            "", if (cast) "http://$host:8008/apps" else null, null))
                    }
                    latch.countDown()
                }
            })
            latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
        }
        listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
    }

    private fun header(resp: String, name: String): String? =
        resp.lineSequence().firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim()

    private fun tag(xml: String, t: String) = Regex("<(?:\\w+:)?$t>([^<]*)</(?:\\w+:)?$t>").find(xml)?.groupValues?.get(1)?.trim() ?: ""

    /** 機器の説明(XML)を読んで、名前・メーカー・できることを調べる */
    private fun describe(network: android.net.Network?, location: String): Tv {
        val conn = (network?.openConnection(URL(location)) ?: URL(location).openConnection()) as HttpURLConnection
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
            location, appUrl?.trimEnd('/'), rc, tag(xml, "deviceType"))
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")

    // ---------- 動かす ----------

    /** テレビで YouTube を開く(DIAL)。テレビが寝ていると起きることもある */
    fun openYouTube(c: Context, done: (Result<Unit>) -> Unit) = launchYouTube(c, null, done)

    /** テレビで YouTube の動画を再生する(videoId は「dQw4w9WgXcQ」のような 11 文字) */
    fun playVideo(c: Context, videoId: String, done: (Result<Unit>) -> Unit) = launchYouTube(c, videoId, done)

    /** URL や共有された文から YouTube の動画 ID を取り出す */
    fun videoIdFrom(text: String): String? {
        val pats = listOf(
            Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
            Regex("[?&]v=([A-Za-z0-9_-]{11})"),
            Regex("youtube\\.com/(?:shorts|live|embed)/([A-Za-z0-9_-]{11})"),
        )
        return pats.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }
    }

    private fun launchYouTube(c: Context, videoId: String?, done: (Result<Unit>) -> Unit) {
        val tv = saved(c) ?: return done(Result.failure(IllegalStateException("テレビがまだ選ばれていません")))
        val app = c.applicationContext
        thread {
            val r = runCatching {
                // 入口がまだわからなければ、テレビに直接たずね直す(見つけた時とちがう窓口に DIAL があることがある)
                val url = tv.appUrl ?: findDial(app, tv)?.also { save(app, (saved(app) ?: tv).copy(appUrl = it)) }
                    ?: throw IllegalStateException("このテレビは YouTube を開く操作に対応していないみたいです")
                // テレビによって「どこから来たか(Origin)」や中身の決まりがちがうので、順にためす
                val net = wifiNetwork(app)?.first
                val target = URL("${url.trimEnd('/')}/YouTube")
                val v = videoId ?: ""
                val tries = listOf(
                    null to if (v.isEmpty()) "" else "v=$v&t=0",
                    "package:com.google.android.youtube" to if (v.isEmpty()) "" else "v=$v&t=0",
                    "https://www.youtube.com" to if (v.isEmpty()) "" else "v=$v&t=0",
                    null to "v=$v&t=0",
                    "package:com.google.android.youtube" to "pairingCode=&v=$v&t=0",
                    "https://www.youtube.com" to "pairingCode=&v=$v&t=0",
                )
                val log = StringBuilder("YouTube を開く: $target\n")
                var ok = false
                // 前に通ったやり方を最初にためす
                val best = sp(app).getInt("yt_try", -1)
                val order = if (best in tries.indices) listOf(best) + tries.indices.filter { it != best } else tries.indices.toList()
                for (idx in order) {
                    val (origin, body) = tries[idx]
                    val code = runCatching {
                        val conn = (net?.openConnection(target) ?: target.openConnection()) as HttpURLConnection
                        conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 4000; conn.readTimeout = 8000
                        conn.setRequestProperty("Content-Type", "text/plain; charset=\"utf-8\"")
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) MochiMaid DIAL")
                        origin?.let { conn.setRequestProperty("Origin", it) }
                        conn.outputStream.use { it.write(body.toByteArray()) }
                        conn.responseCode.also { conn.disconnect() }
                    }.getOrElse { -1 }
                    log.append("  Origin=${origin ?: "なし"} 中身=${body.ifEmpty { "なし" }} → $code\n")
                    if (code in 200..299) { ok = true; sp(app).edit().putInt("yt_try", idx).apply(); break }
                }
                lastLog = log.toString()
                if (!ok) throw IllegalStateException("テレビが受けつけませんでした（くわしくは下の記録）")
            }
            main.post { done(r) }
        }
    }

    /** テレビの IP に DIAL の窓口をたずねる。よくある場所も順にためす */
    private fun findDial(c: Context, tv: Tv): String? {
        val net = wifiNetwork(c)?.first
        // 1) DIAL を名指しで、テレビに直接たずねる
        val locs = runCatching {
            MulticastSocket().use { sock ->
                net?.bindSocket(sock)
                sock.soTimeout = 700
                // テレビに直接 + みんなに呼びかけ(直接だと返事をしないテレビがある)。返事はそのテレビからのものだけ使う
                val sts = listOf("urn:dial-multiscreen-org:service:dial:1", "ssdp:all", "upnp:rootdevice")
                repeat(2) {
                    for (st in sts) {
                        val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n".toByteArray()
                        sock.send(DatagramPacket(msg, msg.size, InetAddress.getByName(tv.host), 1900))
                        sock.send(DatagramPacket(msg, msg.size, InetAddress.getByName("239.255.255.250"), 1900))
                    }
                }
                val out = LinkedHashSet<String>()
                val end = System.currentTimeMillis() + 3500
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < end) {
                    val pk = DatagramPacket(buf, buf.size)
                    try { sock.receive(pk) } catch (e: SocketTimeoutException) { continue }
                    if (pk.address?.hostAddress != tv.host) continue
                    header(String(pk.data, 0, pk.length), "LOCATION")?.let { out += it }
                }
                out
            }
        }.getOrDefault(emptySet()) + tv.location
        val log = StringBuilder("YouTube の入口さがし: ${tv.host}\n窓口: ${locs.filter { it.isNotBlank() }.joinToString("\n") { "  $it" }}\n")
        var rc: String? = null
        for (l in locs) {
            if (l.isBlank()) continue
            val res = runCatching {
                val conn = (net?.openConnection(URL(l)) ?: URL(l).openConnection()) as HttpURLConnection
                conn.connectTimeout = 3000; conn.readTimeout = 4000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) MochiMaid DIAL")
                val code = conn.responseCode
                val body = runCatching { (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } }.getOrNull() ?: ""
                val appHdr = conn.getHeaderField("Application-URL") ?: conn.getHeaderField("application-url")
                conn.disconnect()
                Triple(code, appHdr, body)
            }
            res.onFailure { log.append("  $l → エラー ${it.javaClass.simpleName} ${it.message}\n") }
            val (code, appHdr, body) = res.getOrNull() ?: continue
            log.append("  $l → $code" + (appHdr?.let { " Application-URL=$it" } ?: "") + "\n")
            if (rc == null) rc = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(body)
                .map { it.groupValues[1] }.firstOrNull { tag(it, "serviceType").contains("RenderingControl") }
                ?.let { URL(URL(l), tag(it, "controlURL")).toString() }
            if (!appHdr.isNullOrBlank()) {
                if (rc != null) save(c, tv.copy(renderingControl = rc))
                lastLog = log.append("入口: $appHdr").toString(); return appHdr.trimEnd('/')
            }
        }
        if (rc != null && tv.renderingControl == null) { save(c, tv.copy(renderingControl = rc)); log.append("音量の窓口も見つけました\n") }
        // 2) 窓口と同じ番号(ポート)の /apps や、メーカーごとによくある場所
        val ports = locs.mapNotNull { runCatching { URL(it).port.takeIf { p -> p > 0 } }.getOrNull() }.distinct()
        val candidates = ports.flatMap { listOf("http://${tv.host}:$it/apps", "http://${tv.host}:$it/dial/apps", "http://${tv.host}:$it/ws/apps") } +
            listOf("http://${tv.host}:8008/apps", "http://${tv.host}:8080/ws/apps", "http://${tv.host}:56789/apps", "http://${tv.host}:36866/apps", "http://${tv.host}:56790/apps")
        for (u in candidates.distinct()) {
            val code = runCatching {
                val conn = (net?.openConnection(URL("$u/YouTube")) ?: URL("$u/YouTube").openConnection()) as HttpURLConnection
                conn.connectTimeout = 1500; conn.readTimeout = 2000
                conn.responseCode.also { conn.disconnect() }
            }.getOrNull()
            log.append("  $u/YouTube → ${code ?: "×"}\n")
            if (code != null && code in 200..299) { lastLog = log.append("入口: $u").toString(); return u }
        }
        lastLog = log.append("入口が見つかりませんでした").toString()
        return null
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
