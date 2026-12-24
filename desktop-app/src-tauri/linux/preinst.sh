#!/bin/sh
# Stow 1.1 registered /usr/bin/stow-desktop as an "alternative". Take that away before this version
# puts its real program there, or the old package's clean-up would remove it again.
set -e
if [ -L /usr/bin/stow-desktop ]; then
    if command -v update-alternatives >/dev/null 2>&1; then
        update-alternatives --remove-all stow-desktop >/dev/null 2>&1 || true
    fi
    rm -f /usr/bin/stow-desktop
fi
exit 0
