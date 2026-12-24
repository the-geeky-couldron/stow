mod common;

use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

use common::{noise, sample_files, FakePhone, PhoneItem, State};
use stow_core::archive;
use stow_core::backup::{self, Selection};
use stow_core::phone::Phone;
use stow_core::restore;
use stow_core::CancelToken;

fn phone() -> FakePhone {
    FakePhone::start(State {
        files: sample_files(),
        ..Default::default()
    })
}

fn options(dir: &Path) -> backup::Options {
    backup::Options {
        out_dir: dir.into(),
        selection: Selection::default(),
        compression: "smart".into(),
    }
}

fn back_up(fake: &FakePhone, opts: &backup::Options) -> stow_core::Result<backup::Outcome> {
    backup::run(&fake.link(), opts, &mut |_| {}, &CancelToken::default())
}

fn send(fake: &FakePhone, path: PathBuf) -> stow_core::Result<restore::Outcome> {
    let opts = restore::Options {
        archive_path: path,
        conflict: "skip".into(),
        passphrase: " päss ".into(),
    };
    restore::run(&fake.link(), &opts, &mut |_| {}, &CancelToken::default())
}

fn names(dir: &Path) -> Vec<String> {
    let mut all: Vec<_> = fs::read_dir(dir)
        .unwrap()
        .map(|e| e.unwrap().file_name().into_string().unwrap())
        .collect();
    all.sort();
    all
}

fn archive_file(path: &Path, name: &str) -> Vec<u8> {
    let mut zip = zip::ZipArchive::new(File::open(path).unwrap()).unwrap();
    let mut out = Vec::new();
    zip.by_name(name).unwrap().read_to_end(&mut out).unwrap();
    out
}

#[test]
fn a_backup_restores_to_identical_files() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    let mut phases = Vec::new();
    let out = backup::run(
        &fake.link(),
        &options(dir.path()),
        &mut |p| {
            assert!(p.processed_bytes <= p.total_bytes && p.percent < 100);
            if phases.last() != Some(&p.phase) {
                phases.push(p.phase);
            }
        },
        &CancelToken::default(),
    )
    .unwrap();
    assert_eq!(phases, ["transferring", "packing", "verifying"]);
    assert!(out.verified);
    assert_eq!(out.files, 5);
    assert_eq!(names(dir.path()).len(), 1, "only the archive is left");
    assert!(out
        .out_file
        .file_name()
        .unwrap()
        .to_str()
        .unwrap()
        .starts_with("Stow-Test_Phone_9-FullBackup-"));

    let contents = archive::inspect(&out.out_file).unwrap();
    assert_eq!(contents.entries.len(), 5);
    assert!(contents.has_checksums);
    assert!(contents
        .about
        .contains(&"Device: Test Phone 9 (Android 15)".to_string()));
    let report = archive::verify(&out.out_file, &mut |_| {}, &CancelToken::default()).unwrap();
    assert!(report.is_intact());

    let done = send(&fake, out.out_file).unwrap();
    assert_eq!((done.copied_files, done.failed_files), (5, 0));
    let state = fake.state();
    for (path, item) in &state.files {
        assert_eq!(
            state.restored[path],
            (item.data.clone(), item.mtime),
            "{path}"
        );
    }
}

#[test]
fn a_cut_backup_continues_at_the_same_byte() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    fake.state().cut_after = Some(1_050_000);
    let err = back_up(&fake, &options(dir.path())).unwrap_err();
    assert_eq!(err.code, "connection_lost");
    assert_eq!(
        names(dir.path()),
        [".Stow-Test_Phone_9-FullBackup.inprogress"]
    );

    fake.state().log.clear();
    let out = back_up(&fake, &options(dir.path())).unwrap();
    assert_eq!(out.resumed_files, 1);
    let log = fake.state().log.clone();
    assert_eq!(log[0], "DCIM/Camera/big.mp4@1000000");
    assert_eq!(log.len(), 4);
    assert_eq!(
        archive_file(&out.out_file, "DCIM/Camera/big.mp4"),
        noise(3_000_000, 1)
    );
}

#[test]
fn a_file_changed_after_the_cut_is_not_mixed() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    fake.state().cut_after = Some(1_050_000);
    back_up(&fake, &options(dir.path())).unwrap_err();
    // Same size, newer time.
    let new = PhoneItem {
        category: "photos_videos",
        data: noise(3_000_000, 7),
        mtime: 1_700_000_009_000,
    };
    fake.state()
        .files
        .insert("DCIM/Camera/big.mp4".into(), new.clone());
    let out = back_up(&fake, &options(dir.path())).unwrap();
    assert_eq!(archive_file(&out.out_file, "DCIM/Camera/big.mp4"), new.data);
}

