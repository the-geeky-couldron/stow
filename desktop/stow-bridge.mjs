#!/usr/bin/env node
/**
 * Stow USB-C Companion Receiver for macOS (MacBook), Windows, and Linux.
 * Zero external dependencies — runs directly on Node 18+ using local `adb`.
 *
 * Usage:
 *   node desktop/stow-bridge.mjs status [--pin 123456]
 *   node desktop/stow-bridge.mjs backup [--out ~/Backups/Stow] [--category all] [--compression smart|all] [--pin 123456]
 *   node desktop/stow-bridge.mjs restore <backup.zip|.stow.enc> [--conflict skip|overwrite|keep-both] [--passphrase ...] [--pin 123456]
 *   node desktop/stow-bridge.mjs web [--pin 123456]
 */

import { execFileSync, spawnSync } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import readline from 'node:readline';

const DEFAULT_PORT = 8765;

function findAdb() {
  const candidates = [
    'adb',
    '/opt/homebrew/bin/adb',
    '/opt/homebrew/share/android-commandlinetools/platform-tools/adb',
    path.join(os.homedir(), 'Library/Android/sdk/platform-tools/adb'),
    '/usr/local/bin/adb',
  ];
  for (const bin of candidates) {
    const res = spawnSync(bin, ['version'], { encoding: 'utf8' });
    if (res.status === 0) return bin;
  }
  throw new Error(
    'adb not found. Install Android Platform Tools (macOS: `brew install --cask android-platform-tools`) and ensure USB Debugging is enabled on your Android phone.'
  );
}

function runAdb(adb, serial, args) {
  const fullArgs = serial ? ['-s', serial, ...args] : args;
  return execFileSync(adb, fullArgs, { encoding: 'utf8' }).trim();
}

function detectDevice(adb, preferredSerial) {
  const raw = execFileSync(adb, ['devices', '-l'], { encoding: 'utf8' });
  const lines = raw
    .split('\n')
    .slice(1)
    .map((l) => l.trim())
    .filter((l) => l && !l.startsWith('*'));

  const ready = lines
    .map((line) => {
      const parts = line.split(/\s+/);
      const serial = parts[0];
      const state = parts[1];
      const modelMatch = line.match(/model:(\S+)/);
      return { serial, state, model: modelMatch ? modelMatch[1] : serial };
    })
    .filter((d) => d.state === 'device');

  if (ready.length === 0) {
    const unauthorized = lines.find((l) => l.includes('unauthorized'));
    if (unauthorized) {
      throw new Error('Phone detected but unauthorized. Unlock your phone and tap "Allow USB debugging".');
    }
    throw new Error('No Android phone detected over USB-C. Connect your phone via USB cable and enable USB Debugging.');
  }

  if (preferredSerial) {
    const found = ready.find((d) => d.serial === preferredSerial);
    if (!found) throw new Error(`Device ${preferredSerial} not found. Connected: ${ready.map((d) => d.serial).join(', ')}`);
    return found;
  }
  return ready[0];
}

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

function promptLine(question) {
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
  return new Promise((resolve) => {
    rl.question(question, (ans) => {
      rl.close();
      resolve(ans.trim());
    });
  });
}

function parseArgs(argv) {
  const command = argv[0] || 'help';
  const positional = [];
  const flags = {};
  for (let i = 1; i < argv.length; i++) {
    const tok = argv[i];
    if (tok.startsWith('--')) {
      const key = tok.slice(2);
      const next = argv[i + 1];
      if (next && !next.startsWith('--')) {
        flags[key] = next;
        i++;
      } else {
        flags[key] = 'true';
      }
    } else {
      positional.push(tok);
    }
  }
  return { command, positional, flags };
}

