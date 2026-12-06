---
name: Stow
description: Archival Conservation Ledger — native Android Material Design 3 system for offline, SHA-256 verifiable phone backup.
colors:
  pine-teal-primary: "#165B52"
  on-pine-teal-primary: "#FFFFFF"
  pine-teal-container: "#CBE5DF"
  on-pine-teal-container: "#0A3630"
  sage-tonal-container: "#D6E8E3"
  on-sage-tonal-container: "#0D3831"
  hero-on-primary: "#F5FBF9"
  hero-on-muted: "#D5EDE8"
  hero-track-bg: "rgba(255, 255, 255, 0.2)"
  patina-primary-dark: "#5CD1BE"
  on-patina-primary-dark: "#04302A"
  patina-container-dark: "#114B43"
  on-patina-container-dark: "#B7EFE5"
  sage-tonal-container-dark: "#1A3F39"
  on-sage-tonal-container-dark: "#BCEAE1"
  hero-surface-dark: "#104740"
  hero-on-primary-dark: "#EBF8F5"
  hero-on-muted-dark: "#B6E1D8"
  ochre-delta: "#9A5508"
  on-ochre-delta: "#FFFFFF"
  ochre-delta-container: "#F7E3C6"
  on-ochre-delta-container: "#422300"
  ochre-delta-dark: "#F3B75E"
  on-ochre-delta-dark: "#3B2200"
  ochre-delta-container-dark: "#5A3604"
  on-ochre-delta-container-dark: "#FDE3BD"
  slate-tertiary: "#3E5768"
  slate-tertiary-container: "#D5E4EE"
  on-slate-tertiary-container: "#152936"
  slate-tertiary-dark: "#A9C7DB"
  on-slate-tertiary-dark: "#143042"
  slate-tertiary-container-dark: "#284254"
  strip-photos: "#9BE3D5"
  strip-docs: "#F6C177"
  strip-comms: "#E7F5F2"
  strip-other: "#77B4C9"
  error-red: "#B3261E"
  on-error-red: "#FFFFFF"
  error-container: "#FCEAE8"
  on-error-container: "#601410"
  error-red-dark: "#F2B8B5"
  error-container-dark: "#6E1D19"
  linen-background: "#F6F4EE"
  linen-surface-lowest: "#FFFDF9"
  linen-surface-low: "#F0EDE5"
  linen-surface-container: "#EAE6DC"
  linen-surface-high: "#E2DDD1"
  linen-surface-highest: "#D8D2C5"
  archival-ink: "#1A2220"
  archival-ink-muted: "#4E5A57"
  archival-hairline: "#D6D1C4"
  archival-outline: "#7B8582"
  basalt-background: "#111514"
  basalt-surface-lowest: "#151B19"
  basalt-surface-low: "#1A211F"
  basalt-surface-container: "#1F2725"
  basalt-surface-high: "#27312E"
  basalt-surface-highest: "#303B38"
  basalt-ink: "#E6ECEA"
  basalt-ink-muted: "#A8B7B3"
  basalt-hairline: "#333F3C"
  basalt-outline: "#7B8A86"
typography:
  display-small:
    fontFamily: "Roboto, sans-serif"
    fontSize: "30sp"
    fontWeight: 700
    lineHeight: "36sp"
    letterSpacing: "-0.5sp"
  headline-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "24sp"
    fontWeight: 700
    lineHeight: "30sp"
    letterSpacing: "-0.3sp"
  headline-small:
    fontFamily: "Roboto, sans-serif"
    fontSize: "20sp"
    fontWeight: 600
    lineHeight: "26sp"
    letterSpacing: "-0.15sp"
  title-large:
    fontFamily: "Roboto, sans-serif"
    fontSize: "18sp"
    fontWeight: 600
    lineHeight: "24sp"
  title-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "16sp"
    fontWeight: 600
    lineHeight: "22sp"
  title-small:
    fontFamily: "Roboto, sans-serif"
    fontSize: "14sp"
    fontWeight: 600
    lineHeight: "20sp"
  body-large:
    fontFamily: "Roboto, sans-serif"
    fontSize: "15sp"
    fontWeight: 400
    lineHeight: "22sp"
  body-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
  body-small:
    fontFamily: "Roboto, sans-serif"
    fontSize: "12sp"
    fontWeight: 400
    lineHeight: "17sp"
  label-large:
    fontFamily: "Roboto, sans-serif"
    fontSize: "14sp"
    fontWeight: 600
    lineHeight: "20sp"
  label-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "12sp"
    fontWeight: 500
    lineHeight: "16sp"
  label-small:
    fontFamily: "Roboto, sans-serif"
    fontSize: "11sp"
    fontWeight: 500
    lineHeight: "15sp"
  mono-code:
    fontFamily: "Roboto Mono, monospace"
    fontSize: "24sp"
    fontWeight: 700
    lineHeight: "30sp"
    letterSpacing: "3sp"
    fontFeature: "tnum"
  mono-value:
    fontFamily: "Roboto Mono, monospace"
    fontSize: "13sp"
    fontWeight: 600
    lineHeight: "18sp"
    fontFeature: "tnum"
  mono-label:
    fontFamily: "Roboto Mono, monospace"
    fontSize: "12sp"
    fontWeight: 500
    lineHeight: "17sp"
    fontFeature: "tnum"
rounded:
  chip-card: "14dp"
  tile: "16dp"
  ledger: "18dp"
  hero: "22dp"
  pill: "999dp"
