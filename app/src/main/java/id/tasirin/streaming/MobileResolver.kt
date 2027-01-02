package id.tasirin.streaming

import android.util.Base64
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Resolve sumber upstream dari perangkat pengguna (IP Indonesia),
 * sama seperti browser di website: IP server ditolak wilayah,
 * perangkat tidak. Hasilnya didaftarkan ke proksi server room
 * supaya penonton lain memutar alamat opaque yang sama.
 */
data class SourceRequest(
    val detailId: String,
    val dubs: List<Dub>,
    val se: Int,
    val ep: Int,
    val adult: Boolean,
    val provider: String,
    val detailPath: String,
    val hevcSupported: Boolean = true,
    // Judul + label wakil detail: subject wakil sendiri
    // dicoba jalur perangkat bila tidak ada di daftar dub
    // dan nomor internal chunk-nya ("S16-S30" relatif)
    // dicoba sesudah nomor tujuan kosong.
    val title: String = "",
    val detailLabel: String = ""
)

class MobileResolver(
    private val http: OkHttpClient,
    // Identitas terbukti diterima upstream, tersamar di S:
    // acak per instalasi (0.1.31) ditolak upstream dan
    // sumber kosong semua judul di perangkat pemilik.
    private val gaid: String = S.GAID,
    private val clientBuild: String = S.CLIENT_BUILD,
    // Token akun upstream dari server (login env Koyeb
    // pemilik): (adult, refresh) -> token/kosong. Password
    // tidak pernah ada di APK; kosong = visitor fallback.
    private val accountTokenProvider: (Boolean, Boolean) -> String =
        { _, _ -> "" }
) {

    companion object {
        const val CALL_TIMEOUT_SEC = 30L
        private const val MAX_DUBS = 50
        private const val MAX_SEASONS = 100
        private const val MAX_EP_PER_SEASON = 2000
        private const val MAX_EPISODES = 5000
        private const val H5_TIMEOUT_SEC = 5L
        private const val HOST_COUNT = 5
        private const val MAX_HUNT_STREAMS = 4
        private const val MAX_HUNT_ATTEMPTS = 24
        private const val MAX_SOURCES_PER_DUB = 200
        private const val MAX_CAPTIONS = 100
        private const val MILLIS_PER_SECOND = 1000L
        private const val ACCOUNT_EMPTY_COOLDOWN_MS = 60000L
    }

    // Host didekode sesaat per request dari S (pecah dua
    // potong), tidak disimpan terdekode seumur proses.
    // Yang disimpan hanya indeks host terakhir yang jalan.
    private fun hostAt(index: Int): String = when (index) {
        0 -> S.HOST0
        1 -> S.HOST1
        2 -> S.HOST2
        3 -> S.HOST3
        else -> S.HOST4
    }

    private val deviceId = UUID.randomUUID().toString().replace("-", "")

    // Profil perangkat nilainya tetap yang terbukti diterima
    // upstream (mengacak profil berisiko ditolak), tetapi
    // stringnya tersamar lewat S, tidak polos di APK.
    private val clientInfo = JSONObject()
        .put("package_name", S.PKG)
        .put("version_name", S.PR_VERSION_NAME)
        .put("version_code", S.PR_VERSION_CODE.toInt())
        .put("os", S.PR_OS)
        .put("os_version", S.PR_OS_VERSION)
        .put("device_id", deviceId)
        .put("install_store", S.PR_INSTALL_STORE)
        .put("gaid", gaid)
        .put("brand", S.PR_BRAND)
        .put("model", S.PR_MODEL)
        .put("system_language", S.PR_LANGUAGE)
        .put("net", S.PR_NET)
        .put("region", S.PR_REGION)
        .put("timezone", S.PR_TIMEZONE)
        .put("sp_code", "")
        .toString()

    // Identitas minimal khusus play-info: identitas penuh
    // dijawab pratinjau 15 menit untuk sebagian judul
    // walau bearer akun valid (pemilik 2027-01-02, akun
    // sama penuh di aplikasi resmi); bentuk kecil ini +
    // cloudfront-viewer-address ditahan terbukti live
    // dijawab penuh (klien terminal upstream PR #294). Device/gaid/
    // build sama persis identitas normal, tidak diacak.
    private val clientInfoMinimal = JSONObject().apply {
        for ((key, value) in Logic.minimalPlayClientInfo(
            S.PKG, S.PR_VERSION_CODE.toInt(), S.PR_OS_VERSION,
            deviceId, gaid, clientBuild
        )) {
            put(key, value)
        }
    }.toString()

    private val userAgentMinimal = Logic.minimalPlayUserAgent(
        S.PKG, S.PR_VERSION_CODE.toInt(), S.PR_OS_VERSION,
        S.PR_MODEL
    )

    // Bearer normal dan dewasa terpisah, sama website: token
    // mode satu tidak dipakai mode lain.
    // Token visitor hanya di memori proses: tidak pernah
    // ditulis ke disk/SharedPreferences dan tidak masuk log.
    // Dibersihkan saat keluar room dan ganti mode (lihat
    // clearTokens); enkripsi memori tidak ditambah karena
    // tidak memberi keamanan nyata melawan proses sendiri.
    @Volatile private var bearer: String = ""

    @Volatile private var bearerAdult: String = ""

    // Bearer <redacted> ini token akun (server) atau visitor: token
    // akun tidak ditimpa x-user/data.token visitor, invalid
    // mengambil token akun segar sekali baru visitor.
    @Volatile private var bearerIsAccount: Boolean = false

    @Volatile private var bearerAdultIsAccount: Boolean = false

    @Volatile private var accountEmptyUntil: Long = 0

    @Volatile private var accountAdultEmptyUntil: Long = 0

    @Volatile private var hostIndex: Int = 0

    // Cooldown per host (0.1.77): host gagal jaringan/5xx
    // atau 429 diturunkan urutannya sebentar, sticky host
    // sukses tetap pertama selama sehat. Hanya indeks +
    // waktu, tanpa nama host di log mana pun.
    private val hostCooldownUntil = AtomicLongArray(HOST_COUNT)

    // Single-flight token per mode (0.1.77): pool dub/
    // caption/preload yang bersamaan tidak stampede
    // visitor-login/refresh akun; yang menunggu membaca
    // ulang bearer sesudah kunci lepas (double-check).
    // Token tetap hanya memori, generasi anti-basi tetap.
    private val tokenLock = Any()
    private val tokenAdultLock = Any()

    private fun tokenLockOf(adult: Boolean): Any =
        if (adult) tokenAdultLock else tokenLock

    // Registry Call OkHttp per generasi pass resolver
    // (0.1.77): deadline pass membatalkan Call generasi
    // itu saja, resolve/preload lain yang jalan bersamaan
    // tidak ikut dibatalkan. Deadline di ThreadLocal pool
    // dub supaya tahap berikut tidak memulai request baru
    // sesudah anggaran habis.
    private val activeCalls = ConcurrentHashMap<Call, Int>()
    private val resolverGenerationSeq = AtomicInteger(0)
    private val resolverGeneration = ThreadLocal<Int>()
    private val resolverDeadlineMs = ThreadLocal<Long>()

    private fun resolverCancelled(): Boolean {
        val deadline = resolverDeadlineMs.get() ?: 0L
        return deadline > 0L &&
            System.currentTimeMillis() >= deadline
    }

    private inline fun <T> withTrackedCall(
        call: Call,
        block: (okhttp3.Response) -> T
    ): T {
        activeCalls[call] = resolverGeneration.get() ?: 0
        try {
            return call.execute().use(block)
        } finally {
            activeCalls.remove(call)
        }
    }

    private fun cancelResolverGeneration(generation: Int) {
        for ((call, owner) in activeCalls) {
            if (owner == generation) {
                runCatching { call.cancel() }
            }
        }
    }

    // Generasi token: request yang masih jalan saat
    // clearTokens (keluar room/ganti mode/retry sumber
    // kosong) tidak boleh menghidupkan token lama lagi
    // dari header x-user respons yang tiba belakangan.
    @Volatile private var tokenGeneration = 0

    /** Buang semua token visitor (normal, dewasa, H5). */
    fun clearTokens() {
        // Tanpa kunci: dipanggil main thread (keluar room/
        // ganti mode/onDestroy), tidak boleh menunggu
        // ensureToken jaringan. Generasi naik membuat
        // kerja token lama tidak menghidupkan token lagi
        // (expectedGeneration di request/ensureToken).
        tokenGeneration++
        bearer = ""
        bearerAdult = ""
        bearerIsAccount = false
        bearerAdultIsAccount = false
        accountEmptyUntil = 0
        accountAdultEmptyUntil = 0
        h5Bearer = ""
    }

    private fun isAccountBearer(adult: Boolean): Boolean =
        if (adult) bearerAdultIsAccount else bearerIsAccount

    private fun setAccountBearer(adult: Boolean, token: String) {
        setBearer(adult, token)
        if (adult) bearerAdultIsAccount = token.isNotEmpty()
        else bearerIsAccount = token.isNotEmpty()
    }

    private fun setBearerIfCurrent(adult: Boolean, token: String, generation: Int) {
        // Token visitor dari x-user/data.token tidak menimpa
        // token akun yang sedang berlaku.
        if (generation == tokenGeneration && !isAccountBearer(adult)) {
            setBearer(adult, token)
        }
    }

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

    /**
     * Client-token H5 dibuat lokal (T2 challenge v0.1.63):
     * detik + MD5(detik terbalik), persis nilai yang dulu
     * diterbitkan server sendiri lalu diteruskan ke host H5
     * pihak ketiga. Bukan rahasia dan tidak ada token server
     * yang menyeberang lagi; bentuk/waktu sama seperti dulu.
     */
    private fun h5ClientToken(): String {
        val ts = System.currentTimeMillis() / MILLIS_PER_SECOND
        return "$ts,${md5Hex(ts.toString().reversed())}"
    }

    private fun hmacMd5Base64(msg: String): String {
        // Kunci tanda tangan aplikasi pihak ketiga: wajib ada
        // di perangkat karena API mobile menolak IP datacenter
        // server, jadi tidak bisa disembunyikan mutlak dari
        // pemilik perangkat. Didekode sesaat per tanda tangan
        // dari potongan tersamar S lalu array-nya dihapus,
        // tidak disimpan terdekode seumur proses.
        val outer = Base64.decode(S.SIGN_B64, Base64.DEFAULT)
        val key = try {
            Base64.decode(String(outer), Base64.DEFAULT)
        } finally {
            outer.fill(0)
        }
        try {
            val mac = Mac.getInstance("HmacMD5")
            mac.init(SecretKeySpec(key, "HmacMD5"))
            return Base64.encodeToString(
                mac.doFinal(msg.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        } finally {
            key.fill(0)
        }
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
    @Suppress(
        "LongParameterList", "LongMethod",
        "CyclomaticComplexMethod", "NestedBlockDepth",
        "ReturnCount"
    )
    private fun request(
        path: String, method: String = "GET", body: String? = null,
        authRetry: Boolean = true, adult: Boolean = false,
        minimalIdentity: Boolean = false,
        expectedGeneration: Int = -1,
    ): JSONObject? {
        // Kerja token generasi lama (clearTokens di
        // tengah ensureToken) berhenti, tidak menghidupkan
        // token sesudah dibuang.
        if (expectedGeneration >= 0 &&
            expectedGeneration != tokenGeneration
        ) {
            return null
        }
        val generation = if (expectedGeneration >= 0) {
            expectedGeneration
        } else {
            tokenGeneration
        }
        // Failover lebih dalam terbatas (0.1.77): semua
        // 5 host dicoba urut sticky sehat dulu, host
        // cooldown di belakang, selama anggaran total
        // lama (Logic.HOST_FAILOVER_BUDGET_MS) tersisa.
        // Tanpa racing: satu host selesai/gagal dulu.
        val requestStartMs = System.currentTimeMillis()
        val order = Logic.hostFailoverOrder(
            hostIndex,
            HOST_COUNT,
            (0 until HOST_COUNT).map { hostCooldownUntil.get(it) },
            requestStartMs
        )
        for ((attempt, index) in order.withIndex()) {
            if (!Logic.hostAttemptAllowed(
                    requestStartMs,
                    System.currentTimeMillis(),
                    attempt
                ) || resolverCancelled()
            ) {
                break
            }
            val url = hostAt(index) + path
            val ts = System.currentTimeMillis()
            val contentType =
                if (body != null) "application/json; charset=utf-8" else "application/json"
            val builder = Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("Content-Type", contentType)
                .header("x-client-token", "$ts,${md5Hex(ts.toString().reversed())}")
                .header("x-tr-signature", signature(method, url, body, ts))
                .header(
                    "x-client-info",
                    if (minimalIdentity) clientInfoMinimal else clientInfo
                )
                .header("x-client-status", "0")
                .apply {
                    if (minimalIdentity) {
                        // Pasangan identitas minimal play-info:
                        // UA kecil + alamat penonton ditahan
                        // lebih dulu; tanpa ini alamat asli
                        // tetap dijawab pratinjau (PR #294).
                        // x-play-mode tidak dikirim bentuk ini.
                        header("User-Agent", userAgentMinimal)
                        header(
                            "cloudfront-viewer-address",
                            "0.0.0.0:443"
                        )
                    } else {
                        header("x-play-mode", "2")
                    }
                }
                // Header mode hanya untuk dewasa (0 = Midnight,
                // terbukti katalog perangkat). Mode normal website
                // tidak mengirimnya sama sekali dan play-info DASH
                // jalan; aplikasi mengirim 1 dan hanya mp4 resource
                // yang kembali (Tukang Ojek Pengkolan, 2026-12-30).
                .apply {
                    if (adult) {
                        header("X-Family-Mode", "0")
                        header("X-Content-Mode", "0")
                    } else if (path == S.P_SEARCH) {
                        // Pencarian mobile mode normal sama
                        // server web: mode 1. Tanpa header ini
                        // pencarian perangkat 2026-12-31 tidak
                        // mengembalikan subject series utama
                        // (kartu 6.6 tetap wakil). Jalur sumber
                        // tetap tanpa header: mode 1 di sana
                        // terbukti hanya mp4 resource.
                        header("X-Family-Mode", "1")
                        header("X-Content-Mode", "1")
                    }
                }
                .header(S.H_CLIENT_BUILD, clientBuild)
            val usedBearer = bearerOf(adult)
            if (usedBearer.isNotEmpty()) {
                builder.header("Authorization", "Bearer $usedBearer")
            }
            if (method == "POST") {
                builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
            }
            try {
                withTrackedCall(client.newCall(builder.build())) { resp ->
                    resp.header("x-user")?.let { xUser ->
                        try {
                            val token = JSONObject(xUser).optString("token")
                            if (token.isNotEmpty()) {
                                setBearerIfCurrent(adult, token, generation)
                            }
                        } catch (_: Exception) { /* abaikan */ }
                    }
                    val text = HttpGuard.readBodyCapped(resp, Api.MAX_BODY_BYTES) ?: return@withTrackedCall null
                    if (text.isEmpty()) return@withTrackedCall null
                    val root = try { JSONObject(text) } catch (_: Exception) { null }
                        ?: return@withTrackedCall null
                    val data = root.optJSONObject("data")
                    data?.optString("token")?.let {
                        if (it.isNotEmpty()) {
                            setBearerIfCurrent(adult, it, generation)
                        }
                    }
                    if (resp.isSuccessful && data != null) {
                        hostIndex = index
                        hostCooldownUntil.set(index, 0L)
                        return data
                    }
                    val message = root.optString("message")
                    if (message.contains("not available in current region", true)) {
                        return@withTrackedCall null
                    }
                    // Token tamu kedaluwarsa: buang + login ulang
                    // sekali, jangan sumber kosong selamanya.
                    if (authRetry && usedBearer.isNotEmpty() &&
                        (resp.code == 401 || resp.code == 403 ||
                            message.contains("token", true) ||
                            message.contains("unauthorized", true))
                    ) {
                        refreshAfterAuthFailure(
                            adult,
                            usedBearer,
                            generation
                        )
                        return request(
                            path,
                            method,
                            body,
                            authRetry = false,
                            adult = adult,
                            minimalIdentity = minimalIdentity,
                            expectedGeneration = expectedGeneration
                        )
                    }
                    // 429/5xx: host masuk cooldown singkat
                    // (429 menghormati Retry-After cap
                    // kecil), lalu failover host berikut.
                    val cooldown = Logic.hostCooldownMs(
                        resp.code,
                        resp.header("Retry-After")
                    )
                    if (cooldown > 0L) {
                        hostCooldownUntil.set(
                            index,
                            System.currentTimeMillis() + cooldown
                        )
                    }
                    null
                }
            } catch (_: Exception) {
                // Gagal jaringan: cooldown singkat host ini,
                // coba host berikut. Call yang dibatalkan
                // deadline resolver bukan salah host.
                if (!resolverCancelled()) {
                    hostCooldownUntil.set(
                        index,
                        System.currentTimeMillis() +
                            Logic.hostCooldownMs(null, null)
                    )
                }
            }
        }
        return null
    }

    /**
     * Refresh sesudah 401/403, single-flight per mode:
     * thread pool yang bersamaan kena token basi yang
     * sama hanya satu yang refresh akun/visitor, sisanya
     * memakai bearer segar hasil thread pertama.
     */
    private fun refreshAfterAuthFailure(
        adult: Boolean,
        usedBearer: String,
        generation: Int
    ) {
        synchronized(tokenLockOf(adult)) {
            if (!Logic.tokenRefreshNeeded(
                    bearerOf(adult),
                    usedBearer
                )
            ) {
                return
            }
            val wasAccount = isAccountBearer(adult) &&
                bearerOf(adult) == usedBearer
            if (bearerOf(adult) == usedBearer) {
                setBearer(adult, "")
                setAccountBearer(adult, "")
            }
            if (wasAccount) {
                val segar = runCatching {
                    accountTokenProvider(adult, true)
                }.getOrDefault("")
                if (segar.isNotEmpty() &&
                    segar != usedBearer &&
                    generation == tokenGeneration
                ) {
                    setAccountBearer(adult, segar)
                } else {
                    if (adult) {
                        accountAdultEmptyUntil =
                            System.currentTimeMillis() +
                                ACCOUNT_EMPTY_COOLDOWN_MS
                    } else {
                        accountEmptyUntil =
                            System.currentTimeMillis() +
                                ACCOUNT_EMPTY_COOLDOWN_MS
                    }
                    ensureToken(adult)
                }
            } else {
                ensureToken(adult)
            }
        }
    }

    private fun ensureToken(adult: Boolean = false) {
        if (bearerOf(adult).isNotEmpty()) return
        // Single-flight: penunggu membaca ulang bearer
        // di dalam kunci, visitor-login/akun hanya sekali.
        synchronized(tokenLockOf(adult)) {
            if (bearerOf(adult).isNotEmpty()) return
            ensureTokenLocked(adult)
        }
    }

    /** Badan ensureToken; pemanggil memegang kunci mode. */
    private fun ensureTokenLocked(adult: Boolean) {
        val generation = tokenGeneration
        // Token akun server dulu (login env Koyeb pemilik);
        // kosong/gagal = visitor persis perilaku lama.
        val emptyUntil =
            if (adult) accountAdultEmptyUntil else accountEmptyUntil
        if (System.currentTimeMillis() >= emptyUntil) {
            val akun = runCatching {
                accountTokenProvider(adult, false)
            }.getOrDefault("")
            if (akun.isNotEmpty() && generation == tokenGeneration) {
                setAccountBearer(adult, akun)
                return
            }
            if (adult) {
                accountAdultEmptyUntil =
                    System.currentTimeMillis() +
                        ACCOUNT_EMPTY_COOLDOWN_MS
            } else {
                accountEmptyUntil =
                    System.currentTimeMillis() +
                        ACCOUNT_EMPTY_COOLDOWN_MS
            }
        }
        request(
            S.P_VISITOR,
            "POST",
            "{}",
            adult = adult,
            expectedGeneration = generation
        )
        if (bearerOf(adult).isEmpty()) {
            request(
                S.P_TAB,
                adult = adult,
                expectedGeneration = generation
            )
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** Angka JSON (Number/String), null bila tidak ada. */
    private fun longOf(node: JSONObject, key: String): Long? = when (val v = node.opt(key)) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull()
        else -> null
    }

    private fun intOf(node: JSONObject, vararg keys: String): Int? {
        for (key in keys) {
            longOf(node, key)?.let { return it.toInt() }
        }
        return null
    }

    /** Id JSON (resourceId/id), kosong bila tidak ada. */
    private fun idOf(node: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val text = node.optString(key)
                .ifEmpty { node.opt(key)?.toString().orEmpty() }
            if (text.isNotEmpty() && text != "null") return text
        }
        return ""
    }

    private fun addCaptions(arr: JSONArray?, out: MutableList<Caption>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_CAPTIONS) return
            val c = arr.optJSONObject(i) ?: continue
            // Caption dummy <=50 byte (klien terminal upstream,
            // website 0.20.289) tidak menempati pilihan
            // subtitle Indonesia.
            val dummy = Logic.captionDummy(
                longOf(c, "size"),
                longOf(c, "fileSize"),
                longOf(c, "captionSize")
            )
            if (dummy) continue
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

    private fun subjectItems(
        raw: List<JSONObject>,
        provider: String,
        adult: Boolean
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
            // Upstream mencampur anime hentai/ecchi ke hasil
            // mode biasa tanpa flag dewasa (laporan pemilik
            // 2026-12-31): deteksi judul/genre/tag/deskripsi
            // di sini menutup pencarian perangkat, H5, dan
            // katalog dewasa sekaligus. Mode biasa membuang,
            // mode dewasa menandai adult=true.
            val genre = item.optString("genre")
            val detected = Logic.isAdultSubject(
                title = title,
                genre = genre,
                tags = subjectStructured(item),
                description = item.optString("description")
                    .ifEmpty { item.optString("introduction") }
                    .ifEmpty { item.optString("intro") },
                flagged = item.optBoolean("isPornographic") ||
                    item.optBoolean("adult")
            )
            if (!adult && detected) continue
            out.add(
                CatalogItem(
                    id = id, title = title,
                    type = if (item.optInt("subjectType") in listOf(2, 7)) {
                        "series"
                    } else "movie",
                    poster = if (Logic.isHttpUrl(cover)) cover else "",
                    year = item.optString("releaseDate").take(4),
                    genre = genre,
                    rating = item.optString("imdbRatingValue"),
                    detailPath = item.optString("detailPath")
                        .ifEmpty { slug }.ifEmpty { id },
                    provider = provider, adult = adult || detected,
                    indonesianDub = Logic.isIndonesianVariant(title)
                ),
            )
        }
        return out
    }

    /**
     * Field terstruktur subject (tags/kategori/classify/
     * rating umur) digabung satu teks untuk deteksi dewasa,
     * persis daftar field server web. Bentuk upstream bisa
     * string, array string/objek, atau objek name/title.
     */
    private fun subjectStructured(item: JSONObject): String = listOf(
        "tags",
        "tag",
        "category",
        "categories",
        "classify",
        "classification",
        "ageRating",
        "contentRating"
    ).joinToString(" ") { field -> subjectFieldText(item, field) }

    private fun subjectFieldText(item: JSONObject, field: String): String {
        val arr = item.optJSONArray(field)
        val obj = item.optJSONObject(field)
        return when {
            arr != null -> (0 until arr.length()).joinToString(" ") { i ->
                val el = arr.optJSONObject(i)
                if (el == null) {
                    arr.optString(i)
                } else {
                    el.optString("name").ifEmpty { el.optString("title") }
                }
            }
            obj != null ->
                obj.optString("name").ifEmpty { obj.optString("title") }
            else -> item.optString(field)
        }
    }

    /**
     * Pencarian dewasa upstream dari perangkat (IP Indonesia),
     * sama jalur mobileSearch server web dengan header mode 0.
     */
    fun adultSearch(
        query: String, page: Int, provider: String = Logic.FILM_PROVIDER,
    ): List<CatalogItem> {
        ensureToken(adult = true)
        val body = JSONObject()
            .put("page", page.coerceIn(1, 50))
            .put("perPage", 50)
            .put("keyword", query.take(100))
            .toString()
        val data = Logic.requireMobileData(request(
            S.P_SEARCH,
            "POST", body, adult = true,
        ))
        return subjectItems(deepSubjects(data), provider, adult = true)
    }

    /**
     * Pencarian upstream dari perangkat (IP pengguna, jalur
     * mobile yang ditolak IP datacenter server): pelengkap
     * pencarian server supaya varian "... [Indonesian]"
     * yang tampil tersendiri di aplikasi upstream ikut
     * ditemukan, lalu menyatu satu kartu bertanda Dub
     * Indonesia. Kegagalan jalur pelengkap ini tidak
     * mengosongkan hasil server (ditangkap pemanggil).
     */
    fun deviceSearch(query: String, page: Int, provider: String = Logic.FILM_PROVIDER): List<CatalogItem> {
        ensureToken(adult = false)
        val body = JSONObject()
            .put("page", page.coerceIn(1, 50))
            .put("perPage", 20)
            .put("keyword", query.take(100))
            .toString()
        val data = Logic.requireMobileData(
            request(
                S.P_SEARCH,
                "POST",
                body,
                adult = false
            )
        )
        return subjectItems(deepSubjects(data), provider, adult = false)
    }

    /**
     * Pencarian normal H5 dari perangkat, persis website
     * yang terbukti di perangkat pemilik 2026-12-31 11:02
     * (Attack on Titan S1... Dub Indonesia teratas):
     * POST subject/search perPage 20 dari IP pengguna,
     * header H5 sama jalur sumber. Pencarian mobile saja
     * tidak mengembalikan subject series utama di aplikasi.
     */
    fun h5Search(query: String, page: Int): List<CatalogItem> {
        val body = JSONObject()
            .put("keyword", query.take(100))
            .put("page", page.coerceIn(1, 50))
            .put("perPage", 20)
            .toString()
        for (host in listOf(S.H5HOST0, S.H5HOST1, S.H5HOST2)) {
            val items = h5SearchAttempt(host, body)
            if (items != null) return items
        }
        throw IllegalStateException(Logic.GENERIC_ERROR)
    }

    private fun h5SearchAttempt(
        host: String,
        body: String,
        withoutBearer: Boolean = false
    ): List<CatalogItem>? {
        val generation = tokenGeneration
        val usedBearer = if (withoutBearer) "" else h5Bearer
        val builder = Request.Builder().url(host + S.P_H5_SEARCH)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("X-Request-Lang", "id")
            .header("X-Client-Info", "{\"timezone\":\"Asia/Kolkata\"}")
            // Ejaan X-No-High-* search vs stream berbeda
            // sejak lama; tidak diseragamkan tanpa bukti
            // live perangkat (catatan 0.1.77).
            .header("X-No-High-Restrict", "1")
        if (usedBearer.isNotEmpty()) {
            builder.header("Authorization", "Bearer $usedBearer")
        } else {
            builder.header("X-Client-Token", h5ClientToken())
        }
        builder.post(body.toRequestBody("application/json".toMediaType()))
        val (items, code) = try {
            withTrackedCall(client.newCall(builder.build())) { resp ->
                h5SearchParse(resp, generation)
            }
        } catch (_: Exception) {
            null to 0
        }
        // Bearer H5 basi: kosongkan, ulangi sekali tanpa
        // bearer (client-token lokal), budget sekali.
        val stale = items == null && Logic.h5StaleBearerRetry(
            code,
            usedBearer.isNotEmpty(),
            withoutBearer
        )
        if (stale && h5Bearer == usedBearer) h5Bearer = ""
        return if (stale) {
            h5SearchAttempt(host, body, withoutBearer = true)
        } else {
            items
        }
    }

    private fun h5SearchParse(
        resp: okhttp3.Response,
        generation: Int
    ): Pair<List<CatalogItem>?, Int> {
        resp.header("x-user")?.let { xUser ->
            val token = runCatching {
                JSONObject(xUser).optString("token")
            }.getOrDefault("")
            if (token.isNotEmpty() && generation == tokenGeneration) {
                h5Bearer = token
            }
        }
        val root = runCatching {
            JSONObject(HttpGuard.readBodyCapped(resp, Api.MAX_BODY_BYTES) ?: "")
        }.getOrNull()
        val data = root?.optJSONObject("data")
        val items = if (resp.isSuccessful &&
            root?.optInt("code") == 0 && data != null
        ) {
            subjectItems(deepSubjects(data), Logic.FILM_PROVIDER, adult = false)
        } else {
            null
        }
        return items to resp.code
    }

    // Modul feed beranda provider terakhir (chip dinamis
    // sinkron harian, nama modul apa adanya dari provider).
    @Volatile
    var feedSections: List<Pair<String, String>> = emptyList()
        private set

    // Modul feed dewasa (tabId=9) terpisah: chip Mode
    // Dewasa mengikuti etalase asli provider hari ini,
    // bukan daftar statis itu-itu saja (pemilik
    // 2027-01-01), dan tidak menyeberang ke mode normal.
    @Volatile
    var adultFeedSections: List<Pair<String, String>> = emptyList()
        private set

    /**
     * Feed provider langsung dari perangkat (perintah
     * pemilik 2027-01-01): etalase tab-operating +
     * item-list per modul, tabId=0 normal / tabId=9 dewasa,
     * persis feedCatalog klien web. IP server ditolak
     * wilayah, IP perangkat pemilik diterima; server tetap
     * fallback pemanggil.
     */
    fun feedCatalog(
        tabId: Int,
        adult: Boolean,
        page: Int,
        provider: String = Logic.FILM_PROVIDER,
        sectionCode: String = ""
    ): List<CatalogItem> {
        val p = page.coerceIn(1, 50)
        ensureToken(adult = adult)
        val raw = ArrayList<JSONObject>()
        val tab = request(
            S.P_TAB9 + "$p&pageSize=24&tabId=$tabId",
            adult = adult
        )
        if (tab != null) {
            raw.addAll(deepSubjects(tab))
            val modules = feedModules(tab)
            if (modules.any { it.second.isNotEmpty() }) {
                val chips = modules.filter { it.second.isNotEmpty() }
                    .map { "feed:${it.first}" to it.second }
                if (adult) adultFeedSections = chips else feedSections = chips
            }
            val codes = if (sectionCode.isNotEmpty()) {
                listOf(sectionCode.take(Logic.FEED_CODE_MAX))
            } else {
                modules.take(6).map { it.first }
            }
            for (tabCode in codes) {
                val body = JSONObject()
                    .put("tabId", tabId).put("tabCode", tabCode)
                    .put("page", p).put("perPage", 50)
                    .toString()
                val data = request(
                    S.P_ITEM,
                    "POST",
                    body,
                    adult = adult
                )
                raw.addAll(deepSubjects(data))
            }
        }
        val items = subjectItems(raw, provider, adult = adult)
            .toMutableList()
        // Pelengkap kata hanya etalase tipis: etalase
        // penuh tidak ditimpa pencarian kata yang sama
        // tiap hari; modul spesifik murni etalase asli.
        if (adult && sectionCode.isEmpty() && items.size < 24) {
            adultSupplement(items, p, provider)
        }
        return items
    }

    /** Modul (tabCode, nama) dari respons tab-operating. */
    private fun feedModules(tab: JSONObject): List<Pair<String, String>> {
        val modules = ArrayList<Pair<String, String>>()
        fun walk(node: Any?, depth: Int) {
            if (node == null || depth > 8 || modules.size >= Logic.FEED_MODULES_MAX) return
            when (node) {
                is JSONArray -> for (i in 0 until node.length()) {
                    walk(node.opt(i), depth + 1)
                }
                is JSONObject -> {
                    val code = node.optString("tabCode")
                        .ifEmpty { node.optString("opCode") }
                    if (code.isNotEmpty() &&
                        modules.none { it.first == code }
                    ) {
                        val name = listOf(
                            "moduleName",
                            "tabName",
                            "name",
                            "title"
                        ).firstNotNullOfOrNull {
                            node.optString(it).trim().ifEmpty { null }
                        }.orEmpty().take(Logic.FEED_NAME_MAX)
                        modules.add(code to name)
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        walk(node.opt(keys.next()), depth + 1)
                    }
                }
            }
        }
        walk(tab, 0)
        return modules
    }

    /** Pelengkap pencarian kata kunci katalog dewasa. */
    private fun adultSupplement(items: MutableList<CatalogItem>, page: Int, provider: String) {
        val seen = items.map { it.id }.toHashSet()
        var supplementError: Exception? = null
        for (q in listOf("hentai", "vivamax", "ullu", "erotic")) {
            val found = runCatching { adultSearch(q, page, provider) }
                .onFailure { supplementError = it as? Exception }
                .getOrDefault(emptyList())
            items.addAll(found.filter { seen.add(it.id) })
        }
        // Etalase gagal dan semua pelengkap gagal: error
        // jaringan, bukan katalog kosong tanpa Coba lagi.
        val supplementFailure = supplementError
        if (items.isEmpty() && supplementFailure != null) {
            throw supplementFailure
        }
    }

    /** Katalog dewasa upstream (Midnight, tabId=9). */
    fun adultCatalog(
        page: Int,
        provider: String = Logic.FILM_PROVIDER,
        sectionCode: String = ""
    ): List<CatalogItem> =
        feedCatalog(9, true, page, provider, sectionCode)

    /** Feed beranda normal upstream (tabId=0) dari perangkat. */
    fun normalCatalog(
        page: Int,
        provider: String = Logic.FILM_PROVIDER,
        sectionCode: String = ""
    ): List<CatalogItem> = feedCatalog(0, false, page, provider, sectionCode)

    // Bearer H5 terpisah dari bearer mobile, sama website.
    @Volatile private var h5Bearer: String = ""

    private data class Req(
        val dub: Dub,
        val se: Int,
        val ep: Int,
        val adult: Boolean,
        val provider: String,
        val detailPath: String,
        // Label season alternatif chunk (relatif/absolut)
        // untuk pencocokan episode resource/detector;
        // 0 = tanpa alternatif. Nomor minta tetap [se].
        val altSe: Int = 0
    )

    private data class Raw(
        val url: String,
        val quality: Int,
        val codec: String,
        val signCookie: String
    )

    private class Sink {
        val out = ArrayList<PlaySource>()
        val caps = ArrayList<Caption>()
        // Id stream/resource episode ini untuk berburu
        // caption menyusul bila extCaptions kosong/tanpa
        // Indonesia (paritas caption hunt website).
        val streamIds = ArrayList<String>()
        val resourceIds = ArrayList<String>()

        // Ep absolut chunk dari label resource dub ini,
        // petunjuk jalur TV server (0 = tidak ada).
        var absEp = 0
        var diag = SourceDiag()
    }

    private data class DubResult(
        val dub: Dub,
        val sources: List<PlaySource>,
        val captions: List<Caption>,
        val streamIds: List<String>,
        val resourceIds: List<String>,
        val diag: SourceDiag = SourceDiag(),
        val absEp: Int = 0
    )

    private fun h5Parse(
        resp: okhttp3.Response,
        generation: Int
    ): Pair<List<JSONObject>, Int> {
        resp.header("x-user")?.let { xUser ->
            try {
                val token = JSONObject(xUser).optString("token")
                if (token.isNotEmpty() &&
                    generation == tokenGeneration
                ) {
                    h5Bearer = token
                }
            } catch (_: Exception) {
                // abaikan
            }
        }
        val root = try {
            JSONObject(HttpGuard.readBodyCapped(resp, Api.MAX_BODY_BYTES) ?: "")
        } catch (_: Exception) {
            null
        }
        val streams = root?.optJSONObject("data")?.optJSONArray("streams")
        val found = if (streams == null) {
            emptyList()
        } else {
            (0 until streams.length()).mapNotNull { streams.optJSONObject(it) }
        }
        return found to resp.code
    }

    private fun h5Attempt(
        url: String,
        withoutBearer: Boolean = false
    ): List<JSONObject> {
        val generation = tokenGeneration
        val usedBearer = if (withoutBearer) "" else h5Bearer
        val h5Client = http.newBuilder()
            .connectTimeout(H5_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(H5_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(H5_TIMEOUT_SEC + 1, TimeUnit.SECONDS)
            .build()
        val builder = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("X-Request-Lang", "id")
            .header("X-Client-Info", "{\"timezone\":\"Asia/Kolkata\"}")
            .header("X-No-High-Risk-Restrict", "1")
        if (usedBearer.isNotEmpty()) {
            builder.header("Authorization", "Bearer $usedBearer")
        } else {
            builder.header("X-Client-Token", h5ClientToken())
        }
        var found = emptyList<JSONObject>()
        var code = 0
        try {
            withTrackedCall(h5Client.newCall(builder.build())) { resp ->
                val parsed = h5Parse(resp, generation)
                found = parsed.first
                code = parsed.second
            }
        } catch (_: Exception) {
            // coba host/endpoint berikut
        }
        // Bearer H5 basi: kosongkan, ulangi sekali tanpa
        // bearer (client-token lokal), budget sekali.
        if (found.isEmpty() && Logic.h5StaleBearerRetry(
                code,
                usedBearer.isNotEmpty(),
                withoutBearer
            )
        ) {
            if (h5Bearer == usedBearer) h5Bearer = ""
            return h5Attempt(url, withoutBearer = true)
        }
        return found
    }

    /** Jalur H5 website: download/play dari IP perangkat. */
    private fun h5Streams(req: Req, slug: String): List<JSONObject> {
        val q = "subjectId=${enc(req.dub.id)}&se=${req.se}&ep=${req.ep}" +
            "&detailPath=${enc(slug)}" +
            "&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
        val hosts = listOf(S.H5HOST0, S.H5HOST1, S.H5HOST2)
        val urls = listOf("download", "play").flatMap { endpoint ->
            hosts.flatMap { h ->
                listOf(0, 1).map { signType ->
                    "$h" + S.P_H5 + "$endpoint?$q" +
                        "&streamSignType=$signType"
                }
            }
        }
        var found = emptyList<JSONObject>()
        if (slug.isNotEmpty()) {
            for (url in urls) {
                if (resolverCancelled()) break
                found = h5Attempt(url)
                if (found.isNotEmpty()) break
            }
        }
        return found
    }

    private fun rememberId(into: MutableList<String>, node: JSONObject) {
        val id = node.optString("id")
            .ifEmpty { node.opt("id")?.toString().orEmpty() }
        if (id.isNotEmpty() && id != "null" && id !in into) {
            into.add(id)
        }
    }

    /** Stream vipLocked pratinjau tersaring: false. */
    private fun streamVipLocked(stream: JSONObject): Boolean =
        stream.optBoolean("vipLocked") ||
            stream.optString("vipLocked") == "true"

    private fun addStream(req: Req, sink: Sink, stream: JSONObject) {
        // Stream vipLocked = pratinjau 15 menit (referensi
        // AllForU membaca field ini; pemilik 2027-01-02
        // akun sama penuh di resmi, 15:02 di sini). Jangan
        // tampilkan sebagai film penuh: resource isVip/H5
        // yang membawa versi penuh.
        if (streamVipLocked(stream)) {
            return
        }
        rememberId(sink.streamIds, stream)
        val qualities = stream.optString("resolutions").split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..Logic.MAX_RES }
            .distinct()
            .take(20)
        for (q in qualities.ifEmpty { listOf(0) }) {
            val raw = Raw(
                stream.optString("url"),
                q,
                stream.optString("codecName"),
                stream.optString("signCookie")
            )
            addSource(req, sink, raw)
        }
        addCaptions(stream.optJSONArray("extCaptions"), sink.caps)
    }

    private fun addSource(req: Req, sink: Sink, raw: Raw) {
        val lower = raw.url.lowercase()
        // Saringan placeholder/notice sempit satu helper
        // dengan website 0.20.289 (Logic.isBlockedSourceUrl).
        val blocked = Logic.isBlockedSourceUrl(raw.url, S.CDN_BLOCK)
        if (sink.out.size < MAX_SOURCES_PER_DUB &&
            Logic.isHttpUrl(raw.url) &&
            !blocked
        ) {
            val ext = lower.substringBefore("?").substringAfterLast(".", "")
            sink.out.add(
                PlaySource(
                    raw.url,
                    req.dub.label,
                    raw.quality,
                    raw.codec,
                    ext,
                    "browser",
                    raw.signCookie,
                    req.provider
                )
            )
        }
    }

    private fun episodeOk(item: JSONObject, req: Req): Boolean {
        val raw = item.opt("episode") ?: item.opt("ep")
        val text = if (raw == null || raw == JSONObject.NULL) {
            null
        } else {
            raw.toString()
        }
        return Logic.episodeMatchesAlt(text, req.se, req.ep, req.altSe)
    }

    private fun detectorItem(req: Req, sink: Sink, detector: JSONObject) {
        val resolutions = detector.optJSONArray("resolutionList")
        if (resolutions != null) {
            for (j in 0 until resolutions.length()) {
                val res = resolutions.optJSONObject(j) ?: continue
                if (episodeOk(res, req)) {
                    val url = res.optString("resourceLink")
                        .ifEmpty { res.optString("url") }
                    val quality = res.optInt(
                        "resolution",
                        detector.optInt("resolution")
                    )
                    addSource(req, sink, Raw(url, quality, res.optString("codecName"), ""))
                }
            }
        }
        if (episodeOk(detector, req)) {
            addSource(req, sink, Raw(detector.optString("downloadUrl"), 0, "", ""))
        }
    }

    /** Detector subject-api/get: resolusi lengkap di luar resource. */
    private fun detectorSources(req: Req, sink: Sink) {
        val path = S.P_GET +
            "?subjectId=${enc(req.dub.id)}&detail=1"
        val det = request(path, adult = req.adult)
        val detectors = det?.optJSONArray("resourceDetectors")
        if (detectors != null) {
            sink.diag += SourceDiag(detector = detectors.length())
            for (i in 0 until detectors.length()) {
                val detector = detectors.optJSONObject(i) ?: continue
                detectorItem(req, sink, detector)
            }
        }
    }

    /** play-info/v2 DASH terbukti; true bila ada h264. */
    private fun playInfoSources(req: Req, sink: Sink, extra: String): Boolean {
        val path = S.P_PLAY +
            "?subjectId=${enc(req.dub.id)}&se=${req.se}&ep=${req.ep}$extra"
        // Identitas minimal + alamat ditahan lebih dulu:
        // identitas penuh dijawab pratinjau 15 menit untuk
        // sebagian judul walau token akun valid (pemilik
        // 2027-01-02; minimal terbukti penuh di perangkat
        // pemilik). Kosong/gagal ATAU semua stream minimal
        // vipLocked jatuh ke identitas normal terbukti:
        // stream pratinjau tersaring habis bukan bukti
        // identitas minimal menang. Normal hanya dipakai
        // bila membawa stream bebas; judul yang jalan
        // dengan minimal tidak berubah.
        fun streamsOf(play: JSONObject?): List<JSONObject> {
            val arr = play?.optJSONArray("streams")
                ?: return emptyList()
            return (0 until arr.length())
                .mapNotNull { arr.optJSONObject(it) }
        }
        var streams = streamsOf(
            request(path, adult = req.adult, minimalIdentity = true)
        )
        if (Logic.needsNormalIdentityFallback(
                streams.map { streamVipLocked(it) }
            )
        ) {
            val normal = streamsOf(request(path, adult = req.adult))
            if (normal.any { !streamVipLocked(it) } ||
                streams.isEmpty()
            ) {
                streams = normal
            }
        }
        var h264 = false
        sink.diag += SourceDiag(playInfo = streams.size)
        for (stream in streams) {
            addStream(req, sink, stream)
            if (streamVipLocked(stream)) continue
            val codec = stream.optString("codecName")
            if (codec.contains("h264", true) || codec.contains("avc", true)) {
                h264 = true
            }
        }
        return h264
    }

    /** resource/v2 mp4 + extCaptions episode ini. */
    private fun resourceSources(req: Req, sink: Sink) {
        // Parameter isVip/pagerMode referensi AllForU:
        // tanpa ini resource judul terkunci kosong/
        // pratinjau, dengan ini file penuh (akun gratis
        // resmi terbukti penuh di aplikasi resmi).
        val base = S.P_RES +
            "?subjectId=${enc(req.dub.id)}&se=${req.se}&ep=${req.ep}"
        val path = base +
            "&page=1&perPage=8&all=0&startPosition=1" +
            "&endPosition=1&pagerMode=2&resolution=" +
            "&epFrom=&epTo=&isVip=true"
        var res = request(path, adult = req.adult)
        if ((res?.optJSONArray("list")?.length() ?: 0) == 0) {
            // Parameter isVip/pagerMode mengosongkan
            // resource sebagian judul chunk (Dunia
            // Terbalik 2027-01-02 rs0: label ep absolut
            // + mp4/caption hilang). Ulang bentuk polos
            // terbukti pra-0.1.72; judul terkunci yang
            // terisi isVip tidak berubah.
            res = request(base, adult = req.adult)
        }
        val list = res?.optJSONArray("list")
        if (list != null) {
            sink.diag += SourceDiag(resource = list.length())
            // Petunjuk ep absolut chunk buat jalur TV
            // server, dari label semua item resource
            // (termasuk yang tersaring episode UI).
            val labels = (0 until list.length()).mapNotNull { i ->
                val item = list.optJSONObject(i)
                    ?: return@mapNotNull null
                val rawEp = item.opt("episode") ?: item.opt("ep")
                val rawSe = item.opt("se") ?: item.opt("season")
                (rawEp?.toString() to rawSe?.toString())
            }
            val abs = Logic.absoluteEpisodeOf(labels, req.se, req.ep)
            if (abs > 0 && (sink.absEp == 0 || abs < sink.absEp)) {
                sink.absEp = abs
            }
            val chosen = ArrayList<JSONObject>()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                if (episodeOk(item, req)) {
                    chosen.add(item)
                    val url = item.optString("resourceLink")
                        .ifEmpty { item.optString("url") }
                    // signCookie item diteruskan sama server/
                    // web: register-source proksi membutuhkannya.
                    val raw = Raw(url, item.optInt("resolution"), "", item.optString("signCookie"))
                    addSource(req, sink, raw)
                    addCaptions(item.optJSONArray("extCaptions"), sink.caps)
                    rememberId(sink.resourceIds, item)
                }
            }
            recoverPlaceholder(req, sink, chosen)
        }
    }

    /**
     * Pemulihan placeholder resource-position/v2
     * (klien terminal upstream, website 0.20.289): item terpilih
     * yang URL-nya klip placeholder/notice dipulihkan
     * maks 2 per dub, bukan dibuang jadi sumber kosong.
     * failUrl hanya dikirim ke API upstream, tidak ke
     * log; hasil hanya diterima validasi
     * Logic.resourcePositionRecovered (id + se/ep
     * persis, https, bukan placeholder lagi).
     */
    private fun recoverPlaceholder(req: Req, sink: Sink, chosen: List<JSONObject>) {
        var tried = 0
        for (item in chosen) {
            if (tried >= 2) break
            val failUrl = item.optString("resourceLink")
                .ifEmpty { item.optString("downloadUrl") }
                .ifEmpty { item.optString("url") }
            val resourceId = idOf(item, "resourceId", "id")
            val blocked = Logic.isBlockedSourceUrl(failUrl, S.CDN_BLOCK)
            if (failUrl.isEmpty() || resourceId.isEmpty() || !blocked) continue
            tried++
            val path = S.P_RES_POS +
                "?subjectId=${enc(req.dub.id)}" +
                "&resourceId=${enc(resourceId)}" +
                "&failUrl=${enc(failUrl)}" +
                "&failCode=404&resourceNum=0&isVip=true"
            val data = request(path, adult = req.adult) ?: continue
            val nodes = resourceNodesOf(data)
            val candidates = nodes.map { candidateOf(it) }
            val want = ResourceWant(
                resourceId,
                req.se,
                req.ep,
                altSe = req.altSe,
                altEp = sink.absEp,
                quality = item.optInt("resolution"),
                signCookie = item.optString("signCookie"),
                cdnBlock = S.CDN_BLOCK
            )
            val got = Logic.resourcePositionRecovered(candidates, want) ?: continue
            addSource(req, sink, Raw(got.url, got.quality, "", got.signCookie))
            val node = nodes.firstOrNull { candidate ->
                candidate.optString("resourceLink") == got.url ||
                    candidate.optString("downloadUrl") == got.url ||
                    candidate.optString("url") == got.url
            }
            addCaptions(node?.optJSONArray("extCaptions"), sink.caps)
            addCaptions(node?.optJSONArray("captions"), sink.caps)
        }
    }

    /** Node kandidat respons resource-position (objek/list). */
    private fun resourceNodesOf(data: JSONObject): List<JSONObject> {
        val nodes = ArrayList<JSONObject>()
        nodes.add(data)
        data.optJSONObject("resource")?.let { nodes.add(it) }
        data.optJSONObject("data")?.let { nodes.add(it) }
        for (key in listOf("list", "resources")) {
            val arr = data.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { nodes.add(it) }
            }
        }
        return nodes
    }

    private fun candidateOf(node: JSONObject): ResourceCandidate {
        val url = node.optString("resourceLink").ifEmpty { node.optString("downloadUrl") }
            .ifEmpty { node.optString("url") }
        val id = idOf(node, "resourceId", "id")
        return ResourceCandidate(
            id,
            intOf(node, "se", "season"),
            intOf(node, "ep", "episode"),
            url,
            node.optInt("resolution"),
            node.optString("signCookie")
        )
    }

    private fun dubSources(
        req: Req,
        onPartial: (List<PlaySource>, List<Caption>) -> Unit = { _, _ -> }
    ): DubResult {
        val sink = Sink()
        // Delta tiap tahap selesai (detector/play-info/resource/
        // H5) langsung dilaporkan: sumber tampil satu-satu,
        // tidak menunggu dub ini apalagi semua dub selesai
        // (pemilik 2026-12-30 15:52).
        var emittedSources = 0
        var emittedCaptions = 0
        fun emit() {
            if (sink.out.size == emittedSources &&
                sink.caps.size == emittedCaptions
            ) {
                return
            }
            val deltaSources = sink.out.drop(emittedSources)
            val deltaCaptions = sink.caps.drop(emittedCaptions)
            emittedSources = sink.out.size
            emittedCaptions = sink.caps.size
            onPartial(deltaSources, deltaCaptions)
        }
        detectorSources(req, sink)
        emit()
        if (!playInfoSources(req, sink, "")) {
            emit()
            val extra = "&supportCodecs%5Bh264%5D=1&supportCodecs%5Bhevc%5D=0"
            playInfoSources(req, sink, extra)
        }
        emit()
        resourceSources(req, sink)
        emit()
        // H5 cadangan hanya bila belum ada jalur terbukti
        // DASH/HLS: mp4 saja berarti ditolak 428 di proksi.
        val hasProven = sink.out.any {
            it.ext.lowercase() == "mpd" || it.ext.lowercase() == "m3u8"
        }
        if (!hasProven) {
            val slug = req.dub.detailPath.ifEmpty { req.detailPath }
            val h5Found = h5Streams(req, slug)
            sink.diag += SourceDiag(h5 = h5Found.size)
            for (stream in h5Found) {
                addStream(req, sink, stream)
            }
            emit()
        }
        return DubResult(
            req.dub, sink.out, sink.caps,
            sink.streamIds, sink.resourceIds, sink.diag,
            sink.absEp
        )
    }

    /**
     * Berburu caption Indonesia menyusul, paritas caption
     * hunt website (pemilik 2026-12-31: Original Audio
     * tidak ada sumber subtitle): extCaptions play-info/
     * resource kosong atau hanya bahasa lain, caption
     * Indonesia diambil dari endpoint caption per-stream
     * lintas dub (Original dulu). Berhenti begitu
     * Indonesia ketemu; percobaan dibatasi supaya judul
     * tanpa subtitle sama sekali tidak menggantung.
     */
    private fun huntPaths(
        request: SourceRequest,
        results: List<DubResult>
    ): List<String> {
        val ordered = results.sortedBy {
            Logic.captionHuntDubRank(it.dub.label)
        }
        val paths = ArrayList<String>()
        // Per dub tuntas dulu (stream + resource) sebelum dub
        // berikut: dulu semua jalur stream semua dub mengisi
        // cap 24 percobaan, jalur resource Original Audio
        // tidak pernah dicoba bila ada 2+ dub berstream.
        for (result in ordered) {
            for (streamId in result.streamIds.take(MAX_HUNT_STREAMS)) {
                paths.add(
                    S.P_CAP_STREAM + "?subjectId=${enc(result.dub.id)}" +
                        "&streamId=${enc(streamId)}"
                )
                paths.add(
                    S.P_CAP_EXT + "?subjectId=${enc(result.dub.id)}" +
                        "&resourceId=${enc(streamId)}"
                )
                paths.add(
                    S.P_CAP_EXT + "?subjectId=${enc(result.dub.id)}" +
                        "&resourceId=${enc(streamId)}" +
                        "&episode=${request.ep}"
                )
            }
            for (resourceId in result.resourceIds.take(MAX_HUNT_STREAMS)) {
                paths.add(
                    S.P_CAP_EXT + "?subjectId=${enc(result.dub.id)}" +
                        "&resourceId=${enc(resourceId)}"
                )
                paths.add(
                    S.P_CAP_EXT + "?subjectId=${enc(result.dub.id)}" +
                        "&resourceId=${enc(resourceId)}" +
                        "&episode=${request.ep}"
                )
            }
        }
        return paths.distinct().take(MAX_HUNT_ATTEMPTS)
    }

    /** Gabung hasil buruan; true bila Indonesia ketemu. */
    private fun mergeHunted(
        found: MutableList<Caption>,
        caps: List<Caption>
    ): Boolean {
        for (cap in caps) {
            if (found.none { it.url == cap.url }) found.add(cap)
        }
        return found.any { Logic.isIndonesianCaption(it.lang) }
    }

    private fun huntOne(
        request: SourceRequest,
        path: String
    ): List<Caption> {
        val caps = ArrayList<Caption>()
        val data = request(path, adult = request.adult)
        if (data != null) {
            addCaptions(data.optJSONArray("extCaptions"), caps)
            addCaptions(data.optJSONArray("captions"), caps)
        }
        return caps
    }

    private fun huntCaptions(
        request: SourceRequest,
        results: List<DubResult>,
        existing: List<Caption>
    ): List<Caption> {
        val attempts = huntPaths(request, results)
        if (attempts.isEmpty()) return emptyList()
        val found = ArrayList<Caption>()
        found.addAll(existing)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val done = java.util.concurrent.ExecutorCompletionService<List<Caption>>(pool)
        val futures = attempts.map { path ->
            done.submit { huntOne(request, path) }
        }
        // Hasil yang selesai duluan dipanen duluan, total
        // dibatasi anggaran: percobaan lambat di urutan awal
        // tidak menahan hasil yang sudah tiba, dan buruan
        // tidak menahan autoplay tanpa batas di jaringan
        // lambat (tiap percobaan bisa 3 host x 30 detik).
        val startMs = System.currentTimeMillis()
        var remaining = futures.size
        var searching = true
        while (remaining > 0 && searching) {
            val budget = Logic.captionHuntRemainingMs(
                startMs,
                System.currentTimeMillis()
            )
            val future = if (budget <= 0) {
                null
            } else {
                runCatching {
                    done.poll(budget, java.util.concurrent.TimeUnit.MILLISECONDS)
                }.getOrNull()
            }
            if (future == null) {
                searching = false
            } else {
                remaining--
                val caps = runCatching { future.get() }
                    .getOrDefault(emptyList())
                searching = !mergeHunted(found, caps)
            }
        }
        futures.forEach { it.cancel(true) }
        pool.shutdownNow()
        return found.drop(existing.size)
    }

    data class DeviceDetail(
        val type: String,
        val episodes: List<Episode>,
        val dubs: List<Dub>,
    )

    private fun deviceDubs(data: JSONObject): List<Dub> {
        val arr = data.optJSONArray("dubs") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val d = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = d.optString("subjectId")
                .ifEmpty { d.optString("id") }
            if (id.isEmpty()) {
                null
            } else {
                Dub(
                    id,
                    d.optString("lanName")
                        .ifEmpty { d.optString("language") }
                        .ifEmpty { d.optString("lan") }
                        .ifEmpty { d.optString("label") },
                    d.optString("detailPath"),
                    Logic.FILM_PROVIDER
                )
            }
        }.distinctBy { it.id }.take(MAX_DUBS)
    }

    private fun addSeason(
        season: JSONObject,
        into: MutableList<Episode>,
    ) {
        val se = season.optInt("se", 1).coerceIn(0, MAX_SEASONS)
        val maxEp = season.optInt("maxEp", 0)
            .coerceIn(0, MAX_EP_PER_SEASON)
        val known = into.map { it.se to it.ep }.toHashSet()
        for (ep in 1..maxEp) {
            if (into.size < MAX_EPISODES && known.add(se to ep)) {
                into.add(Episode(se, ep, "S$se E$ep"))
            }
        }
    }

    private fun seasonEpisodes(
        sid: String,
        adult: Boolean,
        into: MutableList<Episode>,
    ) {
        val info = request(
            S.P_SEASON + "?subjectId=${enc(sid)}",
            adult = adult,
        )
        val seasons = info?.optJSONArray("seasons")
        if (seasons != null) {
            for (i in 0 until minOf(seasons.length(), MAX_SEASONS)) {
                seasons.optJSONObject(i)?.let { addSeason(it, into) }
            }
        }
    }

    private fun deviceEpisodes(
        detailId: String,
        adult: Boolean,
        isSeries: Boolean,
        subjectType: Int,
        dubs: List<Dub>,
    ): ArrayList<Episode> {
        val episodes = ArrayList<Episode>()
        val probe = isSeries || subjectType !in listOf(1, 2, 7)
        if (probe) seasonEpisodes(detailId, adult, episodes)
        if (probe && episodes.isEmpty()) {
            for (dub in dubs.take(3)) {
                seasonEpisodes(dub.id, adult, episodes)
                if (episodes.isNotEmpty()) break
            }
        }
        episodes.sortWith(
            compareBy<Episode> { it.se }.thenBy { it.ep }
        )
        if (isSeries && episodes.isEmpty()) {
            episodes.add(Episode(1, 1, "Episode 1"))
        }
        return episodes
    }

    /**
     * Detail dari perangkat, paritas browserDetail website:
     * detail server bisa episode/dub kosong (Attack on
     * Titan 2026-12-31) lalu sumber diminta se0/ep0 dan
     * Dub Indonesia hilang. IP perangkat diterima upstream.
     */
    fun deviceDetail(
        detailId: String,
        adult: Boolean,
    ): DeviceDetail? {
        var result: DeviceDetail? = null
        if (detailId.isNotEmpty() &&
            detailId.all { it.isDigit() }
        ) {
            ensureToken(adult)
            val raw = request(
                S.P_GET + "?subjectId=${enc(detailId)}&detail=1",
                adult = adult,
            )
            if (raw != null) {
                val data = raw.optJSONObject("subject")
                    ?: raw.optJSONObject("data") ?: raw
                val dubs = deviceDubs(data)
                val subjectType = data.optInt("subjectType", -1)
                val isSeries = subjectType == 2 || subjectType == 7
                val episodes = deviceEpisodes(
                    detailId, adult, isSeries, subjectType, dubs,
                )
                result = DeviceDetail(
                    if (isSeries || episodes.size > 1) {
                        "series"
                    } else {
                        "movie"
                    },
                    episodes,
                    dubs,
                )
            }
        }
        return result
    }

    /**
     * Sumber semua dub dari perangkat, paritas website:
     * detector + play-info (retry h264) + resource + H5.
     * Dulu hanya play-info+resource: judul yang play-info-nya
     * kosong tersisa 2 mp4 ditolak CDN 428, padahal website
     * dapat 7 sumber (pemilik 2026-12-30).
     */
    fun sources(request: SourceRequest): Pair<List<PlaySource>, List<Caption>> =
        sourcesProgressive(request) { _, _ -> }

    /**
     * Sama [sources], tapi delta tiap dub/tahap yang selesai
     * dilaporkan lewat [onPartial] dari thread pool (pemanggil
     * yang memindahkan ke UI). Dub diurutkan selectDubs (Dub/
     * Sub Indonesia dulu) sehingga parsial tercepat adalah
     * yang paling dicari; hasil akhir tetap urutan sortSources.
     */
    // Target retry sesudah nomor tujuan kosong: wakil
    // sendiri + nomor internal chunk berpenanda, label
    // absolut diterima saat retry relatif.
    private fun retryTargets(
        request: SourceRequest,
        wanted: List<Dub>
    ): List<Triple<Dub, Int, Int>> {
            val tried = wanted.map { it.id to request.se }.toSet()
        val retry = ArrayList<Triple<Dub, Int, Int>>()
        val rep = Dub(
            request.detailId,
            request.detailLabel.ifEmpty { "Original Audio" },
            request.detailPath,
            request.provider
        )
        if (request.detailId.isNotEmpty() &&
            wanted.none { it.id == request.detailId }
        ) {
            retry.add(
                Triple(
                    rep,
                    request.se,
                    Logic.chunkAltSeason(
                        rep,
                        request.detailId,
                        request.title,
                        request.se
                    )
                )
            )
        }
        // Retry nomor relatif: label absolut diterima
        // juga (alt = season tujuan).
        Logic.titleRemapSeason(request.title, request.se)
            ?.let { retry.add(Triple(rep, it, request.se)) }
        for (dub in wanted) {
            Logic.dubRemapSeason(dub, request.se)
                ?.let {
                    retry.add(Triple(dub, it, request.se))
                }
        }
        return retry.distinctBy { it.first.id to it.second }
            .filter { (it.first.id to it.second) !in tried }
    }

    private fun runPass(
        request: SourceRequest,
        targets: List<Triple<Dub, Int, Int>>,
        deadlineMs: Long,
        onPartial: (List<PlaySource>, List<Caption>) -> Unit
    ): List<DubResult> {
        if (targets.isEmpty()) return emptyList()
        val generation = resolverGenerationSeq.incrementAndGet()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val done = java.util.concurrent
            .ExecutorCompletionService<DubResult>(pool)
        val futures = targets.map { (dub, seUse, altSe) ->
            done.submit {
                resolverGeneration.set(generation)
                resolverDeadlineMs.set(deadlineMs)
                try {
                    val req = Req(
                        dub,
                        Logic.clampSeEp(seUse),
                        Logic.clampSeEp(request.ep),
                        request.adult,
                        request.provider,
                        request.detailPath,
                        altSe
                    )
                    dubSources(req, onPartial)
                } finally {
                    resolverGeneration.remove()
                    resolverDeadlineMs.remove()
                }
            }
        }
        val results = ArrayList<DubResult>()
        var remaining = futures.size
        var polling = true
        while (remaining > 0 && polling) {
            val waitMs = deadlineMs - System.currentTimeMillis()
            val future = if (waitMs <= 0L) {
                null
            } else {
                runCatching {
                    done.poll(
                        waitMs,
                        java.util.concurrent.TimeUnit.MILLISECONDS
                    )
                }.getOrNull()
            }
            if (future == null) {
                polling = false
            } else {
                remaining--
                runCatching { future.get() }.getOrNull()
                    ?.let { results.add(it) }
            }
        }
        if (remaining > 0) {
            cancelResolverGeneration(generation)
            futures.forEach { it.cancel(true) }
        }
        pool.shutdownNow()
        return results
    }

    private data class SourceCallbacks(
        val onDiag: (SourceDiag) -> Unit,
        val onAbsEp: (Int) -> Unit,
        val onPartial: (List<PlaySource>, List<Caption>) -> Unit
    )

    /** Diag/absEp/caption hunt + urutan akhir sumber. */
    private fun finishSources(
        request: SourceRequest,
        results: List<DubResult>,
        resolverStartMs: Long,
        callbacks: SourceCallbacks
    ): Pair<List<PlaySource>, List<Caption>> {
        callbacks.onDiag(
            results.fold(SourceDiag()) { acc, result ->
                acc + result.diag
            }
        )
        // Petunjuk ep absolut terkecil antar dub, sama
        // website (absEpByDub): diteruskan pemanggil ke
        // rute sources server buat tahap TV-BFF server.
        results.map { it.absEp }.filter { it > 0 }
            .minOrNull()?.let(callbacks.onAbsEp)
        val sources = results.flatMap { it.sources }
        var captions = results.flatMap { it.captions }
        // Caption Indonesia belum ada padahal sumber jalan
        // (kasus Original Audio pemilik): buru menyusul
        // lintas dub sebelum hasil akhir dinyatakan.
        if (Logic.needsCaptionHunt(captions, sources.isNotEmpty()) &&
            System.currentTimeMillis() <
            resolverStartMs + Logic.RESOLVER_TOTAL_BUDGET_MS
        ) {
            val hunted = runCatching {
                huntCaptions(request, results, captions)
            }.getOrDefault(emptyList())
            if (hunted.isNotEmpty()) {
                captions = captions + hunted
                callbacks.onPartial(emptyList(), hunted)
            }
        }
        return Logic.sortSources(sources, request.hevcSupported) to
            Logic.sortCaptions(captions)
    }

    fun sourcesProgressive(
        request: SourceRequest,
        onDiag: (SourceDiag) -> Unit = {},
        onAbsEp: (Int) -> Unit = {},
        onPartial: (List<PlaySource>, List<Caption>) -> Unit
    ): Pair<List<PlaySource>, List<Caption>> {
        ensureToken(request.adult)
        val fallback = listOf(
            Dub(request.detailId, "Original Audio", request.detailPath)
        )
        val wanted = Logic.selectDubs(request.dubs.ifEmpty { fallback })
        // Deadline resolver parsial aman (0.1.77): pass
        // utama maks Logic.RESOLVER_PASS_BUDGET_MS, total
        // utama+retry chunk maks RESOLVER_TOTAL_BUDGET_MS
        // (berbasis call timeout 30 detik yang ada).
        // Hasil dub yang selesai + delta parsial yang
        // sudah emit dipertahankan; futures/Call OkHttp
        // generasi pass itu dibatalkan, urutan/dedupe
        // sortSources tidak berubah.
        val resolverStartMs = System.currentTimeMillis()
        // Jalur utama minta nomor absolut, tapi label
        // episode chunk relatif (S16 -> S1E1) diterima
        // untuk dub bertag/wakil berjudul chunk: stream
        // resource/detector ada tapi tersaring label saja
        // (log v0.1.54 rs9/dt8, play-info kosong).
        var results = runPass(
            request,
            wanted.map { dub ->
                Triple(
                    dub,
                    request.se,
                    Logic.chunkAltSeason(
                        dub,
                        request.detailId,
                        request.title,
                        request.se
                    )
                )
            },
            Logic.resolverPassDeadlineMs(
                resolverStartMs,
                resolverStartMs,
                firstPass = true
            ),
            onPartial
        )
        // Jalur nomor tujuan kosong semua: coba subject
        // wakil sendiri (belum tentu ada di daftar dub;
        // server lane mencobanya, perangkat dulu tidak)
        // dan nomor season internal chunk berpenanda
        // ("S16" -> se=1, "S16-S30" -> relatif). Hanya
        // sesudah kosong, jadi judul yang jalan tidak
        // berubah; dub tanpa tag penanda tidak ditebak
        // nomornya (episode salah lebih buruk).
        if (results.all { it.sources.isEmpty() } && request.se > 0) {
            val targets = retryTargets(request, wanted)
            if (targets.isNotEmpty()) {
                results = results + runPass(
                    request,
                    targets,
                    Logic.resolverPassDeadlineMs(
                        resolverStartMs,
                        System.currentTimeMillis(),
                        firstPass = false
                    ),
                    onPartial
                )
            }
        }
        return finishSources(
            request,
            results,
            resolverStartMs,
            SourceCallbacks(onDiag, onAbsEp, onPartial)
        )
    }
}