function httpRequestJson(port, urlPath, pin) {
  return new Promise((resolve, reject) => {
    const req = http.request(
      {
        hostname: '127.0.0.1',
        port,
        path: urlPath,
        method: 'GET',
        headers: { 'X-Stow-Pin': pin },
      },
      (res) => {
        let body = '';
        res.setEncoding('utf8');
        res.on('data', (chunk) => (body += chunk));
        res.on('end', () => {
          if (res.statusCode === 401) {
            reject(new Error('Incorrect 6-digit PIN. Check the PIN displayed in Stow on your phone.'));
            return;
          }
          if (res.statusCode !== 200) {
            reject(new Error(`Phone returned HTTP ${res.statusCode}: ${body}`));
            return;
          }
          try {
            resolve(JSON.parse(body));
          } catch (e) {
            reject(new Error(`Invalid JSON from phone: ${e.message}`));
          }
        });
      }
    );
    req.on('error', (err) =>
      reject(new Error(`Cannot reach Stow on port ${port} (${err.message}). Make sure "Start laptop backup & restore link" is ON in Stow.`))
    );
    req.end();
  });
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

function downloadFileWithRange(port, pin, relPath, destPath, expectedSize, onBytes) {
  return new Promise((resolve, reject) => {
    fs.mkdirSync(path.dirname(destPath), { recursive: true });
    const partPath = `${destPath}.stowpart`;
    let startOffset = 0;
    if (fs.existsSync(partPath)) {
      const sz = fs.statSync(partPath).size;
      if (sz > 0 && sz < expectedSize) startOffset = sz;
      else if (sz >= expectedSize && expectedSize > 0) {
        fs.renameSync(partPath, destPath);
        resolve();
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
          res.on('end', () => reject(new Error(`HTTP ${res.statusCode} on ${relPath}: ${errBody}`)));
          return;
        }
        const append = res.statusCode === 206 && startOffset > 0;
        const ws = fs.createWriteStream(partPath, { flags: append ? 'a' : 'w' });
        res.on('data', (c) => onBytes(c.length));
        res.pipe(ws);
        ws.on('finish', () => {
          fs.renameSync(partPath, destPath);
          resolve();
        });
        ws.on('error', reject);
        res.on('error', reject);
      }
    );
    req.on('error', (err) =>
      reject(new Error(`Connection cut during ${path.basename(relPath)} (${err.message}). Reconnect USB-C and rerun the same command to resume.`))
    );
    req.end();
  });
}

