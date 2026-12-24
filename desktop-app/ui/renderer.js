import { api } from './api.js';
import {
  LANGUAGES, bytes, date, errorText, number, preferredLanguage, setLanguage, t,
} from './i18n.js';
import { CATEGORIES, Choice, openPicker } from './picker.js';

const state = {
  port: 8765,
  pin: '',
  paired: false,
  serial: null,
  devices: null,
  deviceError: null,
  version: '',
  backupDir: '',
  language: null,
  choice: new Choice(),
  roots: null,
  phone: null,
  restored: null,
  lastBackup: null,
  restoreFile: null,
  archive: null,
  report: null,
  update: null,
  downloading: false,
  busy: false,
};

const PAGE = 200;
const $ = (id) => document.getElementById(id);
const show = (id, visible) => $(id).classList.toggle('hidden', !visible);
const baseName = (path) => path.split(/[\\/]/).pop();

// --- Messages ---------------------------------------------------------------------------------

function showBanner(text, isError = false) {
  $('banner-msg').textContent = text;
  $('banner-msg').classList.toggle('error', isError);
  show('banner-msg', true);
}

const clearBanner = () => show('banner-msg', false);
const showError = (error) => showBanner(errorText(error), error?.code !== 'cancelled');

/** Builds `<div class="ledger-row">` with a title, an optional second line and a value. */
function ledgerRow(title, sub, value) {
  const row = document.createElement('div');
  row.className = 'ledger-row';
  const main = document.createElement('div');
  main.className = 'row-grow';
  const add = (className, text, parent) => {
    const el = document.createElement('div');
    el.className = className;
    el.dir = 'auto';
    el.textContent = text;
    parent.append(el);
  };
  add('row-title', title, main);
  if (sub) add('row-sub', sub, main);
  row.append(main);
  if (value) add('row-val mono', value, row);
  return row;
}

// --- Drawing what is in `state` ---------------------------------------------------------------

function renderActions() {
  const ready = state.paired && !state.busy;
  $('btn-start-backup').disabled = !ready || state.choice.isEmpty();
  $('btn-start-restore').disabled = !(ready && state.restoreFile);
  $('btn-refresh-restored').disabled = !ready;
  $('btn-ask-delete').disabled = !(ready && state.restored?.fileCount > 0);
  $('btn-confirm-delete').disabled = !ready;
  for (const id of ['btn-choose', 'btn-pick-folder', 'btn-verify', 'btn-open-archive', 'btn-pick-archive', 'btn-archive-restore']) {
    $(id).disabled = state.busy;
  }
  $('btn-download-update').disabled = state.busy;
}

function renderDevices() {
  const select = $('device-select');
  const ready = (state.devices ?? []).filter((d) => d.state === 'device');
  select.replaceChildren(...ready.map((d) => new Option(`${d.model} (${d.serial})`, d.serial)));
  if (state.serial) select.value = state.serial;
  show('device-select', ready.length > 1);
  const current = ready.find((d) => d.serial === state.serial);
  let text = t('conn.none');
  if (state.deviceError) text = errorText(state.deviceError);
  else if (!state.devices) text = t('conn.scanning');
  else if (current) text = t('conn.found', { model: current.model });
  else if (state.devices.some((d) => d.state === 'unauthorized')) text = t('conn.unlock');
  $('device-status').textContent = text;
}

function renderPhone() {
  const info = state.phone;
  $('hero-bytes').textContent = info
    ? t('hero.phone', { size: bytes(info.totalBytes), model: info.deviceModel })
    : t('hero.start');
  $('hero-sub').textContent = info
    ? t('hero.phone_sub', { n: info.totalFiles, android: info.androidVersion })
    : t('hero.start_sub');
  show('btn-open-web', state.paired);
  const ledger = $('inventory-ledger');
  if (!info) {
    const empty = document.createElement('div');
    empty.className = 'ledger-empty';
    empty.textContent = t('inventory.empty');
    ledger.replaceChildren(empty);
    return;
  }
  ledger.replaceChildren(
    ...info.categories.map((c) =>
      ledgerRow(
        CATEGORIES.includes(c.id) ? t(`cat.${c.id}`) : c.title,
        t('items', { n: c.fileCount }),
        bytes(c.totalBytes)
      )
    )
  );
}

function renderSelection() {
  const categories = state.choice.categories();
  const list = categories.length
    ? t('backup.some', { list: categories.map((c) => t(`cat.${c}`)).join(' · ') })
    : t('backup.everything');
  const n = state.choice.exclude().length;
  $('selection-label').textContent = n ? t('backup.left_out', { n, list }) : list;
}

