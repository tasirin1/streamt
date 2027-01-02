# Changelog

## [Unreleased]

### Removed

- Nama upstream film utama tidak lagi tertulis polos di
  repository aplikasi (0.1.78, pemilik 2027-01-02):
  kelas resolver diganti nama MobileResolver, id
  provider utama + id lama provider web-nya tersamar
  di S (FILM_ID/FILM_ID_OLD, nilai kontrak server dan
  data lama riwayat/sesi tidak berubah), komentar,
  dokumen, baseline, dan nama tes menyebut upstream/
  provider film saja. Tampilan memang sudah tanpa
  nama itu sejak inisial hilang 0.1.76. Tes
  namaUpstreamTidakTertulisPolos078. Belum terbukti
  perangkat pemilik.

### Fixed

- Ketahanan resolver ala klien terminal upstream lebih dalam
  (0.1.77, pemilik 2027-01-02, implementasi ulang):
  bearer H5 basi (401/403 di jalur stream/search)
  dikosongkan lalu diulang sekali tanpa bearer
  (client-token lokal pola ada, budget sekali);
  ejaan header X-No-High-* search vs stream yang
  berbeda tidak diseragamkan tanpa bukti live,
  dicatat saja. Failover host mobile kini mencoba
  semua 5 host (dulu take 3) urut sticky host sukses
  sehat dulu, host gagal jaringan/5xx cooldown 15
  detik, 429 menghormati Retry-After cap 10 detik,
  anggaran total per request tetap 90 detik (3 x
  call timeout lama), tanpa racing. Token
  single-flight per mode: ensureToken + refresh akun
  sesudah 401/403 tidak stampede dari pool dub/
  caption/preload (kunci + double-check), token
  tetap hanya memori dan generasi anti-basi
  diperkuat expectedGeneration. Deadline resolver
  parsial aman: pass dub utama maks 60 detik, total
  utama+retry chunk maks 120 detik (berbasis call
  timeout 30 detik), hasil dub selesai + delta
  parsial yang sudah tampil dipertahankan, futures
  dan Call OkHttp generasi pass itu dibatalkan
  (registry per generasi, resolve lain tidak ikut),
  buruan caption dilewati bila total habis; urutan
  Dub Indonesia > Sub Indonesia > Original, dedupe
  sortSources, non-chunk dan jalur TV paralel chunk
  Dunia Terbalik tidak berubah. Identitas terbukti
  termasuk X-Client-Build tidak diubah/diacak.
  Tes ketahananResolverTui077 +
  ketahananResolverTokenDeadline077. Belum terbukti
  perangkat pemilik.

### Removed

- provider web lama (MVW) dihapus tuntas + inisial MVB/MVW
  hilang dari tampilan (0.1.76, pemilik 2027-01-02):
  id provider web lama tidak dikenal lagi
  (providerPathSegment null), katalog/pencarian/detail/
  varian hanya provider film (+ provider dewasa/custom),
  jalur H5 internal MobileResolver tetap untuk provider film.
  Kartu/detail/status katalog tidak menampilkan MVB/MVW
  dan tidak menyisakan pemisah kosong; status normal
  "N judul", Mode Dewasa tetap XVD/NX/PNH/R34 + Mode
  Dewasa; inisial XVD/NX/PNH/R34/CSM tetap, tombol
  sumber tetap dub + resolusi. Log internal: MVW dibuang
  dari whitelist, MVB hanya enum log (bukan tampilan).
  Riwayat/sesi/meta lama ber-provider web lama
  dinormalisasi ke provider film utama. Tes
  providerWebLamaDihapusInisialTampilanHilang. Belum terbukti
  perangkat pemilik.

### Fixed

- Muat sumber series chunk banyak episode dipercepat
  (0.1.75, pemilik 2027-01-02): ep absolut turunan
  penanda chunk judul (Dunia Terbalik S16 E1 = 1501)
  sudah diketahui di awal, tetapi jalur TV server baru
  jalan sesudah jalur perangkat+server dan retry sumber
  kosong selesai. Kini jalur TV server (absEp turunan)
  jalan paralel sejak awal bersama perangkat+server dan
  emit parsial begitu tiba; fallback TV akhir dilewati
  bila jalur awal sudah jalan (tidak dobel), petunjuk
  label resource belakangan tetap memicu fallback akhir
  bila turunan 0. Judul non-chunk perilaku lama persis;
  urutan Dub Indonesia -> Sub -> Original, dedupe
  sortSources, dan 401 RoomGate tidak berubah. Tes
  jalurTvChunkJalanAwalTanpaDobelAkhir. Belum terbukti
  perangkat pemilik.

- Tiga teknik klien terminal upstream website 0.20.289
  diterapkan APK (0.1.74, pemilik 2027-01-02):
  resource placeholder dipulihkan lewat
  resource-position/v2 (maks 2/dub, hanya id +
  se/ep persis termasuk label chunk relatif/absolut,
  https, bukan placeholder lagi; signCookie item
  resource kini diteruskan), caption dummy
  <=50 byte disaring dari pilihan subtitle, dan
  klip notice dikenali sempit (/notice.mp4 + hash
  dikenal, judul sah mengandung notice tidak ikut
  tersaring). Tes
  captionDummyTuiDisaring +
  noticeSempitTuiTidakMembuangJudulSah +
  resourcePositionTuiMemulihkanPlaceholder.
  Belum terbukti perangkat pemilik.

- Dunia Terbalik S16 sumber kosong (pemilik
  2027-01-02, log rs0/pi0): resource isVip kosong
  membuat label ep absolut tidak terbentuk sehingga
  fallback TV-BFF server tidak pernah jalan. Kini
  (0.1.73) ep absolut diturunkan dari penanda chunk
  judul/tag dub (S16-S30 -> S16 E1 = 1501, label
  resource terbukti tetap menang), resource isVip
  kosong diulang parameter polos pra-0.1.72, dan
  play-info identitas minimal yang semua stream-nya
  vipLocked jatuh ke identitas normal (satu stream
  bebas mempertahankan minimal terbukti penuh).
  Tes epAbsolutChunkDariPenandaJudul +
  identitasNormalBilaStreamMinimalVipLockedSemua.
  Belum terbukti perangkat pemilik.

