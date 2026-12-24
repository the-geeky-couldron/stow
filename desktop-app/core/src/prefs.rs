use std::path::Path;

use serde::{Deserialize, Serialize};

use crate::{Result, StowError};

/// Choices kept between launches. Never holds a PIN or passphrase.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct Prefs {
    pub backup_dir: Option<String>,
    /// Empty means the whole phone.
    pub categories: Vec<String>,
    pub compression: String,
    pub conflict: String,
    pub auto_update_check: bool,
    pub last_update_check_ms: i64,
    pub skipped_version: Option<String>,
    /// `None` follows the computer's language.
    pub language: Option<String>,
}

impl Default for Prefs {
    fn default() -> Self {
        Self {
            backup_dir: None,
            categories: Vec::new(),
            compression: "smart".into(),
            conflict: "skip".into(),
            auto_update_check: true,
            last_update_check_ms: 0,
            skipped_version: None,
            language: None,
        }
    }
}

impl Prefs {
    /// A missing or damaged file gives the defaults.
    pub fn load(path: &Path) -> Self {
        std::fs::read(path)
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default()
    }

    pub fn save(&self, path: &Path) -> Result<()> {
        let bytes = serde_json::to_vec_pretty(self).expect("prefs are plain data");
        write_atomic(path, &bytes)
    }
}

/// Replaces a file in one step, so a crash can't leave half of it.
pub(crate) fn write_atomic(path: &Path, bytes: &[u8]) -> Result<()> {
    let fail = |e| StowError::file(path, e);
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir).map_err(fail)?;
    }
    let mut name = path.as_os_str().to_owned();
    name.push(".tmp");
    std::fs::write(&name, bytes).map_err(fail)?;
    std::fs::rename(&name, path).map_err(fail)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn choices_survive_and_damage_is_tolerated() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("a/prefs.json");
        assert_eq!(Prefs::load(&path), Prefs::default());
        let prefs = Prefs {
            backup_dir: Some("/x".into()),
            auto_update_check: false,
            ..Default::default()
        };
        prefs.save(&path).unwrap();
        assert_eq!(Prefs::load(&path), prefs);
        std::fs::write(&path, r#"{"conflict":"overwrite"}"#).unwrap();
        assert_eq!(Prefs::load(&path).conflict, "overwrite");
        assert!(Prefs::load(&path).auto_update_check);
        std::fs::write(&path, "{").unwrap();
        assert_eq!(Prefs::load(&path), Prefs::default());
    }
}
