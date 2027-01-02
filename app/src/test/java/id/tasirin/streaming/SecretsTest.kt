package id.tasirin.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretsTest {
    @Test
    fun stringSensitifTerdekodeBenar() {
        assertTrue(S.SERVER_BASE.startsWith("https://"))
        assertTrue(S.HOST0.startsWith("https://"))
        assertTrue(S.H5HOST0.startsWith("https://"))
        assertTrue(S.P_PLAY.contains("play-info"))
        assertTrue(S.P_CAP_STREAM.contains("get-stream-captions"))
        assertTrue(S.P_CAP_EXT.contains("get-ext-captions"))
        assertTrue(S.P_SEASON.contains("season-info"))
        assertTrue(S.P_RES_POS.contains("resource" + "-position"))
        assertEquals(Logic.SERVER_BASE, S.SERVER_BASE)
        // Kunci tanda tangan: base64 luar terdekode utuh.
        assertTrue(S.SIGN_B64.endsWith("=="))
        assertTrue(S.SIGN_B64.length > 40)
        // Endpoint API/header ikut tersamar, terdekode utuh.
        val api = "/" + "api"
        assertEquals(api + "/room/token", S.E_ROOM_TOKEN)
        assertEquals(api + "/provider/", S.E_PROVIDER)
        assertEquals(api + "/movie/register" + "-source", S.E_REGISTER)
        assertEquals(api + "/client" + "-log", S.E_CLIENT_LOG)
        assertEquals("/" + "ws", S.E_WS)
        assertEquals("x-room" + "-token", S.H_ROOM)
        assertEquals("x-adult" + "-mode", S.H_ADULT)
        assertEquals("x-poster" + "-token", S.H_POSTER)
        assertTrue(Logic.wsUrl().endsWith(S.E_WS))
        // Profil perangkat tersamar lewat S, terdekode utuh:
        // nilai terbukti diterima upstream tidak berubah.
        assertTrue(S.PR_MODEL.contains(" "))
        assertEquals(2, S.PR_REGION.length)
        assertEquals(2, S.PR_OS_VERSION.length)
        assertTrue(S.PR_VERSION_CODE.toInt() > 0)
        assertTrue(S.PR_TIMEZONE.contains("/"))
        assertTrue(S.H_CLIENT_BUILD.startsWith("x-"))
        assertTrue(S.HOST4.startsWith("https://"))
        assertTrue(S.P_VISITOR.contains("visitor"))
    }

    @Test
    fun namaUpstreamTidakTertulisPolos078() {
        // Id provider film utama tersamar di S: nilai kontrak
        // server/data lama tetap sama tanpa nama polos di repo.
        assertEquals(8, S.FILM_ID.length)
        assertEquals(S.FILM_ID, Logic.FILM_PROVIDER)
        assertTrue(Logic.isKnownProvider(Logic.FILM_PROVIDER))
        assertEquals(
            Logic.FILM_PROVIDER,
            Logic.providerPathSegment(Logic.FILM_PROVIDER)
        )
        assertEquals("", Logic.providerInitial(Logic.FILM_PROVIDER))
        assertEquals(12, S.FILM_ID_OLD.length)
        assertTrue(S.FILM_ID_OLD.endsWith("-web"))
        assertEquals(
            Logic.FILM_PROVIDER,
            Logic.normalizeProvider(Logic.FILM_PROVIDER_OLD)
        )
        assertEquals(
            null,
            Logic.providerPathSegment(Logic.FILM_PROVIDER_OLD)
        )
    }
}
