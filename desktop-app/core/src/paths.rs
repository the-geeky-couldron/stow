use std::path::{Path, PathBuf};

use crate::{Result, StowError};

pub fn file_name(path: &str) -> &str {
    path.rsplit('/').next().unwrap_or(path)
}

/// True for `a/b/c` style paths that stay inside the folder they are joined to.
pub fn is_safe_relative(path: &str) -> bool {
    !path.is_empty()
        && !path.contains('\0')
        && path
            .split('/')
            .all(|part| !part.is_empty() && part != "." && part != "..")
}

/// Where a phone file is kept on this computer while the backup is running.
pub fn join_safe(root: &Path, relative: &str) -> Result<PathBuf> {
    if !is_safe_relative(relative) {
        return Err(StowError::new("unsafe_path").with("path", relative));
    }
    let mut out = root.to_path_buf();
    for part in relative.split('/') {
        if cfg!(windows) {
            out.push(windows_name(part));
        } else {
            out.push(part);
        }
    }
    Ok(out)
}

/// Android allows names Windows doesn't (`12:30.txt`, `con`, `a.`). Only the temporary copy is
/// renamed; the archive keeps the original name.
fn windows_name(part: &str) -> String {
    let mut out = String::with_capacity(part.len());
    let last = part.chars().count().saturating_sub(1);
    for (i, c) in part.chars().enumerate() {
        let trailing = i == last && (c == '.' || c == ' ');
        if c < ' ' || r#"<>:"\|?*"#.contains(c) || trailing {
            out.push_str(&format!("%{:02X}", c as u32));
        } else {
            out.push(c);
        }
    }
    let stem = part
        .split('.')
        .next()
        .unwrap_or("")
        .trim_end()
        .to_ascii_uppercase();
    let numbered = |prefix: &str| {
        stem.strip_prefix(prefix)
            .is_some_and(|n| n.len() == 1 && n.chars().all(|c| c.is_ascii_digit()))
    };
    if matches!(stem.as_str(), "CON" | "PRN" | "AUX" | "NUL") || numbered("COM") || numbered("LPT")
    {
        out.insert(0, '%');
    }
    out
}

/// Keeps letters, digits, dot, dash and underscore, so the text can be part of a file name.
pub fn safe_label(text: &str) -> String {
    text.chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || matches!(c, '.' | '_' | '-') {
                c
            } else {
                '_'
            }
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_paths_inside_the_folder_are_accepted() {
        for good in ["a", "DCIM/Camera/a..b.jpg", "x/...hidden", "Docs/été 1.pdf"] {
            assert!(join_safe(Path::new("/r"), good).is_ok(), "{good}");
        }
        for bad in [
            "",
            "/etc/passwd",
            "../x",
            "a/../../x",
            "a//b",
            "./a",
            "a/",
            "a\0b",
        ] {
            assert!(join_safe(Path::new("/r"), bad).is_err(), "{bad}");
        }
    }

    #[test]
    fn windows_names_are_valid_and_distinct() {
        assert_eq!(windows_name("12:30.txt"), "12%3A30.txt");
        assert_eq!(windows_name(r"..\..\x"), "..%5C..%5Cx");
        assert_eq!(windows_name("a."), "a%2E");
        assert_eq!(windows_name("con.txt"), "%con.txt");
        assert_eq!(windows_name("COM1"), "%COM1");
        assert_eq!(windows_name("Contacts"), "Contacts");
    }
}
