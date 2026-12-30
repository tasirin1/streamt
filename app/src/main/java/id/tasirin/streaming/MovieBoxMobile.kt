package id.tasirin.streaming

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Resolve sumber MovieBox dari perangkat pengguna (IP Indonesia),
 * sama seperti browser di website: IP server ditolak wilayah,
 * perangkat tidak. Hasilnya didaftarkan ke proksi server room
 * supaya penonton lain memutar alamat opaque yang sama.
 */
class MovieBoxMobile(private val http: OkHttpClient) {

    companion object {
        const val CALL_TIMEOUT_SEC = 30L
        private val HOSTS = listOf(
            "https://api.inmoviebox.com",
            "https://api7.aoneroom.com",
            "https://api6.aoneroom.com",
            "https://api5.aoneroom.com",
            "https://apig.inmoviebox.com",
        )
        // Kunci tanda tangan aplikasi MovieBox, sama dengan yang
        // tertanam di klien web publik (bukan secret pemilik).
        private val SIGN_KEY: ByteArray = Base64.decode(
            String(
                Base64.decode(
                    "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw==",
                    Base64.DEFAULT,
                ),
            ),
            Base64.DEFAULT,
        )
    }

    private val deviceId = UUID.randomUUID().toString().replace("-", "")
    private val clientInfo = JSONObject()
        .put("package_name", "com.community.oneroom")
        .put("version_name", "4.0.04.1112.03")
        .put("version_code", 50020134)
        .put("os", "android")
        .put("os_version", "14")
        .put("device_id", deviceId)
        .put("install_store", "official")
        .put("gaid", "1b2212c1-dadf-43c3-a0c8-bd6ce48ae22d")
        .put("brand", "Google")
        .put("model", "Pixel 8")
        .put("system_language", "id")
        .put("net", "NETWORK_WIFI")
        .put("region", "ID")
        .put("timezone", "Asia/Jakarta")
        .put("sp_code", "")
        .toString()

    // Bearer normal dan dewasa terpisah, sama website: token
    // mode satu tidak dipakai mode lain.
    @Volatile private var bearer: String = ""
    @Volatile private var bearerAdult: String = ""
    @Volatile private var host: String = HOSTS[0]

    private fun bearerOf(adult: Boolean): String =
        if (adult) bearerAdult else bearer

    private fun setBearer(adult: Boolean, token: String) {
        if (adult) bearerAdult = token else bearer = token
    }

