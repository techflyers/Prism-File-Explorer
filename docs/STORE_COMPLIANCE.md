# Store Compliance, Declarations & Release Checklist

This document tracks Google Play, F-Droid, and GitHub Releases compliance for **Prism File Explorer+** (`github`, `play`, and `fdroid` flavors) and its 4 companion plugins (`latex`, `magick`, `vlc`, `office`).

---

## 1. Distribution Flavor Matrix

| Capability | `github` (base ID) | `play` (`.play`) | `fdroid` (`.fdroid`) |
|---|---|---|---|
| Host `applicationId` | `com.techflyers.compose.file.explorer` | `com.techflyers.compose.file.explorer.play` | `com.techflyers.compose.file.explorer.fdroid` |
| Plugin IDs | `com.techflyers.prism.plugin.{latex,magick,vlc,office}` | `*.play` | `*.fdroid` |
| Built-in Ubuntu/PRoot terminal | Included (`SHA-256` verified download) | **Removed** (Termux `RUN_COMMAND` only) | Included (`SHA-256` verified download) |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Included (`terminal` subtype) | **Removed** | Included (`terminal` subtype) |
| OCR engine | ML Kit (`16.0.1`, on-device, auto-init removed) | ML Kit (`16.0.1`, on-device, auto-init removed) | **Tesseract4Android** (`4.9.0`, `tessdata_fast` SHA-256 verified) |
| `unRAR` in `lib7za.so` | Enabled | Enabled | **Disabled** (`PRISM_DISABLE_RAR=ON`) |
| Runtime `.so` / binary downloads | Allowed (`ALLOW_RUNTIME_ENGINE_DOWNLOAD = true`) | **Disabled** (companion plugins only) | **Disabled** (companion plugins only) |
| GitHub self-update check | Enabled (`checkForUpdate()`) | **Disabled** | **Disabled** |
| Filament 3D | **Bundled** (Maven Central `1.82.0` AARs) | **Bundled** (Maven Central `1.82.0` AARs) | **Bundled** (source-built via `scripts/build-filament-android.sh` + `-Pprism.filamentAarDir`) |

---

## 2. Google Play Console Declarations (`play` flavor)

Submit the following declarations before releasing to Internal / Production testing:

| Permission | Status on `play` | Play Console Declaration & Rationale |
|---|---|---|
| `MANAGE_EXTERNAL_STORAGE` | Retained | Core functionality: **File Manager** (`All Files Access`). Required to browse, organize, archive, edit, and manage user files across shared storage. Provide a short screen-recording demo showing core file management. |
| `REQUEST_INSTALL_PACKAGES` | Retained | Permitted exception: **File sharing, transfer or management** — strictly user-initiated installs of `.apk` and split APK bundles (`.apks`, `.xapk`, `.apkm`). No background/silent installs and no self-updating. |
| `QUERY_ALL_PACKAGES` | Retained | Used by the built-in **Apps Manager** tab (`AppsProvider.kt`) and installed-app icon lookup for `Android/data` folders (`FileContentIcon.kt`). *Fallback if Play rejects*: remove `QUERY_ALL_PACKAGES` and the Apps Manager listing on `play`, relying solely on `<queries>` for the 4 companion plugins, Shizuku, Termux, and DocumentsUI. |
| `FOREGROUND_SERVICE_DATA_SYNC` | Retained | Background file copy/move queue (`ContentOperationService`), local FTP server, and Web Sharing portal started explicitly by the user. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Retained | Active audio/video playback notification (`MediaPlaybackService`). |
| `WAKE_LOCK` | Retained | Active media playback (`VlcPlaybackResources`). `TerminalSessionService` is excluded from `play`. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | **Removed** | Not present in merged `play` manifest. |
| `POST_NOTIFICATIONS` | Retained | Transfer progress, media controls, and local server status notifications. |
| `ACCESS_WIFI_STATE` / `CHANGE_WIFI_MULTICAST_STATE` | Retained | Local IP display for FTP/WebShare and mDNS LAN discovery (SMB). |
| `moe.shizuku.manager.permission.API_V23` | Retained | Optional Shizuku privileged binder integration (FOSS). |
| `com.termux.permission.RUN_COMMAND` | Retained | Optional user-triggered script execution in Termux. |

### Additional Play Checks
- `targetSdk = 36`, `compileSdk = 37.1`, `minSdk = 26`.
- **16 KB page-size alignment**: verified by `scripts/verify-elf-hygiene.sh` across every `.apk` and `.aab` in CI.
- **No dynamic native code loading**: `ALLOW_RUNTIME_ENGINE_DOWNLOAD = false` on `play`; `assets/terminal/`, `libproot.so`, `libloader.so`, `libloader32.so`, `liblink2symlink.so`, `libtermux.so`, `libtectonic.so`, `libvlc.so`, `libvlcjni.so`, and `libc++_shared.so` are excluded from `app-play-release.aab` (enforced in `.github/workflows/release.yml`). Filament 3D (`1.82.0`, Apache-2.0, 16 KB aligned) is bundled directly in all flavors.
- **`network_security_config.xml`**: `cleartextTrafficPermitted="true"` is kept solely because users connect to arbitrary local LAN IPs (FTP, WebDAV, WebShare). All HTTPS-capable app downloads (`ModelDownloadManager`, `TessDataManager`, `TerminalActivity` rootfs, on-demand engines) enforce `https://` and SHA-256 verification in code.
- **Companion plugin trust**: `prism.pluginCerts.play` and `prism.hostCerts.play` default to empty strings (strict **fail-closed**). Set both via Play App Signing certificate SHA-256 digests in GitHub Actions repository variables (`PLAY_PLUGIN_CERTS`, `PLAY_HOST_CERTS`) before shipping Play builds.

