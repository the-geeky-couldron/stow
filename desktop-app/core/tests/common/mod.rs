//! A stand-in for the phone's Computer Link that speaks the same protocol as `WiFiPortalServer.kt`.
#![allow(dead_code)]

use std::collections::BTreeMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::{Arc, Mutex, MutexGuard};

use serde_json::{json, Value};
use stow_core::phone::Phone;

pub const PIN: &str = "123456";

#[derive(Clone)]
pub struct PhoneItem {
    pub category: &'static str,
    pub data: Vec<u8>,
    pub mtime: i64,
}

#[derive(Default)]
pub struct State {
    pub files: BTreeMap<String, PhoneItem>,
    /// Listed, but answered with 404 as if deleted meanwhile.
    pub deleted: Vec<String>,
    /// Drop the connection once this many more file bytes have been sent or received.
    pub cut_after: Option<usize>,
    pub restored: BTreeMap<String, (Vec<u8>, i64)>,
    pub parts: BTreeMap<String, Vec<u8>>,
    pub refuse: Vec<String>,
    /// Every file request as `path@offset`.
    pub log: Vec<String>,
    pub encrypted: Option<(Vec<u8>, String)>,
}

#[derive(Clone)]
pub struct FakePhone {
    pub port: u16,
    state: Arc<Mutex<State>>,
}

