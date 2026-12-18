# Lals Game Hub

Launcher Android (Apache Cordova) untuk kumpulan game HTML5/web, dengan desain
dark glassmorphism, pencarian game, tombol "Acak", dan infrastruktur yang
memperbaiki penyebab umum "game error" di WebView Android.

> **Catatan penting:** sandbox tempat saya mengerjakan ini tidak bisa
> mengakses domain `bic-new.lalskomputer.my.id` (hanya domain tertentu yang
> di-whitelist), jadi `game_asset.zip` **tidak ikut diunduh/di-extract di
> sini**. Sebagai gantinya, workflow GitHub Actions (`.github/workflows/build-apk.yml`)
> yang akan mengunduh zip tsb otomatis setiap kali build dijalankan di GitHub
> (runner GitHub punya akses internet penuh). Kalau struktur folder di dalam
> zip ternyata beda dari asumsi di bawah, cukup sesuaikan
> `scripts/generate-manifest.js` atau langkah "Ekstrak game" di workflow.

## Struktur proyek

```
lals-game-hub/
├── config.xml                     # konfigurasi Cordova
├── package.json
├── www/                            # UI launcher
│   ├── index.html
│   ├── css/style.css
│   ├── js/app.js
│   ├── js/games.json              # manifest game, DIGENERATE OTOMATIS
│   └── games/                     # folder game hasil ekstrak zip (per-game)
│       └── <game-id>/index.html
├── plugin-src/cordova-plugin-game-launcher/
│   ├── plugin.xml
│   ├── www/gameLauncher.js        # jembatan JS -> native
│   └── src/android/
│       ├── GameLauncherPlugin.java
│       ├── GameActivity.java      # WebView khusus per game + error screen
│       └── AssetServer.java       # server lokal + fix case-sensitivity
├── scripts/generate-manifest.js   # scan www/games -> games.json
└── .github/workflows/build-apk.yml
```

## Asumsi struktur `game_asset.zip`

Script `generate-manifest.js` & workflow mengasumsikan isi zip berbentuk:

```
game_asset.zip
├── nama-game-1/
│   └── index.html (boleh index.htm juga, case apa saja)
├── nama-game-2/
│   ├── Index.HTML
│   └── icon.png     (opsional, untuk thumbnail launcher)
└── ...
```

Kalau zip malah berisi satu folder pembungkus (`assets/nama-game-1/...`),
workflow sudah menangani itu otomatis (langkah "Ekstrak game ke www/games"
akan "menaikkan" isi folder pembungkus tunggal). Kalau strukturnya lebih
rumit dari itu, beri tahu saya strukturnya dan saya sesuaikan skrip-nya.

## Perbaikan bug yang sudah ditanam di proyek ini

Sesuai catatan Anda, berikut semua sudah diimplementasikan di
`AssetServer.java` dan `GameActivity.java`:

1. **Case-sensitivity asset (`TouchSheet.css` vs `touchsheet.css`)** —
   `AssetServer.openCaseInsensitive()` mencoba path persis dulu, lalu kalau
   gagal mencari ulang folder-per-folder dengan `equalsIgnoreCase`. Ini
   general untuk *semua* file (css/js/img/audio), bukan cuma satu game.
   Ditambah lagi ada **fallback lewat header `Referer`**: kalau game minta
   path absolut (`/foo.png`) yang sebenarnya relatif ke foldernya sendiri,
   server mencoba lagi relatif ke folder game yang memanggil.
2. **Layar error, bukan layar hitam** — `GameActivity` punya overlay error
   dengan judul, detail pesan, tombol **"Muat ulang"** dan **"Kembali ke
   menu"**, dipicu dari `onReceivedError` / `onReceivedHttpError`.
3. **Shim `window.cordova`, `StatusBar`, `AndroidFullScreen`** — di-inject
   lewat `evaluateJavascript` setelah `onPageFinished`, supaya game export
   Construct 3 (target "cordova") yang memanggil API ini secara opsional
   tidak melempar error yang menghentikan game.
4. **Event `pause` / `resume`** — dikirim ke `document` di `onPause()` /
   `onResume()` Activity, sesuai yang ditunggu game berbasis
   Construct-cordova.
5. **Logging ke Logcat** — semua `console.log/warn/error` dari game
   diteruskan lewat `onConsoleMessage` dengan tag **`GameConsole`**, plus
   prefix `[game-id]` supaya gampang tahu game mana yang bermasalah:
   ```
   adb logcat -s GameConsole
   ```

