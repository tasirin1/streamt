# AGENTS.md — streamt

Aturan kerja repo ini (owner: tasirin1):

- Aplikasi Android Kotlin satu modul, paket `id.tasirin.streaming`,
  minSdk 23 (STB B860H Android 6), targetSdk 34, compileSdk 34.
  HP dan Android TV/STB sama-sama sasaran; UI ramah D-pad.
  **Bukan WebView** — UI native, isi dari server
  streamt-server pemilik.
- UI dan komentar kode Bahasa Indonesia. Label sumber hanya
  dub + resolusi; inisial sumber tampil XVD/NX/PNH/R34/CSM
  saja — provider film utama tanpa inisial (MVB/MVW
  hilang dari tampilan 0.1.76, MVB hanya enum log
  internal). Nama upstream film utama tidak ditulis
  polos di repository ini (pemilik 2027-01-02): id
  provider tersamar di S (`FILM_ID`/`FILM_ID_OLD`,
  nilai kontrak server/data lama tidak berubah),
  kelas resolver bernama MobileResolver, komentar/
  dokumen menyebut upstream/provider film saja.
  Urutan sumber: Dub Indonesia, Sub Indonesia, Original,
  baru dub/sub bahasa lain.
- Sumber tidak bocor: penonton hanya menerima alamat proksi
  opaque dari server; signCookie hanya ke register-source server.
- Tanpa iklan/billing/popup/SDK pelacak. Izin hanya INTERNET
  dan ACCESS_NETWORK_STATE, kecuali pemilik memerintahkan lain.
- Jangan install SDK/toolchain lokal; build penuh lewat GitHub
  Actions. Verifikasi lokal hanya baca/grep/parse.
- Jangan commit secret/keystore.
- Commit gaya `feat:`/`fix:`/`docs:`/`chore:`. Satu tujuan per commit.
- Perubahan kode wajib entri CHANGELOG (Keep a Changelog).
- Rilis = bump versi di `app/build.gradle.kts` + tag `vX.Y.Z`,
  Release berisi tepat 1 APK.
- Audit = baca-saja + temuan `file:baris` + dampak + skenario + level;
  perbaiki = akar masalah, patch minimal, build gagal didahulukan.
- Klaim selesai wajib bukti verifikasi nyata (tes/CI dibaca, cek di
  perangkat pemilik). CI hijau saja bukan bukti selesai.

## Keputusan repo: tetap pisah (pemilik 2026-12-30)

Repo ini dan `streamt-server` (Node, deploy Koyeb)
**sengaja tetap terpisah**: toolchain, CI, siklus rilis beda
(APK bertanda tangan vs deploy server). Kontrak bersama
didokumentasikan di AGENTS.md kedua repo; ubah kontrak =
ubah kedua dokumen + kedua sisi kode dalam rilis sama.

## Arsitektur

- Satu APK HP sentuh + STB/TV D-pad. Mode TV rel navigasi
  samping kiri + grid poster mengikuti lebar; mode HP bar
  bawah; pilihan manual Otomatis/HP/TV. Bytecode JVM 1.8.
- Klien server website yang sama, asal Koyeb satu-satunya
  alamat publik (workers.dev dibuang 2026-12-29 diblokir
  operator pemilik; jangan kembalikan).
- Berkas utama: `MainActivity.kt` UI/player, `Logic.kt`
  logika murni teruji, `Api.kt` HTTP server,
  `MobileResolver.kt` resolve sumber perangkat,
  `S.kt` string sensitif tersamar berlapis.

## Kontrak terbukti (jangan dirusak)

- API mobile upstream menolak IP datacenter (403 wilayah):
  sumber di-resolve dari perangkat, didaftarkan proksi
  server (`register-source`), penonton memutar id opaque
  `/api/stream/<id>` terikat room.
- Putar terbukti DASH hevc proksi + signCookie. Mp4
  terikat IP peminta, ditolak CDN 428 dari IP server: mp4
  tanpa DASH/HLS diputar langsung perangkat yang
  me-resolve, URL tidak disiarkan; penonton resolve sendiri.
- Layout kunci jenis provider, bukan flag mode: provider
  film poster tegak + detail; dewasa khusus thumbnail lebar
  direct-play. Tanpa simbol 18+, Mode Dewasa samar.
- Sync mengikuti host; keluar player bisa gabung lagi
  (Gabung nonton / Chat saja). Kode room normalisasi server.
