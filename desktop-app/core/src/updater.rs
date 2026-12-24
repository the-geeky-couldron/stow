//! Finding, downloading and checking new versions of Stow Desktop on GitHub Releases.

use std::cmp::Ordering;
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use ureq::tls::{RootCerts, TlsConfig};
use ureq::Agent;

use crate::archive::{hex, BUFFER, CHECKSUM_FILE};
use crate::{CancelToken, Result, StowError};

const LATEST: &str = "https://api.github.com/repos/the-geeky-couldron/stow/releases/latest";
const DOWNLOADS: &str = "https://github.com/the-geeky-couldron/stow/releases/download/";
pub const RELEASES_PAGE: &str = "https://github.com/the-geeky-couldron/stow/releases";
const DAY_MS: i64 = 24 * 60 * 60 * 1000;

/// How this copy of Stow was installed, which decides the file that can update it.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "kebab-case")]
pub enum Install {
    WindowsSetup,
    WindowsPortable,
    MacArm,
    MacIntel,
    AppImage,
    Deb,
}

impl Install {
    pub fn detect() -> Self {
        let exe = std::env::current_exe().unwrap_or_default();
        if cfg!(windows) {
            // The installer always leaves its uninstaller beside the app.
            let installed = exe
                .parent()
                .is_some_and(|d| d.join("uninstall.exe").exists());
            return if installed {
                Self::WindowsSetup
            } else {
                Self::WindowsPortable
            };
        }
        if cfg!(target_os = "macos") {
            return if cfg!(target_arch = "aarch64") || is_translated() {
                Self::MacArm
            } else {
                Self::MacIntel
            };
        }
        if std::env::var_os("APPIMAGE").is_none() && exe.starts_with("/usr") {
            Self::Deb
        } else {
            Self::AppImage
        }
    }

    fn accepts(self, name: &str) -> bool {
        let n = name.to_ascii_lowercase();
        match self {
            Self::WindowsSetup => n.contains("setup") && n.ends_with(".exe"),
            Self::WindowsPortable => n.contains("portable") && n.ends_with(".exe"),
            Self::MacArm => n.contains("arm64") && n.ends_with(".dmg"),
            Self::MacIntel => n.contains("x64") && n.ends_with(".dmg"),
            Self::AppImage => n.ends_with(".appimage"),
            Self::Deb => n.ends_with(".deb"),
        }
    }
}

/// True for the Intel version running on an Apple silicon Mac.
fn is_translated() -> bool {
    std::process::Command::new("sysctl")
        .args(["-in", "sysctl.proc_translated"])
        .output()
        .is_ok_and(|o| o.stdout.starts_with(b"1"))
}

#[derive(Deserialize)]
struct Release {
    tag_name: String,
    #[serde(default)]
    body: Option<String>,
    #[serde(default)]
    draft: bool,
    #[serde(default)]
    prerelease: bool,
    #[serde(default)]
    assets: Vec<Asset>,
}

