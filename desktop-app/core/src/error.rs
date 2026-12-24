use std::collections::BTreeMap;
use std::fmt;

use serde::Serialize;

/// An error the window can translate: `code` names the message, `args` fill its blanks.
#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
pub struct StowError {
    pub code: &'static str,
    pub args: BTreeMap<&'static str, String>,
}

pub type Result<T> = std::result::Result<T, StowError>;

impl StowError {
    pub fn new(code: &'static str) -> Self {
        Self {
            code,
            args: BTreeMap::new(),
        }
    }

    pub fn with(mut self, key: &'static str, value: impl ToString) -> Self {
        self.args.insert(key, value.to_string());
        self
    }

    pub fn cancelled() -> Self {
        Self::new("cancelled")
    }

    /// The link to the phone broke. Starting again resumes from what was already copied.
    pub fn connection(detail: impl ToString) -> Self {
        Self::new("connection_lost").with("detail", detail)
    }

    /// Reading or writing a file on this computer failed.
    pub fn file(path: &std::path::Path, detail: impl ToString) -> Self {
        Self::new("file_error")
            .with("path", path.display())
            .with("detail", detail)
    }

    pub fn archive(detail: impl ToString) -> Self {
        Self::new("archive_unreadable").with("detail", detail)
    }
}

impl fmt::Display for StowError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{}", self.code)?;
        for (key, value) in &self.args {
            write!(f, " {key}={value}")?;
        }
        Ok(())
    }
}

impl std::error::Error for StowError {}