function renderRestored() {
  const info = state.restored;
  let text = t('cleanup.pair');
  if (info) {
    text = info.fileCount
      ? t('cleanup.count', { n: info.fileCount, size: bytes(info.totalBytes) })
      : t('cleanup.none');
  }
  $('restored-summary-text').textContent = text;
}

function renderRestoreFile() {
  const path = state.restoreFile;
  $('restore-file-title').textContent = path ? baseName(path) : t('restore.drop');
  $('restore-file-sub').textContent = path ?? t('restore.drop_sub');
  show('restore-pass-row', !!path?.toLowerCase().endsWith('.enc'));
}

function renderArchive() {
  const archive = state.archive;
  $('archive-title').textContent = archive ? baseName(archive.path) : t('archive.drop');
  $('archive-path').textContent = archive?.path ?? '';
  for (const id of ['archive-facts', 'archive-actions', 'archive-contents']) show(id, !!archive);
  show('archive-report', !!(archive && state.report));
  if (!archive) return;
  $('archive-summary').textContent = t('archive.summary', {
    n: archive.entries.length,
    size: bytes(archive.totalBytes),
  });
  $('archive-about').textContent = archive.hasChecksums
    ? archive.about.join(' · ')
    : t('archive.no_sums');
  renderArchiveList();
  if (state.report) renderReport();
}

function renderArchiveList(limit = PAGE) {
  const query = $('archive-search').value.trim().toLowerCase();
  const found = state.archive.entries.filter((e) => e.relativePath.toLowerCase().includes(query));
  const rows = found
    .slice(0, limit)
    .map((e) => ledgerRow(baseName(e.relativePath), [e.relativePath, date(e.lastModifiedMs)].filter(Boolean).join(' · '), bytes(e.sizeBytes)));
  if (found.length === 0) {
    const none = document.createElement('div');
    none.className = 'ledger-empty';
    none.textContent = t('picker.none');
    rows.push(none);
  } else if (found.length > limit) {
    const more = document.createElement('button');
    more.type = 'button';
    more.className = 'link-btn pick-more';
    more.textContent = t('archive.show_more');
    more.onclick = () => renderArchiveList(limit + PAGE);
    rows.push(more);
  }
  $('archive-list').replaceChildren(...rows);
}

function renderReport() {
  const r = state.report;
  const names = (list) => {
    const shown = list.slice(0, 20).join('\n');
    return list.length > 20 ? `${shown}\n${t('more', { n: list.length - 20 })}` : shown;
  };
  const rows = [];
  const damaged = r.mismatched.length + r.missing.length;
  if (!r.hasChecksums) {
    if (r.unlisted.length) rows.push(ledgerRow(t('archive.readable', { n: r.unlisted.length }), t('archive.no_sums')));
  } else if (damaged === 0 && r.unlisted.length === 0) {
    rows.push(ledgerRow(t('archive.intact', { n: r.verified }), t('archive.intact_sub')));
  } else {
    if (damaged) rows.push(ledgerRow(t('archive.problems')));
    rows.push(ledgerRow(t('archive.verified', { n: r.verified })));
  }
  const problem = (key, list) => {
    if (!list.length) return;
    const row = ledgerRow(t(key, { n: list.length }), names(list));
    row.classList.add('problem');
    rows.push(row);
  };
  problem('archive.mismatched', r.mismatched);
  problem('archive.missing', r.missing);
  if (r.hasChecksums) problem('archive.unlisted', r.unlisted);
  $('archive-report-list').replaceChildren(...rows);
}

function renderUpdate() {
  const u = state.update;
  show('update-banner', !!u);
  if (!u) return;
  $('update-title').textContent = t('update.title', { version: u.version });
  $('update-sub').textContent = u.canDownload
    ? t('update.sub', { current: state.version, size: bytes(u.sizeBytes) })
    : t('update.manual', { current: state.version });
  if (!state.downloading) {
    $('btn-download-update').textContent = t(u.canDownload ? (u.failed ? 'update.retry' : 'update.download') : 'update.page');
  }
  show('btn-cancel-update', state.downloading);
  show('btn-skip-update', !state.downloading);
  show('btn-dismiss-update', !state.downloading);
}

function renderAll() {
  $('app-version-label').textContent = `v${state.version}`;
  $('backup-dir-label').textContent = state.backupDir;
  renderDevices();
  renderPhone();
  renderSelection();
  renderRestored();
  renderRestoreFile();
  renderArchive();
  renderUpdate();
  renderActions();
}

