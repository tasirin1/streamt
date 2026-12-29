package id.tasirin.streaming

import java.io.IOException

/** Logika murni (tanpa Android) supaya bisa diuji unit di CI. */

data class CatalogItem(
    val id: String,
    val title: String,
    val type: String,
    val poster: String,
    val year: String,
    val genre: String,
    val rating: String,
    val detailPath: String,
    val provider: String,
    val adult: Boolean = false,
)

data class Episode(val se: Int, val ep: Int, val name: String)

data class Dub(val id: String, val label: String, val detailPath: String)

data class PlaySource(
    val url: String,
    val label: String,
    val quality: Int,
    val codec: String,
    val ext: String,
    val origin: String, // "browser" (resolve perangkat) atau "server" (sudah proksi)
    val signCookie: String = "",
    val provider: String = "moviebox",
)

data class Caption(val lang: String, val url: String)

object Logic {
    // Dua alamat server yang sama (website pemilik): utama lewat
    // Cloudflare Worker, cadangan asal Koyeb langsung. Jalur jaringan
    // sebagian operator bisa timeout ke workers.dev padahal server
    // sehat (bukti perangkat pemilik 2026-12-29), jadi aplikasi
    // mencoba cadangan otomatis.
    const val PRIMARY_BASE = "https://tasirin-streaming.tasirin.workers.dev"
    const val FALLBACK_BASE =
        "https://minor-dennie-tasirin1-8ccfdbfe.cloud.mistral.run"

    const val NETWORK_ERROR =
        "Tidak bisa terhubung ke server. Cek koneksi internet lalu coba lagi."
    const val GENERIC_ERROR = "Terjadi gangguan. Coba lagi sebentar lagi."

    /**
     * Urutan percobaan alamat: utama selalu dulu tiap aplikasi dibuka,
     * cadangan kedua. Alamat terakhir berhasil disimpan pemanggil
     * (untuk memendekkan timeout percobaan utama), tapi tidak
     * mengubah urutan ini.
     */
    fun baseCandidates(lastSuccessful: String?): List<String> =
        listOf(PRIMARY_BASE, FALLBACK_BASE)

    fun wsUrl(base: String): String =
        base.replaceFirst("https://", "wss://") + "/ws"

    /**
     * URL dari server (relatif, atau absolut salah satu alamat kita)
     * dialihkan ke alamat terpilih sesi ini, supaya stream/poster/
     * subtitle konsisten satu alamat. URL pihak lain tidak disentuh.
     */
    fun rebaseUrl(pathOrUrl: String, base: String): String = when {
        pathOrUrl.startsWith("/") -> base + pathOrUrl
        pathOrUrl.startsWith(PRIMARY_BASE) ->
            base + pathOrUrl.removePrefix(PRIMARY_BASE)
        pathOrUrl.startsWith(FALLBACK_BASE) ->
            base + pathOrUrl.removePrefix(FALLBACK_BASE)
        else -> pathOrUrl
    }

    /** Gagal jaringan (timeout, DNS, koneksi ditolak, TLS) -> coba cadangan. */
    fun isNetworkFailure(t: Throwable?): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is IOException) return true
            cur = cur.cause
        }
        return false
    }

    /** Gateway alamat utama bermasalah -> coba cadangan. */
    fun shouldFallback(status: Int): Boolean = status in setOf(502, 503, 504)

    /**
     * Pesan aman untuk ditampilkan: pesan server yang bersih tetap,
     * sisanya (IP, port, nama exception, URL) disamarkan.
     */
    fun friendlyMessage(raw: String?): String {
        val msg = raw?.trim().orEmpty()
        if (msg.isEmpty() || msg.length > 90) return GENERIC_ERROR
        val teknis = Regex(
            "\\d+\\.\\d+\\.\\d+\\.\\d+|failed to connect|port \\d+|" +
                "exception|\\.kt:|https?://|\\b\\w+Exception\\b",
            RegexOption.IGNORE_CASE,
        )
        return if (teknis.containsMatchIn(msg)) GENERIC_ERROR else msg
    }

    fun friendlyError(t: Throwable?): String =
        if (isNetworkFailure(t)) NETWORK_ERROR else friendlyMessage(t?.message)

    private val indoDub = Regex(
        "indonesian dub|indonesia dub|dubbing indonesia|dub indonesia|dub indo|indo dub|bahasa indonesia|^indonesia(n)?$|^indo$",
        RegexOption.IGNORE_CASE,
    )
    private val indoSub = Regex(
        "indonesian sub|indonesia sub|subtitle indonesia|sub indonesia|sub indo|indo sub",
        RegexOption.IGNORE_CASE,
    )

    /** Urutan dub sama website: Indonesia dub, Indonesia sub, lain, Original terakhir. */
    fun dubRank(label: String): Int {
        val l = label.trim()
        return when {
            indoDub.containsMatchIn(l) -> 0
            indoSub.containsMatchIn(l) -> 1
            l.contains("original", ignoreCase = true) -> 3
            else -> 2
        }
    }

    /** Label sumber hanya dub + resolusi (tanpa istilah teknis). */
    fun sourceLabel(source: PlaySource): String {
        val dub = normalizeDubLabel(source.label)
        return if (source.quality > 0) "$dub · ${source.quality}p" else dub
    }

    fun normalizeDubLabel(label: String): String {
        val l = label.trim()
        return when {
            l.isEmpty() -> "Original Audio"
            dubRank(l) == 0 -> "Dub Indonesia"
            dubRank(l) == 1 -> "Sub Indonesia"
            l.equals("esla", true) -> "Spanish Latin"
            l.equals("ptbr", true) -> "Portuguese Brazil"
            else -> l.replaceFirstChar { it.uppercase() }
        }
    }

    /** DASH terbukti jalan lewat proksi; mp4 resource sering 428 dari IP server. */
    fun formatRank(source: PlaySource): Int = when (source.ext.lowercase()) {
        "mpd" -> 0
        "m3u8" -> 1
        "mp4" -> 2
        "mkv" -> 3
        else -> 2
    }

    fun sortSources(sources: List<PlaySource>): List<PlaySource> =
        sources.distinctBy { "${it.url}|${it.quality}|${it.label}|${it.signCookie}" }
            .sortedWith(
                compareBy<PlaySource> { dubRank(it.label) }
                    .thenBy { formatRank(it) }
                    .thenByDescending { it.quality },
            )

    fun sortCaptions(captions: List<Caption>): List<Caption> =
        captions.distinctBy { it.url }.sortedBy {
            if (it.lang.contains("indonesia", true) || it.lang.contains("bahasa", true)) 0 else 1
        }

    /** Gabungan katalog ala mesin pencari: judul sama satu kartu, urutan sumber pertama menang. */
    fun mergeCatalog(lists: List<List<CatalogItem>>): List<CatalogItem> {
        val seen = HashSet<String>()
        val out = ArrayList<CatalogItem>()
        for (list in lists) {
            for (item in list) {
                val key = item.title.trim().lowercase()
                    .replace(Regex("[^a-z0-9]+"), " ").trim() + "|" + item.year
                if (key.length > 2 && seen.add(key)) out.add(item)
            }
        }
        return out
    }

    fun providerInitial(provider: String): String = when (provider) {
        "moviebox" -> "MVB"
        "moviebox-web" -> "MVW"
        "xvideos" -> "XVD"
        "xnxx" -> "NX"
        "pornhub" -> "PNH"
        "rule34video" -> "R34"
        else -> "CSM"
    }

    fun episodeLabel(episode: Episode): String =
        if (episode.se > 0) "S${episode.se} E${episode.ep}" else "Film"
}