Game dijalankan lewat `http://127.0.0.1:<port>` (bukan `file://`) supaya
`fetch`/XHR lokal, Web Audio, dan asset lain yang biasanya diblokir skema
`file://` tetap berfungsi normal.

## Dukungan arsitektur armv7 (32-bit ARM)

Proyek ini **tidak punya kode native/NDK sama sekali** (murni Java + WebView
+ JS), jadi APK-nya secara default sudah architecture-independent dan
otomatis jalan di armv7 tanpa setting tambahan apa pun.

Supaya eksplisit & Anda dapat file khusus untuk device armv7, plugin
`cordova-plugin-game-launcher` menambahkan `abi-support.gradle` yang:

- Menetapkan `abiFilters` eksplisit (`armeabi-v7a, arm64-v8a, x86, x86_64`)
  supaya tidak ada konfigurasi lain yang diam-diam membatasi ke arm64 saja.
- Mengaktifkan Gradle **APK splits per-ABI**, jadi hasil build akan berupa
  beberapa file sekaligus, misalnya:
  ```
  app-armeabi-v7a-debug.apk   <- khusus device 32-bit ARM
  app-arm64-v8a-debug.apk
  app-x86-debug.apk
  app-x86_64-debug.apk
  app-universal-debug.apk    <- jalan di semua arsitektur (paling aman dipakai)
  ```
  Semua APK ini otomatis ikut ter-upload sebagai artifact workflow. Kalau
  ragu device mana yang dituju, pakai saja `app-universal-*.apk`; kalau mau
  ukuran file lebih kecil khusus untuk device armv7, pakai
  `app-armeabi-v7a-*.apk`.

`GameActivity.java` juga sudah meng-override API error WebView versi lama
(`onReceivedError` deprecated) selain versi baru, supaya layar error tetap
tampil di device Android lama yang biasanya masih armv7.

## Build APK lewat GitHub Actions (cara utama)

1. Push repo ini ke GitHub.
2. Buka tab **Actions** → workflow **"Build APK"** → **Run workflow**.
   - Bisa isi `game_asset_url` kalau mau override URL default.
   - Pilih `build_type`: `debug` (langsung bisa diinstall, auto-signed debug
     key) atau `release` (perlu signing manual, lihat bagian di bawah).
3. Setelah selesai, unduh artifact **`lals-game-hub-apk`** dari halaman run
   tsb — isinya file `.apk`.

Workflow otomatis: install Cordova → `curl` unduh `game_asset.zip` →
`unzip` ke `www/games/` → generate `games.json` → `cordova platform add
android` → pasang plugin `cordova-plugin-game-launcher` → `cordova build
android`.

### Build release (opsional, APK sudah ditandatangani)

Build `--release` dari Cordova menghasilkan APK **belum ditandatangani**
(tidak bisa diinstall apa adanya). Untuk APK release yang siap pakai:

1. Buat keystore: `keytool -genkey -v -keystore release.keystore -alias gamehub -keyalg RSA -keysize 2048 -validity 10000`
2. Simpan `release.keystore` (base64) & password sebagai **GitHub Secrets**
   (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
3. Tambahkan langkah di workflow sebelum `cordova build` untuk decode
   keystore dan buat `build.json` berisi kredensial signing, lalu jalankan
   `cordova build android --release -- --buildConfig=build.json`.

Kalau Anda mau, saya bisa tambahkan langkah signing otomatis ini ke
workflow — tinggal bilang.

## Jalankan / develop lokal

```bash
npm install -g cordova
npm install

# unduh manual game_asset.zip lalu extract ke www/games/<id>/index.html,
# ATAU taruh folder game Anda sendiri di www/games/
node scripts/generate-manifest.js

cordova platform add android
cordova plugin add plugin-src/cordova-plugin-game-launcher
cordova run android
```

Preview UI launcher di browser desktop (tanpa Android), tanpa plugin native
jalan (klik game akan `window.location` langsung ke file game-nya):

```bash
npx http-server www -p 8080
# buka http://localhost:8080
```

## Kustomisasi

- **Nama app / package id**: edit `config.xml` (`<widget id="...">`,
  `<name>`), lalu sesuaikan package Java di
  `plugin-src/cordova-plugin-game-launcher` kalau package id-nya diganti.
- **Warna/tema launcher**: edit `www/css/style.css` (variabel di `:root`).
- **Icon tiap game**: taruh `icon.png` di folder game masing-masing
  (`www/games/<id>/icon.png`), otomatis terbaca saat generate manifest.
- **Icon & splash screen aplikasi**: tambahkan lewat `cordova-res` atau
  elemen `<icon>`/`<splash>` di `config.xml`.
