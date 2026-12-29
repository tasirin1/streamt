package id.tasirin.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class LogicTest {
    @Test fun dubIndonesiaPalingAtasOriginalTerakhir() {
        assertEquals(0, Logic.dubRank("Indonesian Dub"))
        assertEquals(1, Logic.dubRank("Sub Indonesia"))
        assertEquals(2, Logic.dubRank("English Dub"))
        assertEquals(3, Logic.dubRank("Original Audio"))
    }

    @Test fun labelHanyaDubDanResolusi() {
        val s = PlaySource("https://x/y.mpd", "Indonesian Dub", 720, "hevc", "mpd", "browser")
        assertEquals("Dub Indonesia · 720p", Logic.sourceLabel(s))
    }

    @Test fun urutSumberDubLaluDashLaluResolusi() {
        val mp4 = PlaySource("https://x/a.mp4", "Indonesian Dub", 1080, "", "mp4", "browser")
        val dash720 = PlaySource("https://x/b.mpd", "Indonesian Dub", 720, "", "mpd", "browser")
        val dash480 = PlaySource("https://x/c.mpd", "Indonesian Dub", 480, "", "mpd", "browser")
        val original = PlaySource("https://x/d.mpd", "Original Audio", 1080, "", "mpd", "browser")
        assertEquals(
            listOf(dash720, dash480, mp4, original),
            Logic.sortSources(listOf(original, mp4, dash480, dash720)),
        )
    }

    @Test fun gabunganJudulSamaSatuKartu() {
        fun item(title: String, provider: String) = CatalogItem(
            "1", title, "movie", "", "2024", "", "", "slug", provider,
        )
        val merged = Logic.mergeCatalog(
            listOf(
                listOf(item("Squid Game", "moviebox")),
                listOf(item("Squid Game", "moviebox-web"), item("Lain", "moviebox-web")),
            ),
        )
        assertEquals(listOf("Squid Game", "Lain"), merged.map { it.title })
    }

    @Test fun alamatUtamaDicobaDuluCadanganKedua() {
        // Tiap buka aplikasi utama dulu, walau sesi lalu berhasil
        // lewat cadangan; cadangan selalu jadi percobaan kedua.
        assertEquals(
            listOf(Logic.PRIMARY_BASE, Logic.FALLBACK_BASE),
            Logic.baseCandidates(null),
        )
        assertEquals(
            listOf(Logic.PRIMARY_BASE, Logic.FALLBACK_BASE),
            Logic.baseCandidates(Logic.FALLBACK_BASE),
        )
        assertEquals(
            "wss://tasirin-streaming.tasirin.workers.dev/ws",
            Logic.wsUrl(Logic.PRIMARY_BASE),
        )
    }

    @Test fun urlServerDialihkanKeAlamatTerpilih() {
        assertEquals(
            Logic.FALLBACK_BASE + "/api/stream/abc",
            Logic.rebaseUrl("/api/stream/abc", Logic.FALLBACK_BASE),
        )
        // URL absolut dari alamat satunya (mis. siaran host website)
        // ikut pindah ke alamat terpilih sesi ini.
        assertEquals(
            Logic.FALLBACK_BASE + "/api/stream/abc",
            Logic.rebaseUrl(Logic.PRIMARY_BASE + "/api/stream/abc", Logic.FALLBACK_BASE),
        )
        // URL pihak lain tidak disentuh.
        assertEquals(
            "https://cdn.contoh.com/x.mpd",
            Logic.rebaseUrl("https://cdn.contoh.com/x.mpd", Logic.FALLBACK_BASE),
        )
    }

    @Test fun kegagalanJaringanDanGatewayMemicuCadangan() {
        assertTrue(Logic.isNetworkFailure(SocketTimeoutException("timeout")))
        assertTrue(Logic.isNetworkFailure(ConnectException("refused")))
        assertTrue(Logic.isNetworkFailure(UnknownHostException("host")))
        assertFalse(Logic.isNetworkFailure(IllegalStateException("token tidak valid")))
        assertTrue(Logic.shouldFallback(502))
        assertTrue(Logic.shouldFallback(503))
        assertTrue(Logic.shouldFallback(504))
        assertFalse(Logic.shouldFallback(401))
        assertFalse(Logic.shouldFallback(404))
    }

    @Test fun pesanErrorRamahTanpaDetailTeknis() {
        val mentah = ConnectException(
            "failed to connect to tasirin-streaming.tasirin.workers.dev/16.78.17.99 " +
                "(port 443) from /10.147.148.165 (port 50178) after 15000ms",
        )
        val ramah = Logic.friendlyError(mentah)
        assertEquals(
            "Tidak bisa terhubung ke server. Cek koneksi internet lalu coba lagi.",
            ramah,
        )
        assertFalse(ramah.contains("16.78"))
        assertFalse(ramah.contains("port"))
        // Pesan server yang aman tetap ditampilkan apa adanya.
        assertEquals(
            "Kode room tidak valid",
            Logic.friendlyError(IllegalStateException("Kode room tidak valid")),
        )
        // Pesan mentah lain disamarkan jadi pesan umum.
        assertEquals(
            "Terjadi gangguan. Coba lagi sebentar lagi.",
            Logic.friendlyMessage("java.lang.NullPointerException at Api.kt:42"),
        )
    }

    @Test fun subtitleIndonesiaPertama() {
        val caps = Logic.sortCaptions(
            listOf(Caption("English", "https://x/en.srt"), Caption("Bahasa Indonesia", "https://x/id.srt")),
        )
        assertEquals("Bahasa Indonesia", caps[0].lang)
    }
}
