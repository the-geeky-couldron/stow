//! Everything Stow Desktop does, without any user interface.

pub mod adb;
pub mod archive;
pub mod backup;
pub mod error;
pub mod paths;
pub mod phone;
pub mod prefs;
pub mod progress;
pub mod restore;
pub mod updater;

pub use error::{Result, StowError};
pub use progress::{CancelToken, Progress};