- Pratinjau 15 menit walau token akun terpakai
  (pemilik 2027-01-02: akun sama penuh 1:45:33 di
  aplikasi resmi, 15:02 di sini): identitas penuh
  play-info dijawab stream pratinjau sebagian judul.
  Kini play-info mencoba identitas minimal (package,
  version_code, os_version, device_id + gaid sama,
  tag build) + User-Agent kecil + header
  cloudfront-viewer-address 0.0.0.0:443 lebih dulu,
  fallback identitas normal bila kosong/gagal
  (klien terminal upstream PR #294 terbukti live judul lain).
  Katalog/detail/search/resource tidak berubah,
  gaid/build tidak diacak. Tes
  identitasMinimalPlayInfo. Belum terbukti perangkat
  pemilik sampai judul yang sama diuji ulang.
- Stream vipLocked (pratinjau) kini disaring dan
  resource/v2 diminta dengan parameter isVip/pagerMode
  referensi AllForU supaya file penuh yang tampil,
  bukan pratinjau 15 menit.

## [0.1.70] - 2027-01-02

### Added

- Login akun upstream dari env Koyeb pemilik (website
  0.20.280): server login dengan akun/password di env, APK mengambil token akun
  saja lewat endpoint ber-token room dan memakainya
  sebagai Bearer API mobile menggantikan visitor-login;
  password tidak pernah ada di APK/prefs/log, token
  hanya memori proses dan dibuang saat keluar room/
  ganti mode. Env kosong/login gagal = visitor fallback
  persis lama. Belum terbukti membuka pratinjau
  15 menit; perlu uji perangkat pemilik sesudah env
  diisi. Tes acceptedAccountToken.

### Security

- Semua GitHub Action di workflow dipin ke SHA commit
  penuh (versi sama, tag dicatat sebagai komentar)
  supaya tag yang digeser pemilik action tidak bisa
  menyuntikkan kode ke CI.

## [0.1.69] - 2027-01-02

### Fixed

- Ganti episode auto-pause (pemilik 2027-01-02; log STB
  07:06 WIB seek 0 + pause sesudah transisi antrean):
  gerbang tamat transisi antrean memakai lastPos tick
  yang bisa sudah tertimpa posisi 0 episode baru sebelum
  handler transisi jalan, jadi tamat asli ditolak sebagai
  ended palsu lalu revert seek 0 dan pause. Kini posisi
  akhir episode lama ditangkap dari discontinuity
  AUTO_TRANSITION (oldPosition), tick tidak menimpa bukti
  tamat selagi transisi belum diterapkan, dan revert
  ended palsu sungguhan kembali ke posisi tertangkap
  tetap memutar tanpa menyiarkan seek/pause ke room.
  Tes regresi queuedTransitionReallyEnded.

## [0.1.68] - 2027-01-02

### Fixed

- Volume tambahan kereset sesudah update (pemilik
  2027-01-02): pilihan disimpan dengan apply() yang
  antre tulis disk, dan update aplikasi membunuh proses
  sebelum antrean flush. Kini commit() sinkron: D-pad
  commit tiap ubah, drag sentuh commit sekali saat
  lepas. Batas naik 200% ke 300% atas permintaan
  pemilik; gain mengikuti amplitudo persen
  (200% = +602 mB, 300% = +954 mB, rumus logaritmik)
  supaya label persen jujur dan tidak clipping empat
  kali amplitudo. Tes volumeTambahanGainAman diperbarui.

## [0.1.67] - 2027-01-02

### Fixed

- Resolusi kadang tidak terganti (pemilik 2027-01-02,
  Hobbit mpd Original 720p pilihan 480p diam saja):
  kunci track adaptif mencari tinggi piksel persis sama
  dengan pilihan nominal, padahal track film layar lebar
  2.39:1 tingginya bukan nominalnya (720p = 1280x536,
  480p = 854x356), jadi kunci tidak pernah ketemu dan
  jalur pindah sumber diam bila sumber nominal itu tidak
  ada. Pilihan kini dicocokkan ke kualitas nominal track
  (Logic.nominalQuality/trackHeightForChoice): nominal
  persis, atau terdekat di bawahnya pada ladder adaptif;
  track tunggal beda nominal tetap pindah sumber dub
  sama. Menu menawarkan nominal (720p, bukan 536p), cap
  ukuran ikut diperbarui saat kunci berhasil dan lebar
  cap 480p dibulatkan ke 854 supaya track-nya sendiri
  tidak terbuang, toast jujur bila resolusi memang tidak
  tersedia. Tes regresi resolusiFilmLayarLebarNominal.

## [0.1.66] - 2027-01-02

### Changed

- Audit tampilan biar ringan: decode poster kini tepat
  selebar piksel kartu (dulu 2x piksel kartu = memori
  bitmap 4x karena faktor 2 di Logic dikali density lagi
  di pemanggil), poster detail tetap decode 120dp;
  grid katalog/cari/riwayat tanpa animasi item dan
  ukuran tetap; bind kartu tanpa alokasi LayoutParams/
  listener berulang dan poster yang sama tidak dimuat
  ulang saat bind ulang; chip kategori yang sama tidak
  dibangun ulang oleh panggilan async beruntun.

## [0.1.65] - 2027-01-01

### Fixed

- Crash terus berhenti v0.1.64 sesudah katalog tampil:
  PosterGlideModule terdaftar di meta-data manifest
  sebagai GlideModule tetapi mewarisi AppGlideModule,
  yang bukan implementasi interface GlideModule yang
  dituntut ManifestParser Glide, sehingga poster pertama
  melempar RuntimeException. Modul kini mengimplementasikan
  GlideModule langsung; loader poster OkHttp pelepas token
  redirect lintas host tetap jalan. Tes regresi
  crashPosterGlideModuleManifest.

## [0.1.64] - 2027-01-01

### Fixed

- Tindak laporan challenge v0.1.63: client-token H5 dibuat
  lokal di perangkat (detik + MD5 terbalik, bukan rahasia),
  tidak lagi diambil dari server sendiri lalu diteruskan ke
  host H5 pihak ketiga (T2); header token room/poster/mode
  dewasa dilepas pada hop redirect lintas host di API,
  player, dan poster Glide yang kini lewat OkHttp (S1);
  frame/chat/sync WebSocket masuk dibatasi ukuran, aksi,
  dan panjang, sync keluar allowlist + jeda per aksi (S3);
  Kode Acak memakai SecureRandom 8 karakter dan rotasi
  token room divalidasi bentuknya (S4); hasil
  register-source dikembalikan ter-trim, double-encode
  path media ditolak, page/se/ep negatif dilipat (R3);
  body respons API/H5/mobile ditolak terbukti bila
  melebihi cap, bukan terpotong diam-diam (R4). Identitas
  terbukti upstream (K1/T1) tidak diubah.

## [0.1.63] - 2027-01-01

### Fixed

- Feed Mode Dewasa menyesuaikan etalase asli provider:
  modul tabId=9 hari ini jadi chip sesudah Semua
  (sinkron harian, terpisah dari feed normal), modul
  diambil per tabCode murni upstream, pelengkap
  pencarian kata hanya bila etalase tipis sehingga
  katalog dewasa tidak itu-itu saja. Paritas website
  0.20.278.

## [0.1.60] - 2027-01-01

### Fixed

- Audit tampilan lagi basis v0.1.59 (dua sudut: katalog/
  detail dan player/chat/pengaturan): detail kembali ke
  layar asal (Cari memulihkan kata+hasil, Riwayat/
  Pengaturan kembali ke sana, nav aktif mengikuti asal),
  nav layar aktif tidak memuat ulang dari nol, query
  pencarian kosong membersihkan hasil + riwayat tampil
  lagi, chip modul feed muncul di cold start, chip async
  tidak merampas fokus D-pad, poster Cari/Riwayat sama
  ukuran katalog.
- Panel episode penonton tidak lagi menampilkan daftar
  judul lama sesudah host pindah judul; banner gabung
  jujur "Dijeda" saat host pause; Back pertama di player
  keluar player (panel chat katalog ditutup sebelum
  player tampil); film tamat penonton menampilkan
  kontrol; ganti subtitle tidak mengunci antrean episode
  berikut; ikon gear tidak basi sesudah kontrol sembunyi;
  hitungan sumber jujur "60 dari N"; Pengaturan HP tidak
  memfokuskan tombol Salin, volume D-pad 5%/tekan.

## [0.1.59] - 2027-01-01

### Fixed

- Jeda dikit saat berganti episode (pemilik
  2027-01-01): episode berikut hasil preload kini
  diantrekan ke playlist ExoPlayer host begitu siap,
  ExoPlayer pre-buffer item berikut selagi episode
  kini jalan dan transisi tamat otomatis tanpa
  setMediaItem + prepare ulang. Keadaan episode,
  subtitle, riwayat, dan sync room menyusul di
  transisi; gerbang tamat asli tetap dijaga (ended
  palsu dibatalkan, tidak loncat episode). Penonton
  tetap mengikuti sync host, resume episode berikut
  tetap jalur lama.
- Poster kartu katalog ketarik kepanjangan dan
  kepotong: tinggi kini persis 2:3 dari lebar nyata
  kartu (margin+padding kartu ikut terhitung), sama
  pola thumbnail lebar 16:9.

## [0.1.58] - 2027-01-01

### Changed

- Logo dan banner TV baru dari gambar pemilik: ikon
  peluncur huruf T merah berlatar hitam (adaptif di
  Android 8+, PNG semua kepadatan untuk STB Android 6)
  dan banner Android TV 960x540 judul Tasirin
  Streaming, menggantikan ikon vektor lama.

## [0.1.57] - 2027-01-01

### Fixed

- Audit seluruh logika tampilan basis v0.1.56 (paritas
  website 0.20.277): panel chat di luar player tidak
  punya tombol Tutup dan menutupi bar bawah HP (kini
  ada Tutup + fokus input, pesan baru tidak merampas
  posisi baca chat); gabung room pertama yang sudah
  memutar tidak lagi diseret masuk player, memilih
  lewat banner Gabung nonton/Chat saja seperti website;
  error detail menghentikan spinner kerangka dan
  menampilkan tombol Coba lagi; ikon layar penuh ikut
  keadaan auto-fullscreen (dulu basi); volume tambahan
  yang diubah D-pad tersimpan (dulu hanya sentuh);
  chip kategori/episode/grup terpilih digeser terlihat;
  klik episode yang sama tidak memuat ulang sumber;
  klik grup panel episode tidak merampas fokus D-pad.
- Riwayat jadi grid poster sama katalog/website (dulu
  daftar tombol teks), klik tetap langsung putar;
  riwayat pencarian bisa dihapus per entri/hapus
  semua/urungkan seperti website; kartu poster 2:3
  mengikuti lebar nyata, judul tetap 2 baris, meta
  1 baris elipsis; katalog kosong punya tombol Coba
  lagi; fokus Pengaturan pulih sesudah gambar ulang.
- Player: judul film bersih tanpa embel "Film"/tag
  [Indonesian]; langkah seek D-pad sekitar 10 detik
  di durasi berapa pun (dulu 72 detik/tekan di film
  2 jam); tombol media remote play/pause/maju/mundur
  bekerja; error/tamat tanpa episode berikut
  menampilkan kontrol; Back menutup lembar membersihkan
  ikon terpilih; input satu baris Enter = gabung/cari/
  kirim; keadaan pressed/disabled tombol terlihat.

## [0.1.56] - 2027-01-01

### Fixed

- Jalur TV server website 0.20.277 diterapkan ke
  aplikasi: Dunia Terbalik S16 E1 terbukti putar di web
  lewat tahap TV-BFF di server (visitor-login identitas
  APK TV, play-info resources ep absolut chunk), tetapi
  aplikasi tidak pernah meneruskan petunjuk ep absolut
  sehingga tahap TV server tidak terpicu dari aplikasi.
  Kini label resource perangkat dihitung episode
  absolutnya (paritas absoluteEpisodeOf website, kode
  normal se*100+ep bukan absolut), diteruskan sebagai
  absEp ke rute sources server, dan jalur TV dicari
  hanya bila belum ada DASH/HLS/sumber server (mp4
  resource perangkat saja terikat IP). Server tetap
  memvalidasi item se/ep persis; gerbang dewasa/token
  tidak dilonggarkan, judul normal tidak berubah.

## [0.1.55] - 2027-01-01

### Fixed

- Dunia Terbalik S16 E1 masih kosong di v0.1.54
  (log pemilik HP+TV sebab persis
  `dub-2-var-0-pi0-rs9-dt8-h58`): kata cari varian
  mempertahankan penanda chunk "S16-S30" sehingga
  subject polos/chunk tidak pernah masuk kandidat
  (var-0), tag season dub hilang di Api.detail/
  mergeDubs, judul varian berpenanda tidak diteruskan
  ke jalur perangkat, dan stream resource/detector
  yang ada (rs9/dt8, play-info pi0) tersaring label
  episode relatif S1E1 saat diminta absolut S16.
  Kini kata cari varian membuang penanda chunk
  selaras website, tag season dipertahankan,
  penanda judul varian diteruskan, label episode
  relatif/absolut chunk diterima dua arah hanya
  untuk dub bertag chunk/wakil berjudul chunk
  (dub polos tidak ditebak), dan daftar episode
  chunk relatif tidak lengkap (subset 1..span)
  tetap di-remap. Gerbang dewasa/token tidak
  dilonggarkan.

## [0.1.54] - 2027-01-01

### Fixed

- Dunia Terbalik S16 E1 masih kosong di v0.1.53
  (screenshot pemilik: judul nyata "S16-S30" 2017,
  sebab `dub-2-var-0`): cap nomor season judul 20
  membuat penanda S30 tidak terbaca sama sekali, wakil
  sendiri selalu dibuang fallback varian walau mencakup
  season tujuan, dan subject chunk rentang bernomor
  relatif tidak di-remap. Kini cap season 99 (selaras
  web), wakil pemilik season dicoba ulang fallback saat
  jalur utama kosong, episode chunk "S16-S30" yang
  daftarnya terbukti relatif 1..15 di-remap relatif
  (daftar absolut/rata ep global tidak disentuh),
  jalur perangkat mencoba subject wakil sendiri bila
  tidak ada di daftar dub plus nomor season internal
  chunk berpenanda sesudah nomor tujuan kosong, dan
  sebab log sumber kosong menambah hitungan stream
  mentah per tahap `pi/rs/dt/h5` (angka saja) supaya
  percobaan berikut membedakan upstream kosong dari
  stream tersaring.

## [0.1.53] - 2027-01-01

### Fixed

- Dunia Terbalik S16 E1 sumber kosong di STB pemilik:
  subject per-season series panjang ("S16"/"S1-S16")
  tahunnya tahun season itu dan dulu ditolak sebagai
  varian beda tahun, jadi subject pemilik season tidak
  pernah masuk gabungan/fallback. Kini varian series
  berpenanda season panjang eksplisit boleh beda tahun
  (remake film/series tanpa penanda dan penanda "S1"
  saja tetap ditolak beda tahun), pemilihan varian
  sadar season tujuan dan fallback sumber kosong
  memakai sampai 12 kandidat (dulu 6), subject pemilik
  season yang sudah tercakup dub dicoba ulang saat
  jalur utama kosong, dan episode varian satu season
  berjudul season tujuan tapi internal se lain
  di-remap season tunggalnya (minta se=16 ke subject
  internal se=1 menjawab play-info kosong). Log sumber
  kosong menambah sebab hitungan `dub-<n>-var-<m>`
  (angka saja, tanpa judul/URL/token).

## [0.1.52] - 2027-01-01

### Added

- Log aplikasi batch ke server (pemilik 2027-01-01):
  semua kejadian start/join/katalog/search/detail/
  sumber/play/error/crash diantre di memori (maks 200)
  dan dikirim batch (20 kejadian / 15 detik) ke
  `POST /api/client-log` ber-token room, payload
  `{app, versi, events:[{t, jenis, status, provider,
  jumlah, se, ep, kualitas, ext, kode, sebab}]}`.
  Whitelist ketat anti-bocor: hanya enum/angka, tanpa
  judul, kata cari, nama, kode room, pesan mentah,
  URL, token, signCookie, kunci, dan host sumber
  (provider hanya inisial MVB/MVW/XVD/NX/PNH/R34/CSM).
  Gagal kirim senyap: thread terpisah timeout pendek,
  401/403 ditahan tunggu token baru, gagal lain diulang
  maks 3 kali lalu batch dibuang, tidak mengganggu
  putar. Crash disimpan kelas/baris/waktu di prefs dan
  dikirim start berikut sesudah gabung room.

## [0.1.51] - 2027-01-01

### Added

- Feed + search langsung provider, sinkron harian beranda
  (pemilik 2027-01-01): beranda Semua/modul feed diambil
  langsung dari etalase upstream tabId=0 di perangkat
  (server fallback), modul feed provider jadi chip
  dinamis, fetch dobel MVW dibuang, cache katalog hanya
  dipulihkan hari sama (Asia/Jakarta) dan umur <30 menit.

## [0.1.50] - 2027-01-01

### Added

- Panel episode samping kanan di player (pemilik
  2027-01-01): D-pad kanan saat kontrol sembunyi atau
  fokus di tepi kanan kontrol (juga ikon episode bar
  atas) memunculkan panel judul + daftar episode grup
  per 50, episode kini terfokus bertanda "Sedang
  diputar"; memilih episode memutarnya langsung jalur
  sumber sama auto-next (Dub Indonesia teratas), host
  menyiarkan ke room, penonton memilih sendiri berhenti
  mengikuti sync. Kiri/Kembali menutup panel dan fokus
  balik ke player; navigasi kanan antar-ikon dan seek
  bar tidak dirampas. Penonton mengambil daftar episode
  dari meta host tanpa menimpa keadaan sync.

## [0.1.49] - 2027-01-01

### Fixed

- Audit lagi basis v0.1.48: mp4 langsung menolak URL
  userinfo/IP privat bentuk oktal/angka tunggal/port
  asing (player tidak menembak localhost perangkat),
  URL media/subtitle/sync server absolut hanya path API
  (traversal ter-encode ditolak), cache detail terpisah
  per id+mode dan divalidasi tahun/dewasa, film room
  dewasa terdeteksi dari provider/judul walau meta host
  tidak menandai, dan stop host tidak mematikan film
  pilihan sendiri penonton.
- Input liar: episode upstream angka raksasa tidak
  crash, caption "Bahasa Arab/Inggris" tidak lagi
  dikira Indonesia, kolom riwayat dibersihkan pemisah
  tab/baris baru, daftar server/perangkat dibatasi
  (item/episode/dub/sumber/caption/anggota/chat),
  token visitor yang dibersihkan tidak hidup lagi dari
  request lama, socket room lama ditutup saat keluar
  selagi dibuat, sumber otomatis kualitas tak diketahui
  tidak mengalahkan kualitas dikenal dalam cap, dan
  resolusi Otomatis mengunci lagi satu track adaptif.

## [0.1.48] - 2026-12-31

### Fixed

- Anime hentai/ecchi upstream upstream lolos ke mode
  biasa tanpa flag dewasa (laporan pemilik 2026-12-31,
  judul polos "Chuhai Lips" genre Ecchi): pencarian
  perangkat, pencarian H5, katalog, riwayat, dan detail
  kini menyaring judul terdeteksi dewasa dari metadata
  judul/genre/tags/kategori/classify/rating umur/
  deskripsi dengan definisi persis server web 0.20.261
  (hentai, ecchi, porn, erotic, uncensored, xxx, 18+,
  R18, genre Adult/JAV/Sex). Mode Dewasa tetap
  menampilkan dan menandainya; anime normal dan
  "Sex Education" lolos. (Tag v0.1.47 tidak rilis:
  audit ktlint merah karena baseline bergeser baris.)

## [0.1.46] - 2026-12-31

### Fixed

- Caption "Bahasa Melayu"/"Bahasa Malaysia" dikenali
  sebagai Indonesia hanya karena kata "bahasa": buruan
  subtitle Indonesia berhenti dan pilihan otomatis bisa
  memutar Melayu. Melayu kini bahasa lain biasa, buruan
  Original Audio tetap jalan sampai Indonesia ketemu.
- Buruan caption menyusul tidak lagi tanpa batas waktu:
  total dibatasi 12 detik dan hasil yang selesai duluan
  dipanen duluan, jadi jaringan lambat tidak menahan
  hasil akhir sumber/putar otomatis riwayat ber
  menit-menit. Jalur resource per dub juga tidak lagi
  terpotong cap percobaan oleh jalur stream dub lain.
- Register subtitle ke proksi room paralel terbatas 4
  (urutan dipertahankan): judul banyak bahasa tidak
  menahan mulai putar selama register berurutan.
- Residu sesi dibersihkan tuntas: cache detail/varian
  (termasuk dewasa) dibuang saat keluar room dan ganti
  Mode Dewasa serta dibatasi ukurannya, efek volume
  tambahan dilepas bersama player, dan frame error
  room sebelum joined tidak meninggalkan keadaan
  "sedang gabung" yang menahan sambung ulang.

## [0.1.45] - 2026-12-31

### Fixed

- Subtitle Indonesia versi Original Audio hilang
  (pemilik 18:06): aplikasi hanya mengambil
  extCaptions play-info/resource, padahal website
  berburu caption menyusul per-stream bila belum ada
  Indonesia. Buruan kini paritas website lintas dub
  (Original dulu, lalu Sub/Dub Indonesia) lewat
  endpoint caption tersamar, berhenti begitu
  Indonesia ketemu. Pilihan otomatis selalu Indonesia
  (termasuk label id-ID/in_ID), bukan bahasa lain
  yang kebetulan pertama; pilihan manual tetap
  dipertahankan.

## [0.1.44] - 2026-12-31

### Removed

- Provider IDLIX dihapus tuntas atas perintah pemilik:
  katalog/pencarian/detail/sumber gabungan kini
  MVB/MVW, host tersamar dan resolver perangkatnya
  dibuang, riwayat lama berprovider itu disaring.

## [0.1.42] - 2026-12-31

### Fixed

- IDLIX tidak keputar/kadang sumber kosong: mp4 IDLIX
  diputar langsung lokal (proksi ditolak CDN 428, log
  Koyeb), gerbang sumber dicoba ulang maks 3x, resolver
  upstream tidak lagi jalan untuk detail IDLIX.
- Klik poster responsif: kerangka detail poster+judul
  tampil seketika, detail+sumber menyusul; cache detail
  5 menit untuk klik ulang.

## [0.1.41] - 2026-12-31

### Added

- Provider IDLIX (IDL) paritas website: katalog gabungan,
  pencarian, detail, dan sumber judul sama ikut IDLIX;
  inisial IDL, label katalog MVB/MVW/IDL. Katalog/detail/
  sumber di-resolve perangkat (IP server ditolak
  Cloudflare, terbukti log Koyeb count 0) tetap digerbang
  token room, sumber/subtitle didaftarkan proksi opaque.


## [0.1.40] - 2026-12-31

### Fixed

- Glitch artifact video lama resolusi TV kotak (pemilik
  13:13, log server STB memutar Tukang Ojek Pengkolan
  DASH 1080): mode Otomatis sebelumnya membebaskan ABR
  naik-turun ladder 4:3, decoder STB konfigurasi ulang
  dan surface scaling berubah tiap switch. Sama website
  yang mengunci satu level: track adaptif kini dikunci
  sejak manifest terbaca ke tertinggi yang muat layar
  (pilihan resolusi tetap persis, mp4 tunggal tidak
  terpengaruh). Artifact kualitas-berubah/frame-drop
  kini dilaporkan ke log server lewat endpoint whitelist
  yang sama website (tanpa URL/token/judul), bukan hanya
  logcat STB yang tidak terbaca.

## [0.1.39] - 2026-12-31

### Fixed

- Pencarian aplikasi disamakan website yang terbukti di
  perangkat pemilik 11:02 (Attack on Titan S1... Dub
  Indonesia teratas): pencarian H5 dari perangkat
  (subject/search perPage 20, header H5 website) kini
  ikut digabung dengan pencarian mobile dan server,
  wakil kartu subject rentang season terlengkap.
  Sebelumnya aplikasi hanya pencarian mobile perangkat
  yang tidak mengembalikan subject series utama.

## [0.1.37] - 2026-12-31

### Fixed

- Pencarian perangkat mode normal kini mengirim header
  family/content mode 1 sama server web dan perPage 20
  (screenshot pemilik 11:00 sesudah v0.1.36: kartu Dub
  Indonesia 6.6 tetap teratas, subject S1-S6 9.1 tidak
  masuk gabungan; jalur sumber tetap tanpa header mode
  karena mode 1 di sana terbukti hanya mp4 resource).
  Hasil pencarian perangkat kini dilaporkan ke log
  server lewat search-log whitelist (status/jumlah/
  penanda rentang season, tanpa kata cari/judul/token)
  supaya jalur perangkat terbukti dari log, bukan
  tebakan. Tes regresi wakil S1-S6 mengalahkan varian
  6.6 walau datang terakhir.

## [0.1.36] - 2026-12-31

### Fixed

- Detail digabung semua varian judul sama satu judul
  (bug pemilik 10:10: detail Attack on Titan Dub
  Indonesia hanya S4 E1, sumber kosong, "bukan ini
  loh"). Bukti probe server live: subject
  "Attack on Titan [Indonesian]" rating 6.6 hanya
  season 4 dan dub-nya "Indonesian sub", sumber semua
  season count 0; series benar menurut aplikasi
  upstream pemilik adalah "Attack on Titan S1-S6"
  2013 rating 9.1 dengan pemilih Indonesian dub dari
  pencarian perangkat/mobile, yang tidak pernah dicari
  karena detail hanya mengambil subject sendiri dan
  varian provider sendiri tidak dikumpulkan. Kartu
  pencarian/katalog kini satu kartu dengan wakil
  subject rentang season terlengkap rating tertinggi
  itu, bukan varian 6.6.
  Detail kini mencari varian provider sendiri + lain
  dengan kata polos + "[indonesian]" lewat server dan
  pencarian perangkat, mencocokkan judul sama + tipe
  series (subject rentang season "S1-S4" ikut, film
  berjudul sama ditolak), mengambil detail tiap varian
  (maks 6), lalu menggabung episode urut S1 dulu tanpa
  dobel penomoran per-season dan dub semua subject
  terkait. Wakil metadata detail subject terlengkap
  mulai S1 (S1-S6 rating 9.1). Tanda Dub Indonesia detail hanya
  bila dub Indonesia nyata ada; subject terbukti
  "Indonesian sub" tampil Sub Indonesia di detail dan
  riwayat, bukan Dub Indonesia. Kartu pencarian tetap
  satu kartu bertanda gabungan sebelum detail
  membuktikan.
- Sumber kosong fallback varian lain dub sama: sumber
  memakai semua dub gabungan (subject per-season kosong
  di season salah, terisi di season benar), jalur server
  mencoba subject dub lain bila wakil kosong, dan
  varian hasil pencarian polos/indonesian yang belum
  tercakup dikumpulkan termasuk dari provider sendiri.
  Urutan Dub Indonesia, Sub Indonesia, Original, bahasa
  lain tetap. Tes regresi
  detailGabunganAttackOnTitanS4SajaJadiS1SampaiS4.

## [0.1.35] - 2026-12-31

### Fixed

- Pencarian pelengkap varian Dub Indonesia: data nyata
  server live membuktikan cari "attack on titan" halaman
  1-3 tidak memuat series utama sama sekali (film
  2015/2023 teratas, screenshot pemilik 09:26 sesudah
  0.1.34), sedangkan kata cari + " [indonesian]"
  mengembalikan "Attack on Titan [Indonesian]" series
  2013 teratas. Pencarian halaman 1 kini menambah
  pelengkap kata cari itu, hasilnya menyatu satu kartu
  bertanda Dub Indonesia dan terangkat teratas. Tes
  regresi data nyata
  pencarianNyataAttackOnTitanVarianIndonesianTeratas.

## [0.1.34] - 2026-12-31

### Fixed

- Relevansi pencarian: hasil gabungan perangkat+server
  kini diurutkan skor judul (persis, persis+season/rentang
  season series utama, awalan, mengandung, sebagian kata;
  series berjudul sama di atas film, rating hanya
  tie-break kecil), bukan urutan mentah upstream. Cari
  "attack on titan" tidak lagi menaruh film 2015/2023 dan
  final di baris atas di atas series utama S1-S4
  (screenshot pemilik 2026-12-31 08:36). Halaman berikut
  ikut diurutkan bersama hasil lama; katalog etalase
  tanpa kata cari tidak berubah. Tes regresi
  pencarianAttackOnTitanSeriesUtamaTeratas.
- Varian "Attack on Titan [Indonesian]" menyatu satu
  kartu judul sama (bukan kartu terpisah, keputusan
  pemilik 08:43): kartu bertanda jelas Dub Indonesia di
  pencarian/katalog/riwayat/detail dan diangkat
  urutannya, pencarian perangkat upstream pelengkap
  menemukan varian itu, dan detail mengumpulkan semua
  varian judul sama termasuk subject [Indonesian]
  provider lain dengan sumber Dub Indonesia teratas.

### Added

- Kategori waralaba Marvel, DC, Harry Potter,
  Fast & Furious, Star Wars, dan The Lord of the Rings:
  chip kategori di katalog, film tampil sesuai urutan
  cerita/kronologi (mis. Captain America: The First
  Avenger sebelum Iron Man, Tokyo Drift sesudah Fast 6),
  klik kartu masuk detail judul sama dengan tanda Dub
  Indonesia tetap, judul yang tidak ditemukan dilewati
  bukan kartu mati. Tes regresi
  waralabaUrutanCeritaDanKartuMenyatu.

## [0.1.33] - 2026-12-31

### Fixed

- Attack on Titan Dub Indonesia tidak tampil: detail
  server episode kosong (log Koyeb 07:34 WIB count 0)
  membuat aplikasi meminta sumber se0/ep0 count 0.
  Detail kini dilengkapi detail perangkat (dubs +
  season-info, paritas fallback browser website) bila
  episode/dub kosong atau detail server gagal, dan id
  kartu dikirim ke detail server. Tes regresi
  detailKosongDilengkapiPerangkatDubIndonesia.

## [0.1.32] - 2026-12-31

### Fixed

- Sumber kosong semua judul sesudah 0.1.31: GAID dan
  x-client-build acak per instalasi ditolak upstream
  jalur perangkat (log Koyeb 07:01 WIB sumber server
  count 0, register-source tidak ada). Identitas klien
  yang terbukti diterima upstream dikembalikan,
  tersamar di S.kt bukan polos di APK. Gerbang token
  room dan pengerasan lain 0.1.31 tetap.

## [0.1.31] - 2026-12-31

### Changed

- Pengerasan tindak audit Alive v0.1.30: GAID dan
  x-client-build acak per instalasi (format sama, dibuat
  sekali, tersimpan lokal), tidak lagi nilai tertanam yang
  sama untuk semua instalasi. String profil perangkat
  tersamar lewat S; nilai profil yang terbukti diterima
  upstream tidak diubah.
- Host/endpoint upstream dan kunci tanda tangan dipecah dua
  potong tersamar, didekode sesaat per request/tanda tangan
  dan array kunci dihapus sesudah pakai; tidak disimpan
  terdekode seumur proses. Batas jujur: kunci aplikasi
  pihak ketiga wajib di perangkat (API mobile menolak IP
  datacenter), penyamaran menaikkan biaya bongkar, bukan
  penyembunyian mutlak.

### Fixed

- Katalog/detail/search/sumber/sections/client-token ke
  server sendiri wajib token room: token kosong menunggu
  token terbit lalu gagal sebagai gerbang room, request
  tidak pernah terkirim tanpa token. Jalur upstream
  langsung dari perangkat tetap (wajib IP pengguna).
- Token visitor hanya di memori: tidak persisten di disk,
  tidak masuk log, dibersihkan saat keluar room, ganti
  Mode Dewasa, dan aplikasi ditutup.
- Certificate pinning sengaja tidak dipasang (bukti rantai
  sertifikat dan alasan di AGENTS.md): TLS + verifikasi
  hostname bawaan tetap; pin leaf/intermediate host
  wildcard Cloudflare/Koyeb yang berotasi cepat berisiko
  memutus STB sampai APK baru dipasang manual.

## [0.1.30] - 2026-12-30

### Changed

- Protokol room baru sisi aplikasi (audit Alive): token room
  diambil lewat HTTP sebelum WebSocket dibuka dan dikirim
  sebagai header handshake; tiap reconnect mengambil token
  baru. Mode Dewasa memakai header khusus bernilai 1, tanpa
  query dan tanpa cookie lagi di aplikasi.

### Fixed

- Pendaftaran sumber selalu membawa token room dan menunggu
  token terbit, tidak pernah terkirim tanpa token (token
  tertangkap eksplisit, balapan rejoin/keluar tidak
  mengosongkan header). Header Mode Dewasa ikut handshake
  WebSocket. Token
  poster hanya diterima dari respons sukses berbentuk token
  wajar; respons error tidak menimpa/mengosongkannya.
- Nama provider di path hanya id dikenal dan ter-encode satu
  segmen. URL sumber/subtitle dari server hanya diterima
  bila proksi https server sendiri; host asing, http, dan
  skema lain ditolak (mp4 langsung tetap aturan terbukti).
- Chat dibatasi 500 karakter dengan jeda kirim klien; data
  tambahan sync tidak bisa menimpa kunci inti frame.
- Endpoint API dan header token ikut tersamar berlapis
  seed acak per string (sebelumnya hanya alamat server);
  hash commit tidak lagi tertanam di APK rilis. Batas
  jujur: penyamaran XOR menaikkan biaya bongkar, penyerang
  mahir tetap bisa mengekstrak nilai saat runtime.

## [0.1.29] - 2026-12-30

### Fixed

- Kerapian player (screenshot pemilik 17:57): bar
  progress tidak lagi kebesaran — track tipis 3dp di
  tengah area sentuh 28dp (sebelumnya drawable
  meregang setinggi view), thumb 12dp (fokus 14dp),
  jarak aman tepi. Panel menu gear lebar tetap
  membulat, tombol selebar panel rata kiri. Ikon atas
  terpilih tidak merah penuh, tombol tengah
  proporsional, bar atas/bawah dan waktu ringkas.
  Fokus D-pad tetap merah berbingkai putih jelas.
  Ikon gear digambar ulang roda gigi berlubang
  tengah (sebelumnya mirip matahari); ikon lain
  diaudit seragam stroke 1,8 satu gaya.

## [0.1.28] - 2026-12-30

### Added

- Pemilihan resolusi di menu gear player (pemilik 17:14):
  Otomatis + resolusi yang benar-benar tersedia (track
  DASH/HLS + sumber dub yang sama), label sederhana,
  pilihan tersimpan, fokus D-pad/sentuh. Track adaptif
  dikunci di tempat tanpa restart posisi; mp4/sumber
  tunggal pindah sumber dub sama di posisi yang sama
  tanpa menyiarkan sync ke room. Sumber otomatis
  (riwayat/preload/episode berikut/direct-play)
  menghormati pilihan tersimpan.

### Fixed

- Audit player/resolusi: track selector sebelumnya lokal
  di buildPlayer sehingga batas ABR tidak bisa diubah
  saat film jalan dan representasi DASH/HLS bebas
  naik-turun (kedipan artifact saat berganti). Selector
  kini field, pilihan resolusi mengunci track/membatasi
  ABR, dan dikunci lagi di manifest episode berikut
  hanya bila track aktif belum sesuai.

## [0.1.27] - 2026-12-30

### Changed

- Muat sumber bertahap (pemilik 15:52): sumber detail
  tampil satu-satu begitu tiap jalur resolve selesai
  (perangkat per dub/tahap Dub/Sub Indonesia dulu, server,
  lalu provider lain per provider), bukan spinner besar
  lama lalu semua muncul sekaligus. Urutan akhir tetap
  Dub Indonesia -> Sub Indonesia -> Original -> bahasa
  lain, tombol dipakai ulang per sumber sehingga pilihan/
  fokus D-pad tidak bergeser saat sumber baru masuk, dan
  indikator "Memuat sumber lain…" kecil di bawah daftar.
- Kontrol player gambar sendiri ala YouTube (pemilik
  15:54): kontrol bawaan ExoPlayer tidak dipakai lagi.
  Ikon garis satu gaya gambar sendiri, pil atas ringkas
  satu baris (kembali, judul, CC, Chat, Detail, gear),
  tengah mundur 10 detik/play-pause/maju 10 detik, bawah
  seek bar merah rapi + waktu posisi/durasi + layar penuh,
  fokus D-pad merah berbingkai putih jelas, auto-hide
  4 detik saat memutar (pause/lembar terbuka tetap tampil),
  ketuk video tampil/sembunyi, dan tekanan D-pad pertama
  tetap hanya memunculkan kontrol + fokus play/pause.

## [0.1.26] - 2026-12-30

### Added

- Volume tambahan 100-200 persen di Pengaturan
  (pemilik 15:03): slider tersimpan, gain
  LoudnessEnhancer dibatasi +600 mB anti clipping.

### Fixed

- Sekelebat kontrol/buffering ganti episode (15:09):
  kontrol dimatikan total selama transisi, spinner
  tidak tampil, preload warm lebih dalam (manifest
  2 MB, range 4 MB), frame terakhir ditahan.

## [0.1.25] - 2026-12-30

### Changed

- Pengerasan closed-source APK (pemilik 2026-12-30
  14:36): R8 full mode minify+obfuscate+shrink
  resources aktif (sebelumnya minify mati), kamus
  obfuscation, log produksi dibuang R8, string
  endpoint/provider/kunci tanda tangan tersimpan
  terenkripsi XOR dan didekode saat runtime supaya
  tidak terbaca polos saat APK dibongkar. Batas
  jujur: nilai yang dipakai perangkat tetap bisa
  diekstrak penyerang mahir; ini menaikkan biaya
  bongkar, bukan jaminan mutlak.

## [0.1.24] - 2026-12-30

### Changed

- Perpindahan episode lebih smooth (pemilik 2026-12-30
  13:43): preload episode berikut lebih awal (sisa
  <=300 detik atau 75% durasi, warm buffer awal 1 MB,
  buffer mulai putar 1 detik/pulih rebuffer 2 detik),
  transisi reuse player+view yang sama dengan frame
  terakhir dipertahankan, tanpa layar hitam, tanpa
  toast memuat, dan kontrol player tidak muncul sendiri
  saat episode berganti (hanya D-pad/sentuh pengguna);
  judul episode diganti di tempat terasa satu video.
  Penonton mengikuti sync host dengan transisi sama.
  Indikator teks "Episode berikut siap" dihapus:
  preload senyap tanpa pemberitahuan apa pun.
- Bug loncat episode sebelum tamat (pemilik 13:53):
  STATE_ENDED palsu tengah episode (durasi manifest/mp4
  salah, seek sync melewati durasi sumber penonton)
  tidak lagi memicu episode berikut. Auto-next hanya
  bila posisi benar-benar mepet durasi (sisa <=2 detik)
  di semua jalur (ended, kembali dari latar, preload
  selesai); ended palsu dicatat log ended-rejected dan
  kontrol ditampilkan untuk seek/putar lagi. Seek sync
  dibatasi durasi sumber sendiri.
- CI repo private: unggah SARIF ke code scanning
  dimatikan (annotation error "Code scanning is not
  enabled"); CodeQL tetap gerbang lewat SARIF lokal
  (job gagal bila ada temuan) dan SARIF CodeQL/OSV
  disimpan sebagai artefak. Notice Gradle 8.13 out of
  date dinilai informasional: toolchain tidak dirombak
  tanpa bukti kompatibilitas AGP/Kotlin.
- Artifact/kedipan saat menonton ditelusuri dari log
  Koyeb (DASH 480/1080 tanpa stream-error segmen; error
  428 hanya jalur mp4 lama) dan kode (ABR tanpa penahan
  resolusi, decoder HEVC, seek sync >2,5 detik, warm
  preload): sebab belum terbukti, jadi log player
  terstruktur ditambah di logcat tag TasirinPlayer
  (codec/resolusi/bitrate berubah, decoder, dropped
  frames, buffering, sebab seek) tanpa URL/token/judul.
  Buffer minimum dikembalikan ke bawaan Media3 50 detik
  agar buffer depan tidak mengecil.

## [0.1.23] - 2026-12-30

### Changed

- Klik item Riwayat langsung putar (saran pemilik
  2026-12-30), bukan ke detail memilih sumber manual:
  lanjut episode terakhir riwayat + posisi resume
  tersimpan, sumber otomatis urutan Dub Indonesia, Sub
  Indonesia, Original, bahasa lain (provider lain
  dikumpulkan bila sumber sendiri kosong/belum Dub
  Indonesia). Sumber gagal register/player otomatis
  dicoba sumber berikutnya (maks 4 URL berbeda), habis
  jatah jatuh ke detail pilihan manual cadangan; detail
  gagal tetap di Riwayat dengan status coba lagi, tidak
  layar kosong. Sync host tetap lewat jalur putar biasa.

## [0.1.22] - 2026-12-30

### Fixed

- Crash dialog "Tasirin Streaming telah berhenti" di STB
  sesudah keluar aplikasi: onDestroy mematikan executor
  dengan shutdownNow sementara tugas async (katalog,
  sumber, preload episode berikut) masih submit sub-tugas
  dan callback UI/WebSocket tiba sesudah activity
  dihancurkan. Sekarang activity ditandai destroyed paling
  dulu, semua callback main dibuang, dialog aktif ditutup,
  submit/execute sesudah shutdown ditolak aman, exception
  async tak tertangkap tidak membunuh proses, dan executor
  shutdown tanpa interupsi fetch berjalan.

## [0.1.21] - 2026-12-30

### Changed

- Keystore sideload permanen dari GitHub Actions Secrets
  menggantikan cache Actions yang terbukti tidak persisten
  (sertifikat berubah tiap rilis, update menimpa ditolak).
  Mulai rilis ini sertifikat stabil selamanya; dari
  v0.1.20 perlu uninstall sekali terakhir karena
  sertifikat berubah untuk terakhir kalinya. Sidik
  sertifikat SHA-256 awalan ED:F1:96:D5 akhiran 45:12:A7.

## [0.1.20] - 2026-12-30

### Changed

- Episode berikut dimuat di latar belakang selagi episode
  sekarang diputar (preload mulai sisa <=120 detik atau
  80% durasi, sama website): sumber di-resolve jalur sama
  putar biasa (perangkat upstream + server, urutan Dub
  Indonesia, Sub Indonesia, Original, bahasa lain),
  didaftarkan ke proksi token room, dan manifest/range
  awal dihangatkan terbatas. Tanpa player kedua supaya
  decoder STB Android 6 tidak direbut dari film berjalan.
  Episode tamat host langsung pindah tanpa konfirmasi/
  hitung mundur 10 detik; indikator kecil "Episode
  berikut siap" tidak mengganggu fokus D-pad. Penonton
  preload mengikuti meta host dan pindah mengikuti sync
  host, tidak mendahului. Preload dilewati/dibatalkan
  pada koneksi metered, hemat data latar, atau hemat
  baterai, dan dibatalkan saat pindah judul/episode,
  keluar player/room, atau stop. Preload gagal jatuh
  resolve biasa sekali dengan toast, tidak berputar loop.

## [0.1.19] - 2026-12-30

### Fixed

- Peringatan koneksi terputus dikurangi: reconnect singkat
  pulih diam-diam tanpa toast putus/pulih berulang;
  peringatan hanya tampil sekali bila putus >=12 detik
  atau >=3 percobaan gagal, dan toast "tersambung lagi"
  hanya bila peringatan itu sempat tampil.

- WebSocket room memakai ping protokol 20 detik: koneksi
  half-open sesudah jaringan pindah/router membuang sesi
  diam terdeteksi dan menyambung ulang lebih cepat, tidak
  menunggu watchdog 70 detik.

- Posisi lanjut (resume) dibatasi 60 judul/episode
  terbaru: kunci per episode dulu menumpuk selamanya di
  penyimpanan lokal yang dimuat utuh tiap aplikasi mulai.

- Format stream alias "dash"/"hls" dari server/provider
  kini dikenali sebagai DASH/HLS (dulu URL proksi opaque
  tanpa MIME manifest ditebak progressive dan gagal), mkv
  diberi MIME matroska, subtitle TTML/DFXP/WebVTT tidak
  lagi ditebak SubRip. Representasi adaptif DASH/HLS
  dibatasi resolusi layar (layar 1080p/720p tidak men-decode
  4K percuma) dan player kini memegang fokus audio (suara
  tidak bertumpuk telepon/aplikasi lain, cabut headset
  menjeda).

- Poster/thumbnail di-decode mengikuti lebar kartu nyata
  (2x), bukan tetap 320x480dp yang di TV/HP density tinggi
  jadi bitmap 640x960/880x1320 untuk kartu ±100dp: memori
  dan jank scroll katalog di STB/HP kentang berkurang,
  tampilan tidak berubah.

- Kompatibilitas codec: perangkat tanpa decoder HEVC
  perangkat keras (STB/HP lama, HEVC perangkat lunak saja)
  kini mendahulukan sumber H.264/mp4 dalam dub yang sama,
  bukan HEVC resolusi tertinggi yang gagal/patah. Error
  decoder di tengah film melompat langsung ke sumber
  non-HEVC dub sama (bukan sumber berikut yang bisa HEVC
  lagi) dan lanjut persis posisi + keadaan putar saat gagal,
  bukan resume basi/selalu memutar. Penonton yang decodernya
  gagal di stream DASH host me-resolve mp4 sendiri dari meta
  dan memutar langsung lokal, sync tetap id proksi host.

- mp4 tanpa varian terbukti (DASH/HLS/server) diputar
  langsung dari perangkat yang me-resolve: mp4 resource
  upstream terikat IP peminta dan proksi server ditolak
  CDN 428 (log pemilik Tukang Ojek Pengkolan S1 E17,
  hanya 2 mp4). Register-source tetap jalan dan sync
  tetap id proksi + meta; URL langsung hanya lokal,
  tidak disiarkan ke penonton. Penonton yang proksinya
  gagal me-resolve mp4 sendiri dari meta lalu langsung
  lokal, posisi mengikuti host.

- Sumber putar paritas website: detector subject-api/get,
  play-info retry h264, dan H5 cadangan bila tanpa DASH
  dikumpulkan dari perangkat; header mode normal tidak
  lagi dikirim (website tidak mengirimnya). Judul yang
  dulu hanya 2 mp4 resource ditolak CDN 428 kini dapat
  varian lengkap seperti website. mp4 perangkat
  disembunyikan bila dub+resolusi sama punya DASH/HLS.

### Added

- Banner "Sedang diputar: <judul>" di katalog saat room
  sedang memutar, dua pilihan jelas: "Gabung nonton" masuk
  lagi ke film host di posisi sync, "Chat saja" membuka
  chat tanpa masuk player (katalog + banner tetap).
  Penonton yang keluar player ke katalog (atau gabung room
  yang sudah memutar) tidak diseret otomatis oleh
  anchor/film baru host. Banner hilang saat host stop,
  tidak tampil untuk host sendiri, dan judul dewasa tidak
  bocor saat Mode Dewasa mati.

### Changed

- Dependabot: AppCompat 1.6.1 ke 1.7.1 diterapkan
  proaktif (saudara cap >=1.8; minCompileSdk 33,
  aman compileSdk 34/minSdk 23).

- Dependabot: AGP 8.5.2 ke 8.13.2 diterapkan
  beserta Gradle CI 8.9 ke 8.13 (syarat minimum
  AGP 8.13); compileSdk/minSdk tidak berubah.

- Dependabot: RecyclerView 1.4.0 ditolak (menuntut
  compileSdk >=35 di checkDebugAarMetadata, repo 34
  demi STB Android 6) dan dibatasi di Dependabot
  supaya tidak dibuka ulang.
- Dependabot: Kotlin Android 1.9.24 ke 1.9.25 dan
  ktlint Gradle plugin 12.1.2 ke 12.3.0 diterapkan;
  AGP 9.5.3 ditolak (menuntut Gradle >=9.6, repo 8.9)
  dan dibatasi di Dependabot supaya tidak dibuka ulang.
- Dependabot: OkHttp 4.12.0 ke 4.12.1 dan Guava
  33.7.2-android ke 33.8.0-android diterapkan; ktlint
  Gradle plugin 15 ditolak (menuntut Kotlin >=1.9.25 dan
  ktlint 2.x, repo Kotlin 1.9.24/ktlint 1.3.1) dan
  dibatasi di Dependabot supaya tidak dibuka ulang.

## [0.1.15] - 2026-12-30

### Fixed

- Kode room dinormalisasi persis server/website (huruf
  besar, maks 12, hanya A-Z0-9-); dulu aplikasi
  mempertahankan ketikan apa adanya termasuk '_' sehingga
  kode tampil bisa beda dari room server sebenarnya dan
  dua perangkat merasa sekode tapi sendirian. Kode tampil
  kini diadopsi dari pesan joined server, daftar anggota
  header + Pengaturan diperbarui live saat join/leave/
  reconnect.

## [0.1.14] - 2026-12-30

### Added

- Dua mode tampilan: mode HP bar bawah, mode TV navigasi
  Beranda/Cari/Chat/Riwayat/Anda jadi rel samping kiri
  ikon+label fokus D-pad merah (bar bawah tidak bisa
  dijangkau remote STB). Deteksi leanback otomatis +
  pilihan manual Otomatis/HP/TV di Pengaturan tersimpan.
  Player fullscreen tetap tanpa rel.
- Grid poster mode TV mengikuti lebar layar (TV 1080p
  8 per baris, bukan 4), thumbnail dewasa 2-3 per baris;
  mode HP tetap 4 poster dan thumbnail selebar layar.

### Fixed

- Kontrol player fullscreen yang sudah tersembunyi bisa
  dimunculkan lagi pakai D-pad: tekanan pertama hanya
  memunculkan kontrol + fokus play/pause, tidak seek/pause
  tak sengaja; tekanan berikut bekerja normal.

### Changed

- Kover 0.7.6 ke 0.9.11 dengan DSL baru `kover { reports }`
  (DSL lama `koverReport` dihapus upstream); gerbang
  coverage minimum 9 tetap.
- Dependabot mengabaikan OkHttp >=5 (menuntut compileSdk 37)
  dan Kotlin Android >=2 (menuntut Gradle >=8.14/AGP baru)
  demi STB Android 6, compileSdk 34, Gradle 8.9.

## [0.1.13] - 2026-12-30

### Fixed

- Kategori Hentai tidak lagi meloloskan live-action
  "Manga Romance": manga saja tidak cukup, wajib
  hentai/anime/ecchi/animated.
- Kategori kata-cari dewasa diisi pencarian sinonim
  dua halaman upstream per halaman katalog lalu
  dedupe+saring, tidak lagi hanya segelintir judul.
- Pencarian dewasa upstream dari perangkat yang gagal
  memakai cadangan katalog Midnight disaring ketat,
  bukan label "sebagian sumber gagal" permanen.

## [0.1.12] - 2026-12-30

### Fixed

- Kategori kata-cari dewasa (Hentai/Adult/Erotic/JAV/
  Ecchi/Porn/Uncensored/Sex/Anime Hentai) wajib relevan:
  hasil provider dewasa disaring judul/genre mengandung
  kata kategori atau sinonimnya; hasil generik dibuang
  dan tidak ditampilkan sebagai pengganti bila saring
  mengosongkan provider. Pencarian dewasa sama.
- Sebagian sumber gagal tidak lagi tombol merah besar:
  catatan kecil sebaris status + Coba lagi kecil;
  tombol besar hanya gagal total.

## [0.1.11] - 2026-12-30

### Changed

- Urutan prioritas sumber (pemilik 2026-12-30): Dub
  Indonesia, Sub Indonesia, Original, baru dub/sub bahasa
  lain (dulu Original Audio terakhir). Autoplay memilih
  teratas urutan itu; label tetap dub + resolusi.

## [0.1.10] - 2026-12-30

### Fixed

- Audit loop putaran 10 (workflow/tools/baseline/rilis):
  job rilis tag kini menunggu build DAN audit hijau (dulu
  audit merah tetap bisa rilis); job audit menjalankan unit
  test sebelum Kover (laporan coverage dulu selalu 0% karena
  tes hanya jalan di job build) + gerbang `koverVerify`;
  semua job ber-timeout; baseline lint menyusut 35→29
  (warna tak terpakai dibuang, label dari `@string/app_name`,
  `dataExtractionRules` tanpa backup/transfer, thumbnail
  AppCompat); Dependabot mingguan gradle+actions sebagai PR
  (tanpa auto-merge, PR tidak menerima kunci stabil).
- Audit loop putaran 9 (performa/STB + sisa Rendah):
  `mergeCatalog` kini indeks hash O(n) dengan semantik dedupe
  sama (dulu O(n²) + regex judul dikompilasi ulang per
  perbandingan, katalog panjang jank di STB); regex
  judul/teknis/dewasa diangkat jadi konstanta; `catalogQuery`
  mati dihapus tuntas; kata cari dibatasi 100 karakter satu
  baris (tidak memecah riwayat pencarian); kode room dipakai
  apa adanya persis undangan web (dulu di-uppercase); render
  chat hanya saat panel terlihat (dulu bangun ulang 80 baris
  per pesan walau tertutup); simpan resume di-throttle
  (tidak menulis prefs tiap anchor 5 detik); ekstensi
  subtitle asal dipertahankan sesudah register opaque;
  decode poster Glide dibatasi ukuran kartu; API server +
  upstream ber-callTimeout dan body maks 4 MB (player/
  WebSocket dikecualikan); bytecode turun ke Java 1.8
  (target 17 belum terbukti di ART Android 6 STB).
- Audit loop putaran 8 (verifikasi sudut berbeda + saudara):
  error 401 detail/direct-play/sumber yang tiba sesudah pindah
  layar/keluar room tidak lagi memasang pending rejoin di
  layar/room baru (penjaga instance+generasi asal, bukan
  instance saat error tiba); toast error lama berpenjaga
  generasi; header token player dibaca dinamis per request
  (token berotasi sesudah rejoin tidak membuat segmen 401);
  token poster + offset jam room lama dibersihkan saat
  keluar/gabung ulang; keluar room membersihkan sisa kategori/
  cache/pilihan subtitle; tinggi modal subtitle dibatasi layar
  (dulu `minOf(WRAP_CONTENT, batas)` selalu WRAP sehingga
  caption banyak meluber); teks chat server dibatasi
  nama 32 + isi 500 sebelum render/danmaku; posisi sync host
  di-clamp 0..86400 detik; riwayat dicatat hanya sesudah
  sumber siap diputar, bukan saat klik yang gagal.

- Audit loop putaran 1 (player/room): penonton yang keluar
  player manual tidak lagi diseret balik anchor host tiap
  5 detik (film baru host tetap diikuti); rantai sambung ulang
  berlanjut dengan backoff sesudah percobaan gagal sebelum
  joined; host pindah aplikasi tidak lagi mem-pause seluruh
  room lewat anchor latar dan menyelaraskan penonton saat
  kembali; host reconnect tidak memundurkan film ke posisi
  basi server; putar async berpenjaga generasi (sumber lama
  tidak menimpa pilihan baru / menghidupkan film sesudah
  Back); pesan WebSocket lama tidak menghidupkan sesi sesudah
  keluar/ganti room; buffering host tidak menyiarkan pause
  (playWhenReady); drift sync memakai offset jam server dari
  pong, bukan jam dinding perangkat; chat gagal kirim tidak
  hilang diam-diam; auto-next batal saat play/seek ulang dan
  saat ke latar; listener player lama tidak menghijack film
  baru; fullscreen dipasang lagi saat kembali ke player.

- Audit loop putaran 2 (katalog/detail): race klik dewasa ->
  matikan mode tidak lagi membuka/memutar konten dewasa;
  flag dewasa detail dipulihkan sesudah proses dibunuh dan
  tidak hilang dari riwayat; subtitle mentah perangkat
  didaftarkan ke proksi opaque sebelum diputar/disiarkan;
  dedupe katalog mempertahankan judul non-Latin, membedakan
  film/series dan poster/thumbnail dewasa, tahun kosong
  tidak menggandakan kartu; episode dinormalisasi urut dan
  tanpa duplikat.

- Error katalog/pencarian tidak lagi ditelan jadi "kosong":
  401 memicu sambung ulang + ulang otomatis, error lain
  menampilkan pesan jaringan + tombol Coba lagi; halaman
  berikut yang gagal bukan "sudah semua" dan bisa dicoba
  lagi; auto-muat mengecek ulang sesudah muat selesai
  (hasil satu layar tidak macet); kembali dari detail/
  pencarian memulihkan katalog + halaman + posisi scroll;
  pending sesudah rejoin tidak memakai layar lama; 401
  sumber detail menyambung ulang lalu mengulang.

- Semua dub dikumpulkan paralel (dulu potong 12 + berhenti
  60, Original Audio bisa hilang) dan sumber server selalu
  digabung; fallback error melompat ke URL berbeda, bukan
  manifest DASH sama per resolusi; sumber provider lain
  hanya judul+tipe sama dan provider dewasa hanya judul
  dewasa; subtitle berkode id diprioritaskan, label dobel
  bernomor, menu subtitle tidak crash; poster holder daur
  ulang dibersihkan; chip section dewasa ber-prefix provider
  tidak bertabrakan; label kategori normal jujur MVB.

- Rilis APK kini varian release non-debuggable bertanda
  tangan kunci sideload stabil dari cache CI (dulu APK debug
  kunci runner berubah tiap rilis, terbukti sertifikat
  v0.1.8 != v0.1.9, update menimpa ditolak Android).
  Catatan: dari v0.1.9 ke versi ini perlu uninstall sekali
  karena tanda tangan berubah; sesudahnya update menimpa
  stabil. Izin workflow minimal (tulis hanya job rilis tag)
  dan tag wajib sama dengan versionName.

- Riwayat menyimpan episode terakhir (lanjut series tidak
  mulai E1), tombol hapus riwayat terjangkau walau isinya
  hanya dewasa dan ikut menghapus pencarian/resume/detail;
  resume melewati durasi versi mulai dari awal; fokus D-pad
  terlihat di baris Mode Dewasa/logo dan tidak dirampas fase
  sumber/katalog; modal subtitle bisa digeser + fokus awal;
  kode room divalidasi dan undangan di-encode; keluar room
  mematikan Mode Dewasa; layar menyala hanya saat player;
  danmaku tidak terbang saat pause dan tidak menumpuk lane;
  tombol Layar penuh/Keluar penuh di kontrol player; chat
  emoji di batas 500 tidak terbelah.

- Modal konfirmasi di TV dibatasi lebarnya (dulu hampir
  selebar layar 16:9, tombol bertumpuk raksasa).

- Keluar room membersihkan residu room lama (anggota,
  cache katalog termasuk dewasa, detail/sumber/subtitle
  film lama) dan panel chat lama tidak melayang di atas
  layar gabung room berikut.

- Dependensi guava transitif dipaksa ke 33.7.2-android
  (temuan OSV-Scanner GHSA-xxph-c9ww-hj94, High).

- Tools audit Kotlin di CI: detekt 1.23.7, ktlint 1.3.1,
  Android Lint, dan Kover coverage (job audit, laporan
  artifact; temuan lama masuk baseline).

- Semua action CI naik ke rilis Node 24 (checkout v7,
  setup-java v6, setup-gradle v6, cache v6,
  upload-artifact v7, download-artifact v8, codeql-action
  v4, gitleaks-action v3); annotation deprecation Node 20
  hilang.

- Tools audit keamanan CI: CodeQL (java-kotlin), gitleaks
  (allowlist hanya kunci publik upstream), dan OSV-Scanner
  atas gradle.lockfile yang dibuat di CI.

- Audit loop putaran 7 (room/layar): layar Riwayat,
  Pengaturan, dan Gabung kini instance layar baru seperti
  katalog/pencarian/detail/player — hasil async lama tidak
  membuka detail di atas Pengaturan atau menimpa layar itu.

- Fokus awal D-pad menu subtitle tepat di pilihan aktif
  (dulu geser satu: subtitle pertama memfokuskan Mati).

- Episode berikut otomatis dilanjutkan hitung mundurnya
  saat host kembali dari aplikasi lain sesudah film
  selesai (dulu dibatalkan ke latar dan room macet),
  kecuali host memang menekan Batal.

- Resume basi dihapus saat posisi kembali ke awal atau
  mepet akhir film (seek ke akhir lalu Back tidak lagi
  melompat ke resume tengah lama saat putar ulang).

- Audit loop putaran 6 (player): anchor host 5 detik kini
  menyiarkan niat putar (playWhenReady), bukan isPlaying —
  host yang buffering tidak lagi mem-pause seluruh penonton
  lewat anchor.

- Pagination Mode Dewasa menggabung halaman dari daftar
  mentah (bukan urutan tampil yang sudah diacak thumbnail
  lebar) dan fokus D-pad dipulihkan sesudah daftar
  diperbarui, tidak loncat ke atas tiap halaman berikut.

- Katalog/pencarian dewasa upstream dari perangkat yang
  gagal total (jaringan/wilayah/token) kini error + tombol
  Coba lagi, bukan "tidak ada hasil" yang menghentikan
  pagination diam-diam.

- Audit loop putaran 5 (katalog/detail): hasil async layar
  lama tidak lagi menimpa layar baru — detail yang selesai
  sesudah pengguna pindah ke pencarian tidak membuka di
  atasnya, status sumber/katalog/pencarian lama tidak
  menimpa status layar kini, dan putar yang selesai sesudah
  Back tidak menghidupkan player (penjaga instance layar +
  generasi di semua jalur muat).

- Audit loop putaran 4 (verifikasi sudut berbeda): kunci
  tanda tangan stabil tidak pernah masuk run pull_request;
  clamp resume hanya sekali di awal (seek ke akhir film
  tidak memutar ulang); followingRoom tidak bocor antar-room
  dan dijaga di rejoin; film host membatalkan async lokal;
  pending rejoin dijaga instance layar; sync host saat
  reconnect diantrekan; join berdeadline + heartbeat ping
  semua layar + watchdog half-open; seek buffering tidak
  mem-pause penonton; anchor tidak seek penonton buffering.
- Audit loop putaran 4 (lanjutan): skema URL huruf besar/
  http/protocol-relative tidak lagi melewati proksi poster/
  subtitle, skema asing dibuang, dan header token room/
  poster/cookie dewasa hanya dikirim ke server sendiri
  (player + poster), tidak ke CDN asing.
- Subtitle WebVTT lewat URL opaque proksi tidak lagi ditebak
  SubRip (ekstensi asal dibawa + disiarkan ke room); pilihan
  subtitle Mati/bahasa dipertahankan di fallback error,
  auto-next, dan anchor host; menu subtitle tidak menerapkan
  pilihan ke film yang sudah berganti dan modal layar lama
  ditutup saat pindah layar.
- Race kategori dewasa section-vs-pencarian dihilangkan
  (fetch snapshot section/mode/query; kategori kata kunci
  deterministik section-lalu-pencarian tanpa peduli timing
  daftar section); pagination sebagian provider gagal
  ditandai "sebagian sumber gagal" + tombol coba lagi
  halaman yang sama di katalog/pencarian; label status
  load-more/restore/rejoin jujur per kategori/mode; chip
  async tidak merampas fokus D-pad dan dijaga instance layar.
- Dedupe katalog dewasa per identitas provider+detailPath
  (judul generik sama tidak runtuh), cocok lintas-provider
  judul generik dewasa ditolak; dub diambil maks 60 selaras
  sumber tampil (dulu potong 24) dengan Original Audio selalu
  dipertahankan; sumber kosong ada tombol Coba lagi;
  register-source/auto-next kena 401 menyambung ulang lalu
  mengulang, bukan jalan buntu/diam.
- Privasi: tombol Hapus riwayat terjangkau walau riwayat
  kosong tapi residu pencarian/resume/detail/kategori
  dewasa ada, dan menghapus SEMUA kunci detail (judul/
  poster/path/provider); keluar room + matikan Mode Dewasa
  ikut membersihkan residu detail dewasa. Fokus D-pad judul
  header terlihat, riwayat/katalog restore berfokus awal di
  TV; callback room antre sesudah keluar manual tidak
  menghidupkan sesi.
- Error detail/direct-play tidak meninggalkan status macet
  "Memuat…/Menyiapkan…" sesudah toast error.

## [0.1.9] - 2026-12-29

### Changed

- Top bar dan chip kategori dikecilkan ala website mobile
  (perintah pemilik sesudah screenshot Mode Dewasa bekerja):
  logo 26dp, judul 17sp, ikon cari lingkaran 40dp, info room
  satu baris 12,5sp, pill kategori 36dp font 13,5sp. Poster
  naik, chip terpotong tepi kanan tetap bisa digeser, fokus
  D-pad tetap merah jelas.

### Added

- Detail mengumpulkan sumber semua provider sama website:
  sumber provider sendiri tampil dulu, provider lain menyusul
  hanya untuk judul sama persis + tahun tidak bertentangan.
  Sumber tampil maks 60 (dulu 30).
- Episode panjang digrup per 50 (episode di atas 200 dulu
  terpotong dan tidak terjangkau), auto-next episode hitung
  mundur 10 detik dengan tombol Putar sekarang/Batal (host;
  penonton ikut sync host).

### Fixed

- Audit: katalog/pencarian dewasa tidak lagi mengambil jalur
  perangkat yang sama dua kali berlabel MVB+MVW (identik lalu
  ter-dedupe); register-source dewasa membawa flag dewasa;
  provider asal sumber perangkat tercatat benar; subtitle
  film lama tidak menempel di film host berikutnya; fallback
  error penonton tidak memutar detail lama; sambung ulang
  tidak menyeret yang sedang jelajah katalog masuk film;
  Back menutup panel chat katalog dulu; riwayat judul dewasa
  lebar direct-play seperti katalog; resume dibersihkan saat
  film selesai dan tidak disimpan mepet akhir; pesan chat
  dipotong 500 karakter; auto-muat katalog tidak mengacak
  scroll/fokus D-pad.

## [0.1.8] - 2026-12-29

### Fixed

- Chip kategori benar-benar berganti di Mode Dewasa sama
  website (Semua/Midnight/Hentai/Adult/Erotic/JAV/Ecchi/
  Porn/Uncensored/Sex/Anime Hentai + section provider
  dewasa), chip normal tidak tampil lagi di mode dewasa.
  upstream masuk katalog dewasa dari perangkat (Midnight
  tabId=9 + pencarian dewasa bertanda tangan header mode
  keluarga 0, bearer dewasa terpisah), bukan film normal
  server; pencarian dewasa upstream juga dari perangkat,
  sumber judul dewasa memakai bearer dewasa, poster mentah
  lewat proksi poster server.
- Kartu dewasa dirapikan sama website (screenshot pemilik
  "janggal"): thumbnail lebar persis 16:9 dari lebar kartu
  (dulu dikunci 190dp, terlalu tinggi) dan dipotong tengah
  supaya bilah hitam kiri-kanan tertanam hilang; judul nama
  berkas mentah dibersihkan (garis bawah/titik jadi spasi,
  huruf awal besar) di kartu katalog/pencarian/kategori,
  riwayat, detail, dan teks player; meta kartu dewasa hanya
  durasi + inisial sumber; jarak antar kartu konsisten
  dengan poster film.

## [0.1.7] - 2026-12-29

### Added

- Resume posisi per judul+episode (lanjut dari posisi terakhir,
  hapus riwayat ikut hapus resume), menu pilihan subtitle
  (bukan siklus CC buta), logo di header katalog. README
  diperbarui ke keadaan paritas sekarang.

### Fixed

- Audit privasi/player: pencarian Mode Dewasa tidak disimpan
  ke riwayat permanen; host pindah film dewasa menghentikan
  penonton mode biasa (tidak tertinggal film lama); penonton
  memilih sumber tidak merebut sync host; sumber gagal otomatis
  mencoba sumber berikutnya maks 2x; label sumber identik
  bernomor; token tamu upstream kedaluwarsa login ulang sekali;
  respons server non-JSON jadi pesan ramah; subtitle .ass
  dikenali; ekstensi stream berquery dibaca benar.
- Audit lifecycle/race: loop anchor/ping player tidak lagi
  menumpuk tiap film diputar; sambung ulang room satu jadwal
  (tidak dobel join/toast); hasil muat katalog/pencarian/
  detail/sumber lama tidak menimpa yang lebih baru; fetch
  provider katalog/pencarian paralel; katalog kosong karena
  token room mati menyambung ulang lalu mengulang; Back di
  detail/pencarian/riwayat/pengaturan kembali katalog (bukan
  keluar aplikasi); jumlah anggota header diperbarui live;
  riwayat chat memori dibatasi; kirim chat saat putus memberi
  tahu + menyambung ulang, bukan hilang diam-diam.
- Mode Dewasa aktif tapi katalog terlihat tidak berubah:
  thumbnail lebar dewasa terkubur sesudah semua poster MVB+MVW,
  label status tetap "MVB/MVW", dan chip kategori tidak ikut
  mode (log server membuktikan provider dewasa ter-fetch 200).
  Kini thumbnail dewasa tampil sesudah 3 baris poster, label
  status menyebut MVB/MVW/XVD/NX/PNH/R34 · Mode Dewasa, chip
  sections dimuat ulang adult=1 termasuk kategori provider
  dewasa, pilihan kategori tersimpan per mode
  (browse:catalog:1 vs 0), matikan mode chip kembali normal
  dan kategori dewasa bersih.

### Removed

- Gear kanan atas header katalog dihapus atas perintah pemilik
  (terbaca matahari). Header tinggal judul + ikon cari;
  Pengaturan cukup lewat Anda di bar bawah, termasuk D-pad TV.
  Gear kecil di kontrol player tetap (menu kualitas/subtitle).

## [0.1.6] - 2026-12-29

### Fixed

- Bar bawah dirapikan sama website: lima kolom sama lebar,
  ikon Beranda/Cari/Chat/Riwayat/Anda digambar ulang satu gaya
  garis 24dp (Chat tidak lagi kotak polos), label 11sp sejajar
  di bawah ikon, aktif putih tebal tidak aktif abu, garis atas
  tipis + latar gelap, tinggi tetap 64dp padding aman bawah,
  fokus D-pad berbingkai merah. Konten katalog/pencarian
  diberi ruang bawah supaya kartu terakhir tidak tertutup bar.
  Ikon header cari/gear lingkaran sama persis 48x48dp.
- Modal konfirmasi (gerbang Mode Dewasa, keluar room, hapus
  riwayat) tombolnya bertumpuk lebar penuh seperti website:
  utama merah di atas, sekunder di bawah. Sebelumnya
  berdampingan sempit, label panjang terjepit teks vertikal.
  Radius/padding modal sama website, fokus D-pad jelas.

## [0.1.5] - 2026-12-29

### Added

- Mode Dewasa penuh paritas website: label samar di ujung
  Pengaturan tanpa simbol, gerbang umur modal buatan sendiri
  sekali per sesi, tiga lapis server kompak (query adult=1,
  cookie csweb-adult-mode=1, flag WS adult-mode). Katalog
  gabungan provider dewasa XVD/NX/PNH/R34 thumbnail lebar
  1 kolom direct-play di bawah poster film, pencarian dan
  detail/sumber dewasa, poster/stream id proksi opaque saja.
  Alternatif/riwayat dewasa tidak bocor ke mode biasa;
  mematikan mode membersihkan kategori dewasa dan menghentikan
  film dewasa yang jalan.

## [0.1.4] - 2026-12-29

### Fixed

- Player auto fullscreen: film diputar langsung layar penuh
  immersive landscape, panel chat samping dan judul "Diputar
  buat room" permanen dihapus (memakan ±40% layar). Kontrol
  kecil muncul saat tap/D-pad lalu sembunyi sendiri; chat dan
  Detail jadi lembar sementara dari kontrol, Back menutup
  lembar dulu kembali fullscreen bersih.
- Chat lewat di video (danmaku) seperti website: pesan baru
  meluncur kanan-ke-kiri 6 lane paruh atas, termasuk pesan
  sendiri, bisa dimatikan di Pengaturan / menu gear player.
  Riwayat chat tetap di lembar chat.
- Banner "Tidak bisa terhubung ke server" tertinggal padahal
  katalog tampil dan room tersambung lagi: error lama kini
  dibersihkan begitu muat/sambung berhasil, error baru saat
  konten tampil tidak menimpa status katalog.
- Katalog tanpa kolom cari permanen (dobel bar bawah Cari),
  sama website: ikon cari membuka layar pencarian penuh.
  Judul kartu dipotong elipsis, tidak dipecah tengah kata.
  Tombol pil player diperkecil.

## [0.1.3] - 2026-12-29

### Fixed

- Tampilan disamakan website: grid poster 4/baris di HP, klik
  judul berhenti + pulang, layar pencarian penuh + riwayat
  pencarian, fokus nonton player + kolom chat + pil Detail
  toggle, modal konfirmasi buatan sendiri, Mode Dewasa samar di
  ujung Pengaturan (tempat disiapkan, provider tahap berikut).

- Keluar sendiri saat pindah aplikasi: sesi room kini tersimpan
  dan dipulihkan otomatis (nama, kode room, layar terakhir),
  koneksi yang putus di latar disambung ulang saat kembali, dan
  film yang jalan dilanjutkan di posisi sync. Keluar room hanya
  lewat tombol Keluar.
- Player tidak ada tombol layar penuh: kini ada tombol
  "Layar penuh"/"Keluar penuh" immersive, bar atas (CC/chat)
  mengikuti kontrol player, tombol Back keluar dari layar penuh
  dulu. D-pad TV tetap bisa.
- Bar bawah ala website (Beranda/Cari/Chat/Riwayat/Anda, ikon
  buatan sendiri) dan header atas dirampingkan: judul kiri, ikon
  cari + gear Pengaturan kanan. Tombol Chat/Keluar di header
  dihapus; Keluar hanya di halaman Pengaturan (profil, anggota/
  peran, kode room + salin undangan, riwayat, versi). Riwayat
  terakhir ditonton tersimpan lokal.
- Katalog/kategori/pencarian tidak auto muat lagi: scroll ke
  bawah kini memuat halaman berikutnya (dedupe judul gabungan
  MVB/MVW), berhenti bersih saat habis, yang sudah tampil tidak
  hilang bila halaman berikut gagal/kosong.
- Player tidak auto-rotate: film diputar langsung landscape
  (HP sensorLandscape), keluar player kembali portrait.
  Katalog/detail/gabung room tetap portrait di HP, TV landscape.

## [0.1.2] - 2026-12-29

### Fixed

- Chip kategori terpilih ("Semua") teksnya tidak terlihat karena
  putih di atas putih; kini teks gelap di atas latar putih seperti
  website, dan keadaan terpilih pindah mengikuti chip yang diklik.
  Chip episode terpilih juga terlihat.
- Sudah masuk room tapi menekan judul memunculkan "gabung room
  dulu": token room mati saat server redeploy dan aplikasi diam
  saat koneksi WebSocket putus. Kini aplikasi menyambung ulang
  otomatis (jeda bertahap) tanpa melempar layar ke katalog, dan
  detail yang kena 401 diulangi sesudah tersambung lagi.
- Header katalog dan baris chip terpotong tepi layar HP: header
  jadi dua baris (judul + tombol utuh, info room di bawah), lebar
  minimum tombol bawaan dan huruf kapital semua dimatikan, baris
  chip berjarak dengan padding tepi dan bisa digeser penuh.

## [0.1.1] - 2026-12-29

### Fixed

- Alamat server aplikasi diganti total ke asal Koyeb langsung
  sebagai satu-satunya alamat (keputusan pemilik sesudah alamat
  perantara terbukti timeout dari jaringan operatornya), untuk
  room, API, dan stream proksi. Timeout sambung 15 detik menjadi
  8 detik.
- Pesan error ramah Bahasa Indonesia tanpa IP/port/teks exception
  mentah, plus tombol Coba lagi di layar gabung room.

## [0.1.0] - 2026-12-29

### Added

- Fondasi aplikasi native Kotlin (bukan WebView), minSdk 23,
  HP sentuh + STB/TV D-pad satu APK, tema gelap ala website.
- Gabung/buat room, katalog gabungan MVB+MVW, kategori, pencarian.
- Detail, episode, sumber semua dub (Indonesia teratas),
  resolve upstream dari perangkat + register proksi server.
- Player ExoPlayer DASH/HLS/mp4 + subtitle, chat room,
  sync host/penonton (url/play/pause/seek/anchor/stop).
