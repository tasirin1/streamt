package id.tasirin.streaming

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Klien server streamt-server pemilik.
 * Token room diambil lewat HTTP sebelum WebSocket dibuka dan
 * dikirim sebagai header handshake; sesudah itu semua API
 * memakai header token yang sama, poster/sumber opaque.
 *
 * Alamat server tunggal: asal Koyeb langsung (Logic.SERVER_BASE).
 */
class Api {
    companion object {
        val BASE: String get() = Logic.SERVER_BASE
        const val MAX_BODY_BYTES = 4_000_000L
        const val API_CALL_TIMEOUT_SEC = 90L
        const val WS_PING_SEC = 20L
        const val TOKEN_WAIT_MS = 20_000L
        const val TOKEN_WAIT_POLL_MS = 100L
        const val LOG_CONNECT_TIMEOUT_SEC = 5L
        const val LOG_CALL_TIMEOUT_SEC = 10L

        // Batas daftar dari server: respons 4 MB berisi
        // ribuan item tidak membengkakkan UI/memori STB.
        const val MAX_SECTIONS = 60
        const val MAX_ITEMS = 200
        const val MAX_EPISODES = 5000
        const val MAX_DUBS = 60
        const val MAX_SOURCES = 200
        const val MAX_CAPTIONS = 100
        const val MAX_ROOM_LIST = 200
        const val MAX_WS_ID_CHARS = 64
        const val MAX_SYNC_STATE_CHARS = 16384
        const val MAX_SYNC_FRAME_CHARS = 15000

        /**
         * Lepas header token room/poster/mode dewasa pada hop
         * jaringan yang hostnya bukan server sendiri (S1
         * challenge v0.1.63). Network interceptor jalan per
         * hop termasuk redirect: OkHttp hanya melepas
         * Authorization lintas host, header custom ikut, jadi
         * redirect 302 server/CDN ke host lain dulu membawa
         * token. Hop kembali ke server tetap ber-token karena
         * request asal tidak diubah interceptor ini.
         */
        fun tokenStripInterceptor(): Interceptor = Interceptor { chain ->
            val req = chain.request()
            if (Logic.isServerUrl(req.url.toString())) {
                chain.proceed(req)
            } else {
                chain.proceed(
                    req.newBuilder()
                        .removeHeader(S.H_ROOM)
                        .removeHeader(S.H_POSTER)
                        .removeHeader(S.H_ADULT)
                        .build()
                )
            }
        }

        /**
         * Baca body JSON dengan cap terbukti (R4): peek
         * cap+1, body lebih besar = null (ditolak), bukan
         * terpotong diam-diam lalu gagal parse setengah.
         * Memori tetap terikat cap walau server/MITM mengirim
         * body raksasa atau gzip mengembang.
         */
        fun readBodyCapped(response: Response): String? {
            val declared = response.body?.contentLength() ?: -1L
            if (Logic.isBodyTooLarge(declared, 0, MAX_BODY_BYTES)) {
                return null
            }
            val text = response.peekBody(MAX_BODY_BYTES + 1).string()
            return if (
                Logic.isBodyTooLarge(-1L, text.length, MAX_BODY_BYTES)
            ) {
                null
            } else {
                text
            }
        }
    }

    // Timeout sambung pendek supaya gagal cepat terasa; baca tetap
    // longgar untuk katalog/sumber yang lambat.
    // TLS + verifikasi hostname bawaan OkHttp/Android apa
    // adanya: tanpa TrustManager/HostnameVerifier khusus dan
    // tanpa certificate pinning. Pinning sengaja tidak
    // dipasang: host server wildcard di belakang Cloudflare/
    // Koyeb, leaf berotasi 60-90 hari dan intermediate GTS
    // berganti dalam hitungan minggu (bukti CT log di
    // AGENTS.md); pin yang basi memutus STB sampai APK baru
    // dipasang manual, risikonya lebih besar dari manfaatnya.
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        // S1: token tidak ikut redirect lintas host; semua
        // klien turunan (API/log/player/MovieBox) mewarisi.
        .addNetworkInterceptor(tokenStripInterceptor())
        // Ping protokol WebSocket 20 detik: koneksi half-open
        // (NAT/router membuang sesi diam, jaringan pindah)
        // gagal terdeteksi OkHttp dan jalur reconnect jalan,
        // tidak menunggu watchdog aplikasi 70 detik. Hanya
        // WebSocket yang memakai ping frame; HTTP/player tidak.
        .pingInterval(WS_PING_SEC, TimeUnit.SECONDS)
        .build()