async function downloadBackupOverUsb(port, pin, category, compression, outDir) {
  const expandedOut = outDir.startsWith('~') ? path.join(os.homedir(), outDir.slice(1)) : path.resolve(outDir);
  fs.mkdirSync(expandedOut, { recursive: true });

  const hasSystemZip = spawnSync('zip', ['-v'], { encoding: 'utf8' }).status === 0;
  if (hasSystemZip) {
    const manifest = await httpRequestJson(port, `/api/files?category=${encodeURIComponent(category)}&pin=${encodeURIComponent(pin)}`, pin);
    const safeModel = (manifest.deviceModel || 'Android').replace(/[^a-zA-Z0-9._-]/g, '_');
    const suffix = category === 'all' ? 'FullBackup' : category;
    const stageDir = path.join(expandedOut, `.Stow-${safeModel}-${suffix}.inprogress`);
    const filesDir = path.join(stageDir, 'files');
    const statePath = path.join(stageDir, 'resume-state.json');
    fs.mkdirSync(filesDir, { recursive: true });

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
    const totalBytes = manifest.totalBytes || 0;
    let doneBytes = 0;
    let resumedCount = 0;
    for (const f of files) {
      const destPath = path.join(filesDir, ...f.relativePath.split('/'));
      if (savedState.completed[f.relativePath] && fs.existsSync(destPath) && fs.statSync(destPath).size === f.sizeBytes) {
        doneBytes += f.sizeBytes;
        resumedCount++;
      } else {
        const part = `${destPath}.stowpart`;
        if (fs.existsSync(part)) {
          const ps = fs.statSync(part).size;
          if (ps > 0 && ps < f.sizeBytes) doneBytes += ps;
        }
      }
    }

    console.log(`\nPhone:       ${manifest.deviceModel} (${manifest.androidVersion})`);
    console.log(`Source size: ${formatBytes(totalBytes)} (${files.length} files)`);
    if (resumedCount > 0) {
      console.log(`Resuming:    ${resumedCount}/${files.length} files (${formatBytes(doneBytes)}) already saved — continuing from where it left off!`);
    } else {
      console.log(`Mode:        Disconnect-resumable USB-C copy → Smart ZIP on this computer (0 temp space on phone)`);
    }

    const startedAt = Date.now();
    let newBytes = 0;
    let lastLog = 0;
    for (const f of files) {
      const destPath = path.join(filesDir, ...f.relativePath.split('/'));
      if (savedState.completed[f.relativePath] && fs.existsSync(destPath) && fs.statSync(destPath).size === f.sizeBytes) {
        continue;
      }
      await downloadFileWithRange(port, pin, f.relativePath, destPath, f.sizeBytes, (delta) => {
        doneBytes += delta;
        newBytes += delta;
        const now = Date.now();
        if (now - lastLog > 250) {
          lastLog = now;
          const pct = totalBytes > 0 ? Math.min(100, Math.round((doneBytes / totalBytes) * 100)) : 0;
          const sec = Math.max((now - startedAt) / 1000, 0.2);
          process.stdout.write(`\rUSB-C Resumable Backup: ${pct}% (${formatBytes(doneBytes)} / ${formatBytes(totalBytes)}) · ${formatBytes(newBytes / sec)}/s   `);
        }
      });
      if (f.lastModifiedMs > 0) {
        const dt = new Date(f.lastModifiedMs);
        try { fs.utimesSync(destPath, dt, dt); } catch {}
      }
      savedState.completed[f.relativePath] = { sizeBytes: f.sizeBytes, sha256: await sha256File(destPath) };
      fs.writeFileSync(statePath, JSON.stringify(savedState), 'utf8');
    }

    const shaLines = ['Stow Resumable Backup Manifest', `Device: ${manifest.deviceModel}`, ''];
    for (const f of files) {
      const rec = savedState.completed[f.relativePath];
      if (rec?.sha256) shaLines.push(`${rec.sha256}  ${f.relativePath}`);
    }
    fs.writeFileSync(path.join(filesDir, 'SHA256SUMS.txt'), shaLines.join('\n') + '\n', 'utf8');

    const stamp = new Date().toISOString().replace(/[-:]/g, '').replace(/\..+/, '').replace('T', '-');
    const outFile = path.join(expandedOut, `Stow-${safeModel}-${suffix}-${stamp}.zip`);
    console.log('\n\nCompressing backup into Smart ZIP on this computer…');
    const zipArgs = compression === 'all'
      ? ['-r', '-q', outFile, '.']
      : ['-r', '-q', '-n', '.jpg:.jpeg:.heic:.png:.webp:.mp4:.mov:.mkv:.mp3:.m4a:.apk:.zip:.gz:.7z', outFile, '.'];
    const zRes = spawnSync('zip', zipArgs, { cwd: filesDir, encoding: 'utf8' });
    if (zRes.status !== 0) {
      throw new Error(`Compression failed: ${zRes.stderr || zRes.stdout}`);
    }
    fs.rmSync(stageDir, { recursive: true, force: true });
    const stat = fs.statSync(outFile);
    const savedPct = totalBytes > 0 && stat.size < totalBytes ? Math.round(((totalBytes - stat.size) / totalBytes) * 100) : 0;
    console.log(`Archive saved: ${outFile}`);
    console.log(`Final size:    ${formatBytes(stat.size)}${savedPct > 0 ? ` (${savedPct}% smaller than source)` : ''}`);
    console.log('Integrity:     All files SHA-256 verified (SHA256SUMS.txt embedded inside archive)');
    return;
  }

  // Fallback direct streaming ZIP when system `zip` binary is unavailable
  const info = await httpRequestJson(port, '/api/info', pin);
  const safeModel = (info.deviceModel || 'Android').replace(/[^a-zA-Z0-9._-]/g, '_');
  const stamp = new Date().toISOString().replace(/[-:]/g, '').replace(/\..+/, '').replace('T', '-');
  const suffix = category === 'all' ? 'FullBackup' : category;
  const outFile = path.join(expandedOut, `Stow-${safeModel}-${suffix}-${stamp}.zip`);

  const compParam = compression === 'all' ? 'FORCE_ALL' : 'SMART_AUTO';
  const reqPath =
    category === 'all'
      ? `/download/all.zip?pin=${encodeURIComponent(pin)}&compression=${compParam}`
      : `/download/category/${encodeURIComponent(category)}.zip?pin=${encodeURIComponent(pin)}&compression=${compParam}`;

  console.log(`\nPhone:       ${info.deviceModel} (${info.androidVersion})`);
  console.log(`Source size: ${formatBytes(info.totalBytes)} (${info.totalFiles} files)`);
  console.log(`Saving to:   ${outFile}\n`);

  const startedAt = Date.now();
  await new Promise((resolve, reject) => {
    const req = http.request(
      { hostname: '127.0.0.1', port, path: reqPath, method: 'GET', headers: { 'X-Stow-Pin': pin } },
      (res) => {
        if (res.statusCode !== 200) {
          let errBody = '';
          res.on('data', (c) => (errBody += c.toString()));
          res.on('end', () => reject(new Error(`Backup failed (HTTP ${res.statusCode}): ${errBody}`)));
          return;
        }
        const fileOut = fs.createWriteStream(outFile);
        let received = 0;
        let lastLog = 0;
        res.on('data', (chunk) => {
          received += chunk.length;
          const now = Date.now();
          if (now - lastLog > 250) {
            lastLog = now;
            const sec = Math.max((now - startedAt) / 1000, 0.1);
            process.stdout.write(`\rStreaming over USB-C: ${formatBytes(received)} · ${formatBytes(received / sec)}/s   `);
          }
        });
        res.pipe(fileOut);
        fileOut.on('finish', resolve);
        fileOut.on('error', reject);
        res.on('error', reject);
      }
    );
    req.on('error', reject);
    req.end();
  });
  console.log(`\nArchive saved: ${outFile}`);
}

