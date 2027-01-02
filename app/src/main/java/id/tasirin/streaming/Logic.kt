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
    // Judul ini punya varian Dub Indonesia (kartu wakil
    // gabungan "... [Indonesian]"): satu kartu menyatu,
    // tanda Dub Indonesia tampil di kartu.
    val indonesianDub: Boolean = false
)

data class Episode(val se: Int, val ep: Int, val name: String)

data class Dub(
    val id: String,
    val label: String,
    val detailPath: String,
    // Provider asal subject dub ini: sumber server subject
    // per-season diminta ke provider pemiliknya, bukan
    // selalu provider wakil detail gabungan.
    val provider: String = "",
    // Penanda season subject pemilik dub ini dari judul
    // varian detail gabungan ("S16" = 16..16,
    // "S16-S30" = 16..30; 0..0 tidak diketahui): jalur
    // utama kosong boleh mencoba nomor season internal
    // subject chunk itu (se=1 / relatif), bukan menebak
    // ke semua dub.
    val seasonFrom: Int = 0,
    val seasonTo: Int = 0
)

/** Hitungan stream mentah per tahap, bahan log diag. */
data class SourceDiag(
    val playInfo: Int = 0,
    val resource: Int = 0,
    val detector: Int = 0,
    val h5: Int = 0
) {
    operator fun plus(other: SourceDiag): SourceDiag = SourceDiag(
        playInfo + other.playInfo,
        resource + other.resource,
        detector + other.detector,
        h5 + other.h5
    )
}

/** Bagian detail satu varian judul, bahan gabungan detail. */
data class DetailParts(
    val item: CatalogItem,
    val description: String,
    val country: String,
    val episodes: List<Episode>,
    val dubs: List<Dub>
)

data class PlaySource(
    val url: String,
    val label: String,
    val quality: Int,
    val codec: String,
    val ext: String,
    val origin: String, // "browser" (resolve perangkat) atau "server" (sudah proksi)
    val signCookie: String = "",
    val provider: String = Logic.FILM_PROVIDER,
)

data class Caption(
    val lang: String, val url: String, val ext: String = "",
)

/** Kandidat respons resource-position/v2 (0.1.74). */
data class ResourceCandidate(
    val id: String,
    val se: Int?,
    val ep: Int?,
    val url: String,
    val quality: Int,
    val signCookie: String = ""
)

/** Resource placeholder yang hendak dipulihkan. */
data class ResourceWant(
    val id: String,
    val se: Int,
    val ep: Int,
    val altSe: Int = 0,
    val altEp: Int = 0,
    val quality: Int = 0,
    val signCookie: String = "",
    val cdnBlock: String = ""
)

/** Hasil pemulihan resource-position yang lolos validasi. */
data class RecoveredResource(val url: String, val quality: Int, val signCookie: String)

/**
 * Satu kejadian log aplikasi ke server. Hanya field
 * whitelist enum/angka: tidak ada judul, kata cari, nama,
 * kode room, URL, token, signCookie, kunci, atau host
 * sumber yang bisa ikut terkirim.
 */
data class ClientLogEvent(
    val t: Long,
    val jenis: String,
    val status: String = "",
    val provider: String = "",
    val jumlah: Int = 0,
    val se: Int = 0,
    val ep: Int = 0,
    val kualitas: Int = 0,
    val ext: String = "",
    val kode: Int = 0,
    val sebab: String = ""
)

object Logic {
    private const val EP_CODE_BASE = 100

    /** Batas episode absolut chunk yang diterima server. */
    const val MAX_ABS_EP = 10000

    /** Caption <= batas ini dummy upstream, bukan subtitle. */
    const val CAPTION_DUMMY_MAX_BYTES = 50L

    // Satu-satunya alamat server aplikasi: asal Koyeb langsung
    // (keputusan pemilik 2026-12-29; alamat perantara dibuang total
    // sesudah terbukti timeout dari jaringan operator pemilik).
    val SERVER_BASE: String
        get() = S.SERVER_BASE

    // Id provider film utama (tersamar di S): nilai kontrak
    // server/data lama tidak berubah, namanya tidak tertulis
    // polos di repository (pemilik 2027-01-02).
    val FILM_PROVIDER: String
        get() = S.FILM_ID
    val FILM_PROVIDER_OLD: String
        get() = S.FILM_ID_OLD

    const val NETWORK_ERROR =
        "Tidak bisa terhubung ke server. Cek koneksi internet lalu coba lagi."
    const val GENERIC_ERROR = "Terjadi gangguan. Coba lagi sebentar lagi."
    const val CACHE_FRESH_MS = 30 * 60 * 1000L
    const val FEED_CODE_MAX = 80
    const val FEED_MODULES_MAX = 12
    const val FEED_NAME_MAX = 60

    // Warna teks chip (ARGB): latar terpilih putih -> teks gelap;
    // latar fokus merah / biasa gelap -> teks terang. Putih di atas
    // putih membuat chip "Semua" tidak terbaca (bug 0.1.1).
    const val CHIP_TEXT_SELECTED = 0xFF0F1115.toInt()
    const val CHIP_TEXT_NORMAL = 0xFFF2F4F8.toInt()
    const val NAV_TEXT_INACTIVE = 0xFF9AA3B2.toInt()
    const val NAV_LABEL_SP = 11f
    const val NAV_LABEL_SP_RAIL = 12f
    const val SPAN_HP = 4
    const val SPAN_TV_XL = 10
    const val SPAN_TV = 8
    const val SPAN_TV_KECIL = 6
    const val SPAN_TV_SEMPIT = 5
    const val LEBAR_TV_XL_DP = 1400
    const val LEBAR_TV_DP = 900
    const val LEBAR_TV_KECIL_DP = 700
    const val POSTER_HP_MIN_DP = 100
    const val POSTER_HP_MAX_DP = 210
    const val POSTER_TV_MIN_DP = 140
    const val POSTER_TV_MAX_DP = 210
    const val REL_DAN_PADDING_DP = 112

    fun chipTextColor(selected: Boolean, focused: Boolean): Int =
        if (selected && !focused) CHIP_TEXT_SELECTED else CHIP_TEXT_NORMAL

    /** 401 server = token room tidak dikenal lagi (mis. server redeploy). */
    fun isRoomGateError(status: Int): Boolean = status == 401

    // Identitas klien upstream adalah kontrak terbukti:
    // nilai acak per instalasi (0.1.31) membuat upstream
    // menolak jalur perangkat dan sumber kosong semua
    // judul (log pemilik 2026-12-31 07:01 WIB). Nilai
    // terbukti dipertahankan tersamar di S, bentuknya
    // divalidasi tes di bawah ini.
    private val gaidRegex = Regex(
        "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$"
    )
    private val clientBuildRegex = Regex("^[1-9][0-9]{18}\\.[0-9a-f]{32}$")

    fun isValidGaid(value: String): Boolean = gaidRegex.matches(value)

    fun isValidClientBuild(value: String): Boolean = clientBuildRegex.matches(value)

    /**
     * Tunggu token room terbit sampai batas waktu; kosong =
     * pemanggil wajib tidak mengirim request ke server sendiri
     * sama sekali (katalog/detail/search/sumber tidak jalan
     * tanpa token). Jam dan tidur disuntik supaya teruji unit.
     */
    fun awaitRoomToken(
        read: () -> String,
        nowMs: () -> Long,
        sleepMs: (Long) -> Unit,
        waitMs: Long,
        pollMs: Long
    ): String {
        val deadline = nowMs() + waitMs
        var token = read()
        while (token.isEmpty() && nowMs() < deadline) {
            sleepMs(pollMs)
            token = read()
        }
        return token
    }

    /**
     * Kerja async/UI hanya jalan selama activity hidup:
     * sesudah keluar aplikasi (onDestroy) hasil fetch,
     * preload, dan callback WebSocket dibuang, bukan
     * menyentuh UI/dialog yang sudah dihancurkan.
     */
    fun shouldRunAsync(destroyed: Boolean): Boolean = !destroyed

    /** Sambung ulang otomatis hanya bila pengguna masih di room. */
    fun shouldAutoRejoin(manualLeave: Boolean, inRoom: Boolean): Boolean =
        inRoom && !manualLeave

    /** Jeda sambung ulang: 1,2,4,8 lalu mentok 15 detik. */
    fun rejoinDelayMs(attempt: Int): Long =
        minOf(1000L shl attempt.coerceIn(0, 4), 15_000L)

    // Peringatan koneksi terputus dikurangi (pemilik
    // 2026-12-30): reconnect singkat pulih diam-diam tanpa
    // toast; peringatan hanya bila putus >=12 detik atau
    // >=3 percobaan gagal, dan hanya sekali per episode putus.
    const val RECONNECT_WARN_AFTER_MS = 12_000L
    const val RECONNECT_WARN_ATTEMPTS = 3

    fun shouldWarnDisconnect(
        disconnectedMs: Long,
        failedAttempts: Int,
        alreadyWarned: Boolean = false,
    ): Boolean = !alreadyWarned &&
        (disconnectedMs >= RECONNECT_WARN_AFTER_MS ||
            failedAttempts >= RECONNECT_WARN_ATTEMPTS)

    /** Toast pulih hanya bila peringatan putus sempat tampil. */
    fun shouldToastReconnected(warned: Boolean): Boolean = warned

    /**
     * Sesi room dipulihkan otomatis sesudah proses dibunuh Android
     * (pindah aplikasi): hanya bila pengguna belum keluar manual
     * (penanda inRoom tersimpan) dan nama+kode room lengkap.
     * Keluar room hanya lewat tombol Keluar.
     */
    fun shouldRestoreSession(inRoom: Boolean, name: String, room: String): Boolean =
        inRoom && name.isNotBlank() && room.trim().length >= 4

    /**
     * Orientasi per layar: TV selalu landscape; HP katalog/detail/
     * gabung portrait, player sensorLandscape (ikut arah pegang,
     * film langsung melebar tanpa menunggu kunci rotasi dibuka).
     */
    fun orientationMode(screen: String, isTv: Boolean): String = when {
        isTv -> "landscape"
        screen == "player" -> "sensorLandscape"
        else -> "portrait"
    }

    /**
     * Dua mode tampilan (usul pemilik 2026-12-30): HP bar
     * bawah, TV rel samping kiri karena bar bawah tidak bisa
     * diklik/dijangkau D-pad di STB. Pilihan manual di
     * Pengaturan menang atas deteksi leanback; nilai tak
     * dikenal kembali Otomatis.
     */
    fun tvMode(pref: String, detectedTv: Boolean): Boolean = when (pref) {
        "tv" -> true
        "hp" -> false
        else -> detectedTv
    }

    /** Letak navigasi utama mengikuti mode tampilan. */
    fun navPlacement(tv: Boolean): String = if (tv) "side" else "bottom"

    /** Tombol Pengaturan memutar Otomatis → TV → HP → Otomatis. */
    fun nextNavPref(pref: String): String = when (pref) {
        "auto" -> "tv"
        "tv" -> "hp"
        else -> "auto"
    }

    /** Nilai pilihan tampilan tersimpan yang sah; lain = auto. */
    fun sanitizeNavPref(pref: String?): String = if (pref == "tv" || pref == "hp") pref else "auto"

    /** Label pilihan tampilan + hasil efektifnya saat Otomatis. */
    fun navModeLabel(pref: String, detectedTv: Boolean): String = when {
        pref == "tv" -> "Tampilan: TV (rel samping)"
        pref == "hp" -> "Tampilan: HP (bar bawah)"
        detectedTv -> "Tampilan: Otomatis (TV, rel samping)"
        else -> "Tampilan: Otomatis (HP, bar bawah)"
    }

    /**
     * Kolom grid poster: HP tetap 4; TV jangan cuma 4
     * (pemilik 2026-12-30) — mengikuti lebar nyata layar,
     * TV 1080p (960dp) 8 per baris, lebih lebar 10.
     */
    fun catalogSpan(tv: Boolean, widthDp: Int): Int = when {
        !tv -> SPAN_HP
        widthDp >= LEBAR_TV_XL_DP -> SPAN_TV_XL
        widthDp >= LEBAR_TV_DP -> SPAN_TV
        widthDp >= LEBAR_TV_KECIL_DP -> SPAN_TV_KECIL
        else -> SPAN_TV_SEMPIT
    }

    /**
     * Lebar thumbnail dewasa dalam satuan kolom: HP 1 kolom
     * penuh; TV 2-3 per baris rapi, bukan selebar layar.
     */
    fun wideSpanSize(tv: Boolean, span: Int): Int = if (tv) maxOf(2, (span + 2) / 3) else span

    /**
     * Tinggi poster tegak 2:3 mengikuti lebar kartu nyata
     * (website aspect-ratio 2/3): HP lebar/tablet dulu tetap
     * 128dp sehingga poster gepeng terpotong; TV sama rumus
     * dengan batas min/maks layar besar.
     */
    fun posterHeightDp(tv: Boolean, widthDp: Int, span: Int): Int {
        val chromeDp = if (tv) REL_DAN_PADDING_DP else HP_GRID_PADDING_DP
        val cardDp = (widthDp - chromeDp) / maxOf(1, span)
        val height = cardDp * POSTER_RATIO_NUM / POSTER_RATIO_DEN
        return if (tv) {
            height.coerceIn(POSTER_TV_MIN_DP, POSTER_TV_MAX_DP)
        } else {
            height.coerceIn(POSTER_HP_MIN_DP, POSTER_HP_MAX_DP)
        }
    }

    /**
     * Ukuran decode poster (dp) = lebar kartu nyata persis:
     * pemanggil mengubah dp ke px (override(dp(w))), jadi
     * bitmap tepat selebar piksel kartu. Dulu dikali 2 di
     * sini lalu dikali density lagi di pemanggil = bitmap
     * 2x piksel kartu (memori 4x) tanpa manfaat visual,
     * jank scroll di STB/HP kentang. Thumbnail lebar
     * dibatasi 240dp, poster 160dp.
     */
    const val POSTER_DECODE_MIN_DP = 80
    const val POSTER_DECODE_MAX_DP = 160
    const val WIDE_DECODE_MIN_DP = 160
    const val WIDE_DECODE_MAX_DP = 240
    const val HP_GRID_PADDING_DP = 32
    const val CARD_MIN_DP = 48
    const val WIDE_RATIO_NUM = 9
    const val WIDE_RATIO_DEN = 16
    const val POSTER_RATIO_NUM = 3
    const val POSTER_RATIO_DEN = 2

    fun posterDecodeDp(
        wide: Boolean,
        tv: Boolean,
        widthDp: Int,
        span: Int,
    ): Pair<Int, Int> {
        val safeSpan = maxOf(1, span)
        val contentDp = if (tv) {
            widthDp - REL_DAN_PADDING_DP
        } else {
            widthDp - HP_GRID_PADDING_DP
        }
        val cardDp = (contentDp / safeSpan).coerceAtLeast(CARD_MIN_DP)
        return if (wide) {
            val wideCardDp = cardDp * wideSpanSize(tv, safeSpan)
            val w = wideCardDp.coerceIn(WIDE_DECODE_MIN_DP, WIDE_DECODE_MAX_DP)
            w to (w * WIDE_RATIO_NUM / WIDE_RATIO_DEN)
        } else {
            val w = cardDp.coerceIn(POSTER_DECODE_MIN_DP, POSTER_DECODE_MAX_DP)
            w to (w * POSTER_RATIO_NUM / POSTER_RATIO_DEN)
        }
    }

    /** Urutan item navigasi utama, sama bar bawah dan rel TV. */
    val NAV_KEYS = listOf("beranda", "cari", "chat", "riwayat", "anda")

    /** Indeks item aktif untuk fokus awal rel; tak dikenal = 0. */
    fun navIndex(active: String): Int = NAV_KEYS.indexOf(active).coerceAtLeast(0)

    /** Label tombol layar penuh player mengikuti keadaannya. */
    fun fullscreenLabel(isFullscreen: Boolean): String =
        if (isFullscreen) "Keluar penuh" else "Layar penuh"

    /** Tombol D-pad yang membangunkan kontrol player. */
    val DPAD_WAKE_KEYS = setOf("ok", "up", "down", "left", "right")

    /**
     * Kontrol player tersembunyi di fullscreen tidak bisa
     * dimunculkan lagi pakai D-pad (bug pemilik 2026-12-30):
     * tekanan D-pad pertama hanya memunculkan kontrol +
     * fokus play/pause, tidak seek/pause tak sengaja.
     * Lembar chat/detail/menu terbuka: D-pad menavigasi
     * lembar itu, bukan membangunkan kontrol.
     */
    fun wakeController(
        screen: String,
        controllerVisible: Boolean,
        sheetOpen: Boolean,
        keyName: String
    ): Boolean = screen == "player" &&
        !controllerVisible &&
        !sheetOpen &&
        keyName in DPAD_WAKE_KEYS

    /**
     * Panel episode samping kanan (pemilik 2027-01-01:
     * "muncul saat klik kanan dpad dan bisa memilih episode
     * di sini"). Kanan membuka panel saat kontrol sembunyi
     * (keadaan nonton biasa) atau fokus sudah di tepi kanan
     * kontrol (gear/layar penuh/maju), supaya navigasi
     * kanan antar-ikon dan seek di seek bar tidak dirampas.
     * Kiri saat panel terbuka menutupnya. Lembar lain
     * terbuka: D-pad menavigasi lembar itu dulu.
     */
    /**
     * Kunci hari Asia/Jakarta (sinkron harian beranda):
     * cache katalog kemarin tidak dipulihkan sesudah ganti
     * hari. Murni dari millis supaya bisa dites.
     */
    fun jakartaDayKey(atMillis: Long): String {
        val cal = java.util.Calendar.getInstance(
            java.util.TimeZone.getTimeZone("Asia/Jakarta")
        )
        cal.timeInMillis = atMillis
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return "%04d-%02d-%02d".format(y, m, d)
    }

    /** Cache katalog segar: hari sama dan umur <30 menit. */
    fun catalogCacheFresh(cachedDay: String, cachedAt: Long, now: Long): Boolean =
        cachedDay == jakartaDayKey(now) && now - cachedAt in 0 until CACHE_FRESH_MS

    /** Kode modul feed dari section chip "feed:<code>". */
    fun feedSectionCode(section: String): String =
        if (section.startsWith("feed:")) section.removePrefix("feed:").take(FEED_CODE_MAX) else ""

    fun episodePanelKeyAction(
        panelOpen: Boolean,
        otherSheetOpen: Boolean,
        keyName: String,
        controllerVisible: Boolean,
        focusAtRightEdge: Boolean
    ): String = when {
        panelOpen && keyName == "left" -> "close"
        panelOpen -> ""
        otherSheetOpen -> ""
        keyName == "right" &&
            (!controllerVisible || focusAtRightEdge) -> "open"
        else -> ""
    }

    /** Indeks grup episode (per 50) yang memuat episode kini. */
    fun episodePanelGroupIndex(episodes: List<Episode>, current: Episode?): Int {
        if (current == null) return 0
        val idx = episodeGroups(episodes).indexOfFirst { (_, group) ->
            group.any { it.se == current.se && it.ep == current.ep }
        }
        return if (idx < 0) 0 else idx
    }

    /** Baris episode panel: label + nama + penanda kini. */
    fun episodeRowLabel(episode: Episode, current: Episode?): String {
        val label = episodeLabel(episode)
        val name = episode.name.trim()
        val named = if (name.isNotEmpty() && name != label) {
            "$label · $name"
        } else {
            label
        }
        val isCurrent = current != null &&
            episode.se == current.se &&
            episode.ep == current.ep
        return if (isCurrent) "$named · Sedang diputar" else named
    }

    // Kontrol player gambar sendiri ala YouTube (pemilik
    // 2026-12-30 15:54: kontrol bawaan ExoPlayer jelek):
    // seek bar merah 0..1000, waktu ringkas, auto-hide.
    const val SEEK_BAR_MAX = 1000
    const val CONTROLS_HIDE_MS = 4000L
    const val SKIP_MS = 10_000L
    const val MS_PER_SEC = 1000L

    /** Waktu player: 0:07, 12:34, 1:02:03; tak dikenal 0:00. */
    fun formatPlayerTime(ms: Long): String {
        val totalSec = (ms / MS_PER_SEC).coerceAtLeast(0)
        val sec = totalSec % 60
        val min = (totalSec / 60) % 60
        val hour = totalSec / 3600
        return if (hour > 0) {
            "%d:%02d:%02d".format(hour, min, sec)
        } else {
            "%d:%02d".format(totalSec / 60, sec)
        }
    }

    /** Label waktu: posisi / durasi, durasi tak dikenal sendiri. */
    fun playerTimeLabel(positionMs: Long, durationMs: Long): String = if (durationMs > 0) {
        "${formatPlayerTime(positionMs)} / ${formatPlayerTime(durationMs)}"
    } else {
        formatPlayerTime(positionMs)
    }

    /** Progres seek bar 0..1000 dari posisi/durasi. */
    fun seekProgress(positionMs: Long, durationMs: Long): Int = if (durationMs <= 0) {
        0
    } else {
        (positionMs.coerceIn(0, durationMs) * SEEK_BAR_MAX / durationMs).toInt()
    }

    /** Posisi tujuan dari progres seek bar 0..1000. */
    fun seekPositionMs(progress: Int, durationMs: Long): Long = if (durationMs <= 0) {
        0L
    } else {
        progress.coerceIn(0, SEEK_BAR_MAX).toLong() * durationMs / SEEK_BAR_MAX
    }

    /** Lompat maju/mundur dibatasi awal/akhir film. */
    fun skipPositionMs(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
        val target = positionMs + deltaMs
        return if (durationMs > 0) {
            target.coerceIn(0, durationMs)
        } else {
            target.coerceAtLeast(0)
        }
    }

    /**
     * Langkah D-pad kiri/kanan di seek bar: sekitar 10 detik
     * berapa pun durasi film. Increment tetap 10/1000 dulu
     * berarti 72 detik per tekan di film 2 jam dan 3 detik
     * di klip 5 menit.
     */
    const val SEEK_KEY_INCREMENT_DEFAULT = 10
    const val SEEK_KEY_INCREMENT_MAX = 50

    fun seekKeyIncrement(durationMs: Long): Int = if (durationMs <= 0) {
        SEEK_KEY_INCREMENT_DEFAULT
    } else {
        ((SKIP_MS * SEEK_BAR_MAX + durationMs / 2) / durationMs)
            .toInt().coerceIn(1, SEEK_KEY_INCREMENT_MAX)
    }

    /** Tombol media remote STB/TV -> aksi player. */
    fun mediaKeyAction(keyName: String): String = when (keyName) {
        "play-pause" -> "toggle"
        "play" -> "play"
        "pause" -> "pause"
        "fast-forward" -> "forward"
        "rewind" -> "rewind"
        else -> ""
    }

    /**
     * Auto-hide kontrol: hanya saat memutar, tanpa lembar
     * chat/detail/menu terbuka, dan tidak sedang menggeser
     * seek. Pause = kontrol tetap tampil (ala YouTube).
     */
    fun shouldAutoHideControls(
        playing: Boolean,
        sheetOpen: Boolean,
        seekDragging: Boolean
    ): Boolean = playing && !sheetOpen && !seekDragging

    // Danmaku ala website: 6 lane di paruh atas video, lane
    // dilacak sampai kosong supaya pesan tidak bertabrakan.
    const val DANMAKU_LANES = 6
    const val DANMAKU_MAX_ON_SCREEN = 12

    /** Lane bebas pertama; semua sibuk = lane paling cepat kosong. */
    /** Lane bebas pertama; semua sibuk = -1 (pesan dilewati,
     * bukan ditumpuk di lane yang masih terisi). */
    fun danmakuLane(laneFreeAt: LongArray, nowMs: Long): Int =
        laneFreeAt.indexOfFirst { it <= nowMs }

    /** Durasi meluncur ikut panjang teks terbaca (~14 char/dtk). */
    fun danmakuFlyMs(textLength: Int): Long =
        (6000L + textLength * 1000L / 14).coerceIn(7000L, 30000L)

    /** Posisi vertikal lane: 6% + 14% per lane (paruh atas saja). */
    fun danmakuLaneTopPercent(lane: Int): Int = 6 + lane.coerceIn(0, 5) * 14

    fun danmakuShouldFly(
        enabled: Boolean, playing: Boolean, system: Boolean, onScreen: Int,
    ): Boolean = enabled && playing && !system && onScreen < DANMAKU_MAX_ON_SCREEN

    /**
     * Status sesudah muat/sambung berhasil: pesan sukses selalu
     * menang, error lama tidak boleh tertinggal di samping
     * katalog yang sudah tampil (bug screenshot 0.1.3).
     */
    fun statusAfterSuccess(success: String): String = success

    /**
     * Error baru saat konten sudah tampil: status katalog
     * dipertahankan (null = jangan timpa), error cukup toast.
     * Belum ada konten: error ditampilkan sebagai status.
     */
    fun statusOnError(itemCount: Int, error: String): String? =
        if (itemCount > 0) null else error

    /** Error lama dibersihkan begitu sambung lagi berhasil. */
    fun statusAfterRejoin(
        current: String, itemCount: Int,
        adultMode: Boolean = false, section: String = "",
    ): String =
        if (current == NETWORK_ERROR || current == GENERIC_ERROR) {
            if (itemCount > 0) {
                catalogStatusLabel(itemCount, adultMode, section)
            } else ""
        } else current

