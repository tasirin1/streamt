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

    @Volatile private var bearer: String = ""
    @Volatile private var host: String = HOSTS[0]

    private val client: OkHttpClient = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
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
        authRetry: Boolean = true,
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
                .header("x-client-build", "1790144723381916466.632cf3fe507b339bc757f117f85b4c4a")
            if (bearer.isNotEmpty()) builder.header("Authorization", "Bearer $bearer")
            if (method == "POST") {
                builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
            }
            try {
                client.newCall(builder.build()).execute().use { resp ->
                    resp.header("x-user")?.let { xUser ->
                        try {
                            val token = JSONObject(xUser).optString("token")
                            if (token.isNotEmpty()) bearer = token
                        } catch (_: Exception) { /* abaikan */ }
                    }
                    val text = resp.body?.string().orEmpty()
                    if (text.isEmpty()) return@use null
                    val root = try { JSONObject(text) } catch (_: Exception) { null }
                        ?: return@use null
                    val data = root.optJSONObject("data")
                    data?.optString("token")?.let { if (it.isNotEmpty()) bearer = it }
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
                    if (authRetry && bearer.isNotEmpty() &&
                        (resp.code == 401 || resp.code == 403 ||
                            message.contains("token", true) ||
                            message.contains("unauthorized", true))
                    ) {
                        bearer = ""
                        ensureToken()
                        return request(path, method, body, authRetry = false)
                    }
                    null
                }
            } catch (_: Exception) {
                // coba host berikut
            }
        }
        return null
    }

    private fun ensureToken() {
        if (bearer.isNotEmpty()) return
        request("/wefeed-mobile-bff/user-api/visitor-login", "POST", "{}")
        if (bearer.isEmpty()) {
            request("/wefeed-mobile-bff/tab-operating?page=1&tabId=0&version=")
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun addCaptions(arr: JSONArray?, out: MutableList<Caption>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val url = c.optString("url")
            if (!url.startsWith("https://")) continue
            val lang = c.optString("language")
                .ifEmpty { c.optString("lanName") }
                .ifEmpty { c.optString("lan") }
                .ifEmpty { "Subtitle" }
            if (out.none { it.url == url }) out.add(Caption(lang, url))
        }
    }

    /**
     * Sumber semua dub dari perangkat. Dub Indonesia diproses dulu;
     * play-info/v2 (DASH + signCookie) jalur terbukti, resource/v2
     * pelengkap + extCaptions.
     */
    fun sources(
        detailId: String,
        dubs: List<Dub>,
        se: Int,
        ep: Int,
    ): Pair<List<PlaySource>, List<Caption>> {
        ensureToken()
        val wanted = dubs.ifEmpty {
            listOf(Dub(detailId, "Original Audio", ""))
        }.sortedBy { Logic.dubRank(it.label) }.distinctBy { it.id }.take(12)

        val out = ArrayList<PlaySource>()
        val captions = ArrayList<Caption>()
        fun add(url: String, quality: Int, label: String, codec: String, signCookie: String = "") {
            if (!url.startsWith("https://")) return
            val lower = url.lowercase()
            if (lower.contains("placeholder") || lower.contains("anti_piracy") ||
                lower.contains("macdn.aoneroom.com/other/")
            ) return
            val ext = lower.substringBefore("?").substringAfterLast(".", "")
            val source = PlaySource(url, label, quality, codec, ext, "browser", signCookie)
            if (out.none {
                    it.url == source.url && it.quality == source.quality &&
                        it.label == source.label
                }
            ) out.add(source)
        }

        for (dub in wanted) {
            // play-info/v2: DASH hevc + signCookie.
            val play = request(
                "/wefeed-mobile-bff/subject-api/play-info/v2?subjectId=${enc(dub.id)}&se=$se&ep=$ep",
            )
            val streams = play?.optJSONArray("streams")
            if (streams != null) {
                for (i in 0 until streams.length()) {
                    val s = streams.optJSONObject(i) ?: continue
                    val url = s.optString("url")
                    val qualities = s.optString("resolutions").split(",")
                        .mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }
                    for (q in qualities.ifEmpty { listOf(0) }) {
                        add(url, q, dub.label, s.optString("codecName"), s.optString("signCookie"))
                    }
                    addCaptions(s.optJSONArray("extCaptions"), captions)
                }
            }
            // resource/v2: mp4 + extCaptions episode ini.
            val res = request(
                "/wefeed-mobile-bff/subject-api/resource/v2?subjectId=${enc(dub.id)}&se=$se&ep=$ep",
            )
            val list = res?.optJSONArray("list")
            if (list != null) {
                val codes = setOf(se * 10000 + ep, se * 100 + ep, ep)
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val code = item.optInt("episode", -1)
                    if (!(se == 0 && ep == 0) && code !in codes && code != 0) continue
                    add(
                        item.optString("resourceLink").ifEmpty { item.optString("url") },
                        item.optInt("resolution"),
                        dub.label,
                        "",
                    )
                    addCaptions(item.optJSONArray("extCaptions"), captions)
                }
            }
            // Dub prioritas sudah dapat DASH: dub lain tetap dikumpulkan
            // (semua dub tampil seperti website), tapi berhenti bila
            // daftar sudah sangat panjang.
            if (out.size >= 60) break
        }
        return Logic.sortSources(out) to Logic.sortCaptions(captions)
    }
}