    // Klien API ber-callTimeout: respons menetes pelan tidak
    // menggantung job katalog/sumber selamanya. WebSocket dan
    // player tetap memakai http tanpa callTimeout (koneksi
    // panjang yang sah).
    private val apiHttp: OkHttpClient = http.newBuilder()
        .callTimeout(API_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    @Volatile var roomToken: String = ""

    /**
     * Gerbang Mode Dewasa: header mode dewasa bernilai 1 pada
     * HTTP/poster/stream plus flag WS adultMode. Tanpa query
     * dan tanpa cookie. Diubah hanya sesudah konfirmasi umur.
     */
    @Volatile var adultMode: Boolean = false

    /** Satu sumber kebenaran keadaan room untuk semua layar. */
    @Volatile var joined: Boolean = false
        private set

    /** Token room ditolak server (401): sesi harus gabung ulang. */
    class RoomGateException : IOException("gabung room dulu")
    @Volatile var posterToken: String = ""

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun request(path: String, token: String): Request.Builder {
        val b = Request.Builder().url(BASE + path)
        b.header(S.H_ROOM, token)
        if (adultMode) b.header(S.H_ADULT, "1")
        return b
    }

    /**
     * Token room wajib sebelum API server sendiri dipanggil
     * (katalog/detail/search/sumber/sections):
     * token kosong menunggu token terbit (join/reconnect
     * mengambil token baru dulu) sampai batas waktu, lalu
     * RoomGateException. Request tidak pernah terkirim tanpa
     * header token. Jalur MovieBox langsung dari perangkat
     * tidak lewat sini dan tetap jalan dengan IP pengguna.
     */
    private fun requireRoomToken(): String {
        val token = Logic.awaitRoomToken(
            read = { roomToken },
            nowMs = { System.currentTimeMillis() },
            sleepMs = { Thread.sleep(it) },
            waitMs = TOKEN_WAIT_MS,
            pollMs = TOKEN_WAIT_POLL_MS
        )
        if (token.isEmpty()) throw RoomGateException()
        return token
    }

    /** Path provider: id wajib dikenal dan ter-encode satu segmen. */
    private fun providerPath(provider: String, suffix: String): String {
        val segment = Logic.providerPathSegment(provider)
            ?: throw IllegalStateException(Logic.GENERIC_ERROR)
        return S.E_PROVIDER + segment + suffix
    }

    /** Gateway server bermasalah; ditampilkan sebagai pesan jaringan. */
    private class GatewayException(val status: Int) :
        IOException("gateway $status")

    private fun readJson(response: Response): JSONObject {
        // Token poster hanya dari respons sukses berbentuk
        // token wajar; error tidak menimpa/mengosongkannya.
        posterToken = Logic.acceptedPosterToken(
            response.code,
            response.header(S.H_POSTER),
            posterToken
        )
        // Body dibatasi terbukti: respons raksasa ditolak,
        // tidak menghabiskan memori STB dan tidak terpotong
        // diam-diam (katalog/detail sah jauh di bawah batas).
        val text = readBodyCapped(response)
            ?: throw IllegalStateException(Logic.GENERIC_ERROR)
        if (Logic.isGatewayError(response.code)) {
            throw GatewayException(response.code)
        }
        if (Logic.isRoomGateError(response.code)) throw RoomGateException()
        if (!response.isSuccessful) {
            val msg = try {
                JSONObject(text).optString("error")
            } catch (_: Exception) { "" }
            throw IllegalStateException(Logic.friendlyMessage(msg))
        }
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            throw IllegalStateException(Logic.GENERIC_ERROR)
        }
    }

    private fun get(path: String): JSONObject {
        // Token tertangkap eksplisit: rejoin/keluar bersamaan
        // yang mengosongkan roomToken tidak membuat request
        // ini terkirim tanpa header token.
        val token = requireRoomToken()
        return apiHttp.newCall(request(path, token).build())
            .execute().use { readJson(it) }
    }

