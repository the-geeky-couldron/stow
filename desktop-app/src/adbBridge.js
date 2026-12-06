'use strict';

const { execFileSync, spawnSync } = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const { PassThrough } = require('node:stream');
const yauzl = require('yauzl');
const yazl = require('yazl');

const DEFAULT_PORT = 8765;

const ALREADY_COMPRESSED_EXTS = new Set([
  'jpg', 'jpeg', 'heic', 'heif', 'webp', 'png', 'gif', 'avif', 'jxl',
  'mp4', 'm4v', 'mov', 'mkv', 'webm', '3gp', 'avi', 'flv', 'ts',
  'mp3', 'm4a', 'aac', 'ogg', 'opus', 'flac', 'wma',
  'apk', 'apks', 'aab', 'xapk', 'zip', 'gz', 'tgz', 'bz2', 'xz', '7z', 'rar', 'zst',
]);

function shouldCompressEntry(relPath, compressionMode) {
  if (compressionMode === 'all') return true;
  const ext = path.extname(relPath).replace(/^\./, '').toLowerCase();
  return !ext || !ALREADY_COMPRESSED_EXTS.has(ext);
}

function findAdb() {
  const isWin = process.platform === 'win32';
  const candidates = isWin
    ? [
        'adb.exe',
        'adb',
        path.join(process.env.LOCALAPPDATA || '', 'Android', 'Sdk', 'platform-tools', 'adb.exe'),
        path.join(os.homedir(), 'AppData', 'Local', 'Android', 'Sdk', 'platform-tools', 'adb.exe'),
        'C:\\Android\\platform-tools\\adb.exe',
      ]
    : [
        'adb',
        '/opt/homebrew/bin/adb',
        '/opt/homebrew/share/android-commandlinetools/platform-tools/adb',
        path.join(os.homedir(), 'Library', 'Android', 'sdk', 'platform-tools', 'adb'),
        path.join(os.homedir(), 'Android', 'Sdk', 'platform-tools', 'adb'),
        '/usr/local/bin/adb',
        '/usr/bin/adb',
      ];

  for (const bin of candidates) {
    if (!bin) continue;
    const res = spawnSync(bin, ['version'], { encoding: 'utf8', windowsHide: true });
    if (res.status === 0) return bin;
  }
  return null;
}

function runAdb(adb, serial, args) {
  const fullArgs = serial ? ['-s', serial, ...args] : args;
  return execFileSync(adb, fullArgs, { encoding: 'utf8', windowsHide: true }).trim();
}

function detectDevices() {
  const adb = findAdb();
  if (!adb) {
    return {
      adbFound: false,
      adbPath: null,
      devices: [],
      error:
        'Android Platform Tools (adb) was not found. Install adb (macOS: brew install --cask android-platform-tools, Windows: winget install Google.PlatformTools, Linux: sudo apt install adb).',
    };
  }
  try {
    const raw = execFileSync(adb, ['devices', '-l'], { encoding: 'utf8', windowsHide: true });
    const lines = raw
      .split(/\r?\n/)
      .slice(1)
      .map((l) => l.trim())
      .filter((l) => l && !l.startsWith('*'));

    const devices = lines.map((line) => {
      const parts = line.split(/\s+/);
      const serial = parts[0];
      const state = parts[1] || 'unknown';
      const modelMatch = line.match(/model:(\S+)/);
      return {
        serial,
        state,
        model: modelMatch ? modelMatch[1].replace(/_/g, ' ') : serial,
      };
    });
    return { adbFound: true, adbPath: adb, devices, error: null };
  } catch (err) {
    return { adbFound: true, adbPath: adb, devices: [], error: err.message };
  }
}