    private val client: OkHttpClient = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private fun md5Hex(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun hmacMd5Base64(msg: String): String {
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(SIGN_KEY, "HmacMD5"))
        return Base64.encodeToString(
            mac.doFinal(msg.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP,
        )
    }

    private fun canonicalUrl(url: String): String {
        val uri = java.net.URI(url)
        val query = uri.rawQuery ?: return uri.rawPath
        val pairs = query.split("&").filter { it.isNotEmpty() }
            .map { it.substringBefore("=") to it }
            .groupBy({ it.first }, { it.second })
        val sorted = pairs.keys.sorted().joinToString("&") { k ->
            pairs[k]!!.joinToString("&")
        }
        return "${uri.rawPath}?$sorted"
    }

    private fun signature(method: String, url: String, body: String?, ts: Long): String {
        val accept = "application/json"
        val contentType =
            if (body != null) "application/json; charset=utf-8" else "application/json"
        val bodyHash = if (body == null) "" else md5Hex(body.take(102400))
        val bodyLength =
            if (body == null) "" else body.toByteArray(Charsets.UTF_8).size.toString()
        val canonical = listOf(
            method.uppercase(), accept, contentType, bodyLength,
            ts.toString(), bodyHash, canonicalUrl(url),
        ).joinToString("\n")
        return "$ts|2|${hmacMd5Base64(canonical)}"
    }

    /** Satu request mobile; kembalikan data atau null. */
    private fun request(
        path: String, method: String = "GET", body: String? = null,
        authRetry: Boolean = true, adult: Boolean = false,
    ): JSONObject? {
        val hosts = listOf(host) + HOSTS.filter { it != host }
        for (h in hosts.take(3)) {
            val url = h + path
            val ts = System.currentTimeMillis()
            val contentType =
                if (body != null) "application/json; charset=utf-8" else "application/json"
            val builder = Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("Content-Type", contentType)
                .header("x-client-token", "$ts,${md5Hex(ts.toString().reversed())}")
                .header("x-tr-signature", signature(method, url, body, ts))
                .header("x-client-info", clientInfo)
                .header("x-client-status", "0")
                .header("x-play-mode", "2")
                // Header mode hanya untuk dewasa (0 = Midnight,
                // terbukti katalog perangkat). Mode normal website
                // tidak mengirimnya sama sekali dan play-info DASH
                // jalan; aplikasi mengirim 1 dan hanya mp4 resource
                // yang kembali (Tukang Ojek Pengkolan, 2026-12-30).
                .apply {
                    if (adult) {
                        header("X-Family-Mode", "0")
                        header("X-Content-Mode", "0")
                    }
                }
                .header("x-client-build", "1790144723381916466.632cf3fe507b339bc757f117f85b4c4a")
            val usedBearer = bearerOf(adult)
            if (usedBearer.isNotEmpty()) {
                builder.header("Authorization", "Bearer $usedBearer")
            }
            if (method == "POST") {
                builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
            }
            try {
                client.newCall(builder.build()).execute().use { resp ->
                    resp.header("x-user")?.let { xUser ->
                        try {
                            val token = JSONObject(xUser).optString("token")
                            if (token.isNotEmpty()) setBearer(adult, token)
                        } catch (_: Exception) { /* abaikan */ }
                    }
                    val text = resp.peekBody(Api.MAX_BODY_BYTES).string()
                    if (text.isEmpty()) return@use null
                    val root = try { JSONObject(text) } catch (_: Exception) { null }
                        ?: return@use null
                    val data = root.optJSONObject("data")
                    data?.optString("token")?.let {
                        if (it.isNotEmpty()) setBearer(adult, it)
                    }
                    if (resp.isSuccessful && data != null) {
                        host = h
                        return data
                    }
                    val message = root.optString("message")
                    if (message.contains("not available in current region", true)) {
                        return@use null
                    }
                    // Token tamu kedaluwarsa: buang + login ulang
                    // sekali, jangan sumber kosong selamanya.
                    if (authRetry && usedBearer.isNotEmpty() &&
                        (resp.code == 401 || resp.code == 403 ||
                            message.contains("token", true) ||
                            message.contains("unauthorized", true))
                    ) {
                        if (bearerOf(adult) == usedBearer) {
                            setBearer(adult, "")
                        }
                        ensureToken(adult)
                        return request(
                            path, method, body,
                            authRetry = false, adult = adult,
                        )
                    }
                    null
                }
            } catch (_: Exception) {
                // coba host berikut
            }
        }
        return null
    }

    private fun ensureToken(adult: Boolean = false) {
        if (bearerOf(adult).isNotEmpty()) return
        request(
            "/wefeed-mobile-bff/user-api/visitor-login", "POST", "{}",
            adult = adult,
        )
        if (bearerOf(adult).isEmpty()) {
            request(
                "/wefeed-mobile-bff/tab-operating?page=1&tabId=0&version=",
                adult = adult,
            )
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun addCaptions(arr: JSONArray?, out: MutableList<Caption>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val url = c.optString("url")
            if (!Logic.isHttpUrl(url)) continue
            val lang = c.optString("language")
                .ifEmpty { c.optString("lanName") }
                .ifEmpty { c.optString("lan") }
                .ifEmpty { "Subtitle" }
            if (out.none { it.url == url }) out.add(
                Caption(
                    lang, url,
                    Logic.streamExt(
                        url,
                        c.optString("format").ifEmpty { c.optString("ext") },
                    ),
                ),
            )
        }
    }

    /** Kumpulkan subject bersarang dari respons tab/modul. */
    private fun deepSubjects(
        node: Any?, out: MutableList<JSONObject> = ArrayList(),
        depth: Int = 0,
    ): List<JSONObject> {
        if (node == null || depth > 8 || out.size >= 500) return out
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) {
                if (out.size >= 500) break
                deepSubjects(node.opt(i), out, depth + 1)
            }
            is JSONObject -> {
                if (node.optString("subjectId").isNotEmpty() &&
                    (node.optString("title").isNotEmpty() ||
                        node.optString("name").isNotEmpty())
                ) out.add(node)
                val keys = node.keys()
                while (keys.hasNext() && out.size < 500) {
                    deepSubjects(node.opt(keys.next()), out, depth + 1)
                }
            }
        }
        return out
    }

