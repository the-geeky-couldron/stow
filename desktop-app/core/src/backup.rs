//! Copying a phone to a `.zip` on this computer.
//!
//! Files first land in a hidden `.inprogress` folder beside the final archive, so a pulled cable
//! costs nothing: the next run continues at the same byte. The archive is read back and checked
//! before that folder is deleted.

use std::collections::{BTreeMap, BTreeSet};
use std::fs::{self, File, OpenOptions};
use std::io::{BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant, SystemTime};

use chrono::{DateTime, Datelike, Local, SecondsFormat, Timelike, Utc};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use zip::write::FullFileOptions;
use zip::{CompressionMethod, ZipWriter};

use crate::archive::{self, BUFFER, CHECKSUM_FILE};
use crate::paths::{join_safe, safe_label};
use crate::phone::{encode, link_error, FileList, Phone, PhoneFile};
use crate::prefs::write_atomic;
use crate::progress::{Meter, ProgressFn};
use crate::{CancelToken, Result, StowError};

const ALREADY_COMPRESSED: &[&str] = &[
    "jpg", "jpeg", "heic", "heif", "webp", "png", "gif", "avif", "jxl", "mp4", "m4v", "mov", "mkv",
    "webm", "3gp", "avi", "flv", "ts", "mp3", "m4a", "aac", "ogg", "opus", "flac", "wma", "apk",
    "apks", "aab", "xapk", "zip", "gz", "tgz", "bz2", "xz", "7z", "rar", "zst",
];

/// What to copy. Empty `categories` means the whole phone.
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Selection {
    pub categories: Vec<String>,
    /// Files, or folders ending in `/`, to leave out, each as `category:path`. A folder can hold
    /// files of several categories, and leaving out its photos must not drop its documents.
    pub exclude: Vec<String>,
}

impl Selection {
    pub fn includes(&self, file: &PhoneFile) -> bool {
        (self.categories.is_empty() || self.categories.contains(&file.category_id))
            && !self.excludes(&file.category_id, &file.relative_path)
    }

    fn excludes(&self, category: &str, path: &str) -> bool {
        self.exclude.iter().any(|e| {
            let Some((for_category, e)) = e.split_once(':') else {
                return false;
            };
            if for_category != category {
                false
            } else if e.ends_with('/') {
                path.starts_with(e)
            } else {
                path == e
            }
        })
    }

    /// The one category the phone should list, or `all` when Stow filters the list itself.
    pub fn category_query(&self) -> &str {
        match self.categories.as_slice() {
            [one] => one,
            _ => "all",
        }
    }

    /// Name used in the archive's file name.
    fn label(&self) -> &str {
        match (self.categories.as_slice(), self.exclude.is_empty()) {
            ([], true) => "FullBackup",
            ([one], true) => one,
            _ => "Selected",
        }
    }

    /// Name of the resume folder. Two different selections never share one.
    fn stage_label(&self) -> String {
        if self.label() != "Selected" {
            return safe_label(self.label());
        }
        let sorted = |v: &[String]| v.iter().cloned().collect::<BTreeSet<_>>();
        let key = serde_json::to_vec(&(sorted(&self.categories), sorted(&self.exclude)))
            .expect("plain data");
        let hash = archive::hex(Sha256::new_with_prefix(key));
        format!("Selected-{}", &hash[..10])
    }
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Options {
    pub out_dir: PathBuf,
    #[serde(default)]
    pub selection: Selection,
    /// `smart` skips compressing files that are compressed already; `all` compresses everything.
    #[serde(default)]
    pub compression: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Outcome {
    pub out_file: PathBuf,
    pub final_bytes: u64,
    pub source_bytes: u64,
    pub files: usize,
    pub resumed_files: usize,
    /// Left out because of the user's selection.
    pub left_out: usize,
    /// Deleted from the phone while the backup was running.
    pub vanished: Vec<String>,
    pub saved_percent: u8,
    /// True only when the finished archive was read back and every checksum matched.
    pub verified: bool,
}

/// The layout Stow Desktop 1.1 used, so its interrupted backups can be resumed.
#[derive(Default, Serialize, Deserialize)]
struct ResumeState {
    #[serde(default)]
    completed: BTreeMap<String, Completed>,
    /// Which version of a file its `.stowpart` came from.
    #[serde(default)]
    partial: BTreeMap<String, Version>,
}

#[derive(Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct Completed {
    size_bytes: u64,
    #[serde(default)]
    last_modified_ms: i64,
    #[serde(default)]
    sha256: String,
}

#[derive(Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct Version {
    size_bytes: u64,
    last_modified_ms: i64,
}