#[test]
fn an_interrupted_backup_from_the_old_app_is_resumed() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    let stage = dir.path().join(".Stow-Test_Phone_9-FullBackup.inprogress");
    let camera = stage.join("files/DCIM/Camera");
    fs::create_dir_all(&camera).unwrap();
    fs::write(camera.join("a..b.jpg"), noise(50_000, 2)).unwrap();
    fs::write(camera.join("big.mp4.stowpart"), &noise(3_000_000, 1)[..777]).unwrap();
    // SHA-256 as the old app recorded it.
    let sha = {
        use std::process::Command;
        let out = Command::new("sha256sum")
            .arg(camera.join("a..b.jpg"))
            .output();
        match out {
            Ok(o) => String::from_utf8(o.stdout).unwrap()[..64].to_string(),
            Err(_) => return, // no such tool on this system
        }
    };
    fs::write(
        stage.join("resume-state.json"),
        format!(
            r#"{{"completed":{{"DCIM/Camera/a..b.jpg":{{"sizeBytes":50000,"lastModifiedMs":1600000000000,"sha256":"{sha}"}}}}}}"#
        ),
    )
    .unwrap();
    let out = back_up(&fake, &options(dir.path())).unwrap();
    assert_eq!(out.resumed_files, 1);
    assert_eq!(fake.state().log[0], "DCIM/Camera/big.mp4@777");
    assert!(out.verified);
}

#[test]
fn damaged_copies_are_never_called_verified_or_deleted() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    fake.state().cut_after = Some(1_050_000);
    back_up(&fake, &options(dir.path())).unwrap_err();
    let stage = dir.path().join(".Stow-Test_Phone_9-FullBackup.inprogress");
    let copied = stage.join("files/DCIM/Camera/a..b.jpg");
    let mut bytes = fs::read(&copied).unwrap();
    bytes[100] ^= 1;
    fs::write(&copied, bytes).unwrap();

    let err = back_up(&fake, &options(dir.path())).unwrap_err();
    assert_eq!(err.code, "backup_unverified");
    let left = names(dir.path());
    assert_eq!(left.len(), 2);
    assert!(left[1].ends_with(".unverified.zip"));
    assert!(stage.join("files/DCIM/Camera/big.mp4").exists());
}

#[test]
fn selections_and_deleted_files_are_reported() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    fake.state().deleted = vec!["Documents/empty.txt".into()];
    let mut opts = options(dir.path());
    opts.selection = Selection {
        categories: vec!["documents".into(), "photos_videos".into()],
        exclude: vec!["photos_videos:DCIM/".into()],
    };
    let out = back_up(&fake, &opts).unwrap();
    assert_eq!((out.files, out.left_out), (1, 3));
    assert_eq!(out.vanished, ["Documents/empty.txt"]);
    assert!(out.out_file.to_str().unwrap().contains("-Selected-"));

    opts.selection.exclude.push("documents:Documents/".into());
    assert_eq!(
        back_up(&fake, &opts).unwrap_err().code,
        "nothing_to_back_up"
    );
}

#[test]
fn a_phone_cannot_write_outside_the_folder() {
    let root = tempfile::tempdir().unwrap();
    let dir = root.path().join("backups");
    for bad in ["../../evil.txt", "/tmp/evil.txt", "a/../../../../evil.txt"] {
        let item = sample_files().remove("Documents/empty.txt").unwrap();
        let fake = FakePhone::start(State {
            files: [(bad.to_string(), item)].into(),
            ..Default::default()
        });
        assert_eq!(
            back_up(&fake, &options(&dir)).unwrap_err().code,
            "unsafe_path"
        );
        assert!(fake.state().log.is_empty());
    }
    assert_eq!(names(root.path()), ["backups"]);
}

#[test]
fn wrong_pin_no_phone_and_cancel_are_told_apart() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    let run = |phone: Phone, token: &CancelToken| {
        backup::run(&phone, &options(dir.path()), &mut |_| {}, token)
            .unwrap_err()
            .code
    };
    let token = CancelToken::default();
    assert_eq!(run(Phone::new(fake.port, "000000"), &token), "wrong_pin");
    assert_eq!(run(Phone::new(1, "000000"), &token), "connection_lost");
    assert_eq!(
        run(Phone::new(fake.port, "1\r\nX: y"), &token),
        "invalid_input"
    );

    let stop = token.clone();
    let err = backup::run(
        &fake.link(),
        &options(dir.path()),
        &mut |p| {
            if p.phase == "packing" {
                stop.cancel()
            }
        },
        &token,
    )
    .unwrap_err();
    assert_eq!(err.code, "cancelled");
    assert_eq!(
        names(dir.path()),
        [".Stow-Test_Phone_9-FullBackup.inprogress"]
    );
    assert!(back_up(&fake, &options(dir.path())).unwrap().verified);
}

#[test]
fn cancel_works_while_the_phone_is_silent() {
    let silent = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = silent.local_addr().unwrap().port();
    let token = CancelToken::default();
    let stop = token.clone();
    std::thread::spawn(move || {
        std::thread::sleep(std::time::Duration::from_millis(300));
        stop.cancel();
    });
    let started = std::time::Instant::now();
    let err = Phone::new(port, "1").files("all", &token).unwrap_err();
    assert_eq!(err.code, "cancelled");
    assert!(started.elapsed().as_secs() < 3);
}

