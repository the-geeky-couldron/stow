'use strict';

const { contextBridge, ipcRenderer, webUtils } = require('electron');

contextBridge.exposeInMainWorld('stowApi', {
  getPathForFile: (file) => webUtils.getPathForFile(file),
  getDefaults: () => ipcRenderer.invoke('stow:get-defaults'),
  detectDevices: () => ipcRenderer.invoke('stow:detect-devices'),
  connectUsb: (serial, port) => ipcRenderer.invoke('stow:connect-usb', { serial, port }),
  getPhoneInfo: (port, pin) => ipcRenderer.invoke('stow:phone-info', { port, pin }),
  getRestoredInfo: (port, pin) => ipcRenderer.invoke('stow:restored-info', { port, pin }),
  deleteAllRestored: (port, pin) => ipcRenderer.invoke('stow:delete-restored', { port, pin }),
  pickFolder: () => ipcRenderer.invoke('stow:pick-folder'),
  pickArchive: () => ipcRenderer.invoke('stow:pick-archive'),
  revealFile: (filePath) => ipcRenderer.invoke('stow:reveal-file', filePath),
  openPortal: (port, pin) => ipcRenderer.invoke('stow:open-portal', { port, pin }),
  cancelTransfer: () => ipcRenderer.invoke('stow:cancel-transfer'),
  runBackup: (params) => ipcRenderer.invoke('stow:run-backup', params),
  runRestore: (params) => ipcRenderer.invoke('stow:run-restore', params),
  checkUpdate: () => ipcRenderer.invoke('stow:check-update'),
  downloadUpdate: (updateInfo) => ipcRenderer.invoke('stow:download-update', updateInfo),
  openUrl: (url) => ipcRenderer.invoke('stow:open-url', url),
  onProgress: (handler) => {
    const wrapped = (_evt, payload) => handler(payload);
    ipcRenderer.on('stow:progress', wrapped);
    return () => ipcRenderer.removeListener('stow:progress', wrapped);
  },
  onUpdateProgress: (handler) => {
    const wrapped = (_evt, payload) => handler(payload);
    ipcRenderer.on('stow:update-progress', wrapped);
    return () => ipcRenderer.removeListener('stow:update-progress', wrapped);
  },
});
