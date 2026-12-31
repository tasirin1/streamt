@file:Suppress(
    "LongMethod",
    "CyclomaticComplexMethod",
    "NestedBlockDepth",
    "TooManyFunctions",
    "ReturnCount",
    "ThrowsCount",
    "LoopWithTooManyJumpStatements",
    "MagicNumber"
)

package id.tasirin.streaming

import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Provider IDLIX dari perangkat pengguna: Cloudflare menolak
 * IP datacenter server (log Koyeb katalog count 0), IP
 * pengguna diterima sama seperti jalur MovieBox. Katalog,
 * pencarian, detail, dan sumber (gerbang play-info, claim,
 * redeem CDN) diambil langsung; sumber/subtitle mentah
 * didaftarkan ke proksi opaque server oleh jalur putar yang
 * sama, URL asli tidak disiarkan ke penonton lain.
 */
class IdlixMobile(private val http: OkHttpClient) {

    companion object {
        private const val MAX_ITEMS = 60
        private const val MAX_SEASONS = 30
        private const val MAX_EPISODES = 500
        private const val MAX_BODY = 4_000_000L
        private val SLUG = Regex("^[a-z0-9][a-z0-9-]{0,170}$")
        private val DETAIL_PATH =
            Regex("^(movie|series)~([a-z0-9][a-z0-9-]{0,170})$")
        private val UUID = Regex("^[A-Za-z0-9-]{8,64}$")
    }

    private val client: OkHttpClient = http.newBuilder()
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private data class Reply(val json: JSONObject?, val cookie: String)

