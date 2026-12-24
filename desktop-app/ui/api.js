// Everything the page can ask the Rust side to do. Failures arrive as { code, args }.
const { invoke } = window.__TAURI__.core;
const { listen } = window.__TAURI__.event;

const on = (name, handler) => listen(name, (event) => handler(event.payload));

export const api = {
  start: () => invoke('start'),
  setChoices: (choices) => invoke('set_choices', { choices }),
  detectDevices: () => invoke('detect_devices'),
  connectUsb: (serial) => invoke('connect_usb', { serial }),
  phoneInfo: (port, pin) => invoke('phone_info', { port, pin }),
  listFiles: (port, pin) => invoke('list_files', { port, pin }),
  restoredInfo: (port, pin) => invoke('restored_info', { port, pin }),
  deleteRestored: (port, pin) => invoke('delete_restored', { port, pin }),
  pickFolder: (title) => invoke('pick_folder', { title }),
  pickArchive: (title) => invoke('pick_archive', { title }),
  reveal: (path) => invoke('reveal', { path }),
  openPortal: (port, pin) => invoke('open_portal', { port, pin }),
  openReleases: () => invoke('open_releases'),
  cancel: () => invoke('cancel'),
  runBackup: (args) => invoke('run_backup', args),
  runRestore: (args) => invoke('run_restore', args),
  inspectArchive: (path) => invoke('inspect_archive', { path }),
  verifyArchive: (path) => invoke('verify_archive', { path }),
  checkUpdate: (manual) => invoke('check_update', { manual }),
  skipUpdate: () => invoke('skip_update'),
  downloadUpdate: () => invoke('download_update'),
  notify: (title, body) => invoke('notify', { title, body }),
  onProgress: (handler) => on('progress', handler),
  onUpdateProgress: (handler) => on('update-progress', handler),
  onFileDropped: (handler) => on('file-dropped', handler),
};