spacing:
  xxs: "4dp"
  xs: "6dp"
  sm: "8dp"
  md-tight: "10dp"
  md: "12dp"
  lg-tight: "14dp"
  lg: "16dp"
  xl: "20dp"
  xxl: "24dp"
  fab-clearance: "96dp"
components:
  protection-panel:
    backgroundColor: "{colors.pine-teal-primary}"
    textColor: "{colors.hero-on-primary}"
    typography: "{typography.display-small}"
    rounded: "{rounded.hero}"
    padding: "20dp"
  protection-panel-dark:
    backgroundColor: "{colors.hero-surface-dark}"
    textColor: "{colors.hero-on-primary-dark}"
    typography: "{typography.display-small}"
    rounded: "{rounded.hero}"
    padding: "20dp"
  delta-pill:
    backgroundColor: "{colors.ochre-delta}"
    textColor: "{colors.on-ochre-delta}"
    typography: "{typography.label-medium}"
    rounded: "{rounded.pill}"
    padding: "6dp 11dp"
  delta-pill-dark:
    backgroundColor: "{colors.ochre-delta-dark}"
    textColor: "{colors.on-ochre-delta-dark}"
    typography: "{typography.label-medium}"
    rounded: "{rounded.pill}"
    padding: "6dp 11dp"
  ledger-surface:
    backgroundColor: "{colors.linen-surface-lowest}"
    textColor: "{colors.archival-ink}"
    rounded: "{rounded.ledger}"
  ledger-surface-dark:
    backgroundColor: "{colors.basalt-surface-lowest}"
    textColor: "{colors.basalt-ink}"
    rounded: "{rounded.ledger}"
  target-slot:
    backgroundColor: "{colors.linen-surface-lowest}"
    textColor: "{colors.archival-ink}"
    typography: "{typography.title-small}"
    rounded: "{rounded.tile}"
    padding: "12dp"
    height: "84dp"
  target-slot-selected:
    backgroundColor: "{colors.pine-teal-container}"
    textColor: "{colors.on-pine-teal-container}"
    typography: "{typography.title-small}"
    rounded: "{rounded.tile}"
    padding: "12dp"
    height: "84dp"
  manifest-receipt:
    backgroundColor: "{colors.linen-surface-container}"
    textColor: "{colors.archival-ink}"
    typography: "{typography.title-small}"
    rounded: "{rounded.tile}"
    padding: "14dp 16dp"
    height: "60dp"
  status-pill-verified:
    backgroundColor: "{colors.pine-teal-container}"
    textColor: "{colors.on-pine-teal-container}"
    typography: "{typography.label-medium}"
    rounded: "{rounded.pill}"
    padding: "5dp 10dp"
  status-pill-partial:
    backgroundColor: "{colors.ochre-delta-container}"
    textColor: "{colors.on-ochre-delta-container}"
    typography: "{typography.label-medium}"
    rounded: "{rounded.pill}"
    padding: "5dp 10dp"
  status-pill-failed:
    backgroundColor: "{colors.error-container}"
    textColor: "{colors.on-error-container}"
    typography: "{typography.label-medium}"
    rounded: "{rounded.pill}"
    padding: "5dp 10dp"
  fab-extended:
    backgroundColor: "{colors.pine-teal-primary}"
    textColor: "{colors.on-pine-teal-primary}"
    typography: "{typography.label-large}"
    rounded: "{rounded.tile}"
  button-tonal:
    backgroundColor: "{colors.sage-tonal-container}"
    textColor: "{colors.on-sage-tonal-container}"
    typography: "{typography.label-large}"
    rounded: "{rounded.pill}"
  format-chip:
    backgroundColor: "{colors.pine-teal-container}"
    textColor: "{colors.on-pine-teal-container}"
    typography: "{typography.label-large}"
  input-outlined:
    backgroundColor: "{colors.linen-surface-lowest}"
    textColor: "{colors.archival-ink}"
    typography: "{typography.body-large}"
  nav-bar:
    backgroundColor: "{colors.linen-surface-container}"
    textColor: "{colors.archival-ink-muted}"
  nav-indicator:
    backgroundColor: "{colors.pine-teal-container}"
    textColor: "{colors.on-pine-teal-container}"
    rounded: "{rounded.pill}"
---

# Design System: Stow

## Overview

**Creative North Star: "Archival Conservation Ledger"**

Stow treats offline Android phone backup as deliberate archival conservation rather than cloud-cleaner anxiety. Built natively in Kotlin and Jetpack Compose on Material Design 3, the interface replaces animated booster gauges and rainbow shortcut grids with a quiet, hairline-ruled ledger of exact byte totals, live hardware destinations, and inspectable SHA-256 verification receipts.

The visual world pairs unbleached cotton-linen surfaces in light mode with deep basalt-slate in dark mode, anchored by oxidized pine-teal for verified protection and primary actions. Warm ochre is held back exclusively for unsynced deltas, partial runs, and missing-permission notices, while every file count, byte size, transfer rate, SHA-256 hash, LAN address, and access PIN switches cleanly into tabular monospace. During implementation, light ochre was deepened from the direction brief's `#B4690E` to `#9A5508` so white text on the hero delta pill meets WCAG AA contrast, and Material 3's `secondaryContainer` was routed to calm sage-teal (`SageTonalContainerLight`/`Dark`) so tonal buttons and filter chips never compete with ochre warnings.

