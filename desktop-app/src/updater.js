'use strict';

const fs = require('node:fs');
const https = require('node:https');
const os = require('node:os');
const path = require('node:path');

const REPO_SLUG = 'the-geeky-couldron/stow';
const LATEST_RELEASE_API = `https://api.github.com/repos/${REPO_SLUG}/releases/latest`;
const RELEASES_PAGE_URL = `https://github.com/${REPO_SLUG}/releases`;

function normalizeVersion(raw) {
  return String(raw || '').trim().replace(/^v/i, '').split('-')[0];
}

function isNewerVersion(current, candidate) {
  const cur = normalizeVersion(current).split('.').map((n) => parseInt(n, 10) || 0);
  const nxt = normalizeVersion(candidate).split('.').map((n) => parseInt(n, 10) || 0);
  const len = Math.max(cur.length, nxt.length);
  for (let i = 0; i < len; i++) {
    const a = cur[i] || 0;
    const b = nxt[i] || 0;
    if (b > a) return true;
    if (b < a) return false;
  }
  return false;
}

function pickDesktopAsset(assets, platform = process.platform, arch = process.arch) {
  const list = Array.isArray(assets) ? assets : [];
  const lower = (s) => String(s || '').toLowerCase();

  if (platform === 'darwin') {
    const wantArch = arch === 'arm64' ? 'arm64' : 'x64';
    return (
      list.find((a) => lower(a.name).includes(wantArch) && lower(a.name).endsWith('.dmg')) ||
      list.find((a) => lower(a.name).includes(wantArch) && lower(a.name).includes('mac') && lower(a.name).endsWith('.zip')) ||
      list.find((a) => lower(a.name).endsWith('.dmg')) ||
      null
    );
  }
  if (platform === 'win32') {
    return (
      list.find((a) => lower(a.name).includes('setup') && lower(a.name).endsWith('.exe')) ||
      list.find((a) => lower(a.name).endsWith('.exe')) ||
      null
    );
  }
  // Linux
  return (
    list.find((a) => lower(a.name).endsWith('.appimage')) ||
    list.find((a) => lower(a.name).endsWith('.deb')) ||
    null
  );
}

function httpsGetJson(url, userAgent) {
  return new Promise((resolve, reject) => {
    const req = https.get(
      url,
      {
        headers: {
          Accept: 'application/vnd.github+json',
          'User-Agent': userAgent,
        },
        timeout: 10000,
      },
      (res) => {
        let body = '';
        res.setEncoding('utf8');
        res.on('data', (c) => (body += c));
        res.on('end', () => {
          if (res.statusCode === 404) return resolve(null);
          if (res.statusCode < 200 || res.statusCode >= 300) {
            return reject(new Error(`GitHub returned HTTP ${res.statusCode}`));
          }
          try {
            resolve(JSON.parse(body));
          } catch (e) {
            reject(e);
          }
        });
      }
    );
    req.on('timeout', () => {
      req.destroy(new Error('Update check timed out'));
    });
    req.on('error', reject);
  });
}

async function checkForUpdate(currentVersion) {
  const release = await httpsGetJson(LATEST_RELEASE_API, `Stow-Desktop/${currentVersion}`);
  if (!release || release.draft || !release.tag_name) return null;

  const latestVersion = normalizeVersion(release.tag_name);
  if (!isNewerVersion(currentVersion, latestVersion)) return null;

  const asset = pickDesktopAsset(release.assets);
  return {
    currentVersion: normalizeVersion(currentVersion),
    latestVersion,
    tagName: release.tag_name,
    title: release.name || `Stow ${release.tag_name}`,
    releaseNotes: (release.body || 'New improvements and bug fixes.').trim(),
    releasePageUrl: release.html_url || RELEASES_PAGE_URL,
    downloadUrl: asset ? asset.browser_download_url : null,
    fileName: asset ? asset.name : null,
    sizeBytes: asset ? asset.size : 0,
  };
}

function downloadFileFollowingRedirects(url, destPath, expectedSize, onProgress, depth = 0) {
  return new Promise((resolve, reject) => {
    if (depth > 6) return reject(new Error('Too many HTTP redirects while downloading update.'));
    const req = https.get(
      url,
      { headers: { 'User-Agent': 'Stow-Desktop-Updater' }, timeout: 30000 },
      (res) => {
        if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
          res.resume();
          return resolve(downloadFileFollowingRedirects(res.headers.location, destPath, expectedSize, onProgress, depth + 1));
        }
        if (res.statusCode < 200 || res.statusCode >= 300) {
          res.resume();
          return reject(new Error(`Download failed with HTTP ${res.statusCode}`));
        }
        const total = Number(res.headers['content-length']) || expectedSize || 0;
        const ws = fs.createWriteStream(destPath);
        let downloaded = 0;
        let lastEmit = 0;
        res.on('data', (chunk) => {
          downloaded += chunk.length;
          const now = Date.now();
          if (now - lastEmit > 120 || (total > 0 && downloaded >= total)) {
            lastEmit = now;
            const pct = total > 0 ? Math.min(100, Math.round((downloaded / total) * 100)) : 0;
            onProgress?.({ downloadedBytes: downloaded, totalBytes: total, percent: pct });
          }
        });
        res.pipe(ws);
        ws.on('finish', () => resolve(destPath));
        ws.on('error', reject);
        res.on('error', reject);
      }
    );
    req.on('error', reject);
  });
}

async function downloadUpdate(updateInfo, onProgress) {
  if (!updateInfo?.downloadUrl) {
    throw new Error('No installer asset found for this platform in the release.');
  }
  const downloadsDir = path.join(os.homedir(), 'Downloads');
  fs.mkdirSync(downloadsDir, { recursive: true });
  const fileName = updateInfo.fileName || `Stow-Update-${updateInfo.latestVersion}`;
  const destPath = path.join(downloadsDir, fileName);
  await downloadFileFollowingRedirects(updateInfo.downloadUrl, destPath, updateInfo.sizeBytes, onProgress);
  if (process.platform === 'linux' && fileName.toLowerCase().endsWith('.appimage')) {
    try { fs.chmodSync(destPath, 0o755); } catch {}
  }
  return destPath;
}

module.exports = {
  normalizeVersion,
  isNewerVersion,
  pickDesktopAsset,
  checkForUpdate,
  downloadUpdate,
};
