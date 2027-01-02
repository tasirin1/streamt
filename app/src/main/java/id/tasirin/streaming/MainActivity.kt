package id.tasirin.streaming

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.LazyHeaders
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Tasirin Streaming native (bukan WebView): katalog, detail, player,
 * room, dan chat dari server website pemilik. HP sentuh + STB/TV
 * D-pad satu APK, Android 6 ke atas.
 */
@androidx.media3.common.util.UnstableApi
class MainActivity : AppCompatActivity(), Api.RoomListener {

    private val api = Api()

    private val mobile = MobileResolver(
        api.http,
        accountTokenProvider = { adult, refresh ->
            api.accountToken(adult, refresh)
        }
    )
    private val io = Executors.newCachedThreadPool()

    // Kandidat varian judul sama per judul (detail gabungan
    // + fallback sumber kosong memakai pencarian yang sama,
    // pindah episode tidak mencari ulang 6 jalur). Hanya
    // hasil pencarian, bukan sumber/token; dibatasi supaya
    // sesi panjang tidak membengkak.
    private val variantCache = HashMap<String, List<CatalogItem>>()

    // Jumlah kandidat varian fallback terakhir dicoba,
    // untuk sebab log sumber kosong (angka saja).
    @Volatile
    private var lastVariantCount = 0

    // Hitungan stream mentah per tahap jalur perangkat
    // pencarian sumber terakhir, untuk sebab log sumber
    // kosong (angka saja, tanpa judul/URL/token).
    @Volatile
    private var lastSourceDiag = SourceDiag()
    private val diagLock = Any()
    private val main = Handler(Looper.getMainLooper())

    // Activity sudah dihancurkan (keluar aplikasi): tugas
    // async yang selesai sesudahnya tidak boleh menyentuh
    // UI/dialog/player lagi, dan submit baru ke executor
    // yang sudah shutdown tidak boleh melempar
    // RejectedExecutionException tak tertangkap di thread
    // io (dialog "telah berhenti" di STB sesudah keluar).
    @Volatile
    private var destroyed = false

    private fun postUi(action: () -> Unit) {
        if (!Logic.shouldRunAsync(destroyed)) return
        main.post { if (!destroyed) action() }
    }

    private fun postUiDelayed(action: () -> Unit, delayMs: Long) {
        if (!Logic.shouldRunAsync(destroyed)) return
        main.postDelayed({ if (!destroyed) action() }, delayMs)
    }

    private fun postUiDelayed(runnable: Runnable, delayMs: Long) {
        if (!Logic.shouldRunAsync(destroyed)) return
        main.postDelayed({ if (!destroyed) runnable.run() }, delayMs)
    }

    private fun runIo(task: () -> Unit) {
        if (destroyed) return
        try {
            io.execute {
                // Jaring pengaman terakhir: exception async
                // yang tidak tertangkap pemanggil (mis. fetch
                // sumber non-RoomGate) tidak membunuh proses.
                try {
                    task()
                } catch (e: Exception) {
                    // Pemanggil yang peduli sudah menangani
                    // errornya sendiri di dalam task.
                    clogError(Logic.clientLogSebabKelas(e))
                }
            }
        } catch (_: RejectedExecutionException) {
            // Executor sudah shutdown saat keluar aplikasi.
        }
    }

    /**
     * Log aplikasi batch ke server (whitelist enum/angka
     * saja, lihat Logic.clientLogEvent): tanpa judul, kata
     * cari, nama, kode room, URL, token, signCookie,
     * kunci, dan host sumber. Antre di Api, gagal senyap,
     * tidak pernah mengganggu putar/UI.
     */
    private fun clog(event: ClientLogEvent) = api.clientLog(event)

    private fun clog(jenis: String, status: String) =
        clog(ClientLogEvent(0, jenis, status = status))

    private fun clogStart() = clog(
        ClientLogEvent(
            0, "start", status = "ok",
            kode = android.os.Build.VERSION.SDK_INT,
            sebab = if (isTv) "tv" else "hp"
        )
    )

    private fun clogError(sebab: String, kode: Int = 0) = clog(
        ClientLogEvent(
            0, "error", status = "gagal", kode = kode, sebab = sebab
        )
    )

    /** Hasil katalog/search: status dari gerbang/error/jumlah. */
    private fun clogHasil(
        jenis: String,
        roomGate: Boolean,
        hadError: Boolean,
        jumlah: Int
    ) {
        val status = when {
            roomGate -> "gagal"
            jumlah == 0 && hadError -> "gagal"
            jumlah == 0 -> "kosong"
            hadError -> "sebagian"
            else -> "ok"
        }
        clog(
            ClientLogEvent(
                0, jenis, status = status, jumlah = jumlah,
                sebab = if (roomGate) "roomgate" else ""
            )
        )
    }

    private fun clogDetail(
        status: String,
        provider: String,
        jumlah: Int = 0,
        sebab: String = ""
    ) = clog(
        ClientLogEvent(
            0, "detail", status = status, provider = provider,
            jumlah = jumlah, sebab = sebab
        )
    )

    private fun clogSumber(
        status: String,
        provider: String,
        ep: Episode,
        jumlah: Int = 0,
        sebab: String = ""
    ) = clog(
        ClientLogEvent(
            0, "sumber", status = status, provider = provider,
            jumlah = jumlah, se = ep.se, ep = ep.ep, sebab = sebab
        )
    )

    /** Hasil sumber: kosong bersebab hitungan dub/varian. */
    private fun clogSumberHasil(detail: Api.Detail, ep: Episode, jumlah: Int) = clogSumber(
        if (jumlah == 0) "kosong" else "ok",
        detail.item.provider,
        ep,
        jumlah,
        sebab = if (jumlah == 0) {
            val diag = synchronized(diagLock) { lastSourceDiag }
            Logic.clientLogSumberKosongDiag(
                detail.dubs.size,
                lastVariantCount,
                diag
            )
        } else {
            ""
        }
    )

    /** Play mulai/gagal; label mentah jadi kategori dub saja. */
    private fun clogPlay(
        status: String,
        source: PlaySource,
        ep: Episode,
        sebab: String = Logic.clientLogDubSebab(source.label)
    ) = clog(
        ClientLogEvent(
            0, "play", status = status, provider = source.provider,
            se = ep.se, ep = ep.ep, kualitas = source.quality,
            ext = source.ext, sebab = sebab
        )
    )

