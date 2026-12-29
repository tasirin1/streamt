# Changelog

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
  resolve MovieBox dari perangkat + register proksi server.
- Player ExoPlayer DASH/HLS/mp4 + subtitle, chat room,
  sync host/penonton (url/play/pause/seek/anchor/stop).