    fun sections(provider: String): List<Pair<String, String>> {
        val arr = get(providerPath(provider, S.E_SECTIONS)).optJSONArray("sections") ?: JSONArray()
        return (0 until arr.length().coerceAtMost(MAX_SECTIONS)).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val key = o.optString("key")
            val name = o.optString("name").ifEmpty { o.optString("title") }.ifEmpty { key }
            if (key.isEmpty()) null else key to name
        }
    }

    private fun parseItems(arr: JSONArray?, provider: String): List<CatalogItem> {
        if (arr == null) return emptyList()
        val items = (0 until arr.length().coerceAtMost(MAX_ITEMS)).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title")
            if (title.isEmpty()) return@mapNotNull null
            CatalogItem(
                id = o.optString("id"),
                title = title,
                type = o.optString("type", "movie"),
                poster = o.optString("poster"),
                year = o.optString("year"),
                genre = o.optString("genre"),
                rating = o.optString("rating"),
                detailPath = o.optString("detailPath"),
                provider = Logic.knownProviderOr(
                    o.optString("provider"),
                    provider
                ),
                adult = o.optBoolean("adult"),
                indonesianDub = Logic.isIndonesianVariant(title)
            )
        }
        // Lapis kedua: judul dewasa yang lolos saringan
        // server (mis. anime hentai genre Ecchi flag false)
        // dibuang di mode biasa, ditandai di mode dewasa.
        return Logic.visibleItems(items, adultMode)
    }

    fun home(
        provider: String, section: String = "", page: Int = 1,
    ): List<CatalogItem> {
        val p = Logic.clampPage(page)
        val q = if (section.isEmpty()) {
            "?page=$p"
        } else {
            "?section=${enc(section)}&page=$p"
        }
        val items = get(providerPath(provider, S.E_HOME + q))
            .optJSONArray("items")
        return parseItems(items, provider)
    }

    /**
     * Log diagnostik pencarian perangkat ke server (whitelist
     * server: status/sebab/jumlah/bentuk, tanpa kata cari,
     * judul, token, URL). Gagal log tidak mengganggu pencarian.
     */
    fun searchLog(status: String, count: Int, bentuk: String) {
        runCatching {
            val token = requireRoomToken()
            val body = JSONObject()
                .put("status", status)
                .put("sebab", "app-device")
                .put("mentah", count)
                .put("lolos", count)
                .put("bentuk", bentuk)
                .toString()
                .toRequestBody("application/json".toMediaType())
            apiHttp.newCall(
                request(S.E_SEARCH_LOG, token).post(body).build()
            ).execute().use { }
        }
    }

    /**
     * Log artifact player ke server (endpoint whitelist yang
     * sama website: sebab/ukuran/posisi/dropped saja, tanpa
     * URL/token/judul). Logcat STB tidak terbaca Dev, jadi
     * sebab glitch berikutnya terbukti dari log server.
     */
    fun artifactLog(body: JSONObject) {
        runCatching {
            val token = requireRoomToken()
            apiHttp.newCall(
                request(S.E_ARTIFACT_LOG, token)
                    .post(
                        body.toString()
                            .toRequestBody("application/json".toMediaType())
                    )
                    .build()
            ).execute().use { }
        }
    }

    // ---- Log aplikasi batch ke server (whitelist) ----
    // Semua kejadian aplikasi diantre di memori lalu dikirim
    // batch berkala ber-token room. Isi hanya enum/angka
    // whitelist Logic.clientLogEvent: tanpa judul, kata
    // cari, nama, kode room, URL, token, signCookie,
    // kunci, dan host sumber. Gagal kirim senyap total:
    // tidak pernah melempar, tidak menahan putar/UI, antre
    // dibatasi dan batch ditolak dibuang sesudah jatah.

    /** Versi aplikasi untuk payload log; diisi MainActivity. */
    @Volatile var appVersion: String = ""

    // Klien log timeout pendek: server lambat tidak menahan
    // thread log lama, apalagi jalur putar (thread terpisah).
    private val logHttp: OkHttpClient = http.newBuilder()
        .connectTimeout(LOG_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(LOG_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .callTimeout(LOG_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private val clientLogLock = Any()
    private val clientLogQueue = ArrayDeque<ClientLogEvent>()
    private var clientLogFailures = 0
    private var clientLogLastFlushMs = 0L
    private var clientLogScheduler: ScheduledExecutorService? = null

    /**
     * Catat satu kejadian aplikasi; t kosong diisi sekarang.
     * Jenis asing dibuang, nilai bebas tidak punya jalan
     * masuk. Aman dari thread mana pun, termasuk sebelum
     * gabung room (antre menunggu token) dan sesudah keluar.
     */
    fun clientLog(raw: ClientLogEvent) {
        runCatching {
            val stamped = if (raw.t > 0) {
                raw
            } else {
                raw.copy(t = System.currentTimeMillis())
            }
            val event = Logic.clientLogEvent(stamped)
            if (event != null) {
                val penuh = synchronized(clientLogLock) {
                    clientLogQueue.addLast(event)
                    while (clientLogQueue.size >
                        Logic.CLIENT_LOG_MAX_QUEUE
                    ) {
                        clientLogQueue.removeFirst()
                    }
                    ensureClientLogSchedulerLocked()
                    clientLogQueue.size >= Logic.CLIENT_LOG_BATCH
                }
                if (penuh) flushClientLogSoon()
            }
        }
    }

    private fun ensureClientLogSchedulerLocked() {
        if (clientLogScheduler == null) {
            val scheduler =
                Executors.newSingleThreadScheduledExecutor { r ->
                    Thread(r, "client-log").apply { isDaemon = true }
                }
            clientLogScheduler = scheduler
            scheduler.scheduleWithFixedDelay(
                { runCatching { flushClientLog() } },
                Logic.CLIENT_LOG_FLUSH_MS,
                Logic.CLIENT_LOG_FLUSH_MS,
                TimeUnit.MILLISECONDS
            )
        }
    }

    /** Kirim antre sekarang di thread log (mis. sesudah joined). */
    fun flushClientLogSoon() {
        runCatching {
            val scheduler = synchronized(clientLogLock) {
                ensureClientLogSchedulerLocked()
                clientLogScheduler
            }
            scheduler?.execute { runCatching { flushClientLog() } }
        }
    }

    private fun clientLogBody(batch: List<ClientLogEvent>): String {
        val events = JSONArray()
        for (e in batch) {
            val o = JSONObject().put("t", e.t).put("jenis", e.jenis)
            if (e.status.isNotEmpty()) o.put("status", e.status)
            if (e.provider.isNotEmpty()) o.put("provider", e.provider)
            if (e.jumlah != 0) o.put("jumlah", e.jumlah)
            if (e.se != 0) o.put("se", e.se)
            if (e.ep != 0) o.put("ep", e.ep)
            if (e.kualitas != 0) o.put("kualitas", e.kualitas)
            if (e.ext.isNotEmpty()) o.put("ext", e.ext)
            if (e.kode != 0) o.put("kode", e.kode)
            if (e.sebab.isNotEmpty()) o.put("sebab", e.sebab)
            events.put(o)
        }
        return JSONObject()
            .put("app", "streamt")
            .put("versi", Logic.sanitizeClientLogVersion(appVersion))
            .put("events", events)
            .toString()
    }

    /** Ambil batch berikut dari antre; kosong = belum waktunya. */
    private fun nextClientLogBatch(): List<ClientLogEvent> =
        synchronized(clientLogLock) {
            val now = System.currentTimeMillis()
            val due = Logic.shouldFlushClientLog(
                clientLogQueue.size, clientLogLastFlushMs, now
            ) || clientLogLastFlushMs == 0L
            val ambil = if (due) {
                minOf(Logic.CLIENT_LOG_BATCH, clientLogQueue.size)
            } else {
                0
            }
            List(ambil) { clientLogQueue.removeFirst() }
        }

    private fun flushClientLog() {
        // Maks beberapa batch sekali jalan: antre panjang
        // sesudah lama offline tidak memonopoli thread log.
        // Gagal berhenti, coba lagi jadwal berikut; batch
        // dibuang pun berhenti supaya server yang menolak
        // tidak dihujani kiriman.
        var lanjut = true
        var batches = 0
        while (lanjut && batches < Logic.CLIENT_LOG_MAX_BATCHES) {
            batches++
            val token = roomToken
            val batch = if (token.isEmpty()) {
                emptyList()
            } else {
                nextClientLogBatch()
            }
            if (batch.isEmpty()) {
                lanjut = false
            } else {
                lanjut = sendClientLogBatch(token, batch)
            }
        }
    }

    /** True hanya bila batch terkirim dan antre boleh lanjut. */
    private fun sendClientLogBatch(
        token: String,
        batch: List<ClientLogEvent>
    ): Boolean {
        val status = runCatching {
            val body = clientLogBody(batch)
                .toRequestBody("application/json".toMediaType())
            logHttp.newCall(
                request(S.E_CLIENT_LOG, token).post(body).build()
            ).execute().use { it.code }
        }.getOrDefault(0)
        val sukses = status in
            Logic.HTTP_SUCCESS_MIN..Logic.HTTP_SUCCESS_MAX
        synchronized(clientLogLock) {
            clientLogLastFlushMs = System.currentTimeMillis()
            if (sukses) {
                clientLogFailures = 0
            } else {
                val action = Logic.clientLogFailureAction(
                    status, clientLogFailures + 1
                )
                if (action != "tahan") clientLogFailures++
                if (action == "buang") {
                    clientLogFailures = 0
                } else {
                    // Kembalikan ke depan antre, urutan
                    // kejadian tetap, batas antre berlaku.
                    for (e in batch.asReversed()) {
                        clientLogQueue.addFirst(e)
                    }
                    while (clientLogQueue.size >
                        Logic.CLIENT_LOG_MAX_QUEUE
                    ) {
                        clientLogQueue.removeLast()
                    }
                }
            }
        }
        return sukses
    }

    fun search(provider: String, query: String, page: Int = 1): List<CatalogItem> = parseItems(
        get(
            providerPath(
                provider,
                S.E_SEARCH + "?q=${enc(query)}&page=${Logic.clampPage(page)}"
            )
        ).optJSONArray("items"),
        provider
    )

    data class Detail(
        val item: CatalogItem,
        val description: String,
        val country: String,
        val episodes: List<Episode>,
        val dubs: List<Dub>,
    )

    // Dub detail server; tag season chunk dipertahankan
    // (field eksplisit, selain itu penanda judul subject).
    private fun detailDubs(o: JSONObject, provider: String): List<Dub> {
        val dubsArr = o.optJSONArray("dubs") ?: JSONArray()
        val dubs = (0 until dubsArr.length().coerceAtMost(MAX_DUBS)).mapNotNull { i ->
            val d = dubsArr.optJSONObject(i) ?: return@mapNotNull null
            val id = d.optString("id").ifEmpty { d.optString("subjectId") }
            if (id.isEmpty()) null else {
                // Tag season chunk tidak dibuang: dari field
                // eksplisit server bila ada, selain itu dari
                // penanda judul subject dub bila dikirim.
                val marker = Logic.seasonMarker(
                    d.optString("title")
                )
                Dub(
                    id = id,
                    label = d.optString("label")
                        .ifEmpty { d.optString("lanName") },
                    detailPath = d.optString("detailPath"),
                    provider = provider,
                    seasonFrom = d.optInt("seasonFrom")
                        .takeIf { it > 0 } ?: marker?.first ?: 0,
                    seasonTo = d.optInt("seasonTo")
                        .takeIf { it > 0 } ?: marker?.last ?: 0
                )
            }
        }
        return dubs
    }

    fun detail(
        provider: String, detailPath: String, knownAdult: Boolean = false,
        id: String = "",
    ): Detail {
        val o = get(
            providerPath(
                provider,
                S.E_DETAIL + "?detailPath=${enc(detailPath)}" +
                    "&id=${enc(id)}"
            )
        )
        val item = CatalogItem(
            id = o.optString("id"),
            title = o.optString("title"),
            type = o.optString("type", "movie"),
            poster = o.optString("poster"),
            year = o.optString("year"),
            genre = o.optString("genre"),
            rating = o.optString("rating"),
            detailPath = o.optString("detailPath").ifEmpty { detailPath },
            provider = Logic.knownProviderOr(
                o.optString("provider"),
                provider
            ),
            // Flag dewasa judul asal tidak hilang bila respons
            // detail server tidak menandainya: riwayat judul
            // dewasa tidak bocor ke mode biasa. Deteksi
            // judul/genre/deskripsi ikut menandai, gerbang
            // detail mode biasa (isAdultItem) menutup sisanya.
            adult = o.optBoolean("adult") || knownAdult ||
                Logic.isAdultProvider(provider) ||
                Logic.isAdultSubject(
                    title = o.optString("title"),
                    genre = o.optString("genre"),
                    tags = listOf(
                        "tags",
                        "category",
                        "classify",
                        "ageRating",
                        "contentRating"
                    ).joinToString(" ") { o.optString(it) },
                    description = o.optString("description")
                ),
            indonesianDub = Logic.isIndonesianVariant(o.optString("title"))
        )
        val eps = o.optJSONArray("episodes") ?: JSONArray()
        val episodes = (0 until eps.length().coerceAtMost(MAX_EPISODES)).mapNotNull { i ->
            val e = eps.optJSONObject(i) ?: return@mapNotNull null
            Episode(e.optInt("se"), e.optInt("ep"), e.optString("name"))
        }.distinctBy { it.se to it.ep }
            .sortedWith(compareBy<Episode> { it.se }.thenBy { it.ep })
        val dubs = detailDubs(o, provider)
        return Detail(item, o.optString("description"), o.optString("country"), episodes, dubs)
    }

    /**
     * Sumber dari server (sudah terdaftar proksi opaque).
     * [absEp] petunjuk episode absolut chunk dari label
     * resource perangkat: tahap TV-BFF jalan di server
     * (website 0.20.277, host TV tanpa CORS browser dan
     * identitas APK TV di server), server memvalidasi
     * item se/ep persis. 0 = tanpa petunjuk.
     */
    fun serverSources(
        provider: String, id: String, detailPath: String,
        episode: Episode, absEp: Int = 0
    ): Pair<List<PlaySource>, List<Caption>> {
        val se = Logic.clampSeEp(episode.se)
        val ep = Logic.clampSeEp(episode.ep)
        val absQuery = if (absEp > ep && ep > 0) {
            "&absEp=${absEp.coerceAtMost(Logic.MAX_ABS_EP)}"
        } else {
            ""
        }
        val o = get(
            providerPath(
                provider,
                S.E_SOURCES +
                    "?id=${enc(id)}&detailPath=${enc(detailPath)}" +
                    "&se=$se&ep=$ep" + absQuery
            )
        )
        val arr = o.optJSONArray("sources") ?: JSONArray()
        val sources = (0 until arr.length().coerceAtMost(MAX_SOURCES)).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = s.optString("url")
            // Sumber server hanya proksi https server sendiri;
            // URL asing/http/skema lain ditolak, tidak diputar.
            if (!Logic.isAllowedServerMediaUrl(url)) {
                null
            } else {
                PlaySource(
                    url = Logic.serverMediaPath(url),
                    label = s.optString("label"),
                    quality = s.optInt("quality"),
                    codec = s.optString("codec"),
                    ext = s.optString("ext")
                        .ifEmpty { s.optString("kind") },
                    origin = "server",
                    provider = provider
                )
            }
        }
        val caps = o.optJSONArray("captions") ?: JSONArray()
        val captions = (0 until caps.length().coerceAtMost(MAX_CAPTIONS)).mapNotNull { i ->
            val c = caps.optJSONObject(i) ?: return@mapNotNull null
            val url = c.optString("url")
            if (!Logic.isAllowedServerMediaUrl(url)) {
                null
            } else {
                Caption(
                    c.optString("lang").ifEmpty { "Subtitle" },
                    Logic.serverMediaPath(url),
                    Logic.streamExt(
                        url,
                        c.optString("ext").ifEmpty { c.optString("format") }
                    )
                )
            }
        }
        return sources to captions
    }

    // T2 challenge v0.1.63: client-token H5 tidak lagi diambil
    // dari server sendiri lalu diteruskan ke host H5 pihak
    // ketiga. Nilainya bukan rahasia (detik + MD5 detik
    // terbalik, deterministik) dan kini dibuat lokal di
    // MovieBoxMobile persis rumus yang sama; tidak ada token
    // server yang menyeberang ke pihak ketiga.

    /**
     * Daftarkan sumber hasil resolve perangkat ke proksi server
     * room. Selalu membawa header token room: tanpa token tidak
     * dikirim sama sekali, menunggu token terbit (join/reconnect
     * mengambil token baru dulu) sampai batas waktu.
     */
    fun registerSource(source: PlaySource): String {
        val token = requireRoomToken()
        val body = JSONObject()
            .put("url", source.url)
            .put("signCookie", source.signCookie)
            .put("provider", source.provider)
            .toString()
            .toRequestBody("application/json".toMediaType())
        // Token tertangkap eksplisit: rejoin/keluar bersamaan
        // yang mengosongkan roomToken tidak membuat request
        // ini terkirim tanpa header token.
        val req = request(S.E_REGISTER, token).post(body).build()
        val o = apiHttp.newCall(req).execute().use { readJson(it) }
        // R3: yang lolos cek adalah bentuk ter-trim, yang
        // dikembalikan juga bentuk ter-trim yang sama.
        val url = o.optString("url").trim()
        // Balasan hanya diterima bila path proksi opaque server.
        return if (Logic.isProxyStreamPath(url)) url else ""
    }

    /** URL relatif server dibuat absolut ke alamat server. */
    fun absolute(pathOrUrl: String): String = Logic.absoluteUrl(pathOrUrl)

    // ---- WebSocket room ----

    interface RoomListener {
        fun onJoined(json: JSONObject)
        fun onChat(name: String, text: String, system: Boolean)
        fun onMembers(members: List<String>, hostId: String)
        fun onSync(action: String, state: JSONObject, hostId: String)
        fun onError(message: String)
        fun onClosed()
    }

    @Volatile var myId: String = ""
    @Volatile var hostId: String = ""
    /** Offset jam server (ms) dari pong/joined, buat drift sync. */
    @Volatile var serverOffsetMs: Long = 0
    @Volatile var joinInFlight: Boolean = false
        private set
    @Volatile var lastPongAtMs: Long = 0
        private set

    @Volatile private var ws: WebSocket? = null
    private val wsLock = Any()

    @Volatile private var joinGeneration = 0

    /**
     * Ambil token room lewat HTTP sebelum WebSocket dibuka.
     * Setiap join/reconnect mengambil token baru, jadi token
     * kedaluwarsa tidak pernah dipakai ulang untuk handshake.
     */
    private fun fetchRoomToken(name: String, room: String): String {
        val body = JSONObject()
            .put("code", room)
            .put("name", name)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val builder = Request.Builder().url(BASE + S.E_ROOM_TOKEN)
        if (adultMode) builder.header(S.H_ADULT, "1")
        val o = apiHttp.newCall(builder.post(body).build())
            .execute().use { readJson(it) }
        val token = o.optString("roomToken").trim()
        if (!Logic.isRoomTokenShape(token)) {
            throw IllegalStateException(Logic.GENERIC_ERROR)
        }
        return token
    }

    fun joinRoom(name: String, room: String, listener: RoomListener) {
        val generation = synchronized(wsLock) {
            ws?.close(1000, null)
            ws = null
            ++joinGeneration
        }
        // Identitas lama tidak dipakai selama sambung ulang:
        // isHost basi bisa menyiarkan sync sebelum joined.
        joined = false
        joinInFlight = true
        myId = ""
        hostId = ""
        // Token room/poster/offset jam lama tidak dipakai lagi:
        // token baru diambil dulu sebelum handshake berikutnya.
        roomToken = ""
        posterToken = ""
        serverOffsetMs = 0
        lastPongAtMs = 0
        Thread {
            val token = try {
                fetchRoomToken(name, room)
            } catch (e: IOException) {
                if (generation == joinGeneration) {
                    joinInFlight = false
                    listener.onError(Logic.friendlyError(e))
                }
                return@Thread
            } catch (e: IllegalStateException) {
                if (generation == joinGeneration) {
                    joinInFlight = false
                    listener.onError(Logic.friendlyError(e))
                }
                return@Thread
            }
            synchronized(wsLock) {
                if (generation != joinGeneration) return@Thread
                roomToken = token
            }
            openRoomSocket(name, room, token, generation, listener)
        }.apply { isDaemon = true }.start()
    }

    private fun openRoomSocket(
        name: String,
        room: String,
        token: String,
        generation: Int,
        listener: RoomListener
    ) {
        // Origin sama dengan host tujuan: server menerima origin itu
        // (terbukti upgrade 101 dari alamat asal Koyeb). Token
        // room ikut sebagai header handshake, frame join cocok.
        val reqBuilder = Request.Builder()
            .url(Logic.wsUrl())
            .header("Origin", BASE)
            .header(S.H_ROOM, token)
        if (adultMode) reqBuilder.header(S.H_ADULT, "1")
        val req = reqBuilder.build()
        var joinedOnce = false
        val roomListener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (generation != joinGeneration) return
                webSocket.send(
                    JSONObject()
                        .put("type", "join")
                        .put("name", name)
                        .put("room", room)
                        .put("adultMode", adultMode)
                        .toString(),
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // Pesan socket lama (sesudah keluar/ganti room)
                // tidak boleh menghidupkan sesi atau menimpa token.
                if (generation != joinGeneration) return
                // S3: frame raksasa ditolak sebelum parse;
                // frame sah terbesar (joined+riwayat chat)
                // jauh di bawah cap ini.
                if (!Logic.isWsFrameAllowed(text.length)) return
                val m = try { JSONObject(text) } catch (_: Exception) { return }
                when (m.optString("type")) {
                    "pong" -> {
                        lastPongAtMs = System.currentTimeMillis()
                        val serverTime = m.optLong("serverTime", 0)
                        val t0 = m.optLong("t0", 0)
                        if (serverTime > 0 && t0 > 0) {
                            serverOffsetMs = Logic.serverOffsetMs(
                                serverTime, t0, System.currentTimeMillis(),
                            )
                        }
                    }
                    "joined" -> {
                        joinedOnce = true
                        joinInFlight = false
                        lastPongAtMs = System.currentTimeMillis()
                        val joinedServerTime = m.optLong("serverTime", 0)
                        if (joinedServerTime > 0) {
                            serverOffsetMs =
                                joinedServerTime - System.currentTimeMillis()
                        }
                        joined = true
                        // Token utama dari HTTP sebelum WS; frame
                        // joined tanpa token tidak mengosongkannya.
                        m.optString("roomToken").trim()
                            .takeIf { Logic.isRoomTokenShape(it) }
                            ?.let { roomToken = it }
                        myId = m.optString("id").take(MAX_WS_ID_CHARS)
                        hostId = m.optString("hostId").take(MAX_WS_ID_CHARS)
                        // Token terbukti berlaku: antre log
                        // (start/crash/join) dikirim sekarang.
                        flushClientLogSoon()
                        listener.onJoined(m)
                    }
                    "chat" -> {
                        val msg = m.optJSONObject("message") ?: return
                        listener.onChat(
                            Logic.cleanName(msg.optString("name")),
                            Logic.cleanChatInput(msg.optString("text")),
                            msg.optBoolean("system"),
                        )
                    }
                    "members" -> {
                        hostId = m.optString("hostId", hostId).take(MAX_WS_ID_CHARS)
                        val arr = m.optJSONArray("members") ?: JSONArray()
                        listener.onMembers(
                            (0 until arr.length().coerceAtMost(MAX_ROOM_LIST)).map {
                                Logic.cleanName(arr.optString(it))
                            },
                            hostId,
                        )
                    }
                    "sync" -> {
                        val action = m.optString("action")
                        val state = m.optJSONObject("state")
                            ?: JSONObject()
                        // S3: aksi asing/state raksasa dari relay
                        // tidak diteruskan ke UI/player.
                        if (Logic.isSyncRecvAction(action) &&
                            state.toString().length <= MAX_SYNC_STATE_CHARS
                        ) {
                            hostId = m.optString("hostId", hostId)
                                .take(MAX_WS_ID_CHARS)
                            listener.onSync(action, state, hostId)
                        }
                    }
                    "error" -> {
                        // Frame error sebelum joined = percobaan
                        // gabung selesai gagal: joinInFlight yang
                        // tertinggal true membuat scheduleRejoin
                        // menunggu join yang tidak akan selesai.
                        joinInFlight = false
                        listener.onError(
                            Logic.friendlyMessage(
                                m.optString("error", "Gagal gabung room"),
                            ),
                        )
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (generation != joinGeneration) return
                joinInFlight = false
                if (joinedOnce) {
                    // Sudah pernah masuk room: ini putus koneksi,
                    // bukan gagal gabung. UI menyambung ulang.
                    joined = false
                    listener.onClosed()
                } else {
                    listener.onError(Logic.friendlyError(t))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (generation != joinGeneration) return
                joinInFlight = false
                joined = false
                if (joinedOnce) {
                    listener.onClosed()
                } else {
                    listener.onError(Logic.NETWORK_ERROR)
                }
            }
        }
        val socket = http.newWebSocket(req, roomListener)
        // Keluar/ganti room selagi socket dibuat: socket lama
        // ditutup, tidak tertinggal terbuka dan tidak dipakai
        // sendChat/sendSync sesudah leaveRoom.
        synchronized(wsLock) {
            if (generation == joinGeneration) {
                ws = socket
            } else {
                socket.close(1000, null)
            }
        }
    }

    /** Flag WS lapis ketiga: film dewasa dibuka/dimask server. */
    fun sendAdultMode(on: Boolean) {
        adultMode = on
        ws?.send(
            JSONObject().put("type", "adult-mode").put("adultMode", on)
                .toString(),
        )
    }

    @Volatile private var lastChatSentMs: Long = 0

    /** Boleh kirim chat sekarang (jeda anti-flood klien). */
    fun canSendChat(nowMs: Long = System.currentTimeMillis()): Boolean =
        Logic.chatSendAllowed(lastChatSentMs, nowMs)

    /**
     * false = pesan tidak terkirim (kosong, kena jeda
     * anti-flood, atau socket mati); pemanggil jangan hapus
     * input. Isi selalu dipotong batas 500 sebelum kirim.
     */
    fun sendChat(text: String): Boolean {
        val clean = Logic.cleanChatInput(text)
        val now = System.currentTimeMillis()
        if (clean.isEmpty() || !canSendChat(now)) return false
        val frame = JSONObject().put("type", "chat")
            .put("text", clean).toString()
        val sent = ws?.send(frame) ?: false
        if (sent) lastChatSentMs = now
        return sent
    }

    // Ember jeda sync keluar per aksi (S3 lapis klien,
    // cermin server): anchor 2 detik, aksi lain 200 ms.
    private val lastSyncSentMs = HashMap<String, Long>()

    fun sendSync(action: String, extra: JSONObject = JSONObject()): Boolean {
        val now = System.currentTimeMillis()
        val allowed = synchronized(lastSyncSentMs) {
            val ok = Logic.syncSendAllowed(
                action, lastSyncSentMs[action] ?: 0L, now
            )
            if (ok) lastSyncSentMs[action] = now
            ok
        }
        var sent = false
        if (allowed) {
            val m = JSONObject().put("type", "sync")
                .put("action", action)
            val keys = extra.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                // Data tambahan tidak menimpa kunci inti frame.
                if (!Logic.isSyncCoreKey(k)) m.put(k, extra.get(k))
            }
            val frame = m.toString()
            // Frame sync sah jauh di bawah maxPayload 16 KB.
            if (frame.length <= MAX_SYNC_FRAME_CHARS) {
                sent = ws?.send(frame) ?: false
            }
        }
        return sent
    }

    fun ping() {
        ws?.send(
            JSONObject().put("type", "ping")
                .put("t0", System.currentTimeMillis()).toString(),
        )
    }

    /** Tutup socket half-open supaya jalur reconnect jalan. */
    fun forceReconnect() {
        ws?.close(1001, null)
    }

    fun leaveRoom() {
        synchronized(wsLock) {
            joinGeneration++
            ws?.close(1000, null)
            ws = null
        }
        joinInFlight = false
        joined = false
        roomToken = ""
        posterToken = ""
        serverOffsetMs = 0
        lastPongAtMs = 0
        myId = ""
        hostId = ""
    }

    val isHost: Boolean get() = myId.isNotEmpty() && myId == hostId
}
