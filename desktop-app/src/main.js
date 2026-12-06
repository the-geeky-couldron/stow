'use strict';

const { app, BrowserWindow, dialog, ipcMain, shell } = require('electron');
const os = require('node:os');
const path = require('node:path');
const bridge = require('./adbBridge');
const updater = require('./updater');

let mainWindow = null;
let activeAbortController = null;

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1020,
    height: 760,
    minWidth: 780,
    minHeight: 620,
    title: 'Stow',
    backgroundColor: '#F6F4EE',
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });

  mainWindow.loadFile(path.join(__dirname, 'index.html'));
  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

app.whenReady().then(() => {
  createWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

ipcMain.handle('stow:get-defaults', () => ({
  defaultBackupDir: path.join(os.homedir(), 'Backups', 'Stow'),
  platform: process.platform,
  appVersion: app.getVersion(),
}));

ipcMain.handle('stow:check-update', async () => {
  return await updater.checkForUpdate(app.getVersion());
});

ipcMain.handle('stow:download-update', async (_evt, updateInfo) => {
  const filePath = await updater.downloadUpdate(updateInfo, (prog) => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('stow:update-progress', prog);
    }
  });
  if (process.platform === 'darwin' || process.platform === 'win32') {
    await shell.openPath(filePath);
  } else {
    shell.showItemInFolder(filePath);
  }
  return { filePath };
});

ipcMain.handle('stow:open-url', (_evt, url) => {
  if (url && /^https:\/\//i.test(url)) shell.openExternal(url);
});

ipcMain.handle('stow:detect-devices', () => bridge.detectDevices());

ipcMain.handle('stow:connect-usb', async (_evt, { serial, port }) => {
  return await bridge.connectUsbTunnel(serial, port || bridge.DEFAULT_PORT);
});

ipcMain.handle('stow:phone-info', async (_evt, { port, pin }) => {
  return await bridge.getPhoneInfo(port || bridge.DEFAULT_PORT, pin);
});

ipcMain.handle('stow:restored-info', async (_evt, { port, pin }) => {
  return await bridge.getRestoredFilesInfo(port || bridge.DEFAULT_PORT, pin);
});

ipcMain.handle('stow:delete-restored', async (_evt, { port, pin }) => {
  return await bridge.deleteAllRestored(port || bridge.DEFAULT_PORT, pin);
});

ipcMain.handle('stow:pick-folder', async () => {
  const res = await dialog.showOpenDialog(mainWindow, {
    title: 'Choose Backup Folder',
    properties: ['openDirectory', 'createDirectory'],
  });
  return res.canceled ? null : res.filePaths[0];
});

ipcMain.handle('stow:pick-archive', async () => {
  const res = await dialog.showOpenDialog(mainWindow, {
    title: 'Choose Stow Backup Archive',
    filters: [{ name: 'Stow Backups', extensions: ['zip', 'enc'] }],
    properties: ['openFile'],
  });
  return res.canceled ? null : res.filePaths[0];
});

ipcMain.handle('stow:reveal-file', (_evt, filePath) => {
  if (filePath) shell.showItemInFolder(filePath);
});

ipcMain.handle('stow:open-portal', (_evt, { port, pin }) => {
  shell.openExternal(`http://127.0.0.1:${port || bridge.DEFAULT_PORT}/?pin=${encodeURIComponent(pin)}`);
});

ipcMain.handle('stow:cancel-transfer', () => {
  if (activeAbortController) {
    activeAbortController.abort();
    activeAbortController = null;
  }
  return { cancelled: true };
});

ipcMain.handle('stow:run-backup', async (_evt, params) => {
  activeAbortController = new AbortController();
  try {
    return await bridge.runBackup({
      ...params,
      signal: activeAbortController.signal,
      onProgress: (payload) => {
        if (mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.webContents.send('stow:progress', payload);
        }
      },
    });
  } finally {
    activeAbortController = null;
  }
});

ipcMain.handle('stow:run-restore', async (_evt, params) => {
  activeAbortController = new AbortController();
  try {
    return await bridge.runRestore({
      ...params,
      signal: activeAbortController.signal,
      onProgress: (payload) => {
        if (mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.webContents.send('stow:progress', payload);
        }
      },
    });
  } finally {
    activeAbortController = null;
  }
});
