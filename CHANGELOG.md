# Changelog

## 1.3.0

Moving to a new phone, or starting again after a reset, is now one guided screen.

- **Set up this phone** walks you through everything: allow access, restore your newest backup, put messages back, install your apps, and a checklist of what Android keeps private and you need to do by hand. It's on the Restore tab, and on the home screen until your first backup.
- **SMS and MMS go back into your messaging app**, including pictures and group messages. Android only lets the messaging app add messages, so Stow takes over that job for a moment and then asks you to switch back. Messages already on the phone are not added twice, and messages that were waiting to be sent are never sent.
- **While Stow is standing in,** new SMS are saved and shown as notifications. Picture messages wait until you're back in your own app. Stow can't send messages, so switch back when it's done.
- **Backups from other apps:** add files from SMS Backup & Restore (`.xml`, messages and calls) and SMS Import / Export (`.zip`, and call logs in `.json`). Encrypted files need to be unlocked in the app that made them first.
- **New permissions:** receiving SMS and MMS. They are only used while Stow is the messaging app.
- **If Android blocks the switch,** which newer versions may do for apps installed outside an app store, open Stow's App info, tap ⋮ and choose **Allow restricted settings**.

## 1.2.1

This version fixes data that was lost when moving to a new phone. **Please make a new backup from your old phone after updating:** older backups don't contain the missing details.

- **Calendar on phones without one:** events were not restored, with no warning, if the new phone had no calendar set up, as on GrapheneOS. Stow now creates a calendar called "Stow" on the phone. You need a calendar app to see it.
- **Repeating events** keep repeating. Changed and removed occurrences, all-day events, time zones and reminders are kept, and so are events that began before 1970, such as birthdays.
- **Contacts** keep their photo, addresses, birthday and other dates, company, job title, notes, websites, nickname and custom labels.
- **MMS:** picture and group messages are now backed up with their attachments. Like SMS, they are restored as files, because Android only lets the messaging app put messages back. RCS chats are not included.
- If Android refuses some contacts, events or calls during a restore, Stow says so and keeps a full copy in `Documents/StowRestored/`.

## 1.2.0

**Please make a new backup after updating if you have ever switched from Zip to Mirror.** Earlier versions could skip files in a Mirror backup because an older Zip backup already had them. Those files are missing from the Mirror backup, even though it said "Verified". The next backup copies them. Keep your older Zip backups until then. **Restore → Verify** shows whether a backup is complete.

### New on Android
- **Choose exactly what to back up:** pick folders, files or single apps, just once or for every backup. You can also skip files over a size you set. Stow always shows how much was left out.
- **Restore single files:** search inside a backup and restore only what you need.
- **Delete old backups:** see how much space each one uses. Stow won't delete a backup that newer ones still need.
- **Backup status** on the home screen: up to date, due or overdue, and what isn't covered.
- **History:** search, totals, sharing a receipt and exporting everything as CSV.
- A Quick Settings tile, and shortcuts for Restore, Computer Link and History when you long-press the app icon.

### New desktop app
- Rebuilt in Rust. It no longer ships a whole browser, so it is far smaller. The Linux `.deb` is about 4 MB.
- **Check a backup without your phone:** open a `.zip`, look inside, and test every file against its checksum.
- Choose folders and files to back up, or several categories at once.
- Remembers your folder and options, tells you when it has finished, shows progress in the taskbar, and keeps the computer awake during a transfer.
- A finished backup is now read back and checked before Stow calls it verified. If the check fails, the copied files are kept.
- Restoring files with names in non-Latin scripts no longer stops the app.
- Transfers interrupted in 1.1.2 continue in 1.2.0, and old backups still open.

### 16 languages
Both apps and the browser page now speak English, Chinese (Simplified), Hindi, Spanish, Arabic, French, Bengali, Portuguese, Russian, Indonesian, Urdu, German, Japanese, Marathi, Vietnamese and Italian. Stow follows your system language, or you can choose one in the app. The translations were made by machine and haven't been checked by native speakers yet, so corrections are welcome.

### Safer updates
- Downloads are checked against their published SHA-256 before they are installed.
- You can cancel, skip a version, or turn off automatic checks. Updates wait until a backup or restore is finished.
- The desktop app now offers the right file for the portable Windows version and for `.deb` installs.

### Fixes
- Large files no longer run out of memory when backing up to SMB or SFTP.
- Backups longer than two hours keep the phone awake until they finish.
- "Last backup" no longer shows a failed or cancelled one.
- Notifications and shortcuts open the right screen even when Stow was closed.

### Before you update the desktop app
- **Linux:** needs WebKitGTK 4.1, found in Ubuntu 22.04, Debian 12 and newer. The `.deb` installs it for you.
- **Windows portable:** needs Microsoft Edge WebView2, which is part of Windows 11 and most Windows 10 PCs. The installer adds it if it is missing.
- **macOS:** the app isn't signed with an Apple certificate, so the first launch still needs your approval in System Settings.
