# Stow

**Offline, verifiable whole-phone backup & restore for Android** — back up photos, videos, documents, downloads, custom folders, contacts, SMS, call logs, calendar events, and user APKs directly to a **USB-C drive**, **microSD card**, or **Windows / macOS / Linux computer** with **zero-staging smart compression**, **SHA-256 verification**, and optional **AES-256-GCM encryption**.

---

## Highlights

- **Disconnect-proof resumable backup & restore:** If a USB-C cable, USB drive, microSD card, or Wi-Fi connection disconnects mid-transfer, Stow checkpoints every completed file and resumes partially transferred multi-GB files from their exact byte offset (HTTP `Range` for backups, `.stowpart` byte-offset resume for restores) when reconnected.
- **Zero-staging smart compression:** Streams phone files through a 64 KB RAM buffer straight into a single compressed `.zip` (or encrypted `.stow.enc`) archive on the destination—using **0 MB of temporary archive space on your phone** and only **1× space on the target**. Compresses documents, contacts, SMS, logs, and text with `DEFLATE` while passing already-compressed photos/videos/APKs as `STORED` entries at full speed.
- **All three physical destinations:**
  - **USB-C OTG Drives & microSD Cards:** Persisted Android Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`) streaming read/write with hot-plug volume detection.
  - **Computer over USB-C Cable (MacBook, Windows, Linux):** Native **Stow Desktop** app (`desktop-app/`) and zero-dependency CLI (`desktop/stow-bridge.mjs`) using a direct `adb forward` USB-C tunnel—no Wi-Fi required, no macOS MTP issues.
  - **Computer over Local Wi-Fi / SMB / SFTP:** Built-in PIN-protected browser portal with QR code (backup + upload-to-restore) plus direct SMB2/3 and SFTP folder push.
- **Complete, accurate phone restore:**
  - Live percentage (`%`), byte progress (`GB / GB`), `MB/s` speed, and `ETA` across USB, microSD, ZIP, and laptop USB-C restores.
  - Preserves original `lastModified` photo/document timestamps and runs Android MediaScanner indexing.
  - Deduplicated native restore for **Contacts** (`.vcf`), **Call Logs** (`WRITE_CALL_LOG`), and **Calendar Events** (`.ics`), plus one-tap **APK** installer staging and readable SMS exports (`Documents/StowRestored/`).
  - **Delete All Restored Files at Once:** Tracks every file restored by Stow in Room so you can clean up all restored files in one tap (from Android, Desktop app, or Browser Portal) without touching newly created files or your backups.
- **Archival Conservation Ledger UI:** Native Jetpack Compose Material Design 3 with unbleached cotton-linen light theme, basalt-slate dark theme, optional Material You Dynamic Color, 1.3× font-scale support, and adaptive phone `NavigationBar` / tablet `NavigationRail`. See [`DESIGN.md`](DESIGN.md) and [`PRODUCT.md`](PRODUCT.md).

---

## Downloads (GitHub Releases)

Every tagged release (`v*`) automatically builds and attaches:
- **Android:** `Stow-Android-debug.apk` (installable directly via sideload / `adb install`) and `Stow-Android-release-unsigned.apk`
- **macOS (Apple Silicon & Intel):** `Stow-Desktop-mac-arm64-*.dmg`, `Stow-Desktop-mac-x64-*.dmg`
- **Windows:** `Stow-Desktop-Windows-Setup-x64-*.exe` and `Stow-Desktop-Windows-Portable-x64-*.exe`
- **Linux:** `Stow-Desktop-linux-x64-*.AppImage` and `Stow-Desktop-linux-x64-*.deb`
- **Integrity Checksums:** `SHA256SUMS.txt`

---

## Building from Source

### Android App (`app/`)
Requires JDK 17 and Android SDK 35:
```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Desktop App (`desktop-app/`)
Requires Node.js 20+:
```bash
cd desktop-app
npm ci
npm start            # Run locally
npm run dist:mac     # Build macOS .dmg & .zip
npm run dist:win     # Build Windows Setup & Portable .exe
npm run dist:linux   # Build Linux .AppImage & .deb
```

### Lightweight CLI Companion (`desktop/`)
Zero external dependencies (Node 18+ and `adb`):
```bash
node desktop/stow-bridge.mjs backup --out ~/Backups/Stow
node desktop/stow-bridge.mjs restore ~/Backups/Stow/<archive>.zip
node desktop/stow-bridge.mjs delete-restored
node desktop/stow-bridge.mjs web
```

---

## Repository Structure

```text
├── app/                     # Native Android app (Kotlin, Jetpack Compose M3, Room, WorkManager)
├── desktop-app/             # Cross-platform Electron GUI app (Windows, macOS, Linux)
├── desktop/                 # Zero-dependency Node CLI companion & macOS launcher
├── .github/workflows/       # GitHub Actions CI/CD for Android + Win/Mac/Linux builds & releases
├── PRODUCT.md               # Durable product specification
└── DESIGN.md                # Archival Conservation Ledger Material 3 design system
```
