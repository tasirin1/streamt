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
 * Dua alamat server yang sama: utama workers.dev, cadangan asal
 * Koyeb. Utama dicoba dulu tiap aplikasi dibuka; bila gagal
 * jaringan/gateway, sesi ini pindah ke cadangan dan konsisten di
 * sana (WS, API, stream proksi). Alamat terakhir berhasil
 * dilaporkan lewat [onBaseChosen] untuk disimpan pemanggil.
 */
class Api(
    private val lastBase: String = "",
    private val onBaseChosen: (String) -> Unit = {},
) {
    companion object {
        const val BASE = Logic.PRIMARY_BASE
        const val FALLBACK_BASE = Logic.FALLBACK_BASE
    }

    // Timeout sambung pendek supaya fallback tidak menunggu lama;
    // baca tetap longgar untuk katalog/sumber yang lambat.
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Alamat terpilih sesi ini; mulai dari utama tiap aplikasi dibuka. */
    @Volatile var base: String = Logic.PRIMARY_BASE
        private set

    @Volatile private var baseChosen = false
    @Volatile private var storedBase: String = lastBase

    @Volatile var roomToken: String = ""
    @Volatile var posterToken: String = ""

    private fun chooseBase(chosen: String) {
        base = chosen
        baseChosen = true
        if (storedBase != chosen) {
            storedBase = chosen
            onBaseChosen(chosen)
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun request(path: String, forBase: String = base): Request.Builder {
        val b = Request.Builder().url(forBase + path)
        if (roomToken.isNotEmpty()) b.header("x-room-token", roomToken)
        return b
    }

    /** Gateway alamat ini bermasalah; pemanggil boleh coba cadangan. */
    private class GatewayException(val status: Int) :
        IOException("gateway $status")

    private fun readJson(response: Response): JSONObject {
        response.header("x-poster-token")?.let { posterToken = it }
        val text = response.body?.string().orEmpty()
        if (Logic.shouldFallback(response.code)) {
            throw GatewayException(response.code)
        }
        if (!response.isSuccessful) {
            val msg = try {
                JSONObject(text).optString("error")
            } catch (_: Exception) { "" }
            throw IllegalStateException(Logic.friendlyMessage(msg))
        }
        return JSONObject(text)
    }

    /**
     * Jalankan request JSON di alamat terpilih; gagal jaringan atau
     * gateway di alamat utama -> pindah cadangan, coba sekali lagi.
     * Sudah di cadangan: tidak bolak-balik, error diteruskan ramah.
     */
    private fun executeJson(build: (String) -> Request): JSONObject {
        val first = base
        try {
            val result = http.newCall(build(first)).execute().use { readJson(it) }
            chooseBase(first)
            return result
        } catch (e: Exception) {
            val bolehCadangan = first == Logic.PRIMARY_BASE &&
                Logic.isNetworkFailure(e)
            if (!bolehCadangan) throw e
            val second = Logic.FALLBACK_BASE
            val result = http.newCall(build(second)).execute().use { readJson(it) }
            chooseBase(second)
            return result
        }
    }

    private fun get(path: String): JSONObject =
        executeJson { forBase -> request(path, forBase).build() }

    fun sections(provider: String): List<Pair<String, String>> {
        val arr = get("/api/provider/$provider/sections").optJSONArray("sections") ?: JSONArray()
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

    fun home(provider: String, section: String = ""): List<CatalogItem> {
        val q = if (section.isEmpty()) "" else "?section=${enc(section)}"
        return parseItems(get("/api/provider/$provider/home$q").optJSONArray("items"), provider)
    }

    fun search(provider: String, query: String): List<CatalogItem> =
        parseItems(
            get("/api/provider/$provider/search?q=${enc(query)}").optJSONArray("items"),
            provider,
        )

    data class Detail(
        val item: CatalogItem,
        val description: String,
        val country: String,
        val episodes: List<Episode>,
        val dubs: List<Dub>,
    )

    fun detail(provider: String, detailPath: String): Detail {
        val o = get("/api/provider/$provider/detail?detailPath=${enc(detailPath)}")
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
            adult = o.optBoolean("adult"),
        )
        val eps = o.optJSONArray("episodes") ?: JSONArray()
        val episodes = (0 until eps.length()).mapNotNull { i ->
            val e = eps.optJSONObject(i) ?: return@mapNotNull null
            Episode(e.optInt("se"), e.optInt("ep"), e.optString("name"))
        }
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
            "/api/provider/$provider/sources?id=${enc(id)}&detailPath=${enc(detailPath)}&se=$se&ep=$ep",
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
            if (url.isEmpty()) null else Caption(c.optString("lang", "Subtitle"), url)
        }
        return sources to captions
    }

    /** Daftarkan sumber hasil resolve perangkat ke proksi server room. */
    fun registerSource(source: PlaySource): String {
        val body = JSONObject()
            .put("url", source.url)
            .put("signCookie", source.signCookie)
            .put("provider", source.provider)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val o = executeJson { forBase ->
            request("/api/movie/register-source", forBase).post(body).build()
        }
        return o.optString("url")
    }

    /** URL server dialihkan ke alamat terpilih sesi ini. */
    fun absolute(pathOrUrl: String): String = Logic.rebaseUrl(pathOrUrl, base)

    // ---- WebSocket room ----

    interface RoomListener {
        fun onJoined(json: JSONObject)
        fun onChat(name: String, text: String, system: Boolean)
        fun onMembers(members: List<String>, hostId: String)
        fun onSync(action: String, state: JSONObject, hostId: String)
        fun onError(message: String)
        fun onClosed()
        fun onStatus(message: String) {}
    }

    @Volatile var myId: String = ""
    @Volatile var hostId: String = ""
    private var ws: WebSocket? = null
    @Volatile private var joinGeneration = 0

    fun joinRoom(name: String, room: String, listener: RoomListener) {
        ws?.close(1000, null)
        // Sesi yang sudah memilih alamat mulai dari sana; sesi baru
        // utama dulu. Kegagalan sebelum joined mencoba alamat lain.
        val candidates = if (baseChosen) {
            listOf(base, Logic.baseCandidates(lastBase).first { it != base })
        } else {
            Logic.baseCandidates(lastBase)
        }
        val generation = ++joinGeneration
        tryJoin(name, room, listener, candidates, 0, generation)
    }

    private fun tryJoin(
        name: String,
        room: String,
        listener: RoomListener,
        candidates: List<String>,
        index: Int,
        generation: Int,
    ) {
        val forBase = candidates[index]
        // Sesi lalu berhasil lewat cadangan: percobaan utama
        // dipendekkan, kemungkinan besar jalur itu masih timeout.
        val client = if (forBase == Logic.PRIMARY_BASE &&
            lastBase == Logic.FALLBACK_BASE
        ) {
            http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).build()
        } else {
            http
        }
        // Origin disesuaikan alamat terpilih: server menerima origin
        // yang sama dengan host tujuan (terbukti 101 di dua alamat).
        val req = Request.Builder()
            .url(Logic.wsUrl(forBase))
            .header("Origin", forBase)
            .build()
        var joined = false
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(
                    JSONObject()
                        .put("type", "join")
                        .put("name", name)
                        .put("room", room)
                        .put("adultMode", false)
                        .toString(),
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = try { JSONObject(text) } catch (_: Exception) { return }
                when (m.optString("type")) {
                    "joined" -> {
                        joined = true
                        chooseBase(forBase)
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

            // Gagal sebelum joined dan masih ada alamat lain: coba
            // alamat berikutnya. Sudah joined: laporkan ramah saja,
            // keadaan room tidak dipindah diam-diam.
            private fun gagalSebelumJoin(t: Throwable?) {
                if (generation != joinGeneration) return
                if (!joined && index + 1 < candidates.size) {
                    listener.onStatus(
                        "Alamat pertama tidak terjangkau, " +
                            "mencoba alamat lain…",
                    )
                    tryJoin(name, room, listener, candidates, index + 1, generation)
                } else {
                    listener.onError(Logic.friendlyError(t))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (joined) {
                    if (generation == joinGeneration) {
                        listener.onError(Logic.friendlyError(t))
                    }
                } else {
                    gagalSebelumJoin(t)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (joined) {
                    if (generation == joinGeneration) listener.onClosed()
                } else {
                    gagalSebelumJoin(null)
                }
            }
        })
    }

    fun sendChat(text: String) {
        ws?.send(JSONObject().put("type", "chat").put("text", text).toString())
    }

    fun sendSync(action: String, extra: JSONObject = JSONObject()) {
        val m = JSONObject().put("type", "sync").put("action", action)
        val keys = extra.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            m.put(k, extra.get(k))
        }
        ws?.send(m.toString())
    }

    fun ping() {
        ws?.send(
            JSONObject().put("type", "ping")
                .put("t0", System.currentTimeMillis()).toString(),
        )
    }

    fun leaveRoom() {
        joinGeneration++
        ws?.close(1000, null)
        ws = null
        roomToken = ""
        myId = ""
        hostId = ""
    }

    val isHost: Boolean get() = myId.isNotEmpty() && myId == hostId
}
