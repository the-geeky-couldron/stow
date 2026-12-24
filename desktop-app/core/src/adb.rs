//! Finds the phone over USB with Android's `adb` tool and opens the tunnel to Stow.

use std::path::PathBuf;
use std::process::Command;

use serde::Serialize;

use crate::phone::DEFAULT_PORT;
use crate::{Result, StowError};

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
pub struct Device {
    pub serial: String,
    /// `device` when ready, `unauthorized` until USB debugging is allowed on the phone.
    pub state: String,
    pub model: String,
}

fn command(program: &PathBuf) -> Command {
    #[allow(unused_mut)]
    let mut cmd = Command::new(program);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
    }
    cmd
}

fn candidates() -> Vec<PathBuf> {
    let home = std::env::home_dir().unwrap_or_default();
    let mut list = Vec::new();
    for var in ["ANDROID_HOME", "ANDROID_SDK_ROOT"] {
        if let Some(sdk) = std::env::var_os(var).filter(|v| !v.is_empty()) {
            list.push(PathBuf::from(sdk).join("platform-tools").join("adb"));
        }
    }
    if cfg!(windows) {
        list.insert(0, "adb.exe".into());
        let local = std::env::var_os("LOCALAPPDATA")
            .map(PathBuf::from)
            .unwrap_or_else(|| home.join("AppData").join("Local"));
        list.push(local.join(r"Android\Sdk\platform-tools\adb.exe"));
        list.push(local.join(r"Microsoft\WinGet\Links\adb.exe"));
        list.push(r"C:\Android\platform-tools\adb.exe".into());
    } else {
        list.insert(0, "adb".into());
        list.extend([
            "/opt/homebrew/bin/adb".into(),
            "/opt/homebrew/share/android-commandlinetools/platform-tools/adb".into(),
            home.join("Library/Android/sdk/platform-tools/adb"),
            home.join("Android/Sdk/platform-tools/adb"),
            "/usr/local/bin/adb".into(),
            "/usr/bin/adb".into(),
        ]);
    }
    list
}

fn find() -> Result<PathBuf> {
    candidates()
        .into_iter()
        .find(|p| {
            command(p)
                .arg("version")
                .output()
                .is_ok_and(|o| o.status.success())
        })
        .ok_or_else(|| StowError::new("adb_missing"))
}

fn run(adb: &PathBuf, args: &[&str]) -> Result<String> {
    let out = command(adb)
        .args(args)
        .output()
        .map_err(|e| StowError::new("adb_failed").with("detail", e))?;
    if !out.status.success() {
        let text = String::from_utf8_lossy(&out.stderr).trim().to_string();
        return Err(StowError::new("adb_failed").with("detail", text));
    }
    Ok(String::from_utf8_lossy(&out.stdout).trim().to_string())
}

pub fn devices() -> Result<Vec<Device>> {
    Ok(parse_devices(&run(&find()?, &["devices", "-l"])?))
}

fn parse_devices(text: &str) -> Vec<Device> {
    text.lines()
        .map(str::trim)
        .filter(|l| !l.is_empty() && !l.starts_with('*') && !l.starts_with("List of devices"))
        .filter_map(|line| {
            let mut parts = line.split_whitespace();
            let serial = parts.next()?.to_string();
            let state = parts.next().unwrap_or("unknown").to_string();
            let model = parts
                .find_map(|p| p.strip_prefix("model:"))
                .map_or_else(|| serial.clone(), |m| m.replace('_', " "));
            Some(Device {
                serial,
                state,
                model,
            })
        })
        .collect()
}

/// Opens Computer Link on the phone and forwards a local port to it. Returns the local port.
pub fn connect(serial: &str) -> Result<u16> {
    let adb = find()?;
    run(
        &adb,
        &[
            "-s",
            serial,
            "shell",
            "am",
            "start",
            "-n",
            "dev.stow.backup/.MainActivity",
            "--ez",
            "open_computer_link",
            "true",
        ],
    )?;
    let remote = format!("tcp:{DEFAULT_PORT}");
    // Another program may already be using the port on this computer; adb then picks a free one.
    let port = match run(&adb, &["-s", serial, "forward", &remote, &remote]) {
        Ok(_) => DEFAULT_PORT,
        Err(_) => run(&adb, &["-s", serial, "forward", "tcp:0", &remote])?
            .parse()
            .map_err(|e| StowError::new("adb_failed").with("detail", e))?,
    };
    std::thread::sleep(std::time::Duration::from_millis(900));
    Ok(port)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn device_list_is_parsed() {
        let text = "* daemon started successfully\nList of devices attached\n\
            R5CT123 device usb:1-1 product:a model:Pixel_9_Pro device:b\n\
            ABC unauthorized usb:1-2\n\n";
        let found = parse_devices(text);
        assert_eq!(found.len(), 2);
        assert_eq!(found[0].model, "Pixel 9 Pro");
        assert_eq!(found[0].state, "device");
        assert_eq!(found[1].state, "unauthorized");
        assert_eq!(found[1].model, "ABC");
    }
}
