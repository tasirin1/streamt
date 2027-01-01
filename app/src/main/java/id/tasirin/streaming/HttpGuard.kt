package id.tasirin.streaming

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Penjaga HTTP bersama API/player/poster/MovieBox:
 * token tidak ikut redirect lintas host dan body respons
 * ber-cap terbukti (S1/R4 challenge v0.1.63).
 */
object HttpGuard {
    /**
     * Lepas header token room/poster/mode dewasa pada hop
     * jaringan yang hostnya bukan server sendiri. Network
     * interceptor jalan per hop termasuk redirect: OkHttp
     * hanya melepas Authorization lintas host, header custom
     * ikut, jadi redirect 302 ke host lain dulu membawa
     * token. Hop kembali ke server tetap ber-token karena
     * request asal tidak diubah interceptor ini.
     */
    fun tokenStripInterceptor(): Interceptor = Interceptor { chain ->
        val req = chain.request()
        if (Logic.isServerUrl(req.url.toString())) {
            chain.proceed(req)
        } else {
            chain.proceed(
                req.newBuilder()
                    .removeHeader(S.H_ROOM)
                    .removeHeader(S.H_POSTER)
                    .removeHeader(S.H_ADULT)
                    .build()
            )
        }
    }

    /**
     * Baca body JSON dengan cap terbukti: peek cap+1, body
     * lebih besar = null (ditolak), bukan terpotong diam-diam
     * lalu gagal parse setengah. Memori tetap terikat cap
     * walau server/MITM mengirim body raksasa/gzip mengembang.
     */
    fun readBodyCapped(response: Response, capBytes: Long): String? {
        val declared = response.body?.contentLength() ?: -1L
        if (Logic.isBodyTooLarge(declared, 0, capBytes)) return null
        val text = response.peekBody(capBytes + 1).string()
        return if (Logic.isBodyTooLarge(-1L, text.length, capBytes)) {
            null
        } else {
            text
        }
    }
}
