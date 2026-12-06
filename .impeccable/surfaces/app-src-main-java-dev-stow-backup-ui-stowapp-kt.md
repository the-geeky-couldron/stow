---
version: 1
slug: "app-src-main-java-dev-stow-backup-ui-stowapp-kt"
primary_target: "app/src/main/java/dev/stow/backup/ui/StowApp.kt"
related_targets: []
---

# Surface Brief: Stow Android App

- **Mode:** Operate (code-led native Android Material Design 3)
- **Primary target:** `app/src/main/java/dev/stow/backup/ui/StowApp.kt`
- **Audience & job:** Android owners backing up and restoring their entire non-rooted phone offline to USB-OTG, microSD, or Computer (Wi-Fi web portal + SMB/SFTP).
- **Signature interaction:** Inspectable **Archival Manifest Receipt** with one-tap SHA-256 verification and live incremental progress sheet showing active file, transfer speed (MB/s), and per-file error log without blocking navigation.

## Direction contract

- **THESIS:** Stow treats local phone backup as verifiable archival conservation—refusing anxious cloud-cleaner gauges and rainbow shortcut grids in favor of a calm Material 3 ledger of exact byte totals, live connected destinations, and inspectable SHA-256 receipts.
- **OWN-WORLD:** Archival Conservation Ledger mapped onto native Material Design 3—unbleached cotton-linen light canvas (`#F6F4EE`) and deep basalt-slate dark canvas (`#111514`), oxidized pine-teal primary (`#165B52` light / `#5CD1BE` dark) paired with warm ochre unsynced-delta accents (`#B4690E` / `#F3B75E`) and crimson error states (`#B3261E`), hairline-divided single-layer tonal surfaces (zero nested cards, zero heading eyebrows), Roboto type scale, tabular Roboto Mono strictly for byte telemetry, SHA-256 hashes, and LAN URLs, and consistent Material Rounded icons.
- **STORY:** On launch, the user immediately understands how much of their phone is protected, what changed since the last verified snapshot, which USB-OTG/microSD/Computer destinations are available with real free space, and triggers a resumable verified backup or selective restore with complete confidence.
- **FIRST VIEWPORT:** Edge-to-edge Material 3 screen with `Stow` top bar and Vault/Mirror indicator, a committed oxidized pine-teal protection panel displaying protected total, live unsynced delta badge, and proportional segmented storage bar, a three-target destination selector (`USB-C`, `microSD`, `Computer`) showing live mount & free-space state, a hairline-ruled data category ledger with toggles and tabular sizes, a tappable SHA-256 Manifest Receipt row, an extended pine-teal `Back up now` FAB, and adaptive Material 3 `NavigationBar` on phones / `NavigationRail` on tablets across `Backup`, `Targets`, `Restore`, and `History`.
- **FORM:** Archival Conservation Ledger, position 1 on ordered grounded list (`IMPECCABLE'S PICK`), `seed:ec29cee5785a21bb`.
- **FINISH:** unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance.
