package id.tasirin.streaming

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