impl FakePhone {
    pub fn start(state: State) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let fake = Self {
            port: listener.local_addr().unwrap().port(),
            state: Arc::new(Mutex::new(state)),
        };
        let handler = fake.clone();
        std::thread::spawn(move || {
            for stream in listener.incoming() {
                let handler = handler.clone();
                std::thread::spawn(move || handler.serve(stream.unwrap()));
            }
        });
        fake
    }

    pub fn state(&self) -> MutexGuard<'_, State> {
        self.state.lock().unwrap()
    }

    pub fn link(&self) -> Phone {
        Phone::new(self.port, PIN)
    }

    fn serve(&self, mut stream: TcpStream) -> Option<()> {
        let mut reader = BufReader::new(stream.try_clone().ok()?);
        let mut line = String::new();
        reader.read_line(&mut line).ok()?;
        let mut parts = line.split(' ');
        let method = parts.next()?.to_string();
        let target = parts.next()?.to_string();
        let mut headers = BTreeMap::new();
        loop {
            line.clear();
            reader.read_line(&mut line).ok()?;
            let text = line.trim_end_matches(['\r', '\n']);
            if text.is_empty() {
                break;
            }
            let (k, v) = text.split_once(':')?;
            headers.insert(k.to_ascii_lowercase(), v.trim().to_string());
        }
        let (path, query) = target.split_once('?').unwrap_or((&target, ""));
        let query: BTreeMap<String, String> = query
            .split('&')
            .filter_map(|p| p.split_once('='))
            .map(|(k, v)| (decode(k), decode(v)))
            .collect();
        let pin = query.get("pin").or(headers.get("x-stow-pin"));
        if pin.map(String::as_str) != Some(PIN) {
            return reply(
                &mut stream,
                401,
                &json!({"ok": false, "error": "Unauthorized"}),
            );
        }
        let length: usize = headers
            .get("content-length")
            .and_then(|v| v.parse().ok())
            .unwrap_or(0);

        match (method.as_str(), path) {
            ("GET", "/api/files") => {
                let wanted = query.get("category")?;
                let state = self.state();
                let files: Vec<Value> = state
                    .files
                    .iter()
                    .filter(|(_, f)| wanted == "all" || f.category == wanted)
                    .map(|(p, f)| {
                        json!({"relativePath": p, "categoryId": f.category,
                               "sizeBytes": f.data.len(), "lastModifiedMs": f.mtime})
                    })
                    .collect();
                let total: usize = state.files.values().map(|f| f.data.len()).sum();
                reply(
                    &mut stream,
                    200,
                    &json!({"deviceModel": "Test Phone 9", "androidVersion": "Android 15",
                            "totalFiles": files.len(), "totalBytes": total, "files": files}),
                )
            }
            ("GET", "/api/info") => {
                let state = self.state();
                let ids = [
                    "photos_videos",
                    "documents",
                    "audio",
                    "contacts",
                    "sms",
                    "apps",
                ];
                let sum = |id: &str| {
                    let of = state
                        .files
                        .values()
                        .filter(|f| id.is_empty() || f.category == id);
                    let sizes: Vec<usize> = of.map(|f| f.data.len()).collect();
                    (sizes.len(), sizes.iter().sum::<usize>())
                };
                let categories: Vec<Value> = ids
                    .iter()
                    .map(|id| json!({"id": id, "title": id, "fileCount": sum(id).0, "totalBytes": sum(id).1}))
                    .collect();
                reply(
                    &mut stream,
                    200,
                    &json!({"deviceModel": "Test Phone 9", "androidVersion": "Android 15",
                            "totalFiles": sum("").0, "totalBytes": sum("").1,
                            "categories": categories}),
                )
            }
            ("GET", "/api/restored-files") => {
                let state = self.state();
                let bytes: usize = state.restored.values().map(|r| r.0.len()).sum();
                let count = state.restored.len();
                reply(
                    &mut stream,
                    200,
                    &json!({"fileCount": count, "totalBytes": bytes}),
                )
            }
            ("POST", "/api/restored-files/delete") => {
                let gone = std::mem::take(&mut self.state().restored).len();
                reply(
                    &mut stream,
                    200,
                    &json!({"ok": true, "deletedFiles": gone, "failedFiles": 0}),
                )
            }
            ("GET", "/api/file") => {
                let path = query.get("path")?;
                let from: usize = headers
                    .get("range")
                    .and_then(|r| r.strip_prefix("bytes=")?.strip_suffix('-')?.parse().ok())
                    .unwrap_or(0);
                let (data, cut) = {
                    let mut state = self.state();
                    state.log.push(format!("{path}@{from}"));
                    if state.deleted.contains(path) || !state.files.contains_key(path) {
                        drop(state);
                        return reply(&mut stream, 404, &json!({"ok": false, "error": "gone"}));
                    }
                    let data = state.files[path].data.clone();
                    let send = data.len() - from;
                    let cut = state.cut_after.filter(|c| *c < send);
                    match cut {
                        Some(_) => state.cut_after = None,
                        None => {
                            if let Some(c) = &mut state.cut_after {
                                *c -= send;
                            }
                        }
                    }
                    (data, cut)
                };
                let body = &data[from..];
                let status = if from > 0 {
                    "206 Partial Content"
                } else {
                    "200 OK"
                };
                write!(
                    stream,
                    "HTTP/1.1 {status}\r\nContent-Length: {}\r\nX-Stow-Total-Size: {}\r\nConnection: close\r\n\r\n",
                    body.len(),
                    data.len()
                )
                .ok()?;
                stream.write_all(&body[..cut.unwrap_or(body.len())]).ok()
            }
            ("POST", "/api/restore/check") => {
                let body: Value = serde_json::from_slice(&read(&mut reader, length)?).ok()?;
                let state = self.state();
                let statuses: Vec<Value> = body["files"]
                    .as_array()?
                    .iter()
                    .map(|f| {
                        let path = f["relativePath"].as_str().unwrap();
                        let (st, off) = if state.restored.contains_key(path) {
                            ("complete", 0)
                        } else if let Some(p) = state.parts.get(path) {
                            ("partial", p.len())
                        } else {
                            ("missing", 0)
                        };
                        json!({"relativePath": path, "state": st, "offsetBytes": off})
                    })
                    .collect();
                reply(&mut stream, 200, &json!({"statuses": statuses}))
            }
            ("POST", "/api/restore/file") => {
                let path = query.get("path")?.clone();
                let number = |k: &str| headers.get(k).and_then(|v| v.parse::<i64>().ok());
                let offset = number("x-stow-offset")? as usize;
                let total = number("x-stow-total-size")? as usize;
                let cut = self.state().cut_after.filter(|c| *c < length);
                let body = read(&mut reader, cut.unwrap_or(length))?;
                let mut state = self.state();
                state.log.push(format!("{path}@{offset}"));
                if state.refuse.contains(&path) {
                    return reply(&mut stream, 500, &json!({"ok": false, "error": "No space"}));
                }
                let mut data = state.parts.remove(&path).unwrap_or_default();
                data.truncate(offset);
                data.extend(body);
                if cut.is_some() {
                    state.cut_after = None;
                    state.parts.insert(path, data);
                    return None;
                }
                assert_eq!(data.len(), total);
                state.restored.insert(path, (data, number("x-stow-mtime")?));
                reply(&mut stream, 200, &json!({"ok": true}))
            }
            ("POST", "/api/restore/finish") => {
                let body: Value = serde_json::from_slice(&read(&mut reader, length)?).ok()?;
                reply(
                    &mut stream,
                    200,
                    &json!({"ok": true, "summary": "Restored",
                            "copiedFiles": body["copiedFiles"],
                            "skippedFiles": body["skippedFiles"]}),
                )
            }
            ("POST", "/api/restore") => {
                let body = read(&mut reader, length)?;
                let pass = headers
                    .get("x-stow-passphrase")
                    .or(query.get("passphrase"))?;
                self.state().encrypted = Some((body, pass.clone()));
                reply(
                    &mut stream,
                    200,
                    &json!({"ok": true, "summary": "Decrypted", "copiedFiles": 3,
                            "skippedFiles": 1, "failedFiles": 0}),
                )
            }
            _ => reply(&mut stream, 404, &json!({"error": "Not found"})),
        }
    }
}

