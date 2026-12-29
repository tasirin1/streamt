package id.tasirin.streaming

import org.junit.Assert.assertEquals
import org.junit.Test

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

    @Test fun subtitleIndonesiaPertama() {
        val caps = Logic.sortCaptions(
            listOf(Caption("English", "https://x/en.srt"), Caption("Bahasa Indonesia", "https://x/id.srt")),
        )
        assertEquals("Bahasa Indonesia", caps[0].lang)
    }
}
