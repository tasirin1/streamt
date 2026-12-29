# Tasirin Streaming (Android)

Aplikasi Android **native** (Kotlin, bukan WebView) untuk website
[Tasirin Streaming](https://minor-dennie-tasirin1-8ccfdbfe.cloud.mistral.run/)
(repo `tasirin-cloudstream-web`). Satu APK untuk HP sentuh dan
STB/Android TV D-pad, Android 6 (API 23) ke atas.

Aplikasi memakai alamat asal Koyeb langsung sebagai satu-satunya
alamat server. Server yang sama dipakai aplikasi dan website: penonton aplikasi
dan website bisa satu room, sync, dan chat bareng. Sumber putar
MovieBox di-resolve dari perangkat pengguna (IP Indonesia) lalu
didaftarkan ke proksi server room, sama seperti browser di website;
penonton menerima alamat proksi opaque.

## Tahap 1 (v0.1.0)

- Gabung/buat room (nama + kode), token room dari server.
- Katalog gabungan MovieBox (MVB) + MovieBox Web (MVW), kategori
  chip, pencarian gabungan, poster tegak (HP 3 kolom, TV 6 kolom
  fokus D-pad jelas).
- Detail + episode + sumber semua dub (Dub Indonesia teratas,
  label hanya dub + resolusi), subtitle Indonesia otomatis.
- Player ExoPlayer (DASH/HLS/mp4 proksi), kontrol sentuh + D-pad,
  tombol CC siklus subtitle, chat panel.
- Room dasar: chat kirim/terima, host putar film penonton ikut,
  sync play/pause/seek/anchor/stop.

## Roadmap paritas website

Mode Dewasa samar + gerbang umur dan provider dewasa, riwayat
tontonan + resume + riwayat pencarian, Pengaturan/Anda, fokus
nonton + intip detail, auto-next episode, pemulihan redeploy
tanpa refresh, danmaku, cek update APK.

## Build

Build penuh lewat GitHub Actions (tanpa SDK lokal): push ke `main`
menjalankan unit test + `assembleDebug`; tag `vX.Y.Z` merilis
satu APK debug-signed untuk sideload (pola repo Tasirin TV).