Android 12+ Material You Dynamic Color is available as an opt-in preference in Settings (`useDynamicColor = false` by default), preserving Stow's cotton-linen and pine-teal identity out of the box while cleanly honoring system wallpaper schemes when requested.

**Key Characteristics:**
- Native Jetpack Compose Material Design 3 implementation with first-class light (unbleached cotton-linen) and dark (deep basalt-slate) palettes plus opt-in Dynamic Color.
- Hairline-divided single-layer tonal surfaces (`LedgerSurface` + `LedgerDivider`) with zero nested cards, zero heading eyebrows, and zero decorative drop shadows.
- Committed oxidized pine-teal Archival Protection Panel pairing tabular byte telemetry with a four-category proportional allocation bar.
- Strict typographic separation: native Roboto (`FontFamily.SansSerif`) for navigation and ledger prose; tabular Roboto Mono (`FontFamily.Monospace`, `tnum`) strictly for measured telemetry and cryptographic proofs.
- Consistent Material Rounded iconography (`Icons.Rounded.*` and `Icons.AutoMirrored.Rounded.*`), minimum 48×48dp+ full-row touch targets, TalkBack semantics, and tested 1.3× Android system font scaling.

## Colors

A tactile conservation palette pairing warm unbleached paper and deep mineral basalt with oxidized pine-teal authority, reserving warm ochre strictly for unsynced deltas and crimson for hard failures (`ui/theme/Color.kt`, `ui/theme/Theme.kt`).

### Primary
- **Oxidized Pine-Teal** (`#165B52` light `primary` & `HeroSurfaceLight`; `#5CD1BE` dark `primary` `PatinaPrimaryDark`): Primary brand anchor, Backup tab wordmark (`Stow`), Extended FAB container, active category icons, selected tile borders (`2dp`), verified telemetry highlights, QR matrix foreground, and the light Archival Protection Panel surface.
- **On-Pine-Teal** (`#FFFFFF` light `onPrimary`; `#04302A` dark `onPrimary` `OnPatinaPrimaryDark`): High-contrast foreground text and icons on primary buttons and the Extended FAB.
- **Pine-Teal Container** (`#CBE5DF` light `primaryContainer`; `#114B43` dark `primaryContainer` `PatinaContainerDark`): Selected destination tiles, active `NavigationBar` / `NavigationRail` pill indicator, top-bar Mirror/Vault format chip, verified status pills, and completed transfer banners. Paired with **On-Pine-Teal Container** (`#0A3630` light; `#B7EFE5` dark).
- **Sage Tonal Container** (`#D6E8E3` light `secondaryContainer`; `#1A3F39` dark `secondaryContainer`): Mapped to Material 3 `secondaryContainer` (with `secondary` set to `primary`) so `FilledTonalButton` and selected `FilterChip` states stay calm archival sage rather than amber. Paired with **On-Sage Tonal Container** (`#0D3831` light; `#BCEAE1` dark).
- **Deep Pine Hero Surface (Dark)** (`#104740` `HeroSurfaceDark`): Dedicated dark-mode protection panel surface in `LocalStowColors`, keeping the hero saturated and distinct above the basalt canvas while holding white-tinted hero typography (`HeroOnPrimaryDark` `#EBF8F5`, `HeroOnMutedDark` `#B6E1D8`; light equivalents `#F5FBF9` and `#D5EDE8`) and the translucent strip track (`rgba(255, 255, 255, 0.2)` / `Color(0x33FFFFFF)`).

### Secondary
- **Warm Archival Ochre** (`#9A5508` light `deltaAccent`; `#F3B75E` dark `deltaAccent`): Carried via `LocalStowColors` (`StowExtendedColors`) rather than `ColorScheme.secondary`. Marks unsynced `+delta` byte counts in the inventory ledger, ungranted permission states, and the hero attention pill ("11 items awaiting first backup" / "+19.9 MB new"). Paired with **On-Ochre** (`#FFFFFF` light; `#3B2200` dark).
- **Ochre Wash Container** (`#F7E3C6` light `deltaContainer`; `#5A3604` dark `deltaContainer`): Soft tint for inline permission readiness banners, `RunStatus.PARTIAL` status pills, and receipt issue warnings. Paired with **On-Ochre Container** (`#422300` light; `#FDE3BD` dark).

### Tertiary
- **Archival Slate** (`#3E5768` light `tertiary`; `#A9C7DB` dark `tertiary`): Wired into Material 3 `ColorScheme` (`#D5E4EE` / `#152936` light container; `#284254` / `#D5E4EE` dark container) as a quiet cool mineral reserve; no screen invokes `tertiary` directly yet.
- **Storage Allocation Strip** (`LocalStowColors`): Four luminous tones calibrated for legibility directly on the pine-teal protection panel in both light and dark themes—**Media** (`#9BE3D5`), **Docs** (`#F6C177`), **Comms** (`#E7F5F2`), and **Apps & Audio** (`#77B4C9`).

