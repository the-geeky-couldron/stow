//! Sending a backup back to the phone, file by file, so it can resume after a cut connection.

use std::collections::HashMap;
use std::fs::File;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use serde_json::json;

use crate::archive::{self, Entry, Zip, BUFFER};
use crate::paths::is_safe_relative;
use crate::phone::{encode, link_error, Phone};
use crate::progress::{Meter, ProgressFn};
use crate::{CancelToken, Result, StowError};

/// Give up when this many files in a row are refused: the phone is probably full.
const MAX_REFUSALS_IN_A_ROW: usize = 5;

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Options {
    pub archive_path: PathBuf,
    /// `skip`, `overwrite` or `keep-both`.
    pub conflict: String,
    #[serde(default)]
    pub passphrase: String,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Outcome {
    /// The phone's own sentence about what it did.
    pub summary: String,
    pub copied_files: u64,
    pub skipped_files: u64,
    /// Files the phone refused, or whose stored name isn't safe to restore.
    pub failed: Vec<String>,
    pub failed_files: u64,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Status {
    relative_path: String,
    #[serde(default)]
    state: String,
    #[serde(default)]
    offset_bytes: u64,
}

#[derive(Deserialize)]
struct CheckReply {
    #[serde(default)]
    statuses: Vec<Status>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct FinishReply {
    #[serde(default)]
    summary: String,
    #[serde(default)]
    copied_files: u64,
    #[serde(default)]
    skipped_files: u64,
    #[serde(default)]
    failed_files: u64,
}

fn now_ms() -> u128 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_millis())
}

pub fn run(
    phone: &Phone,
    options: &Options,
    report: ProgressFn,
    cancel: &CancelToken,
) -> Result<Outcome> {
    if !matches!(
        options.conflict.as_str(),
        "skip" | "overwrite" | "keep-both"
    ) {
        return Err(StowError::new("invalid_input"));
    }
    let mut meter = Meter::new(report, "restore");
    let encrypted = options
        .archive_path
        .extension()
        .is_some_and(|e| e.eq_ignore_ascii_case("enc"));
    if encrypted {
        send_encrypted(phone, options, &mut meter, cancel)
    } else {
        send_zip(phone, options, &mut meter, cancel)
    }
}

/// What the phone needs to show its own progress for the whole restore.
struct Batch {
    total_bytes: u64,
    total_files: usize,
    done_bytes: u64,
    done_files: usize,
    started_ms: u128,
}

fn send_zip(
    phone: &Phone,
    options: &Options,
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<Outcome> {
    let mut zip = archive::open(&options.archive_path)?;
    let (entries, unsafe_entries): (Vec<_>, Vec<_>) = archive::entries(&mut zip)?
        .into_iter()
        .partition(|e| is_safe_relative(&e.relative_path));
    if entries.is_empty() {
        return Err(StowError::new("archive_empty"));
    }

    let mut statuses = HashMap::new();
    // The phone accepts at most 16 MB per question.
    for group in entries.chunks(20_000) {
        let files: Vec<_> = group
            .iter()
            .map(|e| json!({"relativePath": e.relative_path, "sizeBytes": e.size_bytes}))
            .collect();
        let body = json!({"conflict": options.conflict, "files": files});
        let reply: CheckReply = phone.post("/api/restore/check", Some(&body), cancel)?;
        statuses.extend(
            reply
                .statuses
                .into_iter()
                .map(|s| (s.relative_path.clone(), s)),
        );
    }
    // Bytes of an entry the phone already has; `None` when it has all of it.
    let offset = |e: &Entry| match statuses.get(&e.relative_path) {
        Some(s) if s.state == "complete" => None,
        Some(s) if s.state == "partial" && s.offset_bytes <= e.size_bytes => Some(s.offset_bytes),
        _ => Some(0),
    };

    let total_bytes = entries.iter().map(|e| e.size_bytes).sum();
    let done = entries
        .iter()
        .map(|e| offset(e).unwrap_or(e.size_bytes))
        .sum();
    let skipped = entries.iter().filter(|e| offset(e).is_none()).count();
    meter.start("transferring", total_bytes, done, skipped);
    let started_ms = now_ms();

    let mut failed: Vec<String> = unsafe_entries
        .into_iter()
        .map(|e| e.relative_path)
        .collect();
    let mut copied = 0;
    let mut refusals = 0;
    for entry in &entries {
        cancel.check()?;
        let Some(from) = offset(entry) else {
            continue;
        };
        let batch = Batch {
            total_bytes,
            total_files: entries.len(),
            done_bytes: meter.done(),
            done_files: skipped + copied,
            started_ms,
        };
        let before = meter.done();
        match send_entry(phone, &mut zip, entry, from, options, &batch, meter, cancel) {
            Ok(()) => {
                copied += 1;
                refusals = 0;
            }
            Err(e) if matches!(e.code, "phone_refused" | "archive_unreadable") => {
                failed.push(entry.relative_path.clone());
                refusals += 1;
                if refusals >= MAX_REFUSALS_IN_A_ROW {
                    return Err(e);
                }
                // Count the rest of the file as handled so the bar still reaches the end.
                let sent = meter.done() - before;
                meter.advance((entry.size_bytes - from).saturating_sub(sent), "");
            }
            Err(e) => return Err(e),
        }
    }

    meter.start("finishing", total_bytes, total_bytes, skipped);
    let body = json!({
        "copiedFiles": copied,
        "skippedFiles": skipped,
        "totalBytes": total_bytes,
        "startedAtMs": started_ms as u64,
    });
    let reply: FinishReply = phone.post("/api/restore/finish", Some(&body), cancel)?;
    Ok(Outcome {
        summary: reply.summary,
        copied_files: copied as u64,
        skipped_files: skipped as u64,
        failed_files: failed.len() as u64,
        failed,
    })
}

#[allow(clippy::too_many_arguments)]
fn send_entry(
    phone: &Phone,
    zip: &mut Zip,
    entry: &Entry,
    offset: u64,
    options: &Options,
    batch: &Batch,
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<()> {
    let mut source = zip.by_index(entry.index).map_err(StowError::archive)?;
    let mut buf = vec![0; BUFFER];
    let mut skip = offset;
    while skip > 0 {
        cancel.check()?;
        let want = skip.min(BUFFER as u64) as usize;
        match source.read(&mut buf[..want]).map_err(StowError::archive)? {
            0 => return Err(StowError::archive(&entry.relative_path)),
            n => skip -= n as u64,
        }
    }
    let headers = [
        ("Content-Type", "application/octet-stream".to_string()),
        ("X-Stow-Total-Size", entry.size_bytes.to_string()),
        ("X-Stow-Offset", offset.to_string()),
        ("X-Stow-Mtime", entry.last_modified_ms.max(0).to_string()),
        ("X-Stow-Conflict", options.conflict.clone()),
        ("X-Stow-Batch-Total-Bytes", batch.total_bytes.to_string()),
        ("X-Stow-Batch-Done-Bytes", batch.done_bytes.to_string()),
        ("X-Stow-Batch-Total-Files", batch.total_files.to_string()),
        ("X-Stow-Batch-Done-Files", batch.done_files.to_string()),
        ("X-Stow-Batch-Started-At", batch.started_ms.to_string()),
    ];
    let length = entry.size_bytes - offset;
    let resp = phone.request(
        "POST",
        &format!("/api/restore/file?path={}", encode(&entry.relative_path)),
        &headers,
        Some(length),
        &mut |out| {
            let mut left = length;
            while left > 0 {
                let want = left.min(BUFFER as u64) as usize;
                // Reading to the end also checks the entry's CRC.
                let n = source.read(&mut buf[..want]).map_err(StowError::archive)?;
                if n == 0 {
                    return Err(StowError::archive(&entry.relative_path));
                }
                out.write_all(&buf[..n]).map_err(link_error)?;
                left -= n as u64;
                meter.advance(n as u64, &entry.relative_path);
            }
            Ok(())
        },
        cancel,
    )?;
    if resp.status == 200 {
        Ok(())
    } else {
        Err(resp.into_error().with("path", &entry.relative_path))
    }
}

/// Only the phone can decrypt, so the archive is streamed to it whole.
fn send_encrypted(
    phone: &Phone,
    options: &Options,
    meter: &mut Meter,
    cancel: &CancelToken,
) -> Result<Outcome> {
    let path: &Path = &options.archive_path;
    let mut file = File::open(path).map_err(|e| StowError::file(path, e))?;
    let size = file.metadata().map_err(|e| StowError::file(path, e))?.len();
    let mut headers = vec![
        ("Content-Type", "application/octet-stream".to_string()),
        ("X-Stow-Conflict", options.conflict.clone()),
        ("X-Stow-Encrypted", "true".to_string()),
    ];
    let mut target = format!(
        "/api/restore?conflict={}&encrypted=true",
        encode(&options.conflict)
    );
    if options.passphrase.trim() == options.passphrase {
        headers.push(("X-Stow-Passphrase", options.passphrase.clone()));
    } else {
        // The phone trims header values, which would change this passphrase.
        target.push_str(&format!("&passphrase={}", encode(&options.passphrase)));
    }
    meter.start("transferring", size, 0, 0);
    let mut buf = vec![0; BUFFER];
    let resp = phone.request(
        "POST",
        &target,
        &headers,
        Some(size),
        &mut |out| {
            let mut left = size;
            while left > 0 {
                let want = left.min(BUFFER as u64) as usize;
                let n = file
                    .read(&mut buf[..want])
                    .map_err(|e| StowError::file(path, e))?;
                if n == 0 {
                    return Err(StowError::archive("file ended early"));
                }
                out.write_all(&buf[..n]).map_err(link_error)?;
                left -= n as u64;
                meter.advance(n as u64, "");
            }
            meter.start("finishing", size, size, 0);
            Ok(())
        },
        cancel,
    )?;
    if resp.status != 200 {
        return Err(resp.into_error());
    }
    let reply: FinishReply = serde_json::from_slice(&resp.read_all()?)
        .map_err(|e| StowError::new("phone_reply_unreadable").with("detail", e))?;
    Ok(Outcome {
        summary: reply.summary,
        copied_files: reply.copied_files,
        skipped_files: reply.skipped_files,
        failed_files: reply.failed_files,
        failed: Vec::new(),
    })
}