// --- Connecting -------------------------------------------------------------------------------

async function scan() {
  state.devices = null;
  state.deviceError = null;
  renderDevices();
  try {
    state.devices = await api.detectDevices();
  } catch (error) {
    state.deviceError = error;
  }
  const ready = (state.devices ?? []).filter((d) => d.state === 'device');
  if (!ready.some((d) => d.serial === state.serial)) state.serial = ready[0]?.serial ?? null;
  renderDevices();
}

async function connect() {
  clearBanner();
  if (!state.serial) await scan();
  if (!state.serial) return showBanner(t('conn.first'), true);
  try {
    state.port = await api.connectUsb(state.serial);
    showBanner(t('conn.ready'));
    $('pin-input').focus();
  } catch (error) {
    showError(error);
  }
}

async function pair() {
  clearBanner();
  const pin = $('pin-input').value.trim();
  if (!/^\d{6}$/.test(pin)) return showBanner(t('conn.enter_pin'), true);
  $('btn-pair').disabled = true;
  try {
    state.phone = await api.phoneInfo(state.port, pin);
    state.pin = pin;
    state.paired = true;
    state.roots = null;
    state.restored = await api.restoredInfo(state.port, pin);
    showBanner(t('conn.paired', { model: state.phone.deviceModel }));
  } catch (error) {
    state.paired = false;
    showError(error);
  } finally {
    $('btn-pair').disabled = false;
    renderPhone();
    renderRestored();
    renderActions();
  }
}

async function refreshRestored() {
  state.restored = await api.restoredInfo(state.port, state.pin);
  renderRestored();
}

// --- Transfers --------------------------------------------------------------------------------

function duration(seconds) {
  if (seconds == null) return '';
  const [h, m, s] = [Math.floor(seconds / 3600), Math.floor((seconds % 3600) / 60), seconds % 60];
  if (h) return t('progress.eta_h', { h: number(h), m: number(m) });
  if (m) return t('progress.eta_m', { m: number(m), s: number(s) });
  return t('progress.eta_s', { s: number(s) });
}

function showProgress(p) {
  const key = p.phase === 'transferring' ? p.direction : p.phase;
  $('progress-title').textContent = t(`progress.${key}`);
  $('progress-sub').textContent =
    p.file || (p.resumedFiles ? t('progress.resumed', { n: p.resumedFiles }) : '');
  $('progress-pct').textContent = `${p.percent}%`;
  $('progress-fill').style.width = `${p.percent}%`;
  $('progress-bytes').textContent = `${bytes(p.processedBytes)} / ${bytes(p.totalBytes)}`;
  $('progress-speed').textContent = p.speedBytesPerSec
    ? t('progress.speed', { size: bytes(p.speedBytesPerSec) })
    : '';
  $('progress-eta').textContent = duration(p.etaSeconds);
}

/** Runs one job at a time. `work` returns the text to show when it is finished. */
async function run(work, { progress = true } = {}) {
  clearBanner();
  state.busy = true;
  renderActions();
  if (progress) {
    $('progress-title').textContent = t('progress.waiting');
    for (const part of ['sub', 'pct', 'bytes', 'speed', 'eta']) $(`progress-${part}`).textContent = '';
    $('progress-fill').style.width = '0%';
    $('btn-cancel-transfer').disabled = false;
    show('progress-panel', true);
  }
  try {
    const text = await work();
    showBanner(text);
    if (progress) api.notify('Stow', text);
  } catch (error) {
    showError(error);
    if (progress && error?.code !== 'cancelled') api.notify(t('notify.failed'), errorText(error));
  } finally {
    state.busy = false;
    show('progress-panel', false);
    renderActions();
  }
}

const backUp = () =>
  run(async () => {
    const r = await api.runBackup({
      port: state.port,
      pin: state.pin,
      selection: { categories: state.choice.categories(), exclude: state.choice.exclude() },
      compression: $('backup-compression').value,
    });
    state.lastBackup = r.outFile;
    show('btn-reveal-backup', true);
    const parts = [t('backup.done', { n: r.files, size: bytes(r.finalBytes) })];
    if (r.savedPercent) parts.push(t('backup.done_saved', { percent: r.savedPercent }));
    if (r.leftOut) parts.push(t('backup.done_left_out', { n: r.leftOut }));
    if (r.vanished.length) parts.push(t('backup.vanished', { n: r.vanished.length }));
    parts.push(t('backup.done_path', { path: r.outFile }));
    return parts.join(' ');
  });

