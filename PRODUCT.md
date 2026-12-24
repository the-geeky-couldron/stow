# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack

Kotlin + Jetpack Compose with Material Design 3 (native Android, minSdk 26, targetSdk 35). Local storage via Storage Access Framework (SAF), StorageManager, MediaStore, and All Files Access (`MANAGE_EXTERNAL_STORAGE`). Background execution via Foreground Service (`dataSync`) and WorkManager; backup catalog and verification index in Room (SQLite); local Wi-Fi web portal via embedded HTTP server; computer folder push via SMB2/3 and SFTP; optional AES-256-GCM encryption via Android/JVM cryptography.

## Users

Android phone and tablet owners who want complete, private, offline backups of their device without relying on paid cloud subscriptions or vendor lock-in. They reach the app before upgrading, repairing, or factory-resetting a phone, or on a recurring routine (weekly/monthly) to keep a verified local copy of their personal data safe.

## Product Purpose

Back up an entire non-rooted Android device—photos, videos, documents, downloads, custom internal-storage folders, contacts, SMS/MMS messages, call logs, calendar events, and installed user APKs—to a connected USB-OTG drive, a microSD card, or a computer (Mac, Windows, or Linux), and reliably browse, verify, and selectively or fully restore from those backups. Success means the user knows with certainty what is backed up, where it lives, how current it is, and that every file passed integrity verification.

## Positioning

Local-first, zero-cloud, verifiable whole-phone backup across all three physical destinations (USB-OTG, microSD, and Computer via both zero-install Wi-Fi web portal and SMB/SFTP folder push) in one cohesive native Android app. Backups default to an open, human-browseable folder mirror paired with a SHA-256 manifest—so users can open their files directly on any computer without needing proprietary software—with optional AES-256-GCM vault encryption when privacy on removable media matters.

## Operating Context

- **Destinations:**
  - **USB-OTG drives:** USB-C flash drives and external SSDs plugged directly into the phone, granted via Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`) with persisted URI permissions and hot-plug detection via `StorageManager`.
  - **microSD cards:** Removable SD volumes detected via `StorageManager` and written via SAF tree URIs.
  - **Computers (Mac, Windows, Linux):**
    1. **Local Wi-Fi Web Portal:** Phone starts a local network server and displays a QR code, LAN URL, and one-time PIN so the user can open a browser on any computer on the same Wi-Fi (or USB-tethered network) to browse categories, download a full or selective ZIP/archive, or pull a manifest-guided sync.
    2. **Direct Shared Folder Push (SMB2/3 & SFTP):** Phone connects directly to a shared folder on macOS File Sharing, Windows SMB, Linux Samba, or SSH/SFTP server to run incremental or full backups.
- **Long-running reliability:** Multi-gigabyte backups must survive screen lock and app switching via an Android Foreground Service with live notification progress, pause/resume/cancel controls, incremental change detection, and clear handling of disconnected drives, low destination storage, or interrupted Wi-Fi.
- **Permissions context:** Personal/sideloaded distribution supporting `MANAGE_EXTERNAL_STORAGE` (All Files Access), `READ_CONTACTS`, `READ_SMS`, `READ_CALL_LOG`, `READ_CALENDAR`, `QUERY_ALL_PACKAGES`, `POST_NOTIFICATIONS`, and SAF document trees, with graceful degradation if the user denies optional categories (e.g., skipping SMS while still backing up files and photos).

## Capabilities and Constraints

- **Included data categories:** Photos & Videos (DCIM, Pictures, Movies, Screenshots), Documents & Downloads (PDF, Office, archives, user documents), Audio & Recordings, Custom Folders (any folder on internal storage), Contacts (vCard `.vcf`), SMS & MMS Messages (JSON/XML export with attachments), Call Logs (JSON/CSV export), Calendar Events (iCalendar `.ics`), and Installed Apps (APK copies + installed package inventory).
- **Non-root boundary:** Private `/data/data/<package>` app databases cannot be read on stock non-rooted Android; the app must be transparent about this boundary (backing up user APKs and shared app media/folders, never claiming full private app-state cloning).
- **Incremental & verified engine:** Content catalog tracks relative path, size, last-modified timestamp, and SHA-256 digest per backup snapshot (`manifest.json`), copying only changed/new files on subsequent runs unless a fresh full snapshot is requested.
- **Format modes:** Plain browseable folder mirror (default, directly readable on any computer) or optional passphrase-protected AES-256-GCM encrypted vault per backup profile.
- **Restore flow:** Inspect snapshots from USB-OTG, microSD, or SMB/SFTP/imported backup folder, verify checksums before restore, and restore all or selected categories back to the device (files, contacts, calendar, call logs). A guided "Set up this phone" screen covers a new or wiped phone, including putting SMS/MMS back while Stow temporarily holds the messaging-app role, and importing SMS Backup & Restore and SMS Import / Export files. What Android keeps private is listed as a checklist, never glossed over.
- **Scheduling & reminders:** Optional scheduled/automatic incremental backup via WorkManager (e.g., when charging on trusted Wi-Fi for SMB/SFTP, or reminder notification to plug in a USB drive).
- **Device classes:** Responsive Material 3 layout supporting Android phones (compact width with NavigationBar) and tablets/foldables (expanded width with NavigationRail).
- **Working name:** **Stow** (open to rename by the user).

## Product Principles

1. **Verifiable certainty over vague reassurance:** Show exact file counts, byte totals, transfer speed, ETA, SHA-256 verification status, and explicit per-file failure logs—never hide skipped files behind a generic "Done".
2. **Open ownership of user data:** Default to clean, browseable folder mirrors and readable standard formats (`.vcf`, `.ics`, `.json`, original files) so backups outlive the app itself; offer encryption as an explicit choice, not a lock-in format.
3. **Resilient under physical reality:** USB cables bump loose, SD cards fill up, Wi-Fi drops, and permissions get declined piecemeal. Every workflow degrades cleanly, resumes safely, and preserves partial progress without corrupting prior snapshots.
4. **Native Android fluency:** Respect Material Design 3 structure, system Back navigation, edge-to-edge window insets, Dynamic Color (with a coherent static fallback), dark theme, and system font scaling.

## Accessibility & Inclusion

- Minimum 48×48 dp touch targets with clear spacing across all controls.
- Full support for Android system font scaling (`sp` units, tested up to 1.3× without clipped labels or broken controls).
- High-contrast light and dark Material 3 color schemes; status never communicated by color alone (always paired with explicit icons and labels).
- Meaningful `contentDescription` semantics for TalkBack screen reader navigation across progress bars, destination cards, category toggles, and verification badges.
