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
        assertEquals(Logic.SERVER_BASE, S.SERVER_BASE)
        // Kunci tanda tangan: base64 luar terdekode utuh.
        assertTrue(S.SIGN_B64.endsWith("=="))
        assertTrue(S.SIGN_B64.length > 40)
    }
}
