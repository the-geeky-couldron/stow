//! Reading `.zip` backups: what is inside, and whether every file is still intact.

use std::collections::{BTreeMap, HashSet};
use std::fs::File;
use std::io::{BufReader, Read};
use std::path::Path;

use chrono::{Local, TimeZone};
use serde::Serialize;
use sha2::{Digest, Sha256};
use zip::extra_fields::ExtraField;
use zip::read::ZipFile;
use zip::ZipArchive;

use crate::progress::{Meter, ProgressFn};
use crate::{CancelToken, Result, StowError};

pub const CHECKSUM_FILE: &str = "SHA256SUMS.txt";
const MANIFEST_FILE: &str = "manifest.json";
pub(crate) const BUFFER: usize = 256 * 1024;

pub(crate) type Zip = ZipArchive<BufReader<File>>;

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Entry {
    pub relative_path: String,
    pub size_bytes: u64,
    pub last_modified_ms: i64,
    #[serde(skip)]
    pub index: usize,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Contents {
    pub entries: Vec<Entry>,
    pub total_bytes: u64,
    pub archive_bytes: u64,
    /// Heading lines of the checksum list, such as the phone's name and the date.
    pub about: Vec<String>,
    pub has_checksums: bool,
}

#[derive(Debug, Clone, Default, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Report {
    pub verified: usize,
    /// Damaged: unreadable, or the contents don't match the recorded checksum.
    pub mismatched: Vec<String>,
    /// Recorded in the checksum list but not in the archive.
    pub missing: Vec<String>,
    /// In the archive but without a recorded checksum, so there is nothing to compare with.
    pub unlisted: Vec<String>,
    pub has_checksums: bool,
}

impl Report {
    pub fn is_intact(&self) -> bool {
        self.has_checksums
            && self.mismatched.is_empty()
            && self.missing.is_empty()
            && self.unlisted.is_empty()
    }
}

pub(crate) fn open(path: &Path) -> Result<Zip> {
    if path
        .extension()
        .is_some_and(|e| e.eq_ignore_ascii_case("enc"))
    {
        return Err(StowError::new("archive_encrypted"));
    }
    let file = File::open(path).map_err(|e| StowError::file(path, e))?;
    ZipArchive::new(BufReader::with_capacity(BUFFER, file)).map_err(StowError::archive)
}

fn name_of<R: Read>(file: &ZipFile<'_, R>) -> Result<String> {
    let name = file.name().map_err(StowError::archive)?;
    Ok(name.replace('\\', "/").trim_start_matches('/').to_string())
}

fn modified_ms<R: Read>(file: &ZipFile<'_, R>) -> i64 {
    let exact = file.extra_data_fields().find_map(|f| match f {
        ExtraField::ExtendedTimestamp(t) => t.mod_time(),
        _ => None,
    });
    if let Some(seconds) = exact {
        // Stored as a signed 32-bit value.
        return i64::from(seconds as i32) * 1000;
    }
    file.last_modified()
        .and_then(|d| {
            Local
                .with_ymd_and_hms(
                    d.year().into(),
                    d.month().into(),
                    d.day().into(),
                    d.hour().into(),
                    d.minute().into(),
                    d.second().into(),
                )
                .earliest()
        })
        .map_or(0, |d| d.timestamp_millis())
}

/// Every backed-up file, leaving out folders and Stow's own lists.
pub(crate) fn entries(zip: &mut Zip) -> Result<Vec<Entry>> {
    let mut out = Vec::with_capacity(zip.len());
    for index in 0..zip.len() {
        let file = zip.by_index_raw(index).map_err(StowError::archive)?;
        let relative_path = name_of(&file)?;
        if file.is_dir()
            || relative_path.is_empty()
            || relative_path == CHECKSUM_FILE
            || relative_path == MANIFEST_FILE
        {
            continue;
        }
        out.push(Entry {
            size_bytes: file.size(),
            last_modified_ms: modified_ms(&file),
            relative_path,
            index,
        });
    }
    Ok(out)
}