impl Version {
    fn of(file: &PhoneFile) -> Self {
        Self {
            size_bytes: file.size_bytes,
            last_modified_ms: file.last_modified_ms,
        }
    }
}

struct Stage {
    files: PathBuf,
    state_path: PathBuf,
    state: ResumeState,
    saved_at: Instant,
}

impl Stage {
    fn open(dir: &Path) -> Result<Self> {
        let files = dir.join("files");
        fs::create_dir_all(&files).map_err(|e| StowError::file(&files, e))?;
        let state_path = dir.join("resume-state.json");
        let state = fs::read(&state_path)
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default();
        Ok(Self {
            files,
            state_path,
            state,
            saved_at: Instant::now(),
        })
    }

    fn save(&mut self) -> Result<()> {
        let bytes = serde_json::to_vec(&self.state).expect("plain data");
        write_atomic(&self.state_path, &bytes)?;
        self.saved_at = Instant::now();
        Ok(())
    }

    /// Writing the list after every file would crawl on phones with many thousands of files.
    fn save_sometimes(&mut self) -> Result<()> {
        if self.saved_at.elapsed() >= Duration::from_secs(2) {
            self.save()?;
        }
        Ok(())
    }

    fn is_complete(&self, file: &PhoneFile, dest: &Path) -> bool {
        self.state
            .completed
            .get(&file.relative_path)
            .is_some_and(|c| {
                c.size_bytes == file.size_bytes
                    && c.last_modified_ms == file.last_modified_ms
                    && c.sha256.len() == 64
                    && size_of(dest) == Some(file.size_bytes)
            })
    }

    /// Bytes of `file` that an earlier run already saved and that can be continued.
    fn partial_bytes(&self, file: &PhoneFile, dest: &Path) -> u64 {
        let part = part_path(dest);
        let Some(meta) = fs::metadata(&part).ok() else {
            return 0;
        };
        let same_version = match self.state.partial.get(&file.relative_path) {
            Some(v) => *v == Version::of(file),
            // Stow 1.1 kept no record: trust the part unless the phone's file changed after it.
            None => meta.modified().is_ok_and(|m| {
                m >= SystemTime::UNIX_EPOCH
                    + Duration::from_millis(file.last_modified_ms.max(0) as u64)
            }),
        };
        if same_version && meta.len() < file.size_bytes {
            meta.len()
        } else {
            0
        }
    }
}

fn size_of(path: &Path) -> Option<u64> {
    fs::metadata(path).ok().map(|m| m.len())
}

fn part_path(dest: &Path) -> PathBuf {
    let mut name = dest.as_os_str().to_owned();
    name.push(".stowpart");
    name.into()
}

pub fn should_compress(path: &str, compression: &str) -> bool {
    if compression == "all" {
        return true;
    }
    let name = crate::paths::file_name(path);
    match name.rsplit_once('.') {
        Some((stem, ext)) if !stem.is_empty() => {
            !ALREADY_COMPRESSED.contains(&ext.to_ascii_lowercase().as_str())
        }
        _ => true,
    }
}