### Neutral
- **Cotton-Linen Canvas Scale (Light)**:
  - **Linen Background** (`#F6F4EE`, `background` / `surface`): Main screen canvas.
  - **Linen Surface Lowest** (`#FFFDF9`, `surfaceContainerLowest`): Resting `LedgerSurface` cards, unselected `TargetSlotTile` and `DestinationChipCard`, active transfer banner, and the fixed bright quiet-zone behind the Wi-Fi portal QR code.
  - **Linen Surface Low** (`#F0EDE5`, `surfaceContainerLow`): Scrolled `TopAppBar` container tint and inline SMS restore scope callout band.
  - **Linen Surface Container** (`#EAE6DC`, `surfaceContainer` / `surfaceVariant`): `NavigationBar`, `NavigationRail`, and the tappable manifest verification receipt strip.
  - **Linen Surface High** (`#E2DDD1`, `surfaceContainerHigh`): Progress bar tracks and `RunStatus.CANCELLED` neutral pills.
  - **Linen Surface Highest** (`#D8D2C5`, `surfaceContainerHighest`): Highest resting tonal stop in the Material 3 surface ramp.
- **Basalt-Slate Canvas Scale (Dark)**:
  - **Basalt Background** (`#111514`, `background` / `surface`): Main dark screen canvas.
  - **Basalt Surface Lowest** (`#151B19`, `surfaceContainerLowest`): Dark `LedgerSurface` cards and tiles.
  - **Basalt Surface Low** (`#1A211F`, `surfaceContainerLow`): Scrolled dark `TopAppBar` and inline info bands.
  - **Basalt Surface Container** (`#1F2725`, `surfaceContainer` / `surfaceVariant`): Dark `NavigationBar`, `NavigationRail`, and manifest receipt strip.
  - **Basalt Surface High** (`#27312E`, `surfaceContainerHigh`): Dark progress tracks and cancelled status pills.
  - **Basalt Surface Highest** (`#303B38`, `surfaceContainerHighest`): Highest dark tonal stop.
- **Archival Ink & Hairlines**:
  - **Primary Ink** (`#1A2220` light `onBackground`/`onSurface`; `#E6ECEA` dark `BasaltInk`): Headings, row titles, and primary telemetry figures.
  - **Muted Ink** (`#4E5A57` light `onSurfaceVariant`; `#A8B7B3` dark `BasaltInkMuted`): Row subtitles, unselected navigation icons/labels, timestamps, and metadata labels.
  - **Archival Hairline** (`#D6D1C4` light `outlineVariant`; `#333F3C` dark `BasaltHairline`): `1dp` `LedgerDivider` rules and resting card/tile borders.
  - **Archival Outline** (`#7B8582` light `outline`; `#7B8A86` dark `BasaltOutline`): Unselected `FilterChip` strokes, `OutlinedButton` borders, and `OutlinedTextField` borders.
- **Error States**:
  - **Error Crimson** (`#B3261E` light `error` on `#FFFFFF`; `#F2B8B5` dark `error` on `#601410`): Disconnected drive labels, failed transfer borders, SHA-256 mismatch text, skipped-file reasons, and form validation messages.
  - **Error Wash Container** (`#FCEAE8` light `errorContainer` with `#601410`; `#6E1D19` dark `errorContainer` with `#FCEAE8`): `RunStatus.FAILED` status pills, failed `ActiveTransferBanner` backgrounds, and corrupted audit pills.

### Named Rules
**The Ochre-Only-For-Deltas Rule.** Material 3 `secondaryContainer` uses calm sage-teal (`#D6E8E3` light / `#1A3F39` dark) so tonal buttons and filter chips stay neutral; warm ochre (`LocalStowColors.deltaAccent` / `deltaContainer`) is reserved exclusively for unsynced byte deltas, partial-run warnings, and missing device permissions.

**The Dual-Anchor Parity Rule.** Light cotton-linen (`#F6F4EE`) and dark basalt-slate (`#111514`) are first-class sibling schemes; when Android 12+ Dynamic Color is enabled, the hero panel adapts to `colorScheme.primary` (light) or `colorScheme.primaryContainer` (dark) while semantic ochre deltas and the `#FFFDF9` QR quiet-zone remain contrast-locked.

**The Never-Color-Alone Rule.** Status is never communicated by hue alone—every `RunStatusPill`, verification receipt badge, audit verdict, and permission row pairs its semantic color with an explicit Material Rounded icon and text label.

## Typography

**Display Font:** Roboto (`FontFamily.SansSerif`, native Android Material 3 sans-serif)
**Body Font:** Roboto (`FontFamily.SansSerif`)
**Label/Mono Font:** Roboto Mono (`FontFamily.Monospace`, `fontFeatureSettings = "tnum"`)

**Character:** Native Android Roboto carries every heading, ledger row, and action with quiet operational clarity, while tabular Roboto Mono steps in strictly where precision matters—aligning byte counts, unsynced deltas, SHA-256 digests, transfer throughput, and pairing codes like stamped archival ledger entries (`ui/theme/Type.kt`).