fn read(reader: &mut impl Read, n: usize) -> Option<Vec<u8>> {
    let mut out = vec![0; n];
    reader.read_exact(&mut out).ok()?;
    Some(out)
}

fn reply(stream: &mut TcpStream, status: u16, body: &Value) -> Option<()> {
    let body = body.to_string();
    write!(
        stream,
        "HTTP/1.1 {status} X\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
        body.len()
    )
    .ok()
}

fn decode(text: &str) -> String {
    let mut out = Vec::new();
    let mut bytes = text.bytes();
    while let Some(b) = bytes.next() {
        if b == b'%' {
            let hex = [bytes.next().unwrap(), bytes.next().unwrap()];
            out.push(u8::from_str_radix(std::str::from_utf8(&hex).unwrap(), 16).unwrap());
        } else {
            out.push(b);
        }
    }
    String::from_utf8(out).unwrap()
}

/// Repeatable bytes that don't compress to nothing.
pub fn noise(len: usize, seed: u64) -> Vec<u8> {
    let mut x = seed * 2 + 1;
    (0..len)
        .map(|_| {
            x ^= x << 13;
            x ^= x >> 7;
            x ^= x << 17;
            x as u8
        })
        .collect()
}

pub fn sample_files() -> BTreeMap<String, PhoneItem> {
    let item = |category, data: Vec<u8>, mtime| PhoneItem {
        category,
        data,
        mtime,
    };
    BTreeMap::from([
        (
            "DCIM/Camera/big.mp4".into(),
            item("photos_videos", noise(3_000_000, 1), 1_700_000_001_000),
        ),
        (
            "DCIM/Camera/a..b.jpg".into(),
            item("photos_videos", noise(50_000, 2), 1_600_000_000_000),
        ),
        (
            "Documents/été & 100% نص.txt".into(),
            item("documents", b"hello ".repeat(5000), 1_650_000_000_000),
        ),
        (
            "Documents/empty.txt".into(),
            item("documents", Vec::new(), 1_650_000_000_000),
        ),
        (
            "Messages/sms_messages.json".into(),
            item("sms", b"[]".to_vec(), 1_700_000_000_000),
        ),
    ])
}