- Protokol room (2026-12-30): token diambil HTTP sebelum
  WebSocket, header handshake token, frame join cocok;
  reconnect ambil token baru. Mode Dewasa header bernilai 1
  (tanpa query/cookie). Pendaftaran sumber selalu ber-token
  (menunggu token, tidak kirim tanpa token). Token poster
  hanya respons sukses bentuk wajar. Provider path allowlist
  id dikenal + encode. URL sumber/subtitle server hanya
  proksi https sendiri; mp4 langsung hanya aturan terbukti.
  Chat maks 500 + jeda kirim; data sync tidak menimpa kunci
  inti. Endpoint/header tersamar seed acak per string;
  hash commit tidak tertanam di APK rilis.
- Log aplikasi (0.1.52): kejadian start/join/katalog/
  search/detail/sumber/play/error/crash diantre maks
  200, dikirim batch 20/15 detik ke POST /api/client-log
  ber-token room, payload {app, versi, events:[{t, jenis,
  status, provider, jumlah, se, ep, kualitas, ext, kode,
  sebab}]}. Whitelist ketat: hanya enum/angka, tanpa
  judul/kata cari/nama/kode room/pesan mentah/URL/token/
  signCookie/kunci/host sumber, provider hanya inisial.
  Gagal senyap (thread terpisah, 401/403 tahan tunggu
  token, gagal lain maks 3 ulang lalu buang); crash
  kelas/baris/waktu di prefs dikirim start berikut.
  Server wajib whitelist field yang sama dan menolak
  tanpa token room.
- Preload episode berikut senyap tanpa indikator teks,
  transisi tanpa kontrol/layar hitam, auto-next hanya
  sisa <=2 detik. Klik Riwayat langsung putar.
- Varian season panjang (0.1.53): subject per-season
  series berpenanda eksplisit ("S16", "Season 16",
  "S1-S16") boleh beda tahun dari wakil (tahunnya tahun
  season itu); remake tanpa penanda dan penanda "S1"
  saja tetap ditolak beda tahun. Pemilihan varian sadar
  season tujuan, fallback sumber kosong sampai 12
  kandidat, subject pemilik season tercakup dicoba
  ulang saat jalur utama kosong. Episode varian satu
  season berjudul season tujuan tapi internal se lain
  di-remap season tunggalnya; subject season lain/polos
  tidak di-remap (sumber salah season lebih buruk dari
  kosong). Chunk rentang panjang ("S16-S30", cap season
  judul 99) yang daftar episodenya terbukti relatif
  1..15 di-remap relatif, daftar absolut/rata ep global
  tidak; wakil pemilik season ikut fallback coba-ulang
  (0.1.54, dulu sameSubject selalu dibuang -> var-0).
  Kata cari varian membuang penanda chunk (0.1.55,
  kata berpenanda -> var-0 lagi), tag season dub
  dipertahankan Api.detail/mergeDubs, penanda judul
  varian diteruskan ke jalur perangkat, label episode
  relatif/absolut chunk diterima dua arah hanya dub
  bertag/wakil berjudul chunk.
  Jalur perangkat sesudah nomor tujuan kosong mencoba
  wakil sendiri + nomor internal chunk berpenanda.
  Sebab log sumber kosong
  `dub-<n>-var-<m>-pi<a>-rs<b>-dt<c>-h5<d>` angka saja.
- Jalur TV server (0.1.56, website 0.20.277): tahap
  TV-BFF + identitas APK TV jalan di server (host TV
  tanpa CORS browser); aplikasi menghitung ep absolut
  chunk dari label resource perangkat
  (Logic.absoluteEpisodeOf, paritas website) dan
  meneruskannya sebagai absEp ke rute sources server
  hanya bila belum ada DASH/HLS/sumber server. Server
  memvalidasi item se/ep persis. Label kosong (resource
  isVip Dunia Terbalik rs0, 2027-01-02): ep absolut
  diturunkan penanda chunk judul/tag dub mulai >S1
  (Logic.chunkAbsoluteEpisodeOf, S16 E1 = 1501), label
  terbukti tetap menang; rentang mulai S1 tidak ditebak.
  Turunan >0 (0.1.75): jalur TV server jalan paralel
  sejak awal bersama perangkat+server (emit parsial
  begitu tiba, dedupe sortSources), fallback akhir
  dilewati supaya tidak dobel; turunan 0 + petunjuk
  label belakangan tetap fallback akhir, non-chunk
  perilaku lama persis. Belum terbukti perangkat.
- Identitas minimal play-info (0.1.71, website
  0.20.286): pemilik membuktikan akun sama penuh di
  aplikasi resmi tetapi pratinjau 15:02 di sini walau
  token akun titipan terpakai; identitas penuh
  play-info dijawab pratinjau sebagian judul. Play-info
  mencoba identitas minimal (device/gaid/build sama,
  tidak diacak) + UA kecil + cloudfront-viewer-address
  0.0.0.0:443 lebih dulu, fallback normal bila kosong/
  gagal/semua stream minimal vipLocked (0.1.73; normal
  hanya dipakai bila membawa stream bebas).
  Katalog/detail/search/resource tetap normal.
  Terbukti perangkat pemilik 0.1.72: judul terkunci
  penuh (Harusnya Horror 1:45:32, Yang Lain Boleh
  Hilang 1:52:38) — jangan rusak.