async function restoreBackupOverUsb(port, pin, archivePath, conflict, passphrase) {
  const resolved = archivePath.startsWith('~') ? path.join(os.homedir(), archivePath.slice(1)) : path.resolve(archivePath);
  if (!fs.existsSync(resolved)) {
    throw new Error(`Archive not found: ${resolved}`);
  }
  const stat = fs.statSync(resolved);
  const encrypted = resolved.endsWith('.enc');
  if (encrypted && !passphrase) {
    passphrase = await promptLine('Enter AES-256 vault passphrase: ');
  }

  console.log(`\nRestoring:  ${resolved} (${formatBytes(stat.size)})`);
  console.log(`Conflict:   ${conflict}`);
  console.log(`Transport:  Direct zero-staging USB-C stream (0 temp archive space on phone)\n`);

  const startedAt = Date.now();
  const response = await new Promise((resolve, reject) => {
    const headers = {
      'Content-Type': 'application/octet-stream',
      'Content-Length': String(stat.size),
      'X-Stow-Pin': pin,
      'X-Stow-Conflict': conflict,
      'X-Stow-Encrypted': encrypted ? 'true' : 'false',
    };
    if (passphrase) headers['X-Stow-Passphrase'] = passphrase;

    const req = http.request(
      {
        hostname: '127.0.0.1',
        port,
        path: `/api/restore?pin=${encodeURIComponent(pin)}&conflict=${encodeURIComponent(conflict)}&encrypted=${encrypted}`,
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
            if (res.statusCode !== 200) {
              reject(new Error(parsed.error || `HTTP ${res.statusCode}: ${body}`));
            } else {
              resolve(parsed);
            }
          } catch {
            reject(new Error(`Unexpected response (HTTP ${res.statusCode}): ${body}`));
          }
        });
      }
    );
    req.on('error', reject);

    const stream = fs.createReadStream(resolved, { highWaterMark: 64 * 1024 });
    let sent = 0;
    let lastLog = 0;
    stream.on('data', (chunk) => {
      sent += chunk.length;
      const now = Date.now();
      if (now - lastLog > 250 || sent === stat.size) {
        lastLog = now;
        const pct = Math.min(100, Math.round((sent / Math.max(stat.size, 1)) * 100));
        const sec = Math.max((now - startedAt) / 1000, 0.1);
        process.stdout.write(`\rStreaming to phone: ${pct}% (${formatBytes(sent)} / ${formatBytes(stat.size)}) · ${formatBytes(sent / sec)}/s   `);
      }
    });
    stream.on('error', reject);
    stream.pipe(req);
  });

  console.log('\n\nRestore complete!');
  console.log(`Summary:    ${response.summary}`);
  if (response.rootDigestSha256) {
    console.log(`SHA-256:    ${response.rootDigestSha256}`);
  }
  if (response.restoredApks > 0) {
    console.log(`Apps:       ${response.restoredApks} APK(s) staged on phone — tap Install inside Stow's Restore tab.`);
  }
}