pub fn run(
    phone: &Phone,
    options: &Options,
    report: ProgressFn,
    cancel: &CancelToken,
) -> Result<Outcome> {
    let mut list = phone.files(options.selection.category_query(), cancel)?;
    let listed = list.files.len();
    list.files.retain(|f| options.selection.includes(f));
    let left_out = listed - list.files.len();
    if list.files.is_empty() {
        return Err(StowError::new("nothing_to_back_up"));
    }

    fs::create_dir_all(&options.out_dir).map_err(|e| StowError::file(&options.out_dir, e))?;
    let model = match safe_label(&list.device_model) {
        m if m.is_empty() => "Android".to_string(),
        m => m,
    };
    let stage_dir = options.out_dir.join(format!(
        ".Stow-{model}-{}.inprogress",
        options.selection.stage_label()
    ));
    let mut stage = Stage::open(&stage_dir)?;
    let mut meter = Meter::new(report, "backup");

    let copied = copy_all(phone, &mut list, &mut stage, &mut meter, cancel);
    // Also after an error or cancel, so the next run knows what it already has.
    let saved = stage.save();
    let (resumed_files, vanished) = copied?;
    saved?;
    if list.files.is_empty() {
        return Err(StowError::new("nothing_to_back_up"));
    }

    let name = format!(
        "Stow-{model}-{}-{}",
        safe_label(options.selection.label()),
        Utc::now().format("%Y%m%d-%H%M%S")
    );
    let packing = options.out_dir.join(format!("{name}.zip.part"));
    let sums = pack(&packing, &list, &stage, options, &mut meter, cancel).inspect_err(|_| {
        fs::remove_file(&packing).ok();
    })?;

    let checked = archive::open(&packing)
        .and_then(|mut z| archive::compare(&mut z, &sums, &mut meter, cancel));
    match checked {
        Ok(r) if r.is_intact() => {}
        Err(e) if e.code == "cancelled" => {
            fs::remove_file(&packing).ok();
            return Err(e);
        }
        _ => {
            // Keep both the archive and the copied files: neither may be the only good copy.
            let kept = options.out_dir.join(format!("{name}.unverified.zip"));
            fs::rename(&packing, &kept).map_err(|e| StowError::file(&kept, e))?;
            return Err(StowError::new("backup_unverified").with("path", kept.display()));
        }
    }
    let out_file = options.out_dir.join(format!("{name}.zip"));
    fs::rename(&packing, &out_file).map_err(|e| StowError::file(&out_file, e))?;
    // The archive is safe by now, so leftovers are only untidy.
    fs::remove_dir_all(&stage_dir).ok();

    let source_bytes: u64 = list.files.iter().map(|f| f.size_bytes).sum();
    let final_bytes = size_of(&out_file).unwrap_or(0);
    let saved_percent = if source_bytes > final_bytes {
        ((source_bytes - final_bytes) as f64 / source_bytes as f64 * 100.0).round() as u8
    } else {
        0
    };
    Ok(Outcome {
        out_file,
        final_bytes,
        source_bytes,
        files: list.files.len(),
        resumed_files,
        left_out,
        vanished,
        saved_percent,
        verified: true,
    })
}

