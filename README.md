<div align="center">

<img src="assets/app_icon.png" width="120" alt="Prism File Explorer + logo"/>

# Prism File Explorer +

### The file manager that does the work of ten apps.

Browse, read, edit, share, lock and automate your files — all in one free, open-source Android app.

[![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://www.android.com/)
[![Built with](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](https://developer.android.com/compose)
[![License](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Release](https://img.shields.io/github/v/release/techflyers/Prism-File-Explorer?label=Release)](https://github.com/techflyers/Prism-File-Explorer/releases)
[![Stars](https://img.shields.io/github/stars/techflyers/Prism-File-Explorer?style=flat&logo=github)](https://github.com/techflyers/Prism-File-Explorer/stargazers)
[![Forks](https://img.shields.io/github/forks/techflyers/Prism-File-Explorer?style=flat&logo=github)](https://github.com/techflyers/Prism-File-Explorer/network/members)
[![Last commit](https://img.shields.io/github/last-commit/techflyers/Prism-File-Explorer)](https://github.com/techflyers/Prism-File-Explorer/commits/master)
[![Pre-release build](https://img.shields.io/github/actions/workflow/status/techflyers/Prism-File-Explorer/android.yml?branch=master&label=Pre-release%20build&logo=githubactions&logoColor=white)](https://github.com/techflyers/Prism-File-Explorer/actions/workflows/android.yml)

[**Download**](#-download) · [**Screenshots**](#-screenshots) · [**Features**](#-everything-it-can-do) · [**FAQ**](#-faq) · [**Build it**](#-build-it-yourself) · [**Contribute**](#-contribute)

</div>

---

## ✨ Why Prism +?

Most file managers copy, paste and delete. **Prism + does that too — then keeps going.**

| | |
|---|---|
| 📖 **Opens almost anything** | PDF (with annotations), Word, Excel, PowerPoint, e-books, comics, Markdown, LaTeX, 3D models, code, photo, video, audio. No extra apps needed. |
| 🛠️ **Built-in tools** | Edit PDFs, edit images, merge videos, compare folders in the background, find duplicates, run a Linux terminal. |
| 🔒 **Keeps secrets safe** | A PIN-locked Private Wallet and AES-encrypted folder locks. |
| 🌐 **Shares and connects** | Run an FTP or Web Share server or open FTP, SFTP, WebDAV, SMB, and USB OTG (NTFS) drives. |
| 🧠 **Searches smartly** | Find files by *meaning*, by text inside photos/scanned PDFs, or scoped to the current folder and subfolders — all on your phone. |
| 🎨 **Looks great** | Material 3 design, dynamic or Prism blue themes, in-app language picker, tabs, directory tree view, and a fast Compose interface. |

> **Prism +** is an extended version of [Prism File Explorer](https://github.com/Raival-e/Prism-File-Explorer) by Raival-e. It adds **88 new features** and **13 big upgrades**. [See the full list ↓](#-whats-new-compared-to-the-original)

---

## 📥 Download

[![Download APK](https://img.shields.io/badge/Download-Latest%20Release-black?style=for-the-badge&logo=github)](https://github.com/techflyers/Prism-File-Explorer/releases)
[![Pre-release APK](https://img.shields.io/badge/Download-Pre--release%20APK-orange?style=for-the-badge&logo=githubactions&logoColor=white)](https://nightly.link/techflyers/Prism-File-Explorer/workflows/android/master/prism-pre-release-apks.zip)

**Which one should I pick?**

| | 🟢 Stable release | 🟠 Pre-release (newest build) |
|---|---|---|
| **Where from** | [GitHub Releases](https://github.com/techflyers/Prism-File-Explorer/releases) | Built automatically from the latest `master` code |
| **Best for** | Everyday use | Trying new features early |
| **Bugs** | Fewer | More likely |
| **Install** | Replaces or updates your current app | Installs **next to** the stable app  |
| **File** | One APK per phone type (see below) | A ZIP that holds the same APKs |

**Quick install**

1. Download an APK from **Releases**. Pick `arm64-v8a` if unsure: it fits nearly every phone from the last several years.
2. *Want the newest build instead?* Tap **Pre-release APK**, unzip the file, and open the APK for your phone type.
3. Open the APK and allow *"Install from this source"* if Android asks.
4. Start the app and allow file access when asked. The first-run screen explains why.

| APK | For |
|---|---|
| `arm64-v8a` | Most phones and tablets from the last several years. |
| `armeabi-v7a` | Older 32-bit ARM devices. |
| `x86_64` | Emulators, Chromebooks and Waydroid. |
| `universal` | All of the above, but the largest download. |

**Requirements:** Android 8.0 (API 26) or newer.

<details>
<summary><b>🔗 Pre-release links and how they work</b></summary>
<br/>

| Link | What it does |
|---|---|
| [Direct download (ZIP)](https://nightly.link/techflyers/Prism-File-Explorer/workflows/android/master/prism-pre-release-apks.zip) | Always gives you the newest successful build. |
| [Download page](https://nightly.link/techflyers/Prism-File-Explorer/workflows/android/master/prism-pre-release-apks) | Shows the build details before you download. |
| [Build history](https://github.com/techflyers/Prism-File-Explorer/actions/workflows/android.yml) | See every build and whether it passed. |

- A new build starts when app code is pushed to `master`. The first link always points to the latest one that **passed**.
- GitHub deletes old build files after a set time (90 days by default). The link keeps working as long as a recent build exists.
- Pre-release builds come from the [techflyers](https://github.com/techflyers/Prism-File-Explorer) repository. Your stable app and its data are not touched.

</details>

---

## 📱 Screenshots

<div align="center">
<table>
  <tr>
    <td align="center"><img src="assets/image1.png" width="150"/><br/><sub><b>Home</b><br/>Recent files &amp; categories</sub></td>
    <td align="center"><img src="assets/image2.png" width="150"/><br/><sub><b>Files</b><br/>Tabs &amp; breadcrumbs</sub></td>
    <td align="center"><img src="assets/image3.png" width="150"/><br/><sub><b>Apps</b><br/>See &amp; extract apps</sub></td>
    <td align="center"><img src="assets/image9.png" width="150"/><br/><sub><b>Drawer</b><br/>Wallet, FTP, Web share</sub></td>
    <td align="center"><img src="assets/image12.png" width="150"/><br/><sub><b>Smart search</b><br/>Search by meaning</sub></td>
    <td align="center"><img src="assets/image10.png" width="150"/><br/><sub><b>Web share</b><br/>QR code &amp; link</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="assets/image4.png" width="150"/><br/><sub><b>Code editor</b><br/>49+ languages</sub></td>
    <td align="center"><img src="assets/image5.png" width="150"/><br/><sub><b>PDF viewer</b><br/>Page bubble</sub></td>
    <td align="center"><img src="assets/image7.png" width="150"/><br/><sub><b>PDF reading</b><br/>Select, search, zoom</sub></td>
    <td align="center"><img src="assets/image11.png" width="150"/><br/><sub><b>Word viewer</b><br/>Opens .docx</sub></td>
    <td align="center"><img src="assets/image6.png" width="150"/><br/><sub><b>Image editor</b><br/>Crop, filters, draw</sub></td>
    <td align="center"><img src="assets/image8.png" width="150"/><br/><sub><b>Terminal</b><br/>Ubuntu inside the app</sub></td>
  </tr>
</table>
</div>

---

## 🚀 Everything it can do

Tap a section to open it.

<details open>
<summary><b>📖 Read almost any file (11 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **Office files** | Word, Excel, PowerPoint and OpenDocument files with first-page folder thumbnails, the optional LibreOffice engine, or the built-in viewer. |
| **Spreadsheets** | XLS, XLSX, ODS, CSV and TSV in a scrollable grid with sheet tabs. |
| **E-books** | EPUB, MOBI, AZW, AZW3, PRC, FB2, RTF and ODT. |
| **Comics** | CBZ, CBR, CB7 and CBT. |
| **DjVu** | Open scanned DjVu documents. |
| **3D models** | Interactive PBR viewport for GLB, glTF, OBJ, STL, PLY, 3MF and OFF with orbit, pan, zoom, auto-rotate, gyro tilt, studio lighting, shadows, animations, material variants and screenshots (on-demand Google Filament). |
| **Markdown** | Clean WebView preview with KaTeX math, syntax-highlighted code blocks, tables, task lists, footnotes, front matter and printing. |
| **HTML** | Preview a page, edit its code, or open a live preview. |
| **LaTeX** | Write and compile LaTeX offline with the on-demand Tectonic engine and automatic package downloads. |
| **Convert to PDF online** | *Optional.* Use your own Convertio key to convert hard-to-open files. |

</details>

<details>
<summary><b>📄 PDF toolkit (13 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **Draw & highlight** | Mark up a PDF with pens and highlights. |
| **Sign** | Draw your signature and place it on a page. |
| **Compress** | Recompress embedded images (120–200 DPI, optional grayscale scan mode) while keeping text and vectors sharp. |
| **Watermark** | Stamp your own text on every page (including non-Latin scripts). |
| **Organize pages** | Reorder, rotate or remove pages. |
| **Split / extract pages** | Pull page ranges into one PDF, one file per range, or one file per page. |
| **Add page numbers** | Left, center or right, top or bottom, with optional "of N" total. |
| **Protect with password** | Save a PDF copy encrypted with AES-256. |
| **Contents & bookmarks** | Browse the PDF's table of contents and persistent page bookmarks. |
| **PDF → images** | Turn pages into pictures. |
| **Images → PDF** | Turn pictures into one PDF. |
| **Merge PDFs** | Join many PDFs into one. |
| **PDF → Markdown** | Export a PDF as Markdown, keeping headings, lists, code fences, tables and OCR for scanned pages. |

</details>

<details>
<summary><b>🎬 Photos, music and video (13 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **Image editor** | Crop, rotate, flip, resize, built-in + ImageMagick SW filters, adjustments, drawing, and multi-format export (`PNG`, `JPG`, `WEBP`, `TIFF`, `BMP`, `GIF`, `TGA`, `JP2`, `ICO`, `PSD`, `QOI`). |
| **Convert images** | Change an image to another format. |
| **Merge images** | Stitch photos into one, side by side or top to bottom. |
| **Merge audio** | Join audio files into one track. |
| **Merge video** | Join video clips into one. |
| **More video formats** | Bundled Media3 + FFmpeg software decoding plays files other players skip. |
| **On-demand LibVLC fallback & diagnostics** | Prompts to download LibVLC if hardware decoding fails (or switch decoders anytime in audio/video players), plus a copyable popup diagnostic dialog on audio playback errors. |
| **On-demand ImageMagick SW fallback** | Downloads `libMagickWand` (`7.1.2-38`) per ABI (~7.2 MB on `arm64-v8a`) on demand to view, thumbnail, convert, and edit specialty formats (`TIFF`, `PSD`, `PSB`, `XCF`, `TGA`, `DDS`, `HDR`, `JP2`, `QOI`, `PPM`, `ICO`, etc.) with multi-layer/page switching, or fall back automatically or by prompt on decode/save errors. |
| **Picture-in-picture** | Keep watching in a small window. |
| **Shuffle & sleep timer** | Shuffle your queue, and let the music stop by itself. |
| **Equalizer** | Shape the sound with your device equalizer (Media3) or LibVLC's 10-band equalizer. Your settings are remembered. |
| **Resume videos** | Videos pick up where you stopped watching. |
| **Audio & subtitle tracks** | Switch audio languages, pick embedded subtitles, and shift external subtitle timing (SRT, VTT, ASS, SSA). |

</details>

<details>
<summary><b>💻 Code and terminal (8 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **Built-in terminal** | A real terminal inside the app. |
| **Ubuntu environment** | A private Ubuntu setup (PRoot) with no root needed. |
| **Termux option** | Prefer Termux? Send commands there instead. |
| **Sessions & keys** | Keep sessions alive, with an on-screen row of special keys. |
| **Run from editor** | Run a script or program straight from the text editor. |
| **Pretty print & unlock prompt** | Format JSON, XML/HTML/SVG, CSS/SCSS/LESS, SQL and brace-style code with configurable indent width, prompting to unlock when in read-only mode. |
| **Code snippets & language autodetect** | Insert common code blocks, auto-detect code languages via shebangs, syntax heuristics and Magika, and switch languages from the info bar. |
| **Smart editing** | Auto-close tags and keep bullet lists going as you type. |

</details>

<details>
<summary><b>🌐 Share and connect (12 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **FTP server** | Password-protected FTP server scoped to your shared folder, with Quick Settings tile and stop notification. |
| **Web share** | Share to any browser on the same Wi-Fi with folder ZIP downloads, folder tree uploads, video streaming, and optional local access-key toggle. |
| **Quick Settings tiles** | Toggle the FTP server and local Web sharing directly from Android Quick Settings. |
| **Internet link** | Make a public link with a secure tunnel ([localhost.run](https://localhost.run)). |
| **QR code** | Scan to open the shared folder. |
| **FTP client** | Browse and manage files on an FTP server. |
| **SFTP client** | Same, over SSH, with Trust-On-First-Use (TOFU) host key verification and read-ahead downloads. |
| **WebDAV client** | Connect to WebDAV and many cloud/NAS tools. |
| **SMB client** | Open Windows and NAS shares (SMB2/3 via `smbj`). |
| **Find SMB servers** | Discovers servers on your Wi-Fi for you. |
| **Connection wizard** | Save servers with Keystore-encrypted passwords (excluded from cloud backups) and per-share network thumbnail toggle. |
| **Remote explorer** | Browse remote folders with opt-in thumbnails (images, PDFs, and range-read video keyframes across FTP, SFTP, WebDAV and SMB), download, upload, create folders and delete. |

</details>

<details>
<summary><b>🔒 Privacy and access (6 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **Private Wallet** | A PIN-locked vault with streaming AES encryption, Zip Slip protection, and automatic cache cleanup on exit. |
| **Folder lock** | Lock a folder with a PIN or swipe pattern and whole-file AES-256-CTR (PBKDF2 + per-file IVs). Lock metadata travels with the folder so locks are automatically recognized even after reinstalling or moving folders. |
| **Encrypted ZIP** | Create ZIP files with an AES-256 password. |
| **Shizuku mode** | See and manage protected folders without full root. |
| **Root mode** | Optional. Never checked on its own at startup. |
| **Permissions & SELinux** | See and edit Linux permissions, owners, SELinux labels and symlinks. |

</details>

<details>
<summary><b>🧠 Smart search (6 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **Search by meaning** | Type *"tax form"* and find files about it, even if the name differs. Runs on your phone (ONNX). |
| **Text in pictures (OCR)** | Find words inside photos and scanned PDFs. |
| **Search inside documents** | Look through the text of your documents, not just their names. |
| **Scoped search & text filter** | Search only the current folder, current + subfolders, or all storage (optionally from a bottom search bar), plus filter the current directory inline. |
| **Smart file detection** | Google's Magika model finds the true type of a file. |
| **Format filters** | Filter results by file type with one tap, including customizable time ranges. |

</details>

<details>
<summary><b>🧰 File tools and automation (11 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **Duplicate finder** | Find copies, see the wasted space, and delete them. |
| **Storage analysis** | See what takes up your space, by category. |
| **Scheduled tasks** | Auto-move or copy files by rule (name pattern), once or on repeat. |
| **Drag & drop** | Drag files to a new place, then choose copy or move. Or set a default so it never asks. |
| **Compare files & folders** | Single-pass multi-folder comparison (`#1`, `#2`, …) with background task mode, pause/resume, session retention, sortable spreadsheet view, and batch actions. |
| **Directory tree view** | Toggle an indented folder tree from the breadcrumb bar, switching between **All folders** and **Browsed** in the current tab. |
| **Deep file info** | Extra details like EXIF data and checksums (MD5, SHA-1, SHA-256, CRC32). |
| **Jump to path** | Type a path and go there. |
| **Compression levels** | Choose from Store, Fastest, Fast, Normal, Maximum or Ultra. |
| **Bottom toolbar** | Move the tabs and toolbar to the bottom for one-hand use. |
| **Custom action bar** | Choose which actions appear when you select files. |

</details>

<details>
<summary><b>📲 Works well with Android (9 features)</b></summary>
<br/>

| Feature | What you get |
|---|---|
| **USB OTG & NTFS** | Browse OS-mounted OTG drives or access **NTFS**, **exFAT**, and **FAT12/16/32** USB flash drives directly (Read/Write) without root. |
| **Storage provider** | Prism shows up in other apps' file pickers. |
| **File picker** | Other apps can use Prism to pick files and folders. |
| **Save to Prism** | Share anything from another app straight into a Prism folder. |
| **Share folders as ZIP** | Send a whole folder as one compressed file. |
| **Split APK installer** | Install `.apks`, `.xapk` and `.apkm` bundles. |
| **Smart "Open with" & `Prism+` labels** | Routes files intelligently by type (reusing open windows per file), exposes viewers like `Prism+ Archive Viewer` and `Prism+ 3D Viewer`, filters by category (including `Archive`), and remembers your app defaults. |
| **Language & app name toggles** | Pick an in-app language independently of your system, and shorten the launcher title (`Prism`, `Files`, `File Explorer`, or `Prism File Explorer`). |
| **First-run guide** | A friendly screen that explains each permission, plus optional auto-open System Files for `Android/data` and `Android/obb`. |

</details>

### ⭐ Big upgrades to existing features

| Area | What got better |
|---|---|
| **PDF viewer** | Rebuilt on Jetpack's PDF viewer with MuPDF tiled annotation rendering across all Android versions and Android 15+ `PlatformPdf` acceleration. |
| **Text editor** | From 4 languages to 49+ with colored syntax, multi-language pretty printing (with read-only unlock prompt), Magika/heuristic language autodetect, searchable language picker, and optional always-read-only mode. |
| **Archives** | Powered by 7-Zip: 7z, RAR, TAR and more. Multi-part archives, encrypted archive browsing, copy/move inside archives, and direct `Prism+ Archive Viewer` entry in "Open with". |
| **3D model viewer** | Interactive edge-to-edge PBR viewer for `.glb`, `.gltf`, `.obj`, `.stl`, `.ply`, `.3mf` and `.off` with camera presets, studio lighting controls, animations, variants and gallery screenshot capture. |
| **Recycle Bin** | Restore files to their *original* place, auto-empty after a chosen retention period, or disable permanently in Settings. |
| **Video player** | Speed control, brightness and volume gestures, resume playback, audio/subtitle track picker, subtitle timing shift, delete from the viewer, and optional on-demand LibVLC fallback. |
| **Audio player** | Play queue, working device equalizer, clean FLAC playback, notification player, foreground service background playback, popup error diagnostics, and optional on-demand LibVLC fallback. |
| **Image viewer** | Smoother swiping, static & animated `.jxl` / `.avif` / `.heif` support, optional on-demand ImageMagick SW fallback & multi-page/layer switcher (`TIFF`, `PSD`, `TGA`, `HDR`, `JP2`, `QOI`, etc.), delete from the viewer, and advances to the next photo after deleting. |
| **Home screen** | Reorder the dashboard, customize pinned file tiles (icons, colors, rename, add by path), and toggle Material You vs Prism blue palette. |
| **Search** | SQLite FTS4 filename index for instant hits, scoped folder search, filter-aware Select All, and cached In-Content search listing every match. |
| **Checksums** | Now with a progress bar and faster head+tail duplicate partial hashing. |
| **Navigation** | Side drawer with reorderable tabs/bookmarks, 3-way tab-close focus, unlimited filename wrapping, swipe gestures, automatic folder refresh, and a landscape toolbar. |
| **Speed** | Parallel large-folder listing, Office & PDF first-page thumbnails, range-read remote video thumbnails, icon caching, and baseline profiles for smoother scrolling. |

---

## 🆚 What's new compared to the original

Compared with [Raival-e/Prism-File-Explorer](https://github.com/Raival-e/Prism-File-Explorer) (v1.3.2):

| | Original v1.3.2 | **Prism + (v2.7+)** |
|---|:---:|:---:|
| New features | — | **88** |
| Big upgrades | — | **13** |
| Built-in viewers | 5 | **15** |
| Screens (activities) | 9 | **25** |
| Background services & tiles | 1 | **8** |
| Code modules | 2 | **7** |
| Kotlin/Java source files | 204 | **542** |
| Lines of code | ~31,000 | **~173,000** |
| Text-editor languages | 4 | **49+** |
| Text strings (for translation) | 454 | **897** |

*Counts come from comparing the two code bases. A "feature" is something new you can see and use. A "big upgrade" is a feature that already existed but changed a lot.*

---

## 📚 Supported file types

| Type | Formats |
|---|---|
| **Documents** | PDF, DOC, DOCX, ODT, RTF, PPT, PPTX, ODP |
| **Spreadsheets** | XLS, XLSX, XLSM, ODS, CSV, TSV |
| **E-books & comics** | EPUB, MOBI, AZW, AZW3, PRC, FB2, DjVu, CBZ, CBR, CB7, CBT |
| **3D models** | GLB, glTF, OBJ (+MTL), STL, PLY, 3MF, OFF |
| **Code & text** | 49+ languages, plus Markdown, LaTeX, HTML, JSON, XML/NZB, YAML, logs |
| **Archives** | ZIP, 7Z, RAR, TAR, GZ, BZ2, XZ, ISO and more |
| **Media** | JPEG, PNG, GIF, WebP, SVG, JXL, AVIF, HEIF, MP4, MKV, MOV, MP3, FLAC, WAV, OGG and more |
| **Apps** | APK, APKS, XAPK, APKM |

---

## 🛡️ Permissions, explained simply

| Permission | Why the app asks |
|---|---|
| **All files access** | To show and manage every file on your phone. This is what a file manager does. |
| **Internet / Wi-Fi state** | For FTP, Web share, remote servers and optional downloads (see FAQ). |
| **Notifications & foreground service** | To show progress and keep servers or the terminal running. |
| **Install packages** | To install APK files you choose. |
| **See installed apps** | To list your apps and show "Open with" choices. |
| **Shizuku** | Only if you turn on Shizuku mode. |
| **USB device access** | Only when you connect a USB OTG flash drive for direct NTFS/exFAT/FAT access. |
| **Run Termux commands** | Only if you pick Termux as your terminal. |

Root access is **opt-in** and is never checked automatically at startup.

---

## ❓ FAQ

<details>
<summary><b>Is it free? Are there ads?</b></summary>
<br/>
Free and open source under GPLv3. The code includes no ad or tracking libraries — you can check <code>app/build.gradle.kts</code>.
</details>

<details>
<summary><b>Does it need root?</b></summary>
<br/>
No. Root and Shizuku are optional extras for protected folders.
</details>

<details>
<summary><b>What uses the internet?</b></summary>
<br/>
Only features you choose to use: Web share and its public link, FTP/SFTP/WebDAV/SMB connections, optional on-demand engines (Office engine ~45 MB, LibVLC fallback ~24 MB on arm64, Filament 3D engine ~3 MB on arm64, ImageMagick SW fallback ~7.2 MB on arm64), the smart-search model (~23 MB, or ~90 MB for the full one), the Ubuntu terminal setup, and optional Convertio cloud conversion. Searching and OCR run on your device.
</details>

<details>
<summary><b>How safe is the Private Wallet?</b></summary>
<br/>
It locks files behind a PIN and encrypts them with streaming AES. Keep a backup elsewhere: if you forget the PIN or uninstall the app, files inside the app's private vault cannot be recovered. For files in regular storage folders, <b>Folder lock</b> stores non-secret lock metadata in the folder so locks remain recognizable across reinstalls.
</details>

<details>
<summary><b>Is the public Web share link private?</b></summary>
<br/>
Public tunnel links always require the access key shown in the link and QR code. On local Wi-Fi, you can choose whether to require the key via the <b>Disable key for offline web sharing</b> toggle. Share only what you want to share, and tap <b>Stop Tunnel</b> when you finish.
</details>

<details>
<summary><b>Why does Play Protect or my antivirus warn me?</b></summary>
<br/>
Some power tools look unusual to scanners. The <b>Linux terminal (PRoot)</b> may get a "dual-use" label, the same class of tool as Termux — it is not a root exploit. <b>Split-APK install</b> signs the merged APK on your phone with its own app-only key. The <b>internet tunnel</b> creates its own SSH key on your device. The app is installed from GitHub, not the Play Store, so scanners know it less well.
</details>

<details>
<summary><b>Office, 3D models, LibVLC or ImageMagick ask for an extra download. Why?</b></summary>
<br/>
To keep the base APK compact, heavy native engines are downloaded on demand per device ABI and verified by SHA-256 before loading: <b>LibreOffice</b> (64/32-bit ARM only; skipped files fall back to the built-in viewer), <b>LibVLC</b> (arm64, armv7, x86_64; optional fallback decoder when Media3 hardware decoding fails or is toggled manually), <b>ImageMagick</b> (`libMagickWand`, arm64, armv7, x86_64; optional software fallback for specialty/multi-layer images, SW filters, and format conversion), and <b>Google Filament</b> (arm64, armv7, x86_64) for hardware-accelerated 3D rendering. You can install, configure policies, or remove them anytime in <b>Preferences → Behavior</b>.
</details>

<details>
<summary><b>Which languages is the app in?</b></summary>
<br/>
English, Spanish, French, Persian, Polish, Portuguese (Brazil), Russian, Turkish and Chinese.
</details>

---

## 🔨 Build it yourself

**You need:** JDK 21, Android SDK 37, NDK `28.2.13676358` and Git.

```bash
# 1. Get the code
git clone https://github.com/techflyers/Prism-File-Explorer.git
cd Prism-File-Explorer

# 2. Build a debug APK
./gradlew assembleDebug

# 3. Or build the optimized release (arm64-v8a by default; pass -Pabis=all for all ABIs + universal)
./gradlew assembleRelease
./gradlew assembleRelease -Pabis=all
```

Find your APKs in `app/build/outputs/apk/debug/` or `app/build/outputs/apk/release/`.

To sign release builds with your own key, add these lines to `local.properties`:

```properties
signing.storeFilePath=/path/to/your.keystore
signing.storePassword=...
signing.keyAlias=...
signing.keyPassword=...
```

Without them, release builds use the debug key.

---

## 🧱 Built with

| Tech | Used for | Version |
|---|---|---|
| **Kotlin** | Language | 2.5.0 |
| **Jetpack Compose** (Material 3) | User interface | BOM 2026.12.00 |
| **Android Gradle Plugin** | Build | 9.5.3 |
| **Media3 / ExoPlayer** + FFmpeg ext. · **LibVLC** | Video and audio (LibVLC on demand) | 1.11.1 · 3.7.8 |
| **Google Filament** | 3D PBR viewer (on demand) | 1.82.0 |
| **androidx.pdf** · **MuPDF** | PDF viewing and editing | 1.0.0-beta01 · 1.28.5 |
| **Sora Editor** | Code editor | 0.23.6 |
| **commonmark-java** + KaTeX, highlight.js | Markdown and math | 0.33.0 |
| **ONNX Runtime** · **ML Kit** | Smart search · OCR | 1.23.2 · 16.0.1 |
| **7-Zip** · **zip4j** · **Commons Compress** | Native archive engine & compression | bundled · 2.11.6 · 1.28.0 |
| **SSHJ** · **smbj** · **Commons Net** | SFTP/SSH · SMB · FTP | 0.41.2 · 0.15.0 · 3.13.0 |
| **Shizuku** | Privileged access | 13.1.5 |
| **Tectonic** | Offline LaTeX (on demand) | 0.16.9 |
| **Coil 3** | Images and thumbnails | 3.6.3 |
| **ImageMagick** | SW image decode, edit & convert fallback | 7.1.2-38 |
| **libntfs-3g** · **FatFs** (`:usb-fs`) | Userspace USB OTG NTFS/exFAT/FAT32 | 2026.11.30 · R0.16 |

<details>
<summary><b>📂 Project layout</b></summary>
<br/>

```
Prism-File-Explorer/
├── app/                 Main app (screens, viewers, tools, servers)
├── usb-fs/              Userspace USB OTG SCSI + NTFS/exFAT/FAT native engine
├── terminal-emulator/   Terminal engine
├── terminal-view/       Terminal screen
├── proot/               Ubuntu environment support
├── link2symlink/        Symlink helper for the terminal
├── baselineProfile/     Startup speed profile
├── scripts/             Native build helper scripts (MuPDF slim AAR)
├── assets/              Logo and screenshots
└── fastlane/            Store text and images
```

</details>

---

## 🤝 Contribute

Bug reports, ideas and pull requests are welcome.

1. **Fork** this repo
2. **Create** a branch: `git checkout -b feature/my-idea`
3. **Commit** your changes: `git commit -m "Add my idea"`
4. **Push**: `git push origin feature/my-idea`
5. **Open** a Pull Request

Please follow Kotlin coding conventions and write clear commit messages. Found a bug? [Open an issue](https://github.com/techflyers/Prism-File-Explorer/issues).

---

## 🙏 Credits

Prism + stands on the shoulders of great open-source work:

- **[Raival-e](https://github.com/Raival-e/Prism-File-Explorer)** — created the original Prism File Explorer.
- **[jibon-k](https://github.com/jibon-k/PrismFM)** — PrismFM fork improvements (MuPDF, PDF toolkit, Markdown KaTeX, security hardening, media, search indexing, and `smbj`).
- **[NFile](https://github.com/Senzme/NFile)** — inspiration for the Private Wallet, FTP server and Web sharing.
- **[Xed-Editor](https://github.com/Xed-Editor/Xed-Editor)** — terminal and Ubuntu packages.
- **[LibreOffice-Lite](https://github.com/vasuki-re/LibreOffice-Lite)** — the optional Office engine (MPL-2.0).
- **[7-Zip](https://www.7-zip.org/) / [p7zip](https://github.com/p7zip-project/p7zip)** — bundled native `lib7za.so` binary powering archive extraction, creation, and multi-part split archives.
- **[MuPDF](https://mupdf.com/)** — PDF editing, annotation rendering, compression and text fallback, bundled as a slim PDF-only build (AGPL-3.0; rebuild it with `scripts/build-mupdf-slim.sh`).
- **[NTFS-3G](https://github.com/tuxera/ntfs-3g)** & **[FatFs](http://elm-chan.org/fsw/ff/)** — userspace NTFS, exFAT and FAT12/16/32 support over USB OTG (`:usb-fs`).
- **[Google Filament](https://github.com/google/filament)** — on-demand 3D PBR rendering engine.
- **[VideoLAN LibVLC](https://www.videolan.org/vlc/libvlc.html)** — optional on-demand fallback audio/video decoder.
- **[ImageMagick](https://imagemagick.org/)** / **[Android-ImageMagick7](https://github.com/MolotovCherry/Android-ImageMagick7)** — optional on-demand software image viewer, editor, and converter fallback (`libMagickWand`).
- **[Tectonic](https://tectonic-typesetting.github.io/)** — optional on-demand offline LaTeX-to-PDF compiler.
- **[Shizuku](https://github.com/RikkaApps/Shizuku)**, **[Sora Editor](https://github.com/Rosemoe/sora-editor)**, **[Magika](https://github.com/google/magika)** and every library in the table above.

---

## 📄 License

Licensed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE) for the full text.

```
Prism File Explorer + — a feature-rich Android file manager
Copyright (C) 2024 techflyers and contributors

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
```

<div align="center">

### ⭐ If Prism + helps you, please give it a star!

[![Star History](https://img.shields.io/github/stars/techflyers/Prism-File-Explorer?style=social)](https://github.com/techflyers/Prism-File-Explorer/stargazers)

</div>