package id.tasirin.streaming

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Antre log aplikasi batch ke server, dipisah dari Api
 * (kelas Api melewati ambang LargeClass detekt sesudah
 * pengerasan challenge v0.1.63). Perilaku sama persis:
 * whitelist enum/angka, gagal senyap, antre terbatas.
 */
class ClientLogQueue(
    http: OkHttpClient,
    private val tokenProvider: () -> String,
    private val requestFactory: (String) -> Request.Builder
) {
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
        .connectTimeout(Api.LOG_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(Api.LOG_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .callTimeout(Api.LOG_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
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
    fun flushSoon() {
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
            val token = tokenProvider()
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
                requestFactory(token).post(body).build()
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
    }}