#[derive(Debug, Clone, Deserialize)]
struct Asset {
    name: String,
    browser_download_url: String,
    #[serde(default)]
    size: u64,
    #[serde(default)]
    digest: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Update {
    pub version: String,
    pub notes: String,
    pub page_url: String,
    pub size_bytes: u64,
    /// False when this release has no file, or no checksum, for this kind of install.
    pub can_download: bool,
    #[serde(skip)]
    download: Option<Download>,
}

#[derive(Debug, Clone)]
struct Download {
    url: String,
    file_name: String,
    sha256: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadProgress {
    pub downloaded_bytes: u64,
    pub total_bytes: u64,
}

/// Compares versions; `1.2.0-beta.1` comes before `1.2.0`.
fn compare_versions(a: &str, b: &str) -> Ordering {
    fn split(v: &str) -> (Vec<u64>, Vec<String>) {
        let v = v.trim().trim_start_matches(['v', 'V']);
        let v = v.split('+').next().unwrap_or(v);
        let (main, pre) = v.split_once('-').unwrap_or((v, ""));
        let mut numbers: Vec<u64> = main.split('.').map(|p| p.parse().unwrap_or(0)).collect();
        while numbers.last() == Some(&0) {
            numbers.pop();
        }
        let pre = pre.split('.').filter(|p| !p.is_empty());
        (numbers, pre.map(str::to_string).collect())
    }
    let ((na, pa), (nb, pb)) = (split(a), split(b));
    na.cmp(&nb)
        .then_with(|| match (pa.is_empty(), pb.is_empty()) {
            (true, true) => Ordering::Equal,
            (true, false) => Ordering::Greater,
            (false, true) => Ordering::Less,
            _ => {
                let by_part =
                    pa.iter()
                        .zip(&pb)
                        .map(|(x, y)| match (x.parse::<u64>(), y.parse::<u64>()) {
                            (Ok(m), Ok(n)) => m.cmp(&n),
                            _ => x.cmp(y),
                        });
                by_part
                    .into_iter()
                    .find(|o| o.is_ne())
                    .unwrap_or_else(|| pa.len().cmp(&pb.len()))
            }
        })
}

/// Automatic checks run at most once a day. A clock that went backwards doesn't block them.
pub fn is_check_due(enabled: bool, last_ms: i64, now_ms: i64) -> bool {
    enabled && (now_ms < last_ms || now_ms - last_ms >= DAY_MS)
}

pub struct Updater {
    agent: Agent,
    latest_url: String,
    download_prefix: String,
    install: Install,
    current: String,
}

impl Updater {
    pub fn new(current: &str, install: Install) -> Self {
        Self::with_urls(current, install, LATEST, DOWNLOADS)
    }

    fn with_urls(current: &str, install: Install, latest: &str, downloads: &str) -> Self {
        // The suggested replacement needs an extra assembler to build on Windows.
        #[allow(deprecated)]
        let crypto = Arc::new(rustls::crypto::ring::default_provider());
        let tls = TlsConfig::builder()
            .root_certs(RootCerts::PlatformVerifier)
            .unversioned_rustls_crypto_provider(crypto)
            .build();
        let agent = Agent::config_builder()
            .tls_config(tls)
            .http_status_as_error(false)
            .user_agent("Stow-Desktop")
            .timeout_connect(Some(Duration::from_secs(20)))
            .timeout_recv_response(Some(Duration::from_secs(30)))
            // A stalled download fails here instead of hanging for ever.
            .timeout_per_read(Some(Duration::from_secs(30)))
            .build()
            .new_agent();
        Self {
            agent,
            latest_url: latest.into(),
            download_prefix: downloads.into(),
            install,
            current: current.into(),
        }
    }

    fn fetch(&self, url: &str, limit: u64) -> Result<Option<Vec<u8>>> {
        let failed = |e: ureq::Error| StowError::new("update_check_failed").with("detail", e);
        let mut resp = self
            .agent
            .get(url)
            .header("Accept", "application/vnd.github+json, */*")
            .call()
            .map_err(failed)?;
        match resp.status().as_u16() {
            200 => resp
                .body_mut()
                .with_config()
                .limit(limit)
                .read_to_vec()
                .map(Some)
                .map_err(failed),
            404 => Ok(None),
            status => Err(StowError::new("update_check_failed").with("detail", status)),
        }
    }

    /// The newest release, if it is newer than this copy.
    pub fn check(&self) -> Result<Option<Update>> {
        let Some(bytes) = self.fetch(&self.latest_url, 8 * 1024 * 1024)? else {
            return Ok(None);
        };
        let release: Release = serde_json::from_slice(&bytes)
            .map_err(|e| StowError::new("update_check_failed").with("detail", e))?;
        if release.draft
            || release.prerelease
            || compare_versions(&release.tag_name, &self.current).is_le()
        {
            return Ok(None);
        }
        let asset = release.assets.iter().find(|a| {
            self.install.accepts(&a.name)
                && a.browser_download_url.starts_with(&self.download_prefix)
                && !a.name.contains(['/', '\\', ':'])
                && a.size > 0
        });
        let sha256 = match asset {
            Some(a) => self.checksum(a, &release.assets)?,
            None => None,
        };
        let version = release.tag_name.trim_start_matches(['v', 'V']).to_string();
        let download = asset.zip(sha256).map(|(a, sha256)| Download {
            url: a.browser_download_url.clone(),
            file_name: a.name.clone(),
            sha256,
        });
        Ok(Some(Update {
            page_url: format!(
                "{RELEASES_PAGE}/tag/{}",
                crate::phone::encode(&release.tag_name)
            ),
            notes: release.body.unwrap_or_default().trim().to_string(),
            size_bytes: asset.map_or(0, |a| a.size),
            can_download: download.is_some(),
            version,
            download,
        }))
    }