### Hierarchy
- **Display Small** (`700` Bold, `30sp`, `36sp` line height, `-0.5sp` tracking): Hero protected byte total inside the Archival Protection Panel (`BackupScreen` adds `fontFeatureSettings = "tnum"` at the call site).
- **Headline Medium** (`700` Bold, `24sp`, `30sp` line height, `-0.3sp` tracking): Top-bar brand wordmark (`Stow`) on the Backup tab.
- **Headline Small** (`600` SemiBold, `20sp`, `26sp` line height, `-0.15sp` tracking): Top-bar titles for `Targets`, `Restore`, and `History`, plus Material 3 `AlertDialog` titles.
- **Title Large** (`600` SemiBold, `18sp`, `24sp` line height): Secondary screen `TopAppBar` title (`Backup Settings`).
- **Title Medium** (`600` SemiBold, `16sp`, `22sp` line height): `SectionHeading` titles (`Destination`, `Phone inventory`, `Verification ledger`), `ActiveTransferBanner` header, and empty-state titles.
- **Title Small** (`600` SemiBold, `14sp`, `20sp` line height): `TargetSlotTile` titles, `SavedDestinationRow` names, manifest receipt titles, permission banner header, and sub-section headings inside `LedgerSurface`.
- **Body Large** (`400` Normal, `15sp`, `22sp` line height): Primary ledger row labels (`CategoryLedgerRow`, `SettingsSwitchRow`, `PermissionRow`, restore category checklist, restored APK names).
- **Body Medium** (`400` Normal, `14sp`, `20sp` line height): Hero panel last-verified subtitle, dialog body copy, active transfer summary, and loading messages.
- **Body Small** (`400` Normal, `12sp`, `17sp` line height): Category subtitles, destination status metadata, helper explanations, timestamps, and inline validation errors.
- **Label Large** (`600` SemiBold, `14sp`, `20sp` line height): Button labels, Extended FAB CTA, format chip text, and `PermissionRow` `"Granted"` / `"Not granted"` status text.
- **Label Medium** (`500` Medium, `12sp`, `16sp` line height): `StatusPill` text, hero delta pill, storage strip legend categories, and Wi-Fi portal / digest field labels.
- **Label Small** (`500` Medium, `11sp`, `15sp` line height): Active transfer pipeline stage indicators (`Scan`, `Export`, `Copy`, `SHA-256`).
- **Mono Code — `StowMonoCode`** (`700` Bold, `24sp`, `30sp` line height, `+3sp` tracking, `tnum`): Six-digit one-time Wi-Fi browser portal access PIN.
- **Mono Value — `StowMonoValue`** (`600` SemiBold, `13sp`, `18sp` line height, `tnum`): Right-aligned category byte totals, short SHA-256 manifest digests (`#A1B2C3···9F0E`), portal LAN URL (`http://10.0.2.15:8765`), and live file/byte transfer counters.
- **Mono Label — `StowMonoLabel`** (`500` Medium, `12sp`, `17sp` line height, `tnum`): Unsynced `+delta` byte figures, storage legend byte values, target free-space telemetry, transfer speed & ETA, snapshot metadata, audit counts, full 64-character SHA-256 digests, and skipped file paths.

All text uses Android `sp` units and scales cleanly to `1.3×` system font size with `maxLines = 2` and `TextOverflow.Ellipsis` on row titles and headings so labels wrap gracefully instead of clipping.

### Named Rules
**The Telemetry-Only Monospace Rule.** `StowMonoCode`, `StowMonoValue`, and `StowMonoLabel` are reserved strictly for measured numbers, hashes, paths, URLs, and pairing codes—never for prose headings, navigation tabs, or explanatory copy.

**The Zero-Eyebrow Rule.** Section headers render directly in sentence-case `titleMedium` (`16sp` SemiBold) with `20dp` top and `8dp` bottom padding; uppercase kicker labels and eyebrow subtitles above headings are never used.

## Layout

Stow runs full edge-to-edge on Android (`enableEdgeToEdge()`, transparent status and navigation bars in `themes.xml`, with light/dark system bar icons synced via `WindowCompat.getInsetsController`).

- **Adaptive Navigation Shell (`StowApp.kt`):** Driven by Material 3 `WindowWidthSizeClass`. Compact widths (`< 600dp`, phones) place the four top-level destinations (`Backup`, `Targets`, `Restore`, `History`) in a bottom `NavigationBar`. Medium and Expanded widths (`>= 600dp`, tablets and foldables) promote navigation to a left-edge `NavigationRail` (`surfaceContainer`, `fillMaxHeight`) on top-level tabs while omitting the rail on the sub-route `SettingsScreen`.
- **Single-Column Reading Measure:** Inside the `Scaffold`, `NavHost` sits inside a `TopCenter`-aligned root `Box` constrained to `widthIn(max = 720.dp)`. On phones it fills available width with `16dp` horizontal `LazyColumn` content padding; on tablets it stays a crisp, centered conservation column so category labels and right-aligned byte totals never stretch apart.
- **Vertical Scroll Clearances:** `BackupScreen` adds `96dp` bottom padding beyond system insets so the final ledger row and manifest receipt scroll completely clear of the `ExtendedFloatingActionButton`. Secondary tabs (`Targets`, `Restore`, `History`, `Settings`) use `32dp`–`36dp` bottom padding.
- **Spacing Rhythm:** Built on a compact Android `dp` cadence—`4dp` tight vertical stacks, `6dp` button icon gaps, `8dp` chip and section-heading gaps, `10dp` tile and receipt list gaps, `12dp` compact card padding, `14dp` banner and ledger icon gaps, `16dp` screen gutters and card interiors, `20dp` hero panel padding and section top spacing, and `24dp` centered empty-state padding.
- **Touch & TalkBack Ergonomics:** Interactive rows exceed Android's 48×48dp accessibility floor (`84dp` target slots, `66dp` category ledger rows, `64dp` settings switch rows, `60dp` manifest receipt and APK installer rows, `56dp` checkbox rows, `50dp` permission rows and full-width restore button). Toggleable rows apply `Modifier.toggleable(role = Role.Switch | Role.Checkbox)` across the entire row with `onCheckedChange = null` on the trailing control so Touch and TalkBack treat each row as one unified target.

