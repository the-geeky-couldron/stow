use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

use serde::Serialize;

use crate::{Result, StowError};

/// Lets another thread stop a transfer.
#[derive(Clone, Default, Debug)]
pub struct CancelToken(Arc<AtomicBool>);

impl CancelToken {
    pub fn cancel(&self) {
        self.0.store(true, Ordering::Relaxed);
    }

    pub fn is_cancelled(&self) -> bool {
        self.0.load(Ordering::Relaxed)
    }

    pub fn check(&self) -> Result<()> {
        if self.is_cancelled() {
            Err(StowError::cancelled())
        } else {
            Ok(())
        }
    }
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Progress {
    /// `backup`, `restore` or `verify`.
    pub direction: &'static str,
    /// `transferring`, `packing`, `verifying` or `finishing`.
    pub phase: &'static str,
    /// File being worked on; empty at the start of a phase.
    pub file: String,
    pub processed_bytes: u64,
    pub total_bytes: u64,
    pub percent: u8,
    pub speed_bytes_per_sec: u64,
    pub eta_seconds: Option<u64>,
    pub resumed_files: usize,
}

pub type ProgressFn<'a> = &'a mut dyn FnMut(Progress);

/// Turns byte counts into throttled progress reports.
pub(crate) struct Meter<'a> {
    report: ProgressFn<'a>,
    direction: &'static str,
    phase: &'static str,
    total: u64,
    done: u64,
    moved: u64,
    resumed_files: usize,
    started: Instant,
    last: Option<Instant>,
}

impl<'a> Meter<'a> {
    pub fn new(report: ProgressFn<'a>, direction: &'static str) -> Self {
        Self {
            report,
            direction,
            phase: "transferring",
            total: 0,
            done: 0,
            moved: 0,
            resumed_files: 0,
            started: Instant::now(),
            last: None,
        }
    }

    /// Starts a phase. `done` is work already finished in an earlier run.
    pub fn start(&mut self, phase: &'static str, total: u64, done: u64, resumed_files: usize) {
        self.phase = phase;
        self.total = total;
        self.done = done;
        self.moved = 0;
        self.resumed_files = resumed_files;
        self.started = Instant::now();
        self.emit("");
    }

    pub fn done(&self) -> u64 {
        self.done
    }

    pub fn advance(&mut self, bytes: u64, file: &str) {
        self.done += bytes;
        self.moved += bytes;
        if self
            .last
            .is_none_or(|t| t.elapsed() >= Duration::from_millis(150))
        {
            self.emit(crate::paths::file_name(file));
        }
    }

    /// Corrects the count when bytes have to be copied again, or a file changed size.
    pub fn rewind(&mut self, bytes: u64) {
        self.done = self.done.saturating_sub(bytes);
    }

    fn emit(&mut self, file: &str) {
        self.last = Some(Instant::now());
        let seconds = self.started.elapsed().as_secs_f64().max(0.2);
        let speed = (self.moved as f64 / seconds).round() as u64;
        let percent = if self.total == 0 {
            0
        } else {
            (self.done as f64 / self.total as f64 * 100.0)
                .round()
                .min(99.0) as u8
        };
        let eta =
            (speed > 0 && self.total > self.done).then(|| (self.total - self.done).div_ceil(speed));
        (self.report)(Progress {
            direction: self.direction,
            phase: self.phase,
            file: file.to_string(),
            processed_bytes: self.done.min(self.total),
            total_bytes: self.total,
            percent,
            speed_bytes_per_sec: speed,
            eta_seconds: eta,
            resumed_files: self.resumed_files,
        });
    }
}