    private fun adultItems(
        raw: List<JSONObject>, provider: String,
    ): List<CatalogItem> {
        val seen = HashSet<String>()
        val out = ArrayList<CatalogItem>()
        for (item in raw) {
            val id = item.optString("subjectId")
            val title = item.optString("title")
                .ifEmpty { item.optString("name") }.trim()
            if (id.isEmpty() || title.isEmpty() || !seen.add(id)) continue
            val cover = item.optJSONObject("cover")?.optString("url").orEmpty()
            val detailUrl = item.optString("detailUrl")
            val slug = Regex("/detail/([^/?#]+)").find(detailUrl)
                ?.groupValues?.get(1).orEmpty()
            out.add(
                CatalogItem(
                    id = id, title = title,
                    type = if (item.optInt("subjectType") in listOf(2, 7)) {
                        "series"
                    } else "movie",
                    poster = if (Logic.isHttpUrl(cover)) cover else "",
                    year = item.optString("releaseDate").take(4),
                    genre = item.optString("genre"),
                    rating = item.optString("imdbRatingValue"),
                    detailPath = item.optString("detailPath")
                        .ifEmpty { slug }.ifEmpty { id },
                    provider = provider, adult = true,
                ),
            )
        }
        return out
    }

    /**
     * Pencarian dewasa MovieBox dari perangkat (IP Indonesia),
     * sama jalur mobileSearch server web dengan header mode 0.
     */
    fun adultSearch(
        query: String, page: Int, provider: String = "moviebox",
    ): List<CatalogItem> {
        ensureToken(adult = true)
        val body = JSONObject()
            .put("page", page.coerceIn(1, 50))
            .put("perPage", 50)
            .put("keyword", query.take(100))
            .toString()
        val data = Logic.requireMobileData(request(
            "/wefeed-mobile-bff/subject-api/search/v2",
            "POST", body, adult = true,
        ))
        return adultItems(deepSubjects(data), provider)
    }

    /**
     * Katalog dewasa MovieBox (Midnight, tabId=9) dari
     * perangkat: etalase tab-operating + item-list per modul
     * (tabCode) + pelengkap pencarian kata kunci dewasa,
     * persis adultCatalogInner klien web. Server ditolak
     * wilayah untuk ini (probe 2026-12-29: home adult:9
     * server 502), perangkat pemilik tidak.
     */
    fun adultCatalog(
        page: Int, provider: String = "moviebox",
    ): List<CatalogItem> {
        val p = page.coerceIn(1, 50)
        ensureToken(adult = true)
        val raw = ArrayList<JSONObject>()
        val tab = request(
            "/wefeed-mobile-bff/tab-operating?page=$p&pageSize=24&tabId=9",
            adult = true,
        )
        if (tab != null) {
            raw.addAll(deepSubjects(tab))
            val codes = ArrayList<String>()
            fun walk(node: Any?, depth: Int) {
                if (node == null || depth > 8 || codes.size >= 6) return
                when (node) {
                    is JSONArray -> for (i in 0 until node.length()) {
                        walk(node.opt(i), depth + 1)
                    }
                    is JSONObject -> {
                        val code = node.optString("tabCode")
                            .ifEmpty { node.optString("opCode") }
                        if (code.isNotEmpty() && code !in codes) {
                            codes.add(code)
                        }
                        val keys = node.keys()
                        while (keys.hasNext()) {
                            walk(node.opt(keys.next()), depth + 1)
                        }
                    }
                }
            }
            walk(tab, 0)
            for (tabCode in codes) {
                val body = JSONObject()
                    .put("tabId", 9).put("tabCode", tabCode)
                    .put("page", p).put("perPage", 50)
                    .toString()
                val data = request(
                    "/wefeed-mobile-bff/operating-module/item-list",
                    "POST", body, adult = true,
                )
                raw.addAll(deepSubjects(data))
            }
        }
        val items = adultItems(raw, provider).toMutableList()
        if (p == 1 || items.size < 24) {
            val seen = items.map { it.id }.toHashSet()
            var supplementError: Exception? = null
            for (q in listOf("hentai", "vivamax", "ullu", "erotic")) {
                try {
                    for (item in adultSearch(q, p, provider)) {
                        if (seen.add(item.id)) items.add(item)
                    }
                } catch (e: Exception) {
                    supplementError = e
                }
            }
            // Etalase gagal dan semua pelengkap gagal: error
            // jaringan, bukan katalog kosong tanpa Coba lagi.
            if (items.isEmpty() && supplementError != null) {
                throw supplementError
            }
        }
        return items
    }

    // Bearer H5 terpisah dari bearer mobile, sama website.
    @Volatile private var h5Bearer: String = ""