    fn checksum(&self, asset: &Asset, all: &[Asset]) -> Result<Option<String>> {
        let valid = |s: &str| s.len() == 64 && s.bytes().all(|b| b.is_ascii_hexdigit());
        if let Some(sha) = asset
            .digest
            .as_deref()
            .and_then(|d| d.strip_prefix("sha256:"))
            .filter(|s| valid(s))
        {
            return Ok(Some(sha.to_ascii_lowercase()));
        }
        let Some(list) = all.iter().find(|a| {
            a.name == CHECKSUM_FILE && a.browser_download_url.starts_with(&self.download_prefix)
        }) else {
            return Ok(None);
        };
        let text = self
            .fetch(&list.browser_download_url, 1024 * 1024)?
            .unwrap_or_default();
        Ok(String::from_utf8_lossy(&text).lines().find_map(|line| {
            let (sha, name) = line.split_once(char::is_whitespace)?;
            let name = name.trim().trim_start_matches('*').trim_start_matches("./");
            (name == asset.name && valid(sha)).then(|| sha.to_ascii_lowercase())
        }))
    }

    /// Downloads the update into `dir`. The file only gets its real name once it has been checked.
    pub fn download(
        &self,
        update: &Update,
        dir: &Path,
        report: &mut dyn FnMut(DownloadProgress),
        cancel: &CancelToken,
    ) -> Result<PathBuf> {
        let source = update
            .download
            .as_ref()
            .ok_or_else(|| StowError::new("update_no_checksum"))?;
        fs::create_dir_all(dir).map_err(|e| StowError::file(dir, e))?;
        let part = dir.join(format!("{}.part", source.file_name));
        let dest = dir.join(&source.file_name);
        let result = self
            .save(source, update.size_bytes, &part, report, cancel)
            .and_then(|_| {
                #[cfg(unix)]
                if source.file_name.to_ascii_lowercase().ends_with(".appimage") {
                    use std::os::unix::fs::PermissionsExt;
                    fs::set_permissions(&part, fs::Permissions::from_mode(0o755))
                        .map_err(|e| StowError::file(&part, e))?;
                }
                fs::rename(&part, &dest).map_err(|e| StowError::file(&dest, e))
            });
        if result.is_err() {
            fs::remove_file(&part).ok();
        }
        result.map(|_| dest)
    }

    fn save(
        &self,
        source: &Download,
        size: u64,
        part: &Path,
        report: &mut dyn FnMut(DownloadProgress),
        cancel: &CancelToken,
    ) -> Result<()> {
        let failed = |e: String| StowError::new("update_download_failed").with("detail", e);
        cancel.check()?;
        let mut resp = self
            .agent
            .get(&source.url)
            .call()
            .map_err(|e| failed(e.to_string()))?;
        if resp.status() != 200 {
            return Err(failed(resp.status().to_string()));
        }
        let mut body = resp.body_mut().as_reader();
        let mut out = File::create(part).map_err(|e| StowError::file(part, e))?;
        let mut hash = Sha256::new();
        let mut buf = vec![0; BUFFER];
        let (mut done, mut shown) = (0u64, u64::MAX);
        loop {
            cancel.check()?;
            let n = body.read(&mut buf).map_err(|e| failed(e.to_string()))?;
            if n == 0 {
                break;
            }
            done += n as u64;
            if done > size {
                return Err(StowError::new("update_mismatch"));
            }
            out.write_all(&buf[..n])
                .map_err(|e| StowError::file(part, e))?;
            hash.update(&buf[..n]);
            let percent = done * 100 / size;
            if percent != shown {
                shown = percent;
                report(DownloadProgress {
                    downloaded_bytes: done,
                    total_bytes: size,
                });
            }
        }
        if done != size {
            return Err(failed(format!("{done} / {size}")));
        }
        if hex(hash) != source.sha256 {
            return Err(StowError::new("update_mismatch"));
        }
        out.sync_all().map_err(|e| StowError::file(part, e))
    }
}

#[cfg(test)]
mod tests {
    use std::io::{BufRead, BufReader};
    use std::net::TcpListener;

