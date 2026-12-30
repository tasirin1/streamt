package id.tasirin.streaming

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
import java.util.concurrent.TimeUnit

/**
 * Klien server tasirin-cloudstream-web pemilik.
 * Token room diterbitkan server lewat join WebSocket; sesudah itu
 * semua API memakai header x-room-token, poster/sumber opaque.
 *
 * Alamat server tunggal: asal Koyeb langsung (Logic.SERVER_BASE).
 */
class Api {
    companion object {
        val BASE: String get() = Logic.SERVER_BASE
        const val MAX_BODY_BYTES = 4_000_000L
        const val API_CALL_TIMEOUT_SEC = 90L
        const val WS_PING_SEC = 20L
    }

    // Timeout sambung pendek supaya gagal cepat terasa; baca tetap
    // longgar untuk katalog/sumber yang lambat.
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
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
     * Gerbang Mode Dewasa tiga lapis kompak: query adult=1,
     * cookie csweb-adult-mode=1, flag WS adultMode. Diubah hanya
     * sesudah konfirmasi umur di UI.
     */
    @Volatile var adultMode: Boolean = false

    /** Satu sumber kebenaran keadaan room untuk semua layar. */
    @Volatile var joined: Boolean = false
        private set

    /** Token room ditolak server (401): sesi harus gabung ulang. */
    class RoomGateException : IOException("gabung room dulu")
    @Volatile var posterToken: String = ""

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun request(path: String): Request.Builder {
        val b = Request.Builder().url(BASE + path)
        if (roomToken.isNotEmpty()) b.header("x-room-token", roomToken)
        if (adultMode) b.header("Cookie", "csweb-adult-mode=1")
        return b
    }

    private fun adultQuery(path: String): String =
        if (!adultMode) path
        else path + (if (path.contains("?")) "&adult=1" else "?adult=1")

    /** Gateway server bermasalah; ditampilkan sebagai pesan jaringan. */
    private class GatewayException(val status: Int) :
        IOException("gateway $status")

    private fun readJson(response: Response): JSONObject {
        response.header("x-poster-token")?.let { posterToken = it }
        // Body dibatasi: respons raksasa tidak menghabiskan
        // memori STB (katalog/detail sah jauh di bawah batas).
        val text = response.peekBody(MAX_BODY_BYTES).string()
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

    private fun get(path: String): JSONObject =
        apiHttp.newCall(request(path).build()).execute().use { readJson(it) }

    fun sections(provider: String): List<Pair<String, String>> {
        val arr = get(adultQuery("/api/provider/$provider/sections")).optJSONArray("sections") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val key = o.optString("key")
            val name = o.optString("name").ifEmpty { o.optString("title") }.ifEmpty { key }
            if (key.isEmpty()) null else key to name
        }
    }