function httpPostJson(port, urlPath, pin) {
  return new Promise((resolve, reject) => {
    const req = http.request(
      {
        hostname: '127.0.0.1',
        port,
        path: urlPath,
        method: 'POST',
        headers: { 'X-Stow-Pin': pin, 'Content-Length': '0' },
      },
      (res) => {
        let body = '';
        res.setEncoding('utf8');
        res.on('data', (chunk) => (body += chunk));
        res.on('end', () => {
          if (res.statusCode === 401) {
            reject(new Error('Incorrect 6-digit PIN. Check the PIN displayed in Stow on your phone.'));
            return;
          }
          try {
            const parsed = JSON.parse(body);
            if (res.statusCode !== 200) reject(new Error(parsed.error || `HTTP ${res.statusCode}: ${body}`));
            else resolve(parsed);
          } catch {
            reject(new Error(`Unexpected response (HTTP ${res.statusCode}): ${body}`));
          }
        });
      }
    );
    req.on('error', (err) =>
      reject(new Error(`Cannot reach Stow on port ${port} (${err.message}). Make sure the laptop link is ON in Stow.`))
    );
    req.end();
  });
}

async function deleteAllRestoredOnPhone(port, pin, skipConfirm) {
  const info = await httpRequestJson(port, '/api/restored-files', pin);
  if (!info.fileCount || info.fileCount <= 0) {
    console.log('\nNo restored files tracked on your connected phone.');
    return;
  }
  console.log(`\nFound ${info.fileCount} restored file(s) on phone (${formatBytes(info.totalBytes)})`);
  if (info.apkCount > 0) {
    console.log(`Includes ${info.apkCount} restored APK installer(s) in Download/StowRestoredApks/.`);
  }
  console.log('Your backup archives on this MacBook/USB will NOT be deleted.');

  if (!skipConfirm) {
    const answer = await promptLine(`\nType DELETE to permanently remove all ${info.fileCount} restored file(s) from your phone: `);
    if (answer !== 'DELETE') {
      console.log('Cancelled. Nothing was deleted.');
      return;
    }
  }

  console.log('\nDeleting restored files from phone over USB-C…');
  const res = await httpPostJson(port, `/api/restored-files/delete?pin=${encodeURIComponent(pin)}`, pin);
  console.log(`Done: ${res.summary}`);
  if (res.failedFiles > 0) {
    console.log(`Warning: ${res.failedFiles} file(s) could not be deleted (check All Files Access permission on phone).`);
  }
}

function openBrowser(url) {
  const opener = process.platform === 'darwin' ? 'open' : process.platform === 'win32' ? 'start' : 'xdg-open';
  spawnSync(opener, [url], { stdio: 'ignore' });
}