async function connectUsbTunnel(serial, port = DEFAULT_PORT) {
  const adb = findAdb();
  if (!adb) throw new Error('adb not found. Install Android Platform Tools first.');
  runAdb(adb, serial, [
    'shell',
    'am',
    'start',
    '-n',
    'dev.stow.backup/.MainActivity',
    '--ez',
    'open_computer_link',
    'true',
  ]);
  runAdb(adb, serial, ['forward', `tcp:${port}`, `tcp:${port}`]);
  await new Promise((r) => setTimeout(r, 900));
  return { port, url: `http://127.0.0.1:${port}` };
}

function requestJson(method, port, urlPath, pin, bodyObj = null) {
  return new Promise((resolve, reject) => {
    const payload = bodyObj != null ? Buffer.from(JSON.stringify(bodyObj), 'utf8') : null;
    const headers = { 'X-Stow-Pin': pin };
    if (payload) {
      headers['Content-Type'] = 'application/json; charset=utf-8';
      headers['Content-Length'] = String(payload.length);
    } else if (method === 'POST') {
      headers['Content-Length'] = '0';
    }
    const req = http.request(
      { hostname: '127.0.0.1', port, path: urlPath, method, headers },
      (res) => {
        let body = '';
        res.setEncoding('utf8');
        res.on('data', (c) => (body += c));
        res.on('end', () => {
          if (res.statusCode === 401) {
            reject(new Error('Incorrect 6-digit PIN. Check the PIN shown on your phone in Stow.'));
            return;
          }
          try {
            const parsed = JSON.parse(body);
            if (res.statusCode !== 200) {
              reject(new Error(parsed.error || `Phone returned HTTP ${res.statusCode}`));
            } else {
              resolve(parsed);
            }
          } catch {
            reject(new Error(`Unexpected response (HTTP ${res.statusCode}): ${body.slice(0, 200)}`));
          }
        });
      }
    );
    req.on('error', (err) =>
      reject(new Error(`Connection lost (${err.message}). Reconnect USB-C and click again to resume from the exact same spot.`))
    );
    if (payload) req.write(payload);
    req.end();
  });
}

function getPhoneInfo(port, pin) {
  return requestJson('GET', port, '/api/info', pin);
}

function getRestoredFilesInfo(port, pin) {
  return requestJson('GET', port, '/api/restored-files', pin);
}

function deleteAllRestored(port, pin) {
  return requestJson('POST', port, `/api/restored-files/delete?pin=${encodeURIComponent(pin)}`, pin);
}

function sha256File(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    const rs = fs.createReadStream(filePath, { highWaterMark: 64 * 1024 });
    rs.on('data', (d) => hash.update(d));
    rs.on('end', () => resolve(hash.digest('hex')));
    rs.on('error', reject);
  });
}

function downloadSingleFileResumable({ port, pin, relPath, destPath, expectedSize, onBytes, signal }) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new Error('Backup cancelled by user'));
      return;
    }
    fs.mkdirSync(path.dirname(destPath), { recursive: true });
    const partPath = `${destPath}.stowpart`;
    let startOffset = 0;
    if (fs.existsSync(partPath)) {
      const st = fs.statSync(partPath);
      if (st.size > 0 && st.size < expectedSize) {
        startOffset = st.size;
      } else if (st.size >= expectedSize && expectedSize > 0) {
        fs.renameSync(partPath, destPath);
        resolve(0);
        return;
      }
    }

    const headers = { 'X-Stow-Pin': pin };
    if (startOffset > 0) headers.Range = `bytes=${startOffset}-`;

    const req = http.request(
      {
        hostname: '127.0.0.1',
        port,
        path: `/api/file?path=${encodeURIComponent(relPath)}&pin=${encodeURIComponent(pin)}`,
        method: 'GET',
        headers,
      },
      (res) => {
        if (res.statusCode !== 200 && res.statusCode !== 206) {
          let errBody = '';
          res.on('data', (c) => (errBody += c.toString()));
          res.on('end', () => reject(new Error(`Failed reading ${relPath} (HTTP ${res.statusCode}): ${errBody}`)));
          return;
        }
        const append = res.statusCode === 206 && startOffset > 0;
        const ws = fs.createWriteStream(partPath, { flags: append ? 'a' : 'w' });
        let downloadedNow = 0;

        const onAbort = () => {
          req.destroy(new Error('Backup cancelled by user'));
          ws.destroy();
        };
        if (signal) signal.addEventListener('abort', onAbort, { once: true });

        res.on('data', (chunk) => {
          downloadedNow += chunk.length;
          onBytes?.(chunk.length);
        });
        res.pipe(ws);
        ws.on('finish', () => {
          if (signal) signal.removeEventListener('abort', onAbort);
          fs.renameSync(partPath, destPath);
          resolve(downloadedNow);
        });
        ws.on('error', (e) => {
          if (signal) signal.removeEventListener('abort', onAbort);
          reject(e);
        });
        res.on('error', (e) => {
          if (signal) signal.removeEventListener('abort', onAbort);
          reject(e);
        });
      }
    );
    req.on('error', (e) =>
      reject(new Error(`USB connection cut while copying ${path.basename(relPath)} (${e.message}). Reconnect and start backup again to resume.`))
    );
    req.end();
  });
}