    /**
     * Hasil halaman berikut: sebagian provider gagal tapi ada
     * judul baru = halaman maju TAPI wajib ditandai + bisa
     * dicoba lagi halaman yang sama; dulu halaman provider
     * gagal terlewat diam-diam selamanya.
     */
    fun paginationOutcome(
        beforeCount: Int, afterCount: Int, hadError: Boolean,
    ): String = when {
        afterCount > beforeCount && hadError -> "advance-partial"
        afterCount > beforeCount -> "advance"
        hadError -> "retry"
        else -> "ended"
    }

    fun wsUrl(): String =
        SERVER_BASE.replaceFirst("https://", "wss://") + S.E_WS

    /**
     * URL relatif dari server dibuat absolut ke alamat server;
     * URL absolut pihak lain tidak disentuh.
     */
    fun absoluteUrl(pathOrUrl: String): String = when {
        pathOrUrl.startsWith("//") -> "https:$pathOrUrl"
        pathOrUrl.startsWith("/") -> SERVER_BASE + pathOrUrl
        else -> pathOrUrl
    }

    /** Skema http/https tanpa peduli huruf besar/kecil. */
    fun isHttpUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        return u.startsWith("http://") || u.startsWith("https://") ||
            u.startsWith("//")
    }

    /**
     * Header token room/poster/cookie dewasa hanya boleh ke
     * server sendiri. URL absolut pihak lain (poster mentah,
     * stream host, subtitle) yang dimuat langsung dulu ikut
     * membawa token room ke CDN asing.
     */
    fun isServerUrl(url: String): Boolean {
        val u = url.trim()
        if (u.startsWith("/") && !u.startsWith("//")) return true
        val lower = u.lowercase()
        val base = SERVER_BASE.lowercase()
        return lower == base || lower.startsWith("$base/")
    }

    const val HTTP_SUCCESS_MIN = 200
    const val HTTP_SUCCESS_MAX = 299
    const val POSTER_TOKEN_MIN_LENGTH = 16
    const val POSTER_TOKEN_MAX_LENGTH = 512
    const val ACCOUNT_TOKEN_MAX_LENGTH = 4096
    const val HTTPS_PORT = "443"
    const val HOST_LABEL_MAX = 63
    const val IPV4_PARTS = 4
    const val IPV4_OCTET_MAX = 255
    const val IP_A_PRIVATE_10 = 10
    const val IP_A_LOOPBACK = 127
    const val IP_A_MULTICAST = 224
    const val IP_A_LINK_LOCAL = 169
    const val IP_B_LINK_LOCAL = 254
    const val IP_A_PRIVATE_172 = 172
    const val IP_B_PRIVATE_172_MIN = 16
    const val IP_B_PRIVATE_172_MAX = 31
    const val IP_A_PRIVATE_192 = 192
    const val IP_B_PRIVATE_192 = 168
    const val IP_B_192_88 = 88
    const val IP_C_192_88 = 99
    const val IP_A_BENCHMARK = 198
    const val IP_B_BENCHMARK_MIN = 18
    const val IP_B_BENCHMARK_MAX = 19
    const val IP_A_CGNAT = 100
    const val IP_B_CGNAT_MIN = 64
    const val IP_B_CGNAT_MAX = 127
    const val IP_B_DOC_192 = 0
    const val IP_C_DOC_192 = 2
    const val IP_B_DOC_198 = 51
    const val IP_C_DOC_198 = 100
    const val IP_A_DOC_203 = 203
    const val IP_C_DOC_203 = 113

    /** Provider yang dikenal aplikasi; di luar ini ditolak. */
    val KNOWN_PROVIDERS = setOf(
        FILM_PROVIDER,
        "xvideos",
        "xnxx",
        "pornhub",
        "rule34video",
        "custom"
    )

    fun isKnownProvider(provider: String): Boolean = provider.trim() in KNOWN_PROVIDERS

    /**
     * Provider lama provider web lama (dihapus 0.1.76) dinormalisasi
     * ke provider film hanya untuk data lama (riwayat/sesi/meta
     * host versi lama); id itu sendiri tidak lagi dikenal
     * sebagai provider/path (providerPathSegment null).
     */
    fun normalizeProvider(provider: String): String = if (
        provider.trim() == FILM_PROVIDER_OLD
    ) {
        FILM_PROVIDER
    } else {
        provider.trim()
    }

    /**
     * Segmen path provider: hanya id dikenal, di-encode sebagai
     * satu segmen (spasi %20, garis miring tidak bisa menyusup
     * jadi segmen path lain). Null = provider tidak dikenal.
     */
    fun providerPathSegment(provider: String): String? {
        val id = provider.trim()
        if (!isKnownProvider(id)) return null
        return java.net.URLEncoder.encode(id, "UTF-8")
            .replace("+", "%20")
    }

    /** Provider dari respons server; asing jatuh ke provider asal. */
    fun knownProviderOr(raw: String, fallback: String): String {
        val normalized = normalizeProvider(raw)
        return if (isKnownProvider(normalized)) {
            normalized
        } else {
            normalizeProvider(fallback)
        }
    }

    /**
     * Token poster hanya diterima dari respons sukses dan hanya
     * bila bentuknya token wajar (tanpa spasi/kontrol, panjang
     * terbatas). Respons error/bentuk aneh tidak menimpa dan
     * tidak mengosongkan token yang sedang berlaku.
     */
    fun acceptedPosterToken(status: Int, header: String?, current: String): String {
        if (status !in HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX) {
            return current
        }
        val token = header?.trim().orEmpty()
        val shapeOk = token.length in
            POSTER_TOKEN_MIN_LENGTH..POSTER_TOKEN_MAX_LENGTH &&
            token.all {
                it.isLetterOrDigit() || it in "-._~+/="
            }
        return if (shapeOk) token else current
    }

    /**
     * Token akun upstream dari server (login env Koyeb pemilik):
     * hanya bentuk token wajar yang diterima, kosong/aneh =
     * kosong supaya jalur visitor fallback. Token hanya memori
     * proses di pemanggil, tidak pernah prefs/log.
     */
    fun acceptedAccountToken(raw: String?): String {
        val token = raw?.trim().orEmpty()
        val shapeOk = token.length in 1..ACCOUNT_TOKEN_MAX_LENGTH && token.all {
            it.isLetterOrDigit() || it in "-._~+/="
        }
        return if (shapeOk) token else ""
    }

    /**
     * URL media/subtitle dari server hanya boleh proksi server
     * sendiri: path relatif API server atau https host server
     * persis. http, host asing, protocol-relative, userinfo,
     * backslash, dan skema lain ditolak. Mp4 langsung perangkat
     * tetap hanya lewat aturan directMp4 yang sudah terbukti.
     */
    fun isAllowedServerMediaUrl(url: String): Boolean {
        val path = serverMediaPathCandidate(url.trim())
        return path.isNotEmpty() && isSafeServerMediaPath(path)
    }

    private fun serverMediaPathCandidate(u: String): String = when {
        u.isEmpty() || u.any { it.isWhitespace() || it == '\\' } -> ""
        u.startsWith(S.E_API) -> u
        u.lowercase().startsWith("https://") ->
            absoluteServerMediaPath(u)
        else -> ""
    }

    // Path absolut wajib path API yang sama dengan relatif:
    // dulu host server sendiri boleh path apa pun, jadi
    // URL sumber/subtitle/sync bisa menunjuk endpoint
    // server lain dan diputar berheader token room.
    private fun absoluteServerMediaPath(u: String): String {
        val authority = u.substringAfter("://")
            .substringBefore("/").substringBefore("?")
            .substringBefore("#")
        val host = authority.substringBefore(":").lowercase()
            .trimEnd('.')
        val port = authority.substringAfter(":", "")
        val serverHost = SERVER_BASE.substringAfter("://")
            .substringBefore("/").lowercase()
        val slash = u.indexOf('/', "https://".length)
        val authorityOk = listOf(
            !authority.contains("@"),
            host == serverHost,
            port.isEmpty() || port == HTTPS_PORT,
            slash >= 0
        ).all { it }
        return if (authorityOk) u.substring(slash) else ""
    }

    private fun isSafeServerMediaPath(path: String): Boolean {
        val lowerPath = path.lowercase()
        // Double-encode (%252e = %2e sesudah satu decode) di
        // bagian path ditolak juga: path media sah hanya id
        // opaque tanpa % sama sekali, jadi %25 di path tidak
        // punya pemakaian sah. Query dibiarkan (id poster).
        val pathOnly = lowerPath.substringBefore("?")
        return listOf(
            path.startsWith(S.E_API),
            !lowerPath.contains(".."),
            !lowerPath.contains("%2e"),
            !lowerPath.contains("%2f"),
            !lowerPath.contains("%5c"),
            !pathOnly.contains("%25"),
            path.all {
                it.isLetterOrDigit() || it in "/_~.%+=&?;-"
            }
        ).all { it }
    }

    fun serverMediaPath(url: String): String {
        val u = url.trim()
        if (!isAllowedServerMediaUrl(u) || u.startsWith(S.E_API)) {
            return u
        }
        val slash = u.indexOf('/', "https://".length)
        return if (slash >= 0) u.substring(slash) else u
    }

    /** Jeda minimum antar-kirim chat klien (anti spam/flood). */
    const val CHAT_MIN_INTERVAL_MS = 600L

    fun chatSendAllowed(lastSentMs: Long, nowMs: Long): Boolean =
        lastSentMs <= 0L || nowMs - lastSentMs >= CHAT_MIN_INTERVAL_MS

    /** Kunci inti frame sync; data tambahan tidak menimpanya. */
    fun isSyncCoreKey(key: String): Boolean = key == "type" || key == "action"

    // ---- Pengerasan challenge v0.1.63 (S3/S4/R3/R4) ----

    /** Alfabet kode room acak: tanpa huruf/angka mirip. */
    const val ROOM_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** Kode acak 8 karakter (40 bit), naik dari 6 (30 bit). */
    const val ROOM_CODE_RANDOM_LENGTH = 8

    /**
     * Kode room acak dari sumber acak pemanggil (wajib
     * SecureRandom di UI, bukan Random biasa): indeks di luar
     * rentang dilipat modulo supaya tidak crash.
     */
    fun randomRoomCode(nextInt: (Int) -> Int): String {
        val alphabet = ROOM_CODE_ALPHABET
        return (1..ROOM_CODE_RANDOM_LENGTH).map {
            val i = nextInt(alphabet.length)
            alphabet[((i % alphabet.length) + alphabet.length) % alphabet.length]
        }.joinToString("")
    }

    /** Aksi sync yang boleh dikirim klien (sama server). */
    val SYNC_SEND_ACTIONS = setOf("anchor", "stop", "url", "play", "pause", "seek", "caption")

    /** Aksi sync masuk sah: kirim + promoted dari server. */
    val SYNC_RECV_ACTIONS = SYNC_SEND_ACTIONS + "promoted"

    fun isSyncSendAction(action: String): Boolean = action in SYNC_SEND_ACTIONS

    fun isSyncRecvAction(action: String): Boolean = action in SYNC_RECV_ACTIONS

    /**
     * Jeda minimum sync keluar per aksi, cermin ember server:
     * anchor heartbeat 2 detik (klien sah 5 detik), aksi lain
     * 200 ms. Aksi asing tidak pernah boleh.
     */
    const val SYNC_ANCHOR_MIN_MS = 2000L
    const val SYNC_MIN_MS = 200L

    fun syncSendAllowed(action: String, lastSentMs: Long, nowMs: Long): Boolean {
        if (!isSyncSendAction(action)) return false
        val minMs = if (action == "anchor") SYNC_ANCHOR_MIN_MS else SYNC_MIN_MS
        return lastSentMs <= 0L || nowMs - lastSentMs >= minMs
    }

    /** Frame WS masuk raksasa ditolak sebelum parse JSON. */
    const val MAX_WS_FRAME_CHARS = 128_000

    fun isWsFrameAllowed(length: Int): Boolean = length in 0..MAX_WS_FRAME_CHARS

    /**
     * Bentuk token room sah (server: 24 char base64url):
     * rotasi token dari frame joined bentuk asing ditolak,
     * token lama yang sah tidak ditimpa.
     */
    const val ROOM_TOKEN_MIN_LENGTH = 16
    const val ROOM_TOKEN_MAX_LENGTH = 64

    fun isRoomTokenShape(token: String): Boolean {
        val t = token.trim()
        val lengthOk = t.length in ROOM_TOKEN_MIN_LENGTH..ROOM_TOKEN_MAX_LENGTH
        return lengthOk && t.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    /**
     * Body respons melebihi cap: dari content-length terdeklarasi
     * atau hasil peek cap+1 yang terbukti lebih panjang. Body
     * terpotong diam-diam tidak lagi lolos parse setengah.
     */
    fun isBodyTooLarge(declaredBytes: Long, peekedChars: Int, capBytes: Long): Boolean =
        declaredBytes > capBytes || peekedChars.toLong() > capBytes

    /** Page katalog/search sah 1..50; negatif dilipat ke 1. */
    const val PAGE_MAX = 50

    fun clampPage(page: Int): Int = page.coerceIn(1, PAGE_MAX)

    /** Season/episode sah >= 0 (0 = film); negatif ke 0. */
    fun clampSeEp(value: Int): Int = value.coerceAtLeast(0)

    /**
     * Poster server sudah opaque dari proksi server; poster
     * mentah katalog dewasa dari perangkat dilewatkan proksi
     * poster server sama website, bukan dimuat langsung.
     */
    fun posterUrl(poster: String): String {
        val p = poster.trim()
        return when {
            p.startsWith("/") && !p.startsWith("//") -> SERVER_BASE + p
            // Huruf besar "HTTP://" dulu lolos dari proksi dan
            // dimuat langsung berheader token: bocor + sumber
            // terlihat. Skema asing (data:/file:) dibuang.
            isHttpUrl(p) -> {
                SERVER_BASE + S.E_POSTER_Q +
                    java.net.URLEncoder.encode(absoluteUrl(p), "UTF-8")
            }
            else -> ""
        }
    }

    /**
     * Data upstream perangkat null = semua host gagal
     * (jaringan/wilayah/token), bukan katalog kosong: lempar
     * error supaya UI menampilkan Coba lagi, bukan "tidak ada
     * hasil" + pagination berhenti selamanya.
     */
    fun <T> requireMobileData(data: T?): T =
        data ?: throw IOException(NETWORK_ERROR)

    /** Gagal jaringan (timeout, DNS, koneksi ditolak, TLS). */
    fun isNetworkFailure(t: Throwable?): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is IOException) return true
            cur = cur.cause
        }
        return false
    }

    /** Status gateway server bermasalah, tampilkan pesan jaringan. */
    fun isGatewayError(status: Int): Boolean = status in setOf(502, 503, 504)

    /**
     * Pesan aman untuk ditampilkan: pesan server yang bersih tetap,
     * sisanya (IP, port, nama exception, URL) disamarkan.
     */
    private val technicalRegex = Regex(
        "\\d+\\.\\d+\\.\\d+\\.\\d+|failed to connect|port \\d+|" +
            "exception|\\.kt:|https?://|\\b\\w+Exception\\b",
        RegexOption.IGNORE_CASE,
    )

    fun friendlyMessage(raw: String?): String {
        val msg = raw?.trim().orEmpty()
        if (msg.isEmpty() || msg.length > 90) return GENERIC_ERROR
        return if (technicalRegex.containsMatchIn(msg)) GENERIC_ERROR else msg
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

    /**
     * Urutan sumber (pemilik 2026-12-30): Dub Indonesia,
     * Sub Indonesia, Original, baru dub/sub bahasa lain.
     * Label kosong adalah Original Audio (normalizeDubLabel).
     */
    fun dubRank(label: String): Int {
        val l = label.trim()
        return when {
            indoDub.containsMatchIn(l) -> 0
            indoSub.containsMatchIn(l) -> 1
            l.isEmpty() || l.contains("original", ignoreCase = true) -> 2
            else -> 3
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

    /**
     * Ekstensi stream dinormalisasi: server/provider bisa
     * menyebut kind "dash"/"hls" bukan "mpd"/"m3u8". Tanpa ini
     * player tidak diberi MIME manifest dan URL proksi opaque
     * (tanpa ekstensi) ditebak progressive: manifest gagal.
     */
    fun normalizeStreamExt(ext: String): String =
        when (ext.trim().lowercase().removePrefix(".")) {
            "dash" -> "mpd"
            "hls", "mpegurl", "x-mpegurl" -> "m3u8"
            "matroska" -> "mkv"
            else -> ext.trim().lowercase().removePrefix(".")
        }

    /** DASH terbukti jalan lewat proksi; mp4 resource sering 428 dari IP server. */
    fun formatRank(source: PlaySource): Int = when (normalizeStreamExt(source.ext)) {
        "mpd" -> 0
        "m3u8" -> 1
        "mp4" -> 2
        "mkv" -> 3
        else -> 2
    }

    /** Codec HEVC dari nama codec sumber (hevc/h265/hev1/hvc1). */
    fun isHevcCodec(codec: String): Boolean {
        val c = codec.lowercase()
        return listOf("hevc", "h265", "hev1", "hvc1").any { c.contains(it) }
    }

    /** Codec H.264 dari nama codec sumber (h264/avc). */
    fun isH264Codec(codec: String): Boolean {
        val c = codec.lowercase()
        return c.contains("h264") || c.contains("avc")
    }

    /**
     * Peringkat codec untuk perangkat tanpa decoder HEVC
     * perangkat keras (STB/HP lama, atau HEVC hanya perangkat
     * lunak yang patah di 1080p): H.264 teratas, codec tak
     * dikenal (mp4 resource lazimnya H.264) di tengah, HEVC
     * terakhir. Perangkat mampu HEVC: semua 0, urutan terbukti
     * pemilik tidak berubah.
     */
    fun codecRank(source: PlaySource, hevcSupported: Boolean): Int = when {
        hevcSupported -> 0
        isH264Codec(source.codec) -> 0
        isHevcCodec(source.codec) -> 2
        else -> 1
    }

    // Kelas error decoder Media3: kode 4xxx.
    const val DECODER_ERROR_MIN = 4000
    const val DECODER_ERROR_MAX = 4999

    /**
     * Identitas minimal khusus play-info (pemilik
     * 2027-01-02: akun sama penuh di aplikasi resmi,
     * pratinjau 15:02 di sini walau token akun terpakai).
     * Referensi publik klien terminal upstream PR #294 membuktikan
     * live: identitas penuh (version_name/model/region/
     * timezone/dll) dijawab stream pratinjau 900 detik
     * untuk sebagian judul; identitas kecil ini (package,
     * version_code, os_version, device_id + gaid yang
     * sama, tag build) + alamat penonton ditahan
     * (cloudfront-viewer-address 0.0.0.0:443) dijawab
     * stream penuh. Hanya play-info; katalog/detail/
     * search/resource tetap identitas normal terbukti.
     * Gaid/build tidak diacak (0.1.31 ditolak upstream).
     */
    @Suppress("LongParameterList")
    fun minimalPlayClientInfo(
        packageName: String,
        versionCode: Int,
        osVersion: String,
        deviceId: String,
        gaid: String,
        clientBuild: String
    ): List<Pair<String, Any>> = listOf(
        "package_name" to packageName,
        "version_code" to versionCode,
        "os_version" to osVersion,
        "device_id" to deviceId,
        "gaid" to gaid,
        "X-Client-Build" to clientBuild
    )

    /** User-Agent pasangan identitas minimal play-info. */
    fun minimalPlayUserAgent(
        packageName: String,
        versionCode: Int,
        osVersion: String,
        model: String
    ): String {
        val build = when (osVersion) {
            "9" -> "PQ3A.190605.03081104"
            "10" -> "QP1A.191005.007.A3"
            "11" -> "RP1A.200720.011"
            "12" -> "S1B.220414.015"
            else -> "TQ2A.230405.003"
        }
        return "$packageName/$versionCode (Linux; U; " +
            "Android $osVersion; en_US; $model; " +
            "Build/$build; Cronet/135.0.7012.3)"
    }

    fun isDecoderErrorCode(errorCode: Int): Boolean =
        errorCode in DECODER_ERROR_MIN..DECODER_ERROR_MAX

    fun sortSources(sources: List<PlaySource>, hevcSupported: Boolean = true): List<PlaySource> {
        val deduped = sources.distinctBy {
            "${it.url}|${it.quality}|${it.label}|${it.signCookie}"
        }

        // mp4 resource hasil resolve perangkat terikat IP peminta
        // dan ditolak CDN 428 lewat proksi server (log Koyeb
        // 2026-12-30): sembunyikan HANYA bila dub+resolusi yang
        // sama punya varian terbukti jalan (DASH/HLS/server),
        // sama website. Satu-satunya varian tetap tampil.
        fun variantKey(s: PlaySource): String =
            "${normalizeDubLabel(s.label).lowercase()}|${s.quality}"

        fun isDeviceMp4(s: PlaySource): Boolean =
            s.origin == "browser" && s.ext.lowercase() == "mp4"
        // Varian HEVC tidak menyembunyikan mp4 di perangkat
        // tanpa decoder HEVC: mp4 itu justru jalan keluarnya.
        val playableKeys = deduped.filter {
            !isDeviceMp4(it) && codecRank(it, hevcSupported) < 2
        }.map { variantKey(it) }.toSet()
        return deduped.filter {
            !isDeviceMp4(it) || variantKey(it) !in playableKeys
        }.sortedWith(
            compareBy<PlaySource> { dubRank(it.label) }
                .thenBy { codecRank(it, hevcSupported) }
                .thenBy { formatRank(it) }
                .thenByDescending { it.quality }
        )
    }

    /** Kunci identitas satu sumber (sama kunci dedupe sortSources). */
    fun sourceKey(source: PlaySource): String =
        "${source.url}|${source.quality}|${source.label}|${source.signCookie}"

    /**
     * Gabung delta sumber yang baru selesai di-resolve ke daftar
     * yang sudah tampil (pemilik 2026-12-30 15:52: muat satu-satu,
     * bukan spinner lama lalu muncul sekaligus). Urutan parsial
     * selalu urutan akhir yang sama (Dub Indonesia -> Sub
     * Indonesia -> Original -> bahasa lain) atas sumber yang
     * sudah tiba; delta dobel tidak menggandakan, mp4 yang
     * varian DASH-nya tiba belakangan disembunyikan.
     */
    fun mergePartialSources(
        current: List<PlaySource>,
        incoming: List<PlaySource>,
        hevcSupported: Boolean = true
    ): List<PlaySource> = sortSources(current + incoming, hevcSupported)

    /**
     * Indeks fokus sesudah daftar parsial berubah: fokus ikut
     * sumber yang sama walau sumber baru masuk di atasnya
     * (pilihan pengguna tidak bergeser). Sumber fokus yang
     * hilang (disembunyikan varian DASH dub+resolusi sama /
     * terpotong batas tampil) mewariskan fokus ke varian
     * penggantinya, atau posisi terdekat. -1 = jangan merebut
     * fokus (belum ada fokus di daftar / daftar kosong).
     */
    fun partialFocusIndex(
        previous: List<PlaySource>,
        focusedKey: String?,
        next: List<PlaySource>
    ): Int {
        val same = next.indexOfFirst { sourceKey(it) == focusedKey }
        val prevIndex = previous.indexOfFirst { sourceKey(it) == focusedKey }
        val gone = previous.getOrNull(prevIndex)
        val variant = if (gone == null) {
            -1
        } else {
            next.indexOfFirst {
                normalizeDubLabel(it.label) == normalizeDubLabel(gone.label) &&
                    it.quality == gone.quality
            }
        }
        return when {
            focusedKey.isNullOrEmpty() || next.isEmpty() -> -1
            same >= 0 -> same
            prevIndex < 0 -> -1
            variant >= 0 -> variant
            else -> minOf(prevIndex, next.lastIndex)
        }
    }

    /**
     * Caption Indonesia dikenali dari semua bentuk label
     * upstream: "Bahasa Indonesia", "Indonesian", "indo",
     * kode "id"/"ind"/"in" termasuk "id-ID"/"in_ID" (dulu
     * kode berstrip lolos, subtitle bahasa lain teratas).
     */
    fun isIndonesianCaption(lang: String): Boolean {
        val l = lang.trim().lowercase()
        val code = Regex("(^|[^a-z])(id|ind|in)([^a-z]|$)")
        // "Bahasa Melayu"/"Bahasa Malaysia" bukan Indonesia:
        // kata "bahasa" saja dulu mengangkat caption Melayu
        // jadi Indonesia, buruan caption Indonesia berhenti
        // dan pilihan otomatis memutar Melayu.
        val malayWords = listOf("melayu", "malaysia", "malay")
        val malay = malayWords.any { l.contains(it) } &&
            !l.contains("indonesia")
        // "Bahasa" saja bukan penanda Indonesia: "Bahasa
        // Arab"/"Bahasa Inggris" dulu terangkat Indonesia
        // dan buruan caption Indonesia berhenti.
        val indo = l.contains("indo") ||
            l == "bahasa" ||
            code.containsMatchIn(l)
        return indo && !malay
    }

    /** Indonesia selalu teratas, bahasa lain urutan asal. */
    fun sortCaptions(captions: List<Caption>): List<Caption> =
        captions.distinctBy { it.url }.sortedBy {
            if (isIndonesianCaption(it.lang)) 0 else 1
        }

    /**
     * Berburu subtitle menyusul (paritas caption hunt
     * website, pemilik 2026-12-31: versi Original Audio
     * tidak ada sumber subtitle Indonesia): extCaptions
     * play-info/resource bisa kosong atau hanya bahasa
     * lain padahal caption Indonesia ada di endpoint
     * caption per-stream. Berburu hanya bila ada sumber
     * yang bisa diputar dan belum ada caption Indonesia;
     * caption bahasa lain saja tidak menghentikan buruan.
     */
    fun needsCaptionHunt(captions: List<Caption>, hasSources: Boolean): Boolean =
        hasSources && captions.none { isIndonesianCaption(it.lang) }

    /**
     * Urutan dub yang diburu caption-nya: Original Audio
     * dulu (kasus pemilik), lalu Sub/Dub Indonesia, baru
     * bahasa lain. Label kosong adalah Original Audio.
     */
    fun captionHuntDubRank(label: String): Int = when (dubRank(label)) {
        2 -> 0
        1 -> 1
        0 -> 2
        else -> 3
    }

    // Batas total buruan caption: 24 percobaan yang masing-
    // masing bisa mencoba 3 host x 30 detik tidak boleh
    // menahan hasil akhir sumber/autoplay ber menit-menit
    // di jaringan lambat. Sumber parsial sudah tampil;
    // buruan yang lewat batas menyerah dengan caption ada.
    const val CAPTION_HUNT_BUDGET_MS = 12_000L

    /** Sisa anggaran buruan caption, tidak pernah negatif. */
    fun captionHuntRemainingMs(
        startMs: Long,
        nowMs: Long,
        budgetMs: Long = CAPTION_HUNT_BUDGET_MS
    ): Long = (budgetMs - (nowMs - startMs)).coerceAtLeast(0)

    // Ketahanan resolver ala klien terminal upstream (0.1.77,
    // implementasi ulang): bearer H5 basi pulih sekali,
    // failover host lebih dalam terbatas, token
    // single-flight, deadline resolver parsial aman.
    // Identitas terbukti (termasuk X-Client-Build) tidak
    // diubah batch ini.
    private const val HTTP_TOO_MANY = 429
    private const val HTTP_SERVER_ERROR = 500

    /**
     * Bearer H5 basi (401/403 padahal bearer terkirim):
     * kosongkan dan ulangi sekali tanpa bearer, client-
     * token lokal pola ada. Tanpa bearer atau sudah
     * diulang tidak berputar lagi (budget sekali).
     * Ejaan header X-No-High-* jalur search dan stream
     * berbeda di kode lama; tidak diseragamkan tanpa
     * bukti live perangkat (catatan 0.1.77).
     */
    fun h5StaleBearerRetry(
        code: Int,
        hadBearer: Boolean,
        alreadyRetried: Boolean
    ): Boolean = hadBearer && !alreadyRetried &&
        (code == HTTP_UNAUTHORIZED || code == HTTP_FORBIDDEN)

    // Cooldown singkat host gagal jaringan/5xx dan cap
    // Retry-After 429: host sakit tidak dihajar tiap
    // request, tapi pulih sendiri tanpa restart.
    const val HOST_COOLDOWN_MS = 15_000L
    const val HOST_RETRY_AFTER_CAP_MS = 10_000L
    private const val HOST_RETRY_AFTER_DEFAULT_MS = 5_000L
    private const val MILLIS_PER_SECOND = 1000L

    // Anggaran total satu request mobile: sama batas
    // lama 3 host x call timeout 30 detik. Host ke-4/5
    // kini dicoba bila gagalnya cepat, deadline total
    // tidak dilonggarkan liar dan tanpa racing.
    const val HOST_FAILOVER_BUDGET_MS = 90_000L

    /**
     * Urutan coba host: sticky host sukses terakhir
     * pertama selama tidak cooldown, lalu host sehat
     * lain, host cooldown paling belakang urut masa
     * tunggu habis. Semua host tetap ada di urutan
     * (semua cooldown = tetap dicoba, bukan menyerah).
     */
    fun hostFailoverOrder(
        sticky: Int,
        hostCount: Int,
        cooldownUntilMs: List<Long>,
        nowMs: Long
    ): List<Int> {
        val all = (0 until hostCount).toList()
        val base = listOf(sticky.coerceIn(0, hostCount - 1)) +
            all.filter { it != sticky }
        val healthy = base.filter {
            (cooldownUntilMs.getOrNull(it) ?: 0L) <= nowMs
        }
        val cooling = base.filter {
            (cooldownUntilMs.getOrNull(it) ?: 0L) > nowMs
        }.sortedBy { cooldownUntilMs.getOrNull(it) ?: 0L }
        return healthy + cooling
    }

    /**
     * Lama cooldown host sesudah satu percobaan gagal:
     * jaringan (code null) dan 5xx jeda singkat, 429
     * menghormati Retry-After detik dengan cap kecil,
     * kode lain (401/403/404) host sehat tidak dihukum.
     */
    fun hostCooldownMs(code: Int?, retryAfter: String?): Long =
        when {
            code == null || code >= HTTP_SERVER_ERROR ->
                HOST_COOLDOWN_MS
            code == HTTP_TOO_MANY -> {
                val seconds = retryAfter?.trim()?.toLongOrNull()
                if (seconds == null) {
                    HOST_RETRY_AFTER_DEFAULT_MS
                } else {
                    (seconds * MILLIS_PER_SECOND).coerceIn(
                        MILLIS_PER_SECOND,
                        HOST_RETRY_AFTER_CAP_MS
                    )
                }
            }
            else -> 0L
        }

    /**
     * Host berikut hanya dicoba selama anggaran total
     * request tersisa; percobaan pertama selalu jalan
     * supaya request tidak mati sebelum mencoba.
     */
    fun hostAttemptAllowed(
        startMs: Long,
        nowMs: Long,
        attemptIndex: Int,
        budgetMs: Long = HOST_FAILOVER_BUDGET_MS
    ): Boolean = attemptIndex <= 0 ||
        nowMs - startMs < budgetMs

    /**
     * Single-flight refresh token: hanya thread yang
     * melihat bearer masih basi/kosong yang refresh;
     * bearer segar hasil thread lain tidak di-refresh
     * ulang (anti stampede pool dub/caption/preload).
     */
    fun tokenRefreshNeeded(current: String, used: String): Boolean =
        current.isEmpty() || current == used

    // Deadline resolver parsial: satu pass dub maks
    // 2 x call timeout, total utama+retry chunk maks
    // 4 x call timeout. Hasil parsial yang sudah emit
    // dipertahankan pemanggil; pass yang lewat deadline
    // dibatalkan, bukan ditunggu tanpa batas.
    const val RESOLVER_PASS_BUDGET_MS = 60_000L
    const val RESOLVER_TOTAL_BUDGET_MS = 120_000L

    /** Deadline absolut satu pass resolver. */
    fun resolverPassDeadlineMs(
        startMs: Long,
        passStartMs: Long,
        firstPass: Boolean
    ): Long = if (firstPass) {
        startMs + RESOLVER_PASS_BUDGET_MS
    } else {
        minOf(
            passStartMs + RESOLVER_PASS_BUDGET_MS,
            startMs + RESOLVER_TOTAL_BUDGET_MS
        )
    }

    /** Sisa anggaran resolver, tidak pernah negatif. */
    fun resolverRemainingMs(
        startMs: Long,
        nowMs: Long,
        budgetMs: Long
    ): Long = captionHuntRemainingMs(startMs, nowMs, budgetMs)

    /**
     * Fallback error melompat ke URL berbeda: manifest DASH yang
     * sama dipecah per resolusi, mencoba resolusi berikut URL
     * identik hanya menghabiskan jatah fallback.
     */
    fun nextFallbackIndex(
        sources: List<PlaySource>,
        current: Int,
        decoderError: Boolean = false,
    ): Int {
        val currentSource = sources.getOrNull(current)
        val currentUrl = currentSource?.url.orEmpty()
        var result = -1
        if (currentSource != null && decoderError) {
            // Decoder gagal (mis. HEVC 10-bit di STB lama):
            // lompat langsung ke sumber non-HEVC terbaik di
            // seluruh daftar (dub sama didahulukan, lalu H.264,
            // format terbukti, kualitas dekat), bukan sumber
            // berikut yang bisa HEVC lagi / dub bahasa lain dan
            // menghabiskan jatah fallback 2 kali.
            val candidate = sources.indices
                .filter {
                    sources[it].url != currentUrl &&
                        !isHevcCodec(sources[it].codec)
                }
                .minWithOrNull(
                    compareBy<Int> {
                        if (dubRank(sources[it].label) ==
                            dubRank(currentSource.label)
                        ) 0 else 1
                    }.thenBy { codecRank(sources[it], false) }
                        .thenBy { formatRank(sources[it]) }
                        .thenBy {
                            kotlin.math.abs(
                                sources[it].quality - currentSource.quality,
                            )
                        },
                )
            if (candidate != null) result = candidate
        }
        if (result < 0 && currentSource != null) {
            result = sources.indices.firstOrNull {
                it > current && sources[it].url != currentUrl
            } ?: -1
        }
        return result
    }

    /**
     * Gabungan katalog ala mesin pencari: judul sama satu kartu.
     * Kunci mempertahankan huruf non-Latin (judul Jepang/Korea
     * dulu runtuh jadi satu kunci kosong), membedakan film vs
     * series dan poster film vs thumbnail dewasa lebar, dan
     * tahun kosong cocok dengan tahun berapa pun (tidak dobel).
     * Varian "... [Indonesian]" menyatu ke kartu judul yang
     * sama (keputusan pemilik 2026-12-31 08:43: satu kartu,
     * bukan kartu terpisah): kartu wakilnya diberi tanda
     * Dub Indonesia, bukan hilang ter-dedupe. Subject
     * rentang season ("Attack on Titan S1-S6" rating 9.1,
     * bukti aplikasi upstream pemilik 2026-12-31) juga
     * judul yang sama dan jadi wakil kartu: varian
     * [Indonesian] rating 6.6 yang terbukti subject S4
     * Indonesian sub tidak boleh diangkat sebagai wakil.
     */
    fun mergeCatalog(lists: List<List<CatalogItem>>): List<CatalogItem> {
        // Indeks hash, bukan pindai ulang daftar tampil per item
        // (O(n^2) + titleKey/regex berulang membuat scroll katalog
        // panjang jank di STB): semantik dedupe sama persis.
        val out = ArrayList<CatalogItem>()
        val seenYears = HashMap<String, HashSet<String>>()
        val seenAdult = HashSet<String>()
        val indexByKey = HashMap<String, MutableList<Int>>()
        for (list in lists) {
            for (item in list) {
                if (isCatalogDuplicate(item, seenYears, seenAdult)) {
                    upgradeCardRepresentative(out, indexByKey, item)
                } else {
                    val key = variantTitleKey(item.title) +
                        "|" + item.type
                    indexByKey.getOrPut(key) { ArrayList() }.add(out.size)
                    out.add(item)
                }
            }
        }
        return out
    }

    // Duplikat judul sama: wakil kartu adalah subject
    // terlengkap (rentang season S1-S6 + rating tertinggi,
    // bukan varian [Indonesian] rating rendah subject
    // per-season), tanda Dub Indonesia dari varian mana
    // pun tetap menempel, detailnya mengumpulkan semua
    // varian. Posisi kartu tidak berubah.
    private fun upgradeCardRepresentative(
        out: MutableList<CatalogItem>,
        indexByKey: Map<String, List<Int>>,
        item: CatalogItem
    ) {
        if (isAdultProvider(item.provider)) return
        val key = variantTitleKey(item.title) + "|" + item.type
        val index = indexByKey[key]?.firstOrNull { i ->
            out[i].year.isEmpty() ||
                item.year.isEmpty() ||
                out[i].year == item.year
        } ?: return
        val current = out[index]
        val dubFlag = hasIndonesianDub(current) ||
            hasIndonesianDub(item)
        out[index] = if (
            cardRepresentativeScore(item) >
            cardRepresentativeScore(current)
        ) {
            item.copy(
                poster = item.poster.ifEmpty { current.poster },
                year = item.year.ifEmpty { current.year },
                genre = item.genre.ifEmpty { current.genre },
                rating = item.rating.ifEmpty { current.rating },
                indonesianDub = dubFlag
            )
        } else if (dubFlag && !current.indonesianDub) {
            current.copy(indonesianDub = true)
        } else {
            current
        }
    }

    /**
     * Duplikat katalog + catat ke indeks. Non-dewasa: kunci
     * judul+tipe, tahun kosong cocok tahun berapa pun. Dewasa:
     * hanya identitas provider+detailPath (judul generik sama
     * dari video berbeda tidak runtuh jadi satu kartu).
     */
    private fun isCatalogDuplicate(
        item: CatalogItem,
        seenYears: HashMap<String, HashSet<String>>,
        seenAdult: HashSet<String>,
    ): Boolean {
        val key = variantTitleKey(item.title)
        return when {
            key.isEmpty() -> true
            isAdultProvider(item.provider) ->
                item.detailPath.isNotEmpty() &&
                    !seenAdult.add(item.provider + "|" + item.detailPath)
            else -> {
                val indexKey = key + "|" + item.type
                val years = seenYears[indexKey]
                val duplicate = years != null &&
                    ("" in years || item.year.isEmpty() || item.year in years)
                if (!duplicate) {
                    seenYears.getOrPut(indexKey) { HashSet() }.add(item.year)
                }
                duplicate
            }
        }
    }

    /**
     * Caption mentah http/https (termasuk huruf besar dan
     * protocol-relative) wajib didaftarkan ke proksi dulu;
     * dulu "HTTP://..." lolos dan dimuat langsung berheader
     * token room ke CDN asing.
     */
    fun captionNeedsRegister(url: String): Boolean =
        isHttpUrl(url) && !isServerUrl(url)

    /**
     * Identitas sync hanya stream proksi opaque server
     * (sumber terdaftar proksi/sumber server): URL CDN langsung tidak
     * pernah disiarkan. Dugaan pemilik 2026-12-30 teruji log:
     * aplikasi memang sudah mendaftarkan sumber, yang ditolak
     * 428 adalah IP server mengambil mp4 resource. Karena itu
     * mp4 tanpa varian terbukti diputar langsung lokal dari
     * perangkat yang resolve (directMp4Url), sync tetap proksi.
     */
    fun isProxyStreamPath(path: String): Boolean {
        val p = path.trim()
        if (!p.startsWith(S.E_STREAM)) return false
        val id = p.removePrefix(S.E_STREAM)
        return id.isNotEmpty() &&
            id.all {
                it.isLetterOrDigit() || it == '_' || it == '-'
            }
    }

    /**
     * Kandidat mp4 langsung dari perangkat yang me-resolve:
     * mp4 resource upstream terikat IP peminta, proksi server
     * ditolak CDN 428, sedangkan perangkat ini diberi URL
     * untuk IP-nya sendiri. Hanya mp4 browser upstream
     * https publik tanpa signCookie. URL hanya diputar lokal;
     * sync tetap id proksi + meta, tidak disiarkan ke penonton.
     */
    fun directMp4Candidate(source: PlaySource): String {
        val url = source.url.trim()
        val authority = url.substringAfter("://", "")
            .substringBefore("/").substringBefore("?")
            .substringBefore("#")
        // Userinfo/port asing: "https://x@127.0.0.1/a.mp4"
        // dulu lolos karena host terbaca "x@127.0.0.1" dan
        // player menembak localhost perangkat sendiri.
        val port = authority.substringAfter(":", "")
        val authorityOk = !authority.contains("@") &&
            !authority.contains("%") &&
            !authority.startsWith("[") &&
            (port.isEmpty() || port == HTTPS_PORT)
        val host = authority.substringBefore(":").lowercase()
            .trimEnd('.')
        val providerOk = normalizeProvider(source.provider) ==
            FILM_PROVIDER
        val formatOk = source.ext.lowercase() == "mp4"
        val eligible = source.origin == "browser" &&
            providerOk &&
            source.signCookie.isEmpty() &&
            formatOk &&
            url.lowercase().startsWith("https://") &&
            authorityOk &&
            isPublicHost(host)
        return if (eligible) url else ""
    }

    private fun isPublicHost(host: String): Boolean = !isNamedPrivateHost(host) &&
        isFqdnHost(host) &&
        isPublicNumericHost(host)

    private fun isNamedPrivateHost(host: String): Boolean =
        listOf("localhost", "local", "internal", "home", "lan")
            .any { host == it || host.endsWith(".$it") }

    // Host wajib FQDN label wajar: bentuk angka tunggal/
    // heksa (2130706433, 0x7f000001) yang ditafsir
    // resolver sebagai 127.0.0.1 tidak lolos.
    private fun isFqdnHost(host: String): Boolean = host.contains(".") &&
        host.split(".").all { isHostLabel(it) }

    private fun isHostLabel(label: String): Boolean = listOf(
        label.isNotEmpty(),
        label.length <= HOST_LABEL_MAX,
        label.all { it.isLetterOrDigit() || it == '-' },
        !label.startsWith("-"),
        !label.endsWith("-")
    ).all { it }

    private fun isPublicNumericHost(host: String): Boolean {
        if (!host.all { it.isDigit() || it == '.' }) return true
        // IP literal wajib dotted-decimal persis: oktal
        // (0177.0.0.1) dan bentuk pendek ditolak.
        val parts = host.split(".")
        val octets = parts.map { it.toIntOrNull() }
        val shapeOk = listOf(
            parts.size == IPV4_PARTS,
            parts.all { it == "0" || !it.startsWith("0") },
            octets.all { it != null && it in 0..IPV4_OCTET_MAX }
        ).all { it }
        return shapeOk &&
            !isPrivateIp(
                octets.getOrNull(0) ?: -1,
                octets.getOrNull(1) ?: -1,
                octets.getOrNull(2) ?: -1
            )
    }

    private fun isPrivateIp(a: Int, b: Int, c: Int): Boolean = when (a) {
        0, IP_A_PRIVATE_10, IP_A_LOOPBACK -> true
        in IP_A_MULTICAST..IPV4_OCTET_MAX -> true
        IP_A_LINK_LOCAL -> b == IP_B_LINK_LOCAL
        IP_A_PRIVATE_172 ->
            b in IP_B_PRIVATE_172_MIN..IP_B_PRIVATE_172_MAX
        IP_A_PRIVATE_192 -> isPrivate192(b, c)
        IP_A_BENCHMARK -> isBenchmark198(b, c)
        IP_A_CGNAT -> b in IP_B_CGNAT_MIN..IP_B_CGNAT_MAX
        IP_A_DOC_203 -> b == IP_B_DOC_192 && c == IP_C_DOC_203
        else -> false
    }

    private fun isPrivate192(b: Int, c: Int): Boolean = when (b) {
        IP_B_PRIVATE_192, IP_B_DOC_192 -> true
        IP_B_192_88 -> c == IP_C_192_88
        else -> false
    }

    private fun isBenchmark198(b: Int, c: Int): Boolean =
        b in IP_B_BENCHMARK_MIN..IP_B_BENCHMARK_MAX ||
            (b == IP_B_DOC_198 && c == IP_C_DOC_198)

    /**
     * Langsung hanya bila daftar ini tidak punya varian
     * terbukti jalan lewat proksi (DASH/HLS/sumber server):
     * jalur proksi tetap pilihan utama.
     */
    fun directMp4Url(source: PlaySource, sources: List<PlaySource>): String {
        val hasProven = sources.any {
            it.origin == "server" ||
                it.ext.lowercase() in setOf("mpd", "m3u8")
        }
        return if (hasProven) "" else directMp4Candidate(source)
    }

    /** Episode detector/resource cocok se/ep yang diminta. */
    fun episodeMatches(raw: String?, se: Int, ep: Int): Boolean {
        val text = raw?.trim().orEmpty()
        val pattern = "^s(\\d+)[\\s._-]*e(\\d+)$"
        val m = Regex(pattern, RegexOption.IGNORE_CASE).find(text)
        val code = text.toIntOrNull()
        return when {
            se == 0 && ep == 0 -> true
            text.isEmpty() -> true
            m != null -> {
                val sameSe = m.groupValues[1].toIntOrNull() == se
                val sameEp = m.groupValues[2].toIntOrNull() == ep
                sameSe && sameEp
            }
            code == null -> false
            else -> {
                val codes = setOf(
                    0,
                    ep,
                    se * EP_CODE_BASE + ep,
                    se * EP_CODE_BASE * EP_CODE_BASE + ep
                )
                code in codes
            }
        }
    }

    /**
     * Inisial sumber untuk TAMPILAN (0.1.76): upstream tanpa
     * inisial (kosong, pemanggil menyaring pemisah), provider
     * lain tetap XVD/NX/PNH/R34/CSM.
     */
    fun providerInitial(provider: String): String = when (
        normalizeProvider(provider)
    ) {
        FILM_PROVIDER -> ""
        "xvideos" -> "XVD"
        "xnxx" -> "NX"
        "pornhub" -> "PNH"
        "rule34video" -> "R34"
        else -> "CSM"
    }

    /**
     * Inisial provider untuk log internal saja (whitelist
     * enum, tidak tampil): upstream tetap MVB supaya log
     * server bisa membedakan sumber; MVW sudah dibuang.
     */
    fun providerLogInitial(provider: String): String = when (
        normalizeProvider(provider)
    ) {
        FILM_PROVIDER -> "MVB"
        "xvideos" -> "XVD"
        "xnxx" -> "NX"
        "pornhub" -> "PNH"
        "rule34video" -> "R34"
        else -> "CSM"
    }

    /** Auto muat halaman berikut saat scroll mendekati bawah. */
    fun shouldLoadMore(
        lastVisible: Int, total: Int, loading: Boolean, ended: Boolean,
    ): Boolean = !loading && !ended && total > 0 && lastVisible >= total - 6

    /**
     * Halaman berikut dianggap habis bila tidak ada judul baru
     * (kosong atau semua duplikat judul yang sudah tampil).
     */
    fun pageEnded(beforeCount: Int, afterCount: Int): Boolean =
        afterCount <= beforeCount

    /** Gabung halaman baru ke katalog tampil, dedupe judul sama. */
    fun appendCatalog(
        existing: List<CatalogItem>, pages: List<List<CatalogItem>>,
    ): List<CatalogItem> = mergeCatalog(listOf(existing) + pages)

    /**
     * Urutan katalog Mode Dewasa: poster film 3 baris pertama,
     * lalu thumbnail lebar dewasa, lalu sisa poster. Sebelumnya
     * thumbnail dewasa terkubur sesudah semua poster film
     * (±33 judul) sehingga layar atas terlihat tidak berubah
     * walau mode aktif dan data dewasa sudah termuat (log server
     * 2026-12-29 19:48-19:55 WIB membuktikan fetch 200 semua).
     */
    fun orderCatalog(
        items: List<CatalogItem>, adultMode: Boolean,
    ): List<CatalogItem> {
        // Varian Dub Indonesia ("... [Indonesian]") diangkat
        // ke depan katalog juga, bukan hanya pencarian:
        // kelihatan jelas, tidak tersembunyi di detail.
        if (!adultMode) return raiseIndonesian(items)
        val wide = items.filter { isAdultProvider(it.provider) }
        if (wide.isEmpty()) return raiseIndonesian(items)
        val posters = raiseIndonesian(
            items.filter { !isAdultProvider(it.provider) }
        )
        return posters.take(12) + wide + posters.drop(12)
    }

    /**
     * Label status katalog: normal cukup jumlah judul
     * (inisial upstream tidak tampil, 0.1.76), dewasa tetap
     * menyebut inisial provider dewasa + Mode Dewasa.
     */
    fun catalogStatusLabel(
        count: Int, adultMode: Boolean, section: String = "",
    ): String =
        if (adultMode) {
            "$count judul · XVD/NX/PNH/R34 · Mode Dewasa"
        } else if (isFranchiseSection(section)) {
            "$count judul · urutan cerita"
        } else {
            "$count judul"
        }

    /** Kunci kategori tersimpan per mode, sama website browse:*:1/0. */
    fun browseSectionPrefKey(adultMode: Boolean): String =
        "browse:catalog:" + if (adultMode) "1" else "0"

    /**
     * Chip kategori provider dewasa dikunci prefix provider
     * ("xvideos:trending") supaya tidak bertabrakan dengan
     * section upstream; parse mengembalikan provider + key asli.
     */
    fun adultSectionKey(provider: String, key: String): String =
        "$provider:$key"

    fun parseAdultSection(section: String): Pair<String, String>? {
        val provider = section.substringBefore(":", "")
        if (!isAdultProvider(provider)) return null
        val key = section.substringAfter(":", "")
        return if (key.isEmpty()) null else provider to key
    }

    /**
     * Kategori Mode Dewasa sama website: katalog utama
     * upstream dewasa (adult:9/Midnight) + kata cari nyata,
     * sesudahnya section nyata provider dewasa. Chip normal
     * (Trending/Hollywood/dst) TIDAK tampil di mode dewasa —
     * klarifikasi pemilik 2026-12-29 20:08 WIB.
     */
    val ADULT_CATEGORIES = listOf(
        "adult:9" to "Semua", "midnight" to "Midnight",
        "hentai" to "Hentai", "adult" to "Adult",
        "erotic" to "Erotic", "jav" to "JAV", "ecchi" to "Ecchi",
        "porn" to "Porn", "uncensored" to "Uncensored",
        "sex" to "Sex", "anime hentai" to "Anime Hentai",
    )

    /**
     * Chip dewasa: Semua + modul feed dewasa asli
     * provider hari ini (tabId=9, sinkron harian) +
     * kategori kata statis + section provider, dedupe.
     */
    fun adultChips(
        providerSections: List<Pair<String, String>>,
        feedSections: List<Pair<String, String>> = emptyList(),
    ): List<Pair<String, String>> {
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, String>>()
        val ordered = listOf(ADULT_CATEGORIES.first()) +
            feedSections.filter { it.first.startsWith("feed:") } +
            ADULT_CATEGORIES.drop(1) + providerSections
        for (chip in ordered) {
            if (chip.first.isNotEmpty() && seen.add(chip.first)) out.add(chip)
        }
        return out
    }

    fun isAdultCategory(section: String): Boolean =
        ADULT_CATEGORIES.any { it.first == section }

    /**
     * Kategori waralaba (pemilik 2026-12-31 08:50): chip
     * Marvel/DC/lainnya, film tampil sesuai urutan cerita
     * (kronologi/phase), bukan urutan rilis atau upstream.
     * Judul dicari satu-satu ke provider; yang tidak
     * ditemukan tidak jadi kartu mati. Kartu yang ketemu
     * adalah kartu judul sama biasa: klik masuk detail,
     * tanda Dub Indonesia tetap bila variannya ada.
     */
    val FRANCHISE_CHIPS = listOf(
        "franchise:marvel" to "Marvel",
        "franchise:dc" to "DC",
        "franchise:harry-potter" to "Harry Potter",
        "franchise:fast-furious" to "Fast & Furious",
        "franchise:star-wars" to "Star Wars",
        "franchise:lord-of-the-rings" to "The Lord of the Rings"
    )

    fun isFranchiseSection(section: String): Boolean = FRANCHISE_CHIPS.any { it.first == section }

    /** Daftar judul waralaba urutan cerita: judul to tahun. */
    fun franchiseTitles(section: String): List<Pair<String, String>> = when (section) {
        "franchise:marvel" -> MARVEL_TITLES
        "franchise:dc" -> DC_TITLES
        "franchise:harry-potter" -> HARRY_POTTER_TITLES
        "franchise:fast-furious" -> FAST_FURIOUS_TITLES
        "franchise:star-wars" -> STAR_WARS_TITLES
        "franchise:lord-of-the-rings" -> LORD_OF_THE_RINGS_TITLES
        else -> emptyList()
    }

    private val MARVEL_TITLES = listOf(
        "Captain America: The First Avenger" to "2011",
        "Captain Marvel" to "2019",
        "Iron Man" to "2008",
        "Iron Man 2" to "2010",
        "The Incredible Hulk" to "2008",
        "Thor" to "2011",
        "The Avengers" to "2012",
        "Thor: The Dark World" to "2013",
        "Iron Man 3" to "2013",
        "Captain America: The Winter Soldier" to "2014",
        "Guardians of the Galaxy" to "2014",
        "Guardians of the Galaxy Vol. 2" to "2017",
        "Avengers: Age of Ultron" to "2015",
        "Ant-Man" to "2015",
        "Captain America: Civil War" to "2016",
        "Black Widow" to "2021",
        "Black Panther" to "2018",
        "Spider-Man: Homecoming" to "2017",
        "Doctor Strange" to "2016",
        "Thor: Ragnarok" to "2017",
        "Ant-Man and the Wasp" to "2018",
        "Avengers: Infinity War" to "2018",
        "Avengers: Endgame" to "2019",
        "Spider-Man: Far From Home" to "2019",
        "Shang-Chi and the Legend of the Ten Rings" to "2021",
        "Eternals" to "2021",
        "Spider-Man: No Way Home" to "2021",
        "Doctor Strange in the Multiverse of Madness" to "2022",
        "Thor: Love and Thunder" to "2022",
        "Black Panther: Wakanda Forever" to "2022",
        "Ant-Man and the Wasp: Quantumania" to "2023",
        "Guardians of the Galaxy Vol. 3" to "2023",
        "The Marvels" to "2023",
        "Deadpool & Wolverine" to "2024",
        "Captain America: Brave New World" to "2025",
        "Thunderbolts" to "2025",
        "The Fantastic Four: First Steps" to "2025"
    )

    private val DC_TITLES = listOf(
        "Wonder Woman" to "2017",
        "Wonder Woman 1984" to "2020",
        "Man of Steel" to "2013",
        "Batman v Superman: Dawn of Justice" to "2016",
        "Suicide Squad" to "2016",
        "Justice League" to "2017",
        "Aquaman" to "2018",
        "Shazam!" to "2019",
        "Birds of Prey" to "2020",
        "The Suicide Squad" to "2021",
        "Black Adam" to "2022",
        "Shazam! Fury of the Gods" to "2023",
        "The Flash" to "2023",
        "Blue Beetle" to "2023",
        "Aquaman and the Lost Kingdom" to "2023",
        "Joker" to "2019",
        "The Batman" to "2022"
    )

    private val HARRY_POTTER_TITLES = listOf(
        "Harry Potter and the Philosopher's Stone" to "2001",
        "Harry Potter and the Chamber of Secrets" to "2002",
        "Harry Potter and the Prisoner of Azkaban" to "2004",
        "Harry Potter and the Goblet of Fire" to "2005",
        "Harry Potter and the Order of the Phoenix" to "2007",
        "Harry Potter and the Half-Blood Prince" to "2009",
        "Harry Potter and the Deathly Hallows: Part 1" to "2010",
        "Harry Potter and the Deathly Hallows: Part 2" to "2011"
    )

    private val FAST_FURIOUS_TITLES = listOf(
        "The Fast and the Furious" to "2001",
        "2 Fast 2 Furious" to "2003",
        "Fast & Furious" to "2009",
        "Fast Five" to "2011",
        "Fast & Furious 6" to "2013",
        "The Fast and the Furious: Tokyo Drift" to "2006",
        "Furious 7" to "2015",
        "The Fate of the Furious" to "2017",
        "Fast & Furious Presents: Hobbs & Shaw" to "2019",
        "F9" to "2021",
        "Fast X" to "2023"
    )

    private val STAR_WARS_TITLES = listOf(
        "Star Wars: Episode I - The Phantom Menace" to "1999",
        "Star Wars: Episode II - Attack of the Clones" to "2002",
        "Star Wars: Episode III - Revenge of the Sith" to "2005",
        "Solo: A Star Wars Story" to "2018",
        "Rogue One: A Star Wars Story" to "2016",
        "Star Wars: Episode IV - A New Hope" to "1977",
        "Star Wars: Episode V - The Empire Strikes Back" to "1980",
        "Star Wars: Episode VI - Return of the Jedi" to "1983",
        "Star Wars: Episode VII - The Force Awakens" to "2015",
        "Star Wars: Episode VIII - The Last Jedi" to "2017",
        "Star Wars: Episode IX - The Rise of Skywalker" to "2019"
    )

    private val LORD_OF_THE_RINGS_TITLES = listOf(
        "The Hobbit: An Unexpected Journey" to "2012",
        "The Hobbit: The Desolation of Smaug" to "2013",
        "The Hobbit: The Battle of the Five Armies" to "2014",
        "The Lord of the Rings: The Fellowship of the Ring" to "2001",
        "The Lord of the Rings: The Two Towers" to "2002",
        "The Lord of the Rings: The Return of the King" to "2003"
    )

    /**
     * Kartu waralaba dari hasil cari satu judul: hanya judul
     * sama (tahun tidak bertentangan, varian [Indonesian]
     * menyatu bertanda Dub Indonesia), film didahulukan.
     * Tidak ketemu = null, bukan kartu mati.
     */
    fun franchiseCard(candidates: List<CatalogItem>, title: String, year: String): CatalogItem? {
        val merged = mergeCatalog(listOf(candidates))
        fun matches(item: CatalogItem): Boolean {
            val key = variantTitleKey(title)
            val candidate = variantTitleKey(item.title)
            val suffix = candidate.endsWith(" $key") || key.endsWith(" $candidate")
            val sameName = candidate == key || suffix
            val yearOk = item.year.take(4) == year.take(4)
            val sameYear = item.year.isEmpty() || year.isEmpty() || yearOk
            return sameName && sameYear
        }
        return merged.firstOrNull { it.type == "movie" && matches(it) }
            ?: merged.firstOrNull { matches(it) }
    }

    /**
     * Kata cari katalog dewasa upstream dari perangkat;
     * null = katalog utama adult:9 (tab-operating tabId=9).
     */
    fun adultKeyword(section: String): String? =
        if (section.isEmpty() || section == "adult:9" ||
            section.startsWith("feed:")
        ) {
            null
        } else {
            section.replace("-", " ")
        }

    /**
     * Sinonim kategori kata-cari dewasa: hasil provider
     * dewasa wajib mengandung kata kategori/sinonimnya di
     * judul atau genre/tag. Screenshot pemilik 2026-12-30
     * 06:53 WIB: chip Hentai aktif tapi kartu teratas XVD
     * generik bukan hentai — section/pencarian provider
     * mengembalikan hasil umum, jadi relevansi disaring di
     * aplikasi. Kosong sesudah saring = kosong, generik
     * tidak ditampilkan sebagai pengganti.
     */
    fun adultCategoryTerms(section: String): List<String> = when (section.lowercase()) {
        "hentai" -> listOf("hentai", "anime", "ecchi", "animated", "animation", "3d hentai")
        "anime hentai" -> listOf("hentai", "anime", "ecchi")
        "ecchi" -> listOf("ecchi", "hentai", "anime")
        "adult" -> "adult porn porno xxx sex erotic".split(" ")
        "erotic" -> "erotic erotica erotika sensual".split(" ")
        "jav" -> listOf("jav", "japanese", "japan", "jepang")
        "porn" -> listOf("porn", "porno", "xxx", "adult")
        "uncensored" -> listOf("uncensored", "no censor", "without censor", "tanpa sensor")
        "sex" -> listOf("sex", "sexual", "seks")
        else -> emptyList()
    }

    /** Token kata judul/genre, huruf kecil, tanpa tanda baca. */
    fun titleTokens(text: String): Set<String> = text.lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()

    /**
     * Item relevan kategori kata-cari dewasa. upstream
     * (pencarian kategori dari perangkat) dan kategori
     * non-kata-cari (Semua/Midnight/section provider)
     * tidak disaring; provider dewasa wajib cocok.
     */
    fun matchesAdultCategory(item: CatalogItem, section: String): Boolean {
        val terms = adultCategoryTerms(section)
        val haystack = (item.title + " " + item.genre).lowercase()
        val tokens = titleTokens(haystack)
        val bebas = terms.isEmpty() || !isAdultProvider(item.provider)
        val cocok = terms.any { term ->
            if (term.contains(" ")) {
                haystack.contains(term)
            } else {
                term in tokens
            }
        }
        return bebas || cocok
    }

    fun filterAdultCategory(items: List<CatalogItem>, section: String): List<CatalogItem> =
        items.filter { matchesAdultCategory(it, section) }

    /** Saring ketat termasuk upstream (cadangan katalog Midnight). */
    fun filterAdultCategoryStrict(items: List<CatalogItem>, section: String): List<CatalogItem> {
        val terms = adultCategoryTerms(section)
        if (terms.isEmpty()) return items
        return items.filter { item ->
            val haystack = (item.title + " " + item.genre).lowercase()
            val tokens = titleTokens(haystack)
            terms.any { term ->
                if (term.contains(" ")) haystack.contains(term) else term in tokens
            }
        }
    }

    /**
     * Kueri pengisi kategori kata-cari per provider dewasa.
     * Satu halaman section generik yang disaring hanya menyisakan
     * segelintir judul (screenshot 07:38: 7 judul); pencarian
     * sinonim beberapa halaman mengisi kategori tetap relevan.
     */
    fun adultCategoryQueries(section: String): List<String> = when (section.lowercase()) {
        "hentai", "anime hentai" -> listOf("hentai", "anime hentai", "ecchi")
        "ecchi" -> listOf("ecchi", "hentai")
        "jav" -> listOf("jav", "japanese uncensored")
        "uncensored" -> listOf("uncensored", "jav uncensored")
        "adult" -> listOf("adult", "porn")
        "erotic" -> listOf("erotic", "erotica")
        "porn" -> listOf("porn", "xxx")
        "sex" -> listOf("sex")
        else -> emptyList()
    }

    /** Halaman upstream untuk satu halaman katalog kategori. */
    fun adultCategoryPages(page: Int): List<Int> = listOf(page * 2 - 1, page * 2)

    /**
     * Relevansi pencarian dewasa: hasil provider dewasa
     * wajib mengandung minimal satu kata cari berarti di
     * judul/genre; hasil generik provider dibuang. Judul
     * film (upstream) tidak disaring — pencarian upstream
     * sudah relevan dan judul terjemahan bisa beda kata.
     */
    fun filterAdultSearch(items: List<CatalogItem>, query: String): List<CatalogItem> {
        val words = titleTokens(query).filter { it.length >= 3 }
        return if (words.isEmpty()) {
            items
        } else {
            items.filter { item ->
                !isAdultProvider(item.provider) ||
                    words.any { it in titleTokens(item.title + " " + item.genre) }
            }
        }
    }

    // Varian Dub Indonesia upstream tampil sebagai kartu
    // tersendiri berjudul "... [Indonesian]" (bukti pemilik
    // 2026-12-31 dari aplikasi lain): bukan sekadar pilihan
    // dub tersembunyi di detail. Tag bahasa di ekor judul
    // inilah penandanya; kata Indonesia di tengah judul
    // film biasa bukan varian dub.
    private val indonesianVariantRegex = Regex(
        "[\\[(]\\s*(indonesian|indonesia|indo)" +
            "(\\s+dub)?\\s*[\\])]\\s*$" +
            "|[-:]\\s*(dub\\s+indonesia|indonesian\\s+dub)\\s*$",
        RegexOption.IGNORE_CASE
    )

    /** Kartu varian Dub Indonesia ("... [Indonesian]"). */
    fun isIndonesianVariant(title: String): Boolean =
        indonesianVariantRegex.containsMatchIn(title.trim())

    /**
     * Kata cari pelengkap varian Dub Indonesia. Bukti data
     * nyata server live 2026-12-31: cari "attack on titan"
     * halaman 1-3 tidak memuat series utama sama sekali
     * (film 2015/2023, final, Junior High saja), sedangkan
     * "attack on titan [indonesian]" mengembalikan
     * "Attack on Titan [Indonesian]" series 2013 teratas.
     * Pola sama terbukti Wednesday/Lucifer [Indonesian].
     * Tanpa pelengkap ini ranking sebagus apa pun tidak
     * bisa mengangkat judul yang tidak masuk hasil.
     * Kosong bila kata cari sudah menyebut varian itu.
     */
    fun indonesianSearchQuery(query: String): String {
        val q = query.trim()
        val words = titleKey(q).split(" ")
        val skip = q.isEmpty() ||
            isIndonesianVariant(q) ||
            words.any { it in setOf("indonesian", "indonesia", "indo") }
        return if (skip) "" else "$q [indonesian]"
    }

    /** Kartu punya varian Dub Indonesia (flag gabungan/tag). */
    fun hasIndonesianDub(item: CatalogItem): Boolean =
        item.indonesianDub || isIndonesianVariant(item.title)

    /** Label kartu Dub Indonesia, kosong bila bukan. */
    fun cardDubLabel(item: CatalogItem): String =
        if (hasIndonesianDub(item)) "Dub Indonesia" else ""

    // Kartu bertanda Dub Indonesia diangkat ke depan,
    // urutan lain stabil: kelihatan dari katalog, tidak
    // terkubur sesudah varian bahasa lain/original.
    private fun raiseIndonesian(items: List<CatalogItem>): List<CatalogItem> =
        items.filter { hasIndonesianDub(it) } +
            items.filter { !hasIndonesianDub(it) }

    // Sisa judul sesudah kata cari persis berupa penanda
    // season/rentang season series utama: "s1 s4",
    // "season 1 4", "s4", "1 4" (tanda baca sudah jadi
    // spasi oleh titleKey).
    private val seasonSuffixRegex =
        Regex("^(s|season) ?\\d+( (s|season) ?\\d+| \\d+)?$|^\\d+ \\d+$")

    /**
     * Tingkat relevansi judul terhadap kata cari (kecil =
     * atas), sama website: judul persis, persis + season/
     * rentang season (series utama "S1-S4"), awalan kata
     * cari, mengandung kata cari, lalu sebagian kata.
     * Dulu pencarian menampilkan urutan mentah upstream:
     * "attack on titan" menaruh film 2015/2023 dan final
     * di baris atas, series utama terkubur (screenshot
     * pemilik 2026-12-31 08:36, 21 hasil).
     */
    fun searchRelevance(title: String, query: String): Int {
        // Tag [Indonesian] bukan bagian judul inti: varian
        // Dub Indonesia judul persis tetap tingkat persis,
        // bukan turun ke awalan di bawah film berjudul sama.
        // Kata indonesian/indo pada kata cari juga penanda
        // varian, bukan kata judul yang wajib cocok.
        val t = titleKey(title.replace(indonesianVariantRegex, ""))
        val queryWords = titleKey(query).split(" ")
            .filter { it.isNotEmpty() }
        val coreWords = queryWords.filter {
            it !in setOf("indonesian", "indonesia", "indo")
        }
        val q = (coreWords.ifEmpty { queryWords }).joinToString(" ")
        if (q.isEmpty() || t.isEmpty()) return SEARCH_TIER_NONE
        val rest = t.removePrefix(q).trim()
        return when {
            t == q -> 0
            t.startsWith("$q ") && seasonSuffixRegex.matches(rest) -> 1
            t.startsWith("$q ") -> 2
            t.contains(q) -> 3
            else -> {
                val words = q.split(" ")
                val hit = words.count { it in t }
                if (hit == 0) SEARCH_TIER_NONE else 4 + (words.size - hit)
            }
        }
    }

    private const val SEARCH_TIER_NONE = 99

    /**
     * Urutkan hasil pencarian gabungan perangkat+server
     * menurut relevansi, bukan urutan mentah upstream.
     * Judul persis dan persis+season satu kelompok judul
     * inti: series di atas film berjudul sama (film
     * "Attack on Titan" 2015 tidak lagi di atas series
     * utama), lalu subject terlengkap (rentang season
     * S1-S6 rating 9.1) di atas varian [Indonesian]
     * rating 6.6 subject per-season, lalu tanda Dub
     * Indonesia kartu gabungan. Urutan upstream jadi
     * penentu terakhir. Katalog etalase diangkat varian
     * Indonesian-nya lewat orderCatalog.
     */
    fun rankSearchResults(items: List<CatalogItem>, query: String): List<CatalogItem> {
        if (titleKey(query).isEmpty()) return items
        val scored = items.mapIndexed { index, item ->
            Triple(searchRelevance(item.title, query), index, item)
        }
        return scored.sortedWith(
            compareBy<Triple<Int, Int, CatalogItem>> {
                if (it.first <= 1) 0 else it.first
            }.thenBy { if (it.third.type == "series") 0 else 1 }
                .thenByDescending {
                    cardRepresentativeScore(it.third)
                }
                .thenBy {
                    if (hasIndonesianDub(it.third)) 0 else 1
                }
                .thenBy { it.first }
                .thenByDescending {
                    it.third.rating.toDoubleOrNull() ?: 0.0
                }
                .thenBy { it.second }
        ).map { it.third }
    }

    /**
     * Gaya tombol Coba lagi: gagal total (tidak ada judul)
     * tombol besar merah; gagal sebagian (katalog tampil)
     * cukup kecil sebaris status, tidak mengganggu.
     */
    fun retryStyle(itemCount: Int, hadError: Boolean): String = when {
        !hadError -> "none"
        itemCount <= 0 -> "big"
        else -> "small"
    }

    /**
     * Kategori mengikuti mode persis: mode dewasa hanya
     * kategori dewasa/section provider dewasa (key tanpa
     * prefix ranking:/genre: normal), mode biasa sebaliknya.
     */
    fun sectionForMode(section: String, adultMode: Boolean): String =
        if (adultMode) {
            when {
                isAdultCategory(section) -> section
                feedSectionCode(section).isNotEmpty() -> section
                parseAdultSection(section) != null -> section
                // Section provider dewasa: key polos tanpa
                // prefix section normal upstream.
                section.isNotEmpty() && !section.contains(":") -> section
                else -> "adult:9"
            }
        } else {
            val cleaned = sectionAfterAdultOff(section)
            if (isAdultCategory(cleaned) ||
                parseAdultSection(cleaned) != null
            ) "" else cleaned
        }

    private const val HISTORY_DUB_INDEX = 10

    // Riwayat terakhir ditonton lokal: satu baris per judul,
    // kolom dipisah tab, terbaru di atas, maks 30.
    fun encodeHistory(
        items: List<CatalogItem>,
        episodes: Map<String, Episode> = emptyMap(),
    ): String =
        items.take(30).joinToString("\n") { item ->
            val ep = episodes[historyKey(item)]

            // Semua kolom dibersihkan pemisah: tab/baris baru
            // di detailPath/poster/id dari upstream dulu
            // menggeser kolom dan flag dewasa/episode salah baca.
            fun clean(value: String): String = value
                .replace("\t", " ").replace("\n", " ")
                .replace("\r", " ")
            listOf(
                clean(normalizeProvider(item.provider)),
                clean(item.detailPath),
                clean(item.id),
                clean(item.title),
                clean(item.poster),
                clean(item.year),
                if (isAdultItem(item)) "1" else "0",
                (ep?.se ?: 0).toString(),
                (ep?.ep ?: 0).toString(),
                clean(item.type),
                if (hasIndonesianDub(item)) "1" else "0"
            ).joinToString("\t")
        }

    fun historyKey(item: CatalogItem): String =
        "${normalizeProvider(item.provider)}|${item.detailPath}"

    fun decodeHistoryEpisodes(raw: String): Map<String, Episode> =
        raw.lines().mapNotNull { line ->
            val c = line.split("\t")
            val provider = normalizeProvider(c[0])
            if (c.size < 9 || !isKnownProvider(provider)) {
                null
            } else {
                val se = c[7].toIntOrNull() ?: 0
                val ep = c[8].toIntOrNull() ?: 0
                if (se == 0 && ep == 0) {
                    null
                } else {
                    "$provider|${c[1]}" to Episode(se, ep, "")
                }
            }
        }.toMap()

    fun decodeHistory(raw: String): List<CatalogItem> =
        raw.lines().mapNotNull { line ->
            val c = line.split("\t")
            // Riwayat lama provider web lama dinormalisasi ke
            // provider film (judul sama, detailPath sama); provider
            // asing yang sudah dihapus disaring, bukan kartu
            // mati.
            val provider = normalizeProvider(c[0])
            val shapeOk = c.size >= 4 &&
                c[1].isNotEmpty() &&
                c[3].isNotEmpty()
            if (!shapeOk || !isKnownProvider(provider)) {
                null
            } else {
                CatalogItem(
                    id = c[2], title = c[3],
                    poster = c.getOrElse(4) { "" },
                    year = c.getOrElse(5) { "" },
                    genre = "", rating = "",
                    detailPath = c[1], provider = provider,
                    adult = c.getOrElse(6) { "0" } == "1",
                    type = c.getOrElse(9) { "movie" }
                        .ifEmpty { "movie" },
                    indonesianDub = c.getOrElse(HISTORY_DUB_INDEX) { "0" } == "1" ||
                        isIndonesianVariant(c[3])
                )
            }
        }

    /** Judul yang baru diputar naik ke atas riwayat, tanpa duplikat. */
    fun pushHistory(
        existing: List<CatalogItem>, item: CatalogItem,
    ): List<CatalogItem> {
        val normalized = item.copy(
            provider = normalizeProvider(item.provider)
        )
        val rest = existing.filter {
            it.detailPath != item.detailPath ||
                normalizeProvider(it.provider) !=
                normalized.provider
        }
        return (listOf(normalized) + rest).take(30)
    }

    // Mode Dewasa: provider dewasa khusus thumbnail lebar
    // 1 kolom + direct-play, dikunci jenis provider (bukan flag
    // mode/item), sama website. upstream tetap poster tegak.
    val ADULT_PROVIDERS = listOf("xvideos", "xnxx", "pornhub", "rule34video")

    fun isAdultProvider(provider: String): Boolean =
        provider in ADULT_PROVIDERS

    // Upstream upstream mencampur anime hentai/ecchi ke
    // katalog dan pencarian mode biasa tanpa flag dewasa
    // (laporan pemilik 2026-12-31, judul polos "Chuhai
    // Lips" genre Ecchi), jadi disaring di aplikasi dengan
    // definisi persis server web 0.20.261. Kata kuat dicari
    // sebagai substring judul+genre+field terstruktur
    // (tags/kategori/classify/rating umur); adult/jav/sex
    // hanya kata utuh di field terstruktur, jadi "Sex
    // Education" dan anime normal Animation/Action lolos.
    private val adultSubjectWords = listOf(
        "hentai",
        "ecchi",
        "porn",
        "erotic",
        "uncensored"
    )
    private val adultStructuredWords = setOf("adult", "jav", "sex")

    // Deskripsi hanya kata paling kuat: sinopsis film normal
    // bisa menyebut industri porn/uncensored interviews
    // tanpa jadi konten dewasa, tapi hentai/ecchi/erotica
    // di deskripsi subject hampir selalu kontennya sendiri.
    private val adultDescriptionWords = listOf(
        "hentai",
        "ecchi",
        "erotica"
    )
    private val adultAgeRegex = Regex("""18\s*\+""")
    private val adultRatingRegex = Regex("""\br-?18\+?\b""")

    private fun isAdultPhrase(haystack: String, structured: String): Boolean =
        "adult film" in haystack ||
            "xxx" in titleTokens(haystack) ||
            adultAgeRegex.containsMatchIn(haystack) ||
            adultRatingRegex.containsMatchIn(structured)

    private fun isAdultDescription(description: String): Boolean =
        adultDescriptionWords.any { it in description.lowercase() } ||
            "xxx" in titleTokens(description)

    /**
     * Subject terdeteksi dewasa dari flag upstream
     * (isPornographic/adult) atau metadata judul/genre/
     * field terstruktur (tags/kategori/classify/rating
     * umur, digabung pemanggil ke [tags])/deskripsi, walau
     * flag-nya kosong/false. Metadata yang benar-benar
     * polos di semua field tidak bisa dibedakan dari anime
     * normal dan tetap lolos; itu batas bukti upstream.
     */
    fun isAdultSubject(
        title: String,
        genre: String,
        tags: String = "",
        description: String = "",
        flagged: Boolean = false
    ): Boolean {
        if (flagged) return true
        val structured = "$genre $tags".lowercase()
        val haystack = "${title.lowercase()} $structured"
        return adultSubjectWords.any { it in haystack } ||
            isAdultPhrase(haystack, structured) ||
            titleTokens(structured).any { it in adultStructuredWords } ||
            isAdultDescription(description)
    }

    fun isAdultItem(item: CatalogItem): Boolean =
        item.adult ||
            isAdultProvider(item.provider) ||
            isAdultSubject(item.title, item.genre)

    /**
     * Daftar tampil per mode: mode biasa membuang judul
     * terdeteksi dewasa (termasuk dari server, lapis kedua
     * sesudah saringan sumber), mode dewasa menandai
     * adult=true supaya riwayat/detail ikut mengenalinya.
     */
    fun visibleItems(items: List<CatalogItem>, adultMode: Boolean): List<CatalogItem> =
        if (adultMode) {
            items.map {
                if (isAdultItem(it) && !it.adult) it.copy(adult = true) else it
            }
        } else {
            items.filter { !isAdultItem(it) }
        }

    /**
     * Judul provider dewasa sering nama berkas mentah penuh
     * garis bawah/titik (screenshot pemilik 2026-12-29 20:06
     * WIB "janggal"). Bersihkan jadi kalimat wajar tanpa
     * mengubah makna: pemisah jadi spasi, huruf awal besar.
     */
    private val adultTitleSepRegex = Regex("[_.]+")
    private val whitespaceRegex = Regex("\\s+")

    fun cleanAdultTitle(title: String): String {
        val cleaned = title
            .replace(adultTitleSepRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
        if (cleaned.isEmpty()) return title.trim()
        return cleaned.replaceFirstChar { it.uppercaseChar() }
    }

    /**
     * Judul tampil kartu/detail/riwayat; film normal utuh.
     * Tag "[Indonesian]" tidak ikut judul tampil: tanda
     * Dub Indonesia tampil sebagai label kartu tersendiri
     * (cardDubLabel), satu kartu judul menyatu.
     */
    fun cardTitle(item: CatalogItem): String = if (isAdultProvider(item.provider)) {
        cleanAdultTitle(item.title)
    } else {
        item.title.replace(indonesianVariantRegex, "").trim()
            .ifEmpty { item.title }
    }

    /** Tinggi thumbnail lebar persis 16:9 dari lebar isi kartu. */
    fun wideThumbHeightDp(cardInnerWidthDp: Int): Int =
        (cardInnerWidthDp * 9 + 8) / 16

    /**
     * Tinggi poster tegak persis 2:3 dari lebar nyata
     * kartu (px/dp sama rumus): tinggi dari lebar layar
     * dulu tidak menghitung margin+padding kartu, poster
     * ketarik kepanjangan dan kepotong (pemilik
     * 2027-01-01).
     */
    fun posterThumbHeight(cardInnerWidth: Int): Int =
        (cardInnerWidth * POSTER_RATIO_NUM + 1) / POSTER_RATIO_DEN

    /** Mode efektif hanya sesudah konfirmasi umur sesi ini. */
    fun adultEffective(saved: Boolean, sessionConfirmed: Boolean): Boolean =
        saved && sessionConfirmed

    /** Riwayat dewasa tidak bocor ke mode biasa. */
    fun historyForMode(
        items: List<CatalogItem>, adultMode: Boolean,
    ): List<CatalogItem> =
        if (adultMode) items else items.filter { !isAdultItem(it) }

    /** Kategori dewasa dibersihkan saat mode dimatikan. */
    fun sectionAfterAdultOff(section: String): String =
        if (section.startsWith("adult:") || section == "midnight") "" else section

    /**
     * Kunci cache detail: provider+path saja dulu membuat
     * kartu id/tahun lain ber-slug sama dan detail Mode
     * Dewasa menyeberang ke mode biasa dari cache.
     */
    fun detailCacheKey(item: CatalogItem, adultMode: Boolean): String =
        normalizeProvider(item.provider) + "|" + item.detailPath +
            "|" + item.id +
            "|" + if (adultMode) "1" else "0"

    /**
     * Cache detail hanya dipakai bila judul varian sama,
     * tahun tidak bertentangan, dan gerbang dewasa mode
     * biasa tetap tertutup (wakil gabungan boleh id lain).
     */
    fun cachedDetailMatches(
        clicked: CatalogItem,
        cached: CatalogItem,
        adultMode: Boolean
    ): Boolean {
        val yearClicked = clicked.year.trim().take(4)
        val yearCached = cached.year.trim().take(4)
        val yearOk = yearClicked.isEmpty() ||
            yearCached.isEmpty() ||
            yearClicked == yearCached
        val key = variantTitleKey(clicked.title)
        return yearOk &&
            !(isAdultItem(cached) && !adultMode) &&
            key.length >= 2 &&
            key == variantTitleKey(cached.title)
    }

    /**
     * Film room terdeteksi dewasa walau meta host tidak
     * menandai: provider dewasa atau judul hentai/ecchi
     * tidak bocor ke penonton mode biasa/banner katalog.
     */
    fun remoteAdult(metaAdult: Boolean, provider: String, title: String): Boolean = metaAdult ||
        isAdultProvider(provider) ||
        isAdultSubject(title, "")

    fun episodeLabel(episode: Episode): String =
        if (episode.se > 0) "S${episode.se} E${episode.ep}" else "Film"

    /**
     * Judul player/sync: judul tampil bersih (tanpa tag
     * [Indonesian]) + episode hanya untuk series; film
     * dulu tampil "Judul Film".
     */
    fun playerTitle(item: CatalogItem, episode: Episode): String = if (episode.se > 0) {
        "${cardTitle(item)} · ${episodeLabel(episode)}"
    } else {
        cardTitle(item)
    }

    /**
     * Episode lanjut dari riwayat (klik Riwayat langsung putar,
     * pemilik 2026-12-30): episode terakhir yang cocok di
     * daftar detail; tidak cocok/tidak ada riwayat = episode
     * pertama; film tanpa daftar episode = Film. Tidak pernah
     * kosong, klik riwayat tidak berakhir layar kosong.
     */
    fun historyEpisode(episodes: List<Episode>, historyEp: Episode?): Episode =
        episodes.firstOrNull {
            historyEp != null && it.se == historyEp.se && it.ep == historyEp.ep
        } ?: episodes.firstOrNull() ?: Episode(0, 0, "Film")

    /**
     * Klik Riwayat langsung putar: provider lain hanya
     * dikumpulkan bila sumber sendiri kosong atau belum Dub
     * Indonesia (Dub di provider lain harus menang urutan
     * Dub -> Sub -> Original -> lain). Sudah Dub Indonesia =
     * langsung putar tanpa menunggu pencarian provider lain.
     * Provider dewasa tidak punya dub: sumber sendiri cukup,
     * kosong baru cari provider lain.
     */
    fun shouldCollectOtherProviders(sources: List<PlaySource>, adultProvider: Boolean): Boolean =
        sources.isEmpty() ||
            (!adultProvider && sources.minOf { dubRank(it.label) } > 0)

    // Sumber otomatis dari riwayat dicoba berurutan maksimal
    // 4 URL berbeda; sesudah itu pilihan manual cadangan,
    // bukan berputar mencoba puluhan sumber gagal.
    const val MAX_AUTO_SOURCE_ATTEMPTS = 4

    fun autoSourceAttemptLimit(sources: List<PlaySource>): Int =
        minOf(sources.map { it.url }.distinct().size, MAX_AUTO_SOURCE_ATTEMPTS)

    /** Masih boleh lompat ke sumber otomatis berikut? */
    fun shouldTryNextAutoSource(attempts: Int, sources: List<PlaySource>, nextIndex: Int): Boolean =
        nextIndex >= 0 && attempts < autoSourceAttemptLimit(sources)

    /**
     * Aksi header katalog: hanya cari. Gear kanan atas dihapus
     * atas perintah pemilik (terbaca matahari); Pengaturan cukup
     * lewat Anda di bar bawah, termasuk D-pad TV.
     */
    fun headerActions(): List<String> = listOf("cari")

    // Top bar + chip ringkas ala website mobile (perintah
    // pemilik 2026-12-29 20:22 WIB: "kecilin kategori nya dan
    // kecilin top bar"): logo/judul/ikon cari lebih kecil, info
    // room satu baris kecil, pill kategori pendek. Sentuh dan
    // fokus D-pad tetap jelas (chip 36dp, ikon 40dp).
    const val HEADER_LOGO_DP = 26
    const val HEADER_TITLE_SP = 17f
    const val HEADER_ICON_DP = 40
    const val HEADER_ROOM_SP = 12.5f
    const val CHIP_HEIGHT_DP = 36
    const val CHIP_TEXT_SP = 13.5f

    /**
     * Episode panjang digrup per 50 supaya episode di atas 200
     * tetap terjangkau (dulu chip dipotong take(200), episode
     * 201+ tidak bisa dipilih sama sekali). Label grup dari
     * nomor episode pertama-terakhir grup itu.
     */
    fun episodeGroups(
        episodes: List<Episode>, groupSize: Int = 50,
    ): List<Pair<String, List<Episode>>> =
        episodes.chunked(groupSize.coerceAtLeast(1)).map { group ->
            val first = group.first()
            val last = group.last()
            val label = if (first.se > 0 && first.se == last.se) {
                "S${first.se} E${first.ep}–${last.ep}"
            } else {
                "E${first.ep}–${last.ep}"
            }
            label to group
        }

    /** Episode berikutnya sesudah yang sedang diputar (auto-next). */
    fun nextEpisode(
        episodes: List<Episode>, current: Episode,
    ): Episode? {
        val sorted = episodes.sortedWith(
            compareBy<Episode> { it.se }.thenBy { it.ep },
        )
        val idx = sorted.indexOfFirst {
            it.se == current.se && it.ep == current.ep
        }
        return if (idx < 0) null else sorted.getOrNull(idx + 1)
    }

    // Preload episode berikut (pemilik 2026-12-30): dimuat di
    // latar selagi episode sekarang diputar, tamat langsung
    // pindah tanpa konfirmasi/hitung mundur. Pemilik 13:43
    // perpindahan kurang smooth: ambang lebih awal dari
    // website (sisa <=300 detik atau sudah 75% durasi),
    // warm buffer awal 1 MB, hasil preload berlaku 15 menit
    // supaya preload awal tidak basi sebelum episode tamat.
    const val PRELOAD_REMAINING_SEC = 300.0
    const val PRELOAD_PROGRESS_FRACTION = 0.75
    const val PRELOAD_WARM_MANIFEST_BYTES = 2 * 1024 * 1024
    const val PRELOAD_WARM_RANGE_BYTES = 4 * 1024 * 1024
    const val PRELOAD_WARM_TIMEOUT_SEC = 20L
    const val PRELOAD_WARM_BUFFER_BYTES = 8192
    const val PRELOAD_MAX_AGE_MS = 900_000L

    // Buffer player: mulai putar/pulih rebuffer lebih cepat
    // sesudah transisi episode (buffer awal sudah dihangatkan
    // preload), buffer maksimum tetap besar untuk jaringan
    // lambat di tengah film.
    const val BUFFER_MIN_MS = 50_000
    const val BUFFER_MAX_MS = 50_000
    const val BUFFER_FOR_PLAYBACK_MS = 1000
    const val BUFFER_AFTER_REBUFFER_MS = 2000

    /** Sudah waktunya preload episode berikut? */
    fun preloadDue(positionSec: Double, durationSec: Double): Boolean {
        if (durationSec <= 0 || positionSec < 0) return false
        val remaining = durationSec - positionSec
        return remaining <= PRELOAD_REMAINING_SEC ||
            positionSec >= durationSec * PRELOAD_PROGRESS_FRACTION
    }

    /** Kunci identitas episode asal untuk dedupe preload. */
    fun preloadKey(provider: String, detailPath: String, se: Int, ep: Int): String =
        "${normalizeProvider(provider)}|$detailPath|$se|$ep"

    /** Hemat data: metered/hemat latar/hemat baterai = lewati. */
    fun preloadSaveData(metered: Boolean, restrictBackground: Boolean, powerSave: Boolean) =
        metered || restrictBackground || powerSave

    /**
     * Satu preload saja: kunci yang sedang jalan/siap/gagal
     * (blockedKeys) tidak diulang; hemat data, belum ambang,
     * atau tidak ada episode berikut tidak jalan.
     */
    fun shouldStartPreload(
        due: Boolean,
        hasNext: Boolean,
        saveData: Boolean,
        key: String,
        blockedKeys: Set<String>
    ): Boolean = listOf(
        due,
        hasNext,
        !saveData,
        key.isNotEmpty(),
        key !in blockedKeys
    ).all { it }

    /** Hasil preload hanya dipakai bila episode asal masih sama. */
    fun preloadStillValid(
        forKey: String,
        currentKey: String,
        inPlayer: Boolean,
        manualLeave: Boolean
    ): Boolean = listOf(
        forKey.isNotEmpty(),
        forKey == currentKey,
        inPlayer,
        !manualLeave
    ).all { it }

    /** Tamat: host langsung pindah, penonton menunggu sync. */
    fun shouldPlayNextOnEnded(isHost: Boolean, hasNext: Boolean) = isHost && hasNext

    /**
     * Tamat asli hanya bila posisi mepet durasi (sisa
     * <=2 detik). STATE_ENDED palsu di tengah episode
     * (durasi manifest/mp4 salah, seek lewat akhir) tidak
     * boleh melompat ke episode berikut (pemilik 13:53).
     * Durasi tidak diketahui = tidak terbukti tamat.
     */
    fun isReallyEnded(positionSec: Double, durationSec: Double): Boolean =
        durationSec > 0 && positionSec >= durationSec - 2

    /**
     * Gerbang transisi antrean episode berikut: posisi akhir
     * episode lama yang ditangkap dari discontinuity
     * AUTO_TRANSITION (oldPosition) adalah bukti utama.
     * lastPos tick bisa sudah tertimpa posisi 0 episode baru
     * sebelum handler transisi jalan; memakai lastPos saja
     * menolak tamat asli, lalu revert seek 0 + pause
     * (pemilik 2027-01-02, STB seek 0/pause 07:06 WIB).
     * Captured <=0 = belum tertangkap, jatuh ke lastPos.
     */
    fun queuedTransitionReallyEnded(
        capturedPosSec: Double,
        capturedDurSec: Double,
        lastPosSec: Double,
        lastDurSec: Double
    ): Boolean = if (capturedPosSec > 0) {
        isReallyEnded(
            capturedPosSec,
            if (capturedDurSec > 0) capturedDurSec else lastDurSec
        )
    } else {
        isReallyEnded(lastPosSec, lastDurSec)
    }

    /**
     * Seek sync tidak melewati durasi sumber sendiri:
     * posisi host bisa melebihi durasi sumber penonton,
     * seek lewat akhir memicu ended palsu lalu loncat.
     */
    fun clampSeekPosition(positionSec: Double, durationSec: Double): Double = if (durationSec > 5) {
        positionSec.coerceIn(0.0, durationSec - 3)
    } else {
        positionSec.coerceAtLeast(0.0)
    }

    /** Warm-up terbatas: manifest dibatasi, file range awal. */
    fun preloadWarmKind(ext: String): String =
        if (normalizeStreamExt(ext) in setOf("mpd", "m3u8")) {
            "manifest"
        } else {
            "range"
        }

    fun preloadWarmCapBytes(ext: String): Int = if (preloadWarmKind(ext) == "manifest") {
        PRELOAD_WARM_MANIFEST_BYTES
    } else {
        PRELOAD_WARM_RANGE_BYTES
    }

    /** Preload terlalu lama: register proksi bisa basi. */
    fun preloadStale(ageMs: Long): Boolean = ageMs > PRELOAD_MAX_AGE_MS

    /** Label preload penonton wajib cocok host; kosong = bebas. */
    fun preloadLabelMatches(preloadedLabel: String, metaLabel: String): Boolean =
        metaLabel.isBlank() ||
            normalizeDubLabel(preloadedLabel) == normalizeDubLabel(metaLabel)

    /**
     * Perpindahan ke episode berikut judul sama (host
     * auto-next / penonton mengikuti sync host): transisi
     * mulus reuse player+view, bukan layar player baru.
     */
    fun isEpisodeTransition(
        prevPath: String,
        prev: Episode?,
        newPath: String,
        next: Episode
    ): Boolean = prevPath.isNotEmpty() &&
        prevPath == newPath &&
        prev != null &&
        (prev.se > 0 || prev.ep > 0) &&
        (next.se > prev.se || (next.se == prev.se && next.ep > prev.ep))

    /** Episode tujuan sama (fallback sumber transisi). */
    fun sameEpisode(a: Episode?, b: Episode): Boolean = a != null && a.se == b.se && a.ep == b.ep

    /**
     * Episode berikut hasil preload diantrekan ke playlist
     * ExoPlayer host: ExoPlayer pre-buffer item berikut dan
     * transisi otomatis tanpa prepare ulang (jeda ganti
     * episode pemilik 2027-01-01). Hanya host (penonton
     * tidak mendahului sync), playlist belum punya antrean,
     * dan episode berikut tidak punya resume tersimpan
     * (antrean mulai dari 0; resume jatuh jalur lama).
     */
    fun shouldQueueNextEpisode(
        isHost: Boolean,
        hasQueued: Boolean,
        screen: String,
        manualLeave: Boolean,
        hasResume: Boolean
    ): Boolean = listOf(
        isHost,
        !hasQueued,
        screen == "player",
        !manualLeave,
        !hasResume
    ).all { it }

    /** Transisi mulus hanya bila player+view lama masih ada. */
    fun shouldSeamlessTransition(
        pending: Boolean,
        hasPlayer: Boolean,
        hasView: Boolean,
        screen: String
    ): Boolean = pending && hasPlayer && hasView && screen == "player"

    /**
     * Kontrol player ditekan selama transisi episode:
     * tidak muncul sendiri saat episode berganti, hanya
     * D-pad/sentuh pengguna yang memunculkannya lagi.
     */
    fun shouldSuppressController(transition: Boolean, userInput: Boolean): Boolean =
        transition && !userInput

    /** Auto-show kontrol Media3 mati selama ditekan. */
    fun controllerAutoShow(suppressed: Boolean): Boolean = !suppressed

    /** Volume tambahan Pengaturan 100-300 persen. */
    const val VOLUME_MIN = 100
    const val VOLUME_MAX = 300
    const val VOLUME_GAIN_MB_FACTOR = 2000.0

    fun sanitizeVolumePercent(v: Int): Int = v.coerceIn(VOLUME_MIN, VOLUME_MAX)

    /**
     * Gain LoudnessEnhancer mB mengikuti amplitudo persen:
     * 100% = 0, 200% = +602 mB (dua kali amplitudo),
     * 300% = +954 mB (tiga kali). Rumus logaritmik
     * 2000*log10(persen/100), bukan linear per persen yang
     * di 300% jadi +1200 mB (empat kali, clipping berat).
     */
    fun volumeGainMb(percent: Int): Int = kotlin.math.round(
        VOLUME_GAIN_MB_FACTOR *
            kotlin.math.log10(sanitizeVolumePercent(percent) / VOLUME_MIN.toDouble())
    ).toInt()

    /**
     * Log player terstruktur untuk artifact/kedipan
     * (pemilik 2026-12-30 13:46): codec, resolusi, bitrate,
     * posisi, episode saja. Tanpa URL, token, cookie, atau
     * judul, aman dibaca dari logcat perangkat pemilik.
     */
    fun playerLogLine(event: String, spec: String, positionSec: Double, episode: String): String =
        "event=$event $spec posSec=${positionSec.toInt()} ep=$episode"

    /** Dropped frames kecil sesekali normal; log yang berarti. */
    fun shouldLogDroppedFrames(count: Int): Boolean = count >= 3

    /** Nama sebab discontinuity Media3 untuk log seek. */
    fun seekReasonName(reason: Int): String = when (reason) {
        0 -> "auto-transition"
        1 -> "seek"
        2 -> "seek-adjustment"
        3 -> "skip"
        4 -> "remove"
        5 -> "internal"
        else -> "unknown"
    }

    private val titleKeyRegex = Regex("[^\\p{L}\\p{N}]+")

    /**
     * Kunci judul untuk mencocokkan judul sama antar-provider.
     * Tag varian "... [Indonesian]" dibuang dari kunci:
     * varian Dub Indonesia adalah judul yang sama, menyatu
     * satu kartu dan cocok dikumpulkan di detail, bukan
     * judul berbeda.
     */
    fun titleKey(title: String): String =
        title.replace(indonesianVariantRegex, "").trim().lowercase()
            .replace(titleKeyRegex, " ").trim()

    /**
     * Judul sama antar-provider hanya bila kunci judul persis
     * sama dan tahun tidak bertentangan: sumber provider lain
     * tidak boleh nyasar ke film berbeda yang mirip judulnya.
     */
    fun sameTitle(
        titleA: String, yearA: String, titleB: String, yearB: String,
        typeA: String = "", typeB: String = "",
    ): Boolean {
        val key = titleKey(titleA)
        if (key.length < 2 || key != titleKey(titleB)) return false
        // Film dan series berjudul sama bukan judul yang sama.
        if (typeA.isNotEmpty() && typeB.isNotEmpty() && typeA != typeB) {
            return false
        }
        val ya = yearA.trim().take(4)
        val yb = yearB.trim().take(4)
        return ya.isEmpty() || yb.isEmpty() || ya == yb
    }

    /** Sumber tampil maks 60 (dulu 30, dub/resolusi bawah hilang). */
    const val MAX_SOURCES_SHOWN = 60

    /**
     * Dub diambil maks 60 (dulu potong 24 padahal sumber tampil
     * 60: dub urutan bawah hilang). Original Audio selalu
     * dipertahankan walau dub sangat banyak.
     */
    fun selectDubs(dubs: List<Dub>, max: Int = MAX_SOURCES_SHOWN): List<Dub> = if (max <= 0) {
        emptyList()
    } else {
        val sorted = dubs.sortedBy { dubRank(it.label) }
            .distinctBy { it.id }
        if (sorted.size <= max) {
            sorted
        } else {
            val kept = sorted.take(max - 1).toMutableList()
            val original = sorted.firstOrNull {
                dubRank(it.label) == 2 && it !in kept
            }
            kept.add(original ?: sorted[max - 1])
            kept
        }
    }

    /**
     * Detail server episode/dub kosong (Attack on Titan
     * 2026-12-31: detail count 0, sumber se0/ep0 count 0,
     * Dub Indonesia tidak pernah tampil) wajib dilengkapi
     * detail perangkat, sama fallback browser website.
     * Film sehat ber-episode kosong tapi dub ada tidak
     * memicu panggilan perangkat sia-sia.
     */
    fun needsDeviceDetail(
        type: String,
        episodes: List<Episode>,
        dubs: List<Dub>,
    ): Boolean =
        dubs.isEmpty() ||
            (type.equals("series", true) && episodes.isEmpty()) ||
            (episodes.isEmpty() && dubs.none {
                dubRank(it.label) == 0
            })

    /** Gabung dub server+perangkat, Dub Indonesia tidak hilang. */
    /**
     * Gabung dub server+perangkat distinct id urutan asal;
     * tag season/detailPath/provider entri duplikat tidak
     * hilang (dulu distinctBy membuang tag chunk dari
     * entri perangkat, remap season tidak pernah jalan).
     */
    fun mergeDubs(server: List<Dub>, device: List<Dub>): List<Dub> {
        val byId = LinkedHashMap<String, Dub>()
        for (dub in server + device) {
            val current = byId[dub.id]
            byId[dub.id] = if (current == null) {
                dub
            } else {
                current.copy(
                    detailPath = current.detailPath
                        .ifEmpty { dub.detailPath },
                    provider = current.provider
                        .ifEmpty { dub.provider },
                    seasonFrom = if (current.seasonFrom > 0) {
                        current.seasonFrom
                    } else {
                        dub.seasonFrom
                    },
                    seasonTo = if (current.seasonTo > 0) {
                        current.seasonTo
                    } else {
                        dub.seasonTo
                    }
                )
            }
        }
        return byId.values.toList()
    }

    // ---------- detail gabungan semua varian judul sama ----------

    // Bug pemilik 2026-12-31 10:10: detail "Attack on Titan
    // [Indonesian]" hanya S4 (16 episode, dub terbukti
    // "Indonesian sub"), sumber semua count 0, "bukan ini
    // loh". Subject upstream terpecah per season/bahasa:
    // satu judul satu detail wajib menggabung episode+dub
    // semua varian judul sama (provider sendiri + lain),
    // wakilnya detail terlengkap mulai S1. Dulu fetchDetail
    // hanya detail sendiri dan enrichDetail hanya jalan
    // bila episode/dub kosong, jadi S4-only lolos apa adanya.

    /** Batas detail varian yang diambil per judul (wajar STB). */
    const val MAX_VARIANT_DETAILS = 6

    /**
     * Batas kandidat varian kolam cache + fallback sumber
     * kosong: subject pemilik season jauh (S16) tidak boleh
     * terpotong batas detail gabungan 6.
     */
    const val MAX_VARIANT_FALLBACK = MAX_VARIANT_DETAILS * 2

    // Bobot skor wakil kartu/detail dan batas nomor season
    // wajar pada judul rentang season.
    // Cap season judul: sinetron panjang chunk-nya sampai
    // "S16-S30" (Dunia Terbalik, screenshot pemilik
    // 2027-01-01); cap 20 lama membuat penanda itu tidak
    // terbaca sama sekali. 99 = dua digit, selaras web.
    private const val MAX_SEASON_NUMBER = 99
    private const val CARD_RANGE_WEIGHT = 100.0
    private const val CARD_RATING_WEIGHT = 10.0
    private const val CARD_PLAIN_TITLE_BONUS = 5.0
    private const val SEASON_MARKER_BONUS = 50.0
    private const val DETAIL_RANGE_WEIGHT = 50000
    private const val DETAIL_SEASON_WEIGHT = 40000
    private const val DETAIL_FIRST_SEASON_BONUS = 30000
    private const val DETAIL_EPISODE_WEIGHT = 100
    private const val DETAIL_RATING_WEIGHT = 100.0

    private val seasonTokenRegex = Regex("s\\d+")

    /**
     * Kunci judul varian: seperti [titleKey] tapi ekor
     * penanda season/rentang season ("S1-S4", "Season 4",
     * "1-4") dibuang: subject series utama sering berjudul
     * begitu dan tetap judul yang sama. Hanya untuk
     * pencocokan varian detail/sumber, kunci kartu katalog
     * tidak berubah.
     */
    fun variantTitleKey(title: String): String {
        val tokens = titleKey(title).split(" ")
            .filter { it.isNotEmpty() }.toMutableList()
        while (tokens.size > 1 && stripSeasonSuffix(tokens)) {
            // Ulangi: "S1-S6" dua token season berurutan.
        }
        return tokens.joinToString(" ")
    }

    private val chunkSuffixRegex = Regex(
        """\s+(?:s\d+\s*-\s*s?\d+|season\s+\d+|s\d+)$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Kata cari varian: penanda chunk ekor judul dibuang
     * ("Dunia Terbalik S16-S30" -> "Dunia Terbalik"),
     * selaras website. Kata cari berpenanda tidak
     * mengembalikan subject polos/chunk sama sekali
     * (log pemilik v0.1.54 var-0), jadi kandidat varian
     * dan tag season-nya tidak pernah masuk. Judul tanpa
     * penanda utuh.
     */
    fun variantSearchTitle(title: String): String {
        if (seasonMarker(title) == null) return title.trim()
        val stripped = title.trim()
            .replace(chunkSuffixRegex, "")
            .trim()
        return stripped.ifEmpty { title.trim() }
    }

    // Buang satu ekor penanda season dari token judul;
    // true bila ada yang dibuang.
    private fun stripSeasonSuffix(tokens: MutableList<String>): Boolean {
        val last = tokens.last()
        val prev = tokens.getOrNull(tokens.lastIndex - 1).orEmpty()
        val pair = tokens.size > 2 &&
            prev == "season" &&
            last.all { it.isDigit() }
        val stripped = when {
            seasonTokenRegex.matches(last) -> {
                tokens.removeAt(tokens.lastIndex)
                true
            }
            pair || isSeasonRangePair(prev, last) -> {
                if (tokens.size > 2) {
                    repeat(2) { tokens.removeAt(tokens.lastIndex) }
                    true
                } else {
                    false
                }
            }
            else -> false
        }
        return stripped
    }

    // Pasangan angka rentang season wajar ("1 4" dari
    // "S1-S4" tanpa huruf S), bukan tahun/judul angka.
    private fun isSeasonRangePair(prev: String, last: String): Boolean {
        val numeric = prev.isNotEmpty() &&
            last.isNotEmpty() &&
            prev.all { it.isDigit() } &&
            last.all { it.isDigit() }
        val from = if (numeric) prev.toIntOrNull() else null
        val to = if (numeric) last.toIntOrNull() else null
        return from != null &&
            to != null &&
            from in 1..MAX_SEASON_NUMBER &&
            to in 1..MAX_SEASON_NUMBER &&
            from < to
    }

    /**
     * Rentang season di ekor judul ("S1-S6" = 6, "S1-S4"
     * = 4, tanpa rentang = 0): subject series utama
     * lengkap di aplikasi upstream berjudul begitu
     * (bukti pemilik 2026-12-31: "Attack on Titan S1-S6"
     * 2013 rating 9.1, pemilih Indonesian dub, episode
     * 01 dst), sedangkan varian "[Indonesian]" rating
     * 6.6 terbukti subject season 4 saja.
     */
    fun seasonRangeSpan(title: String): Int {
        val tokens = titleKey(title).split(" ")
            .filter { it.isNotEmpty() }
        val last = tokens.lastOrNull().orEmpty()
        val prev = tokens.getOrNull(tokens.lastIndex - 1).orEmpty()
        val from = when {
            seasonTokenRegex.matches(prev) ->
                prev.drop(1).toIntOrNull()
            prev.all { it.isDigit() } -> prev.toIntOrNull()
            else -> null
        }
        val to = when {
            seasonTokenRegex.matches(last) ->
                last.drop(1).toIntOrNull()
            last.all { it.isDigit() } -> last.toIntOrNull()
            else -> null
        }
        val valid = tokens.size >= 3 &&
            from != null &&
            to != null &&
            isSeasonRangePair(from.toString(), to.toString())
        return if (valid && from != null && to != null) {
            to - from + 1
        } else {
            0
        }
    }

    /**
     * Skor wakil kartu judul sama: rentang season
     * terlengkap dan rating tertinggi menang, judul
     * varian [Indonesian] bukan wakil selama ada subject
     * utama. Subject 6.6 per-season tidak mengalahkan
     * S1-S6 rating 9.1 walau datang duluan/terakhir.
     */
    /**
     * Bentuk diagnostik hasil pencarian perangkat untuk log
     * server: hanya penanda rentang season/dub, tanpa judul.
     * Bukti jalur perangkat benar-benar mengembalikan
     * subject series utama, bukan tebakan dari kartu.
     */
    fun deviceSearchDiag(items: List<CatalogItem>): String {
        val range = if (items.any { seasonRangeSpan(it.title) >= 2 }) 1 else 0
        val dub = if (items.any { hasIndonesianDub(it) }) 1 else 0
        val series = items.count { it.type == "series" }
        return "app-device,range-$range,dub-$dub,series-$series"
    }

    /**
     * Penanda season eksplisit di ekor judul: "S16" =
     * 16..16, "Season 16" = 16..16, "S1-S16" = 1..16,
     * tanpa penanda = null. Judul inti wajib tersisa.
     */
    fun seasonMarker(title: String): IntRange? {
        val tokens = titleKey(title).split(" ")
            .filter { it.isNotEmpty() }
        val last = tokens.lastOrNull().orEmpty()
        val prev = tokens.getOrNull(tokens.lastIndex - 1).orEmpty()
        val from = seasonNumber(prev)
        val to = seasonNumber(last)
        val range = tokens.size >= 3 &&
            from != null &&
            to != null &&
            isSeasonRangePair(from.toString(), to.toString())
        val single = validSeasonNumber(to) &&
            (
                seasonTokenRegex.matches(last) ||
                    (tokens.size >= 3 && prev == "season")
                )
        return when {
            tokens.size < 2 -> null
            range && from != null && to != null -> from..to
            single && to != null -> to..to
            else -> null
        }
    }

    // Angka season dari token "s16" atau "16".
    private fun seasonNumber(token: String): Int? = when {
        seasonTokenRegex.matches(token) ->
            token.drop(1).toIntOrNull()
        token.isNotEmpty() && token.all { it.isDigit() } ->
            token.toIntOrNull()
        else -> null
    }

    private fun validSeasonNumber(number: Int?): Boolean =
        number != null && number in 1..MAX_SEASON_NUMBER

    /** Judul varian mencakup season tujuan ("S16", "S1-S16"). */
    fun titleCoversSeason(title: String, season: Int): Boolean =
        season > 0 && seasonMarker(title)?.contains(season) == true

    // Penanda season series panjang: season >= 2 atau
    // rentang sampai >= 2. "S1" saja bukan bukti: remake
    // series baru juga berjudul begitu.
    private fun hasLongSeasonMarker(title: String): Boolean = (seasonMarker(title)?.last ?: 0) >= 2

    fun cardRepresentativeScore(item: CatalogItem): Double =
        seasonRangeSpan(item.title) * CARD_RANGE_WEIGHT +
            (item.rating.toDoubleOrNull() ?: 0.0) * CARD_RATING_WEIGHT +
            (if (isIndonesianVariant(item.title)) 0.0 else CARD_PLAIN_TITLE_BONUS) +
            (if (item.poster.isNotEmpty()) 1.0 else 0.0)

    /**
     * Kandidat adalah varian judul yang sama dengan
     * referensi: kunci varian persis, tipe tidak bertabrakan
     * (film 2015 bukan varian series 2013), tahun tidak
     * bertentangan. Pengecualian tahun: series berpenanda
     * season panjang eksplisit ("S16", "S1-S16") tahunnya
     * tahun season itu, beda dari wakil series-nya (Dunia
     * Terbalik S16 E1 sumber kosong di STB pemilik
     * 2027-01-01 karena subject pemilik season ditolak
     * beda tahun). Remake film/series tanpa penanda, dan
     * penanda "S1" saja, tetap ditolak beda tahun. Judul
     * generik pendek provider dewasa tidak menarik video
     * lain berjudul sama, sama [canCrossMatch].
     */
    fun isVariantOf(reference: CatalogItem, candidate: CatalogItem): Boolean {
        val key = variantTitleKey(reference.title)
        val sameKey = key.length >= 2 &&
            key == variantTitleKey(candidate.title)
        val typeClash = reference.type.isNotEmpty() &&
            candidate.type.isNotEmpty() &&
            reference.type != candidate.type
        val yearRef = reference.year.trim().take(4)
        val yearCand = candidate.year.trim().take(4)
        val yearClash = yearRef.isNotEmpty() &&
            yearCand.isNotEmpty() &&
            yearRef != yearCand &&
            !seriesSeasonAllowed(reference, candidate)
        val bothNormal = !isAdultProvider(reference.provider) &&
            !isAdultProvider(candidate.provider)
        val adultOk = bothNormal ||
            (key.length >= 16 && key.split(" ").size >= 3)
        return sameKey && !typeClash && !yearClash && adultOk
    }

    // Beda tahun diizinkan hanya series berpenanda season
    // panjang eksplisit di salah satu judul.
    private fun seriesSeasonAllowed(reference: CatalogItem, candidate: CatalogItem): Boolean {
        val series = reference.type.equals("series", true) ||
            candidate.type.equals("series", true)
        val movie = reference.type.equals("movie", true) ||
            candidate.type.equals("movie", true)
        val marker = hasLongSeasonMarker(reference.title) ||
            hasLongSeasonMarker(candidate.title)
        return series && !movie && marker
    }

    /**
     * Opsi sadar season untuk [selectVariantMatches]:
     * [targetSeason] > 0 mendahulukan kandidat yang
     * judulnya mencakup season itu (subject pemilik S16
     * tidak terpotong varian polos rating tinggi);
     * [includeCoveredSeasonMatch] tetap mengikutkan
     * subject mencakup season tujuan yang sudah tercakup
     * dub gabungan, khusus fallback saat jalur utama
     * kosong supaya remap episode varian
     * ([variantEpisode]) sempat jalan.
     */
    data class VariantSelectOptions(
        val targetSeason: Int = 0,
        val includeCoveredSeasonMatch: Boolean = false
    )

    /**
     * Pilih varian yang layak diambil detail/sumbernya:
     * judul sama, belum tercakup [excludeIds] (id polos
     * atau "provider|id"), distinct per provider+subject,
     * subject utama terlengkap didahulukan supaya tidak
     * terpotong batas. Batas menjaga fetch wajar.
     */
    fun selectVariantMatches(
        reference: CatalogItem,
        candidates: List<CatalogItem>,
        excludeIds: Set<String>,
        max: Int = MAX_VARIANT_DETAILS,
        options: VariantSelectOptions = VariantSelectOptions()
    ): List<CatalogItem> {
        val variants = candidates.filter { candidate ->
            val sameSubject = candidate.provider == reference.provider &&
                candidate.id == reference.id &&
                candidate.id.isNotEmpty()
            val excluded = candidate.id in excludeIds ||
                "${candidate.provider}|${candidate.id}" in excludeIds
            val coveredSeasonRetry =
                options.includeCoveredSeasonMatch &&
                    titleCoversSeason(
                        candidate.title,
                        options.targetSeason
                    )
            // Wakil sendiri yang mencakup season tujuan
            // ikut dicoba ulang fallback: dulu sameSubject
            // selalu dibuang walau includeCoveredSeasonMatch,
            // jadi subject pemilik season (wakil S16-S30)
            // tidak pernah di-remap episode-nya dan fallback
            // var-0 (log pemilik 2027-01-01 10.07).
            isVariantOf(reference, candidate) &&
                (!excluded || coveredSeasonRetry) &&
                (!sameSubject || coveredSeasonRetry)
        }
        // Tahun referensi kosong + kandidat beda tahun
        // (remake judul sama): hanya tahun terbanyak yang
        // digabung, remake tidak mencampur episode/dub.
        val years = variants.map { it.year.trim().take(4) }
            .filter { it.isNotEmpty() }
        val sameYear = if (reference.year.isBlank() &&
            years.distinct().size > 1
        ) {
            val mainYear = years.groupingBy { it }.eachCount()
                .maxWithOrNull(
                    compareBy<Map.Entry<String, Int>> { it.value }
                        .thenByDescending { it.key }
                )?.key
            variants.filter {
                it.year.isBlank() ||
                    it.year.trim().take(4) == mainYear ||
                    // Subject per-season panjang tahunnya
                    // memang beda; bukan remake.
                    hasLongSeasonMarker(it.title)
            }
        } else {
            variants
        }
        return sameYear
            .distinctBy { "${it.provider}|${it.id}|${it.detailPath}" }
            .sortedWith(
                // Pemilik season tujuan paling dulu, lalu
                // subject utama S1-S6 rating 9.1 tidak boleh
                // terpotong batas oleh varian per-season
                // rating rendah; penanda season eksplisit
                // dapat bonus supaya subject per-season
                // tidak terpotong kolam cache oleh varian
                // polos rating tinggi; varian dub tetap
                // ikut selama batas belum penuh.
                compareByDescending<CatalogItem> {
                    titleCoversSeason(it.title, options.targetSeason)
                }.thenByDescending {
                    cardRepresentativeScore(it) +
                        if (seasonMarker(it.title) != null) {
                            SEASON_MARKER_BONUS
                        } else {
                            0.0
                        }
                }.thenByDescending { hasIndonesianDub(it) }
            )
            .take(max)
    }

    /**
     * Episode yang diminta ke subject varian: tepat
     * season+episode bila ada. Subject satu season yang
     * judulnya persis season tujuan ("S16") tapi episode
     * internalnya dinomori season lain (se=1) diminta
     * season tunggal itu dengan ep sama: minta se=16 ke
     * subject begitu menjawab play-info kosong. Subject
     * chunk rentang ("S16-S30") yang daftar episodenya
     * terbukti bernomor relatif 1..15 di-remap relatif
     * (S16 -> se=1): bukti dari daftar episode subject
     * itu sendiri, bukan tebakan judul. Subject season
     * lain/judul polos/rentang rata se=1 ep global tidak
     * di-remap: sumber episode salah season lebih buruk
     * dari kosong. Tidak ketemu sama
     * sekali: episode tujuan apa adanya (daftar episode
     * varian bisa tidak lengkap). Film se0/ep0: episode
     * pertama varian.
     */
    fun variantEpisode(title: String, episodes: List<Episode>, target: Episode): Episode {
        val marker = seasonMarker(title)
        val candidates = listOf(
            target.se,
            singleChunkSe(marker, episodes, target),
            relativeChunkSe(marker, episodes, target)
        )
        val seUse = candidates.firstOrNull { se ->
            se > 0 && episodes.any { it.se == se && it.ep == target.ep }
        } ?: target.se
        return if (target.se == 0 && target.ep == 0) {
            episodes.firstOrNull() ?: target
        } else {
            episodes.firstOrNull { it.se == seUse && it.ep == target.ep }
                ?: target
        }
    }

    // Subject satu-season berjudul season tujuan tapi
    // episode internalnya season tunggal lain: season
    // tunggal itu. 0 = bukan subject begitu.
    private fun singleChunkSe(marker: IntRange?, eps: List<Episode>, target: Episode): Int {
        val single = eps.map { it.se }.distinct()
        val owner = marker != null &&
            marker.first == marker.last &&
            marker.first == target.se &&
            single.size == 1
        return if (owner) single.first() else 0
    }

    // Rentang relatif: season daftar episode subset
    // 1..(akhir-awal+1) berisi season relatif tujuan dan
    // lebih dari satu season (chunk belum lengkap 1..10
    // tetap relatif; dulu menuntut persis 1..15). Daftar
    // absolut 16..30 ketemu tepat, daftar rata satu
    // season ep global tidak lolos sini. 0 = bukan relatif.
    private fun relativeChunkSe(marker: IntRange?, eps: List<Episode>, target: Episode): Int {
        val seasons = eps.map { it.se }.distinct().sorted()
        val span = if (marker == null) {
            0
        } else {
            marker.last - marker.first + 1
        }
        val relative = if (marker == null) {
            0
        } else {
            target.se - marker.first + 1
        }
        val relativeList = marker != null &&
            marker.first > 1 &&
            target.se in marker &&
            seasons.size > 1 &&
            seasons.all { it in 1..span } &&
            relative in seasons
        return if (relativeList) relative else 0
    }

    /**
     * Nomor season internal cadangan buat subject chunk
     * berpenanda [from]..[to] saat nomor tujuan [se]
     * menjawab kosong: satu-season pemilik tujuan -> 1,
     * rentang mulai >1 yang mencakup tujuan -> relatif.
     * Null = tidak ada tebakan aman (tanpa penanda,
     * season lain, rentang mulai S1 nomornya absolut).
     * Hanya dipakai sesudah jalur nomor tujuan kosong.
     */
    fun chunkRemapSeason(from: Int, to: Int, se: Int): Int? = when {
        se <= 0 || from <= 0 || to < from -> null
        from == to -> if (from == se) 1 else null
        from > 1 && se in from..to -> se - from + 1
        else -> null
    }

    /** [chunkRemapSeason] dari penanda judul subject. */
    fun titleRemapSeason(title: String, se: Int): Int? {
        val marker = seasonMarker(title) ?: return null
        return chunkRemapSeason(marker.first, marker.last, se)
    }

    /** [chunkRemapSeason] dari tag season dub gabungan. */
    fun dubRemapSeason(dub: Dub, se: Int): Int? =
        chunkRemapSeason(dub.seasonFrom, dub.seasonTo, se)

    /**
     * Season label alternatif episode chunk: subject
     * "S16-S30" menamai episode pertamanya S1E1 (relatif)
     * walau diminta absolut S16, dan sebaliknya saat
     * retry relatif. Hanya dub bertag chunk pemilik
     * season tujuan, atau wakil sendiri berjudul chunk;
     * dub polos tidak ditebak (S1E1-nya bisa season 1
     * sungguhan, sumber salah season lebih buruk).
     * 0 = tanpa alternatif.
     */
    fun chunkAltSeason(
        dub: Dub,
        detailId: String,
        title: String,
        se: Int
    ): Int {
        val tagged = dubRemapSeason(dub, se)
        val own = if (dub.id == detailId) {
            titleRemapSeason(title, se)
        } else {
            null
        }
        return tagged ?: own ?: 0
    }

    /**
     * [episodeMatches] plus label season alternatif
     * chunk [altSe] (relatif saat minta absolut, absolut
     * saat retry relatif): stream resource/detector ada
     * tapi tersaring label saja (log v0.1.54 rs9/dt8
     * pi0). Episode season lain tetap ditolak.
     */
    fun episodeMatchesAlt(
        raw: String?,
        se: Int,
        ep: Int,
        altSe: Int
    ): Boolean = episodeMatches(raw, se, ep) ||
        (altSe > 0 && altSe != se && episodeMatches(raw, altSe, ep))

    /**
     * Detail wajib digabung variannya: series (subject
     * terpecah per season), varian [Indonesian], atau
     * episode/dub belum lengkap. Film sehat ber-dub cukup
     * detail sendiri. Judul/provider dewasa tidak digabung
     * lintas judul generik.
     */
    fun needsVariantMerge(item: CatalogItem, episodes: List<Episode>, dubs: List<Dub>): Boolean {
        val normal = !item.adult && !isAdultProvider(item.provider)
        val incomplete = item.type.equals("series", true) ||
            episodes.size > 1 ||
            hasIndonesianDub(item) ||
            dubs.isEmpty()
        return normal && incomplete
    }

    private val genericEpisodeRegex =
        Regex("^(s\\d+ e\\d+|episode \\d+|film)$", RegexOption.IGNORE_CASE)

    // Nama episode asli mengalahkan nama generik.
    private fun betterEpisodeName(current: Episode, candidate: Episode): Boolean =
        genericEpisodeRegex.matches(current.name.trim()) &&
            candidate.name.isNotBlank() &&
            !genericEpisodeRegex.matches(candidate.name.trim())

    /**
     * Gabung episode semua varian: distinct season+episode,
     * urut season lalu episode (S1 dulu, bukan S4-only),
     * nama episode asli mengalahkan nama generik "S4 E1".
     */
    fun mergeEpisodes(lists: List<List<Episode>>): List<Episode> {
        val byKey = LinkedHashMap<Pair<Int, Int>, Episode>()
        for (list in lists) {
            for (episode in list) {
                val key = episode.se to episode.ep
                val current = byKey[key]
                if (current == null ||
                    betterEpisodeName(current, episode)
                ) {
                    byKey[key] = episode
                }
            }
        }
        return byKey.values.sortedWith(
            compareBy<Episode> { it.se }.thenBy { it.ep }
        )
    }

    /**
     * Gabung dub semua varian distinct id, urut Dub
     * Indonesia -> Sub Indonesia -> Original -> lain.
     * Subject yang sama dilabeli beda antar-detail:
     * label sub eksplisit menang atas label generik/dub
     * (terbukti sub tidak boleh naik jadi Dub Indonesia),
     * selain itu rank terbaik, detailPath/provider kosong
     * dilengkapi dari entri lain subject yang sama.
     */
    fun mergeVariantDubs(lists: List<List<Dub>>): List<Dub> {
        val byId = LinkedHashMap<String, Dub>()
        for (dub in lists.flatten()) {
            if (dub.id.isEmpty()) continue
            val current = byId[dub.id]
            byId[dub.id] = if (current == null) {
                dub
            } else {
                chooseDub(current, dub)
            }
        }
        return byId.values.sortedWith(
            compareBy<Dub> { dubRank(it.label) }
                .thenBy { it.label.lowercase() }
        )
    }

    // Satu subject dua label: sub eksplisit menang atas
    // generik/dub, selain itu rank terbaik; detailPath
    // dan provider kosong dilengkapi entri satunya.
    private fun chooseDub(current: Dub, dub: Dub): Dub {
        val chosen = when {
            dubRank(current.label) == 1 -> current
            dubRank(dub.label) == 1 -> dub
            dubRank(dub.label) < dubRank(current.label) -> dub
            current.detailPath.isEmpty() &&
                dub.detailPath.isNotEmpty() -> dub
            else -> current
        }
        val other = if (chosen === dub) current else dub
        return chosen.copy(
            detailPath = chosen.detailPath.ifEmpty { other.detailPath },
            provider = chosen.provider.ifEmpty { other.provider },
            seasonFrom = if (chosen.seasonFrom > 0) {
                chosen.seasonFrom
            } else {
                other.seasonFrom
            },
            seasonTo = if (chosen.seasonTo > 0) {
                chosen.seasonTo
            } else {
                other.seasonTo
            }
        )
    }

    /**
     * Label bahasa detail dari dub gabungan yang terbukti:
     * dub rank0 nyata = Dub Indonesia, hanya sub rank1 =
     * Sub Indonesia (varian "[Indonesian]" yang dub-nya
     * "Indonesian sub" bukan Dub, bug 2026-12-31). Dub
     * belum diketahui (daftar kosong) mempertahankan tanda
     * kartu gabungan; dub dikenal tanpa Indonesia = tanpa
     * label. Kartu pencarian tetap tanda gabungan
     * [cardDubLabel] sebelum detail membuktikan.
     */
    fun detailDubLabel(item: CatalogItem, dubs: List<Dub>): String = when {
        dubs.any { dubRank(it.label) == 0 } -> "Dub Indonesia"
        dubs.any { dubRank(it.label) == 1 } -> "Sub Indonesia"
        dubs.isEmpty() && hasIndonesianDub(item) -> "Dub Indonesia"
        else -> ""
    }

    // Kelengkapan detail satu varian untuk wakil metadata:
    // rentang season judul (S1-S6 subject utama rating
    // 9.1) dan season/episode terbanyak mulai S1 menang
    // atas subject per-season [Indonesian] rating 6.6.
    private fun detailCompletenessScore(part: DetailParts): Int {
        val seasons = part.episodes.map { it.se }
            .filter { it > 0 }.distinct()
        return seasonRangeSpan(part.item.title) * DETAIL_RANGE_WEIGHT +
            seasons.size * DETAIL_SEASON_WEIGHT +
            (if (1 in seasons) DETAIL_FIRST_SEASON_BONUS else 0) +
            part.episodes.size * DETAIL_EPISODE_WEIGHT +
            ((part.item.rating.toDoubleOrNull() ?: 0.0) * DETAIL_RATING_WEIGHT)
                .toInt() +
            (if (part.item.poster.isNotEmpty()) 5 else 0) +
            (if (part.description.isNotEmpty()) 3 else 0) +
            (if (isIndonesianVariant(part.item.title)) 0 else 2)
    }

    // Episode detail gabungan mengikuti skema nomor wakil
    // bila varian lain hanya penomoran ulang isi yang sama
    // (subject S1-S6 episode 01.. rata vs subject per-
    // season S1-S4: digabung mentah episode dobel).
    // Season pelengkap yang belum ada di wakil tetap
    // ditambah (S4-only + S1-S3 jadi S1-S4), dan varian
    // berepisode lebih banyak dari wakil satu-season
    // tetap digabung supaya tidak ada episode hilang.
    private fun mergePartEpisodes(parts: List<DetailParts>, rep: DetailParts): List<Episode> {
        if (rep.episodes.isEmpty()) {
            return mergeEpisodes(parts.map { it.episodes })
        }
        val repSeasons = rep.episodes.map { it.se }.toSet()
        // Wakil flat rentang season (S1-S6 episode 01..
        // rata) sudah lengkap: season pelengkap varian
        // lain adalah penomoran ulang, bukan tambahan.
        val flatComplete = repSeasons.size == 1 &&
            seasonRangeSpan(rep.item.title) > 1
        val lists = ArrayList<List<Episode>>()
        lists.add(rep.episodes)
        for (part in parts) {
            if (part === rep || part.episodes.isEmpty()) continue
            val seasons = part.episodes.map { it.se }.toSet()
            val complement = !flatComplete &&
                seasons.none { it in repSeasons }
            val richer = repSeasons.size == 1 &&
                part.episodes.size > rep.episodes.size
            if (complement || richer) lists.add(part.episodes)
        }
        return mergeEpisodes(lists)
    }

    /**
     * Detail gabungan satu judul dari semua variannya:
     * episode+dub digabung, wakil metadata detail
     * terlengkap/mulai S1, judul tampil tanpa tag varian,
     * tanda Dub Indonesia hanya bila dub rank0 nyata ada
     * (atau dub belum diketahui tapi variannya ada).
     * Riwayat dari detail ini tidak lagi mengklaim Dub
     * untuk subject yang terbukti sub.
     */
    fun mergedDetailParts(parts: List<DetailParts>): DetailParts {
        // Dub ditag penanda season judul varian pemiliknya:
        // jalur utama kosong mencoba nomor internal chunk
        // itu saja, dub global tanpa penanda tidak ditebak.
        val dubs = mergeVariantDubs(parts.map { part ->
            val marker = seasonMarker(part.item.title)
            if (marker == null) {
                part.dubs
            } else {
                part.dubs.map { dub ->
                    if (dub.seasonFrom > 0) {
                        dub
                    } else {
                        dub.copy(
                            seasonFrom = marker.first,
                            seasonTo = marker.last
                        )
                    }
                }
            }
        })
        val ranked = parts.sortedByDescending {
            detailCompletenessScore(it)
        }
        val rep = ranked.first()
        val episodes = mergePartEpisodes(parts, rep)
        fun fill(select: (CatalogItem) -> String): String = ranked.firstNotNullOfOrNull {
            select(it.item).ifEmpty { null }
        } ?: ""
        val item = rep.item.copy(
            title = cardTitle(rep.item),
            type = if (episodes.size > 1 ||
                episodes.any { it.se > 0 }
            ) {
                "series"
            } else {
                rep.item.type
            },
            poster = rep.item.poster.ifEmpty { fill { it.poster } },
            year = rep.item.year.ifEmpty { fill { it.year } },
            genre = rep.item.genre.ifEmpty { fill { it.genre } },
            rating = rep.item.rating.ifEmpty { fill { it.rating } },
            indonesianDub = dubs.any { dubRank(it.label) == 0 } ||
                (dubs.isEmpty() && parts.any { hasIndonesianDub(it.item) })
        )
        return DetailParts(
            item,
            rep.description.ifEmpty {
                ranked.firstNotNullOfOrNull {
                    it.description.ifEmpty { null }
                } ?: ""
            },
            rep.country.ifEmpty {
                ranked.firstNotNullOfOrNull {
                    it.country.ifEmpty { null }
                } ?: ""
            },
            episodes,
            dubs
        )
    }

    /**
     * Cocok lintas-provider: judul generik pendek provider
     * dewasa tidak boleh menarik sumber video lain yang
     * kebetulan berjudul sama.
     */
    fun canCrossMatch(detail: CatalogItem, match: CatalogItem): Boolean {
        if (!sameTitle(
                detail.title, detail.year, match.title, match.year,
                detail.type, match.type,
            )
        ) return false
        if (!isAdultProvider(detail.provider) &&
            !isAdultProvider(match.provider)
        ) return true
        val key = titleKey(detail.title)
        return key.length >= 16 && key.split(" ").size >= 3
    }

    /** Potong per code point: emoji di batas tidak terbelah. */
    fun takeCodePoints(text: String, max: Int): String = when {
        max <= 0 -> ""
        text.codePointCount(0, text.length) <= max -> text
        else -> text.substring(0, text.offsetByCodePoints(0, max))
    }

    /** Pesan chat dipotong 500 karakter sebelum dikirim. */
    fun cleanChatInput(text: String): String =
        takeCodePoints(text.trim(), CHAT_TEXT_MAX)

    fun cleanName(text: String): String = takeCodePoints(text.trim(), CHAT_NAME_MAX)

    const val SEARCH_QUERY_MAX = 100

    /**
     * Kata cari dibatasi + satu baris: query raksasa/tempelan
     * multi-baris dulu masuk URL semua provider dan memecah
     * riwayat pencarian (disimpan per baris) jadi entri palsu.
     */
    fun cleanSearchQuery(text: String): String =
        takeCodePoints(text.replace(whitespaceRegex, " ").trim(), SEARCH_QUERY_MAX)

    /**
     * Kode room dinormalisasi persis server/website
     * (cleanRoomCode): trim, potong 12, huruf besar, buang
     * selain A-Z0-9-. Dulu aplikasi mempertahankan apa adanya
     * (termasuk '_' dan >12 karakter) sehingga kode yang
     * tampil di layar bisa berbeda dari room server yang
     * sebenarnya dimasuki, dan dua perangkat yang merasa
     * sekode terlihat sendirian masing-masing.
     */
    fun normalizeRoomCode(code: String): String = code.trim().take(12)
        .uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '-' }

    /** Kode room aman untuk tautan undangan + server. */
    fun validRoomCode(code: String): Boolean = code.length in 4..12 &&
        code.all { it in 'A'..'Z' || it in '0'..'9' || it == '-' }

    /** Hasil muat lama tidak boleh menimpa muat yang lebih baru. */
    fun isCurrentGeneration(generation: Int, current: Int): Boolean =
        generation == current

    /**
     * Hasil async hanya diterapkan ke layar yang memintanya:
     * detail/sumber/katalog yang selesai sesudah pengguna
     * pindah layar dulu menimpa status layar baru, bahkan
     * membuka detail di atas pencarian.
     */
    fun shouldApplyAsync(
        capturedInstance: Int, currentInstance: Int,
        generation: Int, currentGeneration: Int,
    ): Boolean = capturedInstance == currentInstance &&
        generation == currentGeneration

    /**
     * Katalog/pencarian kosong total saat token room mati:
     * sambung ulang lalu ulangi, jangan tampilkan "kosong"
     * diam-diam seperti detail sebelum 0.1.2.
     */
    fun shouldRetryAfterRejoin(itemCount: Int, joined: Boolean): Boolean =
        itemCount == 0 && !joined

    /** Riwayat chat di memori dibatasi, sesi panjang tidak membengkak. */
    fun trimChatLines(lines: List<String>, max: Int = 200): List<String> =
        if (lines.size <= max) lines else lines.takeLast(max)

    /**
     * Back per layar: player tutup lembar/keluar player, layar
     * lain kembali katalog, katalog/join keluar aplikasi.
     * Sebelumnya Back di detail/pencarian/pengaturan langsung
     * keluar aplikasi + keluar room.
     */
    /** Semua kunci residu detail tersimpan (judul/poster/path). */
    val DETAIL_PREF_KEYS = listOf(
        "detailId", "detailTitle", "detailPath", "detailProvider",
        "detailType", "detailPoster", "detailYear", "detailAdult",
    )

    /**
     * Ada residu privasi yang bisa dihapus walau riwayat
     * tontonan kosong: pencarian, resume, detail, kategori
     * dewasa. Tombol hapus wajib terjangkau dalam keadaan ini.
     */
    fun hasPrivacyResidue(keys: Set<String>): Boolean =
        keys.any {
            it == "history" || it == "searchHistory" ||
                it.startsWith("resume:") || it == "resumeIndex" ||
                it in DETAIL_PREF_KEYS ||
                it == browseSectionPrefKey(true)
        }

    /** Pencarian Mode Dewasa tidak disimpan ke riwayat permanen. */
    fun shouldSaveSearchHistory(adultMode: Boolean): Boolean = !adultMode

    const val SEARCH_HISTORY_MAX = 20

    /** Riwayat pencarian tersimpan per baris, maks 20. */
    fun parseSearchHistory(raw: String): List<String> =
        raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .distinct().take(SEARCH_HISTORY_MAX)

    fun encodeSearchHistory(items: List<String>): String =
        items.distinct().take(SEARCH_HISTORY_MAX).joinToString("\n")

    /** Kata cari baru naik ke atas riwayat, tanpa duplikat. */
    fun pushSearchHistory(items: List<String>, query: String): List<String> =
        (listOf(query) + items.filter { it != query }).take(SEARCH_HISTORY_MAX)

    /** Hapus satu entri riwayat pencarian (paritas website). */
    fun removeSearchHistory(items: List<String>, query: String): List<String> =
        items.filter { it != query }

    /**
     * Gabung room pertama yang sudah memutar: penonton
     * memilih lewat banner Gabung nonton/Chat saja (website),
     * tidak diseret masuk player. Hanya sesi yang memang
     * dipulihkan dari player yang langsung masuk lagi.
     */
    fun shouldAutoEnterRoomFilm(restore: String, hasState: Boolean): Boolean =
        restore == "player" && hasState

    /**
     * Chat auto-scroll hanya bila pengguna sudah di bawah
     * (atau panel baru dibuka): pesan masuk tidak merampas
     * posisi baca riwayat chat di atas.
     */
    fun chatShouldAutoScroll(atBottom: Boolean, force: Boolean): Boolean = force || atBottom

    /** Ekstensi stream dari meta, atau dari path URL tanpa query. */
    fun streamExt(url: String, metaExt: String): String {
        val clean = metaExt.trim().lowercase().removePrefix(".")
        if (clean.isNotEmpty()) return clean
        return url.substringBefore("?").substringBefore("#")
            .substringAfterLast(".", "").lowercase()
    }

    /** Label tombol sumber identik diberi nomor urut ala website. */
    fun sourceButtonLabels(sources: List<PlaySource>): List<String> {
        val labels = sources.map { sourceLabel(it) }
        val totals = labels.groupingBy { it }.eachCount()
        val seen = HashMap<String, Int>()
        return labels.map { label ->
            if ((totals[label] ?: 0) <= 1) label
            else {
                val n = (seen[label] ?: 0) + 1
                seen[label] = n
                "$label ($n)"
            }
        }
    }

    /** Kunci resume per judul+episode di penyimpanan lokal. */
    fun resumeKey(provider: String, detailPath: String, se: Int, ep: Int): String =
        "resume:${normalizeProvider(provider)}|$detailPath|$se|$ep"

    // Resume dibatasi judul/episode terbaru: kunci per episode
    // dulu menumpuk selamanya di SharedPreferences (dimuat
    // utuh tiap proses mulai, flash STB kecil).
    const val MAX_RESUME_KEYS = 60

    /**
     * Indeks resume terbaru-di-depan sesudah [key] disimpan:
     * kunci naik ke depan, sisanya dipotong [max]; kembalikan
     * indeks baru + kunci yang harus dihapus dari penyimpanan.
     */
    fun resumeIndexUpdate(
        index: List<String>,
        key: String,
        max: Int = MAX_RESUME_KEYS,
    ): Pair<List<String>, List<String>> {
        val ordered = (listOf(key) + index.filter { it != key })
            .filter { it.startsWith("resume:") }
        val kept = ordered.take(max.coerceAtLeast(1))
        return kept to ordered.drop(kept.size)
    }

    /**
     * Lanjut posisi hanya bila sudah cukup jauh dari awal dan
     * belum mepet akhir: resume di detik terakhir membuat film
     * langsung selesai begitu diputar ulang.
     */
    fun shouldResume(
        positionSec: Double, durationSec: Double = 0.0,
    ): Boolean = positionSec > 10.0 &&
        (durationSec <= 0.0 || positionSec < durationSec - 15.0)

    /**
     * Simpan resume: posisi tengah disimpan; mepet akhir atau
     * kembali ke awal menghapus resume lama (dulu resume
     * tengah basi tertinggal sesudah seek ke akhir lalu Back,
     * putar ulang melompat ke tengah). Durasi belum diketahui
     * (live/buffering) tidak menghapus apa pun.
     */
    fun resumeAction(positionSec: Double, durationSec: Double): String =
        when {
            positionSec <= 0.0 -> "keep"
            durationSec > 0.0 && positionSec >= durationSec - 15.0 ->
                "clear"
            positionSec <= 10.0 -> "clear"
            else -> "save"
        }

    fun formatPosition(positionSec: Double): String {
        val total = positionSec.toInt().coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val sec = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec)
        else "%d:%02d".format(m, sec)
    }

    /**
     * Jenis subtitle untuk MIME player. URL opaque proksi
     * tidak membawa ekstensi, jadi ext asal wajib dibawa
     * terpisah: WebVTT yang ditebak SubRip dulu gagal tampil.
     */
    fun captionMimeKind(ext: String, url: String): String =
        when (streamExt(url, ext)) {
            "vtt", "webvtt" -> "vtt"
            "ass", "ssa" -> "ssa"
            // TTML/DFXP dulu ditebak SubRip dan gagal tampil.
            "ttml", "dfxp", "xml" -> "ttml"
            else -> "srt"
        }

    /**
     * Batas ukuran video player = resolusi layar landscape:
     * DASH/HLS adaptif tidak memilih representasi 4K di layar
     * 1080p/720p (decoder + data terbuang di STB/HP kentang).
     * Layar portrait HP dibalik: film selalu landscape.
     */
    const val ARTIFACT_LOG_THROTTLE_MS = 10_000L
    const val MIN_VIDEO_WIDTH_PX = 640
    const val MIN_VIDEO_HEIGHT_PX = 360

    fun maxVideoSizePx(widthPx: Int, heightPx: Int): Pair<Int, Int> {
        val w = maxOf(widthPx, heightPx).coerceAtLeast(MIN_VIDEO_WIDTH_PX)
        val h = minOf(widthPx, heightPx).coerceAtLeast(MIN_VIDEO_HEIGHT_PX)
        return w to h
    }

    // Pilihan resolusi player (pemilik 2026-12-30 17:14):
    // 0 = Otomatis (ABR bebas sampai batas layar), selain itu
    // tinggi video pilihan pengguna (mis. 720). Audit: tanpa
    // kunci ini ABR DASH/HLS naik-turun sendiri dan kedipan
    // artifact muncul saat representasi berganti; mp4 tunggal
    // tidak punya track lain, jadi pilihan diterapkan dengan
    // pindah sumber dub yang sama di posisi yang sama.
    const val MIN_RES = 144
    const val MAX_RES = 4320

    // Tangga resolusi nominal standar untuk snap nominal
    // track (lihat nominalQuality).
    private const val RES_240 = 240
    private const val RES_360 = 360
    private const val RES_480 = 480
    private const val RES_540 = 540
    private const val RES_720 = 720
    private const val RES_1080 = 1080
    private const val RES_1440 = 1440
    private const val RES_2160 = 2160
    private const val NOMINAL_SNAP_MIN_PX = 8
    private const val NOMINAL_SNAP_DIVISOR = 50
    private val STANDARD_RESOLUTIONS = listOf(
        MIN_RES,
        RES_240,
        RES_360,
        RES_480,
        RES_540,
        RES_720,
        RES_1080,
        RES_1440,
        RES_2160,
        MAX_RES
    )

    fun sanitizeResolutionChoice(choice: Int): Int = if (choice in MIN_RES..MAX_RES) choice else 0

    fun resolutionLabel(choice: Int): String = if (choice <= 0) "Otomatis" else "${choice}p"

    /**
     * Batas ukuran video untuk pilihan resolusi: pilihan
     * mengecilkan batas layar (lebar ikut 16:9), tidak pernah
     * melebihi layar. Otomatis = batas layar apa adanya.
     */
    /**
     * Kualitas nominal track: film layar lebar 2.39:1 track
     * "720p" berukuran 1280x536, bukan tinggi 720. Pilihan
     * menu adalah nominal sumber, jadi mencocokkannya ke
     * tinggi track persis membuat kunci tidak pernah ketemu
     * di film seperti itu dan resolusi tidak terganti
     * (pemilik 2027-01-02: Hobbit mpd Original 720p,
     * pilihan 480p diam saja). Nominal dihitung dari sisi
     * yang menentukan relatif 16:9, di-snap ke tangga
     * standar bila dekat (1278x536 tetap 720p).
     */
    fun nominalQuality(width: Int, height: Int): Int {
        val raw = if (width <= 0 || height <= 0) {
            0
        } else {
            maxOf(height, (width * 9 + 8) / 16)
        }
        val nearest = STANDARD_RESOLUTIONS.minByOrNull {
            kotlin.math.abs(it - raw)
        }
        val tolerance = maxOf(
            NOMINAL_SNAP_MIN_PX,
            raw / NOMINAL_SNAP_DIVISOR
        )
        val snap = nearest != null &&
            raw > 0 &&
            kotlin.math.abs(nearest - raw) <= tolerance
        return if (snap && nearest != null) nearest else raw
    }

    /**
     * Tinggi track sebenarnya untuk pilihan nominal:
     * nominal persis dulu; ladder adaptif tanpa nominal itu
     * dikunci ke nominal terdekat di bawah pilihan (atau
     * terkecil di atasnya) supaya pilihan tetap diterapkan,
     * bukan ABR bebas/tetap di track tinggi. Track tunggal
     * yang nominalnya beda = null: pemanggil pindah sumber
     * dub sama, mengunci satu-satunya track tidak
     * mengganti apa pun.
     */
    fun trackHeightForChoice(tracks: List<Pair<Int, Int>>, choice: Int): Int? {
        val valid = tracks.filter { it.first > 0 && it.second > 0 }
        val picked = sanitizeResolutionChoice(choice)
        val byNominal = valid.groupBy {
            nominalQuality(it.first, it.second)
        }
        val exact = byNominal[picked]?.maxByOrNull { it.first }
        val nearest = byNominal.keys.filter { it < picked }
            .maxOrNull() ?: byNominal.keys.minOrNull()
        return when {
            valid.isEmpty() || picked <= 0 -> null
            exact != null -> exact.second
            byNominal.size < 2 -> null
            else -> nearest?.let {
                byNominal[it]?.maxByOrNull { size -> size.first }?.second
            }
        }
    }

    /**
     * Track adaptif yang dikunci: pilihan pengguna (nominal,
     * lihat trackHeightForChoice), atau Otomatis = tertinggi
     * yang muat layar. ABR bebas naik-turun membuat decoder
     * STB konfigurasi ulang dan surface scaling berubah tiap
     * switch (glitch artifact video lama 4:3, pemilik
     * 2026-12-31); website sudah mengunci satu level dengan
     * alasan yang sama. Semua track di atas layar: kunci
     * terkecil supaya tetap satu track, bukan bebas berganti.
     */
    fun autoLockHeight(
        tracks: List<Pair<Int, Int>>,
        screenW: Int,
        screenH: Int,
        choice: Int
    ): Int? {
        val valid = tracks.filter { it.first > 0 && it.second > 0 }
        val picked = sanitizeResolutionChoice(choice)
        val fit = valid.filter { it.first <= screenW && it.second <= screenH }
        return if (valid.isEmpty()) {
            null
        } else if (picked > 0) {
            trackHeightForChoice(valid, picked)
        } else if (fit.isNotEmpty()) {
            fit.maxWithOrNull(
                compareBy({ it.second }, { it.first })
            )?.second
        } else {
            valid.minWithOrNull(
                compareBy({ it.second }, { it.first })
            )?.second
        }
    }

    fun maxVideoSizeForChoice(widthPx: Int, heightPx: Int, choice: Int): Pair<Int, Int> {
        val (screenW, screenH) = maxVideoSizePx(widthPx, heightPx)
        val h = sanitizeResolutionChoice(choice)
        return if (h <= 0 || h >= screenH) {
            screenW to screenH
        } else {
            // Dibulatkan ke atas: 480p lebarnya 854, cap 853
            // hasil truncasi membuang track 480p itu sendiri
            // dari pilihan selector.
            ((h * 16 + 8) / 9).coerceAtMost(screenW) to h
        }
    }

    /**
     * Resolusi yang ditawarkan menu: kualitas nominal track
     * adaptif yang benar-benar ada (bukan tinggi pikselnya:
     * 1280x536 ditawarkan sebagai 720p, bukan 536p) plus
     * kualitas sumber dub yang sama dengan sumber sekarang
     * (pindah resolusi tidak boleh diam-diam mengganti dub,
     * syarat pemilik 17:16). Urut besar ke kecil.
     */
    fun resolutionChoices(
        sources: List<PlaySource>,
        currentIndex: Int,
        trackSizes: List<Pair<Int, Int>>
    ): List<Int> {
        val current = sources.getOrNull(currentIndex)
        val dub = current?.let { normalizeDubLabel(it.label) }
        val fromSources = sources
            .filter { dub == null || normalizeDubLabel(it.label) == dub }
            .map { it.quality }
        val fromTracks = trackSizes.map {
            nominalQuality(it.first, it.second)
        }
        return (fromSources + fromTracks)
            .filter { it in MIN_RES..MAX_RES }
            .distinct()
            .sortedDescending()
    }

    /**
     * Sumber dub sama pada resolusi pilihan: format terbukti
     * jalan dulu (DASH/HLS sebelum mp4), codec mampu perangkat
     * dulu. Null = resolusi itu tidak ada di dub yang sama;
     * jangan pindah dub diam-diam.
     */
    fun pickSourceForResolution(
        sources: List<PlaySource>,
        currentIndex: Int,
        choice: Int,
        hevcSupported: Boolean = true
    ): PlaySource? {
        val current = sources.getOrNull(currentIndex)
        return when {
            current == null -> null
            choice <= 0 -> current
            else ->
                sources.filter {
                    normalizeDubLabel(it.label) ==
                        normalizeDubLabel(current.label) &&
                        it.quality == choice
                }
                    .minWithOrNull(
                        compareBy<PlaySource> { codecRank(it, hevcSupported) }
                            .thenBy { formatRank(it) }
                    )
        }
    }

    /**
     * Sumber otomatis (riwayat/preload/episode berikut/direct
     * play) menghormati pilihan resolusi tersimpan: di dalam
     * kelompok dub teratas yang sama, kualitas tertinggi yang
     * tidak melebihi pilihan; semua di atas pilihan = yang
     * terkecil. Otomatis = sumber teratas apa adanya.
     * Klik manual di detail tidak lewat sini.
     */
    fun preferredAutoSource(sources: List<PlaySource>, choice: Int): PlaySource? {
        val first = sources.firstOrNull()
        val cap = sanitizeResolutionChoice(choice)
        return when {
            first == null -> null
            cap <= 0 || first.quality in 1..cap -> first
            else -> {
                val dub = normalizeDubLabel(first.label)
                val sameDub = sources.filter {
                    normalizeDubLabel(it.label) == dub && it.quality > 0
                }
                sameDub.filter { it.quality <= cap }
                    .maxByOrNull { it.quality }
                    ?: sameDub.minByOrNull { it.quality }
                    ?: first
            }
        }
    }

    /**
     * Pilihan subtitle pengguna dipertahankan antar-sumber
     * (fallback error), episode berikut (auto-next), dan
     * film host: Mati tetap mati, bahasa sama dipilih lagi,
     * sisanya subtitle Indonesia, bukan bahasa lain.
     */
    fun pickCaptionIndex(
        captions: List<Caption>, prefLang: String, off: Boolean,
    ): Int {
        val pref = captions.indexOfFirst {
            prefLang.isNotEmpty() &&
                it.lang.equals(prefLang, ignoreCase = true)
        }
        // Tanpa pilihan manual yang cocok, yang muncul
        // Indonesia (pemilik 2026-12-31), bukan bahasa
        // lain yang kebetulan pertama di daftar mentah.
        val indo = captions.indexOfFirst {
            isIndonesianCaption(it.lang)
        }
        return when {
            captions.isEmpty() || off -> -1
            pref >= 0 -> pref
            indo >= 0 -> indo
            else -> 0
        }
    }

    /**
     * Indeks anak kolom menu subtitle untuk fokus awal:
     * anak 0 judul, anak 1 pilihan Mati, anak 2+ bahasa.
     * Dulu captionIndex 0 memfokuskan Mati (geser satu).
     */
    fun subtitleFocusChild(captionIndex: Int): Int =
        if (captionIndex < 0) 1 else captionIndex + 2

    /** Pilihan menu subtitle: Mati di atas, lalu bahasa tersedia. */
    fun subtitleChoices(captions: List<Caption>): List<String> {
        val labels = captions.map { it.lang.ifBlank { "Subtitle" } }
        val totals = labels.groupingBy { it }.eachCount()
        val seen = HashMap<String, Int>()
        return listOf("Mati") + labels.map { label ->
            if ((totals[label] ?: 0) <= 1) label
            else {
                val n = (seen[label] ?: 0) + 1
                seen[label] = n
                "$label ($n)"
            }
        }
    }

    /**
     * Penonton yang keluar player manual tidak diseret balik
     * oleh anchor/film baru host; banner gabung nonton di
     * katalog menawarkan masuk lagi, stop tetap diikuti
     * supaya banner hilang saat host berhenti.
     */
    /**
     * Keadaan putar yang disiarkan host = niat putar
     * (playWhenReady), bukan isPlaying: anchor 5 detik saat
     * host buffering dulu menyiarkan playing=false dan
     * mem-pause seluruh penonton, membatalkan perbaikan
     * onPlayWhenReadyChanged.
     */
    fun syncPlaying(playWhenReady: Boolean): Boolean = playWhenReady

    fun shouldApplySync(action: String, followingRoom: Boolean): Boolean =
        followingRoom || action == "stop"

    /**
     * Label banner gabung nonton di katalog, atau null bila
     * banner sembunyi: tidak ada film room, pengguna host
     * sendiri, atau film dewasa saat Mode Dewasa mati (judul
     * dewasa tidak bocor ke katalog biasa). Penonton yang
     * keluar player ke katalog tetap melihat jalan masuk
     * lagi selama host masih memutar.
     */
    @Suppress("LongParameterList")
    fun roomBannerLabel(
        title: String,
        hasUrl: Boolean,
        isHost: Boolean,
        metaAdult: Boolean,
        adultMode: Boolean,
        playing: Boolean = true
    ): String? = when {
        !hasUrl || isHost -> null
        metaAdult && !adultMode -> null
        // Host pause: banner jujur dijeda, bukan mengklaim
        // sedang diputar (audit tampilan 0.1.60).
        !playing ->
            "⏸ Dijeda: ${title.trim().ifEmpty { "Film room" }}"
        else -> "▶ Sedang diputar: ${title.trim().ifEmpty { "Film room" }}"
    }

    /**
     * State server sesudah rejoin tidak diterapkan ke host yang
     * filmnya masih jalan: posisi server basi memundurkan
     * tontonan satu room. Penonton / player kosong tetap ikut.
     */
    fun shouldApplyRejoinState(isHost: Boolean, hasPlayer: Boolean): Boolean =
        !(isHost && hasPlayer)

    /** Percobaan sambung ulang gagal sebelum joined: jadwalkan lagi. */
    fun shouldScheduleRejoinOnError(
        everJoined: Boolean, manualLeave: Boolean, joined: Boolean,
    ): Boolean = everJoined && !manualLeave && !joined

    /** Offset jam server dari pong: serverTime di tengah RTT. */
    fun serverOffsetMs(serverTimeMs: Long, t0Ms: Long, nowMs: Long): Long =
        serverTimeMs - (t0Ms + nowMs) / 2

    /**
     * Ekstrapolasi posisi state memakai jam server (now+offset),
     * bukan jam dinding perangkat: jam STB maju 10 detik dulu
     * membuat penonton seek +10 detik di tiap anchor. Berbatas
     * 15 detik sama website (anchor basi tidak disamarkan).
     */
    fun syncDriftSec(serverTimeMs: Long, nowMs: Long, offsetMs: Long): Double {
        val drift = (nowMs + offsetMs - serverTimeMs) / 1000.0
        return if (drift in 0.0..15.0) drift else 0.0
    }

    /**
     * Film selesai lalu aplikasi ke latar: host kembali ke
     * player langsung pindah episode berikut tanpa hitung
     * mundur/konfirmasi; penonton menunggu sync host.
     */
    fun shouldResumeEndedNext(ended: Boolean, isHost: Boolean, hasNext: Boolean): Boolean =
        ended && isHost && hasNext

    /** Lebar modal konfirmasi: penuh di HP, dibatasi di TV. */
    fun modalWidthDp(screenWidthDp: Int): Int =
        minOf(560, (screenWidthDp - 48).coerceAtLeast(200))

    /**
     * Tinggi modal subtitle: cukup untuk pilihan yang ada,
     * dibatasi layar. Dulu minOf(WRAP_CONTENT=-2, batas) selalu
     * -2 sehingga modal caption banyak meluber keluar layar
     * dan pilihan bawah tidak terjangkau D-pad.
     */
    const val SUBTITLE_DIALOG_BASE_DP = 96
    const val SUBTITLE_CHOICE_DP = 56
    const val DIALOG_SCREEN_MARGIN_DP = 64
    const val DIALOG_MIN_HEIGHT_DP = 200
    const val CHAT_NAME_MAX = 32
    const val CHAT_TEXT_MAX = 500
    const val MAX_SYNC_POSITION_SEC = 86_400.0

    fun subtitleDialogHeightDp(choiceCount: Int, screenHeightDp: Int): Int {
        val wanted = SUBTITLE_DIALOG_BASE_DP +
            choiceCount.coerceAtLeast(1) * SUBTITLE_CHOICE_DP
        val cap = (screenHeightDp - DIALOG_SCREEN_MARGIN_DP)
            .coerceAtLeast(DIALOG_MIN_HEIGHT_DP)
        return minOf(wanted, cap)
    }

    /**
     * Teks chat dari server dibatasi sebelum tampil: pesan
     * raksasa (host/anggota nakal) dulu membengkakkan render
     * chat + danmaku di STB. Nama maks 32, isi maks 500 sama
     * batas kirim klien sendiri.
     */
    fun capChatLine(name: String, text: String, system: Boolean): String {
        val body = takeCodePoints(text.trim(), CHAT_TEXT_MAX)
        return if (system) {
            body
        } else {
            "${takeCodePoints(name.trim(), CHAT_NAME_MAX)}: $body"
        }
    }

    /** Posisi sync host di-clamp: negatif/raksasa tidak di-seek. */
    fun clampSyncPositionSec(positionSec: Double): Double =
        if (positionSec.isNaN()) 0.0 else positionSec.coerceIn(0.0, MAX_SYNC_POSITION_SEC)

    // ---- Log aplikasi ke server (whitelist ketat) ----
    // Semua log (start/join/katalog/search/detail/sumber/
    // play/error/crash) diantre dan dikirim batch ke server
    // ber-token room. Nilai bebas tidak pernah lolos: jenis/
    // status/sebab/ext/provider hanya enum dikenal, sisanya
    // angka ter-clamp. Judul, kata cari, nama, kode room,
    // pesan error mentah, URL, token, signCookie, kunci,
    // dan host sumber tidak punya field untuk ikut.
    const val CLIENT_LOG_MAX_QUEUE = 200
    const val CLIENT_LOG_BATCH = 20
    const val CLIENT_LOG_MAX_BATCHES = 5
    const val CLIENT_LOG_FLUSH_MS = 15_000L
    const val CLIENT_LOG_MAX_FAILURES = 3
    const val CLIENT_LOG_BUFFERING_THROTTLE_MS = 30_000L
    private const val CLIENT_LOG_MAX_JUMLAH = 100_000
    private const val CLIENT_LOG_MAX_EPISODE = 10_000
    private const val CLIENT_LOG_MAX_KODE = 999_999
    private const val CLIENT_LOG_VERSION_MAX = 12
    private const val CLIENT_LOG_SEBAB_MAX = 40
    private const val CLIENT_LOG_MAX_DUB = 999
    private const val CLIENT_LOG_MAX_DUB_DIAG = 99
    private const val HTTP_UNAUTHORIZED = 401
    private const val HTTP_FORBIDDEN = 403

    private val clientLogJenis = setOf(
        "start", "join", "katalog", "search", "detail",
        "sumber", "play", "error", "crash"
    )
    private val clientLogStatus = setOf(
        "", "mulai", "ok", "kosong", "gagal", "sebagian",
        "siap", "buffering", "selesai", "putus", "keluar"
    )
    private val clientLogSebab = setOf(
        "", "jaringan", "roomgate", "gateway", "player",
        "decoder", "format", "cache", "host", "penonton",
        "tv", "hp", "dub-id", "sub-id", "original", "lain",
        "join", "katalog", "search", "detail", "sumber",
        "play", "exception"
    )
    private val clientLogExt =
        setOf("", "mpd", "m3u8", "mp4", "mkv", "webm", "ts")
    private val clientLogProvider =
        setOf("", "MVB", "XVD", "NX", "PNH", "R34", "CSM")
    private val clientLogKelasRegex =
        Regex("[A-Za-z][A-Za-z0-9]{0,39}(Exception|Error)")
    private val clientLogSumberKosongRegex = Regex(
        "dub-\\d{1,3}-var-\\d{1,3}" +
            "(-pi\\d-rs\\d-dt\\d-h5\\d)?"
    )

    /**
     * Kejadian log bersih dari bahan mentah; jenis asing
     * dibuang (null), nilai enum asing dikosongkan, angka
     * di-clamp. Provider id dikenal diubah jadi inisial,
     * id/host asing tidak pernah terkirim apa adanya.
     */
    fun clientLogEvent(raw: ClientLogEvent): ClientLogEvent? {
        val providerBersih = when {
            raw.provider in clientLogProvider -> raw.provider
            isKnownProvider(normalizeProvider(raw.provider)) ->
                providerLogInitial(raw.provider)
            else -> ""
        }
        val sebabBersih = when {
            raw.sebab in clientLogSebab -> raw.sebab
            clientLogKelasRegex.matches(raw.sebab) -> raw.sebab
            clientLogSumberKosongRegex.matches(raw.sebab) ->
                raw.sebab
            else -> ""
        }
        val bersih = ClientLogEvent(
            t = raw.t.coerceAtLeast(0L),
            jenis = raw.jenis,
            status = if (raw.status in clientLogStatus) {
                raw.status
            } else {
                ""
            },
            provider = providerBersih,
            jumlah = raw.jumlah.coerceIn(0, CLIENT_LOG_MAX_JUMLAH),
            se = raw.se.coerceIn(0, CLIENT_LOG_MAX_EPISODE),
            ep = raw.ep.coerceIn(0, CLIENT_LOG_MAX_EPISODE),
            kualitas = raw.kualitas.coerceIn(0, MAX_RES),
            ext = raw.ext.lowercase()
                .takeIf { it in clientLogExt } ?: "",
            kode = raw.kode.coerceIn(
                -CLIENT_LOG_MAX_KODE, CLIENT_LOG_MAX_KODE
            ),
            sebab = sebabBersih.take(CLIENT_LOG_SEBAB_MAX)
        )
        return bersih.takeIf { it.jenis in clientLogJenis }
    }

    /** Sebab dari exception: nama kelas sederhana saja. */
    fun clientLogSebabKelas(t: Throwable?): String {
        val nama = t?.javaClass?.simpleName.orEmpty()
        return if (clientLogKelasRegex.matches(nama)) {
            nama
        } else {
            "exception"
        }
    }

    /**
     * Sebab sumber kosong: hanya jumlah dub gabungan dan
     * kandidat varian fallback yang dicoba (angka
     * ter-clamp), tanpa judul/URL/token. Membedakan
     * "dub ada tapi semua kosong" dari "varian tidak
     * ketemu sama sekali" di log server.
     */
    fun clientLogSumberKosongSebab(jumlahDub: Int, jumlahVarian: Int): String = "dub-" +
        "${jumlahDub.coerceIn(0, CLIENT_LOG_MAX_DUB)}" +
        "-var-${jumlahVarian.coerceIn(0, MAX_VARIANT_FALLBACK)}"

    /**
     * Sebab sumber kosong + hitungan stream mentah per
     * tahap jalur perangkat (play-info/resource/detector/
     * H5, 9 = 9 atau lebih): membedakan upstream memang
     * kosong semua tahap dari stream ada tapi tersaring
     * episode/format. Angka saja, maks 30 char selaras
     * whitelist sebab server.
     */
    fun clientLogSumberKosongDiag(jumlahDub: Int, jumlahVarian: Int, diag: SourceDiag): String =
        clientLogSumberKosongSebab(
            jumlahDub.coerceIn(0, CLIENT_LOG_MAX_DUB_DIAG),
            jumlahVarian
        ) + "-pi${diag.playInfo.coerceIn(0, 9)}" +
            "-rs${diag.resource.coerceIn(0, 9)}" +
            "-dt${diag.detector.coerceIn(0, 9)}" +
            "-h5${diag.h5.coerceIn(0, 9)}"

    /** Kategori dub sumber tanpa label mentah upstream. */
    fun clientLogDubSebab(label: String): String =
        when (dubRank(label)) {
            0 -> "dub-id"
            1 -> "sub-id"
            2 -> "original"
            else -> "lain"
        }

    /** Antre log dibatasi; kejadian tertua dibuang dulu. */
    fun trimClientLogQueue(
        events: List<ClientLogEvent>
    ): List<ClientLogEvent> =
        events.takeLast(CLIENT_LOG_MAX_QUEUE)

    /** Batch dikirim bila penuh atau sudah menunggu cukup. */
    fun shouldFlushClientLog(
        count: Int,
        lastFlushMs: Long,
        nowMs: Long
    ): Boolean = count >= CLIENT_LOG_BATCH ||
        (count > 0 && nowMs - lastFlushMs >= CLIENT_LOG_FLUSH_MS)

    /**
     * Nasib batch yang gagal kirim: 401/403 ditahan (token
     * basi, tunggu joined/token baru, jatah gagal tidak
     * habis), gagal lain diulang terbatas lalu dibuang
     * supaya payload ditolak server tidak menyumbat antre.
     */
    fun clientLogFailureAction(status: Int, failures: Int): String =
        when {
            status == HTTP_UNAUTHORIZED ||
                status == HTTP_FORBIDDEN -> "tahan"
            failures >= CLIENT_LOG_MAX_FAILURES -> "buang"
            else -> "ulang"
        }

    /** Versi aplikasi untuk payload: digit dan titik saja. */
    fun sanitizeClientLogVersion(raw: String?): String {
        val v = raw?.trim().orEmpty()
        val ok = v.length in 1..CLIENT_LOG_VERSION_MAX &&
            v.all { it.isDigit() || it == '.' }
        return if (ok) v else ""
    }

    /** Buffering player tidak membanjiri antre log. */
    fun clientLogBufferingAllowed(lastMs: Long, nowMs: Long): Boolean =
        nowMs - lastMs >= CLIENT_LOG_BUFFERING_THROTTLE_MS

    /**
     * Crash disimpan ringkas di prefs (kelas|baris|waktu,
     * tanpa pesan/stack mentah) lalu dikirim start berikut
     * sesudah gabung room; proses yang mau mati tidak
     * diandalkan mengirim jaringan.
     */
    fun encodeCrashLog(kelas: String, baris: Int, t: Long): String {
        val bersih = if (clientLogKelasRegex.matches(kelas)) {
            kelas
        } else {
            "exception"
        }
        return "$bersih|${baris.coerceIn(0, CLIENT_LOG_MAX_KODE)}|" +
            t.coerceAtLeast(0L)
    }

    fun decodeCrashLog(raw: String?): ClientLogEvent? {
        val parts = raw?.split("|").orEmpty()
        val baris = parts.getOrNull(1)?.toIntOrNull()
        val t = parts.getOrNull(2)?.toLongOrNull()
        return if (parts.size == 3 && baris != null && t != null) {
            clientLogEvent(
                ClientLogEvent(
                    t = t,
                    jenis = "crash",
                    status = "gagal",
                    kode = baris,
                    sebab = parts[0]
                )
            )
        } else {
            null
        }
    }

    fun backAction(screenKind: String, sheetOpen: Boolean): String = when {
        // Panel chat terbuka di layar mana pun: Back menutup
        // panel dulu, bukan keluar aplikasi dari katalog.
        sheetOpen -> "close-sheet"
        screenKind == "player" -> "exit-player"
        screenKind in setOf("detail", "search", "history", "settings") ->
            "catalog"
        else -> "exit-app"
    }

    /**
     * Episode absolut chunk dari label resource, paritas
     * absoluteEpisodeOf website (search-rank): Dunia
     * Terbalik S16 E1 label resource-nya ep absolut 1501,
     * play-info ep UI 1 kosong. Label pasangan
     * (episode, season) mentah item resource; kode normal
     * se*100+ep (1601 = S16E1) bukan absolut. Hanya label
     * season tujuan, absolut > ep UI, selisih kelipatan
     * 100 (awal chunk), terkecil menang. 0 = tidak ada.
     */
    fun absoluteEpisodeOf(
        labels: List<Pair<String?, String?>>, se: Int, ep: Int
    ): Int {
        if (labels.isEmpty() || se <= 0 || ep <= 0) return 0
        return labels.mapNotNull { (rawEp, rawSe) ->
            val (abs, codeSeason) = absoluteCandidate(rawEp, se)
            val label = rawSe?.trim()?.toIntOrNull() ?: 0
            val itemSeason = if (label != 0) label else codeSeason
            abs.takeIf {
                itemSeason == se && it > ep && it <= MAX_ABS_EP &&
                    (it - ep) % EP_CODE_BASE == 0
            }
        }.minOrNull() ?: 0
    }

    /** Pasangan (ep absolut, season kode) satu label. */
    private fun absoluteCandidate(
        rawEp: String?, se: Int
    ): Pair<Int, Int> {
        val text = rawEp?.trim().orEmpty()
        val m = Regex(
            "^s(\\d+)[\\s._-]*e(\\d+)$", RegexOption.IGNORE_CASE
        ).find(text)
        val code = text.toIntOrNull() ?: 0
        val bigBase = EP_CODE_BASE * EP_CODE_BASE
        return when {
            m != null ->
                (m.groupValues[2].toIntOrNull() ?: 0) to
                    (m.groupValues[1].toIntOrNull() ?: 0)
            code > se * bigBase && code < (se + 1) * bigBase ->
                (code - se * bigBase) to se
            code > se * EP_CODE_BASE &&
                code <= se * EP_CODE_BASE + EP_CODE_BASE - 1 ->
                (code - se * EP_CODE_BASE) to se
            else -> code to 0
        }
    }

    /**
     * Jalur TV server (website 0.20.277) dicari bila ada
     * petunjuk ep absolut chunk dan belum ada sumber yang
     * terbukti jalan: DASH/HLS perangkat atau sumber
     * proksi server. Mp4 resource perangkat saja tidak
     * cukup (terikat IP, penonton lain tidak bisa ikut;
     * resources TV terputar proksi server).
     */
    fun needsTvServerFallback(
        sources: List<PlaySource>, ep: Int, absEp: Int
    ): Boolean =
        absEp > ep && ep > 0 && sources.none {
            it.origin == "server" ||
                it.ext.lowercase() == "mpd" ||
                it.ext.lowercase() == "m3u8"
        }

    /**
     * Ep absolut buat jalur TV server yang jalan paralel
     * sejak awal (0.1.75): turunan penanda chunk judul
     * ([chunkAbsoluteEpisodeOf]) sudah diketahui sebelum
     * jalur perangkat/server mulai, jadi tahap TV-BFF
     * tidak perlu antre sesudah retry sumber kosong
     * (series chunk banyak episode terasa lama). Hanya
     * turunan sah > ep UI; 0 = judul non-chunk, perilaku
     * lama persis (petunjuk label resource belakangan
     * tetap memicu [needsTvServerFallback] di akhir).
     */
    fun earlyTvAbsEp(derivedAbsEp: Int, ep: Int): Int =
        if (ep > 0 && derivedAbsEp > ep) derivedAbsEp else 0

    /**
     * Ep absolut buat fallback TV akhir: 0 (tidak jalan)
     * bila jalur TV awal sudah jalan, supaya TV tidak
     * dobel; turunan 0 + petunjuk label belakangan tetap
     * diteruskan apa adanya seperti perilaku lama.
     */
    fun finalTvAbsEp(absEp: Int, earlyTvRan: Boolean): Int =
        if (earlyTvRan) 0 else absEp

    /**
     * Ep absolut chunk diturunkan dari penanda season
     * judul/tag dub, cadangan bila label resource kosong
     * sehingga [absoluteEpisodeOf] tidak terbentuk
     * (Dunia Terbalik 2027-01-02: resource isVip kosong,
     * fallback TV tidak pernah jalan). Hanya chunk
     * mulai >S1 yang mencakup season tujuan: sinetron
     * panjang 100 ep/season, S16 E1 = 1501 sama label
     * resource terbukti. Rentang mulai S1 tidak ditebak.
     * Tebakan salah aman: server memvalidasi item se/ep
     * persis dan gerbang [needsTvServerFallback] hanya
     * jalan bila belum ada sumber terbukti. 0 = tidak ada.
     */
    fun chunkAbsoluteEpisodeOf(
        title: String,
        dubs: List<Dub>,
        se: Int,
        ep: Int,
    ): Int {
        val markers = listOfNotNull(seasonMarker(title)) +
            dubs.filter { it.seasonFrom > 0 }
                .map { it.seasonFrom..it.seasonTo }
        val chunk = se > 1 && ep > 0 && markers.any {
            it.first > 1 && se in it
        }
        val abs = (se - 1) * EP_CODE_BASE + ep
        return if (chunk && abs > ep && abs <= MAX_ABS_EP) {
            abs
        } else {
            0
        }
    }

    /**
     * Identitas normal play-info dicoba bila identitas
     * minimal kosong/gagal ATAU semua stream-nya
     * vipLocked (pratinjau tersaring habis): berhenti
     * hanya karena stream ada membuang peluang identitas
     * normal terbukti. Satu stream bebas mempertahankan
     * identitas minimal yang terbukti membuka judul
     * terkunci penuh di perangkat pemilik.
     */
    fun needsNormalIdentityFallback(
        vipLocked: List<Boolean>,
    ): Boolean =
        vipLocked.isEmpty() || vipLocked.all { it }

    /**
     * Caption dummy upstream (klien terminal upstream, website
     * 0.20.289): berkas <=50 byte bukan subtitle
     * sungguhan dan tidak boleh menempati pilihan
     * Indonesia. Tanpa field ukuran = bukan dummy;
     * ukuran 0/negatif juga bukan dummy.
     */
    fun captionDummy(size: Long?, fileSize: Long? = null, captionSize: Long? = null): Boolean {
        val bytes = size ?: fileSize ?: captionSize ?: return false
        return bytes in 1..CAPTION_DUMMY_MAX_BYTES
    }

    /**
     * URL klip placeholder/iklan yang tidak boleh tampil
     * sebagai sumber. Klip notice dikenali sempit
     * (klien terminal upstream, website 0.20.289): path /notice.mp4
     * + hash klip dikenal, bukan substring "notice"
     * luas yang membuang judul sah seperti Red Notice.
     */
    fun isBlockedSourceUrl(url: String, cdnBlock: String): Boolean {
        val u = url.lowercase()
        val blocked = listOf("placeholder", "deprecation", "anti_piracy", "antipiracy", "/ad/")
        return blocked.any { u.contains(it) } ||
            (cdnBlock.isNotEmpty() && u.contains(cdnBlock)) ||
            Regex("/notice\\.mp4(\\?|$)").containsMatchIn(u) ||
            u.contains("b164fbfb4347792950bdfbfb563d39d9")
    }

    /** Kandidat pemulihan cocok id + se/ep yang diminta. */
    private fun candidateMatches(c: ResourceCandidate, want: ResourceWant): Boolean {
        val url = c.url.trim()
        val https = url.startsWith("https://", ignoreCase = true)
        val urlOk = https && !isBlockedSourceUrl(url, want.cdnBlock)
        val idOk = want.id.isEmpty() || c.id.isEmpty() || c.id == want.id
        val seOk = c.se == null || c.se == want.se || (want.altSe > 0 && c.se == want.altSe)
        val epOk = c.ep == null || c.ep == want.ep || (want.altEp > 0 && c.ep == want.altEp)
        return urlOk && idOk && seOk && epOk
    }

    /**
     * Pemulihan resource-position/v2 (klien terminal upstream,
     * website 0.20.289): resource/v2 kadang memberi
     * klip placeholder, bukan file asli. Kandidat hanya
     * diterima bila https, bukan placeholder lagi, dan
     * resourceId + se/ep (bila ada) persis sama dengan
     * yang diminta; label season/episode alternatif
     * chunk (relatif/absolut) diterima dua arah sama
     * pencocokan episode resource. Kualitas/signCookie
     * kandidat kosong mewarisi item asal.
     */
    fun resourcePositionRecovered(
        candidates: List<ResourceCandidate>,
        want: ResourceWant
    ): RecoveredResource? {
        val c = candidates.firstOrNull { candidateMatches(it, want) } ?: return null
        val quality = if (c.quality > 0) c.quality else want.quality
        return RecoveredResource(c.url.trim(), quality, c.signCookie.ifEmpty { want.signCookie })
    }
}
