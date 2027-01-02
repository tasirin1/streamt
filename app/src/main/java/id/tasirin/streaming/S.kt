@file:Suppress("MagicNumber", "MaxLineLength")

package id.tasirin.streaming

// String sensitif (alamat server, host/endpoint upstream,
// header token, kunci tanda tangan, profil perangkat)
// tersimpan tersamar berlapis seed acak berbeda per string
// dan dipecah dua potong yang baru digabung saat didekode
// runtime, supaya tidak terbaca polos saat APK dibongkar.
// Batas jujur: XOR berlapis + pecah nilai tetap bukan
// enkripsi kuat dan bukan penyembunyian mutlak;
// penyerang mahir yang menjalankan/men-debug aplikasi
// tetap bisa mengekstrak nilai runtime. Ini menaikkan
// biaya bongkar, bukan jaminan. Kunci tanda tangan adalah
// kunci aplikasi pihak ketiga yang wajib ada di perangkat
// karena API mobile-nya menolak IP datacenter server.
internal object S {
    private fun d(seed: Int, a: IntArray): String {
        var x = seed
        val b = ByteArray(a.size)
        for (i in a.indices) {
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            val k1 = x and 0xFF
            val k2 = ((seed * 31 + i * 17) xor (x ushr 8)) and 0xFF
            val add = (i * 7 + (seed and 0xFF)) and 0xFF
            b[i] = ((((a[i] xor k2) - add) and 0xFF) xor k1).toByte()
        }
        return String(b, Charsets.UTF_8)
    }
    val SERVER_BASE: String
        get() = d(
            1082592570,
            intArrayOf(
                18, 251, 167, 24, 175, 191, 228, 113, 208, 144,
                21, 168, 14, 172, 22, 178, 227, 118, 141, 42,
                29, 39, 107, 30, 19, 239, 89, 72
            )
        ) + d(
            1701023931,
            intArrayOf(
                245, 201, 136, 0, 57, 166, 72, 116, 38, 229,
                158, 28, 96, 8, 133, 25, 108, 0, 75, 88,
                249, 11, 154, 100, 190, 186, 95, 174
            )
        )
    val HOST0: String
        get() = d(
            877505759,
            intArrayOf(
                48, 137, 92, 205, 241, 27, 191, 243, 73, 69,
                133, 118, 249
            )
        ) + d(
            641483405,
            intArrayOf(
                83, 142, 43, 2, 134, 65, 142, 51, 220, 87,
                114, 153, 163
            )
        )
    val HOST1: String
        get() = d(
            284164841,
            intArrayOf(
                106, 123, 196, 188, 230, 154, 138, 82, 28, 208,
                224, 35
            )
        ) + d(
            1895576846,
            intArrayOf(
                228, 119, 255, 0, 110, 193, 109, 70, 179, 199,
                39, 41, 43
            )
        )
    val HOST2: String
        get() = d(
            562799507,
            intArrayOf(
                115, 124, 150, 217, 29, 166, 125, 65, 150, 73,
                80, 71
            )
        ) + d(
            1230655114,
            intArrayOf(
                234, 218, 233, 100, 173, 193, 160, 154, 225, 177,
                151, 189, 135
            )
        )
    val HOST3: String
        get() = d(
            201266305,
            intArrayOf(
                198, 77, 194, 36, 39, 83, 100, 216, 79, 57,
                219, 48
            )
        ) + d(
            2114818594,
            intArrayOf(
                32, 49, 34, 208, 203, 40, 160, 49, 17, 16,
                3, 184, 193
            )
        )
    val HOST4: String
        get() = d(
            139233339,
            intArrayOf(
                99, 110, 28, 104, 138, 34, 252, 95, 169, 33,
                191, 133, 128
            )
        ) + d(
            757652276,
            intArrayOf(
                64, 2, 106, 177, 79, 170, 120, 156, 213, 156,
                41, 67, 122, 253
            )
        )
    val H5HOST0: String
        get() = d(
            1002139489,
            intArrayOf(
                145, 198, 125, 66, 220, 188, 156, 117, 66, 60,
                130
            )
        ) + d(
            1616628495,
            intArrayOf(
                206, 24, 47, 169, 231, 29, 88, 14, 211, 146,
                48
            )
        )
    val H5HOST1: String
        get() = d(
            1956702139,
            intArrayOf(215, 142, 3, 161, 14, 100, 39, 113, 203, 1)
        ) + d(
            1781769347,
            intArrayOf(11, 116, 138, 89, 204, 13, 232, 134, 122, 229)
        )
    val H5HOST2: String
        get() = d(
            809663894,
            intArrayOf(
                185, 225, 228, 152, 140, 252, 174, 123, 210, 9,
                10, 101, 130
            )
        ) + d(
            945317470,
            intArrayOf(
                160, 25, 37, 214, 18, 238, 228, 126, 113, 245,
                240, 103, 205, 245
            )
        )
    val SIGN_B64: String
        get() = d(
            1093159375,
            intArrayOf(
                28, 40, 134, 120, 174, 212, 57, 45, 156, 145,
                38, 234, 26, 35, 241, 231, 215, 12, 224, 225,
                176, 149, 44, 122, 148, 76, 232, 222
            )
        ) + d(
            1045730672,
            intArrayOf(
                96, 128, 111, 92, 89, 209, 240, 212, 178, 58,
                176, 232, 185, 97, 147, 173, 52, 74, 84, 152,
                160, 243, 222, 8, 29, 13, 136, 132
            )
        )
    val PKG: String
        get() = d(
            1654801733,
            intArrayOf(203, 174, 101, 82, 90, 8, 1, 72, 252, 110)
        ) + d(
            311182257,
            intArrayOf(
                78, 157, 187, 60, 215, 159, 112, 194, 218, 8,
                54
            )
        )
    val P_VISITOR: String
        get() = d(
            1430788958,
            intArrayOf(
                69, 238, 94, 192, 8, 218, 17, 38, 114, 113,
                231, 217, 137, 159, 182, 225, 28, 91, 102, 197
            )
        ) + d(
            365136944,
            intArrayOf(
                253, 179, 89, 109, 132, 164, 214, 78, 106, 128,
                237, 23, 36, 110, 130, 18, 57, 2, 64, 160,
                237
            )
        )
    val P_TAB: String
        get() = d(
            1856624235,
            intArrayOf(
                35, 118, 87, 128, 114, 99, 246, 216, 212, 183,
                100, 227, 203, 140, 227, 84, 136, 26, 197, 170,
                234, 71, 223, 171, 43, 160, 11, 253
            )
        ) + d(
            1000889088,
            intArrayOf(
                191, 77, 17, 211, 84, 100, 98, 91, 118, 98,
                239, 239, 137, 8, 103, 72, 226, 12, 249, 78,
                148, 123, 38, 83, 117, 222, 39, 64
            )
        )
    val E_SEARCH_LOG: String
        get() = d(
            123456789,
            intArrayOf(239, 217, 146, 103, 79, 234, 57, 242, 128, 129, 193)
        ) + d(
            987654321,
            intArrayOf(1, 250, 193, 107, 52, 151, 187, 23, 224, 151)
        )
    val E_ARTIFACT_LOG: String
        get() = d(
            1126123101,
            intArrayOf(83, 7, 186, 24, 156, 130, 153, 134, 155, 203, 199)
        ) + d(
            1126123102,
            intArrayOf(116, 187, 105, 157, 3, 121, 54, 147, 166, 13, 120, 140)
        )
    val E_CLIENT_LOG: String
        get() = d(
            2027010101,
            intArrayOf(201, 244, 235, 145, 118, 50, 136, 81)
        ) + d(
            2027010102,
            intArrayOf(96, 156, 120, 174, 167, 43, 208)
        )
    val P_H5_SEARCH: String
        get() = d(
            555000111,
            intArrayOf(
                123, 115, 160, 77, 125, 92, 23, 92, 73, 36,
                13, 243, 14, 96, 251, 89, 213, 113
            )
        ) + d(
            555000222,
            intArrayOf(
                4, 47, 99, 169, 205, 0, 117, 106, 203, 81,
                29, 210, 128, 234
            )
        )
    val P_SEARCH: String
        get() = d(
            2045707631,
            intArrayOf(
                113, 11, 134, 34, 248, 215, 30, 42, 116, 153,
                128, 19, 37, 231, 155, 249, 46, 84, 25, 189
            )
        ) + d(
            1017163029,
            intArrayOf(
                214, 98, 205, 198, 224, 230, 159, 208, 123, 105,
                59, 115, 74, 98, 255, 53, 66, 33, 113, 59
            )
        )
    val P_TAB9: String
        get() = d(
            2059460091,
            intArrayOf(
                166, 199, 79, 151, 79, 242, 222, 253, 30, 53,
                121, 44, 246, 162, 14, 78, 46, 149, 180
            )
        ) + d(
            435573996,
            intArrayOf(
                123, 235, 18, 97, 84, 125, 156, 71, 203, 82,
                222, 128, 195, 40, 128, 109, 166, 233, 37
            )
        )
    val P_ITEM: String
        get() = d(
            1926247591,
            intArrayOf(
                182, 166, 143, 176, 247, 177, 201, 203, 225, 212,
                107, 19, 228, 179, 166, 243, 150, 186, 6, 38,
                84, 165
            )
        ) + d(
            1966956340,
            intArrayOf(
                200, 104, 200, 88, 91, 44, 234, 176, 1, 232,
                246, 88, 172, 208, 37, 49, 190, 214, 174, 190,
                137, 241, 229
            )
        )
    val P_GET: String
        get() = d(
            1673546590,
            intArrayOf(
                191, 19, 138, 36, 238, 245, 250, 176, 139, 161,
                227, 123, 216, 184, 205, 111, 79
            )
        ) + d(
            1632098668,
            intArrayOf(
                0, 179, 249, 13, 103, 192, 31, 253, 137, 214,
                228, 36, 233, 65, 244, 251, 11
            )
        )
    val P_SEASON: String
        get() = d(
            1824894982,
            intArrayOf(
                218, 2, 236, 83, 168, 225, 166, 61, 184, 27,
                114, 32, 180, 31, 255, 22, 84, 198, 183, 2,
                238
            )
        ) + d(
            1165683300,
            intArrayOf(
                212, 18, 206, 193, 104, 127, 78, 8, 157, 189,
                120, 49, 134, 222, 119, 50, 42, 199, 249, 147,
                247
            )
        )
    val P_PLAY: String
        get() = d(
            1199912868,
            intArrayOf(
                175, 195, 201, 212, 183, 92, 38, 165, 112, 102,
                109, 86, 138, 76, 50, 73, 29, 46, 224, 153,
                38
            )
        ) + d(
            1828436287,
            intArrayOf(
                189, 3, 173, 21, 224, 212, 3, 133, 251, 101,
                177, 73, 66, 73, 37, 7, 50, 208, 246, 160,
                127, 35
            )
        )
    val P_RES: String
        get() = d(
            953478891,
            intArrayOf(
                175, 234, 227, 154, 72, 141, 46, 250, 9, 1,
                86, 237, 255, 220, 73, 138, 107, 116, 44, 16,
                229
            )
        ) + d(
            739881831,
            intArrayOf(
                234, 80, 18, 169, 23, 5, 42, 251, 90, 240,
                219, 149, 228, 109, 94, 147, 18, 160, 47, 184,
                78
            )
        )
    val P_RES_POS: String
        get() = d(
            332657790,
            intArrayOf(
                103, 66, 244, 63, 196, 119, 9, 186, 18, 174,
                94, 9, 132, 177, 137, 193, 53, 153, 9, 87,
                166, 141, 9, 47, 194
            )
        ) + d(
            136198991,
            intArrayOf(
                252, 52, 225, 221, 169, 220, 25, 69, 75, 242,
                25, 4, 14, 102, 47, 192, 98, 61, 92, 101,
                211, 48, 227, 123, 93, 198
            )
        )
    val P_CAP_STREAM: String
        get() = d(
            1816698285,
            intArrayOf(
                114, 118, 140, 225, 3, 5, 223, 183, 178, 98,
                39, 22, 228, 252, 160, 204, 217, 21, 22, 212,
                216, 245, 62, 189, 143
            )
        ) + d(
            676490284,
            intArrayOf(
                45, 71, 222, 56, 43, 104, 80, 86, 69, 106,
                86, 30, 191, 18, 168, 221, 55, 165, 90, 74,
                188, 139, 117, 146, 146
            )
        )
    val P_CAP_EXT: String
        get() = d(
            679722643,
            intArrayOf(
                28, 6, 65, 45, 64, 96, 129, 1, 107, 103,
                44, 146, 36, 63, 116, 41, 67, 56, 228, 73,
                43, 204, 67
            )
        ) + d(
            1648524142,
            intArrayOf(
                106, 136, 92, 176, 51, 210, 95, 87, 163, 240,
                48, 80, 107, 242, 240, 131, 9, 28, 120, 177,
                53, 207, 31, 163
            )
        )
    val P_H5: String
        get() = d(
            992450568,
            intArrayOf(
                219, 47, 254, 92, 196, 108, 71, 203, 209, 217,
                37, 142, 124
            )
        ) + d(
            447397125,
            intArrayOf(
                98, 46, 245, 210, 59, 221, 245, 139, 89, 70,
                152, 167, 127
            )
        )
    val CDN_BLOCK: String
        get() = d(
            167148416,
            intArrayOf(
                206, 202, 182, 39, 39, 118, 222, 59, 64, 81,
                156, 216
            )
        ) + d(
            961682018,
            intArrayOf(
                80, 110, 149, 88, 68, 143, 53, 138, 63, 126,
                250, 248, 34
            )
        )
    val E_API: String
        get() = d(
            1921345906,
            intArrayOf(134, 221)
        ) + d(
            694668678,
            intArrayOf(33, 187, 62)
        )
    val E_ROOM_TOKEN: String
        get() = d(
            1927075743,
            intArrayOf(53, 101, 244, 27, 109, 15, 179)
        ) + d(
            1808967199,
            intArrayOf(157, 204, 230, 107, 26, 168, 2, 93)
        )
    val E_PROVIDER: String
        get() = d(
            636276135,
            intArrayOf(80, 3, 104, 121, 77, 154, 202)
        ) + d(
            1277117065,
            intArrayOf(56, 252, 209, 178, 10, 25, 178)
        )
    val E_SECTIONS: String
        get() = d(
            486917293,
            intArrayOf(158, 171, 56, 202)
        ) + d(
            23466779,
            intArrayOf(236, 198, 90, 101, 202)
        )
    val E_HOME: String
        get() = d(
            1289955647,
            intArrayOf(86, 223)
        ) + d(
            287290061,
            intArrayOf(17, 127, 116)
        )
    val E_SEARCH: String
        get() = d(
            341250199,
            intArrayOf(101, 75, 113)
        ) + d(
            313234765,
            intArrayOf(5, 81, 167, 30)
        )
    val E_DETAIL: String
        get() = d(
            589025453,
            intArrayOf(216, 1, 253)
        ) + d(
            1766354394,
            intArrayOf(28, 30, 156, 229)
        )
    val E_SOURCES: String
        get() = d(
            974292207,
            intArrayOf(227, 222, 108, 197)
        ) + d(
            1366937285,
            intArrayOf(223, 56, 242, 106)
        )
    val E_CLIENT_TOKEN: String
        get() = d(
            702540035,
            intArrayOf(7, 210, 81, 56, 177, 202)
        ) + d(
            878333515,
            intArrayOf(20, 218, 112, 221, 96, 238, 143)
        )
    val E_ACCOUNT_TOKEN: String
        get() = d(
            2132900402,
            intArrayOf(28, 7, 96, 16, 63, 83, 91, 186)
        ) + d(
            1475020369,
            intArrayOf(87, 227, 138, 204, 77, 85)
        )
    val E_REGISTER: String
        get() = d(
            1215593167,
            intArrayOf(
                230, 66, 136, 161, 254, 177, 185, 218, 251, 116,
                94, 96, 23
            )
        ) + d(
            721671018,
            intArrayOf(
                146, 225, 93, 93, 254, 120, 218, 189, 208, 15,
                133, 111, 13
            )
        )
    val E_POSTER_Q: String
        get() = d(
            705304479,
            intArrayOf(181, 30, 122, 225, 184, 169, 217)
        ) + d(
            293844116,
            intArrayOf(139, 248, 236, 173, 241, 89, 233)
        )
    val E_STREAM: String
        get() = d(
            1207051735,
            intArrayOf(80, 235, 158, 77, 89, 6)
        ) + d(
            598280133,
            intArrayOf(206, 224, 210, 94, 59, 162)
        )
    val E_WS: String
        get() = d(
            1843456922,
            intArrayOf(121)
        ) + d(
            1940516578,
            intArrayOf(125, 9)
        )
    val H_ROOM: String
        get() = d(
            384730085,
            intArrayOf(215, 62, 153, 87, 166, 8)
        ) + d(
            466368898,
            intArrayOf(165, 121, 48, 121, 170, 110)
        )
    val H_ADULT: String
        get() = d(
            383991542,
            intArrayOf(199, 150, 100, 230, 214, 148)
        ) + d(
            281327066,
            intArrayOf(7, 2, 100, 17, 114, 63)
        )
    val H_POSTER: String
        get() = d(
            1276657351,
            intArrayOf(0, 136, 22, 238, 3, 128, 183)
        ) + d(
            1543639330,
            intArrayOf(3, 11, 209, 160, 179, 0, 101)
        )
    val PR_VERSION_NAME: String
        get() = d(
            1493456187,
            intArrayOf(61, 30, 54, 150, 132, 207, 82)
        ) + d(
            875113911,
            intArrayOf(67, 145, 238, 82, 91, 19, 20)
        )
    val PR_VERSION_CODE: String
        get() = d(
            2118876202,
            intArrayOf(57, 227, 156, 1)
        ) + d(
            989074112,
            intArrayOf(250, 181, 129, 11)
        )
    val PR_OS: String
        get() = d(
            1876209980,
            intArrayOf(241, 224, 148)
        ) + d(
            1335946939,
            intArrayOf(95, 245, 69, 30)
        )
    val PR_OS_VERSION: String
        get() = d(
            430257222,
            intArrayOf(140, 168)
        )
    val PR_INSTALL_STORE: String
        get() = d(
            1976004513,
            intArrayOf(115, 163, 53, 91)
        ) + d(
            1256653155,
            intArrayOf(65, 140, 83, 102)
        )
    val PR_BRAND: String
        get() = d(
            483663563,
            intArrayOf(248, 189, 195)
        ) + d(
            1674540009,
            intArrayOf(196, 181, 82)
        )
    val PR_MODEL: String
        get() = d(
            284128008,
            intArrayOf(122, 195, 187)
        ) + d(
            825020089,
            intArrayOf(95, 49, 169, 53)
        )
    val PR_LANGUAGE: String
        get() = d(
            79813194,
            intArrayOf(179, 172)
        )
    val PR_NET: String
        get() = d(
            1727066187,
            intArrayOf(219, 69, 14, 101, 78, 203)
        ) + d(
            555974684,
            intArrayOf(62, 16, 148, 160, 189, 122)
        )
    val PR_REGION: String
        get() = d(
            1021692028,
            intArrayOf(3, 74)
        )
    val PR_TIMEZONE: String
        get() = d(
            1357151892,
            intArrayOf(30, 131, 23, 138, 69, 17)
        ) + d(
            1491100361,
            intArrayOf(48, 152, 243, 73, 126, 244)
        )
    val H_CLIENT_BUILD: String
        get() = d(
            1615877471,
            intArrayOf(124, 250, 234, 236, 47, 16, 73)
        ) + d(
            1616290010,
            intArrayOf(97, 132, 29, 137, 52, 141, 206)
        )