### Named Rules
**The Single-Column Ledger Measure Rule.** Primary scroll content caps at `720dp` max width with `16dp` horizontal screen gutters on all screens so ledger labels, tabular telemetry, and toggle switches stay visually bound across phones, foldables, and tablets.

## Elevation & Depth

Stow is a flat, tonal-and-hairline surface system with **zero custom drop shadows** (`ui/components/StowComponents.kt`, `ui/StowApp.kt`). Depth comes from stepping across Material 3's tonal container ramp (`surfaceContainerLowest` cards resting on `background`, `surfaceContainer` chrome and receipt strips, `surfaceContainerLow` scrolled top bars, `surfaceContainerHigh` progress tracks) paired with crisp `1dp` `outlineVariant` borders (`#D6D1C4` light / `#333F3C` dark).

The bottom `NavigationBar` explicitly sets `tonalElevation = 0.dp` so it aligns cleanly with the flat `NavigationRail`. Elevation shadows appear only on Material 3's native floating overlay primitives—`ExtendedFloatingActionButton`, `AlertDialog`, and `Snackbar`—which intentionally float above scrolled ledger content.

### Named Rules
**The Single-Layer Ledger Rule.** Cards are never nested inside cards. Related controls, metadata rows, and inline callouts stack inside a single `LedgerSurface` separated by `1dp` `LedgerDivider` hairlines.

**The Zero-Elevation Chrome Rule.** All resting cards, destination tiles, verification receipts, navigation bars, and rails render flat at `0dp` elevation using tonal layering and `1dp` hairlines (`1.5dp` for active transfers, `2dp` for selected targets); only floating actions and modal dialogs lift above the canvas.

## Shapes

Stow uses a disciplined concentric `RoundedCornerShape` scale paired with Material Rounded iconography and restrained Compose motion:

- **Hero Protection Panel (`22dp`):** Softest, largest corner radius, visually grounding the Archival Protection Panel at the top of the Backup tab.
- **Primary Grouped Containers (`18dp`):** Used by `LedgerSurface` and `ActiveTransferBanner` across all five screens.
- **Compact Tiles & Strips (`16dp`):** Used by `TargetSlotTile`, the inline permission readiness strip, the tappable manifest receipt strip, and Material 3's `ExtendedFloatingActionButton`.
- **Secondary Embedded Frames (`14dp`):** Used by horizontal overflow `DestinationChipCard` tiles and the `#FFFDF9` QR code quiet-zone container (`10dp` inner padding).
- **Full Capsules & Dots (`999dp` / `CircleShape`):** Used by `StatusPill`, hero delta pill, `StorageAllocationStrip` (`9dp` height), `LinearProgressIndicator` bars (`6dp`–`8dp` height), `8dp` legend dots, and `8dp` pipeline phase dots.
- **Material 3 Control Defaults:** `AssistChip` and `FilterChip` (`8dp`), `OutlinedTextField` (`4dp`), `Button` / `FilledTonalButton` / `OutlinedButton` (full pill), and `AlertDialog` (`28dp`).
- **Stroke Hierarchy:** `1dp` `outlineVariant` resting hairline; `1.5dp` semantic stroke (`primary` or `error`) on `ActiveTransferBanner`; `2dp` `primary` selection ring on active `TargetSlotTile` and `DestinationChipCard`.
- **Iconography:** Strictly Material Rounded vector icons (`Icons.Rounded.*` and `Icons.AutoMirrored.Rounded.*`) at `14dp` (status pills), `16dp` (top-bar format chip), `18dp` (button icons, info callouts, permission indicators), `20dp` (target tiles, checkboxes, expand chevrons), `22dp` (category ledger rows), `24dp` (navigation and top bar), and `36dp` (empty-state emblem).
- **Motion:** Strictly functional Compose transitions—`fadeIn()` / `fadeOut()` tab cross-fades in `NavHost`, `AnimatedVisibility` for `ActiveTransferBanner` entry/exit and expandable `HistoryReceiptItem` audit drawers, and `TopAppBarDefaults.pinnedScrollBehavior()` surface tint on scroll. No spring bounce, shimmer loaders, or ambient animations.

## Components

### Buttons
Decisive, quiet Material 3 actions where pine-teal carries only the primary archival trigger and sage-teal carries secondary setup actions.
- **Extended FAB (`ExtendedFloatingActionButton`):** Pine-teal `primary` fill (`#165B52` / `#5CD1BE`), `onPrimary` text and `Icons.Rounded.SaveAlt` / `Wifi` / `AddLink` icon, `16dp` corner radius. Shown only on `BackupScreen` when no transfer is active; label adapts dynamically (`"Back up +19.9 MB"`, `"Back up now"`, `"Open Portal"`, or `"Link Target"`).
- **Primary Filled `Button`:** Full pill, `primary` / `onPrimary`, `heightIn(min = 50.dp)` for full-width restore commit CTA (`RestoreScreen`) and dialog confirm actions (`PassphrasePromptDialog`, `AddNetworkTargetDialog`).
- **Secondary `FilledTonalButton`:** Full pill, `secondaryContainer` sage-teal (`#D6E8E3` / `#1A3F39`) with `onSecondaryContainer` text and `18dp` leading icon (`6dp` spacer). Used for linking USB-C/microSD drives, requesting permissions, pausing/resuming transfers, picking folders, and installing restored APKs.
- **Tertiary `OutlinedButton`:** Full pill, `1dp` `outline` border, `primary` text. Used for `"Cancel"`, `"Configure SMB or SFTP"`, `"Test Connection"`, `"Verify"`, and `"Restore ZIP Archive"`.
- **`TextButton` & `IconButton`:** Used for low-emphasis inline actions (`"Manage"`, `"+ Add share"`, `"Remove from ledger"`, `"Cancel"` dialog dismissal) and `48×48dp` icon controls (Settings, Refresh, Copy, Delete, Dismiss, Back).