    use super::*;

    #[test]
    fn versions_are_ordered() {
        for (a, b) in [
            ("1.1.2", "1.2.0"),
            ("1.2.0-beta.1", "1.2.0"),
            ("1.2.0-beta.2", "1.2.0-beta.10"),
            ("1.2.0-beta", "1.2.0-rc.1"),
            ("1.9", "v1.10"),
        ] {
            assert!(compare_versions(a, b).is_lt(), "{a} < {b}");
            assert!(compare_versions(b, a).is_gt(), "{b} > {a}");
        }
        assert!(compare_versions("v1.2", "1.2.0").is_eq());
    }

    #[test]
    fn automatic_checks_wait_a_day() {
        assert!(is_check_due(true, 0, DAY_MS));
        assert!(!is_check_due(true, 10, DAY_MS));
        assert!(is_check_due(true, DAY_MS * 9, DAY_MS));
        assert!(!is_check_due(false, 0, DAY_MS * 9));
    }

    #[test]
    fn each_install_gets_its_own_file_from_the_real_release() {
        let raw = include_bytes!("../../../app/src/test/resources/release-1.1.2.json");
        let release: Release = serde_json::from_slice(raw).unwrap();
        for (install, name) in [
            (
                Install::WindowsSetup,
                "Stow-Desktop-Windows-Setup-x64-1.1.2.exe",
            ),
            (
                Install::WindowsPortable,
                "Stow-Desktop-Windows-Portable-x64-1.1.2.exe",
            ),
            (Install::MacArm, "Stow-Desktop-mac-arm64-1.1.2.dmg"),
            (Install::MacIntel, "Stow-Desktop-mac-x64-1.1.2.dmg"),
            (Install::AppImage, "Stow-1.1.2-x86_64.AppImage"),
            (Install::Deb, "Stow-1.1.2-amd64.deb"),
        ] {
            let found: Vec<_> = release
                .assets
                .iter()
                .filter(|a| install.accepts(&a.name))
                .collect();
            assert_eq!(found.len(), 1, "{install:?}");
            assert_eq!(found[0].name, name);
            assert!(found[0].browser_download_url.starts_with(DOWNLOADS));
        }
    }

    /// Serves fixed replies, and returns its base address.
    fn serve(pages: Vec<(&'static str, Vec<u8>)>) -> String {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", listener.local_addr().unwrap());
        let own = base.clone();
        std::thread::spawn(move || {
            for stream in listener.incoming() {
                let mut stream = stream.unwrap();
                let mut reader = BufReader::new(stream.try_clone().unwrap());
                let mut first = String::new();
                reader.read_line(&mut first).unwrap();
                let mut line = String::new();
                while reader.read_line(&mut line).unwrap() > 2 {
                    line.clear();
                }
                let path = first.split(' ').nth(1).unwrap();
                let (status, body) =
                    pages
                        .iter()
                        .find(|(p, _)| *p == path)
                        .map_or((404, Vec::new()), |(_, b)| {
                            let text = String::from_utf8(b.clone())
                                .map(|t| t.replace("BASE", &own).into_bytes());
                            (200, text.unwrap_or_else(|e| e.into_bytes()))
                        });
                write!(
                    stream,
                    "HTTP/1.1 {status} X\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    body.len()
                )
                .unwrap();
                stream.write_all(&body).ok();
            }
        });
        base
    }

    fn updater(base: &str) -> Updater {
        let mut u = Updater::with_urls(
            "1.1.2",
            Install::AppImage,
            &format!("{base}/latest"),
            &format!("{base}/dl/"),
        );
        // The test server is local; a proxy could not reach it.
        u.agent = Agent::config_builder()
            .proxy(None)
            .http_status_as_error(false)
            .build()
            .new_agent();
        u
    }

    fn release(digest: Option<&str>, extra: &str) -> Vec<u8> {
        let digest = digest.map_or("null".into(), |d| format!("\"sha256:{d}\""));
        format!(
            r#"{{"tag_name":"v1.2.0","body":"New","assets":[
            {{"name":"Stow-1.2.0-x86_64.AppImage","size":5,"digest":{digest},
              "browser_download_url":"BASE/dl/app"}}{extra}]}}"#
        )
        .into_bytes()
    }