---

## 3. Data Safety Form & Privacy Policy Checklist

Prism File Explorer+ includes **no ads, no analytics, no crash-reporting SDKs, and no developer-operated backend servers**.

Include these disclosures in your hosted Privacy Policy and Play **Data Safety** form:

1. **No data collected or shared by default** — files, directory listings, search indexes, and OCR results remain strictly on-device.
2. **Optional Convertio cloud conversion** (`api.convertio.co`, opt-in) — only contacted if the user explicitly configures their own Convertio API key and triggers cloud conversion; selected files are sent over HTTPS directly to Convertio under Convertio's privacy policy.
3. **Optional AI Semantic Search model download** (`huggingface.co/Xenova/all-MiniLM-L6-v2`) — downloads pinned, SHA-256-verified ONNX weights and tokenizer over HTTPS on user opt-in; no user files or queries leave the device.
4. **Optional OCR language data (`fdroid` only)** (`tesseract-ocr/tessdata_fast` `eng.traineddata`) — downloaded once over HTTPS with pinned SHA-256 verification; OCR runs 100% locally via Tesseract4Android.
5. **On-device ML Kit OCR (`play`/`github` only)** — `MlKitComponentDiscoveryService` and `MlKitInitProvider` are stripped from the merged manifest; ML Kit is initialized explicitly on demand for local text recognition only.
6. **Remote connections & local servers** — FTP/SFTP/WebDAV/SMB connections and local FTP/WebShare servers communicate solely with hosts configured by the user. Saved remote credentials (`network_connections_prefs.xml`) are excluded from Android Auto Backup (`backup_rules.xml` and `data_extraction_rules.xml`).
7. **Companion plugin IPC** — communication uses Android Binder/AIDL or explicit Intents with `ParcelFileDescriptor`s / `content://` URI grants. Parser plugins (`magick`, `office`) declare zero permissions; `vlc` declares `WAKE_LOCK` only; `latex` declares `INTERNET` only (for Tectonic TeX bundle fetching).

---

## 4. Release CI Configuration (`.github/workflows/release.yml`)

### Required Secrets
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The workflow extracts the keystore's SHA-256 fingerprint automatically for `github` (`prism.pluginCerts.github` and `prism.hostCerts.github`).

### Optional Repository Variables
- `PLAY_PLUGIN_CERTS` / `PLAY_HOST_CERTS` — comma-separated SHA-256 hex digests for Play App Signing
- `FDROID_PLUGIN_CERTS` / `FDROID_HOST_CERTS` — comma-separated SHA-256 hex digests for F-Droid signing
- `PRISM_LATEX_NATIVE_DIR` — directory with `<abi>/libtectonic.so` (built via `plugins/latex/build-native.sh`)
- `PRISM_MAGICK_STATIC_DIR` — directory with `<abi>/libMagickWand-7.a` + static delegates (built via `plugins/magick/build-native.sh`)
- `PRISM_OFFICE_NATIVE_DIR` — directory with `<abi>/liblo-native-code.so` (built via `plugins/office/build-native.sh`)

### Companion Plugin Native Build Status
- **`plugins/magick`**: full static ImageMagick + delegates build script ready (`plugins/magick/build-native.sh`, `PRISM_MAGICK_STATIC_LINK` path in `magick_wand_jni.c`).
- **`plugins/latex`**: full static C/C++ deps + Tectonic `cargo-ndk` build script ready (`plugins/latex/build-native.sh`).
- **`plugins/vlc`**: headless `VlcPlaybackService` + fallback `VlcPlayerActivity` wired against `org.videolan.android:libvlc-all:3.7.8` (16 KB aligned; `ALLOW_CPPSHARED=1 ALLOW_LIBVLC=1`).
- **`plugins/office`**: IPC/service scaffolding, `org.libreoffice.kit` bindings, asset unpack, and native build script implemented and verified for `arm64-v8a` (`LibreOffice 26.8.4.1`, static `-nostdlib++`, 16 KB aligned, zero `libc++_shared.so`); `armeabi-v7a` and `x86_64` are intentionally deferred.

---

## 5. Local F-Droid Hygiene Check (Phase 7A Prep)

When `fdroidserver` is installed on Linux/macOS:

```bash
# Scan source tree for prebuilt binaries, tracking libs, and non-FOSS deps
fdroid scanner --verbose com.techflyers.compose.file.explorer.fdroid

# Verify ELF alignment & DT_NEEDED on built APKs/AAB
scripts/verify-elf-hygiene.sh app/build/outputs/apk/fdroid/release/app-fdroid-arm64-v8a-release.apk
ALLOW_CPPSHARED=1 ALLOW_LIBVLC=1 scripts/verify-elf-hygiene.sh plugins/vlc/build/outputs/apk/fdroid/release/vlc-fdroid-release.apk
```