fn checksum_text(zip: &mut Zip) -> Result<Option<String>> {
    let Some(index) = zip.index_for_name(CHECKSUM_FILE) else {
        return Ok(None);
    };
    let mut file = zip.by_index(index).map_err(StowError::archive)?;
    let mut bytes = Vec::new();
    file.read_to_end(&mut bytes).map_err(StowError::archive)?;
    Ok(Some(String::from_utf8_lossy(&bytes).into_owned()))
}

fn parse_checksum(line: &str) -> Option<(String, String)> {
    let (sha, path) = line.split_once("  ")?;
    let valid = sha.len() == 64 && sha.bytes().all(|b| b.is_ascii_hexdigit()) && !path.is_empty();
    valid.then(|| (path.to_string(), sha.to_ascii_lowercase()))
}

pub fn inspect(path: &Path) -> Result<Contents> {
    let mut zip = open(path)?;
    let entries = entries(&mut zip)?;
    let sums = checksum_text(&mut zip)?;
    Ok(Contents {
        total_bytes: entries.iter().map(|e| e.size_bytes).sum(),
        archive_bytes: std::fs::metadata(path).map_or(0, |m| m.len()),
        about: sums
            .iter()
            .flat_map(|t| t.lines())
            .take_while(|l| parse_checksum(l).is_none())
            .filter(|l| l.contains(": "))
            .take(8)
            .map(str::to_string)
            .collect(),
        has_checksums: sums.is_some_and(|t| t.lines().any(|l| parse_checksum(l).is_some())),
        entries,
    })
}

/// Reads every file in the archive and compares it with the archive's own checksum list.
pub fn verify(path: &Path, report: ProgressFn, cancel: &CancelToken) -> Result<Report> {
    let mut zip = open(path)?;
    let expected: BTreeMap<String, String> = checksum_text(&mut zip)?
        .iter()
        .flat_map(|t| t.lines())
        .filter_map(parse_checksum)
        .collect();
    let mut meter = Meter::new(report, "verify");
    compare(&mut zip, &expected, &mut meter, cancel)
}

/// Reads every file in the archive and compares it with `expected` (path to SHA-256).
pub(crate) fn compare(
    zip: &mut Zip,
    expected: &BTreeMap<String, String>,
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<Report> {
    let entries = entries(zip)?;
    let mut result = Report {
        has_checksums: !expected.is_empty(),
        ..Default::default()
    };
    meter.start(
        "verifying",
        entries.iter().map(|e| e.size_bytes).sum(),
        0,
        0,
    );
    let mut seen = HashSet::new();
    let mut buf = vec![0; BUFFER];
    for entry in &entries {
        let actual = hash_entry(zip, entry, &mut buf, meter, cancel)?;
        seen.insert(entry.relative_path.as_str());
        match (actual, expected.get(&entry.relative_path)) {
            (None, _) => result.mismatched.push(entry.relative_path.clone()),
            (Some(_), None) => result.unlisted.push(entry.relative_path.clone()),
            (Some(a), Some(e)) if a == *e => result.verified += 1,
            _ => result.mismatched.push(entry.relative_path.clone()),
        }
    }
    result.missing = expected
        .keys()
        .filter(|p| !seen.contains(p.as_str()) && *p != MANIFEST_FILE)
        .cloned()
        .collect();
    Ok(result)
}

/// `None` when the stored data is damaged and can't be read.
fn hash_entry(
    zip: &mut Zip,
    entry: &Entry,
    buf: &mut [u8],
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<Option<String>> {
    let Ok(mut file) = zip.by_index(entry.index) else {
        return Ok(None);
    };
    let mut hash = Sha256::new();
    loop {
        cancel.check()?;
        match file.read(buf) {
            Ok(0) => return Ok(Some(hex(hash))),
            Ok(n) => {
                hash.update(&buf[..n]);
                meter.advance(n as u64, &entry.relative_path);
            }
            Err(_) => return Ok(None),
        }
    }
}

pub(crate) fn hex(hash: Sha256) -> String {
    hash.finalize().iter().map(|b| format!("{b:02x}")).collect()
}
