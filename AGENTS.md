# AGENTS.md — tasirin-streaming-android

Aturan kerja repo ini (owner: tasirin1):

- Aplikasi Android Kotlin satu modul, paket `id.tasirin.streaming`,
  minSdk 23 (STB B860H Android 6), targetSdk 34, compileSdk 34.
  HP dan Android TV/STB sama-sama sasaran; UI ramah D-pad.
  **Bukan WebView** — UI native, isi dari server
  tasirin-cloudstream-web pemilik.
- UI dan komentar kode Bahasa Indonesia. Label sumber hanya
  dub + resolusi; inisial sumber MVB/MVW/XVD/NX/PNH/R34.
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