/// Copies every file, then leaves only the copied ones in `list`, with their real sizes.
fn copy_all(
    phone: &Phone,
    list: &mut FileList,
    stage: &mut Stage,
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<(usize, Vec<String>)> {
    let mut resumed = 0;
    let mut done = 0;
    for file in &list.files {
        let dest = join_safe(&stage.files, &file.relative_path)?;
        if stage.is_complete(file, &dest) {
            resumed += 1;
            done += file.size_bytes;
        } else {
            done += stage.partial_bytes(file, &dest);
        }
    }
    let total = list.files.iter().map(|f| f.size_bytes).sum();
    meter.start("transferring", total, done, resumed);

    let mut vanished = Vec::new();
    for file in &mut list.files {
        cancel.check()?;
        let dest = join_safe(&stage.files, &file.relative_path)?;
        if stage.is_complete(file, &dest) {
            continue;
        }
        match copy_one(phone, file, &dest, stage, meter, cancel)? {
            Some(done) => {
                file.size_bytes = done.size_bytes;
                stage.state.partial.remove(&file.relative_path);
                stage
                    .state
                    .completed
                    .insert(file.relative_path.clone(), done);
                stage.save_sometimes()?;
            }
            None => vanished.push(file.relative_path.clone()),
        }
    }
    let gone: BTreeSet<_> = vanished.iter().cloned().collect();
    list.files.retain(|f| !gone.contains(&f.relative_path));
    Ok((resumed, vanished))
}

/// Copies one file, continuing an earlier part. `None` if the phone no longer has it.
fn copy_one(
    phone: &Phone,
    file: &PhoneFile,
    dest: &Path,
    stage: &mut Stage,
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<Option<Completed>> {
    let part = part_path(dest);
    let on_disk = |e| StowError::file(&part, e);
    if let Some(dir) = dest.parent() {
        fs::create_dir_all(dir).map_err(|e| StowError::file(dir, e))?;
    }
    let mut offset = stage.partial_bytes(file, dest);
    let version = Version::of(file);
    if stage.state.partial.get(&file.relative_path) != Some(&version) {
        stage
            .state
            .partial
            .insert(file.relative_path.clone(), version);
        // Only worth a write for files big enough to be interrupted.
        if file.size_bytes > 8 * 1024 * 1024 {
            stage.save()?;
        }
    }

    let target = format!("/api/file?path={}", encode(&file.relative_path));
    let fetch = |offset: u64| {
        let range = [("Range", format!("bytes={offset}-"))];
        let headers: &[_] = if offset > 0 { &range } else { &[] };
        phone.request("GET", &target, headers, None, &mut |_| Ok(()), cancel)
    };
    let mut resp = fetch(offset)?;
    let real_size = |r: &crate::phone::Response| {
        r.header("x-stow-total-size")
            .and_then(|v| v.parse().ok())
            .unwrap_or(file.size_bytes)
    };
    if offset > 0 && (resp.status != 206 || real_size(&resp) != file.size_bytes) {
        // The file changed, or can't be continued: joining two versions would corrupt it.
        meter.rewind(offset);
        offset = 0;
        resp = fetch(0)?;
    }
    if resp.status == 404 {
        meter.advance(file.size_bytes, &file.relative_path);
        stage.state.partial.remove(&file.relative_path);
        fs::remove_file(&part).ok();
        return Ok(None);
    }
    if resp.status != 200 && resp.status != 206 {
        return Err(resp.into_error().with("path", &file.relative_path));
    }

    let mut hash = Sha256::new();
    let mut buf = vec![0; BUFFER];
    if offset > 0 {
        let mut old = File::open(&part).map_err(on_disk)?;
        loop {
            cancel.check()?;
            match old.read(&mut buf).map_err(on_disk)? {
                0 => break,
                n => hash.update(&buf[..n]),
            }
        }
    }
    let size = real_size(&resp);
    let mut out = OpenOptions::new()
        .create(true)
        .write(true)
        .append(offset > 0)
        .truncate(offset == 0)
        .open(&part)
        .map_err(on_disk)?;
    let mut written = offset;
    loop {
        let n = resp.body.read(&mut buf).map_err(link_error)?;
        if n == 0 {
            break;
        }
        out.write_all(&buf[..n]).map_err(on_disk)?;
        hash.update(&buf[..n]);
        written += n as u64;
        meter.advance(n as u64, &file.relative_path);
    }
    if written != size {
        return Err(StowError::connection("file ended early"));
    }
    if file.last_modified_ms > 0 {
        let when = SystemTime::UNIX_EPOCH + Duration::from_millis(file.last_modified_ms as u64);
        out.set_modified(when).ok();
    }
    drop(out);
    fs::rename(&part, dest).map_err(|e| StowError::file(dest, e))?;
    Ok(Some(Completed {
        size_bytes: written,
        last_modified_ms: file.last_modified_ms,
        sha256: archive::hex(hash),
    }))
}

/// Writes the archive and returns the checksum of every file in it.
fn pack(
    path: &Path,
    list: &FileList,
    stage: &Stage,
    options: &Options,
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<BTreeMap<String, String>> {
    let on_disk = |e: &dyn std::fmt::Display| StowError::file(path, e);
    let file = File::create(path).map_err(|e| on_disk(&e))?;
    let mut zip = ZipWriter::new(BufWriter::with_capacity(BUFFER, file));
    meter.start(
        "packing",
        list.files.iter().map(|f| f.size_bytes).sum(),
        0,
        0,
    );

    let mut sums = BTreeMap::new();
    let mut text = format!(
        "Stow Resumable Computer Backup Manifest\nDevice: {} ({})\nCompression: {}\nCreated: {}\n\n",
        list.device_model,
        list.android_version,
        if options.compression == "all" {
            "Compress all files"
        } else {
            "Smart compression"
        },
        Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
    );
    let mut buf = vec![0; BUFFER];
    for item in &list.files {
        let sha = &stage.state.completed[&item.relative_path].sha256;
        let source = join_safe(&stage.files, &item.relative_path)?;
        let compress = should_compress(&item.relative_path, &options.compression);
        let opts = entry_options(item.last_modified_ms, compress)?
            // Leaves room for data that grows slightly when compressed.
            .large_file(item.size_bytes >= 0xF000_0000);
        zip.start_file(item.relative_path.as_str(), opts)
            .map_err(|e| on_disk(&e))?;
        let mut input = File::open(&source).map_err(|e| StowError::file(&source, e))?;
        loop {
            cancel.check()?;
            let n = input
                .read(&mut buf)
                .map_err(|e| StowError::file(&source, e))?;
            if n == 0 {
                break;
            }
            zip.write_all(&buf[..n]).map_err(|e| on_disk(&e))?;
            meter.advance(n as u64, &item.relative_path);
        }
        text.push_str(&format!("{sha}  {}\n", item.relative_path));
        sums.insert(item.relative_path.clone(), sha.clone());
    }
    zip.start_file(
        CHECKSUM_FILE,
        entry_options(Utc::now().timestamp_millis(), true)?,
    )
    .map_err(|e| on_disk(&e))?;
    zip.write_all(text.as_bytes()).map_err(|e| on_disk(&e))?;
    let file = zip
        .finish()
        .map_err(|e| on_disk(&e))?
        .into_inner()
        .map_err(|e| on_disk(&e))?;
    // Make sure it is on the drive, not only in memory, before it is checked.
    file.sync_all().map_err(|e| on_disk(&e))?;
    Ok(sums)
}

fn entry_options(modified_ms: i64, compress: bool) -> Result<FullFileOptions<'static, 'static>> {
    let method = if compress {
        CompressionMethod::Deflated
    } else {
        CompressionMethod::Stored
    };
    let mut opts = FullFileOptions::default()
        .compression_method(method)
        .unix_permissions(0o644);
    let when = DateTime::from_timestamp_millis(modified_ms)
        .filter(|_| modified_ms > 0)
        .unwrap_or_else(Utc::now);
    let local = when.with_timezone(&Local);
    if let Ok(dos) = zip::DateTime::from_date_and_time(
        local.year().clamp(0, 9999) as u16,
        local.month() as u8,
        local.day() as u8,
        local.hour() as u8,
        local.minute() as u8,
        local.second() as u8,
    ) {
        opts = opts.last_modified_time(dos);
    }
    // The exact time in UTC, beside ZIP's own two-second local time.
    if let Ok(seconds) = i32::try_from(when.timestamp()) {
        let mut field = vec![1];
        field.extend(seconds.to_le_bytes());
        opts.add_extra_field(0x5455, field, false)
            .map_err(StowError::archive)?;
    }
    Ok(opts)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn file(path: &str, category: &str) -> PhoneFile {
        PhoneFile {
            relative_path: path.into(),
            category_id: category.into(),
            size_bytes: 1,
            last_modified_ms: 1,
        }
    }

    #[test]
    fn selection_matches_categories_folders_and_files() {
        let s = Selection {
            categories: vec!["photos_videos".into(), "audio".into()],
            exclude: vec![
                "photos_videos:DCIM/Screenshots/".into(),
                "audio:Music/a.mp3".into(),
            ],
        };
        assert!(s.includes(&file("DCIM/Camera/1.jpg", "photos_videos")));
        assert!(s.includes(&file("DCIM/Screenshots2/1.jpg", "photos_videos")));
        assert!(!s.includes(&file("DCIM/Screenshots/1.jpg", "photos_videos")));
        assert!(s.includes(&file("DCIM/Screenshots/1.m4a", "audio")));
        assert!(!s.includes(&file("Music/a.mp3", "audio")));
        assert!(s.includes(&file("Music/a.mp3.bak", "audio")));
        assert!(!s.includes(&file("Documents/1.pdf", "documents")));
    }

    #[test]
    fn resume_folders_match_the_old_app_and_never_mix_selections() {
        let pick = |c: &[&str], e: &[&str]| Selection {
            categories: c.iter().map(|s| s.to_string()).collect(),
            exclude: e.iter().map(|s| s.to_string()).collect(),
        };
        assert_eq!(pick(&[], &[]).stage_label(), "FullBackup");
        assert_eq!(pick(&["sms"], &[]).stage_label(), "sms");
        let ab = pick(&["a", "b"], &[]).stage_label();
        assert_eq!(ab, pick(&["b", "a"], &[]).stage_label());
        assert_ne!(ab, pick(&["a", "c"], &[]).stage_label());
        assert_ne!(ab, pick(&["a", "b"], &["x/"]).stage_label());
        assert_ne!(pick(&[], &["x/"]).stage_label(), "FullBackup");
    }

    #[test]
    fn smart_compression_leaves_media_alone() {
        assert!(!should_compress("DCIM/1.JPG", "smart"));
        assert!(should_compress("DCIM/1.JPG", "all"));
        assert!(should_compress("Docs/a.txt", "smart"));
        assert!(should_compress("Docs.zip/readme", "smart"));
        assert!(should_compress(".zip", "smart"));
    }
}