const restore = () =>
  run(async () => {
    const r = await api.runRestore({
      port: state.port,
      pin: state.pin,
      options: {
        archivePath: state.restoreFile,
        conflict: $('restore-conflict').value,
        passphrase: $('restore-passphrase').value,
      },
    });
    $('restore-passphrase').value = '';
    const parts = [t('restore.done', { n: r.copiedFiles })];
    if (r.skippedFiles) parts.push(t('restore.done_skipped', { n: r.skippedFiles }));
    if (r.failedFiles) {
      const list = r.failed.slice(0, 5).join(', ') + (r.failed.length > 5 ? '…' : '');
      parts.push(t('restore.done_failed', { n: r.failedFiles, list }));
    }
    await refreshRestored().catch(() => {});
    return parts.join(' ');
  });

const deleteRestored = () =>
  run(
    async () => {
      const r = await api.deleteRestored(state.port, state.pin);
      show('delete-confirm-box', false);
      await refreshRestored().catch(() => {});
      const parts = [t('cleanup.done', { n: r.deletedFiles })];
      if (r.failedFiles) parts.push(t('cleanup.failed', { n: r.failedFiles }));
      return parts.join(' ');
    },
    { progress: false }
  );

async function choose() {
  const result = await openPicker({
    choice: state.choice,
    info: state.paired ? state.phone : null,
    roots: state.roots,
    loadFiles: () => api.listFiles(state.port, state.pin),
    onError: showError,
  });
  state.choice = result.choice;
  state.roots = result.roots;
  renderSelection();
  renderActions();
  saveChoices();
}

// --- Archives ---------------------------------------------------------------------------------

function setRestoreFile(path) {
  state.restoreFile = path;
  renderRestoreFile();
  renderActions();
}

async function openArchive(path) {
  clearBanner();
  state.report = null;
  $('archive-search').value = '';
  try {
    state.archive = { path, ...(await api.inspectArchive(path)) };
  } catch (error) {
    state.archive = null;
    showError(error);
  }
  renderArchive();
}

const verify = () =>
  run(async () => {
    state.report = await api.verifyArchive(state.archive.path);
    renderArchive();
    const r = state.report;
    if (!r.hasChecksums) return t('archive.no_sums');
    const bad = r.mismatched.length + r.missing.length;
    if (bad) return t('archive.problems');
    return t(r.unlisted.length ? 'archive.verified' : 'archive.intact', { n: r.verified });
  });

const currentTab = () => document.querySelector('.nav-item.active').dataset.tab;

function openTab(name) {
  for (const item of document.querySelectorAll('.nav-item')) {
    const active = item.dataset.tab === name;
    item.classList.toggle('active', active);
    item.setAttribute('aria-current', active ? 'page' : 'false');
    show(`tab-${item.dataset.tab}`, active);
  }
}

// --- Updates ----------------------------------------------------------------------------------

async function checkUpdate(manual) {
  const button = $('btn-check-update');
  if (manual) button.textContent = t('update.checking');
  try {
    state.update = await api.checkUpdate(manual);
    renderUpdate();
    if (manual && !state.update) showBanner(t('update.none', { version: state.version }));
  } catch (error) {
    if (manual) showError(error);
  } finally {
    button.textContent = t('update.check');
  }
}

async function downloadUpdate() {
  if (!state.update.canDownload) return api.openReleases().catch(showError);
  clearBanner();
  state.busy = true;
  state.downloading = true;
  $('btn-download-update').textContent = t('update.downloading', { percent: 0 });
  renderUpdate();
  renderActions();
  let failed = false;
  try {
    const path = await api.downloadUpdate();
    showBanner(t('update.done', { version: state.update.version, path }));
    state.update = null;
  } catch (error) {
    failed = error?.code !== 'cancelled';
    if (failed) showError(error);
  }
  state.busy = false;
  state.downloading = false;
  if (state.update) state.update.failed = failed;
  renderUpdate();
  renderActions();
}

function showNotes() {
  $('notes-title').textContent = t('update.title', { version: state.update.version });
  $('notes-text').textContent = state.update.notes || t('update.no_notes');
  $('notes').showModal();
}

// --- Remembered choices -----------------------------------------------------------------------

function saveChoices() {
  const choices = {
    categories: state.choice.isEmpty() ? [] : state.choice.categories(),
    compression: $('backup-compression').value,
    conflict: $('restore-conflict').value,
    autoUpdateCheck: $('auto-update').checked,
    language: state.language,
  };
  api.setChoices(choices).catch(showError);
}