    private fun parseItems(arr: JSONArray?, provider: String): List<CatalogItem> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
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
                provider = o.optString("provider").ifEmpty { provider },
                adult = o.optBoolean("adult"),
            )
        }
    }

    fun home(
        provider: String, section: String = "", page: Int = 1,
    ): List<CatalogItem> {
        val q = if (section.isEmpty()) "?page=$page"
        else "?section=${enc(section)}&page=$page"
        return parseItems(get(adultQuery("/api/provider/$provider/home$q")).optJSONArray("items"), provider)
    }

    fun search(provider: String, query: String, page: Int = 1): List<CatalogItem> =
        parseItems(
            get(adultQuery("/api/provider/$provider/search?q=${enc(query)}&page=$page"))
                .optJSONArray("items"),
            provider,
        )

    data class Detail(
        val item: CatalogItem,
        val description: String,
        val country: String,
        val episodes: List<Episode>,
        val dubs: List<Dub>,
    )

    fun detail(
        provider: String, detailPath: String, knownAdult: Boolean = false,
    ): Detail {
        val o = get(adultQuery("/api/provider/$provider/detail?detailPath=${enc(detailPath)}"))
        val item = CatalogItem(
            id = o.optString("id"),
            title = o.optString("title"),
            type = o.optString("type", "movie"),
            poster = o.optString("poster"),
            year = o.optString("year"),
            genre = o.optString("genre"),
            rating = o.optString("rating"),
            detailPath = o.optString("detailPath").ifEmpty { detailPath },
            provider = o.optString("provider").ifEmpty { provider },
            // Flag dewasa judul asal tidak hilang bila respons
            // detail server tidak menandainya: riwayat judul
            // dewasa tidak bocor ke mode biasa.
            adult = o.optBoolean("adult") || knownAdult ||
                Logic.isAdultProvider(provider),
        )
        val eps = o.optJSONArray("episodes") ?: JSONArray()
        val episodes = (0 until eps.length()).mapNotNull { i ->
            val e = eps.optJSONObject(i) ?: return@mapNotNull null
            Episode(e.optInt("se"), e.optInt("ep"), e.optString("name"))
        }.distinctBy { it.se to it.ep }
            .sortedWith(compareBy<Episode> { it.se }.thenBy { it.ep })
        val dubsArr = o.optJSONArray("dubs") ?: JSONArray()
        val dubs = (0 until dubsArr.length()).mapNotNull { i ->
            val d = dubsArr.optJSONObject(i) ?: return@mapNotNull null
            val id = d.optString("id").ifEmpty { d.optString("subjectId") }
            if (id.isEmpty()) null else Dub(
                id = id,
                label = d.optString("label").ifEmpty { d.optString("lanName") },
                detailPath = d.optString("detailPath"),
            )
        }
        return Detail(item, o.optString("description"), o.optString("country"), episodes, dubs)
    }

    /** Sumber dari server (sudah terdaftar proksi opaque). */
    fun serverSources(
        provider: String, id: String, detailPath: String, se: Int, ep: Int,
    ): Pair<List<PlaySource>, List<Caption>> {
        val o = get(
            adultQuery("/api/provider/$provider/sources?id=${enc(id)}&detailPath=${enc(detailPath)}&se=$se&ep=$ep"),
        )
        val arr = o.optJSONArray("sources") ?: JSONArray()
        val sources = (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = s.optString("url")
            if (url.isEmpty()) null else PlaySource(
                url = url,
                label = s.optString("label"),
                quality = s.optInt("quality"),
                codec = s.optString("codec"),
                ext = s.optString("ext").ifEmpty { s.optString("kind") },
                origin = "server",
                provider = provider,
            )
        }
        val caps = o.optJSONArray("captions") ?: JSONArray()
        val captions = (0 until caps.length()).mapNotNull { i ->
            val c = caps.optJSONObject(i) ?: return@mapNotNull null
            val url = c.optString("url")
            if (url.isEmpty()) null else Caption(
                c.optString("lang").ifEmpty { "Subtitle" }, url,
                Logic.streamExt(
                    url,
                    c.optString("ext").ifEmpty { c.optString("format") },
                ),
            )
        }
        return sources to captions
    }

    /** Client-token H5 MovieBox dari server, sama website. */
    fun clientToken(): String = runCatching {
        get("/api/provider/moviebox/client-token").optString("token")
    }.getOrDefault("")

    /** Daftarkan sumber hasil resolve perangkat ke proksi server room. */
    fun registerSource(source: PlaySource): String {
        val body = JSONObject()
            .put("url", source.url)
            .put("signCookie", source.signCookie)
            .put("provider", source.provider)
            .toString()
            .toRequestBody("application/json".toMediaType())
        // Sumber dewasa didaftarkan dengan flag dewasa juga,
        // sama tiga lapis gerbang server.
        val req = request(adultQuery("/api/movie/register-source"))
            .post(body).build()
        val o = apiHttp.newCall(req).execute().use { readJson(it) }
        return o.optString("url")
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
    private var ws: WebSocket? = null
    @Volatile private var joinGeneration = 0

    fun joinRoom(name: String, room: String, listener: RoomListener) {
        ws?.close(1000, null)
        val generation = ++joinGeneration
        // Identitas lama tidak dipakai selama sambung ulang:
        // isHost basi bisa menyiarkan sync sebelum joined.
        joined = false
        joinInFlight = true
        myId = ""
        hostId = ""
        // Token poster/offset jam room lama tidak dipakai di
        // room berikut sebelum joined baru menerbitkannya.
        posterToken = ""
        serverOffsetMs = 0
        lastPongAtMs = 0
        // Origin sama dengan host tujuan: server menerima origin itu
        // (terbukti upgrade 101 dari alamat asal Koyeb).
        val req = Request.Builder()
            .url(Logic.wsUrl())
            .header("Origin", BASE)
            .build()
        var joinedOnce = false
        ws = http.newWebSocket(req, object : WebSocketListener() {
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
                        roomToken = m.optString("roomToken")
                        myId = m.optString("id")
                        hostId = m.optString("hostId")
                        listener.onJoined(m)
                    }
                    "chat" -> {
                        val msg = m.optJSONObject("message") ?: return
                        listener.onChat(
                            msg.optString("name"),
                            msg.optString("text"),
                            msg.optBoolean("system"),
                        )
                    }
                    "members" -> {
                        hostId = m.optString("hostId", hostId)
                        val arr = m.optJSONArray("members") ?: JSONArray()
                        listener.onMembers(
                            (0 until arr.length()).map { arr.optString(it) },
                            hostId,
                        )
                    }
                    "sync" -> {
                        hostId = m.optString("hostId", hostId)
                        listener.onSync(
                            m.optString("action"),
                            m.optJSONObject("state") ?: JSONObject(),
                            hostId,
                        )
                    }
                    "error" -> listener.onError(
                        Logic.friendlyMessage(
                            m.optString("error", "Gagal gabung room"),
                        ),
                    )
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
        })
    }

    /** Flag WS lapis ketiga: film dewasa dibuka/dimask server. */
    fun sendAdultMode(on: Boolean) {
        adultMode = on
        ws?.send(
            JSONObject().put("type", "adult-mode").put("adultMode", on)
                .toString(),
        )
    }

    /** false = pesan tidak terkirim; pemanggil jangan hapus input. */
    fun sendChat(text: String): Boolean =
        ws?.send(JSONObject().put("type", "chat").put("text", text).toString())
            ?: false

    fun sendSync(action: String, extra: JSONObject = JSONObject()): Boolean {
        val m = JSONObject().put("type", "sync").put("action", action)
        val keys = extra.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            m.put(k, extra.get(k))
        }
        return ws?.send(m.toString()) ?: false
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
        joinGeneration++
        joinInFlight = false
        ws?.close(1000, null)
        ws = null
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
