# F-Droid `fdroiddata` Submission Pack (Phase 7A)

This directory holds staged `fdroiddata`-format metadata recipes and the compliance checklist for the **`fdroid` flavor only** (`.fdroid` suffix).

> **Important:** These recipes are **templates** prepared before tagging/submitting to `gitlab.com/fdroid/fdroiddata`.
> Verify `commit: v2.8` (or replace with the exact release commit SHA) once `v2.8` is tagged, and supply signing certificate SHA-256 digests (`prism.hostCerts.fdroid` / `prism.pluginCerts.fdroid`) after F-Droid publishes the host app.

## Strict Submission Order

All custom `srclibs:` referenced below have matching definitions under [`srclibs/`](srclibs/) (`mupdf-android-fitz.yml`, `filament.yml`, `tectonic.yml`, `vlc-android.yml`, plus `libreoffice.yml` for the MR #3 office draft) — copy them into `fdroiddata/srclibs/` when opening the MR.

1. **Host app** — [`metadata/com.techflyers.compose.file.explorer.fdroid.yml`](metadata/com.techflyers.compose.file.explorer.fdroid.yml)
   - Rebuilds `app/libs/mupdf-fitz-slim.aar` from `ArtifexSoftware/mupdf-android-fitz@1.28.5` (`2f0328165b08fd9c91720d95702cbef3a3d35706`) via `scripts/build-mupdf-slim.sh` after deleting the checked-in AAR in `rm:`.
   - Compiles Google Filament 3D `v1.82.0` (`7784a775b8ccc6ef5c88570c405384dd13924970`, Apache-2.0) from source via `scripts/build-filament-android.sh` into `$PWD/.fdroid-native/filament-aars` and injects it via `-Pprism.filamentAarDir=...` (no runtime download).
   - Deletes non-free `unRAR` source files (`sevenzip/src/main/cpp/7zip/CPP/7zip/{Archive/Rar,Compress/Rar*,Crypto/Rar*}` and `DOC/unRarLicense.txt`) in `rm:` and compiles `:sevenzip` with `PRISM_DISABLE_RAR=ON`.
   - Builds `:apk-editor` (source), `:usb-fs`, `:proot`, `:link2symlink`, `:terminal-emulator`, `:terminal-view`, and `:plugin-api` from source.
   - Uses `Tesseract4Android 4.9.0` (JitPack, allowlisted by `fdroidserver`'s `scanner.py`; `mlkit` is only in `githubImplementation`/`playImplementation`, which `scanner.py` skips when `gradle: [fdroid]`).
   - Uses `-Pabis=all` to produce `app-fdroid-universal-release.apk` (single `versionCode = 20800`, all 3 ABIs: `arm64-v8a`, `armeabi-v7a`, `x86_64`).
   - *Staging shortcut:* publish to **IzzyOnDroid** first while iterating on the main F-Droid MR.
2. **ImageMagick plugin** — [`metadata/com.techflyers.prism.plugin.magick.fdroid.yml`](metadata/com.techflyers.prism.plugin.magick.fdroid.yml)
   - Compiles ImageMagick `7.1.2-38` (Q16 HDRI, no OpenMP, no dynamic modules) + 11 static delegates via `plugins/magick/build-native.sh` into one self-contained `libprism_magick.so` per ABI (all 12 tarballs SHA-256 pinned; `OFFLINE=1` fails closed if any cached archive is missing).
   - `plugins/magick/src/main/cpp/CMakeLists.txt` fails closed if `PRISM_MAGICK_STATIC_DIR` is set and any requested ABI lacks `libMagickWand-7.a`.
3. **Tectonic plugin** — [`metadata/com.techflyers.prism.plugin.latex.fdroid.yml`](metadata/com.techflyers.prism.plugin.latex.fdroid.yml)
   - Compiles Tectonic `0.16.9` (`66b6654103501b0a4a6926a7c450264be59cf927`) + 7 static C/C++ deps via `plugins/latex/build-native.sh` (all 7 tarballs SHA-256 pinned; `cargo-ndk`, `OFFLINE=1` fails closed if any archive, checkout, or vendored crate is missing).
   - `plugins/latex/build.gradle.kts` fails closed if `prism.latexNativeDir` is set and any requested ABI lacks `libtectonic.so`.
   - Requires `rustup` + `cargo-ndk` + Android targets on the Linux buildserver.
4. **LibVLC plugin** — [`metadata/com.techflyers.prism.plugin.vlc.fdroid.yml`](metadata/com.techflyers.prism.plugin.vlc.fdroid.yml)
   - Compiles LibVLC from `videolan/vlc-android` tag `libvlc-3.7.8` (`2ddfc41b3fbb07c29a79d08db0f14f73f663e18e`) via `plugins/vlc/build-native.sh` (wrapping `buildsystem/compile.sh -l -r -a <abi>`, reading `${VLC_LIBJNI_PATH:-$SRC_DIR/libvlcjni}/libvlc/build/outputs/aar/`, and verifying every requested ABI exists in the resulting AAR).
   - Injects the built AAR via `-Pprism.vlcLibAar=...` (fails closed if missing; bypasses Maven Central `org.videolan.android:libvlc-all`).
   - For offline `fdroiddata` builds, also pre-stage `libvlcjni` (`0c32e70aff29b01a67f5c734f9f7fd72070bbe7b`) and `vlc` via `VLC_LIBJNI_PATH` / `VLC_SRC_DIR`.
5. **LibreOffice plugin (DRAFT — MR #3, `arm64-v8a`-only)** — [`drafts/com.techflyers.prism.plugin.office.fdroid.yml.draft`](drafts/com.techflyers.prism.plugin.office.fdroid.yml.draft)
   - Kept under `drafts/` (not `metadata/`) because `fdroid lint` rejects non-`.yml` files inside `metadata/`, so Host + Magick + LaTeX + VLC can land without waiting on LibreOffice buildserver approval.
   - `plugins/office/build-native.sh` and `:plugins:office` runtime wiring (`org.libreoffice.kit` bindings, asset unpack, serialized LOK worker thread) are implemented and verified for `arm64-v8a` (`LibreOffice 26.8.4.1`, commit `5c56e20be6e87f32decd2f2b2a1193561a2fb49b`, static `-nostdlib++`, 16 KB aligned, zero `libc++_shared.so`). `armeabi-v7a` and `x86_64` are intentionally deferred.

## Critical Mutual-Trust Pinning Sequence

All 4 plugin services call `PluginTrustVerifier.verifyCallingUid(...)` **without** a `userApprovedCerts` map and throw `SecurityException` unless `result is Trusted`. On `fdroid`, `TrustPolicy.allowlistOrUserConsent(pinned)` returns `NeedsUserConsent` when `prism.hostCerts.fdroid` is empty — which blocks IPC even if the user approved the plugin in the host app.

Therefore:
1. Publish **host** (`com.techflyers.compose.file.explorer.fdroid`) first and record its F-Droid signing certificate SHA-256.
2. Pass `-Pprism.hostCerts.fdroid=<HOST_SHA256>` in the `magick`, `latex`, and `vlc` `fdroiddata` recipes so caller verification succeeds strictly without weakening security.
3. In the next host release, pass `-Pprism.pluginCerts.fdroid=<MAGICK_SHA256>,<LATEX_SHA256>,<VLC_SHA256>` so the host trusts them automatically without prompting.

## Scanner & Policy Audit Checklist

Items found during repository scan that reviewers on `fdroiddata` will inspect:

| Item | Path | Status / Action |
|---|---|---|
| Prebuilt MuPDF AAR | `app/libs/mupdf-fitz-slim.aar` | Deleted via `rm:` and rebuilt from source via `scripts/build-mupdf-slim.sh` in the F-Droid recipe. Kept in git so `github`/`play` builds remain intact. |
| Magika ONNX weights | `app/src/main/assets/magika/model.onnx` | 3.16 MB Apache-2.0 data file (non-executable). Document upstream provenance if requested by reviewers. |
| Minified JS assets | `app/src/main/assets/docx/*.min.js`, `app/src/main/assets/markdown/*/*.min.js` | BSD/MIT third-party viewer assets (`docx-preview`, `jszip`, `highlight.js`, `katex`). `fdroid scanner` may flag `.min.js`; provide source links or `scanignore` with reviewer justification. |
| Commented AdMob IDs | `app/src/main/res/values/partners_id.xml` | Removed commented sample IDs (empty `<resources/>`, zero SDK dependency). |
| Unused LibVLC Java dep | `app/build.gradle.kts` | `jniLibs.excludes` strips all `libvlc*.so` / `libc++_shared.so` files and `ALLOW_RUNTIME_ENGINE_DOWNLOAD = false` on `fdroid`. Filament 3D (`1.82.0`) is now bundled directly (source-built via `scripts/build-filament-android.sh` on `fdroid`). |
| `tesseract4android:4.9.0` | `gradle/libs.versions.toml` | Fetched from `jitpack.io` (allowlisted by `fdroidserver`). Optional fallback: add as a `srclib` if reviewers request it. |
| `onnxruntime-android:1.23.2` | `gradle/libs.versions.toml` | Maven Central AAR (already used by existing `fdroiddata` recipes). |
| `AntiFeatures: NonFreeNet` | `ConvertioService.kt` | Opt-in cloud conversion (`api.convertio.co`) only when user supplies an API key. |
| Runtime data downloads | `TessDataManager.kt`, `ModelDownloadManager.kt`, `TerminalActivity.kt` | All HTTPS + pinned SHA-256 non-executable data downloads (`tessdata_fast` Apache-2.0, Hugging Face `all-MiniLM-L6-v2`, `Karbon-PackagesX` Ubuntu rootfs). |
| `fastlane/metadata/android/en-US/full_description.txt` | `fastlane/` | Fixed unmatched `</h4>` -> `<h4>✨ Key Features</h4>`; metadata YAML also provides clean `Description:` text. |
| `assets/textmate.bundle` (in built APK) | `app-fdroid-universal-release.apk` | Pure JSON TextMate syntax grammars (192 entries, 0 binaries/code) packaged without a `.zip` extension; `scanner.py:get_embedded_classes` notes extensionless ZIPs when scanning APKs. |
| `fdroid/metadata/` contents | `fdroid/` | Validated against `fdroidserver/lint.py` rules (only `<packageName>.yml` files; draft office recipe moved to `fdroid/drafts/`; all `Categories`, `build_flags`, `srclibs`, and `rm:` paths verified). |
| Maven repos | `settings.gradle.kts` | `jitpack.io` and `s01.oss.sonatype.org/content/repositories/snapshots` are both in `fdroidserver/scanner.py`'s `allowed_repos` list. |
| `fdroid` plugin YAML `gradle.properties` | `magick`/`latex`/`vlc` `.yml` | `build:` writes native artifacts into `$PWD/.fdroid-native/...` (outside Gradle's `build/` dir) and appends `prism.magickStaticDir` / `prism.latexNativeDir` / `prism.vlcLibAar` to root `gradle.properties` before `gradle assembleFdroidRelease`. |

## Verification Commands (Run on Official Linux `fdroidserver` Host)

```bash
# 1. Source scanner (must report zero binary/tracking errors)
fdroid scanner --verbose com.techflyers.compose.file.explorer.fdroid

# 2. Build inside fdroidserver
fdroid build -v -l com.techflyers.compose.file.explorer.fdroid

# 3. ELF hygiene (16 KB LOAD alignment + DT_NEEDED audit)
scripts/verify-elf-hygiene.sh app/build/outputs/apk/fdroid/release/app-fdroid-universal-release.apk
STRICT_NEEDED=1 scripts/verify-elf-hygiene.sh plugins/magick/build/outputs/apk/fdroid/release/magick-fdroid-release.apk
STRICT_NEEDED=1 scripts/verify-elf-hygiene.sh plugins/latex/build/outputs/apk/fdroid/release/latex-fdroid-release.apk
ALLOW_CPPSHARED=1 ALLOW_LIBVLC=1 scripts/verify-elf-hygiene.sh plugins/vlc/build/outputs/apk/fdroid/release/vlc-fdroid-release.apk
```