    const HELLO: &str = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";

    #[test]
    fn a_checked_download_is_kept() {
        let base = serve(vec![
            ("/latest", release(Some(HELLO), "")),
            ("/dl/app", b"hello".to_vec()),
        ]);
        let dir = tempfile::tempdir().unwrap();
        let u = updater(&base);
        let update = u.check().unwrap().unwrap();
        assert_eq!(update.version, "1.2.0");
        let mut last = 0;
        let path = u
            .download(
                &update,
                dir.path(),
                &mut |p| last = p.downloaded_bytes,
                &CancelToken::default(),
            )
            .unwrap();
        assert_eq!(fs::read(&path).unwrap(), b"hello");
        assert_eq!(last, 5);
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            assert_eq!(
                fs::metadata(&path).unwrap().permissions().mode() & 0o777,
                0o755
            );
        }
    }

    #[test]
    fn a_wrong_or_cancelled_download_leaves_nothing() {
        let base = serve(vec![
            ("/latest", release(Some(HELLO), "")),
            ("/dl/app", b"jello".to_vec()),
        ]);
        let dir = tempfile::tempdir().unwrap();
        let u = updater(&base);
        let update = u.check().unwrap().unwrap();
        let token = CancelToken::default();
        let err = u
            .download(&update, dir.path(), &mut |_| {}, &token)
            .unwrap_err();
        assert_eq!(err.code, "update_mismatch");
        token.cancel();
        let err = u
            .download(&update, dir.path(), &mut |_| {}, &token)
            .unwrap_err();
        assert_eq!(err.code, "cancelled");
        assert_eq!(fs::read_dir(dir.path()).unwrap().count(), 0);
    }

    #[test]
    fn the_checksum_list_is_the_fallback() {
        let list = r#",{"name":"SHA256SUMS.txt","size":1,"browser_download_url":"BASE/dl/sums"}"#;
        let sums = format!(
            "{}  other\n{HELLO} *Stow-1.2.0-x86_64.AppImage\n",
            "0".repeat(64)
        );
        let base = serve(vec![
            ("/latest", release(None, list)),
            ("/dl/sums", sums.into_bytes()),
        ]);
        assert!(updater(&base).check().unwrap().unwrap().can_download);

        let base = serve(vec![("/latest", release(None, ""))]);
        let update = updater(&base).check().unwrap().unwrap();
        assert!(!update.can_download);
        let dir = tempfile::tempdir().unwrap();
        let err = updater(&base)
            .download(&update, dir.path(), &mut |_| {}, &CancelToken::default())
            .unwrap_err();
        assert_eq!(err.code, "update_no_checksum");
    }

    #[test]
    fn files_from_elsewhere_are_ignored() {
        let page = br#"{"tag_name":"v1.2.0","assets":[{"name":"a.AppImage","size":5,
            "browser_download_url":"https://example.com/a.AppImage"}]}"#;
        let base = serve(vec![("/latest", page.to_vec())]);
        assert!(!updater(&base).check().unwrap().unwrap().can_download);
        let base = serve(vec![("/latest", br#"{"tag_name":"v1.1.2"}"#.to_vec())]);
        assert!(updater(&base).check().unwrap().is_none());
    }
}