- Resource isVip/pagerMode (0.1.72) kosong -> ulang
  parameter polos pra-0.1.72 (0.1.73): parameter baru
  mengosongkan resource chunk Dunia Terbalik (label
  ep absolut/mp4/caption hilang), judul terkunci yang
  terisi isVip tidak berubah.
- Teknik klien terminal upstream (0.1.74, website 0.20.289):
  resource placeholder dipulihkan resource-position/v2
  maks 2/dub (id + se/ep persis, label chunk
  relatif/absolut dua arah, https, bukan placeholder
  lagi; failUrl hanya ke API, tidak ke log), caption
  dummy <=50 byte disaring, klip notice sempit
  (/notice.mp4 + hash dikenal, bukan substring luas).
  Endpoint tersamar S.P_RES_POS. Belum terbukti
  perangkat pemilik.

- Ketahanan resolver ala Tui (0.1.77): bearer H5
  401/403 dikosongkan + ulang sekali tanpa bearer
  (client-token lokal); ejaan X-No-High-* search vs
  stream berbeda, jangan seragamkan tanpa bukti
  live. Failover host semua 5 urut sticky sehat,
  cooldown jaringan/5xx 15 dtk, 429 Retry-After cap
  10 dtk, anggaran request tetap 90 dtk, tanpa
  racing. Token single-flight per mode (kunci +
  double-check, hanya memori, generasi anti-basi).
  Deadline resolver: pass utama 60 dtk, total
  +retry chunk 120 dtk, hasil parsial dipertahankan,
  Call generasi pass dibatalkan. Identitas terbukti
  termasuk X-Client-Build tidak diubah batch ini.
  Belum terbukti perangkat pemilik.

- Provider web lama dihapus (0.1.76): id lamanya tidak
  dikenal lagi (path null), katalog/search/detail/varian
  hanya provider film utama + provider dewasa/custom;
  jalur H5 internal MobileResolver tetap dipakai provider
  film utama. Data lama ber-provider web lama (riwayat,
  sesi detail, meta host versi lama) dinormalisasi ke
  provider film utama di batas baca, bukan kartu mati. Label status
  katalog normal "N judul", dewasa tetap
  XVD/NX/PNH/R34 + Mode Dewasa; log internal provider
  hanya inisial whitelist tanpa MVW (MVB internal tetap).

## Closed-source / anti-bocor

- Repo private (2026-12-30); unduh APK butuh login GitHub.
- Release R8 full mode minify+obfuscate+shrink, kamus
  obfuscation, log produksi dibuang. Jangan matikan minify.
- Endpoint/header/kunci di `S.kt` tersamar berlapis seed
  acak per string, didekode runtime.
  Batas jujur: penyerang mahir tetap bisa ekstrak nilai
  runtime; ini menaikkan biaya bongkar.
- allowBackup=false, cleartext mati, hanya MainActivity
  exported. Log tanpa URL bertanda tangan/token.

## Pengerasan audit Alive v0.1.30 (0.1.31, 2026-12-31)

- GAID + x-client-build: nilai terbukti diterima
  upstream dipertahankan tersamar di `S.kt`. Acak per
  instalasi (0.1.31) terbukti ditolak upstream: sumber
  kosong semua judul di perangkat pemilik 2026-12-31,
  dikembalikan di 0.1.32. Jangan acak lagi tanpa bukti
  perangkat. Profil perangkat (model/OS/region/dll)
  nilainya tetap yang terbukti diterima upstream — mengacak
  profil berisiko ditolak upstream tanpa bukti — tetapi
  stringnya tersamar lewat `S.kt`.
- Katalog/detail/search/sumber/sections/client-token ke
  server sendiri wajib token room (`Api.requireRoomToken`):
  token kosong menunggu lalu RoomGate, tidak pernah kirim
  tanpa token. Server menjawab 401 tanpa token. Jalur
  upstream langsung perangkat tetap, wajib IP pengguna.
- Token visitor upstream hanya memori proses: tidak
  persisten disk, tidak masuk log, dibersihkan
  `clearTokens()` saat keluar room/ganti mode/tutup
  aplikasi. Enkripsi memori sengaja tidak ditambah: tidak
  memberi keamanan nyata melawan proses sendiri.
