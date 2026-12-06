'use strict';

const state = {
  port: 8765,
  pin: '',
  paired: false,
  devices: [],
  selectedSerial: null,
  backupDir: '',
  lastBackupFile: null,
  restoreFile: null,
  phoneInfo: null,
  restoredInfo: null,
  availableUpdate: null,
  busy: false,
};

const $ = (id) => document.getElementById(id);

function formatBytes(bytes) {
  if (!bytes || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let val = bytes;
  let i = 0;
  while (val >= 1024 && i < units.length - 1) {
    val /= 1024;
    i++;
  }
  return `${val.toFixed(i >= 3 ? 2 : 1)} ${units[i]}`;
}

function formatDuration(sec) {
  if (sec == null || sec < 0) return '';
  if (sec < 60) return `ETA ${sec}s`;
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  return m < 60 ? `ETA ${m}m ${s}s` : `ETA ${Math.floor(m / 60)}h ${m % 60}m`;
}

function showBanner(text, isError = false) {
  const el = $('banner-msg');
  el.textContent = text;
  el.classList.toggle('error', isError);
  el.classList.remove('hidden');
}

function clearBanner() {
  $('banner-msg').classList.add('hidden');
}

function updateActionStates() {
  const canAct = state.paired && !state.busy;
  $('btn-start-backup').disabled = !canAct;
  $('btn-start-restore').disabled = !(canAct && state.restoreFile);
  $('btn-refresh-restored').disabled = !canAct;
  $('btn-ask-delete').disabled = !(canAct && state.restoredInfo && state.restoredInfo.fileCount > 0);
}

function renderPhoneInfo(info) {
  state.phoneInfo = info;
  $('hero-bytes').textContent = `${formatBytes(info.totalBytes)} on ${info.deviceModel}`;
  $('hero-sub').textContent = `${info.androidVersion} · ${info.totalFiles.toLocaleString()} items · ${info.compressionMode}`;
  const ledger = $('inventory-ledger');
  ledger.innerHTML = '';
  for (const cat of info.categories) {
    const row = document.createElement('div');
    row.className = 'ledger-row';
    row.innerHTML = `
      <div class="row-grow">
        <div class="row-title">${escapeHtml(cat.title)}</div>
        <div class="row-sub">${cat.fileCount.toLocaleString()} ${cat.fileCount === 1 ? 'item' : 'items'}</div>
      </div>
      <div class="row-val mono">${formatBytes(cat.totalBytes)}</div>
    `;
    ledger.appendChild(row);
  }
}

function renderRestoredInfo(info) {
  state.restoredInfo = info;
  if (!info || info.fileCount === 0) {
    $('restored-summary-text').textContent = '0 restored files currently on phone.';
  } else {
    const apkNote = info.apkCount > 0 ? ` · includes ${info.apkCount} APK(s)` : '';
    $('restored-summary-text').textContent =
      `${info.fileCount.toLocaleString()} file(s) · ${formatBytes(info.totalBytes)}${apkNote}`;
  }
  updateActionStates();
}

function escapeHtml(str) {
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

async function scanDevices() {
  $('device-status').textContent = 'Scanning USB-C…';
  const res = await window.stowApi.detectDevices();
  state.devices = res.devices || [];
  const select = $('device-select');
  select.innerHTML = '';

  if (res.error) {
    $('device-status').textContent = res.error;
    select.classList.add('hidden');
    return;
  }
  const ready = state.devices.filter((d) => d.state === 'device');
  if (ready.length === 0) {
    const unauth = state.devices.find((d) => d.state === 'unauthorized');
    $('device-status').textContent = unauth
      ? 'Unlock phone and tap "Allow USB debugging".'
      : 'No Android device detected over USB-C.';
    select.classList.add('hidden');
    return;
  }

  for (const d of ready) {
    const opt = document.createElement('option');
    opt.value = d.serial;
    opt.textContent = `${d.model} (${d.serial})`;
    select.appendChild(opt);
  }
  state.selectedSerial = ready[0].serial;
  select.classList.toggle('hidden', ready.length <= 1);
  $('device-status').textContent = `Connected: ${ready[0].model}`;
}

async function openTunnel() {
  clearBanner();
  if (!state.selectedSerial) {
    await scanDevices();
  }
  if (!state.selectedSerial) {
    showBanner('Connect your Android phone with USB Debugging enabled first.', true);
    return;
  }
  try {
    const tunnel = await window.stowApi.connectUsb(state.selectedSerial, state.port);
    state.port = tunnel.port;
    showBanner(`USB-C tunnel ready (${tunnel.url}). Enter the 6-digit PIN shown in Stow on your phone.`);
    $('pin-input').focus();
  } catch (err) {
    showBanner(err.message || String(err), true);
  }
}

async function pairWithPin() {
  clearBanner();
  const pin = $('pin-input').value.trim();
  if (pin.length < 4) {
    showBanner('Enter the 6-digit PIN displayed in Stow on your phone.', true);
    return;
  }
  try {
    const info = await window.stowApi.getPhoneInfo(state.port, pin);
    state.pin = pin;
    state.paired = true;
    renderPhoneInfo(info);
    const restored = await window.stowApi.getRestoredInfo(state.port, pin);
    renderRestoredInfo(restored);
    $('btn-open-web').classList.remove('hidden');
    showBanner(`Paired with ${info.deviceModel} over USB-C.`);
    updateActionStates();
  } catch (err) {
    state.paired = false;
    updateActionStates();
    showBanner(err.message || String(err), true);
  }
}

function setRestoreFile(filePath) {
  state.restoreFile = filePath;
  const name = filePath.split(/[\\/]/).pop();
  $('restore-file-title').textContent = name;
  $('restore-file-sub').textContent = filePath;
  const isEnc = filePath.toLowerCase().endsWith('.enc');
  $('restore-pass-row').classList.toggle('hidden', !isEnc);
  updateActionStates();
}

function setupTabs() {
  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.nav-item').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      const target = btn.dataset.tab;
      document.querySelectorAll('.tab-panel').forEach((p) => p.classList.add('hidden'));
      $(`tab-${target}`).classList.remove('hidden');
    });
  });
}