async function changeLanguage(code) {
  state.language = code || null;
  await setLanguage(state.language ?? preferredLanguage());
  const select = $('language');
  select.replaceChildren(
    new Option(t('lang.system'), ''),
    ...LANGUAGES.map(([value, name]) => new Option(name, value))
  );
  select.value = state.language ?? '';
  renderAll();
}

// --- Start ------------------------------------------------------------------------------------

function wire() {
  const click = (id, handler) => $(id).addEventListener('click', handler);
  for (const item of document.querySelectorAll('.nav-item')) {
    item.addEventListener('click', () => openTab(item.dataset.tab));
  }
  click('btn-refresh-usb', scan);
  click('btn-open-tunnel', connect);
  click('btn-pair', pair);
  click('btn-open-web', () => api.openPortal(state.port, state.pin).catch(showError));
  $('pin-input').addEventListener('keydown', (e) => e.key === 'Enter' && pair());
  $('device-select').addEventListener('change', (e) => {
    state.serial = e.target.value;
    renderDevices();
  });

  click('btn-pick-folder', async () => {
    try {
      const dir = await api.pickFolder(t('backup.pick_folder'));
      if (dir) state.backupDir = dir;
      $('backup-dir-label').textContent = state.backupDir;
    } catch (error) {
      showError(error);
    }
  });
  click('btn-choose', choose);
  click('btn-start-backup', backUp);
  click('btn-reveal-backup', () => api.reveal(state.lastBackup).catch(showError));

  const pickArchive = (use) => async () => {
    try {
      const path = await api.pickArchive(t('restore.browse'));
      if (path) await use(path);
    } catch (error) {
      showError(error);
    }
  };
  click('btn-pick-archive', pickArchive(setRestoreFile));
  click('btn-open-archive', pickArchive(openArchive));
  click('btn-start-restore', restore);
  click('btn-verify', verify);
  click('btn-archive-restore', () => {
    setRestoreFile(state.archive.path);
    openTab('restore');
  });
  $('archive-search').addEventListener('input', () => renderArchiveList());

  click('btn-cancel-transfer', () => {
    $('btn-cancel-transfer').disabled = true;
    api.cancel();
  });
  click('btn-refresh-restored', () => refreshRestored().catch(showError));
  click('btn-ask-delete', () => {
    $('delete-confirm-input').value = '';
    show('delete-confirm-box', true);
    $('delete-confirm-input').focus();
  });
  click('btn-cancel-delete', () => show('delete-confirm-box', false));
  click('btn-confirm-delete', () => {
    if ($('delete-confirm-input').value.trim() !== 'DELETE') showBanner(t('cleanup.type'), true);
    else deleteRestored();
  });

  click('btn-check-update', () => checkUpdate(true));
  click('btn-download-update', downloadUpdate);
  click('btn-cancel-update', () => api.cancel());
  click('btn-view-release', showNotes);
  click('notes-page', () => api.openReleases().catch(showError));
  click('btn-dismiss-update', () => {
    state.update = null;
    renderUpdate();
  });
  click('btn-skip-update', () => {
    api.skipUpdate().catch(showError);
    state.update = null;
    renderUpdate();
  });

  for (const id of ['backup-compression', 'restore-conflict', 'auto-update']) {
    $(id).addEventListener('change', saveChoices);
  }
  $('language').addEventListener('change', async (e) => {
    clearBanner();
    await changeLanguage(e.target.value);
    saveChoices();
  });

  api.onProgress(showProgress);
  api.onUpdateProgress((p) => {
    const percent = Math.floor((p.downloadedBytes * 100) / p.totalBytes);
    $('btn-download-update').textContent = t('update.downloading', { percent });
  });
  api.onFileDropped((path) => {
    if (!path || state.busy || !/\.(zip|enc)$/i.test(path)) return;
    if (currentTab() === 'archive') openArchive(path);
    else {
      openTab('restore');
      setRestoreFile(path);
    }
  });
}

async function init() {
  const { version, backupDir, prefs } = await api.start();
  state.version = version;
  state.backupDir = backupDir;
  state.choice = Choice.fromCategories(prefs.categories);
  $('backup-compression').value = prefs.compression;
  $('restore-conflict').value = prefs.conflict;
  $('auto-update').checked = prefs.autoUpdateCheck;
  wire();
  openTab('backup');
  await changeLanguage(prefs.language);
  setTimeout(() => checkUpdate(false), 2500);
  await scan();
}

init().catch(showError);