### Chips & Status Pills
Compact state indicators that keep semantic meaning legible at a glance without visual noise.
- **Top-Bar Format `AssistChip`:** Borderless (`border = null`), `primaryContainer` fill, `onPrimaryContainer` label (`"Mirror"` or `"Encrypted"`) with `16dp` `FolderOpen` or `Lock` leading icon. Tapping toggles format with `Snackbar` confirmation.
- **`FilterChip`:** Material 3 default `8dp` radius, `outline` stroke when unselected and `secondaryContainer` sage-teal fill when selected. Used in `FlowRow` or `LazyRow` groups for history filters, restore sources, conflict strategies, storage format, copy mode, schedule cadence, theme preference, and SMB/SFTP protocol selection.
- **`StatusPill` & `RunStatusPill`:** `999dp` pill (`10dp` horizontal, `5dp` vertical padding, `5dp` gap, `labelMedium`, `14dp` leading icon). Maps `VERIFIED` to `primaryContainer` + `CheckCircle`, `PARTIAL` to `deltaContainer` + `WarningAmber`, `FAILED` to `errorContainer` + `ErrorOutline`, and `CANCELLED` to `surfaceContainerHigh` + `Close`.
- **Hero Delta Pill:** `999dp` pill (`11dp` horizontal, `6dp` vertical padding, `labelMedium`) inside the Archival Protection Panel—switches between solid warm ochre (`deltaAccent` / `deltaOnAccent`) when unsynced bytes or no snapshot exist, and translucent white (`rgba(255, 255, 255, 0.16)`) when up to date.

### Cards / Containers
Single-layer ledger sheets bounded by `1dp` hairlines rather than drop shadows.
- **`LedgerSurface`:** `RoundedCornerShape(18.dp)`, `surfaceContainerLowest` background, `1dp` `outlineVariant` border, `fillMaxWidth()`. Wraps grouped rows separated by `LedgerDivider` (`1dp` `HorizontalDivider` in `outlineVariant`).
- **`SectionHeading`:** Full-width `Row` (`20dp` top, `8dp` bottom, `2dp` horizontal padding) pairing a sentence-case `titleMedium` heading (`maxLines = 2`) with an optional trailing `TextButton`, `IconButton`, or tabular item count.
- **Permission Readiness Strip:** `16dp` rounded `Surface` in `deltaContainer` with `1dp` `outlineVariant` border and `14dp` padding, pairing a `20dp` `Shield` icon, `titleSmall` prompt, `bodySmall` rationale, and `FlowRow` of `FilledTonalButton` actions. Shown only when required permissions are missing.

### Inputs / Fields
Clean native Material 3 form controls inside modal dialogs and ledger rows.
- **`OutlinedTextField`:** Used inside `PassphrasePromptDialog` (with `PasswordVisualTransformation` and `Visibility`/`VisibilityOff` trailing `IconButton`) and `AddNetworkTargetDialog` (`singleLine = true`, `10dp` vertical spacing, `bodySmall` `error` validation text below).
- **`Switch`, `Checkbox`, & `RadioButton`:** Embedded inside full-row `.toggleable` or `.clickable` ledger rows (`CategoryLedgerRow`, `SettingsSwitchRow`, restore category checklist, custom folder picker, snapshot selector) so users can tap anywhere on the row.

### Navigation
Adaptive Material 3 chrome that holds steady across phones and tablets.
- **`TopAppBar`:** `pinnedScrollBehavior()` transitioning from `background` at rest to `surfaceContainerLow` when scrolled. Displays `Stow` (`headlineMedium` Bold in `primary`) plus format `AssistChip` and Settings `IconButton` on `Backup`; displays tab title (`headlineSmall` in `onBackground`) plus Settings on `Targets`, `Restore`, and `History`; displays Back `IconButton` and `Backup Settings` (`titleLarge`) on `SettingsScreen`.
- **`NavigationBar` (Phones) & `NavigationRail` (Tablets/Foldables):** `surfaceContainer` background, `0dp` tonal elevation, `primaryContainer` pill active indicator, `onPrimaryContainer` selected icon, `primary` selected label, and `onSurfaceVariant` unselected icons/labels across `Backup`, `Targets`, `Restore`, and `History`.

### Archival Protection Panel
The visual anchor of `BackupScreen`: a `22dp` rounded surface in `heroSurface` (`#165B52` light / `#104740` dark) with `20dp` internal padding. Displays the selected byte total in `displaySmall` (`tnum`), a top-right rescan `IconButton`, the last-verified snapshot timestamp in `heroOnMuted`, the warm ochre delta pill, and `StorageAllocationStrip`—a `9dp` `999dp`-clipped proportional bar on `heroTrackBackground` (`rgba(255, 255, 255, 0.2)`) followed by a `FlowRow` legend of `8dp` dots, `labelMedium` category names, and `StowMonoLabel` byte sizes with a merged TalkBack `contentDescription`.