    /** Versi payload log + penangkap crash ringkas ke prefs. */
    private fun installCrashLog() {
        api.appVersion = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
                .versionName.orEmpty()
        }.getOrDefault("")
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        Logic.decodeCrashLog(prefs.getString("crashLog", null))
            ?.let { api.clientLog(it) }
        prefs.edit().remove("crashLog").apply()
        val handlerBawaan =
            Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val frame = e.stackTrace.firstOrNull {
                    it.className.startsWith("id.tasirin.streaming")
                } ?: e.stackTrace.firstOrNull()
                applicationContext
                    .getSharedPreferences("tasirin", MODE_PRIVATE)
                    .edit()
                    .putString(
                        "crashLog",
                        Logic.encodeCrashLog(
                            Logic.clientLogSebabKelas(e),
                            frame?.lineNumber ?: 0,
                            System.currentTimeMillis()
                        )
                    )
                    // commit, bukan apply: proses mau mati.
                    .commit()
            }
            handlerBawaan?.uncaughtException(thread, e)
        }
    }

    private fun <T> submitIo(task: () -> T): Future<T> {
        val future = FutureTask(task)
        if (destroyed) {
            future.cancel(false)
            return future
        }
        try {
            io.execute(future)
        } catch (_: RejectedExecutionException) {
            future.cancel(false)
        }
        return future
    }

    /** Deteksi perangkat TV/STB (leanback atau tanpa sentuh). */
    private val detectedTv: Boolean by lazy {
        val uiMode = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        uiMode.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            !packageManager.hasSystemFeature("android.hardware.touchscreen")
    }

    // Pilihan tampilan manual Pengaturan: auto/hp/tv tersimpan.
    // Mode TV navigasi rel samping kiri (bar bawah tidak bisa
    // dijangkau D-pad STB, usul pemilik 2026-12-30); mode HP
    // bar bawah seperti website.
    private var navPref = "auto"
    private val isTv: Boolean
        get() = Logic.tvMode(navPref, detectedTv)

    /**
     * Decoder HEVC perangkat keras ada? STB/HP lama yang hanya
     * punya decoder HEVC perangkat lunak (OMX.google/c2.android)
     * patah di 1080p: sumber H.264 didahulukan di urutan.
     * Gagal deteksi = anggap mampu, jalur terbukti tidak berubah.
     */
    private val hevcSupported: Boolean by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any {
                info ->
                !info.isEncoder &&
                    !info.name.startsWith("OMX.google", ignoreCase = true) &&
                    !info.name.startsWith("c2.android", ignoreCase = true) &&
                    info.supportedTypes.any {
                        it.equals(MimeTypes.VIDEO_H265, ignoreCase = true)
                    }
            }
        }.getOrDefault(true)
    }

    private lateinit var root: FrameLayout
    private var screen: View? = null

    // Keadaan room/katalog
    private var myName = ""
    private var roomCode = ""
    private var members: List<String> = emptyList()
    private val chatLines = ArrayList<String>()
    private var chatListView: LinearLayout? = null
    private var chatPanel: View? = null
    private var chatInputView: EditText? = null
    private var detailSkeletonProgress: ProgressBar? = null
    private var detailSkeletonRetry: Button? = null
    private var statusView: TextView? = null
    private var retryBtn: Button? = null
    private var catalogAdapter: CatalogAdapter? = null
    private var gridSpan = 4
    private var gridWidthDp = 0
    private var currentSection = ""
    private var catalogPage = 1
    private var catalogLoading = false
    private var catalogEnded = false
    private var screenKind = "join"
    private var manualLeave = false
    private var everJoined = false
    private var rejoinAttempts = 0
    // Episode putus saat ini: peringatan hanya sesudah ambang
    // Logic.shouldWarnDisconnect, sekali, pulih diam-diam.
    private var disconnectSinceMs = 0L
    private var disconnectWarned = false
    private var disconnectWarnRunnable: Runnable? = null
    private var pendingAfterRejoin: (() -> Unit)? = null
    private var rejoinScheduled = false
    private var catalogGeneration = 0
    private var screenInstance = 0
    private var cachedCatalogItems: List<CatalogItem> = emptyList()
    private var cachedCatalogPage = 1
    private var cachedCatalogEnded = false
    private var cachedCatalogSection = ""
    private var cachedCatalogAdult = false
    private var cachedCatalogScroll = 0
    private var cachedCatalogDay = ""
    private var cachedCatalogAt = 0L
    private var searchGeneration = 0
    private var detailOrigin = "catalog"
    private var lastSearchQuery = ""
    private var sourcesGeneration = 0
    private var detailGeneration = 0

    // Cache detail 5 menit: klik ulang poster yang sama
    // tampil seketika tanpa fetch ulang.
    private val detailCache =
        java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Api.Detail>>()
    private var membersView: TextView? = null
    private var settingsMembersView: TextView? = null
    private var anchorRunnable: Runnable? = null

    // Preload episode berikut: resolve+register+warm di latar
    // selagi episode sekarang diputar. Tamat host langsung
    // pindah tanpa konfirmasi/hitung mundur; penonton preload
    // mengikuti meta host dan pindah mengikuti sync host.
    // Kunci = identitas episode asal (Logic.preloadKey).
    private var preloadGeneration = 0
    private var preloadActiveKey = ""
    private var preloadFailedKey = ""
    private var preloadedNext: PreloadedNext? = null
    private var pendingPreloadedPlay: PreloadedNext? = null
    private var pendingEndedNext = false

    // Episode berikut yang sudah diantrekan ke playlist
    // ExoPlayer host (pre-buffer + transisi otomatis tanpa
    // prepare ulang). Posisi/durasi terakhir episode kini
    // dijaga tick: transisi otomatis yang bukan tamat asli
    // (ended palsu) dibatalkan, tidak loncat episode.
    private var queuedNext: PreloadedNext? = null
    private var lastPosSec = 0.0
    private var lastDurSec = 0.0

    // Posisi/durasi akhir episode lama dari discontinuity
    // AUTO_TRANSITION: bukti tamat transisi antrean, tidak
    // tertimpa posisi 0 episode baru oleh tick/handler.
    private var queuedEndedPosSec = -1.0
    private var queuedEndedDurSec = 0.0

    // Keadaan putar
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var nowTitle = ""
    private var nowDetailText = ""
    private var playerSideCol: View? = null
    private var danmakuLayer: FrameLayout? = null
    private val danmakuLaneFreeAt = LongArray(Logic.DANMAKU_LANES)
    private var danmakuOn = true
    private var volumePercent = 100

    // Pilihan resolusi player tersimpan: 0 = Otomatis.
    private var resolutionChoice = 0
    private var trackSelector: DefaultTrackSelector? = null

    // Ganti resolusi lokal tidak menyiarkan sync ke room.
    private var suppressSyncBroadcast = false
    private var loudness: android.media.audiofx.LoudnessEnhancer? = null
    // Mode Dewasa: tersimpan diingat, efektif hanya sesudah
    // konfirmasi umur sekali per sesi aplikasi.
    private var adultSaved = false
    private var adultSessionConfirmed = false
    private val adultMode: Boolean
        get() = Logic.adultEffective(adultSaved, adultSessionConfirmed)
    private var nowAdult = false
    private var playerChatSheet: View? = null
    private var playerDetailBox: View? = null
    private var playerMenuBox: View? = null

    // Panel episode samping kanan (D-pad kanan / ikon
    // episode): daftar episode judul yang diputar, pilih
    // langsung tanpa keluar player.
    private var playerEpisodeBox: View? = null
    private var playerEpisodeTitle: TextView? = null
    private var playerEpisodeMeta: TextView? = null
    private var playerEpisodeGroups: LinearLayout? = null
    private var playerEpisodeGroupScroll: HorizontalScrollView? = null
    private var playerEpisodeList: LinearLayout? = null
    private var playerEpisodeScroll: ScrollView? = null
    private var playerEpisodeStatus: TextView? = null
    private var playerEpisodeBtn: android.widget.ImageButton? = null
    private var playerChatBtn: android.widget.ImageButton? = null
    private var playerDetailBtn: android.widget.ImageButton? = null
    private var playerGearBtn: android.widget.ImageButton? = null
    private var playerFwdBtn: android.widget.ImageButton? = null

    // Detail panel episode penonton (nowDetail kosong saat
    // mengikuti host): diisi dari meta host, tidak menimpa
    // nowDetail sebelum episode benar-benar dipilih.
    private var episodePanelDetail: Api.Detail? = null
    private var episodePanelLoading = false
    private var nowQualityLabel = String()
    private var nowDetail: Api.Detail? = null
    private var nowEpisode: Episode? = null
    private var nowSources: List<PlaySource> = emptyList()
    private var nowSourceIndex = 0
    private var playerErrorFallbacks = 0

    // Rantai putar otomatis dari Riwayat: sumber teratas dicoba
    // berurutan (register/player gagal -> sumber berikut),
    // habis jatah -> detail pilihan manual. Dibersihkan saat
    // player READY, pindah layar katalog/riwayat/detail, film
    // host masuk, atau keluar room.
    private var autoPlayDetail: Api.Detail? = null
    private var autoPlayEpisode: Episode? = null
    private var autoPlayCaptions: List<Caption> = emptyList()
    private var autoPlayAttempts = 0
    private var nowResumeKey = ""
    private var pendingResumeKey = ""
    private var currentStreamUrl = ""

    // Identitas sync (id proksi absolut) bisa beda dari src
    // player lokal mp4 langsung; anchor dibandingkan ke ini.
    private var currentSyncUrl = ""
    private var remoteMeta: JSONObject? = null
    private var remoteTitle = ""
    private var viewerDirectTried = false
    private var currentCaptions: List<Caption> = emptyList()
    private var captionIndex = 0 // -1 = mati
    // Pilihan subtitle pengguna: dipertahankan antar-fallback/
    // auto-next/film host, tidak reset ke pertama tiap putar.
    private var captionOff = false
    private var captionPrefLang = ""
    private var activeDialog: android.app.Dialog? = null
    private var applyingRemote = false

    // Penonton keluar player manual: anchor/film baru host
    // tidak menyeret balik; banner gabung nonton di katalog
    // menawarkan masuk lagi selama host masih memutar.
    private var followingRoom = true

    // State film room terakhir dari sync/joined (anchor segar
    // tiap 5 detik), buat banner + gabung di posisi sync.
    private var roomPlayingState: JSONObject? = null
    private var roomBannerBox: View? = null
    private var roomBannerText: TextView? = null
    private var playGeneration = 0
    private var appInBackground = false
    private var resumeClampPending = false
    private var pendingHostSync: Pair<String, JSONObject>? = null
    private var heartbeatRunnable: Runnable? = null
    private var lastAnchorAt = 0L
    private var lastResumeSavedPos = -1.0

    private companion object {
        const val DETAIL_CACHE_MS = 300_000L
        const val SOURCE_RETRY_DELAY_MS = 1200L
        const val RESUME_SAVE_MIN_MOVE_SEC = 5.0
        const val NAV_RAIL_WIDTH_DP = 96
        const val NAV_RAIL_CELL_DP = 68
        const val NAV_RAIL_LOGO_DP = 36
        const val REMOTE_HOLD_MS = 1500L
        const val PLAYER_ICON_PADDING_DP = 9
        const val PLAYER_TICK_MS = 500L
        const val PLAYER_SMALL_TEXT_SP = 12.5f
        const val PLAYER_TITLE_TEXT_SP = 14.5f
        const val PLAYER_MENU_BUTTON_DP = 40
        const val PLAYER_MENU_WIDTH_DP = 232
        const val PLAYER_MENU_WIDTH_TV_DP = 264
        const val EPISODE_PANEL_SCROLL_OFFSET_DP = 72
    }

    private var isFullscreen = false
    private var playerTopBar: View? = null

    // Kontrol player gambar sendiri (bukan bawaan ExoPlayer).
    private var playerControlsBox: View? = null
    private var playerPlayPauseBtn: android.widget.ImageButton? = null
    private var playerSeekBar: android.widget.SeekBar? = null
    private var playerTimeView: TextView? = null
    private var playerFsBtn: android.widget.ImageButton? = null
    private var playerCenterRow: View? = null
    private var playerBottomBar: View? = null
    private var controlsHideRunnable: Runnable? = null
    private var playerTickRunnable: Runnable? = null
    private var seekDragging = false
    private var playerTitleView: TextView? = null
    private var playerQualityView: TextView? = null
    private var playerResolutionBtn: Button? = null
    private var controllerVisible = true

    // Transisi episode mulus (pemilik 2026-12-30 13:43):
    // episode berikut reuse player+view yang sama, kontrol
    // ditekan sampai D-pad/sentuh pengguna, judul bar atas
    // diganti di tempat terasa satu video.
    private var pendingSeamlessTransition = false
    private var controllerSuppressed = false
    private var currentExt = ""
    private var lastVideoHeight = 0
    private var artifactLogAtMs = 0L
    private var clientLogBufferingAtMs = 0L
    private var wasPlayingBeforeBackground = false
    // Layar terakhir sebelum proses dibunuh (pindah aplikasi).
    private var restoreScreen = ""
    private var restoreDetail: CatalogItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Log aplikasi: versi payload + penangkap crash.
        // Crash hanya disimpan kelas/baris/waktu di prefs
        // (tanpa pesan/stack mentah), dikirim start berikut
        // sesudah gabung room; handler bawaan tetap jalan.
        installCrashLog()
        root = FrameLayout(this)
        root.setBackgroundColor(Color.rgb(15, 17, 21))
        setContentView(root)
        // Pulihkan sesi room bila pengguna belum keluar manual:
        // pindah aplikasi (proses bisa dibunuh Android) tidak
        // boleh melempar kembali ke layar gabung room.
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        myName = prefs.getString("name", "") ?: ""
        danmakuOn = prefs.getString("danmaku", "on") != "off"
        volumePercent = Logic.sanitizeVolumePercent(prefs.getInt("volumePercent", 100))
        resolutionChoice = Logic.sanitizeResolutionChoice(prefs.getInt("resolutionChoice", 0))
        navPref = Logic.sanitizeNavPref(prefs.getString("navMode", "auto"))
        adultSaved = prefs.getBoolean("adultSaved", false)
        clogStart()
        roomCode = Logic.normalizeRoomCode(prefs.getString("room", "") ?: "")
        if (Logic.shouldRestoreSession(
                prefs.getBoolean("inRoom", false), myName, roomCode,
            )
        ) {
            manualLeave = false
            restoreScreen = prefs.getString("screen", "catalog") ?: "catalog"
            val detailPath = prefs.getString("detailPath", "") ?: ""
            if (restoreScreen == "detail" && detailPath.isNotEmpty()) {
                restoreDetail = CatalogItem(
                    id = prefs.getString("detailId", "") ?: "",
                    title = prefs.getString("detailTitle", "") ?: "",
                    type = prefs.getString("detailType", "movie") ?: "movie",
                    poster = prefs.getString("detailPoster", "") ?: "",
                    year = prefs.getString("detailYear", "") ?: "",
                    genre = "", rating = "", detailPath = detailPath,
                    provider = Logic.normalizeProvider(
                        prefs.getString("detailProvider", Logic.FILM_PROVIDER)
                            ?: Logic.FILM_PROVIDER
                    ),
                    adult = prefs.getBoolean("detailAdult", false),
                )
            }
            showCatalog()
            setStatus("Menyambung lagi ke room $roomCode…")
            api.joinRoom(myName, roomCode, this)
        } else {
            showJoin()
        }
    }

    override fun onResume() {
        super.onResume()
        appInBackground = false
        // Kembali dari aplikasi lain: WS yang putus di latar
        // disambung ulang, film yang tadi jalan dilanjutkan.
        if (everJoined && !api.joined &&
            Logic.shouldAutoRejoin(manualLeave, roomCode.isNotEmpty())
        ) {
            scheduleRejoin(immediate = true)
        }
        val exo = player
        if (exo != null && wasPlayingBeforeBackground) {
            wasPlayingBeforeBackground = false
            applyingRemote = true
            exo.play()
            postUiDelayed({ applyingRemote = false }, 800)
            // Host kembali dari latar: penonton diselaraskan
            // sekarang, bukan menunggu anchor berikut. Anchor
            // latar tidak dikirim (lihat scheduleAnchor) supaya
            // penonton tidak ikut pause selama host di latar.
            if (api.isHost) {
                api.sendSync(
                    "play",
                    JSONObject()
                        .put("position", exo.currentPosition / 1000.0)
                        .put("playing", true),
                )
            }
        }
        if (screenKind == "player") {
            enterFullscreen()
            // Film selesai lalu aplikasi ke latar: host kembali
            // langsung pindah episode berikut tanpa hitung
            // mundur, room tidak macet di film selesai.
            val detail = nowDetail
            val ep = nowEpisode
            val hasNext = detail != null &&
                ep != null &&
                Logic.nextEpisode(detail.episodes, ep) != null
            if (Logic.shouldResumeEndedNext(
                    exo?.playbackState == Player.STATE_ENDED,
                    api.isHost,
                    hasNext
                )
            ) {
                maybeAutoNext()
            }
        }
    }

    override fun onStop() {
        // Pindah aplikasi: jeda film tanpa menyiarkan pause ke
        // room, dan JANGAN keluar room.
        appInBackground = true
        // Ke latar: preload berjalan dibatalkan (hemat data),
        // hasil yang sudah siap tetap disimpan episode sama.
        cancelPreloadInFlight()
        pendingEndedNext = false
        saveResumePosition(force = true)
        val exo = player
        // playWhenReady, bukan isPlaying: film buffering saat
        // pindah aplikasi dulu tidak di-pause, audio jalan latar.
        if (exo != null && exo.playWhenReady) {
            wasPlayingBeforeBackground = true
            applyingRemote = true
            exo.pause()
            postUiDelayed({ applyingRemote = false }, 800)
        }
        super.onStop()
    }

    /** Ping berkala di semua layar + watchdog half-open. */
    private fun startHeartbeat() {
        heartbeatRunnable?.let { main.removeCallbacks(it) }
        val runnable = object : Runnable {
            override fun run() {
                if (manualLeave || roomCode.isEmpty()) return
                if (api.joined) {
                    val last = api.lastPongAtMs
                    if (last > 0 &&
                        System.currentTimeMillis() - last > 70_000
                    ) {
                        api.forceReconnect()
                    } else {
                        api.ping()
                    }
                }
                postUiDelayed(this, 25_000)
            }
        }
        heartbeatRunnable = runnable
        postUiDelayed(runnable, 25_000)
    }

    private fun stopHeartbeat() {
        heartbeatRunnable?.let { main.removeCallbacks(it) }
        heartbeatRunnable = null
    }

    override fun onDestroy() {
        // Tandai mati paling dulu: callback async/UI yang
        // tiba sesudah ini dibuang, bukan menyentuh activity
        // yang sudah dihancurkan.
        destroyed = true
        main.removeCallbacksAndMessages(null)
        activeDialog?.dismiss()
        activeDialog = null
        stopHeartbeat()
        releasePlayer()
        // Hanya keluar room bila pengguna menutup aplikasi;
        // activity dihancurkan sistem (pindah aplikasi/recreate)
        // sesi tersimpan dipulihkan di onCreate berikutnya.
        if (isFinishing) {
            // Token visitor hanya memori: dibuang saat aplikasi
            // ditutup pengguna, tidak persisten di disk.
            mobile.clearTokens()
            api.leaveRoom()
        }
        // shutdown, bukan shutdownNow: thread io yang sedang
        // fetch tidak diinterupsi di tengah OkHttp; hasilnya
        // dibuang postUi karena destroyed. Submit baru
        // sesudah ini ditolak aman oleh runIo/submitIo.
        io.shutdown()
        super.onDestroy()
    }

    /** Simpan keadaan sesi supaya pulih sesudah proses dibunuh. */
    private fun saveSession(screen: String) {
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        prefs.edit()
            .putBoolean("inRoom", !manualLeave && roomCode.isNotEmpty())
            .putString("name", myName)
            .putString("room", roomCode)
            .putString("screen", screen)
            .apply()
    }

    /** Orientasi mengikuti layar: player landscape, lain portrait. */
    private fun applyOrientation(screen: String) {
        // Orientasi mengikuti perangkat ATAU mode TV manual:
        // mode HP manual di STB tetap landscape (layar TV),
        // hanya navigasinya yang bar bawah.
        requestedOrientation = when (
            Logic.orientationMode(screen, detectedTv || isTv)
        ) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "sensorLandscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    // ---------- util UI ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun screenHeightDp(): Int =
        (resources.displayMetrics.heightPixels / resources.displayMetrics.density).toInt()

    private fun screenWidthDp(): Int =
        (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()

    private fun text(
        s: String, size: Float = 16f, color: Int = Color.rgb(242, 244, 248),
        bold: Boolean = false,
    ): TextView = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(label: String, accent: Boolean = false): Button =
        Button(this).apply {
            text = label
            isFocusable = true
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            textSize = 15f
            setTextColor(if (accent) Color.WHITE else Logic.CHIP_TEXT_NORMAL)
            setBackgroundResource(
                if (accent) R.drawable.bg_button_accent
                else R.drawable.bg_chip,
            )
            minHeight = dp(44)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }

    /** Pil kecil kontrol player (tombol pil lama terlalu besar). */
    private fun smallButton(label: String): Button = button(label).apply {
        textSize = 13f
        minHeight = dp(36)
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }

    /**
     * Tombol ikon garis kontrol player gambar sendiri:
     * lingkaran tembus pandang, fokus D-pad merah berbingkai
     * putih jelas, satu gaya ikon (vector drawable sendiri).
     */
    private fun playerIconButton(
        iconRes: Int,
        description: String,
        sizeDp: Int = 40,
        center: Boolean = false
    ): android.widget.ImageButton = android.widget.ImageButton(this).apply {
        contentDescription = description
        isFocusable = true
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(PLAYER_ICON_PADDING_DP)
        setPadding(pad, pad, pad, pad)
        setBackgroundResource(
            if (center) {
                R.drawable.bg_player_center_btn
            } else {
                R.drawable.bg_player_icon_btn
            }
        )
        setImageResource(iconRes)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /**
     * Tombol Coba lagi katalog/pencarian: gagal sebagian
     * (judul tampil) kecil netral sebaris status; gagal
     * total besar merah. Screenshot pemilik 2026-12-30:
     * tombol merah besar mengganggu di atas katalog yang
     * sebenarnya berhasil dimuat.
     */
    private fun styleRetry(btn: Button, itemCount: Int, hadError: Boolean) {
        when (Logic.retryStyle(itemCount, hadError)) {
            "big" -> {
                btn.visibility = View.VISIBLE
                btn.textSize = 15f
                btn.minHeight = dp(44)
                btn.minimumHeight = dp(44)
                btn.setPadding(dp(14), dp(8), dp(14), dp(8))
                btn.setTextColor(Color.WHITE)
                btn.setBackgroundResource(R.drawable.bg_button_accent)
            }
            "small" -> {
                btn.visibility = View.VISIBLE
                btn.textSize = 13f
                btn.minHeight = dp(32)
                btn.minimumHeight = dp(32)
                btn.setPadding(dp(10), dp(2), dp(10), dp(2))
                btn.setTextColor(Logic.CHIP_TEXT_NORMAL)
                btn.setBackgroundResource(R.drawable.bg_chip)
            }
            else -> btn.visibility = View.GONE
        }
    }

    /**
     * Chip pilihan ringkas ala website mobile: pill pendek
     * 36dp, font 13,5sp; terpilih latar putih teks gelap,
     * fokus D-pad merah teks terang.
     */
    private fun chip(label: String, selected: Boolean = false): Button =
        button(label).apply {
            textSize = Logic.CHIP_TEXT_SP
            minHeight = dp(Logic.CHIP_HEIGHT_DP)
            minimumHeight = dp(Logic.CHIP_HEIGHT_DP)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setTextColor(
                ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_focused),
                        intArrayOf(android.R.attr.state_selected),
                        intArrayOf(),
                    ),
                    intArrayOf(
                        Logic.chipTextColor(selected = true, focused = true),
                        Logic.chipTextColor(selected = true, focused = false),
                        Logic.chipTextColor(selected = false, focused = false),
                    ),
                ),
            )
            isSelected = selected
        }

    private fun chipParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = dp(6) }

    private fun input(hintText: String, value: String = ""): EditText =
        EditText(this).apply {
            hint = hintText
            setText(value)
            setTextColor(Color.rgb(242, 244, 248))
            setHintTextColor(Color.rgb(154, 163, 178))
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            // Satu baris: Enter keyboard = aksi (gabung/cari/
            // kirim), bukan baris baru di nama/kode/pesan.
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            isFocusable = true
            minHeight = dp(48)
        }

    /** Geser baris chip horizontal sampai chip terpilih terlihat. */
    private fun scrollChipIntoView(scroll: HorizontalScrollView, chip: View?) {
        if (chip == null) {
            scroll.post { scroll.scrollTo(0, 0) }
            return
        }
        scroll.post {
            scroll.scrollTo((chip.left - dp(16)).coerceAtLeast(0), 0)
        }
    }

    private fun show(view: View) {
        // Modal layar lama (subtitle/konfirmasi) tidak tertinggal
        // melayang di atas layar baru.
        activeDialog?.dismiss()
        activeDialog = null
        screen?.let { root.removeView(it) }
        screen = view
        root.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun toast(msg: String) {
        postUi { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
    }

    private fun setStatus(msg: String) {
        postUi { statusView?.text = msg }
    }

    /** Hasil fetch paralel + penanda error (error != kosong). */
    private data class FetchResult(
        val pages: List<List<CatalogItem>>,
        val hadError: Boolean,
        val roomGate: Boolean,
    )

    /** Fetch provider paralel: katalog dewasa 6 provider tidak serial. */
    private fun parallelItems(
        jobs: List<() -> List<CatalogItem>>,
    ): FetchResult {
        val futures = jobs.map { job -> submitIo { job() } }
        var hadError = false
        var roomGate = false
        val pages = futures.map { f ->
            try {
                f.get()
            } catch (e: Exception) {
                hadError = true
                var cause: Throwable? = e
                while (cause != null) {
                    if (cause is Api.RoomGateException) roomGate = true
                    cause = cause.cause
                }
                emptyList()
            }
        }
        return FetchResult(pages, hadError, roomGate)
    }

    // ---------- layar gabung room ----------

    private fun showJoin() {
        ++screenInstance
        screenKind = "join"
        applyOrientation("join")
        releasePlayer()
        // Panel chat layar lama menempel di root terpisah dari
        // layar: tidak boleh melayang di atas layar gabung.
        chatPanel?.let { root.removeView(it) }
        chatPanel = null
        chatListView = null
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }
        col.addView(text("Tasirin Streaming", 30f, bold = true))
        col.addView(
            text(
                if (isTv) "Mode TV · pakai remote D-pad" else "Nonton bareng satu room",
                15f, Color.rgb(154, 163, 178),
            ).apply { setPadding(0, dp(6), 0, dp(24)) },
        )
        val nameInput = input("Nama kamu", prefs.getString("name", "") ?: "")
        val roomInput = input(
            "Kode room (min. 4 karakter)",
            prefs.getString("room", "") ?: "",
        )
        val width = if (isTv) dp(520) else ViewGroup.LayoutParams.MATCH_PARENT
        col.addView(nameInput, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(
            roomInput,
            LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            },
        )
        val joinBtn = button("Buat / Gabung Room", accent = true)
        val randomBtn = button("Kode Acak")
        val status = text("", 14f, Color.rgb(154, 163, 178))
        statusView = status
        randomBtn.setOnClickListener {
            // S4: SecureRandom (bukan Random biasa) + 8
            // karakter; kode room adalah satu-satunya kunci
            // room, entropinya tidak boleh ditebak dari seed.
            val secure = java.security.SecureRandom()
            roomInput.setText(
                Logic.randomRoomCode { bound -> secure.nextInt(bound) }
            )
        }
        val retry = button("Coba lagi", accent = true)
        retry.visibility = View.GONE
        retryBtn = retry
        fun doJoin() {
            myName = Logic.cleanName(nameInput.text.toString())
            roomCode = Logic.normalizeRoomCode(roomInput.text.toString())
            if (myName.isEmpty() || !Logic.validRoomCode(roomCode)) {
                status.text =
                    "Nama wajib diisi, kode room 4-12 huruf/angka/-."
                return
            }
            manualLeave = false
            followingRoom = true
            roomPlayingState = null
            pendingAfterRejoin = null
            prefs.edit().putString("name", myName).putString("room", roomCode).apply()
            status.text = "Menghubungkan…"
            retry.visibility = View.GONE
            joinBtn.isEnabled = false
            api.joinRoom(myName, roomCode, this)
            // Tombol hidup lagi hanya bila gabung belum juga
            // berhasil/gagal sesudah 15 detik (onError
            // menghidupkan lebih cepat lewat retry).
            postUiDelayed({
                if (screenKind == "join" && !api.joined) {
                    joinBtn.isEnabled = true
                }
            }, 15_000)
        }
        nameInput.imeOptions =
            android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        nameInput.setOnEditorActionListener { _, _, _ ->
            roomInput.requestFocus()
            true
        }
        roomInput.setOnEditorActionListener { _, _, _ ->
            doJoin()
            true
        }
        joinBtn.setOnClickListener { doJoin() }
        retry.setOnClickListener { doJoin() }
        col.addView(
            joinBtn,
            LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            },
        )
        col.addView(
            randomBtn,
            LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )
        col.addView(status.apply { setPadding(0, dp(16), 0, 0) })
        col.addView(
            retry,
            LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            },
        )
        val scroll = ScrollView(this).apply { addView(col) }
        show(scroll)
        nameInput.requestFocus()
    }



    /** Klik judul/logo: berhenti memutar + kembali Beranda. */
    private fun stopAndHome() {
        if (player != null && !api.isHost) followingRoom = false
        if (player != null && api.isHost) {
            api.sendSync(
                "stop",
                JSONObject().put("position", 0).put("playing", false),
            )
        }
        exitFullscreen()
        releasePlayer()
        showCatalog()
    }

    /**
     * Modal konfirmasi buatan sendiri ala website, bukan dialog
     * bawaan: tombol BERTUMPUK lebar penuh (utama merah di atas,
     * sekunder di bawah) — berdampingan membuat label panjang
     * seperti gerbang umur terjepit sempit teks vertikal.
     * Radius/padding sama website, fokus D-pad jelas.
     */
    private fun askConfirm(
        title: String, message: String, confirmLabel: String,
        cancelLabel: String = "Batal",
        action: () -> Unit,
    ) {
        if (destroyed) return
        val dialog = android.app.Dialog(this)
        activeDialog = dialog
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_modal)
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        col.addView(text(title, 20f, bold = true))
        col.addView(
            text(message, 15f, Color.rgb(154, 163, 178))
                .apply { setPadding(0, dp(8), 0, dp(20)) },
        )
        fun modalButton(label: String, accent: Boolean): Button =
            button(label, accent = accent).apply {
                gravity = Gravity.CENTER
                minHeight = dp(52)
                minimumHeight = dp(52)
                maxLines = 2
            }
        val confirm = modalButton(confirmLabel, accent = true)
        confirm.setOnClickListener {
            dialog.dismiss()
            action()
        }
        col.addView(
            confirm,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val cancel = modalButton(cancelLabel, accent = false)
        cancel.setOnClickListener { dialog.dismiss() }
        col.addView(
            cancel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) },
        )
        dialog.setContentView(col)
        dialog.window?.apply {
            setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),
            )
            setLayout(
                dp(Logic.modalWidthDp(
                    (resources.displayMetrics.widthPixels /
                        resources.displayMetrics.density).toInt(),
                )),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        dialog.show()
        cancel.requestFocus()
    }

    /** Layar pencarian penuh + riwayat pencarian, ala website. */
    // Pencarian perangkat + log diagnostik aman ke server:
    // status/jumlah/penanda rentang saja, tanpa kata cari
    // atau judul. Gagal jalur ini senyap, hasil server tetap,
    // tetapi sebabnya kini terbaca di log server.
    private fun deviceSearchLogged(query: String, page: Int): List<CatalogItem> {
        // Samakan website terbukti: pencarian H5 perangkat
        // + pencarian mobile, hasilnya digabung wakil kartu.
        val h5 = runCatching {
            mobile.h5Search(query, page)
        }
        val mob = runCatching { mobile.deviceSearch(query, page) }
        val items = if (h5.isSuccess || mob.isSuccess) {
            Result.success(
                Logic.mergeCatalog(
                    listOf(
                        h5.getOrElse { emptyList() },
                        mob.getOrElse { emptyList() }
                    )
                )
            )
        } else {
            mob
        }
        val list = items.getOrElse { emptyList() }
        api.searchLog(
            status = when {
                items.isFailure -> "gagal"
                list.isEmpty() -> "kosong"
                else -> "ok"
            },
            count = list.size,
            bentuk = Logic.deviceSearchDiag(list)
        )
        return list
    }

    /** Kepala riwayat pencarian: judul + Hapus semua. */
    private fun searchHistoryHead(onClearAll: () -> Unit): View {
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headRow.addView(
            text("Pencarian terakhir", 15f, bold = true),
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        val clearAll = smallButton("Hapus semua")
        clearAll.setOnClickListener { onClearAll() }
        headRow.addView(clearAll)
        return headRow
    }

    /** Satu baris riwayat pencarian: kata cari + Hapus. */
    private fun searchHistoryRow(query: String, onPick: () -> Unit, onDelete: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pick = button(query)
        pick.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        pick.maxLines = 1
        pick.ellipsize = android.text.TextUtils.TruncateAt.END
        pick.setOnClickListener { onPick() }
        row.addView(
            pick,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        val del = smallButton("Hapus")
        del.contentDescription = "Hapus pencarian $query"
        del.setOnClickListener { onDelete() }
        row.addView(
            del,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        )
        return row
    }

    private fun showSearch(initialQuery: String = "") {
        val instance = ++screenInstance
        screenKind = "search"
        applyOrientation("catalog")
        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(16), dp(8), 0)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = button("‹")
        back.contentDescription = "Kembali"
        back.setOnClickListener { showCatalog(restore = true) }
        row.addView(back, chipParams())
        val inputBox = input("Cari film / series…").apply {
            imeOptions =
                android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        row.addView(
            inputBox,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val go = button("Cari", accent = true)
        row.addView(go)
        rootCol.addView(row)
        val status = text("", 14f, Color.rgb(154, 163, 178))
            .apply { setPadding(0, dp(10), dp(8), dp(4)) }
        statusView = status
        var retryAction: (() -> Unit)? = null
        val retrySearchBtn = button("Coba lagi", accent = true).apply {
            visibility = View.GONE
            setOnClickListener { retryAction?.invoke() }
        }
        // Status + Coba lagi sebaris, sama katalog.
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val statusParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        statusRow.addView(status, statusParams)
        statusRow.addView(retrySearchBtn)
        rootCol.addView(statusRow)
        val historyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        rootCol.addView(historyBox)
        val grid = RecyclerView(this)
        gridWidthDp = screenWidthDp()
        val span = Logic.catalogSpan(isTv, gridWidthDp)
        gridSpan = span
        val layoutManager = GridLayoutManager(this, span)
        grid.layoutManager = layoutManager
        // Ringan STB/HP kentang: tanpa animasi item (notify
        // penuh tidak menganimasikan ratusan kartu) dan ukuran
        // grid tetap (weight), RecyclerView tidak mengukur ulang.
        grid.itemAnimator = null
        grid.setHasFixedSize(true)
        grid.setPadding(dp(8), dp(4), dp(8), dp(28))
        grid.clipToPadding = false
        val adapter = CatalogAdapter { item ->
            if (Logic.isAdultProvider(item.provider)) directPlay(item)
            else openDetail(item)
        }
        grid.adapter = adapter
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (adapter.isWide(position)) {
                    Logic.wideSpanSize(isTv, span)
                } else {
                    1
                }
        }
        rootCol.addView(
            grid,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        show(navShell("cari", rootCol))
        attachChatPanel()

        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        var page = 1
        var loading = false
        var ended = false
        var query = ""
        // Daftar mentah (belum diurutkan tampil): pagination
        // menggabung dari sini, bukan dari urutan layar yang
        // sudah diacak orderCatalog mode dewasa.
        var rawItems: List<CatalogItem> = emptyList()
        var searchHistoryUndo: List<String>? = null
        fun saveSearchHistory(items: List<String>) {
            prefs.edit()
                .putString("searchHistory", Logic.encodeSearchHistory(items))
                .apply()
        }
        fun renderHistory() {
            historyBox.removeAllViews()
            val hist = Logic.parseSearchHistory(
                prefs.getString("searchHistory", "") ?: ""
            )
            if (query.isNotEmpty()) return
            val undo = searchHistoryUndo
            if (!undo.isNullOrEmpty() && undo != hist) {
                val undoBtn = button("Urungkan hapus riwayat pencarian")
                undoBtn.setOnClickListener {
                    saveSearchHistory(undo)
                    searchHistoryUndo = null
                    renderHistory()
                }
                historyBox.addView(
                    undoBtn,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                )
            }
            if (hist.isEmpty()) return
            val head = searchHistoryHead {
                askConfirm(
                    "Hapus riwayat pencarian?",
                    "Hapus semua riwayat pencarian di perangkat ini?",
                    "Hapus semua"
                ) {
                    searchHistoryUndo = hist
                    saveSearchHistory(emptyList())
                    renderHistory()
                }
            }
            historyBox.addView(head)
            for (q in hist.take(10)) {
                val row = searchHistoryRow(
                    q,
                    onPick = {
                        inputBox.setText(q)
                        go.performClick()
                    },
                    onDelete = {
                        searchHistoryUndo = hist
                        saveSearchHistory(Logic.removeSearchHistory(hist, q))
                        renderHistory()
                    }
                )
                historyBox.addView(
                    row,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                )
            }
        }
        // Snapshot mode+kata cari saat mulai: ganti mode/klik
        // baru di tengah fetch tidak mengubah fetch berjalan.
        fun fetch(pg: Int, adult: Boolean, q: String): FetchResult {
            val jobs = ArrayList<() -> List<CatalogItem>>()
            // Pencarian film hanya provider film utama
            // (provider web lama dihapus 0.1.76).
            val filmProviders = listOf(Logic.FILM_PROVIDER)
            for (provider in filmProviders) {
                jobs.add {
                    if (adult) mobile.adultSearch(q, pg, provider)
                    else api.search(provider, q, pg)
                }
            }
            if (!adult) {
                // Pelengkap dari perangkat: subject utama
                // rentang season ("Attack on Titan S1-S6"
                // rating 9.1, bukti aplikasi upstream
                // pemilik 2026-12-31) hanya ada di pencarian
                // mobile, server H5 tidak memuatnya; varian
                // "... [Indonesian]" rating 6.6 subject S4
                // menyatu ke kartu wakil itu bertanda Dub
                // Indonesia, bukan jadi wakil sendiri.
                // Gagal jalur ini senyap, hasil server tetap.
                jobs.add { deviceSearchLogged(q, pg) }
                // Pelengkap kata cari varian Dub Indonesia
                // halaman 1 saja: data nyata 2026-12-31 cari
                // "attack on titan" tidak memuat series utama
                // di halaman 1-3 server, sedangkan kata cari
                // + " [indonesian]" mengembalikan variannya.
                // Server + perangkat, hasilnya menyatu satu
                // kartu wakil subject utama lewat
                // mergeCatalog + ranking.
                val indoQuery = Logic.indonesianSearchQuery(q)
                if (pg == 1 && indoQuery.isNotEmpty()) {
                    jobs.add {
                        runCatching {
                            api.search(Logic.FILM_PROVIDER, indoQuery, 1)
                        }.getOrElse { emptyList() }
                    }
                    jobs.add { deviceSearchLogged(indoQuery, 1) }
                }
            }
            if (adult) {
                for (provider in Logic.ADULT_PROVIDERS) {
                    jobs.add {
                        // Hasil generik provider dewasa yang
                        // tidak mengandung kata cari dibuang.
                        Logic.filterAdultSearch(api.search(provider, q, pg), q)
                    }
                }
            }
            return parallelItems(jobs)
        }
        fun loadMore(retryPage: Int? = null) {
            if (loading || query.isEmpty()) return
            if (ended && retryPage == null) return
            loading = true
            val next = retryPage ?: (page + 1)
            val adult = adultMode
            val q = query
            val generation = searchGeneration
            setStatus("Memuat lagi…")
            runIo {
                val result = fetch(next, adult, q)
                postUi {
                    if (!Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, searchGeneration,
                        )
                    ) {
                        return@postUi
                    }
                    loading = false
                    val before = rawItems
                    // Halaman berikut ikut diurutkan relevansi
                    // bersama hasil lama: judul persis yang baru
                    // muncul di halaman 2 naik ke atas, bukan
                    // terkubur urutan mentah upstream.
                    val merged = Logic.rankSearchResults(
                        Logic.appendCatalog(before, result.pages),
                        q
                    )
                    if (result.roomGate) {
                        pendingAfterRejoin = {
                            if (screenKind == "search" &&
                                instance == screenInstance
                            ) loadMore(next)
                        }
                        scheduleRejoin(immediate = true)
                    }
                    when (Logic.paginationOutcome(
                        before.size, merged.size, result.hadError,
                    )) {
                        "retry" -> {
                            // Halaman gagal bukan "sudah semua".
                            setStatus("Gagal memuat lagi. Coba lagi.")
                            retryAction = { loadMore(next) }
                            styleRetry(retrySearchBtn, before.size, true)
                        }
                        "ended" -> {
                            ended = true
                            retrySearchBtn.visibility = View.GONE
                            setStatus("${before.size} hasil · sudah semua")
                        }
                        else -> {
                            page = maxOf(page, next)
                            rawItems = merged
                            adapter.submit(
                                if (adult) {
                                    Logic.orderCatalog(merged, adult)
                                } else {
                                    merged
                                }
                            )
                            if (result.hadError) {
                                // Sebagian provider gagal: halaman
                                // yang sama bisa dicoba lagi, tidak
                                // terlewat diam-diam.
                                setStatus(
                                    "${merged.size} hasil · " +
                                        "sebagian sumber gagal",
                                )
                                retryAction = { loadMore(next) }
                                styleRetry(retrySearchBtn, merged.size, true)
                            } else {
                                retrySearchBtn.visibility = View.GONE
                                setStatus("${merged.size} hasil")
                                grid.post {
                                    val lm = grid.layoutManager
                                        as? GridLayoutManager
                                    if (lm != null &&
                                        Logic.shouldLoadMore(
                                            lm.findLastVisibleItemPosition(),
                                            adapter.itemCount, loading,
                                            ended,
                                        )
                                    ) loadMore()
                                }
                            }
                        }
                    }
                }
            }
        }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as? GridLayoutManager ?: return
                if (Logic.shouldLoadMore(
                        lm.findLastVisibleItemPosition(),
                        adapter.itemCount, loading, ended,
                    )
                ) loadMore()
            }
        })
        fun doSearch() {
            query = Logic.cleanSearchQuery(inputBox.text.toString())
            if (query.isEmpty()) {
                // Query kosong tidak diam: hasil lama dibersihkan,
                // riwayat pencarian tampil lagi.
                lastSearchQuery = ""
                rawItems = emptyList()
                adapter.submit(emptyList())
                setStatus("")
                renderHistory()
                return
            }
            lastSearchQuery = query
            if (Logic.shouldSaveSearchHistory(adultMode)) {
                val hist = Logic.parseSearchHistory(
                    prefs.getString("searchHistory", "") ?: ""
                )
                prefs.edit().putString(
                    "searchHistory",
                    Logic.encodeSearchHistory(
                        Logic.pushSearchHistory(hist, query)
                    )
                ).apply()
            }
            historyBox.removeAllViews()
            page = 1
            ended = false
            loading = true
            val generation = ++searchGeneration
            setStatus("Mencari \u201c$query\u201d…")
            retrySearchBtn.visibility = View.GONE
            val adult = adultMode
            val q = query
            runIo {
                val result = fetch(1, adult, q)
                // Relevansi judul menentukan urutan, bukan
                // urutan mentah upstream gabungan.
                val merged = Logic.rankSearchResults(
                    Logic.mergeCatalog(result.pages),
                    q
                )
                postUi {
                    if (!Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, searchGeneration,
                        )
                    ) {
                        return@postUi
                    }
                    loading = false
                    clogHasil(
                        "search", result.roomGate,
                        result.hadError, merged.size
                    )
                    if (result.roomGate ||
                        Logic.shouldRetryAfterRejoin(merged.size, api.joined)
                    ) {
                        pendingAfterRejoin = {
                            if (screenKind == "search" &&
                                instance == screenInstance
                            ) doSearch()
                        }
                        scheduleRejoin(immediate = true)
                    }
                    ended = merged.isEmpty() && !result.hadError
                    rawItems = merged
                    adapter.submit(
                        if (adult) Logic.orderCatalog(merged, adult) else merged
                    )
                    if (merged.isEmpty() && result.hadError) {
                        setStatus(Logic.NETWORK_ERROR)
                        retryAction = { doSearch() }
                        styleRetry(retrySearchBtn, 0, true)
                    } else {
                        setStatus(
                            when {
                                merged.isEmpty() ->
                                    "Tidak ada hasil untuk \u201c$q\u201d."
                                result.hadError ->
                                    "${merged.size} hasil · " +
                                        "sebagian sumber gagal"
                                else -> "${merged.size} hasil"
                            },
                        )
                        if (result.hadError) {
                            retryAction = { doSearch() }
                            styleRetry(retrySearchBtn, merged.size, true)
                        }
                        grid.post {
                            val lm = grid.layoutManager as? GridLayoutManager
                            if (lm != null && Logic.shouldLoadMore(
                                    lm.findLastVisibleItemPosition(),
                                    adapter.itemCount, loading, ended,
                                )
                            ) loadMore()
                        }
                    }
                }
            }
        }
        go.setOnClickListener { doSearch() }
        inputBox.setOnEditorActionListener { _, _, _ -> doSearch(); true }
        renderHistory()
        if (initialQuery.isNotEmpty()) {
            // Kembali dari detail: kata cari + hasil dipulihkan,
            // bukan mulai dari nol.
            inputBox.setText(initialQuery)
            inputBox.setSelection(initialQuery.length)
            doSearch()
        }
        inputBox.requestFocus()
    }

    // ---------- bar bawah + riwayat + pengaturan ----------

    /**
     * Tombol ikon buatan sendiri (vektor garis), ramah D-pad.
     * Lingkaran header cari ringkas 40x40dp, ikon 24dp
     * di tengah (padding 8dp semua sisi).
     */
    private fun iconButton(iconRes: Int, label: String): Button =
        button("").apply {
            contentDescription = label
            setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0)
            minWidth = dp(Logic.HEADER_ICON_DP)
            minimumWidth = dp(Logic.HEADER_ICON_DP)
            minHeight = dp(Logic.HEADER_ICON_DP)
            minimumHeight = dp(Logic.HEADER_ICON_DP)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

    private fun leaveRoomManual() {
        clog("join", "keluar")
        manualLeave = true
        everJoined = false
        followingRoom = true
        pendingAfterRejoin = null
        pendingHostSync = null
        clearDisconnectWarning()
        stopHeartbeat()
        // TV bersama: Mode Dewasa tidak diwariskan pengguna berikut.
        adultSaved = false
        adultSessionConfirmed = false
        api.adultMode = false
        // Keluar room: token visitor upstream dibuang, tidak
        // diwariskan pengguna/room berikut di TV bersama.
        mobile.clearTokens()
        val leaveEditor = getSharedPreferences("tasirin", MODE_PRIVATE)
            .edit().putBoolean("adultSaved", false)
        for (key in Logic.DETAIL_PREF_KEYS) leaveEditor.remove(key)
        leaveEditor.apply()
        restoreDetail = null
        // Keluar manual: sesi tidak dipulihkan lagi.
        getSharedPreferences("tasirin", MODE_PRIVATE).edit()
            .putBoolean("inRoom", false).apply()
        api.leaveRoom()
        chatLines.clear()
        // Residu room lama tidak diwariskan room berikut di
        // perangkat/TV bersama: anggota, cache katalog
        // (termasuk dewasa), detail/sumber/subtitle film lama.
        members = emptyList()
        cachedCatalogItems = emptyList()
        cachedCatalogPage = 1
        cachedCatalogEnded = false
        cachedCatalogSection = ""
        cachedCatalogAdult = false
        cachedCatalogScroll = 0
        // Cache detail/varian (termasuk dewasa) juga residu:
        // pengguna/room berikut di TV bersama tidak mewarisi
        // detail judul lama dari cache 5 menit.
        detailCache.clear()
        synchronized(variantCache) { variantCache.clear() }
        currentSection = ""
        captionPrefLang = ""
        captionOff = false
        cancelPreloadAll()
        pendingEndedNext = false
        nowQualityLabel = ""
        pendingResumeKey = ""
        nowResumeKey = ""
        restoreScreen = ""
        nowDetail = null
        nowEpisode = null
        nowSources = emptyList()
        nowSourceIndex = 0
        clearAutoPlayChain()
        currentCaptions = emptyList()
        captionIndex = -1
        currentStreamUrl = ""
        currentSyncUrl = ""
        remoteMeta = null
        viewerDirectTried = false
        roomPlayingState = null
        roomBannerBox = null
        roomBannerText = null
        nowAdult = false
        nowTitle = ""
        nowDetailText = ""
        showJoin()
    }

    /** Sel navigasi ikon+label, dipakai bar bawah dan rel TV. */
    private fun navCell(
        isActive: Boolean,
        label: String,
        iconRes: Int,
        rail: Boolean,
        action: () -> Unit
    ): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            contentDescription = label
            // Fokus D-pad bingkai merah jelas (bg_nav_item).
            setBackgroundResource(R.drawable.bg_nav_item)
            setPadding(dp(2), dp(4), dp(2), dp(2))
        }
        val iconDp = if (rail) 28 else 24
        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            if (!isActive) alpha = 0.55f
        }
        val iconParams = LinearLayout.LayoutParams(dp(iconDp), dp(iconDp))
        iconParams.gravity = Gravity.CENTER_HORIZONTAL
        iconParams.bottomMargin = dp(3)
        cell.addView(icon, iconParams)
        val labelColor = if (isActive) Color.WHITE else Logic.NAV_TEXT_INACTIVE
        val labelSp = if (rail) Logic.NAV_LABEL_SP_RAIL else Logic.NAV_LABEL_SP
        val labelView = text(label, labelSp, labelColor, isActive)
        labelView.gravity = Gravity.CENTER
        labelView.maxLines = 1
        labelView.includeFontPadding = false
        val labelParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        cell.addView(labelView, labelParams)
        cell.setOnClickListener { action() }
        return cell
    }

    private fun navItems(active: String, rail: Boolean): List<View> = listOf(
        // Nav layar aktif tidak memuat ulang dari nol:
        // scroll/hasil pencarian tidak hilang tak sengaja.
        navCell(active == "beranda", "Beranda", R.drawable.ic_nav_home, rail) {
            if (screenKind != "catalog") showCatalog(restore = true)
        },
        navCell(active == "cari", "Cari", R.drawable.ic_nav_search, rail) {
            if (screenKind != "search") showSearch(lastSearchQuery)
        },
        navCell(active == "chat", "Chat", R.drawable.ic_nav_chat, rail) { toggleChat() },
        navCell(active == "riwayat", "Riwayat", R.drawable.ic_nav_history, rail) {
            if (screenKind != "history") showHistory()
        },
        navCell(active == "anda", "Anda", R.drawable.ic_nav_user, rail) {
            if (screenKind != "settings") showSettings()
        }
    )

    /**
     * Bar bawah ala website (mode HP): Beranda/Cari/Chat/
     * Riwayat/Anda lima kolom sama lebar, ikon garis 24dp,
     * label 11sp, aktif putih tebal, garis atas tipis,
     * tinggi tetap 64dp + padding aman bawah.
     */
    private fun bottomBar(active: String): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(18, 21, 28))
        }
        val divider = View(this).apply { setBackgroundColor(Color.rgb(38, 44, 56)) }
        val dividerParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(1)
        )
        wrap.addView(divider, dividerParams)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(8))
        }
        for (cell in navItems(active, rail = false)) {
            bar.addView(cell, LinearLayout.LayoutParams(0, dp(50), 1f))
        }
        val barParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(64)
        )
        wrap.addView(bar, barParams)
        return wrap
    }

    /**
     * Rel samping kiri mode TV: navigasi yang sama vertikal
     * ikon+label, dijangkau D-pad arah kiri dari konten dan
     * kembali arah kanan. Bar bawah hilang di TV karena
     * tidak bisa diklik/dijangkau remote STB (pemilik
     * 2026-12-30). Player fullscreen tanpa rel.
     */
    private fun sideRail(active: String): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.rgb(18, 21, 28))
        }
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(8), dp(12))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            contentDescription = "Tasirin Streaming"
        }
        val logoParams = LinearLayout.LayoutParams(
            dp(NAV_RAIL_LOGO_DP),
            dp(NAV_RAIL_LOGO_DP)
        )
        logoParams.gravity = Gravity.CENTER_HORIZONTAL
        logoParams.bottomMargin = dp(16)
        rail.addView(logo, logoParams)
        for (cell in navItems(active, rail = true)) {
            val cellParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(NAV_RAIL_CELL_DP)
            )
            cellParams.topMargin = dp(4)
            rail.addView(cell, cellParams)
        }
        val railParams = LinearLayout.LayoutParams(
            dp(NAV_RAIL_WIDTH_DP),
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        wrap.addView(rail, railParams)
        val divider = View(this).apply { setBackgroundColor(Color.rgb(38, 44, 56)) }
        val dividerParams = LinearLayout.LayoutParams(
            dp(1),
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        wrap.addView(divider, dividerParams)
        return wrap
    }

    /**
     * Bungkus konten layar dengan navigasi mode aktif:
     * TV rel samping kiri (konten bergeser kanan, tidak
     * tertutup), HP bar bawah. Fokus awal tetap di konten
     * (katalog/detail/pengaturan mengatur fokusnya sendiri);
     * rel dicapai arah kiri, kembali arah kanan.
     */
    private fun navShell(active: String, content: View): View {
        val shell = LinearLayout(this)
        if (Logic.navPlacement(isTv) == "side") {
            shell.orientation = LinearLayout.HORIZONTAL
            val railParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            shell.addView(sideRail(active), railParams)
            val contentParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
            )
            shell.addView(content, contentParams)
        } else {
            shell.orientation = LinearLayout.VERTICAL
            val contentParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            shell.addView(content, contentParams)
            shell.addView(bottomBar(active))
        }
        return shell
    }

    private fun recordHistory(item: CatalogItem, ep: Episode? = null) {
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        val raw = prefs.getString("history", "") ?: ""
        val existing = Logic.decodeHistory(raw)
        val episodes = Logic.decodeHistoryEpisodes(raw).toMutableMap()
        if (ep != null && (ep.se > 0 || ep.ep > 0)) {
            episodes[Logic.historyKey(item)] = ep
        }
        prefs.edit()
            .putString(
                "history",
                Logic.encodeHistory(Logic.pushHistory(existing, item), episodes),
            )
            .apply()
    }

    private fun showHistory() {
        ++screenInstance
        screenKind = "history"
        clearAutoPlayChain()
        applyOrientation("catalog")
        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(16), dp(8), dp(12))
        }
        rootCol.addView(text("Riwayat", 24f, bold = true))
        // Status persiapan putar tampil di layar ini juga:
        // klik riwayat langsung putar, layar tidak kosong
        // selagi detail/sumber dimuat.
        val status = text("", 14f, Color.rgb(154, 163, 178)).apply {
            setPadding(0, dp(8), 0, 0)
        }
        statusView = status
        rootCol.addView(status)
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        val allItems = Logic.decodeHistory(prefs.getString("history", "") ?: "")
        val items = Logic.historyForMode(allItems, adultMode)
        var firstFocus: View? = null
        if (items.isEmpty()) {
            rootCol.addView(
                text(
                    "Belum ada tontonan. Film yang kamu putar akan muncul di sini.",
                    15f, Color.rgb(154, 163, 178),
                ).apply { setPadding(0, dp(16), 0, 0) },
            )
        } else {
            // Grid poster sama katalog/website: riwayat dulu
            // daftar tombol teks tanpa poster. Klik tetap
            // langsung putar lanjut episode+posisi terakhir
            // (pemilik 2026-12-30), bukan detail manual.
            val grid = RecyclerView(this)
            gridWidthDp = screenWidthDp()
            val span = Logic.catalogSpan(isTv, gridWidthDp)
            gridSpan = span
            val layoutManager = GridLayoutManager(this, span)
            grid.layoutManager = layoutManager
            // Ringan STB/HP kentang: tanpa animasi item, ukuran tetap.
            grid.itemAnimator = null
            grid.setHasFixedSize(true)
            grid.setPadding(0, dp(8), 0, dp(8))
            grid.clipToPadding = false
            val adapter = CatalogAdapter { item -> playFromHistory(item) }
            grid.adapter = adapter
            layoutManager.spanSizeLookup =
                object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int = if (adapter.isWide(position)) {
                        Logic.wideSpanSize(isTv, span)
                    } else {
                        1
                    }
                }
            adapter.submit(items)
            rootCol.addView(
                grid,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            )
            if (isTv) {
                grid.post { grid.getChildAt(0)?.requestFocus() }
            }
        }
        if (Logic.hasPrivacyResidue(prefs.all.keys)) {
            // Tombol hapus tetap terjangkau walau riwayat kosong
            // tapi residu pencarian/resume/detail dewasa ada,
            // atau isinya hanya judul dewasa tersaring mode biasa.
            val clear = button("Hapus riwayat")
            clear.setOnClickListener {
                askConfirm(
                    "Hapus riwayat?",
                    "Semua riwayat tontonan, pencarian, dan posisi " +
                        "lanjut di perangkat ini dihapus.",
                    "Hapus",
                ) {
                    val editor = prefs.edit()
                        .remove("history")
                        .remove("searchHistory")
                        .remove("resumeIndex")
                        .remove(Logic.browseSectionPrefKey(true))
                    for (key in Logic.DETAIL_PREF_KEYS) editor.remove(key)
                    for (key in prefs.all.keys) {
                        if (key.startsWith("resume:")) editor.remove(key)
                    }
                    editor.apply()
                    cachedCatalogItems = emptyList()
                    restoreDetail = null
                    showHistory()
                }
            }
            rootCol.addView(
                clear,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            )
            // Fokus awal TV: poster pertama bila ada, tombol
            // hapus hanya bila riwayat kosong.
            if (items.isEmpty()) firstFocus = clear
        }
        show(navShell("riwayat", rootCol))
        attachChatPanel()
        if (isTv) firstFocus?.requestFocus()
    }

    /** Pengaturan ala website; Keluar room hanya di sini. */
    private fun showSettings(focusTarget: String = "") {
        ++screenInstance
        screenKind = "settings"
        applyOrientation("catalog")
        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        col.addView(text("Pengaturan", 24f, bold = true))
        fun row(label: String, value: String): TextView {
            col.addView(
                text(label, 13f, Color.rgb(154, 163, 178))
                    .apply { setPadding(0, dp(16), 0, dp(2)) },
            )
            val view = text(value, 16f)
            col.addView(view)
            return view
        }
        row("Nama", myName.ifEmpty { "-" })
        row("Kode room", roomCode.ifEmpty { "-" })
        settingsMembersView = row("Anggota room", membersLabel())
        val invite = "${Api.BASE}/?room=" +
            java.net.URLEncoder.encode(roomCode, "UTF-8")
        val copyBtn = button("Salin undangan")
        copyBtn.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            cm.setPrimaryClip(
                android.content.ClipData.newPlainText("undangan", invite),
            )
            toast("Undangan disalin: $invite")
        }
        col.addView(
            copyBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(16) },
        )
        val historyBtn = button("Riwayat tontonan")
        historyBtn.setOnClickListener { showHistory() }
        col.addView(
            historyBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "-"
        row("Versi aplikasi", version)
        // Dua mode tampilan: HP bar bawah, TV rel samping
        // kiri untuk D-pad STB. Ketuk memutar
        // Otomatis → TV → HP, tersimpan, layar digambar ulang.
        val navBtn = button(Logic.navModeLabel(navPref, detectedTv))
        navBtn.setOnClickListener {
            navPref = Logic.nextNavPref(navPref)
            getSharedPreferences("tasirin", MODE_PRIVATE).edit()
                .putString("navMode", navPref).apply()
            showSettings(focusTarget = "nav")
        }
        val navParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        navParams.topMargin = dp(16)
        col.addView(navBtn, navParams)
        val danmakuBtn = button(
            "Chat lewat di video: " + if (danmakuOn) "Nyala" else "Mati",
        )
        danmakuBtn.setOnClickListener {
            danmakuOn = !danmakuOn
            getSharedPreferences("tasirin", MODE_PRIVATE).edit()
                .putString("danmaku", if (danmakuOn) "on" else "off").apply()
            danmakuBtn.text =
                "Chat lewat di video: " + if (danmakuOn) "Nyala" else "Mati"
            if (!danmakuOn) danmakuLayer?.removeAllViews()
        }
        col.addView(
            danmakuBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(16) },
        )
        // Volume tambahan 100-300 persen, tersimpan.
        val volLabel = row("Volume tambahan", "$volumePercent%")
        val volBar = android.widget.SeekBar(this).apply {
            max = Logic.VOLUME_MAX - Logic.VOLUME_MIN
            keyProgressIncrement = 5
            progress = volumePercent - 100
            isFocusable = true
            setOnSeekBarChangeListener(
                object : android.widget.SeekBar.OnSeekBarChangeListener {
                    private var dragging = false

                    override fun onProgressChanged(
                        bar: android.widget.SeekBar?,
                        value: Int,
                        fromUser: Boolean
                    ) {
                        volumePercent = Logic.sanitizeVolumePercent(
                            value + Logic.VOLUME_MIN
                        )
                        volLabel.text = "$volumePercent%"
                        applyVolumeBoost()
                        // D-pad mengubah progres tanpa
                        // onStopTrackingTouch: simpan sinkron
                        // (commit) di sini. apply() antre tulis
                        // disk; update aplikasi membunuh proses
                        // sebelum antrean sempat flush sehingga
                        // volume kereset sesudah update (pemilik
                        // 2027-01-02). Saat drag sentuh, commit
                        // cukup sekali di onStopTrackingTouch.
                        if (fromUser && !dragging) {
                            getSharedPreferences("tasirin", MODE_PRIVATE)
                                .edit()
                                .putInt("volumePercent", volumePercent)
                                .commit()
                        }
                    }

                    override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {
                        dragging = true
                    }
                    override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {
                        dragging = false
                        // commit, bukan apply: lihat catatan
                        // kereset sesudah update di atas.
                        getSharedPreferences("tasirin", MODE_PRIVATE).edit()
                            .putInt("volumePercent", volumePercent).commit()
                    }
                }
            )
        }
        col.addView(volBar)
        // Mode Dewasa samar di ujung Pengaturan ala website,
        // tanpa simbol. Gerbang umur modal buatan sendiri
        // sekali per sesi; tiga lapis server kompak lewat Api.
        val adultRow = text(
            "Mode Dewasa" + if (adultMode) " · aktif" else "",
            13f, Color.rgb(90, 98, 112),
        ).apply {
            setPadding(dp(8), dp(16), dp(8), dp(12))
            isFocusable = true
            isClickable = true
            setBackgroundResource(R.drawable.bg_nav_item)
            setOnClickListener {
                if (adultMode) {
                    setAdultMode(false)
                    showSettings(focusTarget = "adult")
                } else {
                    askConfirm(
                        "Mode Dewasa",
                        "Konten dewasa hanya untuk yang sudah " +
                            "berumur 18 tahun ke atas.",
                        "Saya sudah berumur 18 tahun ke atas",
                        cancelLabel = "Pakai mode biasa saja",
                    ) {
                        setAdultMode(true)
                        showCatalog()
                    }
                }
            }
        }
        col.addView(adultRow)
        val leaveBtn = button("Keluar room", accent = true)
        leaveBtn.setOnClickListener {
            askConfirm(
                "Keluar room?",
                "Kamu akan keluar dari room $roomCode.",
                "Keluar",
            ) { leaveRoomManual() }
        }
        col.addView(
            leaveBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(24) },
        )
        val scroll = ScrollView(this).apply { addView(col) }
        rootCol.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        show(navShell("anda", rootCol))
        attachChatPanel()
        // Gambar ulang (ganti tampilan/mode) tidak melempar
        // fokus D-pad kembali ke tombol paling atas.
        when (focusTarget) {
            "nav" -> navBtn.requestFocus()
            "adult" -> adultRow.requestFocus()
            else -> if (isTv) copyBtn.requestFocus()
        }
    }

    /** Nyalakan/matikan Mode Dewasa: tiga lapis server kompak. */
    private fun setAdultMode(on: Boolean) {
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        // Pilihan kategori tersimpan per mode (browse:*:1 vs 0
        // seperti website): simpan kategori mode lama, muat
        // kategori mode baru. Chip dimuat ulang di showCatalog
        // dengan header mode dewasa saat aktif.
        prefs.edit()
            .putString(Logic.browseSectionPrefKey(adultMode), currentSection)
            .apply()
        adultSaved = on
        adultSessionConfirmed = on
        // Hasil async mode lama (detail/direct-play/sumber/
        // katalog/pencarian) tidak boleh tiba sesudah ganti mode:
        // konten dewasa bocor ke mode biasa lewat race klik.
        detailGeneration++
        sourcesGeneration++
        catalogGeneration++
        searchGeneration++
        playGeneration++
        // Cache detail/varian mode lama tidak dipakai mode
        // baru: detail dewasa tidak menyeberang ke mode biasa
        // (dan sebaliknya) lewat cache 5 menit.
        detailCache.clear()
        synchronized(variantCache) { variantCache.clear() }
        prefs.edit().putBoolean("adultSaved", on).apply()
        // Ganti mode: token visitor mode lama dibuang; mode
        // baru visitor-login ulang, token tidak menyeberang.
        mobile.clearTokens()
        api.sendAdultMode(on)
        currentSection = Logic.sectionForMode(
            prefs.getString(Logic.browseSectionPrefKey(on), "") ?: "",
            on,
        )
        if (!on) {
            // Bersihkan kategori dewasa + film dewasa yang jalan;
            // riwayat dewasa disaring dari tampilan mode biasa.
            if (nowAdult && player != null) {
                if (api.isHost) {
                    api.sendSync(
                        "stop",
                        JSONObject().put("position", 0).put("playing", false),
                    )
                }
                exitFullscreen()
                releasePlayer()
            }
            nowAdult = false
            // Residu detail dewasa tidak tertinggal di penyimpanan
            // sesudah mode dimatikan (TV bersama).
            if (prefs.getBoolean("detailAdult", false)) {
                val editor = prefs.edit()
                for (key in Logic.DETAIL_PREF_KEYS) editor.remove(key)
                editor.apply()
            }
            if (restoreDetail?.let { Logic.isAdultItem(it) } == true) {
                restoreDetail = null
            }
        }
    }

    // ---------- katalog ----------

    /** Isi kategori kata-cari: pencarian sinonim 2 halaman. */
    private fun adultCategoryItems(
        provider: String,
        section: String,
        keyword: String,
        page: Int
    ): List<CatalogItem> {
        val queries = Logic.adultCategoryQueries(section)
            .ifEmpty { listOf(keyword) }
        val hasil = ArrayList<CatalogItem>()
        var gagal = 0
        var total = 0
        for (q in queries) {
            for (pg in Logic.adultCategoryPages(page)) {
                total++
                runCatching { api.search(provider, q, pg) }
                    .onSuccess { hasil.addAll(it) }
                    .onFailure { gagal++ }
            }
        }
        check(gagal < total) { "provider $provider gagal" }
        return hasil
    }

    /**
     * Pekerjaan kategori waralaba: judul dicari satu-satu
     * menurut urutan cerita, dikelompokkan 6 judul per
     * pekerjaan supaya tidak membanjiri server. Server provider film
     * + perangkat (varian [Indonesian] menyatu bertanda
     * Dub Indonesia); judul tak ditemukan dilewati, bukan
     * kartu mati.
     */
    private fun franchiseJobs(section: String): List<() -> List<CatalogItem>> =
        Logic.franchiseTitles(section).chunked(6).map { chunk ->
            {
                val cards = ArrayList<CatalogItem>()
                for ((title, year) in chunk) {
                    val server = runCatching {
                        api.search(Logic.FILM_PROVIDER, title, 1)
                    }
                    val device = runCatching {
                        mobile.deviceSearch(title, 1)
                    }
                    if (server.isFailure && device.isFailure) {
                        throw server.exceptionOrNull()
                            ?: IllegalStateException("waralaba gagal")
                    }
                    val card = Logic.franchiseCard(
                        server.getOrDefault(emptyList()) +
                            device.getOrDefault(emptyList()),
                        title,
                        year
                    )
                    if (card != null) cards.add(card)
                }
                cards
            }
        }

    private fun showCatalog(restore: Boolean = false) {
        val instance = ++screenInstance
        screenKind = "catalog"
        clearAutoPlayChain()
        applyOrientation("catalog")
        if (roomCode.isNotEmpty()) saveSession("catalog")
        // Kategori mengikuti mode: pilihan tersimpan per mode,
        // kategori dewasa tidak terbawa ke mode biasa.
        currentSection = Logic.sectionForMode(
            getSharedPreferences("tasirin", MODE_PRIVATE)
                .getString(Logic.browseSectionPrefKey(adultMode), "")
                ?: currentSection,
            adultMode,
        )
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // Top bar ringkas ala website mobile: logo+judul kecil,
        // ikon cari 40dp, info room satu baris kecil di bawahnya
        // supaya poster naik (perintah pemilik 20:22 WIB).
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(2))
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_launcher)
                contentDescription = "Tasirin Streaming"
                isFocusable = true
                isClickable = true
                setBackgroundResource(R.drawable.bg_nav_item)
                setOnClickListener { stopAndHome() }
            },
            LinearLayout.LayoutParams(
                dp(Logic.HEADER_LOGO_DP), dp(Logic.HEADER_LOGO_DP),
            ).apply {
                marginEnd = dp(7)
            },
        )
        headerRow.addView(
            text("Tasirin Streaming", Logic.HEADER_TITLE_SP, bold = true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                isFocusable = true
                isClickable = true
                // Fokus D-pad judul terlihat (bingkai sama logo).
                setBackgroundResource(R.drawable.bg_nav_item)
                setPadding(dp(6), dp(4), dp(6), dp(4))
                setOnClickListener { stopAndHome() }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        // Header: judul kiri, ikon cari kanan. Gear kanan atas
        // dihapus atas perintah pemilik (terbaca matahari);
        // Pengaturan cukup lewat Anda di bar bawah, Chat juga
        // bar bawah, Keluar hanya di halaman Pengaturan.
        val searchIconBtn = iconButton(R.drawable.ic_nav_search, "Cari")
        headerRow.addView(searchIconBtn)
        header.addView(headerRow)
        val membersText = text(
            if (members.isEmpty()) "Room $roomCode"
            else "Room $roomCode · ${members.size} orang",
            Logic.HEADER_ROOM_SP, Color.rgb(154, 163, 178),
        ).apply { setPadding(0, dp(1), 0, 0) }
        membersView = membersText
        header.addView(membersText)
        col.addView(header)

        // Banner gabung nonton: penonton yang keluar player
        // ke katalog (atau baru gabung room yang sudah
        // memutar) memilih jelas: Gabung nonton masuk lagi
        // ke film host di posisi sync, atau Chat saja membuka
        // chat tanpa masuk player (katalog tetap, banner
        // tetap ada buat gabung berikutnya).
        val bannerText = text("", 15f, bold = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        roomBannerText = bannerText
        val joinWatchBtn = button("Gabung nonton", accent = true).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                val state = roomPlayingState ?: return@setOnClickListener
                followingRoom = true
                applyRemoteState(state)
            }
        }
        val chatOnlyBtn = button("Chat saja").apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                // Chat terbuka, katalog + banner tetap: jalan
                // gabung nonton tidak hilang.
                if (chatPanel == null) attachChatPanel()
                if (chatPanel?.visibility != View.VISIBLE) toggleChat()
            }
        }
        val bannerButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(
                joinWatchBtn,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply { marginEnd = dp(8) }
            )
            addView(
                chatOnlyBtn,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
            )
        }
        val bannerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_chip)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addView(bannerText)
            addView(
                bannerButtons,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            )
        }
        roomBannerBox = bannerBox
        col.addView(
            bannerBox,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                topMargin = dp(6)
                bottomMargin = dp(2)
            }
        )
        refreshRoomBanner()

        // Katalog tanpa kolom cari permanen ala website: ikon
        // cari / bar bawah Cari membuka layar pencarian penuh.
        searchIconBtn.setOnClickListener { showSearch() }

        val chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(chipsRow)
            setPadding(dp(16), dp(3), dp(16), dp(3))
        }
        col.addView(chipsScroll)

        val status = text("Memuat katalog…", 13f, Color.rgb(154, 163, 178)).apply {
            setPadding(dp(16), dp(2), dp(8), dp(2))
        }
        statusView = status
        var retryAction: (() -> Unit)? = null
        val retryCatalogBtn = button("Coba lagi", accent = true).apply {
            visibility = View.GONE
            setOnClickListener { retryAction?.invoke() }
        }
        // Status + Coba lagi sebaris: gagal sebagian cukup
        // catatan kecil + tombol kecil, katalog tetap utama.
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val statusParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        statusRow.addView(status, statusParams)
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val retryParams = LinearLayout.LayoutParams(wrap, wrap).apply { marginEnd = dp(16) }
        statusRow.addView(retryCatalogBtn, retryParams)
        col.addView(statusRow)

        val grid = RecyclerView(this)
        gridWidthDp = screenWidthDp()
        val span = Logic.catalogSpan(isTv, gridWidthDp)
        gridSpan = span
        val layoutManager = GridLayoutManager(this, span)
        grid.layoutManager = layoutManager
        // Ringan STB/HP kentang: tanpa animasi item (notify
        // penuh tidak menganimasikan ratusan kartu) dan ukuran
        // grid tetap (weight), RecyclerView tidak mengukur ulang.
        grid.itemAnimator = null
        grid.setHasFixedSize(true)
        grid.setPadding(dp(8), dp(4), dp(8), dp(28))
        grid.clipToPadding = false
        val adapter = CatalogAdapter { item ->
            if (Logic.isAdultProvider(item.provider)) directPlay(item)
            else openDetail(item)
        }
        catalogAdapter = adapter
        grid.adapter = adapter
        // Thumbnail dewasa lebar 1 kolom penuh di bawah poster.
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (adapter.isWide(position)) {
                    Logic.wideSpanSize(isTv, span)
                } else {
                    1
                }
        }
        col.addView(
            grid,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            ),
        )
        show(navShell("beranda", col))
        attachChatPanel()

        // Snapshot section/mode/query saat mulai fetch: klik
        // kategori lain di tengah jalan tidak mengubah fetch
        // yang sedang berjalan (race section-vs-pencarian).
        fun fetchPage(
            page: Int, section: String, adult: Boolean,
        ): FetchResult {
            // Paralel: satu provider gagal (mis. sertifikat
            // R34) tidak mengosongkan provider lain.
            val jobs = ArrayList<() -> List<CatalogItem>>()
            if (adult) {
                // Mode Dewasa persis website: upstream masuk
                // katalog dewasa dari perangkat (Midnight
                // tabId=9 / pencarian dewasa), BUKAN film normal
                // server; thumbnail provider dewasa dari server.
                val parsedSection = Logic.parseAdultSection(section)
                val keyword = Logic.adultKeyword(section)
                val adultFeedCode = Logic.feedSectionCode(section)
                // Sekali saja dari perangkat: katalog dewasa
                // provider film (provider web lama dihapus 0.1.76).
                for (provider in if (parsedSection == null) {
                    listOf(Logic.FILM_PROVIDER)
                } else emptyList()) {
                    jobs.add {
                        if (keyword == null) {
                            mobile.adultCatalog(page, provider, adultFeedCode)
                        } else {
                            // Pencarian dewasa perangkat gagal tidak
                            // boleh jadi "sebagian sumber gagal"
                            // permanen (log server 07:38 semua 200):
                            // cadangan katalog Midnight disaring ketat.
                            runCatching {
                                mobile.adultSearch(keyword, page, provider)
                            }.getOrElse {
                                val midnight =
                                    mobile.adultCatalog(page, provider)
                                Logic.filterAdultCategoryStrict(midnight, section)
                            }
                        }
                    }
                }
                for (provider in Logic.ADULT_PROVIDERS) {
                    jobs.add {
                        val items = when {
                            adultFeedCode.isNotEmpty() -> emptyList()
                            parsedSection != null ->
                                if (parsedSection.first == provider) {
                                    api.home(provider, parsedSection.second, page)
                                } else emptyList()
                            keyword == null ->
                                api.home(provider, "", page)
                            else -> adultCategoryItems(provider, section, keyword, page)
                        }
                        // Kategori kata-cari wajib relevan:
                        // hasil generik provider (mis. XVD umum
                        // di chip Hentai) dibuang, bukan
                        // ditampilkan sebagai pengganti.
                        Logic.filterAdultCategory(items, section)
                    }
                }
            } else if (Logic.isFranchiseSection(section)) {
                jobs.addAll(franchiseJobs(section))
            } else {
                // Feed beranda langsung provider dari perangkat
                // (etalase upstream hari ini, sinkron harian):
                // Semua/modul feed:* dulu, kosong/gagal jatuh
                // server; section genre/negara tetap server.
                val feedCode = Logic.feedSectionCode(section)
                jobs.add {
                    if (section.isEmpty() || feedCode.isNotEmpty()) {
                        val feed = runCatching {
                            mobile.normalCatalog(page, Logic.FILM_PROVIDER, feedCode)
                        }.getOrDefault(emptyList())
                        if (feed.isNotEmpty()) {
                            feed
                        } else {
                            api.home(Logic.FILM_PROVIDER, section, page)
                        }
                    } else {
                        api.home(Logic.FILM_PROVIDER, section, page)
                    }
                }
            }
            return parallelItems(jobs)
        }

        var loadMoreRef: (() -> Unit)? = null
        var rawItems: List<CatalogItem> = emptyList()
        var rerenderFeedChips: (() -> Unit)? = null
        var lastGenreSections: List<Pair<String, String>> = emptyList()
        fun loadFirst() {
            catalogPage = 1
            catalogEnded = false
            catalogLoading = true
            val generation = ++catalogGeneration
            setStatus("Memuat katalog…")
            retryCatalogBtn.visibility = View.GONE
            val section = currentSection
            val adult = adultMode
            runIo {
                val result = fetchPage(1, section, adult)
                val merged = Logic.mergeCatalog(result.pages)
                postUi {
                    if (!Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, catalogGeneration,
                        )
                    ) {
                        return@postUi
                    }
                    catalogLoading = false
                    clogHasil(
                        "katalog", result.roomGate,
                        result.hadError, merged.size
                    )
                    if (result.roomGate ||
                        Logic.shouldRetryAfterRejoin(merged.size, api.joined)
                    ) {
                        pendingAfterRejoin = {
                            if (screenKind == "catalog" &&
                                instance == screenInstance
                            ) loadFirst()
                        }
                        scheduleRejoin(immediate = true)
                    }
                    catalogEnded = Logic.isFranchiseSection(section) ||
                        (merged.isEmpty() && !result.hadError)
                    rawItems = merged
                    adapter.submit(
                        if (Logic.isFranchiseSection(section)) {
                            merged
                        } else {
                            Logic.orderCatalog(merged, adult)
                        }
                    )
                    cachedCatalogItems = merged
                    cachedCatalogDay = Logic.jakartaDayKey(
                        System.currentTimeMillis()
                    )
                    cachedCatalogAt = System.currentTimeMillis()
                    cachedCatalogPage = 1
                    cachedCatalogEnded = catalogEnded
                    cachedCatalogSection = section
                    cachedCatalogAdult = adult
                    if (merged.isEmpty() && result.hadError) {
                        // Error ditampilkan sebagai error, bukan
                        // "katalog kosong" tanpa jalan coba lagi.
                        setStatus(Logic.NETWORK_ERROR)
                        retryAction = { loadFirst() }
                        styleRetry(retryCatalogBtn, 0, true)
                    } else {
                        val label = if (merged.isEmpty()) {
                            "Katalog kosong, coba lagi."
                        } else {
                            Logic.catalogStatusLabel(merged.size, adult, section)
                        }
                        setStatus(Logic.statusAfterSuccess(
                            if (result.hadError && merged.isNotEmpty()) {
                                "$label · sebagian sumber gagal"
                            } else label,
                        ))
                        if (merged.isEmpty()) {
                            // "Katalog kosong, coba lagi" wajib
                            // punya tombolnya, bukan teks saja.
                            retryAction = { loadFirst() }
                            styleRetry(retryCatalogBtn, 0, true)
                        } else if (result.hadError) {
                            retryAction = { loadFirst() }
                            styleRetry(retryCatalogBtn, merged.size, true)
                        }
                        grid.post {
                            val lm = grid.layoutManager as? GridLayoutManager
                            if (lm != null && Logic.shouldLoadMore(
                                    lm.findLastVisibleItemPosition(),
                                    adapter.itemCount, catalogLoading,
                                    catalogEnded,
                                )
                            ) loadMoreRef?.invoke()
                        }
                    }
                    // Chip modul feed terisi fetch katalog ini:
                    // render ulang supaya etalase hari ini
                    // muncul di cold start, bukan sesudah pindah layar.
                    rerenderFeedChips?.invoke()
                    if (isTv && currentFocus == null) {
                        grid.post { grid.getChildAt(0)?.requestFocus() }
                    }
                }
            }
        }

        fun loadMore(retryPage: Int? = null) {
            if (catalogLoading) return
            if (catalogEnded && retryPage == null) return
            catalogLoading = true
            val next = retryPage ?: (catalogPage + 1)
            val section = currentSection
            val adult = adultMode
            val generation = catalogGeneration
            setStatus("Memuat lagi…")
            runIo {
                val result = fetchPage(next, section, adult)
                postUi {
                    if (!Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, catalogGeneration,
                        )
                    ) {
                        return@postUi
                    }
                    catalogLoading = false
                    val before = rawItems
                    val merged = Logic.appendCatalog(before, result.pages)
                    if (result.roomGate) {
                        pendingAfterRejoin = {
                            if (screenKind == "catalog" &&
                                instance == screenInstance
                            ) loadMore(next)
                        }
                        scheduleRejoin(immediate = true)
                    }
                    when (Logic.paginationOutcome(
                        before.size, merged.size, result.hadError,
                    )) {
                        "retry" -> {
                            setStatus("Gagal memuat lagi. Coba lagi.")
                            retryAction = { loadMore(next) }
                            styleRetry(retryCatalogBtn, before.size, true)
                        }
                        "ended" -> {
                            catalogEnded = true
                            cachedCatalogEnded = true
                            retryCatalogBtn.visibility = View.GONE
                            setStatus("${before.size} judul · sudah semua")
                        }
                        else -> {
                            catalogPage = maxOf(catalogPage, next)
                            rawItems = merged
                            adapter.submit(
                                if (Logic.isFranchiseSection(section)) {
                                    merged
                                } else {
                                    Logic.orderCatalog(merged, adult)
                                }
                            )
                            cachedCatalogItems = merged
                            cachedCatalogPage = catalogPage
                            cachedCatalogEnded = false
                            val label = Logic.catalogStatusLabel(
                                merged.size, adult, section,
                            )
                            if (result.hadError) {
                                setStatus(
                                    "$label · sebagian sumber gagal",
                                )
                                retryAction = { loadMore(next) }
                                styleRetry(retryCatalogBtn, merged.size, true)
                            } else {
                                retryCatalogBtn.visibility = View.GONE
                                setStatus(label)
                                grid.post {
                                    val lm = grid.layoutManager
                                        as? GridLayoutManager
                                    if (lm != null &&
                                        Logic.shouldLoadMore(
                                            lm.findLastVisibleItemPosition(),
                                            adapter.itemCount,
                                            catalogLoading, catalogEnded,
                                        )
                                    ) loadMore()
                                }
                            }
                        }
                    }
                }
            }
        }

        loadMoreRef = { loadMore() }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lm = recyclerView.layoutManager as? GridLayoutManager
                    ?: return
                cachedCatalogScroll = lm.findFirstVisibleItemPosition()
                if (Logic.shouldLoadMore(
                        lm.findLastVisibleItemPosition(),
                        adapter.itemCount, catalogLoading, catalogEnded,
                    )
                ) loadMore()
            }
        })

        fun loadHome(section: String = "") {
            currentSection = Logic.sectionForMode(section, adultMode)
            // Pilihan kategori tersimpan per mode.
            getSharedPreferences("tasirin", MODE_PRIVATE).edit()
                .putString(Logic.browseSectionPrefKey(adultMode), currentSection)
                .apply()
            loadFirst()
        }
        // Chip mengikuti mode persis website: mode dewasa chip
        // dewasa tampil seketika (Semua/Midnight/Hentai/dst),
        // section provider dewasa menyusul; chip normal tidak
        // pernah tampil di mode dewasa, begitu juga sebaliknya.
        var renderedChips: List<Pair<String, String>>? = null
        var renderedSection: String? = null
        fun renderChips(chips: List<Pair<String, String>>) {
            // Panggilan async beruntun dengan chip+pilihan sama
            // tidak membangun ulang puluhan tombol (jank+fokus).
            if (chips == renderedChips &&
                currentSection == renderedSection &&
                chipsRow.childCount == chips.size
            ) {
                return
            }
            renderedChips = chips
            renderedSection = currentSection
            // Chip async mengganti baris: fokus D-pad yang ada
            // di chip tidak hilang ke null.
            val focusedIndex = (0 until chipsRow.childCount)
                .firstOrNull { chipsRow.getChildAt(it).hasFocus() }
            chipsRow.removeAllViews()
            val buttons = ArrayList<Button>()
            for ((key, name) in chips) {
                val chip = chip(name, selected = key == currentSection)
                chip.setOnClickListener {
                    buttons.forEach { it.isSelected = it == chip }
                    loadHome(key)
                }
                buttons.add(chip)
                chipsRow.addView(chip, chipParams())
            }
            val selectedChip = buttons.firstOrNull { it.isSelected }
            // Kategori tersimpan jauh di kanan tidak boleh
            // terpilih tapi tak terlihat saat layar dibuka.
            if (focusedIndex == null) {
                scrollChipIntoView(chipsScroll, selectedChip)
            } else {
                // Chip async tiba: fokus tetap di chip yang
                // sedang dinavigasi, tidak loncat ke terpilih.
                buttons.getOrNull(
                    focusedIndex.coerceAtMost(buttons.lastIndex)
                )?.requestFocus()
            }
        }
        if (adultMode) {
            var adultProviderChips: List<Pair<String, String>> =
                emptyList()
            renderChips(
                Logic.adultChips(emptyList(), mobile.adultFeedSections)
            )
            rerenderFeedChips = {
                val feedReady = adultMode &&
                    mobile.adultFeedSections.isNotEmpty()
                if (screenKind == "catalog" && feedReady &&
                    instance == screenInstance
                ) {
                    renderChips(
                        Logic.adultChips(
                            adultProviderChips,
                            mobile.adultFeedSections,
                        ).take(Api.MAX_SECTIONS)
                    )
                }
            }
            runIo {
                val byProvider = Logic.ADULT_PROVIDERS.associateWith { provider ->
                    runCatching { api.sections(provider) }
                        .getOrDefault(emptyList())
                }
                // Chip section ber-prefix provider: kunci sama
                // antar-provider tidak bertabrakan/terbuang.
                adultProviderChips =
                    Logic.ADULT_PROVIDERS.flatMap { provider ->
                        byProvider[provider].orEmpty().map { (key, name) ->
                            Logic.adultSectionKey(provider, key) to
                                listOf(
                                    Logic.providerInitial(provider),
                                    name
                                ).filter { it.isNotEmpty() }
                                    .joinToString(" ")
                        }
                    }
                val merged = Logic.adultChips(
                    adultProviderChips,
                    mobile.adultFeedSections,
                )
                postUi {
                    if (screenKind == "catalog" && adultMode &&
                        instance == screenInstance
                    ) {
                        renderChips(merged.take(Api.MAX_SECTIONS))
                    }
                }
            }
        } else {
            renderChips(
                listOf("" to "Semua") + mobile.feedSections +
                    Logic.FRANCHISE_CHIPS
            )
            rerenderFeedChips = {
                val stillCatalog = screenKind == "catalog" &&
                    instance == screenInstance
                val feedReady = !adultMode &&
                    mobile.feedSections.isNotEmpty()
                if (stillCatalog && feedReady) {
                    renderChips(
                        listOf("" to "Semua") + mobile.feedSections +
                            Logic.FRANCHISE_CHIPS + lastGenreSections
                    )
                }
            }
            runIo {
                val sections = runCatching { api.sections(Logic.FILM_PROVIDER) }
                    .getOrDefault(emptyList())
                lastGenreSections = sections.take(20)
                postUi {
                    if (screenKind == "catalog" && !adultMode &&
                        instance == screenInstance
                    ) {
                        renderChips(
                            listOf("" to "Semua") + mobile.feedSections +
                                Logic.FRANCHISE_CHIPS + lastGenreSections
                        )
                    }
                }
            }
        }
        val cacheFresh = Logic.catalogCacheFresh(
            cachedCatalogDay,
            cachedCatalogAt,
            System.currentTimeMillis()
        )
        val restoreCache = restore &&
            cachedCatalogItems.isNotEmpty() &&
            cachedCatalogSection == currentSection &&
            cachedCatalogAdult == adultMode &&
            cacheFresh
        if (restoreCache) {
            // Kembali dari detail/pencarian: katalog, halaman,
            // dan posisi scroll dipulihkan, bukan halaman 1 lagi.
            catalogPage = cachedCatalogPage
            catalogEnded = cachedCatalogEnded
            catalogLoading = false
            rawItems = cachedCatalogItems
            adapter.submit(
                if (Logic.isFranchiseSection(cachedCatalogSection)) {
                    cachedCatalogItems
                } else {
                    Logic.orderCatalog(cachedCatalogItems, adultMode)
                }
            )
            setStatus(
                Logic.catalogStatusLabel(
                    cachedCatalogItems.size, adultMode, currentSection,
                ),
            )
            grid.post {
                (grid.layoutManager as? GridLayoutManager)
                    ?.scrollToPositionWithOffset(cachedCatalogScroll, 0)
                if (isTv && currentFocus == null) {
                    grid.post { grid.getChildAt(0)?.requestFocus() }
                }
            }
        } else {
            loadHome(currentSection)
        }
    }

    private inner class CatalogAdapter(
        val onClick: (CatalogItem) -> Unit,
    ) : RecyclerView.Adapter<CatalogAdapter.Holder>() {
        private var items: List<CatalogItem> = emptyList()
        private var recycler: RecyclerView? = null

        override fun onAttachedToRecyclerView(rv: RecyclerView) {
            recycler = rv
        }

        override fun onDetachedFromRecyclerView(rv: RecyclerView) {
            if (recycler == rv) recycler = null
        }

        fun submit(list: List<CatalogItem>) {
            // Halaman berikut yang menempel di belakang cukup
            // diberitahu sebagai sisipan: scroll dan fokus
            // D-pad tidak loncat seperti notifyDataSetChanged.
            val old = items
            val appended = list.size > old.size &&
                old.indices.all { old[it] == list[it] }
            // Urutan tampil mode dewasa menyisipkan thumbnail
            // baru di tengah: notify penuh tidak boleh membuang
            // fokus D-pad ke null (tekan berikut loncat ke atas).
            val rv = recycler
            val focusedPos = rv?.focusedChild?.let {
                rv.getChildAdapterPosition(it)
            } ?: RecyclerView.NO_POSITION
            items = list
            if (appended) {
                notifyItemRangeInserted(old.size, list.size - old.size)
            } else {
                notifyDataSetChanged()
                if (rv != null && focusedPos != RecyclerView.NO_POSITION) {
                    rv.post {
                        if (rv.focusedChild == null) {
                            rv.findViewHolderForAdapterPosition(
                                focusedPos.coerceAtMost(items.size - 1),
                            )?.itemView?.requestFocus()
                        }
                    }
                }
            }
        }

        fun currentItems(): List<CatalogItem> = items

        fun isWide(position: Int): Boolean =
            items.getOrNull(position)?.let {
                Logic.isAdultProvider(it.provider)
            } == true

        inner class Holder(val view: LinearLayout) : RecyclerView.ViewHolder(view) {
            val poster: ImageView = view.getChildAt(0) as ImageView
            val title: TextView = view.getChildAt(1) as TextView
            val meta: TextView = view.getChildAt(2) as TextView
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val col = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                isClickable = true
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(6), dp(6), dp(6), dp(8))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            }
            val poster = WideThumbView(parent.context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.rgb(35, 41, 54))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            col.addView(poster)
            col.addView(text("", 13f, bold = true).apply {
                // Judul panjang dipotong elipsis, bukan dipecah
                // tengah kata (screenshot pemilik: "Wednesda y").
                // Tinggi tetap 2 baris: kartu satu baris tidak
                // membuat baris grid bergerigi.
                maxLines = 2
                minLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            })
            val metaView = text("", 12f, Color.rgb(154, 163, 178)).apply {
                // Meta satu baris elipsis ala website, tidak
                // melipat 2-3 baris di kolom poster sempit.
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            col.addView(metaView)
            val holder = Holder(col)
            // Listener sekali per holder, bukan alokasi tiap
            // bind saat scroll; posisi dibaca saat klik.
            col.setOnClickListener {
                items.getOrNull(holder.bindingAdapterPosition)
                    ?.let(onClick)
            }
            return holder
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.title.text = Logic.cardTitle(item)
            // Kartu dewasa: durasi + inisial sumber saja, sama
            // website. Film: tahun + inisial + rating.
            val wide = Logic.isAdultProvider(item.provider)
            holder.meta.text = if (wide) {
                listOf(item.year, Logic.providerInitial(item.provider))
                    .filter { it.isNotEmpty() }.joinToString(" · ")
            } else {
                listOf(
                    Logic.cardDubLabel(item),
                    item.year,
                    Logic.providerInitial(item.provider),
                    if (item.rating.isNotEmpty()) "★ ${item.rating}" else ""
                ).filter { it.isNotEmpty() }.joinToString(" · ")
            }
            // Thumbnail dewasa lebar persis 16:9 dari lebar kartu
            // (dulu dikunci 190dp: terlalu tinggi + bilah hitam,
            // screenshot pemilik 2026-12-29 20:06 WIB), poster
            // film tegak tetap.
            // LayoutParams poster sudah MATCH_PARENT/WRAP sejak
            // holder dibuat; wide hanya mengubah ukuran ukur.
            (holder.poster as WideThumbView).wide = wide
            loadPoster(holder.poster, item.poster, wide)
        }
    }

    private fun loadPoster(
        view: ImageView,
        poster: String,
        wide: Boolean = false,
        minWidthDp: Int = 0,
    ) {
        val url = Logic.posterUrl(poster)
        // Bind ulang poster yang sama (notify penuh/scroll
        // balik) tidak membatalkan & memuat ulang bitmap yang
        // sudah tampil: kedip dan decode berulang di STB.
        val tag = "$wide|$minWidthDp|$url"
        if (url.isNotEmpty() && view.tag == tag &&
            view.drawable != null
        ) {
            return
        }
        view.tag = tag
        // Batalkan request Glide holder daur ulang: poster film
        // lama tidak menempel ke kartu baru berposter kosong.
        Glide.with(view).clear(view)
        view.setImageDrawable(null)
        if (url.isEmpty()) return
        val headers = LazyHeaders.Builder()
        // Token hanya ke server sendiri, tidak ke host asing.
        if (Logic.isServerUrl(url)) {
            if (api.roomToken.isNotEmpty()) {
                headers.addHeader(S.H_ROOM, api.roomToken)
            }
            if (api.posterToken.isNotEmpty()) {
                headers.addHeader(S.H_POSTER, api.posterToken)
            }
            if (adultMode) headers.addHeader(S.H_ADULT, "1")
        }
        val glideUrl = GlideUrl(url, headers.build())
        // Decode mengikuti lebar kartu nyata (2x), bukan tetap
        // 320x480dp yang jadi bitmap raksasa di density tinggi.
        val widthDp = if (gridWidthDp > 0) gridWidthDp else screenWidthDp()
        val span = if (gridSpan > 0) gridSpan else Logic.catalogSpan(isTv, widthDp)
        val (gridW, gridH) = Logic.posterDecodeDp(wide, isTv, widthDp, span)
        // Poster detail 120dp lebih lebar dari kartu grid:
        // decode jangan di bawah lebar tampilnya (buram).
        val decodeW = maxOf(gridW, minWidthDp)
        val decodeH = if (decodeW == gridW) {
            gridH
        } else {
            decodeW * Logic.POSTER_RATIO_NUM / Logic.POSTER_RATIO_DEN
        }
        if (wide) {
            // Thumbnail dewasa sumber sering ber bilah hitam
            // kiri-kanan tertanam; potong tengah 82% lebar dulu
            // lalu centerCrop 16:9 supaya penuh tanpa bilah.
            Glide.with(view).load(glideUrl)
                .override(dp(decodeW), dp(decodeH))
                .transform(
                    CropCenterWidth(0.82f),
                    com.bumptech.glide.load.resource.bitmap.CenterCrop(),
                )
                .into(view)
        } else {
            Glide.with(view).load(glideUrl)
                .override(dp(decodeW), dp(decodeH))
                .centerCrop().into(view)
        }
    }

    // ---------- detail + sumber ----------

    /**
     * Detail server dilengkapi detail perangkat bila
     * episode/dub kosong, paritas fallback browser website.
     * Attack on Titan 2026-12-31: detail server count 0,
     * aplikasi meminta sumber se0/ep0 count 0 dan Dub
     * Indonesia tidak pernah tampil. Gagal perangkat =
     * detail server apa adanya, bukan layar kosong baru.
     */
    private fun enrichDetail(detail: Api.Detail): Api.Detail {
        var result = detail
        if (!Logic.isAdultProvider(detail.item.provider) &&
            Logic.needsDeviceDetail(
                detail.item.type, detail.episodes, detail.dubs,
            )
        ) {
            val device = runCatching {
                mobile.deviceDetail(
                    detail.item.id,
                    Logic.isAdultItem(detail.item),
                )
            }.getOrNull()
            if (device != null) {
                val episodes = detail.episodes
                    .ifEmpty { device.episodes }
                result = Api.Detail(
                    detail.item.copy(
                        type = if (episodes.size > 1) {
                            "series"
                        } else {
                            device.type
                        },
                    ),
                    detail.description,
                    detail.country,
                    episodes,
                    Logic.mergeDubs(detail.dubs, device.dubs),
                )
            }
        }
        return result
    }

    /**
     * Kandidat varian judul sama dari semua jalur: provider
     * provider film, kata polos +
     * "[indonesian]", server + pencarian perangkat. Bukti
     * 2026-12-31: pencarian polos server tidak memuat series
     * utama Attack on Titan dan varian provider sendiri
     * tidak pernah dicari, jadi detail S4-only tidak punya
     * jalan ke S1-S3. Gagal satu jalur senyap, jalur lain
     * tetap; hasil kosong karena error tidak di-cache.
     */
    private fun variantCandidates(reference: CatalogItem): List<CatalogItem> {
        val cacheKey = Logic.variantTitleKey(reference.title) +
            "|" + reference.type + "|" + reference.year +
            "|" + adultMode
        synchronized(variantCache) {
            variantCache[cacheKey]?.let { return it }
        }
        val plain = Logic.cardTitle(reference)
        // Penanda chunk dibuang dari kata cari utama
        // ("S16-S30" -> polos, selaras website): kata
        // berpenanda tidak mengembalikan subject polos/
        // chunk sama sekali (var-0 log v0.1.54). Kata
        // asli tetap dicoba sesudahnya.
        val stripped = Logic.variantSearchTitle(plain)
        val indoQuery = Logic.indonesianSearchQuery(stripped)
            .ifEmpty { "$stripped [indonesian]" }
        val queries = listOf(stripped, plain, indoQuery)
            .distinct()
        val jobs = ArrayList<() -> List<CatalogItem>>()
        for (provider in listOf(Logic.FILM_PROVIDER)) {
            for (query in queries) {
                jobs.add { api.search(provider, query, 1) }
            }
        }
        for (query in queries) {
            jobs.add {
                runCatching { mobile.deviceSearch(query, 1) }
                    .getOrElse { emptyList() }
            }
        }
        val result = parallelItems(jobs)
        val matches = Logic.selectVariantMatches(
            reference,
            // Varian dewasa tidak masuk detail judul biasa,
            // termasuk saat Mode Dewasa menyala.
            result.pages.flatten().filter {
                !it.adult && !Logic.isAdultProvider(it.provider)
            },
            excludeIds = emptySet(),
            max = Logic.MAX_VARIANT_FALLBACK
        )
        if (matches.isNotEmpty() || !result.hadError) {
            synchronized(variantCache) {
                if (variantCache.size >= 24) variantCache.clear()
                variantCache[cacheKey] = matches
            }
        }
        return matches
    }

    /** Detail satu varian; server gagal -> perangkat. */
    private fun fetchVariantDetail(match: CatalogItem, reference: CatalogItem): Api.Detail? {
        val fromServer = runCatching {
            enrichDetail(
                api.detail(
                    match.provider,
                    match.detailPath,
                    knownAdult = Logic.isAdultItem(match),
                    id = match.id
                )
            )
        }.getOrNull()
        val detail = fromServer ?: runCatching {
            if (Logic.isAdultProvider(match.provider)) {
                null
            } else {
                mobile.deviceDetail(
                    match.id,
                    Logic.isAdultItem(match)
                )?.let { device ->
                    Api.Detail(
                        match.copy(type = device.type),
                        "",
                        "",
                        device.episodes,
                        device.dubs
                    )
                }
            }
        }.getOrNull() ?: return null
        // DetailPath slug bisa menunjuk judul lain: hanya
        // subject yang sama atau varian judul sama yang
        // boleh masuk gabungan.
        return detail.takeIf {
            it.item.id == match.id ||
                Logic.isVariantOf(reference, it.item)
        }
    }

    /**
     * Detail digabung semua varian judul sama satu judul
     * (pemilik 2026-12-31 10:10): episode urut S1 dulu,
     * dub semua subject per-season ikut, wakil metadata
     * terlengkap. Tanda Dub Indonesia detail hanya dari
     * dub rank0 nyata; subject terbukti "Indonesian sub"
     * tampil Sub Indonesia, bukan Dub. Mode/judul dewasa
     * tidak digabung lintas judul generik.
     */
    private fun mergeVariantDetails(detail: Api.Detail, clicked: CatalogItem): Api.Detail {
        val adult = Logic.isAdultItem(detail.item) ||
            Logic.isAdultItem(clicked)
        val needsMerge = Logic.needsVariantMerge(
            detail.item,
            detail.episodes,
            detail.dubs
        )
        return when {
            adult -> detail
            !needsMerge && !Logic.hasIndonesianDub(clicked) ->
                correctedHealthyDetail(detail)
            else -> mergedVariantDetail(detail, clicked)
        }
    }

    // Film sehat: cukup koreksi tanda dub dari dub yang
    // terbukti, tanpa pencarian varian.
    private fun correctedHealthyDetail(detail: Api.Detail): Api.Detail {
        val proven = detail.dubs.any {
            Logic.dubRank(it.label) == 0
        }
        return if (detail.dubs.isNotEmpty() &&
            detail.item.indonesianDub != proven
        ) {
            detail.copy(
                item = detail.item.copy(indonesianDub = proven)
            )
        } else {
            detail
        }
    }

    // Gabung detail sendiri + detail semua varian judul
    // sama (maks 6, paralel); dub belum diketahui sama
    // sekali mempertahankan tanda kartu yang diklik.
    private fun mergedVariantDetail(detail: Api.Detail, clicked: CatalogItem): Api.Detail {
        val matches = Logic.selectVariantMatches(
            detail.item,
            variantCandidates(detail.item),
            excludeIds = setOf(detail.item.id)
        )
        val variantParts = matches.map { match ->
            submitIo { fetchVariantDetail(match, detail.item) }
        }.mapNotNull { future ->
            runCatching { future.get() }.getOrNull()
        }.map { variant ->
            DetailParts(
                variant.item,
                variant.description,
                variant.country,
                variant.episodes,
                variant.dubs
            )
        }
        val own = DetailParts(
            detail.item,
            detail.description,
            detail.country,
            detail.episodes,
            detail.dubs
        )
        val merged = Logic.mergedDetailParts(
            listOf(own) + variantParts
        )
        val item = if (merged.dubs.isEmpty() &&
            Logic.hasIndonesianDub(clicked) &&
            !merged.item.indonesianDub
        ) {
            merged.item.copy(indonesianDub = true)
        } else {
            merged.item
        }
        return Api.Detail(
            item,
            merged.description,
            merged.country,
            merged.episodes,
            merged.dubs
        )
    }

    private fun fetchDetail(item: CatalogItem): Api.Detail = try {
        mergeVariantDetails(
            enrichDetail(
                api.detail(
                    item.provider,
                    item.detailPath,
                    knownAdult = Logic.isAdultItem(item),
                    id = item.id
                )
            ),
            item
        )
    } catch (e: Api.RoomGateException) {
        throw e
    } catch (e: Exception) {
        // Detail server gagal total: detail perangkat dulu
        // sebelum error tampil, sama website.
        deviceDetailFallback(item, e)
    }

    // Detail perangkat cadangan; provider dewasa atau
    // perangkat gagal = error asal diteruskan.
    private fun deviceDetailFallback(item: CatalogItem, cause: Exception): Api.Detail {
        if (Logic.isAdultProvider(item.provider)) throw cause
        val device = runCatching {
            mobile.deviceDetail(item.id, Logic.isAdultItem(item))
        }.getOrNull() ?: throw cause
        return mergeVariantDetails(
            Api.Detail(
                item.copy(type = device.type),
                "",
                "",
                device.episodes,
                device.dubs
            ),
            item
        )
    }

    @Suppress("LongMethod")
    /** Kerangka detail seketika: poster/judul dari kartu. */
    private fun showDetailSkeleton(item: CatalogItem) {
        ++screenInstance
        screenKind = "detail"
        applyOrientation("detail")
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        val back = button("‹ Kembali")
        back.setOnClickListener { backFromDetail() }
        col.addView(back)
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        val poster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(120), dp(180))
        }
        loadPoster(poster, item.poster, minWidthDp = 120)
        titleRow.addView(poster)
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, 0, 0)
        }
        info.addView(text(Logic.cardTitle(item), 24f, bold = true))
        val meta = listOf(
            item.year,
            item.genre,
            if (item.rating.isNotEmpty()) "★ ${item.rating}" else "",
            Logic.providerInitial(item.provider)
        ).filter { it.isNotEmpty() }.joinToString(" · ")
        if (meta.isNotEmpty()) {
            val metaView = text(meta, 14f, Color.rgb(154, 163, 178))
            metaView.setPadding(0, dp(6), 0, 0)
            info.addView(metaView)
        }
        titleRow.addView(
            info,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        col.addView(titleRow)
        val status = text(
            "Memuat detail…",
            14f,
            Color.rgb(154, 163, 178)
        )
        status.setPadding(0, dp(16), 0, dp(6))
        statusView = status
        col.addView(status)
        val progress = ProgressBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        detailSkeletonProgress = progress
        col.addView(progress)
        // Error detail: spinner berhenti + jalan coba lagi,
        // bukan kerangka berputar selamanya tanpa tombol.
        val retryDetail = button("Coba lagi", accent = true).apply {
            visibility = View.GONE
            setOnClickListener { openDetail(item) }
        }
        detailSkeletonRetry = retryDetail
        col.addView(
            retryDetail,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        val sourcesTitle = text("Sumber putar", 16f, bold = true)
        sourcesTitle.setPadding(0, dp(16), 0, dp(6))
        col.addView(sourcesTitle)
        col.addView(
            text(
                "Sumber dimuat sesudah detail…",
                14f,
                Color.rgb(154, 163, 178)
            )
        )
        val scroll = ScrollView(this).apply { addView(col) }
        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        rootCol.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        show(navShell(detailNavActive(), rootCol))
        attachChatPanel()
        back.requestFocus()
    }

    private fun detailNavActive(): String = when (detailOrigin) {
        "search" -> "cari"
        "history" -> "riwayat"
        "settings" -> "anda"
        else -> "beranda"
    }

    private fun backFromDetail() {
        when (detailOrigin) {
            "search" -> showSearch(lastSearchQuery)
            "history" -> showHistory()
            "settings" -> showSettings()
            else -> showCatalog(restore = true)
        }
    }

    private fun openDetail(item: CatalogItem) {
        if (screenKind in setOf("catalog", "search", "history", "settings")) {
            detailOrigin = screenKind
        }
        // Alternatif/riwayat dewasa tidak dibuka di mode biasa.
        if (Logic.isAdultItem(item) && !adultMode) {
            toast("Judul ini hanya tampil di Mode Dewasa.")
            return
        }
        // Responsif (pemilik 2026-12-31): kerangka detail
        // poster+judul tampil seketika saat poster diklik,
        // detail penuh + sumber menyusul di latar.
        val generation = ++detailGeneration
        val cacheKey = Logic.detailCacheKey(item, adultMode)
        val cached = detailCache[cacheKey]
            ?.takeIf { System.currentTimeMillis() - it.first < DETAIL_CACHE_MS }
            ?.second
            ?.takeIf {
                Logic.cachedDetailMatches(item, it.item, adultMode)
            }
        if (cached != null) {
            clogDetail(
                "ok", item.provider, cached.episodes.size, "cache"
            )
            showDetail(cached)
            return
        }
        clogDetail("mulai", item.provider)
        showDetailSkeleton(item)
        val instance = screenInstance
        runIo {
            try {
                val detail = fetchDetail(item)
                clogDetail("ok", item.provider, detail.episodes.size)
                // Cache dibatasi seperti variantCache: sesi
                // panjang membuka banyak judul tidak membengkak.
                if (detailCache.size >= 24) detailCache.clear()
                detailCache[cacheKey] =
                    System.currentTimeMillis() to detail
                postUi {
                    if (Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, detailGeneration,
                        ) &&
                        !(Logic.isAdultItem(detail.item) && !adultMode)
                    ) {
                        showDetail(detail)
                    }
                }
            } catch (e: Api.RoomGateException) {
                clogDetail("gagal", item.provider, sebab = "roomgate")
                // Token room mati (server redeploy): sambung ulang
                // diam-diam lalu ulangi detail, pengguna sudah di room.
                // Penjaga instance+generasi ASAL: error yang tiba
                // sesudah pengguna pindah layar/keluar room tidak
                // boleh memasang pending di layar/room baru.
                pendingRejoinGuarded(instance, generation, detailGeneration) {
                    if (instance == screenInstance && !(Logic.isAdultItem(item) && !adultMode)) {
                        openDetail(item)
                    }
                }
            } catch (e: Exception) {
                clogDetail(
                    "gagal", item.provider,
                    sebab = Logic.clientLogSebabKelas(e)
                )
                showDetailLoadError(e, instance, generation)
            }
        }
    }

    /** Error muat detail: spinner berhenti, tombol coba lagi. */
    private fun showDetailLoadError(error: Exception, instance: Int, generation: Int) {
        val current = Logic.shouldApplyAsync(
            instance,
            screenInstance,
            generation,
            detailGeneration
        )
        if (!current) {
            return
        }
        toast(Logic.friendlyError(error))
        postUi {
            setStatus(Logic.friendlyError(error))
            detailSkeletonProgress?.visibility = View.GONE
            detailSkeletonRetry?.visibility = View.VISIBLE
            if (isTv) detailSkeletonRetry?.requestFocus()
        }
    }

    /** Thumbnail dewasa klik langsung putar ala website. */
    private fun directPlay(item: CatalogItem) {
        if (!adultMode) {
            toast("Judul ini hanya tampil di Mode Dewasa.")
            return
        }
        clearAutoPlayChain()
        setStatus("Menyiapkan putar…")
        val instance = screenInstance
        val generation = ++playGeneration
        runIo {
            try {
                val detail = fetchDetail(item)
                val ep = detail.episodes.firstOrNull() ?: Episode(0, 0, "Film")
                val (sources, captions) = api.serverSources(
                    item.provider, detail.item.id,
                    detail.item.detailPath, ep
                )
                val sorted = Logic.sortSources(sources, hevcSupported)
                postUi {
                    if (!Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, playGeneration,
                        ) || !adultMode
                    ) {
                        return@postUi
                    }
                    val first = Logic.preferredAutoSource(sorted, resolutionChoice)
                    if (first == null) {
                        clogSumber("kosong", item.provider, ep)
                        toast("Sumber kosong untuk judul ini.")
                        setStatus(
                            "Sumber kosong untuk judul ini. " +
                                "Klik judul lain atau coba lagi.",
                        )
                    } else {
                        playerErrorFallbacks = 0
                        playSource(detail, ep, first, captions, sorted)
                    }
                }
            } catch (e: Api.RoomGateException) {
                pendingRejoinGuarded(instance, generation, playGeneration) {
                    if (instance == screenInstance && adultMode) {
                        directPlay(item)
                    }
                }
            } catch (e: Exception) {
                if (Logic.shouldApplyAsync(instance, screenInstance, generation, playGeneration)) {
                    toast(Logic.friendlyError(e))
                    setStatus(Logic.friendlyError(e))
                }
            }
        }
    }

    private fun clearAutoPlayChain() {
        autoPlayDetail = null
        autoPlayEpisode = null
        autoPlayCaptions = emptyList()
        autoPlayAttempts = 0
    }

    /** Rantai otomatis masih untuk detail+episode yang diputar? */
    private fun autoPlayMatches(detail: Api.Detail, ep: Episode): Boolean =
        autoPlayDetail === detail &&
            autoPlayEpisode?.se == ep.se &&
            autoPlayEpisode?.ep == ep.ep

    /**
     * Cadangan terakhir putar otomatis riwayat: detail dengan
     * episode riwayat terpilih + daftar sumber manual (tombol
     * coba lagi bila kosong), bukan layar kosong/crash.
     * Pilihan manual berikutnya disiarkan sync seperti biasa
     * bila host (playSource).
     */
    private fun autoPlayManualFallback(detail: Api.Detail) {
        clearAutoPlayChain()
        if (Logic.isAdultItem(detail.item) && !adultMode) {
            toast("Judul ini hanya tampil di Mode Dewasa.")
            showHistory()
            return
        }
        toast("Sumber otomatis gagal. Pilih sumber manual.")
        exitFullscreen()
        if (player != null) releasePlayer()
        showDetail(detail)
    }

    /**
     * Klik Riwayat langsung putar (pemilik 2026-12-30):
     * lanjut episode terakhir riwayat + posisi resume
     * tersimpan (playSource), sumber otomatis urutan Dub
     * Indonesia -> Sub Indonesia -> Original -> bahasa lain
     * (sortSources; provider lain dikumpulkan bila sumber
     * sendiri kosong/belum Dub Indonesia). Gagal register/
     * player otomatis sumber berikut (rantai autoPlay*),
     * habis jatah -> pilihan manual cadangan. Sync host
     * tetap lewat playSource.
     */
    private fun playFromHistory(item: CatalogItem) {
        if (Logic.isAdultItem(item) && !adultMode) {
            toast("Judul ini hanya tampil di Mode Dewasa.")
            return
        }
        clearAutoPlayChain()
        setStatus("Menyiapkan putar…")
        val instance = screenInstance
        val generation = ++playGeneration
        runIo {
            try {
                val detail = fetchDetail(item)
                val ep = historyEpisodeFor(detail, item)
                val resolved = resolveAutoSources(detail, ep)
                postUi {
                    if (
                        Logic.shouldApplyAsync(
                            instance,
                            screenInstance,
                            generation,
                            playGeneration
                        )
                    ) {
                        startAutoPlay(detail, ep, resolved)
                    }
                }
            } catch (e: Api.RoomGateException) {
                pendingRejoinGuarded(instance, generation, playGeneration) {
                    if (instance == screenInstance) {
                        playFromHistory(item)
                    }
                }
            } catch (e: Exception) {
                if (
                    Logic.shouldApplyAsync(
                        instance,
                        screenInstance,
                        generation,
                        playGeneration
                    )
                ) {
                    // Tetap di Riwayat (tidak kosong): klik lagi
                    // mengulang, judul lain tetap terjangkau.
                    toast(Logic.friendlyError(e))
                    setStatus(
                        Logic.friendlyError(e) +
                            " Klik judul untuk coba lagi."
                    )
                }
            }
        }
    }

    /** Episode terakhir riwayat untuk detail ini. */
    private fun historyEpisodeFor(detail: Api.Detail, item: CatalogItem): Episode {
        val historyEpisodes = Logic.decodeHistoryEpisodes(
            getSharedPreferences("tasirin", MODE_PRIVATE)
                .getString("history", "") ?: ""
        )
        return Logic.historyEpisode(
            detail.episodes,
            historyEpisodes[Logic.historyKey(item)]
                ?: historyEpisodes[Logic.historyKey(detail.item)]
        )
    }

    /**
     * Sumber otomatis satu episode: provider sendiri dulu,
     * provider lain dikumpulkan bila kosong/belum Dub
     * Indonesia; urutan akhir sortSources.
     */
    private fun resolveAutoSources(
        detail: Api.Detail,
        ep: Episode
    ): Pair<List<PlaySource>, List<Caption>> {
        val own = fetchSourcesFor(detail, ep)
        if (
            !Logic.shouldCollectOtherProviders(
                own.first,
                Logic.isAdultProvider(detail.item.provider)
            )
        ) {
            return own
        }
        val other = fetchOtherProviderSources(
            detail,
            ep,
            ownEmpty = own.first.isEmpty()
        )
        return Logic.sortSources(
            own.first + other.first,
            hevcSupported
        ) to Logic.sortCaptions(own.second + other.second)
    }

    /** Mulai rantai otomatis, atau manual cadangan bila kosong. */
    private fun startAutoPlay(
        detail: Api.Detail,
        ep: Episode,
        resolved: Pair<List<PlaySource>, List<Caption>>
    ) {
        if (Logic.isAdultItem(detail.item) && !adultMode) {
            toast("Judul ini hanya tampil di Mode Dewasa.")
            setStatus("Judul ini hanya tampil di Mode Dewasa.")
            return
        }
        val first = Logic.preferredAutoSource(resolved.first, resolutionChoice)
        if (first == null) {
            // Kosong bukan jalan buntu: detail manual
            // memuat ulang sumber + tombol coba lagi.
            autoPlayManualFallback(detail)
            return
        }
        autoPlayDetail = detail
        autoPlayEpisode = ep
        autoPlayCaptions = resolved.second
        autoPlayAttempts = 1
        playerErrorFallbacks = 0
        playSource(
            detail,
            ep,
            first,
            resolved.second,
            resolved.first
        )
    }

    /**
     * Pending sesudah rejoin hanya dipasang bila layar+generasi
     * peminta masih yang aktif dan pengguna belum keluar room:
     * error 401 yang tiba sesudah pindah layar tidak memasang
     * pending di layar/room baru.
     */
    private fun pendingRejoinGuarded(
        instance: Int,
        generation: Int,
        currentGeneration: Int,
        action: () -> Unit,
    ) {
        postUi {
            val current = Logic.shouldApplyAsync(instance, screenInstance, generation, currentGeneration)
            if (current && !manualLeave) {
                pendingAfterRejoin = action
                scheduleRejoin(immediate = true)
            }
        }
    }

    /** Peringatan putus sekali per episode, sesudah ambang. */
    private fun maybeWarnDisconnect() {
        val since = disconnectSinceMs
        if (since == 0L || api.joined || manualLeave) return
        val disconnectedMs = System.currentTimeMillis() - since
        if (Logic.shouldWarnDisconnect(
                disconnectedMs, rejoinAttempts, disconnectWarned,
            )
        ) {
            disconnectWarned = true
            toast("Koneksi terputus, masih mencoba menyambung lagi…")
        }
    }

    /** Episode putus selesai: timer dibatalkan, keadaan bersih. */
    private fun clearDisconnectWarning(): Boolean {
        val warned = disconnectWarned
        disconnectWarnRunnable?.let { main.removeCallbacks(it) }
        disconnectWarnRunnable = null
        disconnectSinceMs = 0L
        disconnectWarned = false
        return warned
    }

    private fun scheduleRejoin(immediate: Boolean = false) {
        if (!Logic.shouldAutoRejoin(manualLeave, roomCode.isNotEmpty())) return
        // Satu jadwal saja: onClosed + onResume + 401 bersamaan
        // tidak boleh menumpuk join dan toast berulang.
        if (rejoinScheduled) return
        rejoinScheduled = true
        val delay = if (immediate) 0L else Logic.rejoinDelayMs(rejoinAttempts)
        rejoinAttempts++
        // Tanpa toast tiap reconnect singkat: peringatan hanya
        // bila masih putus sesudah ambang 12 detik (timer ini)
        // atau 3 percobaan gagal (onError), sekali per episode.
        if (disconnectSinceMs == 0L) {
            disconnectSinceMs = System.currentTimeMillis()
            val warn = Runnable { maybeWarnDisconnect() }
            disconnectWarnRunnable = warn
            postUiDelayed(warn, Logic.RECONNECT_WARN_AFTER_MS)
        }
        postUiDelayed({
            rejoinScheduled = false
            if (api.joinInFlight) {
                // Join sedang berjalan: jangan tutup socketnya
                // dengan join kedua, tunggu hasil join itu.
                scheduleRejoin()
                return@postUiDelayed
            }
            if (Logic.shouldAutoRejoin(manualLeave, roomCode.isNotEmpty()) &&
                !api.joined
            ) {
                api.joinRoom(myName, roomCode, this)
                // Deadline joined: socket menggantung tanpa
                // joined/failure tidak boleh macet selamanya.
                postUiDelayed({
                    if (!api.joined && api.joinInFlight &&
                        Logic.shouldAutoRejoin(manualLeave, roomCode.isNotEmpty())
                    ) {
                        api.forceReconnect()
                    }
                }, 15_000)
            }
        }, delay)
    }

    private fun showDetail(detail: Api.Detail) {
        ++screenInstance
        screenKind = "detail"
        clearAutoPlayChain()
        applyOrientation("detail")
        val item = detail.item
        saveSession("detail")
        getSharedPreferences("tasirin", MODE_PRIVATE).edit()
            .putString("detailId", item.id)
            .putString("detailTitle", item.title)
            .putString("detailPath", item.detailPath)
            .putString("detailProvider", item.provider)
            .putString("detailType", item.type)
            .putString("detailPoster", item.poster)
            .putString("detailYear", item.year)
            .putBoolean("detailAdult", Logic.isAdultItem(item))
            .apply()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        val back = button("‹ Kembali")
        back.setOnClickListener { backFromDetail() }
        col.addView(back)
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        val poster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(120), dp(180))
        }
        loadPoster(poster, item.poster, minWidthDp = 120)
        titleRow.addView(poster)
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, 0, 0)
        }
        info.addView(text(Logic.cardTitle(item), 24f, bold = true))
        val detailMeta = listOf(
            // Label detail dari dub gabungan terbukti:
            // "Indonesian sub" tampil Sub Indonesia, bukan
            // Dub Indonesia tanda kartu pencarian.
            Logic.detailDubLabel(item, detail.dubs),
            item.year,
            detail.country,
            item.genre,
            if (item.rating.isNotEmpty()) "★ ${item.rating}" else "",
            Logic.providerInitial(item.provider)
        ).filter { it.isNotEmpty() }.joinToString(" · ")
        info.addView(
            text(detailMeta, 14f, Color.rgb(154, 163, 178))
                .apply { setPadding(0, dp(6), 0, 0) }
        )
        if (detail.description.isNotEmpty()) {
            info.addView(
                text(detail.description, 14f).apply {
                    maxLines = 6
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(10), 0, 0)
                },
            )
        }
        titleRow.addView(
            info,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        col.addView(titleRow)

        val status = text("", 14f, Color.rgb(154, 163, 178)).apply {
            setPadding(0, dp(14), 0, dp(6))
        }
        statusView = status
        val sourcesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val episodes = detail.episodes.ifEmpty { listOf(Episode(0, 0, "Film")) }
        // Lanjut tontonan series: episode terakhir dari riwayat
        // terpilih, bukan selalu episode pertama.
        val historyEp = Logic.decodeHistoryEpisodes(
            getSharedPreferences("tasirin", MODE_PRIVATE)
                .getString("history", "") ?: "",
        )[Logic.historyKey(item)]
        var selected = episodes.firstOrNull {
            historyEp != null && it.se == historyEp.se && it.ep == historyEp.ep
        } ?: episodes.first()
        if (episodes.size > 1 || selected.se > 0) {
            col.addView(
                detailEpisodeSection(detail, episodes, selected, sourcesBox)
            )
        }
        col.addView(status)
        col.addView(text("Sumber putar", 16f, bold = true))
        col.addView(sourcesBox)
        val scroll = ScrollView(this).apply { addView(col) }
        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        rootCol.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        show(navShell(detailNavActive(), rootCol))
        attachChatPanel()
        loadSources(detail, selected, sourcesBox)
        back.requestFocus()
    }

    /** Seksi chip episode+grup detail; klik memuat sumber. */
    private fun detailEpisodeSection(
        detail: Api.Detail,
        episodes: List<Episode>,
        initialSelected: Episode,
        sourcesBox: LinearLayout
    ): View {
        var selected = initialSelected
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val episodeTitle = text("Episode", 16f, bold = true).apply {
            setPadding(0, dp(16), 0, dp(6))
        }
        section.addView(episodeTitle)
        val epRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val epScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(epRow)
        }

        // Episode panjang digrup per 50: dulu chip dipotong
        // 200 sehingga episode 201+ tidak terjangkau.
        fun renderEpisodes(list: List<Episode>) {
            epRow.removeAllViews()
            val epChips = ArrayList<Button>()
            var selectedChip: Button? = null
            for (ep in list) {
                val chip = detailEpisodeChip(ep, selected) { picked ->
                    // Episode yang sama: sumber sudah/sedang
                    // dimuat, klik ulang tidak mengosongkan
                    // daftar dan memuat dari nol.
                    if (ep != selected) {
                        selected = ep
                        epChips.forEach { it.isSelected = it == picked }
                        loadSources(detail, ep, sourcesBox)
                    }
                }
                if (ep == selected) selectedChip = chip
                epChips.add(chip)
                epRow.addView(chip, chipParams())
            }
            // Episode lanjut dari riwayat (mis. E37) wajib
            // terlihat terpilih, bukan tersembunyi di kanan.
            scrollChipIntoView(epScroll, selectedChip)
        }
        val groups = Logic.episodeGroups(episodes)
        detailGroupScroll(groups, selected) { group ->
            renderEpisodes(group)
        }?.let { section.addView(it) }
        section.addView(epScroll)
        renderEpisodes(
            groups.firstOrNull { (_, group) ->
                group.any { it.se == selected.se && it.ep == selected.ep }
            }?.second ?: groups.first().second
        )
        return section
    }

    /** Baris chip grup episode; null bila grup hanya satu. */
    private fun detailGroupScroll(
        groups: List<Pair<String, List<Episode>>>,
        selected: Episode,
        onGroup: (List<Episode>) -> Unit
    ): View? {
        if (groups.size <= 1) return null
        val groupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val groupScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(groupRow)
            setPadding(0, 0, 0, dp(6))
        }
        val groupChips = ArrayList<Button>()
        var selectedGroupChip: Button? = null
        for ((label, group) in groups) {
            val gChip = detailGroupChip(label, group, selected) { picked ->
                groupChips.forEach { it.isSelected = it == picked }
                onGroup(group)
            }
            if (gChip.isSelected) selectedGroupChip = gChip
            groupChips.add(gChip)
            groupRow.addView(gChip, chipParams())
        }
        scrollChipIntoView(groupScroll, selectedGroupChip)
        return groupScroll
    }

    /** Chip episode detail; terpilih bila episode kini. */
    private fun detailEpisodeChip(
        episode: Episode,
        selected: Episode,
        onPick: (Button) -> Unit
    ): Button = chip(
        Logic.episodeLabel(episode),
        selected = episode == selected
    ).apply {
        setOnClickListener { onPick(this) }
    }

    /** Chip grup episode detail; terpilih bila memuat episode kini. */
    private fun detailGroupChip(
        label: String,
        group: List<Episode>,
        selected: Episode,
        onPick: (Button) -> Unit
    ): Button {
        val isSelectedGroup = group.any {
            it.se == selected.se && it.ep == selected.ep
        }
        return chip(label, selected = isSelectedGroup).apply {
            setOnClickListener { onPick(this) }
        }
    }

    /** Sumber satu detail: perangkat + server digabung. */
    private fun fetchSourcesFor(
        detail: Api.Detail,
        ep: Episode
    ): Pair<List<PlaySource>, List<Caption>> = fetchSourcesForProgressive(detail, ep) { _, _ -> }

    /**
     * Sama [fetchSourcesFor], tapi delta tiap jalur yang
     * selesai (server, perangkat per dub/tahap) dilaporkan
     * lewat [onPartial] begitu tiba — sumber tampil satu-satu,
     * tidak menunggu jalur paling lambat (pemilik 2026-12-30
     * 15:52). Hasil akhir tetap gabungan urutan sortSources.
     * 401 server tetap dilempar (pemanggil menyambung ulang),
     * tidak ditelan jadi "sumber kosong", dan tidak menunggu
     * jalur perangkat yang masih jalan.
     */
    private fun fetchSourcesForProgressive(
        detail: Api.Detail,
        ep: Episode,
        // Judul varian berpenanda chunk diteruskan ke
        // jalur perangkat: judul detail server bisa polos
        // sehingga remap season chunk tidak pernah jalan.
        titleOverride: String = "",
        onPartial: (List<PlaySource>, List<Caption>) -> Unit
    ): Pair<List<PlaySource>, List<Caption>> {
        val sourceTitle = titleOverride
            .ifEmpty { detail.item.title }
        val rawSources = ArrayList<PlaySource>()
        val rawCaptions = ArrayList<Caption>()
        val emitLock = Any()
        fun emit(sources: List<PlaySource>, captions: List<Caption>) {
            if (sources.isEmpty() && captions.isEmpty()) return
            synchronized(emitLock) {
                rawSources.addAll(sources)
                rawCaptions.addAll(captions)
            }
            onPartial(sources, captions)
        }
        // Petunjuk ep absolut chunk dari label resource
        // perangkat, buat tahap TV-BFF server (0.20.277).
        val absEpHint = java.util.concurrent.atomic.AtomicInteger(0)
        // Cadangan turunan penanda chunk judul/tag dub
        // bila label resource kosong (Dunia Terbalik
        // 2027-01-02): label terbukti tetap menang,
        // turunan hanya dipakai saat petunjuk masih 0.
        val derivedAbsEp = Logic.chunkAbsoluteEpisodeOf(
            sourceTitle,
            detail.dubs,
            ep.se,
            ep.ep,
        )
        fun effectiveAbsEp(): Int =
            absEpHint.get().takeIf { it > 0 } ?: derivedAbsEp
        // Chunk (0.1.75): turunan ep absolut diketahui di
        // awal, jalur TV jalan paralel sejak awal.
        val earlyTvAbsEp = Logic.earlyTvAbsEp(derivedAbsEp, ep.ep)
        // Perangkat + server selalu digabung paralel: server
        // dilewati bila ada DASH dulu membuang dub/caption yang
        // hanya ada di server.
        val deviceFuture = submitIo {
            if (!Logic.isAdultProvider(detail.item.provider)) {
                runCatching {
                    mobile.sourcesProgressive(
                        sourceRequestFor(detail, ep, sourceTitle),
                        onDiag = { diag ->
                            synchronized(diagLock) {
                                lastSourceDiag += diag
                            }
                        },
                        onAbsEp = { abs -> noteAbsEpHint(absEpHint, abs) }
                    ) { sources, captions -> emit(sources, captions) }
                }
            }
        }
        val serverFutures = serverFutures(
            detail, ep, earlyTvAbsEp
        ) { sources, captions -> emit(sources, captions) }
        waitSourceLanes(deviceFuture, serverFutures)
        if (synchronized(emitLock) { rawSources.isEmpty() }) {
            retryEmptySources(detail, ep, sourceTitle, absEpHint) {
                sources, captions ->
                emit(sources, captions)
            }
        }
        val current = synchronized(emitLock) {
            ArrayList(rawSources)
        }
        // TV awal sudah jalan = akhir tidak mengulang.
        maybeTvServerFallback(
            detail,
            ep,
            Logic.finalTvAbsEp(
                effectiveAbsEp(), earlyTvAbsEp > 0
            ),
            current
        ) { sources, captions -> emit(sources, captions) }
        synchronized(emitLock) {
            return Logic.sortSources(rawSources, hevcSupported) to
                Logic.sortCaptions(rawCaptions)
        }
    }

    /** Permintaan sumber perangkat satu detail+episode. */
    private fun sourceRequestFor(
        detail: Api.Detail, ep: Episode, sourceTitle: String
    ): SourceRequest = SourceRequest(
        detail.item.id,
        detail.dubs,
        ep.se,
        ep.ep,
        Logic.isAdultItem(detail.item),
        detail.item.provider,
        detail.item.detailPath,
        hevcSupported,
        sourceTitle,
        Logic.detailDubLabel(detail.item, detail.dubs)
    )

    /**
     * Catat petunjuk ep absolut terkecil; loop CAS karena
     * updateAndGet butuh API 24, STB Android 6 API 23.
     */
    private fun noteAbsEpHint(
        holder: java.util.concurrent.atomic.AtomicInteger, abs: Int
    ) {
        var done = abs <= 0
        while (!done) {
            val old = holder.get()
            done = (old != 0 && abs >= old) ||
                holder.compareAndSet(old, abs)
        }
    }

    /**
     * Jalur TV server (website 0.20.277): petunjuk ep
     * absolut chunk diteruskan ke rute sources server,
     * tahap TV-BFF + identitas APK TV jalan di server.
     * Hanya bila belum ada DASH/HLS/sumber server, sama
     * gerbang website; judul normal tidak berubah.
     */
    private fun maybeTvServerFallback(
        detail: Api.Detail, ep: Episode, absEp: Int,
        current: List<PlaySource>,
        emit: (List<PlaySource>, List<Caption>) -> Unit
    ) {
        if (Logic.needsTvServerFallback(current, ep.ep, absEp)) {
            serverLaneSources(detail, ep, absEp, emit)
        }
    }

    /**
     * Jalur TV server awal chunk (0.1.75): jalan paralel
     * bersama perangkat+server, emit parsial begitu tiba;
     * sumber dobel jalur server polos disaring dedupe
     * sortSources/mergePartialSources. Null = non-chunk.
     */
    /** Jalur server polos + TV awal chunk, paralel. */
    private fun serverFutures(
        detail: Api.Detail,
        ep: Episode,
        earlyTvAbsEp: Int,
        emit: (List<PlaySource>, List<Caption>) -> Unit
    ): List<Future<*>> {
        val plain = submitIo {
            serverLaneSources(detail, ep, emit = emit)
        }
        val tv = earlyTvFuture(detail, ep, earlyTvAbsEp, emit)
        return listOfNotNull(plain, tv)
    }

    private fun earlyTvFuture(
        detail: Api.Detail,
        ep: Episode,
        absEp: Int,
        emit: (List<PlaySource>, List<Caption>) -> Unit
    ): Future<*>? = if (absEp > 0) {
        submitIo { serverLaneSources(detail, ep, absEp, emit) }
    } else {
        null
    }

    /**
     * Kadang sumber tidak ditemukan sesaat (log server
     * count 0 beruntun 2026-12-31, token visitor basi /
     * upstream sesaat): ulang sekali jalur perangkat +
     * server dengan token visitor segar sebelum
     * menyatakan kosong.
     */
    private fun retryEmptySources(
        detail: Api.Detail,
        ep: Episode,
        sourceTitle: String,
        absEpHint: java.util.concurrent.atomic.AtomicInteger,
        emit: (List<PlaySource>, List<Caption>) -> Unit
    ) {
        // Turunan penanda chunk dihitung di sini supaya
        // parameter tidak bertambah; label tetap menang.
        val derivedAbsEp = Logic.chunkAbsoluteEpisodeOf(
            sourceTitle,
            detail.dubs,
            ep.se,
            ep.ep,
        )
        runCatching { Thread.sleep(SOURCE_RETRY_DELAY_MS) }
        mobile.clearTokens()
        val retryDevice = submitIo {
            if (!Logic.isAdultProvider(detail.item.provider)) {
                runCatching {
                    mobile.sourcesProgressive(
                        sourceRequestFor(detail, ep, sourceTitle),
                        onDiag = { diag ->
                            synchronized(diagLock) {
                                lastSourceDiag += diag
                            }
                        },
                        onAbsEp = { abs ->
                            noteAbsEpHint(absEpHint, abs)
                        }
                    ) { sources, captions -> emit(sources, captions) }
                }
            }
        }
        val retryServer = submitIo {
            // Sumber kosong terbukti: petunjuk label, atau
            // turunan penanda chunk, diteruskan supaya
            // tahap TV-BFF server jalan di ulang ini.
            serverLaneSources(
                detail,
                ep,
                absEpHint.get().takeIf { it > 0 } ?: derivedAbsEp,
            ) { sources, captions ->
                emit(sources, captions)
            }
        }
        waitSourceLanes(retryDevice, listOf(retryServer))
    }

    /**
     * Jalur sumber server: wakil dulu, kosong baru subject
     * dub gabungan lain urut Dub Indonesia -> Sub ->
     * Original (batas 4). Subject terpecah per season:
     * wakil kosong di season ini bukan berarti judul
     * kosong, subject pemilik season terisi. Jalur
     * perangkat mencoba semua dub yang sama paralel.
     * 401 server dilempar, gagal lain jalur kosong.
     */
    private fun serverLaneSources(
        detail: Api.Detail,
        ep: Episode,
        absEp: Int = 0,
        emit: (List<PlaySource>, List<Caption>) -> Unit
    ) {
        fun serverCall(
            provider: String,
            id: String,
            detailPath: String
        ): Pair<List<PlaySource>, List<Caption>> = try {
            api.serverSources(provider, id, detailPath, ep, absEp)
        } catch (e: Api.RoomGateException) {
            throw e
        } catch (_: Exception) {
            emptyList<PlaySource>() to emptyList()
        }
        val fromServer = serverCall(
            detail.item.provider,
            detail.item.id,
            detail.item.detailPath
        )
        emit(fromServer.first, fromServer.second)
        if (fromServer.first.isNotEmpty()) return
        val dubSubjects = detail.dubs
            .filter { it.id != detail.item.id }
            .sortedBy { Logic.dubRank(it.label) }
            .distinctBy { it.id }
            .take(4)
        for (dub in dubSubjects) {
            val found = serverCall(
                dub.provider.ifEmpty { detail.item.provider },
                dub.id,
                dub.detailPath
            )
            if (found.first.isNotEmpty()) {
                emit(found.first, found.second)
                break
            }
        }
    }

    /**
     * Tunggu jalur perangkat+server (server polos dan,
     * chunk, jalur TV awal); 401 server mana pun langsung
     * dilempar tanpa menunggu perangkat (delta yang tiba
     * belakangan disaring generasi pemanggil di UI).
     * Gagal server non-401 = jalur kosong.
     */
    private fun waitSourceLanes(
        deviceFuture: Future<*>,
        serverFutures: List<Future<*>>
    ) {
        fun serverRunning(): Boolean =
            serverFutures.any { !it.isDone }
        while (!deviceFuture.isDone || serverRunning()) {
            for (future in serverFutures) {
                if (!future.isDone) continue
                val cause = runCatching { future.get() }
                    .exceptionOrNull()?.cause
                if (cause is Api.RoomGateException) throw cause
            }
            if (!deviceFuture.isDone || serverRunning()) {
                runCatching { Thread.sleep(50) }
            }
        }
        runCatching { deviceFuture.get() }
    }

    /**
     * Sumber varian judul sama yang belum tercakup detail
     * gabungan, sama website: detail mengumpulkan sumber
     * semua varian. Hanya judul sama + tipe/tahun cocok
     * yang diambil, supaya sumber tidak nyasar ke film
     * mirip. Dulu hanya provider LAIN kata polos: varian
     * provider sendiri (subject per-season Attack on
     * Titan) tidak pernah dicari dan sumber kosong tidak
     * punya fallback (pemilik 2026-12-31 10:10).
     */
    private fun fetchOtherProviderSources(detail: Api.Detail, ep: Episode, ownEmpty: Boolean) =
        fetchOtherProviderSourcesProgressive(detail, ep, ownEmpty) { _, _ -> }

    /**
     * Sama [fetchOtherProviderSources], tapi tiap provider
     * melaporkan delta sumbernya begitu jalurnya selesai:
     * provider cepat tampil dulu, tidak menunggu provider
     * paling lambat (muat satu-satu, pemilik 2026-12-30).
     * Judul biasa memakai kandidat varian yang sama dengan
     * detail gabungan (provider sendiri + lain, kata polos
     * + "[indonesian]", server + perangkat, ter-cache);
     * subject yang sudah jadi dub gabungan dilewati karena
     * jalur perangkat+server detail sudah mencobanya.
     * Pengecualian [ownEmpty] (jalur utama kosong): subject
     * pemilik season tujuan yang tercakup dicoba ulang
     * dengan remap episode varian, karena jalur utama
     * memintanya se tujuan apa adanya (subject S16
     * internal se=1 menjawab kosong).
     */
    private fun fetchOtherProviderSourcesProgressive(
        detail: Api.Detail,
        ep: Episode,
        ownEmpty: Boolean = false,
        onPartial: (List<PlaySource>, List<Caption>) -> Unit
    ): Pair<List<PlaySource>, List<Caption>> {
        // Subject tercakup: wakil + semua dub gabungan.
        val coveredIds = detail.dubs.map { it.id }.toSet() +
            detail.item.id
        val jobs = if (Logic.isAdultItem(detail.item)) {
            adultVariantJobs(detail, ep, coveredIds, onPartial)
        } else {
            normalVariantJobs(
                detail,
                ep,
                coveredIds,
                ownEmpty,
                onPartial
            )
        }
        val all = jobs.map { job -> submitIo { job() } }
            .map { f ->
                runCatching { f.get() }
                    .getOrDefault(emptyList<PlaySource>() to emptyList())
            }
        return Logic.sortSources(all.flatMap { it.first }, hevcSupported) to
            Logic.sortCaptions(all.flatMap { it.second })
    }

    // Judul biasa: kandidat varian yang sama dengan detail
    // gabungan (provider sendiri + lain, kata polos +
    // "[indonesian]", server + perangkat, ter-cache),
    // subject yang sudah jadi dub gabungan dilewati.
    // Fallback memakai sampai 12 kandidat sadar season
    // tujuan: subject pemilik season jauh tidak terpotong
    // batas detail gabungan 6 (Dunia Terbalik S16).
    private fun normalVariantJobs(
        detail: Api.Detail,
        ep: Episode,
        coveredIds: Set<String>,
        ownEmpty: Boolean,
        onPartial: (List<PlaySource>, List<Caption>) -> Unit
    ): List<() -> Pair<List<PlaySource>, List<Caption>>> {
        val matches = Logic.selectVariantMatches(
            detail.item,
            variantCandidates(detail.item),
            excludeIds = coveredIds,
            max = Logic.MAX_VARIANT_FALLBACK,
            options = Logic.VariantSelectOptions(
                targetSeason = ep.se,
                includeCoveredSeasonMatch = ownEmpty
            )
        )
        lastVariantCount = matches.size
        return matches.groupBy { it.provider }
            .map { (_, providerMatches) ->
                {
                    runCatching {
                        variantSources(
                            detail,
                            ep,
                            providerMatches,
                            onPartial
                        )
                    }.getOrDefault(
                        emptyList<PlaySource>() to emptyList()
                    )
                }
            }
    }

    // Judul dewasa: provider dewasa hanya untuk judul
    // dewasa, film normal di Mode Dewasa tidak
    // mengumpulkan sumber dewasa.
    private fun adultVariantJobs(
        detail: Api.Detail,
        ep: Episode,
        coveredIds: Set<String>,
        onPartial: (List<PlaySource>, List<Caption>) -> Unit
    ): List<() -> Pair<List<PlaySource>, List<Caption>>> {
        val allProviders = listOf(Logic.FILM_PROVIDER) +
            Logic.ADULT_PROVIDERS
        val providers = allProviders
            .filter { it != detail.item.provider }
        return providers.map { provider ->
            {
                runCatching {
                    val results = adultVariantSearch(provider, detail)
                    val matches = Logic.selectVariantMatches(
                        detail.item,
                        results,
                        coveredIds,
                        3
                    )
                    variantSources(detail, ep, matches, onPartial)
                }.getOrDefault(
                    emptyList<PlaySource>() to emptyList()
                )
            }
        }
    }

    // Pencarian varian judul dewasa satu provider; provider film
    // dari perangkat, provider dewasa dari server.
    private fun adultVariantSearch(provider: String, detail: Api.Detail): List<CatalogItem> =
        if (adultMode && provider == Logic.FILM_PROVIDER) {
            mobile.adultSearch(
                Logic.cardTitle(detail.item),
                1,
                provider
            )
        } else {
            api.search(provider, Logic.cardTitle(detail.item), 1)
        }

    /**
     * Semua varian judul sama di satu provider yang belum
     * tercakup dikumpulkan, termasuk subject
     * "... [Indonesian]" dan subject rentang season,
     * bukan hanya hasil pertama. Episode tujuan tetap
     * dicoba walau daftar episode varian tidak memuatnya:
     * daftar per-season bisa tidak lengkap, subject yang
     * salah season menjawab kosong dan yang benar terisi.
     * Subject satu season berjudul season tujuan tapi
     * episode internalnya se lain di-remap season
     * tunggalnya ([Logic.variantEpisode]).
     */
    private fun variantSources(
        detail: Api.Detail,
        ep: Episode,
        matches: List<CatalogItem>,
        onPartial: (List<PlaySource>, List<Caption>) -> Unit
    ): Pair<List<PlaySource>, List<Caption>> {
        val sources = ArrayList<PlaySource>()
        val captions = ArrayList<Caption>()
        for (match in matches) {
            val other = fetchVariantDetail(match, detail.item)
                ?: continue
            val variantTitle = if (
                Logic.titleCoversSeason(match.title, ep.se)
            ) {
                match.title
            } else {
                other.item.title
            }
            val otherEp = Logic.variantEpisode(
                variantTitle,
                other.episodes,
                ep
            )
            val found = fetchSourcesForProgressive(
                other,
                otherEp,
                titleOverride = variantTitle,
                onPartial = onPartial
            )
            sources.addAll(found.first)
            captions.addAll(found.second)
        }
        return sources.toList() to captions.toList()
    }

    /**
     * Subtitle mentah dari perangkat didaftarkan ke proksi
     * room-bound dulu: URL CDN asli tidak disiarkan ke
     * penonton dan tidak dimuat langsung berheader token
     * room. Gagal daftar = caption dibuang, bukan mentah.
     */
    private fun registerCaptions(detail: Api.Detail, captions: List<Caption>): List<Caption> {
        // Paralel terbatas 4, urutan caption dipertahankan:
        // register berurutan dulu menahan mulai putar selama
        // jumlah bahasa x latensi register (judul banyak
        // subtitle di jaringan lambat terasa macet), padahal
        // tiap register independen dan token dibaca volatil.
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val futures = captions.map { cap ->
                pool.submit<Caption?> { registerCaption(detail, cap) }
            }
            return futures.mapNotNull { future ->
                runCatching { future.get() }.getOrNull()
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun registerCaption(detail: Api.Detail, cap: Caption): Caption? =
        if (Logic.isAllowedServerMediaUrl(cap.url)) {
            Caption(cap.lang, Logic.serverMediaPath(cap.url), cap.ext)
        } else if (!Logic.captionNeedsRegister(cap.url)) {
            // Skema asing (data:/file: dll) dibuang, tidak
            // pernah dimuat langsung oleh player.
            null
        } else {
            runCatching {
                val path = api.registerSource(
                    PlaySource(
                        cap.url,
                        cap.lang,
                        0,
                        "",
                        Logic.streamExt(cap.url, ""),
                        "browser",
                        "",
                        detail.item.provider
                    )
                )
                if (path.isEmpty()) {
                    null
                } else {
                    Caption(
                        cap.lang,
                        path,
                        cap.ext.ifEmpty { Logic.streamExt(cap.url, "") }
                    )
                }
            }.getOrNull()
        }

    /**
     * Resolve sumber satu episode jalur sama putar biasa:
     * provider sendiri (perangkat upstream + server), kosong
     * baru provider lain; urutan Dub Indonesia -> Sub
     * Indonesia -> Original -> bahasa lain (sortSources).
     * Dipakai auto-next dan preload episode berikut.
     */
    private fun resolveEpisodeSources(
        detail: Api.Detail,
        ep: Episode
    ): Pair<List<PlaySource>, List<Caption>> {
        val own = fetchSourcesFor(detail, ep)
        val resolved = if (own.first.isNotEmpty()) {
            own
        } else {
            fetchOtherProviderSources(
                detail,
                ep,
                ownEmpty = true
            )
        }
        return Logic.sortSources(resolved.first, hevcSupported) to
            resolved.second
    }

    /** Baris indikator kecil "memuat sumber lain". */
    private fun sourcesLoadingRow(loadingText: TextView): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(10), 0, dp(4))
        addView(
            ProgressBar(this@MainActivity),
            LinearLayout.LayoutParams(dp(18), dp(18))
        )
        addView(loadingText)
    }

    /** Tombol coba lagi sumber kosong, fokus TV ikut. */
    private fun sourcesRetryButton(detail: Api.Detail, ep: Episode, box: LinearLayout): Button {
        val retry = button("Coba lagi", accent = true)
        retry.setOnClickListener { loadSources(detail, ep, box) }
        if (isTv) retry.requestFocus()
        return retry
    }

    // Reset diag + log mulai pencarian sumber episode.
    private fun mulaiLoadSources(detail: Api.Detail, ep: Episode) {
        synchronized(diagLock) { lastSourceDiag = SourceDiag() }
        lastVariantCount = 0
        clogSumber("mulai", detail.item.provider, ep)
    }

    private fun loadSources(detail: Api.Detail, ep: Episode, box: LinearLayout) {
        mulaiLoadSources(detail, ep)
        val instance = screenInstance
        val generation = ++sourcesGeneration
        setStatus("Mencari sumber ${Logic.episodeLabel(ep)}…")

        // Muat bertahap (pemilik 2026-12-30 15:52): sumber
        // tampil satu-satu begitu tiap jalur resolve selesai,
        // bukan spinner besar lama lalu semua muncul sekaligus.
        // Tombol dipakai ulang per sumber (kunci sourceKey) dan
        // fokus D-pad ikut sumber yang sama saat sumber baru
        // masuk di atasnya; indikator "memuat sumber lain"
        // kecil di bawah daftar, bukan spinner besar.
        var displayedSources = emptyList<PlaySource>()
        var displayedCaptions = emptyList<Caption>()
        val buttonsByKey = LinkedHashMap<String, Button>()
        var lastShown = emptyList<PlaySource>()
        var gateFailed = false
        var sumberLogged = false
        val loadingText = text(
            "Memuat sumber…",
            13f,
            Color.rgb(154, 163, 178)
        ).apply { setPadding(dp(8), 0, 0, 0) }
        val loadingRow = sourcesLoadingRow(loadingText)

        fun sourcesStatusText(shown: List<PlaySource>, collecting: Boolean): String {
            val subtitle = if (displayedCaptions.isNotEmpty()) {
                " · subtitle ${displayedCaptions.first().lang}"
            } else {
                ""
            }
            val loading = if (collecting) " · memuat sumber lain…" else ""
            return if (shown.isEmpty()) {
                "Mencari sumber ${Logic.episodeLabel(ep)}…"
            } else {
                if (displayedSources.size > Logic.MAX_SOURCES_SHOWN) {
                    "${Logic.MAX_SOURCES_SHOWN} dari " +
                        "${displayedSources.size} sumber$subtitle$loading"
                } else {
                    "${displayedSources.size} sumber$subtitle$loading"
                }
            }
        }

        fun restoreSourceFocus(
            previousShown: List<PlaySource>,
            focusedKey: String?,
            shown: List<PlaySource>
        ) {
            // Fokus tidak bergeser: sumber fokus sama dipulihkan
            // sesudah urutan berubah; fokus yang sudah pindah ke
            // episode/Kembali tidak dirampas. Fokus awal TV hanya
            // bila belum ada fokus / fokus masih di kotak ini.
            val focusIndex = Logic.partialFocusIndex(
                previousShown,
                focusedKey,
                shown
            )
            val focusInBox = currentFocus == null ||
                currentFocus?.parent == box
            when {
                focusIndex >= 0 -> buttonsByKey[
                    Logic.sourceKey(shown[focusIndex])
                ]?.requestFocus()
                isTv && shown.isNotEmpty() && focusInBox -> buttonsByKey[
                    Logic.sourceKey(shown.first())
                ]?.requestFocus()
            }
        }

        fun render(collecting: Boolean) {
            val shown = displayedSources.take(Logic.MAX_SOURCES_SHOWN)
            val labels = Logic.sourceButtonLabels(shown)
            val previousShown = lastShown
            // Fokus sebelum daftar berubah: hanya bila memang
            // sedang di tombol sumber kotak ini.
            val focusedKey = (currentFocus as? Button)
                ?.takeIf { it.parent == box }
                ?.tag as? String
            val shownKeys = shown.map { Logic.sourceKey(it) }.toSet()
            buttonsByKey.keys.retainAll(shownKeys)
            box.removeAllViews()
            lastShown = shown
            if (!collecting && !sumberLogged) {
                sumberLogged = true
                clogSumberHasil(
                    detail,
                    ep,
                    displayedSources.size
                )
            }
            if (shown.isEmpty() && !collecting) {
                setStatus("Sumber kosong untuk episode ini.")
                // Error sumber tidak tampil kosong tanpa jalan
                // coba lagi (jaringan/provider pulih).
                box.addView(sourcesRetryButton(detail, ep, box))
                return
            }
            setStatus(sourcesStatusText(shown, collecting))
            for ((index, source) in shown.withIndex()) {
                val key = Logic.sourceKey(source)
                val btn = buttonsByKey.getOrPut(key) {
                    button(labels[index]).apply {
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        tag = key
                    }
                }
                btn.text = labels[index]
                // Handler selalu daftar+subtitle terbaru: klik
                // sumber parsial awal tetap dapat fallback dan
                // caption yang tiba belakangan.
                val captionsNow = displayedCaptions
                btn.setOnClickListener {
                    // Pilihan manual: rantai otomatis riwayat
                    // tidak ikut campur fallback berikutnya.
                    clearAutoPlayChain()
                    playerErrorFallbacks = 0
                    playSource(detail, ep, source, captionsNow, shown)
                }
                box.addView(
                    btn,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                )
            }
            if (collecting) {
                loadingText.text = if (shown.isEmpty()) {
                    "Memuat sumber…"
                } else {
                    "Memuat sumber lain…"
                }
                box.addView(loadingRow)
            }
            restoreSourceFocus(previousShown, focusedKey, shown)
        }

        fun applyPartial(srcs: List<PlaySource>, caps: List<Caption>, collecting: Boolean) {
            postUi {
                val current = Logic.shouldApplyAsync(
                    instance,
                    screenInstance,
                    generation,
                    sourcesGeneration
                )
                if (!current || gateFailed) return@postUi
                displayedSources = Logic.mergePartialSources(
                    displayedSources,
                    srcs,
                    hevcSupported
                )
                displayedCaptions = Logic.sortCaptions(
                    displayedCaptions + caps
                )
                render(collecting)
            }
        }

        render(collecting = true)
        runIo {
            try {
                // Provider sendiri dulu (perangkat per dub/tahap
                // + server, mana yang selesai tampil), provider
                // lain menyusul per provider tanpa mengosongkan
                // yang sudah tampil. Urutan akhir tetap Dub
                // Indonesia -> Sub Indonesia -> Original -> lain.
                val own = fetchSourcesForProgressive(detail, ep) { s, c ->
                    applyPartial(s, c, collecting = true)
                }
                applyPartial(own.first, own.second, collecting = true)
                val other = fetchOtherProviderSourcesProgressive(
                    detail,
                    ep,
                    ownEmpty = own.first.isEmpty()
                ) { s, c -> applyPartial(s, c, collecting = true) }
                applyPartial(other.first, other.second, collecting = false)
            } catch (e: Api.RoomGateException) {
                postUi {
                    val current = Logic.shouldApplyAsync(
                        instance,
                        screenInstance,
                        generation,
                        sourcesGeneration
                    )
                    if (!current || manualLeave) {
                        return@postUi
                    }
                    gateFailed = true
                    clogSumber(
                        "gagal", detail.item.provider, ep,
                        sebab = "roomgate"
                    )
                    pendingAfterRejoin = {
                        if (screenKind == "detail" &&
                            instance == screenInstance
                        ) {
                            loadSources(detail, ep, box)
                        }
                    }
                    scheduleRejoin(immediate = true)
                    setStatus("Koneksi room putus, menyambung lagi…")
                }
            }
        }
    }

    // ---------- player + sync ----------

    // Fallback error di tengah film: startPositionSec/startPlaying
    // lanjut persis posisi + keadaan putar saat gagal, bukan
    // resume tersimpan basi / selalu memutar walau sedang pause.
    private fun playSource(
        detail: Api.Detail, ep: Episode, source: PlaySource,
        captions: List<Caption>,
        sources: List<PlaySource> = listOf(source),
        startPositionSec: Double? = null,
        startPlaying: Boolean = true,
    ) {
        // Hasil preload yang diserahkan auto-next dipakai apa
        // adanya (tanpa resolve/register ulang); preload lain
        // dibatalkan karena judul/episode/sumber berganti.
        val preloaded = pendingPreloadedPlay?.takeIf {
            it.matches(detail, ep, source) &&
                !Logic.preloadStale(System.currentTimeMillis() - it.createdAtMs)
        }
        pendingPreloadedPlay = null
        val broadcastSync = !suppressSyncBroadcast
        suppressSyncBroadcast = false
        cancelPreloadAll()
        // Episode berikut judul sama selagi player aktif:
        // transisi mulus. Fallback sumber episode tujuan yang
        // sama mempertahankan penanda transisi itu.
        val prevDetail = nowDetail
        val prevEpisode = nowEpisode
        val sameTitle =
            prevDetail?.item?.detailPath == detail.item.detailPath
        val fallbackSameEpisode = pendingSeamlessTransition &&
            sameTitle &&
            Logic.sameEpisode(prevEpisode, ep)
        val episodeTransition = Logic.isEpisodeTransition(
            prevDetail?.item?.detailPath ?: "",
            prevEpisode,
            detail.item.detailPath,
            ep
        )
        pendingSeamlessTransition = episodeTransition || fallbackSameEpisode
        nowDetail = detail
        nowEpisode = ep
        nowSources = sources
        nowSourceIndex = sources.indexOf(source).coerceAtLeast(0)
        nowAdult = Logic.isAdultItem(detail.item)
        nowDetailText = listOf(
            Logic.cardTitle(detail.item),
            listOf(detail.item.year, detail.country, detail.item.genre)
                .filter { it.isNotEmpty() }.joinToString(" · "),
            detail.description,
        ).filter { it.isNotEmpty() }.joinToString("\n\n")
        setStatus("Menyiapkan putar…")
        clogPlay("mulai", source, ep)
        val instance = screenInstance
        val generation = ++playGeneration
        runIo {
            try {
                val streamPath = if (preloaded != null) {
                    preloaded.streamPath
                } else if (source.origin == "server") {
                    source.url
                } else {
                    api.registerSource(source)
                }
                // Perantara website wajib: player hanya stream
                // proksi opaque, tidak pernah URL CDN langsung.
                if (!Logic.isProxyStreamPath(streamPath)) {
                    throw IllegalStateException(Logic.GENERIC_ERROR)
                }
                val safeCaptions = preloaded?.captions
                    ?: registerCaptions(detail, captions)
                val chosenIndex = Logic.pickCaptionIndex(
                    safeCaptions, captionPrefLang, captionOff,
                )
                val caption = safeCaptions.getOrNull(chosenIndex)
                    ?: safeCaptions.firstOrNull()
                val resumeKey = Logic.resumeKey(
                    detail.item.provider, detail.item.detailPath, ep.se, ep.ep,
                )
                val savedPos = getSharedPreferences("tasirin", MODE_PRIVATE)
                    .getFloat(resumeKey, 0f).toDouble()
                val startPos = startPositionSec
                    ?: if (Logic.shouldResume(savedPos)) savedPos else 0.0
                postUi {
                    // Pilihan sumber lama yang selesai belakangan
                    // (atau sesudah Back/stop) tidak menimpa yang
                    // baru dan tidak menghidupkan film lagi.
                    if (!Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, playGeneration,
                        ) ||
                        (Logic.isAdultItem(detail.item) && !adultMode)
                    ) {
                        return@postUi
                    }
                    // Transisi episode berikut selesai resolve
                    // selagi aplikasi di latar: jangan memutar
                    // di latar; kembali ke player mengulanginya.
                    if (pendingEndedNext && appInBackground) {
                        pendingEndedNext = false
                        return@postUi
                    }
                    // Riwayat dicatat hanya bila sumber benar-benar
                    // siap diputar, bukan saat klik yang gagal
                    // register/jaringan.
                    recordHistory(detail.item, ep)
                    pendingResumeKey = resumeKey
                    if (startPos > 0) {
                        toast("Lanjut dari ${Logic.formatPosition(startPos)}")
                    }
                    currentCaptions = safeCaptions
                    captionIndex = chosenIndex
                    nowQualityLabel = Logic.sourceLabel(source)
                    val playTitle = Logic.playerTitle(detail.item, ep)
                    // Tanpa varian terbukti, mp4 diputar langsung
                    // dari perangkat ini (proksi ditolak CDN 428);
                    // sync di bawah tetap streamPath proksi + meta.
                    val directUrl = Logic.directMp4Url(source, sources)
                    currentSyncUrl = api.absolute(streamPath)
                    startPlayer(
                        directUrl.ifEmpty { api.absolute(streamPath) },
                        playTitle,
                        source.ext,
                        positionSec = startPos,
                        playing = startPlaying,
                    )
                    // Siarkan ke room hanya bila host: penonton
                    // yang memilih sumber sendiri tidak merebut sync.
                    // Host yang sedang reconnect: url diantrekan dan
                    // disiarkan sesudah joined, bukan hilang permanen.
                    val notJoined = !api.joined && everJoined
                    if (broadcastSync && !api.isHost && notJoined) {
                        pendingHostSync = "url" to JSONObject()
                            .put("url", streamPath)
                            .put("title", playTitle)
                            .put("position", startPos)
                            .put("playing", startPlaying)
                            .put(
                                "meta",
                                JSONObject()
                                    .put("id", detail.item.id)
                                    .put("detailPath", detail.item.detailPath)
                                    .put("se", ep.se).put("ep", ep.ep)
                                    .put("label", Logic.normalizeDubLabel(source.label))
                                    .put("quality", source.quality)
                                    .put("ext", source.ext)
                                    .put("captionUrl", caption?.url ?: "")
                                    .put("captionLang", caption?.lang ?: "")
                                    .put("captionExt", caption?.ext ?: "")
                                    .put("adult", Logic.isAdultItem(detail.item))
                                    .put("provider", source.provider),
                            )
                    }
                    if (broadcastSync && api.isHost) {
                        api.sendSync(
                            "url",
                            JSONObject()
                                .put("url", streamPath)
                                .put("title", playTitle)
                                .put("position", startPos)
                                .put("playing", startPlaying)
                                .put(
                                    "meta",
                                    JSONObject()
                                        .put("id", detail.item.id)
                                        .put("detailPath", detail.item.detailPath)
                                        .put("se", ep.se)
                                        .put("ep", ep.ep)
                                        .put("label", Logic.normalizeDubLabel(source.label))
                                        .put("quality", source.quality)
                                        .put("ext", source.ext)
                                        .put("captionUrl", caption?.url ?: "")
                                        .put("captionLang", caption?.lang ?: "")
                                        .put("captionExt", caption?.ext ?: "")
                                        .put("adult", Logic.isAdultItem(detail.item))
                                        .put("provider", source.provider)
                                )
                        )
                    }
                }
            } catch (e: Api.RoomGateException) {
                clogPlay("gagal", source, ep, "roomgate")
                // Register-source kena 401: sambung ulang lalu
                // ulangi pilihan sumber yang sama, bukan toast
                // "gabung room dulu" jalan buntu.
                postUi {
                    if (Logic.shouldApplyAsync(
                            instance, screenInstance,
                            generation, playGeneration,
                        ) && !manualLeave
                    ) {
                        pendingAfterRejoin = {
                            if (Logic.shouldApplyAsync(
                                    instance, screenInstance,
                                    generation, playGeneration,
                                ) && !manualLeave
                            ) playSource(
                                    detail, ep, source, captions, sources,
                                    startPositionSec, startPlaying,
                                )
                        }
                        scheduleRejoin(immediate = true)
                        setStatus("Koneksi room putus, menyambung lagi…")
                    }
                }
            } catch (e: Exception) {
                clogPlay(
                    "gagal", source, ep, Logic.clientLogSebabKelas(e)
                )
                pendingEndedNext = false
                postUi {
                    if (
                        !Logic.shouldApplyAsync(
                            instance,
                            screenInstance,
                            generation,
                            playGeneration
                        )
                    ) {
                        return@postUi
                    }
                    // Putar otomatis riwayat: register sumber
                    // gagal bukan jalan buntu, coba sumber
                    // berikut; habis jatah -> manual cadangan.
                    // Posisi diteruskan apa adanya; null berarti
                    // resume tersimpan dibaca ulang playSource.
                    if (autoPlayMatches(detail, ep)) {
                        val nextIndex = Logic.nextFallbackIndex(
                            sources,
                            nowSourceIndex
                        )
                        val next = sources.getOrNull(nextIndex)
                        if (
                            next != null &&
                            Logic.shouldTryNextAutoSource(
                                autoPlayAttempts,
                                sources,
                                nextIndex
                            )
                        ) {
                            autoPlayAttempts++
                            toast(
                                "Sumber gagal, mencoba sumber berikutnya…"
                            )
                            playSource(
                                detail,
                                ep,
                                next,
                                autoPlayCaptions,
                                sources,
                                startPositionSec = startPositionSec,
                                startPlaying = startPlaying
                            )
                        } else {
                            autoPlayManualFallback(detail)
                        }
                    } else {
                        toast(Logic.friendlyError(e))
                    }
                }
            }
        }
    }

    /**
     * Log player terstruktur (logcat tag TasirinPlayer):
     * codec/resolusi/bitrate/posisi/episode untuk menelusuri
     * artifact/kedipan, tanpa URL/token/cookie/judul.
     */
    private fun logPlayer(
        event: String,
        codec: String = "",
        width: Int = 0,
        height: Int = 0,
        bitrate: Int = 0
    ) {
        val ep = nowEpisode
        val meta = remoteMeta
        val episode = when {
            ep != null -> Logic.episodeLabel(ep)
            meta != null -> "S${meta.optInt("se")}E${meta.optInt("ep")}"
            else -> "-"
        }
        Log.i(
            "TasirinPlayer",
            Logic.playerLogLine(
                event,
                "codec=$codec w=$width h=$height bitrate=$bitrate",
                (player?.currentPosition ?: 0) / 1000.0,
                episode
            )
        )
        when (event) {
            "ready" -> clog("play", "siap")
            "buffering" -> {
                val now = System.currentTimeMillis()
                if (Logic.clientLogBufferingAllowed(
                        clientLogBufferingAtMs, now,
                    )
                ) {
                    clientLogBufferingAtMs = now
                    clog("play", "buffering")
                }
            }
            "video-format" -> clog(
                ClientLogEvent(
                    0, "play", status = "ok", kualitas = height,
                    kode = bitrate / 1000, sebab = "format"
                )
            )
            "decoder-init" -> clog(
                ClientLogEvent(
                    0, "play", status = "mulai", sebab = "decoder"
                )
            )
        }
    }

    private fun buildPlayer(): ExoPlayer {
        // Header token room/mode dewasa hanya ditambahkan
        // untuk alamat server sendiri: stream/subtitle absolut
        // pihak lain (mis. URL host) tidak menerima token.
        // Token/mode dibaca dinamis per request: token room
        // berotasi sesudah rejoin (server redeploy), token
        // tertangkap saat build dulu membuat segmen berikutnya
        // 401 padahal sesi sudah tersambung lagi.
        // Network interceptor (bukan application): jalan per
        // hop redirect, jadi token hanya ditambah pada hop
        // host server sendiri dan tidak ikut redirect lintas
        // host ke CDN asing (S1 challenge v0.1.63).
        val client = api.http.newBuilder().addNetworkInterceptor { chain ->
            val req = chain.request()
            if (!Logic.isServerUrl(req.url.toString())) {
                chain.proceed(req)
            } else {
                val b = req.newBuilder()
                val token = api.roomToken
                if (token.isNotEmpty()) b.header(S.H_ROOM, token)
                if (api.adultMode) b.header(S.H_ADULT, "1")
                chain.proceed(b.build())
            }
        }.build()
        val dataSourceFactory = OkHttpDataSource.Factory(client)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)
        // Representasi adaptif dibatasi resolusi layar: layar
        // 1080p/720p tidak men-decode 4K percuma.
        val metrics = resources.displayMetrics
        val size = Logic.maxVideoSizeForChoice(
            metrics.widthPixels,
            metrics.heightPixels,
            resolutionChoice
        )
        // Disimpan sebagai field: audit 2026-12-30, selector
        // lokal membuat pilihan resolusi tidak bisa diterapkan
        // saat film jalan dan ABR bebas naik-turun (kedipan).
        val selector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setMaxVideoSize(size.first, size.second)
                .build()
        }
        trackSelector = selector
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                Logic.BUFFER_MIN_MS,
                Logic.BUFFER_MAX_MS,
                Logic.BUFFER_FOR_PLAYBACK_MS,
                Logic.BUFFER_AFTER_REBUFFER_MS
            )
            .build()
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            // Fokus audio: telepon/aplikasi lain tidak bertumpuk
            // suara film; cabut headset menjeda, bukan speaker.
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    /** Gain volume tambahan ke sesi audio player aktif. */
    private fun applyVolumeBoost() {
        val exo = player ?: return
        runCatching {
            loudness?.release()
            loudness = android.media.audiofx.LoudnessEnhancer(
                exo.audioSessionId
            ).apply {
                setTargetGain(Logic.volumeGainMb(volumePercent))
                enabled = volumePercent > 100
            }
        }
    }

    private fun mediaItem(url: String, ext: String): MediaItem =
        mediaItem(url, ext, currentCaptions.getOrNull(captionIndex))

    private fun mediaItem(
        url: String,
        ext: String,
        chosenCaption: Caption?
    ): MediaItem {
        val builder = MediaItem.Builder().setUri(Uri.parse(url))
        when (Logic.normalizeStreamExt(ext)) {
            "mpd" -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
            "m3u8" -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            "mkv" -> builder.setMimeType(MimeTypes.VIDEO_MATROSKA)
        }
        val caption = chosenCaption
            ?.takeIf { Logic.isAllowedServerMediaUrl(it.url) }
        if (caption != null) {
            val sub = MediaItem.SubtitleConfiguration.Builder(
                Uri.parse(api.absolute(caption.url)),
            )
                .setMimeType(
                    when (Logic.captionMimeKind(caption.ext, caption.url)) {
                        "vtt" -> MimeTypes.TEXT_VTT
                        "ssa" -> MimeTypes.TEXT_SSA
                        "ttml" -> MimeTypes.APPLICATION_TTML
                        else -> MimeTypes.APPLICATION_SUBRIP
                    },
                )
                .setLanguage(caption.lang)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(sub))
        }
        return builder.build()
    }

    /**
     * Penonton: proksi mp4 gagal (428 IP server) -> resolve
     * mp4 sendiri dari meta dan putar langsung lokal. URL host
     * tidak pernah diterima; identitas sync tetap id proksi.
     */
    private fun tryViewerDirectMp4(
        exo: ExoPlayer,
        decoderError: Boolean = false,
    ): Boolean {
        val meta = remoteMeta
        // Decoder penonton gagal di stream host (mis. HEVC di
        // STB lama): resolve mp4 sendiri dari meta walau host
        // memutar DASH, identitas sync tetap id proksi host.
        val extOk = meta?.optString("ext")?.lowercase() == "mp4" ||
            decoderError
        val pathOk = meta?.optString("detailPath")?.isNotEmpty() == true
        val eligible = meta != null &&
            !api.isHost &&
            !viewerDirectTried &&
            extOk &&
            pathOk
        if (eligible && meta != null) {
            viewerDirectTried = true
            toast("Film gagal lewat server, mencoba langsung\u2026")
            val syncUrl = currentSyncUrl
            val title = remoteTitle
            val posSec = exo.currentPosition / 1000.0
            val wasPlaying = exo.playWhenReady
            runIo {
                val pick = resolveViewerDirectMp4(meta)
                postUi {
                    if (player === exo && currentSyncUrl == syncUrl) {
                        if (pick == null) {
                            toast(
                                "Film tidak bisa diputar. " +
                                    "Coba sumber lain."
                            )
                        } else {
                            applyingRemote = true
                            currentSyncUrl = syncUrl
                            startPlayer(
                                pick.second,
                                title,
                                "mp4",
                                positionSec = posSec,
                                playing = wasPlaying
                            )
                            postUiDelayed(
                                { applyingRemote = false },
                                REMOTE_HOLD_MS
                            )
                        }
                    }
                }
            }
        }
        return eligible
    }

    /** Resolve mp4 penonton sendiri; label/kualitas host didahulukan. */
    private fun resolveViewerDirectMp4(meta: JSONObject): Pair<PlaySource, String>? = runCatching {
        val provider = Logic.normalizeProvider(
            meta.optString("provider", Logic.FILM_PROVIDER)
        )
        val detail = enrichDetail(
            api.detail(
                provider,
                meta.optString("detailPath"),
                knownAdult = meta.optBoolean("adult"),
                id = meta.optString("id"),
            )
        )
        val ep = Episode(meta.optInt("se"), meta.optInt("ep"), "")
        val label = Logic.normalizeDubLabel(meta.optString("label"))
        val quality = meta.optInt("quality")
        fetchSourcesFor(detail, ep).first
            .map { it to Logic.directMp4Candidate(it) }
            .filter { it.second.isNotEmpty() }
            .sortedWith(
                compareBy<Pair<PlaySource, String>> {
                    val sameLabel =
                        Logic.normalizeDubLabel(it.first.label) == label
                    if (sameLabel) 0 else 1
                }.thenBy {
                    if (it.first.quality == quality) 0 else 1
                }.thenBy {
                    kotlin.math.abs(it.first.quality - quality)
                }
            ).firstOrNull()
    }.getOrNull()

    /** Lembar chat/detail/menu player sedang terbuka? */
    private fun playerSheetOpen(): Boolean = listOf(
        playerChatSheet,
        playerDetailBox,
        playerMenuBox,
        playerEpisodeBox
    ).any { it?.visibility == View.VISIBLE }

    /**
     * Lembar chat/detail terbuka: kontrol tengah+bawah
     * disembunyikan supaya tidak menutupi isi lembar (input
     * chat di bawah); pil atas tetap untuk menutup lembar.
     */
    private fun refreshPlayerChrome() {
        val sheet = playerChatSheet?.visibility == View.VISIBLE ||
            playerDetailBox?.visibility == View.VISIBLE ||
            playerEpisodeBox?.visibility == View.VISIBLE
        playerCenterRow?.visibility = if (sheet) View.GONE else View.VISIBLE
        playerBottomBar?.visibility = if (sheet) View.GONE else View.VISIBLE
    }

    /** Episode yang sedang diputar (lokal atau meta host). */
    private fun currentPlayingEpisode(): Episode? = nowEpisode
        ?: remoteMeta?.let { Episode(it.optInt("se"), it.optInt("ep"), "") }

    /**
     * Isi panel episode: judul + meta + grup per 50 (series
     * panjang) + daftar episode grup terpilih. Episode kini
     * terpilih, terfokus, dan digeser ke pandangan supaya
     * D-pad atas/bawah langsung memilih dari posisi kini.
     */
    private fun renderEpisodePanel(detail: Api.Detail, focusCurrent: Boolean) {
        val current = currentPlayingEpisode()
        playerEpisodeTitle?.text = Logic.cardTitle(detail.item)
        playerEpisodeMeta?.text = listOf(
            detail.item.year,
            detail.country,
            detail.item.genre
        ).filter { it.isNotEmpty() }.joinToString(" · ")
        val episodes = detail.episodes.ifEmpty {
            listOf(Episode(0, 0, "Film"))
        }
        val groups = Logic.episodeGroups(episodes)
        val groupIndex = Logic.episodePanelGroupIndex(episodes, current)
        playerEpisodeStatus?.text = if (
            episodes.size <= 1 && episodes.first().se == 0
        ) {
            "Film ini tidak punya daftar episode."
        } else {
            ""
        }
        renderEpisodeGroups(detail, groups, groupIndex, current)
        renderEpisodeRows(detail, groups[groupIndex].second, current, focusCurrent)
    }

    /** Chip grup episode per 50; grup kini terpilih. */
    private fun renderEpisodeGroups(
        detail: Api.Detail,
        groups: List<Pair<String, List<Episode>>>,
        groupIndex: Int,
        current: Episode?
    ) {
        val groupsBox = playerEpisodeGroups ?: return
        groupsBox.removeAllViews()
        groupsBox.visibility = if (groups.size > 1) {
            View.VISIBLE
        } else {
            View.GONE
        }
        if (groups.size <= 1) return
        val groupChips = ArrayList<Button>()
        for ((index, group) in groups.withIndex()) {
            val gChip = chip(group.first, selected = index == groupIndex)
            gChip.tag = "episode-group"
            gChip.setOnClickListener {
                groupChips.forEach { it.isSelected = it == gChip }
                // Jelajah grup dengan D-pad: fokus tetap di
                // chip grup, tidak dilompatkan ke baris episode.
                renderEpisodeRows(detail, group.second, current, false)
            }
            groupChips.add(gChip)
            groupsBox.addView(gChip, chipParams())
        }
        playerEpisodeGroupScroll?.let { scroll ->
            scrollChipIntoView(scroll, groupChips.getOrNull(groupIndex))
        }
    }

    /** Baris episode satu grup; baris kini terfokus. */
    private fun renderEpisodeRows(
        detail: Api.Detail,
        episodes: List<Episode>,
        current: Episode?,
        focusCurrent: Boolean
    ) {
        val list = playerEpisodeList ?: return
        list.removeAllViews()
        var currentRow: Button? = null
        for (ep in episodes) {
            val isCurrent = current != null &&
                ep.se == current.se &&
                ep.ep == current.ep
            val row = button(Logic.episodeRowLabel(ep, current), accent = isCurrent)
            row.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            row.tag = "episode-row"
            row.isSelected = isCurrent
            row.setOnClickListener { playEpisodeFromPanel(detail, ep) }
            if (isCurrent) currentRow = row
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.topMargin = dp(6)
            list.addView(row, params)
        }
        val target = currentRow ?: list.getChildAt(0) as? Button
        if (focusCurrent && target != null) {
            // Fokus + geser sesudah layout: baris kini
            // langsung terlihat walau E25 di tengah grup.
            list.post {
                val offset = dp(EPISODE_PANEL_SCROLL_OFFSET_DP)
                playerEpisodeScroll?.scrollTo(
                    0,
                    (target.top - offset).coerceAtLeast(0)
                )
                target.requestFocus()
            }
        }
    }

    /**
     * Buka panel episode samping kanan. Host/lokal memakai
     * detail yang sedang diputar; penonton mengambil detail
     * dari meta host (nowDetail kosong saat mengikuti host)
     * tanpa menimpa keadaan sync sebelum episode dipilih.
     */
    private fun openEpisodePanel() {
        if (screenKind != "player") return
        val box = playerEpisodeBox ?: return
        playerChatSheet?.visibility = View.GONE
        playerDetailBox?.visibility = View.GONE
        playerMenuBox?.visibility = View.GONE
        playerChatBtn?.isSelected = false
        playerDetailBtn?.isSelected = false
        playerGearBtn?.isSelected = false
        box.visibility = View.VISIBLE
        playerEpisodeBtn?.isSelected = true
        clearControllerSuppression()
        showPlayerControls()
        refreshPlayerChrome()
        scheduleControlsHide()
        // Detail panel penonton hanya dipakai bila masih
        // judul host kini; host pindah judul = muat ulang,
        // bukan daftar episode judul lama.
        val hostPath = remoteMeta?.optString("detailPath").orEmpty()
        val panelDetail = episodePanelDetail?.takeIf {
            hostPath.isEmpty() || it.item.detailPath == hostPath
        }
        if (panelDetail == null) episodePanelDetail = null
        val detail = nowDetail ?: panelDetail
        if (detail != null) {
            renderEpisodePanel(detail, focusCurrent = true)
        } else {
            loadEpisodePanelDetail(box)
        }
    }

    /** Penonton: ambil detail judul host dari meta sync. */
    private fun loadEpisodePanelDetail(box: View) {
        val meta = remoteMeta
        val detailPath = meta?.optString("detailPath").orEmpty()
        playerEpisodeTitle?.text = remoteTitle.ifEmpty { nowTitle }
        playerEpisodeMeta?.text = ""
        playerEpisodeGroups?.removeAllViews()
        playerEpisodeList?.removeAllViews()
        if (detailPath.isEmpty() || episodePanelLoading) {
            playerEpisodeStatus?.text = "Daftar episode belum tersedia."
            return
        }
        episodePanelLoading = true
        playerEpisodeStatus?.text = "Memuat episode…"
        val item = CatalogItem(
            id = meta?.optString("id").orEmpty(),
            title = remoteTitle.ifEmpty { nowTitle },
            type = if ((meta?.optInt("se") ?: 0) > 0) "series" else "movie",
            poster = "",
            year = "",
            genre = "",
            rating = "",
            detailPath = detailPath,
            provider = Logic.normalizeProvider(
                meta?.optString("provider")
                    ?.ifEmpty { Logic.FILM_PROVIDER } ?: Logic.FILM_PROVIDER
            ),
            adult = nowAdult
        )
        val instance = screenInstance
        runIo {
            val fetched = runCatching { fetchDetail(item) }
            postUi {
                episodePanelLoading = false
                applyEpisodePanelDetail(fetched, box, instance, detailPath)
            }
        }
    }

    /** Hasil ambil detail penonton masuk panel bila masih sama. */
    private fun applyEpisodePanelDetail(
        fetched: Result<Api.Detail>,
        box: View,
        instance: Int,
        detailPath: String
    ) {
        val stillOpen = instance == screenInstance &&
            screenKind == "player" &&
            box.visibility == View.VISIBLE
        if (!stillOpen) return
        fetched.onSuccess { loaded ->
            // Meta host sudah pindah judul selagi memuat:
            // detail lama tidak ditampilkan.
            val moved = remoteMeta?.optString("detailPath") != detailPath &&
                nowDetail == null
            if (moved) {
                playerEpisodeStatus?.text = "Daftar episode belum tersedia."
            } else {
                episodePanelDetail = loaded
                renderEpisodePanel(loaded, focusCurrent = true)
            }
        }.onFailure {
            playerEpisodeStatus?.text = "Gagal memuat episode. Coba lagi."
        }
    }

    /** Tutup panel episode, fokus balik ke player. */
    private fun closeEpisodePanel() {
        playerEpisodeBox?.visibility = View.GONE
        playerEpisodeBtn?.isSelected = false
        if (screenKind == "player") {
            refreshPlayerChrome()
            showPlayerControls(focusPlayPause = isTv)
        }
    }

    /**
     * Pilih episode dari panel: resolve sumber jalur sama
     * auto-next (Dub Indonesia teratas), lalu playSource.
     * Host menyiarkan ke room; penonton memilih sendiri
     * berhenti mengikuti sync supaya tidak diseret balik.
     */
    private fun playEpisodeFromPanel(detail: Api.Detail, ep: Episode) {
        val current = currentPlayingEpisode()
        val sameTitle = (nowDetail ?: episodePanelDetail)
            ?.item?.detailPath == detail.item.detailPath
        val sameEpisode = current != null &&
            ep.se == current.se &&
            ep.ep == current.ep
        if (sameTitle && sameEpisode) {
            closeEpisodePanel()
            return
        }
        playerEpisodeStatus?.text = "Mencari sumber ${Logic.episodeLabel(ep)}…"
        val generation = ++playGeneration
        runIo { resolveEpisodeFromPanel(detail, ep, generation) }
    }

    /** Resolve sumber episode pilihan panel (thread io). */
    private fun resolveEpisodeFromPanel(detail: Api.Detail, ep: Episode, generation: Int) {
        try {
            val resolved = resolveEpisodeSources(detail, ep)
            postUi {
                applyEpisodeFromPanel(detail, ep, generation, resolved)
            }
        } catch (e: Api.RoomGateException) {
            postUi { retryEpisodeFromPanel(detail, ep, generation) }
        } catch (e: Exception) {
            postUi {
                if (Logic.isCurrentGeneration(generation, playGeneration)) {
                    playerEpisodeStatus?.text = Logic.friendlyError(e)
                    toast(Logic.friendlyError(e))
                }
            }
        }
    }

    /** Sumber episode pilihan siap: putar atau laporkan kosong. */
    private fun applyEpisodeFromPanel(
        detail: Api.Detail,
        ep: Episode,
        generation: Int,
        resolved: Pair<List<PlaySource>, List<Caption>>
    ) {
        val current = Logic.isCurrentGeneration(generation, playGeneration) &&
            screenKind == "player"
        if (!current) return
        val sorted = resolved.first
        val first = Logic.preferredAutoSource(sorted, resolutionChoice)
        if (first == null) {
            playerEpisodeStatus?.text = "Sumber episode ini kosong."
            toast("Sumber episode ini kosong.")
        } else {
            if (!api.isHost) followingRoom = false
            playerErrorFallbacks = 0
            closeEpisodePanel()
            playSource(detail, ep, first, resolved.second, sorted)
        }
    }

    /** Register kena 401: sambung ulang lalu ulangi pilihan. */
    private fun retryEpisodeFromPanel(detail: Api.Detail, ep: Episode, generation: Int) {
        val current = Logic.isCurrentGeneration(generation, playGeneration) &&
            screenKind == "player" &&
            !manualLeave
        if (!current) return
        pendingAfterRejoin = {
            if (screenKind == "player" && !manualLeave) {
                playEpisodeFromPanel(detail, ep)
            }
        }
        scheduleRejoin(immediate = true)
        playerEpisodeStatus?.text = "Koneksi room putus, menyambung lagi…"
    }

    /** Tampilkan kontrol gambar sendiri + jadwal auto-hide. */
    private fun showPlayerControls(focusPlayPause: Boolean = false) {
        if (controllerSuppressed || screenKind != "player") return
        controllerVisible = true
        playerControlsBox?.visibility = View.VISIBLE
        updatePlayerControls()
        scheduleControlsHide()
        if (focusPlayPause) playerPlayPauseBtn?.requestFocus()
    }

    /** Sembunyikan kontrol; menu gear ikut tertutup. */
    private fun hidePlayerControls() {
        controllerVisible = false
        controlsHideRunnable?.let { main.removeCallbacks(it) }
        controlsHideRunnable = null
        playerControlsBox?.visibility = View.GONE
        playerMenuBox?.visibility = View.GONE
        playerGearBtn?.isSelected = false
        // Fokus D-pad tidak tertinggal di tombol tak terlihat:
        // tekanan berikut membangunkan kontrol (dispatchKeyEvent).
        if (screenKind == "player") playerView?.requestFocus()
    }

    /**
     * Auto-hide 4 detik ala YouTube: hanya saat memutar,
     * tanpa lembar terbuka, tidak sedang menggeser seek.
     * Pause/lembar/drag = periksa lagi nanti, kontrol tetap.
     */
    private fun scheduleControlsHide() {
        controlsHideRunnable?.let { main.removeCallbacks(it) }
        val hide = Runnable {
            if (!controllerVisible || screenKind != "player") {
                return@Runnable
            }
            if (Logic.shouldAutoHideControls(
                    player?.playWhenReady == true,
                    playerSheetOpen(),
                    seekDragging
                )
            ) {
                hidePlayerControls()
            } else {
                scheduleControlsHide()
            }
        }
        controlsHideRunnable = hide
        main.postDelayed(hide, Logic.CONTROLS_HIDE_MS)
    }

    /** Ikon play/pause + seek bar merah + waktu mengikuti player. */
    private fun updatePlayerControls() {
        val exo = player ?: return
        playerPlayPauseBtn?.setImageResource(
            if (exo.playWhenReady) {
                R.drawable.ic_player_pause
            } else {
                R.drawable.ic_player_play
            }
        )
        playerPlayPauseBtn?.contentDescription =
            if (exo.playWhenReady) "Jeda" else "Putar"
        val duration = exo.duration.coerceAtLeast(0)
        playerSeekBar?.keyProgressIncrement =
            Logic.seekKeyIncrement(duration)
        if (!seekDragging) {
            playerSeekBar?.progress =
                Logic.seekProgress(exo.currentPosition, duration)
            playerSeekBar?.secondaryProgress =
                Logic.seekProgress(exo.bufferedPosition, duration)
        }
        playerTimeView?.text =
            Logic.playerTimeLabel(exo.currentPosition, duration)
    }

    /** Tick 500 ms: seek/waktu jalan selama layar player. */
    private fun startPlayerTick() {
        playerTickRunnable?.let { main.removeCallbacks(it) }
        val tick = object : Runnable {
            override fun run() {
                if (screenKind != "player" || player == null) return
                player?.let {
                    // Transisi antrean sudah pindah item tapi
                    // handler belum jalan: posisi 0 episode
                    // baru jangan menimpa bukti tamat episode
                    // lama (revert seek 0 + pause pemilik
                    // 2027-01-02).
                    if (queuedNext == null ||
                        it.currentMediaItemIndex == 0
                    ) {
                        lastPosSec = it.currentPosition / 1000.0
                        lastDurSec = it.duration / 1000.0
                    }
                }
                if (controllerVisible) updatePlayerControls()
                main.postDelayed(this, PLAYER_TICK_MS)
            }
        }
        playerTickRunnable = tick
        main.postDelayed(tick, PLAYER_TICK_MS)
    }

    /** Tekan kontrol selama transisi: hanya input pengguna. */
    private fun suppressControllerForTransition(pv: PlayerView) {
        controllerSuppressed = Logic.shouldSuppressController(
            transition = true,
            userInput = false
        )
        // Kontrol gambar sendiri dimatikan total selama
        // transisi: tidak berkedip saat media berganti.
        pv.useController = false
        pv.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        hidePlayerControls()
    }

    /** D-pad/sentuh pengguna: kontrol boleh muncul lagi. */
    private fun clearControllerSuppression() {
        if (!controllerSuppressed) return
        controllerSuppressed = false
        playerView?.useController = false
        playerView?.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
    }

    /**
     * Episode berikut di player+view yang sama: frame terakhir
     * dipertahankan (keepContentOnPlayerReset), tidak ada
     * layar hitam/kontrol muncul, judul diganti di tempat,
     * chat/danmaku/anchor/fokus tidak dibangun ulang.
     */
    private fun startSeamlessPlayer(
        url: String,
        title: String,
        ext: String,
        positionSec: Double,
        playing: Boolean
    ) {
        val exo = player ?: return
        val pv = playerView ?: return
        playerTitleView?.text = title
        playerQualityView?.text = nowQualityLabel
        playerQualityView?.visibility =
            if (nowQualityLabel.isEmpty()) View.GONE else View.VISIBLE
        suppressControllerForTransition(pv)
        // Panel episode terbuka selagi auto-next: penanda
        // episode kini mengikuti, fokus tidak direbut.
        if (playerEpisodeBox?.visibility == View.VISIBLE) {
            (nowDetail ?: episodePanelDetail)?.let {
                renderEpisodePanel(it, focusCurrent = false)
            }
        }
        nowResumeKey = pendingResumeKey
        pendingResumeKey = ""
        lastResumeSavedPos = -1.0
        exo.setMediaItem(mediaItem(url, ext), (positionSec * 1000).toLong())
        exo.playWhenReady = playing
        exo.prepare()
    }

    private fun startPlayer(
        url: String, title: String, ext: String,
        positionSec: Double, playing: Boolean,
    ) {
        pendingEndedNext = false
        nowTitle = title
        currentExt = ext
        currentStreamUrl = url
        if (currentSyncUrl.isEmpty()) currentSyncUrl = url
        resumeClampPending = positionSec > 0
        val seamless = Logic.shouldSeamlessTransition(
            pendingSeamlessTransition,
            player != null,
            playerView != null,
            screenKind
        )
        pendingSeamlessTransition = false
        if (seamless) {
            startSeamlessPlayer(url, title, ext, positionSec, playing)
            return
        }
        controllerSuppressed = false
        // Panel chat katalog tertutup sebelum player tampil:
        // Back pertama keluar player, bukan menutup panel
        // yang tak terlihat di bawah frame.
        chatPanel?.visibility = View.GONE
        ++screenInstance
        screenKind = "player"
        // Film langsung landscape (HP sensorLandscape, TV landscape).
        applyOrientation("player")
        saveSession("player")
        // Auto fullscreen ala perintah pemilik: film langsung
        // layar penuh immersive landscape, TANPA panel chat
        // samping / judul "Diputar buat room" permanen yang
        // memakan layar. Chat = danmaku melayang + lembar
        // sementara dari kontrol; Detail dari kontrol/menu.
        val frame = FrameLayout(this)
        frame.setBackgroundColor(Color.BLACK)
        val pv = PlayerView(this).apply {
            // Kontrol gambar sendiri (pemilik 2026-12-30 15:54):
            // kontrol bawaan ExoPlayer tidak dipakai sama sekali.
            useController = false
            // Frame terakhir dipertahankan saat media berganti:
            // transisi episode tidak berkedip hitam.
            setKeepContentOnPlayerReset(true)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            // Ketuk video: kontrol tampil/sembunyi ala YouTube.
            var downX = 0f
            var downY = 0f
            setOnTouchListener { _, event ->
                clearControllerSuppression()
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        val moved = kotlin.math.abs(event.x - downX) +
                            kotlin.math.abs(event.y - downY)
                        if (moved < dp(24)) {
                            if (controllerVisible &&
                                !playerSheetOpen()
                            ) {
                                hidePlayerControls()
                            } else {
                                showPlayerControls()
                            }
                        }
                    }
                }
                true
            }
        }
        playerView = pv
        frame.addView(
            pv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        // Lapisan danmaku di atas video, tidak menangkap sentuh.
        val danmaku = FrameLayout(this).apply {
            isClickable = false
            isFocusable = false
        }
        danmakuLayer = danmaku
        frame.addView(
            danmaku,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        // Lembar chat sementara (kanan), tertutup secara bawaan.
        val chatSheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(235, 15, 17, 21))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
        }
        playerChatSheet = chatSheet
        playerSideCol = chatSheet
        val chatHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chatHead.addView(
            text("Chat room $roomCode", 15f, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val chatClose = smallButton("Tutup")
        chatClose.setOnClickListener {
            chatSheet.visibility = View.GONE
            refreshPlayerChrome()
            scheduleControlsHide()
            pv.requestFocus()
        }
        chatHead.addView(chatClose)
        chatSheet.addView(chatHead)
        val chatList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        chatListView = chatList
        val chatScroll = ScrollView(this).apply { addView(chatList) }
        chatSheet.addView(
            chatScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        val chatRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val chatInput = input("Tulis pesan…").apply {
            imeOptions =
                android.view.inputmethod.EditorInfo.IME_ACTION_SEND
        }
        val chatSend = smallButton("Kirim")
        fun doSendChat() {
            val msg = Logic.cleanChatInput(chatInput.text.toString())
            if (msg.isNotEmpty()) {
                if (!api.joined) {
                    toast("Koneksi room putus, menyambung lagi…")
                    scheduleRejoin(immediate = true)
                    return
                }
                if (!api.canSendChat()) {
                    toast("Tunggu sebentar sebelum kirim lagi…")
                    return
                }
                if (api.sendChat(msg)) {
                    chatInput.setText("")
                } else {
                    toast("Pesan belum terkirim, menyambung lagi…")
                    scheduleRejoin(immediate = true)
                }
            }
        }
        chatSend.setOnClickListener { doSendChat() }
        chatInput.setOnEditorActionListener { _, _, _ -> doSendChat(); true }
        chatRow.addView(
            chatInput,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        chatRow.addView(chatSend)
        chatSheet.addView(chatRow)
        frame.addView(
            chatSheet,
            FrameLayout.LayoutParams(
                dp(if (isTv) 420 else 320),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END,
            ),
        )
        // Kotak detail sementara dari kontrol, bukan panel permanen.
        val detailBox = ScrollView(this).apply {
            setBackgroundColor(Color.argb(235, 15, 17, 21))
            visibility = View.GONE
            addView(
                text(
                    nowDetailText.ifEmpty { title }, 14f,
                    Color.rgb(200, 206, 216),
                ).apply { setPadding(dp(16), dp(14), dp(16), dp(14)) },
            )
        }
        playerDetailBox = detailBox
        frame.addView(
            detailBox,
            FrameLayout.LayoutParams(
                dp(if (isTv) 460 else 340),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END,
            ),
        )
        // Panel episode samping kanan (pemilik 2027-01-01):
        // D-pad kanan / ikon episode memunculkannya, episode
        // dipilih langsung di sini tanpa keluar player.
        // Padding atas memberi ruang ikon bar atas di atasnya.
        val episodeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(235, 15, 17, 21))
            setPadding(dp(16), dp(56), dp(16), dp(12))
            visibility = View.GONE
        }
        playerEpisodeBox = episodeBox
        val episodeTitle = text("", 16f, bold = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        playerEpisodeTitle = episodeTitle
        episodeBox.addView(episodeTitle)
        val episodeMeta = text("", 13f, Color.rgb(154, 163, 178))
            .apply { setPadding(0, dp(4), 0, 0) }
        playerEpisodeMeta = episodeMeta
        episodeBox.addView(episodeMeta)
        episodeBox.addView(
            text("Episode", 15f, bold = true).apply {
                setPadding(0, dp(14), 0, dp(2))
            }
        )
        val episodeGroups = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        playerEpisodeGroups = episodeGroups
        val episodeGroupScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(episodeGroups)
            setPadding(0, dp(4), 0, dp(2))
        }
        playerEpisodeGroupScroll = episodeGroupScroll
        episodeBox.addView(episodeGroupScroll)
        val episodeList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        playerEpisodeList = episodeList
        val episodeScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(episodeList)
        }
        playerEpisodeScroll = episodeScroll
        episodeBox.addView(
            episodeScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        val episodeStatus = text("", 13f, Color.rgb(154, 163, 178))
            .apply { setPadding(0, dp(8), 0, 0) }
        playerEpisodeStatus = episodeStatus
        episodeBox.addView(episodeStatus)
        frame.addView(
            episodeBox,
            FrameLayout.LayoutParams(
                dp(if (isTv) 460 else 340),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END
            )
        )
        // Menu gear/kualitas sementara.
        val menuBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_player_menu)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            visibility = View.GONE
        }
        playerMenuBox = menuBox
        val qualityView = text(
            nowQualityLabel,
            PLAYER_SMALL_TEXT_SP,
            Color.rgb(154, 163, 178)
        ).apply {
            setPadding(dp(4), 0, dp(4), dp(8))
            visibility = if (nowQualityLabel.isEmpty()) View.GONE else View.VISIBLE
        }
        playerQualityView = qualityView
        menuBox.addView(qualityView)
        fun menuButton(label: String): Button = smallButton(label).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        fun menuParams(top: Int = 0) = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(PLAYER_MENU_BUTTON_DP)
        ).apply { topMargin = dp(top) }
        val menuSub = menuButton("Subtitle (CC)")
        menuSub.setOnClickListener { showSubtitleMenu(currentExt) }
        menuBox.addView(menuSub, menuParams())
        val menuResolution = menuButton("Resolusi: " + Logic.resolutionLabel(resolutionChoice))
        playerResolutionBtn = menuResolution
        menuResolution.setOnClickListener { showResolutionMenu() }
        menuBox.addView(menuResolution, menuParams(top = 6))
        val menuDanmaku = menuButton(
            "Chat lewat: " + if (danmakuOn) "Nyala" else "Mati",
        )
        menuDanmaku.setOnClickListener {
            danmakuOn = !danmakuOn
            getSharedPreferences("tasirin", MODE_PRIVATE).edit()
                .putString("danmaku", if (danmakuOn) "on" else "off").apply()
            menuDanmaku.text = "Chat lewat: " + if (danmakuOn) "Nyala" else "Mati"
            if (!danmakuOn) danmakuLayer?.removeAllViews()
        }
        menuBox.addView(menuDanmaku, menuParams(top = 6))
        frame.addView(
            menuBox,
            FrameLayout.LayoutParams(
                dp(
                    if (isTv) {
                        PLAYER_MENU_WIDTH_TV_DP
                    } else {
                        PLAYER_MENU_WIDTH_DP
                    }
                ),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.TOP,
            ).apply {
                topMargin = dp(50)
                marginEnd = dp(10)
            }
        )
        // Preload episode berikut senyap (pemilik 13:51):
        // tanpa indikator teks/toast apa pun.
        // Kontrol gambar sendiri ala YouTube (pemilik
        // 2026-12-30 15:54): pil atas ringkas satu baris
        // (kembali, judul, CC, Chat, Detail, gear — ikon garis
        // satu gaya, tidak bertumpuk), tengah mundur/play/maju,
        // bawah seek bar merah rapi + waktu + layar penuh.
        // Area kosong overlay tidak menangkap sentuh: ketuk
        // video di bawahnya tampil/sembunyi kontrol.
        val controlsBox = FrameLayout(this)
        playerControlsBox = controlsBox
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(16))
            setBackgroundResource(R.drawable.bg_player_top_scrim)
        }
        val back = playerIconButton(
            R.drawable.ic_player_back,
            "Kembali ke katalog"
        )
        back.setOnClickListener {
            if (!api.isHost) followingRoom = false
            if (api.isHost) {
                api.sendSync(
                    "stop",
                    JSONObject().put("position", 0).put("playing", false)
                )
            }
            exitFullscreen()
            releasePlayer()
            showCatalog()
        }
        topBar.addView(back)
        val titleView = text(title, PLAYER_TITLE_TEXT_SP, bold = true).apply {
            setPadding(dp(10), 0, dp(10), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        playerTitleView = titleView
        topBar.addView(
            titleView,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        fun topIcon(btn: android.widget.ImageButton) {
            val params = btn.layoutParams as LinearLayout.LayoutParams
            params.marginStart = dp(2)
            topBar.addView(btn, params)
        }
        val episodeBtn = playerIconButton(R.drawable.ic_player_episodes, "Episode")
        playerEpisodeBtn = episodeBtn
        episodeBtn.setOnClickListener {
            if (episodeBox.visibility == View.VISIBLE) {
                closeEpisodePanel()
            } else {
                openEpisodePanel()
            }
        }
        topIcon(episodeBtn)
        val ccBtn = playerIconButton(R.drawable.ic_player_cc, "Subtitle (CC)")
        ccBtn.setOnClickListener {
            showSubtitleMenu(currentExt)
            scheduleControlsHide()
        }
        topIcon(ccBtn)
        val chatBtn = playerIconButton(R.drawable.ic_nav_chat, "Chat")
        playerChatBtn = chatBtn
        chatBtn.setOnClickListener {
            detailBox.visibility = View.GONE
            episodeBox.visibility = View.GONE
            episodeBtn.isSelected = false
            menuBox.visibility = View.GONE
            chatSheet.visibility =
                if (chatSheet.visibility == View.VISIBLE) View.GONE
                else View.VISIBLE
            chatBtn.isSelected = chatSheet.visibility == View.VISIBLE
            if (chatSheet.visibility == View.VISIBLE) renderChat(force = true)
            refreshPlayerChrome()
            scheduleControlsHide()
        }
        topIcon(chatBtn)
        val detailBtn = playerIconButton(R.drawable.ic_player_info, "Detail")
        playerDetailBtn = detailBtn
        detailBtn.setOnClickListener {
            chatSheet.visibility = View.GONE
            chatBtn.isSelected = false
            episodeBox.visibility = View.GONE
            episodeBtn.isSelected = false
            menuBox.visibility = View.GONE
            val open = detailBox.visibility != View.VISIBLE
            detailBox.visibility = if (open) View.VISIBLE else View.GONE
            detailBtn.isSelected = open
            refreshPlayerChrome()
            scheduleControlsHide()
        }
        topIcon(detailBtn)
        val gearBtn = playerIconButton(
            R.drawable.ic_nav_gear,
            "Pengaturan player"
        )
        playerGearBtn = gearBtn
        gearBtn.setOnClickListener {
            menuBox.visibility =
                if (menuBox.visibility == View.VISIBLE) View.GONE
                else View.VISIBLE
            gearBtn.isSelected = menuBox.visibility == View.VISIBLE
            scheduleControlsHide()
        }
        topIcon(gearBtn)
        playerTopBar = topBar
        controlsBox.addView(
            topBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )
        // Tengah: mundur 10 detik, play/pause besar, maju 10.
        val centerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val rewBtn = playerIconButton(
            R.drawable.ic_player_rew,
            "Mundur 10 detik",
            sizeDp = 48,
            center = true
        ).apply { setPadding(dp(12), dp(12), dp(12), dp(12)) }
        rewBtn.setOnClickListener {
            player?.let { exo ->
                exo.seekTo(
                    Logic.skipPositionMs(
                        exo.currentPosition,
                        -Logic.SKIP_MS,
                        exo.duration.coerceAtLeast(0)
                    )
                )
            }
            updatePlayerControls()
            scheduleControlsHide()
        }
        centerRow.addView(rewBtn)
        val playPauseBtn = playerIconButton(
            R.drawable.ic_player_pause,
            "Jeda",
            sizeDp = 60,
            center = true
        ).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        playerPlayPauseBtn = playPauseBtn
        playPauseBtn.setOnClickListener {
            player?.let { exo -> exo.playWhenReady = !exo.playWhenReady }
            updatePlayerControls()
            scheduleControlsHide()
        }
        val playParams =
            playPauseBtn.layoutParams as LinearLayout.LayoutParams
        playParams.marginStart = dp(20)
        playParams.marginEnd = dp(20)
        centerRow.addView(playPauseBtn, playParams)
        val fwdBtn = playerIconButton(
            R.drawable.ic_player_fwd,
            "Maju 10 detik",
            sizeDp = 48,
            center = true
        ).apply { setPadding(dp(12), dp(12), dp(12), dp(12)) }
        playerFwdBtn = fwdBtn
        fwdBtn.setOnClickListener {
            player?.let { exo ->
                exo.seekTo(
                    Logic.skipPositionMs(
                        exo.currentPosition,
                        Logic.SKIP_MS,
                        exo.duration.coerceAtLeast(0)
                    )
                )
            }
            updatePlayerControls()
            scheduleControlsHide()
        }
        centerRow.addView(fwdBtn)
        playerCenterRow = centerRow
        controlsBox.addView(
            centerRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        // Bawah: seek bar merah + waktu + layar penuh.
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(16), dp(12), dp(6))
            setBackgroundResource(R.drawable.bg_player_bottom_scrim)
        }
        val seekBar = android.widget.SeekBar(this).apply {
            max = Logic.SEEK_BAR_MAX
            keyProgressIncrement = 10
            progressDrawable = getDrawable(R.drawable.player_seek_progress)
            thumb = getDrawable(R.drawable.player_seek_thumb)
            splitTrack = false
            setPadding(dp(8), 0, dp(8), 0)
            contentDescription = "Geser posisi film"
            setOnSeekBarChangeListener(
                object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        bar: android.widget.SeekBar?,
                        progress: Int,
                        fromUser: Boolean
                    ) {
                        if (fromUser) {
                            // Waktu mengikuti geseran; seek nyata
                            // saat dilepas / tombol D-pad selesai.
                            val duration =
                                player?.duration?.coerceAtLeast(0) ?: 0L
                            playerTimeView?.text = Logic.playerTimeLabel(
                                Logic.seekPositionMs(progress, duration),
                                duration
                            )
                        }
                    }

                    override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {
                        seekDragging = true
                    }

                    override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {
                        seekDragging = false
                        val exo = player ?: return
                        exo.seekTo(
                            Logic.seekPositionMs(
                                bar?.progress ?: 0,
                                exo.duration.coerceAtLeast(0)
                            )
                        )
                        scheduleControlsHide()
                    }
                }
            )
            // D-pad kiri/kanan di seek bar: seek langsung
            // (SeekBar mengubah progres, seek saat tombol lepas
            // tidak ada di D-pad) — tangani key up sendiri.
            setOnKeyListener { _, keyCode, event ->
                val seekKey = keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                if (event.action == KeyEvent.ACTION_UP && seekKey) {
                    val exo = player
                    if (exo != null) {
                        exo.seekTo(
                            Logic.seekPositionMs(
                                progress,
                                exo.duration.coerceAtLeast(0)
                            )
                        )
                    }
                    scheduleControlsHide()
                }
                false
            }
        }
        playerSeekBar = seekBar
        bottomBar.addView(
            seekBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(28)
            )
        )
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val timeView = text("0:00", PLAYER_SMALL_TEXT_SP).apply {
            setPadding(dp(8), 0, dp(10), 0)
        }
        playerTimeView = timeView
        bottomRow.addView(timeView)
        bottomRow.addView(
            View(this),
            LinearLayout.LayoutParams(0, dp(1), 1f)
        )
        val fsBtn = playerIconButton(
            if (isFullscreen) {
                R.drawable.ic_player_exit_fullscreen
            } else {
                R.drawable.ic_player_fullscreen
            },
            Logic.fullscreenLabel(isFullscreen)
        )
        playerFsBtn = fsBtn
        fsBtn.setOnClickListener {
            if (isFullscreen) exitFullscreen() else enterFullscreen()
            scheduleControlsHide()
        }
        bottomRow.addView(fsBtn)
        bottomBar.addView(bottomRow)
        playerBottomBar = bottomBar
        controlsBox.addView(
            bottomBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        frame.addView(
            controlsBox,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        // Menu gear di atas overlay kontrol.
        frame.bringChildToFront(menuBox)
        show(frame)
        renderChat()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        danmakuLaneFreeAt.fill(0)
        enterFullscreen()

        releasePlayer(keepView = true)
        nowResumeKey = pendingResumeKey
        pendingResumeKey = ""
        val exo = buildPlayer()
        player = exo
        pv.player = exo
        exo.setMediaItem(mediaItem(url, ext), (positionSec * 1000).toLong())
        exo.playWhenReady = playing
        exo.prepare()
        exo.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(
                playWhenReady: Boolean, reason: Int,
            ) {
                if (exo !== player) return
                // Host memutar ulang dari akhir: pindah episode
                // berikut yang menunggu preload batal.
                if (playWhenReady) pendingEndedNext = false
                // Ikon play/pause + auto-hide mengikuti keadaan,
                // termasuk pause/play dari sync host.
                updatePlayerControls()
                if (controllerVisible) scheduleControlsHide()
                if (applyingRemote || !api.isHost) return
                // playWhenReady, bukan isPlaying: buffering host
                // dulu menyiarkan pause ke seluruh room.
                api.sendSync(
                    if (playWhenReady) "play" else "pause",
                    JSONObject()
                        .put("position", exo.currentPosition / 1000.0)
                        .put("playing", playWhenReady),
                )
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (exo !== player) return
                if (reason ==
                    Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                ) {
                    // Tangkap akhir episode lama; posisi baru
                    // (0 episode berikut) jangan menimpa
                    // lastPos sebelum gerbang transisi jalan.
                    queuedEndedPosSec =
                        oldPosition.positionMs / 1000.0
                    queuedEndedDurSec = lastDurSec
                } else {
                    lastPosSec = newPosition.positionMs / 1000.0
                    lastDurSec = exo.duration / 1000.0
                }
                Log.i(
                    "TasirinPlayer",
                    "event=discontinuity reason=" +
                        "${Logic.seekReasonName(reason)} " +
                        "oldSec=${oldPosition.positionMs / 1000} " +
                        "newSec=${newPosition.positionMs / 1000}"
                )
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    pendingEndedNext = false
                }
                if (applyingRemote || !api.isHost) return
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    api.sendSync(
                        "seek",
                        JSONObject()
                            .put("position", newPosition.positionMs / 1000.0)
                            .put("playing", exo.playWhenReady),
                    )
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (exo !== player) return
                // Kunci satu track adaptif sejak manifest
                // terbaca, termasuk Otomatis: ABR bebas
                // naik-turun ladder 4:3 video lama membuat
                // decoder STB konfigurasi ulang + scaling
                // berubah (glitch artifact pemilik
                // 2026-12-31). Sama website yang mengunci
                // satu level. Mp4 tunggal tidak terpengaruh.
                lockCurrentTrack(exo)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (exo !== player) return
                if (playbackState == Player.STATE_BUFFERING) {
                    logPlayer("buffering")
                }
                if (playbackState == Player.STATE_READY) {
                    logPlayer("ready")
                }
                if (playbackState == Player.STATE_READY &&
                    resumeClampPending
                ) {
                    // Hanya resume awal sekali: seek manual ke 15
                    // detik terakhir / buffering dekat akhir tidak
                    // boleh memutar ulang film dari awal.
                    resumeClampPending = false
                    val durSec = exo.duration / 1000.0
                    val posSec = exo.currentPosition / 1000.0
                    if (durSec > 0 && posSec > durSec - 15) {
                        applyingRemote = true
                        exo.seekTo(0)
                        postUiDelayed({ applyingRemote = false }, 800)
                    }
                }
                if (playbackState == Player.STATE_READY) {
                    // Transisi selesai buffering: indikator
                    // buffering normal lagi, kontrol tetap
                    // ditekan sampai input pengguna.
                    if (controllerSuppressed) {
                        playerView?.setShowBuffering(
                            PlayerView.SHOW_BUFFERING_WHEN_PLAYING
                        )
                    }
                    // Putar otomatis riwayat berhasil: rantai
                    // selesai, error tengah film kembali jalur
                    // fallback biasa (maks 2 sumber berikut).
                    clearAutoPlayChain()
                    // Pilihan resolusi dikunci lagi di manifest
                    // baru (episode berikut/fallback) hanya bila
                    // track aktif belum sesuai, supaya tidak
                    // memicu buffering ulang tiap READY.
                    lockCurrentTrack(exo)
                    applyVolumeBoost()
                    maybePreloadNext()
                }
                if (playbackState == Player.STATE_ENDED) {
                    val reallyEnded = Logic.isReallyEnded(
                        exo.currentPosition / 1000.0,
                        exo.duration / 1000.0
                    )
                    if (reallyEnded) {
                        clog("play", "selesai")
                        // Film selesai: resume dibersihkan supaya
                        // putar ulang mulai dari awal.
                        if (nowResumeKey.isNotEmpty()) {
                            getSharedPreferences("tasirin", MODE_PRIVATE)
                                .edit().remove(nowResumeKey).apply()
                        }
                        maybeAutoNext()
                    } else {
                        // Ended palsu tengah episode (durasi
                        // manifest/mp4 salah/seek lewat akhir):
                        // jangan loncat episode berikut, tampilkan
                        // kontrol supaya bisa seek/putar lagi.
                        Log.i(
                            "TasirinPlayer",
                            "event=ended-rejected posSec=" +
                                "${exo.currentPosition / 1000} " +
                                "durSec=${exo.duration / 1000}"
                        )
                        clearControllerSuppression()
                        showPlayerControls(focusPlayPause = isTv)
                    }
                }
            }

            override fun onMediaItemTransition(
                mediaItem: MediaItem?,
                reason: Int
            ) {
                if (exo !== player) return
                // Transisi otomatis ke antrean episode berikut:
                // keadaan/sync menyusul di sini, putarnya sudah
                // jalan tanpa prepare ulang (jeda hilang).
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    queuedNext != null
                ) {
                    applyQueuedTransition(exo)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (exo !== player) return
                // Error antrean: keadaan berikut diterapkan dulu.
                applyQueuedOnError(exo)
                logPlayerError(error)
                val decoderError = Logic.isDecoderErrorCode(error.errorCode)
                if (tryViewerDirectMp4(exo, decoderError)) return
                val detail = nowDetail
                val ep = nowEpisode
                val nextIndex = Logic.nextFallbackIndex(
                    nowSources, nowSourceIndex, decoderError,
                )
                val next = nowSources.getOrNull(nextIndex)
                if (
                    detail != null &&
                    ep != null &&
                    autoPlayMatches(detail, ep)
                ) {
                    // Putar otomatis riwayat gagal sebelum READY:
                    // sumber berikut berurutan sampai jatah habis,
                    // lalu pilihan manual cadangan. Posisi 0
                    // (error sebelum jalan) tidak menimpa resume
                    // tersimpan: null = baca ulang di playSource.
                    if (
                        next != null &&
                        Logic.shouldTryNextAutoSource(
                            autoPlayAttempts,
                            nowSources,
                            nextIndex
                        )
                    ) {
                        autoPlayAttempts++
                        toast("Sumber gagal, mencoba sumber berikutnya…")
                        val posSec = exo.currentPosition / 1000.0
                        playSource(
                            detail,
                            ep,
                            next,
                            autoPlayCaptions,
                            nowSources,
                            startPositionSec = if (posSec > 0) posSec else null,
                            startPlaying = exo.playWhenReady
                        )
                    } else {
                        autoPlayManualFallback(detail)
                    }
                } else if (
                    detail != null &&
                    ep != null &&
                    next != null &&
                    playerErrorFallbacks < 2
                ) {
                    playerErrorFallbacks++
                    toast("Sumber gagal, mencoba sumber berikutnya…")
                    playSource(
                        detail, ep, next, currentCaptions, nowSources,
                        startPositionSec = exo.currentPosition / 1000.0,
                        startPlaying = exo.playWhenReady,
                    )
                } else {
                    toast("Film tidak bisa diputar. Coba sumber lain.")
                    showPlayerControlsAfterError()
                }
            }
        })
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                // Ganti resolusi/codec ABR tercatat di sini:
                // kedipan bersamaan baris ini = ABR/decoder.
                logPlayer(
                    "video-format",
                    format.sampleMimeType ?: "",
                    format.width,
                    format.height,
                    format.bitrate
                )
                if (lastVideoHeight > 0 &&
                    format.height > 0 &&
                    format.height != lastVideoHeight
                ) {
                    reportArtifact("kualitas-berubah", format)
                }
                if (format.height > 0) {
                    lastVideoHeight = format.height
                }
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                logPlayer("decoder-init", decoderName)
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                if (Logic.shouldLogDroppedFrames(droppedFrames)) {
                    Log.i(
                        "TasirinPlayer",
                        "event=dropped-frames count=$droppedFrames elapsedMs=$elapsedMs"
                    )
                    reportArtifact(
                        "frame-drop",
                        player?.videoFormat,
                        droppedFrames
                    )
                }
            }
        })
        // Kontrol gambar sendiri tampil awal lalu auto-hide;
        // TV fokus play/pause, HP tanpa cincin fokus sentuh.
        showPlayerControls(focusPlayPause = isTv)
        if (!isTv) pv.requestFocus()
        startPlayerTick()
        scheduleAnchor()
    }

    /** Error/tamat player: kontrol tampil, bukan layar hitam. */
    private fun showPlayerControlsAfterError() {
        clearControllerSuppression()
        showPlayerControls(focusPlayPause = isTv)
    }

    /** Ikon+label tombol layar penuh mengikuti keadaan nyata. */
    private fun refreshFullscreenButton() {
        playerFsBtn?.setImageResource(
            if (isFullscreen) {
                R.drawable.ic_player_exit_fullscreen
            } else {
                R.drawable.ic_player_fullscreen
            }
        )
        playerFsBtn?.contentDescription =
            Logic.fullscreenLabel(isFullscreen)
    }

    /** Layar penuh immersive: bar sistem sembunyi, film melebar. */
    private fun enterFullscreen() {
        // Auto fullscreen sejak film diputar: immersive landscape,
        // video memenuhi layar, panel hanya sementara dari kontrol.
        isFullscreen = true
        // Auto-fullscreen dulu tidak memperbarui ikon: tombol
        // tetap bergambar "masuk penuh" padahal sudah penuh.
        refreshFullscreenButton()
        applyOrientation("player")
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (!controllerSuppressed) showPlayerControls()
    }

    private fun exitFullscreen() {
        if (!isFullscreen) return
        isFullscreen = false
        refreshFullscreenButton()
        showPlayerControls()
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
    }

    /** Kunci satu track adaptif sesuai layar/pilihan. */
    private fun lockCurrentTrack(exo: ExoPlayer) {
        val metrics = resources.displayMetrics
        val size = Logic.maxVideoSizePx(
            metrics.widthPixels,
            metrics.heightPixels
        )
        val target = Logic.autoLockHeight(
            currentVideoTrackSizes(),
            size.first,
            size.second,
            resolutionChoice
        )
        if (target != null && exo.videoFormat?.height != target) {
            lockTrackHeight(target)
        }
    }

    /** Ukuran track video adaptif yang benar-benar ada. */
    private fun currentVideoTrackSizes(): List<Pair<Int, Int>> {
        val groups = player?.currentTracks?.groups.orEmpty()
        return groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { group ->
                (0 until group.length)
                    .filter { group.isTrackSupported(it) }
                    .map {
                        val f = group.getTrackFormat(it)
                        f.width to f.height
                    }
            }
            .filter { it.first > 0 && it.second > 0 }
    }

    /**
     * Laporkan artifact ke log server (throttle 10 detik,
     * whitelist endpoint sama website, tanpa URL/token/
     * judul) supaya sebab glitch terbukti, bukan logcat STB
     * yang tidak terbaca.
     */
    private fun reportArtifact(
        sebab: String,
        format: androidx.media3.common.Format?,
        dropped: Int = 0
    ) {
        val now = System.currentTimeMillis()
        if (now - artifactLogAtMs < Logic.ARTIFACT_LOG_THROTTLE_MS) return
        artifactLogAtMs = now
        val ext = currentExt
        val quality = nowSources.getOrNull(nowSourceIndex)?.quality ?: 0
        val posisi = ((player?.currentPosition ?: 0) / 1000).toInt()
        val body = JSONObject()
            .put("sebab", sebab)
            .put("ext", ext)
            .put("quality", quality)
            .put("ke", format?.height ?: 0)
            .put("width", format?.width ?: 0)
            .put("height", format?.height ?: 0)
            .put("posisi", posisi)
            .put("dropped", dropped)
        runIo { api.artifactLog(body) }
    }

    /** Track video pendukung setinggi [height] piksel. */
    private fun trackMatch(height: Int): Pair<Tracks.Group, Int>? {
        val groups = player?.currentTracks?.groups.orEmpty()
        return groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { group ->
                (0 until group.length)
                    .filter { i ->
                        group.getTrackFormat(i).height == height &&
                            group.isTrackSupported(i)
                    }
                    .map { group to it }
            }
            .maxByOrNull { (group, i) ->
                group.getTrackFormat(i).width
            }
    }

    /** Kunci track setinggi piksel persis (hasil autoLock). */
    private fun lockTrackHeight(height: Int): Boolean {
        val match = trackMatch(height)
        val selector = trackSelector
        if (match != null && selector != null) {
            selector.parameters = selector.parameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .addOverride(
                    TrackSelectionOverride(
                        match.first.mediaTrackGroup,
                        match.second
                    )
                )
                .build()
        }
        return match != null && selector != null
    }

    /**
     * Kunci track adaptif ke resolusi pilihan nominal bila
     * ladder manifest sekarang bisa memenuhinya: ganti tanpa
     * restart, posisi jalan terus. Nominal, bukan tinggi
     * piksel persis: track 720p film layar lebar tingginya
     * 536, mencari height == 720 tidak pernah ketemu dan
     * resolusi diam tidak terganti (pemilik 2027-01-02).
     * Cap ukuran ikut diperbarui ke nominal track terkunci:
     * cap pilihan sebelumnya yang lebih kecil tidak boleh
     * menahan track pilihan baru. False = ladder tidak bisa
     * (track tunggal beda nominal), pemanggil pindah sumber.
     */
    private fun lockAdaptiveTrack(choice: Int): Boolean {
        val target = Logic.trackHeightForChoice(
            currentVideoTrackSizes(),
            choice
        )
        val match = target?.let { trackMatch(it) }
        val selector = trackSelector
        return if (match != null && selector != null) {
            val format = match.first.getTrackFormat(match.second)
            val metrics = resources.displayMetrics
            val size = Logic.maxVideoSizeForChoice(
                metrics.widthPixels,
                metrics.heightPixels,
                Logic.nominalQuality(format.width, format.height)
            )
            selector.parameters = selector.parameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(size.first, size.second)
                .addOverride(
                    TrackSelectionOverride(
                        match.first.mediaTrackGroup,
                        match.second
                    )
                )
                .build()
            true
        } else {
            false
        }
    }

    /** Batas ABR mengikuti pilihan; Otomatis = batas layar. */
    private fun applyResolutionCap() {
        val metrics = resources.displayMetrics
        val size = Logic.maxVideoSizeForChoice(
            metrics.widthPixels,
            metrics.heightPixels,
            resolutionChoice
        )
        trackSelector?.let { selector ->
            selector.parameters = selector.parameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(size.first, size.second)
                .build()
        }
    }

    /**
     * Terapkan pilihan resolusi: tersimpan, track adaptif
     * dikunci di tempat, mp4/sumber tunggal pindah sumber
     * dub yang sama di posisi yang sama (transisi mulus,
     * tanpa menyiarkan sync: penonton/host lain tidak
     * dipaksa ikut resolusi perangkat ini). Resolusi yang
     * tidak ada di dub sama tidak mengganti dub.
     */
    private fun applyResolution(choice: Int) {
        resolutionChoice = Logic.sanitizeResolutionChoice(choice)
        getSharedPreferences("tasirin", MODE_PRIVATE).edit()
            .putInt("resolutionChoice", resolutionChoice).apply()
        playerResolutionBtn?.text =
            "Resolusi: " + Logic.resolutionLabel(resolutionChoice)
        val exo = player
        when {
            exo == null -> Unit
            resolutionChoice <= 0 -> {
                applyResolutionCap()
                // Otomatis tetap kunci satu track tertinggi
                // muat layar, bukan ABR bebas naik-turun.
                lockCurrentTrack(exo)
                toast("Resolusi otomatis")
            }
            lockAdaptiveTrack(resolutionChoice) -> {
                toast("Resolusi " + Logic.resolutionLabel(resolutionChoice))
            }
            else -> {
                applyResolutionCap()
                // Jujur bila tidak ada yang bisa diganti:
                // toast sukses padahal diam saja membuat
                // pilihan terasa "kadang tidak terganti".
                if (switchSourceForResolution(exo)) {
                    toast(
                        "Resolusi " +
                            Logic.resolutionLabel(resolutionChoice)
                    )
                } else {
                    toast(
                        "Resolusi " +
                            Logic.resolutionLabel(resolutionChoice) +
                            " tidak tersedia untuk judul ini."
                    )
                }
            }
        }
    }

    /**
     * Pindah sumber dub sama pada resolusi pilihan.
     * True = pindah jalan, atau sumber sekarang memang
     * sudah resolusi itu. False = tidak ada sumber dub
     * sama pada resolusi itu, tidak ada yang berubah.
     */
    private fun switchSourceForResolution(exo: ExoPlayer): Boolean {
        val detail = nowDetail
        val ep = nowEpisode
        val target = Logic.pickSourceForResolution(
            nowSources,
            nowSourceIndex,
            resolutionChoice,
            hevcSupported
        )
        val current = nowSources.getOrNull(nowSourceIndex)
        return when {
            detail == null || ep == null || target == null -> false
            target === current ->
                current.quality == resolutionChoice
            else -> {
                pendingSeamlessTransition = true
                suppressSyncBroadcast = true
                playSource(
                    detail,
                    ep,
                    target,
                    currentCaptions,
                    nowSources,
                    exo.currentPosition / 1000.0,
                    exo.playWhenReady
                )
                true
            }
        }
    }

    /** Menu resolusi: Otomatis + yang tersedia, fokus D-pad. */
    private fun showResolutionMenu() {
        val choices = Logic.resolutionChoices(
            nowSources,
            nowSourceIndex,
            currentVideoTrackSizes()
        )
        if (choices.isEmpty()) {
            toast("Resolusi lain tidak tersedia untuk judul ini.")
        } else {
            showResolutionDialog(choices)
        }
    }

    private fun showResolutionDialog(choices: List<Int>) {
        val dialog = android.app.Dialog(this)
        activeDialog = dialog
        val dialogStream = currentStreamUrl
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_modal)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        col.addView(text("Resolusi", 18f, bold = true))
        val all = listOf(0) + choices
        for (choice in all) {
            val label = (if (choice == resolutionChoice) "✓ " else "") +
                Logic.resolutionLabel(choice)
            val btn = button(label, accent = choice == resolutionChoice)
            btn.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            btn.setOnClickListener {
                dialog.dismiss()
                if (currentStreamUrl == dialogStream) {
                    applyResolution(choice)
                }
            }
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.topMargin = dp(8)
            col.addView(btn, params)
        }
        val scroll = ScrollView(this).apply { addView(col) }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            val clear = android.graphics.drawable.ColorDrawable(
                Color.TRANSPARENT
            )
            setBackgroundDrawable(clear)
            val width = minOf(
                dp(320),
                resources.displayMetrics.widthPixels - dp(48)
            )
            val height = dp(
                Logic.subtitleDialogHeightDp(all.size, screenHeightDp())
            )
            setLayout(width, height)
        }
        dialog.show()
        val focus = all.indexOf(resolutionChoice)
        col.getChildAt(if (focus < 0) 1 else focus + 1)?.requestFocus()
    }

    /** Menu pilihan subtitle ala website, bukan siklus CC buta. */
    private fun showSubtitleMenu(ext: String) {
        if (currentCaptions.isEmpty()) {
            toast("Tidak ada subtitle untuk judul ini.")
            return
        }
        val dialog = android.app.Dialog(this)
        activeDialog = dialog
        // Film berganti (host/auto-next) saat menu terbuka:
        // pilihan lama tidak diterapkan ke film baru.
        val dialogStream = currentStreamUrl
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_modal)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        col.addView(text("Subtitle", 18f, bold = true))
        val choices = Logic.subtitleChoices(currentCaptions)
        for ((index, label) in choices.withIndex()) {
            val target = index - 1 // -1 = Mati
            val btn = button(
                (if (target == captionIndex) "✓ " else "") + label,
                accent = target == captionIndex,
            )
            btn.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            btn.setOnClickListener {
                dialog.dismiss()
                if (currentStreamUrl == dialogStream) {
                    applyCaption(target, ext)
                }
            }
            col.addView(
                btn,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) },
            )
        }
        val scroll = ScrollView(this).apply { addView(col) }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),
            )
            setLayout(
                minOf(dp(320), resources.displayMetrics.widthPixels - dp(48)),
                dp(Logic.subtitleDialogHeightDp(choices.size, screenHeightDp())),
            )
        }
        dialog.show()
        col.getChildAt(Logic.subtitleFocusChild(captionIndex))
            ?.requestFocus()
    }

    private fun applyCaption(index: Int, ext: String) {
        captionIndex = index
        captionOff = index < 0
        currentCaptions.getOrNull(index)?.let { captionPrefLang = it.lang }
        val exo = player ?: return
        val pos = exo.currentPosition
        // playWhenReady: ganti CC saat buffering dulu mematikan film.
        val wasPlaying = exo.playWhenReady
        applyingRemote = true
        // setMediaItem satu item membuang antrean episode
        // berikut: kosongkan penanda supaya bisa diantre ulang.
        queuedNext = null
        exo.setMediaItem(mediaItem(currentStreamUrl, ext), pos)
        exo.playWhenReady = wasPlaying
        exo.prepare()
        postUiDelayed({ applyingRemote = false }, 800)
        val chosen = currentCaptions.getOrNull(captionIndex)
        toast(
            if (captionIndex < 0 || chosen == null) "Subtitle mati"
            else "Subtitle ${chosen.lang}",
        )
    }

    /**
     * Episode tamat: host langsung pindah episode berikut
     * tanpa konfirmasi/hitung mundur. Preload siap dipakai
     * apa adanya, preload berjalan ditunggu, preload gagal
     * atau belum ada jatuh resolve biasa sekali. Penonton
     * tidak mendahului: pindah mengikuti sync host.
     */
    private fun maybeAutoNext() {
        // Gerbang tamat asli untuk semua jalur (ended,
        // kembali dari latar, preload selesai): posisi
        // belum mepet durasi = tidak pindah episode.
        val exo = player ?: return
        if (!Logic.isReallyEnded(
                exo.currentPosition / 1000.0,
                exo.duration / 1000.0
            )
        ) {
            Log.i(
                "TasirinPlayer",
                "event=auto-next-rejected posSec=" +
                    "${exo.currentPosition / 1000} " +
                    "durSec=${exo.duration / 1000}"
            )
            return
        }
        val detail = nowDetail ?: return
        val ep = nowEpisode ?: return
        val next = Logic.nextEpisode(detail.episodes, ep)
        if (!Logic.shouldPlayNextOnEnded(api.isHost, next != null)) {
            // Tamat beneran tanpa berikut (atau penonton):
            // kontrol tampil buat putar ulang/kembali, tidak
            // tertinggal frame akhir tanpa jalan keluar.
            showPlayerControlsAfterError()
            return
        }
        val forKey = currentPreloadForKey()
        val ready = preloadedNext?.takeIf {
            it.forKey == forKey &&
                next != null &&
                it.episode.se == next.se &&
                it.episode.ep == next.ep
        }
        startNextEpisode(detail, next, ready, forKey)
    }

    /** Mulai episode berikut: preload siap, tunggu, atau resolve. */
    private fun startNextEpisode(
        detail: Api.Detail,
        next: Episode?,
        ready: PreloadedNext?,
        forKey: String
    ) {
        when {
            ready != null && next != null ->
                playReadyNextEpisode(detail, next, ready)
            preloadActiveKey.isNotEmpty() &&
                preloadActiveKey == forKey -> {
                // Ditunggu diam-diam: frame terakhir tetap,
                // tanpa toast/kontrol, terasa satu video.
                pendingEndedNext = true
            }
            else -> {
                // Preload gagal: resolve biasa diam-diam,
                // tanpa pemberitahuan apa pun (pemilik 13:51).
                playNextEpisodeNow()
            }
        }
    }

    /** Episode berikut dari preload siap, tanpa resolve ulang. */
    private fun playReadyNextEpisode(detail: Api.Detail, next: Episode, ready: PreloadedNext) {
        preloadedNext = null
        pendingEndedNext = true
        pendingPreloadedPlay = ready
        playerErrorFallbacks = 0
        playSource(detail, next, ready.source, ready.captions, ready.sources)
    }

    /**
     * Antrekan episode berikut siap ke playlist host:
     * ExoPlayer pre-buffer item berikut selagi episode kini
     * jalan, tamat transisi otomatis tanpa setMediaItem +
     * prepare ulang yang selama ini jadi jeda dikit
     * (pemilik 2027-01-01). Gagal antre = jalur lama
     * playReadyNextEpisode tetap jalan.
     */
    private fun queueNextEpisode(ready: PreloadedNext) {
        val exo = player ?: return
        val resumeKey = Logic.resumeKey(
            ready.detail.item.provider,
            ready.detail.item.detailPath,
            ready.episode.se,
            ready.episode.ep
        )
        val savedPos = getSharedPreferences("tasirin", MODE_PRIVATE)
            .getFloat(resumeKey, 0f).toDouble()
        val queue = Logic.shouldQueueNextEpisode(
            api.isHost,
            exo.mediaItemCount > exo.currentMediaItemIndex + 1,
            screenKind,
            manualLeave,
            Logic.shouldResume(savedPos)
        )
        if (!queue || queuedNext != null) return
        val captionIndexReady = Logic.pickCaptionIndex(
            ready.captions, captionPrefLang, captionOff
        )
        val caption = ready.captions.getOrNull(captionIndexReady)
        val direct = Logic.directMp4Url(ready.source, ready.sources)
        runCatching {
            exo.addMediaItem(
                mediaItem(
                    direct.ifEmpty { api.absolute(ready.streamPath) },
                    ready.source.ext,
                    caption
                )
            )
            queuedNext = ready
            queuedEndedPosSec = -1.0
            queuedEndedDurSec = 0.0
            Log.i("TasirinPlayer", "event=antre-episode-berikut")
        }
    }

    /** Gerbang tamat transisi antrean + posisi akhir lama. */
    private fun queuedEndedGate(): Pair<Boolean, Double> {
        val endedPosSec = if (queuedEndedPosSec > 0) {
            queuedEndedPosSec
        } else {
            lastPosSec
        }
        val reallyEnded = Logic.queuedTransitionReallyEnded(
            queuedEndedPosSec,
            queuedEndedDurSec,
            lastPosSec,
            lastDurSec
        )
        queuedEndedPosSec = -1.0
        queuedEndedDurSec = 0.0
        return reallyEnded to endedPosSec
    }

    /**
     * Transisi playlist ke episode berikut terjadi: terapkan
     * keadaan episode baru + siarkan sync host, sama seperti
     * playSource, tanpa menyentuh media yang sudah jalan.
     * Ended palsu (posisi terakhir belum mepet durasi)
     * dibatalkan: balik episode kini, antrean dibuang.
     */
    private fun applyQueuedTransition(exo: ExoPlayer) {
        val ready = queuedNext ?: return
        queuedNext = null
        val (reallyEnded, endedPosSec) = queuedEndedGate()
        if (!reallyEnded) {
            revertQueuedTransition(exo, ready, endedPosSec)
            return
        }
        val detail = ready.detail
        val ep = ready.episode
        val source = ready.source
        preloadedNext = null
        pendingEndedNext = false
        playerErrorFallbacks = 0
        nowDetail = detail
        nowEpisode = ep
        nowSources = ready.sources
        nowSourceIndex = ready.sources.indexOf(source).coerceAtLeast(0)
        nowAdult = Logic.isAdultItem(detail.item)
        nowDetailText = listOf(
            Logic.cardTitle(detail.item),
            listOf(detail.item.year, detail.country, detail.item.genre)
                .filter { it.isNotEmpty() }.joinToString(" · "),
            detail.description
        ).filter { it.isNotEmpty() }.joinToString("\n\n")
        currentCaptions = ready.captions
        captionIndex = Logic.pickCaptionIndex(
            ready.captions, captionPrefLang, captionOff
        )
        nowQualityLabel = Logic.sourceLabel(source)
        val playTitle = Logic.playerTitle(detail.item, ep)
        nowTitle = playTitle
        currentExt = source.ext
        val direct = Logic.directMp4Url(source, ready.sources)
        currentStreamUrl = direct.ifEmpty { api.absolute(ready.streamPath) }
        currentSyncUrl = api.absolute(ready.streamPath)
        // Resume episode lama dibersihkan seperti jalur
        // STATE_ENDED: putar ulang mulai dari awal.
        if (nowResumeKey.isNotEmpty()) {
            getSharedPreferences("tasirin", MODE_PRIVATE)
                .edit().remove(nowResumeKey).apply()
        }
        nowResumeKey = Logic.resumeKey(
            detail.item.provider, detail.item.detailPath, ep.se, ep.ep
        )
        lastResumeSavedPos = -1.0
        lastPosSec = 0.0
        lastDurSec = 0.0
        recordHistory(detail.item, ep)
        clogPlay("mulai", source, ep)
        applyQueuedSync(exo, ready, playTitle)
        maybePreloadNext()
    }

    private fun applyQueuedOnError(exo: ExoPlayer) {
        if (queuedNext != null && exo.currentMediaItemIndex > 0) {
            applyQueuedTransition(exo)
        }
    }

    private fun logPlayerError(error: PlaybackException) {
        Log.i(
            "TasirinPlayer",
            "event=player-error code=${error.errorCode}"
        )
        clogError("player", error.errorCode)
    }

    /**
     * Ended palsu: balik episode kini di posisi akhir yang
     * tertangkap, antrean dibuang, tetap memutar. Pause di
     * sini membuat ganti episode terasa auto-pause (pemilik
     * 2027-01-02); episode yang benar-benar tamat sesudahnya
     * jatuh ke auto-next biasa. Seek/pause koreksi lokal ini
     * tidak disiarkan: penonton belum pindah episode.
     */
    private fun revertQueuedTransition(
        exo: ExoPlayer,
        ready: PreloadedNext,
        endedPosSec: Double
    ) {
        Log.i(
            "TasirinPlayer",
            "event=ended-rejected posSec=${endedPosSec.toInt()} " +
                "durSec=${lastDurSec.toInt()}"
        )
        preloadedNext = null
        preloadFailedKey = ready.forKey
        applyingRemote = true
        exo.seekTo(0, (endedPosSec * 1000).toLong())
        if (exo.mediaItemCount > 1) exo.removeMediaItem(1)
        exo.playWhenReady = true
        postUiDelayed({ applyingRemote = false }, 800)
    }

    /** Tampilan + sync room sesudah transisi antrean. */
    private fun applyQueuedSync(
        exo: ExoPlayer,
        ready: PreloadedNext,
        playTitle: String
    ) {
        val detail = ready.detail
        val ep = ready.episode
        val source = ready.source
        playerView?.let { suppressControllerForTransition(it) }
        playerTitleView?.text = playTitle
        playerQualityView?.text = nowQualityLabel
        playerQualityView?.visibility =
            if (nowQualityLabel.isEmpty()) View.GONE else View.VISIBLE
        if (playerEpisodeBox?.visibility == View.VISIBLE) {
            renderEpisodePanel(detail, focusCurrent = false)
        }
        // Item episode lama dibuang: playlist kembali satu
        // item, antrean berikut bisa ditambah lagi.
        if (exo.currentMediaItemIndex > 0) exo.removeMediaItem(0)
        val caption = ready.captions.getOrNull(captionIndex)
            ?: ready.captions.firstOrNull()
        if (api.isHost) {
            api.sendSync(
                "url",
                JSONObject()
                    .put("url", ready.streamPath)
                    .put("title", playTitle)
                    .put("position", 0.0)
                    .put("playing", true)
                    .put(
                        "meta",
                        JSONObject()
                            .put("id", detail.item.id)
                            .put("detailPath", detail.item.detailPath)
                            .put("se", ep.se).put("ep", ep.ep)
                            .put(
                                "label",
                                Logic.normalizeDubLabel(source.label)
                            )
                            .put("quality", source.quality)
                            .put("ext", source.ext)
                            .put("captionUrl", caption?.url ?: "")
                            .put("captionLang", caption?.lang ?: "")
                            .put("captionExt", caption?.ext ?: "")
                            .put("adult", Logic.isAdultItem(detail.item))
                            .put("provider", source.provider)
                    )
            )
        }
    }

    /** Batalkan preload berjalan; hasil siap tetap disimpan. */
    private fun cancelPreloadInFlight() {
        preloadGeneration++
        preloadActiveKey = ""
    }

    /**
     * Batalkan semua preload: pindah judul/episode, keluar
     * player/room, atau stop. pendingEndedNext dibersihkan
     * pemanggil yang mengakhiri transisi (releasePlayer,
     * onStop, keluar room), bukan di sini, supaya transisi
     * yang sedang jalan tidak kehilangan penandanya.
     */
    private fun cancelPreloadAll() {
        cancelPreloadInFlight()
        // Antrean playlist ikut dibuang: pindah judul/
        // episode manual tidak boleh ditimpa transisi
        // otomatis episode berikut yang lama.
        if (queuedNext != null) {
            queuedNext = null
            player?.let {
                if (it.mediaItemCount > it.currentMediaItemIndex + 1) {
                    it.removeMediaItem(it.currentMediaItemIndex + 1)
                }
            }
        }
        preloadedNext = null
        pendingPreloadedPlay = null
        preloadFailedKey = ""
        queuedEndedPosSec = -1.0
        queuedEndedDurSec = 0.0
    }

    /** Kunci episode yang sedang diputar (host lokal/meta). */
    private fun currentPreloadForKey(): String {
        val detail = nowDetail
        val ep = nowEpisode
        val meta = remoteMeta
        return when {
            detail != null && ep != null -> Logic.preloadKey(
                detail.item.provider,
                detail.item.detailPath,
                ep.se,
                ep.ep
            )
            meta != null -> Logic.preloadKey(
                Logic.normalizeProvider(
                    meta.optString("provider", Logic.FILM_PROVIDER)
                ),
                meta.optString("detailPath"),
                meta.optInt("se"),
                meta.optInt("ep")
            )
            else -> ""
        }
    }

    private fun hasNextEpisode(): Boolean {
        val detail = nowDetail
        val ep = nowEpisode
        val meta = remoteMeta
        return when {
            detail != null && ep != null ->
                Logic.nextEpisode(detail.episodes, ep) != null
            // Penonton belum tahu daftar episode: series (se>0)
            // dianggap punya berikut, preload membuktikannya.
            meta != null -> meta.optInt("se") > 0
            else -> false
        }
    }

    /** Mode hemat data perangkat: preload dilewati. */
    private fun preloadSaveData(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val restrict = Build.VERSION.SDK_INT >= 24 &&
            cm?.restrictBackgroundStatus ==
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        return Logic.preloadSaveData(
            cm?.isActiveNetworkMetered == true,
            restrict,
            pm?.isPowerSaveMode == true
        )
    }

    /**
     * Cek berkala (anchor 5 detik + player siap): ambang
     * sisa <=300 detik/75% tercapai -> preload episode
     * berikut satu kali. Hemat data membatalkan yang jalan;
     * transisi episode berikut yang jalan tidak diduplikasi.
     */
    private fun maybePreloadNext() {
        val exo = player
        val saveData = preloadSaveData()
        if (saveData) cancelPreloadInFlight()
        val ready = listOf(
            exo != null,
            screenKind == "player",
            !appInBackground,
            !manualLeave,
            exo?.playWhenReady == true,
            !saveData,
            !pendingEndedNext
        ).all { it }
        if (ready && exo != null) {
            val forKey = currentPreloadForKey()
            val blocked = setOf(
                preloadActiveKey,
                preloadedNext?.forKey ?: "",
                preloadFailedKey
            )
            val due = Logic.preloadDue(
                exo.currentPosition / 1000.0,
                exo.duration / 1000.0
            )
            if (Logic.shouldStartPreload(
                    due,
                    hasNextEpisode(),
                    false,
                    forKey,
                    blocked
                )
            ) {
                startPreloadNext(forKey)
            }
        }
    }

    private fun startPreloadNext(forKey: String) {
        val detail = nowDetail
        val ep = nowEpisode
        val meta = remoteMeta
        preloadActiveKey = forKey
        val generation = ++preloadGeneration
        runIo {
            val result = runCatching {
                preloadNextEpisode(detail, ep, meta, forKey)
            }
            postUi { finishPreload(generation, forKey, result) }
        }
    }

    /** Resolve+register+warm episode berikut; thread io. */
    private fun preloadNextEpisode(
        detail: Api.Detail?,
        ep: Episode?,
        meta: JSONObject?,
        forKey: String
    ): PreloadedNext {
        val targetDetail: Api.Detail
        val next: Episode
        if (detail != null && ep != null) {
            targetDetail = detail
            next = Logic.nextEpisode(detail.episodes, ep)
                ?: error(Logic.GENERIC_ERROR)
        } else if (meta != null) {
            // Penonton mengikuti meta host: detail+episode
            // berikut dari judul yang sama, tidak mendahului.
            targetDetail = enrichDetail(
                api.detail(
                    Logic.normalizeProvider(
                        meta.optString("provider", Logic.FILM_PROVIDER)
                    ),
                    meta.optString("detailPath"),
                    knownAdult = meta.optBoolean("adult"),
                    id = meta.optString("id"),
                )
            )
            val current = Episode(meta.optInt("se"), meta.optInt("ep"), "")
            next = Logic.nextEpisode(targetDetail.episodes, current)
                ?: error(Logic.GENERIC_ERROR)
        } else {
            error(Logic.GENERIC_ERROR)
        }
        val resolved = resolveEpisodeSources(targetDetail, next)
        // Penonton mendahulukan label dub host sekarang supaya
        // cocok meta episode berikut; host urutan sumber biasa.
        val preferredLabel = if (detail == null) {
            meta?.optString("label").orEmpty()
        } else {
            ""
        }
        val labelMatched = resolved.first.filter {
            preferredLabel.isNotBlank() &&
                Logic.preloadLabelMatches(it.label, preferredLabel)
        }
        val candidates = labelMatched.ifEmpty { resolved.first }
        val source = Logic.preferredAutoSource(candidates, resolutionChoice)
            ?: error(Logic.GENERIC_ERROR)
        val streamPath = if (source.origin == "server") {
            source.url
        } else {
            api.registerSource(source)
        }
        check(Logic.isProxyStreamPath(streamPath)) { Logic.GENERIC_ERROR }
        val safeCaptions = registerCaptions(targetDetail, resolved.second)
        warmPreloadStream(source, resolved.first, streamPath)
        return PreloadedNext(
            forKey,
            targetDetail,
            next,
            source,
            resolved.first to safeCaptions,
            streamPath
        )
    }

    /**
     * Buffer awal terbatas tanpa player kedua: decoder HW
     * STB Android 6 bisa tunggal, player tersembunyi prepare
     * berisiko merebut decoder film yang sedang diputar dan
     * dua stream bersaing bandwidth. Manifest DASH/HLS
     * dihangatkan lewat proksi token room, mp4/mkv range
     * awal saja; gagal warm tidak menggagalkan preload
     * karena resolve+register sudah siap.
     */
    private fun warmPreloadStream(
        source: PlaySource,
        sources: List<PlaySource>,
        streamPath: String
    ) {
        val direct = Logic.directMp4Url(source, sources)
        val url = direct.ifEmpty { api.absolute(streamPath) }
        runCatching {
            val builder = Request.Builder().url(url)
            if (Logic.isServerUrl(url)) {
                val token = api.roomToken
                if (token.isNotEmpty()) builder.header(S.H_ROOM, token)
                if (api.adultMode) {
                    builder.header(S.H_ADULT, "1")
                }
            }
            if (Logic.preloadWarmKind(source.ext) == "range") {
                builder.header(
                    "Range",
                    "bytes=0-${Logic.PRELOAD_WARM_RANGE_BYTES - 1}"
                )
            }
            val client = api.http.newBuilder()
                .callTimeout(Logic.PRELOAD_WARM_TIMEOUT_SEC, TimeUnit.SECONDS)
                .build()
            client.newCall(builder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    readWarmBody(response, source.ext)
                }
            }
        }
    }

    private fun readWarmBody(response: Response, ext: String) {
        val body = response.body ?: return
        val cap = Logic.preloadWarmCapBytes(ext)
        body.byteStream().use { input ->
            val buffer = ByteArray(Logic.PRELOAD_WARM_BUFFER_BYTES)
            var total = 0
            while (total < cap) {
                val read = input.read(
                    buffer,
                    0,
                    minOf(buffer.size, cap - total)
                )
                if (read < 0) break
                total += read
            }
        }
    }

    private fun finishPreload(generation: Int, forKey: String, result: Result<PreloadedNext>) {
        if (generation != preloadGeneration) return
        preloadActiveKey = ""
        val valid = Logic.preloadStillValid(
            forKey,
            currentPreloadForKey(),
            screenKind == "player",
            manualLeave
        )
        val ready = result.getOrNull()
        if (valid && ready != null) {
            preloadedNext = ready
            preloadFailedKey = ""
            // Host: antrekan ke playlist sekarang juga supaya
            // ExoPlayer pre-buffer dan transisi tamat tanpa
            // jeda prepare ulang.
            queueNextEpisode(ready)
            val exo = player
            val endedHost = api.isHost &&
                exo?.playbackState == Player.STATE_ENDED &&
                exo.playWhenReady
            if (pendingEndedNext || endedHost) {
                pendingEndedNext = false
                maybeAutoNext()
            }
        } else if (valid) {
            // Gagal dicatat per episode asal: tidak diulang
            // loop; tamat jatuh resolve biasa sekali, senyap.
            preloadFailedKey = forKey
            if (pendingEndedNext) {
                pendingEndedNext = false
                playNextEpisodeNow()
            }
        }
    }

    private fun playNextEpisodeNow() {
        val detail = nowDetail ?: return
        val ep = nowEpisode ?: return
        val next = Logic.nextEpisode(detail.episodes, ep) ?: return
        cancelPreloadAll()
        pendingEndedNext = true
        // Tanpa toast memuat: frame terakhir tetap tampil
        // selagi resolve, transisi terasa satu video.
        val generation = ++playGeneration
        runIo {
            try {
                val resolved = resolveEpisodeSources(detail, next)
                val sorted = resolved.first
                postUi {
                    if (!Logic.isCurrentGeneration(generation, playGeneration)) {
                        return@postUi
                    }
                    // Pengguna seek/memutar ulang selagi resolve
                    // atau aplikasi ke latar: transisi batal, film
                    // sekarang tidak ditimpa/diputar di latar.
                    val seekedBack = !pendingEndedNext &&
                        player?.playbackState != Player.STATE_ENDED
                    if (appInBackground || seekedBack) {
                        pendingEndedNext = false
                        return@postUi
                    }
                    val first = Logic.preferredAutoSource(sorted, resolutionChoice)
                    if (first == null) {
                        pendingEndedNext = false
                        toast("Sumber episode berikut kosong.")
                    } else {
                        playerErrorFallbacks = 0
                        playSource(detail, next, first, resolved.second, sorted)
                    }
                }
            } catch (e: Api.RoomGateException) {
                // 401 saat auto-next dulu membunuh thread diam-diam:
                // sambung ulang lalu ulangi episode berikut.
                postUi {
                    if (Logic.isCurrentGeneration(generation, playGeneration) &&
                        screenKind == "player" &&
                        !manualLeave
                    ) {
                        pendingAfterRejoin = {
                            if (screenKind == "player" &&
                                !manualLeave &&
                                nowEpisode == ep
                            ) {
                                playNextEpisodeNow()
                            }
                        }
                        scheduleRejoin(immediate = true)
                    }
                }
            } catch (e: Exception) {
                pendingEndedNext = false
                toast(Logic.friendlyError(e))
            }
        }
    }

    private fun scheduleAnchor() {
        // Satu loop saja: startPlayer berulang sebelumnya
        // menumpuk runnable anchor/ping selamanya.
        anchorRunnable?.let { main.removeCallbacks(it) }
        val runnable = object : Runnable {
            override fun run() {
                if (player == null) return
                val exo = player ?: return
                // Host di latar: anchor pause tidak disiarkan,
                // penonton tetap jalan; selaras lagi saat kembali.
                if (!appInBackground && api.isHost &&
                    exo.playbackState == Player.STATE_READY
                ) {
                    val now = System.currentTimeMillis()
                    if (now - lastAnchorAt >= 5000) {
                        lastAnchorAt = now
                        api.sendSync(
                            "anchor",
                            JSONObject()
                                .put("position", exo.currentPosition / 1000.0)
                                .put("playing", Logic.syncPlaying(exo.playWhenReady)),
                        )
                    }
                }
                api.ping()
                saveResumePosition()
                maybePreloadNext()
                postUiDelayed(this, 5000)
            }
        }
        anchorRunnable = runnable
        postUiDelayed(runnable, 5000)
    }

    private fun saveResumePosition(force: Boolean = false) {
        val exo = player
        if (exo == null || nowResumeKey.isEmpty()) return
        val pos = exo.currentPosition / 1000.0
        val dur = exo.duration / 1000.0
        // Anchor 5 detik tidak menulis prefs tiap kali: hanya
        // bila posisi bergerak cukup jauh (atau dipaksa saat
        // keluar player/ke latar), STB tidak menulis flash terus.
        if (!force && abs(pos - lastResumeSavedPos) < RESUME_SAVE_MIN_MOVE_SEC) {
            return
        }
        val prefs = getSharedPreferences("tasirin", MODE_PRIVATE)
        val editor = prefs.edit()
        when (Logic.resumeAction(pos, dur)) {
            "save" -> {
                lastResumeSavedPos = pos
                editor.putFloat(nowResumeKey, pos.toFloat())
                // Indeks resume dibatasi 60 terbaru; kunci lama
                // (termasuk warisan tanpa indeks) dihapus supaya
                // penyimpanan tidak menumpuk selamanya.
                val index = (prefs.getString("resumeIndex", "") ?: "")
                    .lines().filter { it.isNotBlank() }
                val (kept, removed) = Logic.resumeIndexUpdate(
                    index, nowResumeKey,
                )
                editor.putString("resumeIndex", kept.joinToString("\n"))
                for (key in removed) editor.remove(key)
                val legacy = prefs.all.keys.filter {
                    it.startsWith("resume:") && it !in kept
                }
                if (legacy.size + kept.size > Logic.MAX_RESUME_KEYS) {
                    for (key in legacy) editor.remove(key)
                }
                editor.apply()
            }
            "clear" -> {
                lastResumeSavedPos = -1.0
                editor.remove(nowResumeKey).apply()
            }
        }
    }

    private fun releasePlayer(keepView: Boolean = false) {
        if (!keepView) {
            playGeneration++
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        cancelPreloadAll()
        if (!keepView) {
            pendingEndedNext = false
            pendingSeamlessTransition = false
            controllerSuppressed = false
            wasPlayingBeforeBackground = false
        }
        saveResumePosition(force = true)
        lastResumeSavedPos = -1.0
        anchorRunnable?.let { main.removeCallbacks(it) }
        anchorRunnable = null
        if (!keepView) {
            controlsHideRunnable?.let { main.removeCallbacks(it) }
            controlsHideRunnable = null
            playerTickRunnable?.let { main.removeCallbacks(it) }
            playerTickRunnable = null
            seekDragging = false
        }
        player?.release()
        player = null
        // Efek volume tambahan ikut dilepas: sesi audio
        // player lama tidak ditahan sampai putar berikutnya.
        runCatching { loudness?.release() }
        loudness = null
        if (!keepView) clearPlayerViewRefs()
    }

    /** Lepas semua rujukan view player sesudah keluar. */
    private fun clearPlayerViewRefs() {
        playerView = null
        playerTitleView = null
        playerQualityView = null
        playerResolutionBtn = null
        trackSelector = null
        danmakuLayer = null
        playerChatSheet = null
        playerDetailBox = null
        playerMenuBox = null
        playerEpisodeBox = null
        playerEpisodeTitle = null
        playerEpisodeMeta = null
        playerEpisodeGroups = null
        playerEpisodeGroupScroll = null
        playerEpisodeList = null
        playerEpisodeScroll = null
        playerEpisodeStatus = null
        playerEpisodeBtn = null
        playerChatBtn = null
        playerDetailBtn = null
        playerGearBtn = null
        playerFwdBtn = null
        episodePanelDetail = null
        episodePanelLoading = false
        playerSideCol = null
        playerControlsBox = null
        playerTopBar = null
        playerPlayPauseBtn = null
        playerSeekBar = null
        playerTimeView = null
        playerFsBtn = null
        playerCenterRow = null
        playerBottomBar = null
    }

    // ---------- chat ----------

    /** Kepala panel chat + Tutup (panel HP menutupi bar bawah). */
    private fun chatPanelHead(): View {
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headRow.addView(
            text("Chat room $roomCode", 16f, bold = true),
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        val closeChat = smallButton("Tutup")
        closeChat.setOnClickListener { toggleChat() }
        headRow.addView(closeChat)
        return headRow
    }

    private fun attachChatPanel() {
        chatPanel?.let { root.removeView(it) }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(235, 26, 30, 38))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            visibility = View.GONE
        }
        panel.addView(chatPanelHead())
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chatListView = list
        val scroll = ScrollView(this).apply { addView(list) }
        panel.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val inputBox = input("Tulis pesan…").apply {
            imeOptions =
                android.view.inputmethod.EditorInfo.IME_ACTION_SEND
        }
        chatInputView = inputBox
        val send = button("Kirim", accent = true)
        fun doSend() {
            val msg = Logic.cleanChatInput(inputBox.text.toString())
            if (msg.isNotEmpty()) {
                if (!api.joined) {
                    toast("Koneksi room putus, menyambung lagi…")
                    scheduleRejoin(immediate = true)
                    return
                }
                if (!api.canSendChat()) {
                    toast("Tunggu sebentar sebelum kirim lagi…")
                    return
                }
                if (api.sendChat(msg)) {
                    inputBox.setText("")
                } else {
                    toast("Pesan belum terkirim, menyambung lagi…")
                    scheduleRejoin(immediate = true)
                }
            }
        }
        send.setOnClickListener { doSend() }
        inputBox.setOnEditorActionListener { _, _, _ -> doSend(); true }
        row.addView(inputBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(send)
        panel.addView(row)
        val width = if (isTv) dp(420) else ViewGroup.LayoutParams.MATCH_PARENT
        val height = if (isTv) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            dp(360)
        }
        root.addView(
            panel,
            FrameLayout.LayoutParams(width, height, Gravity.END or Gravity.BOTTOM),
        )
        chatPanel = panel
        renderChat()
    }

    private fun toggleChat() {
        val panel = chatPanel ?: return
        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (panel.visibility == View.VISIBLE) {
            renderChat(force = true)
            // D-pad langsung bisa mengetik/menutup dari panel.
            chatInputView?.requestFocus()
        }
    }

    private fun renderChat(force: Boolean = false) {
        // Panel tertutup: jangan bangun ulang 80 baris TextView
        // per pesan masuk di STB; dibuka = render sekali.
        if (!force &&
            chatPanel?.visibility != View.VISIBLE &&
            playerChatSheet?.visibility != View.VISIBLE
        ) {
            return
        }
        val list = chatListView ?: return
        val scroll = list.parent as? ScrollView
        // Sudah di bawah? Pesan baru tidak merampas posisi
        // baca pengguna yang sedang menggulir riwayat chat.
        val atBottom = scroll?.canScrollVertically(1) != true
        list.removeAllViews()
        for (line in chatLines.takeLast(80)) {
            list.addView(
                text(line, 14f).apply { setPadding(0, dp(3), 0, dp(3)) },
            )
        }
        if (Logic.chatShouldAutoScroll(atBottom, force)) {
            scroll?.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    // ---------- callback room ----------

    override fun onJoined(json: JSONObject) {
        postUi {
            // Callback antre sesudah keluar manual tidak
            // menghidupkan lagi sesi/room.
            if (manualLeave) return@postUi
            // Kode yang tampil wajib kode room server yang
            // sebenarnya dimasuki (pesan joined), bukan hanya
            // ketikan lokal yang bisa beda normalisasi.
            val serverRoom = Logic.normalizeRoomCode(json.optString("room"))
            if (serverRoom.isNotEmpty() && serverRoom != roomCode) {
                roomCode = serverRoom
                getSharedPreferences("tasirin", MODE_PRIVATE).edit()
                    .putString("room", roomCode).apply()
            }
            val arr = json.optJSONArray("members")
            members = if (arr == null) {
                emptyList()
            } else {
                (0 until arr.length().coerceAtMost(Api.MAX_ROOM_LIST)).map {
                    Logic.cleanName(arr.optString(it))
                }
            }
            membersView?.text = "Room $roomCode · ${members.size} orang"
            settingsMembersView?.text = membersLabel()
            chatLines.clear()
            val chat = json.optJSONArray("chat")
            if (chat != null) {
                val start = (chat.length() - Api.MAX_ROOM_LIST).coerceAtLeast(0)
                for (i in start until chat.length()) {
                    val m = chat.optJSONObject(i) ?: continue
                    val line = Logic.capChatLine(m.optString("name"), m.optString("text"), m.optBoolean("system"))
                    chatLines.add(line)
                }
            }
            rejoinAttempts = 0
            clog(
                ClientLogEvent(
                    0, "join", status = "ok", jumlah = members.size,
                    sebab = if (api.isHost) "host" else "penonton"
                )
            )
            api.flushClientLogSoon()
            val disconnectWasWarned = clearDisconnectWarning()
            startHeartbeat()
            if (api.isHost) {
                pendingHostSync?.let { (action, payload) ->
                    api.sendSync(action, payload)
                }
                pendingHostSync = null
            }
            saveSession(screenKind)
            val state = json.optJSONObject("state")
            // Gabung/reconnect ke room yang sudah memutar:
            // state dicatat buat banner gabung nonton di
            // katalog (reconnect tidak menyeret dari katalog).
            val stateUrl = state?.optString("url").orEmpty()
            if (Logic.isAllowedServerMediaUrl(stateUrl)) {
                recordRoomState(state)
            } else {
                roomPlayingState = null
                refreshRoomBanner()
            }
            if (everJoined && screenKind != "join") {
                // Error lama dibersihkan: jangan tampilkan banner
                // gagal bersamaan toast/katalog yang sudah jalan.
                statusView?.let {
                    it.text = Logic.statusAfterRejoin(
                        it.text.toString(),
                        catalogAdapter?.itemCount ?: 0,
                        adultMode, currentSection,
                    )
                }
                if (Logic.shouldToastReconnected(disconnectWasWarned)) {
                    toast("Tersambung lagi ke room $roomCode")
                }
                val pending = pendingAfterRejoin
                pendingAfterRejoin = null
                pending?.invoke()
                // Film room dilanjutkan hanya bila pengguna
                // memang sedang di player; yang sedang jelajah
                // katalog tidak diseret masuk film tiap reconnect.
                if (screenKind == "player" && followingRoom &&
                    state != null &&
                    state.optString("url").isNotEmpty() &&
                    Logic.shouldApplyRejoinState(api.isHost, player != null)
                ) {
                    applyRemoteState(state)
                }
                return@postUi
            }
            everJoined = true
            followingRoom = true
            pendingAfterRejoin = null
            toast("Masuk room $roomCode (${members.size} orang)")
            val restore = restoreScreen
            val detailItem = restoreDetail
            restoreScreen = ""
            restoreDetail = null
            showCatalog()
            when {
                // Room sudah memutar + gabung pertama: banner
                // Gabung nonton/Chat saja di katalog (website),
                // penonton memilih, tidak diseret masuk player.
                state != null &&
                    Logic.shouldAutoEnterRoomFilm(
                        restore,
                        state.optString("url").isNotEmpty()
                    ) -> applyRemoteState(state)
                restore == "detail" && detailItem != null ->
                    openDetail(detailItem)
                else -> refreshRoomBanner()
            }
        }
    }

    override fun onChat(name: String, text: String, system: Boolean) {
        postUi {
            if (manualLeave) return@postUi
            chatLines.add(Logic.capChatLine(name, text, system))
            val trimmed = Logic.trimChatLines(chatLines)
            if (trimmed.size != chatLines.size) {
                chatLines.clear()
                chatLines.addAll(trimmed)
            }
            renderChat()
            // Chat lewat melayang di video seperti website,
            // termasuk pesan sendiri (server menyiarkan ke semua).
            if (Logic.danmakuShouldFly(
                    danmakuOn, player?.isPlaying == true, system,
                    danmakuLayer?.childCount ?: 0,
                )
            ) {
                flyDanmaku(Logic.takeCodePoints(Logic.capChatLine(name, text, system), 120))
            }
        }
    }

    /** Satu pesan danmaku meluncur kanan-ke-kiri di lane bebas. */
    private fun flyDanmaku(msg: String) {
        val layer = danmakuLayer ?: return
        val width = layer.width
        if (width <= 0) return
        val now = System.currentTimeMillis()
        val lane = Logic.danmakuLane(danmakuLaneFreeAt, now)
        if (lane < 0) return
        val flyMs = Logic.danmakuFlyMs(msg.length)
        danmakuLaneFreeAt[lane] = now + flyMs
        val tv = text(msg, 15f, Color.WHITE, bold = true).apply {
            maxLines = 1
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
            isClickable = false
            isFocusable = false
        }
        val top = layer.height * Logic.danmakuLaneTopPercent(lane) / 100
        layer.addView(
            tv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = top },
        )
        tv.post {
            tv.translationX = width.toFloat()
            tv.animate()
                .translationX(-(tv.width + dp(24)).toFloat())
                .setDuration(flyMs)
                .setInterpolator(android.view.animation.LinearInterpolator())
                .withEndAction { layer.removeView(tv) }
                .start()
        }
    }

    private fun membersLabel(): String {
        val role = if (api.isHost) "Host" else "Penonton"
        return if (members.isEmpty()) {
            "$role · 1 orang"
        } else {
            "$role · ${members.size} orang: ${members.joinToString(", ")}"
        }
    }

    override fun onMembers(members: List<String>, hostId: String) {
        this.members = members
        postUi {
            if (manualLeave) return@postUi
            membersView?.text = "Room $roomCode · ${members.size} orang"
            settingsMembersView?.text = membersLabel()
            // Promosi host: banner gabung film sendiri hilang.
            refreshRoomBanner()
        }
    }

    /** Catat state film room buat banner gabung nonton. */
    private fun recordRoomState(state: JSONObject?) {
        if (state != null &&
            Logic.isAllowedServerMediaUrl(state.optString("url"))
        ) {
            // Salinan: state asal bisa dimutasi pemanggil.
            roomPlayingState = JSONObject(state.toString())
        }
        refreshRoomBanner()
    }

    private fun refreshRoomBanner() {
        val box = roomBannerBox ?: return
        val state = roomPlayingState
        val label = Logic.roomBannerLabel(
            title = state?.optString("title").orEmpty(),
            hasUrl = state?.optString("url")?.isNotEmpty() == true,
            isHost = api.isHost,
            metaAdult = Logic.remoteAdult(
                state?.optJSONObject("meta")
                    ?.optBoolean("adult") == true,
                state?.optJSONObject("meta")
                    ?.optString("provider").orEmpty(),
                state?.optString("title").orEmpty()
            ),
            adultMode = adultMode,
            playing = state?.optBoolean("playing", true) != false
        )
        if (label == null) {
            box.visibility = View.GONE
        } else {
            roomBannerText?.text = label
            box.visibility = View.VISIBLE
        }
    }

    override fun onSync(action: String, state: JSONObject, hostId: String) {
        postUi {
            if (manualLeave) return@postUi
            // State dicatat selalu (termasuk anchor saat
            // penonton jelajah katalog) supaya banner judulnya
            // mutakhir dan gabung masuk di posisi sync host;
            // stop mengosongkannya, banner hilang.
            if (action == "stop") {
                roomPlayingState = null
                refreshRoomBanner()
            } else {
                recordRoomState(state)
            }
            if (api.isHost) return@postUi
            if (!Logic.shouldApplySync(action, followingRoom)) return@postUi
            when (action) {
                "stop" -> {
                    // Stop host hanya menghentikan penonton yang
                    // mengikuti room; film pilihan sendiri
                    // sesudah keluar player tidak ikut mati.
                    val wasFollowing = followingRoom
                    followingRoom = true
                    if (wasFollowing && player != null) {
                        exitFullscreen()
                        releasePlayer()
                        showCatalog()
                        toast("Host menghentikan film.")
                    }
                }
                else -> applyRemoteState(state)
            }
        }
    }

    private fun applyRemoteState(state: JSONObject) {
        val url = state.optString("url")
        // Sync hanya stream proksi server sendiri; URL asing/
        // http/skema lain dari frame sync ditolak mentah-mentah.
        if (!Logic.isAllowedServerMediaUrl(url)) return
        val metaAdult = Logic.remoteAdult(
            state.optJSONObject("meta")?.optBoolean("adult") == true,
            state.optJSONObject("meta")?.optString("provider").orEmpty(),
            state.optString("title")
        )
        if (metaAdult && !adultMode) {
            // Host pindah film dewasa: penonton mode biasa berhenti,
            // tidak tertinggal memutar film lama tanpa sync.
            if (player != null) {
                exitFullscreen()
                releasePlayer()
                showCatalog()
                toast("Host memutar konten Mode Dewasa.")
            }
            return
        }
        nowAdult = metaAdult
        val meta = state.optJSONObject("meta")
        val ext = Logic.streamExt(url, meta?.optString("ext") ?: "")
        val title = state.optString("title", "Film room")
        val serverTime = state.optLong("serverTime", System.currentTimeMillis())
        var position = Logic.clampSyncPositionSec(state.optDouble("position", 0.0))
        val playing = state.optBoolean("playing")
        if (playing) {
            val drift = Logic.syncDriftSec(serverTime, System.currentTimeMillis(), api.serverOffsetMs)
            position = Logic.clampSyncPositionSec(position + drift)
        }
        val rawCaptionUrl = meta?.optString("captionUrl").orEmpty()
        val captionUrl = if (
            Logic.isAllowedServerMediaUrl(rawCaptionUrl)
        ) {
            Logic.serverMediaPath(rawCaptionUrl)
        } else {
            ""
        }
        val captionLang = meta?.optString("captionLang", "Subtitle")
            ?: "Subtitle"
        val captionExt = meta?.optString("captionExt").orEmpty()
        val currentCap = currentCaptions.firstOrNull()
        if (captionUrl.isEmpty()) {
            // Film baru tanpa subtitle: subtitle film lama
            // tidak boleh tertinggal menempel.
            currentCaptions = emptyList()
            captionIndex = -1
        } else if (currentCap?.url != captionUrl ||
            currentCap.lang != captionLang || currentCap.ext != captionExt
        ) {
            // Anchor tiap 5 detik tidak mereset pilihan Mati
            // penonton; hanya caption yang benar-benar berubah
            // yang mengganti daftar.
            currentCaptions = listOf(
                Caption(captionLang, captionUrl, captionExt),
            )
            captionIndex = if (captionOff) -1 else 0
        }
        val q = meta?.optInt("quality", 0) ?: 0
        val lbl = meta?.optString("label").orEmpty()
        nowQualityLabel = if (q > 0 && lbl.isNotEmpty()) {
            "$lbl · ${q}p"
        } else lbl
        val absolute = api.absolute(url)
        val exo = player
        if (exo == null || currentSyncUrl != absolute) {
            // Preload penonton yang cocok meta host (episode,
            // judul, label dub): stream siap lokal dipakai,
            // identitas sync tetap alamat host. Tidak cocok
            // dibuang dan jalur stream host biasa dipakai;
            // penonton tidak pernah mendahului sync host.
            val ready = preloadedNext?.takeIf {
                it.episode.se == (meta?.optInt("se") ?: -1) &&
                    it.episode.ep == (meta?.optInt("ep") ?: -1) &&
                    it.detail.item.detailPath == meta?.optString("detailPath")
            }?.takeIf {
                Logic.preloadLabelMatches(
                    it.source.label,
                    meta?.optString("label").orEmpty()
                ) &&
                    (!Logic.isAdultItem(it.detail.item) || adultMode) &&
                    !Logic.preloadStale(System.currentTimeMillis() - it.createdAtMs)
            }
            cancelPreloadAll()
            // Penonton: episode berikut judul sama dari host
            // transisi mulus di player yang sama, kontrol
            // tidak muncul sendiri.
            val prevMeta = remoteMeta
            pendingSeamlessTransition = exo != null &&
                Logic.isEpisodeTransition(
                    prevMeta?.optString("detailPath") ?: "",
                    Episode(
                        prevMeta?.optInt("se") ?: 0,
                        prevMeta?.optInt("ep") ?: 0,
                        ""
                    ),
                    meta?.optString("detailPath") ?: "",
                    Episode(
                        meta?.optInt("se") ?: 0,
                        meta?.optInt("ep") ?: 0,
                        ""
                    )
                )
            remoteMeta = meta
            remoteTitle = title
            viewerDirectTried = false
            // Film host membatalkan async lokal yang sedang jalan:
            // hasil lama tidak menimpa film host.
            playGeneration++
            detailGeneration++
            sourcesGeneration++
            // Film dari host bukan pilihan lokal: detail/sumber
            // film lama dibersihkan supaya fallback error tidak
            // memutar judul lama merebut sync.
            if (!api.isHost) {
                nowDetail = null
                nowEpisode = null
                nowSources = emptyList()
                nowSourceIndex = 0
                clearAutoPlayChain()
            }
            applyingRemote = true
            pendingResumeKey = ""
            currentSyncUrl = absolute
            if (ready != null) {
                val direct = Logic.directMp4Url(ready.source, ready.sources)
                startPlayer(
                    direct.ifEmpty { api.absolute(ready.streamPath) },
                    title,
                    ready.source.ext,
                    position,
                    playing
                )
            } else {
                startPlayer(absolute, title, ext, position, playing)
            }
            postUiDelayed({ applyingRemote = false }, 1500)
        } else {
            applyingRemote = true
            val currentSec = exo.currentPosition / 1000.0
            if (abs(currentSec - position) > 2.5 &&
                exo.playbackState != Player.STATE_BUFFERING
            ) {
                Log.i(
                    "TasirinPlayer",
                    "event=sync-seek driftSec=" +
                        "${(position - currentSec).toInt()}"
                )
                val targetSec =
                    Logic.clampSeekPosition(position, exo.duration / 1000.0)
                exo.seekTo((targetSec * 1000).toLong())
            }
            exo.playWhenReady = playing
            postUiDelayed({ applyingRemote = false }, 800)
        }
    }

    override fun onError(message: String) {
        clogError("join")
        postUi {
            if (manualLeave) return@postUi
            // Konten sudah tampil: status katalog dipertahankan,
            // error cukup toast (bukan banner tertinggal).
            val shown = Logic.statusOnError(
                catalogAdapter?.itemCount ?: 0, message,
            )
            if (shown != null) {
                statusView?.text = shown
                retryBtn?.visibility = View.VISIBLE
            }
            // Reconnect singkat tidak di-toast berulang: hanya
            // gabung awal yang gagal, atau putus yang sudah
            // melewati ambang peringatan, yang ditampilkan.
            if (!everJoined) {
                toast(message)
            } else {
                maybeWarnDisconnect()
            }
            // Percobaan sambung ulang yang gagal sebelum joined
            // dijadwalkan lagi (backoff berlanjut), bukan berhenti
            // permanen sesudah satu toast.
            if (Logic.shouldScheduleRejoinOnError(
                    everJoined, manualLeave, api.joined,
                )
            ) {
                scheduleRejoin()
            }
        }
    }

    override fun onClosed() {
        // Koneksi putus sesudah masuk room (mis. server redeploy):
        // sambung ulang otomatis, layar pengguna tidak diganggu.
        clog("join", "putus")
        postUi { scheduleRejoin() }
    }

    /**
     * Kontrol fullscreen tersembunyi: D-pad pertama hanya
     * memunculkan kontrol + fokus play/pause (tidak seek/
     * pause tak sengaja), tekanan berikut bekerja normal.
     * Sentuh HP tidak berubah.
     */
    /**
     * Panel episode: kanan membuka (kontrol sembunyi atau
     * fokus tepi kanan), kiri dari baris episode/grup
     * pertama menutup, kanan di baris episode diam di panel
     * (fokus tidak lari ke kontrol di belakangnya).
     */
    private fun handleEpisodePanelKey(
        keyName: String,
        panelOpen: Boolean,
        otherSheetOpen: Boolean
    ): Boolean {
        if (screenKind != "player" || keyName.isEmpty()) return false
        val focus = currentFocus
        val rightEdgeBtns = listOf(playerGearBtn, playerFsBtn, playerFwdBtn)
        val focusAtRightEdge = focus != null && rightEdgeBtns.any { it === focus }
        val action = Logic.episodePanelKeyAction(
            panelOpen,
            otherSheetOpen,
            keyName,
            controllerVisible,
            focusAtRightEdge
        )
        return when (action) {
            "open" -> {
                clearControllerSuppression()
                openEpisodePanel()
                true
            }
            "close" -> closeEpisodePanelFromKey(focus)
            else -> {
                panelOpen &&
                    keyName == "right" &&
                    focus?.tag == "episode-row"
            }
        }
    }

    /** Kiri menutup panel hanya dari baris/grup pertama. */
    private fun closeEpisodePanelFromKey(focus: View?): Boolean {
        val tag = focus?.tag as? String
        val groupFirst = tag == "episode-group" &&
            focus != null &&
            (focus.parent as? ViewGroup)?.indexOfChild(focus) == 0
        val shouldClose = tag == "episode-row" ||
            groupFirst ||
            focus == null
        if (shouldClose) closeEpisodePanel()
        return shouldClose
    }

    /** Nama tombol media remote dari keyCode. */
    private fun mediaKeyName(keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "play-pause"
        KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
        KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "fast-forward"
        KeyEvent.KEYCODE_MEDIA_REWIND -> "rewind"
        else -> ""
    }

    /** Terapkan aksi tombol media ke player aktif. */
    private fun applyMediaAction(action: String) {
        val exo = player ?: return
        when (action) {
            "toggle" -> exo.playWhenReady = !exo.playWhenReady
            "play" -> exo.playWhenReady = true
            "pause" -> exo.playWhenReady = false
            "forward" -> exo.seekTo(
                Logic.skipPositionMs(
                    exo.currentPosition,
                    Logic.SKIP_MS,
                    exo.duration.coerceAtLeast(0)
                )
            )
            "rewind" -> exo.seekTo(
                Logic.skipPositionMs(
                    exo.currentPosition,
                    -Logic.SKIP_MS,
                    exo.duration.coerceAtLeast(0)
                )
            )
        }
    }

    /** Tombol media remote STB/TV di player; true = tertangani. */
    private fun handleMediaKey(event: KeyEvent): Boolean {
        val action = Logic.mediaKeyAction(mediaKeyName(event.keyCode))
        if (action.isEmpty() || screenKind != "player") return false
        if (event.action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0
        ) {
            clearControllerSuppression()
            applyMediaAction(action)
            showPlayerControls()
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (handleMediaKey(event)) return true
        val keyName = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> "ok"
            KeyEvent.KEYCODE_DPAD_UP -> "up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
            else -> ""
        }
        val panelOpen = playerEpisodeBox?.visibility == View.VISIBLE
        val otherSheetOpen = listOf(
            playerChatSheet,
            playerDetailBox,
            playerMenuBox
        ).any { it?.visibility == View.VISIBLE }
        val sheetOpen = panelOpen || otherSheetOpen
        val down = event.action == KeyEvent.ACTION_DOWN
        val wake = Logic.wakeController(screenKind, controllerVisible, sheetOpen, keyName)
        return when {
            down && handleEpisodePanelKey(keyName, panelOpen, otherSheetOpen) -> true
            down && wake -> {
                // Tekanan D-pad pertama hanya memunculkan kontrol
                // gambar sendiri + fokus play/pause, tidak seek/
                // pause tak sengaja (kontrak terbukti pemilik).
                clearControllerSuppression()
                showPlayerControls(focusPlayPause = true)
                true
            }
            else -> super.dispatchKeyEvent(event)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val openSheet = listOf(
                playerEpisodeBox,
                playerChatSheet,
                playerDetailBox,
                playerMenuBox,
                chatPanel
            ).firstOrNull { it?.visibility == View.VISIBLE }
            when (Logic.backAction(screenKind, openSheet != null)) {
                "close-sheet" -> {
                    openSheet?.visibility = View.GONE
                    when (openSheet) {
                        playerEpisodeBox ->
                            playerEpisodeBtn?.isSelected = false
                        playerChatSheet ->
                            playerChatBtn?.isSelected = false
                        playerDetailBox ->
                            playerDetailBtn?.isSelected = false
                        playerMenuBox ->
                            playerGearBtn?.isSelected = false
                    }
                    if (screenKind == "player") {
                        refreshPlayerChrome()
                        showPlayerControls(focusPlayPause = isTv)
                    }
                    return true
                }
                "exit-player" -> {
                    if (!api.isHost) followingRoom = false
                    if (api.isHost) {
                        api.sendSync(
                            "stop",
                            JSONObject().put("position", 0)
                                .put("playing", false),
                        )
                    }
                    exitFullscreen()
                    releasePlayer()
                    showCatalog()
                    return true
                }
                "catalog" -> {
                    if (screenKind == "detail") {
                        backFromDetail()
                    } else {
                        showCatalog(restore = true)
                    }
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}

/**
 * Hasil preload episode berikut siap putar tanpa resolve
 * ulang: sumber terpilih, daftar sumber untuk fallback,
 * caption aman terdaftar, dan stream proksi opaque.
 */
private data class PreloadedNext(
    val forKey: String,
    val detail: Api.Detail,
    val episode: Episode,
    val source: PlaySource,
    val resolved: Pair<List<PlaySource>, List<Caption>>,
    val streamPath: String
) {
    val sources: List<PlaySource> get() = resolved.first
    val captions: List<Caption> get() = resolved.second

    // Register proksi/signCookie bisa basi: preload terlalu
    // lama tidak dipakai, resolve biasa yang segar jalan.
    val createdAtMs: Long = System.currentTimeMillis()

    fun matches(detail: Api.Detail, ep: Episode, source: PlaySource): Boolean = listOf(
        this.detail.item.provider == detail.item.provider,
        this.detail.item.detailPath == detail.item.detailPath,
        episode.se == ep.se,
        episode.ep == ep.ep,
        this.source.url == source.url
    ).all { it }
}

/**
 * Poster kartu: tingginya persis dari lebar nyata kartu,
 * sama website aspect-ratio: lebar 16:9, tegak 2:3.
 */
class WideThumbView(context: Context) :
    androidx.appcompat.widget.AppCompatImageView(context) {
    var wide: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = if (wide) {
            Logic.wideThumbHeightDp(width)
        } else {
            Logic.posterThumbHeight(width)
        }
        setMeasuredDimension(width, height)
    }
}

/** Potong tengah bitmap selebar fraksi tertentu (buang bilah hitam tepi). */
class CropCenterWidth(private val fraction: Float) :
    com.bumptech.glide.load.resource.bitmap.BitmapTransformation() {
    override fun transform(
        pool: com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool,
        toTransform: android.graphics.Bitmap,
        outWidth: Int,
        outHeight: Int,
    ): android.graphics.Bitmap {
        val cropWidth = (toTransform.width * fraction).toInt()
            .coerceIn(1, toTransform.width)
        val x = (toTransform.width - cropWidth) / 2
        if (x == 0) return toTransform
        return android.graphics.Bitmap.createBitmap(
            toTransform, x, 0, cropWidth, toTransform.height,
        )
    }

    override fun updateDiskCacheKey(messageDigest: java.security.MessageDigest) {
        messageDigest.update("crop-center-width-$fraction".toByteArray())
    }

    override fun equals(other: Any?): Boolean =
        other is CropCenterWidth && other.fraction == fraction

    override fun hashCode(): Int = fraction.hashCode()
}