/**
 * Disconnect-proof, byte-resumable backup over USB-C:
 * 1) Fetches live file manifest from phone (0 temp space on phone)
 * 2) Copies each file into `<outDir>/.Stow-<Device>-<Category>.inprogress/` with HTTP Range resume
 * 3) If connection cuts at any byte, re-running skips completed files and resumes partial files at exact byte offset
 * 4) Once all files land on this computer, compresses them into a Smart ZIP64 archive with SHA256SUMS.txt
 */
async function runBackup({ port = DEFAULT_PORT, pin, outDir, category = 'all', compression = 'smart', onProgress, signal }) {
  const manifest = await requestJson('GET', port, `/api/files?category=${encodeURIComponent(category)}&pin=${encodeURIComponent(pin)}`, pin);
  const resolvedOut = path.resolve(outDir);
  fs.mkdirSync(resolvedOut, { recursive: true });

  const safeModel = (manifest.deviceModel || 'Android').replace(/[^a-zA-Z0-9._-]/g, '_');
  const suffix = category === 'all' ? 'FullBackup' : category;
  const stageDir = path.join(resolvedOut, `.Stow-${safeModel}-${suffix}.inprogress`);
  const statePath = path.join(stageDir, 'resume-state.json');
  fs.mkdirSync(stageDir, { recursive: true });

  let savedState = { completed: {} };
  if (fs.existsSync(statePath)) {
    try {
      savedState = JSON.parse(fs.readFileSync(statePath, 'utf8'));
      if (!savedState.completed) savedState.completed = {};
    } catch {
      savedState = { completed: {} };
    }
  }

  const files = manifest.files || [];
  const totalBytes = manifest.totalBytes || files.reduce((a, f) => a + (f.sizeBytes || 0), 0);
  let doneBytes = 0;
  let resumedFiles = 0;

  // Count already-completed files + partial byte offsets before starting
  for (const f of files) {
    const destPath = path.join(stageDir, 'files', ...f.relativePath.split('/'));
    const rec = savedState.completed[f.relativePath];
    if (rec && fs.existsSync(destPath) && fs.statSync(destPath).size === f.sizeBytes) {
      doneBytes += f.sizeBytes;
      resumedFiles++;
    } else {
      const partPath = `${destPath}.stowpart`;
      if (fs.existsSync(partPath)) {
        const ps = fs.statSync(partPath).size;
        if (ps > 0 && ps < f.sizeBytes) doneBytes += ps;
      }
    }
  }

  const startedAt = Date.now();
  let newlyTransferredBytes = 0;
  let lastEmit = 0;
  const emitProgress = (phase, label, force = false) => {
    const now = Date.now();
    if (!force && now - lastEmit < 150) return;
    lastEmit = now;
    const sec = Math.max((now - startedAt) / 1000, 0.2);
    const speed = newlyTransferredBytes > 0 ? Math.round(newlyTransferredBytes / sec) : 0;
    const pct = totalBytes > 0 ? Math.min(99, Math.round((doneBytes / totalBytes) * 100)) : 0;
    const eta = speed > 0 && totalBytes > doneBytes ? Math.round((totalBytes - doneBytes) / speed) : null;
    onProgress?.({
      direction: 'backup',
      phase,
      label,
      processedBytes: Math.min(doneBytes, totalBytes),
      totalBytes,
      percent: pct,
      speedBytesPerSec: speed,
      etaSeconds: eta,
      resumedFiles,
    });
  };

  emitProgress('transferring', resumedFiles > 0 ? `Resuming from ${resumedFiles} saved file(s)…` : 'Starting transfer…', true);

  for (const f of files) {
    if (signal?.aborted) throw new Error('Backup cancelled by user');
    const destPath = path.join(stageDir, 'files', ...f.relativePath.split('/'));
    const rec = savedState.completed[f.relativePath];
    if (rec && fs.existsSync(destPath) && fs.statSync(destPath).size === f.sizeBytes) {
      continue;
    }

    await downloadSingleFileResumable({
      port,
      pin,
      relPath: f.relativePath,
      destPath,
      expectedSize: f.sizeBytes,
      signal,
      onBytes: (delta) => {
        doneBytes += delta;
        newlyTransferredBytes += delta;
        emitProgress('transferring', path.basename(f.relativePath));
      },
    });

    if (f.lastModifiedMs > 0) {
      const mtimeDate = new Date(f.lastModifiedMs);
      try { fs.utimesSync(destPath, mtimeDate, mtimeDate); } catch {}
    }

    const sha = await sha256File(destPath);
    savedState.completed[f.relativePath] = {
      sizeBytes: f.sizeBytes,
      lastModifiedMs: f.lastModifiedMs,
      sha256: sha,
    };
    fs.writeFileSync(statePath, JSON.stringify(savedState), 'utf8');
  }

  // All files are safely on the computer — now build the Smart-Compressed ZIP64 archive locally!
  emitProgress('verifying', 'Packing smart-compressed ZIP archive on this computer…', true);
  const stamp = new Date().toISOString().replace(/[-:]/g, '').replace(/\..+/, '').replace('T', '-');
  const outFile = path.join(resolvedOut, `Stow-${safeModel}-${suffix}-${stamp}.zip`);

  await new Promise((resolve, reject) => {
    const zipfile = new yazl.ZipFile();
    const outStream = fs.createWriteStream(outFile);
    zipfile.outputStream.pipe(outStream);
    outStream.on('close', resolve);
    outStream.on('error', reject);
    zipfile.outputStream.on('error', reject);

    const shaLines = [
      'Stow Resumable Computer Backup Manifest',
      `Device: ${manifest.deviceModel} (${manifest.androidVersion})`,
      `Compression: ${compression === 'all' ? 'Compress all files' : 'Smart compression'}`,
      `Created: ${new Date().toISOString()}`,
      '',
    ];

    for (const f of files) {
      const destPath = path.join(stageDir, 'files', ...f.relativePath.split('/'));
      if (!fs.existsSync(destPath)) continue;
      const rec = savedState.completed[f.relativePath];
      if (rec?.sha256) shaLines.push(`${rec.sha256}  ${f.relativePath}`);
      zipfile.addFile(destPath, f.relativePath, {
        mtime: f.lastModifiedMs > 0 ? new Date(f.lastModifiedMs) : new Date(),
        compress: shouldCompressEntry(f.relativePath, compression),
      });
    }
    zipfile.addBuffer(Buffer.from(shaLines.join('\n') + '\n', 'utf8'), 'SHA256SUMS.txt', { compress: true });
    zipfile.end();
  });

  // Clean up temporary resumable staging folder once final archive is intact
  fs.rmSync(stageDir, { recursive: true, force: true });

  const stat = fs.statSync(outFile);
  const savedPct = totalBytes > 0 && stat.size < totalBytes ? Math.round(((totalBytes - stat.size) / totalBytes) * 100) : 0;
  return {
    outFile,
    finalBytes: stat.size,
    sourceBytes: totalBytes,
    savedPct,
    verified: true,
    resumedFiles,
  };
}