    /**
     * Jalur H5 website (playStreams): endpoint download/play
     * dari IP perangkat, cadangan bila play-info mobile tidak
     * memberi DASH. Klip bumper placeholder disaring addLocal.
     */
    private fun h5Streams(
        dub: Dub, slug: String, se: Int, ep: Int, clientToken: String,
    ): List<JSONObject> {
        if (slug.isEmpty()) return emptyList()
        val h5Client = http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
        val q = "subjectId=${enc(dub.id)}&se=$se&ep=$ep" +
            "&detailPath=${enc(slug)}" +
            "&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
        for (endpoint in listOf("download", "play")) {
            for (h in listOf(
                "https://moviebox01.com", "https://movie-box.co",
                "https://h5-api.aoneroom.com",
            )) {
                for (signType in listOf(0, 1)) {
                    val builder = Request.Builder()
                        .url("$h/wefeed-h5api-bff/subject/$endpoint?$q&streamSignType=$signType")
                        .header("Accept", "application/json")
                        .header("Content-Type", "application/json")
                        .header("X-Request-Lang", "id")
                        .header(
                            "X-Client-Info",
                            "{\"timezone\":\"Asia/Kolkata\"}",
                        )
                        .header("X-No-High-Risk-Restrict", "1")
                    if (h5Bearer.isNotEmpty()) {
                        builder.header("Authorization", "Bearer $h5Bearer")
                    } else if (clientToken.isNotEmpty()) {
                        builder.header("X-Client-Token", clientToken)
                    }
                    try {
                        h5Client.newCall(builder.build()).execute()
                            .use { resp ->
                                resp.header("x-user")?.let { xUser ->
                                    try {
                                        val token = JSONObject(xUser)
                                            .optString("token")
                                        if (token.isNotEmpty()) {
                                            h5Bearer = token
                                        }
                                    } catch (_: Exception) { /* abaikan */ }
                                }
                                val text = resp.peekBody(Api.MAX_BODY_BYTES)
                                    .string()
                                val root = try {
                                    JSONObject(text)
                                } catch (_: Exception) { null }
                                val data = root?.optJSONObject("data")
                                val streams = data?.optJSONArray("streams")
                                if (streams != null && streams.length() > 0) {
                                    return (0 until streams.length())
                                        .mapNotNull {
                                            streams.optJSONObject(it)
                                        }
                                }
                            }
                    } catch (_: Exception) {
                        // coba host/endpoint berikut
                    }
                }
            }
        }
        return emptyList()
    }