    // Identitas klien yang terbukti diterima upstream
    // (kontrak perangkat pemilik): acak per instalasi di
    // 0.1.31 membuat sumber kosong semua judul, jadi nilai
    // terbukti ini dipertahankan tersamar, bukan polos.
    val GAID: String
        get() = d(
            690360478,
            intArrayOf(
                116, 32, 70, 19, 50, 167, 201, 125, 46, 251,
                234, 126, 243, 124, 193, 55, 214, 107
            )
        ) + d(
            1013493806,
            intArrayOf(
                55, 116, 18, 49, 211, 60, 244, 224, 227, 51,
                98, 33, 237, 40, 170, 35, 189, 201
            )
        )
    val CLIENT_BUILD: String
        get() = d(
            1770533010,
            intArrayOf(
                34, 183, 184, 215, 61, 140, 134, 118, 128, 116,
                244, 158, 172, 185, 145, 142, 159, 158, 56, 27,
                135, 29, 191, 103, 71, 230
            )
        ) + d(
            203079694,
            intArrayOf(
                203, 95, 189, 39, 50, 89, 142, 246, 74, 115,
                14, 73, 51, 82, 49, 79, 132, 184, 184, 130,
                28, 16, 106, 169, 151, 147
            )
        )

    // Id provider film utama + id lama provider web-nya:
    // kontrak server/data lama tetap sama, namanya tidak
    // tertulis polos di repository/APK (pemilik 2027-01-02).
    val FILM_ID: String
        get() = d(
            731904215,
            intArrayOf(6, 132, 238, 167)
        ) + d(
            1492836074,
            intArrayOf(0, 208, 202, 223)
        )
    val FILM_ID_OLD: String
        get() = d(
            987123450,
            intArrayOf(19, 177, 143, 202, 211, 226)
        ) + d(
            213456789,
            intArrayOf(201, 50, 255, 19, 136, 238)
        )
}