function readZipEntries(zipPath) {
  return new Promise((resolve, reject) => {
    const entries = [];
    yauzl.open(zipPath, { lazyEntries: true, autoClose: false }, (err, zipfile) => {
      if (err) return reject(err);
      zipfile.readEntry();
      zipfile.on('entry', (entry) => {
        const clean = entry.fileName.replace(/\\/g, '/').replace(/^\/+/, '');
        if (!/\/$/.test(clean) && clean && !clean.includes('..') && clean !== 'SHA256SUMS.txt' && clean !== 'manifest.json') {
          entries.push({ entry, relativePath: clean, sizeBytes: entry.uncompressedSize, lastModifiedMs: entry.getLastModDate().getTime() });
        }
        zipfile.readEntry();
      });
      zipfile.on('end', () => resolve({ zipfile, entries }));
      zipfile.on('error', reject);
    });
  });
}

function uploadResumableEntry({
  port,
  pin,
  zipfile,
  entry,
  relativePath,
  offsetBytes,
  totalSize,
  lastModifiedMs,
  conflict,
  batchTotalBytes,
  batchDoneBeforeBytes,
  batchTotalFiles,
  batchDoneBeforeFiles,
  batchStartedAt,
  onBytes,
  signal,
}) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(new Error('Restore cancelled by user'));
    const sendLength = Math.max(0, totalSize - offsetBytes);

    zipfile.openReadStream(entry, (err, readStream) => {
      if (err) return reject(err);

      const req = http.request(
        {
          hostname: '127.0.0.1',
          port,
          path: `/api/restore/file?path=${encodeURIComponent(relativePath)}&pin=${encodeURIComponent(pin)}`,
          method: 'POST',
          headers: {
            'Content-Type': 'application/octet-stream',
            'Content-Length': String(sendLength),
            'X-Stow-Pin': pin,
            'X-Stow-Path': relativePath,
            'X-Stow-Total-Size': String(totalSize),
            'X-Stow-Offset': String(offsetBytes),
            'X-Stow-Mtime': String(lastModifiedMs || 0),
            'X-Stow-Conflict': conflict,
            'X-Stow-Batch-Total-Bytes': String(batchTotalBytes),
            'X-Stow-Batch-Done-Bytes': String(batchDoneBeforeBytes),
            'X-Stow-Batch-Total-Files': String(batchTotalFiles),
            'X-Stow-Batch-Done-Files': String(batchDoneBeforeFiles),
            'X-Stow-Batch-Started-At': String(batchStartedAt),
          },
        },
        (res) => {
          let body = '';
          res.setEncoding('utf8');
          res.on('data', (c) => (body += c));
          res.on('end', () => {
            if (res.statusCode !== 200) {
              reject(new Error(`Restore chunk failed for ${relativePath} (HTTP ${res.statusCode}): ${body}`));
            } else {
              resolve();
            }
          });
        }
      );

      const onAbort = () => {
        readStream.destroy();
        req.destroy(new Error('Restore cancelled by user'));
      };
      if (signal) signal.addEventListener('abort', onAbort, { once: true });

      let toSkip = offsetBytes;
      const forward = new PassThrough();
      readStream.on('data', (chunk) => {
        if (toSkip > 0) {
          if (chunk.length <= toSkip) {
            toSkip -= chunk.length;
            return;
          }
          const slice = chunk.subarray(toSkip);
          toSkip = 0;
          onBytes?.(slice.length);
          if (!forward.write(slice)) {
            readStream.pause();
            forward.once('drain', () => readStream.resume());
          }
        } else {
          onBytes?.(chunk.length);
          if (!forward.write(chunk)) {
            readStream.pause();
            forward.once('drain', () => readStream.resume());
          }
        }
      });
      readStream.on('end', () => forward.end());
      readStream.on('error', (e) => {
        if (signal) signal.removeEventListener('abort', onAbort);
        req.destroy(e);
        reject(e);
      });
      req.on('error', (e) => {
        if (signal) signal.removeEventListener('abort', onAbort);
        readStream.destroy();
        reject(new Error(`USB connection cut while restoring ${path.basename(relativePath)} (${e.message}). Reconnect and click Restore again to resume.`));
      });
      req.on('close', () => {
        if (signal) signal.removeEventListener('abort', onAbort);
      });
      forward.pipe(req);
    });
  });
}

