# Stow Laptop USB-C Companion (`desktop/`)

Back up and restore your Android phone directly to a **MacBook, Windows, or Linux laptop** over a **USB-C cable** at wired speed—no Wi-Fi required, no macOS MTP driver issues, and **zero temporary archive space used on your phone**.

## Prerequisites
- Connect your Android phone to your MacBook/laptop via USB-C cable with **USB Debugging** enabled.
- `adb` installed (already linked at `/opt/homebrew/bin/adb`) and Node.js 18+.

## Quick Start (MacBook)
- **Spotlight (`Cmd + Space`):** Type **`Stow MacBook`** and press Enter (installed in `~/Applications/Stow MacBook.app`).
- **Finder:** Double-click **`desktop/Stow MacBook.app`** or **`desktop/Stow-MacBook.command`**.
- **Terminal:**

```bash
# 1. Full smart-compressed backup over USB-C straight to ~/Backups/Stow
node desktop/stow-bridge.mjs backup --out ~/Backups/Stow

# 2. Restore a backup archive (.zip or encrypted .stow.enc) straight to your phone
node desktop/stow-bridge.mjs restore ~/Backups/Stow/Stow-A142-FullBackup-20261205.zip

# 3. Open Stow's live Backup & Restore web dashboard over USB-C in Safari/Chrome
node desktop/stow-bridge.mjs web

# 4. Inspect connected phone storage counts & sizes over USB-C
node desktop/stow-bridge.mjs status

# 5. Delete all restored files from the connected phone at once over USB-C
node desktop/stow-bridge.mjs delete-restored
```