### Three-Target Destination Selector
Always-visible equal-weight row (`10dp` gap) of three `TargetSlotTile` cards (`USB-C`, `microSD`, `Computer`) on `BackupScreen`. Each tile enforces `heightIn(min = 84.dp)`, `16dp` radius, `12dp` padding, `20dp` icon, `titleSmall` label, and single-line status/free-space detail (`StowMonoLabel` when showing free bytes or portal PIN, `bodySmall` otherwise). Selected tiles switch to `primaryContainer` fill with a `2dp` `primary` border; disconnected volumes tint their detail line `error`. Additional saved destinations spill into a horizontal `LazyRow` of `168dp`-wide `DestinationChipCard` (`14dp` radius) tiles below.

### Archival Manifest Receipt & Active Transfer Banner
- **Latest Verification Receipt (`BackupScreen`):** Tappable `16dp` rounded `surfaceContainer` strip (`heightIn(min = 60.dp)`, `16dp × 14dp` padding, `1dp` `outlineVariant` border) showing `"Manifest"` + short SHA-256 digest in `primary` `StowMonoValue`, destination/file/timestamp metadata, and a `StatusPill` (`Verified` or `N issues`), navigating to `HistoryScreen`.
- **Expandable `HistoryReceiptItem` (`HistoryScreen`):** `LedgerSurface` card with tap-to-expand `AnimatedVisibility` revealing `LedgerDivider`-separated tabular receipt rows (`Snapshot ID`, `Copied / Unchanged`, `Transferred`, `Duration`, `Format`, `SHA-256 Check`), full 64-character SHA-256 digest with copy `IconButton`, and up to 15 inline per-file failure paths/reasons.
- **`ActiveTransferBanner` (`StowComponents.kt`):** Non-blocking `18dp` surface with `1.5dp` semantic border (`primary` while active/completed, `error` on failure), `8dp` rounded `LinearProgressIndicator`, four-stage pipeline dots (`Scan`, `Export`, `Copy`, `SHA-256`), active file path (`StowMonoLabel`), live `FlowRow` telemetry (`files`, `bytes`, `speed`, `ETA`), and `Pause`/`Resume` + `Cancel` controls.
- **Wi-Fi Browser Portal Card (`TargetsScreen`):** Expandable `LedgerSurface` hosting a `184dp` ZXing QR code (`#165B52` modules on `#FFFDF9` `14dp`-rounded `10dp`-padded frame), copyable LAN URL in `primary` `StowMonoValue`, 6-digit one-time PIN in `StowMonoCode`, and live connection `StatusPill`.

## Do's and Don'ts

### Do:
- **Do** group related settings, inventory rows, and receipts inside a single `LedgerSurface` (`18dp` radius, `1dp` `outlineVariant` border) separated by `1dp` `LedgerDivider` hairlines (**The Single-Layer Ledger Rule**).
- **Do** render every byte total, unsynced `+delta`, file count, transfer speed, ETA, SHA-256 hash, LAN URL, and access PIN with `StowMonoValue`, `StowMonoLabel`, or `StowMonoCode` (`tnum`) (**The Telemetry-Only Monospace Rule**).
- **Do** keep Material 3 `secondaryContainer` on calm sage-teal (`#D6E8E3` light / `#1A3F39` dark) and restrict warm ochre (`LocalStowColors.deltaAccent` / `deltaContainer`) to unsynced deltas, partial runs, and missing-permission alerts (**The Ochre-Only-For-Deltas Rule**).
- **Do** pair every semantic status indicator with an explicit Material Rounded icon and text label (**The Never-Color-Alone Rule**).
- **Do** apply `Modifier.toggleable(role = Role.Switch | Role.Checkbox)` across full ledger rows (`heightIn(min = 56.dp)` to `66.dp`) with `onCheckedChange = null` on the trailing control so touch targets and TalkBack stay unified.
- **Do** constrain top-level scrollable content to `widthIn(max = 720.dp)` with `16dp` screen gutters and switch from `NavigationBar` to `NavigationRail` whenever `windowWidthSizeClass != WindowWidthSizeClass.Compact` (**The Single-Column Ledger Measure Rule**).
- **Do** keep the `#FFFDF9` quiet-zone behind the `#165B52` Wi-Fi portal QR code in both light and dark themes so desktop and phone cameras scan reliably.

### Don't:
- **Don't** nest `LedgerSurface` or any bordered card inside another card; use `LedgerDivider` or a `surfaceContainerLow` full-width band instead (**The Single-Layer Ledger Rule**).
- **Don't** add drop shadows or elevated `tonalElevation` to resting cards, destination tiles, `NavigationBar`, or `NavigationRail` (**The Zero-Elevation Chrome Rule**).
- **Don't** place uppercase kicker or eyebrow labels above `SectionHeading` titles; lead directly with sentence-case `titleMedium` (`16sp` SemiBold) (**The Zero-Eyebrow Rule**).
- **Don't** use warm ochre (`#9A5508` / `#F3B75E`) on neutral action buttons, navigation indicators, or decorative accents—dilution weakens its unsynced-delta signal (**The Ochre-Only-For-Deltas Rule**).
- **Don't** mix Filled, Outlined, or Sharp Material icon packs with `Icons.Rounded.*` or substitute emoji/glyph characters for icons.
- **Don't** hide skipped files, failed checksums, or Android's non-root/SMS restore constraints behind a generic success state; expose exact counts and per-file reasons in `ActiveTransferBanner`, `RestoreScreen`, and `HistoryReceiptItem`.
