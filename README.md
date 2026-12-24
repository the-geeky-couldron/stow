<p align="center">
  <img src="docs/media/stow-hero-banner.png" alt="Stow — Offline Whole-Phone Backup for Android, Windows, macOS, and Linux" width="100%" />
</p>

# Stow

<p align="center">
  <a href="https://github.com/the-geeky-couldron/stow/releases/latest">
    <img src="https://img.shields.io/github/v/release/the-geeky-couldron/stow?style=for-the-badge&color=165B52&label=Latest%20Release" alt="Latest Release" />
  </a>
  <a href="https://github.com/the-geeky-couldron/stow/releases">
    <img src="https://img.shields.io/github/downloads/the-geeky-couldron/stow/total?style=for-the-badge&color=165B52&label=Downloads" alt="Downloads" />
  </a>
  <a href="https://github.com/the-geeky-couldron/stow/actions/workflows/build-and-release.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/the-geeky-couldron/stow/build-and-release.yml?style=for-the-badge&label=CI%20Builds" alt="Build Status" />
  </a>
  <img src="https://img.shields.io/badge/Android-API%2026--35%20(8.0--16)-165B52?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0 to 16" />
  <img src="https://img.shields.io/badge/Desktop-macOS%20%C2%B7%20Windows%20%C2%B7%20Linux-9A5508?style=for-the-badge" alt="macOS Windows Linux" />
</p>

<p align="center">
  <strong>Private, zero-cloud, SHA-256 verified whole-phone backup &amp; restore for Android.</strong><br/>
  Back up to a <strong>USB-C drive</strong>, <strong>microSD card</strong>, or <strong>MacBook / Windows / Linux computer</strong>—with zero phone temp space, smart compression, Play Store Split-APK support, and byte-level disconnect resume.
</p>

<p align="center">
  <a href="#downloads">Downloads</a> &nbsp;·&nbsp;
  <a href="#product-walkthrough">Walkthrough</a> &nbsp;·&nbsp;
  <a href="#android--desktop-interface">Screenshots</a> &nbsp;·&nbsp;
  <a href="#zero-staging-smart-compression--resumable-engine">Architecture</a> &nbsp;·&nbsp;
  <a href="#what-gets-backed-up--restored">Coverage</a> &nbsp;·&nbsp;
  <a href="#quick-start">Quick Start</a> &nbsp;·&nbsp;
  <a href="#building-from-source">Build</a>
</p>

---

## Product Walkthrough

<p align="center">
  <img src="docs/media/stow-walkthrough.gif" alt="Stow Animated Walkthrough — Offline Android Backup, Zero-Staging USB-C Compression, and Multi-Platform Restore" width="90%" />
</p>

<p align="center">
  <sub>Rendered with Remotion · <a href="docs/media/stow-showcase-full.mp4">Full 21s HD Showcase MP4 (1.1 MB)</a> · <a href="docs/media/stow-promo.mp4">Quick 10s HD MP4</a> · Source in <code>promo-video/</code></sub>
</p>

---

## Downloads

