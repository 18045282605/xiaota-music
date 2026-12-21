package com.aurora06.source

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.test.Test

/**
 * 真实联网诊断（默认跳过，只有设置环境变量 LIVE_SOURCE_PROBE=1 才跑）：
 * 逐个音源验证「能搜到、能取流、能播」并打印失败细节，不吞异常。
 */
class LiveSourceProbeTest {

    /** 沙箱里 curl 走 HTTP_PROXY，而线上客户端是直连（Proxy.NO_PROXY）；探针在沙箱里显式带上代理。 */
    private fun probeClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        val proxyUrl = System.getenv("HTTPS_PROXY") ?: System.getenv("https_proxy") ?: System.getenv("HTTP_PROXY")
        if (!proxyUrl.isNullOrBlank()) {
            val uri = java.net.URI(proxyUrl)
            builder.proxy(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress(uri.host, uri.port)))
        }
        return builder.build()
    }

    @Test
    fun probeAllSources() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val kit = SourceKit(MemorySessionStore(), probeClient())
        runBlocking {
            for (source in Source.online) {
                println("===== ${source.name} / ${source.label} =====")
                val t0 = System.currentTimeMillis()
                val tracks = try {
                    kit.search(source, "海阔天空 Beyond", 3).also {
                        println("search OK ${it.size} in ${System.currentTimeMillis() - t0}ms")
                        it.take(2).forEach { tr ->
                            println("  -> ${tr.title} / ${tr.artistText} dur=${tr.durationMs} id=${tr.id} media=${tr.mediaId} extra=${tr.extra}")
                        }
                    }
                } catch (e: Throwable) {
                    println("search FAIL ${diagError(e)} detail=${(e as? SourceException)?.detail}")
                    emptyList()
                }
                val first = tracks.firstOrNull() ?: continue
                for (q in listOf(AudioQuality.EXHIGH, AudioQuality.STANDARD, AudioQuality.LOSSLESS)) {
                    val t1 = System.currentTimeMillis()
                    try {
                        val s = kit.resolve(first, q)
                        val pr = probeStream(kit.clientForProbe(), s.url, refererFor(source))
                        println("resolve[$q] OK in ${System.currentTimeMillis() - t1}ms quality=${s.quality} trial=${s.trial} bitrate=${s.bitrate} len=${s.contentLength} note=${s.note}")
                        println("  url=${s.url.take(140)}")
                        println("  playback probe: ${pr.summary()} hex=${pr.headHex}")
                    } catch (e: Throwable) {
                        println("resolve[$q] FAIL in ${System.currentTimeMillis() - t1}ms ${diagError(e)} detail=${(e as? SourceException)?.detail} http=${(e as? SourceException)?.httpCode}")
                    }
                }
            }
        }
    }

    @Test
    fun probeFallbackPolicy() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val kit = SourceKit(MemorySessionStore(), probeClient())
        runBlocking {
            // 用酷狗 VIP 曲「晴天」当主源：主源免登取流应失败，随后在 2 秒预算内跨源兜底成功
            val kg = runCatching { kit.search(Source.KUGOU, "晴天 周杰伦", 1).first() }.getOrNull()
            if (kg != null) {
                val t0 = System.currentTimeMillis()
                val r = runCatching { kit.play(kg, AudioQuality.EXHIGH) }
                val cost = System.currentTimeMillis() - t0
                r.onSuccess { p ->
                    println("FALLBACK OK cost=${cost}ms original=${p.original.source}/${p.original.title} -> ${p.track.source}/${p.track.title} quality=${p.stream.quality} usedFallback=${p.usedFallback}")
                    p.notes.forEach { println("  note: $it") }
                    val pr = probeStream(probeClient(), p.stream.url, referer = refererFor(p.track.source))
                    println("  fallback stream probe: ${pr.summary()}")
                }.onFailure { e ->
                    println("FALLBACK FAIL cost=${cost}ms ${diagError(e)} detail=${(e as? SourceException)?.detail?.take(300)}")
                }
            }
        }
    }

    /**
     * QQ 原生扫码协议探针（沙箱真实联网，默认跳过）：createQr 拿到 PNG + qrsig，poll 返回 Waiting(66)；
     * 不模拟真实扫码确认，完整换票链路由单测假网关覆盖、真机扫码待验。
     */
    @Test
    fun probeQqPtlogin() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val client = QqPtloginClient(OkHttpPtloginTransport(probeClient()))
        runBlocking {
            val t0 = System.currentTimeMillis()
            val created = runCatching { client.createQr() }
            val ticket = created.getOrNull()
            println(
                "QQPT show ok=${created.isSuccess} ms=${System.currentTimeMillis() - t0} " +
                    "png=${ticket?.pngBytes?.size} qrsig=${ticket?.qrsig?.take(8)}… err=${created.exceptionOrNull()?.message}",
            )
            if (ticket != null) {
                repeat(2) { i ->
                    val t1 = System.currentTimeMillis()
                    val polled = runCatching { client.poll(ticket.qrsig) }
                    println(
                        "QQPT poll#${i + 1} ms=${System.currentTimeMillis() - t1} " +
                            "state=${polled.getOrNull()} err=${polled.exceptionOrNull()?.message}",
                    )
                }
            }
            println("QQPT diag:\n" + client.diagnostics().joinToString("\n") { it.line() })
        }
    }

    /**
     * 千千音乐（太合）游客链路探针（沙箱真实联网，默认跳过）：
     * 搜索 → 逐条取流（VIP 应归类 VIP_REQUIRED）→ 免费曲 Range 206 复核 → 歌词 LRC。
     */
    @Test
    fun probeTaiheGuest() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val client = probeClient()
        val taihe = TaiheSource(client)
        runBlocking {
            val t0 = System.currentTimeMillis()
            val searched = runCatching { taihe.search("晴天 周杰伦", 6) }
            val list = searched.getOrNull().orEmpty()
            println("TH search ok=${searched.isSuccess} ms=${System.currentTimeMillis() - t0} count=${list.size} err=${searched.exceptionOrNull()?.message}")
            list.forEach { t ->
                println("TH track id=${t.id} title=${t.title} artists=${t.artistText} dur=${t.durationMs}ms album=${t.album} cover=${t.coverUrl?.take(60)}")
            }
            var playable: Track? = null
            for (t in list.take(5)) {
                val r = runCatching { taihe.resolve(t, AudioQuality.STANDARD) }
                val s = r.getOrNull()
                val e = r.exceptionOrNull()
                if (s != null) {
                    if (playable == null) playable = t
                    println("TH resolve OK id=${t.id} title=${t.title} quality=${s.quality} bitrate=${s.bitrate} len=${s.contentLength} ct=${s.contentType} url=${s.url.take(90)} note=${s.note}")
                } else {
                    val se = e as? SourceException
                    println("TH resolve FAIL id=${t.id} title=${t.title} reason=${se?.reason} http=${se?.httpCode} msg=${e?.message} detail=${se?.detail?.take(160)}")
                }
            }
            // 明确验证 VIP 曲目归类
            val vipTrack = Track(
                source = Source.TAIHE,
                id = "T10065400429",
                title = "等晴天",
                artists = listOf("周杰伦"),
                extra = mapOf("th.tsid" to "T10065400429"),
            )
            val vip = runCatching { taihe.resolve(vipTrack, AudioQuality.STANDARD) }
            val vipEx = vip.exceptionOrNull() as? SourceException
            println("TH vip T10065400429 ok=${vip.isSuccess} reason=${vipEx?.reason} msg=${vip.exceptionOrNull()?.message}")

            playable?.let { t ->
                val stream = taihe.resolve(t, AudioQuality.STANDARD)
                listOf("0-1023", "500000-501023").forEach { range ->
                    val req = Request.Builder().url(stream.url)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                        .header("Referer", "https://music.taihe.com/")
                        .header("Range", "bytes=$range")
                        .get().build()
                    client.newCall(req).execute().use { res ->
                        val bytes = res.body?.bytes() ?: ByteArray(0)
                        println("TH range=$range http=${res.code} ct=${res.header("Content-Type")} cr=${res.header("Content-Range")} len=${bytes.size} head=${bytes.take(4).joinToString("") { "%02x".format(it) }}")
                    }
                }
                val ly = runCatching { taihe.lyrics(t) }
                val lrc = ly.getOrNull()?.lrc
                println("TH lyrics ok=${ly.isSuccess} len=${lrc?.length ?: 0} head=${lrc?.take(80)?.replace("\n", " | ")} err=${ly.exceptionOrNull()?.message}")
            }
            // 未命中 TSID：验证 NOT_FOUND 归类
            val bad = runCatching {
                taihe.resolve(Track(source = Source.TAIHE, id = "T99999999999999", title = "bad", artists = listOf("?"), extra = mapOf("th.tsid" to "T99999999999999")), AudioQuality.STANDARD)
            }
            val badEx = bad.exceptionOrNull() as? SourceException
            println("TH badTSID ok=${bad.isSuccess} reason=${badEx?.reason} msg=${bad.exceptionOrNull()?.message}")

            // 经 SourceKit 统一入口复核（搜索 -> resolve -> play）
            val kit = SourceKit(MemorySessionStore(), client)
            val ks = runCatching { kit.search(Source.TAIHE, "晴天 周杰伦", 3) }
            val kt = ks.getOrNull()?.firstOrNull { it.id == "T10065639572" }
            val kr = if (kt != null) runCatching { kit.resolve(kt, AudioQuality.STANDARD) } else null
            val kp = if (kt != null) runCatching { kit.play(kt, AudioQuality.STANDARD) } else null
            println("TH KIT search=${ks.getOrNull()?.size} ids=${ks.getOrNull()?.map { it.id }} resolveOk=${kr?.isSuccess} quality=${kr?.getOrNull()?.quality} playOk=${kp?.isSuccess} played=${kp?.getOrNull()?.track?.id} err=${ks.exceptionOrNull()?.message ?: kr?.exceptionOrNull()?.message ?: kp?.exceptionOrNull()?.message}")
        }
    }

    /**
     * 设置页扫码登录链路探针：只验证「套件能否真实申请到二维码 key + 首次轮询返回 Waiting」，
     * 不模拟扫码确认（真机扫码无法在无设备环境验证）。
     */
    @Test
    fun probeQrLoginCreateAndPoll() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val kit = SourceKit(MemorySessionStore(), probeClient())
        runBlocking {
            for (source in listOf(Source.NETEASE, Source.KUGOU)) {
                val t0 = System.currentTimeMillis()
                val created = runCatching {
                    when (source) {
                        Source.NETEASE -> kit.netease.createQrLogin()
                        Source.KUGOU -> kit.kugou.createQrLogin()
                        else -> error("unsupported")
                    }
                }
                val key = created.getOrNull()
                println(
                    "QRPROBE [$source] create ok=${created.isSuccess} ms=${System.currentTimeMillis() - t0} " +
                        "key=${key?.key?.take(10)} content=${key?.content?.take(90)} len=${key?.content?.length} " +
                        "err=${created.exceptionOrNull()?.message}",
                )
                if (key != null) {
                    val t1 = System.currentTimeMillis()
                    val polled = runCatching {
                        when (source) {
                            Source.NETEASE -> kit.netease.checkQrLogin(key.key)
                            Source.KUGOU -> kit.kugou.checkQrLogin(key.key)
                            else -> error("unsupported")
                        }
                    }
                    println(
                        "QRPROBE [$source] poll1 ms=${System.currentTimeMillis() - t1} " +
                            "state=${polled.getOrNull()} err=${polled.exceptionOrNull()?.message}",
                    )
                }
            }
        }
    }

    /**
     * 酷狗概念版（com.kugou.android.lite，platform=lite）游客态链路核实：
     *  - 身份：appid=3116 / clientver=11440，签名盐 = 概念版 lite 盐；
     *  - 搜索：/v2/search/song 额外带 clientver=201；
     *  - 取流：/v5/url（pid=411、page_id=967177915、version=11430、ppage_id 概念版）。
     * 只记录真实返回，不吞异常；用于确认「无账号是否能稳定取流」。
     */
    @Test
    fun probeKugouLiteGuest() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val client = probeClient()
        val salt = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"
        val appid = "3116"
        val mid = md5Hex("kglite-probe-mid")
        val dfid = "kgliteprobedfid000000000"
        val clienttime = (System.currentTimeMillis() / 1000).toString()
        fun sign(p: Map<String, String>): String =
            md5Hex(salt + p.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } + salt)
        fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
        fun getText(url: String, params: Map<String, String>, headers: Map<String, String>): Pair<Int, String> {
            val full = url + "?" + params.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
            val b = Request.Builder().url(full).header("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
            headers.forEach { (k, v) -> b.header(k, v) }
            client.newCall(b.build()).execute().use { res -> return res.code to (res.body?.string().orEmpty()) }
        }
        runBlocking {
            val commonHeaders = mapOf(
                "dfid" to dfid, "mid" to mid, "clienttime" to clienttime,
                "kg-rc" to "1", "kg-thash" to "5d816a0", "kg-rec" to "1", "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
            )
            val sp = mutableMapOf(
                "dfid" to dfid, "mid" to mid, "uuid" to "-", "appid" to appid, "clientver" to "201",
                "clienttime" to clienttime, "keyword" to "海阔天空 Beyond", "page" to "1", "pagesize" to "5",
                "platform" to "AndroidFilter", "iscorrection" to "1", "privilegefilter" to "0",
                "area_code" to "1", "dopicfull" to "1",
            )
            sp["signature"] = sign(sp)
            val (sc, sbody) = getText("https://gateway.kugou.com/v2/search/song", sp, commonHeaders + ("x-router" to "complexsearch.kugou.com"))
            val so = runCatching { SourceJson.parseToJsonElement(sbody).obj() }.getOrNull()
            val rows = so?.obj("data")?.arr("lists").orEmpty().filterIsInstance<kotlinx.serialization.json.JsonObject>()
            println("KGLITE search http=$sc status=${so?.str("status")} errcode=${so?.str("errcode")} total=${so?.obj("data")?.str("total")} rows=${rows.size}")
            rows.take(5).forEach { r ->
                println("  row: ${r.str("SongName")} / ${r.str("SingerName")} hash=${r.str("FileHash")} privilege=${r.str("Privilege")} payType=${r.str("PayType")} failProcess=${r.str("FailProcess")} mixSongId=${r.str("MixSongID")}")
            }
            // 分别尝试 VIP 与免费曲，确认游客 /v5/url 的实际返回
            listOf(0 to "first(VIP)", 1 to "second(free/live)").forEach { (idx, tag) ->
                val r = rows.getOrNull(idx) ?: return@forEach
                val hash = r.str("FileHash").orEmpty().lowercase()
                for (q in listOf("128", "320", "flac")) {
                    val p = mutableMapOf(
                        "dfid" to dfid, "mid" to mid, "uuid" to "-", "appid" to appid, "clientver" to "11430",
                        "clienttime" to clienttime, "album_id" to (r.str("AlbumID").orEmpty().ifBlank { "0" }),
                        "area_code" to "1", "hash" to hash, "ssa_flag" to "is_fromtrack", "version" to "11430",
                        "page_id" to "967177915", "quality" to q, "album_audio_id" to (r.str("MixSongID").orEmpty().ifBlank { "0" }),
                        "behavior" to "play", "pid" to "411", "cmd" to "26", "pidversion" to "3001",
                        "IsFreePart" to "0", "ppage_id" to "356753938,823673182,967485191", "cdnBackup" to "1", "module" to "",
                        "key" to md5Hex(hash + "185672dd44712f60bb1736df5a377e82" + appid + mid + "0"),
                    )
                    p["signature"] = sign(p)
                    val (hc, body) = getText("https://gateway.kugou.com/v5/url", p, commonHeaders + ("x-router" to "trackercdn.kugou.com"))
                    val o = runCatching { SourceJson.parseToJsonElement(body).obj() }.getOrNull()
                    val url = o?.str("url").orEmpty()
                    println("KGLITE v5/url [$tag ${r.str("SongName")} q=$q] http=$hc status=${o?.str("status")} errcode=${o?.str("errcode")} error=${o?.str("error")} url=${url.take(80)}")
                    if (url.startsWith("http")) {
                        val pr = probeStream(client, url, referer = "https://www.kugou.com/")
                        println("  playback probe: ${pr.summary()} hex=${pr.headHex}")
                    }
                }
            }
        }
    }

    @Test
    fun probeFreeTracks() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val kit = SourceKit(MemorySessionStore(), probeClient())
        runBlocking {
            val keywords = listOf("海阔天空 Beyond", "小苹果 筷子兄弟", "平凡之路 朴树", "孤勇者 陈奕迅", "起风了 买辣椒也用券", "纯音乐 轻音乐")
            for (source in listOf(Source.QQ, Source.KUGOU, Source.NETEASE)) {
                println("##### $source 免费曲探测 #####")
                for (kw in keywords) {
                    val tracks = runCatching { kit.search(source, kw, 2) }.getOrElse { e ->
                        println("[$kw] search FAIL ${diagError(e)}"); emptyList()
                    }
                    tracks.take(2).forEach { tr ->
                        for (q in listOf(AudioQuality.STANDARD, AudioQuality.EXHIGH)) {
                            val r = runCatching { kit.resolve(tr, q) }
                            r.onSuccess { s ->
                                val pr = probeStream(probeClient(), s.url, refererFor(source))
                                println("[$kw] ${tr.title}/${tr.artistText} id=${tr.id} [$q] OK q=${s.quality} trial=${s.trial} note=${s.note.take(90)} probe=${pr.summary()}")
                            }.onFailure { e ->
                                println("[$kw] ${tr.title}/${tr.artistText} id=${tr.id} [$q] FAIL ${diagError(e)} http=${(e as? SourceException)?.httpCode} detail=${(e as? SourceException)?.detail?.take(160)}")
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun probeKugouRaw() {
        if (System.getenv("LIVE_SOURCE_PROBE") != "1") return
        val client = probeClient()
        runBlocking {
            // 1) mobilecdn search raw
            val url = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=%E6%99%B4%E5%A4%A9&page=1&pagesize=3"
            try {
                client.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    println("KG mobilecdn search http=${r.code} len=${body.length} head=${body.take(400)}")
                }
            } catch (e: Throwable) {
                println("KG mobilecdn search EX ${e.javaClass.simpleName}: ${e.message}")
            }
            // 2) getSongInfo raw with known hash from mobile search
            try {
                val o = SourceJson.parseToJsonElement(
                    client.newCall(
                        Request.Builder().url("https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=%E6%99%B4%E5%A4%A9&page=1&pagesize=1")
                            .header("User-Agent", "Mozilla/5.0").build()
                    ).execute().use { it.body?.string().orEmpty() }
                ).obj()
                val info = o?.obj("data")?.arr("info")?.firstOrNull().obj()
                val hash = info?.str("hash")
                println("KG mobile first hash=$hash")
                if (hash != null) {
                    val u2 = "https://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=$hash"
                    client.newCall(Request.Builder().url(u2).header("User-Agent", "Mozilla/5.0 (Linux; Android 12)").build()).execute().use { r ->
                        val body = r.body?.string().orEmpty()
                        println("KG getSongInfo http=${r.code} len=${body.length} head=${body.take(500)}")
                    }
                    val u3 = "http://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=$hash"
                    client.newCall(Request.Builder().url(u3).header("User-Agent", "Mozilla/5.0 (Linux; Android 12)").build()).execute().use { r ->
                        val body = r.body?.string().orEmpty()
                        println("KG getSongInfo(http) http=${r.code} len=${body.length} head=${body.take(500)}")
                    }
                }
            } catch (e: Throwable) {
                println("KG raw EX ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun refererFor(source: Source): String? = when (source) {
        Source.QQ -> "https://y.qq.com/"
        Source.KUGOU -> "https://www.kugou.com/"
        Source.KUWO -> "https://www.kuwo.cn/"
        Source.MIGU -> "https://music.migu.cn/"
        Source.BILIBILI -> "https://www.bilibili.com/"
        Source.TAIHE -> "https://music.taihe.com/"
        else -> null
    }

    private fun SourceKit.clientForProbe(): OkHttpClient = probeClient()
}