- Host/endpoint/kunci tanda tangan di `S.kt` dipecah dua
  potong tersamar seed acak, didekode sesaat per pakai,
  array kunci dihapus sesudah tanda tangan. Batas jujur:
  kunci signing adalah kunci aplikasi pihak ketiga yang
  wajib ada di perangkat karena API mobile menolak IP
  datacenter server; pemilik perangkat yang mahir tetap
  bisa mengekstraknya saat runtime. Penyamaran menaikkan
  biaya bongkar, bukan penyembunyian mutlak. Jangan tulis
  nilai kunci/host/endpoint polos di repo/dokumen/log.
- Certificate pinning TIDAK dipasang, keputusan berbasis
  rantai nyata (CT log certspotter, dicek 2026-12-31):
  sertifikat `*.cloud.mistral.run` wildcard di belakang
  Cloudflare/Koyeb, leaf Google Trust Services berumur
  60-90 hari (terbit 2026-12-03 s.d. 2027-03-03 dan
  2026-12-28 s.d. 2027-02-26/03-28), intermediate berganti
  cepat dan bersamaan (WE1 dan WR1 pada 2026-12-03, WE6 dan
  WR1 pada 2026-12-28). Pin leaf dilarang (rotasi pendek);
  pin intermediate terbukti basi dalam hitungan minggu;
  pin root mengikat ke satu CA padahal penyedia di depan
  Koyeb bisa berganti CA, dan kegagalannya memutus STB
  total sampai APK baru dipasang manual (tidak ada jalan
  pulih di aplikasi). TLS + verifikasi hostname bawaan
  OkHttp/Android tetap apa adanya, tanpa TrustManager/
  HostnameVerifier khusus. Nilai ulang hanya bila host
  pindah ke domain sendiri dengan CA dan rotasi yang
  dikendalikan pemilik.
- Mode Dewasa klaim klien + token room dari code+name
  tanpa password adalah desain produk; gerbang nyatanya
  server (token wajib + header mode), bukan aplikasi.

## Signing, CI, Dependabot

- Keystore permanen GitHub Secrets `RELEASE_KEYSTORE_*`;
  cache CI tidak persisten, jangan kembali. Sidik SHA-256
  awalan `ED:F1:96:D5` akhiran `45:12:A7`; verifikasi APK
  rilis, update menimpa tanpa uninstall.
- CI: Build APK, audit detekt/ktlint/Lint/Kover, CodeQL,
  Gitleaks, OSV. Baseline utang lama; temuan baru merah,
  perbaiki akar jangan longgarkan. Repo private code
  scanning tidak aktif, SARIF mati, analisis gerbang lokal.
- Cap Dependabot disengaja demi STB/compileSdk 34: Glide 5,
  core-ktx >=1.15, appcompat >=1.8, OkHttp 5, Kotlin 2.x,
  AGP 9, RecyclerView >=1.4, ktlint plugin >=13 ditolak.
- PR jangan ditutup sebelum selesai terbukti CI hijau;
  PR/CI saringan kode. PR tanpa kunci permanen.
- Kontrak terbukti dulu, uji matriks, tes regresi
  gagal-dulu, log menentukan bukan tebakan. Laporan versi/
  commit/tes dibaca/cek perangkat; belum terverifikasi
  dinyatakan belum.

- Feed per mode (0.1.63): modul etalase provider
  tabId=0 normal dan tabId=9 dewasa sama-sama jadi
  chip dinamis sinkron harian, tersimpan terpisah per
  mode; modul dewasa diambil per tabCode murni
  upstream, pelengkap pencarian kata hanya etalase
  tipis (<24), bukan menimpa etalase penuh.

- Challenge v0.1.63 (0.1.64, website 0.20.279):
  client-token H5 dibuat lokal perangkat/browser (rumus
  detik + MD5 terbalik, bukan rahasia), tidak diambil dari
  server lalu diteruskan ke host H5; endpoint server tetap
  ada hanya kompatibilitas APK lama, tetap gerbang token
  room. Header token dilepas network interceptor pada hop
  redirect lintas host (API/player/poster Glide OkHttp).
  WS masuk cap frame/aksi/state, sync keluar allowlist +
  jeda per aksi cermin server. Kode Acak SecureRandom
  8 karakter. Body respons cap terbukti, page/se/ep
  negatif dilipat, double-encode path media ditolak.

- Login akun upstream env server (0.1.70, website
  0.20.280): akun/password hanya di env Koyeb server, APK/browser mengambil token akun
  lewat account-token ber-token room, Bearer mengganti
  visitor, token hanya memori dibuang clearTokens,
  env kosong/gagal = visitor fallback. Token akun
  terlihat anggota room yang mengambilnya (batas
  desain pilihan pemilik); password tidak ke klien.
  Belum terbukti membuka pratinjau 15 menit.