Grab the latest signed installers from **[GitHub Releases](https://github.com/the-geeky-couldron/stow/releases/latest)**. Both the **Android app** and **Desktop apps** include a built-in **In-App Updater** that checks GitHub Releases automatically and prompts you whenever a new version ships.

| Platform | Architecture / Format | Notes |
|---|---|---|
| **Android** | `Stow-Android-v*.apk` | Permanently signed (v2 + v3 RSA-2048), Android 8.0–16 (API 26–35) |
| **macOS** | `Stow-Desktop-mac-arm64-*.dmg` · `x64-*.dmg` | Apple Silicon (`M1–M4`) & Intel `.dmg` and `.zip` |
| **Windows** | `Stow-Desktop-Windows-Setup-x64-*.exe` · `Portable-*.exe` | NSIS installer + zero-install portable `.exe` |
| **Linux** | `Stow-*-x86_64.AppImage` (`.zsync` included) · `Stow-*-amd64.deb` | Modern AppImage with embedded `AppImageUpdate` (`gh-releases-zsync`) + Debian/Ubuntu `.deb` |
| **Checksums** | `SHA256SUMS.txt` | Cryptographic verification for every release artifact |

---

## Android & Desktop Interface

Designed in Stow's **Archival Conservation Ledger** system (native Jetpack Compose Material Design 3 — cotton-linen light theme, basalt-slate dark theme, opt-in Material You Dynamic Color, 1.3× font-scale support, and adaptive tablet `NavigationRail`). See [`DESIGN.md`](DESIGN.md) and [`PRODUCT.md`](PRODUCT.md).

<p align="center">
  <img src="docs/media/stow-screens-showcase.png" alt="Stow Android Screenshots — Light Ledger, Basalt Dark Theme, USB-C & Wi-Fi QR Link, Settings" width="100%" />
</p>

### Cross-Platform USB-C Desktop Companion (`macOS · Windows · Linux`)

Connect your Android phone over a standard **USB-C cable**—no Wi-Fi required, no macOS MTP issues, and live percentage + `GB / GB` + `MB/s` + `ETA` telemetry on both your computer and your phone screen.

<p align="center">
  <img src="docs/media/stow-desktop-preview.png" alt="Stow Desktop Companion App for macOS, Windows, and Linux" width="96%" />
</p>

<details>
<summary><strong>View Android Tablet Adaptive Layout (NavigationRail)</strong></summary>
<br/>
<p align="center">
  <img src="docs/media/stow-tablet.png" alt="Stow Tablet Adaptive Material 3 Layout with NavigationRail" width="70%" />
</p>
</details>

---

## Zero-Staging Smart Compression & Resumable Engine

<p align="center">
  <img src="docs/media/stow-architecture.png" alt="Stow Zero-Staging Smart Compression and Byte-Resumable Architecture" width="100%" />
</p>

- **Zero temp space on your phone:** Even if your phone has less than 500 MB free, Stow never stages a giant `.zip` locally—files stream through a 64 KB RAM buffer directly onto your USB-C drive, microSD card, SMB/SFTP share, or laptop.
- **Smart Compression:** Automatically applies `DEFLATE` to compressible files (Documents, PDFs, Contacts `.vcf`, SMS `.json`/`.xml`, Call Logs, Calendar `.ics`, logs, code, raw audio) while passing already-compressed photos/videos/APKs (`.jpg`, `.heic`, `.mp4`, `.m4a`, `.apk`) as `STORED` entries at full wire speed. *(Optional **Compress all files** mode available in Settings.)*
- **Disconnect-Proof Byte Resume:** If a USB-C cable bumps loose at 62% of a 35 GB transfer, Stow checkpoints every completed file and resumes partial multi-GB files at their exact byte offset (HTTP `Range` for backups, `.stowpart` byte-offset append for restores) the moment you reconnect.
- **Optional AES-256-GCM Encryption:** Toggle vault encryption independently of packaging (`Zip`, `Zip · Lock`, `Mirror`, or `Mirror · Lock`) using PBKDF2-HMAC-SHA256 + `STOW1` authenticated streaming envelopes.
- **One-Tap Restored Files Cleanup:** Every file Stow writes during a restore is tracked in a dedicated Room ledger (`restored_files`) so you can delete all restored files from your phone at once—from Android, Desktop, or Browser Portal—without touching newly taken photos or your backups.

---

## What Gets Backed Up & Restored

| Category | Backup Format | Restore Behavior on Phone |
|---|---|---|
| **Photos & Videos** | Original files (`DCIM`, `Pictures`, `Movies`) | Restored to original folders with **original `lastModified` timestamps** + Android MediaScanner indexing |
| **Documents & Downloads** | Original files (`Documents`, `Download`) | Restored to original paths with conflict handling (`Skip existing`, `Overwrite`, `Keep both`) |
| **Audio & Recordings** | Original files (`Music`, `Recordings`, `Podcasts`) | Restored to original paths + MediaScanner indexing |
| **Custom Folders** | Any extra internal storage folder (WhatsApp, Telegram, etc.) | Restored to exact folder structure |
| **Contacts** | Standard vCard 3.0 (`.vcf`) with photos, addresses, dates, notes and labels | Imported directly into Android Contacts with duplicate detection |
| **Call Logs** | Structured JSON & CSV | Imported directly into Android Call Log (`WRITE_CALL_LOG`) with deduplication |
| **Calendar Events** | Standard iCalendar (`.ics`) with repeats, all-day events and reminders | Imported directly into Android Calendar with deduplication; a calendar is created if the phone has none |
| **Installed Apps (APKs)** | Universal `.apk` **and** Play Store Split-APK bundles (`*.apks/`) | Staged in `Download/StowRestoredApks/` and installed atomically via Android's native `PackageInstaller.Session` |
| **SMS & MMS** | Readable JSON & XML transcripts, plus MMS pictures and other attachments | Restored to `Documents/StowRestored/`, then put back into your messaging app with **Set up this phone** |

> **Honest non-root Android boundary:** Private `/data/data/<package>` app databases remain sandboxed by Android on non-rooted devices. Stow transparently backs up user APKs (including all split APKs) plus shared app media/folders without claiming root-only private state cloning.

---

## Quick Start

### 1. Back up to a USB-C Drive or microSD Card
1. Install **`Stow-Android-v*.apk`** from [Releases](https://github.com/the-geeky-couldron/stow/releases/latest).
2. Grant **All Files Access** and data permissions on Stow's home screen.
3. Plug in a USB-C drive or insert a microSD card → tap the **USB-C** or **microSD** target card to grant persistent folder access → tap **Back up now**.

### 2. Back up or Restore with a MacBook, Windows, or Linux Computer (USB-C Cable)
1. Install **Stow Desktop** for your OS from [Releases](https://github.com/the-geeky-couldron/stow/releases/latest) (requires `adb` on your computer and **USB Debugging** enabled on Android).
2. Connect your phone via USB-C cable → open **Stow Desktop** → click **Connect over USB-C** → enter the 6-digit PIN displayed in Stow on your phone.
3. Use **Back up phone**, **Restore to phone** (drag & drop a `.zip` or `.stow.enc`) or **Phone cleanup**. **Check archive** opens and verifies a `.zip` without the phone.

### 3. Back up via Local Wi-Fi Browser Portal or SMB / SFTP
- **Zero-install browser portal:** Open **Destination** in Stow → turn on **Computer Link** → scan the QR code or open the LAN URL in any browser to download smart-compressed backups or upload a backup to restore.
- **Direct NAS / Shared Folder:** Open **Destination → Add folder** to configure **SMB2/3** (macOS File Sharing, Windows SMB, Linux Samba) or **SFTP** with live connection testing and optional `WorkManager` schedules.

### 4. Lightweight CLI Companion (`desktop/`)
Prefer Terminal with zero npm installs? Use the zero-dependency Node 18+ bridge:
```bash
node desktop/stow-bridge.mjs backup --out ~/Backups/Stow
node desktop/stow-bridge.mjs restore ~/Backups/Stow/<archive>.zip
node desktop/stow-bridge.mjs delete-restored
node desktop/stow-bridge.mjs web
```

---

## Building from Source

### Android App (`app/`)
Requires JDK 17 and Android SDK 35:
```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
To build a signed release APK locally, place `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` in `~/.stow-signing/signing.properties` (or pass `ANDROID_KEYSTORE_*` env vars) and run `./gradlew assembleRelease`.

### Desktop App (`desktop-app/`)
Written in Rust with [Tauri 2](https://v2.tauri.app/start/prerequisites/). Requires stable Rust and Node.js 20+ (Node only runs the build tool and page tests). On Linux, install the libraries first:
```bash
sudo apt install libwebkit2gtk-4.1-dev librsvg2-dev libxdo-dev libssl-dev
```
```bash
cd desktop-app
npm ci
npm run dev          # Run the app
npm run build        # Build installers for this computer
npm test             # Check the page and all languages
cargo test -p stow-core
```
`core/` holds the transfer, archive and update code, `src-tauri/` the window, and `ui/` the page.

### Languages
Stow comes in 16 languages: English, Chinese (Simplified), Hindi, Spanish, Arabic, French, Bengali, Portuguese (Brazil), Russian, Indonesian, Urdu, German, Japanese, Marathi, Vietnamese and Italian.

**Help translate:** apart from English, the texts were translated by machine and haven't been checked by native speakers yet. If something reads badly, please open an issue or edit it directly:
- Android and browser page: `app/src/main/res/values-<language>/strings.xml`
- Desktop: `desktop-app/ui/locales/<language>.json`

Texts about deleting, encrypting and restoring matter most. Keep placeholders such as `%1$s` and `{size}`; the tests check them. Folder names, manifests and the typed word `DELETE` stay in English, so backups work in every language.

### Promotional Media & Walkthrough Video (`promo-video/`)
All banners, showcase graphics, architecture diagrams, and the animated walkthrough GIF/MP4 are authored declaratively in React with **[Remotion](https://www.remotion.dev/)**:
```bash
cd promo-video
npm install
npm run dev                                                          # Preview in Remotion Studio
npx remotion still HeroBanner ../docs/media/stow-hero-banner.png     # Re-render hero banner
npx remotion render StowWalkthroughGif ../docs/media/stow-walkthrough.gif --codec=gif --scale=0.65
npx remotion render StowWalkthrough ../docs/media/stow-promo.mp4 --codec=h264
```

---

## Repository Structure

```text
├── app/                     # Native Android app (Kotlin, Jetpack Compose M3, Room, WorkManager)
├── desktop-app/             # Desktop app in Rust with Tauri 2 (macOS, Windows, Linux)
├── desktop/                 # Zero-dependency Node CLI USB-C companion & macOS launcher
├── promo-video/             # Remotion 4 video, GIF, and promotional showcase compositions
├── docs/media/              # Rendered README hero banner, screenshots, architecture, GIF & MP4
├── .github/workflows/       # GitHub Actions CI/CD (signed Android APK + Win/Mac/Linux releases)
├── CHANGELOG.md             # Release notes, published with each version
├── PRODUCT.md               # Durable product specification
└── DESIGN.md                # Archival Conservation Ledger Material 3 design system
```
