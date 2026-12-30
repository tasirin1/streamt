# Tasirin Streaming (Android)

Aplikasi Android **native** (Kotlin, bukan WebView) untuk website
[Tasirin Streaming](https://minor-dennie-tasirin1-8ccfdbfe.cloud.mistral.run/)
(repo `tasirin-cloudstream-web`). Satu APK untuk HP sentuh dan
STB/Android TV D-pad, Android 6 (API 23) ke atas.

Aplikasi memakai alamat asal Koyeb langsung sebagai satu-satunya
alamat server. Server yang sama dipakai aplikasi dan website:
penonton aplikasi dan website bisa satu room, sync, dan chat
bareng. Sumber putar MovieBox di-resolve dari perangkat pengguna
(IP Indonesia) lalu didaftarkan ke proksi server room, sama
seperti browser di website; penonton menerima alamat proksi
opaque.

## Fitur (paritas website)

- Gabung/buat room (nama + kode), sesi pulih sesudah pindah
  aplikasi, sambung ulang otomatis sesudah server redeploy.
- Katalog gabungan ala mesin pencari MVB/MVW (+ XVD/NX/PNH/R34
  di Mode Dewasa), chip kategori mengikuti mode dan tersimpan
  per mode, auto muat halaman berikut, poster tegak 4/baris HP
  (TV 6 kolom fokus D-pad), thumbnail dewasa lebar direct-play.
- Pencarian penuh gabungan + riwayat pencarian (pencarian Mode
  Dewasa tidak disimpan permanen).
- Detail + episode + sumber semua dub (urutan Dub Indonesia,
  Sub Indonesia, Original, baru bahasa lain; label hanya
  dub + resolusi, label
  identik bernomor), menu pilihan subtitle, resume posisi.
- Player ExoPlayer auto fullscreen landscape (DASH/HLS/mp4
  proksi), danmaku chat lewat di video, lembar chat/Detail
  sementara, sumber gagal otomatis mencoba sumber berikutnya.
- Room: chat kirim/terima, host putar film penonton ikut, sync
  play/pause/seek/anchor/stop dua arah dengan website.
- Dua mode tampilan: HP bar bawah, TV rel samping kiri
  Beranda/Cari/Chat/Riwayat/Anda untuk D-pad STB (pilihan
  Otomatis/HP/TV di Pengaturan); Pengaturan lewat Anda
  (profil, anggota, salin undangan, Mode Dewasa samar
  bergerbang umur, Keluar room). Header tanpa gear.
- Riwayat tontonan lokal; hapus riwayat ikut hapus resume.

## Sisa paritas (antre)

Auto-next episode dengan hitung mundur, kontrol player gambar
sendiri ala website, detail mengumpulkan sumber semua provider,
episode >200 pengelompokan musim, cek update APK.

## Build

Build penuh lewat GitHub Actions (tanpa SDK lokal): push ke
`main` menjalankan unit test + `assembleDebug`; tag `vX.Y.Z`
merilis satu APK debug-signed untuk sideload (pola repo
Tasirin TV).