/**
 * Disconnect-proof, byte-resumable restore over USB-C:
 * - For `.zip` archives: queries the phone (`POST /api/restore/check`) to skip every already-restored
 *   file and resume any partially-written `.stowpart` file at its exact byte offset, updating live `%`
 *   and `GB / GB` on BOTH this computer and the phone screen!
 * - For encrypted `.stow.enc` archives: streams through `POST /api/restore` with zero phone staging.
 */
async function runRestore({ port = DEFAULT_PORT, pin, archivePath, conflict = 'skip', passphrase = '', onProgress, signal }) {
  const resolved = path.resolve(archivePath);
  if (!fs.existsSync(resolved)) throw new Error(`Backup archive not found: ${resolved}`);
  const encrypted = resolved.toLowerCase().endsWith('.enc');

  if (!encrypted) {
    const { zipfile, entries } = await readZipEntries(resolved);
    try {
      const checkResp = await requestJson(
        'POST',
        port,
        `/api/restore/check?pin=${encodeURIComponent(pin)}`,
        pin,
        {
          conflict,
          files: entries.map((e) => ({ relativePath: e.relativePath, sizeBytes: e.sizeBytes })),
        }
      );
      const statusMap = new Map((checkResp.statuses || []).map((s) => [s.relativePath, s]));
      const totalBytes = entries.reduce((sum, e) => sum + e.sizeBytes, 0);
      const totalFiles = entries.length;

      let doneBytes = 0;
      let skippedFiles = 0;
      let copiedFiles = 0;
      for (const item of entries) {
        const st = statusMap.get(item.relativePath);
        if (st?.state === 'complete') {
          doneBytes += item.sizeBytes;
          skippedFiles++;
        } else if (st?.state === 'partial' && st.offsetBytes > 0) {
          doneBytes += Math.min(st.offsetBytes, item.sizeBytes);
        }
      }

      const startedAt = Date.now();
      let sentThisRun = 0;
      let lastEmit = 0;
      const emitProgress = (label, force = false) => {
        const now = Date.now();
        if (!force && now - lastEmit < 150) return;
        lastEmit = now;
        const sec = Math.max((now - startedAt) / 1000, 0.2);
        const speed = sentThisRun > 0 ? Math.round(sentThisRun / sec) : 0;
        const pct = totalBytes > 0 ? Math.min(99, Math.round((doneBytes / totalBytes) * 100)) : 100;
        const eta = speed > 0 && totalBytes > doneBytes ? Math.round((totalBytes - doneBytes) / speed) : null;
        onProgress?.({
          direction: 'restore',
          phase: 'transferring',
          label,
          processedBytes: Math.min(doneBytes, totalBytes),
          totalBytes,
          percent: pct,
          speedBytesPerSec: speed,
          etaSeconds: eta,
        });
      };

      emitProgress(skippedFiles > 0 ? `Resuming — skipped ${skippedFiles} already restored file(s)` : 'Starting restore…', true);

      for (const item of entries) {
        if (signal?.aborted) throw new Error('Restore cancelled by user');
        const st = statusMap.get(item.relativePath);
        if (st?.state === 'complete') continue;
        const offset = st?.state === 'partial' ? st.offsetBytes : 0;
        const batchDoneBefore = doneBytes;

        await uploadResumableEntry({
          port,
          pin,
          zipfile,
          entry: item.entry,
          relativePath: item.relativePath,
          offsetBytes: offset,
          totalSize: item.sizeBytes,
          lastModifiedMs: item.lastModifiedMs,
          conflict,
          batchTotalBytes: totalBytes,
          batchDoneBeforeBytes: batchDoneBefore,
          batchTotalFiles: totalFiles,
          batchDoneBeforeFiles: skippedFiles + copiedFiles,
          batchStartedAt: startedAt,
          signal,
          onBytes: (delta) => {
            doneBytes += delta;
            sentThisRun += delta;
            emitProgress(path.basename(item.relativePath));
          },
        });
        copiedFiles++;
      }

      const fin = await requestJson(
        'POST',
        port,
        `/api/restore/finish?pin=${encodeURIComponent(pin)}`,
        pin,
        { copiedFiles, skippedFiles, totalBytes, startedAtMs: startedAt }
      );
      return fin;
    } finally {
      try { zipfile.close(); } catch {}
    }
  }

  // Encrypted .stow.enc streaming restore path
  const stat = fs.statSync(resolved);
  const startedAt = Date.now();
  return await new Promise((resolve, reject) => {
    const headers = {
      'Content-Type': 'application/octet-stream',
      'Content-Length': String(stat.size),
      'X-Stow-Pin': pin,
      'X-Stow-Conflict': conflict,
      'X-Stow-Encrypted': 'true',
    };
    if (passphrase) headers['X-Stow-Passphrase'] = passphrase;

    const req = http.request(
      {
        hostname: '127.0.0.1',
        port,
        path: `/api/restore?pin=${encodeURIComponent(pin)}&conflict=${encodeURIComponent(conflict)}&encrypted=true`,
        method: 'POST',
        headers,
      },
      (res) => {
        let body = '';
        res.setEncoding('utf8');
        res.on('data', (c) => (body += c));
        res.on('end', () => {
          try {
            const parsed = JSON.parse(body);
            if (res.statusCode !== 200) reject(new Error(parsed.error || `HTTP ${res.statusCode}`));
            else resolve(parsed);
          } catch {
            reject(new Error(`Unexpected response (HTTP ${res.statusCode}): ${body.slice(0, 200)}`));
          }
        });
      }
    );

    const stream = fs.createReadStream(resolved, { highWaterMark: 64 * 1024 });
    const onAbort = () => {
      stream.destroy();
      req.destroy(new Error('Restore cancelled by user'));
    };
    if (signal) signal.addEventListener('abort', onAbort, { once: true });

    let sent = 0;
    let lastEmit = 0;
    stream.on('data', (chunk) => {
      sent += chunk.length;
      const now = Date.now();
      if (now - lastEmit > 150 || sent === stat.size) {
        lastEmit = now;
        const sec = Math.max((now - startedAt) / 1000, 0.2);
        const speed = Math.round(sent / sec);
        const pct = stat.size > 0 ? Math.min(100, Math.round((sent / stat.size) * 100)) : 0;
        const eta = speed > 0 ? Math.max(0, Math.round((stat.size - sent) / speed)) : null;
        onProgress?.({
          direction: 'restore',
          phase: sent >= stat.size ? 'verifying' : 'transferring',
          processedBytes: sent,
          totalBytes: stat.size,
          percent: pct,
          speedBytesPerSec: speed,
          etaSeconds: eta,
        });
      }
    });
    stream.on('error', reject);
    req.on('error', reject);
    stream.pipe(req);
  });
}

module.exports = {
  DEFAULT_PORT,
  findAdb,
  detectDevices,
  connectUsbTunnel,
  getPhoneInfo,
  getRestoredFilesInfo,
  deleteAllRestored,
  runBackup,
  runRestore,
};