    /**
     * Sumber semua dub dari perangkat, paritas website:
     * detector subject-api/get + play-info/v2 (DASH terbukti,
     * retry h264) + resource/v2 + H5 cadangan bila tanpa DASH.
     * Dulu hanya play-info+resource: judul yang play-info-nya
     * kosong tersisa 2 mp4 resource yang ditolak CDN 428,
     * padahal website dapat 7 sumber (pemilik 2026-12-30).
     */
    fun sources(
        detailId: String,
        dubs: List<Dub>,
        se: Int,
        ep: Int,
        adult: Boolean = false,
        provider: String = "moviebox",
        detailPath: String = "",
        clientToken: String = "",
    ): Pair<List<PlaySource>, List<Caption>> {
        ensureToken(adult)
        // Semua dub tampil seperti website: potong 12 dulu
        // membuang Original Audio pada judul banyak dub.
        val wanted = Logic.selectDubs(
            dubs.ifEmpty { listOf(Dub(detailId, "Original Audio", detailPath)) },
        )

        val out = java.util.Collections.synchronizedList(ArrayList<PlaySource>())
        val captions = java.util.Collections.synchronizedList(ArrayList<Caption>())
        // Dub diproses paralel (4 jalur): serial puluhan dub x 2
        // request membuat sumber lama sekali tampil.
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val futures = wanted.map { dub ->
          pool.submit {
            val localOut = ArrayList<PlaySource>()
            val localCaps = ArrayList<Caption>()
            fun addLocal(
                url: String, quality: Int, label: String,
                codec: String, signCookie: String = "",
            ) {
                if (!Logic.isHttpUrl(url)) return
                val lower = url.lowercase()
                if (lower.contains("placeholder") ||
                    lower.contains("anti_piracy") ||
                    lower.contains("macdn.aoneroom.com/other/")
                ) return
                val ext = lower.substringBefore("?")
                    .substringAfterLast(".", "")
                localOut.add(
                    PlaySource(
                        url, label, quality, codec, ext, "browser",
                        signCookie, provider,
                    ),
                )
            }
            fun episodeOk(item: JSONObject): Boolean {
                if (se == 0 && ep == 0) return true
                val raw = item.opt("episode") ?: item.opt("ep")
                if (raw == null || raw == JSONObject.NULL) return true
                val text = raw.toString().trim()
                if (text.isEmpty()) return true
                val m = Regex("^s(\\d+)[\\s._-]*e(\\d+)$", RegexOption.IGNORE_CASE)
                    .find(text)
                if (m != null) {
                    return m.groupValues[1].toInt() == se &&
                        m.groupValues[2].toInt() == ep
                }
                val code = text.toIntOrNull() ?: return false
                return code == 0 || code == ep ||
                    code == se * 100 + ep || code == se * 10000 + ep
            }
            // Detector subject-api/get: resolusi mp4 lengkap
            // (1080/720/...) yang tidak ada di resource/v2.
            val det = request(
                "/wefeed-mobile-bff/subject-api/get?subjectId=${enc(dub.id)}&detail=1",
                adult = adult,
            )
            val detectors = det?.optJSONArray("resourceDetectors")
            if (detectors != null) {
                for (i in 0 until detectors.length()) {
                    val detector = detectors.optJSONObject(i) ?: continue
                    val resolutions = detector.optJSONArray("resolutionList")
                    if (resolutions != null) {
                        for (j in 0 until resolutions.length()) {
                            val res = resolutions.optJSONObject(j) ?: continue
                            if (!episodeOk(res)) continue
                            addLocal(
                                res.optString("resourceLink")
                                    .ifEmpty { res.optString("url") },
                                res.optInt(
                                    "resolution",
                                    detector.optInt("resolution"),
                                ),
                                dub.label,
                                res.optString("codecName"),
                            )
                        }
                    }
                    if (episodeOk(detector)) {
                        addLocal(
                            detector.optString("downloadUrl"),
                            0, dub.label, "",
                        )
                    }
                }
            }
            // play-info/v2: DASH hevc + signCookie jalur terbukti;
            // tanpa h264 minta varian h264 seperti website.
            fun collectPlay(extra: String): Boolean {
                val play = request(
                    "/wefeed-mobile-bff/subject-api/play-info/v2?subjectId=${enc(dub.id)}&se=$se&ep=$ep$extra",
                    adult = adult,
                )
                var h264 = false
                val streams = play?.optJSONArray("streams")
                if (streams != null) {
                    for (i in 0 until streams.length()) {
                        val s = streams.optJSONObject(i) ?: continue
                        val url = s.optString("url")
                        val qualities = s.optString("resolutions").split(",")
                            .mapNotNull { it.trim().toIntOrNull() }
                            .filter { it > 0 }
                        for (q in qualities.ifEmpty { listOf(0) }) {
                            addLocal(
                                url, q, dub.label,
                                s.optString("codecName"),
                                s.optString("signCookie"),
                            )
                        }
                        if (s.optString("codecName").contains("h264", true) ||
                            s.optString("codecName").contains("avc", true)
                        ) h264 = true
                        addCaptions(s.optJSONArray("extCaptions"), localCaps)
                    }
                }
                return h264
            }
            if (!collectPlay("")) {
                collectPlay("&supportCodecs%5Bh264%5D=1&supportCodecs%5Bhevc%5D=0")
            }
            // resource/v2: mp4 + extCaptions episode ini.
            val res = request(
                "/wefeed-mobile-bff/subject-api/resource/v2?subjectId=${enc(dub.id)}&se=$se&ep=$ep",
                adult = adult,
            )
            val list = res?.optJSONArray("list")
            if (list != null) {
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    if (!episodeOk(item)) continue
                    addLocal(
                        item.optString("resourceLink").ifEmpty { item.optString("url") },
                        item.optInt("resolution"),
                        dub.label,
                        "",
                    )
                    addCaptions(item.optJSONArray("extCaptions"), localCaps)
                }
            }
            // H5 cadangan hanya bila belum ada jalur terbukti
            // DASH/HLS: mp4 saja berarti ditolak 428 di proksi.
            val hasProven = localOut.any {
                it.ext.lowercase() == "mpd" || it.ext.lowercase() == "m3u8"
            }
            if (!hasProven) {
                val slug = dub.detailPath.ifEmpty { detailPath }
                for (stream in h5Streams(dub, slug, se, ep, clientToken)) {
                    val qualities = stream.optString("resolutions")
                        .split(",")
                        .mapNotNull { it.trim().toIntOrNull() }
                        .filter { it > 0 }
                    for (q in qualities.ifEmpty { listOf(0) }) {
                        addLocal(
                            stream.optString("url"), q, dub.label,
                            stream.optString("codecName"),
                            stream.optString("signCookie"),
                        )
                    }
                    addCaptions(stream.optJSONArray("extCaptions"), localCaps)
                }
            }
            synchronized(out) { out.addAll(localOut) }
            synchronized(captions) { captions.addAll(localCaps) }
          }
        }
        futures.forEach { runCatching { it.get() } }
        pool.shutdown()
        return Logic.sortSources(out) to Logic.sortCaptions(captions)
    }
}