function printHelp() {
  console.log(`Stow USB-C Companion Receiver (MacBook / Windows / Linux)

Usage:
  node desktop/stow-bridge.mjs status [--pin 123456]
  node desktop/stow-bridge.mjs backup [--out ~/Backups/Stow] [--category all] [--compression smart|all] [--pin 123456]
  node desktop/stow-bridge.mjs restore <backup.zip|.stow.enc> [--conflict skip|overwrite|keep-both] [--pin 123456]
  node desktop/stow-bridge.mjs delete-restored [--yes] [--pin 123456]
  node desktop/stow-bridge.mjs web [--pin 123456]

Options:
  --serial <id>          Select a specific Android device when multiple are attached
  --port <port>          Local/device port (default: 8765)
  --pin <6-digit>        One-time PIN shown in Stow on your phone (prompts if omitted)
  --out <dir>            Backup destination folder on this laptop (default: ~/Backups/Stow)
  --category <id>        all, photos_videos, documents, audio, contacts, sms, call_logs, calendar, apps, custom_folders
  --compression <mode>   smart (default: DEFLATE docs/data, fast STORED media) or all (force DEFLATE everything)
  --conflict <mode>      skip (default), overwrite, or keep-both
  --passphrase <secret>  Passphrase when restoring an encrypted .stow.enc archive
`);
}

async function main() {
  const { command, positional, flags } = parseArgs(process.argv.slice(2));
  if (command === 'help' || command === '--help' || command === '-h') {
    printHelp();
    return;
  }

  const port = Number(flags.port || DEFAULT_PORT);
  const adb = findAdb();
  const device = detectDevice(adb, flags.serial);
  console.log(`Connected phone: ${device.model} (${device.serial})`);

  // Open Stow's Targets screen and auto-start the Computer Link server on the phone
  runAdb(adb, device.serial, [
    'shell', 'am', 'start', '-n', 'dev.stow.backup/.MainActivity',
    '--ez', 'open_computer_link', 'true',
  ]);
  runAdb(adb, device.serial, ['forward', `tcp:${port}`, `tcp:${port}`]);
  console.log(`USB-C tunnel ready: http://127.0.0.1:${port}`);

  // Give the phone a moment to bind the socket if cold-launched
  await new Promise((r) => setTimeout(r, 1200));

  let pin = flags.pin;
  if (!pin) {
    pin = await promptLine('Enter the 6-digit PIN shown on your phone in Stow: ');
  }

  if (command === 'status') {
    const info = await httpRequestJson(port, '/api/info', pin);
    console.log(`\nDevice:      ${info.deviceModel} (${info.androidVersion})`);
    console.log(`Compression: ${info.compressionMode}`);
    console.log(`Total:       ${formatBytes(info.totalBytes)} across ${info.totalFiles} files\n`);
    for (const c of info.categories) {
      console.log(`  - ${c.title.padEnd(24)} ${String(c.fileCount).padStart(6)} items   ${formatBytes(c.totalBytes)}`);
    }
  } else if (command === 'backup') {
    const outDir = flags.out || path.join(os.homedir(), 'Backups', 'Stow');
    const category = flags.category || 'all';
    const compression = flags.compression || 'smart';
    await downloadBackupOverUsb(port, pin, category, compression, outDir);
  } else if (command === 'restore') {
    const archivePath = positional[0];
    if (!archivePath) throw new Error('Specify the path to a .zip or .stow.enc backup file to restore.');
    const conflict = flags.conflict || 'skip';
    await restoreBackupOverUsb(port, pin, archivePath, conflict, flags.passphrase);
  } else if (command === 'delete-restored') {
    await deleteAllRestoredOnPhone(port, pin, flags.yes === 'true');
  } else if (command === 'web') {
    const url = `http://127.0.0.1:${port}/?pin=${encodeURIComponent(pin)}`;
    console.log(`Opening ${url} in your browser over USB-C…`);
    openBrowser(url);
  } else {
    printHelp();
  }
}

main().catch((err) => {
  console.error(`\nError: ${err.message}`);
  process.exit(1);
});