#[test]
fn a_cut_restore_continues_and_skips_finished_files() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    let zip = back_up(&fake, &options(dir.path())).unwrap().out_file;
    fake.state().log.clear();
    fake.state().cut_after = Some(1_000_000);
    assert_eq!(
        send(&fake, zip.clone()).unwrap_err().code,
        "connection_lost"
    );
    let done = send(&fake, zip.clone()).unwrap();
    assert_eq!((done.copied_files, done.skipped_files), (4, 1));
    let state = fake.state();
    assert!(state
        .log
        .contains(&"DCIM/Camera/big.mp4@1000000".to_string()));
    assert_eq!(state.restored["DCIM/Camera/big.mp4"].0, noise(3_000_000, 1));
}

#[test]
fn refused_files_are_listed_and_a_full_phone_stops_the_restore() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    let zip = back_up(&fake, &options(dir.path())).unwrap().out_file;
    fake.state().refuse = vec!["Documents/empty.txt".into()];
    let done = send(&fake, zip.clone()).unwrap();
    assert_eq!(done.failed, ["Documents/empty.txt"]);
    assert_eq!(done.copied_files, 4);

    let full = phone();
    full.state().refuse = sample_files().into_keys().collect();
    let err = send(&full, zip).unwrap_err();
    assert_eq!(err.code, "phone_refused");
    assert_eq!(err.args["detail"], "No space");
}

#[test]
fn encrypted_archives_are_streamed_whole() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("a.stow.enc");
    fs::write(&path, noise(400_000, 3)).unwrap();
    let fake = phone();
    let done = send(&fake, path.clone()).unwrap();
    assert_eq!((done.copied_files, done.skipped_files), (3, 1));
    assert_eq!(
        fake.state().encrypted.take(),
        Some((noise(400_000, 3), " päss ".to_string()))
    );
    assert_eq!(
        archive::inspect(&path).unwrap_err().code,
        "archive_encrypted"
    );
}

const HELLO: &str = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";

fn write_zip(path: &Path, files: &[(&str, &[u8])]) {
    let mut zip = zip::ZipWriter::new(File::create(path).unwrap());
    for (name, data) in files {
        let opts = zip::write::SimpleFileOptions::default()
            .compression_method(zip::CompressionMethod::Stored);
        zip.start_file(*name, opts).unwrap();
        zip.write_all(data).unwrap();
    }
    zip.finish().unwrap();
}

#[test]
fn verify_tells_damaged_missing_and_unlisted_apart() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("a.zip");
    let check = |path: &Path| archive::verify(path, &mut |_| {}, &CancelToken::default());
    let sums = format!("Device: X\n\n{HELLO}  ok.txt\n{HELLO}  bad.txt\n{HELLO}  gone.txt\n");
    write_zip(
        &path,
        &[
            ("ok.txt", b"hello"),
            ("bad.txt", b"jello"),
            ("extra.txt", b"hello"),
            ("SHA256SUMS.txt", sums.as_bytes()),
        ],
    );
    let r = check(&path).unwrap();
    assert_eq!(r.verified, 1);
    assert_eq!(r.mismatched, ["bad.txt"]);
    assert_eq!(r.missing, ["gone.txt"]);
    assert_eq!(r.unlisted, ["extra.txt"]);
    assert!(!r.is_intact());

    write_zip(&path, &[("ok.txt", b"hello")]);
    let r = check(&path).unwrap();
    assert!(!r.has_checksums && !r.is_intact());

    // One flipped byte inside a stored file.
    let sums = format!("{HELLO}  ok.txt\n");
    write_zip(
        &path,
        &[("ok.txt", b"hello"), ("SHA256SUMS.txt", sums.as_bytes())],
    );
    assert!(check(&path).unwrap().is_intact());
    let mut bytes = fs::read(&path).unwrap();
    let at = bytes.windows(5).position(|w| w == b"hello").unwrap();
    bytes[at] = b'j';
    fs::write(&path, bytes).unwrap();
    assert_eq!(check(&path).unwrap().mismatched, ["ok.txt"]);

    fs::write(&path, b"not a zip").unwrap();
    assert_eq!(check(&path).unwrap_err().code, "archive_unreadable");
}

#[test]
fn unsafe_names_in_an_archive_are_never_sent() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("a.zip");
    write_zip(&path, &[("../evil.txt", b"x"), ("ok.txt", b"hello")]);
    let fake = phone();
    let done = send(&fake, path).unwrap();
    assert_eq!(done.failed, ["../evil.txt"]);
    assert_eq!(fake.state().log, ["ok.txt@0"]);
}

#[test]
fn the_phone_overview_and_clean_up_are_understood() {
    let dir = tempfile::tempdir().unwrap();
    let fake = phone();
    let info = fake.link().info().unwrap();
    assert_eq!((info.total_files, info.categories.len()), (5, 6));
    let zip = back_up(&fake, &options(dir.path())).unwrap().out_file;
    send(&fake, zip).unwrap();
    assert_eq!(fake.link().restored_files().unwrap()["fileCount"], 5);
    assert_eq!(
        fake.link().delete_restored_files().unwrap()["deletedFiles"],
        5
    );
    assert_eq!(fake.link().restored_files().unwrap()["fileCount"], 0);
}
