#!/bin/bash
set -e

# Ensure Finder-launched Terminal shells find Homebrew, Android platform-tools, and nvm Node
export PATH="/opt/homebrew/bin:/usr/local/bin:/opt/homebrew/share/android-commandlinetools/platform-tools:$HOME/Library/Android/sdk/platform-tools:$PATH"

find_node() {
  if command -v node >/dev/null 2>&1; then
    command -v node
    return 0
  fi
  if [ -d "$HOME/.nvm/versions/node" ]; then
    local latest
    latest="$(ls -1d "$HOME/.nvm/versions/node"/v* 2>/dev/null | sort -V | tail -n 1)"
    if [ -n "$latest" ] && [ -x "$latest/bin/node" ]; then
      echo "$latest/bin/node"
      return 0
    fi
  fi
  for candidate in /opt/homebrew/bin/node /usr/local/bin/node; do
    if [ -x "$candidate" ]; then
      echo "$candidate"
      return 0
    fi
  done
  return 1
}

NODE_BIN="$(find_node || true)"
if [ -z "$NODE_BIN" ]; then
  echo "Error: Node.js 18+ not found. Install Node.js (e.g. brew install node) and try again."
  read -rp "Press Enter to close…"
  exit 1
fi

DIR="$(cd "$(dirname "$0")" && pwd)"
echo "=========================================="
echo "  Stow — MacBook USB-C Backup & Restore"
echo "=========================================="
echo ""
echo "1) Back up connected Android phone to ~/Backups/Stow (USB-C, Smart Compressed)"
echo "2) Restore a backup archive (.zip / .stow.enc) to connected phone (USB-C)"
echo "3) Open Stow Backup & Restore Portal in Safari/Chrome (USB-C)"
echo "4) Check connected phone storage summary"
echo "5) Delete all restored files from connected phone at once (USB-C)"
echo ""
read -rp "Choose an option [1-5]: " CHOICE

case "$CHOICE" in
  1)
    "$NODE_BIN" "$DIR/stow-bridge.mjs" backup --out "$HOME/Backups/Stow"
    ;;
  2)
    read -rp "Drag & drop your .zip or .stow.enc backup file here and press Enter: " ARCHIVE
    ARCHIVE="${ARCHIVE//\'/}"
    ARCHIVE="${ARCHIVE//\"/}"
    ARCHIVE="${ARCHIVE//\\ / }"
    "$NODE_BIN" "$DIR/stow-bridge.mjs" restore "$ARCHIVE"
    ;;
  3)
    "$NODE_BIN" "$DIR/stow-bridge.mjs" web
    ;;
  4)
    "$NODE_BIN" "$DIR/stow-bridge.mjs" status
    ;;
  5)
    "$NODE_BIN" "$DIR/stow-bridge.mjs" delete-restored
    ;;
  *)
    echo "Cancelled."
    ;;
esac

echo ""
read -rp "Press Enter to close…"