async function init() {
  setupTabs();
  const defaults = await window.stowApi.getDefaults();
  state.backupDir = defaults.defaultBackupDir;
  $('backup-dir-label').textContent = state.backupDir;
  if (defaults.appVersion) {
    $('app-version-label').textContent = `v${defaults.appVersion}`;
  }

  async function runUpdateCheck(manual = false) {
    if (manual) $('btn-check-update').textContent = 'Checking…';
    try {
      const info = await window.stowApi.checkUpdate();
      if (info) {
        state.availableUpdate = info;
        $('update-title').textContent = `Update available: v${info.latestVersion}`;
        const sizeLabel = info.sizeBytes > 0 ? ` (${formatBytes(info.sizeBytes)})` : '';
        $('update-sub').textContent = `Installed v${info.currentVersion} → v${info.latestVersion}${sizeLabel} · ${info.releaseNotes.slice(0, 120)}`;
        $('btn-download-update').disabled = !info.downloadUrl;
        $('update-banner').classList.remove('hidden');
      } else if (manual) {
        showBanner(`Stow Desktop v${defaults.appVersion || '1.1.0'} is up to date.`);
      }
    } catch (err) {
      if (manual) showBanner(`Update check failed: ${err.message || String(err)}`, true);
    } finally {
      if (manual) $('btn-check-update').textContent = 'Check updates';
    }
  }

  window.stowApi.onUpdateProgress((p) => {
    $('btn-download-update').textContent = `Downloading ${p.percent}%…`;
  });

  $('btn-check-update').addEventListener('click', () => runUpdateCheck(true));
  $('btn-dismiss-update').addEventListener('click', () => $('update-banner').classList.add('hidden'));
  $('btn-view-release').addEventListener('click', () => {
    if (state.availableUpdate?.releasePageUrl) window.stowApi.openUrl(state.availableUpdate.releasePageUrl);
  });
  $('btn-download-update').addEventListener('click', async () => {
    if (!state.availableUpdate) return;
    $('btn-download-update').disabled = true;
    $('btn-download-update').textContent = 'Downloading…';
    try {
      const res = await window.stowApi.downloadUpdate(state.availableUpdate);
      showBanner(`Update downloaded and opened: ${res.filePath}`);
      $('update-banner').classList.add('hidden');
    } catch (err) {
      showBanner(`Update download failed: ${err.message || String(err)}`, true);
    } finally {
      $('btn-download-update').disabled = false;
      $('btn-download-update').textContent = 'Download & Update';
    }
  });

  // Silent non-blocking update check on startup
  setTimeout(() => runUpdateCheck(false), 2500);

  window.stowApi.onProgress((p) => {
    $('progress-panel').classList.remove('hidden');
    $('progress-title').textContent =
      p.direction === 'restore'
        ? p.phase === 'verifying'
          ? 'Finishing restore on phone…'
          : 'Restoring backup to phone…'
        : p.phase === 'verifying'
          ? 'Verifying ZIP integrity on computer…'
          : 'Backing up phone over USB-C…';
    $('progress-sub').textContent = p.label
      ? p.label
      : p.resumedFiles > 0
        ? `Resumed from ${p.resumedFiles} already-copied file(s)`
        : 'USB-C direct resumable stream';
    $('progress-pct').textContent = `${p.percent}%`;
    $('progress-fill').style.width = `${p.percent}%`;
    $('progress-bytes').textContent =
      p.totalBytes > 0 ? `${formatBytes(p.processedBytes)} / ${formatBytes(p.totalBytes)}` : formatBytes(p.processedBytes);
    $('progress-speed').textContent = p.speedBytesPerSec > 0 ? `${formatBytes(p.speedBytesPerSec)}/s` : '';
    $('progress-eta').textContent = formatDuration(p.etaSeconds);
  });

  $('device-select').addEventListener('change', (e) => {
    state.selectedSerial = e.target.value;
  });

  $('btn-refresh-usb').addEventListener('click', scanDevices);
  $('btn-open-tunnel').addEventListener('click', openTunnel);
  $('btn-pair').addEventListener('click', pairWithPin);
  $('pin-input').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') pairWithPin();
  });
  $('btn-open-web').addEventListener('click', () => window.stowApi.openPortal(state.port, state.pin));

  $('btn-pick-folder').addEventListener('click', async () => {
    const dir = await window.stowApi.pickFolder();
    if (dir) {
      state.backupDir = dir;
      $('backup-dir-label').textContent = dir;
    }
  });

  $('btn-start-backup').addEventListener('click', async () => {
    clearBanner();
    state.busy = true;
    updateActionStates();
    $('progress-panel').classList.remove('hidden');
    try {
      const res = await window.stowApi.runBackup({
        port: state.port,
        pin: state.pin,
        outDir: state.backupDir,
        category: $('backup-category').value,
        compression: $('backup-compression').value,
      });
      state.lastBackupFile = res.outFile;
      $('btn-reveal-backup').classList.remove('hidden');
      const saved = res.savedPct > 0 ? ` (${res.savedPct}% saved)` : '';
      const resumed = res.resumedFiles > 0 ? ` · resumed ${res.resumedFiles} saved file(s)` : '';
      const ver = res.verified ? ' · SHA-256 verified' : '';
      showBanner(`Backup complete: ${formatBytes(res.finalBytes)}${saved}${resumed}${ver} — saved to ${res.outFile}`);
    } catch (err) {
      showBanner(err.message || String(err), true);
    } finally {
      state.busy = false;
      $('progress-panel').classList.add('hidden');
      updateActionStates();
    }
  });

  $('btn-reveal-backup').addEventListener('click', () => {
    if (state.lastBackupFile) window.stowApi.revealFile(state.lastBackupFile);
  });

  $('btn-pick-archive').addEventListener('click', async () => {
    const file = await window.stowApi.pickArchive();
    if (file) setRestoreFile(file);
  });

  const dz = $('drop-zone');
  dz.addEventListener('dragover', (e) => {
    e.preventDefault();
    dz.classList.add('dragover');
  });
  dz.addEventListener('dragleave', () => dz.classList.remove('dragover'));
  dz.addEventListener('drop', (e) => {
    e.preventDefault();
    dz.classList.remove('dragover');
    const f = e.dataTransfer?.files?.[0];
    if (f) {
      const p = window.stowApi.getPathForFile(f) || f.path;
      if (p) setRestoreFile(p);
    }
  });

  $('btn-start-restore').addEventListener('click', async () => {
    clearBanner();
    state.busy = true;
    updateActionStates();
    $('progress-panel').classList.remove('hidden');
    try {
      const res = await window.stowApi.runRestore({
        port: state.port,
        pin: state.pin,
        archivePath: state.restoreFile,
        conflict: $('restore-conflict').value,
        passphrase: $('restore-passphrase').value,
      });
      showBanner(`Restore complete: ${res.summary}`);
      const restored = await window.stowApi.getRestoredInfo(state.port, state.pin);
      renderRestoredInfo(restored);
    } catch (err) {
      showBanner(err.message || String(err), true);
    } finally {
      state.busy = false;
      $('progress-panel').classList.add('hidden');
      updateActionStates();
    }
  });

  $('btn-cancel-transfer').addEventListener('click', () => window.stowApi.cancelTransfer());

  $('btn-refresh-restored').addEventListener('click', async () => {
    try {
      const restored = await window.stowApi.getRestoredInfo(state.port, state.pin);
      renderRestoredInfo(restored);
    } catch (err) {
      showBanner(err.message || String(err), true);
    }
  });

  $('btn-ask-delete').addEventListener('click', () => {
    $('delete-confirm-input').value = '';
    $('delete-confirm-box').classList.remove('hidden');
    $('delete-confirm-input').focus();
  });

  $('btn-cancel-delete').addEventListener('click', () => {
    $('delete-confirm-box').classList.add('hidden');
  });

  $('btn-confirm-delete').addEventListener('click', async () => {
    if ($('delete-confirm-input').value.trim() !== 'DELETE') {
      showBanner('Type DELETE in all caps to confirm.', true);
      return;
    }
    clearBanner();
    state.busy = true;
    updateActionStates();
    try {
      const res = await window.stowApi.deleteAllRestored(state.port, state.pin);
      $('delete-confirm-box').classList.add('hidden');
      showBanner(res.summary || 'Restored files deleted.');
      const restored = await window.stowApi.getRestoredInfo(state.port, state.pin);
      renderRestoredInfo(restored);
    } catch (err) {
      showBanner(err.message || String(err), true);
    } finally {
      state.busy = false;
      updateActionStates();
    }
  });

  await scanDevices();
}

init();