    private fun fetch(
        url: String,
        body: JSONObject? = null,
        cookie: String = ""
    ): Reply {
        val builder = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) " +
                    "AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36"
            )
        if (cookie.isNotEmpty()) builder.header("Cookie", cookie)
        if (body != null) {
            builder.post(
                body.toString()
                    .toRequestBody("application/json".toMediaType())
            )
        }
        return client.newCall(builder.build()).execute().use { res ->
            val text = res.peekBody(MAX_BODY).string()
            val json = if (res.isSuccessful) {
                runCatching { JSONObject(text) }.getOrNull()
            } else {
                null
            }
            val setCookie = res.headers("Set-Cookie")
                .map { it.substringBefore(';').trim() }
                .filter { it.contains('=') }
                .joinToString("; ")
            Reply(json, setCookie)
        }
    }

    private fun get(path: String): JSONObject? =
        runCatching { fetch(S.IDLIX_BASE + path).json }.getOrNull()

    private fun clean(value: String, max: Int): String =
        value.replace(Regex("\\s+"), " ").trim().take(max)

    private fun mapItem(o: JSONObject): CatalogItem? {
        val slug = o.optString("slug")
        if (!SLUG.matches(slug)) return null
        val title = clean(
            o.optString("title").ifEmpty { o.optString("name") },
            200
        )
        if (title.isEmpty()) return null
        val isSeries = o.optString("contentType") == "series" ||
            o.optString("type") == "series" ||
            o.optInt("numberOfSeasons") > 0
        val date = o.optString("releaseDate")
            .ifEmpty { o.optString("firstAirDate") }
        val rating = o.optDouble("voteAverage", 0.0)
        val posterPath = o.optString("posterPath")
            .ifEmpty { o.optString("poster_path") }
        val poster = if (
            posterPath.matches(Regex("^/[A-Za-z0-9._/-]+$"))
        ) {
            "https://image.tmdb.org/t/p/w500$posterPath"
        } else {
            ""
        }
        return CatalogItem(
            id = slug.take(40),
            title = title,
            type = if (isSeries) "series" else "movie",
            poster = poster,
            year = if (date.length >= 4) date.take(4) else "",
            genre = "",
            rating = if (rating > 0) {
                String.format(java.util.Locale.US, "%.1f", rating)
            } else {
                ""
            },
            detailPath = (if (isSeries) "series~" else "movie~") + slug,
            provider = "idlix",
            adult = false
        )
    }

    private fun mapItems(arr: JSONArray?): List<CatalogItem> {
        if (arr == null) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<CatalogItem>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)?.let { mapItem(it) }
                ?: continue
            if (seen.add(item.detailPath)) out.add(item)
            if (out.size >= MAX_ITEMS) break
        }
        return out
    }

    fun home(page: Int): List<CatalogItem> {
        val p = page.coerceIn(1, 50)
        if (p > 1) {
            val data = get(
                "/api/movies?page=$p&limit=36&sort=popularityScore"
            )
            return mapItems(
                data?.optJSONArray("data")
                    ?: data?.optJSONArray("results")
                    ?: data?.optJSONArray("items")
            )
        }
        val data = get("/api/homepage") ?: return emptyList()
        val all = JSONArray()
        for (key in listOf("above", "below")) {
            val sections = data.optJSONArray(key) ?: continue
            for (i in 0 until sections.length()) {
                val items = sections.optJSONObject(i)
                    ?.optJSONArray("data") ?: continue
                for (j in 0 until items.length()) {
                    items.optJSONObject(j)?.let { all.put(it) }
                }
            }
        }
        return mapItems(all)
    }

    fun search(query: String, page: Int): List<CatalogItem> {
        if (page > 1) return emptyList()
        val data = get("/api/search?q=" + enc(clean(query, 100)))
        return mapItems(
            data?.optJSONArray("results")
                ?: data?.optJSONArray("data")
                ?: data?.optJSONArray("items")
        )
    }

    private fun parseDetailPath(detailPath: String): Pair<String, String>? {
        val m = DETAIL_PATH.matchEntire(detailPath) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    fun detail(detailPath: String): Api.Detail {
        val (type, slug) = parseDetailPath(detailPath)
            ?: throw IllegalStateException(Logic.GENERIC_ERROR)
        val api = if (type == "series") "series" else "movies"
        val raw = get("/api/$api/$slug")
            ?: throw IllegalStateException(Logic.GENERIC_ERROR)
        val data = raw.optJSONObject("data") ?: raw
        if (data.optString("slug").isEmpty()) data.put("slug", slug)
        data.put("contentType", type)
        val item = mapItem(data)
            ?: throw IllegalStateException(Logic.GENERIC_ERROR)
        val episodes = ArrayList<Episode>()
        if (type == "series") {
            val seasons = data.optJSONArray("seasons") ?: JSONArray()
            for (i in 0 until minOf(seasons.length(), MAX_SEASONS)) {
                val season = seasons.optJSONObject(i) ?: continue
                val se = season.optInt("seasonNumber")
                var eps = season.optJSONArray("episodes")
                if ((eps == null || eps.length() == 0) && se > 0) {
                    eps = get("/api/series/$slug/season/$se")
                        ?.optJSONObject("season")
                        ?.optJSONArray("episodes")
                }
                if (eps == null) continue
                for (j in 0 until minOf(eps.length(), MAX_EPISODES)) {
                    val e = eps.optJSONObject(j) ?: continue
                    val ep = e.optInt("episodeNumber")
                    if (ep > 0) {
                        episodes.add(
                            Episode(
                                se,
                                ep,
                                clean(e.optString("title"), 120)
                                    .ifEmpty { "Episode $ep" }
                            )
                        )
                    }
                }
            }
            if (episodes.isEmpty()) {
                episodes.add(Episode(1, 1, "Episode 1"))
            }
        } else {
            episodes.add(Episode(0, 1, "Putar"))
        }
        val genres = data.optJSONArray("genres") ?: JSONArray()
        val genre = (0 until genres.length()).mapNotNull { i ->
            val g = genres.optJSONObject(i)
            val name = g?.optString("name") ?: genres.optString(i)
            clean(name, 60).ifEmpty { null }
        }.joinToString(", ")
        return Api.Detail(
            item.copy(genre = genre),
            clean(
                data.optString("overview")
                    .ifEmpty { data.optString("description") },
                2000
            ),
            clean(data.optString("country"), 80),
            episodes.distinctBy { it.se to it.ep }
                .sortedWith(
                    compareBy<Episode> { it.se }.thenBy { it.ep }
                ),
            emptyList()
        )
    }

    private fun cdnUrl(raw: String): String {
        val host = S.IDLIX_CDN
        val pattern = Regex(
            "^https://([a-z0-9-]+\\.)*" + Regex.escape(host) + "/.*",
            RegexOption.IGNORE_CASE
        )
        // Redeem terbukti mengembalikan mp4 CDN MovieBox
        // (hakunaymatata/aoneroom, log Koyeb 2026-12-31):
        // diterima, diputar langsung lokal (proksi 428).
        val alt = Regex(
            "^https://([a-z0-9-]+\\.)*" +
                "(hakunaymatata|aoneroom)\\.com/.*",
            RegexOption.IGNORE_CASE
        )
        return if (pattern.matches(raw) || alt.matches(raw)) {
            raw
        } else {
            ""
        }
    }

    private fun captionUrl(raw: String): String = when {
        cdnUrl(raw).isNotEmpty() -> raw
        raw.startsWith("/") -> "https://" + S.IDLIX_CDN + raw
        else -> ""
    }

    fun sources(detailPath: String, se: Int, ep: Int): Pair<List<PlaySource>, List<Caption>> {
        // Gerbang kadang menolak claim pertama (pemilik
        // 2026-12-31: kadang sumber kosong sama sekali):
        // coba gerbang segar maks 3x sebelum menyerah.
        repeat(3) { attempt ->
            val out = sourcesOnce(detailPath, se, ep)
            if (out.first.isNotEmpty()) return out
            if (attempt < 2) {
                runCatching { Thread.sleep(1200L * (attempt + 1)) }
            }
        }
        return emptyList<PlaySource>() to emptyList()
    }

    private fun sourcesOnce(
        detailPath: String,
        se: Int,
        ep: Int
    ): Pair<List<PlaySource>, List<Caption>> {
        val empty = emptyList<PlaySource>() to emptyList<Caption>()
        val (type, slug) = parseDetailPath(detailPath) ?: return empty
        return runCatching {
            val playType: String
            val uuid: String
            if (type == "series") {
                playType = "episode"
                val eps = get(
                    "/api/series/$slug/season/" + maxOf(se, 1)
                )?.optJSONObject("season")?.optJSONArray("episodes")
                    ?: return empty
                var found = ""
                for (i in 0 until eps.length()) {
                    val e = eps.optJSONObject(i) ?: continue
                    if (e.optInt("episodeNumber") == maxOf(ep, 1)) {
                        found = e.optString("id")
                        break
                    }
                }
                uuid = found
            } else {
                playType = "movie"
                val raw = get("/api/movies/$slug") ?: return empty
                uuid = (raw.optJSONObject("data") ?: raw)
                    .optString("id")
            }
            if (!UUID.matches(uuid)) return empty
            val info = fetch(
                S.IDLIX_BASE + "/api/watch/play-info/$playType/$uuid"
            )
            val gate = info.json?.optJSONObject("data")
                ?: info.json ?: return empty
            // Sebagian judul menjawab langsung tanpa gerbang
            // (paritas website): jangan buang sumbernya.
            if (gate.optString("kind") != "gate") {
                val direct = cdnUrl(
                    gate.optString("url")
                        .ifEmpty { gate.optString("streamUrl") }
                )
                if (direct.isEmpty()) return empty
                val quality = gate.optInt("maxHeight")
                return listOf(
                    PlaySource(
                        url = direct,
                        label = "Original" +
                            if (quality > 0) " ${quality}p" else "",
                        quality = quality,
                        codec = "",
                        ext = Logic.streamExt(direct, ""),
                        origin = "browser",
                        provider = "idlix"
                    )
                ) to emptyList()
            }
            val gateToken = gate.optString("gateToken")
            if (gateToken.isEmpty()) return empty
            val wait = (
                gate.optLong("unlockAt") -
                    gate.optLong("serverNow") + 500
                ).coerceIn(0, 20_000)
            if (wait > 0) Thread.sleep(wait)
            val claimReply = fetch(
                S.IDLIX_BASE + "/api/watch/session/claim",
                JSONObject().put("gateToken", gateToken),
                info.cookie
            )
            val claim = claimReply.json?.optJSONObject("data")
                ?: claimReply.json ?: return empty
            val claimValue = claim.optString("claim")
            val redeemUrl = cdnUrl(claim.optString("redeemUrl"))
            if (claimValue.isEmpty() || redeemUrl.isEmpty()) {
                return empty
            }
            val play = fetch(
                redeemUrl,
                JSONObject().put("claim", claimValue)
            ).json ?: return empty
            val url = cdnUrl(
                play.optString("url")
                    .ifEmpty { play.optString("streamUrl") }
            )
            if (url.isEmpty()) return empty
            val quality = play.optInt(
                "maxHeight",
                claim.optInt("maxHeight")
            )
            val subs = play.optJSONArray("subtitles") ?: JSONArray()
            val captions = (0 until minOf(subs.length(), 20))
                .mapNotNull { i ->
                    val s = subs.optJSONObject(i) ?: return@mapNotNull null
                    val capUrl = captionUrl(
                        s.optString("path").ifEmpty { s.optString("url") }
                    )
                    if (capUrl.isEmpty()) {
                        null
                    } else {
                        Caption(
                            clean(
                                s.optString("label")
                                    .ifEmpty { s.optString("lang") },
                                60
                            ).ifEmpty { "Subtitle" },
                            capUrl,
                            Logic.streamExt(capUrl, "")
                        )
                    }
                }
            val hasIndo = captions.any {
                it.lang.contains("indonesia", ignoreCase = true) ||
                    it.lang.equals("id", ignoreCase = true) ||
                    it.lang.contains("bahasa", ignoreCase = true)
            }
            val dubLabel = if (hasIndo) "Sub Indonesia" else "Original"
            val label = dubLabel +
                if (quality > 0) " ${quality}p" else ""
            listOf(
                PlaySource(
                    url = url,
                    label = label,
                    quality = quality,
                    codec = "",
                    ext = Logic.streamExt(url, ""),
                    origin = "browser",
                    provider = "idlix"
                )
            ) to captions
        }.getOrDefault(empty)
    }
}
