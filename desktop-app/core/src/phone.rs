//! The phone's Computer Link, reached through the USB tunnel at 127.0.0.1.
//!
//! The phone answers one request per connection and always closes it, so a plain socket is enough.
//! It also gives exact control over cancelling and over what counts as a cut cable.

use std::io::{self, BufRead, BufReader, Read, Write};
use std::net::{SocketAddr, TcpStream};
use std::time::{Duration, Instant};

use serde::{de::DeserializeOwned, Deserialize, Serialize};

use crate::{CancelToken, Result, StowError};

pub const DEFAULT_PORT: u16 = 8765;

/// How often a waiting read or write looks at the cancel button.
const TICK: Duration = Duration::from_millis(400);
/// Scanning a large phone, or importing at the end of a restore, can be quiet for minutes.
const PATIENCE: Duration = Duration::from_secs(600);
const MAX_JSON: u64 = 512 * 1024 * 1024;

#[derive(Debug, Clone)]
pub struct Phone {
    pub port: u16,
    pub pin: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CategoryInfo {
    pub id: String,
    pub title: String,
    pub file_count: u64,
    pub total_bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PhoneInfo {
    pub device_model: String,
    pub android_version: String,
    #[serde(default)]
    pub compression_mode: String,
    pub total_files: u64,
    pub total_bytes: u64,
    pub categories: Vec<CategoryInfo>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PhoneFile {
    pub relative_path: String,
    #[serde(default)]
    pub category_id: String,
    #[serde(default)]
    pub size_bytes: u64,
    #[serde(default)]
    pub last_modified_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FileList {
    #[serde(default)]
    pub device_model: String,
    #[serde(default)]
    pub android_version: String,
    #[serde(default)]
    pub files: Vec<PhoneFile>,
}

#[derive(Deserialize)]
struct ErrorBody {
    error: Option<String>,
}

pub(crate) struct Response {
    pub status: u16,
    pub headers: Vec<(String, String)>,
    pub length: Option<u64>,
    pub body: Box<dyn Read>,
}

impl Response {
    pub fn header(&self, name: &str) -> Option<&str> {
        self.headers
            .iter()
            .find(|(k, _)| k == name)
            .map(|(_, v)| v.as_str())
    }

    pub fn read_all(mut self) -> Result<Vec<u8>> {
        let mut out = Vec::new();
        self.body
            .by_ref()
            .take(MAX_JSON)
            .read_to_end(&mut out)
            .map_err(link_error)?;
        if self.length.is_some_and(|n| n != out.len() as u64) {
            return Err(StowError::connection("incomplete reply"));
        }
        Ok(out)
    }

    /// Turns a refusal into an error that carries the phone's own explanation.
    pub fn into_error(self) -> StowError {
        let status = self.status;
        if status == 401 {
            return StowError::new("wrong_pin");
        }
        let detail = self
            .read_all()
            .ok()
            .map(|b| {
                serde_json::from_slice::<ErrorBody>(&b)
                    .ok()
                    .and_then(|e| e.error)
                    .unwrap_or_else(|| String::from_utf8_lossy(&b).chars().take(200).collect())
            })
            .unwrap_or_default();
        StowError::new("phone_refused")
            .with("status", status)
            .with("detail", detail)
    }
}

/// A socket whose reads and writes stop soon after the user cancels.
struct Link {
    stream: TcpStream,
    cancel: CancelToken,
}

impl Link {
    fn wait<T>(&mut self, mut op: impl FnMut(&mut TcpStream) -> io::Result<T>) -> io::Result<T> {
        let started = Instant::now();
        loop {
            if self.cancel.is_cancelled() {
                return Err(io::Error::other(Cancelled));
            }
            match op(&mut self.stream) {
                Err(e)
                    if matches!(
                        e.kind(),
                        io::ErrorKind::WouldBlock | io::ErrorKind::TimedOut
                    ) && started.elapsed() < PATIENCE => {}
                other => return other,
            }
        }
    }
}

impl Read for Link {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        self.wait(|s| s.read(buf))
    }
}

impl Write for Link {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        self.wait(|s| s.write(buf))
    }

    fn flush(&mut self) -> io::Result<()> {
        self.stream.flush()
    }
}

#[derive(Debug)]
struct Cancelled;

impl std::fmt::Display for Cancelled {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("cancelled")
    }
}

impl std::error::Error for Cancelled {}

pub(crate) fn link_error(e: io::Error) -> StowError {
    if e.get_ref().is_some_and(|inner| inner.is::<Cancelled>()) {
        StowError::cancelled()
    } else {
        StowError::connection(e)
    }
}

/// Percent-encodes everything except unreserved characters.
pub fn encode(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for b in text.bytes() {
        if b.is_ascii_alphanumeric() || b"-_.~".contains(&b) {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

impl Phone {
    pub fn new(port: u16, pin: impl Into<String>) -> Self {
        Self {
            port,
            pin: pin.into(),
        }
    }

    /// Sends a request. `length` bytes are written by `send`, which may fail for its own reasons.
    pub(crate) fn request(
        &self,
        method: &str,
        target: &str,
        headers: &[(&str, String)],
        length: Option<u64>,
        send: &mut dyn FnMut(&mut dyn Write) -> Result<()>,
        cancel: &CancelToken,
    ) -> Result<Response> {
        cancel.check()?;
        let address = SocketAddr::from(([127, 0, 0, 1], self.port));
        let stream = TcpStream::connect_timeout(&address, Duration::from_secs(10))
            .map_err(StowError::connection)?;
        stream.set_nodelay(true).ok();
        stream
            .set_read_timeout(Some(TICK))
            .and_then(|_| stream.set_write_timeout(Some(TICK)))
            .map_err(StowError::connection)?;
        let mut link = Link {
            stream,
            cancel: cancel.clone(),
        };

        let mut head = format!("{method} {target} HTTP/1.1\r\nHost: 127.0.0.1\r\n");
        let pin = [("X-Stow-Pin", self.pin.clone())];
        for (name, value) in pin.iter().chain(headers) {
            // A line break in a value would start a header of its own.
            if value.contains(['\r', '\n']) {
                return Err(StowError::new("invalid_input"));
            }
            head.push_str(&format!("{name}: {value}\r\n"));
        }
        if let Some(n) = length {
            head.push_str(&format!("Content-Length: {n}\r\n"));
        }
        head.push_str("Connection: close\r\n\r\n");
        link.write_all(head.as_bytes()).map_err(link_error)?;

        let sent = send(&mut link);
        if let Err(e) = &sent {
            // The phone may have refused early and said why; a cut cable leaves nothing to read.
            if e.code != "connection_lost" {
                return sent.map(|_| unreachable!());
            }
        }
        match read_response(link) {
            Ok(resp) if sent.is_ok() || resp.status != 200 => Ok(resp),
            Ok(_) => Err(sent.unwrap_err()),
            Err(e) => Err(sent.err().unwrap_or(e)),
        }
    }

    fn json<T: DeserializeOwned>(
        &self,
        method: &str,
        target: &str,
        body: Option<&[u8]>,
        cancel: &CancelToken,
    ) -> Result<T> {
        let headers = [(
            "Content-Type",
            "application/json; charset=utf-8".to_string(),
        )];
        let length = match (method, body) {
            (_, Some(b)) => Some(b.len() as u64),
            ("POST", None) => Some(0),
            _ => None,
        };
        let resp = self.request(
            method,
            target,
            if body.is_some() { &headers } else { &[] },
            length,
            &mut |w| w.write_all(body.unwrap_or_default()).map_err(link_error),
            cancel,
        )?;
        if resp.status != 200 {
            return Err(resp.into_error());
        }
        serde_json::from_slice(&resp.read_all()?)
            .map_err(|e| StowError::new("phone_reply_unreadable").with("detail", e))
    }

    pub fn get<T: DeserializeOwned>(&self, target: &str, cancel: &CancelToken) -> Result<T> {
        self.json("GET", target, None, cancel)
    }

    pub fn post<T: DeserializeOwned>(
        &self,
        target: &str,
        body: Option<&serde_json::Value>,
        cancel: &CancelToken,
    ) -> Result<T> {
        let bytes = body.map(|b| b.to_string().into_bytes());
        self.json("POST", target, bytes.as_deref(), cancel)
    }

    pub fn info(&self) -> Result<PhoneInfo> {
        self.get("/api/info", &CancelToken::default())
    }

    pub fn files(&self, category: &str, cancel: &CancelToken) -> Result<FileList> {
        self.get(&format!("/api/files?category={}", encode(category)), cancel)
    }

    pub fn restored_files(&self) -> Result<serde_json::Value> {
        self.get("/api/restored-files", &CancelToken::default())
    }

    pub fn delete_restored_files(&self) -> Result<serde_json::Value> {
        self.post("/api/restored-files/delete", None, &CancelToken::default())
    }
}

fn read_response(link: Link) -> Result<Response> {
    let mut reader = BufReader::with_capacity(64 * 1024, link);
    let mut line = || -> Result<String> {
        let mut raw = Vec::new();
        reader
            .by_ref()
            .take(64 * 1024)
            .read_until(b'\n', &mut raw)
            .map_err(link_error)?;
        if raw.pop() != Some(b'\n') {
            return Err(StowError::connection("no reply"));
        }
        if raw.last() == Some(&b'\r') {
            raw.pop();
        }
        Ok(String::from_utf8_lossy(&raw).into_owned())
    };
    let status = line()?
        .split_whitespace()
        .nth(1)
        .and_then(|s| s.parse().ok())
        .ok_or_else(|| StowError::connection("not a Stow reply"))?;
    let mut headers = Vec::new();
    loop {
        let text = line()?;
        if text.is_empty() {
            break;
        }
        if let Some((k, v)) = text.split_once(':') {
            headers.push((k.trim().to_ascii_lowercase(), v.trim().to_string()));
        }
    }
    let length: Option<u64> = headers
        .iter()
        .find(|(k, _)| k == "content-length")
        .and_then(|(_, v)| v.parse().ok());
    let body: Box<dyn Read> = match length {
        Some(n) => Box::new(reader.take(n)),
        None => Box::new(reader),
    };
    Ok(Response {
        status,
        headers,
        length,
        body,
    })
}
