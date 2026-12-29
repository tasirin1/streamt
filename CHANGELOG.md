# Changelog

## [0.1.1] - 2026-12-29

### Fixed

- Koneksi server dua alamat: utama workers.dev dicoba dulu tiap
  aplikasi dibuka, gagal jaringan/gateway otomatis pindah ke
  alamat cadangan asal Koyeb untuk room, API, dan stream proksi
  (satu alamat konsisten per sesi, terakhir berhasil disimpan).
  Timeout sambung 15 detik menjadi 8 detik (4 detik untuk alamat
  utama bila sesi lalu berhasil lewat cadangan).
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
